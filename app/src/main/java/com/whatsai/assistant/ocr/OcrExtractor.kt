package com.whatsai.assistant.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Crash-Proof High-Speed Bilingual Arabic + English OCR Engine (v2.6):
 * - Copies `tessdata` (`ara.traineddata` + `eng.traineddata`) once to disk and caches the directory path.
 * - Downscales oversized 12MP/4K photos to 960px max dimension (4x faster pixel scanning).
 * - Uses fresh `TessBaseAPI` lifecycle inside `runCatching` with proper `recycle()` so native C++ `libtesseract.so`
 *   never hits stale page-iterator state across sequential background images, with instant Google ML Kit fallback!
 */
class OcrExtractor {

    private val mlKitRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val tessMutex = Mutex()
    @Volatile
    private var cachedTessRootDir: File? = null

    suspend fun extractText(context: Context, bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val optimizedBitmap = scaleForFastOcr(bitmap)

        // 1. Fast Offline Tesseract 5 Bilingual Arabic + English (`ara+eng`)
        val tesseractText = runCatching {
            extractWithSafeTesseract(context.applicationContext, optimizedBitmap)
        }.getOrDefault("")

        // 2. Fast Google ML Kit (great for sharp English options A/B/C/D, equations, and numbers)
        val mlKitText = runCatching {
            val image = InputImage.fromBitmap(optimizedBitmap, 0)
            mlKitRecognizer.process(image).await().text.trim()
        }.getOrDefault("")

        val best = when {
            tesseractText.isNotBlank() && hasMeaningfulArabicOrWords(tesseractText) -> {
                // If ML Kit found substantial English lines missing from Tesseract, append cleanly
                val extraLatin = mlKitText.lines()
                    .map { it.trim() }
                    .filter { line ->
                        line.length >= 6 &&
                            line.any { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } &&
                            !tesseractText.contains(line.take(12), ignoreCase = true)
                    }
                if (extraLatin.isNotEmpty() && tesseractText.length < 2200) {
                    "$tesseractText\n${extraLatin.joinToString("\n")}"
                } else {
                    tesseractText
                }
            }
            mlKitText.length > tesseractText.length -> mlKitText
            else -> listOf(tesseractText, mlKitText).filter { it.isNotBlank() }.joinToString("\n")
        }
        cleanOcrArtifacts(best)
    }

    private suspend fun extractWithSafeTesseract(appContext: Context, bitmap: Bitmap): String {
        return tessMutex.withLock {
            val baseDir = cachedTessRootDir ?: ensureTessDataCopied(appContext).also {
                cachedTessRootDir = it
            }
            val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@withLock ""
            }
            val tess = TessBaseAPI()
            try {
                if (!tess.init(baseDir.absolutePath, "ara+eng")) {
                    return@withLock ""
                }
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                tess.setImage(argb)
                tess.utF8Text?.trim().orEmpty()
            } finally {
                runCatching { tess.recycle() }
            }
        }
    }

    private fun scaleForFastOcr(src: Bitmap): Bitmap {
        val maxDim = 1440
        if (src.width <= maxDim && src.height <= maxDim) return src
        val ratio = minOf(maxDim.toFloat() / src.width, maxDim.toFloat() / src.height)
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun ensureTessDataCopied(appContext: Context): File {
        val rootDir = File(appContext.filesDir, "tesseract")
        val tessDataDir = File(rootDir, "tessdata")
        if (!tessDataDir.exists()) tessDataDir.mkdirs()

        for (langFile in listOf("ara.traineddata", "eng.traineddata")) {
            val dest = File(tessDataDir, langFile)
            if (!dest.exists() || dest.length() < 10_000L) {
                appContext.assets.open("tessdata/$langFile").use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
        return rootDir
    }

    private fun hasMeaningfulArabicOrWords(text: String): Boolean {
        val arabicChars = text.count { it in '\u0600'..'\u06FF' }
        val latinLetters = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        return arabicChars >= 4 || latinLetters >= 8
    }

    private fun cleanOcrArtifacts(raw: String): String {
        return raw.lines()
            .map { it.trim() }
            .filter { line ->
                val isLaptopKeyNoise = line.matches(
                    Regex("^(F[1-9]|F1[0-2]|PrtSc|Ins|Del|Esc|Tab|CapsLock|Shift|Ctrl|Alt|Fn)$", RegexOption.IGNORE_CASE)
                )
                line.isNotEmpty() && !isLaptopKeyNoise
            }
            .joinToString("\n")
            .trim()
    }
}
