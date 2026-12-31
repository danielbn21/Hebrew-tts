package com.example.hebrewttslocal.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.hebrewttslocal.ModelStore
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    var toDelete by remember { mutableStateOf<ModelStore.InstalledVoice?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!vm.allReady) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Download the voices to get started", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "One-time download of about ${vm.missingMb} MB. After that everything works offline. Wi-Fi recommended.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        SectionHeader("Voice models")
        for (g in vm.groups) {
            ListItem(
                headlineContent = { Text(g.title) },
                supportingContent = { Text(if (g.ready) g.subtitle else "${g.subtitle} · ~${g.missingMb} MB") },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (g.lang != null) TextButton(onClick = { vm.sheetLang = g.lang }) { Text("Change") }
                        if (g.ready) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = "Downloaded", tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(AppIcons.Download, contentDescription = "Not downloaded", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }

        if (vm.lfmInstalled) DeleteLfm(vm)

        if (vm.downloading) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(vm.statusLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
        vm.downloadError?.let {
            Text(
                "Download failed: $it\nPress the button to resume.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (!vm.allReady) {
            Button(
                onClick = { vm.startDownload() },
                enabled = !vm.downloading,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(AppIcons.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (vm.downloading) "Downloading…" else "Download all · ~${vm.missingMb} MB")
            }
        }

        InstalledVoices(vm) { toDelete = it }

        SectionHeader("Use everywhere")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "In Android's text-to-speech settings, choose \"Hebrew TTS (on device)\" as the preferred engine.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = {
                    try { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                    catch (e: Exception) {
                        Toast.makeText(ctx, "Open Settings > System > Languages > Text-to-speech", Toast.LENGTH_LONG).show()
                    }
                }) { Text("Open Android TTS settings") }
            }
        }
    }

    toDelete?.let { v ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete ${v.label}?") },
            text = { Text("This removes the voice (${mb(v.sizeBytes)} MB) from this phone. You can download it again later.") },
            confirmButton = { TextButton(onClick = { vm.deleteVoice(v); toDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun mb(bytes: Long) = ((bytes + 524_288) / 1_048_576).coerceAtLeast(1)

/** Every voice on the phone, grouped by language: tap one to use it, or delete the ones you do not need. */
@Composable
private fun InstalledVoices(vm: AppViewModel, onDelete: (ModelStore.InstalledVoice) -> Unit) {
    if (vm.installed.isEmpty()) return
    SectionHeader("Installed voices")
    for (hebrew in listOf(true, false)) {
        val voices = vm.installed.filter { it.hebrew == hebrew }
        if (voices.isEmpty()) continue
        Text(
            if (hebrew) "Hebrew" else "English",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        for (v in voices) {
            ListItem(
                leadingContent = { RadioButton(selected = v.current, onClick = { vm.useInstalled(v) }) },
                headlineContent = { Text(v.label) },
                supportingContent = { Text("${mb(v.sizeBytes)} MB" + if (v.current) " · in use" else "") },
                trailingContent = {
                    IconButton(onClick = { onDelete(v) }, enabled = !v.current) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${v.label}")
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = !v.current) { vm.useInstalled(v) },
            )
        }
    }
    Text(
        "The voice in use can't be deleted. Pick another one first.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}
