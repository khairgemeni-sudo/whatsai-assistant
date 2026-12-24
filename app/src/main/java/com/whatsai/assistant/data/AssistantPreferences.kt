package com.whatsai.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.dataStore by preferencesDataStore(name = "whatsai_v2_settings")

data class AssistantSettings(
    val isEnabled: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.BOTH,
    val imageSendStrategy: ImageSendStrategy = ImageSendStrategy.AUTO_SMART,
    val conversationThreadMode: ConversationThreadMode = ConversationThreadMode.SAME_CONVERSATION,
    val monitorAllGalleryImages: Boolean = true,
    val systemPrompt: String = "أنت خبير ذكي لحل الأسئلة والاختبارات. استخرج السؤال بدقة كاملة (مع الخيارات إن وجدت) وأعطِ الإجابة الصحيحة المباشرة والواضحة.",
    val agents: List<AiAgentProfile> = AiAgentProfile.defaultBuiltInAgents(),
    val activeChatAgentId: String = "builtin_gemini"
) {
    fun activeImageAgents(): List<AiAgentProfile> {
        // Exclusive Single-Agent Execution: Always runs ONLY the 1 selected active agent for maximum speed & zero WebView collision!
        val selected = agents.firstOrNull { it.isActiveForImages && it.isReady() }
        if (selected != null) return listOf(selected)
        return agents.filter { it.isReady() }.take(1)
    }
}

