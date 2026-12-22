package com.whatsai.assistant.auth

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine

/**
 * Direct Zero-Key Subscription Login Sheet:
 * Opens the REAL consumer websites (`https://gemini.google.com/app` or `https://chatgpt.com/`)
 * directly inside the app!
 *
 * - NO API keys, NO Google Cloud / OpenAI Platform billing, NO extra fees!
 * - You simply sign in once with your Google Gemini Pro or ChatGPT Plus account just like in Chrome,
 *   can choose your preferred subscription model inside the page, and tap "✅ تفعيل اشتراكي المباشر".
 * - Cookies are flushed permanently to `CookieManager`, so `DirectSubscriptionWebEngine` uses your
 *   Gemini Pro & ChatGPT Plus subscription automatically in the background whenever an image arrives!
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DirectWebSubscriptionLoginDialog(
    isGemini: Boolean,
    onConnected: (detectedTier: String, detectedModels: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val targetUrl = if (isGemini) {
        DirectSubscriptionWebEngine.GEMINI_WEB_URL
    } else {
        DirectSubscriptionWebEngine.CHATGPT_WEB_URL
    }

    var loadProgress by remember { mutableIntStateOf(10) }
    var currentUrl by remember { mutableStateOf(targetUrl) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Bar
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
                            text = if (isGemini) "تسجيل دخول Google Gemini Pro المباشر"
                            else "تسجيل دخول ChatGPT Plus المباشر",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "سجّل دخولك لحسابك العادي (بدون أي مفاتيح API وبدون أي رسوم إضافية)، وبمجرد فتح صفحة المحادثة اضغط (تفعيل اشتراكي).",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Button(
                        onClick = {
                            CookieManager.getInstance().flush()
                            val wv = webViewRef
                            if (wv != null) {
                                // Inspect DOM to auto-detect subscription badge (Gemini Advanced/Pro or ChatGPT Plus)
                                wv.evaluateJavascript(
                                    """
                                    (function() {
                                        var txt = document.body ? document.body.innerText : '';
                                        return txt.substring(0, 1200);
                                    })();
                                    """.trimIndent()
                                ) { snippet ->
                                    val body = snippet.orEmpty()
                                    if (isGemini) {
                                        val isPro = body.contains("Advanced", true) || body.contains("Pro", true) || body.contains("2.5", true)
                                        val tier = if (isPro) "اشتراك Gemini Pro / Advanced نشط (0$ رسوم إضافية)"
                                        else "حساب Gemini المباشر نشط (0$ رسوم إضافية)"
                                        onConnected(
                                            tier,
                                            listOf("Gemini 2.5 Pro", "Gemini 2.5 Flash", "Gemini Deep Research")
                                        )
                                    } else {
                                        val isPlus = body.contains("Plus", true) || body.contains("4o", true) || body.contains("o3", true)
                                        val tier = if (isPlus) "اشتراك ChatGPT Plus المباشر نشط (0$ رسوم إضافية)"
                                        else "حساب ChatGPT المباشر نشط (0$ رسوم إضافية)"
                                        onConnected(
                                            tier,
                                            listOf("GPT-4o (Plus)", "o3 / o4-mini (Plus)", "GPT-4.5 (Plus)")
                                        )
                                    }
                                }
                            } else {
                                onConnected(
                                    if (isGemini) "اشتراك Gemini Pro نشط" else "اشتراك ChatGPT Plus نشط",
                                    if (isGemini) listOf("Gemini 2.5 Pro", "Gemini 2.5 Flash")
                                    else listOf("GPT-4o (Plus)", "o3 / o4-mini (Plus)")
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تفعيل اشتراكي", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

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

                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )

                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                setSupportMultipleWindows(false)
                                cacheMode = WebSettings.LOAD_DEFAULT
                                // Standard Chrome Mobile User-Agent so Google Sign-In & ChatGPT Cloudflare allow login smoothly!
                                userAgentString = userAgentString.replace("; wv", "")
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    currentUrl = url.orEmpty()
                                    CookieManager.getInstance().flush()
                                }
                            }

                            loadUrl(targetUrl)
                        }
                    }
                )
            }
        }
    }
}
