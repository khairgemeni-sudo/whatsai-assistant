package com.whatsai.assistant.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.DisplayMode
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
 * Multi-Agent Universal Image Question Pipeline:
 * 1. Triggered whenever ANY new image enters the device while the assistant is ON
 *    (from Camera, WhatsApp received/copied image, Gallery, Screenshots, or NotificationListener).
 * 2. Deduplicates using SHA-256 visual hash so the same image is never analyzed twice.
 * 3. Dispatches IN PARALLEL to all active AI Agents selected by the user:
 *    - Google Gemini alone
 *    - ChatGPT / OpenAI alone
 *    - BOTH Gemini + OpenAI together
 *    - Or any Custom Website/API Agent added by URL + Key!
 * 4. Updates each agent's Daily Token Usage Progress Bar (`recordTokenUsage`).
 * 5. If the image contains a question, permanently saves `Question + Correct Answer` in `QaVaultDatabase`
 *    and displays the Question + Correct Answer immediately via Floating Bubble and/or Heads-Up Notification.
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
            val warn = "يرجى ربط حساب Gemini أو ChatGPT أو إضافة مفتاح وكيل من تبويب (الوكلاء) أولاً."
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

        val agentNames = activeAgents.joinToString(" + ") { it.name }
        AnswerHistoryRepository.setStatus("جاري فحص الصورة ($senderName) عبر: $agentNames...")

        if ((settings.displayMode == DisplayMode.FLOATING_BUBBLE || settings.displayMode == DisplayMode.BOTH) &&
            Settings.canDrawOverlays(context)
        ) {
            FloatingBubbleService.showLoading(context, "$senderName • $agentNames")
        }

        val extractedText = ocrExtractor.extractText(bitmap)
        val vaultDb = QaVaultDatabase.getInstance(context)

        // Run all selected agents concurrently (e.g. Gemini Pro + ChatGPT Plus + Custom Agent)
        val agentOutcomes = coroutineScope {
            activeAgents.map { agent ->
                async {
                    agent to aiClient.analyzeImageForQa(
                        context = context,
                        bitmap = bitmap,
                        ocrHintText = extractedText,
                        imageSourceLabel = senderName,
                        systemPrompt = settings.systemPrompt,
                        agent = agent
                    )
                }
            }.map { it.await() }
        }

        val formattedBlocks = mutableListOf<String>()
        var anyQuestionDetected = false

        for ((agent, outcome) in agentOutcomes) {
            outcome.fold(
                onSuccess = { qa ->
                    // Track daily token usage bar for this specific agent
                    prefs.recordTokenUsage(agent.id, qa.tokensUsed)

                    if (qa.isQuestionFound && qa.correctAnswer.isNotBlank()) {
                        anyQuestionDetected = true
                        vaultDb.insertQa(
                            SavedQaItem(
                                agentId = agent.id,
                                agentName = agent.name,
                                modelName = agent.selectedModel,
                                imageSource = senderName,
                                questionText = qa.extractedQuestion,
                                correctAnswer = qa.correctAnswer,
                                tokensUsed = qa.tokensUsed
                            )
                        )

                        val block = buildString {
                            if (activeAgents.size > 1) {
                                appendLine("🤖 [${agent.name} • ${agent.selectedModel}]")
                            }
                            appendLine("❓ السؤال: ${qa.extractedQuestion}")
                            append("✅ الإجابة الصحيحة: ${qa.correctAnswer}")
                        }
                        formattedBlocks.add(block)
                    }
                },
                onFailure = { err ->
                    formattedBlocks.add("⚠️ [${agent.name}]: ${err.message ?: "خطأ في الاتصال"}")
                }
            )
        }

        if (!anyQuestionDetected && formattedBlocks.none { it.startsWith("⚠️") }) {
            AnswerHistoryRepository.setStatus("تم فحص الصورة ($senderName): لا تحتوي على سؤال.")
            FloatingBubbleService.hide(context)
            return
        }

        val combinedDisplay = formattedBlocks.joinToString("\n━━━━━━━━━━━━━━\n")
        AnswerHistoryRepository.setStatus("تم حفظ السؤال والإجابة الصحيحة في السجل الدائم ✅")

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
