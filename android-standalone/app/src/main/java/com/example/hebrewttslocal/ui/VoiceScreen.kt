package com.example.hebrewttslocal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import com.example.hebrewttslocal.tts.Lfm3
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

private fun fmtX(v: Float) = String.format(Locale.US, "%.2f×", v)

@Composable
fun VoiceScreen(vm: AppViewModel, onSetup: () -> Unit) {
    val s = vm.settings
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!vm.allReady) ModelsBanner(vm.missingMb, onSetup)

        SectionHeader("Engine")
        var he by remember { mutableStateOf(s.heEngine) }
        var en by remember { mutableStateOf(s.enEngine) }
        var voice by remember { mutableStateOf(s.lfmVoice) }
        val lfmOptions = if (Lfm3.supported) listOf("piper" to "Piper", "lfm3" to "LFM3 (experimental)")
            else listOf("piper" to "Piper")
        Choice("Hebrew", he, lfmOptions) { he = it; s.heEngine = it; vm.refresh() }
        Choice("English", en, lfmOptions) { en = it; s.enEngine = it; vm.refresh() }
        if (he == "lfm3" || en == "lfm3") {
            Choice("LFM3 voice", voice, listOf("female" to "Female", "male" to "Male")) { voice = it; s.lfmVoice = it }
            Text(
                "LFM3 needs a 1.35 GB download and a fast phone. Check it here before using it with TalkBack.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var accent by remember { mutableStateOf(s.lfmAccent) }
            if (en == "lfm3") {
                Choice("English accent", accent, listOf("us" to "American", "gb" to "British")) { accent = it; s.lfmAccent = it }
            }
        }
        if (he == "lfm3" || en == "lfm3") {
            var smooth by remember { mutableStateOf(s.lfmSmooth) }
            Choice("LFM3 playback", if (smooth) "smooth" else "fast", listOf("smooth" to "Smooth", "fast" to "Fast start")) {
                smooth = it == "smooth"; s.lfmSmooth = smooth
            }
        }
        DeleteLfm(vm) { he = "piper"; en = "piper" }

        SectionHeader("Hebrew")
        // Piper's length_scale is "lower = faster"; the screen shows the more natural "speed" instead.
        SettingSlider("Speed", 1f / s.heLengthScale, 0.5f..2f, ::fmtX) { s.heLengthScale = 1f / it }

        SectionHeader("English")
        SettingSlider("Speed", 1f / s.enLengthScale, 0.5f..2f, ::fmtX) { s.enLengthScale = 1f / it }

        SectionHeader("Pauses (both languages)")
        val secs: (Float) -> String = { String.format(Locale.US, "%.2f s", it) }
        SettingSlider("After a sentence", s.pauseSentence, 0f..1.5f, secs, hint = "Added after . ! ?") { s.pauseSentence = it }
        SettingSlider("After a comma", s.pauseComma, 0f..1f, secs, hint = "Added after , ; :") { s.pauseComma = it }
        SettingSlider("Between paragraphs", s.pauseParagraph, 0f..2f, secs, hint = "Total silence at the end of a paragraph") { s.pauseParagraph = it }

        SectionHeader("Playback")
        SettingSlider("Extra speed", s.rate, 0.5f..2f, ::fmtX, hint = "Applied after synthesis, on top of Android's own rate") { s.rate = it }
        SettingSlider("Pitch", s.pitch, 0.5f..1.5f, { String.format(Locale.US, "%.2f", it) }) { s.pitch = it }

        SpeedCheck(vm)

        var stress by remember { mutableStateOf(s.enKeepStress) }
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Keep English stress marks", style = MaterialTheme.typography.bodyLarge)
                Text("Experimental", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = stress, onCheckedChange = { stress = it; s.enKeepStress = it })
        }
    }
}

@Composable
private fun Choice(label: String, selected: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        for ((value, name) in options) {
            FilterChip(selected = selected == value, onClick = { onPick(value) }, label = { Text(name) })
        }
    }
}

/** Always visible, so it is easy to find; disabled when there is nothing to delete. */
@Composable
fun DeleteLfm(vm: AppViewModel, onDeleted: () -> Unit = {}) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { confirm = true }, enabled = vm.lfmInstalled && !vm.downloading, modifier = Modifier.fillMaxWidth()) {
        Text(if (vm.lfmInstalled) "Delete LFM3 model and voices" else "LFM3 is not downloaded")
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete LFM3?") },
            text = { Text("Frees about 1.35 GB and switches both languages back to Piper.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.deleteLfm(); onDeleted() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

/** Shows whether the voices are made faster than they play; if not, gaps appear between sentences. */
@Composable
private fun SpeedCheck(vm: AppViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Speed check", style = MaterialTheme.typography.titleSmall)
            Text(
                vm.perf ?: "Speak something (Test voice), then press Update to see whether the phone makes speech faster than it plays.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { vm.refresh() }) { Text("Update") }
        }
    }
}
