package com.whatsai.assistant.ui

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
import androidx.compose.material.icons.filled.OpenInBrowser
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
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.auth.AccountAuthHelper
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

    // Native Google Account Sign-In launcher for direct Gemini Account OAuth linking
    val googleSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            val signedInAccount = runCatching { task.result }.getOrNull()
            val androidAccount = signedInAccount?.account
            if (androidAccount != null) {
                isFetchingGoogleOAuth = true
                scope.launch {
                    val tokenRes = AccountAuthHelper.fetchGoogleOAuthAccessToken(context, androidAccount)
                    tokenRes.fold(
                        onSuccess = { oauthToken ->
                            val geminiBase = settings.agents.firstOrNull { it.id == "builtin_gemini" }
                                ?: AiAgentProfile.defaultBuiltInAgents().first()

                            val discovery = aiClient.discoverModelsAndTier(
                                rawBaseUrl = geminiBase.baseUrl,
                                apiKeyOrToken = oauthToken,
                                protocolHint = AgentProtocol.GEMINI,
                                authMode = AuthMode.GOOGLE_OAUTH
                            )

                            val updated = discovery.fold(
                                onSuccess = { info ->
                                    geminiBase.copy(
                                        authMode = AuthMode.GOOGLE_OAUTH,
                                        accountEmail = signedInAccount.email.orEmpty(),
                                        apiKeyOrToken = oauthToken,
                                        availableModels = info.models,
                                        selectedModel = info.recommendedModel,
                                        subscriptionTier = info.detectedTier,
                                        dailyTokenLimit = info.suggestedDailyTokenLimit ?: geminiBase.dailyTokenLimit,
                                        isActiveForImages = true
                                    )
                                },
                                onFailure = {
                                    geminiBase.copy(
                                        authMode = AuthMode.GOOGLE_OAUTH,
                                        accountEmail = signedInAccount.email.orEmpty(),
                                        apiKeyOrToken = oauthToken,
                                        subscriptionTier = "مربوط بحساب جوجل (${signedInAccount.email})",
                                        isActiveForImages = true
                                    )
                                }
                            )
                            prefs.upsertAgent(updated)
                            Toast.makeText(context, "تم ربط حساب Google Gemini واختيار النموذج حسب اشتراكك!", Toast.LENGTH_LONG).show()
                        },
                        onFailure = {
                            Toast.makeText(
                                context,
                                "تم تسجيل الدخول (${signedInAccount.email}) — افتح بوابة مفتاح حساب Gemini لمزامنة اشتراكك مباشرة.",
                                Toast.LENGTH_LONG
                            ).show()
                            AccountAuthHelper.openAccountPortalTab(context, AccountAuthHelper.GEMINI_ACCOUNT_KEY_PORTAL)
                        }
                    )
                    isFetchingGoogleOAuth = false
                }
            }
        }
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
                    text = "🔗 الربط المباشر بالحسابات واختيار النموذج حسب اشتراكك",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "اربط حسابك على Google Gemini أو ChatGPT ليكتشف التطبيق اشتراكك ويجلب جميع النماذج المتاحة لحسابك تلقائياً.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val client = AccountAuthHelper.buildGoogleSignInClient(context)
                            googleSignInLauncher.launch(client.signInIntent)
                        },
                        enabled = !isFetchingGoogleOAuth,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isFetchingGoogleOAuth) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حساب Gemini", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            AccountAuthHelper.openAccountPortalTab(context, AccountAuthHelper.CHATGPT_ACCOUNT_PORTAL)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حساب ChatGPT", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Individual Agent Cards (Each agent has its own models list, daily token bar, daily ceiling, and toggle!)
        settings.agents.forEach { agent ->
            AgentProfileCard(
                agent = agent,
                aiClient = aiClient,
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
                verticalAlignment = Alignment.CenterVertically,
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
                    verticalAlignment = Alignment.CenterVertically,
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

            // Quick portal button for Gemini / OpenAI key sync if needed
            if (agent.id == "builtin_gemini" || agent.id == "builtin_openai") {
                TextButton(
                    onClick = {
                        val url = if (agent.id == "builtin_gemini") {
                            AccountAuthHelper.GEMINI_ACCOUNT_KEY_PORTAL
                        } else {
                            AccountAuthHelper.CHATGPT_ACCOUNT_PORTAL
                        }
                        AccountAuthHelper.openAccountPortalTab(context, url)
                    }
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (agent.id == "builtin_gemini") "فتح حساب Google AI Studio لجلب مفتاح اشتراكك"
                        else "فتح حساب OpenAI / ChatGPT لجلب مفتاح اشتراكك",
                        fontSize = 12.sp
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
                label = { Text(if (agent.authMode == AuthMode.GOOGLE_OAUTH) "رمز حساب جوجل / أو مفتاح API" else "مفتاح الحساب (API Key)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Auto-fetch models button + Dropdown selector for this agent's model list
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

            // Quick presets for popular AI sites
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
