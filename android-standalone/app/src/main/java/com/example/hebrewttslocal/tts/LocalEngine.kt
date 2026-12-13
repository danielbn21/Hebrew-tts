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

/**
 * The whole workflow of the Docker server, running on the phone:
 *   text -> Hebrew/English segments
 *   Hebrew:  Phonikud (nikud)  -> phonemizer -> Piper Hebrew voice
 *   English: eSpeak phonemes   -> Piper English voice
 *   -> resample to 22.05 kHz -> 16-bit PCM
 */
class LocalEngine(context: Context) : Closeable {
    private val ctx = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

    private var phonikud: PhonikudModel? = null
    private var heVoice: PiperVoice? = null
    private var heVoiceFile: String? = null
    private var enVoice: PiperVoice? = null
    private var enVoiceFile: String? = null

    /**
     * Raw PCM for one chunk of text (mono, 16-bit little-endian, [OUTPUT_RATE] Hz).
     * Speech is cut at punctuation; each piece is trimmed to its sound and followed by exactly the
     * pause the user configured. [paragraphEnd] makes the silence at the end as long as a paragraph pause.
     */
    @Synchronized
    fun synthesizeChunk(text: String, settings: Settings, paragraphEnd: Boolean = false): ByteArray {
        val out = AudioBuilder(OUTPUT_RATE)
        for (seg in splitSegments(text)) {
            if (seg.lang == "he") hebrew(seg.text, settings, out) else english(seg.text, settings, out)
        }
        if (paragraphEnd) out.padTrailingTo(settings.pauseParagraph)
        return out.toPcm()
    }

    /** Human readable trace of what each segment turns into (for checking against the server). */
    @Synchronized
    fun describe(text: String, settings: Settings): String {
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
        return sb.toString().trim()
    }

    private fun hebrew(text: String, s: Settings, out: AudioBuilder) {
        val nikud = loadPhonikud().addDiacritics(text)
        if (nikudMissing(text, nikud)) {
            // Without nikud the phonemizer only sees bare consonants and the voice sounds like gibberish.
            Log.w(TAG, "Phonikud added no nikud to: $text")
        }
        val phonemes = HebrewPhonemizer.phonemize(nikud)
        if (phonemes.isBlank()) return
        val model = ModelStore.heModel(ctx, s)
        if (heVoiceFile != model.path) { heVoice?.close(); heVoice = null }       // the voice was changed
        val voice = heVoice ?: PiperVoice(model, ModelStore.heConfig(ctx, s), env, threads)
            .also { heVoice = it; heVoiceFile = model.path }
        // Hebrew phonemes keep their punctuation, so they can be cut right there.
        for (piece in Pieces.splitPhonemes(phonemes)) say(voice, piece.text, piece.kind, s.heLengthScale, s, out)
    }

    private fun english(text: String, s: Settings, out: AudioBuilder) {
        Espeak.init(ctx)
        val model = ModelStore.enModel(ctx, s)
        if (enVoiceFile != model.path) { enVoice?.close(); enVoice = null }
        val voice = enVoice ?: PiperVoice(model, ModelStore.enConfig(ctx, s), env, threads)
            .also { enVoice = it; enVoiceFile = model.path }
        // eSpeak drops punctuation, so English is cut in the text, then each piece is phonemized.
        for (piece in Pieces.splitText(text)) {
            say(voice, Espeak.phonemize(piece.text, s.enKeepStress), piece.kind, s.enLengthScale, s, out)
        }
    }

    /** One piece: synthesize, trim the voice's own silence, then add the configured pause. */
    private fun say(voice: PiperVoice, phonemes: String, kind: Int, lengthScale: Float, s: Settings, out: AudioBuilder) {
        if (phonemes.any { it.isLetter() }) {
            val audio = resample(voice.synthesize(phonemes, lengthScale), voice.sampleRate, OUTPUT_RATE)
            out.addSpeech(Pauses.trim(audio, OUTPUT_RATE))
        }
        out.addSilence(
            when (kind) {
                Piece.SENTENCE -> s.pauseSentence
                Piece.CLAUSE -> s.pauseComma
                else -> 0f
            }
        )
    }

    private fun loadPhonikud(): PhonikudModel =
        phonikud ?: PhonikudModel(
            ModelStore.phonikudModel(ctx), ModelStore.tokenizerFile(ctx).readText(), env, threads
        ).also { phonikud = it }

    /** Frees the (large) models; they are reloaded on the next request. */
    @Synchronized
    fun release() {
        phonikud?.close(); phonikud = null
        heVoice?.close(); heVoice = null; heVoiceFile = null
        enVoice?.close(); enVoice = null; enVoiceFile = null
    }

    override fun close() = release()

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
