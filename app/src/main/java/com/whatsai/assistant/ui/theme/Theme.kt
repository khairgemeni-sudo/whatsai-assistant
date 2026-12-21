package com.whatsai.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WhatsAIDarkColors = darkColorScheme(
    primary = Color(0xFF25D366),
    onPrimary = Color(0xFF072E25),
    primaryContainer = Color(0xFF075E54),
    onPrimaryContainer = Color(0xFFD9FDD3),
    secondary = Color(0xFF00A884),
    background = Color(0xFF0B141A),
    surface = Color(0xFF111B21),
    surfaceVariant = Color(0xFF202C33),
    onBackground = Color(0xFFE9EDEF),
    onSurface = Color(0xFFE9EDEF),
    onSurfaceVariant = Color(0xFF8696A0)
)

@Composable
fun WhatsAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WhatsAIDarkColors,
        content = content
    )
}