class AssistantPreferences(private val context: Context) {

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("assistant_enabled")
        private val KEY_DISPLAY_MODE = stringPreferencesKey("display_mode")
        private val KEY_IMAGE_STRATEGY = stringPreferencesKey("image_send_strategy")
        private val KEY_THREAD_MODE = stringPreferencesKey("conversation_thread_mode")
        private val KEY_MONITOR_ALL = booleanPreferencesKey("monitor_all_gallery_images")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        private val KEY_AGENTS_JSON = stringPreferencesKey("agents_json_v2")
        private val KEY_CHAT_AGENT_ID = stringPreferencesKey("active_chat_agent_id")
    }

    val settingsFlow: Flow<AssistantSettings> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[KEY_DISPLAY_MODE] ?: DisplayMode.BOTH.name
        // Default to EXTRACT_TEXT_ONLY or AUTO_SMART? Default EXTRACT_TEXT_ONLY / AUTO_SMART:
        // Let's default to EXTRACT_TEXT_ONLY? Wait: user asked for ultra-fast replies + keeping the option! Let's keep AUTO_SMART or EXTRACT_TEXT_ONLY selectable, and make both blazing fast!
        val strategyStr = prefs[KEY_IMAGE_STRATEGY] ?: ImageSendStrategy.EXTRACT_TEXT_ONLY.name
        val threadStr = prefs[KEY_THREAD_MODE] ?: ConversationThreadMode.SAME_CONVERSATION.name
        val agentsJson = prefs[KEY_AGENTS_JSON]
        val parsedAgents = parseAgents(agentsJson)

        // Ensure at most ONE agent has isActiveForImages = true
        var foundActive = false
        val exclusiveAgents = parsedAgents.map { agent ->
            if (agent.isActiveForImages && !foundActive) {
                foundActive = true
                agent
            } else if (agent.isActiveForImages) {
                agent.copy(isActiveForImages = false)
            } else {
                agent
            }
        }

        AssistantSettings(
            isEnabled = prefs[KEY_ENABLED] ?: false,
            displayMode = runCatching { DisplayMode.valueOf(modeStr) }.getOrDefault(DisplayMode.BOTH),
            imageSendStrategy = runCatching { ImageSendStrategy.valueOf(strategyStr) }
                .getOrDefault(ImageSendStrategy.EXTRACT_TEXT_ONLY),
            conversationThreadMode = runCatching { ConversationThreadMode.valueOf(threadStr) }
                .getOrDefault(ConversationThreadMode.SAME_CONVERSATION),
            monitorAllGalleryImages = prefs[KEY_MONITOR_ALL] ?: true,
            systemPrompt = prefs[KEY_SYSTEM_PROMPT]
                ?: "أنت خبير سريع لحل الأسئلة. استخرج السؤال باختصار وأعطِ الإجابة الصحيحة المباشرة فوراً.",
            agents = exclusiveAgents,
            activeChatAgentId = prefs[KEY_CHAT_AGENT_ID] ?: exclusiveAgents.firstOrNull()?.id.orEmpty()
        )
    }

    suspend fun getSnapshot(): AssistantSettings = settingsFlow.first()

    suspend fun setEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun setDisplayMode(mode: DisplayMode) {
        context.dataStore.edit { it[KEY_DISPLAY_MODE] = mode.name }
    }

    suspend fun setImageSendStrategy(strategy: ImageSendStrategy) {
        context.dataStore.edit { it[KEY_IMAGE_STRATEGY] = strategy.name }
    }

    suspend fun setConversationThreadMode(mode: ConversationThreadMode) {
        context.dataStore.edit { it[KEY_THREAD_MODE] = mode.name }
    }

    suspend fun setMonitorAllGalleryImages(monitorAll: Boolean) {
        context.dataStore.edit { it[KEY_MONITOR_ALL] = monitorAll }
    }

    suspend fun setSystemPrompt(prompt: String) {
        context.dataStore.edit { it[KEY_SYSTEM_PROMPT] = prompt.trim() }
    }

    suspend fun setActiveChatAgent(agentId: String) {
        context.dataStore.edit { it[KEY_CHAT_AGENT_ID] = agentId }
    }

    suspend fun upsertAgent(profile: AiAgentProfile) {
        context.dataStore.edit { prefs ->
            var current = parseAgents(prefs[KEY_AGENTS_JSON]).toMutableList()
            if (profile.isActiveForImages) {
                // Exclusive Radio Behavior: activating this agent turns OFF all other agents!
                current = current.map { it.copy(isActiveForImages = false) }.toMutableList()
            }
            val index = current.indexOfFirst { it.id == profile.id }
            if (index >= 0) {
                current[index] = profile.normalizedForToday()
            } else {
                current.add(profile.normalizedForToday())
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(current)
        }
    }

    suspend fun deleteCustomAgent(agentId: String) {
        if (agentId == "builtin_gemini" || agentId == "builtin_openai") return
        context.dataStore.edit { prefs ->
            val current = parseAgents(prefs[KEY_AGENTS_JSON]).filterNot { it.id == agentId }
            prefs[KEY_AGENTS_JSON] = encodeAgents(current)
        }
    }

    /**
     * Exclusive Single-Agent Selector: Selecting [agentId] automatically turns OFF every other agent!
     */
    suspend fun selectExclusiveAgentForImages(agentId: String) {
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map {
                it.copy(isActiveForImages = (it.id == agentId))
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
            prefs[KEY_CHAT_AGENT_ID] = agentId
        }
    }

    suspend fun toggleAgentForImages(agentId: String, active: Boolean) {
        if (active) {
            selectExclusiveAgentForImages(agentId)
        } else {
            context.dataStore.edit { prefs ->
                val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map {
                    if (it.id == agentId) it.copy(isActiveForImages = false) else it
                }
                prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
            }
        }
    }

    suspend fun recordTokenUsage(agentId: String, tokensAdded: Int) {
        if (tokensAdded <= 0) return
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map { agent ->
                if (agent.id == agentId) {
                    val clean = agent.normalizedForToday()
                    clean.copy(tokensUsedToday = clean.tokensUsedToday + tokensAdded)
                } else {
                    agent.normalizedForToday()
                }
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
        }
    }

    /**
     * Increments daily image counter for [agentId] and returns the updated [AiAgentProfile]
     * so we can proactively warn the user when approaching or hitting the daily image limit!
     */
    suspend fun recordImageSent(agentId: String): AiAgentProfile? {
        var updatedProfile: AiAgentProfile? = null
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map { agent ->
                if (agent.id == agentId) {
                    val clean = agent.normalizedForToday()
                    val next = clean.copy(imagesSentToday = clean.imagesSentToday + 1)
                    updatedProfile = next
                    next
                } else {
                    agent.normalizedForToday()
                }
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
        }
        return updatedProfile
    }

    /**
     * Marks that [agentId] stopped accepting image uploads today (e.g., provider rate limit or vision quota exhausted),
     * automatically switching it to Text-OCR mode for the rest of the day!
     */
    suspend fun markAgentImageUploadBlocked(agentId: String, blocked: Boolean = true) {
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map { agent ->
                if (agent.id == agentId) {
                    agent.normalizedForToday().copy(imageUploadBlockedToday = blocked)
                } else agent
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
        }
    }

    suspend fun resetTodayTokens(agentId: String) {
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map { agent ->
                if (agent.id == agentId) {
                    agent.copy(
                        tokensUsedToday = 0L,
                        imagesSentToday = 0,
                        imageUploadBlockedToday = false,
                        lastUsageDate = AiAgentProfile.todayDateKey()
                    )
                } else agent
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
        }
    }

    private fun parseAgents(rawJson: String?): List<AiAgentProfile> {
        if (rawJson.isNullOrBlank()) return AiAgentProfile.defaultBuiltInAgents()
        return runCatching {
            val arr = JSONArray(rawJson)
            val list = mutableListOf<AiAgentProfile>()
            for (i in 0 until arr.length()) {
                list.add(AiAgentProfile.fromJson(arr.getJSONObject(i)))
            }
            if (list.isEmpty()) AiAgentProfile.defaultBuiltInAgents() else list
        }.getOrDefault(AiAgentProfile.defaultBuiltInAgents())
    }

    private fun encodeAgents(list: List<AiAgentProfile>): String {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        return arr.toString()
    }
}
