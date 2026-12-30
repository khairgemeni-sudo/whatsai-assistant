package com.whatsai.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.data.ConversationThreadMode
import com.whatsai.assistant.data.DisplayMode
import com.whatsai.assistant.data.ImageSendStrategy
import com.whatsai.assistant.data.QaVaultDatabase
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import com.whatsai.assistant.pipeline.NetworkSpeedChecker
import com.whatsai.assistant.pipeline.NetworkSpeedTier
import com.whatsai.assistant.service.AssistantMonitorService
import com.whatsai.assistant.service.WhatsAppNotificationListener
import com.whatsai.assistant.ui.AgentsAndQuotasTab
import com.whatsai.assistant.ui.DirectAgentChatTab
import com.whatsai.assistant.ui.QaVaultTab
import com.whatsai.assistant.ui.components.GlowingMidnightHeroCard
import com.whatsai.assistant.ui.components.NeumorphicSoftCard
import com.whatsai.assistant.ui.components.NeumorphicSquircleTile
import com.whatsai.assistant.ui.components.NeumorphicWaveBottomBar
import com.whatsai.assistant.ui.components.NeumorphicWaveTopHeader
import com.whatsai.assistant.ui.components.RecessedNavySearchBar
import com.whatsai.assistant.ui.components.SCurveTopSheetShape
import com.whatsai.assistant.ui.theme.BrandAmber
import com.whatsai.assistant.ui.theme.BrandCyan
import com.whatsai.assistant.ui.theme.BrandEmerald
import com.whatsai.assistant.ui.theme.BrandRose
import com.whatsai.assistant.ui.theme.InkPrimary
import com.whatsai.assistant.ui.theme.InkSecondary
import com.whatsai.assistant.ui.theme.LavenderHighlight
import com.whatsai.assistant.ui.theme.LavenderShadowDark
import com.whatsai.assistant.ui.theme.LavenderSheetTop
import com.whatsai.assistant.ui.theme.LavenderSurface
import com.whatsai.assistant.ui.theme.NavyDeep
import com.whatsai.assistant.ui.theme.NavyTop
import com.whatsai.assistant.ui.theme.PeriwinkleGlow
import com.whatsai.assistant.ui.theme.WhatsAITheme
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WhatsAITheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    WhatsAIMainApp()
                }
            }
        }
    }
}

