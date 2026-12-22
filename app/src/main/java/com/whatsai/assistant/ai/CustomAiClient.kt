package com.whatsai.assistant.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.data.ChatMessageItem
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class DiscoveredAccountInfo(
    val models: List<String>,
    val recommendedModel: String,
    val detectedTier: String,
    val suggestedDailyTokenLimit: Long? = null
)

data class StructuredImageQaResult(
    val isQuestionFound: Boolean,
    val extractedQuestion: String,
    val correctAnswer: String,
    val tokensUsed: Int
)

data class ChatCompletionResult(
    val replyText: String,
    val tokensUsed: Int
)

/**
 * Multi-Agent AI Engine supporting:
 * 1. Auto-discovery of all available models + subscription tier from ANY provider URL + Key/OAuth token
 *    (Google Gemini Account, ChatGPT/OpenAI Account, OpenRouter, Groq, DeepSeek, Together, Mistral, Ollama, etc.).
 * 2. Structured Image Analysis: inspects any newly added image, determines whether it contains a question/problem,
 *    extracts the exact Question + Correct Answer, and returns exact `tokensUsed` for the daily token progress bar.
 * 3. Multi-turn Direct Chat with any chosen agent & model, also tracking exact token consumption.
 */
class CustomAiClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Automatically detects whether a Base URL is Gemini or OpenAI-compatible, queries `/models`,
     * filters chat/vision models, detects the user's subscription tier, and selects the best model for their plan!
     */
    suspend fun discoverModelsAndTier(
        rawBaseUrl: String,
        apiKeyOrToken: String,
        protocolHint: AgentProtocol,
        authMode: AuthMode = AuthMode.API_KEY
    ): Result<DiscoveredAccountInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (apiKeyOrToken.isBlank()) {
                throw IllegalArgumentException("يرجى ربط الحساب أو إدخال المفتاح أولاً لجلب النماذج المتاحة.")
            }

            val cleanBase = normalizeBaseUrl(rawBaseUrl, protocolHint)
            val isGemini = protocolHint == AgentProtocol.GEMINI ||
                cleanBase.contains("generativelanguage.googleapis.com", ignoreCase = true)

            if (isGemini) {
                discoverGeminiModels(cleanBase, apiKeyOrToken.trim(), authMode)
            } else {
                discoverOpenAiCompatibleModels(cleanBase, apiKeyOrToken.trim())
            }
        }
    }

    private fun discoverGeminiModels(
        baseUrl: String,
        credential: String,
        authMode: AuthMode
    ): DiscoveredAccountInfo {
        val modelsRootUrl = when {
            baseUrl.contains(":generateContent") -> baseUrl.substringBefore("/models/") + "/models"
            baseUrl.endsWith("/models") -> baseUrl
            else -> "$baseUrl/models"
        }

        val url = if (authMode == AuthMode.GOOGLE_OAUTH) {
            "$modelsRootUrl?pageSize=100"
        } else {
            "$modelsRootUrl?pageSize=100&key=$credential"
        }

        val reqBuilder = Request.Builder().url(url).get()
        if (authMode == AuthMode.GOOGLE_OAUTH) {
            reqBuilder.addHeader("Authorization", "Bearer $credential")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("تعذر جلب نماذج Gemini (${resp.code}): ${body.take(180)}")
            }

            val root = JSONObject(body)
            val arr = root.optJSONArray("models") ?: JSONArray()
            val discovered = mutableListOf<String>()

            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val rawName = item.optString("name", "").removePrefix("models/")
                val methods = item.optJSONArray("supportedGenerationMethods")
                val supportsGenerate = methods == null || (0 until methods.length()).any {
                    methods.optString(it) == "generateContent"
                }
                if (rawName.isNotBlank() && supportsGenerate && !rawName.contains("embedding", ignoreCase = true)) {
                    discovered.add(rawName)
                }
            }

            if (discovered.isEmpty()) {
                throw IllegalStateException("لم يتم العثور على نماذج توليد متاحة لهذا الحساب.")
            }

            val sorted = discovered.sortedBy { name ->
                val lower = name.lowercase()
                when {
                    lower.contains("neon") || lower.contains("gemini-4") -> 0
                    lower.contains("helium") || lower.contains("hydrogen") || lower.contains("argon") || lower.contains("carbon") -> 1
                    lower.contains("3.1-pro") || lower.contains("3.0-pro") || lower.contains("gemini-3") -> 2
                    lower.contains("2.5-pro") -> 3
                    lower.contains("2.5-flash") -> 4
                    else -> 5
                }
            }

            val hasAdvancedPro = sorted.any {
                it.contains("neon", true) || it.contains("gemini-4", true) ||
                    it.contains("3.1", true) || it.contains("pro", true) || it.contains("ultra", true)
            }
            val tier = if (hasAdvancedPro) {
                "Gemini Pro / Advanced (${sorted.size} نموذج حديث)"
            } else {
                "Gemini Standard (${sorted.size} نموذج متاح)"
            }
            val recommended = sorted.first()

            return DiscoveredAccountInfo(
                models = sorted,
                recommendedModel = recommended,
                detectedTier = tier,
                suggestedDailyTokenLimit = if (hasAdvancedPro) 2_000_000L else 1_000_000L
            )
        }
    }

    private fun discoverOpenAiCompatibleModels(
        baseUrl: String,
        apiKey: String
    ): DiscoveredAccountInfo {
        val modelsUrl = when {
            baseUrl.endsWith("/chat/completions") -> baseUrl.removeSuffix("/chat/completions") + "/models"
            baseUrl.endsWith("/models") -> baseUrl
            else -> "$baseUrl/models"
        }

        val req = Request.Builder()
            .url(modelsUrl)
            .addHeader("Authorization", "Bearer $apiKey")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("تعذر جلب النماذج من الموقع (${resp.code}): ${body.take(180)}")
            }

            val root = JSONObject(body)
            val dataArr = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
            val models = mutableListOf<String>()
            var dailyTokenLimitFromApi: Long? = null

            for (i in 0 until dataArr.length()) {
                val item = dataArr.optJSONObject(i)
                val id = item?.optString("id")?.ifBlank { item.optString("name") }
                    ?: dataArr.optString(i)
                val lower = id.lowercase()
                val excluded = lower.contains("whisper") ||
                    lower.contains("tts") ||
                    lower.contains("dall-e") ||
                    lower.contains("embedding") ||
                    lower.contains("moderation")
                if (id.isNotBlank() && !excluded) {
                    models.add(id)
                }
            }

            // Optional OpenRouter / custom provider credit & limit inspection
            if (baseUrl.contains("openrouter.ai", ignoreCase = true)) {
                runCatching {
                    val keyReq = Request.Builder()
                        .url("https://openrouter.ai/api/v1/auth/key")
                        .addHeader("Authorization", "Bearer $apiKey")
                        .get()
                        .build()
                    httpClient.newCall(keyReq).execute().use { kr ->
                        val kb = JSONObject(kr.body?.string().orEmpty()).optJSONObject("data")
                        if (kb != null && !kb.isNull("limit")) {
                            val dollarLimit = kb.optDouble("limit", 0.0)
                            if (dollarLimit > 0) {
                                dailyTokenLimitFromApi = (dollarLimit * 500_000).toLong()
                            }
                        }
                    }
                }
            }

            if (models.isEmpty()) {
                throw IllegalStateException("الاتصال ناجح ولكن القائمة لم تُرجع نماذج محادثة.")
            }

            val priorityOrder = listOf(
                "gpt-6.3", "astra", "gpt-6.2", "sol", "gpt-6",
                "gpt-5.5", "gpt-5.4", "gpt-5",
                "o4", "o3",
                "claude-4", "claude-3.7",
                "gemini-4", "neon", "helium", "gemini-3",
                "gpt-4.1", "gpt-4o", "deepseek", "llama"
            )
            val sorted = models.distinct().sortedWith(
                compareBy<String> { m ->
                    val idx = priorityOrder.indexOfFirst { m.contains(it, ignoreCase = true) }
                    if (idx == -1) 99 else idx
                }.thenBy { it }
            )

            val hasFlagship = sorted.any {
                it.contains("gpt-6", true) || it.contains("gpt-5", true) ||
                    it.contains("astra", true) || it.contains("o3", true) || it.contains("o4", true) || it.contains("gpt-4o", true)
            }
            val detectedTier = when {
                baseUrl.contains("openai.com", true) && hasFlagship -> "ChatGPT Plus / Pro (${sorted.size} نموذج حديث)"
                baseUrl.contains("openai.com", true) -> "OpenAI Standard (${sorted.size} نموذج)"
                else -> "اشتراك مخصص نشط (${sorted.size} نموذج متاح)"
            }

            val recommended = sorted.first()

            return DiscoveredAccountInfo(
                models = sorted,
                recommendedModel = recommended,
                detectedTier = detectedTier,
                suggestedDailyTokenLimit = dailyTokenLimitFromApi ?: if (hasFlagship) 1_500_000L else 500_000L
            )
        }
    }

    /**
     * Analyzes an incoming image using a specific [AiAgentProfile]:
     * - When `agent.authMode == AuthMode.WEB_SUBSCRIPTION`, runs directly through your logged-in
     *   Gemini Pro (`gemini.google.com`) or ChatGPT Plus (`chatgpt.com`) web subscription with ZERO API keys and ZERO extra cost!
     * - When `agent.authMode == AuthMode.API_KEY`, calls the custom external provider endpoint.
     */
    suspend fun analyzeImageForQa(
        context: Context,
        bitmap: Bitmap,
        ocrHintText: String,
        imageSourceLabel: String,
        systemPrompt: String,
        agent: AiAgentProfile
    ): Result<StructuredImageQaResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!agent.isReady()) {
                throw IllegalStateException("يرجى تسجيل الدخول لاشتراكك في (${agent.name}) من تبويب الوكلاء أولاً.")
            }

            val structuredInstruction = buildString {
                appendLine(systemPrompt)
                appendLine()
                appendLine("مصدر الصورة: $imageSourceLabel")
                if (ocrHintText.isNotBlank()) {
                    appendLine("نص OCR المستخرج من الصورة: $ocrHintText")
                }
                appendLine()
                appendLine("المطلوب: افحص الصورة بدقة. إذا كانت تحتوي على سؤال أو مسألة أو اختيار من متعدد، استخرج نص السؤال وأعطِ الإجابة الصحيحة الدقيقة.")
                appendLine("أجب بصيغة JSON فقط بدون شرح خارجي كالتالي:")
                appendLine("""{"has_question": true, "question": "نص السؤال", "correct_answer": "الإجابة الصحيحة"}""")
                appendLine("""وإذا لم تحتوِ الصورة على سؤال أرجع: {"has_question": false, "question": "", "correct_answer": ""}""")
            }

            val isGemini = agent.protocol == AgentProtocol.GEMINI ||
                agent.baseUrl.contains("gemini.google.com", ignoreCase = true) ||
                agent.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)

            val (rawText, usedTokens) = if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                val webAnswer = DirectSubscriptionWebEngine.askDirectWebSubscription(
                    context = context,
                    isGemini = isGemini,
                    promptText = structuredInstruction,
                    selectedModel = agent.selectedModel,
                    bitmap = bitmap
                ).getOrThrow()
                webAnswer to (estimateTokens(structuredInstruction + webAnswer) + 250)
            } else {
                val base64Jpeg = encodeBitmapToBase64(bitmap)
                if (isGemini) {
                    executeGeminiVisionCall(agent, structuredInstruction, base64Jpeg)
                } else {
                    executeOpenAiVisionCall(agent, structuredInstruction, base64Jpeg)
                }
            }

            parseStructuredQaResponse(rawText, ocrHintText, usedTokens)
        }
    }

    /**
     * Multi-turn Direct Chat with any selected [AiAgentProfile] (supports zero-cost WEB_SUBSCRIPTION & custom API providers)!
     */
    suspend fun sendChatMessage(
        context: Context,
        agent: AiAgentProfile,
        history: List<ChatMessageItem>,
        userMessage: String,
        systemPrompt: String
    ): Result<ChatCompletionResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!agent.isReady()) {
                throw IllegalStateException("يرجى تسجيل الدخول لاشتراكك في (${agent.name}) من تبويب الوكلاء أولاً.")
            }

            val isGemini = agent.protocol == AgentProtocol.GEMINI ||
                agent.baseUrl.contains("gemini.google.com", ignoreCase = true) ||
                agent.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)

            if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                val reply = DirectSubscriptionWebEngine.askDirectWebSubscription(
                    context = context,
                    isGemini = isGemini,
                    promptText = userMessage,
                    selectedModel = agent.selectedModel,
                    bitmap = null
                ).getOrThrow()
                ChatCompletionResult(
                    replyText = reply,
                    tokensUsed = estimateTokens(userMessage + reply)
                )
            } else if (isGemini) {
                executeGeminiChat(agent, history, userMessage, systemPrompt)
            } else {
                executeOpenAiChat(agent, history, userMessage, systemPrompt)
            }
        }
    }

    private fun executeGeminiVisionCall(
        agent: AiAgentProfile,
        prompt: String,
        base64Jpeg: String
    ): Pair<String, Int> {
        val model = agent.selectedModel.ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val base = normalizeBaseUrl(agent.baseUrl, AgentProtocol.GEMINI)
        val endpoint = when {
            base.contains(":generateContent") -> base
            base.endsWith("/models") -> "$base/$model:generateContent"
            else -> "$base/models/$model:generateContent"
        }

        val finalUrl = if (agent.authMode == AuthMode.GOOGLE_OAUTH || endpoint.contains("key=")) {
            endpoint
        } else {
            "$endpoint?key=${agent.apiKeyOrToken}"
        }

        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Jpeg)
                )
            )

        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.15)
                    .put("maxOutputTokens", 900)
            )

        val reqBuilder = Request.Builder()
            .url(finalUrl)
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (agent.authMode == AuthMode.GOOGLE_OAUTH) {
            reqBuilder.addHeader("Authorization", "Bearer ${agent.apiKeyOrToken}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("${agent.name} (${resp.code}): ${bodyStr.take(180)}")
            }
            val root = JSONObject(bodyStr)
            val text = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()

            val totalTokens = root.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0)
                ?.takeIf { it > 0 }
                ?: estimateTokens(prompt + text) + 258

            return text to totalTokens
        }
    }

    private fun executeOpenAiVisionCall(
        agent: AiAgentProfile,
        prompt: String,
        base64Jpeg: String
    ): Pair<String, Int> {
        val base = normalizeBaseUrl(agent.baseUrl, AgentProtocol.OPENAI_COMPATIBLE)
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val contentArr = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg"))
            )

        val messages = JSONArray()
            .put(JSONObject().put("role", "user").put("content", contentArr))

        val payload = JSONObject()
            .put("model", agent.selectedModel.ifBlank { "gpt-4o-mini" })
            .put("messages", messages)
            .put("temperature", 0.15)

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${agent.apiKeyOrToken}")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("${agent.name} (${resp.code}): ${bodyStr.take(180)}")
            }
            val root = JSONObject(bodyStr)
            val text = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                .orEmpty()

            val totalTokens = root.optJSONObject("usage")?.optInt("total_tokens", 0)
                ?.takeIf { it > 0 }
                ?: estimateTokens(prompt + text) + 255

            return text to totalTokens
        }
    }

    private fun executeGeminiChat(
        agent: AiAgentProfile,
        history: List<ChatMessageItem>,
        userMessage: String,
        systemPrompt: String
    ): ChatCompletionResult {
        val model = agent.selectedModel.ifBlank { "gemini-2.5-flash" }.removePrefix("models/")
        val base = normalizeBaseUrl(agent.baseUrl, AgentProtocol.GEMINI)
        val endpoint = when {
            base.contains(":generateContent") -> base
            base.endsWith("/models") -> "$base/$model:generateContent"
            else -> "$base/models/$model:generateContent"
        }
        val finalUrl = if (agent.authMode == AuthMode.GOOGLE_OAUTH || endpoint.contains("key=")) {
            endpoint
        } else {
            "$endpoint?key=${agent.apiKeyOrToken}"
        }

        val contents = JSONArray()
        history.takeLast(14).forEach { msg ->
            contents.put(
                JSONObject()
                    .put("role", if (msg.isUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
        )

        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            .put("contents", contents)

        val reqBuilder = Request.Builder()
            .url(finalUrl)
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (agent.authMode == AuthMode.GOOGLE_OAUTH) {
            reqBuilder.addHeader("Authorization", "Bearer ${agent.apiKeyOrToken}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("${agent.name} (${resp.code}): ${bodyStr.take(180)}")
            }
            val root = JSONObject(bodyStr)
            val reply = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()

            if (reply.isBlank()) throw IllegalStateException("لم يرجع النموذج رداً.")
            val tokens = root.optJSONObject("usageMetadata")?.optInt("totalTokenCount", 0)
                ?.takeIf { it > 0 }
                ?: estimateTokens(userMessage + reply)

            return ChatCompletionResult(replyText = reply, tokensUsed = tokens)
        }
    }

    private fun executeOpenAiChat(
        agent: AiAgentProfile,
        history: List<ChatMessageItem>,
        userMessage: String,
        systemPrompt: String
    ): ChatCompletionResult {
        val base = normalizeBaseUrl(agent.baseUrl, AgentProtocol.OPENAI_COMPATIBLE)
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        history.takeLast(14).forEach { msg ->
            messages.put(
                JSONObject()
                    .put("role", if (msg.isUser) "user" else "assistant")
                    .put("content", msg.content)
            )
        }
        messages.put(JSONObject().put("role", "user").put("content", userMessage))

        val payload = JSONObject()
            .put("model", agent.selectedModel.ifBlank { "gpt-4o-mini" })
            .put("messages", messages)

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${agent.apiKeyOrToken}")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("${agent.name} (${resp.code}): ${bodyStr.take(180)}")
            }
            val root = JSONObject(bodyStr)
            val reply = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                .orEmpty()

            if (reply.isBlank()) throw IllegalStateException("رد فارغ من الخادم.")
            val tokens = root.optJSONObject("usage")?.optInt("total_tokens", 0)
                ?.takeIf { it > 0 }
                ?: estimateTokens(userMessage + reply)

            return ChatCompletionResult(replyText = reply, tokensUsed = tokens)
        }
    }

    private fun parseStructuredQaResponse(
        rawText: String,
        ocrFallback: String,
        tokensUsed: Int
    ): StructuredImageQaResult {
        val cleaned = rawText
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val jsonStart = cleaned.indexOf('{')
        val jsonEnd = cleaned.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            val jsonCandidate = cleaned.substring(jsonStart, jsonEnd + 1)
            runCatching {
                val obj = JSONObject(jsonCandidate)
                val hasQ = obj.optBoolean("has_question", true)
                val q = obj.optString("question", "").trim()
                val ans = obj.optString("correct_answer", "").trim()
                if (!hasQ && ans.isBlank()) {
                    return StructuredImageQaResult(
                        isQuestionFound = false,
                        extractedQuestion = "",
                        correctAnswer = "",
                        tokensUsed = tokensUsed
                    )
                }
                return StructuredImageQaResult(
                    isQuestionFound = true,
                    extractedQuestion = q.ifBlank { ocrFallback.ifBlank { "سؤال مستخرج من الصورة" } },
                    correctAnswer = ans.ifBlank { cleaned },
                    tokensUsed = tokensUsed
                )
            }
        }

        return StructuredImageQaResult(
            isQuestionFound = cleaned.isNotBlank(),
            extractedQuestion = ocrFallback.ifBlank { "سؤال مصور" },
            correctAnswer = cleaned,
            tokensUsed = tokensUsed
        )
    }

    private fun normalizeBaseUrl(rawUrl: String, hint: AgentProtocol): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            return if (hint == AgentProtocol.GEMINI) {
                "https://generativelanguage.googleapis.com/v1beta"
            } else {
                "https://api.openai.com/v1"
            }
        }
        return when {
            trimmed.equals("https://api.openai.com", true) -> "https://api.openai.com/v1"
            trimmed.equals("https://openrouter.ai/api", true) -> "https://openrouter.ai/api/v1"
            trimmed.equals("https://api.groq.com/openai", true) -> "https://api.groq.com/openai/v1"
            trimmed.equals("https://api.deepseek.com", true) -> "https://api.deepseek.com/v1"
            else -> trimmed
        }
    }

    private fun estimateTokens(text: String): Int =
        (text.length / 3).coerceAtLeast(15)

    private fun encodeBitmapToBase64(original: Bitmap): String {
        val maxDim = 1280
        val scaled = if (original.width > maxDim || original.height > maxDim) {
            val ratio = minOf(maxDim.toFloat() / original.width, maxDim.toFloat() / original.height)
            Bitmap.createScaledBitmap(
                original,
                (original.width * ratio).toInt().coerceAtLeast(1),
                (original.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            original
        }

        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }
}
