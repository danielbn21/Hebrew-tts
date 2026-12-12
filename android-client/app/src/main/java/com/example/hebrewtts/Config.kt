package com.example.hebrewtts

import android.content.Context

/** Connection and voice settings, stored in the app's private SharedPreferences. */
data class Config(
    val baseUrl: String,
    val token: String,
    val engineId: String,
    val language: String,
    val rate: Float = 1.0f,     // in-app speed multiplier (1.0 = normal)
    val pitch: Float = 1.0f,    // in-app pitch multiplier (1.0 = normal)
) {
    fun isComplete() = baseUrl.isNotBlank() && token.isNotBlank() && engineId.isNotBlank()

    companion object {
        private const val PREFS = "hatts"

        fun load(ctx: Context): Config {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return Config(
                p.getString("baseUrl", "") ?: "",
                p.getString("token", "") ?: "",
                p.getString("engineId", "") ?: "",
                p.getString("language", "he") ?: "he",
                p.getFloat("rate", 1.0f),
                p.getFloat("pitch", 1.0f),
            )
        }

        fun save(ctx: Context, c: Config) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("baseUrl", c.baseUrl.trim())
                .putString("token", c.token.trim())
                .putString("engineId", c.engineId.trim())
                .putString("language", c.language.trim().ifEmpty { "he" })
                .putFloat("rate", c.rate)
                .putFloat("pitch", c.pitch)
                .apply()
        }
    }
}
