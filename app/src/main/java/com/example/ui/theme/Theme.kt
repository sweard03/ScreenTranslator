package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val TerminalMonochromeScheme = darkColorScheme(
    primary = TerminalWhite,
    onPrimary = TerminalBlack,
    primaryContainer = Color(0xFF18181B),
    onPrimaryContainer = TerminalWhite,
    secondary = TerminalWhite,
    onSecondary = TerminalBlack,
    secondaryContainer = Color(0xFF18181B),
    onSecondaryContainer = TerminalWhite,
    tertiary = TerminalMutedWhite,
    onTertiary = TerminalBlack,
    background = TerminalBlack,
    onBackground = TerminalWhite,
    surface = TerminalBlack,
    onSurface = TerminalWhite,
    surfaceVariant = Color(0xFF121212),
    onSurfaceVariant = TerminalMutedWhite,
    outline = TerminalWhite,
    error = TerminalWhite,
    onError = TerminalBlack
)

@Composable
fun ScreenTranslatorTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TerminalMonochromeScheme,
        typography = Typography,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    ScreenTranslatorTheme(darkTheme = darkTheme, content = content)
}
