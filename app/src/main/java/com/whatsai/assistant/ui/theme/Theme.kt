package com.whatsai.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ============================================================================
// Neumorphic Dual-Tone Wave Palette (Exact Match to Uploaded UI Design)
// Top Midnight Indigo Zone + Soft Lavender-Ice Neumorphic Wave Sheet
// ============================================================================

// Deep Midnight Indigo Zone (Top Hero & Dark Wave Dock)
val NavyDeep = Color(0xFF141833)
val NavyTop = Color(0xFF232952)
val NavyCard = Color(0xFF1E244B)
val NavySearchPill = Color(0xFF181D3D)
val NavyGlowStroke = Color(0xFF6B78FF)
val PeriwinkleGlow = Color(0xFF5D6BFF)
val PeriwinkleBright = Color(0xFF838FFF)

// Soft Lavender-Ice Neumorphic Zone (Curved Sheet & Squircle Tiles)
val LavenderSurface = Color(0xFFE5E9F8)
val LavenderSheetTop = Color(0xFFEEF1FC)
val LavenderTile = Color(0xFFF3F5FE)
val LavenderShadowDark = Color(0xFFC8D0EC)
val LavenderHighlight = Color(0xFFFFFFFF)

// Typography & Semantic Accents
val InkPrimary = Color(0xFF1E2345)
val InkSecondary = Color(0xFF6D759B)
val TextOnNavy = Color(0xFFF6F8FF)
val TextMutedOnNavy = Color(0xFF9BA4D0)

// Backward-compatible semantic aliases used across tabs
val BrandEmerald = Color(0xFF10B981)
val BrandEmeraldBright = Color(0xFF34D399)
val BrandCyan = PeriwinkleGlow
val BrandViolet = Color(0xFF8B5CF6)
val BrandAmber = Color(0xFFF59E0B)
val BrandRose = Color(0xFFF43F5E)

val MidnightBg = LavenderSurface
val MidnightCard = LavenderTile
val MidnightElevated = Color(0xFFDCE2F5)
val MidnightBorder = Color(0xFFC9D1EE)

private val WhatsAINeumorphicWaveColors = lightColorScheme(
    primary = PeriwinkleGlow,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE2FF),
    onPrimaryContainer = NavyDeep,
    secondary = Color(0xFF7B61FF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E1FF),
    onSecondaryContainer = NavyDeep,
    tertiary = BrandEmerald,
    background = LavenderSurface,
    surface = LavenderTile,
    surfaceVariant = Color(0xFFDFE4F6),
    outline = Color(0xFFC5CEE8),
    onBackground = InkPrimary,
    onSurface = InkPrimary,
    onSurfaceVariant = InkSecondary
)

private val WhatsAITypography = Typography(
    titleLarge = TextStyle(
        fontSize = 21.sp,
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
        colorScheme = WhatsAINeumorphicWaveColors,
        typography = WhatsAITypography,
        content = content
    )
}
