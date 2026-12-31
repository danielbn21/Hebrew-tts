package com.example.hebrewttslocal.tts

/** The parts of the LFM3 path that need no Android. */
object Lfm3Text {
    /** Same text as the model's own "tts" chat template. */
    fun prompt(text: String, lang: String, voice: String): String {
        val name = if (lang == "he") "Hebrew" else "American English"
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
