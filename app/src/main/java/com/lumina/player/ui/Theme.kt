package com.lumina.player.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

object LuminaColors {
    val Bg = Color(0xFF050B18)
    val BgSoft = Color(0xFF0B1730)
    val Panel = Color(0xCC13264B)
    val Accent = Color(0xFF4DA6FF)
    val Heart = Color(0xFFD946EF)
    val NeonViolet = Color(0xFF6366F1)
    val NeonCyan = Color(0xFF60A5FA)
    val GlassEdge = Color(0x99DCEBFF)
    val GlassTint = Color(0x442B5B9E)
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
