package com.whatsai.assistant.notification

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_ANSWER = "com.whatsai.assistant.action.COPY_ANSWER"
        const val EXTRA_ANSWER_TEXT = "extra_answer_text"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_COPY_ANSWER) {
            val answer = intent.getStringExtra(EXTRA_ANSWER_TEXT).orEmpty()
            if (answer.isNotBlank()) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("WhatsAI Answer", answer))
                Toast.makeText(context, "تم نسخ الإجابة! يمكنك لصقها في واتساب مباشرة", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
