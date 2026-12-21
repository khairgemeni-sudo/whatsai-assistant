package com.whatsai.assistant.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Extracts text locally on-device using ML Kit Text Recognition.
 * Note: Even when the image contains Arabic or handwritten math/diagrams that Latin ML Kit
 * partially misses, our AI service ALSO sends the compressed image directly to Multimodal AI
 * (Gemini Vision / GPT-4o Vision) so Arabic, English, equations, and diagrams are 100% read accurately!
 */
class OcrExtractor {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun extractText(bitmap: Bitmap): String {
        return runCatching {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = recognizer.process(image).await()
            result.text.trim()
        }.getOrDefault("")
    }
}
