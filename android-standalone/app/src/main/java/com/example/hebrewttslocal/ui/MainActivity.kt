package com.example.hebrewttslocal.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.hebrewttslocal.ui.theme.HebrewTtsTheme

/** Material 3 app: Speak / Voice / Setup tabs. Opens on Setup until the models are downloaded. */
class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { HebrewTtsTheme { App(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
