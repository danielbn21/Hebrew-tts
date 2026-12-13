package com.example.hebrewttslocal.nlp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Minimal reader for the Hugging Face `tokenizer.json` of dicta-il/dictabert-large-char-menaked,
 * the tokenizer the Phonikud model was trained with (a character-level BERT WordPiece vocab).
 *
 * Only what Phonikud needs is implemented: BERT-style pre-tokenization (whitespace and
 * punctuation split), greedy longest-match WordPiece, optional lowercasing, [CLS]/[SEP].
 * Each token carries its character offsets in the original text, exactly like
 * `Tokenizer.encode(...).offsets` in the Python code.
 */
class CharTokenizer(tokenizerJson: String) {
    class Token(val id: Int, val start: Int, val end: Int)

    private val vocab = HashMap<String, Int>()
    private val wordPiece: Boolean
    private val lowercase: Boolean
    private val unkId: Int
    private val clsId: Int
    private val sepId: Int

    init {
        val root = JSONObject(tokenizerJson)
        val model = root.getJSONObject("model")
        wordPiece = model.optString("type") == "WordPiece"
        when (val v = model.get("vocab")) {
            is JSONObject -> v.keys().forEach { vocab[it] = v.getInt(it) }
            is JSONArray -> for (i in 0 until v.length()) {
                val e = v.get(i)
                vocab[if (e is JSONArray) e.getString(0) else e.toString()] = i
            }
        }
        val unk = model.optString("unk_token", "[UNK]")
        unkId = vocab[unk] ?: vocab["[UNK]"] ?: 0
        clsId = vocab["[CLS]"] ?: -1
        sepId = vocab["[SEP]"] ?: -1
        lowercase = root.optJSONObject("normalizer")?.toString()
            ?.replace(" ", "")?.contains("\"lowercase\":true") ?: false
    }

    fun padId(): Int = vocab["[PAD]"] ?: 0

    fun encode(text: String): List<Token> {
        val out = ArrayList<Token>(text.length + 2)
        if (clsId >= 0) out.add(Token(clsId, 0, 0))

        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                isPunct(c) || !wordPiece -> { out.add(single(text, i)); i++ }
                else -> {
                    var j = i
                    while (j < text.length && !text[j].isWhitespace() && !isPunct(text[j])) j++
                    wordTokens(text, i, j, out)
                    i = j
                }
            }
        }
        if (sepId >= 0) out.add(Token(sepId, 0, 0))
        return out
    }

    private fun lookup(piece: String): Int? =
        vocab[if (lowercase) piece.lowercase() else piece]

    private fun single(text: String, i: Int): Token {
        val ch = text[i].toString()
        val id = lookup(ch) ?: lookup("##$ch") ?: unkId
        return Token(id, i, i + 1)
    }

    private fun wordTokens(text: String, start: Int, end: Int, out: MutableList<Token>) {
        val len = end - start
        if (len > 100) { out.add(Token(unkId, start, end)); return }
        val pieces = ArrayList<Token>()
        var pos = 0
        while (pos < len) {
            var e = len
            var found: Int? = null
            while (e > pos) {
                val sub = text.substring(start + pos, start + e)
                val id = lookup(if (pos > 0) "##$sub" else sub)
                if (id != null) { found = id; break }
                e--
            }
            if (found == null) { out.add(Token(unkId, start, end)); return }   // whole word -> [UNK]
            pieces.add(Token(found, start + pos, start + e))
            pos = e
        }
        out.addAll(pieces)
    }

    private fun isPunct(c: Char): Boolean {
        val cp = c.code
        if ((cp in 33..47) || (cp in 58..64) || (cp in 91..96) || (cp in 123..126)) return true
        return when (Character.getType(c).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION,
            Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true
            else -> false
        }
    }
}
