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
import androidx.compose.material3.MaterialTheme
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

        SectionHeader("Hebrew")
        // Piper's length_scale is "lower = faster"; the screen shows the more natural "speed" instead.
        SettingSlider("Speed", 1f / s.heLengthScale, 0.5f..2f, ::fmtX) { s.heLengthScale = 1f / it }
        SettingSlider(
            "Longest pause", s.hePauseMax, 0.15f..1.5f,
            { if (it >= 1.5f) "off" else String.format(Locale.US, "%.2f s", it) },
            hint = "Shortens silence after periods, commas and paragraphs",
        ) { s.hePauseMax = it }

        SectionHeader("English")
        SettingSlider("Speed", 1f / s.enLengthScale, 0.5f..2f, ::fmtX) { s.enLengthScale = 1f / it }

        SectionHeader("Playback")
        SettingSlider("Extra speed", s.rate, 0.5f..2f, ::fmtX, hint = "Applied after synthesis, on top of Android's own rate") { s.rate = it }
        SettingSlider("Pitch", s.pitch, 0.5f..1.5f, { String.format(Locale.US, "%.2f", it) }) { s.pitch = it }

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
