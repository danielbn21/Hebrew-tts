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
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

class SettingsActivity : Activity() {

    private var tts: TextToSpeech? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** A labelled slider. Returns the view and a function that reads the current value. */
    private fun slider(
        title: String, minV: Float, maxV: Float, initial: Float
    ): Pair<LinearLayout, () -> Float> {
        val steps = 100
        val label = TextView(this)
        val bar = SeekBar(this)
        bar.max = steps
        bar.progress = ((initial - minV) / (maxV - minV) * steps).toInt().coerceIn(0, steps)

        fun value() = minV + bar.progress / steps.toFloat() * (maxV - minV)
        fun refresh() {
            label.text = String.format(Locale.US, "%s: %.2fx", title, value())
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) = refresh()
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        refresh()

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(8), 0, 0)
        box.addView(label)
        box.addView(bar)
        return box to { value() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Hebrew TTS (Home Assistant)"

        val cfg = Config.load(this)
        val pad = dp(16)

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
            inputType = if (secret) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
        }

        val urlField = field(cfg.baseUrl, "http://192.168.1.x:8123")
        val tokenField = field(cfg.token, "Long-lived access token", secret = true)
        val entityField = field(cfg.engineId, "tts.your_entity_id")
        val langField = field(cfg.language, "he")
        val (rateBox, getRate) = slider("Speed", 0.5f, 2.5f, cfg.rate)
        val (pitchBox, getPitch) = slider("Pitch", 0.5f, 1.5f, cfg.pitch)
        val status = TextView(this).apply { setPadding(0, pad, 0, 0) }

        fun readCfg() = Config(
            urlField.text.toString(),
            tokenField.text.toString(),
            entityField.text.toString(),
            langField.text.toString().ifBlank { "he" },
            getRate(),
            getPitch(),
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

        root.addView(label("Voice (applied on the phone)"))
        root.addView(rateBox)
        root.addView(pitchBox)
        root.addView(TextView(this).apply {
            text = "Multiplied with Android's own speech-rate and pitch settings. " +
                "Values far from 1.0 can sound slightly processed."
            textSize = 12f
        })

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
