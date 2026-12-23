package com.whatsai.assistant.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.ConversationThreadMode
import com.whatsai.assistant.data.DisplayMode
import com.whatsai.assistant.data.ImageSendStrategy
import com.whatsai.assistant.data.QaVaultDatabase
import com.whatsai.assistant.data.SavedQaItem
import com.whatsai.assistant.notification.AnswerNotificationHelper
import com.whatsai.assistant.ocr.OcrExtractor
import com.whatsai.assistant.overlay.FloatingBubbleService
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * Smart Multi-Agent Image & Text Q&A Pipeline (v2.4):
 * - Supports 3 User-Controllable Modes (`ImageSendStrategy`):
 *   1. `AUTO_SMART`: Fast internet + available image quota -> Sends Direct Image.
 *                    Weak internet OR Daily Image Limit Reached OR Model Rejects Image -> Extracts Arabic+English Text locally & sends Text instantly!
 *   2. `DIRECT_IMAGE`: Sends direct image (with automatic fallback to OCR text if model stops accepting images or hits daily limit).
 *   3. `EXTRACT_TEXT_ONLY`: Extracts Arabic+English text locally in-app (Tesseract 5 + ML Kit) and sends lightweight text only!
 * - Supports `ConversationThreadMode.SAME_CONVERSATION` vs `NEW_CONVERSATION`.
 * - Proactively warns the user via Heads-Up Notification & Banner BEFORE/WHEN an agent reaches its daily image limit or stops accepting images!
 */
object ImageQuestionPipeline {

    private val ocrExtractor = OcrExtractor()
    private val aiClient = CustomAiClient()
    private val dedupMutex = Mutex()
    private val recentImageHashes = ArrayDeque<String>()

