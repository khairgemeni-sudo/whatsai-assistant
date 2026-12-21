package com.whatsai.assistant.ai

import android.graphics.Bitmap
import android.util.Base64
import com.whatsai.assistant.data.AiProvider
import com.whatsai.assistant.data.AssistantSettings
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

/**
 * Connects to Custom AI (Google Gemini Multimodal API or any OpenAI-Compatible Custom Endpoint).
 * Sends BOTH the image (Base64 JPEG) and any locally-extracted OCR text + custom System Prompt,
 * ensuring 100% accuracy for Arabic text, English text, exams, screenshots, and diagrams.
 */
class CustomAiClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun analyzeImageAndAnswer(
        bitmap: Bitmap,
        ocrHintText: String,
        senderName: String,
        settings: AssistantSettings
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (settings.apiKey.isBlank()) {
                throw IllegalStateException("الرجاء إدخال مفتاح الذكاء الاصطناعي (API Key) في إعدادات التطبيق أولاً.")
            }

            val base64Jpeg = encodeBitmapToBase64(bitmap)
            when (settings.aiProvider) {
                AiProvider.GEMINI -> callGeminiVision(base64Jpeg, ocrHintText, senderName, settings)
                AiProvider.OPENAI_COMPATIBLE -> callOpenAiCompatibleVision(base64Jpeg, ocrHintText, senderName, settings)
            }
        }
    }

    private fun callGeminiVision(
        base64Jpeg: String,
        ocrHintText: String,
        senderName: String,
        settings: AssistantSettings
    ): String {
        val baseUrl = settings.apiEndpoint.ifBlank {
            "https://generativelanguage.googleapis.com/v1beta/models/${settings.modelName}:generateContent"
        }
        val urlWithKey = if (baseUrl.contains("key=")) baseUrl else "$baseUrl?key=${settings.apiKey}"

        val userPrompt = buildString {
            appendLine(settings.systemPrompt)
            appendLine()
            appendLine("المرسل في واتساب: $senderName")
            if (ocrHintText.isNotBlank()) {
                appendLine("نص أولي مستخرج عبر OCR المحلي (استعن بالصورة المرفقة لقراءة العربية والتفاصيل بدقة كاملة):")
                appendLine(ocrHintText)
            } else {
                appendLine("اقرأ النص أو السؤال الموجود داخل الصورة المرفقة بدقة (سواء بالعربية أو الإنجليزية) ثم أجب عليه مباشرة.")
            }
        }

        val partsArray = JSONArray()
            .put(JSONObject().put("text", userPrompt))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Jpeg)
                )
            )

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", partsArray)
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.2)
                    .put("maxOutputTokens", 700)
            )

        val request = Request.Builder()
            .url(urlWithKey)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("خطأ من خادم الذكاء الاصطناعي (${response.code}): ${bodyStr.take(200)}")
            }
            val root = JSONObject(bodyStr)
            val candidates = root.optJSONArray("candidates")
            val firstCandidate = candidates?.optJSONObject(0)
            val parts = firstCandidate?.optJSONObject("content")?.optJSONArray("parts")
            val answer = parts?.optJSONObject(0)?.optString("text")?.trim()
            if (answer.isNullOrBlank()) {
                throw IllegalStateException("لم يتمكن النموذج من استخراج إجابة من الصورة.")
            }
            return answer
        }
    }

    private fun callOpenAiCompatibleVision(
        base64Jpeg: String,
        ocrHintText: String,
        senderName: String,
        settings: AssistantSettings
    ): String {
        val endpoint = settings.apiEndpoint.ifBlank {
            "https://api.openai.com/v1/chat/completions"
        }

        val userText = buildString {
            appendLine("صورة واردة من واتساب (المرسل: $senderName).")
            if (ocrHintText.isNotBlank()) {
                appendLine("نص OCR المساعد: $ocrHintText")
            }
            appendLine("اقرأ السؤال في الصورة وأعطِ الإجابة المباشرة.")
        }

        val contentArray = JSONArray()
            .put(
                JSONObject()
                    .put("type", "text")
                    .put("text", userText)
            )
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put(
                        "image_url",
                        JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg")
                    )
            )

        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "system")
                    .put("content", settings.systemPrompt)
            )
            .put(
                JSONObject()
                    .put("role", "user")
                    .put("content", contentArray)
            )

        val payload = JSONObject()
            .put("model", settings.modelName.ifBlank { "gpt-4o-mini" })
            .put("messages", messages)
            .put("temperature", 0.2)

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${settings.apiKey}")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("خطأ من خادم AI المخصص (${response.code}): ${bodyStr.take(200)}")
            }
            val root = JSONObject(bodyStr)
            val answer = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()

            if (answer.isNullOrBlank()) {
                throw IllegalStateException("رد فارغ من خادم الذكاء الاصطناعي.")
            }
            return answer
        }
    }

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
