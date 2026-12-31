package com.example.hebrewttslocal.service

import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.example.hebrewttslocal.ModelStore
import com.example.hebrewttslocal.Settings
import com.example.hebrewttslocal.core.Chunker
import com.example.hebrewttslocal.tts.Diagnostics
import com.example.hebrewttslocal.tts.LocalEngine
import java.util.Locale

/**
 * Android system TTS engine that does everything on the phone (no server).
 * Text is split into sentence-sized chunks; Android plays chunk N while chunk N+1 is being
 * synthesized, so long text starts quickly.
 *
 * Language is ignored on purpose, like the server version: Hebrew and English are detected per
 * segment, so mixed text works whichever language Android thinks it is speaking.
 */
class LocalTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    private var currentLang = arrayOf("heb", "ISR", "")
    private var engine: LocalEngine? = null
    private val main = Handler(Looper.getMainLooper())
    private val releaseTask = Runnable { engine?.release() }

    private val voices: List<Voice> by lazy {
        listOf(
            Voice("hebrew-local", Locale("he", "IL"), Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()),
            Voice("english-local", Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()),
        )
    }

    private fun supported(lang: String?) = lang?.lowercase(Locale.ROOT) in setOf("heb", "he", "iw", "eng", "en")

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        if (supported(lang)) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

    override fun onGetLanguage(): Array<String> = currentLang

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val r = onIsLanguageAvailable(lang, country, variant)
        if (r >= 0) currentLang = arrayOf(lang ?: "", country ?: "", variant ?: "")
        return r
    }

    override fun onGetVoices(): List<Voice> = voices

    override fun onIsValidVoiceName(name: String?): Int =
        if (voices.any { it.name == name }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(name: String?): Int = onIsValidVoiceName(name)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String =
        if (lang?.lowercase(Locale.ROOT) in setOf("eng", "en")) "english-local" else "hebrew-local"

    override fun onStop() { stopped = true }

    override fun onDestroy() {
        main.removeCallbacks(releaseTask)
        engine?.close()
        super.onDestroy()
    }

    @Synchronized
    private fun engine(): LocalEngine = engine ?: LocalEngine(this).also { engine = it }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        main.removeCallbacks(releaseTask)
        val settings = Settings(this)
        val text = request.charSequenceText?.toString().orEmpty()

        if (ModelStore.missing(this, settings).isNotEmpty()) {
            Log.e(TAG, "Models are not downloaded yet - open the app and press Download")
            callback.error()
            return
        }

        val sysRate = if (request.speechRate > 0) request.speechRate / 100f else 1f
        val sysPitch = if (request.pitch > 0) request.pitch / 100f else 1f
        val speed = (settings.rate * sysRate).coerceIn(0.5f, 3.0f)
        val pitch = (settings.pitch * sysPitch).coerceIn(0.5f, 2.0f)

        // Chunks, each flagged when it is the last one of a paragraph that is followed by another one,
        // so the paragraph pause is only added between paragraphs (never after the last one).
        val jobs = ArrayList<Pair<String, Boolean>>()
        val paragraphs = PARAGRAPH.split(text.trim()).filter { it.isNotBlank() }
        for ((pi, para) in paragraphs.withIndex()) {
            val chunks = Chunker.split(para)
            for ((ci, chunk) in chunks.withIndex()) jobs.add(chunk to (ci == chunks.lastIndex && pi < paragraphs.lastIndex))
        }

        try {
            callback.start(LocalEngine.OUTPUT_RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
            val started = System.currentTimeMillis()
            var firstMs = -1L
            var synthMs = 0L
            var audioMs = 0L
            var made = 0
            var failed = false
            var playing = 0L             // time blocked in Android's playback buffer, not synthesis
            fun send(audio: ByteArray): Boolean {
                if (audio.isNotEmpty() && firstMs < 0) firstMs = System.currentTimeMillis() - started
                val p0 = System.currentTimeMillis()
                val max = callback.maxBufferSize
                var off = 0
                while (off < audio.size && !stopped && !failed) {
                    val n = minOf(max, audio.size - off)
                    failed = callback.audioAvailable(audio, off, n) != TextToSpeech.SUCCESS
                    off += n
                }
                playing += System.currentTimeMillis() - p0
                return !stopped && !failed
            }
            // LFM3 is often slower than real time: keep everything, then play it in one piece
            val hold = settings.lfmSmooth && (settings.heEngine == "lfm3" || settings.enEngine == "lfm3")
            val held = java.io.ByteArrayOutputStream()
            for ((chunk, paragraphEnd) in jobs) {
                if (stopped) return
                val t0 = System.currentTimeMillis()
                val playedBefore = playing
                var bytes = 0L
                engine().synthesizeChunk(chunk, settings, paragraphEnd, speed, pitch, alive = { !stopped }) { audio ->
                    bytes += audio.size
                    if (hold) { held.write(audio, 0, audio.size); !stopped } else send(audio)
                }
                if (failed) return
                if (bytes == 0L) continue
                val took = System.currentTimeMillis() - t0 - (playing - playedBefore)
                val ms = bytes / 2 * 1000L / LocalEngine.OUTPUT_RATE
                synthMs += took
                audioMs += ms
                made++
                Log.i(TAG, "chunk ${chunk.length} chars: took $took ms, audio $ms ms")
            }
            if (hold && !stopped) send(held.toByteArray())
            if (failed) return
            Diagnostics.record(made, firstMs.coerceAtLeast(0), synthMs, audioMs)
            callback.done()
        } catch (e: Throwable) {
            Log.e(TAG, "Synthesis failed", e)
            callback.error()
        } finally {
            // The Hebrew model is big: give the memory back after 2 minutes without requests.
            main.postDelayed(releaseTask, IDLE_RELEASE_MS)
        }
    }

    companion object {
        private const val TAG = "HebrewTtsLocal"
        private val PARAGRAPH = Regex("\\n\\s*\\n")
        private const val IDLE_RELEASE_MS = 120_000L
    }
}
