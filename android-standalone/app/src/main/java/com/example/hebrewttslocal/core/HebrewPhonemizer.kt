package com.example.hebrewttslocal.core

/**
 * Port of phonikud.hebrew (rule based letter -> phoneme transducer) and
 * phonikud.phonemize.Phonemizer with the options the Docker server uses:
 * preserve_punctuation, preserve_stress, use_expander, use_post_normalize,
 * predict_stress, predict_vocal_shva, stress_placement="vowel", schema="modern".
 */
object HebrewPhonemizer {
    private const val SHVA = '\u05b0'
    private const val SIN = '\u05c2'
    private const val PATAH = '\u05b7'
    private const val KAMATZ = '\u05b8'
    private const val HATAF_KAMATZ = '\u05b3'
    private const val DAGESH = '\u05bc'
    private const val HOLAM = '\u05b9'
    private const val HIRIK = '\u05b4'
    private const val KUBUTS = '\u05bb'
    private const val TSERE = '\u05b5'
    private const val SEGOL = '\u05b6'

    private const val VAV = "\u05d5"
    private val PATAH_LIKE = Regex("[\\u05b7-\\u05b8]")
    private val PATAH_KAMATZ = Regex("[\\u05b7\\u05b8]")
    private val HYPER = Regex("\\[(.+?)\\]\\(/(.+?)/\\)")

    /** Hebrew text (ideally with nikud) -> phoneme string that the Hebrew Piper voice expects. */
    fun phonemize(input: String): String {
        var text = normalizeHebrew(input)
        text = Expander.expandText(text)

        val original = text
        text = Lexicon.HE_PATTERN.replace(text) { m ->
            try {
                hebrewWord(m.value, m.range.first, original)
            } catch (e: Exception) {
                ""   // never let one odd word take the whole sentence down
            }
        }

        // "[word](/ipa/)" hints -> the ipa part
        text = HYPER.replace(text) { m ->
            val p = m.groupValues[2]
            p.forEach { Lexicon.ADDITIONAL_PHONEMES.add(it.toString()) }
            p
        }
        return postClean(text)
    }

    private fun hebrewWord(word0: String, start: Int, original: String): String {
        if (start > 0 && original[start - 1] == '[') return word0
        var word = word0
        // NOTE: upstream calls mark_vocal_shva(word) but throws the result away, so it has
        // no effect. We reproduce that (the Phonikud model predicts the vocal shva itself).
        if (Lexicon.HATAMA !in word) word = addMilraHatama(word)
        val letters = sortHatama(getLetters(word))
        var ph = phonemizeLetters(letters).joinToString("")
        ph = postNormalize(ph)
        for ((k, v) in PhonikudData.MODERN_SCHEMA) ph = ph.replace(k, v)
        return ph
    }

