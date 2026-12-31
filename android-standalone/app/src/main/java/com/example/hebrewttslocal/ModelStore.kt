package com.example.hebrewttslocal

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/** Where the models live, where they come from, and how to download or import them. */
object ModelStore {
    const val HF = "https://huggingface.co"
    const val DEFAULT_EN_URL = "$HF/rhasspy/piper-voices/resolve/main/en/en_US/joe/medium/en_US-joe-medium.onnx"
    const val DEFAULT_HE_REPO = "thewh1teagle/phonikud-tts-checkpoints"
    const val DEFAULT_HE_URL = "$HF/$DEFAULT_HE_REPO/resolve/main/shaul.onnx"
    const val DEFAULT_HE_CONFIG_URL = "$HF/$DEFAULT_HE_REPO/resolve/main/model.config.json"

    /** Marks a voice that was imported from a file on the phone (never downloaded). */
    const val LOCAL_PREFIX = "local://"

    enum class Group { PHONIKUD, HEBREW, ENGLISH, LFM3 }

    class Item(val label: String, val url: String, val file: File, val approxMb: Int, val group: Group) {
        val present: Boolean get() = file.exists() && file.length() > 0
    }

    fun dir(ctx: Context) = File(ctx.filesDir, "models").also { it.mkdirs() }

    fun phonikudModel(ctx: Context) = File(dir(ctx), "phonikud-1.0.int8.onnx")
    fun tokenizerFile(ctx: Context) = File(dir(ctx), "tokenizer.json")

    private const val LFM_REPO = "$HF/LiquidAI/LFM3-Audio-2B-GGUF/resolve/main"
    private const val LFM_MODEL = "LFM3-Audio-2B-Q4_0.gguf"
    private const val LFM_MMPROJ = "mmproj-LFM3-Audio-2B-Q8_0.gguf"
    fun lfmModel(ctx: Context) = File(dir(ctx), LFM_MODEL)
    fun lfmMmproj(ctx: Context) = File(dir(ctx), LFM_MMPROJ)

    // ------------------------------------------------------------------ voice naming

    private fun cleanUrl(u: String) = u.substringBefore('?')
    private fun stem(url: String) = cleanUrl(url).substringAfterLast('/').removeSuffix(".onnx")

    /** The model URL currently selected for each language (blank setting = the built-in default). */
    fun heUrl(s: Settings) = cleanUrl(s.heVoiceUrl.ifBlank { DEFAULT_HE_URL })
    fun enUrl(s: Settings) = cleanUrl(s.enVoiceUrl.ifBlank { DEFAULT_EN_URL })

    private fun heName(s: Settings) = stem(heUrl(s))
    private fun enName(s: Settings) = stem(enUrl(s))

    fun heModel(ctx: Context, s: Settings) = File(dir(ctx), "he/${heName(s)}.onnx")
    fun heConfig(ctx: Context, s: Settings) = File(dir(ctx), "he/${heName(s)}.onnx.json")
    fun enModel(ctx: Context, s: Settings) = File(dir(ctx), "en/${enName(s)}.onnx")
    fun enConfig(ctx: Context, s: Settings) = File(dir(ctx), "en/${enName(s)}.onnx.json")

    private fun heConfigUrl(s: Settings) =
        s.heConfigUrl.ifBlank { if (s.heVoiceUrl.isBlank()) DEFAULT_HE_CONFIG_URL else heUrl(s) + ".json" }
    private fun enConfigUrl(s: Settings) = s.enConfigUrl.ifBlank { enUrl(s) + ".json" }

    /** Where a catalog voice would be stored, to tell whether it is already installed. */
    fun isInstalled(ctx: Context, hebrew: Boolean, modelUrl: String): Boolean {
        val f = File(dir(ctx), (if (hebrew) "he/" else "en/") + stem(modelUrl) + ".onnx")
        return f.exists() && f.length() > 0
    }

