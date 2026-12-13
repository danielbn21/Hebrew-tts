package com.example.hebrewttslocal.tts

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Shortens long silences in synthesized speech.
 *
 * The Hebrew Piper voice renders "." "," and paragraph ends as long, fully silent gaps (and chunks
 * also end/start with silence), which sounds like the reader stops and then starts over. This finds
 * stretches of near-silence and caps their length, without touching the speech itself.
 *
 * Pure JVM (no Android classes) so it can be unit-tested on a desktop.
 */
object Pauses {
    /** [maxPauseSec] at or above this value means "off" (audio is returned unchanged). */
    const val OFF_AT = 1.5f

    private const val FRAME_MS = 10
    private const val LEAD_KEEP_SEC = 0.03f     // silence kept before the first word of a chunk

    /**
     * @param maxPauseSec longest silence kept inside the audio, in seconds. The silence at the very
     *        end of the chunk is cut to half of this, because the next chunk adds its own lead-in.
     */
    fun compress(samples: FloatArray, sampleRate: Int, maxPauseSec: Float): FloatArray {
        if (maxPauseSec >= OFF_AT || samples.isEmpty()) return samples

        val frame = max(1, sampleRate * FRAME_MS / 1000)
        val nFrames = (samples.size + frame - 1) / frame
        val rms = FloatArray(nFrames)
        for (f in 0 until nFrames) {
            val a = f * frame
            val b = min(samples.size, a + frame)
            var e = 0.0
            for (i in a until b) e += samples[i] * samples[i].toDouble()
            rms[f] = sqrt(e / (b - a)).toFloat()
        }

        // Threshold relative to how loud this audio is (about -30 dB below its loud parts).
        val sorted = rms.copyOf().also { it.sort() }
        val loud = sorted[(sorted.size * 0.95f).toInt().coerceAtMost(sorted.size - 1)]
        if (loud < 1e-4f) return samples               // all silence: leave it alone
        val thr = max(0.002f, loud * 0.03f)

        val maxKeep = max(1, (maxPauseSec * 1000 / FRAME_MS).toInt())
        val endKeep = max(1, maxKeep / 2)
        val leadKeep = max(1, (LEAD_KEEP_SEC * 1000 / FRAME_MS).toInt())

        val out = FloatArray(samples.size)
        var o = 0
        var f = 0
        while (f < nFrames) {
            if (rms[f] >= thr) {
                val a = f * frame
                val b = min(samples.size, a + frame)
                System.arraycopy(samples, a, out, o, b - a); o += b - a
                f++
                continue
            }
            // a run of silent frames [f, g)
            var g = f
            while (g < nFrames && rms[g] < thr) g++
            val len = g - f
            val keep = when {
                f == 0 -> min(len, leadKeep)
                g == nFrames -> min(len, endKeep)
                else -> min(len, maxKeep)
            }
            val a = f * frame
            val b = min(samples.size, g * frame)
            if (keep >= len) {
                System.arraycopy(samples, a, out, o, b - a); o += b - a
            } else if (f == 0) {                          // leading: keep the part next to the speech
                val n = min(b - a, keep * frame)
                System.arraycopy(samples, b - n, out, o, n); o += n
            } else if (g == nFrames) {                    // trailing: keep the part next to the speech
                val n = min(b - a, keep * frame)
                System.arraycopy(samples, a, out, o, n); o += n
            } else {                                      // middle: keep half at each side
                val head = (keep / 2) * frame
                val tail = (keep - keep / 2) * frame
                System.arraycopy(samples, a, out, o, head); o += head
                System.arraycopy(samples, b - tail, out, o, tail); o += tail
            }
            f = g
        }
        return out.copyOf(o)
    }
}
