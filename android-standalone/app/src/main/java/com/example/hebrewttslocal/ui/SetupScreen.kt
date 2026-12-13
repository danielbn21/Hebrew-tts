package com.example.hebrewttslocal.ui

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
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
}
