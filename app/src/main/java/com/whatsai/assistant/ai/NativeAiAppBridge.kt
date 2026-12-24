package com.whatsai.assistant.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast

/**
 * Optional 1-Tap Bridge to Installed Official Gemini & ChatGPT Android Apps:
 * - Google Gemini official app: `com.google.android.apps.bard` / `com.google.android.googlequicksearchbox`
 * - OpenAI ChatGPT official app: `com.openai.chatgpt`
 *
 * Note on Android OS Security Sandbox:
 * Android isolates each app's cookies/databases by UID and does not allow third-party apps to run
 * silent background queries inside the installed Gemini/ChatGPT apps without bringing their UI to the
 * foreground (leaving WhatsApp). Therefore:
 * - Our built-in 1-time session (`DirectSubscriptionWebEngine`) answers silently RIGHT OVER WHATSAPP in ~2-3s.
 * - This bridge provides an extra 1-tap option to send any text/question directly to the installed
 *   official Gemini or ChatGPT Android app using the subscription already signed in there!
 */
object NativeAiAppBridge {

    const val GEMINI_APP_PKG = "com.google.android.apps.bard"
    const val CHATGPT_APP_PKG = "com.openai.chatgpt"

    fun isAppInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun shareTextToOfficialApp(
        context: Context,
        preferGemini: Boolean,
        text: String
    ): Boolean {
        val targetPkg = if (preferGemini) GEMINI_APP_PKG else CHATGPT_APP_PKG
        val appName = if (preferGemini) "تطبيق Gemini الرسمي" else "تطبيق ChatGPT الرسمي"

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage(targetPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            if (sendIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(sendIntent)
                true
            } else {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launchIntent != null) {
                    context.startActivity(launchIntent)
                    Toast.makeText(context, "تم فتح $appName", Toast.LENGTH_SHORT).show()
                    true
                } else {
                    Toast.makeText(context, "$appName غير مثبت على جهازك حالياً", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        } catch (_: Exception) {
            Toast.makeText(context, "تعذر فتح $appName", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
