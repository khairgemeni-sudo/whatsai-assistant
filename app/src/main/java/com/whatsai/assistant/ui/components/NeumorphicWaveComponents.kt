package com.whatsai.assistant.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatsai.assistant.ui.theme.BrandEmerald
import com.whatsai.assistant.ui.theme.InkPrimary
import com.whatsai.assistant.ui.theme.InkSecondary
import com.whatsai.assistant.ui.theme.LavenderHighlight
import com.whatsai.assistant.ui.theme.LavenderShadowDark
import com.whatsai.assistant.ui.theme.LavenderSheetTop
import com.whatsai.assistant.ui.theme.LavenderSurface
import com.whatsai.assistant.ui.theme.LavenderTile
import com.whatsai.assistant.ui.theme.NavyCard
import com.whatsai.assistant.ui.theme.NavyDeep
import com.whatsai.assistant.ui.theme.NavyGlowStroke
import com.whatsai.assistant.ui.theme.NavySearchPill
import com.whatsai.assistant.ui.theme.NavyTop
import com.whatsai.assistant.ui.theme.PeriwinkleBright
import com.whatsai.assistant.ui.theme.PeriwinkleGlow
import com.whatsai.assistant.ui.theme.TextMutedOnNavy
import com.whatsai.assistant.ui.theme.TextOnNavy

/**
 * S-Curve Wave Sheet Shape (Exact organic peel/wave divider from the uploaded UI design!)
 */
val SCurveTopSheetShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val waveTop = 0f
    val waveMid = 44f
    val waveDrop = 88f

    moveTo(0f, waveTop)
    cubicTo(
        w * 0.14f, waveMid * 0.85f,
        w * 0.34f, waveMid * 0.95f,
        w * 0.54f, waveMid
    )
    cubicTo(
        w * 0.78f, waveMid * 1.05f,
        w * 0.92f, waveMid * 1.35f,
        w, waveDrop
    )
    lineTo(w, h)
    lineTo(0f, h)
    close()
}

/**
 * Top Curved Notch Header (matching the cloud icon, centered raised user avatar hump, and menu icon!)
 */
