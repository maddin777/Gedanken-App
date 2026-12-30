package de.martin.gedanken.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF2F4B7C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE5F8),
    onPrimaryContainer = Color(0xFF14305F),
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF1A1C20),
    surface = Color(0xFFFAFAFC),
    onSurface = Color(0xFF1A1C20),
    onSurfaceVariant = Color(0xFF474B54),
    outline = Color(0xFF737782),
    inverseSurface = Color(0xFF2E3138),
    inverseOnSurface = Color(0xFFF1F1F6),
    inversePrimary = Color(0xFFADC6FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFADC6FF),
    onPrimary = Color(0xFF14305F),
    primaryContainer = Color(0xFF253A63),
    onPrimaryContainer = Color(0xFFE3EAFB),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE3E4EA),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE3E4EA),
    onSurfaceVariant = Color(0xFFC3C6D0),
    outline = Color(0xFF8D909B),
    inverseSurface = Color(0xFFE3E4EA),
    inverseOnSurface = Color(0xFF2E3138),
    inversePrimary = Color(0xFF2F4B7C),
)

@Composable
fun GedankenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light) {
        Surface(content = content)
    }
}
