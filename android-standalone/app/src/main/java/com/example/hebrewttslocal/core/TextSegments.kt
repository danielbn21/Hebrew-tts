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

/** One unit of work for the speech pipeline: some text, and whether a paragraph break follows it. */
data class SpeechJob(val text: String, val paragraphEnd: Boolean)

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

    /**
     * Character budget of the first chunks of a request; the last value is used from then on.
     * Speech starts after the FIRST chunk is made, so it is small; each next chunk may be a bit
     * longer because the previous one is playing while it is made.
     */
    val RAMP = intArrayOf(70, 120, 200, 300)

    /** Never cut a first chunk at a comma earlier than this (a 4-letter "Yes," would sound choppy). */
    private const val MIN_HEAD = 25

    /**
     * Turns a whole request into jobs: paragraphs -> sentences -> chunks sized by [ramp].
     * A job is flagged [SpeechJob.paragraphEnd] when it ends a paragraph that is followed by another
     * one, so the paragraph pause is only added between paragraphs (never after the last one).
     */
    fun plan(text: String, ramp: IntArray = RAMP): List<SpeechJob> {
        val paragraphs = text.trim().split(PARA).map { it.trim() }.filter { it.isNotEmpty() }
        val jobs = ArrayList<SpeechJob>()
        for ((pi, para) in paragraphs.withIndex()) {
            val queue = java.util.ArrayDeque(atoms(para, ramp.last()))
            val current = StringBuilder()

            fun flush(paragraphEnd: Boolean) {
                if (current.isEmpty()) return
                jobs.add(SpeechJob(current.toString(), paragraphEnd))
                current.setLength(0)
            }

            while (queue.isNotEmpty()) {
                var atom = queue.removeFirst()
                val budget = ramp[minOf(jobs.size, ramp.lastIndex)]

                // The very first chunk decides when speech starts: if the first sentence is long,
                // speak only its leading clause(s) first.
                if (jobs.isEmpty() && current.isEmpty() && atom.length > budget * 3 / 2) {
                    val cut = clauseCut(atom, budget * 3 / 2)
                    if (cut > 0) {
                        queue.addFirst(atom.substring(cut).trim())
                        atom = atom.substring(0, cut).trim()
                    }
                }
                // Flush when the next sentence no longer fits. But a chunk less than half full takes it
                // anyway (up to 1.5x the budget, never above the largest budget): a tiny chunk would give
                // the next one almost no audio to hide behind.
                val cap = minOf(budget * 3 / 2, ramp.last())
                val joined = current.length + 1 + atom.length
                if (current.isNotEmpty() &&
                    (joined > cap || (joined > budget && current.length >= budget / 2))
                ) flush(false)
                if (current.isNotEmpty()) current.append(' ')
                current.append(atom)
            }
            flush(pi < paragraphs.lastIndex)
        }
        return jobs
    }

    /** Sentences; a sentence longer than [maxChars] is cut at clauses, and only then at a space. */
    private fun atoms(para: String, maxChars: Int): List<String> {
        val out = ArrayList<String>()
        for (s in para.split(SENTENCE)) {
            val sentence = s.trim()
            if (sentence.isEmpty()) continue
            if (sentence.length <= maxChars) { out.add(sentence); continue }
            var current = ""
            for (clause in sentence.split(CLAUSE)) {
                var c = clause
                if (current.isNotEmpty() && current.length + 1 + c.length > maxChars) {
                    out.add(current); current = ""
                }
                while (c.length > maxChars) {
                    var cut = c.lastIndexOf(' ', maxChars - 1)
                    if (cut <= 0) cut = maxChars
                    out.add(c.substring(0, cut).trim())
                    c = c.substring(cut).trim()
                }
                current = if (current.isEmpty()) c else "$current $c"
            }
            if (current.isNotEmpty()) out.add(current)
        }
        return out
    }

    /** Index where [s] can be cut after a clause mark so the head is at most [limit] long; -1 if none. */
    private fun clauseCut(s: String, limit: Int): Int {
        var best = -1
        for (m in CLAUSE.findAll(s)) {
            if (m.range.first > limit) break
            best = m.range.first
        }
        return if (best >= MIN_HEAD) best else -1
    }
}
