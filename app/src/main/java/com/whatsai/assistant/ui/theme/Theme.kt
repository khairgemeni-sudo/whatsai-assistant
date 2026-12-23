package com.whatsai.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Modern Royal Midnight + Neon Emerald + Cyan & Amber Accents Palette (v2.4 Redesign)
val BrandEmerald = Color(0xFF10B981)
val BrandEmeraldBright = Color(0xFF34D399)
val BrandCyan = Color(0xFF06B6D4)
val BrandViolet = Color(0xFF8B5CF6)
val BrandAmber = Color(0xFFF59E0B)
val BrandRose = Color(0xFFF43F5E)

val MidnightBg = Color(0xFF070D14)
val MidnightCard = Color(0xFF101924)
val MidnightElevated = Color(0xFF182433)
val MidnightBorder = Color(0xFF233447)

private val WhatsAIPremiumColors = darkColorScheme(
    primary = BrandEmerald,
    onPrimary = Color(0xFF022C22),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = BrandCyan,
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF0E3A4D),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = BrandViolet,
    background = MidnightBg,
    surface = MidnightCard,
    surfaceVariant = MidnightElevated,
    outline = MidnightBorder,
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8)
)

private val WhatsAITypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.2.sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun WhatsAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WhatsAIPremiumColors,
        typography = WhatsAITypography,
        content = content
    )
}
