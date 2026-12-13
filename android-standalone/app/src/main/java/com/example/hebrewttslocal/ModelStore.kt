package com.example.hebrewttslocal

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/** Where the models live, where they come from, and how to download them. */
object ModelStore {
    private const val HF = "https://huggingface.co"
    const val DEFAULT_EN_URL = "$HF/rhasspy/piper-voices/resolve/main/en/en_US/joe/medium/en_US-joe-medium.onnx"

    class Item(val label: String, val url: String, val file: File, val approxMb: Int) {
        val present: Boolean get() = file.exists() && file.length() > 0
    }

    fun dir(ctx: Context) = File(ctx.filesDir, "models").also { it.mkdirs() }

    fun phonikudModel(ctx: Context) = File(dir(ctx), "phonikud-1.0.int8.onnx")
    fun tokenizerFile(ctx: Context) = File(dir(ctx), "tokenizer.json")
    fun heModel(ctx: Context) = File(dir(ctx), "he/shaul.onnx")
    fun heConfig(ctx: Context) = File(dir(ctx), "he/shaul.onnx.json")

    private fun enUrl(s: Settings) = s.enVoiceUrl.ifBlank { DEFAULT_EN_URL }.substringBefore('?')
    private fun enName(s: Settings) = enUrl(s).substringAfterLast('/').removeSuffix(".onnx")
    fun enModel(ctx: Context, s: Settings) = File(dir(ctx), "en/${enName(s)}.onnx")
    fun enConfig(ctx: Context, s: Settings) = File(dir(ctx), "en/${enName(s)}.onnx.json")

    fun items(ctx: Context, s: Settings): List<Item> = listOf(
        Item("Hebrew diacritics model (Phonikud, int8)",
            "$HF/thewh1teagle/phonikud-onnx/resolve/main/phonikud-1.0.int8.onnx", phonikudModel(ctx), 300),
        Item("Phonikud tokenizer",
            "$HF/dicta-il/dictabert-large-char-menaked/resolve/main/tokenizer.json", tokenizerFile(ctx), 1),
        Item("Hebrew voice (Shaul)",
            "$HF/thewh1teagle/phonikud-tts-checkpoints/resolve/main/shaul.onnx", heModel(ctx), 60),
        Item("Hebrew voice config",
            "$HF/thewh1teagle/phonikud-tts-checkpoints/resolve/main/model.config.json", heConfig(ctx), 1),
        Item("English voice (${enName(s)})", enUrl(s), enModel(ctx, s), 60),
        Item("English voice config", enUrl(s) + ".json", enConfig(ctx, s), 1),
    )

    fun missing(ctx: Context, s: Settings) = items(ctx, s).filter { !it.present }
    fun hebrewReady(ctx: Context) =
        phonikudModel(ctx).exists() && tokenizerFile(ctx).exists() && heModel(ctx).exists() && heConfig(ctx).exists()

    fun englishReady(ctx: Context, s: Settings) = enModel(ctx, s).exists() && enConfig(ctx, s).exists()

    /**
     * Downloads [item] (resuming a partial download if there is one). [onProgress] gets bytes
     * done / total (total is -1 when unknown). Throws on failure.
     */
    fun download(item: Item, onProgress: (Long, Long) -> Unit) {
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
