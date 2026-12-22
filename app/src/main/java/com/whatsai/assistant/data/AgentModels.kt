package com.whatsai.assistant.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class DisplayMode {
    HEADS_UP_NOTIFICATION,
    FLOATING_BUBBLE,
    BOTH
}

enum class AgentProtocol {
    GEMINI,
    OPENAI_COMPATIBLE
}

enum class AuthMode {
    API_KEY,
    GOOGLE_OAUTH
}

/**
 * Represents an individual AI Agent / Provider profile (e.g., Google Gemini Account, ChatGPT / OpenAI,
 * OpenRouter, Groq, DeepSeek, Together, or any custom URL + Key).
 * Each agent maintains:
 * - Its own base URL, auth token/key, subscription tier badge, and auto-fetched models list
 * - Its own daily token usage counter & daily token limit ceiling (السقف اليومي للتوكن)
 * - Its own active selection flag so the user can pick 1 agent, 2 agents together (Gemini + OpenAI), or any custom agent!
 */
data class AiAgentProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: AgentProtocol,
    val authMode: AuthMode = AuthMode.API_KEY,
    val accountEmail: String = "",
    val subscriptionTier: String = "قياسي",
    val baseUrl: String,
    val apiKeyOrToken: String = "",
    val selectedModel: String,
    val availableModels: List<String> = emptyList(),
    val isActiveForImages: Boolean = true,
    val dailyTokenLimit: Long = 500_000L,
    val tokensUsedToday: Long = 0L,
    val lastUsageDate: String = todayDateKey()
) {
    fun normalizedForToday(): AiAgentProfile {
        val today = todayDateKey()
        return if (lastUsageDate != today) {
            copy(tokensUsedToday = 0L, lastUsageDate = today)
        } else {
            this
        }
    }

    fun usageRatio(): Float {
        val clean = normalizedForToday()
        if (clean.dailyTokenLimit <= 0L) return 0f
        return (clean.tokensUsedToday.toFloat() / clean.dailyTokenLimit.toFloat()).coerceIn(0f, 1f)
    }

    fun isReady(): Boolean = apiKeyOrToken.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol.name)
        put("authMode", authMode.name)
        put("accountEmail", accountEmail)
        put("subscriptionTier", subscriptionTier)
        put("baseUrl", baseUrl)
        put("apiKeyOrToken", apiKeyOrToken)
        put("selectedModel", selectedModel)
        put("availableModels", JSONArray(availableModels))
        put("isActiveForImages", isActiveForImages)
        put("dailyTokenLimit", dailyTokenLimit)
        put("tokensUsedToday", tokensUsedToday)
        put("lastUsageDate", lastUsageDate)
    }

    companion object {
        fun todayDateKey(): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        fun fromJson(obj: JSONObject): AiAgentProfile {
            val modelsArr = obj.optJSONArray("availableModels") ?: JSONArray()
            val models = buildList {
                for (i in 0 until modelsArr.length()) {
                    val m = modelsArr.optString(i).trim()
                    if (m.isNotEmpty()) add(m)
                }
            }
            return AiAgentProfile(
                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = obj.optString("name", "وكيل ذكي"),
                protocol = runCatching {
                    AgentProtocol.valueOf(obj.optString("protocol", AgentProtocol.OPENAI_COMPATIBLE.name))
                }.getOrDefault(AgentProtocol.OPENAI_COMPATIBLE),
                authMode = runCatching {
                    AuthMode.valueOf(obj.optString("authMode", AuthMode.API_KEY.name))
                }.getOrDefault(AuthMode.API_KEY),
                accountEmail = obj.optString("accountEmail", ""),
                subscriptionTier = obj.optString("subscriptionTier", "قياسي"),
                baseUrl = obj.optString("baseUrl", "https://api.openai.com/v1"),
                apiKeyOrToken = obj.optString("apiKeyOrToken", ""),
                selectedModel = obj.optString("selectedModel", ""),
                availableModels = models,
                isActiveForImages = obj.optBoolean("isActiveForImages", true),
                dailyTokenLimit = obj.optLong("dailyTokenLimit", 500_000L),
                tokensUsedToday = obj.optLong("tokensUsedToday", 0L),
                lastUsageDate = obj.optString("lastUsageDate", todayDateKey())
            ).normalizedForToday()
        }

        fun defaultBuiltInAgents(): List<AiAgentProfile> = listOf(
            AiAgentProfile(
                id = "builtin_gemini",
                name = "Google Gemini",
                protocol = AgentProtocol.GEMINI,
                authMode = AuthMode.API_KEY,
                subscriptionTier = "Gemini Free / Advanced",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                selectedModel = "gemini-2.5-flash",
                availableModels = listOf(
                    "gemini-2.5-pro",
                    "gemini-2.5-flash",
                    "gemini-2.0-flash"
                ),
                isActiveForImages = true,
                dailyTokenLimit = 1_000_000L
            ),
            AiAgentProfile(
                id = "builtin_openai",
                name = "ChatGPT / OpenAI",
                protocol = AgentProtocol.OPENAI_COMPATIBLE,
                authMode = AuthMode.API_KEY,
                subscriptionTier = "ChatGPT Plus / API Tier",
                baseUrl = "https://api.openai.com/v1",
                selectedModel = "gpt-4o-mini",
                availableModels = listOf(
                    "gpt-4o",
                    "gpt-4o-mini",
                    "o3-mini"
                ),
                isActiveForImages = false,
                dailyTokenLimit = 500_000L
            )
        )
    }
}

