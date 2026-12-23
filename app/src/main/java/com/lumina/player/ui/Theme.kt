package com.lumina.player.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

object LuminaColors {
    val Bg = Color(0xFF070816)
    val BgSoft = Color(0xFF0E1030)
    val Panel = Color(0xFF12143A)
    val Accent = Color(0xFF8E9BFF)
    val Heart = Color(0xFFB57BFF)
}

@Composable
fun LuminaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LuminaColors.Accent,
            onPrimary = Color.White,
            background = LuminaColors.Bg,
            onBackground = Color.White,
            surface = LuminaColors.Panel,
            onSurface = Color.White,
        )
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
