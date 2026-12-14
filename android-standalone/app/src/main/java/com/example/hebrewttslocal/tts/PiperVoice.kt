package com.example.hebrewttslocal.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Runs one Piper (VITS) ONNX voice. Port of piper_onnx.Piper.create(). */
class PiperVoice(
    modelFile: File,
    configFile: File,
    private val env: OrtEnvironment,
    threads: Int,
) : Closeable {
    val sampleRate: Int
    private val phonemeIdMap = HashMap<String, IntArray>()
    private val noiseScale: Float
    private val lengthScale: Float
    private val noiseW: Float
    private val session: OrtSession
    private val hasSid: Boolean

    init {
        val cfg = JSONObject(configFile.readText())
        sampleRate = cfg.getJSONObject("audio").getInt("sample_rate")
        val map = cfg.getJSONObject("phoneme_id_map")
        for (k in map.keys()) {
            val arr = map.getJSONArray(k)
            phonemeIdMap[k] = IntArray(arr.length()) { arr.getInt(it) }
        }
        val inf = cfg.optJSONObject("inference")
        noiseScale = inf?.optDouble("noise_scale", 0.667)?.toFloat() ?: 0.667f
        lengthScale = inf?.optDouble("length_scale", 1.0)?.toFloat() ?: 1.0f
        noiseW = inf?.optDouble("noise_w", 0.8)?.toFloat() ?: 0.8f

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Do not busy-wait for work between operations: Phonikud runs at the same time.
            addConfigEntry("session.intra_op.allow_spinning", "0")
        }
        session = env.createSession(modelFile.absolutePath, opts)
        hasSid = "sid" in session.inputNames
    }

    /**
     * [phonemes] is the phoneme string; [speed] is Piper's length_scale (lower = faster).
     * Returns mono float samples in -1..1 at [sampleRate].
     */
    fun synthesize(phonemes: String, speed: Float): FloatArray {
        val ids = ArrayList<Int>(phonemes.length * 2 + 4)
        val pad = phonemeIdMap[PAD] ?: IntArray(0)
        fun addPhoneme(p: String) {
            val m = phonemeIdMap[p] ?: return
            m.forEach { ids.add(it) }
            pad.forEach { ids.add(it) }
        }
        addPhoneme(BOS)
        var i = 0
        while (i < phonemes.length) {
            val cp = phonemes.codePointAt(i)
            addPhoneme(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        (phonemeIdMap[EOS] ?: IntArray(0)).forEach { ids.add(it) }
        if (ids.size <= 2) return FloatArray(0)

        val idArr = LongArray(ids.size) { ids[it].toLong() }
        val tensors = ArrayList<OnnxTensor>()
        try {
            val feed = HashMap<String, OnnxTensor>()
            fun add(name: String, t: OnnxTensor) { tensors.add(t); feed[name] = t }
            add("input", OnnxTensor.createTensor(env, LongBuffer.wrap(idArr), longArrayOf(1, idArr.size.toLong())))
            add("input_lengths", OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(idArr.size.toLong())), longArrayOf(1)))
            add("scales", OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(noiseScale, speed, noiseW)), longArrayOf(3)))
            if (hasSid) add("sid", OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0L)), longArrayOf(1)))

            session.run(feed).use { result ->
                val out = result.get(0) as OnnxTensor
                val buf = out.floatBuffer
                val samples = FloatArray(buf.remaining())
                buf.get(samples)
                return samples
            }
        } finally {
            tensors.forEach { it.close() }
        }
    }

    /** The voice's own default length_scale from its config (used when the user hasn't changed speed). */
    fun defaultLengthScale(): Float = lengthScale

    override fun close() { session.close() }

    companion object {
        private const val BOS = "^"
        private const val EOS = "$"
        private const val PAD = "_"
    }
}
