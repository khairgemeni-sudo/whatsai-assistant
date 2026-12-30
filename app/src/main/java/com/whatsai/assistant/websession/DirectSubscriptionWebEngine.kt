package com.whatsai.assistant.websession

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference

data class LiveWebAccountDiscovery(
    val models: List<String>,
    val activeModel: String,
    val detectedTier: String
)

class ImageUploadLimitReachedException(message: String) : IllegalStateException(message)

/**
 * Direct Consumer Subscription Web Engine v2.4 (`gemini.google.com` & `chatgpt.com`):
 *
 * KEY FIXES FOR GOOGLE GEMINI PRO (v2.4):
 * 1. **Direct Quill Model Injection (`rich-textarea.__quill`) + Clipboard Paste:**
 *    Angular on `gemini.google.com` reads from `richTextarea.__quill`, NOT plain `p.textContent`!
 *    If `p.textContent` is mutated directly, Quill's internal state stays empty and the Send button stays disabled!
 *    We now update `richTextarea.__quill.setText(promptText)` + dispatch a Quill `ClipboardEvent('paste')` so Angular
 *    immediately enables the Send button!
 * 2. **Click Host `<gem-icon-button class="send-button">` AND Inner `<button>` + Wait for Upload Spinner:**
 *    Gemini's click listener is bound on the `<gem-icon-button class="send-button">` custom element host (or `.send-button-container`),
 *    and when an image is pasted, Gemini shows an upload progress spinner for 1.5–4 seconds before enabling Send.
 *    We now wait up to 8 seconds for any upload spinner to finish, then click BOTH the host `<gem-icon-button.send-button>`
 *    and inner `<button>` + dispatch a real Android `MotionEvent`!
 * 3. **Direct `content-push.googleapis.com/upload` + `StreamGenerate` RPC Fast-Path (Even With Images!):**
 *    Uploads the image directly via Gemini's internal `https://content-push.googleapis.com/upload` endpoint (or runs text-only)
 *    and calls `StreamGenerate` directly when `WIZ_global_data.SNlM0e` is available, falling back seamlessly to Quill UI driver!
 * 4. **Supports `startNewConversation` (Same Chat vs New Chat)** and **Detects Daily Image Upload Limits**
 *    (throwing `ImageUploadLimitReachedException` so the pipeline automatically retries as Text-OCR and alerts the user!).
 */
object DirectSubscriptionWebEngine {

    const val GEMINI_WEB_URL = "https://gemini.google.com/app"
    const val CHATGPT_WEB_URL = "https://chatgpt.com/"

    val MODERN_GEMINI_FALLBACK_MODELS = listOf(
        "Gemini 4 Neon (Deeper Analysis)",
        "Gemini Helium (High-Speed)",
        "Gemini 4 Hydrogen",
        "Gemini 3.1 Pro",
        "Gemini Deep Research"
    )

    val MODERN_CHATGPT_FALLBACK_MODELS = listOf(
        "GPT-6.3 Astra",
        "GPT-6.2 Sol",
        "GPT-5.5 Thinking",
        "GPT-5.5 Instant",
        "GPT-5.4 Pro"
    )

    private val _liveProgress = MutableStateFlow("")
    val liveProgress: StateFlow<String> = _liveProgress.asStateFlow()

    private val geminiMutex = Mutex()
    private val chatGptMutex = Mutex()

    @SuppressLint("StaticFieldLeak")
    private var geminiWebView: WebView? = null

    @SuppressLint("StaticFieldLeak")
    private var chatGptWebView: WebView? = null

    private var activityHostRef: WeakReference<FrameLayout>? = null

    @SuppressLint("StaticFieldLeak")
    private var backgroundOverlayHost: FrameLayout? = null

    private var pendingImageFileUri: Uri? = null
    private var geminiPendingDeferred: CompletableDeferred<String>? = null
    private var chatGptPendingDeferred: CompletableDeferred<String>? = null

    fun attachActivityHost(hostLayout: FrameLayout) {
        activityHostRef = WeakReference(hostLayout)
        Handler(Looper.getMainLooper()).post {
            val activeWv = geminiWebView ?: chatGptWebView
            if (activeWv != null) {
                reattachWebViewToBestHost(hostLayout.context, activeWv)
            }
        }
    }

    fun getLiveSessionWebView(context: Context, isGemini: Boolean): WebView {
        return getOrCreateWebView(context.applicationContext, isGemini)
    }

    fun restoreWebViewToBackgroundHost(context: Context, isGemini: Boolean) {
        Handler(Looper.getMainLooper()).post {
            val wv = if (isGemini) geminiWebView else chatGptWebView
            if (wv != null) {
                reattachWebViewToBestHost(context.applicationContext, wv)
            }
        }
    }

