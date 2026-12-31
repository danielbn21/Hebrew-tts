@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.hebrewttslocal.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.hebrewttslocal.VoiceOption

/** "Change voice" bottom sheet: browse Hugging Face, paste a URL, or pick files from the phone. */
@Composable
fun VoiceSheet(vm: AppViewModel, lang: Lang) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val title = if (lang == Lang.HEBREW) "Hebrew voice" else "English voice"

    var tab by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<VoiceOption?>(null) }
    var modelUrl by remember { mutableStateOf("") }
    var configUrl by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var modelUri by remember { mutableStateOf<Uri?>(null) }
    var configUri by remember { mutableStateOf<Uri?>(null) }

    ModalBottomSheet(onDismissRequest = { vm.sheetLang = null }, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)

            val labels = listOf("Browse", "URL", "File")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                labels.forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = labels.size),
                    ) { Text(label) }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> BrowseTab(vm, lang, selected) { selected = it }
                    1 -> UrlTab(modelUrl, configUrl, urlError, { modelUrl = it; urlError = null }, { configUrl = it; urlError = null })
                    else -> FileTab(vm, modelUri, configUri, { modelUri = it }, { configUri = it })
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { vm.sheetLang = null }) { Text("Cancel") }
                when (tab) {
                    0 -> {
                        val sel = selected
                        val installed = sel != null && vm.isInstalled(lang, sel)
                        Button(enabled = sel != null, onClick = { sel?.let { vm.chooseVoice(lang, it) } }) {
                            Text(
                                when {
                                    sel == null -> "Choose a voice"
                                    installed -> "Use ${sel.title}"
                                    sel.sizeMb > 0 -> "Download ${sel.title} · ~${sel.sizeMb} MB"
                                    else -> "Download ${sel.title}"
                                }
                            )
                        }
                    }
                    1 -> Button(enabled = modelUrl.isNotBlank(), onClick = { urlError = vm.chooseUrl(lang, modelUrl, configUrl) }) {
                        Text("Download & use")
                    }
                    else -> {
                        val m = modelUri
                        val c = configUri
                        if (vm.importing) CircularProgressIndicator(Modifier.size(24.dp))
                        Button(enabled = m != null && c != null && !vm.importing, onClick = { if (m != null && c != null) vm.importFiles(lang, m, c) }) {
                            Text("Use this voice")
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- Browse

@Composable
private fun BrowseTab(vm: AppViewModel, lang: Lang, selected: VoiceOption?, onSelect: (VoiceOption) -> Unit) {
    val catalog = if (lang == Lang.HEBREW) vm.heCatalog else vm.enCatalog
    LaunchedEffect(lang) { if (lang == Lang.HEBREW) vm.loadHebrewCatalog() else vm.loadEnglishCatalog() }

    var query by remember { mutableStateOf("") }
    var region by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (lang == Lang.HEBREW) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = vm.heRepo,
                    onValueChange = { vm.heRepo = it },
                    label = { Text("Hugging Face repository") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.loadHebrewCatalog(force = true) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Load voices")
                }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search voices") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val regions = catalog.options.orEmpty().map { it.region }.distinct().sorted()
            if (regions.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = region == null, onClick = { region = null }, label = { Text("All") })
                    for (r in regions) {
                        FilterChip(selected = region == r, onClick = { region = if (region == r) null else r }, label = { Text(r) })
                    }
                }
            }
        }

        val options = catalog.options
        when {
            catalog.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            catalog.error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Could not load the list: ${catalog.error}",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilledTonalButton(onClick = { if (lang == Lang.HEBREW) vm.loadHebrewCatalog(true) else vm.loadEnglishCatalog(true) }) { Text("Retry") }
                Text(
                    "You can still use the URL or File tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            options != null -> {
                val shown = options.filter { o ->
                    (region == null || o.region == region) &&
                        (query.isBlank() || o.title.contains(query, true) || o.subtitle.contains(query, true))
                }
                if (shown.isEmpty()) {
                    Text(
                        if (lang == Lang.HEBREW) "No Piper voices (.onnx with a config) found in this repository."
                        else "No voices match.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(shown, key = { it.id }) { o ->
                        val status = when {
                            vm.isCurrent(lang, o) -> " · current"
                            vm.isInstalled(lang, o) -> " · installed"
                            o.sizeMb > 0 -> " · ~${o.sizeMb} MB"
                            else -> ""
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(o) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected?.id == o.id, onClick = { onSelect(o) })
                            Column(Modifier.weight(1f)) {
                                Text(o.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    o.subtitle + status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(
                    if (lang == Lang.HEBREW) "${options.size} voice(s) found in ${vm.heRepo}"
                    else "Live list from huggingface.co/rhasspy/piper-voices",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (lang == Lang.HEBREW) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
            ) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.Warning, contentDescription = null)
                    Text(
                        "Only Hebrew voices trained on Phonikud phonemes will sound right. Other Piper voices will be garbled.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- URL

@Composable
private fun UrlTab(
    modelUrl: String, configUrl: String, error: String?,
    onModel: (String) -> Unit, onConfig: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = modelUrl, onValueChange = onModel, singleLine = true,
            label = { Text("Voice model URL (.onnx)") },
            isError = error != null,
            supportingText = { if (error != null) Text(error) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = configUrl, onValueChange = onConfig, singleLine = true,
            label = { Text("Config URL (optional)") },
            supportingText = { Text("Leave empty to use the model URL + .json") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------- File

@Composable
private fun FileTab(
    vm: AppViewModel, modelUri: Uri?, configUri: Uri?,
    onModel: (Uri) -> Unit, onConfig: (Uri) -> Unit,
) {
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onModel) }
    val pickConfig = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onConfig) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FileRow("Voice model", modelUri?.let { vm.displayName(it) ?: "chosen" } ?: ".onnx file · not chosen") {
            pickModel.launch(arrayOf("*/*"))
        }
        FileRow("Voice config", configUri?.let { vm.displayName(it) ?: "chosen" } ?: ".onnx.json file · not chosen") {
            pickConfig.launch(arrayOf("*/*"))
        }
        Text(
            "Pick both files. They are copied into the app, so you can delete the originals.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FileRow(title: String, state: String, onChoose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalButton(onClick = onChoose) { Text("Choose") }
    }
}
