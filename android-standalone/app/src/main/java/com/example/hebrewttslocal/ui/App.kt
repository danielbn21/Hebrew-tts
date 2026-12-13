@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.hebrewttslocal.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

private const val SPEAK = 0
private const val VOICE = 1
private const val SETUP = 2

@Composable
fun App(vm: AppViewModel) {
    // First launch (or any time a model is missing): open straight on Setup so the download is the first thing seen.
    var tab by rememberSaveable { mutableIntStateOf(if (vm.allReady) SPEAK else SETUP) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(vm.message) {
        vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(title = { Text(when (tab) { SPEAK -> "Hebrew TTS"; VOICE -> "Voice"; else -> "Setup" }) })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == SPEAK, onClick = { tab = SPEAK },
                    icon = { Icon(AppIcons.Speak, contentDescription = null) }, label = { Text("Speak") },
                )
                NavigationBarItem(
                    selected = tab == VOICE, onClick = { tab = VOICE },
                    icon = { Icon(AppIcons.Voice, contentDescription = null) }, label = { Text("Voice") },
                )
                NavigationBarItem(
                    selected = tab == SETUP, onClick = { tab = SETUP },
                    icon = {
                        BadgedBox(badge = { if (!vm.allReady) Badge() }) { Icon(AppIcons.Download, contentDescription = null) }
                    },
                    label = { Text("Setup") },
                )
            }
        },
        floatingActionButton = {
            if (tab == VOICE && vm.allReady) {
                ExtendedFloatingActionButton(
                    onClick = { vm.speak(vm.sampleText) },
                    icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                    text = { Text("Test voice") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
            when (tab) {
                SPEAK -> SpeakScreen(vm, onSetup = { tab = SETUP })
                VOICE -> VoiceScreen(vm, onSetup = { tab = SETUP })
                else -> SetupScreen(vm)
            }
        }
    }

    vm.sheetLang?.let { VoiceSheet(vm, it) }
}
