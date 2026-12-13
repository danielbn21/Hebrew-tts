package com.example.hebrewttslocal.tts

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pause control. The voices add their own silence at the start/end of every piece of audio (and
 * around punctuation), which makes the reader seem to stop and restart. Instead of trying to
 * shorten that silence, every piece is trimmed to just its speech and the app inserts exactly the
 * pause length the user chose.
 *
 * Pure JVM (no Android classes) so it can be tested on a desktop.
 */
object Pauses {
    private const val FRAME_MS = 10
    private const val LEAD_SEC = 0.02f      // natural attack kept before the first sound
    private const val TAIL_SEC = 0.08f      // natural decay kept after the last sound
    private const val FADE_SEC = 0.005f

    /**
     * Cuts the silence before the first and after the last sound. "Silence" is anything quieter
     * than about 4 % of the loud parts, so a faint hiss is cut too, not only digital zeros.
     * Returns an empty array when there is no sound at all.
     */
    fun trim(samples: FloatArray, rate: Int): FloatArray {
        if (samples.isEmpty()) return samples
        val frame = max(1, rate * FRAME_MS / 1000)
        val nFrames = (samples.size + frame - 1) / frame
        val rms = FloatArray(nFrames)
        for (f in 0 until nFrames) {
            val a = f * frame
            val b = min(samples.size, a + frame)
            var e = 0.0
            for (i in a until b) e += samples[i] * samples[i].toDouble()
            rms[f] = sqrt(e / (b - a)).toFloat()
        }
        val sorted = rms.copyOf().also { it.sort() }
        val loud = sorted[((sorted.size - 1) * 0.95f).toInt()]
        if (loud < 1e-4f) return FloatArray(0)
        val thr = max(0.003f, loud * 0.04f)

        var first = 0
        while (first < nFrames && rms[first] < thr) first++
        if (first >= nFrames) return FloatArray(0)
        var last = nFrames - 1
        while (last > first && rms[last] < thr) last--

        val start = max(0, first * frame - (LEAD_SEC * rate).toInt())
        val end = min(samples.size, (last + 1) * frame + (TAIL_SEC * rate).toInt())
        val out = samples.copyOfRange(start, end)

        val fade = min(out.size / 2, (FADE_SEC * rate).toInt())
        for (i in 0 until fade) {
            val g = i / fade.toFloat()
            if (start > 0) out[i] *= g
            if (end < samples.size) out[out.size - 1 - i] *= g
        }
        return out
    }
}

/** Collects speech and exact-length silences into one mono buffer. */
class AudioBuilder(private val rate: Int) {
    private var buf = FloatArray(rate * 8)
    private var n = 0
    private var trailing = 0          // samples of silence added at the very end
    private var hasSpeech = false

    private fun ensure(extra: Int) {
        if (n + extra > buf.size) buf = buf.copyOf(max(buf.size * 2, n + extra))
    }

    fun addSpeech(a: FloatArray) {
        if (a.isEmpty()) return
        ensure(a.size)
        System.arraycopy(a, 0, buf, n, a.size)
        n += a.size
        trailing = 0
        hasSpeech = true
    }

    /** Silence is never added before the first sound. */
    fun addSilence(sec: Float) {
        val k = (sec * rate).toInt()
        if (k <= 0 || !hasSpeech) return
        ensure(k)                     // the buffer is zero-filled beyond [n], so this is silence
        n += k
        trailing += k
    }

    /** Makes the silence at the end exactly [sec] long when it is shorter. */
    fun padTrailingTo(sec: Float) {
        val want = (sec * rate).toInt()
        if (hasSpeech && trailing < want) addSilence((want - trailing) / rate.toFloat())
    }

    val sizeSamples: Int get() = n

    /** 16-bit little-endian PCM. */
    fun toPcm(): ByteArray {
        val pcm = ByteArray(n * 2)
        var o = 0
        for (i in 0 until n) {
            val s = (buf[i] * 32767f).toInt().coerceIn(-32768, 32767)
            pcm[o++] = (s and 0xff).toByte()
            pcm[o++] = ((s shr 8) and 0xff).toByte()
        }
        return pcm
    }
}
