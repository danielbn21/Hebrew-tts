package com.example.hebrewttslocal.ui

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.example.hebrewttslocal.ModelStore
import com.example.hebrewttslocal.Settings
import com.example.hebrewttslocal.VoiceCatalog
import com.example.hebrewttslocal.VoiceOption
import com.example.hebrewttslocal.tts.Diagnostics
import com.example.hebrewttslocal.tts.LocalEngine
import java.util.Locale
import java.util.concurrent.Executors

enum class Lang { HEBREW, ENGLISH }

/** One row of the "Voice models" list on the Setup tab. */
class GroupState(
    val title: String,
    val subtitle: String,
    val ready: Boolean,
    val missingMb: Int,
    /** Which voice the "Change" button edits; null for the Phonikud model. */
    val lang: Lang?,
)

/** Loading state of one Browse list. */
class CatalogState {
    var options by mutableStateOf<List<VoiceOption>?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Application = app
    val settings = Settings(app)
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val network = Executors.newSingleThreadExecutor()

    private fun post(block: () -> Unit) { ui.post(block) }

    // ------------------------------------------------------------------ models + download

    var groups by mutableStateOf<List<GroupState>>(emptyList()); private set
    var missingMb by mutableStateOf(0); private set
    var installed by mutableStateOf<List<ModelStore.InstalledVoice>>(emptyList()); private set
    var perf by mutableStateOf<String?>(null); private set
    val allReady: Boolean get() = groups.isNotEmpty() && groups.all { it.ready }

    var downloading by mutableStateOf(false); private set
    var lfmInstalled by mutableStateOf(false); private set

    /** Deletes the LFM3 files and puts both languages back on Piper. */
    fun deleteLfm() {
        if (downloading) return
        settings.heEngine = "piper"
        settings.enEngine = "piper"
        for (f in listOf(ModelStore.lfmModel(ctx), ModelStore.lfmMmproj(ctx))) {
            f.delete()
            java.io.File(f.path + ".part").delete()
        }
        debugEngine?.let { e -> Thread { e.release() }.start() }
        refresh()      // the speech service frees its copy when it has been idle
    }
    var progress by mutableFloatStateOf(0f); private set
    var statusLine by mutableStateOf(""); private set
    var downloadError by mutableStateOf<String?>(null); private set

    /** One-shot message for the snackbar. */
    var message by mutableStateOf<String?>(null)

    init { refresh() }

    /** Re-reads what is on disk (also called when the app comes back to the foreground). */
    fun refresh() {
        lfmInstalled = listOf(ModelStore.lfmModel(ctx), ModelStore.lfmMmproj(ctx))
            .any { it.exists() || java.io.File(it.path + ".part").exists() }
        val items = ModelStore.items(ctx, settings)
        fun group(g: ModelStore.Group, title: String, subtitle: String, lang: Lang?): GroupState? {
            val mine = items.filter { it.group == g }
            if (mine.isEmpty()) return null
            return GroupState(title, subtitle, mine.all { it.present }, mine.filter { !it.present }.sumOf { it.approxMb }, lang)
        }
        groups = listOfNotNull(
            group(ModelStore.Group.PHONIKUD, "Hebrew diacritics", "Phonikud + tokenizer", null),
            group(ModelStore.Group.HEBREW, "Hebrew voice", ModelStore.heLabel(settings), Lang.HEBREW),
            group(ModelStore.Group.ENGLISH, "English voice", ModelStore.enLabel(settings), Lang.ENGLISH),
            group(ModelStore.Group.LFM3, "LFM3 (experimental)", "LFM3-Audio-2B", null),
        )
        missingMb = items.filter { !it.present }.sumOf { it.approxMb }
        installed = ModelStore.installedVoices(ctx, settings)
        perf = Diagnostics.summary
    }

    /** Switches to a voice that is already on the phone. */
    fun useInstalled(v: ModelStore.InstalledVoice) {
        if (v.current) return
        ModelStore.selectInstalled(settings, v)
        refresh()
        message = "Using ${v.label}"
    }

    fun deleteVoice(v: ModelStore.InstalledVoice) {
        val err = ModelStore.deleteVoice(ctx, v)
        refresh()
        message = err ?: "Removed ${v.label}"
    }

