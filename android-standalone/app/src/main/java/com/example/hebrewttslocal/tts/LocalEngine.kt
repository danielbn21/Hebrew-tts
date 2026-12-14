package com.example.hebrewttslocal.tts

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.util.Log
import com.example.hebrewttslocal.ModelStore
import com.example.hebrewttslocal.Settings
import com.example.hebrewttslocal.core.HebrewPhonemizer
import com.example.hebrewttslocal.core.resample
import com.example.hebrewttslocal.core.splitSegments
import com.example.hebrewttslocal.nlp.PhonikudModel
import java.io.Closeable
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read

/** Text that has been turned into phonemes but not yet into audio: the result of [LocalEngine.prepare]. */
class Prepared(val parts: List<Part>, val paragraphEnd: Boolean) {
    /** One stretch of phonemes for one voice, and what ends it (nothing, a comma, a sentence end). */
    class Part(val hebrew: Boolean, val phonemes: String, val kind: Int)
}

/**
 * The whole workflow of the Docker server, running on the phone:
 *   text -> Hebrew/English segments
 *   Hebrew:  Phonikud (nikud)  -> phonemizer -> Piper Hebrew voice
 *   English: eSpeak phonemes   -> Piper English voice
 *   -> resample to 22.05 kHz -> 16-bit PCM
 *
 * The work is split in two stages that use different models, so they can run at the same time on
 * different chunks (see [SpeechPipeline]):
 *   [prepare]  text -> phonemes   (Phonikud, eSpeak)
 *   [render]   phonemes -> audio  (the Piper voices)
 */
class LocalEngine(context: Context) : Closeable {
    private val ctx = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

    /**
     * Read side: anything that runs a model (prepare, render, warm-up, describe) - any number at once.
     * Write side: [release] / [close], which must not free a model while it is running.
     */
    private val inUse = ReentrantReadWriteLock()

    // One lock per model, so the models can be loaded in parallel (see warmUp).
    private val phonikudLock = Any()
    private val heLock = Any()
    private val enLock = Any()

    private var phonikud: PhonikudModel? = null
    private var heVoice: PiperVoice? = null
    private var heVoiceFile: String? = null
    private var enVoice: PiperVoice? = null
    private var enVoiceFile: String? = null

    /** Stage 1: text -> phonemes. Speech is cut at punctuation so each piece can get its own pause. */
    fun prepare(text: String, settings: Settings, paragraphEnd: Boolean = false): Prepared = inUse.read {
        val parts = ArrayList<Prepared.Part>()
        for (seg in splitSegments(text)) {
            if (seg.lang == "he") hebrew(seg.text, parts) else english(seg.text, settings, parts)
        }
        Prepared(parts, paragraphEnd)
    }

    /**
     * Stage 2: phonemes -> raw PCM (mono, 16-bit little-endian, [OUTPUT_RATE] Hz).
     * Each piece is trimmed to its sound and followed by exactly the pause the user configured.
     * [Prepared.paragraphEnd] makes the silence at the end as long as a paragraph pause.
     */
    fun render(p: Prepared, settings: Settings): ByteArray = inUse.read {
        val out = AudioBuilder(OUTPUT_RATE)
        for (part in p.parts) say(part, settings, out)
        if (p.paragraphEnd) out.padTrailingTo(settings.pauseParagraph)
        out.toPcm()
    }

    /** Both stages in one go (kept for simple callers and tests). */
    fun synthesizeChunk(text: String, settings: Settings, paragraphEnd: Boolean = false): ByteArray =
        render(prepare(text, settings, paragraphEnd), settings)

    /** Human readable trace of what each segment turns into (for checking against the server). */
    fun describe(text: String, settings: Settings): String = inUse.read {
        val sb = StringBuilder()
        for (seg in splitSegments(text)) {
            if (seg.lang == "he") {
                val nikud = loadPhonikud().addDiacritics(seg.text)
                sb.append("[he] ").append(seg.text).append('\n')
                sb.append("  nikud:    ").append(nikud).append('\n')
                if (nikudMissing(seg.text, nikud)) {
                    sb.append("  WARNING:  no nikud was added - Hebrew will sound like gibberish.\n")
                    sb.append("            (check that the Phonikud model and tokenizer downloaded completely)\n")
                }
                sb.append("  phonemes: ").append(HebrewPhonemizer.phonemize(nikud)).append("\n\n")
            } else {
                Espeak.init(ctx)
                sb.append("[en] ").append(seg.text).append('\n')
                sb.append("  phonemes: ").append(Espeak.phonemize(seg.text, settings.enKeepStress)).append("\n\n")
            }
        }
        sb.toString().trim()
    }

