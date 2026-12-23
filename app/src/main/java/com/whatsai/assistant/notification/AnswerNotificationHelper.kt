package com.whatsai.assistant.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.whatsai.assistant.MainActivity
import com.whatsai.assistant.R
import com.whatsai.assistant.service.AssistantMonitorService

object AnswerNotificationHelper {

    const val CHANNEL_ANSWERS_ID = "whatsai_instant_answers"
    const val CHANNEL_MONITOR_ID = "whatsai_monitor_status"
    const val CHANNEL_QUOTA_ALERTS_ID = "whatsai_quota_alerts"

    const val MONITOR_NOTIFICATION_ID = 1001
    private var dynamicAnswerId = 2000
    private var dynamicAlertId = 4000

    fun createNotificationChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val answersChannel = NotificationChannel(
            CHANNEL_ANSWERS_ID,
            "إجابات الذكاء الاصطناعي الفورية",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "تظهر كإشعار منسدل فوري أعلى الشاشة مع السؤال والإجابة الصحيحة وزر النسخ"
            enableVibration(true)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_QUOTA_ALERTS_ID,
            "تنبيهات الحد اليومي لإرسال الصور",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "تخبرك مسبقاً عند اقتراب أو انتهاء الحد اليومي لرفع الصور أو التحول لإرسال النصوص"
            enableVibration(true)
        }

        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR_ID,
            "حالة تشغيل المساعد",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "إشعار هادئ يوضح أن المساعد يعمل مع زر إيقاف فوري"
            setShowBadge(false)
        }

        manager.createNotificationChannel(answersChannel)
        manager.createNotificationChannel(alertsChannel)
        manager.createNotificationChannel(monitorChannel)
    }

    fun buildMonitorForegroundNotification(context: Context): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, AssistantMonitorService::class.java).apply {
                action = AssistantMonitorService.ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle("✨ WhatsAI Pro نشط الآن")
            .setContentText("يراقب صور الأسئلة الجديدة (الكاميرا • واتساب • المعرض)")
            .setColor(0xFF10B981.toInt())
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(0, "⏹ إيقاف المساعد", stopIntent)
            .build()
    }

    fun showHeadsUpAnswer(
        context: Context,
        sender: String,
        answer: String
    ) {
        if (!canPostNotifications(context)) return

        val notificationId = ++dynamicAnswerId

        val copyIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_COPY_ANSWER
                putExtra(NotificationActionReceiver.EXTRA_ANSWER_TEXT, answer)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopAssistantIntent = PendingIntent.getService(
            context,
            999,
            Intent(context, AssistantMonitorService::class.java).apply {
                action = AssistantMonitorService.ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAppIntent = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ANSWERS_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setColor(0xFF10B981.toInt())
            .setContentTitle("✨ الإجابة جاهزة • $sender")
            .setContentText(answer)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle("✨ الإجابة جاهزة • $sender")
                    .bigText(answer)
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "📋 نسخ الإجابة", copyIntent)
            .addAction(0, "⏹ إيقاف المساعد", stopAssistantIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    /**
     * Proactively notifies the user when approaching or hitting the daily image upload limit
     * or when a model stops accepting images and switches to extracted text!
     */
    fun showQuotaAlertNotification(
        context: Context,
        title: String,
        message: String
    ) {
        if (!canPostNotifications(context)) return

        val openAppIntent = PendingIntent.getActivity(
            context,
            3,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_QUOTA_ALERTS_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setColor(0xFFF59E0B.toInt())
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        NotificationManagerCompat.from(context).notify(++dynamicAlertId, notification)
    }

    private fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }
}
