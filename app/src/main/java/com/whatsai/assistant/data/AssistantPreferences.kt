package com.whatsai.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "whatsai_settings")

enum class DisplayMode {
    HEADS_UP_NOTIFICATION,
    FLOATING_BUBBLE,
    BOTH
}

enum class AiProvider {
    GEMINI,
    OPENAI_COMPATIBLE
}

data class AssistantSettings(
    val isEnabled: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.BOTH,
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val apiKey: String = "",
    val apiEndpoint: String = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
    val modelName: String = "gemini-2.5-flash",
    val systemPrompt: String = "أنت مساعد ذكي سريع ودقيق. ستستلم صورة أو نصاً مستخرجاً من صورة وصلت عبر واتساب. اقرأ السؤال بدقة وأعطِ الإجابة الصحيحة بشكل مباشر ومختصر وواضح باللغة المناسبة للسؤال."
)

class AssistantPreferences(private val context: Context) {

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("assistant_enabled")
        private val KEY_DISPLAY_MODE = stringPreferencesKey("display_mode")
        private val KEY_AI_PROVIDER = stringPreferencesKey("ai_provider")
        private val KEY_API_KEY = stringPreferencesKey("api_key")
        private val KEY_API_ENDPOINT = stringPreferencesKey("api_endpoint")
        private val KEY_MODEL_NAME = stringPreferencesKey("model_name")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
    }

    val settingsFlow: Flow<AssistantSettings> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[KEY_DISPLAY_MODE] ?: DisplayMode.BOTH.name
        val providerStr = prefs[KEY_AI_PROVIDER] ?: AiProvider.GEMINI.name

        AssistantSettings(
            isEnabled = prefs[KEY_ENABLED] ?: false,
            displayMode = runCatching { DisplayMode.valueOf(modeStr) }.getOrDefault(DisplayMode.BOTH),
            aiProvider = runCatching { AiProvider.valueOf(providerStr) }.getOrDefault(AiProvider.GEMINI),
            apiKey = prefs[KEY_API_KEY] ?: "",
            apiEndpoint = prefs[KEY_API_ENDPOINT]
                ?: "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            modelName = prefs[KEY_MODEL_NAME] ?: "gemini-2.5-flash",
            systemPrompt = prefs[KEY_SYSTEM_PROMPT]
                ?: "أنت مساعد ذكي سريع ودقيق. ستستلم صورة أو نصاً مستخرجاً من صورة وصلت عبر واتساب. اقرأ السؤال بدقة وأعطِ الإجابة الصحيحة بشكل مباشر ومختصر وواضح باللغة المناسبة للسؤال."
        )
    }

    suspend fun getSnapshot(): AssistantSettings = settingsFlow.first()

    suspend fun setEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun setDisplayMode(mode: DisplayMode) {
        context.dataStore.edit { it[KEY_DISPLAY_MODE] = mode.name }
    }

    suspend fun updateAiConfig(
        provider: AiProvider,
        apiKey: String,
        endpoint: String,
        modelName: String,
        systemPrompt: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[KEY_AI_PROVIDER] = provider.name
            prefs[KEY_API_KEY] = apiKey.trim()
            prefs[KEY_API_ENDPOINT] = endpoint.trim()
            prefs[KEY_MODEL_NAME] = modelName.trim()
            prefs[KEY_SYSTEM_PROMPT] = systemPrompt.trim()
        }
    }
}
