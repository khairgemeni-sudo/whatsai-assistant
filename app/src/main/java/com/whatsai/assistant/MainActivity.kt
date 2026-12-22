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
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.DisplayMode
import com.whatsai.assistant.data.QaVaultDatabase
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import com.whatsai.assistant.service.AssistantMonitorService
import com.whatsai.assistant.service.WhatsAppNotificationListener
import android.widget.FrameLayout
import androidx.compose.ui.viewinterop.AndroidView
import com.whatsai.assistant.ui.AgentsAndQuotasTab
import com.whatsai.assistant.ui.DirectAgentChatTab
import com.whatsai.assistant.ui.QaVaultTab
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
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("WhatsAI Pro v2.3", fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.PowerSettingsNew, contentDescription = null) },
                    label = { Text("التحكم") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Hub, contentDescription = null) },
                    label = { Text("الوكلاء والتوكن") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.BookmarkAdded, contentDescription = null) },
                    label = { Text("الأسئلة (${savedQaList.size})") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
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
            // Full mobile viewport host (alpha 0.01f, non-clickable to user touches) behind UI so WebView buttons have genuine coordinates for OS MotionEvent tapping!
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
    var promptInput by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationListener = isNotificationListenerEnabled(context)
                hasOverlayPermission = Settings.canDrawOverlays(context)
                hasMediaAndPostNotif = hasRuntimePermissions(context)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Master Power ON / OFF Card
        MasterPowerCard(
            isEnabled = settings.isEnabled,
            statusText = statusMessage,
            onToggle = { turnOn ->
                scope.launch {
                    prefs.setEnabled(turnOn)
                    if (turnOn) {
                        AssistantMonitorService.start(context)
                        Toast.makeText(context, "تم تشغيل المساعد لمراقبة الصور الجديدة", Toast.LENGTH_SHORT).show()
                    } else {
                        AssistantMonitorService.stop(context)
                        Toast.makeText(context, "تم إيقاف المساعد تماماً", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        // 2. Choose Which Agent(s) Answer Incoming Images (Gemini, OpenAI, Both together, or Custom!)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "🤖 اختر الوكيل المجيب على صور الأسئلة",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(onClick = onJumpToAgents) {
                        Text("إدارة الحسابات", fontSize = 11.sp)
                    }
                }
                Text(
                    text = "يمكنك تفعيل وكيل واحد (مثل Gemini أو OpenAI) أو تفعيل الاثنين معاً والوكلاء المخصصين للمقارنة وحفظ الإجابات!",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    settings.agents.forEach { agent ->
                        val clean = agent.normalizedForToday()
                        FilterChip(
                            selected = agent.isActiveForImages,
                            onClick = {
                                scope.launch {
                                    prefs.toggleAgentForImages(agent.id, !agent.isActiveForImages)
                                }
                            },
                            label = {
                                Text(
                                    text = buildString {
                                        append(if (agent.isReady()) "✅ " else "⚠️ ")
                                        append("${agent.name} (${agent.selectedModel})")
                                    },
                                    fontSize = 12.sp
                                )
                            }
                        )
                        // Mini token bar per agent right on the home screen
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${agent.name}: ${numFmt.format(clean.tokensUsedToday)} / ${numFmt.format(clean.dailyTokenLimit)} توكن",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${(clean.usageRatio() * 100).toInt()}%",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { clean.usageRatio() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }
        }

        // 3. Image Detection Scope (Camera + Gallery + WhatsApp copies vs WhatsApp Only)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "نطاق التقاط الصور المضافة حديثاً للمعرض",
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
                        label = { Text("كل صورة جديدة (كاميرا + واتساب + المعرض)", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = !settings.monitorAllGalleryImages,
                        onClick = { scope.launch { prefs.setMonitorAllGalleryImages(false) } },
                        label = { Text("واتساب فقط", fontSize = 11.sp) }
                    )
                }
            }
        }

        // 4. Display Mode Card (Heads-Up Notification vs Floating Bubble vs Both)
        DisplayModeCard(
            currentMode = settings.displayMode,
            onSelectMode = { mode ->
                scope.launch { prefs.setDisplayMode(mode) }
            }
        )

        // 5. Permissions Checklist Card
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

        // 6. Custom System Prompt & Live Multi-Agent Test Simulation
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "⚙️ توجيهات الحل المخصصة واختبار الوكلاء",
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
                        Text("حفظ التعليمات")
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
                                    senderName = "اختبار كاميرا/واتساب",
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
}

@Composable
private fun MasterPowerCard(
    isEnabled: Boolean,
    statusText: String,
    onToggle: (Boolean) -> Unit
) {
    val gradientColors = if (isEnabled) {
        listOf(
            MaterialTheme.colorScheme.primaryContainer,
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
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.horizontalGradient(gradientColors))
            .border(
                width = 1.5.dp,
                color = if (isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(22.dp)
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
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(
                            if (isEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (isEnabled) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = if (isEnabled) "المساعد شغّال الآن (ON)" else "المساعد متوقف (OFF)",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Switch(
                checked = isEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary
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
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "الصلاحيات المطلوبة",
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
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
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
    val bmp = Bitmap.createBitmap(820, 340, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 36f
    }
    canvas.drawText("Question: What is the capital of Yemen", 45f, 130f, paint)
    canvas.drawText("and solve: 25 * 16 = ?", 45f, 205f, paint)
    return bmp
}