@Composable
fun WhatsAIMainApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AssistantPreferences(context) }
    val vaultDb = remember { QaVaultDatabase.getInstance(context) }
    val settings by prefs.settingsFlow.collectAsState(initial = AssistantSettings())
    val savedQaList by vaultDb.qaListFlow.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    val activeAgent = remember(settings.agents) {
        settings.agents.firstOrNull { it.isActiveForImages } ?: settings.agents.firstOrNull()
    }
    val activeShortName = activeAgent?.name?.substringBefore(" (") ?: "Gemini Pro"

    LaunchedEffect(settings.isEnabled) {
        if (settings.isEnabled) {
            AssistantMonitorService.start(context)
        }
    }

    // Left Screen of Mockup (Dark Top + Light Wave Sheet) on Home/Chat;
    // Right Screen of Mockup (Light Top + Dark Wave Dock) on Vault!
    val useDarkTopHeader = selectedTab == 0 || selectedTab == 1
    val useDarkBottomDock = selectedTab == 2

    Scaffold(
        containerColor = LavenderSurface,
        topBar = {
            NeumorphicWaveTopHeader(
                darkHeader = useDarkTopHeader,
                isAssistantActive = settings.isEnabled,
                activeAgentLabel = activeShortName,
                onCloudClick = { selectedTab = 1 },
                onAvatarClick = { selectedTab = 1 },
                onMenuClick = {
                    selectedTab = (selectedTab + 1) % 4
                }
            )
        },
        bottomBar = {
            NeumorphicWaveBottomBar(
                selectedTab = selectedTab,
                savedCount = savedQaList.size,
                isAssistantEnabled = settings.isEnabled,
                darkModeDock = useDarkBottomDock,
                onSelectTab = { selectedTab = it },
                onCenterPowerToggle = {
                    val turnOn = !settings.isEnabled
                    scope.launch {
                        prefs.setEnabled(turnOn)
                        if (turnOn) {
                            AssistantMonitorService.start(context)
                            Toast.makeText(context, "⚡ تم تشغيل المساعد بالخلفية", Toast.LENGTH_SHORT).show()
                        } else {
                            AssistantMonitorService.stop(context)
                            Toast.makeText(context, "تم إيقاف المساعد", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Hidden mobile viewport host behind UI for WebView session execution
            AndroidView(
                modifier = Modifier
                    .width(360.dp)
                    .height(640.dp),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        alpha = 0.01f
                        isClickable = false
                        isFocusable = false
                        DirectSubscriptionWebEngine.attachActivityHost(this)
                    }
                }
            )

            when (selectedTab) {
                0 -> ControlHomeTab(
                    settings = settings,
                    prefs = prefs,
                    savedQaCount = savedQaList.size,
                    onJumpToAgents = { selectedTab = 1 },
                    onJumpToVault = { selectedTab = 2 },
                    onJumpToChat = { selectedTab = 3 }
                )
                1 -> AgentsAndQuotasTab(
                    settings = settings,
                    prefs = prefs
                )
                2 -> QaVaultTab(
                    agents = settings.agents,
                    vaultDb = vaultDb
                )
                3 -> DirectAgentChatTab(
                    settings = settings,
                    prefs = prefs,
                    vaultDb = vaultDb,
                    onOpenAgentsTab = { selectedTab = 1 }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ControlHomeTab(
    settings: AssistantSettings,
    prefs: AssistantPreferences,
    savedQaCount: Int,
    onJumpToAgents: () -> Unit,
    onJumpToVault: () -> Unit,
    onJumpToChat: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusMessage by AnswerHistoryRepository.statusMessage.collectAsState()
    val numFmt = remember { NumberFormat.getNumberInstance(Locale.US) }
    val scrollState = rememberScrollState()

    var hasNotificationListener by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasMediaAndPostNotif by remember { mutableStateOf(hasRuntimePermissions(context)) }
    var networkTier by remember { mutableStateOf(NetworkSpeedChecker.detectSpeedTier(context)) }
    var promptInput by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationListener = isNotificationListenerEnabled(context)
                hasOverlayPermission = Settings.canDrawOverlays(context)
                hasMediaAndPostNotif = hasRuntimePermissions(context)
                networkTier = NetworkSpeedChecker.detectSpeedTier(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasMediaAndPostNotif = hasRuntimePermissions(context)
    }

    val activeAgent = remember(settings.agents) {
        (settings.agents.firstOrNull { it.isActiveForImages } ?: settings.agents.first()).normalizedForToday()
    }
    val activeShortName = activeAgent.name.substringBefore(" (")

    val warningAgents = remember(settings.agents) {
        settings.agents.map { it.normalizedForToday() }.filter {
            it.isActiveForImages && (it.isNearImageLimit() || it.hasReachedImageLimit())
        }
    }

    val toggleMasterPower: () -> Unit = {
        val turnOn = !settings.isEnabled
        scope.launch {
            prefs.setEnabled(turnOn)
            if (turnOn) {
                AssistantMonitorService.start(context)
                Toast.makeText(context, "⚡ تم تشغيل المساعد بالخلفية", Toast.LENGTH_SHORT).show()
            } else {
                AssistantMonitorService.stop(context)
                Toast.makeText(context, "تم إيقاف المساعد تماماً", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LavenderSurface)
            .verticalScroll(scrollState)
    ) {
        // =========================================================================
        // 1. TOP MIDNIGHT INDIGO ZONE (Exact match to Left Screen of Uploaded UI!)
        // Recessed Search Pill + Glowing "MyDocs"-style WhatsAI Pro Hero Card
        // =========================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(NavyTop, NavyDeep, Color(0xFF0E1128))
                    )
                )
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            RecessedNavySearchBar(
                placeholderText = "ابحث في الأسئلة المحفوظة ($savedQaCount سؤال)...",
                trailingBadge = when (networkTier) {
                    NetworkSpeedTier.FAST -> "🚀 نت سريع"
                    NetworkSpeedTier.WEAK -> "📶 نت ضعيف"
                    NetworkSpeedTier.OFFLINE -> "⚠️ بلا نت"
                },
                onClick = onJumpToVault
            )

            GlowingMidnightHeroCard(
                title = "WhatsAI Pro",
                subtitle = "$savedQaCount سؤال محفوظ • $activeShortName (${activeAgent.selectedModel})",
                statusLine = statusMessage,
                progressRatio = activeAgent.usageRatio().coerceAtLeast(0.18f),
                remainingQuotaLabel = "متبقي ${activeAgent.remainingImagesToday()} صورة اليوم",
                isEnabled = settings.isEnabled,
                icon = Icons.Default.AutoAwesome,
                onClick = toggleMasterPower
            )
        }

        // =========================================================================
        // 2. CURVED S-WAVE LAVENDER-ICE NEUMORPHIC SHEET (Overlapping Dark Zone!)
        // Contains the exact 3x2 Neumorphic Squircle Tile Grid + Detailed Controls
        // =========================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-42).dp)
                .shadow(
                    elevation = 16.dp,
                    shape = SCurveTopSheetShape,
                    ambientColor = Color.Black.copy(alpha = 0.25f),
                    spotColor = LavenderShadowDark
                )
                .clip(SCurveTopSheetShape)
                .background(
                    Brush.verticalGradient(
                        listOf(LavenderSheetTop, LavenderSurface)
                    )
                )
                .padding(start = 20.dp, end = 20.dp, top = 54.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Advance Daily Image Limit Warning (if approaching quota)
            if (warningAgents.isNotEmpty()) {
                ProactiveImageQuotaBanner(warningAgents = warningAgents, onManage = onJumpToAgents)
            }

            // ---------------------------------------------------------------------
            // 3x2 NEUMORPHIC SQUIRCLE QUICK-ACTION TILES (Exact Match to Mockup!)
            // ---------------------------------------------------------------------
            val strategyLabel = when (settings.imageSendStrategy) {
                ImageSendStrategy.AUTO_SMART -> ".تلقائي ذكي"
                ImageSendStrategy.EXTRACT_TEXT_ONLY -> ".نص سريع"
                ImageSendStrategy.DIRECT_IMAGE -> ".صورة مباشرة"
            }
            val displayLabel = when (settings.displayMode) {
                DisplayMode.FLOATING_BUBBLE -> ".فقاعة عائمة"
                DisplayMode.HEADS_UP_NOTIFICATION -> ".إشعار منسدل"
                DisplayMode.BOTH -> ".فقاعة + إشعار"
            }
            val scopeLabel = when {
                settings.monitorAllGalleryImages && settings.monitorScreenshots -> ".كل الصور + اللقطات"
                settings.monitorScreenshots -> ".واتساب + اللقطات"
                settings.monitorAllGalleryImages -> ".كاميرا + واتساب"
                else -> ".واتساب فقط"
            }
            val allPermsGranted = hasNotificationListener && hasOverlayPermission && hasMediaAndPostNotif

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Tile 1: Active AI Model Switcher (Warm Folder Amber Gradient like "Assets")
                    NeumorphicSquircleTile(
                        title = activeShortName,
                        subtitle = ".تبديل الوكيل",
                        icon = Icons.Default.Hub,
                        accentColors = listOf(Color(0xFFFFB347), Color(0xFFFF8C00)),
                        isHighlighted = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val currentIdx = settings.agents.indexOfFirst { it.id == activeAgent.id }
                            val nextAgent = settings.agents[(currentIdx + 1) % settings.agents.size]
                            scope.launch {
                                prefs.selectExclusiveAgentForImages(nextAgent.id)
                                if (nextAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                                    val isGem = nextAgent.id == "builtin_gemini" ||
                                        nextAgent.protocol == AgentProtocol.GEMINI
                                    DirectSubscriptionWebEngine.prewarmSessionInBackground(context, isGem)
                                }
                                Toast.makeText(
                                    context,
                                    "⚡ تم التحويل إلى ${nextAgent.name.substringBefore(" (")}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )

                    // Tile 2: Image vs Text OCR Mode (Golden Folder Gradient like "Stuff")
                    NeumorphicSquircleTile(
                        title = "وضع الإرسال",
                        subtitle = strategyLabel,
                        icon = Icons.Default.Bolt,
                        accentColors = listOf(Color(0xFFFFA726), Color(0xFFF57C00)),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val next = when (settings.imageSendStrategy) {
                                ImageSendStrategy.AUTO_SMART -> ImageSendStrategy.EXTRACT_TEXT_ONLY
                                ImageSendStrategy.EXTRACT_TEXT_ONLY -> ImageSendStrategy.DIRECT_IMAGE
                                ImageSendStrategy.DIRECT_IMAGE -> ImageSendStrategy.AUTO_SMART
                            }
                            scope.launch { prefs.setImageSendStrategy(next) }
                        }
                    )

                    // Tile 3: Gallery / WhatsApp Capture Scope (Sky Blue Gradient like "Mountain")
                    NeumorphicSquircleTile(
                        title = "التقاط الصور",
                        subtitle = scopeLabel,
                        icon = Icons.Default.PhotoLibrary,
                        accentColors = listOf(Color(0xFF38BDF8), Color(0xFF2563EB)),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                prefs.setMonitorAllGalleryImages(!settings.monitorAllGalleryImages)
                            }
                        }
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Tile 4: Instant Bubble/Notification Style (Pink/Coral Waveform Gradient like "Record")
                    NeumorphicSquircleTile(
                        title = "ظهور الحل",
                        subtitle = displayLabel,
                        icon = Icons.Default.NotificationsActive,
                        accentColors = listOf(Color(0xFFFF5E9E), Color(0xFFEC4899)),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val next = when (settings.displayMode) {
                                DisplayMode.BOTH -> DisplayMode.FLOATING_BUBBLE
                                DisplayMode.FLOATING_BUBBLE -> DisplayMode.HEADS_UP_NOTIFICATION
                                DisplayMode.HEADS_UP_NOTIFICATION -> DisplayMode.BOTH
                            }
                            scope.launch { prefs.setDisplayMode(next) }
                        }
                    )

                    // Tile 5: Saved Q&A Vault (Teal/Cyan Chart Gradient like "Results")
                    NeumorphicSquircleTile(
                        title = "بنك الأسئلة",
                        subtitle = ".$savedQaCount محفوظ",
                        icon = Icons.Default.BookmarkAdded,
                        accentColors = listOf(Color(0xFF2DD4BF), Color(0xFF0284C7)),
                        modifier = Modifier.weight(1f),
                        onClick = onJumpToVault
                    )

                    // Tile 6: Direct Chat / Instant Demo Test (Royal Violet Gradient like "Project")
                    NeumorphicSquircleTile(
                        title = "الدردشة الحية",
                        subtitle = if (allPermsGranted) ".جاهز للرد" else ".تحقق الصلاحيات",
                        icon = Icons.AutoMirrored.Filled.Chat,
                        accentColors = listOf(Color(0xFF7C3AED), Color(0xFF4F46E5)),
                        modifier = Modifier.weight(1f),
                        onClick = onJumpToChat
                    )
                }
            }

            // ---------------------------------------------------------------------
            // EXCLUSIVE SINGLE ACTIVE AGENT SELECTOR (Neumorphic Radio Cards)
            // ---------------------------------------------------------------------
            NeumorphicSoftCard {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "⚡ النموذج النشط بالخلفية (وكيل منفرد)",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = InkPrimary
                    )
                    OutlinedButton(onClick = onJumpToAgents) {
                        Text("الاشتراكات", fontSize = 11.sp)
                    }
                }
                Text(
                    text = "يعمل نموذج واحد فقط بالخلفية بأقصى سرعة وأنت داخل واتساب — عند اختيار نموذج يتوقف الآخر تلقائياً:",
                    fontSize = 12.sp,
                    color = InkSecondary
                )

                settings.agents.forEach { agent ->
                    val clean = agent.normalizedForToday()
                    val shortName = agent.name.substringBefore(" (")
                    val isSelected = agent.isActiveForImages

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (isSelected) PeriwinkleGlow.copy(alpha = 0.11f)
                                else LavenderSurface.copy(alpha = 0.7f)
                            )
                            .border(
                                width = if (isSelected) 1.6.dp else 1.dp,
                                color = if (isSelected) PeriwinkleGlow else LavenderHighlight,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .clickable {
                                scope.launch {
                                    prefs.selectExclusiveAgentForImages(agent.id)
                                    if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                                        val isGem = agent.id == "builtin_gemini" ||
                                            agent.protocol == AgentProtocol.GEMINI
                                        DirectSubscriptionWebEngine.prewarmSessionInBackground(context, isGem)
                                    }
                                    Toast.makeText(
                                        context,
                                        "⚡ يعمل ($shortName) بالخلفية الآن بأقصى سرعة",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        scope.launch {
                                            prefs.selectExclusiveAgentForImages(agent.id)
                                            if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                                                val isGem = agent.id == "builtin_gemini" ||
                                                    agent.protocol == AgentProtocol.GEMINI
                                                DirectSubscriptionWebEngine.prewarmSessionInBackground(context, isGem)
                                            }
                                            Toast.makeText(
                                                context,
                                                "⚡ يعمل ($shortName) بالخلفية الآن بأقصى سرعة",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                )
                                Column {
                                    Text(
                                        text = buildString {
                                            append(if (agent.isReady()) "🟢 " else "⚪ ")
                                            append(shortName)
                                        },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = InkPrimary
                                    )
                                    Text(
                                        text = "النموذج: ${agent.selectedModel}",
                                        fontSize = 11.sp,
                                        color = InkSecondary
                                    )
                                }
                            }
                            Text(
                                text = if (isSelected) "نشط بالخلفية ⚡" else "متوقف",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSelected) PeriwinkleGlow else InkSecondary
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "توكن: ${numFmt.format(clean.tokensUsedToday)} / ${numFmt.format(clean.dailyTokenLimit)}",
                                fontSize = 11.sp,
                                color = InkSecondary
                            )
                            Text(
                                text = "صور اليوم: ${clean.imagesSentToday}/${clean.dailyImageLimit}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (clean.hasReachedImageLimit()) BrandRose
                                else if (clean.isNearImageLimit()) BrandAmber
                                else PeriwinkleGlow
                            )
                        }
                        LinearProgressIndicator(
                            progress = { clean.usageRatio() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = PeriwinkleGlow,
                            trackColor = LavenderSurface
                        )
                    }
                }
            }

            // ---------------------------------------------------------------------
            // DEDICATED SCREENSHOTS AUTO-SOLVE TOGGLE CARD
            // ---------------------------------------------------------------------
            NeumorphicSoftCard(isSelected = settings.monitorScreenshots, cornerRadius = 22.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "📸 حل لقطات الشاشة تلقائياً (Screenshots)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            color = InkPrimary
                        )
                        Text(
                            text = "بمجرد أخذ لقطة شاشة لأي سؤال من أي تطبيق أو موقع أو اختبار، يقرأها المساعد فوراً ويعرض الحل فوق الشاشة!",
                            fontSize = 11.5.sp,
                            color = InkSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.monitorScreenshots,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                prefs.setMonitorScreenshots(enabled)
                                Toast.makeText(
                                    context,
                                    if (enabled) "✅ تم تفعيل حل لقطات الشاشة تلقائياً" else "تم إيقاف حل لقطات الشاشة",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = PeriwinkleGlow
                        )
                    )
                }
            }

            // ---------------------------------------------------------------------
            // SMART IMAGE VS EXTRACTED TEXT STRATEGY CARD
            // ---------------------------------------------------------------------
            SmartImageVsTextStrategyCard(
                currentStrategy = settings.imageSendStrategy,
                threadMode = settings.conversationThreadMode,
                networkTier = networkTier,
                onSelectStrategy = { strategy ->
                    scope.launch { prefs.setImageSendStrategy(strategy) }
                },
                onSelectThreadMode = { mode ->
                    scope.launch { prefs.setConversationThreadMode(mode) }
                }
            )

            // ---------------------------------------------------------------------
            // PERMISSIONS CHECKLIST CARD
            // ---------------------------------------------------------------------
            PermissionsChecklistCard(
                hasNotificationAccess = hasNotificationListener,
                hasOverlay = hasOverlayPermission,
                hasRuntimePerms = hasMediaAndPostNotif,
                onRequestNotificationAccess = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onRequestOverlay = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                },
                onRequestRuntimePerms = {
                    val perms = buildList {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                            add(Manifest.permission.READ_MEDIA_IMAGES)
                        } else {
                            add(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                }
            )

            // ---------------------------------------------------------------------
            // SYSTEM PROMPT & INSTANT BACKGROUND DEMO TEST CARD
            // ---------------------------------------------------------------------
            NeumorphicSoftCard {
                Text(
                    text = "⚙️ توجيهات الحل واختبار الخلفية الفوري",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = InkPrimary
                )
                OutlinedTextField(
                    value = promptInput,
                    onValueChange = { promptInput = it },
                    label = { Text("تعليمات استخراج السؤال والإجابة الصحيحة") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                prefs.setSystemPrompt(promptInput)
                                Toast.makeText(context, "تم حفظ التعليمات", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("حفظ التعليمات", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                prefs.setSystemPrompt(promptInput)
                                prefs.setEnabled(true)
                                val demoBitmap = createSampleQuestionBitmap()
                                ImageQuestionPipeline.processIncomingWhatsAppImage(
                                    context = context,
                                    bitmap = demoBitmap,
                                    senderName = "اختبار فوري",
                                    sourceKey = "demo_${System.currentTimeMillis()}"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("اختبار فوري")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProactiveImageQuotaBanner(
    warningAgents: List<AiAgentProfile>,
    onManage: () -> Unit
) {
    NeumorphicSoftCard(cornerRadius = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = BrandAmber)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "تنبيه مسبق لحد إرسال الصور اليومي",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = BrandAmber
            )
        }
        warningAgents.forEach { agent ->
            val shortName = agent.name.substringBefore(" (")
            val msg = when {
                agent.imageUploadBlockedToday -> "• $shortName: توقف عن قبول رفع الصور اليوم — يعمل الآن تلقائياً باستخراج النص العربي/الإنجليزي وإرساله بالخلفية!"
                agent.hasReachedImageLimit() -> "• $shortName: وصل للحد اليومي (${agent.dailyImageLimit} صورة) — حوّل تلقائياً إلى إرسال النصوص المستخرجة."
                else -> "• $shortName: اقترب من الحد اليومي للصور (متبقي ${agent.remainingImagesToday()} من ${agent.dailyImageLimit})، وبعدها سيتحول تلقائياً للنصوص."
            }
            Text(text = msg, fontSize = 12.sp, color = InkPrimary)
        }
        OutlinedButton(onClick = onManage, modifier = Modifier.align(Alignment.End)) {
            Text("تعديل سقف الصور", fontSize = 11.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartImageVsTextStrategyCard(
    currentStrategy: ImageSendStrategy,
    threadMode: ConversationThreadMode,
    networkTier: NetworkSpeedTier,
    onSelectStrategy: (ImageSendStrategy) -> Unit,
    onSelectThreadMode: (ConversationThreadMode) -> Unit
) {
    NeumorphicSoftCard {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = PeriwinkleGlow)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "طريقة قراءة وإرسال الصور للنماذج",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    color = InkPrimary
                )
            }

            val netBadge = when (networkTier) {
                NetworkSpeedTier.FAST -> "🚀 نت سريع"
                NetworkSpeedTier.WEAK -> "📶 نت ضعيف"
                NetworkSpeedTier.OFFLINE -> "⚠️ بلا إنترنت"
            }
            Text(
                text = netBadge,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (networkTier == NetworkSpeedTier.FAST) BrandEmerald else BrandAmber
            )
        }

        // Two primary prominent cards: Copy Text from Image vs Send Image Directly!
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val isTextMode = currentStrategy == ImageSendStrategy.EXTRACT_TEXT_ONLY
            val isImageMode = currentStrategy == ImageSendStrategy.DIRECT_IMAGE

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isTextMode) PeriwinkleGlow.copy(alpha = 0.14f) else LavenderSurface.copy(alpha = 0.75f))
                    .border(
                        width = if (isTextMode) 1.8.dp else 1.dp,
                        color = if (isTextMode) PeriwinkleGlow else LavenderHighlight,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onSelectStrategy(ImageSendStrategy.EXTRACT_TEXT_ONLY) }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "📝 نسخ النص من الصورة",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    color = if (isTextMode) PeriwinkleGlow else InkPrimary
                )
                Text(
                    text = "ينسخ النص العربي/الإنجليزي ويرسله فوراً بأقصى سرعة",
                    fontSize = 11.sp,
                    color = InkSecondary
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (isImageMode) PeriwinkleGlow.copy(alpha = 0.14f) else LavenderSurface.copy(alpha = 0.75f))
                    .border(
                        width = if (isImageMode) 1.8.dp else 1.dp,
                        color = if (isImageMode) PeriwinkleGlow else LavenderHighlight,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable { onSelectStrategy(ImageSendStrategy.DIRECT_IMAGE) }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "🖼 إرسال الصورة مباشرة",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    color = if (isImageMode) PeriwinkleGlow else InkPrimary
                )
                Text(
                    text = "يرسل الصورة كاملة للذكاء الاصطناعي (للرسوم والجداول)",
                    fontSize = 11.sp,
                    color = InkSecondary
                )
            }
        }

        FilterChip(
            selected = currentStrategy == ImageSendStrategy.AUTO_SMART,
            onClick = { onSelectStrategy(ImageSendStrategy.AUTO_SMART) },
            label = { Text("⚡ الوضع التلقائي الذكي (صورة مع النت السريع / نسخ النص مع الضعيف أو انتهاء الحد)", fontSize = 11.sp) }
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Forum, contentDescription = null, tint = PeriwinkleGlow, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "إرسال الأسئلة والنصوص في:",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = InkSecondary
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = threadMode == ConversationThreadMode.SAME_CONVERSATION,
                onClick = { onSelectThreadMode(ConversationThreadMode.SAME_CONVERSATION) },
                label = { Text("💬 نفس المحادثة الجارية", fontSize = 12.sp) }
            )
            FilterChip(
                selected = threadMode == ConversationThreadMode.NEW_CONVERSATION,
                onClick = { onSelectThreadMode(ConversationThreadMode.NEW_CONVERSATION) },
                label = { Text("✨ محادثة جديدة مستقلة", fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun PermissionsChecklistCard(
    hasNotificationAccess: Boolean,
    hasOverlay: Boolean,
    hasRuntimePerms: Boolean,
    onRequestNotificationAccess: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestRuntimePerms: () -> Unit
) {
    NeumorphicSoftCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = PeriwinkleGlow
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "الصلاحيات المطلوبة للعمل بالخلفية",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = InkPrimary
            )
        }

        PermissionRow(
            title = "1. التقاط صور إشعارات واتساب",
            granted = hasNotificationAccess,
            onClick = onRequestNotificationAccess
        )
        PermissionRow(
            title = "2. الفقاعة العائمة والعمل الخلفي فوق واتساب",
            granted = hasOverlay,
            onClick = onRequestOverlay
        )
        PermissionRow(
            title = "3. مراقبة صور الكاميرا والمعرض والواتساب الجديدة",
            granted = hasRuntimePerms,
            onClick = onRequestRuntimePerms
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LavenderSurface.copy(alpha = 0.75f))
            .border(1.dp, LavenderHighlight, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            fontSize = 12.5.sp,
            color = InkPrimary,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = BrandEmerald,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("مفعّل", color = BrandEmerald, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PeriwinkleGlow)
            ) {
                Text("تفعيل", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val cn = ComponentName(context, WhatsAppNotificationListener::class.java)
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    return flat.contains(cn.flattenToString())
}

private fun hasRuntimePermissions(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val notif = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        val media = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        notif && media
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

private fun createSampleQuestionBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(860, 360, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = 36f
    }
    canvas.drawText("سؤال: ما هي عاصمة اليمن؟", 50f, 125f, paint)
    canvas.drawText("Question: Solve 25 * 16 = ?", 50f, 215f, paint)
    return bmp
}
