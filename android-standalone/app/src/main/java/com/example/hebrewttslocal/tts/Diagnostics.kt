package com.example.hebrewttslocal.tts

import java.util.Locale

/** Timing of the last speech request, so the app can show whether synthesis keeps up with playback. */
object Diagnostics {
    @Volatile var summary: String? = null
        private set

    /**
     * @param prepareMs  total time of stage 1 (text -> phonemes: Phonikud / eSpeak)
     * @param voiceMs    total time of stage 2 (the Piper voice, trimming, speed/pitch)
     * @param stallMs    silence the listener heard between chunks after speech had started
     */
    fun record(chunks: Int, firstMs: Long, prepareMs: Long, voiceMs: Long, audioMs: Long, stallMs: Long) {
        if (audioMs <= 0) return
        // The two stages run side by side, so the slower one sets the pace.
        val slower = maxOf(prepareMs, voiceMs)
        val pace = slower.toDouble() / audioMs
        val which = if (prepareMs >= voiceMs) "text analysis" else "the voice"
        val verdict = when {
            stallMs < 250 -> "No audible gaps between chunks."
            else -> String.format(Locale.US, "%.1f s of silence between chunks: synthesis could not keep up.", stallMs / 1000.0)
        }
        summary = String.format(
            Locale.US,
            "Last request: %d chunk(s), %.1f s of audio. Speech started after %.1f s.\n" +
                "Work: text analysis %.1f s + voice %.1f s. They overlap, so %s sets the pace: %.2fx real time (needs to stay below 1).\n%s",
            chunks, audioMs / 1000.0, firstMs / 1000.0,
            prepareMs / 1000.0, voiceMs / 1000.0, which, pace, verdict,
        )
    }
}
