package com.example.hebrewttslocal.core

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.text.Normalizer

/**
 * Port of phonikud.expander: dates, times and numbers become spoken Hebrew words (with nikud),
 * then the pronunciation dictionary is applied. Runs *before* phonemization.
 */
object Expander {
    private val WS = Regex("[\\s\\u00a0\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]+")

    fun expandText(text: String): String {
        val words = text.split(WS).filter { it.isNotEmpty() }.map { src ->
            try {
                var w = dateToWord(src)
                if (w == src) w = timeToWord(w)
                if (w == src) w = numToWord(w)
                w
            } catch (e: Exception) {
                src
            }
        }
        return HebrewDictionary.expandText(words.joinToString(" "))
    }

    // ------------------------------------------------------------------ dates

    private val DATE_FORMATS: List<Regex> = run {
        val seps = listOf("-", ".", "/")
        val orders = listOf(
            listOf("(\\d{4})", "(\\d{1,2})", "(\\d{1,2})"),   // Y m d  -> groups: y, m, d
            listOf("(\\d{1,2})", "(\\d{1,2})", "(\\d{4})"),   // d m Y
        )
        orders.flatMap { o -> seps.map { s -> Regex("^" + o.joinToString(Regex.escape(s)) + "$") } }
    }

    fun dateToWord(word: String): String {
        for ((idx, re) in DATE_FORMATS.withIndex()) {
            val m = re.matchEntire(word) ?: continue
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); val c = m.groupValues[3].toInt()
            val (y, mo, d) = if (idx < 3) Triple(a, b, c) else Triple(c, b, a)
            if (y < 1 || mo !in 1..12 || d < 1 || d > java.time.YearMonth.of(y, mo).lengthOfMonth()) continue
            val month = PhonikudData.MONTHS[mo - 1]
            val day = numToWord(d.toString())
            val year = numToWord(y.toString())
            return "$day ${PhonikudData.DATE_IN_MONTH}$month $year"
        }
        return word
    }

    // ------------------------------------------------------------------ times

    private val TIME_RE = Regex("(\\d{1,2})([apm]{2})|(\\d{1,2}):(\\d{2})")
    private val HHMM = Regex("^(\\d{1,2}):(\\d{2})")
    private val AMPM = Regex("^(\\d{1,2})([apm]{2})")

    fun timeToWord(text: String): String = TIME_RE.replace(text) { m ->
        val s = m.value.lowercase().trim()
        HHMM.find(s)?.let { return@replace convertToWord(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        AMPM.find(s)?.let {
            var h = it.groupValues[1].toInt()
            when (it.groupValues[2]) {
                "am" -> if (h == 12) h = 0
                "pm" -> if (h != 12) h += 12
            }
            return@replace convertToWord(h, 0)
        }
        m.value
    }

    private fun convertToWord(h0: Int, m: Int): String {
        var h = h0
        val hours = PhonikudData.TIME_HOURS
        if (h == 0) h = 12 else if (h > 12) h -= 12
        val and = PhonikudData.TIME_AND
        val minutes = PhonikudData.TIME_MINUTES
        // IndexOutOfBounds for impossible times (e.g. 25:99) is caught by expandText -> text left as is
        return when {
            m == 0 -> hours[h]
            m in 1..9 -> {
                val mw = if (m == 2) PhonikudData.TIME_SHTEY else hours[m]
                "${hours[h]} $and$mw $minutes"
            }
            m in 10..19 -> "${hours[h]} $and${PhonikudData.TIME_TEENS[m - 10]} $minutes"
            else -> {
                val tensPart = "$and${PhonikudData.TIME_TENS[m / 10]}"
                val unitsPart = if (m % 10 != 0) "$and${hours[m % 10]}" else ""
                "${hours[h]} $tensPart $unitsPart $minutes".trim()
            }
        }
    }

    // ---------------------------------------------------------------- numbers

    private val NUM_RE = Regex("[^\\d\\-]?-?\\d+(?:[\\.,]\\d+)?[^\\d]?")

    fun numToWord(text: String): String = NUM_RE.replace(text) { m -> replaceNumber(m.value) }

    private fun replaceNumber(matched: String): String {
        var num = matched
        var prefix = ""
        var suffix = ""
        if (!num.startsWith("-") && !num[0].isDigit()) { prefix = num.substring(0, 1); num = num.substring(1) }
        if (!num.last().isDigit()) { suffix = num.last().toString(); num = num.dropLast(1) }
        val words = HebrewNumbers.toCardinal(num)
        val withDiacritics = addNumberDiacritics(words)
        return "${prefix.trim()} ${withDiacritics.trim()} ${suffix.trim()}".trim()
    }

    private fun addNumberDiacritics(words: String): String =
        words.split(WS).filter { it.isNotEmpty() }.joinToString(" ") { word ->
            val names = PhonikudData.NUMBER_NAMES
            val direct = names[word]
            if (!direct.isNullOrEmpty()) direct
            else {
                val rest = names[word.substring(1)]
                if (!rest.isNullOrEmpty()) names.getValue(word.substring(0, 1)) + rest   // KeyError upstream -> exception here
                else word
            }
        }
}

/** Pronunciation dictionary (phonikud.expander.dictionary). */
object HebrewDictionary {
    private val dict: Map<String, String> = buildMap {
        for ((k0, v) in PhonikudData.DICTIONARY) {
            val k = normalizeHebrew(k0)
            if (k.isNotEmpty() && v.isNotEmpty()) put(k, v)
        }
    }
    private val NON_WS = Regex("\\S+")

    fun hasWord(word: String) = !dict[word].isNullOrEmpty()

    fun expandText(text: String): String = NON_WS.replace(text) { replaceToken(it.value) }

    private fun isNumeric(s: String) = s.isNotEmpty() && s.all {
        val t = Character.getType(it)
        t == Character.DECIMAL_DIGIT_NUMBER.toInt() || t == Character.LETTER_NUMBER.toInt() ||
            t == Character.OTHER_NUMBER.toInt()
    }

    private fun replaceToken(raw: String): String {
        if (isNumeric(raw)) return raw
        dict[raw]?.takeIf { it.isNotEmpty() }?.let { return it }
        return Lexicon.HE_PATTERN.replace(raw) { replaceHebrewOnly(it.value) }
    }

    private fun replaceHebrewOnly(src0: String): String {
        val source = Normalizer.normalize(src0, Normalizer.Form.NFD)
        dict[source]?.takeIf { it.isNotEmpty() }?.let { return it }
        dict[removeNikud(source)]?.takeIf { it.isNotEmpty() }?.let { return it }
        dict[normalizeHebrew(source)]?.takeIf { it.isNotEmpty() }?.let { return it }
        return source
    }
}

/** Hebrew cardinal numbers: port of num2words' lang_HE for the default arguments (feminine). */
object HebrewNumbers {
    private const val AND = "\u05d5"
    private const val MAX_EXP = 66

    private fun ones(n: Int, i: Int) = PhonikudData.HE_ONES.getValue(n)[i]
    private fun tens(n: Int, i: Int) = PhonikudData.HE_TENS.getValue(n)[i]

    private fun chunk2word(i: Int, x: Int): List<String> {
        val words = mutableListOf<String>()
        val n1 = x % 10; val n2 = (x / 10) % 10; val n3 = (x / 100) % 10

        if (n3 > 0) {
            if (n3 <= 2) words.add(PhonikudData.HE_HUNDREDS.getValue(n3)[0])
            else words.add(ones(n3, 0) + " " + PhonikudData.HE_HUNDREDS.getValue(3)[0])
        }
        if (n2 > 1) words.add(PhonikudData.HE_TWENTIES.getValue(n2)[0])

        if (i == 0 || x >= 11) {
            val male = if (i > 0) 1 else 0     // gender 'f' -> male only when i > 0
            if (n2 == 1) {
                when (n1) {
                    0 -> words.add(tens(0, male))
                    2 -> words.add(tens(2, male))
                    else -> words.add(ones(n1, male) + " " + tens(1, male))
                }
            } else if (n1 > 0) {
                words.add(ones(n1, male))
            }
        }

        if (i == 1) {
            when {
                x >= 11 -> words[words.size - 1] = words.last() + " " + PhonikudData.HE_THOUSANDS.getValue(1)[0]
                n1 == 0 -> words.add(tens(0, 3) + " " + PhonikudData.HE_THOUSANDS.getValue(3)[0])
                n1 <= 2 -> words.add(PhonikudData.HE_THOUSANDS.getValue(n1)[0])
                else -> words.add(ones(n1, 3) + " " + PhonikudData.HE_THOUSANDS.getValue(3)[0])
            }
        } else if (i > 1) {
            val large = PhonikudData.HE_LARGE.getValue(i - 1)
            when {
                x >= 11 -> words[words.size - 1] = words.last() + " " + large[0]
                n1 == 0 -> words.add(tens(0, 1) + " " + large[0])
                n1 == 1 -> words.add(large[0])
                else -> words.add(ones(n1, if (x == 2) 3 else 1) + " " + large[0])
            }
        }
        return words
    }

    private fun int2word(n: BigInteger): String {
        if (n.signum() == 0) return PhonikudData.HE_ZERO[0]
        val s = n.toString()
        val chunks = mutableListOf<Int>()
        val start = s.length % 3
        if (s.length > 3) {
            if (start > 0) chunks.add(s.substring(0, start).toInt())
            var p = start
            while (p < s.length) { chunks.add(s.substring(p, p + 3).toInt()); p += 3 }
        } else chunks.add(s.toInt())

        val words = mutableListOf<String>()
        var i = chunks.size
        for (x in chunks) {
            i -= 1
            if (x == 0) continue
            words.addAll(chunk2word(i, x))
            if (words.size > 1) words[words.size - 1] = AND + words.last()
        }
        return words.joinToString(" ")
    }

    private fun cardinalInt(v: BigInteger): String {
        require(v.abs() < BigInteger.TEN.pow(MAX_EXP)) { "number too large" }
        return (if (v.signum() < 0) "\u05de\u05d9\u05e0\u05d5\u05e1 " else "") + int2word(v.abs())
    }

    /** num2words(str, lang="he"). Throws for input Python's Decimal() would reject (e.g. "3,14"). */
    fun toCardinal(num: String): String {
        val bd = BigDecimal(num)
        val stripped = bd.stripTrailingZeros()
        if (stripped.scale() <= 0) return cardinalInt(bd.toBigInteger())

        val precision = stripped.scale()
        val pre = bd.toBigInteger()                               // truncates toward zero, like int()
        val post = bd.subtract(BigDecimal(pre)).abs()
            .movePointRight(precision).setScale(0, RoundingMode.HALF_UP).toBigInteger()
        val postStr = post.toString().padStart(precision, '0')
        val out = mutableListOf(cardinalInt(pre), "\u05e0\u05e7\u05d5\u05d3\u05d4")
        for (ch in postStr) out.add(cardinalInt(BigInteger.valueOf((ch - '0').toLong())))
        return out.joinToString(" ")
    }
}
