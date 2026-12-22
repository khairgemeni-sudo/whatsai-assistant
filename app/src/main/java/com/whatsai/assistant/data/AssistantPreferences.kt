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
    val monitorAllGalleryImages: Boolean = true, // Camera + Gallery + WhatsApp + Screenshots added after activation
    val systemPrompt: String = "أنت خبير ذكي لحل الأسئلة وتحليل الصور. افحص الصورة بدقة: إذا كانت تحتوي على سؤال أو تمرين أو اختبار، استخرج نص السؤال بوضوح وأعطِ الإجابة الصحيحة الدقيقة والمباشرة.",
    val agents: List<AiAgentProfile> = AiAgentProfile.defaultBuiltInAgents(),
    val activeChatAgentId: String = "builtin_gemini"
) {
    /**
     * Returns all agents enabled by the user for answering incoming images (e.g., Gemini alone,
     * OpenAI alone, BOTH Gemini + OpenAI together, or any custom provider added by URL + Key).
     */
    fun activeImageAgents(): List<AiAgentProfile> {
        val selected = agents.filter { it.isActiveForImages && it.isReady() }
        if (selected.isNotEmpty()) return selected
        // Fallback to any ready agent if none explicitly checked
        return agents.filter { it.isReady() }.take(1)
    }
}

class AssistantPreferences(private val context: Context) {

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("assistant_enabled")
        private val KEY_DISPLAY_MODE = stringPreferencesKey("display_mode")
        private val KEY_MONITOR_ALL = booleanPreferencesKey("monitor_all_gallery_images")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        private val KEY_AGENTS_JSON = stringPreferencesKey("agents_json_v2")
        private val KEY_CHAT_AGENT_ID = stringPreferencesKey("active_chat_agent_id")
    }

    val settingsFlow: Flow<AssistantSettings> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[KEY_DISPLAY_MODE] ?: DisplayMode.BOTH.name
        val agentsJson = prefs[KEY_AGENTS_JSON]
        val parsedAgents = parseAgents(agentsJson)

        AssistantSettings(
            isEnabled = prefs[KEY_ENABLED] ?: false,
            displayMode = runCatching { DisplayMode.valueOf(modeStr) }.getOrDefault(DisplayMode.BOTH),
            monitorAllGalleryImages = prefs[KEY_MONITOR_ALL] ?: true,
            systemPrompt = prefs[KEY_SYSTEM_PROMPT]
                ?: "أنت خبير ذكي لحل الأسئلة وتحليل الصور. افحص الصورة بدقة: إذا كانت تحتوي على سؤال أو تمرين أو اختبار، استخرج نص السؤال بوضوح وأعطِ الإجابة الصحيحة الدقيقة والمباشرة.",
            agents = parsedAgents,
            activeChatAgentId = prefs[KEY_CHAT_AGENT_ID] ?: parsedAgents.firstOrNull()?.id.orEmpty()
        )
    }

    suspend fun getSnapshot(): AssistantSettings = settingsFlow.first()

    suspend fun setEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun setDisplayMode(mode: DisplayMode) {
        context.dataStore.edit { it[KEY_DISPLAY_MODE] = mode.name }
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
            val current = parseAgents(prefs[KEY_AGENTS_JSON]).toMutableList()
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

    suspend fun toggleAgentForImages(agentId: String, active: Boolean) {
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map {
                if (it.id == agentId) it.copy(isActiveForImages = active) else it
            }
            prefs[KEY_AGENTS_JSON] = encodeAgents(updated)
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

    suspend fun resetTodayTokens(agentId: String) {
        context.dataStore.edit { prefs ->
            val updated = parseAgents(prefs[KEY_AGENTS_JSON]).map { agent ->
                if (agent.id == agentId) {
                    agent.copy(tokensUsedToday = 0L, lastUsageDate = AiAgentProfile.todayDateKey())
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