@Composable
fun NeumorphicWaveTopHeader(
    darkHeader: Boolean,
    isAssistantActive: Boolean,
    activeAgentLabel: String,
    onCloudClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onMenuClick: () -> Unit
) {
    val bgTop = if (darkHeader) NavyTop else LavenderSheetTop
    val bgSub = if (darkHeader) Color(0xFF1A1F42) else Color(0xFFE1E6F7)
    val iconTint = if (darkHeader) Color.White else InkPrimary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgTop)
            .statusBarsPadding()
            .height(74.dp)
    ) {
        // Subtle sculpted wave hump behind center avatar (matching the uploaded UI header!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val humpPath = Path().apply {
                moveTo(0f, h * 0.68f)
                lineTo(w * 0.34f, h * 0.68f)
                cubicTo(
                    w * 0.41f, h * 0.68f,
                    w * 0.44f, h * 0.16f,
                    w * 0.50f, h * 0.16f
                )
                cubicTo(
                    w * 0.56f, h * 0.16f,
                    w * 0.59f, h * 0.68f,
                    w * 0.66f, h * 0.68f
                )
                lineTo(w, h * 0.68f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path = humpPath, color = bgSub)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp)
        ) {
            IconButton(onClick = onMenuClick) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "القائمة",
                    tint = iconTint
                )
            }

            // Center Raised Neumorphic Avatar Circle with Active Indicator
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset(y = (-4).dp)
                    .size(46.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = CircleShape,
                        ambientColor = if (darkHeader) Color.Black else LavenderShadowDark,
                        spotColor = if (darkHeader) PeriwinkleGlow else LavenderShadowDark
                    )
                    .clip(CircleShape)
                    .background(
                        if (darkHeader) Brush.linearGradient(listOf(Color(0xFF2B3366), NavyDeep))
                        else Brush.linearGradient(listOf(LavenderHighlight, LavenderSurface))
                    )
                    .border(
                        width = 1.4.dp,
                        color = if (isAssistantActive) BrandEmerald
                        else if (darkHeader) NavyGlowStroke.copy(alpha = 0.5f)
                        else LavenderHighlight,
                        shape = CircleShape
                    )
                    .clickable { onAvatarClick() }
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = activeAgentLabel,
                    tint = if (isAssistantActive) BrandEmerald else iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(onClick = onCloudClick) {
                Icon(
                    imageVector = Icons.Default.CloudDone,
                    contentDescription = "الوكلاء والسحابة",
                    tint = if (isAssistantActive) PeriwinkleBright else iconTint.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * Recessed Dark Pill Search / Status Bar (matching the "Search..." pill in the dark upper section!)
 */
@Composable
fun RecessedNavySearchBar(
    placeholderText: String,
    trailingBadge: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(NavySearchPill)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF0E1229), Color(0xFF2F3870))
                ),
                shape = RoundedCornerShape(22.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = placeholderText,
            color = TextMutedOnNavy,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = trailingBadge,
                color = PeriwinkleBright,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = TextMutedOnNavy,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

/**
 * Glowing "MyDocs"-style Hero Card inside the Midnight Indigo Upper Zone!
 * Features the signature top-right neon periwinkle edge glow, folder/AI gradient badge,
 * title + subtitle stats, glowing progress bar, and remaining quota label!
 */
@Composable
fun GlowingMidnightHeroCard(
    title: String,
    subtitle: String,
    statusLine: String,
    progressRatio: Float,
    remainingQuotaLabel: String,
    isEnabled: Boolean,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progressRatio.coerceIn(0.06f, 1f),
        label = "heroProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = PeriwinkleGlow.copy(alpha = 0.35f),
                spotColor = PeriwinkleGlow.copy(alpha = 0.55f)
            )
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF283063),
                        NavyCard,
                        Color(0xFF151936)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 500f)
                )
            )
            .border(
                width = 1.6.dp,
                brush = Brush.linearGradient(
                    colors = if (isEnabled) {
                        listOf(PeriwinkleBright, BrandEmerald, Color(0x22303975))
                    } else {
                        listOf(PeriwinkleBright.copy(alpha = 0.85f), PeriwinkleGlow.copy(alpha = 0.35f), Color(0x18FFFFFF))
                    }
                ),
                shape = RoundedCornerShape(28.dp)
            )
            .clickable { onClick() }
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // Neon Pink/Purple Document-AI Squircle Icon (matching MyDocs icon!)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(
                                Brush.linearGradient(
                                    if (isEnabled) listOf(Color(0xFFFF6CAB), Color(0xFF7366FF))
                                    else listOf(Color(0xFF39427A), Color(0xFF252C57))
                                )
                            )
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column {
                        Text(
                            text = title,
                            color = TextOnNavy,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = subtitle,
                            color = TextMutedOnNavy,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Active / Stopped Pill Badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isEnabled) BrandEmerald.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isEnabled) BrandEmerald else Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isEnabled) "نشط ⚡" else "متوقف",
                        color = if (isEnabled) Color(0xFF6EE7B7) else TextMutedOnNavy,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Text(
                text = statusLine,
                color = TextOnNavy.copy(alpha = 0.88f),
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Glowing Neon Blue/Periwinkle Progress Bar (exact match to MyDocs storage bar!)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                ) {
                    val trackRadius = CornerRadius(12f, 12f)
                    drawRoundRect(
                        color = Color(0xFF10142D),
                        size = size,
                        cornerRadius = trackRadius
                    )
                    val barW = (size.width * animatedProgress).coerceAtLeast(18f)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            if (isEnabled) listOf(PeriwinkleGlow, PeriwinkleBright, BrandEmerald)
                            else listOf(PeriwinkleGlow, PeriwinkleBright)
                        ),
                        size = Size(barW, size.height),
                        cornerRadius = trackRadius
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isEnabled) "اضغط للإيقاف الفوري" else "اضغط لتشغيل المراقبة الذكية",
                        color = PeriwinkleBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = remainingQuotaLabel,
                        color = TextMutedOnNavy,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

/**
 * Soft Neumorphic 3x2 Squircle Grid Tile (exact match to Assets / Stuff / Mountain / Results tiles!)
 */
