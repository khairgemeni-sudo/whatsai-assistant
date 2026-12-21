package com.whatsai.assistant.service

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.provider.MediaStore
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.whatsai.assistant.data.AssistantPreferences
import com.whatsai.assistant.pipeline.ImageQuestionPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Listens for incoming WhatsApp & WhatsApp Business notifications.
 * Whenever an image arrives (via BigPictureStyle, MessagingStyle data URI, or media notification),
 * it extracts the Bitmap immediately—even when the user is looking at another chat or notification—
 * and passes it to [ImageQuestionPipeline] ONLY if the assistant switch is ON.
 */
class WhatsAppNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    companion object {
        private val WHATSAPP_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b"
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notificationSbn = sbn ?: return
        if (notificationSbn.packageName !in WHATSAPP_PACKAGES) return
        if (notificationSbn.isOngoing) return

        val notification = notificationSbn.notification ?: return
        // Ignore summary group headers to avoid duplicate processing
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: "محادثة واتساب"

        serviceScope.launch {
            val prefs = AssistantPreferences(applicationContext).getSnapshot()
            if (!prefs.isEnabled) return@launch

            val bitmap = extractBitmapFromNotification(notification, extras) ?: return@launch
            ImageQuestionPipeline.processIncomingWhatsAppImage(
                context = applicationContext,
                bitmap = bitmap,
                senderName = sender
            )
        }
    }

    private fun extractBitmapFromNotification(notification: Notification, extras: Bundle): Bitmap? {
        // 1. Check MessagingStyle historic/latest message data URI (WhatsApp attaches image URIs here!)
        extractMessagingStyleImageUri(extras)?.let { uri ->
            decodeUri(uri)?.let { return it }
        }

        // 2. Check EXTRA_PICTURE / EXTRA_PICTURE_ICON (BigPictureStyle)
        @Suppress("DEPRECATION")
        (extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE))?.let { return it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val pictureIcon = extras.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON)
            pictureIcon?.loadDrawable(this)?.let { drawable ->
                if (drawable is BitmapDrawable && drawable.bitmap != null) {
                    return drawable.bitmap
                }
            }
        }

        return null
    }

    private fun extractMessagingStyleImageUri(extras: Bundle): Uri? {
        @Suppress("DEPRECATION")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        for (item in messages.reversed()) {
            val bundle = item as? Bundle ?: continue
            val mimeType = bundle.getString("type").orEmpty()
            @Suppress("DEPRECATION")
            val uri = bundle.getParcelable<Parcelable>("uri") as? Uri
            if (uri != null && mimeType.startsWith("image/")) {
                return uri
            }
        }
        return null
    }

    private fun decodeUri(uri: Uri): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(contentResolver, uri)
            }
        }.getOrNull()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
