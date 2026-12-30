package com.whatsai.assistant.service

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.whatsai.assistant.data.AgentProtocol
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.data.AuthMode
import com.whatsai.assistant.notification.AnswerNotificationHelper
import com.whatsai.assistant.overlay.FloatingBubbleService
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Multi-Image Concurrent Gallery / Camera / WhatsApp Foreground Monitor (v2.8):
 * - NEVER drops the 2nd, 3rd, or Nth image when multiple photos arrive at the exact same moment!
 * - Uses a dedicated `processingScope` (SupervisorJob) completely decoupled from MediaStore scan debouncing,
 *   so new `onChange()` events NEVER cancel an already-running image OCR/AI job.
 * - Scans up to 15 newly added rows (`_ID > lastBaselineId` or `DATE_ADDED >= serviceStartEpochSec - 2`)
 *   and dispatches every unseen photo concurrently in chronological order (Photo 1, Photo 2, Photo 3...).
 */
class AssistantMonitorService : LifecycleService() {

    private val processingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaObserver: ContentObserver? = null
    private var scanDebounceJob: Job? = null
    private var serviceStartEpochSec: Long = 0L
    private var baselineMediaId: Long = -1L
    private val dispatchedMediaIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())

    companion object {
        const val ACTION_START = "com.whatsai.assistant.action.START_MONITOR"
        const val ACTION_STOP = "com.whatsai.assistant.action.STOP_MONITOR"

        fun start(context: Context) {
            val intent = Intent(context, AssistantMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AssistantMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceStartEpochSec = System.currentTimeMillis() / 1000L
        lifecycleScope.launch(Dispatchers.IO) {
            baselineMediaId = queryCurrentMaxMediaId()
        }
        registerUniversalGalleryObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                lifecycleScope.launch {
                    AssistantPreferences(applicationContext).setEnabled(false)
                    AnswerHistoryRepository.setStatus("المساعد متوقف (بأمر المستخدم)")
                    FloatingBubbleService.hide(applicationContext)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            else -> {
                val notification = AnswerNotificationHelper.buildMonitorForegroundNotification(this)
                startForeground(AnswerNotificationHelper.MONITOR_NOTIFICATION_ID, notification)
                AnswerHistoryRepository.setStatus("⚡ نشط بالخلفية: يقرأ صورة أو عدة صور معاً في نفس اللحظة")
                lifecycleScope.launch {
                    val snap = AssistantPreferences(applicationContext).getSnapshot()
                    val active = snap.activeImageAgents().firstOrNull()
                    if (active != null && active.authMode == AuthMode.WEB_SUBSCRIPTION) {
                        val isGem = active.id == "builtin_gemini" || active.protocol == AgentProtocol.GEMINI
                        DirectSubscriptionWebEngine.prewarmSessionInBackground(applicationContext, isGem)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun queryCurrentMaxMediaId(): Long {
        return runCatching {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                null,
                null,
                "${MediaStore.Images.Media._ID} DESC"
            )?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun registerUniversalGalleryObserver() {
        if (mediaObserver != null) return

        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                // Only debounce the lightweight MediaStore query; NEVER cancel running AI jobs!
                scanDebounceJob?.cancel()
                scanDebounceJob = lifecycleScope.launch(Dispatchers.IO) {
                    delay(180)
                    scanAllNewlyAddedGalleryImages(retryAttempt = 0)
                }
            }
        }

        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            mediaObserver = observer
        }
    }

    private data class PendingGalleryImage(
        val id: Long,
        val uri: Uri,
        val sourceLabel: String
    )

    private suspend fun scanAllNewlyAddedGalleryImages(retryAttempt: Int = 0): Unit = withContext(Dispatchers.IO) {
        val settings = AssistantPreferences(applicationContext).getSnapshot()
        if (!settings.isEnabled) return@withContext

        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Images.Media.DATE_ADDED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
                add(MediaStore.Images.Media.IS_PENDING)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Images.Media._ID} DESC"
        val readyToDispatch = mutableListOf<PendingGalleryImage>()
        var hasPendingUnflushedFiles = false

        runCatching {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                var inspected = 0
                while (cursor.moveToNext() && inspected < 15) {
                    inspected++
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                    val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED))

                    val isAddedAfterStart = (baselineMediaId >= 0 && id > baselineMediaId) ||
                        (dateAdded >= serviceStartEpochSec - 2)
                    if (!isAddedAfterStart) break

                    if (dispatchedMediaIds.contains(id)) continue

                    val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)).orEmpty()
                    val bucket = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)).orEmpty()

                    val relPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val isPending = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.IS_PENDING))
                        if (isPending == 1) {
                            hasPendingUnflushedFiles = true
                            continue
                        }
                        cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)).orEmpty()
                    } else ""

                    val isWhatsApp = bucket.contains("WhatsApp", true) ||
                        relPath.contains("WhatsApp", true) ||
                        relPath.contains("com.whatsapp", true)

                    if (!settings.monitorAllGalleryImages && !isWhatsApp) continue

                    val isWhatsAppSent = isWhatsApp && (relPath.contains("/Sent", true) || bucket.equals("Sent", true))
                    if (isWhatsAppSent) {
                        dispatchedMediaIds.add(id)
                        continue
                    }

                    val contentUri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    )
                    readyToDispatch.add(
                        PendingGalleryImage(
                            id = id,
                            uri = contentUri,
                            sourceLabel = classifyImageSource(bucket, relPath, name)
                        )
                    )
                }
            }
        }

        // Dispatch in chronological order (oldest first: Photo 1, Photo 2, Photo 3...) concurrently!
        val ordered = readyToDispatch.sortedBy { it.id }
        for (item in ordered) {
            val bitmap = decodeBitmap(item.uri)
            if (bitmap == null) {
                hasPendingUnflushedFiles = true
                continue
            }
            if (dispatchedMediaIds.add(item.id)) {
                processingScope.launch {
                    ImageQuestionPipeline.processIncomingWhatsAppImage(
                        context = applicationContext,
                        bitmap = bitmap,
                        senderName = item.sourceLabel,
                        sourceKey = "mediastore_${item.id}"
                    )
                }
            }
        }

        if (hasPendingUnflushedFiles && retryAttempt < 6) {
            delay(320)
            scanAllNewlyAddedGalleryImages(retryAttempt + 1)
        }
    }

    private fun classifyImageSource(bucket: String, relPath: String, name: String): String {
        val combined = "$bucket $relPath $name"
        return when {
            combined.contains("WhatsApp", ignoreCase = true) -> "صورة واتساب"
            combined.contains("Camera", ignoreCase = true) || combined.contains("DCIM", ignoreCase = true) -> "كاميرا الهاتف"
            combined.contains("Screenshot", ignoreCase = true) -> "لقطة شاشة"
            else -> "معرض الصور (${bucket.ifBlank { "جديد" }})"
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(contentResolver, uri)
            }
        }.getOrNull()
    }

    override fun onDestroy() {
        mediaObserver?.let {
            runCatching { contentResolver.unregisterContentObserver(it) }
        }
        mediaObserver = null
        processingScope.cancel()
        super.onDestroy()
    }
}
