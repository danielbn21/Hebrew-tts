package com.example.hebrewttslocal.tts

/** The parts of the LFM3 path that need no Android. */
object Lfm3Text {
    /** Same text as the model's own "tts" chat template. */
    fun prompt(text: String, lang: String, voice: String): String {
        val name = when (lang) { "he" -> "Hebrew"; "en-gb" -> "British English"; else -> "American English" }
        val v = if (voice == "male") "male" else "female"
        // the text is user content: it must not be able to open or close chat turns
        val safe = text.replace("<|", "< |")
        return "<|startoftext|><|im_start|>system\nPerform TTS in $name using a $v voice.<|im_end|>\n" +
            "<|im_start|>user\n$safe<|im_end|>\n<|im_start|>assistant\n<|audio_start|>"
    }

    /** Stops a model that never ends its speech. One frame is 80 ms. */
    fun maxFrames(text: String) = (60 + text.length * 3).coerceAtMost(1000)
}

/** Linear resampling of a stream, with no clicks where two blocks meet. */
class StreamResampler(private val from: Int, private val to: Int) {
    private var pos = 0.0          // next output position, relative to the current block
    private var last = 0f          // final sample of the previous block (index -1)

    fun process(x: FloatArray): FloatArray {
        if (x.isEmpty()) return x
        val step = from.toDouble() / to
        val out = FloatArray(((x.size - pos) / step).toInt() + 2)
        var n = 0
        while (pos <= x.size - 1) {
            val i = Math.floor(pos).toInt()
            val f = (pos - i).toFloat()
            val a = if (i < 0) last else x[i]
            val b = x[minOf(i + 1, x.size - 1)]
            out[n++] = a + (b - a) * f
            pos += step
        }
        pos -= x.size
        last = x[x.size - 1]
        return out.copyOf(n)
    }
}

fun floatsToPcm(x: FloatArray): ByteArray {
    val pcm = ByteArray(x.size * 2)
    for (i in x.indices) {
        val s = (x[i] * 32767f).toInt().coerceIn(-32768, 32767)
        pcm[2 * i] = (s and 0xff).toByte()
        pcm[2 * i + 1] = ((s shr 8) and 0xff).toByte()
    }
    return pcm
}

/**
 * Holds audio back while the phone generates slower than it plays, so a sentence does not stutter.
 * [estSeconds] is the expected length of the speech (better too long than too short).
 */
class Pacer(private val estSeconds: Double, private val bytesPerSecond: Int, private val clockMs: () -> Long) {
    private val held = java.io.ByteArrayOutputStream()
    private var start = -1L
    private var firstBytes = 0
    private var open = false

    /** Returns what can be played now (often nothing). */
    fun add(pcm: ByteArray): ByteArray {
        if (open) return pcm
        if (start < 0) { start = clockMs(); firstBytes = pcm.size }   // the first frame includes warm-up
        held.write(pcm, 0, pcm.size)
        val measured = (held.size() - firstBytes).toDouble() / bytesPerSecond
        if (measured < 0.8) return ByteArray(0)
        val slowness = (clockMs() - start) / 1000.0 / measured * 1.1   // above 1: slower than playback
        if (slowness > 1.5) return ByteArray(0)                        // far too slow: wait for the whole sentence
        val needed = 0.4 + if (slowness > 1) estSeconds * (1 - 1 / slowness) else 0.0
        if (held.size().toDouble() / bytesPerSecond < needed) return ByteArray(0)
        return finish()
    }

    /** Everything still held. */
    fun finish(): ByteArray {
        open = true
        return held.toByteArray().also { held.reset() }
    }
}

private val SENTENCE_END = Regex("(?<=[.!?…])\\s+")
fun lfmSentences(text: String) = text.split(SENTENCE_END).filter { s -> s.any { it.isLetterOrDigit() } }

/** Threads for the model: the fast cores only, because one slow core holds back all the others. */
fun fastCores(maxFreqs: List<Long>): Int {
    val slowest = maxFreqs.minOrNull() ?: return 4
    val fast = maxFreqs.count { it > slowest }
    return (if (fast == 0) maxFreqs.size / 2 else fast).coerceIn(2, 4)
}
