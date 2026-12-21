package com.whatsai.assistant

import android.app.Application
import com.whatsai.assistant.notification.AnswerNotificationHelper

class WhatsAIApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AnswerNotificationHelper.createNotificationChannels(this)
    }
}
