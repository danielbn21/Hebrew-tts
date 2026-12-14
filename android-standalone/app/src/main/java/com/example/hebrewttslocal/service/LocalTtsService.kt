package com.example.hebrewttslocal.service

import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.example.hebrewttslocal.ModelStore
import com.example.hebrewttslocal.Settings
import com.example.hebrewttslocal.core.Chunker
import com.example.hebrewttslocal.tts.AudioEffects
import com.example.hebrewttslocal.tts.Diagnostics
import com.example.hebrewttslocal.tts.LocalEngine
import com.example.hebrewttslocal.tts.SpeechPipeline
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Android system TTS engine that does everything on the phone (no server).
 *
 * Android blocks [SynthesisCallback.audioAvailable] while more than ~500 ms of audio is waiting to
 * play. If synthesis ran on that same thread, the next chunk would only be started when the current
 * one is nearly over, and every chunk boundary would be a pause. So the audio is made by a
 * [SpeechPipeline] on its own threads, up to ~45 s ahead of playback; this thread only moves
 * finished audio into Android's queue. The first chunk is kept small so speech starts quickly.
 *
 * Language is ignored on purpose, like the server version: Hebrew and English are detected per
 * segment, so mixed text works whichever language Android thinks it is speaking.
 */
class LocalTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    @Volatile private var pipeline: SpeechPipeline<*, *>? = null
    private var currentLang = arrayOf("heb", "ISR", "")
    @Volatile private var engine: LocalEngine? = null
    private val main = Handler(Looper.getMainLooper())

    /** Warm-up and releasing the models happen here, never on the main thread. */
    private val background = Executors.newSingleThreadExecutor()
    private val active = AtomicInteger(0)                  // requests being synthesized right now

    private val releaseTask = Runnable {
        try {
            background.execute {
                if (active.get() == 0 && engine?.release() == false) scheduleRelease()   // busy: try later
            }
        } catch (_: RejectedExecutionException) { }
    }

    private fun scheduleRelease() {
        main.removeCallbacks(releaseTask)
        main.postDelayed(releaseTask, IDLE_RELEASE_MS)
    }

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

    override fun onCreate() {
        super.onCreate()
        warmUp()
    }

    /**
     * Android binds this service as soon as a reading app starts its TTS, which is before the first
     * sentence is sent. Loading the models now means the first sentence does not wait for them.
     */
    private fun warmUp() {
        val settings = Settings(this)
        if (ModelStore.missing(this, settings).isNotEmpty()) return
        try {
            background.execute {
                try { engine().warmUp(settings) } catch (e: Throwable) { Log.w(TAG, "Warm-up failed", e) }
                scheduleRelease()                          // frees the models again if nothing is ever spoken
            }
        } catch (_: RejectedExecutionException) { }
    }

    override fun onStop() {
        stopped = true
        pipeline?.cancel()
    }

    override fun onDestroy() {
        main.removeCallbacks(releaseTask)
        pipeline?.cancel()
        val e = engine
        engine = null
        background.execute { e?.close() }                  // waits for running work, off the main thread
        background.shutdown()
        super.onDestroy()
    }

    @Synchronized
    private fun engine(): LocalEngine = engine ?: LocalEngine(this).also { engine = it }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        active.incrementAndGet()
        main.removeCallbacks(releaseTask)
        try {
            synthesize(request, callback)
        } finally {
            active.decrementAndGet()
            // The Hebrew model is big: give the memory back after a while without requests.
            scheduleRelease()
        }
    }

    private fun synthesize(request: SynthesisRequest, callback: SynthesisCallback) {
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

        val eng = engine()
        val rate = LocalEngine.OUTPUT_RATE
        val prepareMs = AtomicLong()
        val voiceMs = AtomicLong()
        val audioMs = AtomicLong()
        val made = AtomicInteger()

        val pipe = SpeechPipeline(
            jobs = Chunker.plan(text),
            // Stage 1 (own thread): text -> phonemes
            prepare = { job ->
                val t0 = SystemClock.elapsedRealtime()
                val prepared = eng.prepare(job.text, settings, job.paragraphEnd)
                val took = SystemClock.elapsedRealtime() - t0
                prepareMs.addAndGet(took)
                Log.i(TAG, "chunk ${job.text.length} chars: text analysis took $took ms")
                prepared
            },
            // Stage 2 (own thread): phonemes -> audio, with speed and pitch applied
            render = { prepared ->
                val t0 = SystemClock.elapsedRealtime()
                val pcm = AudioEffects.process(eng.render(prepared, settings), rate, speed, pitch)
                val took = SystemClock.elapsedRealtime() - t0
                voiceMs.addAndGet(took)
                val ms = pcm.size / 2 * 1000L / rate
                if (pcm.isNotEmpty()) { audioMs.addAndGet(ms); made.incrementAndGet() }
                // The two stages overlap with other chunks, so their "took" times may add up to more than
                // the audio; only "silence between chunks" (Speed check, "done:" line) means real gaps.
                Log.i(TAG, "chunk voice took $took ms, audio $ms ms")
                pcm
            },
            bytesPerSecond = rate * 2,
            cushionMs = ANDROID_QUEUE_MS,
        )
        pipeline = pipe

        try {
            callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1)
            pipe.start()
            val max = callback.maxBufferSize
            while (!stopped) {
                val audio = pipe.take() ?: break
                // This call blocks while >500 ms is queued - fine, the pipeline keeps working meanwhile.
                var off = 0
                while (off < audio.size && !stopped) {
                    val n = minOf(max, audio.size - off)
                    if (callback.audioAvailable(audio, off, n) != TextToSpeech.SUCCESS) return
                    off += n
                }
            }
            if (stopped) return
            Diagnostics.record(made.get(), pipe.firstAudioMs.coerceAtLeast(0), prepareMs.get(), voiceMs.get(), audioMs.get(), pipe.stallMs)
            Log.i(TAG, "done: first audio after ${pipe.firstAudioMs} ms, silence between chunks ${pipe.stallMs} ms")
            callback.done()
        } catch (e: Throwable) {
            Log.e(TAG, "Synthesis failed", e)
            callback.error()
        } finally {
            pipe.cancel()
            pipeline = null
        }
    }

    companion object {
        private const val TAG = "HebrewTtsLocal"
        private const val ANDROID_QUEUE_MS = 450L             // audio Android still has queued when we ask for more
        private const val IDLE_RELEASE_MS = 300_000L          // models stay loaded 5 min after the last request
    }
}
