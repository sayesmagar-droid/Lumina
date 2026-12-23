package com.lumina.player.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

object LuminaColors {
    val Bg = Color(0xFF02040A)
    val BgSoft = Color(0xFF07101F)
    val Panel = Color(0xFF0D1830)
    val Accent = Color(0xFF00E5FF)
    val Heart = Color(0xFFFF3D9A)
    val NeonViolet = Color(0xFF8B5CFF)
    val NeonCyan = Color(0xFF00F0FF)
    val GlassEdge = Color(0x66FFFFFF)
    val GlassTint = Color(0x22FFFFFF)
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
