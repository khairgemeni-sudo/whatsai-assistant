package com.whatsai.assistant.ui

import android.accounts.AccountManager
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.whatsai.assistant.auth.AccountAuthHelper
import com.whatsai.assistant.auth.GoogleTokenResult
import com.whatsai.assistant.auth.InAppAccountLoginDialog
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.AuthMode
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@Composable
fun AgentsAndQuotasTab(
    settings: AssistantSettings,
    prefs: AssistantPreferences
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aiClient = remember { CustomAiClient() }

    var isFetchingGoogleOAuth by remember { mutableStateOf(false) }
    var showAddProviderForm by remember { mutableStateOf(false) }
    var selectedGoogleEmail by remember { mutableStateOf("") }
    var showGeminiInAppLogin by remember { mutableStateOf(false) }
    var showChatGptInAppLogin by remember { mutableStateOf(false) }

    suspend fun applyGeminiOAuthToken(email: String, oauthToken: String) {
        val geminiBase = settings.agents.firstOrNull { it.id == "builtin_gemini" }
            ?: AiAgentProfile.defaultBuiltInAgents().first()

        val discovery = aiClient.discoverModelsAndTier(
            rawBaseUrl = geminiBase.baseUrl,
            apiKeyOrToken = oauthToken,
            protocolHint = AgentProtocol.GEMINI,
            authMode = AuthMode.GOOGLE_OAUTH
        )

        discovery.fold(
            onSuccess = { info ->
                val updated = geminiBase.copy(
                    authMode = AuthMode.GOOGLE_OAUTH,
                    accountEmail = email,
                    apiKeyOrToken = oauthToken,
                    availableModels = info.models,
                    selectedModel = info.recommendedModel,
                    subscriptionTier = "${info.detectedTier} ($email)",
                    dailyTokenLimit = info.suggestedDailyTokenLimit ?: geminiBase.dailyTokenLimit,
                    isActiveForImages = true
                )
                prefs.upsertAgent(updated)
                Toast.makeText(
                    context,
                    "✅ تم تسجيل الدخول بحساب ($email) وجلب ${info.models.size} نموذج حسب اشتراكك!",
                    Toast.LENGTH_LONG
                ).show()
            },
            onFailure = {
                // Google account selected successfully, open built-in Gemini login sheet pre-routed to this email
                selectedGoogleEmail = email
                showGeminiInAppLogin = true
            }
        )
    }

    // 2. OAuth Consent Recovery Launcher (when Android asks user to click "Allow" for their Google account)
    val googleConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val email = selectedGoogleEmail
        if (res.resultCode == Activity.RESULT_OK && email.isNotBlank()) {
            isFetchingGoogleOAuth = true
            scope.launch {
                when (val retry = AccountAuthHelper.requestGoogleGeminiToken(context, email)) {
                    is GoogleTokenResult.Success -> applyGeminiOAuthToken(email, retry.accessToken)
                    else -> showGeminiInAppLogin = true
                }
                isFetchingGoogleOAuth = false
            }
        } else if (email.isNotBlank()) {
            showGeminiInAppLogin = true
        }
    }

    // 1. SHA-1-Free Native Android Google Account Picker Launcher (NEVER exits silently!)
    val nativeAccountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty()
            if (email.isNotBlank()) {
                selectedGoogleEmail = email
                isFetchingGoogleOAuth = true
                scope.launch {
                    when (val tokenRes = AccountAuthHelper.requestGoogleGeminiToken(context, email)) {
                        is GoogleTokenResult.Success -> {
                            applyGeminiOAuthToken(email, tokenRes.accessToken)
                        }
                        is GoogleTokenResult.NeedsUserConsent -> {
                            googleConsentLauncher.launch(tokenRes.consentIntent)
                        }
                        is GoogleTokenResult.FallbackToPortal -> {
                            // Seamlessly open in-app login window pre-selected with user's chosen email!
                            showGeminiInAppLogin = true
                        }
                    }
                    isFetchingGoogleOAuth = false
                }
            }
        }
    }

    // Built-in In-App Login Dialog for Google Gemini (auto-captures key & discovers models)
    if (showGeminiInAppLogin) {
        InAppAccountLoginDialog(
            title = "تسجيل دخول حساب Google Gemini",
            portalUrl = AccountAuthHelper.GEMINI_ACCOUNT_KEY_PORTAL,
            selectedEmailHint = selectedGoogleEmail,
            isGemini = true,
            onCredentialCaptured = { capturedKey ->
                showGeminiInAppLogin = false
                isFetchingGoogleOAuth = true
                scope.launch {
                    val geminiBase = settings.agents.firstOrNull { it.id == "builtin_gemini" }
                        ?: AiAgentProfile.defaultBuiltInAgents().first()
                    val disc = aiClient.discoverModelsAndTier(
                        rawBaseUrl = geminiBase.baseUrl,
                        apiKeyOrToken = capturedKey,
                        protocolHint = AgentProtocol.GEMINI,
                        authMode = AuthMode.API_KEY
                    )
                    val updated = disc.fold(
                        onSuccess = { info ->
                            geminiBase.copy(
                                authMode = AuthMode.API_KEY,
                                accountEmail = selectedGoogleEmail,
                                apiKeyOrToken = capturedKey,
                                availableModels = info.models,
                                selectedModel = info.recommendedModel,
                                subscriptionTier = info.detectedTier,
                                dailyTokenLimit = info.suggestedDailyTokenLimit ?: geminiBase.dailyTokenLimit,
                                isActiveForImages = true
                            )
                        },
                        onFailure = {
                            geminiBase.copy(
                                authMode = AuthMode.API_KEY,
                                accountEmail = selectedGoogleEmail,
                                apiKeyOrToken = capturedKey,
                                isActiveForImages = true
                            )
                        }
                    )
                    prefs.upsertAgent(updated)
                    isFetchingGoogleOAuth = false
                    Toast.makeText(
                        context,
                        "✅ تم ربط حساب Google Gemini وتفعيل النموذج (${updated.selectedModel}) تلقائياً!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { showGeminiInAppLogin = false }
        )
    }

    // Built-in In-App Login Dialog for ChatGPT / OpenAI (auto-captures key & discovers models)
    if (showChatGptInAppLogin) {
        InAppAccountLoginDialog(
            title = "تسجيل دخول حساب ChatGPT / OpenAI",
            portalUrl = AccountAuthHelper.CHATGPT_ACCOUNT_PORTAL,
            isGemini = false,
            onCredentialCaptured = { capturedKey ->
                showChatGptInAppLogin = false
                scope.launch {
                    val openAiBase = settings.agents.firstOrNull { it.id == "builtin_openai" }
                        ?: AiAgentProfile.defaultBuiltInAgents()[1]
                    val disc = aiClient.discoverModelsAndTier(
                        rawBaseUrl = openAiBase.baseUrl,
                        apiKeyOrToken = capturedKey,
                        protocolHint = AgentProtocol.OPENAI_COMPATIBLE,
                        authMode = AuthMode.API_KEY
                    )
                    val updated = disc.fold(
                        onSuccess = { info ->
                            openAiBase.copy(
                                apiKeyOrToken = capturedKey,
                                availableModels = info.models,
                                selectedModel = info.recommendedModel,
                                subscriptionTier = info.detectedTier,
                                dailyTokenLimit = info.suggestedDailyTokenLimit ?: openAiBase.dailyTokenLimit,
                                isActiveForImages = true
                            )
                        },
                        onFailure = {
                            openAiBase.copy(
                                apiKeyOrToken = capturedKey,
                                isActiveForImages = true
                            )
                        }
                    )
                    prefs.upsertAgent(updated)
                    Toast.makeText(
                        context,
                        "✅ تم ربط حساب ChatGPT وتفعيل النموذج (${updated.selectedModel}) تلقائياً!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { showChatGptInAppLogin = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Global Token Usage Overview Bar across all connected sites/agents
        TotalQuotaSummaryCard(agents = settings.agents)

        // Direct Account Connection Banner (Google Gemini + ChatGPT)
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
                    text = "🔗 تسجيل الدخول المباشر بالحسابات واختيار النموذج حسب اشتراكك",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "اختر حسابك على جوجل أو سجّل دخولك من داخل التطبيق ليتم ربط اشتراكك وجلب كل النماذج المتاحة لحسابك تلقائياً.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            runCatching {
                                nativeAccountPickerLauncher.launch(
                                    AccountAuthHelper.buildNativeGoogleAccountPickerIntent()
                                )
                            }.onFailure {
                                showGeminiInAppLogin = true
                            }
                        },
                        enabled = !isFetchingGoogleOAuth,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isFetchingGoogleOAuth) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("دخول حساب Gemini", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { showChatGptInAppLogin = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("دخول حساب ChatGPT", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Individual Agent Cards
        settings.agents.forEach { agent ->
            AgentProfileCard(
                agent = agent,
                aiClient = aiClient,
                onOpenInAppLogin = {
                    if (agent.id == "builtin_gemini") {
                        showGeminiInAppLogin = true
                    } else if (agent.id == "builtin_openai") {
                        showChatGptInAppLogin = true
                    }
                },
                onSaveAgent = { updated ->
                    scope.launch {
                        prefs.upsertAgent(updated)
                        Toast.makeText(context, "تم تحديث ${updated.name}", Toast.LENGTH_SHORT).show()
                    }
                },
                onResetTokens = {
                    scope.launch { prefs.resetTodayTokens(agent.id) }
                },
                onDelete = if (agent.id != "builtin_gemini" && agent.id != "builtin_openai") {
                    {
                        scope.launch {
                            prefs.deleteCustomAgent(agent.id)
                            Toast.makeText(context, "تم حذف الوكيل المخصص", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else null
            )
        }

        // Add Custom Website / AI Provider (URL + Key -> Auto Fetch Models)
        if (!showAddProviderForm) {
            Button(
                onClick = { showAddProviderForm = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("إضافة موقع ذكاء اصطناعي جديد (الرابط + المفتاح + جلب النماذج تلقائياً)", fontWeight = FontWeight.Bold)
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
                text = "الوكلاء النشطون لتحليل الصور: ${agents.count { it.isActiveForImages && it.isReady() }} من أصل ${agents.size}",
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
    onOpenInAppLogin: () -> Unit,
    onSaveAgent: (AiAgentProfile) -> Unit,
    onResetTokens: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val numFmt = remember { NumberFormat.getNumberInstance(Locale.US) }

    var baseUrl by remember(agent.baseUrl) { mutableStateOf(agent.baseUrl) }
    var apiKey by remember(agent.apiKeyOrToken) { mutableStateOf(agent.apiKeyOrToken) }
    var dailyLimitText by remember(agent.dailyTokenLimit) { mutableStateOf(agent.dailyTokenLimit.toString()) }
    var selectedModel by remember(agent.selectedModel) { mutableStateOf(agent.selectedModel) }
    var modelsList by remember(agent.availableModels) { mutableStateOf(agent.availableModels) }
    var tierBadge by remember(agent.subscriptionTier) { mutableStateOf(agent.subscriptionTier) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var showModelMenu by remember { mutableStateOf(false) }

    val cleanAgent = agent.normalizedForToday()
    val ratio = cleanAgent.usageRatio()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (agent.isActiveForImages && agent.isReady()) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: Name + Subscription Tier + Active Switch for Image Analysis
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🤖 ${agent.name}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = buildString {
                            append("الاشتراك: $tierBadge")
                            if (agent.accountEmail.isNotBlank()) append(" • ${agent.accountEmail}")
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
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

            // Token Usage Progress Bar & Daily Ceiling for THIS agent
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "استهلاك التوكن اليوم: ${numFmt.format(cleanAgent.tokensUsedToday)} / ${numFmt.format(cleanAgent.dailyTokenLimit)}",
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
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when {
                        ratio >= 0.9f -> Color(0xFFFF5252)
                        ratio >= 0.7f -> Color(0xFFFFB74D)
                        else -> MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surface
                )
            }

            // In-App Smart Login Sheet button for Gemini / OpenAI
            if (agent.id == "builtin_gemini" || agent.id == "builtin_openai") {
                OutlinedButton(
                    onClick = onOpenInAppLogin,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (agent.id == "builtin_gemini") "تسجيل دخول حساب Google Gemini من داخل التطبيق (ربط تلقائي)"
                        else "تسجيل دخول حساب ChatGPT من داخل التطبيق (ربط تلقائي)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // URL & API Key fields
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
                label = { Text(if (agent.authMode == AuthMode.GOOGLE_OAUTH) "رمز حساب جوجل المتصل / أو مفتاح API" else "مفتاح الحساب (API Key)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Auto-fetch models button + Dropdown selector for this agent's model list
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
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
                            val mode = if (apiKey != agent.apiKeyOrToken) AuthMode.API_KEY else agent.authMode
                            val res = aiClient.discoverModelsAndTier(
                                rawBaseUrl = baseUrl,
                                apiKeyOrToken = apiKey,
                                protocolHint = agent.protocol,
                                authMode = mode
                            )
                            res.fold(
                                onSuccess = { info ->
                                    modelsList = info.models
                                    selectedModel = info.recommendedModel
                                    tierBadge = info.detectedTier
                                    info.suggestedDailyTokenLimit?.let { dailyLimitText = it.toString() }
                                    val updated = agent.copy(
                                        baseUrl = baseUrl.trim(),
                                        apiKeyOrToken = apiKey.trim(),
                                        authMode = mode,
                                        availableModels = info.models,
                                        selectedModel = info.recommendedModel,
                                        subscriptionTier = info.detectedTier,
                                        dailyTokenLimit = dailyLimitText.toLongOrNull() ?: agent.dailyTokenLimit
                                    )
                                    onSaveAgent(updated)
                                    Toast.makeText(
                                        context,
                                        "تم جلب ${info.models.size} نموذج واختيار (${info.recommendedModel}) تلقائياً!",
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
                label = { Text("السقف اليومي للتوكن (Daily Token Limit)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val mode = if (apiKey != agent.apiKeyOrToken) AuthMode.API_KEY else agent.authMode
                    onSaveAgent(
                        agent.copy(
                            baseUrl = baseUrl.trim(),
                            apiKeyOrToken = apiKey.trim(),
                            authMode = mode,
                            selectedModel = selectedModel.trim(),
                            availableModels = modelsList,
                            subscriptionTier = tierBadge,
                            dailyTokenLimit = dailyLimitText.toLongOrNull() ?: 500_000L
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("حفظ إعدادات (${agent.name})", fontWeight = FontWeight.Bold)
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
    var detectedTier by remember { mutableStateOf("مزود مخصص") }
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
                text = "➕ إضافة موقع / وكيل ذكاء اصطناعي مخصص",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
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
                        protocol = AgentProtocol.OPENAI_COMPATIBLE
                    },
                    label = { Text("OpenRouter", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("groq"),
                    onClick = {
                        name = "Groq Cloud"
                        baseUrl = "https://api.groq.com/openai/v1"
                        protocol = AgentProtocol.OPENAI_COMPATIBLE
                    },
                    label = { Text("Groq", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("deepseek"),
                    onClick = {
                        name = "DeepSeek"
                        baseUrl = "https://api.deepseek.com/v1"
                        protocol = AgentProtocol.OPENAI_COMPATIBLE
                    },
                    label = { Text("DeepSeek", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = baseUrl.contains("together"),
                    onClick = {
                        name = "Together AI"
                        baseUrl = "https://api.together.xyz/v1"
                        protocol = AgentProtocol.OPENAI_COMPATIBLE
                    },
                    label = { Text("Together", fontSize = 11.sp) }
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("اسم الوكيل / الموقع (مثلاً OpenRouter)") },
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
                label = { Text("المفتاح السري (API Key)") },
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
                Text("1. الاتصال بالموقع وجلب جميع النماذج المتاحة تلقائياً")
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
                    Text("2. حفظ وتفعيل الوكيل", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
