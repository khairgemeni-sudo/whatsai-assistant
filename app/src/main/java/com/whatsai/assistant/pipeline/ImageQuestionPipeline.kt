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
    private val activeImageCount = java.util.concurrent.atomic.AtomicInteger(0)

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
                while (recentImageHashes.size > 60) {
                    recentImageHashes.removeFirst()
                }
                true
            }
        }
        if (!shouldProcess) return

        val currentBatchCount = activeImageCount.incrementAndGet()
        try {
            val networkTier = NetworkSpeedChecker.detectSpeedTier(context)
            val startNewChat = settings.conversationThreadMode == ConversationThreadMode.NEW_CONVERSATION

            val activeAgent = activeAgents.first().normalizedForToday()
            val activeShortName = activeAgent.name.substringBefore(" (")

            val sendImageDirectly: Boolean = when (settings.imageSendStrategy) {
                ImageSendStrategy.EXTRACT_TEXT_ONLY -> false
                ImageSendStrategy.AUTO_SMART -> {
                    when {
                        activeAgent.hasReachedImageLimit() -> false
                        networkTier == NetworkSpeedTier.WEAK -> false
                        else -> true
                    }
                }
                ImageSendStrategy.DIRECT_IMAGE -> !activeAgent.hasReachedImageLimit()
            }

            val statusLabel = if (currentBatchCount > 1) {
                "⚡ جاري قراءة وحل ($currentBatchCount) صور معاً عبر: $activeShortName..."
            } else {
                "⚡ جاري الحل السريع عبر: $activeShortName..."
            }
            AnswerHistoryRepository.setStatus(statusLabel)

            if ((settings.displayMode == DisplayMode.FLOATING_BUBBLE || settings.displayMode == DisplayMode.BOTH) &&
                Settings.canDrawOverlays(context)
            ) {
                FloatingBubbleService.showLoading(context, "$senderName • $activeShortName")
            }

            val vaultDb = QaVaultDatabase.getInstance(context)
            val proactiveAlerts = mutableListOf<String>()

            if (settings.imageSendStrategy == ImageSendStrategy.AUTO_SMART) {
                if (activeAgent.hasReachedImageLimit()) {
                    proactiveAlerts.add("ℹ️ [$activeShortName]: انتهى حد رفع الصور اليومي — تم نسخ النص وإرساله تلقائياً.")
                } else if (networkTier == NetworkSpeedTier.WEAK) {
                    proactiveAlerts.add("📶 الإنترنت ضعيف — تم استخراج النص من الصورة وإرساله مباشرة.")
                }
            } else if (settings.imageSendStrategy == ImageSendStrategy.DIRECT_IMAGE && activeAgent.hasReachedImageLimit()) {
                proactiveAlerts.add("⚠️ [$activeShortName]: وصل للحد اليومي للصور (${activeAgent.dailyImageLimit}) — تم التحويل لنسخ النص.")
            }

            // Run offline OCR up-front when user chose "نسخ النص من الصورة" (or fallback)
            val extractedText = if (!sendImageDirectly) {
                ocrExtractor.extractText(context, bitmap)
            } else {
                ""
            }

            val singleOutcome = aiClient.analyzeImageForQa(
                context = context,
                bitmap = bitmap,
                ocrHintText = extractedText,
                lazyOcrFallback = { ocrExtractor.extractText(context, bitmap) },
                imageSourceLabel = senderName,
                systemPrompt = settings.systemPrompt,
                agent = activeAgent,
                sendImageDirectly = sendImageDirectly,
                startNewConversation = startNewChat
            )

            val agentOutcomes = listOf(activeAgent to singleOutcome)
            val agentNames = activeShortName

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
                                message = "توقف ($shortName) عن استقبال الصور أو وصل للحد اليومي للموقع. تم التحويل تلقائياً لنسخ النص وإرساله!"
                            )
                        } else if (qa.sentAsImage) {
                            val updatedAgent = prefs.recordImageSent(agent.id)
                            if (updatedAgent != null) {
                                val rem = updatedAgent.remainingImagesToday()
                                if (rem == 0) {
                                    AnswerNotificationHelper.showQuotaAlertNotification(
                                        context = context,
                                        title = "🔔 اكتمل الحد اليومي لصور $shortName",
                                        message = "وصلت للحد اليومي لرفع الصور (${updatedAgent.dailyImageLimit}). بدءاً من السؤال القادم سيُنسخ النص ويُرسل تلقائياً!"
                                    )
                                } else if (rem in 1..3) {
                                    AnswerNotificationHelper.showQuotaAlertNotification(
                                        context = context,
                                        title = "⏳ اقترب حد الصور في $shortName",
                                        message = "تبقّى لديك ($rem) صور فقط في السقف اليومي لـ $shortName."
                                    )
                                }
                            }
                        }

                        if (qa.modeNotice.isNotBlank()) {
                            proactiveAlerts.add(qa.modeNotice)
                        }

                        val pairs = qa.qaPairs.ifEmpty {
                            if (qa.isQuestionFound && qa.correctAnswer.isNotBlank()) {
                                listOf(com.whatsai.assistant.ai.QaPair(qa.extractedQuestion, qa.correctAnswer))
                            } else emptyList()
                        }

                        if (pairs.isNotEmpty()) {
                            anyQuestionDetected = true
                            val srcLabel = if (qa.sentAsImage) "$senderName (صورة مباشرة)" else "$senderName (نص منسوخ OCR)"
                            val perQuestionTokens = (qa.tokensUsed / pairs.size).coerceAtLeast(1)

                            val block = buildString {
                                pairs.forEachIndexed { idx, pair ->
                                    vaultDb.insertQa(
                                        SavedQaItem(
                                            agentId = agent.id,
                                            agentName = shortName,
                                            modelName = agent.selectedModel,
                                            imageSource = srcLabel,
                                            questionText = pair.question,
                                            correctAnswer = pair.correctAnswer,
                                            tokensUsed = perQuestionTokens
                                        )
                                    )
                                    if (idx > 0) appendLine("\n──────────")
                                    val prefix = if (pairs.size > 1) "${idx + 1}) " else ""
                                    appendLine("❓ ${prefix}السؤال: ${pair.question}")
                                    append("✅ الإجابة الصحيحة: ${pair.correctAnswer}")
                                }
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
                FloatingBubbleService.notifyLoadingFinishedWithoutAnswer(context)
                return
            }

            val alertsHeader = proactiveAlerts.distinct().joinToString("\n")
            val bodyBlocks = formattedBlocks.joinToString("\n━━━━━━━━━━━━━━\n")
            val combinedDisplay = if (alertsHeader.isNotBlank()) {
                "$alertsHeader\n━━━━━━━━━━━━━━\n$bodyBlocks"
            } else {
                bodyBlocks
            }

            AnswerHistoryRepository.setStatus("تم استخراج وحل جميع الأسئلة وحفظها بنجاح ✅")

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
        } finally {
            activeImageCount.decrementAndGet().coerceAtLeast(0)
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
