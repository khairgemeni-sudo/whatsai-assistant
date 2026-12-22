package com.whatsai.assistant.auth

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Built-in Smart Account Login WebView for Google Gemini & ChatGPT:
 * - Opens directly inside the app (retains cookies so you stay signed into your Google / ChatGPT account!).
 * - Watches BOTH page DOM / Copy actions AND Android Clipboard automatically:
 *   * The exact moment a Gemini key (`AIzaSy...`) or OpenAI key (`sk-...`) appears or is copied inside
 *     your logged-in Google/ChatGPT page, it AUTOMATICALLY captures it, closes the sheet, fetches all
 *     your subscription models, and activates the agent with zero manual hassle!
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppAccountLoginDialog(
    title: String,
    portalUrl: String,
    selectedEmailHint: String = "",
    isGemini: Boolean,
    onCredentialCaptured: (apiKey: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var loadProgress by remember { mutableIntStateOf(10) }
    var detectedKey by remember { mutableStateOf("") }

    // Listen to Android Clipboard while this login dialog is open: as soon as user clicks "Copy" on
    // Google AI Studio or OpenAI dashboard, we auto-link the account immediately!
    DisposableEffect(context) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
            extractApiKeyToken(text, isGemini)?.let { validKey ->
                detectedKey = validKey
                onCredentialCaptured(validKey)
            }
        }
        clipboard.addPrimaryClipChangedListener(listener)
        onDispose {
            runCatching { clipboard.removePrimaryClipChangedListener(listener) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar inside Login Sheet
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (selectedEmailHint.isNotBlank()) {
                                "الحساب المختار: $selectedEmailHint — انسخ المفتاح وسيُربط تلقائياً!"
                            } else {
                                "سجّل دخولك وانسخ المفتاح وسيتم ربط اشتراكك ونماذجك تلقائياً!"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            val candidate = extractApiKeyToken(clipText, isGemini) ?: clipText
                            if (candidate.length >= 16) {
                                onCredentialCaptured(candidate)
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ربط المنسوخ", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }

                if (detectedKey.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(10.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("تم التقاط مفتاح الحساب بنجاح! جاري جلب النماذج...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                // Embedded Persistent WebView
                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                // Standard Chrome Android User-Agent so Google & OpenAI sign-in allows seamless login
                                userAgentString = userAgentString.replace("; wv", "")
                            }

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onKeyFound(rawKey: String) {
                                        extractApiKeyToken(rawKey, isGemini)?.let { clean ->
                                            post {
                                                if (detectedKey.isBlank()) {
                                                    detectedKey = clean
                                                    onCredentialCaptured(clean)
                                                }
                                            }
                                        }
                                    }
                                },
                                "WhatsAIBridge"
                            )

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    // Inject light watcher that detects newly displayed Gemini AIza... or OpenAI sk-... keys on screen
                                    view?.evaluateJavascript(
                                        """
                                        (function() {
                                            if (window.__whatsAiHooked) return;
                                            window.__whatsAiHooked = true;
                                            document.addEventListener('copy', function() {
                                                var sel = window.getSelection ? window.getSelection().toString() : '';
                                                if (sel && sel.length > 20) {
                                                    WhatsAIBridge.onKeyFound(sel);
                                                }
                                            });
                                            setInterval(function() {
                                                var bodyText = document.body ? document.body.innerText : '';
                                                var geminiMatch = bodyText.match(/AIzaSy[A-Za-z0-9_-]{33}/);
                                                if (geminiMatch) {
                                                    WhatsAIBridge.onKeyFound(geminiMatch[0]);
                                                }
                                                var openAiMatch = bodyText.match(/sk-(proj-)?[A-Za-z0-9_-]{30,}/);
                                                if (openAiMatch) {
                                                    WhatsAIBridge.onKeyFound(openAiMatch[0]);
                                                }
                                            }, 1800);
                                        })();
                                        """.trimIndent(),
                                        null
                                    )
                                }
                            }

                            val targetUrl = if (isGemini && selectedEmailHint.isNotBlank()) {
                                "$portalUrl?authuser=$selectedEmailHint"
                            } else {
                                portalUrl
                            }
                            loadUrl(targetUrl)
                        }
                    }
                )
            }
        }
    }
}

private fun extractApiKeyToken(raw: String, isGemini: Boolean): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null

    val geminiRegex = Regex("""AIzaSy[A-Za-z0-9_-]{33}""")
    val openAiRegex = Regex("""sk-[A-Za-z0-9_-]{25,}""")

    return if (isGemini) {
        geminiRegex.find(trimmed)?.value
    } else {
        openAiRegex.find(trimmed)?.value
    }
}
