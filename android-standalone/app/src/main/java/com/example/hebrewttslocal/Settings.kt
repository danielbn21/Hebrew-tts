package com.example.hebrewttslocal

import android.content.Context

/** User settings, stored in SharedPreferences. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Piper length_scale for Hebrew. Lower = faster. 1.0 = the voice's natural speed. */
    var heLengthScale: Float
        get() = p.getFloat("he_length", 1.0f)
        set(v) = p.edit().putFloat("he_length", v).apply()

    /** Longest silence kept in Hebrew speech, in seconds (periods, commas, paragraph ends). 1.5 = off. */
    var hePauseMax: Float
        get() = p.getFloat("he_pause_max", 0.35f)
        set(v) = p.edit().putFloat("he_pause_max", v).apply()

    var enLengthScale: Float
        get() = p.getFloat("en_length", 1.0f)
        set(v) = p.edit().putFloat("en_length", v).apply()

    /** 1.0 = unchanged, applied on top of Android's own pitch setting. */
    var pitch: Float
        get() = p.getFloat("pitch", 1.0f)
        set(v) = p.edit().putFloat("pitch", v).apply()

    /** Extra speed multiplier applied on top of Android's own speech-rate setting. */
    var rate: Float
        get() = p.getFloat("rate", 1.0f)
        set(v) = p.edit().putFloat("rate", v).apply()

    /** The Docker server removes eSpeak's stress marks; keep that default for identical output. */
    var enKeepStress: Boolean
        get() = p.getBoolean("en_stress", false)
        set(v) = p.edit().putBoolean("en_stress", v).apply()

    /** Optional: URL of any other Piper English voice (.onnx; the .onnx.json is fetched beside it). */
    var enVoiceUrl: String
        get() = p.getString("en_url", "") ?: ""
        set(v) = p.edit().putString("en_url", v.trim()).apply()
}
