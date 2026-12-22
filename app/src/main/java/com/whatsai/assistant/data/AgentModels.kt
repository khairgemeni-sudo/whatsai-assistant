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
    WEB_SUBSCRIPTION, // Direct Gemini Pro / ChatGPT Plus consumer web account (ZERO API keys, ZERO extra cost!)
    API_KEY,          // Optional API key mode for external sites (OpenRouter, Groq, DeepSeek, etc.)
    GOOGLE_OAUTH
}

/**
 * Represents an individual AI Agent / Provider profile:
 * - Built-in Gemini Pro & ChatGPT Plus default to [AuthMode.WEB_SUBSCRIPTION] so the user signs into
 *   `gemini.google.com` and `chatgpt.com` directly using their existing paid consumer subscription
 *   with ZERO API keys and ZERO extra pay-as-you-go charges!
 * - Custom sites (OpenRouter, Groq, DeepSeek, etc.) can still use [AuthMode.API_KEY] with auto model discovery.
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
    val webSessionConnected: Boolean = false,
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

    fun isReady(): Boolean = when (authMode) {
        AuthMode.WEB_SUBSCRIPTION -> webSessionConnected
        AuthMode.API_KEY, AuthMode.GOOGLE_OAUTH -> apiKeyOrToken.isNotBlank()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol.name)
        put("authMode", authMode.name)
        put("accountEmail", accountEmail)
        put("subscriptionTier", subscriptionTier)
        put("baseUrl", baseUrl)
        put("apiKeyOrToken", apiKeyOrToken)
        put("webSessionConnected", webSessionConnected)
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
            val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
            val defaultMode = if (id == "builtin_gemini" || id == "builtin_openai") {
                AuthMode.WEB_SUBSCRIPTION
            } else {
                AuthMode.API_KEY
            }
            val isLegacyOutdatedList = models.isEmpty() ||
                models == listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.0-flash") ||
                models == listOf("Gemini 2.5 Pro", "Gemini 2.5 Flash", "Gemini Deep Research") ||
                models == listOf("gpt-4o", "gpt-4o-mini", "o3-mini") ||
                models == listOf("GPT-4o (Plus)", "o3 / o4-mini (Plus)", "GPT-4.5 (Plus)")

            val upgradedModels = when {
                isLegacyOutdatedList && id == "builtin_gemini" -> listOf(
                    "Gemini 4 Neon (Deeper Analysis)",
                    "Gemini Helium (High-Speed)",
                    "Gemini 4 Hydrogen",
                    "Gemini 3.1 Pro",
                    "Gemini Deep Research"
                )
                isLegacyOutdatedList && id == "builtin_openai" -> listOf(
                    "GPT-6.3 Astra",
                    "GPT-6.2 Sol",
                    "GPT-5.5 Thinking",
                    "GPT-5.5 Instant",
                    "GPT-5.4 Pro"
                )
                else -> models
            }

            val rawSelected = obj.optString("selectedModel", "")
            val upgradedSelected = if (isLegacyOutdatedList || rawSelected.isBlank()) {
                upgradedModels.firstOrNull() ?: rawSelected
            } else {
                rawSelected
            }

            return AiAgentProfile(
                id = id,
                name = obj.optString("name", "وكيل ذكي"),
                protocol = runCatching {
                    AgentProtocol.valueOf(obj.optString("protocol", AgentProtocol.OPENAI_COMPATIBLE.name))
                }.getOrDefault(AgentProtocol.OPENAI_COMPATIBLE),
                authMode = runCatching {
                    AuthMode.valueOf(obj.optString("authMode", defaultMode.name))
                }.getOrDefault(defaultMode),
                accountEmail = obj.optString("accountEmail", ""),
                subscriptionTier = obj.optString("subscriptionTier", "اشتراك مباشر بدون مفاتيح"),
                baseUrl = obj.optString("baseUrl", "https://api.openai.com/v1"),
                apiKeyOrToken = obj.optString("apiKeyOrToken", ""),
                webSessionConnected = obj.optBoolean("webSessionConnected", false),
                selectedModel = upgradedSelected,
                availableModels = upgradedModels,
                isActiveForImages = obj.optBoolean("isActiveForImages", true),
                dailyTokenLimit = obj.optLong("dailyTokenLimit", 500_000L),
                tokensUsedToday = obj.optLong("tokensUsedToday", 0L),
                lastUsageDate = obj.optString("lastUsageDate", todayDateKey())
            ).normalizedForToday()
        }

        fun defaultBuiltInAgents(): List<AiAgentProfile> = listOf(
            AiAgentProfile(
                id = "builtin_gemini",
                name = "Google Gemini Pro (اشتراكك المباشر)",
                protocol = AgentProtocol.GEMINI,
                authMode = AuthMode.WEB_SUBSCRIPTION,
                subscriptionTier = "اشتراك Gemini Pro المباشر (0$ رسوم API)",
                baseUrl = "https://gemini.google.com/app",
                selectedModel = "Gemini 4 Neon (Deeper Analysis)",
                availableModels = listOf(
                    "Gemini 4 Neon (Deeper Analysis)",
                    "Gemini Helium (High-Speed)",
                    "Gemini 4 Hydrogen",
                    "Gemini 3.1 Pro",
                    "Gemini Deep Research"
                ),
                isActiveForImages = true,
                dailyTokenLimit = 2_000_000L
            ),
            AiAgentProfile(
                id = "builtin_openai",
                name = "ChatGPT Plus (اشتراكك المباشر)",
                protocol = AgentProtocol.OPENAI_COMPATIBLE,
                authMode = AuthMode.WEB_SUBSCRIPTION,
                subscriptionTier = "اشتراك ChatGPT Plus المباشر (0$ رسوم API)",
                baseUrl = "https://chatgpt.com/",
                selectedModel = "GPT-6.3 Astra",
                availableModels = listOf(
                    "GPT-6.3 Astra",
                    "GPT-6.2 Sol",
                    "GPT-5.5 Thinking",
                    "GPT-5.5 Instant",
                    "GPT-5.4 Pro"
                ),
                isActiveForImages = false,
                dailyTokenLimit = 1_500_000L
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
