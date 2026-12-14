package com.example.hebrewttslocal.nlp

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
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
    /** Where to keep the optimized copy of the model (see [openSession]); null = no caching. */
    cacheDir: File? = null,
) : Closeable {

    private val tokenizer = loadCharTokenizer(tokenizerJson)
    private val session: OrtSession
    private val inputNames: Set<String>

    init {
        session = openSession(modelFile, threads, cacheDir)
        inputNames = session.inputNames
    }

    private fun options(threads: Int, level: OrtSession.SessionOptions.OptLevel) =
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(level)
            // Do not busy-wait for work between operations: another model runs at the same time.
            addConfigEntry("session.intra_op.allow_spinning", "0")
        }

    /**
     * Loading this ~300 MB model spends most of its time optimizing the graph, and that is repeated
     * every time the model is loaded. So the optimized graph is saved once (next to the app's cache)
     * and later loads read it directly without optimizing again. The copy is tied to the model file
     * and the ONNX Runtime version, written under a temporary name and only renamed when complete,
     * and if it cannot be used for any reason the normal load is used and the copy is rebuilt.
     */
    private fun openSession(modelFile: File, threads: Int, cacheDir: File?): OrtSession {
        if (cacheDir == null) return env.createSession(modelFile.absolutePath, options(threads, OrtSession.SessionOptions.OptLevel.ALL_OPT))

        val name = "${modelFile.nameWithoutExtension}-${modelFile.length()}-${modelFile.lastModified()}-ort$ORT_VERSION.onnx"
        val cached = File(cacheDir, name)
        val temp = File(cacheDir, "$name.tmp")
        try {
            cacheDir.mkdirs()
            cacheDir.listFiles()?.forEach { if (!it.name.startsWith(name)) it.delete() }   // other model / other ORT version
            if (cached.length() > 0) {
                val t = System.currentTimeMillis()
                try {
                    val session = env.createSession(cached.absolutePath, options(threads, OrtSession.SessionOptions.OptLevel.NO_OPT))
                    Log.i(TAG, "Phonikud loaded from the optimized copy in ${System.currentTimeMillis() - t} ms")
                    return session
                } catch (e: Exception) {
                    Log.w(TAG, "Optimized copy unusable, rebuilding it", e)
                    cached.delete()
                }
            }
            val t = System.currentTimeMillis()
            val opts = options(threads, OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setOptimizedModelFilePath(temp.absolutePath)
            val session = env.createSession(modelFile.absolutePath, opts)
            Log.i(TAG, "Phonikud loaded (and optimized copy saved) in ${System.currentTimeMillis() - t} ms")
            if (temp.length() > 0 && temp.renameTo(cached)) Log.i(TAG, "Optimized copy: ${cached.length() / 1_000_000} MB") else temp.delete()
            return session
        } catch (e: Exception) {
            Log.w(TAG, "Optimized-copy cache failed, loading normally", e)
            temp.delete()
            return env.createSession(modelFile.absolutePath, options(threads, OrtSession.SessionOptions.OptLevel.ALL_OPT))
        }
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
        private const val TAG = "HebrewTtsLocal"
        /** Keep in step with the onnxruntime-android version in app/build.gradle.kts. */
        private const val ORT_VERSION = "1.19.2"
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
