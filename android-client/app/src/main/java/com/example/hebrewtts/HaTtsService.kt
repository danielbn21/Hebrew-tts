package com.example.hebrewtts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Android system TTS engine. For every request it:
 *   1. splits the text into sentence-sized chunks (same rules as the desktop app)
 *   2. asks Home Assistant to synthesize each chunk and returns an audio URL
 *   3. downloads the audio to a temp file, decodes it to PCM, deletes the file
 *   4. hands the PCM to Android, which plays it
 *
 * Android plays chunk N while this loop is already fetching chunk N+1, so
 * long text starts quickly and keeps flowing.
 *
 * Language is ignored on purpose: the server detects Hebrew/English itself,
 * so mixed text works whichever language Android thinks it is speaking.
 */
class HaTtsService : TextToSpeechService() {

    @Volatile private var stopped = false
    private var currentLang = arrayOf("heb", "ISR", "")

    private val voices: List<Voice> by lazy {
        listOf(
            Voice("hebrew-ha", Locale("he", "IL"), Voice.QUALITY_NORMAL,
                Voice.LATENCY_NORMAL, true, emptySet()),
            Voice("english-ha", Locale.US, Voice.QUALITY_NORMAL,
                Voice.LATENCY_NORMAL, true, emptySet()),
        )
    }

    private fun supported(lang: String?): Boolean =
        lang?.lowercase(Locale.ROOT) in setOf("heb", "he", "iw", "eng", "en")

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        if (supported(lang)) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

    override fun onGetLanguage(): Array<String> = currentLang

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val result = onIsLanguageAvailable(lang, country, variant)
        if (result >= 0) currentLang = arrayOf(lang ?: "", country ?: "", variant ?: "")
        return result
    }

    override fun onGetVoices(): List<Voice> = voices

    override fun onIsValidVoiceName(name: String?): Int =
        if (voices.any { it.name == name }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(name: String?): Int = onIsValidVoiceName(name)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String =
        if (lang?.lowercase(Locale.ROOT) in setOf("eng", "en")) "english-ha" else "hebrew-ha"

    override fun onStop() {
        stopped = true
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val cfg = Config.load(this)
        if (!cfg.isComplete()) {
            Log.e(TAG, "Not configured - open the app and fill in the Home Assistant details")
            callback.error()
            return
        }

        val text = request.charSequenceText?.toString().orEmpty()
        val chunks = Chunker.split(text)
        val client = HaClient(cfg)
        var rate = 0

        try {
            for (chunk in chunks) {
                if (stopped) return

                val tmp = File.createTempFile("tts", ".audio", cacheDir)
                try {
                    client.download(client.getTtsPath(chunk), tmp)
                    val pcm = AudioDecoder.decode(tmp)

                    if (rate == 0) {
                        rate = pcm.sampleRate
                        callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1)
                    }

                    val max = callback.maxBufferSize
                    var off = 0
                    while (off < pcm.data.size && !stopped) {
                        val n = minOf(max, pcm.data.size - off)
                        if (callback.audioAvailable(pcm.data, off, n) != TextToSpeech.SUCCESS) return
                        off += n
                    }
                } finally {
                    tmp.delete()   // temp audio never outlives the chunk
                }
            }

            if (rate == 0) callback.start(22050, AudioFormat.ENCODING_PCM_16BIT, 1)
            callback.done()
        } catch (e: Exception) {
            Log.e(TAG, "Synthesis failed", e)
            callback.error()
        }
    }

    companion object {
        private const val TAG = "HaTts"
    }
}