    fun startDownload() {
        if (downloading) return
        val todo = ModelStore.missing(ctx, settings)
        if (todo.isEmpty()) { refresh(); return }
        downloading = true
        downloadError = null
        progress = 0f
        Thread {
            try {
                for ((n, item) in todo.withIndex()) {
                    post { statusLine = "Downloading ${item.label} · ${n + 1} of ${todo.size}"; progress = 0f }
                    var lastPct = -1
                    ModelStore.download(item) { done, total ->
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; post { progress = pct / 100f } }
                        }
                    }
                }
                post { statusLine = "" }
            } catch (e: Exception) {
                post { downloadError = e.message ?: e.javaClass.simpleName }
            } finally {
                post { downloading = false; refresh() }
            }
        }.start()
    }

    // ------------------------------------------------------------------ choosing a voice

    var sheetLang by mutableStateOf<Lang?>(null)
    val enCatalog = CatalogState()
    val heCatalog = CatalogState()
    var heRepo by mutableStateOf(ModelStore.DEFAULT_HE_REPO)
    var importing by mutableStateOf(false); private set

    fun isInstalled(lang: Lang, o: VoiceOption) =
        ModelStore.isInstalled(ctx, lang == Lang.HEBREW, o.modelUrl)

    fun isCurrent(lang: Lang, o: VoiceOption) =
        ModelStore.isCurrent(settings, lang == Lang.HEBREW, o.modelUrl)

    private fun select(lang: Lang, modelUrl: String, configUrl: String) {
        if (lang == Lang.ENGLISH) { settings.enVoiceUrl = modelUrl; settings.enConfigUrl = configUrl }
        else { settings.heVoiceUrl = modelUrl; settings.heConfigUrl = configUrl }
        sheetLang = null
        refresh()
        startDownload()                       // does nothing when the voice is already on the phone
    }

    fun chooseVoice(lang: Lang, o: VoiceOption) = select(lang, o.modelUrl, o.configUrl)

    /** Returns an error message, or null when the URL was accepted. */
    fun chooseUrl(lang: Lang, modelUrl: String, configUrl: String): String? {
        val m = modelUrl.trim()
        val c = configUrl.trim()
        if (!(m.startsWith("https://") || m.startsWith("http://"))) return "The model URL must start with https://"
        if (!m.substringBefore('?').endsWith(".onnx")) return "The model URL must point to a .onnx file"
        if (c.isNotEmpty() && !(c.startsWith("https://") || c.startsWith("http://"))) return "The config URL must start with https://"
        select(lang, m, c)
        return null
    }

    fun displayName(uri: Uri): String? = ModelStore.displayName(ctx, uri)

    fun importFiles(lang: Lang, model: Uri, config: Uri) {
        if (importing) return
        importing = true
        worker.execute {
            try {
                val name = ModelStore.importFiles(ctx, lang == Lang.HEBREW, model, config, settings)
                post { sheetLang = null; refresh(); message = "Voice \"$name\" is ready" }
            } catch (e: Exception) {
                post { message = "Import failed: ${e.message}" }
            } finally {
                post { importing = false }
            }
        }
    }

    fun loadEnglishCatalog(force: Boolean = false) {
        if (enCatalog.loading || (!force && enCatalog.options != null)) return
        enCatalog.loading = true
        enCatalog.error = null
        network.execute {
            try {
                val list = VoiceCatalog.english()
                post { enCatalog.options = list }
            } catch (e: Exception) {
                post { enCatalog.error = e.message ?: "Could not load the list" }
            } finally {
                post { enCatalog.loading = false }
            }
        }
    }

    fun loadHebrewCatalog(force: Boolean = false) {
        if (heCatalog.loading || (!force && heCatalog.options != null)) return
        heCatalog.loading = true
        heCatalog.error = null
        val repo = heRepo
        network.execute {
            try {
                val list = VoiceCatalog.hebrew(repo)
                post { heCatalog.options = list }
            } catch (e: Exception) {
                post { heCatalog.options = null; heCatalog.error = e.message ?: "Could not load the list" }
            } finally {
                post { heCatalog.loading = false }
            }
        }
    }

    // ------------------------------------------------------------------ speak + phonemes

    var sampleText by mutableStateOf(SAMPLE)
    var phonemes by mutableStateOf<String?>(null); private set
    var phonemesBusy by mutableStateOf(false); private set

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null
    private var debugEngine: LocalEngine? = null

    fun speak(text: String) {
        if (!allReady) { message = "Download the voices first"; return }
        val engine = tts
        if (engine != null && ttsReady) { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test"); return }
        pending = text
        if (engine != null) return                            // still starting; it will speak when ready
        tts = TextToSpeech(ctx, { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = Locale("he", "IL")
                pending?.let { tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "test") }
                pending = null
            } else {
                tts = null
                message = "Could not start the engine"
            }
        }, ctx.packageName)
    }

    fun showPhonemes(text: String) {
        if (!allReady) { message = "Download the voices first"; return }
        phonemesBusy = true
        phonemes = null
        worker.execute {
            val result = try {
                val e = debugEngine ?: LocalEngine(ctx).also { debugEngine = it }
                e.describe(text, settings)
            } catch (t: Throwable) {
                "Error: ${t.javaClass.simpleName}: ${t.message}"
            }
            post { phonemes = result; phonemesBusy = false }
        }
    }

    override fun onCleared() {
        tts?.shutdown()
        worker.execute { debugEngine?.close() }
        worker.shutdown()
        network.shutdown()
        super.onCleared()
    }

    companion object {
        const val SAMPLE = "שלום עולם! היום ה-12/05/2024, והשעה 14:30. Hello world, this is a test."
    }
}
