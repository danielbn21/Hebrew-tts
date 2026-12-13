package com.example.hebrewttslocal.nlp

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer

/**
 * On-device port of phonikud_onnx.Phonikud.add_diacritics(): adds nikud, stress (ole),
 * vocal shva (meteg) and prefix ("|") marks to plain Hebrew text using the Phonikud ONNX model.
 */
class PhonikudModel(
    modelFile: File,
    tokenizerJson: String,
    private val env: OrtEnvironment,
    threads: Int,
) : Closeable {

    private val tokenizer = loadCharTokenizer(tokenizerJson)
    private val session: OrtSession
    private val inputNames: Set<String>

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(modelFile.absolutePath, opts)
        inputNames = session.inputNames
    }

    fun addDiacritics(sentence: String): String =
        prepareChunks(sentence).joinToString("") { predict(it) }

    /** Same splitting rule as Phonikud.prepare_chunks (model limit is 2046 characters). */
    private fun prepareChunks(text: String): List<String> {
        if (text.length <= MAX_CHARS) return listOf(text)
        val parts = Regex("(?<=[.\\n])|(?=[.\\n])").split(text)
        val chunks = ArrayList<String>()
        var buf = ""
        for (part in parts) {
            if (buf.length + part.length <= MAX_CHARS) buf += part
            else { if (buf.isNotEmpty()) chunks.add(buf); buf = part }
        }
        if (buf.isNotEmpty()) chunks.add(buf)
        return chunks.flatMap { c -> if (c.length <= MAX_CHARS) listOf(c) else c.chunked(MAX_CHARS) }
    }

    private fun predict(raw: String): String {
        val sentence = NIKUD_RE.replace(raw, "")
        val tokens = tokenizer.encode(sentence)
        val n = tokens.size
        if (n == 0) return sentence

        val ids = LongArray(n) { tokens[it].id.toLong() }
        val shape = longArrayOf(1, n.toLong())
        val tensors = ArrayList<OnnxTensor>()
        try {
            val feed = HashMap<String, OnnxTensor>()
            fun put(name: String, data: LongArray) {
                if (name in inputNames) {
                    val t = OnnxTensor.createTensor(env, LongBuffer.wrap(data), shape)
                    tensors.add(t); feed[name] = t
                }
            }
            put("input_ids", ids)
            put("attention_mask", LongArray(n) { 1L })
            put("token_type_ids", LongArray(n))

            session.run(feed).use { result ->
                val nikud = result.get("nikud_logits").get() as OnnxTensor
                val shin = result.get("shin_logits").get() as OnnxTensor
                val extra = result.get("additional_logits").get() as OnnxTensor
                return assemble(sentence, tokens, nikud, shin, extra)
            }
        } finally {
            tensors.forEach { it.close() }
        }
    }

    private fun assemble(
        sentence: String, tokens: List<CharTokenizer.Token>,
        nikudT: OnnxTensor, shinT: OnnxTensor, extraT: OnnxTensor,
    ): String {
        val nk = nikudT.floatBuffer; val nkC = nikudT.info.shape[2].toInt()
        val sh = shinT.floatBuffer; val shC = shinT.info.shape[2].toInt()
        val ex = extraT.floatBuffer; val exC = extraT.info.shape[2].toInt()

        fun argmax(b: java.nio.FloatBuffer, base: Int, classes: Int): Int {
            var best = 0; var bv = Float.NEGATIVE_INFINITY
            for (k in 0 until classes) { val v = b.get(base + k); if (v > bv) { bv = v; best = k } }
            return best
        }

        val out = StringBuilder()
        var prev = 0
        for ((idx, t) in tokens.withIndex()) {
            if (t.start > prev) out.append(sentence, prev, t.start)       // anything we skipped (spaces ...)
            if (t.end - t.start != 1) continue
            val ch = sentence[t.start]
            prev = t.end
            if (ch !in '\u05d0'..'\u05ea') { out.append(ch); continue }

            var nikud = NIKUD_CLASSES[argmax(nk, idx * nkC, nkC)]
            val shin = if (ch != '\u05e9') "" else SHIN_CLASSES[argmax(sh, idx * shC, shC)]

            if (nikud == MAT_LECT) {
                if (ch !in MATRES) nikud = "" else { out.append(ch); continue }
            }
            val stress = if (exC > 0 && ex.get(idx * exC) > 0f) "\u05ab" else ""
            val shva = if (exC > 1 && ex.get(idx * exC + 1) > 0f) "\u05bd" else ""
            val prefix = if (exC > 2 && ex.get(idx * exC + 2) > 0f) "|" else ""
            out.append(ch).append(shin).append(nikud).append(stress).append(shva).append(prefix)
        }
        out.append(sentence, prev, sentence.length)
        return out.toString()
    }

    override fun close() { session.close() }

    companion object {
        private const val MAX_CHARS = 2046
        private const val MAT_LECT = "<MAT_LECT>"
        private const val MATRES = "\u05d0\u05d5\u05d9"
        private val NIKUD_RE = Regex("[\\u0590-\\u05C7|]")
        private val SHIN_CLASSES = listOf("\u05c1", "\u05c2")
        private val NIKUD_CLASSES: List<String> =
            listOf("", MAT_LECT, "\u05bc") +
                (0 until 12).map { (0x05b0 + it).toChar().toString() } +
                (0 until 12).map { "\u05bc" + (0x05b0 + it).toChar() } +
                listOf("\u05c7", "\u05bc\u05c7")
    }
}