    private fun phonemizeLetters(letters: List<Letter>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < letters.size) {
            val cur = letters[i]
            val prev = if (i > 0) letters[i - 1] else null
            val next = if (i + 1 < letters.size) letters[i + 1] else null
            val (ph, skip) = letterToPhonemes(cur, prev, next)
            out.addAll(ph)
            i += skip + 1
        }
        return out
    }

    private fun handleYud(cur: Letter, prev: Letter?, next: Letter?): Boolean =
        next != null &&
            cur.diac.isEmpty() &&
            prev != null &&
            (prev.char + prev.diac) != "\u05d0\u05b5" &&
            !(next.char == VAV && next.diac.isNotEmpty() && SHVA !in next.diac)

    private class Vav(val ph: List<String>, val skipCons: Boolean, val skipDiac: Boolean, val skipOffset: Int)

    private fun handleVav(cur: Letter, prev: Letter?, next: Letter?): Vav {
        if (prev != null && SHVA in prev.diac && HOLAM in cur.diac) return Vav(listOf("vo"), true, true, 0)

        if (next != null && next.char == VAV) {
            val diac = cur.diac + next.diac
            if (HOLAM in diac) return Vav(listOf("vo"), true, true, 1)
            if (cur.diac == next.diac) return Vav(listOf("vu"), true, true, 1)
            if (HIRIK in cur.diac) return Vav(listOf("vi"), true, true, 0)
            if (SHVA in cur.diac && next.diac.isEmpty()) return Vav(listOf("v"), true, true, 0)
            if (KAMATZ in cur.diac || PATAH in cur.diac) return Vav(listOf("va"), true, true, 0)
            if (TSERE in cur.diac || SEGOL in cur.diac) return Vav(listOf("ve"), true, true, 0)
            return Vav(emptyList(), false, false, 0)
        }

        if (PATAH_LIKE.containsMatchIn(cur.diac)) return Vav(listOf("va"), true, true, 0)
        if (TSERE in cur.diac || SEGOL in cur.diac) return Vav(listOf("ve"), true, true, 0)
        if (HOLAM in cur.diac) return Vav(listOf("o"), true, true, 0)
        if (KUBUTS in cur.diac || DAGESH in cur.diac) return Vav(listOf("u"), true, true, 0)
        if (SHVA in cur.diac && prev == null) return Vav(listOf("ve"), true, true, 0)
        if (HIRIK in cur.diac) return Vav(listOf("vi"), true, true, 0)
        if (next != null && cur.diac.isEmpty()) return Vav(emptyList(), true, true, 0)
        return Vav(listOf("v"), true, true, 0)
    }

    private fun letterToPhonemes(cur: Letter, prev: Letter?, next: Letter?): Pair<List<String>, Int> {
        var ph = mutableListOf<String>()
        var skipDiacritics = false
        var skipConsonants = false
        var skipOffset = 0

        if (Lexicon.NIKUD_HASER in cur.allDiac) {
            skipConsonants = true
            skipDiacritics = true
        } else if (cur.char == "\u05d0" && cur.diac.isEmpty() && prev != null) {
            if (next != null && next.char != VAV) skipConsonants = true
        } else if (cur.char == "\u05d9" && handleYud(cur, prev, next)) {
            skipConsonants = true
        } else if (cur.char == "\u05e9" && SIN in cur.diac) {
            if (next != null && next.char == "\u05e9" && next.diac.isEmpty() &&
                PATAH_KAMATZ.containsMatchIn(cur.diac)
            ) {
                ph.add("sa")
                skipConsonants = true
                skipDiacritics = true
                skipOffset += 1
            } else {
                ph.add("s")
                skipConsonants = true
            }
        } else if (cur.char == "\u05e9" && cur.diac.isEmpty() && prev != null && SIN in prev.diac) {
            ph.add("s")
            skipConsonants = true
        } else if (next == null && cur.char == "\u05d7" && PATAH in cur.diac) {
            ph.add("ax"); skipDiacritics = true; skipConsonants = true
        } else if (next == null && cur.char == "\u05d4" && PATAH in cur.diac) {
            ph.add("ah"); skipDiacritics = true; skipConsonants = true
        } else if (next == null && cur.char == "\u05e2" && PATAH in cur.diac) {
            ph.add("a"); skipDiacritics = true; skipConsonants = true
        }

        if ('\'' in cur.diac && cur.char in PhonikudData.GERESH_PHONEMES) {
            if (cur.char == "\u05ea") {
                ph.add(PhonikudData.GERESH_PHONEMES[cur.char] ?: "")
                skipDiacritics = true
                skipConsonants = true
            } else {
                ph.add(PhonikudData.GERESH_PHONEMES[cur.char] ?: "")
                skipConsonants = true
            }
        } else if (DAGESH in cur.diac && (cur.char + DAGESH) in PhonikudData.LETTERS_PHONEMES) {
            ph.add(PhonikudData.LETTERS_PHONEMES[cur.char + DAGESH] ?: "")
            skipConsonants = true
        } else if (cur.char == VAV && Lexicon.NIKUD_HASER !in cur.allDiac) {
            val v = handleVav(cur, prev, next)
            ph.addAll(v.ph)
            skipConsonants = v.skipCons
            skipDiacritics = v.skipDiac
            skipOffset += v.skipOffset
        }

        if (!skipConsonants) ph.add(PhonikudData.LETTERS_PHONEMES[cur.char] ?: "")

        if (KAMATZ in cur.diac && next != null && HATAF_KAMATZ in next.diac) {
            ph.add("o")
            skipDiacritics = true
        }

        val nikud: List<String> = when {
            !skipDiacritics -> cur.allDiac.map { PhonikudData.NIKUD_PHONEMES[it.toString()] ?: "" }
            Lexicon.HATAMA in cur.allDiac -> listOf(Lexicon.STRESS)
            else -> emptyList()
        }
        ph.addAll(nikud)

        ph = sortStress(ph).toMutableList()
        ph = ph.filter { p -> p.all { it.toString() in Lexicon.SET_PHONEMES } }.toMutableList()
        ph = ph.filter { it.isNotEmpty() }.toMutableList()
        return ph to skipOffset
    }
}
