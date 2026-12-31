package com.example.hebrewttslocal.tts

import java.util.Locale

/** Timing of the last speech request, so the app can show whether synthesis keeps up with playback. */
object Diagnostics {
    @Volatile var summary: String? = null
        private set

    fun record(chunks: Int, firstMs: Long, synthMs: Long, audioMs: Long) {
        if (audioMs <= 0) return
        val rtf = synthMs.toDouble() / audioMs
        val verdict = if (rtf >= 0.9) "Slower than real time, so gaps are expected."
                      else "Fast enough to play without gaps."
        summary = String.format(
            Locale.US,
            "Last request: %d chunk(s). Speech started after %.1f s. %.1f s of audio took %.1f s to make (%.2fx real time). %s",
            chunks, firstMs / 1000.0, audioMs / 1000.0, synthMs / 1000.0, rtf, verdict,
        )
    }
}
