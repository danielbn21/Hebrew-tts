package com.example.hebrewttslocal.core

import java.text.Normalizer

/**
 * Kotlin port of the helpers in the `phonikud` Python package (utils.py, lexicon.py,
 * variants.py, syllables.py). Pure JVM code: no Android classes, so it can be unit-tested
 * on a desktop JVM against the Python reference.
 */
object Lexicon {
    const val VOCAL_SHVA = '\u05bd'      // meteg
    const val HATAMA = '\u05ab'          // ole (stress)
    const val PREFIX = '|'
    const val NIKUD_HASER = '\u05af'
    const val STRESS = "\u02c8"

    val ENHANCED: Set<Char> = setOf(HATAMA, PREFIX, VOCAL_SHVA)

    // Same character classes as upstream: letters + nikud + ole/meteg/masora/"|"/'  and "
    val HE_PATTERN = Regex("[\\u05b0-\\u05ea\\u05bd\\u05ab|\\u05af'\"]+")
    val HE_NIKUD_PATTERN = Regex("[\\u05b0-\\u05c7\\u05bd\\u05ab|\\u05af']")
    val PUNCTUATION: Set<Char> = setOf('.', ',', '!', '?', ' ')

    /** Mirrors lexicon.SET_PHONEMES. Membership is tested per *character*, like upstream. */
    val SET_PHONEMES: Set<String> = buildSet {
        addAll(PhonikudData.NIKUD_PHONEMES.values)
        addAll(PhonikudData.LETTERS_PHONEMES.values)
        addAll(PhonikudData.GERESH_PHONEMES.values)
        addAll(PhonikudData.MODERN_SCHEMA.map { it.second })
        addAll(PhonikudData.SPECIAL_PHONEMES)
    }

    /** Phonemes learned from "[word](/ipa/)" hints in the text (upstream: ADDITIONAL_PHONEMES). */
    val ADDITIONAL_PHONEMES: MutableSet<String> = mutableSetOf()
}

private val SORT_MARKS = Regex("(\\p{L})(\\p{M}+)")

/** phonikud.normalize: NFD, sort the marks after each letter, unify geresh/makaf. */
fun normalizeHebrew(text: String): String {
    var t = Normalizer.normalize(text, Normalizer.Form.NFD)
    t = SORT_MARKS.replace(t) { m ->
        val cps = m.groupValues[2].codePoints().sorted().toArray()
        m.groupValues[1] + String(cps, 0, cps.size)
    }
    t = t.replace("\u05f4", "\"").replace("\u05f3", "'")   // NORMALIZE_PATTERNS
    t = t.replace("\u05f3", "'").replace("\u05be", "-")     // DEDUPLICATE
    return t
}

fun removeNikud(text: String): String = Lexicon.HE_NIKUD_PATTERN.replace(text, "")

class Letter(char: String, diac: String) {
    val char: String = normalizeHebrew(char)
    var allDiac: String = normalizeHebrew(diac)
    /** Computed once, exactly like upstream (it is NOT refreshed when allDiac changes). */
    val diac: String = allDiac.filter { it !in Lexicon.ENHANCED }

    override fun toString(): String = char + allDiac
}

private val LETTERS_RE = Regex("(\\p{L})([\\p{M}'|]*)")

fun getLetters(word: String): List<Letter> =
    LETTERS_RE.findAll(word).map { Letter(it.groupValues[1], it.groupValues[2]) }.toList()

fun postNormalize(phonemes: String): String =
    phonemes.split(" ").joinToString(" ") { w0 ->
        var w = w0
        w = w.replace(Regex("\u0294$"), "")
        w = w.replace(Regex("h$"), "")
        w = w.replace(Regex("\u02c8h$"), "")
        w = w.replace(Regex("ij$"), "i")
        w
    }

fun postClean(phonemes: String): String {
    val sb = StringBuilder()
    for (c in phonemes) {
        val s = c.toString()
        when {
            c == '-' -> sb.append(' ')
            s in Lexicon.SET_PHONEMES || s in Lexicon.ADDITIONAL_PHONEMES ||
                c == ' ' || c in Lexicon.PUNCTUATION -> sb.append(c)
        }
    }
    return sb.toString()
}

/** utils.sort_stress with placement="vowel" (the only mode the server uses). */
fun sortStress(phonemes: List<String>): List<String> {
    val joined = phonemes.joinToString("")
    if (Lexicon.STRESS !in joined) return phonemes
    if (joined.none { it in "aeiou" }) return phonemes
    val out = phonemes.filter { it != Lexicon.STRESS }.toMutableList()
    for (i in out.indices) {
        val p = out[i]
        for (j in p.indices) {
            if (p[j] in "aeiou") {
                out[i] = p.substring(0, j) + Lexicon.STRESS + p.substring(j)
                return out
            }
        }
    }
    return out
}

fun sortHatama(letters: List<Letter>): List<Letter> {
    for (i in 0 until letters.size - 1) {
        val diacs = letters[i].allDiac.toMutableList()
        if (Lexicon.HATAMA in diacs && Lexicon.NIKUD_HASER in diacs) {
            diacs.remove(Lexicon.HATAMA)
            letters[i].allDiac = diacs.joinToString("")
            letters[i + 1].allDiac += Lexicon.HATAMA
        }
    }
    return letters
}

// ---------------------------------------------------------------- syllables

private val VOWEL_DIACS: Set<Char> =
    ((0x05B1..0x05BB).map { it.toChar() } + '\u05c7' + '\u05bd').toSet()
private const val SHVA = '\u05b0'

private fun hasVowelDiacs(s: String): Boolean {
    if (s == "\u05d5\u05bc") return true          // vav + dagesh (shuruk)
    return s.any { it in VOWEL_DIACS }
}

fun getSyllables(word: String): MutableList<String> {
    val letters = getLetters(word)
    val syllables = mutableListOf<String>()
    var cur = ""
    var vowelState = false
    var i = 0
    while (i < letters.size) {
        val letter = letters[i]
        val hasVowel = hasVowelDiacs(letter.toString()) || (i == 0 && SHVA in letter.allDiac)
        val vav1 = i + 2 < letters.size && letters[i + 2].char == "\u05d5"
        val vav2 = i + 3 < letters.size && letters[i + 3].char == "\u05d5"

        if (hasVowel) {
            if (vowelState) {
                syllables.add(cur)
                cur = letter.toString()
            } else {
                cur += letter.toString()
            }
            vowelState = true
        } else {
            cur += letter.toString()
        }
        i += 1

        if (vav1 && vav2) {
            if (cur.isNotEmpty()) {
                syllables.add(cur + letters[i].toString())
                cur = ""
            }
            cur = letters[i + 1].toString() + letters[i + 2].toString()
            i += 3
            vowelState = true
        } else if (vav1 && letters[i + 1].diac.isNotEmpty()) {
            if (cur.isNotEmpty()) {
                syllables.add(cur)
                cur = ""
            }
            vowelState = false
        }
    }
    if (cur.isNotEmpty()) syllables.add(cur)
    return syllables
}

/** utils.add_milra_hatama: put the stress mark on the last syllable (milra). */
fun addMilraHatama(word: String): String {
    val syllables = getSyllables(word)
    if (syllables.isEmpty()) return word
    val idx = if (syllables.size == 1) 0 else syllables.size - 1
    val letters = getLetters(syllables[idx])
    if (letters.isEmpty()) return word
    letters[0].allDiac += Lexicon.HATAMA
    syllables[idx] = letters.joinToString("") { it.toString() }
    return syllables.joinToString("")
}
