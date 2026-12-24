package com.whatsai.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Brush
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
import com.whatsai.assistant.ai.NativeAiAppBridge
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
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
import com.whatsai.assistant.ui.theme.BrandAmber
import com.whatsai.assistant.ui.theme.BrandCyan
import com.whatsai.assistant.ui.theme.BrandEmerald
import com.whatsai.assistant.ui.theme.BrandRose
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAIMainApp() {
    val context = LocalContext.current
    val prefs = remember { AssistantPreferences(context) }
    val vaultDb = remember { QaVaultDatabase.getInstance(context) }
    val settings by prefs.settingsFlow.collectAsState(initial = AssistantSettings())
    val savedQaList by vaultDb.qaListFlow.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(settings.isEnabled) {
        if (settings.isEnabled) {
            AssistantMonitorService.start(context)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(BrandEmerald, BrandCyan)
                                    )
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("WhatsAI Pro", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            Text(
                                text = "إصدار السرعة الفائقة v2.5 Turbo • وكيل نشط منفرد",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary
                )
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    colors = navColors,
                    icon = { Icon(Icons.Default.PowerSettingsNew, contentDescription = null) },
                    label = { Text("التحكم") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    colors = navColors,
                    icon = { Icon(Icons.Default.Hub, contentDescription = null) },
                    label = { Text("الوكلاء والحدود") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    colors = navColors,
                    icon = { Icon(Icons.Default.BookmarkAdded, contentDescription = null) },
                    label = { Text("الأسئلة (${savedQaList.size})") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    colors = navColors,
                    icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null) },
                    label = { Text("الدردشة") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Full mobile viewport host behind UI so WebView buttons have genuine coordinates for OS MotionEvent tapping!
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
                    onJumpToAgents = { selectedTab = 1 }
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
    onJumpToAgents: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusMessage by AnswerHistoryRepository.statusMessage.collectAsState()
    val numFmt = remember { NumberFormat.getNumberInstance(Locale.US) }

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

    val warningAgents = remember(settings.agents) {
        settings.agents.map { it.normalizedForToday() }.filter {
            it.isActiveForImages && (it.isNearImageLimit() || it.hasReachedImageLimit())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Proactive Advance Warning Banner when any active agent is near or at its Daily Image Limit!
        if (warningAgents.isNotEmpty()) {
            ProactiveImageQuotaBanner(warningAgents = warningAgents, onManage = onJumpToAgents)
        }

        // 1. Master Power ON / OFF Hero Card
        MasterPowerCard(
            isEnabled = settings.isEnabled,
            statusText = statusMessage,
            onToggle = { turnOn ->
                scope.launch {
                    prefs.setEnabled(turnOn)
                    if (turnOn) {
                        AssistantMonitorService.start(context)
                        Toast.makeText(context, "تم تشغيل المساعد الذكي", Toast.LENGTH_SHORT).show()
                    } else {
                        AssistantMonitorService.stop(context)
                        Toast.makeText(context, "تم إيقاف المساعد تماماً", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        // 2. Smart Image vs Extracted Text Mode + Network Speed & Conversation Thread Selector!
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

        // 3. Exclusive Single Active Agent Selector (Selecting one automatically stops the other for maximum speed!)
        StyledSectionCard {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "⚡ النموذج النشط حالياً (وكيل منفرد سريع)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(onClick = onJumpToAgents) {
                    Text("إدارة الاشتراكات", fontSize = 11.sp)
                }
            }
            Text(
                text = "يعمل نموذج واحد فقط بكامل السرعة بدون أي تداخل — عند اختيار نموذج يتوقف الآخر تلقائياً:",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            settings.agents.forEach { agent ->
                val clean = agent.normalizedForToday()
                val shortName = agent.name.substringBefore(" (")
                val isSelected = agent.isActiveForImages

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 0.8.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            scope.launch {
                                prefs.selectExclusiveAgentForImages(agent.id)
                                Toast.makeText(
                                    context,
                                    "⚡ تم تفعيل ($shortName) وإيقاف بقية النماذج تلقائياً",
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
                                        Toast.makeText(
                                            context,
                                            "⚡ تم تفعيل ($shortName) وإيقاف بقية النماذج تلقائياً",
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
                                    fontSize = 13.5.sp
                                )
                                Text(
                                    text = "النموذج: ${agent.selectedModel}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = if (isSelected) "نشط الآن ⚡" else "متوقف",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "توكن اليوم: ${numFmt.format(clean.tokensUsedToday)} / ${numFmt.format(clean.dailyTokenLimit)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "صور اليوم: ${clean.imagesSentToday}/${clean.dailyImageLimit}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (clean.hasReachedImageLimit()) BrandRose
                            else if (clean.isNearImageLimit()) BrandAmber
                            else BrandCyan
                        )
                    }
                    LinearProgressIndicator(
                        progress = { clean.usageRatio() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surface
                    )
                }
            }

            // Optional 1-tap launch / share to installed official Gemini & ChatGPT Android apps
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        NativeAiAppBridge.shareTextToOfficialApp(
                            context = context,
                            preferGemini = true,
                            text = "أجب باختصار شديد عن السؤال التالي:"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("↗ تطبيق Gemini الرسمي", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = {
                        NativeAiAppBridge.shareTextToOfficialApp(
                            context = context,
                            preferGemini = false,
                            text = "أجب باختصار شديد عن السؤال التالي:"
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("↗ تطبيق ChatGPT الرسمي", fontSize = 11.sp)
                }
            }
        }

        // 4. Image Detection Scope (Camera + Gallery + WhatsApp vs WhatsApp Only)
        StyledSectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = BrandCyan
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "نطاق التقاط الصور المضافة بعد التشغيل",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = settings.monitorAllGalleryImages,
                    onClick = { scope.launch { prefs.setMonitorAllGalleryImages(true) } },
                    label = { Text("الكاميرا + واتساب + المعرض", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = !settings.monitorAllGalleryImages,
                    onClick = { scope.launch { prefs.setMonitorAllGalleryImages(false) } },
                    label = { Text("واتساب فقط", fontSize = 12.sp) }
                )
            }
        }

        // 5. Display Mode Card (Heads-Up Notification vs Floating Bubble vs Both)
        DisplayModeCard(
            currentMode = settings.displayMode,
            onSelectMode = { mode ->
                scope.launch { prefs.setDisplayMode(mode) }
            }
        )

        // 6. Permissions Checklist Card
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

        // 7. Custom System Prompt & Live Multi-Agent Arabic Question Test
        StyledSectionCard {
            Text(
                text = "⚙️ توجيهات الحل واختبار العربية/الإنجليزية الفوري",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary
            )
            OutlinedTextField(
                value = promptInput,
                onValueChange = { promptInput = it },
                label = { Text("تعليمات استخراج السؤال والإجابة الصحيحة") },
                minLines = 2,
                maxLines = 4,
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
                    }
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("اختبار سؤال فوري")
                }
            }
        }
    }
}

@Composable
private fun StyledSectionCard(
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun ProactiveImageQuotaBanner(
    warningAgents: List<AiAgentProfile>,
    onManage: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BrandAmber.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, BrandAmber, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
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
                    agent.imageUploadBlockedToday -> "• $shortName: توقف عن قبول رفع الصور اليوم — يعمل الآن تلقائياً باستخراج النص العربي/الإنجليزي وإرساله بدون توقف!"
                    agent.hasReachedImageLimit() -> "• $shortName: وصل للحد اليومي (${agent.dailyImageLimit} صورة) — حوّل تلقائياً إلى إرسال النصوص المستخرجة."
                    else -> "• $shortName: اقترب من الحد اليومي للصور (متبقي ${agent.remainingImagesToday()} من ${agent.dailyImageLimit})، وبعدها سيتحول تلقائياً للنصوص."
                }
                Text(text = msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            OutlinedButton(onClick = onManage, modifier = Modifier.align(Alignment.End)) {
                Text("تعديل سقف الصور", fontSize = 11.sp)
            }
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
    StyledSectionCard {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = BrandCyan)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "وضع إرسال الصور أم استخراج النص",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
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

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = currentStrategy == ImageSendStrategy.AUTO_SMART,
                onClick = { onSelectStrategy(ImageSendStrategy.AUTO_SMART) },
                label = { Text("⚡ تلقائي ذكي (صورة مع السريع / نص مع الضعيف أو انتهاء الحد)", fontSize = 11.sp) }
            )
            FilterChip(
                selected = currentStrategy == ImageSendStrategy.EXTRACT_TEXT_ONLY,
                onClick = { onSelectStrategy(ImageSendStrategy.EXTRACT_TEXT_ONLY) },
                label = { Text("📝 استخراج النص وإرساله دائماً (فائق السرعة)", fontSize = 11.sp) }
            )
            FilterChip(
                selected = currentStrategy == ImageSendStrategy.DIRECT_IMAGE,
                onClick = { onSelectStrategy(ImageSendStrategy.DIRECT_IMAGE) },
                label = { Text("🖼 إرسال الصورة مباشرة", fontSize = 11.sp) }
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Forum, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "إرسال الأسئلة والنصوص في:",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
private fun MasterPowerCard(
    isEnabled: Boolean,
    statusText: String,
    onToggle: (Boolean) -> Unit
) {
    val gradientColors = if (isEnabled) {
        listOf(
            androidx.compose.ui.graphics.Color(0xFF065F46),
            androidx.compose.ui.graphics.Color(0xFF0F293A),
            MaterialTheme.colorScheme.surface
        )
    } else {
        listOf(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surface
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(gradientColors))
            .border(
                width = 1.6.dp,
                color = if (isEnabled) BrandEmerald else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(24.dp)
            )
            .clickable { onToggle(!isEnabled) }
            .padding(20.dp)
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
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            if (isEnabled) Brush.linearGradient(listOf(BrandEmerald, BrandCyan))
                            else Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surface,
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (isEnabled) androidx.compose.ui.graphics.Color.White
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = if (isEnabled) "المساعد الذكي نشط (ON)" else "المساعد متوقف (OFF)",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = if (isEnabled) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Switch(
                checked = isEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                    checkedTrackColor = BrandEmerald
                )
            )
        }
    }
}

@Composable
private fun DisplayModeCard(
    currentMode: DisplayMode,
    onSelectMode: (DisplayMode) -> Unit
) {
    StyledSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "طريقة ظهور السؤال والإجابة فوراً",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = currentMode == DisplayMode.HEADS_UP_NOTIFICATION,
                onClick = { onSelectMode(DisplayMode.HEADS_UP_NOTIFICATION) },
                label = { Text("إشعار منسدل") }
            )
            FilterChip(
                selected = currentMode == DisplayMode.FLOATING_BUBBLE,
                onClick = { onSelectMode(DisplayMode.FLOATING_BUBBLE) },
                label = { Text("فقاعة عائمة") }
            )
            FilterChip(
                selected = currentMode == DisplayMode.BOTH,
                onClick = { onSelectMode(DisplayMode.BOTH) },
                label = { Text("الاثنان معاً") }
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
    StyledSectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "الصلاحيات المطلوبة للعمل التلقائي",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }

        PermissionRow(
            title = "1. التقاط صور إشعارات واتساب",
            granted = hasNotificationAccess,
            onClick = onRequestNotificationAccess
        )
        PermissionRow(
            title = "2. الفقاعة العائمة فوق التطبيقات",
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
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("مفعّل", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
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
    canvas.drawColor(Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 36f
    }
    canvas.drawText("سؤال: ما هي عاصمة اليمن؟", 50f, 125f, paint)
    canvas.drawText("Question: Solve 25 * 16 = ?", 50f, 215f, paint)
    return bmp
}