/**
 * Persistent Question & Correct Answer record saved per image/agent and portable across devices.
 */
data class SavedQaItem(
    val id: Long = 0L,
    val agentId: String,
    val agentName: String,
    val modelName: String,
    val imageSource: String, // e.g. "واتساب", "الكاميرا", "المعرض / لقطة شاشة"
    val questionText: String,
    val correctAnswer: String,
    val tokensUsed: Int,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val timestampLabel: String = SimpleDateFormat("yyyy-MM-dd hh:mm a", Locale.getDefault()).format(Date(createdAtEpochMs))
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("agentId", agentId)
        put("agentName", agentName)
        put("modelName", modelName)
        put("imageSource", imageSource)
        put("questionText", questionText)
        put("correctAnswer", correctAnswer)
        put("tokensUsed", tokensUsed)
        put("createdAtEpochMs", createdAtEpochMs)
        put("timestampLabel", timestampLabel)
    }

    companion object {
        fun fromJson(obj: JSONObject): SavedQaItem = SavedQaItem(
            id = obj.optLong("id", 0L),
            agentId = obj.optString("agentId", "builtin_gemini"),
            agentName = obj.optString("agentName", "Google Gemini"),
            modelName = obj.optString("modelName", ""),
            imageSource = obj.optString("imageSource", "المعرض"),
            questionText = obj.optString("questionText", ""),
            correctAnswer = obj.optString("correctAnswer", ""),
            tokensUsed = obj.optInt("tokensUsed", 0),
            createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
            timestampLabel = obj.optString("timestampLabel", "")
        )
    }
}

/**
 * Direct Chat message for the interactive Multi-Agent Chat tab.
 */
data class ChatMessageItem(
    val id: Long = 0L,
    val agentId: String,
    val agentName: String,
    val modelName: String,
    val isUser: Boolean,
    val content: String,
    val tokensUsed: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val timestampLabel: String = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(createdAtEpochMs))
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("agentId", agentId)
        put("agentName", agentName)
        put("modelName", modelName)
        put("isUser", isUser)
        put("content", content)
        put("tokensUsed", tokensUsed)
        put("createdAtEpochMs", createdAtEpochMs)
        put("timestampLabel", timestampLabel)
    }

    companion object {
        fun fromJson(obj: JSONObject): ChatMessageItem = ChatMessageItem(
            id = obj.optLong("id", 0L),
            agentId = obj.optString("agentId", ""),
            agentName = obj.optString("agentName", ""),
            modelName = obj.optString("modelName", ""),
            isUser = obj.optBoolean("isUser", false),
            content = obj.optString("content", ""),
            tokensUsed = obj.optInt("tokensUsed", 0),
            createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
            timestampLabel = obj.optString("timestampLabel", "")
        )
    }
}