    fun prewarmSessionInBackground(context: Context, isGemini: Boolean) {
        val appCtx = context.applicationContext
        if (!hasActiveCookies(isGemini)) return
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val wv = getOrCreateWebView(appCtx, isGemini)
                reattachWebViewToBestHost(appCtx, wv)
                wv.onResume()
                wv.resumeTimers()
                val expectedHost = if (isGemini) "gemini.google.com" else "chatgpt.com"
                val targetUrl = if (isGemini) GEMINI_WEB_URL else CHATGPT_WEB_URL
                if (!wv.url.orEmpty().contains(expectedHost)) {
                    wv.loadUrl(targetUrl)
                }
            }
        }
    }

    fun hasActiveCookies(isGemini: Boolean): Boolean {
        val cm = CookieManager.getInstance()
        return if (isGemini) {
            val gCookies = cm.getCookie("https://gemini.google.com").orEmpty() +
                cm.getCookie("https://.google.com").orEmpty()
            gCookies.contains("SID=") || gCookies.contains("__Secure-1PSID=")
        } else {
            val oCookies = cm.getCookie("https://chatgpt.com").orEmpty()
            oCookies.contains("session-token") || oCookies.contains("oai-did")
        }
    }

    suspend fun discoverLiveModelsFromWebSession(
        context: Context,
        isGemini: Boolean,
        existingWebView: WebView? = null
    ): Result<LiveWebAccountDiscovery> {
        val mutex = if (isGemini) geminiMutex else chatGptMutex
        return mutex.withLock {
            runCatching {
                val deferred = CompletableDeferred<String>()
                if (isGemini) geminiPendingDeferred = deferred else chatGptPendingDeferred = deferred

                withContext(Dispatchers.Main) {
                    val wv = existingWebView ?: ensureLoadedWebView(context.applicationContext, isGemini, forceNewChat = false)
                    wv.onResume()
                    wv.resumeTimers()

                    if (existingWebView != null) {
                        runCatching {
                            existingWebView.addJavascriptInterface(
                                WebDriverBridge(isGemini, existingWebView),
                                "WhatsAIWebDriver"
                            )
                        }
                    }

                    injectLiveModelDiscoveryScript(wv, isGemini)
                }

                val rawJson = try {
                    withTimeout(18_000L) { deferred.await() }
                } finally {
                    if (isGemini) geminiPendingDeferred = null else chatGptPendingDeferred = null
                }

                val obj = JSONObject(rawJson)
                val arr = obj.optJSONArray("models") ?: JSONArray()
                val discovered = buildList {
                    for (i in 0 until arr.length()) {
                        val m = arr.optString(i).trim()
                        if (m.length in 2..65) add(m)
                    }
                }.distinct()

                val fallback = if (isGemini) MODERN_GEMINI_FALLBACK_MODELS else MODERN_CHATGPT_FALLBACK_MODELS
                val finalModels = discovered.ifEmpty { fallback }
                val active = obj.optString("activeModel").takeIf { it.isNotBlank() && it in finalModels }
                    ?: finalModels.first()
                val tier = obj.optString("tier").ifBlank {
                    if (isGemini) "اشتراك Google Gemini المتصل (${finalModels.size} نماذج حية)"
                    else "اشتراك ChatGPT المتصل (${finalModels.size} نماذج حية)"
                }

                LiveWebAccountDiscovery(
                    models = finalModels,
                    activeModel = active,
                    detectedTier = tier
                )
            }
        }
    }

    suspend fun askDirectWebSubscription(
        context: Context,
        isGemini: Boolean,
        promptText: String,
        selectedModel: String = "",
        bitmap: Bitmap? = null,
        startNewConversation: Boolean = false
    ): Result<String> {
        val mutex = if (isGemini) geminiMutex else chatGptMutex
        return mutex.withLock {
            runCatching {
                val appCtx = context.applicationContext
                val providerLabel = if (isGemini) "Gemini Pro" else "ChatGPT Plus"
                _liveProgress.value = "1/4 تجهيز جلسة $providerLabel..."

                val tempUriAndB64 = bitmap?.let { prepareTempImage(appCtx, it) }
                pendingImageFileUri = tempUriAndB64?.first

                val deferred = CompletableDeferred<String>()
                if (isGemini) geminiPendingDeferred = deferred else chatGptPendingDeferred = deferred

                withContext(Dispatchers.Main) {
                    val webView = ensureLoadedWebView(appCtx, isGemini, forceNewChat = startNewConversation)
                    reattachWebViewToBestHost(appCtx, webView)
                    webView.onResume()
                    webView.resumeTimers()

                    installNetworkStreamInterceptor(webView, isGemini)

                    _liveProgress.value = "2/4 إرسال الطلب إلى $providerLabel..."
                    injectTrustedSubmissionDriver(
                        webView = webView,
                        isGemini = isGemini,
                        requestedModel = selectedModel,
                        promptText = promptText,
                        imageBase64 = tempUriAndB64?.second,
                        startNewChat = startNewConversation
                    )
                }

                try {
                    withTimeout(45_000L) {
                        deferred.await()
                    }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    throw IllegalStateException(
                        "انتهت مهلة الرد من $providerLabel — افتح تبويب (الدردشة) واضغط (👁 معاينة الجلسة) للتأكد من الجلسة."
                    )
                } finally {
                    _liveProgress.value = ""
                    pendingImageFileUri = null
                    if (isGemini) geminiPendingDeferred = null else chatGptPendingDeferred = null
                }
            }
        }
    }

    private suspend fun ensureLoadedWebView(
        appCtx: Context,
        isGemini: Boolean,
        forceNewChat: Boolean
    ): WebView {
        val wv = getOrCreateWebView(appCtx, isGemini)
        reattachWebViewToBestHost(appCtx, wv)
        wv.onResume()
        wv.resumeTimers()

        val expectedHost = if (isGemini) "gemini.google.com" else "chatgpt.com"
        val targetUrl = if (isGemini) GEMINI_WEB_URL else CHATGPT_WEB_URL
        val currentUrl = wv.url.orEmpty()

        val needsNavigation = !currentUrl.contains(expectedHost) ||
            (forceNewChat && (currentUrl.contains("/app/") || currentUrl.contains("/c/")))

        if (needsNavigation) {
            val pageLoaded = CompletableDeferred<Unit>()
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url?.contains(expectedHost) == true && !pageLoaded.isCompleted) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (!pageLoaded.isCompleted) pageLoaded.complete(Unit)
                        }, 2100L)
                    }
                }
            }
            wv.loadUrl(targetUrl)
            runCatching { withTimeout(16_000L) { pageLoaded.await() } }
        }
        return wv
    }

    private fun reattachWebViewToBestHost(context: Context, webView: WebView) {
        val activityHost = activityHostRef?.get()
        // CRITICAL: When the user is inside WhatsApp, MainActivity is in STOPPED state (`windowVisibility != View.VISIBLE`),
        // which causes Android Chromium to freeze JS timers & network callbacks!
        // Always prefer the active `backgroundOverlayHost` when Draw-Over-Apps is granted OR MainActivity is not currently visible!
        val isActivityVisible = activityHost != null &&
            activityHost.isAttachedToWindow &&
            activityHost.windowVisibility == View.VISIBLE

        val targetParent: FrameLayout? = when {
            Settings.canDrawOverlays(context) -> getOrCreateBackgroundOverlayHost(context.applicationContext) ?: activityHost
            isActivityVisible -> activityHost
            else -> activityHost
        }

        if (targetParent != null) {
            if (webView.parent !== targetParent || targetParent.childCount != 1) {
                (webView.parent as? ViewGroup)?.removeView(webView)
                targetParent.removeAllViews()
                targetParent.addView(
                    webView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
            webView.bringToFront()
        }
        webView.visibility = View.VISIBLE
        if (webView.width < 300 || webView.height < 300) {
            val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            webView.measure(wSpec, hSpec)
            webView.layout(0, 0, 1080, 1920)
        }
    }

    private fun getOrCreateBackgroundOverlayHost(appCtx: Context): FrameLayout? {
        backgroundOverlayHost?.let { if (it.isAttachedToWindow) return it }
        if (!Settings.canDrawOverlays(appCtx)) return null

        return runCatching {
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                360,
                640,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
            }
            val host = FrameLayout(appCtx).apply { alpha = 0.01f }
            wm.addView(host, params)
            backgroundOverlayHost = host
            host
        }.getOrNull()
    }

    private fun dispatchTrustedTap(webView: WebView, cssX: Float, cssY: Float) {
        val density = webView.resources.displayMetrics.density
        @Suppress("DEPRECATION")
        val scale = if (webView.scale > 0.1f) webView.scale else density
        val pxX = (cssX * scale).coerceIn(5f, (webView.width.takeIf { it > 10 } ?: 1080) - 5f)
        val pxY = (cssY * scale).coerceIn(5f, (webView.height.takeIf { it > 10 } ?: 1920) - 5f)

        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, pxX, pxY, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, pxX, pxY, 0)
        webView.dispatchTouchEvent(downEvent)
        webView.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()
    }

    private fun dispatchTrustedEnterKey(webView: WebView) {
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private class WebDriverBridge(
        private val isGemini: Boolean,
        private val webView: WebView
    ) {
        private val mainHandler = Handler(Looper.getMainLooper())

        @JavascriptInterface
        fun onProgress(stepMsg: String) {
            _liveProgress.value = stepMsg
        }

        @JavascriptInterface
        fun nativeTap(cssX: Float, cssY: Float) {
            mainHandler.post { dispatchTrustedTap(webView, cssX, cssY) }
        }

        @JavascriptInterface
        fun nativePressEnter() {
            mainHandler.post { dispatchTrustedEnterKey(webView) }
        }

        @JavascriptInterface
        fun onAnswerReady(answer: String) {
            val clean = answer.trim()
            if (clean.isNotEmpty()) {
                val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
                if (d != null && !d.isCompleted) d.complete(clean)
            }
        }

        @JavascriptInterface
        fun onImageLimitReached(reason: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            if (d != null && !d.isCompleted) {
                d.completeExceptionally(ImageUploadLimitReachedException(reason))
            }
        }

        @JavascriptInterface
        fun onModelsDiscovered(jsonPayload: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            if (d != null && !d.isCompleted) d.complete(jsonPayload)
        }

        @JavascriptInterface
        fun onSessionError(errorMsg: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            if (d != null && !d.isCompleted) d.completeExceptionally(IllegalStateException(errorMsg))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateWebView(appCtx: Context, isGemini: Boolean): WebView {
        val existing = if (isGemini) geminiWebView else chatGptWebView
        if (existing != null) return existing

        val wv = WebView(appCtx).apply {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            isFocusable = true
            isFocusableInTouchMode = true

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = userAgentString.replace("; wv", "")
            }

            addJavascriptInterface(WebDriverBridge(isGemini, this), "WhatsAIWebDriver")

            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    val uri = pendingImageFileUri
                    return if (uri != null && filePathCallback != null) {
                        filePathCallback.onReceiveValue(arrayOf(uri))
                        true
                    } else {
                        filePathCallback?.onReceiveValue(null)
                        false
                    }
                }
            }
        }

        if (isGemini) geminiWebView = wv else chatGptWebView = wv
        return wv
    }

    private fun installNetworkStreamInterceptor(webView: WebView, isGemini: Boolean) {
        val js = """
            (function() {
                if (window.__whatsAiNetHooked) return;
                window.__whatsAiNetHooked = true;
                window.__whatsAiLatestWireText = '';
                window.__whatsAiWireDone = false;

                function parseChatGptSse(rawChunk) {
                    const lines = rawChunk.split('\n');
                    for (const line of lines) {
                        if (!line.startsWith('data: ')) continue;
                        const payload = line.slice(6).trim();
                        if (payload === '[DONE]') {
                            if (window.__whatsAiLatestWireText.length > 0) window.__whatsAiWireDone = true;
                            continue;
                        }
                        try {
                            const obj = JSON.parse(payload);
                            if (obj.message && obj.message.author && obj.message.author.role === 'assistant') {
                                const parts = (obj.message.content && obj.message.content.parts) || [];
                                const txt = parts.filter(p => typeof p === 'string').join('');
                                if (txt) window.__whatsAiLatestWireText = txt;
                            }
                            if (typeof obj.v === 'string' && (!obj.o || obj.o === 'append')) {
                                window.__whatsAiLatestWireText += obj.v;
                            } else if (Array.isArray(obj.v)) {
                                for (const op of obj.v) {
                                    if (op && typeof op.v === 'string' && String(op.p || '').includes('/message/content/parts/0')) {
                                        if (op.o === 'append') window.__whatsAiLatestWireText += op.v;
                                        else if (op.o === 'replace') window.__whatsAiLatestWireText = op.v;
                                    }
                                }
                            }
                        } catch (_) {}
                    }
                }

                function extractBestStringFromGeminiRpc(rawBody) {
                    try {
                        const lines = rawBody.split('\n');
                        for (const line of lines) {
                            const tr = line.trim();
                            if (!tr.startsWith('[[')) continue;
                            const outer = JSON.parse(tr);
                            for (const entry of outer) {
                                if (Array.isArray(entry) && typeof entry[2] === 'string') {
                                    const inner = JSON.parse(entry[2]);
                                    const candidates = inner && inner[4];
                                    if (Array.isArray(candidates) && candidates[0] && Array.isArray(candidates[0][1])) {
                                        const text = candidates[0][1][0];
                                        if (typeof text === 'string' && text.trim().length > 0) {
                                            window.__whatsAiLatestWireText = text.trim();
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_) {}
                }

                const origFetch = window.fetch;
                if (origFetch) {
                    window.fetch = async function(...args) {
                        const url = String((args[0] && args[0].url) || args[0] || '');
                        const resp = await origFetch.apply(this, args);
                        try {
                            if (url.includes('/conversation') && resp.body) {
                                window.__whatsAiLatestWireText = '';
                                window.__whatsAiWireDone = false;
                                const clone = resp.clone();
                                const reader = clone.body.getReader();
                                const decoder = new TextDecoder();
                                (async () => {
                                    try {
                                        while (true) {
                                            const { done, value } = await reader.read();
                                            if (done) {
                                                if (window.__whatsAiLatestWireText) window.__whatsAiWireDone = true;
                                                break;
                                            }
                                            parseChatGptSse(decoder.decode(value, { stream: true }));
                                        }
                                    } catch (_) {}
                                })();
                            } else if (url.includes('StreamGenerate')) {
                                const clone = resp.clone();
                                clone.text().then(t => {
                                    extractBestStringFromGeminiRpc(t);
                                    if (window.__whatsAiLatestWireText) window.__whatsAiWireDone = true;
                                }).catch(() => {});
                            }
                        } catch (_) {}
                        return resp;
                    };
                }

                const origOpen = XMLHttpRequest.prototype.open;
                const origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url, ...rest) {
                    this.__whatsAiUrl = String(url || '');
                    return origOpen.call(this, method, url, ...rest);
                };
                XMLHttpRequest.prototype.send = function(...args) {
                    if (this.__whatsAiUrl && (this.__whatsAiUrl.includes('StreamGenerate') || this.__whatsAiUrl.includes('/conversation'))) {
                        window.__whatsAiLatestWireText = '';
                        window.__whatsAiWireDone = false;
                        this.addEventListener('progress', () => {
                            try {
                                if ($isGemini) extractBestStringFromGeminiRpc(this.responseText || '');
                                else parseChatGptSse(this.responseText || '');
                            } catch (_) {}
                        });
                        this.addEventListener('loadend', () => {
                            try {
                                if ($isGemini) extractBestStringFromGeminiRpc(this.responseText || '');
                                else parseChatGptSse(this.responseText || '');
                                if (window.__whatsAiLatestWireText) window.__whatsAiWireDone = true;
                            } catch (_) {}
                        });
                    }
                    return origSend.apply(this, args);
                };
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    /**
     * v2.4 Gemini Quill + `content-push` RPC + ChatGPT Lexical Driver with Image-Limit Detection!
     */
    private fun injectTrustedSubmissionDriver(
        webView: WebView,
        isGemini: Boolean,
        requestedModel: String,
        promptText: String,
        imageBase64: String?,
        startNewChat: Boolean
    ) {
        val escapedPrompt = JSONObject.quote(promptText)
        val escapedModel = JSONObject.quote(requestedModel)
        val escapedB64 = if (imageBase64 != null) JSONObject.quote(imageBase64) else "null"

        val js = """
            (async function() {
                const sleep = (ms) => new Promise(r => setTimeout(r, ms));
                try {
                    const isGemini = $isGemini;
                    const targetModel = $escapedModel;
                    const promptText = $escapedPrompt;
                    const imgB64 = $escapedB64;
                    const startNewChat = $startNewChat;

                    window.__whatsAiLatestWireText = '';
                    window.__whatsAiWireDone = false;

                    const href = window.location.href || '';
                    const bodyTxt = (document.body && document.body.innerText) ? document.body.innerText : '';

                    if (href.includes('accounts.google.com') || href.includes('auth.openai.com') || href.includes('/auth/login')) {
                        WhatsAIWebDriver.onSessionError('الجلسة غير مسجلة الدخول — افتح تبويب (الدردشة) واضغط (👁 معاينة الجلسة) لتسجيل الدخول مرة واحدة.');
                        return;
                    }

                    // Helper to extract SNlM0e token from either window.WIZ_global_data OR inline page <script> tags!
                    function findGeminiSnlm0eToken() {
                        if (window.WIZ_global_data && window.WIZ_global_data.SNlM0e) {
                            return window.WIZ_global_data.SNlM0e;
                        }
                        const html = document.documentElement ? document.documentElement.innerHTML : '';
                        const m = html.match(/"SNlM0e"\s*:\s*"([^"]+)"/);
                        return m ? m[1] : '';
                    }

                    function findGeminiParam(key) {
                        if (window.WIZ_global_data && window.WIZ_global_data[key]) {
                            return String(window.WIZ_global_data[key]);
                        }
                        const html = document.documentElement ? document.documentElement.innerHTML : '';
                        const re = new RegExp('"' + key + '"\\s*:\\s*"([^"]+)"');
                        const m = html.match(re);
                        return m ? m[1] : '';
                    }

                    // =========================================================================
                    // DIRECT FAST-PATH FOR GOOGLE GEMINI (Works for BOTH Text-Only AND Images!)
                    // Bypasses Angular DOM quirks completely using authenticated StreamGenerate RPC!
                    // =========================================================================
                    if (isGemini) {
                        const atToken = findGeminiSnlm0eToken();
                        if (atToken) {
                            try {
                                let uploadedFileUrl = null;
                                if (imgB64) {
                                    WhatsAIWebDriver.onProgress('2/4 رفع الصورة مباشرة عبر جلسة Gemini Pro...');
                                    const bin = atob(imgB64);
                                    const bytes = new Uint8Array(bin.length);
                                    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                                    const blob = new Blob([bytes], { type: 'image/jpeg' });

                                    const upForm = new FormData();
                                    upForm.append('file', blob, 'question.jpg');

                                    const upResp = await fetch('https://content-push.googleapis.com/upload', {
                                        method: 'POST',
                                        credentials: 'include',
                                        headers: { 'Push-ID': 'feeds/mcudyrk2a4khkz' },
                                        body: upForm
                                    });
                                    if (upResp.ok) {
                                        const upTxt = (await upResp.text()).trim();
                                        if (upTxt.startsWith('/contrib_service/')) {
                                            uploadedFileUrl = upTxt;
                                        }
                                    }
                                }

                                // If either text-only OR image uploaded via content-push succeeded, execute direct StreamGenerate RPC!
                                if (!imgB64 || uploadedFileUrl) {
                                    WhatsAIWebDriver.onProgress('3/4 استنتاج الحل مباشرة من خادم Gemini Pro...');
                                    const blParam = findGeminiParam('cfb2h') || 'boq_assistant-bard-web-server_20261215.05_p0';
                                    const fSid = findGeminiParam('FdrFJe');

                                    const promptNode = uploadedFileUrl
                                        ? [promptText, 0, null, [[[uploadedFileUrl, 1], "question.jpg"]]]
                                        : [promptText, 0, null, [], null, null, 0];

                                    const runGeminiRpc = async (convIds) => {
                                        const reqId = Math.floor(100000 + Math.random() * 800000);
                                        const innerReq = JSON.stringify([
                                            promptNode,
                                            ["ar"],
                                            convIds,
                                            null, null, null, [1], 0, [], []
                                        ]);
                                        const form = new URLSearchParams();
                                        form.set('f.req', JSON.stringify([null, innerReq]));
                                        form.set('at', atToken);

                                        const rpcUrl = '/_/BardChatUi/data/assistant.lamda.BardFrontendService/StreamGenerate?bl='
                                            + encodeURIComponent(blParam)
                                            + (fSid ? ('&f.sid=' + encodeURIComponent(fSid)) : '')
                                            + '&hl=ar&_reqid=' + reqId + '&rt=c';

                                        const rpcResp = await fetch(rpcUrl, {
                                            method: 'POST',
                                            credentials: 'include',
                                            headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8' },
                                            body: form.toString()
                                        });
                                        if (!rpcResp.ok) return '';
                                        const rpcText = await rpcResp.text();
                                        let ans = '';
                                        for (const ln of rpcText.split('\n')) {
                                            const tr = ln.trim();
                                            if (!tr.startsWith('[[')) continue;
                                            try {
                                                const outer = JSON.parse(tr);
                                                for (const item of outer) {
                                                    if (Array.isArray(item) && typeof item[2] === 'string') {
                                                        const parsed = JSON.parse(item[2]);
                                                        if (parsed && Array.isArray(parsed[1]) && parsed[1][0]) {
                                                            window.__whatsAiGeminiConvIds = [
                                                                parsed[1][0] || "",
                                                                parsed[1][1] || "",
                                                                (parsed[4] && parsed[4][0] && parsed[4][0][0]) || ""
                                                            ];
                                                        }
                                                        if (parsed && Array.isArray(parsed[4]) && parsed[4][0] && Array.isArray(parsed[4][0][1])) {
                                                            const cand = parsed[4][0][1][0];
                                                            if (typeof cand === 'string' && cand.trim()) ans = cand.trim();
                                                        }
                                                    }
                                                }
                                            } catch (_) {}
                                        }
                                        return ans;
                                    };

                                    const initialConv = (!startNewChat && Array.isArray(window.__whatsAiGeminiConvIds) && window.__whatsAiGeminiConvIds[0])
                                        ? window.__whatsAiGeminiConvIds
                                        : ["", "", ""];

                                    let bestAnswer = await runGeminiRpc(initialConv);
                                    if (!bestAnswer && initialConv[0]) {
                                        // Stale conversation state on 2nd+ question -> auto-retry cleanly with fresh thread!
                                        window.__whatsAiGeminiConvIds = ["", "", ""];
                                        bestAnswer = await runGeminiRpc(["", "", ""]);
                                    }
                                    if (bestAnswer) {
                                        WhatsAIWebDriver.onAnswerReady(bestAnswer);
                                        return;
                                    }
                                }
                            } catch (_) {
                                // Seamlessly continue to Angular Quill UI driver below!
                            }
                        }
                    }

                    // =========================================================================
                    // DIRECT FAST-PATH FOR CHATGPT (Text-Only via authenticated /backend-api/conversation!)
                    // Runs in pure background fetch() with ZERO DOM / button-tap delay (~1.5s response!),
                    // falling back seamlessly to UI driver below if ChatGPT requires sentinel UI tokens!
                    // =========================================================================
                    if (!isGemini && !imgB64) {
                        try {
                            WhatsAIWebDriver.onProgress('2/4 اتصال سريع مباشر بخادم ChatGPT Plus...');
                            const sessResp = await fetch('/api/auth/session', { credentials: 'include' });
                            if (sessResp.ok) {
                                const sessJson = await sessResp.json();
                                const accessToken = sessJson && sessJson.accessToken;
                                if (accessToken) {
                                    const reqHeaders = {
                                        'Content-Type': 'application/json',
                                        'Accept': 'text/event-stream',
                                        'Authorization': 'Bearer ' + accessToken
                                    };
                                    try {
                                        const reqResp = await fetch('/backend-api/sentinel/chat-requirements', {
                                            method: 'POST',
                                            credentials: 'include',
                                            headers: {
                                                'Content-Type': 'application/json',
                                                'Authorization': 'Bearer ' + accessToken
                                            },
                                            body: JSON.stringify({})
                                        });
                                        if (reqResp.ok) {
                                            const reqData = await reqResp.json();
                                            if (reqData && reqData.token) {
                                                reqHeaders['Openai-Sentinel-Chat-Requirements-Token'] = reqData.token;
                                            }
                                        }
                                    } catch (_) {}

                                    const uid = () => (crypto && crypto.randomUUID)
                                        ? crypto.randomUUID()
                                        : ('xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
                                            const r = Math.random() * 16 | 0;
                                            return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16);
                                        }));

                                    const runChatGptPost = async (useExisting) => {
                                        const convPayload = {
                                            action: 'next',
                                            messages: [{
                                                id: uid(),
                                                author: { role: 'user' },
                                                content: { content_type: 'text', parts: [promptText] }
                                            }],
                                            parent_message_id: useExisting ? window.__whatsAiChatGptParentId : uid(),
                                            model: 'auto',
                                            timezone_offset_min: new Date().getTimezoneOffset(),
                                            conversation_mode: { kind: 'primary_assistant' },
                                            websocket_request_id: uid()
                                        };
                                        if (useExisting) {
                                            convPayload.conversation_id = window.__whatsAiChatGptConvId;
                                        }

                                        const convResp = await fetch('/backend-api/conversation', {
                                            method: 'POST',
                                            credentials: 'include',
                                            headers: reqHeaders,
                                            body: JSON.stringify(convPayload)
                                        });
                                        if (!convResp.ok) return '';
                                        const sseRaw = await convResp.text();
                                        let assembled = '';
                                        for (const line of sseRaw.split('\n')) {
                                            if (!line.startsWith('data: ')) continue;
                                            const chunk = line.slice(6).trim();
                                            if (!chunk || chunk === '[DONE]') continue;
                                            try {
                                                const obj = JSON.parse(chunk);
                                                if (obj.conversation_id) window.__whatsAiChatGptConvId = obj.conversation_id;
                                                if (obj.message && obj.message.id && obj.message.author && obj.message.author.role === 'assistant') {
                                                    window.__whatsAiChatGptParentId = obj.message.id;
                                                    const parts = (obj.message.content && obj.message.content.parts) || [];
                                                    const txt = parts.filter(p => typeof p === 'string').join('');
                                                    if (txt) assembled = txt;
                                                }
                                                if (typeof obj.v === 'string' && (!obj.o || obj.o === 'append')) {
                                                    assembled += obj.v;
                                                } else if (Array.isArray(obj.v)) {
                                                    for (const op of obj.v) {
                                                        if (op && typeof op.v === 'string' && String(op.p || '').includes('/message/content/parts/0')) {
                                                            if (op.o === 'append') assembled += op.v;
                                                            else if (op.o === 'replace') assembled = op.v;
                                                        }
                                                    }
                                                }
                                            } catch (_) {}
                                        }
                                        return assembled.trim();
                                    };

                                    const useExistingConv = !startNewChat && Boolean(window.__whatsAiChatGptConvId && window.__whatsAiChatGptParentId);
                                    let assembled = await runChatGptPost(useExistingConv);
                                    if (!assembled && useExistingConv) {
                                        window.__whatsAiChatGptConvId = null;
                                        window.__whatsAiChatGptParentId = null;
                                        assembled = await runChatGptPost(false);
                                    }
                                    if (assembled.length > 0) {
                                        WhatsAIWebDriver.onAnswerReady(assembled);
                                        return;
                                    }
                                }
                            }
                        } catch (_) {
                            // Fall back seamlessly to DOM composer submission below
                        }
                    }
                    async function trustedTapElement(el) {
                        if (!el) return false;
                        el.scrollIntoView({ block: 'center', inline: 'center' });
                        await sleep(70);
                        const rect = el.getBoundingClientRect();
                        if (rect.width > 0 && rect.height > 0) {
                            WhatsAIWebDriver.nativeTap(rect.left + rect.width / 2, rect.top + rect.height / 2);
                            await sleep(110);
                        }
                        try { el.click(); } catch (_) {}
                        return true;
                    }

                    // Optional: Click "New Chat" button if startNewChat requested in UI
                    if (startNewChat) {
                        const newChatBtn = isGemini
                            ? document.querySelector('a[href="/app"], button[aria-label*="New chat"], button[aria-label*="محادثة جديدة"], [data-test-id="new-chat-button"]')
                            : document.querySelector('a[href="/"], button[data-testid="create-new-chat-button"], button[aria-label*="New chat"]');
                        if (newChatBtn) {
                            await trustedTapElement(newChatBtn);
                            await sleep(900);
                        }
                    }

                    const findEditor = () => {
                        if (isGemini) {
                            return document.querySelector('rich-textarea div.ql-editor')
                                || document.querySelector('div.ql-editor[contenteditable="true"]')
                                || document.querySelector('rich-textarea [contenteditable="true"]')
                                || document.querySelector('div[contenteditable="true"][role="textbox"]')
                                || document.querySelector('[contenteditable="true"]');
                        } else {
                            return document.querySelector('#prompt-textarea')
                                || document.querySelector('div[contenteditable="true"][id="prompt-textarea"]')
                                || document.querySelector('textarea[name="prompt-textarea"]')
                                || document.querySelector('textarea#mobile-composer-prompt')
                                || document.querySelector('[contenteditable="true"]')
                                || document.querySelector('textarea');
                        }
                    };

                    let editor = null;
                    for (let i = 0; i < 18; i++) {
                        editor = findEditor();
                        if (editor) break;
                        await sleep(450);
                    }

                    if (!editor) {
                        WhatsAIWebDriver.onSessionError(
                            'لم تظهر خانة المحادثة في ' + (isGemini ? 'Gemini' : 'ChatGPT') +
                            ' — افتح تبويب (الدردشة) واضغط (👁 معاينة الجلسة) لتسجيل الدخول.'
                        );
                        return;
                    }

                    const getAssistantNodes = () => {
                        if (isGemini) {
                            const list = Array.from(document.querySelectorAll('model-response message-content, message-content.model-response-text, model-response .markdown, .response-container-content'));
                            return list.length > 0 ? list : Array.from(document.querySelectorAll('message-content'));
                        } else {
                            return Array.from(document.querySelectorAll('[data-message-author-role="assistant"]'));
                        }
                    };
                    const getUserNodesCount = () => {
                        if (isGemini) return document.querySelectorAll('user-query, .user-query-container, .query-text').length;
                        else return document.querySelectorAll('[data-message-author-role="user"]').length;
                    };

                    const beforeAssistant = getAssistantNodes();
                    const baselineAssistantCount = beforeAssistant.length;
                    const baselineAssistantText = baselineAssistantCount > 0
                        ? (beforeAssistant[baselineAssistantCount - 1].innerText || '').trim()
                        : '';
                    const baselineUserCount = getUserNodesCount();

                    await trustedTapElement(editor);
                    editor.focus();

                    // Step A: Clear previous draft safely via Gemini's internal Quill instance (`richTextarea.__quill`)
                    const richHost = isGemini ? document.querySelector('rich-textarea') : null;
                    const quill = (richHost && richHost.__quill) || editor.__quill || null;
                    if (quill && typeof quill.setText === 'function') {
                        quill.setText('');
                    }

                    // Step B: Attach Image if present + Check for Daily Image Upload Limits!
                    if (imgB64) {
                        WhatsAIWebDriver.onProgress('2/4 جاري إرفاق الصورة وفحص حد الرفع اليومي...');
                        const bin = atob(imgB64);
                        const bytes = new Uint8Array(bin.length);
                        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                        const blob = new Blob([bytes], { type: 'image/jpeg' });
                        const file = new File([blob], 'question.jpg', { type: 'image/jpeg' });
                        const dt = new DataTransfer();
                        dt.items.add(file);

                        editor.dispatchEvent(new ClipboardEvent('paste', {
                            bubbles: true,
                            cancelable: true,
                            clipboardData: dt
                        }));

                        if (!isGemini) {
                            const fInput = document.querySelector('input[type="file"]');
                            if (fInput) {
                                try {
                                    fInput.files = dt.files;
                                    fInput.dispatchEvent(new Event('change', { bubbles: true }));
                                } catch (_) {}
                            }
                        }

                        // Wait for image upload spinner to complete (critical on Gemini & ChatGPT!)
                        for (let u = 0; u < 16; u++) {
                            await sleep(500);
                            const pageAlert = (document.body && document.body.innerText) || '';
                            if (/upload limit|file upload limit|image limit|reached your limit for file|وصلت إلى الحد الأقصى|تجاوزت الحد|غير قادر على رفع/i.test(pageAlert)) {
                                WhatsAIWebDriver.onImageLimitReached('وصل الحساب للحد اليومي لرفع الصور في الموقع');
                                return;
                            }
                            const uploadingSpinner = isGemini
                                ? document.querySelector('mat-progress-spinner, .upload-spinner, [aria-label*="Uploading"]')
                                : document.querySelector('[aria-label*="Uploading"], .animate-spin');
                            if (!uploadingSpinner && u >= 3) break;
                        }
                    }

                    // Step C: Write Prompt into Gemini Quill (`__quill`) / ChatGPT ProseMirror (`#prompt-textarea`)
                    WhatsAIWebDriver.onProgress('3/4 كتابة السؤال وإرساله...');
                    editor = findEditor() || editor;
                    editor.focus();

                    if (isGemini && quill && typeof quill.setText === 'function') {
                        quill.setText(promptText);
                        quill.setSelection(promptText.length, 0);
                        editor.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: promptText }));
                    } else if (editor.tagName === 'TEXTAREA' || editor.tagName === 'INPUT') {
                        const proto = window.HTMLTextAreaElement ? window.HTMLTextAreaElement.prototype : Object.getPrototypeOf(editor);
                        const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                        if (setter) setter.call(editor, promptText);
                        else editor.value = promptText;
                        editor.dispatchEvent(new InputEvent('input', { bubbles: true, data: promptText, inputType: 'insertText' }));
                    } else {
                        // Proven ClipboardEvent('paste') updates both Gemini Quill & ChatGPT ProseMirror cleanly!
                        let pastedOk = false;
                        try {
                            document.execCommand('selectAll', false, null);
                            const textDt = new DataTransfer();
                            textDt.setData('text/plain', promptText);
                            editor.dispatchEvent(new ClipboardEvent('paste', {
                                bubbles: true,
                                cancelable: true,
                                clipboardData: textDt
                            }));
                            await sleep(160);
                            pastedOk = (editor.innerText || '').trim().length > 3;
                        } catch (_) {}

                        if (!pastedOk) {
                            document.execCommand('selectAll', false, null);
                            document.execCommand('insertText', false, promptText);
                        }
                    }

                    await sleep(320);

                    // Step D: Submit message cleanly (Single trusted tap — NEVER double-click!)
                    const triggerSend = async () => {
                        if (isGemini) {
                            const gemHost = document.querySelector('gem-icon-button.send-button')
                                || document.querySelector('.send-button-container');
                            const innerBtn = document.querySelector('button.send-button:not([aria-disabled="true"])')
                                || document.querySelector('gem-icon-button.send-button button')
                                || document.querySelector('button[aria-label="Send message"]')
                                || document.querySelector('button[aria-label*="Send"]')
                                || document.querySelector('button[aria-label*="إرسال"]');

                            if (gemHost) await trustedTapElement(gemHost);
                            if (innerBtn) await trustedTapElement(innerBtn);
                            if (!gemHost && !innerBtn) WhatsAIWebDriver.nativePressEnter();
                        } else {
                            const btn = document.querySelector('button[data-testid="send-button"]:not([disabled])')
                                || document.querySelector('button#composer-submit-button:not([disabled])')
                                || document.querySelector('button[aria-label="Send prompt"]:not([disabled])')
                                || document.querySelector('button[aria-label*="Send"]:not([disabled])')
                                || document.querySelector('button[aria-label*="إرسال"]:not([disabled])');
                            if (btn) {
                                await trustedTapElement(btn);
                            } else {
                                WhatsAIWebDriver.nativePressEnter();
                            }
                        }
                    };

                    await triggerSend();
                    await sleep(900);
                    const alreadyStreaming = isGemini
                        ? Boolean(document.querySelector('button[aria-label="Stop response"], button[aria-label*="Stop"], button[aria-label*="إيقاف"]'))
                        : Boolean(document.querySelector('[data-testid="stop-button"], button[aria-label*="Stop streaming"], button[aria-label*="Stop"]'));
                    if (!alreadyStreaming && getUserNodesCount() === baselineUserCount && !window.__whatsAiLatestWireText) {
                        editor.focus();
                        editor.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                        WhatsAIWebDriver.nativePressEnter();
                        await sleep(250);
                        await triggerSend();
                    }

                    WhatsAIWebDriver.onProgress('4/4 استلام الإجابة السريعة...');

                    let lastCandidate = '';
                    let stableTicks = 0;

                    for (let tick = 0; tick < 120; tick++) {
                        await sleep(300);

                        if (window.__whatsAiWireDone && window.__whatsAiLatestWireText.trim().length > 0) {
                            WhatsAIWebDriver.onAnswerReady(window.__whatsAiLatestWireText.trim());
                            return;
                        }

                        const nodes = getAssistantNodes();
                        let domText = '';
                        if (nodes.length > 0) {
                            const latest = nodes[nodes.length - 1];
                            const raw = (latest.innerText || '').trim();
                            const isNew = (nodes.length > baselineAssistantCount) || (raw && raw !== baselineAssistantText);
                            if (isNew && raw) domText = raw;
                        }

                        const currentBest = domText || (window.__whatsAiLatestWireText || '').trim();
                        if (!currentBest) {
                            if (tick === 42 && getUserNodesCount() === baselineUserCount && !window.__whatsAiLatestWireText) {
                                if (imgB64) {
                                    WhatsAIWebDriver.onImageLimitReached('توقف النموذج مؤقتاً عن قبول رفع الصورة — سيتم التحويل للنص تلقائياً');
                                    return;
                                }
                                WhatsAIWebDriver.onSessionError(
                                    'تعذر إرسال الرسالة تلقائياً في ' + (isGemini ? 'Gemini' : 'ChatGPT') +
                                    ' — افتح تبويب (الدردشة) واضغط (👁 معاينة الجلسة) للتأكد من تسجيل الدخول.'
                                );
                                return;
                            }
                            continue;
                        }

                        const isGenerating = isGemini
                            ? Boolean(document.querySelector('button[aria-label="Stop response"], button[aria-label*="Stop"], button[aria-label*="إيقاف"]'))
                            : Boolean(document.querySelector('[data-testid="stop-button"], button[aria-label*="Stop streaming"], button[aria-label*="Stop"]'));

                        if (!isGenerating && currentBest === lastCandidate && currentBest.length > 0) {
                            stableTicks++;
                            if (stableTicks >= 1) {
                                WhatsAIWebDriver.onAnswerReady(currentBest);
                                return;
                            }
                        } else {
                            lastCandidate = currentBest;
                            stableTicks = 0;
                        }
                    }

                    if (lastCandidate) {
                        WhatsAIWebDriver.onAnswerReady(lastCandidate);
                    } else {
                        WhatsAIWebDriver.onSessionError('انتهت مهلة انتظار الرد — تأكد من اتصال الإنترنت وتسجيل الدخول.');
                    }
                } catch (e) {
                    WhatsAIWebDriver.onSessionError('خطأ جلسة الويب: ' + (e && e.message ? e.message : String(e)));
                }
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun injectLiveModelDiscoveryScript(webView: WebView, isGemini: Boolean) {
        val js = """
            (async function() {
                const sleep = (ms) => new Promise(r => setTimeout(r, ms));
                try {
                    const isGemini = $isGemini;
                    const foundModels = [];
                    let activeModel = '';
                    let tier = '';

                    if (!isGemini) {
                        try {
                            let accessToken = '';
                            try {
                                const sessResp = await fetch('/api/auth/session', { credentials: 'include' });
                                if (sessResp.ok) {
                                    const sessJson = await sessResp.json();
                                    accessToken = sessJson.accessToken || '';
                                    if (sessJson.user && sessJson.user.email) {
                                        tier = 'ChatGPT متصل (' + sessJson.user.email + ')';
                                    }
                                }
                            } catch (_) {}

                            const headers = { 'Accept': 'application/json' };
                            if (accessToken) headers['Authorization'] = 'Bearer ' + accessToken;

                            const resp = await fetch('/backend-api/models', { credentials: 'include', headers });
                            if (resp.ok) {
                                const data = await resp.json();
                                const items = data.models || data.categories || [];
                                for (const m of items) {
                                    const title = (m.title || m.human_category_name || m.slug || '').trim();
                                    const slug = (m.slug || m.default_model || '').trim();
                                    if (title && slug) {
                                        const label = title.toLowerCase() === slug.toLowerCase() ? title : (title + ' (' + slug + ')');
                                        foundModels.push(label);
                                    } else if (title || slug) {
                                        foundModels.push(title || slug);
                                    }
                                }
                            }
                        } catch (_) {}

                        const pickerBtn = document.querySelector('[data-testid="model-switcher-dropdown-button"]')
                            || document.querySelector('button[aria-haspopup="menu"][aria-label*="Model"]');
                        if (pickerBtn) {
                            activeModel = (pickerBtn.innerText || '').trim().split('\n')[0];
                            const r = pickerBtn.getBoundingClientRect();
                            if (r.width > 0) WhatsAIWebDriver.nativeTap(r.left + r.width / 2, r.top + r.height / 2);
                            pickerBtn.click();
                            await sleep(650);
                            document.querySelectorAll('[role="menuitem"], [role="menuitemradio"], [data-testid*="model-switcher-"]').forEach(el => {
                                const firstLine = (el.innerText || '').trim().split('\n')[0].trim();
                                if (firstLine && firstLine.length >= 2 && firstLine.length <= 55
                                    && !/temporary|مؤقت|legacy|settings|إعدادات|upgrade|ترقية/i.test(firstLine)) {
                                    foundModels.push(firstLine);
                                }
                            });
                            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
                        }
                    } else {
                        const candidates = Array.from(document.querySelectorAll(
                            'button[data-test-id*="model"], [data-test-id*="bard-mode-menu-button"], bard-mode-switcher button, button[aria-haspopup="menu"], button[aria-haspopup="listbox"]'
                        ));
                        const pickerBtn = candidates.find(b => {
                            const t = ((b.innerText || '') + ' ' + (b.getAttribute('aria-label') || '')).toLowerCase();
                            return t.includes('gemini') || t.includes('pro') || t.includes('flash')
                                || t.includes('neon') || t.includes('helium') || t.includes('hydrogen')
                                || t.includes('carbon') || t.includes('thinking') || t.includes('model') || t.includes('النموذج');
                        });

                        if (pickerBtn) {
                            activeModel = (pickerBtn.innerText || '').trim().split('\n')[0].trim();
                            const r = pickerBtn.getBoundingClientRect();
                            if (r.width > 0) WhatsAIWebDriver.nativeTap(r.left + r.width / 2, r.top + r.height / 2);
                            pickerBtn.click();
                            await sleep(750);

                            document.querySelectorAll(
                                '[role="menuitem"], [role="menuitemradio"], [role="option"], .mat-mdc-menu-item, mat-option, [data-test-id*="mode"]'
                            ).forEach(node => {
                                const lines = (node.innerText || '').trim().split('\n').map(s => s.trim()).filter(Boolean);
                                if (lines.length > 0) {
                                    const title = lines[0];
                                    const desc = lines.length > 1 ? lines[1] : '';
                                    const label = (desc && desc.length < 32 && !title.includes(desc))
                                        ? (title + ' — ' + desc)
                                        : title;
                                    if (label.length >= 2 && label.length <= 60
                                        && !/upgrade|ترقية|settings|إعدادات|help|مساعدة|sign out|خروج/i.test(label)) {
                                        foundModels.push(label);
                                    }
                                }
                            });
                            document.body.click();
                        }
                    }

                    WhatsAIWebDriver.onModelsDiscovered(JSON.stringify({
                        models: Array.from(new Set(foundModels)),
                        activeModel: activeModel,
                        tier: tier
                    }));
                } catch (err) {
                    WhatsAIWebDriver.onModelsDiscovered(JSON.stringify({ models: [], activeModel: '', tier: '' }));
                }
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private suspend fun prepareTempImage(context: Context, original: Bitmap): Pair<Uri, String> =
        withContext(Dispatchers.IO) {
            val maxDim = 1100
            val scaled = if (original.width > maxDim || original.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / original.width, maxDim.toFloat() / original.height)
                Bitmap.createScaledBitmap(
                    original,
                    (original.width * ratio).toInt().coerceAtLeast(1),
                    (original.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                original
            }

            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos)
            val bytes = baos.toByteArray()

            val file = File(context.cacheDir, "web_question_upload.jpg")
            FileOutputStream(file).use { it.write(bytes) }

            Uri.fromFile(file) to Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
}
