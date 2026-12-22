package com.whatsai.assistant.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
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
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AssistantSettings
import com.whatsai.assistant.data.ChatMessageItem
import com.whatsai.assistant.data.QaVaultDatabase
import kotlinx.coroutines.launch

/**
 * Interactive Multi-Agent Chat Tab:
 * Allows chatting directly with ANY chosen AI Agent (Google Gemini, ChatGPT / OpenAI, or any custom provider)
 * and switching models on the fly while preserving chat history and tracking token usage!
 */
@Composable
fun DirectAgentChatTab(
    settings: AssistantSettings,
    prefs: AssistantPreferences,
    vaultDb: QaVaultDatabase
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val aiClient = remember { CustomAiClient() }

    val allChats by vaultDb.chatListFlow.collectAsState()
    val selectedAgent = settings.agents.firstOrNull { it.id == settings.activeChatAgentId }
        ?: settings.agents.first()

    val agentMessages = remember(allChats, selectedAgent.id) {
        allChats.filter { it.agentId == selectedAgent.id }
    }

    var inputMessage by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var showModelSelector by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(agentMessages.size) {
        if (agentMessages.isNotEmpty()) {
            listState.animateScrollToItem(agentMessages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Agent & Model Picker Header
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "💬 دردشة مباشرة مع الوكيل الذي تختاره",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.primary
                    )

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

                // Switch between Gemini, ChatGPT, or any Custom Provider
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    settings.agents.forEach { agent ->
                        FilterChip(
                            selected = agent.id == selectedAgent.id,
                            onClick = {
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

                // Choose specific Model for this chat agent
                Box {
                    OutlinedButton(
                        onClick = { showModelSelector = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "نموذج الدردشة الحالي: ${selectedAgent.selectedModel} (اضغط للتغيير)",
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
            }
        }

        // Chat Message Bubbles List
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
                            text = "ابدأ الدردشة الآن مع (${selectedAgent.name} • ${selectedAgent.selectedModel})! اضغط مطولاً أو انقر على أي رد لنسخه.",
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
        }

        // Chat Input Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = inputMessage,
                onValueChange = { inputMessage = it },
                placeholder = { Text("اكتب سؤالك لـ ${selectedAgent.name}...") },
                maxLines = 4,
                modifier = Modifier.weight(1f)
            )

            Button(
                onClick = {
                    val promptText = inputMessage.trim()
                    if (promptText.isEmpty() || isSending) return@Button

                    inputMessage = ""
                    isSending = true
                    scope.launch {
                        val userItem = ChatMessageItem(
                            agentId = selectedAgent.id,
                            agentName = selectedAgent.name,
                            modelName = selectedAgent.selectedModel,
                            isUser = true,
                            content = promptText
                        )
                        vaultDb.insertChatMessage(userItem)

                        val res = aiClient.sendChatMessage(
                            context = context,
                            agent = selectedAgent,
                            history = agentMessages,
                            userMessage = promptText,
                            systemPrompt = settings.systemPrompt
                        )

                        res.fold(
                            onSuccess = { reply ->
                                prefs.recordTokenUsage(selectedAgent.id, reply.tokensUsed)
                                vaultDb.insertChatMessage(
                                    ChatMessageItem(
                                        agentId = selectedAgent.id,
                                        agentName = selectedAgent.name,
                                        modelName = selectedAgent.selectedModel,
                                        isUser = false,
                                        content = reply.replyText,
                                        tokensUsed = reply.tokensUsed
                                    )
                                )
                            },
                            onFailure = { err ->
                                vaultDb.insertChatMessage(
                                    ChatMessageItem(
                                        agentId = selectedAgent.id,
                                        agentName = selectedAgent.name,
                                        modelName = selectedAgent.selectedModel,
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
