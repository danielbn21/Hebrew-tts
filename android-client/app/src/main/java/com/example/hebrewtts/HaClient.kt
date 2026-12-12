package com.example.hebrewtts

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to Home Assistant:
 *   1. POST /api/tts_get_url  -> JSON containing the path of the generated audio
 *   2. GET  <path>            -> the audio file (MP3 by default)
 */
class HaClient(private val cfg: Config) {

    private val base = cfg.baseUrl.trim().trimEnd('/')

    /** Returns the "path" field (e.g. /api/tts_proxy/abc.mp3). We use the path,
     *  not the "url" field, because HA may report a URL the phone can't reach. */
    fun getTtsPath(text: String): String {
        val body = JSONObject()
            .put("engine_id", cfg.engineId)
            .put("message", text)
            .put("language", cfg.language)
            .toString()

        val conn = open("$base/api/tts_get_url")
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IOException("Home Assistant returned HTTP $code ${err.take(200)}")
            }
            val resp = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(resp).getString("path")
        } finally {
            conn.disconnect()
        }
    }

    fun download(path: String, dest: File) {
        val conn = open(base + path)
        try {
            val code = conn.responseCode
            if (code != 200) throw IOException("Audio download failed: HTTP $code")
            conn.inputStream.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer ${cfg.token}")
        return c
    }
}
