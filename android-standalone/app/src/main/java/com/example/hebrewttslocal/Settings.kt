package com.example.hebrewttslocal

import android.content.Context

/** User settings, stored in SharedPreferences. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Piper length_scale for Hebrew. Lower = faster. 1.0 = the voice's natural speed. */
    var heLengthScale: Float
        get() = p.getFloat("he_length", 1.0f)
        set(v) = p.edit().putFloat("he_length", v).apply()

    /** Silence inserted after a sentence end (. ! ?), in seconds. Both languages. */
    var pauseSentence: Float
        get() = p.getFloat("pause_sentence", 0.25f)
        set(v) = p.edit().putFloat("pause_sentence", v).apply()

    /** Silence inserted after a comma, semicolon or colon, in seconds. */
    var pauseComma: Float
        get() = p.getFloat("pause_comma", 0.10f)
        set(v) = p.edit().putFloat("pause_comma", v).apply()

    /** Total silence at the end of a paragraph (blank line), in seconds. */
    var pauseParagraph: Float
        get() = p.getFloat("pause_paragraph", 0.50f)
        set(v) = p.edit().putFloat("pause_paragraph", v).apply()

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

    /** Piper voice model URL (.onnx) for English / Hebrew. Blank = the built-in default voice. */
    /** "piper" or "lfm3", per language. */
    var heEngine: String
        get() = p.getString("he_engine", "piper") ?: "piper"
        set(v) = p.edit().putString("he_engine", v).apply()

    var enEngine: String
        get() = p.getString("en_engine", "piper") ?: "piper"
        set(v) = p.edit().putString("en_engine", v).apply()

    /** "female" or "male". */
    var lfmVoice: String
        get() = p.getString("lfm_voice", "female") ?: "female"
        set(v) = p.edit().putString("lfm_voice", v).apply()

    /** "us" or "gb". */
    var lfmAccent: String
        get() = p.getString("lfm_accent", "us") ?: "us"
        set(v) = p.edit().putString("lfm_accent", v).apply()

    /** LFM3 only: generate the whole request before playing, so there are no gaps. */
    var lfmSmooth: Boolean
        get() = p.getBoolean("lfm_smooth", true)
        set(v) = p.edit().putBoolean("lfm_smooth", v).apply()

    var enVoiceUrl: String
        get() = p.getString("en_url", "") ?: ""
        set(v) = p.edit().putString("en_url", v.trim()).apply()

    /** Config URL for the English voice. Blank = the model URL + ".json". */
    var enConfigUrl: String
        get() = p.getString("en_config_url", "") ?: ""
        set(v) = p.edit().putString("en_config_url", v.trim()).apply()

    var heVoiceUrl: String
        get() = p.getString("he_url", "") ?: ""
        set(v) = p.edit().putString("he_url", v.trim()).apply()

    var heConfigUrl: String
        get() = p.getString("he_config_url", "") ?: ""
        set(v) = p.edit().putString("he_config_url", v.trim()).apply()
}
