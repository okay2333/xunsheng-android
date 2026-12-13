package com.nce.study.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF6C8CFF)
val Accent2 = Color(0xFF3DDC97)
val Warn = Color(0xFFFFB454)
val Bg = Color(0xFF0F1115)
val Bg2 = Color(0xFF161A22)
val Bg3 = Color(0xFF1E242F)
val Line = Color(0xFF262D3A)
val Dim = Color(0xFF8D97A8)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent2,
    background = Bg,
    onBackground = Color(0xFFE8ECF4),
    surface = Bg2,
    onSurface = Color(0xFFE8ECF4),
    surfaceVariant = Bg3,
    onSurfaceVariant = Dim,
    outline = Line,
    tertiary = Warn
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4C6BE0),
    secondary = Color(0xFF12996B),
    background = Color(0xFFF7F8FA),
    surface = Color.White
)

@Composable
fun NceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}