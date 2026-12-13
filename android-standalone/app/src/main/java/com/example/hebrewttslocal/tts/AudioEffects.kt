package com.example.hebrewttslocal.tts

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Changes speed and pitch of mono 16-bit PCM on the phone.
 *
 *  - speed (rate): WSOLA time-stretch, changes duration without changing pitch
 *  - pitch: resampling (changes pitch and duration), followed by a time-stretch
 *    that puts the duration back to what the requested speed asks for
 *
 * rate  1.0 = normal, 2.0 = twice as fast
 * pitch 1.0 = normal, 1.2 = higher, 0.8 = lower
 */
object AudioEffects {

    fun process(pcm: ByteArray, sampleRate: Int, rate: Float, pitch: Float): ByteArray {
        val noRate = abs(rate - 1f) < 0.01f
        val noPitch = abs(pitch - 1f) < 0.01f
        if (noRate && noPitch) return pcm

        var samples = toShorts(pcm)
        var tempo = rate
        if (!noPitch) {
            samples = resample(samples, pitch)   // pitch x p, duration / p
            tempo = rate / pitch                 // stretch so total duration is / rate
        }
        if (abs(tempo - 1f) >= 0.01f) samples = stretch(samples, sampleRate, tempo)
        return toBytes(samples)
    }

    private fun toShorts(pcm: ByteArray): ShortArray {
        val out = ShortArray(pcm.size / 2)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }

    private fun toBytes(x: ShortArray): ByteArray {
        val buf = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.asShortBuffer().put(x)
        return buf.array()
    }

    /** Plays the samples `factor` times faster (linear interpolation). */
    private fun resample(x: ShortArray, factor: Float): ShortArray {
        if (x.isEmpty()) return x
        val outLen = (x.size / factor).toInt()
        val out = ShortArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * factor
            val i0 = minOf(pos.toInt(), x.size - 1)
            val frac = pos - i0
            val a = x[i0].toInt()
            val b = if (i0 + 1 < x.size) x[i0 + 1].toInt() else a
            out[i] = (a + (b - a) * frac).roundToInt().toShort()
        }
        return out
    }

    /** WSOLA time-stretch. tempo > 1 is faster/shorter, tempo < 1 is slower/longer. */
    private fun stretch(x: ShortArray, sampleRate: Int, tempo: Float): ShortArray {
        val n = ((sampleRate * 0.025).toInt() / 2) * 2   // 25 ms frame, even length
        val hs = n / 2                                    // synthesis hop (50% overlap)
        val seek = (sampleRate * 0.012).toInt()           // +/- 12 ms search window
        if (n < 8 || x.size < n * 2) return x

        val win = FloatArray(n) { (0.5 - 0.5 * cos(2.0 * PI * it / n)).toFloat() }
        val outLen = (x.size / tempo).toInt() + n
        val out = FloatArray(outLen)
        val norm = FloatArray(outLen)
        val ha = hs * tempo                               // ideal analysis hop

        var prevStart = 0
        var k = 0
        while (true) {
            val ideal = (k * ha).toInt()
            if (ideal + n > x.size) break

            var start = ideal
            if (k > 0) {
                // Pick the start (near `ideal`) whose beginning best matches how the
                // previous frame would naturally have continued.
                val ref = prevStart + hs
                val lo = maxOf(0, ideal - seek)
                val hi = minOf(x.size - n, ideal + seek)
                var best = Float.NEGATIVE_INFINITY
                start = ideal.coerceIn(lo, hi)
                var cand = lo
                while (cand <= hi) {
                    var corr = 0f
                    var energy = 0f
                    var i = 0
                    while (i < hs) {
                        val c = x[cand + i].toInt()
                        corr += (x[ref + i].toInt() * c).toFloat()
                        energy += (c * c).toFloat()
                        i += 2
                    }
                    val score = corr / sqrt(energy + 1f)
                    if (score > best) {
                        best = score
                        start = cand
                    }
                    cand++
                }
            }

            val outPos = k * hs
            for (i in 0 until n) {
                val o = outPos + i
                if (o >= outLen) break
                out[o] += x[start + i] * win[i]
                norm[o] += win[i]
            }
            prevStart = start
            k++
        }

        val used = (((k - 1) * hs + n).coerceAtLeast(0)).coerceAtMost(outLen)
        val result = ShortArray(used)
        for (i in 0 until used) {
            val v = if (norm[i] > 1e-3f) out[i] / norm[i] else out[i]
            result[i] = v.roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return result
    }
}
