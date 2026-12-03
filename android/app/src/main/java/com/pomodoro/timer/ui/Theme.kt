package com.pomodoro.timer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF151618)
val Surface1 = Color(0xFF1D1F22)
val Surface2 = Color(0xFF26292D)
val BorderC = Color(0xFF2F3237)
val TextC = Color(0xFFECECEE)
val Muted = Color(0xFF8E9299)
val Faint = Color(0xFF5F636A)
val FocusRed = Color(0xFFE53B30)
val ShortGreen = Color(0xFF23A979)

@Composable
fun PomodoroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = FocusRed,
            background = Bg,
            surface = Surface1,
            surfaceContainerLow = Surface1,
            onBackground = TextC,
            onSurface = TextC,
            onSurfaceVariant = Muted,
        ),
        content = content,
    )
}
