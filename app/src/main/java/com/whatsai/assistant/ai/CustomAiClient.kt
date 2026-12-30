package com.whatsai.assistant.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.data.ChatMessageItem
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import com.whatsai.assistant.websession.ImageUploadLimitReachedException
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

data class QaPair(
    val question: String,
    val correctAnswer: String
)

data class StructuredImageQaResult(
    val isQuestionFound: Boolean,
    val extractedQuestion: String,
    val correctAnswer: String,
    val qaPairs: List<QaPair> = emptyList(),
    val tokensUsed: Int,
    val sentAsImage: Boolean = true,
    val imageRejectedByModel: Boolean = false,
    val modeNotice: String = ""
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
     * Analyzes an incoming question via either Direct Image upload OR Extracted Text-Only (`sendImageDirectly = false`),
     * and if the model rejects image upload / reaches daily image limit, automatically retries as Text-Only in the
     * user's preferred `startNewConversation` thread mode and flags `imageRejectedByModel = true` so the user is alerted!
     */
    suspend fun analyzeImageForQa(
        context: Context,
        bitmap: Bitmap,
        ocrHintText: String,
        imageSourceLabel: String,
        systemPrompt: String,
        agent: AiAgentProfile,
        sendImageDirectly: Boolean = true,
        startNewConversation: Boolean = false,
        lazyOcrFallback: (suspend () -> String)? = null
    ): Result<StructuredImageQaResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!agent.isReady()) {
                throw IllegalStateException("يرجى تسجيل الدخول لاشتراكك في (${agent.name}) من تبويب الوكلاء أولاً.")
            }

            val isGemini = agent.protocol == AgentProtocol.GEMINI ||
                agent.baseUrl.contains("gemini.google.com", ignoreCase = true) ||
                agent.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)

            fun buildInstruction(isTextOnly: Boolean, textForPrompt: String): String = buildString {
                appendLine(systemPrompt)
                if (isTextOnly) {
                    appendLine("النص المستخرج من الصورة:")
                    appendLine(textForPrompt.ifBlank { "(نص غير واضح)" })
                } else if (textForPrompt.isNotBlank()) {
                    appendLine("نص مساعد: $textForPrompt")
                }
                appendLine("مهم جداً: اقرأ جميع الأسئلة الموجودة (إن كان هناك سؤال واحد أو عدة أسئلة: الأول، الثاني، الثالث...) وأجب على كل سؤال بدقة واختصار بدون ترك أي سؤال!")
                appendLine("أرجع JSON فقط بهذا الشكل:")
                appendLine("""{"has_question":true,"questions":[{"question":"نص السؤال 1","correct_answer":"الإجابة الصحيحة 1"},{"question":"نص السؤال 2","correct_answer":"الإجابة الصحيحة 2"}]}""")
                append("""وإذا لم يوجد أي سؤال أرجع: {"has_question":false,"questions":[]}""")
            }

            var actuallySentAsImage = sendImageDirectly
            var rejectedImageUpload = false
            var notice = ""
            var resolvedOcrText = ocrHintText

            val (rawText, usedTokens) = if (sendImageDirectly) {
                try {
                    val prompt = buildInstruction(isTextOnly = false, textForPrompt = resolvedOcrText)
                    if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                        val webAnswer = DirectSubscriptionWebEngine.askDirectWebSubscription(
                            context = context,
                            isGemini = isGemini,
                            promptText = prompt,
                            selectedModel = agent.selectedModel,
                            bitmap = bitmap,
                            startNewConversation = startNewConversation
                        ).getOrThrow()
                        webAnswer to (estimateTokens(prompt + webAnswer) + 220)
                    } else {
                        val base64Jpeg = encodeBitmapToBase64(bitmap)
                        if (isGemini) executeGeminiVisionCall(agent, prompt, base64Jpeg)
                        else executeOpenAiVisionCall(agent, prompt, base64Jpeg)
                    }
                } catch (imgErr: Exception) {
                    val msg = imgErr.message.orEmpty()
                    val isImageQuotaOrUnsupported = imgErr is ImageUploadLimitReachedException ||
                        msg.contains("image", ignoreCase = true) ||
                        msg.contains("upload", ignoreCase = true) ||
                        msg.contains("limit", ignoreCase = true) ||
                        msg.contains("429") ||
                        msg.contains("vision", ignoreCase = true) ||
                        msg.contains("رفع الصور")

                    if (isImageQuotaOrUnsupported) {
                        if (resolvedOcrText.isBlank() && lazyOcrFallback != null) {
                            resolvedOcrText = lazyOcrFallback.invoke()
                        }
                    }

                    if (isImageQuotaOrUnsupported && resolvedOcrText.isNotBlank()) {
                        actuallySentAsImage = false
                        rejectedImageUpload = true
                        notice = "⚠️ تنبيه: توقف (${agent.name}) عن استقبال الصور أو وصل للحد اليومي — تم التحويل تلقائياً لإرسال النص المستخرج!"
                        val textPrompt = buildInstruction(isTextOnly = true, textForPrompt = resolvedOcrText)
                        if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                            val webTextAns = DirectSubscriptionWebEngine.askDirectWebSubscription(
                                context = context,
                                isGemini = isGemini,
                                promptText = textPrompt,
                                selectedModel = agent.selectedModel,
                                bitmap = null,
                                startNewConversation = startNewConversation
                            ).getOrThrow()
                            webTextAns to estimateTokens(textPrompt + webTextAns)
                        } else if (isGemini) {
                            val res = executeGeminiChat(agent, emptyList(), textPrompt, "")
                            res.replyText to res.tokensUsed
                        } else {
                            val res = executeOpenAiChat(agent, emptyList(), textPrompt, "")
                            res.replyText to res.tokensUsed
                        }
                    } else {
                        throw imgErr
                    }
                }
            } else {
                val textPrompt = buildInstruction(isTextOnly = true, textForPrompt = resolvedOcrText)
                if (agent.authMode == AuthMode.WEB_SUBSCRIPTION) {
                    val webTextAns = DirectSubscriptionWebEngine.askDirectWebSubscription(
                        context = context,
                        isGemini = isGemini,
                        promptText = textPrompt,
                        selectedModel = agent.selectedModel,
                        bitmap = null,
                        startNewConversation = startNewConversation
                    ).getOrThrow()
                    webTextAns to estimateTokens(textPrompt + webTextAns)
                } else if (isGemini) {
                    val res = executeGeminiChat(agent, emptyList(), textPrompt, "")
                    res.replyText to res.tokensUsed
                } else {
                    val res = executeOpenAiChat(agent, emptyList(), textPrompt, "")
                    res.replyText to res.tokensUsed
                }
            }

            parseStructuredQaResponse(
                rawText = rawText,
                ocrFallback = resolvedOcrText,
                tokensUsed = usedTokens,
                sentAsImage = actuallySentAsImage,
                imageRejectedByModel = rejectedImageUpload,
                modeNotice = notice
            )
        }
    }

    /**
     * Multi-turn Direct Chat with any selected [AiAgentProfile] (supports Same vs New conversation)!
     */
    suspend fun sendChatMessage(
        context: Context,
        agent: AiAgentProfile,
        history: List<ChatMessageItem>,
        userMessage: String,
        systemPrompt: String,
        startNewConversation: Boolean = false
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
                    bitmap = null,
                    startNewConversation = startNewConversation
                ).getOrThrow()
                ChatCompletionResult(
                    replyText = reply,
                    tokensUsed = estimateTokens(userMessage + reply)
                )
            } else if (isGemini) {
                executeGeminiChat(agent, if (startNewConversation) emptyList() else history, userMessage, systemPrompt)
            } else {
                executeOpenAiChat(agent, if (startNewConversation) emptyList() else history, userMessage, systemPrompt)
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
                    .put("maxOutputTokens", 1800)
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

    /**
     * Ultra-resilient JSON & Regex Q&A Parser:
     * Handles complete JSON `{...}`, markdown-fenced JSON, AND truncated/missing-brace JSON like:
     * `has_question":true,"question":"التخطيط: ...","correct_answer":"B. الإعداد المسبق لمواجهة المستقبل."}`
     * so raw JSON keys NEVER leak into `correctAnswer` and clean AI-extracted questions ALWAYS replace noisy OCR!
     */
    private fun parseStructuredQaResponse(
        rawText: String,
        ocrFallback: String,
        tokensUsed: Int,
        sentAsImage: Boolean = true,
        imageRejectedByModel: Boolean = false,
        modeNotice: String = ""
    ): StructuredImageQaResult {
        var cleaned = rawText
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()

        // Auto-repair missing opening `{"` or `{` when SSE stream drops the very first token!
        if (!cleaned.contains('{') && cleaned.contains("has_question") && (cleaned.contains("questions") || cleaned.contains("correct_answer"))) {
            cleaned = if (cleaned.startsWith("\"")) "{$cleaned" else "{\"$cleaned"
        }
        if (cleaned.contains('{') && !cleaned.endsWith("}") && (cleaned.contains("questions") || cleaned.contains("correct_answer"))) {
            val lastQuote = cleaned.lastIndexOf('"')
            if (lastQuote > 0) cleaned = "$cleaned}"
        }

        val jsonStart = cleaned.indexOf('{')
        val jsonEnd = cleaned.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            val jsonCandidate = cleaned.substring(jsonStart, jsonEnd + 1)
            runCatching {
                val obj = JSONObject(jsonCandidate)
                val hasQ = obj.optBoolean("has_question", true)
                val qArray = obj.optJSONArray("questions")
                val parsedPairs = mutableListOf<QaPair>()

                if (qArray != null) {
                    for (i in 0 until qArray.length()) {
                        val item = qArray.optJSONObject(i) ?: continue
                        val q = item.optString("question", "").trim()
                        val ans = item.optString("correct_answer", "").trim()
                        if (ans.isNotBlank() || q.isNotBlank()) {
                            parsedPairs.add(
                                QaPair(
                                    question = q.ifBlank { "سؤال ${i + 1}" },
                                    correctAnswer = ans.ifBlank { q }
                                )
                            )
                        }
                    }
                }

                if (parsedPairs.isEmpty()) {
                    val singleQ = obj.optString("question", "").trim()
                    val singleAns = obj.optString("correct_answer", "").trim()
                    if (singleAns.isNotBlank()) {
                        parsedPairs.add(
                            QaPair(
                                question = singleQ.ifBlank { ocrFallback.ifBlank { "سؤال مستخرج من الصورة" } },
                                correctAnswer = singleAns
                            )
                        )
                    }
                }

                if (!hasQ && parsedPairs.isEmpty()) {
                    return StructuredImageQaResult(
                        isQuestionFound = false,
                        extractedQuestion = "",
                        correctAnswer = "",
                        qaPairs = emptyList(),
                        tokensUsed = tokensUsed,
                        sentAsImage = sentAsImage,
                        imageRejectedByModel = imageRejectedByModel,
                        modeNotice = modeNotice
                    )
                }

                if (parsedPairs.isNotEmpty()) {
                    val combinedQ = if (parsedPairs.size == 1) {
                        parsedPairs.first().question
                    } else {
                        parsedPairs.mapIndexed { i, p -> "${i + 1}. ${p.question}" }.joinToString("\n")
                    }
                    val combinedA = if (parsedPairs.size == 1) {
                        parsedPairs.first().correctAnswer
                    } else {
                        parsedPairs.mapIndexed { i, p -> "${i + 1}. ${p.correctAnswer}" }.joinToString("\n")
                    }
                    return StructuredImageQaResult(
                        isQuestionFound = true,
                        extractedQuestion = combinedQ,
                        correctAnswer = combinedA,
                        qaPairs = parsedPairs,
                        tokensUsed = tokensUsed,
                        sentAsImage = sentAsImage,
                        imageRejectedByModel = imageRejectedByModel,
                        modeNotice = modeNotice
                    )
                }
            }
        }

        // Regex fallback for multiple `"question":"..." ... "correct_answer":"..."` pairs
        val pairRegex = Regex(
            """"?question"?\s*:\s*"(.*?)"\s*,\s*"?correct_answer"?\s*:\s*"(.*?)"""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val regexPairs = pairRegex.findAll(cleaned).mapNotNull { m ->
            val q = m.groupValues.getOrNull(1)?.replace("\\\"", "\"")?.replace("\\n", "\n")?.trim().orEmpty()
            val a = m.groupValues.getOrNull(2)?.replace("\\\"", "\"")?.replace("\\n", "\n")?.trim().orEmpty()
            if (a.isNotBlank()) QaPair(q.ifBlank { ocrFallback.ifBlank { "سؤال مستخرج" } }, a) else null
        }.toList()

        if (regexPairs.isNotEmpty()) {
            return StructuredImageQaResult(
                isQuestionFound = true,
                extractedQuestion = regexPairs.first().question,
                correctAnswer = regexPairs.first().correctAnswer,
                qaPairs = regexPairs,
                tokensUsed = tokensUsed,
                sentAsImage = sentAsImage,
                imageRejectedByModel = imageRejectedByModel,
                modeNotice = modeNotice
            )
        }

        val fallbackPair = if (cleaned.isNotBlank()) {
            listOf(QaPair(ocrFallback.ifBlank { "سؤال مصور" }, cleaned))
        } else emptyList()

        return StructuredImageQaResult(
            isQuestionFound = cleaned.isNotBlank(),
            extractedQuestion = ocrFallback.ifBlank { "سؤال مصور" },
            correctAnswer = cleaned,
            qaPairs = fallbackPair,
            tokensUsed = tokensUsed,
            sentAsImage = sentAsImage,
            imageRejectedByModel = imageRejectedByModel,
            modeNotice = modeNotice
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