    suspend fun processIncomingWhatsAppImage(
        context: Context,
        bitmap: Bitmap,
        senderName: String,
        sourceKey: String? = null
    ) {
        val prefs = AssistantPreferences(context)
        val settings = prefs.getSnapshot()

        if (!settings.isEnabled) return

        val activeAgents = settings.activeImageAgents()
        if (activeAgents.isEmpty()) {
            val warn = "يرجى تفعيل أو تسجيل دخول وكيل واحد على الأقل (Gemini Pro أو ChatGPT Plus) من تبويب الوكلاء."
            AnswerHistoryRepository.setStatus(warn)
            AnswerNotificationHelper.showHeadsUpAnswer(context, "تنبيه WhatsAI", warn)
            return
        }

        val visualHash = computeVisualHash(bitmap)
        val shouldProcess = dedupMutex.withLock {
            if (recentImageHashes.contains(visualHash) || (sourceKey != null && recentImageHashes.contains(sourceKey))) {
                false
            } else {
                recentImageHashes.addLast(visualHash)
                if (sourceKey != null) recentImageHashes.addLast(sourceKey)
                while (recentImageHashes.size > 40) {
                    recentImageHashes.removeFirst()
                }
                true
            }
        }
        if (!shouldProcess) return

        val networkTier = NetworkSpeedChecker.detectSpeedTier(context)
        val startNewChat = settings.conversationThreadMode == ConversationThreadMode.NEW_CONVERSATION

        val agentNames = activeAgents.joinToString(" + ") { it.name.substringBefore(" (") }
        AnswerHistoryRepository.setStatus("جاري استخراج النص العربي/الإنجليزي وفحص الصورة عبر: $agentNames...")

        if ((settings.displayMode == DisplayMode.FLOATING_BUBBLE || settings.displayMode == DisplayMode.BOTH) &&
            Settings.canDrawOverlays(context)
        ) {
            FloatingBubbleService.showLoading(context, "$senderName • $agentNames")
        }

        // Extract clean Arabic + English text offline using Tesseract 5 + ML Kit
        val extractedText = ocrExtractor.extractText(context, bitmap)
        val vaultDb = QaVaultDatabase.getInstance(context)
        val proactiveAlerts = mutableListOf<String>()

        val agentOutcomes = coroutineScope {
            activeAgents.map { rawAgent ->
                val agent = rawAgent.normalizedForToday()
                async {
                    // Decide whether THIS agent should receive Direct Image or Extracted Text
                    val sendImageDirectly: Boolean = when (settings.imageSendStrategy) {
                        ImageSendStrategy.EXTRACT_TEXT_ONLY -> false
                        ImageSendStrategy.AUTO_SMART -> {
                            when {
                                agent.hasReachedImageLimit() -> {
                                    proactiveAlerts.add("ℹ️ [${agent.name.substringBefore(" (")}]: انتهى حد رفع الصور اليومي — تم الإرسال كنص مستخرج تلقائياً.")
                                    false
                                }
                                networkTier == NetworkSpeedTier.WEAK -> {
                                    proactiveAlerts.add("📶 الإنترنت ضعيف حالياً — تم استخراج النص وإرساله مباشرة لسرعة الإجابة.")
                                    false
                                }
                                else -> true
                            }
                        }
                        ImageSendStrategy.DIRECT_IMAGE -> {
                            if (agent.hasReachedImageLimit()) {
                                proactiveAlerts.add("⚠️ [${agent.name.substringBefore(" (")}]: وصل للحد اليومي للصور (${agent.dailyImageLimit}) — تم التحويل لإرسال النص المستخرج.")
                                false
                            } else {
                                true
                            }
                        }
                    }

                    agent to aiClient.analyzeImageForQa(
                        context = context,
                        bitmap = bitmap,
                        ocrHintText = extractedText,
                        imageSourceLabel = senderName,
                        systemPrompt = settings.systemPrompt,
                        agent = agent,
                        sendImageDirectly = sendImageDirectly,
                        startNewConversation = startNewChat
                    )
                }
            }.map { it.await() }
        }

        val formattedBlocks = mutableListOf<String>()
        var anyQuestionDetected = false

        for ((agent, outcome) in agentOutcomes) {
            outcome.fold(
                onSuccess = { qa ->
                    prefs.recordTokenUsage(agent.id, qa.tokensUsed)

                    val shortName = agent.name.substringBefore(" (")

                    if (qa.imageRejectedByModel) {
                        prefs.markAgentImageUploadBlocked(agent.id, true)
                        AnswerNotificationHelper.showQuotaAlertNotification(
                            context = context,
                            title = "⚠️ توقف استقبال الصور في $shortName",
                            message = "توقف ($shortName) عن استقبال الصور أو وصل للحد اليومي للموقع. تم التحويل تلقائياً لاستخراج النص وإرساله دون انقطاع!"
                        )
                    } else if (qa.sentAsImage) {
                        val updatedAgent = prefs.recordImageSent(agent.id)
                        if (updatedAgent != null) {
                            val rem = updatedAgent.remainingImagesToday()
                            if (rem == 0) {
                                AnswerNotificationHelper.showQuotaAlertNotification(
                                    context = context,
                                    title = "🔔 اكتمل الحد اليومي لصور $shortName",
                                    message = "وصلت إلى الحد اليومي المحدد لرفع الصور (${updatedAgent.dailyImageLimit} صورة). بدءاً من السؤال القادم سيُرسل النص المستخرج تلقائياً!"
                                )
                            } else if (rem in 1..3) {
                                AnswerNotificationHelper.showQuotaAlertNotification(
                                    context = context,
                                    title = "⏳ تنبيه مسبق: اقترب حد الصور في $shortName",
                                    message = "تبقّى لديك ($rem) صور فقط في السقف اليومي لـ $shortName قبل التحول التلقائي لإرسال النصوص."
                                )
                            }
                        }
                    }

                    if (qa.modeNotice.isNotBlank()) {
                        proactiveAlerts.add(qa.modeNotice)
                    }

                    if (qa.isQuestionFound && qa.correctAnswer.isNotBlank()) {
                        anyQuestionDetected = true
                        vaultDb.insertQa(
                            SavedQaItem(
                                agentId = agent.id,
                                agentName = shortName,
                                modelName = agent.selectedModel,
                                imageSource = if (qa.sentAsImage) "$senderName (صورة)" else "$senderName (نص OCR)",
                                questionText = qa.extractedQuestion,
                                correctAnswer = qa.correctAnswer,
                                tokensUsed = qa.tokensUsed
                            )
                        )

                        val deliveryTag = if (qa.sentAsImage) "🖼 صورة" else "📝 نص سريع"
                        val block = buildString {
                            if (activeAgents.size > 1) {
                                appendLine("🤖 [$shortName • ${agent.selectedModel} • $deliveryTag]")
                            }
                            appendLine("❓ السؤال: ${qa.extractedQuestion}")
                            append("✅ الإجابة الصحيحة: ${qa.correctAnswer}")
                        }
                        formattedBlocks.add(block)
                    }
                },
                onFailure = { err ->
                    formattedBlocks.add("⚠️ [${agent.name.substringBefore(" (")}]: ${err.message ?: "خطأ في الاتصال"}")
                }
            )
        }

        if (!anyQuestionDetected && formattedBlocks.none { it.startsWith("⚠️") }) {
            AnswerHistoryRepository.setStatus("تم فحص الصورة ($senderName): لا تحتوي على سؤال.")
            FloatingBubbleService.hide(context)
            return
        }

        val alertsHeader = proactiveAlerts.distinct().joinToString("\n")
        val bodyBlocks = formattedBlocks.joinToString("\n━━━━━━━━━━━━━━\n")
        val combinedDisplay = if (alertsHeader.isNotBlank()) {
            "$alertsHeader\n━━━━━━━━━━━━━━\n$bodyBlocks"
        } else {
            bodyBlocks
        }

        AnswerHistoryRepository.setStatus("تم استخراج السؤال والإجابة الصحيحة وحفظهما بنجاح ✅")

        val showHeadsUp = settings.displayMode == DisplayMode.HEADS_UP_NOTIFICATION ||
            settings.displayMode == DisplayMode.BOTH ||
            !Settings.canDrawOverlays(context)

        val showBubble = (settings.displayMode == DisplayMode.FLOATING_BUBBLE ||
            settings.displayMode == DisplayMode.BOTH) && Settings.canDrawOverlays(context)

        if (showHeadsUp) {
            AnswerNotificationHelper.showHeadsUpAnswer(
                context = context,
                sender = "$senderName ($agentNames)",
                answer = combinedDisplay
            )
        }

        if (showBubble) {
            FloatingBubbleService.showAnswer(
                context = context,
                sender = "$senderName ($agentNames)",
                answer = combinedDisplay
            )
        }
    }

    private fun computeVisualHash(bitmap: Bitmap): String {
        val thumb = Bitmap.createScaledBitmap(bitmap, 16, 16, false)
        val digest = MessageDigest.getInstance("SHA-256")
        val pixels = IntArray(16 * 16)
        thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
        for (px in pixels) {
            digest.update((px shr 16).toByte())
            digest.update((px shr 8).toByte())
            digest.update(px.toByte())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
