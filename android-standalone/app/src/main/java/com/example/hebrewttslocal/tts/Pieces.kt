package com.example.hebrewttslocal.tts

/** A stretch of speech and what ends it: nothing, a comma-like mark, or a sentence end. */
class Piece(val text: String, val kind: Int) {
    companion object {
        const val NONE = 0
        const val CLAUSE = 1
        const val SENTENCE = 2
    }
}

/** Cuts text or phonemes into [Piece]s at punctuation, so each can get its own pause. Pure JVM. */
object Pieces {
    private const val SENTENCE_MARKS = ".!?\u2026"
    private const val CLAUSE_MARKS = ",;:\u060c\u061b"
    private const val CLOSERS = ")]}\"'\u201d\u2019\u00bb"

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc", "e.g", "i.e", "no",
        "inc", "ltd", "co", "mt", "approx", "fig", "vol", "dept", "est",
    )

    private fun kindOf(c: Char) = when {
        SENTENCE_MARKS.indexOf(c) >= 0 -> Piece.SENTENCE
        CLAUSE_MARKS.indexOf(c) >= 0 -> Piece.CLAUSE
        else -> Piece.NONE
    }

    /**
     * Phonemes (Hebrew): every punctuation mark ends a piece. Numbers, times and dates were already
     * spelled out as words before this point, so a "." or "," here is real punctuation.
     */
    fun splitPhonemes(p: String): List<Piece> {
        val out = ArrayList<Piece>()
        val sb = StringBuilder()
        var i = 0
        while (i < p.length) {
            val k = kindOf(p[i])
            if (k == Piece.NONE) { sb.append(p[i]); i++; continue }
            var kind = k
            var j = i
            while (j < p.length && kindOf(p[j]) != Piece.NONE) { sb.append(p[j]); kind = maxOf(kind, kindOf(p[j])); j++ }
            out.add(Piece(sb.toString().trim(), kind))
            sb.setLength(0)
            i = j
        }
        if (sb.isNotBlank()) out.add(Piece(sb.toString().trim(), Piece.NONE))
        return out
    }

    /**
     * Plain text (English): a mark ends a piece only when it is followed by a space or the end, so
     * "3.5", "1,000" and "14:30" stay whole; common abbreviations ("Mr.", "e.g.") and initials
     * ("J. Smith") do not end a sentence.
     */
    fun splitText(t: String): List<Piece> {
        val out = ArrayList<Piece>()
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            val c = t[i]
            sb.append(c)
            val k = kindOf(c)
            if (k == Piece.NONE) { i++; continue }

            // swallow further marks and closing quotes: "?!", "...", ".”"
            var kind = k
            var j = i + 1
            while (j < t.length && (kindOf(t[j]) != Piece.NONE || CLOSERS.indexOf(t[j]) >= 0)) {
                sb.append(t[j]); kind = maxOf(kind, kindOf(t[j])); j++
            }
            val atEnd = j >= t.length || t[j].isWhitespace()
            if (atEnd && !(c == '.' && j == i + 1 && isAbbreviation(sb.toString()))) {
                out.add(Piece(sb.toString().trim(), kind))
                sb.setLength(0)
            }
            i = j
        }
        if (sb.isNotBlank()) out.add(Piece(sb.toString().trim(), Piece.NONE))
        return out
    }

    /** True when the text so far ends in "word." where the word is an abbreviation or a single initial. */
    private fun isAbbreviation(sofar: String): Boolean {
        val word = sofar.dropLast(1).trimEnd().substringAfterLast(' ').trim('(', '"', '\'', '\u201c', '\u2018')
        if (word.isEmpty()) return false
        if (word.length == 1 && word[0].isUpperCase()) return true       // initials: "J. Smith"
        return word.lowercase() in ABBREVIATIONS
    }
}
