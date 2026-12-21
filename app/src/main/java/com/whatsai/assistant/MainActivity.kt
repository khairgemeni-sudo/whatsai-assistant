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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.NotificationsActive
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.whatsai.assistant.data.AiProvider
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AnswerRecord
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.DisplayMode
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import com.whatsai.assistant.service.AssistantMonitorService
import com.whatsai.assistant.service.WhatsAppNotificationListener
import com.whatsai.assistant.ui.theme.WhatsAITheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WhatsAITheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AssistantDashboardScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantDashboardScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AssistantPreferences(context) }
    val settings by prefs.settingsFlow.collectAsState(initial = AssistantSettings())
    val statusMessage by AnswerHistoryRepository.statusMessage.collectAsState()
    val history by AnswerHistoryRepository.history.collectAsState()

    var hasNotificationListener by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasMediaAndPostNotif by remember { mutableStateOf(hasRuntimePermissions(context)) }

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

    var apiKeyInput by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var modelInput by remember(settings.modelName) { mutableStateOf(settings.modelName) }
    var endpointInput by remember(settings.apiEndpoint) { mutableStateOf(settings.apiEndpoint) }
    var promptInput by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var selectedProvider by remember(settings.aiProvider) { mutableStateOf(settings.aiProvider) }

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
                        Text("WhatsAI - مساعد واتساب الذكي", fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. MASTER ON / OFF POWER CARD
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

            // 2. DISPLAY MODE SELECTOR (Floating Bubble vs Heads-Up Notification vs Both)
            DisplayModeCard(
                currentMode = settings.displayMode,
                onSelectMode = { mode ->
                    scope.launch { prefs.setDisplayMode(mode) }
                }
            )

            // 3. PERMISSIONS CHECKLIST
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

            // 4. CUSTOM AI CONFIGURATION CARD
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "🤖 إعدادات الذكاء الاصطناعي المخصص",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedProvider == AiProvider.GEMINI,
                            onClick = {
                                selectedProvider = AiProvider.GEMINI
                                modelInput = "gemini-2.5-flash"
                                endpointInput =
                                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
                            },
                            label = { Text("Google Gemini Vision") }
                        )
                        FilterChip(
                            selected = selectedProvider == AiProvider.OPENAI_COMPATIBLE,
                            onClick = {
                                selectedProvider = AiProvider.OPENAI_COMPATIBLE
                                modelInput = "gpt-4o-mini"
                                endpointInput = "https://api.openai.com/v1/chat/completions"
                            },
                            label = { Text("OpenAI / Custom API") }
                        )
                    }

                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("مفتاح الـ API (API Key)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("اسم النموذج (Model)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = endpointInput,
                        onValueChange = { endpointInput = it },
                        label = { Text("رابط الخادم المخصص (API Endpoint)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        label = { Text("تعليمات الذكاء الاصطناعي المخصصة (System Prompt)") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    prefs.updateAiConfig(
                                        provider = selectedProvider,
                                        apiKey = apiKeyInput,
                                        endpoint = endpointInput,
                                        modelName = modelInput,
                                        systemPrompt = promptInput
                                    )
                                    Toast.makeText(context, "تم حفظ إعدادات الذكاء الاصطناعي", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("حفظ الإعدادات", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    prefs.updateAiConfig(
                                        provider = selectedProvider,
                                        apiKey = apiKeyInput,
                                        endpoint = endpointInput,
                                        modelName = modelInput,
                                        systemPrompt = promptInput
                                    )
                                    prefs.setEnabled(true)
                                    val demoBitmap = createSampleQuestionBitmap()
                                    ImageQuestionPipeline.processIncomingWhatsAppImage(
                                        context = context,
                                        bitmap = demoBitmap,
                                        senderName = "تجربة محاكاة واتساب",
                                        sourceKey = "demo_${System.currentTimeMillis()}"
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("اختبار فوري")
                        }
                    }
                }
            }

            // 5. RECENT ANSWERS HISTORY
            RecentAnswersSection(history = history)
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
                        fontSize = 13.sp,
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
                    text = "طريقة ظهور الإجابة داخل واتساب",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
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
                    text = "الصلاحيات المطلوبة للعمل التلقائي",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            PermissionRow(
                title = "1. قراءة إشعارات صور واتساب",
                granted = hasNotificationAccess,
                onClick = onRequestNotificationAccess
            )
            PermissionRow(
                title = "2. الفقاعة العائمة فوق واتساب",
                granted = hasOverlay,
                onClick = onRequestOverlay
            )
            PermissionRow(
                title = "3. التقاط الصور الفوري وإظهار الإشعار المنسدل",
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

@Composable
private fun RecentAnswersSection(history: List<AnswerRecord>) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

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
                text = "📜 سجل آخر الإجابات الفورية",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.primary
            )

            if (history.isEmpty()) {
                Text(
                    text = "لا توجد إجابات بعد. بمجرد استلام صورة سؤال على واتساب والمفتاح شغّال، ستظهر الإجابة فوراً في إشعار منسدل أو فقاعة عائمة وهنا في السجل.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                history.forEach { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${item.sender} • ${item.timestamp}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(item.aiAnswer))
                                    Toast.makeText(context, "تم نسخ الإجابة", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "نسخ",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.aiAnswer,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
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
    val bmp = Bitmap.createBitmap(800, 320, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 38f
    }
    canvas.drawText("Question: What is the capital of Yemen", 50f, 130f, paint)
    canvas.drawText("and what is 15 * 12?", 50f, 200f, paint)
    return bmp
}
