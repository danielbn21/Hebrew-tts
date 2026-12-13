package com.example.hebrewttslocal

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One voice that can be picked in the "Browse" list. */
class VoiceOption(
    val id: String,
    val title: String,
    val subtitle: String,
    /** Locale code such as en_US (English list filter); empty for Hebrew repositories. */
    val region: String,
    val modelUrl: String,
    val configUrl: String,
    val sizeBytes: Long,
) {
    val sizeMb: Int get() = if (sizeBytes <= 0) 0 else ((sizeBytes + 524_288) / 1_048_576).toInt().coerceAtLeast(1)
}

/** Lists voices on Hugging Face. Blocking network calls: run them off the main thread. */
object VoiceCatalog {
    private const val EN_REPO = "rhasspy/piper-voices"
    private val REPO_RE = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val QUALITY = listOf("x_low", "low", "medium", "high")

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "HebrewTTS-Local/1.0")
        try {
            val code = conn.responseCode
            if (code == 404) error("Not found on Hugging Face")
            if (code != 200) error("Hugging Face answered HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Every English voice of rhasspy/piper-voices, from its voices.json index. */
    fun english(): List<VoiceOption> {
        val root = JSONObject(get("${ModelStore.HF}/$EN_REPO/resolve/main/voices.json"))
        val out = ArrayList<VoiceOption>()
        for (key in root.keys()) {
            val v = root.optJSONObject(key) ?: continue
            val lang = v.optJSONObject("language") ?: continue
            if (lang.optString("family") != "en") continue
            val files = v.optJSONObject("files") ?: continue
            var path: String? = null
            for (f in files.keys()) if (f.endsWith(".onnx")) { path = f; break }
            if (path == null) continue
            val code = lang.optString("code")
            val quality = v.optString("quality")
            val name = v.optString("name").ifBlank { key }
            val speakers = v.optInt("num_speakers", 1)
            val url = "${ModelStore.HF}/$EN_REPO/resolve/main/$path"
            out.add(VoiceOption(
                id = key,
                title = name.replaceFirstChar { it.uppercase() }.replace('_', ' '),
                subtitle = "$code · $quality" + if (speakers > 1) " · $speakers speakers" else "",
                region = code, modelUrl = url, configUrl = "$url.json",
                sizeBytes = files.optJSONObject(path)?.optLong("size_bytes") ?: 0L,
            ))
        }
        return out.sortedWith(compareBy<VoiceOption>({ it.title.lowercase() }, { QUALITY.indexOf(it.subtitle.split(" · ").getOrElse(1) { "" }) }))
    }

    /** Every Piper-looking voice (.onnx with a config beside it) in a Hugging Face model repository. */
    fun hebrew(repo: String): List<VoiceOption> {
        val r = repo.trim().removePrefix("$HF_HOST/").trim('/')
        if (!REPO_RE.matches(r)) error("Use the form owner/name, for example $DEFAULT_REPO_HINT")
        val arr = JSONArray(get("${ModelStore.HF}/api/models/$r/tree/main?recursive=true"))
        val sizes = HashMap<String, Long>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            if (e.optString("type") == "file") sizes[e.optString("path")] = e.optLong("size")
        }
        val out = ArrayList<VoiceOption>()
        for ((path, size) in sizes) {
            if (!path.endsWith(".onnx")) continue
            val dir = path.substringBeforeLast('/', "")
            val prefix = if (dir.isEmpty()) "" else "$dir/"
            val config = listOf("$path.json", "${prefix}model.config.json", "${prefix}config.json")
                .firstOrNull { it in sizes } ?: continue
            fun url(p: String) = "${ModelStore.HF}/$r/resolve/main/" + android.net.Uri.encode(p, "/")
            out.add(VoiceOption(
                id = path, title = path.substringAfterLast('/'),
                subtitle = if (dir.isEmpty()) r else "$r/$dir", region = "",
                modelUrl = url(path), configUrl = url(config), sizeBytes = size,
            ))
        }
        return out.sortedBy { it.title.lowercase() }
    }

    private const val HF_HOST = ModelStore.HF
    private const val DEFAULT_REPO_HINT = ModelStore.DEFAULT_HE_REPO
}
