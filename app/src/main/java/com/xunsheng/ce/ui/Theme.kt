package com.xunsheng.ce.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 循声 · 浅色主题色板（与网页版保持一致） */
val Accent = Color(0xFF4C6FFF)
val AccentSoft = Color(0xFFEEF2FF)
val Accent2 = Color(0xFF12B886)
val Accent2Soft = Color(0xFFE8F8F2)
val Warn = Color(0xFFF5A524)
val Danger = Color(0xFFF2555A)

val Bg = Color(0xFFF4F6FB)
val Bg2 = Color(0xFFFFFFFF)
val Bg3 = Color(0xFFEEF2FD)
val Line = Color(0xFFE6EAF2)

val Ink = Color(0xFF111926)
val Body = Color(0xFF3B465C)
val Dim = Color(0xFF7A8699)
val Dim2 = Color(0xFFA7B0C2)

private val LightColors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent2,
    onSecondary = Color.White,
    tertiary = Warn,
    background = Bg,
    onBackground = Ink,
    surface = Bg2,
    onSurface = Ink,
    surfaceVariant = Bg3,
    onSurfaceVariant = Body,
    outline = Line,
    error = Danger
)

@Composable
fun NceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