@Composable
fun NeumorphicSquircleTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColors: List<Color>,
    isHighlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier.clickable { onClick() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(82.dp)
                .shadow(
                    elevation = if (isHighlighted) 12.dp else 7.dp,
                    shape = RoundedCornerShape(26.dp),
                    ambientColor = LavenderShadowDark,
                    spotColor = if (isHighlighted) accentColors.first().copy(alpha = 0.45f) else LavenderShadowDark
                )
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(LavenderHighlight, LavenderTile, Color(0xFFE7ECF9)),
                        start = Offset(0f, 0f),
                        end = Offset(180f, 180f)
                    )
                )
                .border(
                    width = if (isHighlighted) 1.8.dp else 1.2.dp,
                    color = if (isHighlighted) accentColors.first() else LavenderHighlight,
                    shape = RoundedCornerShape(26.dp)
                )
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(accentColors)
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = Color.White,
                    modifier = Modifier.size(23.dp)
                )
            }
        }

        Text(
            text = title,
            color = InkPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            color = if (isHighlighted) accentColors.first() else InkSecondary,
            fontSize = 10.5.sp,
            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Soft Neumorphic Card Container used across settings, agents, vault, and chat tabs!
 */
@Composable
fun NeumorphicSoftCard(
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    cornerRadius: Dp = 26.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(cornerRadius),
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(cornerRadius),
                ambientColor = LavenderShadowDark,
                spotColor = LavenderShadowDark
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    listOf(LavenderHighlight, LavenderTile)
                )
            )
            .border(
                width = if (isSelected) 1.8.dp else 1.2.dp,
                color = if (isSelected) PeriwinkleGlow else LavenderHighlight,
                shape = RoundedCornerShape(cornerRadius)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

/**
 * Sculpted Curved Bottom Dock + Elevated Center Circular Action Orb
 * (Matches the bottom curved bar + central circular cloud-sync/power button in both screens of the design!)
 */
@Composable
fun NeumorphicWaveBottomBar(
    selectedTab: Int,
    savedCount: Int,
    isAssistantEnabled: Boolean,
    darkModeDock: Boolean = false,
    onSelectTab: (Int) -> Unit,
    onCenterPowerToggle: () -> Unit
) {
    val barBg = if (darkModeDock) NavyDeep else LavenderSheetTop
    val dockSurface = if (darkModeDock) Color(0xFF1C2247) else LavenderHighlight
    val inactiveIcon = if (darkModeDock) TextMutedOnNavy else InkSecondary
    val activeIcon = if (darkModeDock) PeriwinkleBright else PeriwinkleGlow

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .height(92.dp)
    ) {
        // Curved Bottom Dock Bar
        Surface(
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                    ambientColor = if (darkModeDock) Color.Black else LavenderShadowDark,
                    spotColor = if (darkModeDock) PeriwinkleGlow else LavenderShadowDark
                )
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(
                    Brush.verticalGradient(listOf(dockSurface, barBg))
                )
                .border(
                    width = 1.dp,
                    color = if (darkModeDock) NavyGlowStroke.copy(alpha = 0.28f) else Color.White,
                    shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceAround,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp)
            ) {
                DockNavItem(
                    icon = Icons.Default.Home,
                    label = "الرئيسية",
                    selected = selectedTab == 0,
                    activeColor = activeIcon,
                    inactiveColor = inactiveIcon,
                    onClick = { onSelectTab(0) }
                )
                DockNavItem(
                    icon = Icons.Default.Hub,
                    label = "الوكلاء",
                    selected = selectedTab == 1,
                    activeColor = activeIcon,
                    inactiveColor = inactiveIcon,
                    onClick = { onSelectTab(1) }
                )

                // Space for Center Floating Neumorphic Orb
                Spacer(modifier = Modifier.width(66.dp))

                DockNavItem(
                    icon = Icons.Default.BookmarkAdded,
                    label = if (savedCount > 0) "السجل ($savedCount)" else "السجل",
                    selected = selectedTab == 2,
                    activeColor = activeIcon,
                    inactiveColor = inactiveIcon,
                    onClick = { onSelectTab(2) }
                )
                DockNavItem(
                    icon = Icons.AutoMirrored.Filled.Chat,
                    label = "الدردشة",
                    selected = selectedTab == 3,
                    activeColor = activeIcon,
                    inactiveColor = inactiveIcon,
                    onClick = { onSelectTab(3) }
                )
            }
        }

        // Center Raised Neumorphic Action Orb (Power ON/OFF Quick Toggle!)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(62.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    ambientColor = if (isAssistantEnabled) BrandEmerald else PeriwinkleGlow,
                    spotColor = if (isAssistantEnabled) BrandEmerald else PeriwinkleGlow
                )
                .clip(CircleShape)
                .background(
                    if (darkModeDock) {
                        Brush.linearGradient(listOf(Color(0xFF283166), NavyDeep))
                    } else {
                        Brush.linearGradient(listOf(Color.White, LavenderSurface))
                    }
                )
                .border(
                    width = 2.dp,
                    brush = Brush.linearGradient(
                        if (isAssistantEnabled) listOf(BrandEmerald, PeriwinkleBright)
                        else listOf(Color.White, PeriwinkleGlow.copy(alpha = 0.55f))
                    ),
                    shape = CircleShape
                )
                .clickable { onCenterPowerToggle() }
        ) {
            // Circular outer arc accent matching the curved refresh/sync arrow in the mockup
            Canvas(modifier = Modifier.size(40.dp)) {
                drawArc(
                    color = if (isAssistantEnabled) BrandEmerald.copy(alpha = 0.35f)
                    else PeriwinkleGlow.copy(alpha = 0.25f),
                    startAngle = -40f,
                    sweepAngle = 250f,
                    useCenter = false,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
            Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = if (isAssistantEnabled) "إيقاف المساعد" else "تشغيل المساعد",
                tint = if (isAssistantEnabled) BrandEmerald
                else if (darkModeDock) PeriwinkleBright
                else NavyTop,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun DockNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) activeColor else inactiveColor,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
            color = if (selected) activeColor else inactiveColor
        )
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (selected) activeColor else Color.Transparent)
        )
    }
}
