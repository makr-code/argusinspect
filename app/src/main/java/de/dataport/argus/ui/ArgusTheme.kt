package de.dataport.argus.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF245F60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA8EFED),
    onPrimaryContainer = Color(0xFF002020),
    secondary = Color(0xFF4A6362),
    background = Color(0xFFF5FAF8),
    surface = Color(0xFFF5FAF8)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8CD3D1),
    onPrimary = Color(0xFF003737),
    primaryContainer = Color(0xFF004F50),
    onPrimaryContainer = Color(0xFFA8EFED),
    secondary = Color(0xFFB0CCCA),
    background = Color(0xFF0F1515),
    surface = Color(0xFF0F1515)
)

@Composable
fun ArgusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}
