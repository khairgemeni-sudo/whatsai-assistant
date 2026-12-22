package com.whatsai.assistant.auth

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles Direct Account Linking for Google Gemini and ChatGPT / OpenAI:
 * 1. Direct Google Account OAuth Sign-In on Android requesting Gemini Generative Language scope
 *    (`https://www.googleapis.com/auth/generative-language.retriever` / `cloud-platform`),
 *    plus 1-tap Chrome Custom Tab portal to Google AI Studio (`aistudio.google.com/apikey`) for instant account key sync.
 * 2. Direct ChatGPT / OpenAI Account Sign-In portal (`platform.openai.com/api-keys`) inside Chrome Custom Tabs
 *    with automatic subscription/tier & available models detection as soon as connected.
 */
object AccountAuthHelper {

    private const val SCOPE_GEMINI_CLOUD = "oauth2:https://www.googleapis.com/auth/cloud-platform https://www.googleapis.com/auth/generative-language.retriever"

    const val GEMINI_ACCOUNT_KEY_PORTAL = "https://aistudio.google.com/app/apikey"
    const val CHATGPT_ACCOUNT_PORTAL = "https://platform.openai.com/api-keys"

    fun buildGoogleSignInClient(context: Context): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(
                Scope("https://www.googleapis.com/auth/cloud-platform"),
                Scope("https://www.googleapis.com/auth/generative-language.retriever")
            )
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    suspend fun fetchGoogleOAuthAccessToken(context: Context, account: Account): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                GoogleAuthUtil.getToken(context.applicationContext, account, SCOPE_GEMINI_CLOUD)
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
