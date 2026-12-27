package com.whatsai.assistant.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.auth.DirectWebSubscriptionLoginDialog
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.ui.components.GlowingMidnightHeroCard
import com.whatsai.assistant.ui.components.SCurveTopSheetShape
import com.whatsai.assistant.ui.theme.LavenderShadowDark
import com.whatsai.assistant.ui.theme.LavenderSheetTop
import com.whatsai.assistant.ui.theme.LavenderSurface
import com.whatsai.assistant.ui.theme.NavyDeep
import com.whatsai.assistant.ui.theme.NavyTop
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Hub
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush

@Composable
fun AgentsAndQuotasTab(
    settings: AssistantSettings,
    prefs: AssistantPreferences
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiClient = remember { CustomAiClient() }

    var showAddProviderForm by remember { mutableStateOf(false) }
    var showGeminiDirectLogin by remember { mutableStateOf(false) }
    var showChatGptDirectLogin by remember { mutableStateOf(false) }

    // Auto-sync cookie detection on open so if user already logged into Gemini Pro or ChatGPT Plus,
    // it stays marked connected automatically!
    LaunchedEffect(settings.agents.size) {
        settings.agents.forEach { agent ->
            if (agent.id == "builtin_gemini" && agent.authMode == AuthMode.WEB_SUBSCRIPTION && !agent.webSessionConnected) {
                if (DirectSubscriptionWebEngine.hasActiveCookies(isGemini = true)) {
                    prefs.upsertAgent(agent.copy(webSessionConnected = true))
                }
            } else if (agent.id == "builtin_openai" && agent.authMode == AuthMode.WEB_SUBSCRIPTION && !agent.webSessionConnected) {
                if (DirectSubscriptionWebEngine.hasActiveCookies(isGemini = false)) {
                    prefs.upsertAgent(agent.copy(webSessionConnected = true))
                }
            }
        }
    }

    // 1. Direct Zero-Cost Gemini Pro Subscription Login Window (`gemini.google.com`)
    if (showGeminiDirectLogin) {
        DirectWebSubscriptionLoginDialog(
            isGemini = true,
            onConnected = { tier, models, activeModel ->
                showGeminiDirectLogin = false
                scope.launch {
                    val base = settings.agents.firstOrNull { it.id == "builtin_gemini" }
                        ?: AiAgentProfile.defaultBuiltInAgents().first()
                    prefs.upsertAgent(
                        base.copy(
                            authMode = AuthMode.WEB_SUBSCRIPTION,
                            webSessionConnected = true,
                            baseUrl = DirectSubscriptionWebEngine.GEMINI_WEB_URL,
                            subscriptionTier = tier,
                            availableModels = models,
                            selectedModel = activeModel.ifBlank { models.firstOrNull().orEmpty() },
                            isActiveForImages = true
                        )
                    )
                    Toast.makeText(
                        context,
                        "✅ تم ربط اشتراكك وجلب (${models.size}) نموذج حديث من حسابك مباشرة!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { showGeminiDirectLogin = false }
        )
    }

    // 2. Direct Zero-Cost ChatGPT Plus Subscription Login Window (`chatgpt.com`)
    if (showChatGptDirectLogin) {
        DirectWebSubscriptionLoginDialog(
            isGemini = false,
            onConnected = { tier, models, activeModel ->
                showChatGptDirectLogin = false
                scope.launch {
                    val base = settings.agents.firstOrNull { it.id == "builtin_openai" }
                        ?: AiAgentProfile.defaultBuiltInAgents()[1]
                    prefs.upsertAgent(
                        base.copy(
                            authMode = AuthMode.WEB_SUBSCRIPTION,
                            webSessionConnected = true,
                            baseUrl = DirectSubscriptionWebEngine.CHATGPT_WEB_URL,
                            subscriptionTier = tier,
                            availableModels = models,
                            selectedModel = activeModel.ifBlank { models.firstOrNull().orEmpty() },
                            isActiveForImages = true
                        )
                    )
                    Toast.makeText(
                        context,
                        "✅ تم ربط اشتراكك في ChatGPT وجلب (${models.size}) نموذج حديث مباشرة!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { showChatGptDirectLogin = false }
        )
    }

    val totalUsed = settings.agents.sumOf { it.normalizedForToday().tokensUsedToday }
    val totalCeiling = settings.agents.sumOf { it.normalizedForToday().dailyTokenLimit }.coerceAtLeast(1L)
    val totalRatio = (totalUsed.toFloat() / totalCeiling.toFloat()).coerceIn(0.08f, 1f)
    val activeNow = settings.agents.firstOrNull { it.isActiveForImages } ?: settings.agents.first()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LavenderSurface)
            .verticalScroll(rememberScrollState())
    ) {
        // Upper Midnight Indigo Hero Section (Matching Uploaded UI!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(NavyTop, NavyDeep, Color(0xFF0E1128)))
                )
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 54.dp)
        ) {
            GlowingMidnightHeroCard(
                title = "الوكلاء والحدود",
                subtitle = "النموذج النشط: ${activeNow.name.substringBefore(" (")} • ${activeNow.selectedModel}",
                statusLine = "استخدم اشتراكك الشخصي المباشر في Gemini Pro و ChatGPT Plus بالخلفية بدون مفاتيح API أو رسوم إضافية.",
                progressRatio = totalRatio,
                remainingQuotaLabel = "متبقي ${activeNow.remainingImagesToday()} صورة اليوم",
                isEnabled = activeNow.isReady(),
                icon = Icons.Default.Hub,
                onClick = {
                    if (activeNow.id == "builtin_gemini") showGeminiDirectLogin = true
                    else if (activeNow.id == "builtin_openai") showChatGptDirectLogin = true
                }
            )
        }

        // Curved S-Wave Lavender-Ice Neumorphic Sheet
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-40).dp)
                .shadow(
                    elevation = 14.dp,
                    shape = SCurveTopSheetShape,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = LavenderShadowDark
                )
                .clip(SCurveTopSheetShape)
                .background(Brush.verticalGradient(listOf(LavenderSheetTop, LavenderSurface)))
                .padding(start = 16.dp, end = 16.dp, top = 48.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Direct Zero-Fee Consumer Subscription Card (Gemini Pro & ChatGPT Plus)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.4.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "💎 اشتراكك الشخصي المباشر (0$ رسوم API — بالخلفية!)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = "سجّل دخولك مرة واحدة لحسابك في Gemini Pro أو ChatGPT Plus ليعمل المساعد بالخلفية بصمت وسرعة فائقة وأنت داخل واتساب!",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showGeminiDirectLogin = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("اشتراك Gemini Pro", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { showChatGptDirectLogin = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("اشتراك ChatGPT Plus", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Individual Agent Cards
            settings.agents.forEach { agent ->
                AgentProfileCard(
                    agent = agent,
                    aiClient = aiClient,
                    onOpenDirectSubscriptionLogin = {
                        if (agent.id == "builtin_gemini") {
                            showGeminiDirectLogin = true
                        } else if (agent.id == "builtin_openai") {
                            showChatGptDirectLogin = true
                        }
                    },
                    onSaveAgent = { updated ->
                        scope.launch {
                            prefs.upsertAgent(updated)
                            Toast.makeText(context, "تم حفظ إعدادات ${updated.name}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onResetTokens = {
                        scope.launch { prefs.resetTodayTokens(agent.id) }
                    },
                    onDelete = if (agent.id != "builtin_gemini" && agent.id != "builtin_openai") {
                        {
                            scope.launch {
                                prefs.deleteCustomAgent(agent.id)
                                Toast.makeText(context, "تم حذف الموقع المخصص", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else null
                )
            }

            // Optional External Website / Provider via URL + Key
            if (!showAddProviderForm) {
                OutlinedButton(
                    onClick = { showAddProviderForm = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("إضافة موقع خارجي آخر (الرابط + المفتاح + جلب النماذج)", fontWeight = FontWeight.Bold)
                }
            } else {
                AddCustomProviderCard(
                    aiClient = aiClient,
                    onAdded = { newAgent ->
                        scope.launch {
                            prefs.upsertAgent(newAgent)
                            showAddProviderForm = false
                            Toast.makeText(context, "تمت إضافة ${newAgent.name} وجلب ${newAgent.availableModels.size} نموذج!", Toast.LENGTH_LONG).show()
                        }
                    },
                    onCancel = { showAddProviderForm = false }
                )
            }
        }
    }
}

@Composable
private fun TotalQuotaSummaryCard(agents: List<AiAgentProfile>) {
    val numFmt = remember { NumberFormat.getNumberInstance(Locale.US) }
    val totalUsed = agents.sumOf { it.normalizedForToday().tokensUsedToday }
    val totalCeiling = agents.sumOf { it.normalizedForToday().dailyTokenLimit }.coerceAtLeast(1L)
    val ratio = (totalUsed.toFloat() / totalCeiling.toFloat()).coerceIn(0f, 1f)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("📊 إجمالي استهلاك التوكن اليومي", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    text = "${numFmt.format(totalUsed)} / ${numFmt.format(totalCeiling)}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(6.dp)),
                color = if (ratio > 0.85f) Color(0xFFFF6E6E) else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Text(
                text = "النموذج النشط حالياً (يعمل منفرداً بأقصى سرعة): ${
                    agents.firstOrNull { it.isActiveForImages }?.name?.substringBefore(" (") ?: "غير محدد"
                }",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AgentProfileCard(
    agent: AiAgentProfile,
    aiClient: CustomAiClient,
    onOpenDirectSubscriptionLogin: () -> Unit,
    onSaveAgent: (AiAgentProfile) -> Unit,
    onResetTokens: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val numFmt = remember { NumberFormat.getNumberInstance(Locale.US) }
    val isBuiltInConsumerAgent = agent.id == "builtin_gemini" || agent.id == "builtin_openai"

    var authMode by remember(agent.authMode) { mutableStateOf(agent.authMode) }
    var baseUrl by remember(agent.baseUrl) { mutableStateOf(agent.baseUrl) }
    var apiKey by remember(agent.apiKeyOrToken) { mutableStateOf(agent.apiKeyOrToken) }
    var dailyLimitText by remember(agent.dailyTokenLimit) { mutableStateOf(agent.dailyTokenLimit.toString()) }
    var dailyImageLimitText by remember(agent.dailyImageLimit) { mutableStateOf(agent.dailyImageLimit.toString()) }
    var selectedModel by remember(agent.selectedModel) { mutableStateOf(agent.selectedModel) }
    var modelsList by remember(agent.availableModels) { mutableStateOf(agent.availableModels) }
    var tierBadge by remember(agent.subscriptionTier) { mutableStateOf(agent.subscriptionTier) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var showModelMenu by remember { mutableStateOf(false) }

    val cleanAgent = agent.normalizedForToday()
    val ratio = cleanAgent.usageRatio()
    val imgRatio = cleanAgent.imageUsageRatio()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.2.dp,
                color = if (agent.isActiveForImages && agent.isReady()) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: Name + Subscription Status + Active Switch
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🤖 ${agent.name}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (authMode == AuthMode.WEB_SUBSCRIPTION) {
                            if (agent.webSessionConnected) "🟢 متصل باشتراكك الشخصي المباشر (بدون مفاتيح • 0$ رسوم)"
                            else "⚪ اضغط زر تسجيل الدخول بالأسفل لتفعيل اشتراكك المباشر"
                        } else {
                            "الاشتراك: $tierBadge"
                        },
                        fontSize = 12.sp,
                        color = if (agent.isReady()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = agent.isActiveForImages,
                        onCheckedChange = { checked ->
                            onSaveAgent(agent.copy(isActiveForImages = checked))
                        }
                    )
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "حذف", tint = Color(0xFFFF8A80))
                        }
                    }
                }
            }

            // Dual Progress Bars: 1) Daily Token Usage + 2) Daily Image Upload Limit & Advance Warning!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "⚡ التوكن اليومي: ${numFmt.format(cleanAgent.tokensUsedToday)} / ${numFmt.format(cleanAgent.dailyTokenLimit)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onResetTokens) {
                        Text("تصفير اليوم", fontSize = 11.sp)
                    }
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when {
                        ratio >= 0.9f -> Color(0xFFF43F5E)
                        ratio >= 0.7f -> Color(0xFFF59E0B)
                        else -> MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surface
                )

                // Daily Image Upload Counter & Warning Bar
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "🖼 الصور المرسلة اليوم: ${cleanAgent.imagesSentToday} / ${cleanAgent.dailyImageLimit}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (cleanAgent.hasReachedImageLimit()) Color(0xFFF43F5E)
                        else if (cleanAgent.isNearImageLimit()) Color(0xFFF59E0B)
                        else MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = when {
                            cleanAgent.imageUploadBlockedToday -> "⚠️ محوّل تلقائياً للنص"
                            cleanAgent.hasReachedImageLimit() -> "🔔 انتهى حد الصور (يرسل نصاً)"
                            cleanAgent.isNearImageLimit() -> "⏳ متبقي ${cleanAgent.remainingImagesToday()} صور"
                            else -> "متاح (${cleanAgent.remainingImagesToday()} متبقية)"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (cleanAgent.hasReachedImageLimit()) Color(0xFFF43F5E)
                        else if (cleanAgent.isNearImageLimit()) Color(0xFFF59E0B)
                        else MaterialTheme.colorScheme.secondary
                    )
                }
                LinearProgressIndicator(
                    progress = { imgRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when {
                        cleanAgent.hasReachedImageLimit() -> Color(0xFFF43F5E)
                        cleanAgent.isNearImageLimit() -> Color(0xFFF59E0B)
                        else -> MaterialTheme.colorScheme.secondary
                    },
                    trackColor = MaterialTheme.colorScheme.surface
                )
            }

            // Mode switcher for Gemini / ChatGPT: Direct Subscription (Default, No Keys!) vs External API Key
            if (isBuiltInConsumerAgent) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = authMode == AuthMode.WEB_SUBSCRIPTION,
                        onClick = {
                            authMode = AuthMode.WEB_SUBSCRIPTION
                            onSaveAgent(agent.copy(authMode = AuthMode.WEB_SUBSCRIPTION))
                        },
                        label = { Text("💎 اشتراكي المباشر (بدون مفاتيح)", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = authMode == AuthMode.API_KEY,
                        onClick = {
                            authMode = AuthMode.API_KEY
                            val apiDefaultUrl = if (agent.id == "builtin_gemini") {
                                "https://generativelanguage.googleapis.com/v1beta"
                            } else {
                                "https://api.openai.com/v1"
                            }
                            baseUrl = apiDefaultUrl
                            onSaveAgent(agent.copy(authMode = AuthMode.API_KEY, baseUrl = apiDefaultUrl))
                        },
                        label = { Text("مفتاح API (اختياري)", fontSize = 11.sp) }
                    )
                }
            }

            if (authMode == AuthMode.WEB_SUBSCRIPTION) {
                Button(
                    onClick = onOpenDirectSubscriptionLogin,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (agent.webSessionConnected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = if (agent.webSessionConnected) Icons.Default.CheckCircle
                        else Icons.AutoMirrored.Filled.Login,
                        contentDescription = null,
                        tint = if (agent.webSessionConnected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (agent.webSessionConnected) {
                            "متصل بحسابك المباشر ✅ (اضغط لفتح حسابك أو تبديل النموذج)"
                        } else {
                            if (agent.id == "builtin_gemini") "تسجيل دخول حساب Gemini Pro المباشر (بدون مفتاح)"
                            else "تسجيل دخول حساب ChatGPT Plus المباشر (بدون مفتاح)"
                        },
                        color = if (agent.webSessionConnected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }

                // Model selector + Live Model Refresh from logged-in Web Subscription!
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showModelMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "النموذج: $selectedModel (${modelsList.size})",
                                maxLines = 1,
                                fontSize = 12.sp
                            )
                        }
                        DropdownMenu(
                            expanded = showModelMenu,
                            onDismissRequest = { showModelMenu = false }
                        ) {
                            modelsList.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m, fontSize = 13.sp) },
                                    onClick = {
                                        selectedModel = m
                                        showModelMenu = false
                                        onSaveAgent(agent.copy(selectedModel = m))
                                    }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            isFetchingModels = true
                            scope.launch {
                                val isGem = agent.id == "builtin_gemini" || agent.protocol == AgentProtocol.GEMINI
                                val res = DirectSubscriptionWebEngine.discoverLiveModelsFromWebSession(
                                    context = context,
                                    isGemini = isGem
                                )
                                isFetchingModels = false
                                res.fold(
                                    onSuccess = { info ->
                                        modelsList = info.models
                                        selectedModel = info.activeModel
                                        tierBadge = info.detectedTier
                                        onSaveAgent(
                                            agent.copy(
                                                webSessionConnected = true,
                                                availableModels = info.models,
                                                selectedModel = info.activeModel,
                                                subscriptionTier = info.detectedTier
                                            )
                                        )
                                        Toast.makeText(
                                            context,
                                            "✅ تم جلب (${info.models.size}) نموذج حديث من حسابك الحي!",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(
                                            context,
                                            err.message ?: "يرجى فتح تسجيل الدخول أولاً",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                )
                            }
                        },
                        enabled = !isFetchingModels
                    ) {
                        if (isFetchingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تحديث النماذج", fontSize = 12.sp)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = dailyLimitText,
                        onValueChange = { dailyLimitText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("سقف التوكن اليومي") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dailyImageLimitText,
                        onValueChange = { dailyImageLimitText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("سقف الصور اليومي") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedButton(
                    onClick = {
                        onSaveAgent(
                            agent.copy(
                                selectedModel = selectedModel,
                                dailyTokenLimit = dailyLimitText.toLongOrNull() ?: agent.dailyTokenLimit,
                                dailyImageLimit = dailyImageLimitText.toIntOrNull() ?: agent.dailyImageLimit,
                                imageUploadBlockedToday = false
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("حفظ السقف اليومي للتوكن والصور")
                }
            } else {
                // External Website API Mode (URL + API Key + Auto Fetch Models)
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("رابط الموقع (API Base URL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("المفتاح (API Key)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showModelMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "النموذج: ${selectedModel.ifBlank { "اختر نموذجاً" }} (${modelsList.size})",
                                maxLines = 1,
                                fontSize = 12.sp
                            )
                        }
                        DropdownMenu(
                            expanded = showModelMenu,
                            onDismissRequest = { showModelMenu = false }
                        ) {
                            modelsList.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m, fontSize = 13.sp) },
                                    onClick = {
                                        selectedModel = m
                                        showModelMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            isFetchingModels = true
                            scope.launch {
                                val res = aiClient.discoverModelsAndTier(
                                    rawBaseUrl = baseUrl,
                                    apiKeyOrToken = apiKey,
                                    protocolHint = agent.protocol,
                                    authMode = AuthMode.API_KEY
                                )
                                res.fold(
                                    onSuccess = { info ->
                                        modelsList = info.models
                                        selectedModel = info.recommendedModel
                                        tierBadge = info.detectedTier
                                        info.suggestedDailyTokenLimit?.let { dailyLimitText = it.toString() }
                                        onSaveAgent(
                                            agent.copy(
                                                baseUrl = baseUrl.trim(),
                                                apiKeyOrToken = apiKey.trim(),
                                                authMode = AuthMode.API_KEY,
                                                availableModels = info.models,
                                                selectedModel = info.recommendedModel,
                                                subscriptionTier = info.detectedTier,
                                                dailyTokenLimit = dailyLimitText.toLongOrNull() ?: agent.dailyTokenLimit
                                            )
                                        )
                                        Toast.makeText(
                                            context,
                                            "تم جلب ${info.models.size} نموذج تلقائياً!",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(context, err.message ?: "تعذر جلب النماذج", Toast.LENGTH_LONG).show()
                                    }
                                )
                                isFetchingModels = false
                            }
                        },
                        enabled = !isFetchingModels
                    ) {
                        if (isFetchingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("جلب النماذج", fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = dailyLimitText,
                    onValueChange = { dailyLimitText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("السقف اليومي للتوكن") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        onSaveAgent(
                            agent.copy(
                                baseUrl = baseUrl.trim(),
                                apiKeyOrToken = apiKey.trim(),
                                authMode = AuthMode.API_KEY,
                                selectedModel = selectedModel.trim(),
                                availableModels = modelsList,
                                subscriptionTier = tierBadge,
                                dailyTokenLimit = dailyLimitText.toLongOrNull() ?: 500_000L
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("حفظ إعدادات (${agent.name})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomProviderCard(
    aiClient: CustomAiClient,
    onAdded: (AiAgentProfile) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("https://openrouter.ai/api/v1") }
    var apiKey by remember { mutableStateOf("") }
    var dailyLimit by remember { mutableStateOf("500000") }
    var protocol by remember { mutableStateOf(AgentProtocol.OPENAI_COMPATIBLE) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedModel by remember { mutableStateOf("") }
    var detectedTier by remember { mutableStateOf("مزود خارجي مخصص") }
    var isFetching by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "➕ إضافة موقع خارجي (الرابط + المفتاح -> جلب النماذج تلقائياً)",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.primary
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = baseUrl.contains("openrouter"),
                    onClick = {
                        name = "OpenRouter"
                        baseUrl = "https://openrouter.ai/api/v1"
                    },
                    label = { Text("OpenRouter", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("groq"),
                    onClick = {
                        name = "Groq Cloud"
                        baseUrl = "https://api.groq.com/openai/v1"
                    },
                    label = { Text("Groq", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("deepseek"),
                    onClick = {
                        name = "DeepSeek"
                        baseUrl = "https://api.deepseek.com/v1"
                    },
                    label = { Text("DeepSeek", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("together"),
                    onClick = {
                        name = "Together AI"
                        baseUrl = "https://api.together.xyz/v1"
                    },
                    label = { Text("Together", fontSize = 11.sp) }
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("اسم الموقع") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("رابط الموقع (API URL)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("المفتاح (API Key)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = dailyLimit,
                onValueChange = { dailyLimit = it.filter { ch -> ch.isDigit() } },
                label = { Text("السقف اليومي للتوكن") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    isFetching = true
                    scope.launch {
                        val res = aiClient.discoverModelsAndTier(baseUrl, apiKey, protocol)
                        res.fold(
                            onSuccess = { info ->
                                fetchedModels = info.models
                                selectedModel = info.recommendedModel
                                detectedTier = info.detectedTier
                                Toast.makeText(context, "تم جلب ${info.models.size} نموذج بنجاح!", Toast.LENGTH_SHORT).show()
                            },
                            onFailure = { err ->
                                Toast.makeText(context, err.message ?: "خطأ أثناء الجلب", Toast.LENGTH_LONG).show()
                            }
                        )
                        isFetching = false
                    }
                },
                enabled = !isFetching,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isFetching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("1. الاتصال بالموقع وجلب النماذج تلقائياً")
            }

            if (fetchedModels.isNotEmpty()) {
                Text(
                    text = "✅ تم العثور على ${fetchedModels.size} نموذج — النموذج المختار: $selectedModel",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("إلغاء")
                }

                Button(
                    onClick = {
                        val cleanName = name.ifBlank { "وكيل مخصص" }
                        val modelToUse = selectedModel.ifBlank { fetchedModels.firstOrNull() ?: "gpt-4o-mini" }
                        onAdded(
                            AiAgentProfile(
                                name = cleanName,
                                protocol = protocol,
                                authMode = AuthMode.API_KEY,
                                subscriptionTier = detectedTier,
                                baseUrl = baseUrl.trim(),
                                apiKeyOrToken = apiKey.trim(),
                                selectedModel = modelToUse,
                                availableModels = if (fetchedModels.isNotEmpty()) fetchedModels else listOf(modelToUse),
                                isActiveForImages = true,
                                dailyTokenLimit = dailyLimit.toLongOrNull() ?: 500_000L
                            )
                        )
                    },
                    enabled = apiKey.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("2. حفظ وتفعيل", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
