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
 * Multi-Image WhatsApp Notification Listener (v2.8):
 * - Extracts ALL image URIs bundled in a WhatsApp MessagingStyle notification (not just the last one!)
 *   and dispatches every image concurrently to [ImageQuestionPipeline].
 */
class WhatsAppNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: "محادثة واتساب"

        serviceScope.launch {
            val prefs = AssistantPreferences(applicationContext).getSnapshot()
            if (!prefs.isEnabled) return@launch

            val extractedItems = extractAllBitmapsFromNotification(extras)
            for ((idx, pair) in extractedItems.withIndex()) {
                val (key, bitmap) = pair
                serviceScope.launch {
                    val label = if (extractedItems.size > 1) "$sender • صورة ${idx + 1}" else sender
                    ImageQuestionPipeline.processIncomingWhatsAppImage(
                        context = applicationContext,
                        bitmap = bitmap,
                        senderName = label,
                        sourceKey = key
                    )
                }
            }
        }
    }

    private fun extractAllBitmapsFromNotification(extras: Bundle): List<Pair<String?, Bitmap>> {
        val results = mutableListOf<Pair<String?, Bitmap>>()
        val seenUris = mutableSetOf<String>()

        // 1. Collect ALL image URIs in MessagingStyle messages (when multiple photos arrive together!)
        @Suppress("DEPRECATION")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (messages != null) {
            for (item in messages) {
                val bundle = item as? Bundle ?: continue
                val mimeType = bundle.getString("type").orEmpty()
                @Suppress("DEPRECATION")
                val uri = bundle.getParcelable<Parcelable>("uri") as? Uri
                if (uri != null && mimeType.startsWith("image/") && seenUris.add(uri.toString())) {
                    decodeUri(uri)?.let { bmp ->
                        results.add("wa_uri_${uri}" to bmp)
                    }
                }
            }
        }

        if (results.isNotEmpty()) return results

        // 2. Fallback: BigPictureStyle EXTRA_PICTURE / EXTRA_PICTURE_ICON
        @Suppress("DEPRECATION")
        (extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE))?.let {
            results.add(null to it)
            return results
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val pictureIcon = extras.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON)
            pictureIcon?.loadDrawable(this)?.let { drawable ->
                if (drawable is BitmapDrawable && drawable.bitmap != null) {
                    results.add(null to drawable.bitmap)
                }
            }
        }

        return results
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
