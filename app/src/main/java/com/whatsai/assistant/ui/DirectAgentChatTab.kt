package com.whatsai.assistant.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.auth.DirectWebSubscriptionLoginDialog
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.data.ChatMessageItem
import com.whatsai.assistant.data.QaVaultDatabase
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.launch

/**
 * Interactive Multi-Agent Chat Tab (v2.3):
 * - Displays real-time step progress ("1/4 فتح الجلسة...", "3/4 نقر زر الإرسال...", "4/4 استلام الإجابة الحية...")
 * - Includes a **"👁 وضع الجلسة الحية (Live Web View)"** toggle button right in the header!
 *   With 1 tap, you can either chat via native WhatsAI bubbles OR switch to the live interactive
 *   `gemini.google.com` / `chatgpt.com` web session directly inside the tab (ideal if Cloudflare or Google
 *   ever asks for a 1-tap check, or if you want to interact directly with the live web UI!).
 */
@Composable
fun DirectAgentChatTab(
    settings: AssistantSettings,
    prefs: AssistantPreferences,
    vaultDb: QaVaultDatabase,
    onOpenAgentsTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val aiClient = remember { CustomAiClient() }

    val allChats by vaultDb.chatListFlow.collectAsState()
    val liveEngineProgress by DirectSubscriptionWebEngine.liveProgress.collectAsState()

    val selectedAgent = settings.agents.firstOrNull { it.id == settings.activeChatAgentId }
        ?: settings.agents.first()

    val isGeminiAgent = selectedAgent.id == "builtin_gemini" || selectedAgent.protocol == AgentProtocol.GEMINI

    LaunchedEffect(selectedAgent.id) {
        if (selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION && !selectedAgent.webSessionConnected) {
            if (DirectSubscriptionWebEngine.hasActiveCookies(isGeminiAgent)) {
                prefs.upsertAgent(selectedAgent.copy(webSessionConnected = true))
            }
        }
    }

    val agentMessages = remember(allChats, selectedAgent.id) {
        allChats.filter { it.agentId == selectedAgent.id }
    }

    var inputMessage by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var isRefreshingModels by remember { mutableStateOf(false) }
    var showModelSelector by remember { mutableStateOf(false) }
    var showInlineLoginSheet by remember { mutableStateOf(false) }
    var showLiveWebSessionMirror by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // When user closes Live Web Mirror, return the shared WebView cleanly to the background host
    DisposableEffect(showLiveWebSessionMirror, isGeminiAgent) {
        onDispose {
            if (showLiveWebSessionMirror) {
                DirectSubscriptionWebEngine.restoreWebViewToBackgroundHost(context, isGeminiAgent)
            }
        }
    }

    if (showInlineLoginSheet) {
        DirectWebSubscriptionLoginDialog(
            isGemini = isGeminiAgent,
            onConnected = { tier, models, activeModel ->
                showInlineLoginSheet = false
                scope.launch {
                    prefs.upsertAgent(
                        selectedAgent.copy(
                            authMode = AuthMode.WEB_SUBSCRIPTION,
                            webSessionConnected = true,
                            subscriptionTier = tier,
                            availableModels = models,
                            selectedModel = activeModel.ifBlank { models.firstOrNull().orEmpty() }
                        )
                    )
                    Toast.makeText(
                        context,
                        "✅ تم تفعيل الدردشة وجلب (${models.size}) نموذج حديث!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onDismiss = { showInlineLoginSheet = false }
        )
    }

    LaunchedEffect(agentMessages.size) {
        if (agentMessages.isNotEmpty()) {
            listState.animateScrollToItem(agentMessages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(com.whatsai.assistant.ui.theme.LavenderSheetTop)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Soft Neumorphic Agent & Live Model Picker Header
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.2.dp, androidx.compose.ui.graphics.Color.White, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "💬 الدردشة المباشرة مع الوكلاء",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                            FilterChip(
                                selected = showLiveWebSessionMirror,
                                onClick = {
                                    val next = !showLiveWebSessionMirror
                                    showLiveWebSessionMirror = next
                                    if (!next) {
                                        DirectSubscriptionWebEngine.restoreWebViewToBackgroundHost(context, isGeminiAgent)
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (showLiveWebSessionMirror) Icons.Default.VisibilityOff
                                        else Icons.Default.Visibility,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (showLiveWebSessionMirror) "إخفاء الجلسة" else "معاينة الجلسة",
                                        fontSize = 11.sp
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }

                        IconButton(
                            onClick = {
                                scope.launch {
                                    vaultDb.clearChatForAgent(selectedAgent.id)
                                    Toast.makeText(context, "تم مسح محادثة ${selectedAgent.name}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "مسح المحادثة")
                        }
                    }
                }

                // Horizontally scrollable Agent chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    settings.agents.forEach { agent ->
                        FilterChip(
                            selected = agent.id == selectedAgent.id,
                            onClick = {
                                showLiveWebSessionMirror = false
                                scope.launch { prefs.setActiveChatAgent(agent.id) }
                            },
                            label = {
                                Text(
                                    text = if (agent.isReady()) "🟢 ${agent.name}" else "⚪ ${agent.name}",
                                    fontSize = 12.sp
                                )
                            }
                        )
                    }
                }

                if (!selectedAgent.isReady()) {
                    Button(
                        onClick = {
                            if (selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                                showInlineLoginSheet = true
                            } else {
                                onOpenAgentsTab()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "تسجيل دخول (${selectedAgent.name}) لتفعيل الدردشة وجلب النماذج",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Choose specific Model + Live Refresh button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showModelSelector = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "النموذج: ${selectedAgent.selectedModel}",
                                maxLines = 1,
                                fontSize = 12.sp
                            )
                        }
                        DropdownMenu(
                            expanded = showModelSelector,
                            onDismissRequest = { showModelSelector = false }
                        ) {
                            selectedAgent.availableModels.forEach { model ->
                                DropdownMenuItem(
                                    text = { Text(model, fontSize = 13.sp) },
                                    onClick = {
                                        showModelSelector = false
                                        scope.launch {
                                            prefs.upsertAgent(selectedAgent.copy(selectedModel = model))
                                        }
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (isRefreshingModels) return@IconButton
                            isRefreshingModels = true
                            scope.launch {
                                if (selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                                    val res = DirectSubscriptionWebEngine.discoverLiveModelsFromWebSession(
                                        context = context,
                                        isGemini = isGeminiAgent
                                    )
                                    res.fold(
                                        onSuccess = { info ->
                                            prefs.upsertAgent(
                                                selectedAgent.copy(
                                                    webSessionConnected = true,
                                                    availableModels = info.models,
                                                    selectedModel = info.activeModel,
                                                    subscriptionTier = info.detectedTier
                                                )
                                            )
                                            Toast.makeText(
                                                context,
                                                "تم تحديث (${info.models.size}) نموذج حديث!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onFailure = {
                                            showInlineLoginSheet = true
                                        }
                                    )
                                } else {
                                    val res = aiClient.discoverModelsAndTier(
                                        rawBaseUrl = selectedAgent.baseUrl,
                                        apiKeyOrToken = selectedAgent.apiKeyOrToken,
                                        protocolHint = selectedAgent.protocol,
                                        authMode = selectedAgent.authMode
                                    )
                                    res.onSuccess { info ->
                                        prefs.upsertAgent(
                                            selectedAgent.copy(
                                                availableModels = info.models,
                                                selectedModel = info.recommendedModel,
                                                subscriptionTier = info.detectedTier
                                            )
                                        )
                                        Toast.makeText(context, "تم تحديث ${info.models.size} نموذج!", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                isRefreshingModels = false
                            }
                        }
                    ) {
                        if (isRefreshingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "جلب أحدث النماذج",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Either show Live Interactive Web Session Mirror OR Native Chat Bubbles!
        if (showLiveWebSessionMirror && selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            val wv = DirectSubscriptionWebEngine.getLiveSessionWebView(ctx, isGeminiAgent)
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            wv.alpha = 1f
                            addView(
                                wv,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                            val expectedHost = if (isGeminiAgent) "gemini.google.com" else "chatgpt.com"
                            if (!wv.url.orEmpty().contains(expectedHost)) {
                                wv.loadUrl(
                                    if (isGeminiAgent) DirectSubscriptionWebEngine.GEMINI_WEB_URL
                                    else DirectSubscriptionWebEngine.CHATGPT_WEB_URL
                                )
                            }
                        }
                    },
                    update = { container ->
                        val wv = DirectSubscriptionWebEngine.getLiveSessionWebView(container.context, isGeminiAgent)
                        if (wv.parent !== container) {
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            container.removeAllViews()
                            wv.alpha = 1f
                            container.addView(
                                wv,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    }
                )
            }
        } else {
            // Native Chat Message Bubbles List
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (agentMessages.isEmpty()) {
                    item {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            Text(
                                text = if (selectedAgent.isReady()) {
                                    "ابدأ الدردشة الآن مع (${selectedAgent.name} • ${selectedAgent.selectedModel})! كما يمكنك الضغط على (👁 معاينة الجلسة) بالأعلى لرؤية صفحة حسابك الحية مباشرة."
                                } else {
                                    "اضغط زر (تسجيل دخول ${selectedAgent.name}) بالأعلى لتفعيل الدردشة المباشرة وجلب جميع نماذج اشتراكك الحديثة."
                                },
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                items(agentMessages, key = { it.id }) { msg ->
                    ChatBubbleRow(
                        msg = msg,
                        onCopy = {
                            clipboard.setText(AnnotatedString(msg.content))
                            Toast.makeText(context, "تم نسخ الرسالة", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                if (isSending) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = liveEngineProgress.ifBlank { "جاري استلام الرد من ${selectedAgent.selectedModel}..." },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Native Chat Input Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = inputMessage,
                    onValueChange = { inputMessage = it },
                    placeholder = { Text("اكتب رسالتك إلى ${selectedAgent.selectedModel}...") },
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )

                Button(
                    onClick = {
                        val promptText = inputMessage.trim()
                        if (promptText.isEmpty() || isSending) return@Button

                        if (!selectedAgent.isReady() && selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                            if (!DirectSubscriptionWebEngine.hasActiveCookies(isGeminiAgent)) {
                                showInlineLoginSheet = true
                                return@Button
                            }
                        }

                        inputMessage = ""
                        isSending = true
                        scope.launch {
                            val readyAgent = if (!selectedAgent.webSessionConnected &&
                                selectedAgent.authMode == AuthMode.WEB_SUBSCRIPTION &&
                                DirectSubscriptionWebEngine.hasActiveCookies(isGeminiAgent)
                            ) {
                                val activated = selectedAgent.copy(webSessionConnected = true)
                                prefs.upsertAgent(activated)
                                activated
                            } else {
                                selectedAgent
                            }

                            val userItem = ChatMessageItem(
                                agentId = readyAgent.id,
                                agentName = readyAgent.name,
                                modelName = readyAgent.selectedModel,
                                isUser = true,
                                content = promptText
                            )
                            vaultDb.insertChatMessage(userItem)

                            val res = aiClient.sendChatMessage(
                                context = context,
                                agent = readyAgent,
                                history = agentMessages,
                                userMessage = promptText,
                                systemPrompt = settings.systemPrompt
                            )

                            res.fold(
                                onSuccess = { reply ->
                                    prefs.recordTokenUsage(readyAgent.id, reply.tokensUsed)
                                    vaultDb.insertChatMessage(
                                        ChatMessageItem(
                                            agentId = readyAgent.id,
                                            agentName = readyAgent.name,
                                            modelName = readyAgent.selectedModel,
                                            isUser = false,
                                            content = reply.replyText,
                                            tokensUsed = reply.tokensUsed
                                        )
                                    )
                                },
                                onFailure = { err ->
                                    vaultDb.insertChatMessage(
                                        ChatMessageItem(
                                            agentId = readyAgent.id,
                                            agentName = readyAgent.name,
                                            modelName = readyAgent.selectedModel,
                                            isUser = false,
                                            content = "⚠️ ${err.message ?: "تعذر الاتصال بالوكيل"}"
                                        )
                                    )
                                }
                            )
                            isSending = false
                        }
                    },
                    enabled = !isSending && inputMessage.isNotBlank()
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleRow(
    msg: ChatMessageItem,
    onCopy: () -> Unit
) {
    Row(
        horizontalArrangement = if (msg.isUser) Arrangement.Start else Arrangement.End,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (msg.isUser) 4.dp else 16.dp,
                        bottomEnd = if (msg.isUser) 16.dp else 4.dp
                    )
                )
                .background(
                    if (msg.isUser) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .clickable { onCopy() }
                .padding(12.dp)
        ) {
            if (!msg.isUser) {
                Text(
                    text = "🤖 ${msg.agentName} • ${msg.modelName}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = msg.content,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = buildString {
                        append(msg.timestampLabel)
                        if (!msg.isUser && msg.tokensUsed > 0) append(" • ${msg.tokensUsed} توكن")
                    },
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(2.dp))
            }
        }
    }
}
