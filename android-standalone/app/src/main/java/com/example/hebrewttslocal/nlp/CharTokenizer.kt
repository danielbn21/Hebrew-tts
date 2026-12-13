package com.example.hebrewttslocal.nlp

import java.text.Normalizer
import java.util.Locale

/**
 * Re-implementation of the Hugging Face tokenizer used by dicta-il/dictabert-large-char-menaked
 * (the model behind Phonikud). It is a *character-level* tokenizer:
 *
 *  - normalizer:     NFKC -> Lowercase -> StripAccents -> (anything outside the supported
 *                    alphabet becomes one [UNK])
 *  - pre-tokenizer:  Split on regex `(\[UNK\]|[\s\S])` -> EVERY character (spaces and
 *                    punctuation included) is its own token
 *  - model:          WordPiece whose vocabulary holds single characters only. There are NO
 *                    "##" continuation pieces, so a word is never looked up as one unit.
 *
 * The previous version of this class used BERT-style word splitting and looked up "##x" for the
 * 2nd..nth letter of every word. Those tokens do not exist, so every Hebrew word with two or more
 * letters became a single [UNK] and received no nikud at all - the phonemizer then got bare
 * consonants and the voice produced gibberish.
 *
 * Each [Token] carries the offsets (UTF-16 indices) of the original character it came from, like
 * `Tokenizer.encode(...).offsets` in the Python code. [CLS] and [SEP] have offsets (0, 0).
 *
 * Pure JVM (no Android classes) so it can be tested on a desktop JVM. JSON parsing lives in
 * [loadCharTokenizer].
 */
class CharTokenizer(
    private val vocab: Map<String, Int>,
    /** The tokenizer.json "normalizer" object as text; only used to see which steps are enabled. */
    normalizerSpec: String = "",
    unkToken: String = "[UNK]",
) {
    class Token(val id: Int, val start: Int, val end: Int)

    private val unkId: Int = vocab[unkToken] ?: vocab["[UNK]"] ?: 0
    private val clsId: Int = vocab["[CLS]"] ?: -1
    private val sepId: Int = vocab["[SEP]"] ?: -1

    private val nfkc = "\"NFKC\"" in normalizerSpec
    private val nfkd = "\"NFKD\"" in normalizerSpec
    private val nfc = "\"NFC\"" in normalizerSpec
    private val nfd = "\"NFD\"" in normalizerSpec
    private val lowercase = "\"Lowercase\"" in normalizerSpec || "\"lowercase\":true" in normalizerSpec
    private val stripAccents = "\"StripAccents\"" in normalizerSpec || "\"strip_accents\":true" in normalizerSpec

    fun padId(): Int = vocab["[PAD]"] ?: 0

    fun encode(text: String): List<Token> {
        val out = ArrayList<Token>(text.length + 2)
        if (clsId >= 0) out.add(Token(clsId, 0, 0))

        // Characters the vocabulary does not know are merged into ONE [UNK] per run, which is what
        // the "replace unsupported characters with [UNK]" normalizer step does upstream.
        var unkStart = -1
        var unkEnd = -1
        fun flushUnk() {
            if (unkStart >= 0) out.add(Token(unkId, unkStart, unkEnd))
            unkStart = -1; unkEnd = -1
        }

        var i = 0
        while (i < text.length) {
            val n = Character.charCount(text.codePointAt(i))
            val norm = normalize(text.substring(i, i + n))
            // A character that normalizes to nothing (e.g. a stray accent) produces no token.
            if (norm.isNotEmpty()) {
                var k = 0
                while (k < norm.length) {
                    val m = Character.charCount(norm.codePointAt(k))
                    val piece = norm.substring(k, k + m)
                    val id = vocab[piece] ?: vocab["##$piece"]
                    if (id != null) {
                        flushUnk()
                        out.add(Token(id, i, i + n))
                    } else {
                        if (unkStart < 0) unkStart = i
                        unkEnd = i + n
                    }
                    k += m
                }
            }
            i += n
        }
        flushUnk()

        if (sepId >= 0) out.add(Token(sepId, 0, 0))
        return out
    }

    private fun normalize(s: String): String {
        var t = s
        t = when {
            nfkc -> Normalizer.normalize(t, Normalizer.Form.NFKC)
            nfkd -> Normalizer.normalize(t, Normalizer.Form.NFKD)
            nfc -> Normalizer.normalize(t, Normalizer.Form.NFC)
            nfd -> Normalizer.normalize(t, Normalizer.Form.NFD)
            else -> t
        }
        if (lowercase) t = t.lowercase(Locale.ROOT)
        if (stripAccents) t = t.filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        return t
    }
}
