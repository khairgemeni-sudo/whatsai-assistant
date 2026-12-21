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
 * Foreground Monitor Service controlled 100% by the user:
 * - Runs ONLY when the user turns ON the assistant.
 * - Watches `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` for brand-new images saved into
 *   `WhatsApp Images`. Why is this critical? Because when the user is ALREADY inside an open
 *   WhatsApp chat, WhatsApp often suppresses system notifications! MediaStore catches the image
 *   the exact second it arrives while you are chatting inside WhatsApp.
 * - Displays a quiet status notification with a 1-tap "إيقاف المساعد (Stop)" button.
 */
class AssistantMonitorService : LifecycleService() {

    private var mediaObserver: ContentObserver? = null
    private var debounceJob: Job? = null
    private var serviceStartEpochSec: Long = 0L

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
        registerWhatsAppMediaObserver()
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
                AnswerHistoryRepository.setStatus("المساعد نشط الآن ويراقب صور واتساب الجديدة")
            }
        }
        return START_STICKY
    }

    private fun registerWhatsAppMediaObserver() {
        if (mediaObserver != null) return

        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                debounceJob?.cancel()
                debounceJob = lifecycleScope.launch {
                    // Brief delay so WhatsApp finishes flushing the JPEG file to disk
                    delay(450)
                    inspectLatestWhatsAppImage()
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

    private suspend fun inspectLatestWhatsAppImage() = withContext(Dispatchers.IO) {
        val prefs = AssistantPreferences(applicationContext).getSnapshot()
        if (!prefs.isEnabled) return@withContext

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED
        )

        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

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
                val relPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)).orEmpty()
                } else ""
                val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED))

                // Only inspect images added AFTER the user turned the assistant ON
                if (dateAdded < serviceStartEpochSec - 3) return@use

                val isFromWhatsApp = bucket.contains("WhatsApp", ignoreCase = true) ||
                    relPath.contains("WhatsApp", ignoreCase = true) ||
                    name.startsWith("IMG-", ignoreCase = true) && relPath.contains("com.whatsapp", ignoreCase = true)

                // Exclude Sent folder so we only answer RECEIVED WhatsApp images
                val isSentByMe = relPath.contains("/Sent", ignoreCase = true) ||
                    bucket.equals("Sent", ignoreCase = true)

                if (isFromWhatsApp && !isSentByMe) {
                    val contentUri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    )
                    decodeBitmap(contentUri)?.let { bitmap ->
                        ImageQuestionPipeline.processIncomingWhatsAppImage(
                            context = applicationContext,
                            bitmap = bitmap,
                            senderName = "واتساب (صورة واردة)",
                            sourceKey = "mediastore_$id"
                        )
                    }
                }
            }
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