    /**
     * Loads every model at the same time and runs one tiny dummy request through each, so the first
     * real sentence does not pay for model loading and the first-inference start-up cost.
     * Safe to call any time; a model that fails to warm up is simply loaded on first use instead.
     */
    fun warmUp(settings: Settings) {
        val t0 = System.currentTimeMillis()
        inUse.read {
            val steps = listOf<Pair<String, () -> Unit>>(
                "Phonikud" to { loadPhonikud().addDiacritics("שלום") },
                "Hebrew voice" to {
                    val voice = hebrewVoice(settings)
                    voice.synthesize(HebrewPhonemizer.phonemize("שָׁלוֹם"), settings.heLengthScale)
                },
                "English voice" to {
                    Espeak.init(ctx)
                    val voice = englishVoice(settings)
                    voice.synthesize(Espeak.phonemize("hello", false), settings.enLengthScale)
                },
            )
            val workers = steps.map { (name, step) ->
                Thread {
                    val t = System.currentTimeMillis()
                    try { step(); Log.i(TAG, "Warm-up: $name ready in ${System.currentTimeMillis() - t} ms") }
                    catch (e: Throwable) { Log.w(TAG, "Warm-up of $name failed (it will load on first use)", e) }
                }.also { it.start() }
            }
            workers.forEach { it.join() }
        }
        Log.i(TAG, "Warm-up finished in ${System.currentTimeMillis() - t0} ms")
    }

    private fun hebrew(text: String, parts: MutableList<Prepared.Part>) {
        val nikud = loadPhonikud().addDiacritics(text)
        if (nikudMissing(text, nikud)) {
            // Without nikud the phonemizer only sees bare consonants and the voice sounds like gibberish.
            Log.w(TAG, "Phonikud added no nikud to: $text")
        }
        val phonemes = HebrewPhonemizer.phonemize(nikud)
        if (phonemes.isBlank()) return
        // Hebrew phonemes keep their punctuation, so they can be cut right there.
        for (piece in Pieces.splitPhonemes(phonemes)) parts.add(Prepared.Part(true, piece.text, piece.kind))
    }

    private fun english(text: String, s: Settings, parts: MutableList<Prepared.Part>) {
        Espeak.init(ctx)
        // eSpeak drops punctuation, so English is cut in the text, then each piece is phonemized.
        for (piece in Pieces.splitText(text)) {
            parts.add(Prepared.Part(false, Espeak.phonemize(piece.text, s.enKeepStress), piece.kind))
        }
    }

    /** One piece: synthesize, trim the voice's own silence, then add the configured pause. */
    private fun say(part: Prepared.Part, s: Settings, out: AudioBuilder) {
        if (part.phonemes.any { it.isLetter() }) {
            val voice = if (part.hebrew) hebrewVoice(s) else englishVoice(s)
            val scale = if (part.hebrew) s.heLengthScale else s.enLengthScale
            val audio = resample(voice.synthesize(part.phonemes, scale), voice.sampleRate, OUTPUT_RATE)
            out.addSpeech(Pauses.trim(audio, OUTPUT_RATE))
        }
        out.addSilence(
            when (part.kind) {
                Piece.SENTENCE -> s.pauseSentence
                Piece.CLAUSE -> s.pauseComma
                else -> 0f
            }
        )
    }

    // ------------------------------------------------------------------ lazy model loading

    private fun loadPhonikud(): PhonikudModel = synchronized(phonikudLock) {
        phonikud ?: PhonikudModel(
            ModelStore.phonikudModel(ctx), ModelStore.tokenizerFile(ctx).readText(), env, threads,
            cacheDir = File(ctx.cacheDir, "ort-optimized"),
        ).also { phonikud = it }
    }

    private fun hebrewVoice(s: Settings): PiperVoice = synchronized(heLock) {
        val model = ModelStore.heModel(ctx, s)
        if (heVoiceFile != model.path) { heVoice?.close(); heVoice = null }       // the voice was changed
        heVoice ?: PiperVoice(model, ModelStore.heConfig(ctx, s), env, threads)
            .also { heVoice = it; heVoiceFile = model.path }
    }

    private fun englishVoice(s: Settings): PiperVoice = synchronized(enLock) {
        val model = ModelStore.enModel(ctx, s)
        if (enVoiceFile != model.path) { enVoice?.close(); enVoice = null }
        enVoice ?: PiperVoice(model, ModelStore.enConfig(ctx, s), env, threads)
            .also { enVoice = it; enVoiceFile = model.path }
    }

    /**
     * Frees the (large) models; they are reloaded on the next request.
     * Does nothing and returns false while speech is being made, so it never has to wait.
     */
    fun release(): Boolean {
        val w = inUse.writeLock()
        if (!w.tryLock()) return false
        try { freeModels() } finally { w.unlock() }
        return true
    }

    /** Waits for running work to finish, then frees everything. */
    override fun close() {
        val w = inUse.writeLock()
        w.lock()
        try { freeModels() } finally { w.unlock() }
    }

    private fun freeModels() {
        phonikud?.close(); phonikud = null
        heVoice?.close(); heVoice = null; heVoiceFile = null
        enVoice?.close(); enVoice = null; enVoiceFile = null
    }

    companion object {
        const val OUTPUT_RATE = 22050
        private const val TAG = "HebrewTtsLocal"

        private val HE_LETTER = Regex("[\\u05d0-\\u05ea]")
        private val HE_VOWEL = Regex("[\\u05b0-\\u05bb\\u05c7]")

        /** True when [text] has several Hebrew letters but the diacritized [nikud] has no vowel marks. */
        fun nikudMissing(text: String, nikud: String): Boolean =
            HE_LETTER.findAll(text).count() >= 2 && !HE_VOWEL.containsMatchIn(nikud)
    }
}
