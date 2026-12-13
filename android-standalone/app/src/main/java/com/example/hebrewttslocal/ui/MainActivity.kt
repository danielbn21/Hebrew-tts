package com.example.hebrewttslocal.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.example.hebrewttslocal.ModelStore
import com.example.hebrewttslocal.Settings
import com.example.hebrewttslocal.tts.LocalEngine
import java.util.Locale
import java.util.concurrent.Executors

/** Single settings screen: download models, tune speed/pitch, test the voice, inspect phonemes. */
class MainActivity : Activity() {
    private lateinit var settings: Settings
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null
    private var debugEngine: LocalEngine? = null

    private lateinit var modelsText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var downloadBtn: Button
    private lateinit var statusText: TextView
    private lateinit var output: TextView

    @Volatile private var downloading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(title("Hebrew TTS - on device"))
        root.addView(body("Everything runs on this phone: Hebrew (Phonikud + Piper) and English (eSpeak + Piper). " +
            "No server is needed once the models are downloaded."))

        // ---- models
        root.addView(section("1. Models"))
        modelsText = body("")
        root.addView(modelsText)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; visibility = View.GONE }
        root.addView(progress)
        statusText = body("")
        root.addView(statusText)
        downloadBtn = Button(this).apply { text = "Download missing models"; setOnClickListener { startDownload() } }
        root.addView(downloadBtn)

        root.addView(body("Optional - other English Piper voice (URL of the .onnx file; leave empty for Joe):"))
        root.addView(EditText(this).apply {
            setText(settings.enVoiceUrl)
            hint = ModelStore.DEFAULT_EN_URL
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setOnFocusChangeListener { _, focus -> if (!focus) { settings.enVoiceUrl = text.toString(); refreshModels() } }
        })

        // ---- tuning
        root.addView(section("2. Voice settings"))
        root.addView(slider("Hebrew speed (Piper length_scale, lower = faster)", settings.heLengthScale, 0.5f, 2.0f) { settings.heLengthScale = it })
        root.addView(slider("Hebrew max pause in seconds (periods, commas, paragraphs; 1.50 = off)", settings.hePauseMax, 0.15f, 1.5f) { settings.hePauseMax = it })
        root.addView(slider("English speed (length_scale, lower = faster)", settings.enLengthScale, 0.5f, 2.0f) { settings.enLengthScale = it })
        root.addView(slider("Extra speed multiplier (applied after synthesis)", settings.rate, 0.5f, 2.0f) { settings.rate = it })
        root.addView(slider("Pitch", settings.pitch, 0.5f, 1.5f) { settings.pitch = it })
        root.addView(CheckBox(this).apply {
            text = "Keep English stress marks (experimental; the Docker server removes them)"
            isChecked = settings.enKeepStress
            setOnCheckedChangeListener { _, v -> settings.enKeepStress = v }
        })

        // ---- test
        root.addView(section("3. Test"))
        val sample = EditText(this).apply {
            setText("שלום עולם! היום ה-12/05/2024, והשעה 14:30. Hello world, this is a test.")
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        }
        root.addView(sample)
        root.addView(Button(this).apply { text = "Speak with this engine"; setOnClickListener { speak(sample.text.toString()) } })
        root.addView(Button(this).apply { text = "Show nikud + phonemes"; setOnClickListener { showPhonemes(sample.text.toString()) } })
        output = body("").apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        root.addView(output)

        root.addView(section("4. Use it system-wide"))
        root.addView(body("Open Android's text-to-speech settings and choose \"Hebrew TTS (on device)\" as the preferred engine."))
        root.addView(Button(this).apply {
            text = "Open Android TTS settings"
            setOnClickListener {
                try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                catch (e: Exception) { Toast.makeText(context, "Open Settings > System > Languages > Text-to-speech", Toast.LENGTH_LONG).show() }
            }
        })

        refreshModels()
    }

    override fun onResume() { super.onResume(); refreshModels() }

    override fun onDestroy() {
        tts?.shutdown()
        worker.execute { debugEngine?.close() }
        worker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ models

    private fun refreshModels() {
        val items = ModelStore.items(this, settings)
        modelsText.text = items.joinToString("\n") { i ->
            val mark = if (i.present) "[x]" else "[ ]"
            val size = if (i.present) " (${i.file.length() / (1024 * 1024)} MB)" else " (~${i.approxMb} MB)"
            "$mark ${i.label}$size"
        }
        downloadBtn.isEnabled = !downloading && items.any { !it.present }
    }

    private fun startDownload() {
        if (downloading) return
        downloading = true
        progress.visibility = View.VISIBLE
        progress.progress = 0
        refreshModels()
        val todo = ModelStore.missing(this, settings)
        Thread {
            try {
                for ((n, item) in todo.withIndex()) {
                    ui.post { statusText.text = "Downloading ${n + 1}/${todo.size}: ${item.label}" }
                    ModelStore.download(item) { done, total ->
                        if (total > 0) ui.post { progress.progress = (done * 100 / total).toInt() }
                    }
                }
                ui.post { statusText.text = "All models downloaded." }
            } catch (e: Exception) {
                ui.post { statusText.text = "Download failed: ${e.message}\nPress the button again to resume." }
            } finally {
                downloading = false
                ui.post { progress.visibility = View.GONE; refreshModels() }
            }
        }.start()
    }

    // -------------------------------------------------------------------- test

    private fun speak(text: String) {
        if (ModelStore.missing(this, settings).isNotEmpty()) {
            Toast.makeText(this, "Download the models first", Toast.LENGTH_SHORT).show(); return
        }
        val existing = tts
        if (existing != null) { existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test"); return }
        tts = TextToSpeech(this, { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("he", "IL")
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test")
            } else Toast.makeText(this, "Could not start the engine", Toast.LENGTH_SHORT).show()
        }, packageName)
    }

    private fun showPhonemes(text: String) {
        if (ModelStore.missing(this, settings).isNotEmpty()) {
            Toast.makeText(this, "Download the models first", Toast.LENGTH_SHORT).show(); return
        }
        output.text = "Working..."
        worker.execute {
            val result = try {
                val e = debugEngine ?: LocalEngine(this).also { debugEngine = it }
                e.describe(text, settings)
            } catch (t: Throwable) { "Error: ${t.javaClass.simpleName}: ${t.message}" }
            ui.post { output.text = result }
        }
    }

    // ----------------------------------------------------------------- widgets

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun title(t: String) = TextView(this).apply { text = t; textSize = 22f; setTypeface(typeface, Typeface.BOLD) }
    private fun section(t: String) = TextView(this).apply { text = t; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(20), 0, dp(6)) }
    private fun body(t: String) = TextView(this).apply { text = t; textSize = 14f; setPadding(0, dp(4), 0, dp(4)) }

    private fun slider(label: String, initial: Float, lo: Float, hi: Float, onChange: (Float) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        val caption = body("")
        fun show(v: Float) { caption.text = "$label: ${"%.2f".format(Locale.US, v)}" }
        show(initial)
        val steps = 150
        box.addView(caption)
        box.addView(SeekBar(this).apply {
            this.max = steps
            progress = (((initial - lo) / (hi - lo)) * steps).toInt().coerceIn(0, steps)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = lo + (hi - lo) * p / steps
                    show(v); if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        return box
    }
}
