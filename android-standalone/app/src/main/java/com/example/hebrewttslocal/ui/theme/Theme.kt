package com.example.hebrewttslocal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Indigo scheme taken from the app icon.
private val Light = lightColorScheme(
    primary = Color(0xFF4355B9), onPrimary = Color.White,
    primaryContainer = Color(0xFFDEE0FF), onPrimaryContainer = Color(0xFF00105C),
    secondaryContainer = Color(0xFFDEE0FF), onSecondaryContainer = Color(0xFF00105C),
    tertiaryContainer = Color(0xFFFFDEA6), onTertiaryContainer = Color(0xFF261900),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8FD), onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFBF8FD), onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFE3E1EC), onSurfaceVariant = Color(0xFF46464F),
    surfaceContainer = Color(0xFFF0EDF1), surfaceContainerHigh = Color(0xFFEAE7EC),
    outline = Color(0xFF767680),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFBAC3FF), onPrimary = Color(0xFF08218A),
    primaryContainer = Color(0xFF293CA0), onPrimaryContainer = Color(0xFFDEE0FF),
    secondaryContainer = Color(0xFF293CA0), onSecondaryContainer = Color(0xFFDEE0FF),
    tertiaryContainer = Color(0xFF5E4200), onTertiaryContainer = Color(0xFFFFDEA6),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121316), onBackground = Color(0xFFE4E1E6),
    surface = Color(0xFF121316), onSurface = Color(0xFFE4E1E6),
    surfaceVariant = Color(0xFF46464F), onSurfaceVariant = Color(0xFFC7C5D0),
    surfaceContainer = Color(0xFF1F1F23), surfaceContainerHigh = Color(0xFF292A2D),
    outline = Color(0xFF90909A),
)

@Composable
fun HebrewTtsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
