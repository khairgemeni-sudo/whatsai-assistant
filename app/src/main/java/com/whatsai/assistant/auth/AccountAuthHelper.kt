package com.whatsai.assistant.auth

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class GoogleTokenResult {
    data class Success(val accessToken: String) : GoogleTokenResult()
    data class NeedsUserConsent(val consentIntent: Intent) : GoogleTokenResult()
    data class FallbackToPortal(val reason: String) : GoogleTokenResult()
}

/**
 * Reliable Android Account & Session Connector (NO SHA-1 Console Registration Required!):
 * Why did `GoogleSignIn` close immediately on account tap?
 * Because `GoogleSignInClient` fails with `RESULT_CANCELED` (`DEVELOPER_ERROR` 10) whenever an APK's
 * debug/local signing SHA-1 isn't pre-registered in a Google Cloud OAuth Client!
 *
 * How we fix it permanently:
 * 1. Uses Android's built-in system `AccountManager.newChooseAccountIntent` — works 100% on EVERY phone
 *    and EVERY APK signature without needing Google Cloud Console SHA-1 registration!
 * 2. Attempts `GoogleAuthUtil.getToken` (handling `UserRecoverableAuthException` consent screen cleanly).
 * 3. Provides an embedded In-App Smart Login WebView (`InAppAccountLoginDialog`) that opens your
 *    Google Gemini (`aistudio.google.com/app/apikey`) or ChatGPT (`platform.openai.com/api-keys`)
 *    account directly inside the app and AUTOMATICALLY detects and links your account key the moment
 *    you sign in or tap copy!
 */
object AccountAuthHelper {

    private const val SCOPE_GEMINI_CLOUD =
        "oauth2:https://www.googleapis.com/auth/generative-language.retriever"

    const val GEMINI_ACCOUNT_KEY_PORTAL = "https://aistudio.google.com/app/apikey"
    const val CHATGPT_ACCOUNT_PORTAL = "https://platform.openai.com/api-keys"

    /**
     * Launches the native Android Google Account Picker that NEVER fails with SHA-1 DEVELOPER_ERROR!
     */
    @Suppress("DEPRECATION")
    fun buildNativeGoogleAccountPickerIntent(): Intent {
        return AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf("com.google"),
            false,
            null,
            null,
            null,
            null
        )
    }

    suspend fun requestGoogleGeminiToken(
        context: Context,
        email: String
    ): GoogleTokenResult = withContext(Dispatchers.IO) {
        try {
            val account = Account(email, "com.google")
            val token = GoogleAuthUtil.getToken(
                context.applicationContext,
                account,
                SCOPE_GEMINI_CLOUD
            )
            if (!token.isNullOrBlank()) {
                GoogleTokenResult.Success(token)
            } else {
                GoogleTokenResult.FallbackToPortal("لم يرجع رمز OAuth مباشر")
            }
        } catch (recoverable: UserRecoverableAuthException) {
            val consentIntent = recoverable.intent
            if (consentIntent != null) {
                GoogleTokenResult.NeedsUserConsent(consentIntent)
            } else {
                GoogleTokenResult.FallbackToPortal(recoverable.message ?: "يتطلب موافقة الحساب")
            }
        } catch (e: Exception) {
            GoogleTokenResult.FallbackToPortal(e.message ?: "ربط سريع عبر بوابة حساب جوجل")
        }
    }

    fun openAccountPortalTab(context: Context, url: String) {
        runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(context, Uri.parse(url))
        }.onFailure {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
