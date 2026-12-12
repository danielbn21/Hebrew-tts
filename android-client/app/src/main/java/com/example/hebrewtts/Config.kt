package com.example.hebrewtts

import android.content.Context

/** Connection settings, stored in the app's private SharedPreferences. */
data class Config(
    val baseUrl: String,
    val token: String,
    val engineId: String,
    val language: String,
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
            )
        }

        fun save(ctx: Context, c: Config) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("baseUrl", c.baseUrl.trim())
                .putString("token", c.token.trim())
                .putString("engineId", c.engineId.trim())
                .putString("language", c.language.trim().ifEmpty { "he" })
                .apply()
        }
    }
}
