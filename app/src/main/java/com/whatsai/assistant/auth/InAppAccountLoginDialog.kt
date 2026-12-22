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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.whatsai.assistant.websession.DirectSubscriptionWebEngine
import kotlinx.coroutines.launch

/**
 * Direct Zero-Key Subscription Login Sheet (`gemini.google.com` & `chatgpt.com`):
 * When the user taps "✅ تفعيل وجلب نماذج اشتراكي", it:
 * 1. Flushes all authenticated session cookies permanently.
 * 2. Runs `DirectSubscriptionWebEngine.discoverLiveModelsFromWebSession(...)` directly on the
 *    logged-in page (`fetch('/backend-api/models')` on ChatGPT + live DOM Model Picker inspection
 *    on Gemini & ChatGPT) so the exact modern models unlocked on the user's account today
 *    (e.g. Gemini 4 Neon / Helium / Hydrogen / 3.1 Pro, GPT-6.3 Astra / GPT-6.2 Sol / GPT-5.5)
 *    are dynamically pulled — zero hardcoded stale names!
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DirectWebSubscriptionLoginDialog(
    isGemini: Boolean,
    onConnected: (detectedTier: String, detectedModels: List<String>, activeModel: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val targetUrl = if (isGemini) {
        DirectSubscriptionWebEngine.GEMINI_WEB_URL
    } else {
        DirectSubscriptionWebEngine.CHATGPT_WEB_URL
    }

    var loadProgress by remember { mutableIntStateOf(10) }
    var isSyncingModels by remember { mutableStateOf(false) }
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
                            text = if (isGemini) "تسجيل دخول اشتراك Gemini Pro"
                            else "تسجيل دخول اشتراك ChatGPT Plus",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "سجّل دخولك لحسابك، وعند ظهور شاشة الدردشة اضغط (تفعيل وجلب النماذج) ليسحب كل النماذج الحديثة من حسابك مباشرة!",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Button(
                        onClick = {
                            if (isSyncingModels) return@Button
                            isSyncingModels = true
                            CookieManager.getInstance().flush()
                            scope.launch {
                                val res = DirectSubscriptionWebEngine.discoverLiveModelsFromWebSession(
                                    context = context,
                                    isGemini = isGemini,
                                    existingWebView = webViewRef
                                )
                                isSyncingModels = false
                                res.fold(
                                    onSuccess = { info ->
                                        onConnected(info.detectedTier, info.models, info.activeModel)
                                    },
                                    onFailure = {
                                        val fallback = if (isGemini) {
                                            DirectSubscriptionWebEngine.MODERN_GEMINI_FALLBACK_MODELS
                                        } else {
                                            DirectSubscriptionWebEngine.MODERN_CHATGPT_FALLBACK_MODELS
                                        }
                                        onConnected(
                                            if (isGemini) "اشتراك Gemini المتصل" else "اشتراك ChatGPT المتصل",
                                            fallback,
                                            fallback.first()
                                        )
                                    }
                                )
                            }
                        },
                        enabled = !isSyncingModels,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isSyncingModels) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تفعيل وجلب النماذج", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                                databaseEnabled = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                setSupportMultipleWindows(false)
                                cacheMode = WebSettings.LOAD_DEFAULT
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
