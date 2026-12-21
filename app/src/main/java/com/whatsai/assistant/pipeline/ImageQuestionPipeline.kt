package com.whatsai.assistant.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import com.whatsai.assistant.ai.CustomAiClient
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AnswerRecord
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.DisplayMode
import com.whatsai.assistant.notification.AnswerNotificationHelper
import com.whatsai.assistant.ocr.OcrExtractor
import com.whatsai.assistant.overlay.FloatingBubbleService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * Coordinates the full end-to-end flow:
 * 1. Verifies the user's Master ON/OFF switch is enabled.
 * 2. Deduplicates images (so if both NotificationListener and MediaStore detect the same WhatsApp image,
 *    it is processed only once).
 * 3. Runs local ML Kit OCR + Multimodal Custom AI Vision.
 * 4. Immediately displays the answer while the user stays inside WhatsApp via Heads-Up Notification
 *    and/or Floating Bubble Overlay.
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

        // Respect Master ON/OFF control strictly
        if (!settings.isEnabled) return

        val fingerprint = sourceKey ?: computeVisualHash(bitmap)
        val shouldProcess = dedupMutex.withLock {
            if (recentImageHashes.contains(fingerprint)) {
                false
            } else {
                recentImageHashes.addLast(fingerprint)
                if (recentImageHashes.size > 25) {
                    recentImageHashes.removeFirst()
                }
                true
            }
        }
        if (!shouldProcess) return

        AnswerHistoryRepository.setStatus("جاري قراءة الصورة الواردة من $senderName...")

        if (settings.displayMode == DisplayMode.FLOATING_BUBBLE || settings.displayMode == DisplayMode.BOTH) {
            if (Settings.canDrawOverlays(context)) {
                FloatingBubbleService.showLoading(context, senderName)
            }
        }

        // Step 1: Fast on-device OCR hint
        val extractedText = ocrExtractor.extractText(bitmap)

        // Step 2: Multimodal Custom AI Answer
        AnswerHistoryRepository.setStatus("جاري استنتاج الإجابة عبر الذكاء الاصطناعي...")
        val aiResult = aiClient.analyzeImageAndAnswer(
            bitmap = bitmap,
            ocrHintText = extractedText,
            senderName = senderName,
            settings = settings
        )

        aiResult.fold(
            onSuccess = { answer ->
                val record = AnswerRecord(
                    sender = senderName,
                    extractedText = extractedText.ifBlank { "(تمت قراءة النص مباشرة عبر الرؤية الذكية AI Vision)" },
                    aiAnswer = answer
                )
                AnswerHistoryRepository.addRecord(record)
                AnswerHistoryRepository.setStatus("تمت الإجابة بنجاح (${record.timestamp})")

                // Deliver answer according to user preference while user remains in WhatsApp
                val showHeadsUp = settings.displayMode == DisplayMode.HEADS_UP_NOTIFICATION ||
                    settings.displayMode == DisplayMode.BOTH ||
                    !Settings.canDrawOverlays(context)

                val showBubble = (settings.displayMode == DisplayMode.FLOATING_BUBBLE ||
                    settings.displayMode == DisplayMode.BOTH) && Settings.canDrawOverlays(context)

                if (showHeadsUp) {
                    AnswerNotificationHelper.showHeadsUpAnswer(
                        context = context,
                        sender = senderName,
                        answer = answer
                    )
                }

                if (showBubble) {
                    FloatingBubbleService.showAnswer(
                        context = context,
                        sender = senderName,
                        answer = answer
                    )
                }
            },
            onFailure = { err ->
                val errorMsg = err.message ?: "تعذر الاتصال بخدمة الذكاء الاصطناعي"
                AnswerHistoryRepository.setStatus("تنبيه: $errorMsg")
                AnswerNotificationHelper.showHeadsUpAnswer(
                    context = context,
                    sender = "تنبيه WhatsAI",
                    answer = errorMsg
                )
            }
        )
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
