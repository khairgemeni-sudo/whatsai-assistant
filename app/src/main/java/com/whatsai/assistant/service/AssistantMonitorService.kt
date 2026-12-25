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
import com.whatsai.assistant.data.AnswerHistoryRepository
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.notification.AnswerNotificationHelper
import com.whatsai.assistant.overlay.FloatingBubbleService
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Universal Gallery / Camera / WhatsApp Foreground Monitor:
 * - Runs ONLY while the user turns ON the assistant.
 * - Watches `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` for ANY image newly added to the device
 *   AFTER the assistant was turned ON (`dateAdded >= serviceStartEpochSec` or `id > baselineMaxImageId`):
 *   * Camera photos (`DCIM/Camera`)
 *   * WhatsApp received or copied/saved images (`WhatsApp Images`)
 *   * Screenshots (`Screenshots`) or downloaded exam/question images (`Download`, `Pictures`)
 * - Automatically detects the source label (الكاميرا / واتساب / لقطة شاشة / المعرض), checks if it contains
 *   a question via the selected AI Agent(s), and delivers Question + Correct Answer immediately!
 */
class AssistantMonitorService : LifecycleService() {

    private var mediaObserver: ContentObserver? = null
    private var debounceJob: Job? = null
    private var serviceStartEpochSec: Long = 0L
    private var lastProcessedMediaId: Long = -1L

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
            lastProcessedMediaId = queryCurrentMaxMediaId()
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
                AnswerHistoryRepository.setStatus("⚡ نشط بالخلفية: يراقب الصور ويجيب فوراً بدون مغادرة واتساب")
                lifecycleScope.launch {
                    val snap = AssistantPreferences(applicationContext).getSnapshot()
                    val active = snap.activeImageAgents().firstOrNull()
                    if (active != null && active.authMode == com.whatsai.assistant.data.AuthMode.WEB_SUBSCRIPTION) {
                        val isGem = active.id == "builtin_gemini" || active.protocol == com.whatsai.assistant.data.AgentProtocol.GEMINI
                        com.whatsai.assistant.websession.DirectSubscriptionWebEngine.prewarmSessionInBackground(
                            applicationContext,
                            isGem
                        )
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
                debounceJob?.cancel()
                debounceJob = lifecycleScope.launch {
                    delay(200)
                    inspectNewlyAddedGalleryImage(retryAttempt = 0)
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

    private suspend fun inspectNewlyAddedGalleryImage(retryAttempt: Int = 0): Unit = withContext(Dispatchers.IO) {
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
        var needsPendingRetry = false

        runCatching {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use

                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)).orEmpty()
                val bucket = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)).orEmpty()
                val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED))

                val relPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val isPending = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.IS_PENDING))
                    if (isPending == 1) {
                        needsPendingRetry = true
                        return@use
                    }
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)).orEmpty()
                } else ""

                // Strictly only process images added AFTER the assistant was turned ON!
                val isAddedAfterStart = (lastProcessedMediaId >= 0 && id > lastProcessedMediaId) ||
                    (dateAdded >= serviceStartEpochSec - 2)
                if (!isAddedAfterStart) return@use

                val isWhatsApp = bucket.contains("WhatsApp", true) ||
                    relPath.contains("WhatsApp", true) ||
                    relPath.contains("com.whatsapp", true)

                if (!settings.monitorAllGalleryImages && !isWhatsApp) {
                    return@use
                }

                // Skip WhatsApp outgoing /Sent folder unless user explicitly copied it to gallery
                val isWhatsAppSent = isWhatsApp && (relPath.contains("/Sent", true) || bucket.equals("Sent", true))
                if (isWhatsAppSent) return@use

                val sourceLabel = classifyImageSource(bucket, relPath, name)
                val contentUri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id.toString()
                )

                val decoded = decodeBitmap(contentUri)
                if (decoded == null) {
                    needsPendingRetry = true
                    return@use
                }

                lastProcessedMediaId = maxOf(lastProcessedMediaId, id)
                ImageQuestionPipeline.processIncomingWhatsAppImage(
                    context = applicationContext,
                    bitmap = decoded,
                    senderName = sourceLabel,
                    sourceKey = "mediastore_$id"
                )
            }
        }

        if (needsPendingRetry && retryAttempt < 5) {
            delay(300)
            inspectNewlyAddedGalleryImage(retryAttempt + 1)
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
        super.onDestroy()
    }
}