    fun isCurrent(s: Settings, hebrew: Boolean, modelUrl: String) =
        stem(modelUrl) == if (hebrew) heName(s) else enName(s)

    /** "en_US-joe-medium" -> "Joe · en_US · medium". */
    private fun enLabelOf(name: String): String {
        val p = name.split('-')
        return if (p.size == 3) "${p[1].replaceFirstChar { it.uppercase() }} · ${p[0]} · ${p[2]}" else name
    }

    private fun heLabelOf(name: String) = name.replaceFirstChar { it.uppercase() }

    fun enLabel(s: Settings) = enLabelOf(enName(s))
    fun heLabel(s: Settings) = heLabelOf(heName(s))

    // ------------------------------------------------------------------ installed voices

    /** A voice whose model and config are both on the phone. */
    class InstalledVoice(
        val hebrew: Boolean,
        val name: String,
        val label: String,
        val sizeBytes: Long,
        /** True for the voice that is selected right now. */
        val current: Boolean,
    )

    fun installedVoices(ctx: Context, s: Settings): List<InstalledVoice> {
        fun scan(hebrew: Boolean): List<InstalledVoice> {
            val d = File(dir(ctx), if (hebrew) "he" else "en")
            val currentName = if (hebrew) heName(s) else enName(s)
            val files = d.listFiles() ?: return emptyList()
            return files
                .filter { it.isFile && it.name.endsWith(".onnx") && it.length() > 0 }
                .filter { m -> File(d, m.name + ".json").let { it.exists() && it.length() > 0 } }
                .map { m ->
                    val n = m.name.removeSuffix(".onnx")
                    InstalledVoice(hebrew, n, if (hebrew) heLabelOf(n) else enLabelOf(n), m.length(), n == currentName)
                }
                .sortedBy { it.label.lowercase() }
        }
        return scan(true) + scan(false)
    }

    /** Makes an installed voice the active one for its language. */
    fun selectInstalled(s: Settings, v: InstalledVoice) {
        val isDefault = v.name == stem(if (v.hebrew) DEFAULT_HE_URL else DEFAULT_EN_URL)
        val url = if (isDefault) "" else "$LOCAL_PREFIX${v.name}.onnx"
        if (v.hebrew) { s.heVoiceUrl = url; s.heConfigUrl = "" } else { s.enVoiceUrl = url; s.enConfigUrl = "" }
    }

    /** Deletes a voice from the phone. Returns an error message, or null on success. */
    fun deleteVoice(ctx: Context, v: InstalledVoice): String? {
        if (v.current) return "That voice is in use - choose another one first"
        val d = File(dir(ctx), if (v.hebrew) "he" else "en")
        var ok = true
        for (n in listOf("${v.name}.onnx", "${v.name}.onnx.json", "${v.name}.onnx.part", "${v.name}.onnx.json.part")) {
            val f = File(d, n)
            if (f.exists() && !f.delete()) ok = false
        }
        return if (ok) null else "Could not delete all files of ${v.label}"
    }

    // ------------------------------------------------------------------ what to download

    /** Only what the selected engines need. */
    fun items(ctx: Context, s: Settings): List<Item> = buildList {
        if (s.heEngine != "lfm3") {
            add(Item("Hebrew diacritics model (Phonikud, int8)",
                "$HF/thewh1teagle/phonikud-onnx/resolve/main/phonikud-1.0.int8.onnx", phonikudModel(ctx), 300, Group.PHONIKUD))
            add(Item("Phonikud tokenizer",
                "$HF/dicta-il/dictabert-large-char-menaked/resolve/main/tokenizer.json", tokenizerFile(ctx), 1, Group.PHONIKUD))
            add(Item("Hebrew voice (${heLabel(s)})", heUrl(s), heModel(ctx, s), 60, Group.HEBREW))
            add(Item("Hebrew voice config", heConfigUrl(s), heConfig(ctx, s), 1, Group.HEBREW))
        }
        if (s.enEngine != "lfm3") {
            add(Item("English voice (${enLabel(s)})", enUrl(s), enModel(ctx, s), 60, Group.ENGLISH))
            add(Item("English voice config", enConfigUrl(s), enConfig(ctx, s), 1, Group.ENGLISH))
        }
        if (s.heEngine == "lfm3" || s.enEngine == "lfm3") {
            add(Item("LFM3 model", "$LFM_REPO/$LFM_MODEL", lfmModel(ctx), 1050, Group.LFM3))
            add(Item("LFM3 audio decoder", "$LFM_REPO/$LFM_MMPROJ", lfmMmproj(ctx), 304, Group.LFM3))
        }
    }

