package com.example.hebrewtts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SettingsActivity : Activity() {

    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Hebrew TTS (Home Assistant)"

        val cfg = Config.load(this)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun label(t: String) = TextView(this).apply {
            text = t
            setPadding(0, pad / 2, 0, 0)
        }

        fun field(value: String, hintText: String, secret: Boolean = false) = EditText(this).apply {
            setText(value)
            hint = hintText
            if (secret) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
        }

        val urlField = field(cfg.baseUrl, "http://192.168.1.x:8123")
        val tokenField = field(cfg.token, "Long-lived access token", secret = true)
        val entityField = field(cfg.engineId, "tts.your_entity_id")
        val langField = field(cfg.language, "he")
        val status = TextView(this).apply { setPadding(0, pad, 0, 0) }

        fun readCfg() = Config(
            urlField.text.toString(),
            tokenField.text.toString(),
            entityField.text.toString(),
            langField.text.toString().ifBlank { "he" },
        )

        fun button(t: String, onClick: () -> Unit) = Button(this).apply {
            text = t
            setOnClickListener { onClick() }
        }

        root.addView(label("Home Assistant URL"))
        root.addView(urlField)
        root.addView(label("Long-lived access token"))
        root.addView(tokenField)
        root.addView(label("TTS entity ID"))
        root.addView(entityField)
        root.addView(label("Language code sent to Home Assistant"))
        root.addView(langField)

        root.addView(button("Save") {
            Config.save(this, readCfg())
            status.text = "Saved."
        })

        root.addView(button("Test connection") {
            val c = readCfg()          // read the fields on the UI thread
            Config.save(this, c)
            status.text = "Testing..."
            Thread {
                val msg = try {
                    HaClient(c).getTtsPath("test")
                    "OK - Home Assistant generated audio."
                } catch (e: Exception) {
                    "Failed: ${e.message}"
                }
                runOnUiThread { status.text = msg }
            }.start()
        })

        root.addView(button("Speak test (mixed Hebrew + English)") {
            Config.save(this, readCfg())
            status.text = "Speaking..."
            tts?.shutdown()
            // Passing our own package name forces this engine, even if it is not the default yet.
            tts = TextToSpeech(this, TextToSpeech.OnInitListener { st ->
                if (st == TextToSpeech.SUCCESS) {
                    tts?.speak(
                        "שלום, זו בדיקה. Hello, this is a test.",
                        TextToSpeech.QUEUE_FLUSH, null, "test"
                    )
                } else {
                    status.text = "Engine failed to start."
                }
            }, packageName)
        })

        root.addView(button("Open system TTS settings (set as default engine)") {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        })

        root.addView(status)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
