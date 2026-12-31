package com.example.hebrewttslocal.core

/** A run of text in a single language ("he" or "en"). */
data class Segment(val text: String, val lang: String)

/**
 * Port of split_segments() from hebrew_wyoming_tts.py: Hebrew letters start a Hebrew
 * segment, ASCII letters an English one; digits, spaces and punctuation stay with whichever
 * language is currently active.
 */
fun splitSegments(text: String): List<Segment> {
    val segments = mutableListOf<Segment>()
    val current = StringBuilder()
    var currentLang: String? = null

    for (ch in text) {
        val lang = when {
            ch in '\u0590'..'\u05FF' -> "he"
            ch.code < 128 && ch.isLetter() -> "en"
            else -> currentLang ?: "en"
        }
        if (lang != currentLang && currentLang != null) {
            val seg = current.toString().trim()
            if (seg.isNotEmpty()) segments.add(Segment(seg, currentLang))
            current.setLength(0)
        }
        currentLang = lang
        current.append(ch)
    }
    if (current.isNotEmpty()) {
        val seg = current.toString().trim()
        if (seg.isNotEmpty()) segments.add(Segment(seg, currentLang ?: "en"))
    }
    return segments
}

/** Linear-interpolation resampler (same as np.interp(linspace(...)) in the server). */
fun resample(samples: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
    if (srcRate == dstRate || samples.size < 2) return samples
    val n = Math.round(samples.size.toDouble() * dstRate / srcRate).toInt()
    if (n < 2) return FloatArray(0)
    val out = FloatArray(n)
    val step = (samples.size - 1).toDouble() / (n - 1)
    for (i in 0 until n) {
        val pos = i * step
        val i0 = pos.toInt().coerceAtMost(samples.size - 2)
        val frac = (pos - i0).toFloat()
        out[i] = samples[i0] + (samples[i0 + 1] - samples[i0]) * frac
    }
    return out
}

/**
 * Splits long text into sentence-sized pieces so the first audio starts quickly:
 * paragraphs, then sentences, then clauses, and only as a last resort a cut at a space.
 */
object Chunker {
    private val PARA = Regex("\\n\\s*\\n")
    private val SENTENCE = Regex("(?<=[.!?\\u061f\\u3002\\n])\\s+")
    private val CLAUSE = Regex("(?<=[,;:\\u060c])\\s+")

    fun split(text: String, maxChars: Int = 300): List<String> {
        val chunks = mutableListOf<String>()
        for (para in text.trim().split(PARA)) {
            val p = para.trim()
            if (p.isEmpty()) continue
            var current = ""
            for (s in p.split(SENTENCE)) {
                val sentence = s.trim()
                if (sentence.isEmpty()) continue
                if (current.length + sentence.length <= maxChars) {
                    current = if (current.isEmpty()) sentence else "$current $sentence"
                } else {
                    if (current.isNotEmpty()) chunks.add(current.trim())
                    if (sentence.length > maxChars) {
                        current = ""
                        for (clause in sentence.split(CLAUSE)) {
                            var c = clause
                            if (current.length + c.length <= maxChars) {
                                current = if (current.isEmpty()) c else "$current $c"
                            } else {
                                if (current.isNotEmpty()) chunks.add(current.trim())
                                while (c.length > maxChars) {
                                    var cut = c.lastIndexOf(' ', maxChars - 1)
                                    if (cut <= 0) cut = maxChars
                                    chunks.add(c.substring(0, cut).trim())
                                    c = c.substring(cut).trim()
                                }
                                current = c
                            }
                        }
                    } else {
                        current = sentence
                    }
                }
            }
            if (current.isNotEmpty()) chunks.add(current.trim())
        }
        return chunks.filter { it.isNotBlank() }
    }
}