    fun missing(ctx: Context, s: Settings) = items(ctx, s).filter { !it.present }

    // ------------------------------------------------------------------ import from a file

    fun displayName(ctx: Context, uri: Uri): String? =
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) { null }

    /**
     * Copies a Piper voice (.onnx + its .json config) from the phone's storage into the app and
     * selects it. Throws with a readable message when the files are not a Piper voice.
     */
    fun importFiles(ctx: Context, hebrew: Boolean, model: Uri, config: Uri, s: Settings): String {
        val cr = ctx.contentResolver
        val name = (displayName(ctx, model) ?: "custom").removeSuffix(".onnx")
            .replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "custom" }

        val cfgText = cr.openInputStream(config)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("Could not read the config file")
        val cfg = try { JSONObject(cfgText) } catch (e: Exception) { error("The config file is not valid JSON") }
        if (!cfg.has("phoneme_id_map")) error("That JSON is not a Piper voice config (no phoneme_id_map)")

        val outDir = File(dir(ctx), if (hebrew) "he" else "en").also { it.mkdirs() }
        val modelOut = File(outDir, "$name.onnx")
        val part = File(outDir, "$name.onnx.part")
        cr.openInputStream(model)?.use { input -> part.outputStream().use { input.copyTo(it) } }
            ?: error("Could not read the model file")
        if (part.length() < 1_000_000) { part.delete(); error("That file is too small to be a voice model") }
        modelOut.delete()
        if (!part.renameTo(modelOut)) error("Could not store the model file")
        File(outDir, "$name.onnx.json").writeText(cfgText)

        val url = "$LOCAL_PREFIX$name.onnx"
        if (hebrew) { s.heVoiceUrl = url; s.heConfigUrl = "" } else { s.enVoiceUrl = url; s.enConfigUrl = "" }
        return name
    }

    // ------------------------------------------------------------------ download

    /**
     * Downloads [item] (resuming a partial download if there is one). [onProgress] gets bytes
     * done / total (total is -1 when unknown). Throws on failure.
     */
    fun download(item: Item, onProgress: (Long, Long) -> Unit) {
        if (item.url.startsWith(LOCAL_PREFIX)) error("The imported voice file is gone - choose the voice again")
        item.file.parentFile?.mkdirs()
        val part = File(item.file.path + ".part")
        var done = if (part.exists()) part.length() else 0L

        val conn = URL(item.url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "HebrewTTS-Local/1.0")
        if (done > 0) conn.setRequestProperty("Range", "bytes=$done-")
        try {
            val code = conn.responseCode
            if (code == 416) { part.renameTo(item.file); return }       // already complete
            if (code != 200 && code != 206) error("HTTP $code for ${item.url}")
            if (code == 200) done = 0L                                    // server ignored Range
            val total = conn.contentLengthLong.let { if (it > 0) it + done else -1L }

            RandomAccessFile(part, "rw").use { out ->
                out.seek(done)
                if (code == 200) out.setLength(0)
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
            if (!part.renameTo(item.file)) error("Could not move ${part.name} into place")
        } finally {
            conn.disconnect()
        }
    }
}
