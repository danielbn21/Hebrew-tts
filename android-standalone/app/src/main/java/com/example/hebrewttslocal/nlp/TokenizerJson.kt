package com.example.hebrewttslocal.nlp

import org.json.JSONArray
import org.json.JSONObject

/** Reads a Hugging Face `tokenizer.json` into a [CharTokenizer]. */
fun loadCharTokenizer(tokenizerJson: String): CharTokenizer {
    val root = JSONObject(tokenizerJson)
    val model = root.getJSONObject("model")
    val vocab = HashMap<String, Int>()
    when (val v = model.get("vocab")) {
        is JSONObject -> v.keys().forEach { vocab[it] = v.getInt(it) }
        is JSONArray -> for (i in 0 until v.length()) {
            val e = v.get(i)
            vocab[if (e is JSONArray) e.getString(0) else e.toString()] = i
        }
    }
    val normalizer = root.optJSONObject("normalizer")?.toString()?.replace(" ", "") ?: ""
    return CharTokenizer(vocab, normalizer, model.optString("unk_token", "[UNK]"))
}
