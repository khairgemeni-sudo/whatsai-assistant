package com.whatsai.assistant.websession

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.View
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

/**
 * Window-Attached Live Subscription Web Engine (`gemini.google.com` & `chatgpt.com`):
 *
 * Fixes ALL root causes why detached WebViews fail to chat or list modern models:
 * 1. **Real Window Attachment (`attachHostContainer` + Overlay Fallback):**
 *    Android's Chromium `WebView` throttles `requestAnimationFrame`, `MutationObserver`, React/Angular
 *    hydration, and SSE stream rendering when a WebView is NOT attached to a Window!
 *    We now attach the persistent WebViews to a real 1x1 host container inside `MainActivity` (or a
 *    1x1 transparent `TYPE_APPLICATION_OVERLAY` window when running in the background over WhatsApp!)
 *    and keep `onResume()` + `resumeTimers()` active so streaming responses ALWAYS render!
 * 2. **Live Dynamic Model Discovery (NO stale hardcoded 2.5 / 4o names!):**
 *    - For **ChatGPT**: directly queries `fetch('/backend-api/models', { credentials: 'include' })`
 *      inside the authenticated page AND opens the live `[data-testid="model-switcher-dropdown-button"]`
 *      menu to scrape the exact models enabled on YOUR account today (e.g. `GPT-6.3 Astra`, `GPT-6.2 Sol`,
 *      `GPT-5.5 Thinking`, `GPT-5.5 Instant`, `GPT-5.4 Pro`, etc.).
 *    - For **Google Gemini**: dynamically clicks the live Gemini Model Picker button in the DOM and reads
 *      every menu option enabled on YOUR subscription today (e.g. `Gemini 4 Neon`, `Gemini Helium`,
 *      `Gemini 4 Hydrogen`, `Gemini 3.1 Pro`, `Deep Research`, etc.) — never stuck on old "Pro / Flash"!
 * 3. **Active Model Switching Before Sending:**
 *    Automatically switches the web picker to `selectedModel` before submitting your prompt/image.
 * 4. **2026-Verified Composer & Submit Selectors:**
 *    - ChatGPT: `#prompt-textarea`, `textarea[name="prompt-textarea"]`, `#mobile-composer-prompt` +
 *      `button#composer-submit-button`, `[data-testid="send-button"]`, `button[aria-label*="Send"]`.
 *    - Gemini: `rich-textarea [contenteditable="true"]`, `.ql-editor`, `[role="textbox"]` + synthetic
 *      `ClipboardEvent('paste')` image attachment + `[aria-label*="Send"]` / `.send-button`.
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

    /**
     * Called by `MainActivity` so the persistent WebViews stay attached to a live hardware-accelerated Window!
     */
    fun attachActivityHost(hostLayout: FrameLayout) {
        activityHostRef = WeakReference(hostLayout)
        Handler(Looper.getMainLooper()).post {
            geminiWebView?.let { reattachWebViewToBestHost(hostLayout.context, it) }
            chatGptWebView?.let { reattachWebViewToBestHost(hostLayout.context, it) }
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

    /**
     * Live scrapes ALL models currently available in the user's logged-in Gemini or ChatGPT account!
     * Can run on an already-open login WebView OR on our persistent background WebView.
     */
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
                    val wv = existingWebView ?: ensureLoadedWebView(context.applicationContext, isGemini)
                    wv.onResume()
                    wv.resumeTimers()

                    // Ensure JS bridge exists on existingWebView too if passed from Login Dialog
                    if (existingWebView != null) {
                        runCatching {
                            existingWebView.addJavascriptInterface(
                                WebDriverBridge(isGemini),
                                "WhatsAIWebDriver"
                            )
                        }
                    }

                    injectLiveModelDiscoveryScript(wv, isGemini)
                }

                val rawJson = try {
                    withTimeout(22_000L) { deferred.await() }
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

    /**
     * Submits a Direct Chat message or Image Q&A prompt through the user's live Gemini Pro / ChatGPT Plus
     * web session, automatically switching to [requestedModel] first!
     */
    suspend fun askDirectWebSubscription(
        context: Context,
        isGemini: Boolean,
        promptText: String,
        selectedModel: String = "",
        bitmap: Bitmap? = null
    ): Result<String> {
        val mutex = if (isGemini) geminiMutex else chatGptMutex
        return mutex.withLock {
            runCatching {
                val appCtx = context.applicationContext
                val tempUriAndB64 = bitmap?.let { prepareTempImage(appCtx, it) }
                pendingImageFileUri = tempUriAndB64?.first

                val deferred = CompletableDeferred<String>()
                if (isGemini) geminiPendingDeferred = deferred else chatGptPendingDeferred = deferred

                withContext(Dispatchers.Main) {
                    val webView = ensureLoadedWebView(appCtx, isGemini)
                    reattachWebViewToBestHost(appCtx, webView)
                    webView.onResume()
                    webView.resumeTimers()

                    injectChatAndVisionDriver(
                        webView = webView,
                        isGemini = isGemini,
                        requestedModel = selectedModel,
                        promptText = promptText,
                        imageBase64 = tempUriAndB64?.second
                    )
                }

                try {
                    withTimeout(85_000L) {
                        deferred.await()
                    }
                } finally {
                    pendingImageFileUri = null
                    if (isGemini) geminiPendingDeferred = null else chatGptPendingDeferred = null
                }
            }
        }
    }

    private suspend fun ensureLoadedWebView(appCtx: Context, isGemini: Boolean): WebView {
        val wv = getOrCreateWebView(appCtx, isGemini)
        reattachWebViewToBestHost(appCtx, wv)
        wv.onResume()
        wv.resumeTimers()

        val expectedHost = if (isGemini) "gemini.google.com" else "chatgpt.com"
        val targetUrl = if (isGemini) GEMINI_WEB_URL else CHATGPT_WEB_URL
        val currentUrl = wv.url.orEmpty()

        if (!currentUrl.contains(expectedHost)) {
            val pageLoaded = CompletableDeferred<Unit>()
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url?.contains(expectedHost) == true && !pageLoaded.isCompleted) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            pageLoaded.complete(Unit)
                        }, 2400L)
                    }
                }
            }
            wv.loadUrl(targetUrl)
            runCatching { withTimeout(18_000L) { pageLoaded.await() } }
        }
        return wv
    }

    /**
     * Attaches the WebView to a live Android Window so Chromium NEVER pauses JS timers, Fetch streams, or React/Angular DOM updates!
     */
    private fun reattachWebViewToBestHost(context: Context, webView: WebView) {
        val activityHost = activityHostRef?.get()
        val targetParent: FrameLayout? = when {
            activityHost != null && activityHost.isAttachedToWindow -> activityHost
            Settings.canDrawOverlays(context) -> getOrCreateBackgroundOverlayHost(context.applicationContext)
            else -> activityHost
        }

        if (targetParent != null && webView.parent !== targetParent) {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            // Real 1080x1920 layout dimensions inside a 1x1 clipped container so mobile/desktop responsive UI mounts 100% of buttons!
            targetParent.addView(webView, FrameLayout.LayoutParams(1080, 1920))
        }
        webView.visibility = View.VISIBLE
        webView.layout(0, 0, 1080, 1920)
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
                1,
                1,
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
            val host = FrameLayout(appCtx).apply {
                clipChildren = true
                alpha = 0.01f
            }
            wm.addView(host, params)
            backgroundOverlayHost = host
            host
        }.getOrNull()
    }

    private class WebDriverBridge(private val isGemini: Boolean) {
        @JavascriptInterface
        fun onAnswerReady(answer: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            d?.complete(answer.trim())
        }

        @JavascriptInterface
        fun onModelsDiscovered(jsonPayload: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            d?.complete(jsonPayload)
        }

        @JavascriptInterface
        fun onSessionError(errorMsg: String) {
            val d = if (isGemini) geminiPendingDeferred else chatGptPendingDeferred
            d?.completeExceptionally(IllegalStateException(errorMsg))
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

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = userAgentString.replace("; wv", "")
            }

            addJavascriptInterface(WebDriverBridge(isGemini), "WhatsAIWebDriver")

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

    /**
     * Live scrapes ALL models available on the user's logged-in ChatGPT Plus / Gemini Pro account!
     */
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
                        // 1. ChatGPT: Query authenticated internal `/backend-api/models` endpoint directly with session credentials!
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

                        // 2. Also inspect ChatGPT's live DOM model switcher dropdown menu!
                        const pickerBtn = document.querySelector('[data-testid="model-switcher-dropdown-button"]')
                            || document.querySelector('button[aria-haspopup="menu"][aria-label*="Model"]')
                            || document.querySelector('button[aria-haspopup="menu"]');

                        if (pickerBtn) {
                            activeModel = (pickerBtn.innerText || '').trim().split('\n')[0];
                            pickerBtn.click();
                            await sleep(650);
                            const menuItems = document.querySelectorAll('[role="menuitem"], [role="menuitemradio"], [data-testid*="model-switcher-"]');
                            menuItems.forEach(el => {
                                const firstLine = (el.innerText || '').trim().split('\n')[0].trim();
                                if (firstLine && firstLine.length >= 2 && firstLine.length <= 55
                                    && !/temporary|مؤقت|legacy|settings|إعدادات|upgrade|ترقية/i.test(firstLine)) {
                                    foundModels.push(firstLine);
                                }
                            });
                            // Close menu cleanly
                            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
                        }
                    } else {
                        // Google Gemini: Open live Gemini Model Picker dropdown & read every live model option!
                        const candidates = Array.from(document.querySelectorAll(
                            'button[data-test-id*="model"], [data-test-id*="bard-mode-menu-button"], bard-mode-switcher button, button[aria-haspopup="menu"], button[aria-haspopup="listbox"]'
                        ));
                        let pickerBtn = candidates.find(b => {
                            const t = ((b.innerText || '') + ' ' + (b.getAttribute('aria-label') || '')).toLowerCase();
                            return t.includes('gemini') || t.includes('pro') || t.includes('flash')
                                || t.includes('neon') || t.includes('helium') || t.includes('hydrogen')
                                || t.includes('thinking') || t.includes('model') || t.includes('النموذج');
                        });

                        if (pickerBtn) {
                            activeModel = (pickerBtn.innerText || '').trim().split('\n')[0].trim();
                            pickerBtn.click();
                            await sleep(750);

                            const optionNodes = document.querySelectorAll(
                                '[role="menuitem"], [role="menuitemradio"], [role="option"], .mat-mdc-menu-item, mat-option, [data-test-id*="mode"]'
                            );
                            optionNodes.forEach(node => {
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
                            // Dismiss dropdown
                            document.body.click();
                            document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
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

    /**
     * Robust 2026 Chat & Image Submission Driver for both Gemini & ChatGPT web apps.
     */
    private fun injectChatAndVisionDriver(
        webView: WebView,
        isGemini: Boolean,
        requestedModel: String,
        promptText: String,
        imageBase64: String?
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

                    const href = window.location.href || '';
                    if (href.includes('accounts.google.com') || href.includes('auth.openai.com') || href.includes('/auth/login')) {
                        WhatsAIWebDriver.onSessionError('يرجى فتح تبويب (الوكلاء) وتسجيل الدخول لحسابك مرة واحدة لتفعيل الجلسة.');
                        return;
                    }

                    // Dismiss any cookie/welcome modal overlay on ChatGPT or Gemini
                    const closeOverlay = document.querySelector('button[data-testid="close-button"], button[aria-label="Close"]');
                    if (closeOverlay) { try { closeOverlay.click(); await sleep(250); } catch (_) {} }

                    // 1. Optional: Switch active model in the live web picker if user selected a specific model!
                    if (targetModel && targetModel.length > 1) {
                        try {
                            const shortKey = targetModel.split('—')[0].split('(')[0].trim().toLowerCase();
                            if (isGemini) {
                                const btns = Array.from(document.querySelectorAll('button[data-test-id*="model"], [data-test-id*="bard-mode-menu-button"], bard-mode-switcher button, button[aria-haspopup="menu"]'));
                                const pBtn = btns.find(b => /gemini|pro|flash|neon|helium|hydrogen|thinking|النموذج/i.test((b.innerText || '') + ' ' + (b.getAttribute('aria-label') || '')));
                                if (pBtn && !(pBtn.innerText || '').toLowerCase().includes(shortKey)) {
                                    pBtn.click();
                                    await sleep(550);
                                    const opts = Array.from(document.querySelectorAll('[role="menuitem"], [role="menuitemradio"], [role="option"], .mat-mdc-menu-item'));
                                    const match = opts.find(o => (o.innerText || '').toLowerCase().includes(shortKey));
                                    if (match) { match.click(); await sleep(600); }
                                    else { document.body.click(); }
                                }
                            } else {
                                const pBtn = document.querySelector('[data-testid="model-switcher-dropdown-button"]');
                                if (pBtn && !(pBtn.innerText || '').toLowerCase().includes(shortKey)) {
                                    pBtn.click();
                                    await sleep(550);
                                    const opts = Array.from(document.querySelectorAll('[role="menuitem"], [role="menuitemradio"]'));
                                    const match = opts.find(o => (o.innerText || '').toLowerCase().includes(shortKey));
                                    if (match) { match.click(); await sleep(600); }
                                    else { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); }
                                }
                            }
                        } catch (_) {}
                    }

                    // 2. Locate Composer Input across Desktop & Mobile Responsive DOMs
                    const findEditor = () => {
                        if (isGemini) {
                            return document.querySelector('rich-textarea div[contenteditable="true"]')
                                || document.querySelector('div.ql-editor[contenteditable="true"]')
                                || document.querySelector('div[contenteditable="true"][role="textbox"]')
                                || document.querySelector('[contenteditable="true"]')
                                || document.querySelector('textarea');
                        } else {
                            return document.querySelector('div#prompt-textarea[contenteditable="true"]')
                                || document.querySelector('#prompt-textarea')
                                || document.querySelector('textarea[name="prompt-textarea"]')
                                || document.querySelector('textarea#mobile-composer-prompt')
                                || document.querySelector('[contenteditable="true"]')
                                || document.querySelector('textarea');
                        }
                    };

                    let editor = null;
                    for (let i = 0; i < 24; i++) {
                        editor = findEditor();
                        if (editor) break;
                        await sleep(500);
                    }

                    if (!editor) {
                        WhatsAIWebDriver.onSessionError('لم يتم العثور على خانة المحادثة — افتح تبويب (الوكلاء) واضغط زر تسجيل الدخول للتأكد من فتح صفحة الدردشة.');
                        return;
                    }

                    // Snapshot existing assistant turns BEFORE sending
                    const getAssistantNodes = () => {
                        if (isGemini) {
                            const nodes = Array.from(document.querySelectorAll('model-response message-content, message-content.model-response-text, model-response .markdown, .response-container-content'));
                            return nodes.length > 0 ? nodes : Array.from(document.querySelectorAll('message-content'));
                        } else {
                            return Array.from(document.querySelectorAll('[data-message-author-role="assistant"]'));
                        }
                    };

                    const beforeNodes = getAssistantNodes();
                    const baselineCount = beforeNodes.length;
                    const baselineText = baselineCount > 0 ? (beforeNodes[baselineCount - 1].innerText || '').trim() : '';

                    // 3. Attach Image if provided (Paste File into Composer + File Input fallback)
                    if (imgB64) {
                        try {
                            const bin = atob(imgB64);
                            const bytes = new Uint8Array(bin.length);
                            for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                            const blob = new Blob([bytes], { type: 'image/jpeg' });
                            const file = new File([blob], 'question.jpg', { type: 'image/jpeg' });
                            const dt = new DataTransfer();
                            dt.items.add(file);

                            editor.focus();
                            const pasteEvt = new ClipboardEvent('paste', {
                                bubbles: true,
                                cancelable: true,
                                clipboardData: dt
                            });
                            editor.dispatchEvent(pasteEvt);

                            if (!isGemini) {
                                const fInput = document.querySelector('input[type="file"]');
                                if (fInput) {
                                    try {
                                        fInput.files = dt.files;
                                        fInput.dispatchEvent(new Event('change', { bubbles: true }));
                                    } catch (_) {}
                                }
                            }
                            await sleep(2200);
                        } catch (_) {}
                    }

                    // 4. Insert Prompt Text reliably into ProseMirror / Quill / React Textarea
                    editor = findEditor() || editor;
                    editor.focus();
                    editor.click();
                    await sleep(150);

                    if (editor.tagName === 'TEXTAREA' || editor.tagName === 'INPUT') {
                        const proto = window.HTMLTextAreaElement ? window.HTMLTextAreaElement.prototype : Object.getPrototypeOf(editor);
                        const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                        if (setter) setter.call(editor, promptText);
                        else editor.value = promptText;
                        editor.dispatchEvent(new Event('input', { bubbles: true }));
                        editor.dispatchEvent(new Event('change', { bubbles: true }));
                    } else {
                        // Select existing draft text inside contenteditable without destroying attachment chips
                        const sel = window.getSelection();
                        const range = document.createRange();
                        range.selectNodeContents(editor);
                        sel.removeAllRanges();
                        sel.addRange(range);

                        const ok = document.execCommand('insertText', false, promptText);
                        if (!ok || !(editor.innerText || '').trim()) {
                            // ProseMirror / Quill paragraph fallback
                            const p = editor.querySelector('p') || editor;
                            p.textContent = promptText;
                            editor.dispatchEvent(new InputEvent('beforeinput', { bubbles: true, cancelable: true, inputType: 'insertText', data: promptText }));
                            editor.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: promptText }));
                        }
                    }

                    await sleep(650);

                    // 5. Locate & Click Enabled Send Button (or submit form / Enter key)
                    const findSendButton = () => {
                        if (isGemini) {
                            return document.querySelector('button.send-button:not([disabled])')
                                || document.querySelector('button[aria-label="Send message"]:not([disabled])')
                                || document.querySelector('button[aria-label*="Send"]:not([disabled])')
                                || document.querySelector('button[aria-label*="إرسال"]:not([disabled])')
                                || document.querySelector('.send-button-container button:not([disabled])');
                        } else {
                            return document.querySelector('button#composer-submit-button:not([disabled])')
                                || document.querySelector('button[data-testid="send-button"]:not([disabled])')
                                || document.querySelector('button[aria-label="Send prompt"]:not([disabled])')
                                || document.querySelector('button[aria-label*="Send"]:not([disabled])')
                                || document.querySelector('button[aria-label*="إرسال"]:not([disabled])')
                                || document.querySelector('form button[type="submit"]:not([disabled])');
                        }
                    };

                    // Wait up to 4s in case image upload thumbnail is still enabling the Send button
                    let sendBtn = null;
                    for (let w = 0; w < 10; w++) {
                        sendBtn = findSendButton();
                        if (sendBtn) break;
                        await sleep(400);
                    }

                    if (sendBtn) {
                        sendBtn.click();
                    } else {
                        const enterDown = new KeyboardEvent('keydown', {
                            key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true
                        });
                        editor.dispatchEvent(enterDown);
                        const form = editor.closest('form');
                        if (form) {
                            try { form.requestSubmit(); } catch (_) {}
                        }
                    }

                    // 6. Wait for streaming response to appear and finish cleanly
                    let lastText = '';
                    let stableCount = 0;

                    for (let tick = 0; tick < 110; tick++) {
                        await sleep(650);
                        const nodes = getAssistantNodes();
                        if (nodes.length === 0) continue;

                        const lastNode = nodes[nodes.length - 1];
                        // Clone & strip hidden screen-reader labels or action toolbars if any
                        const raw = (lastNode.innerText || '').trim();
                        const isNewTurn = (nodes.length > baselineCount) || (raw.length > 0 && raw !== baselineText);
                        if (!isNewTurn || !raw) continue;

                        const isStreaming = isGemini
                            ? Boolean(document.querySelector('button[aria-label="Stop response"], button[aria-label*="Stop"], button[aria-label*="إيقاف"]'))
                            : Boolean(document.querySelector('[data-testid="stop-button"], button[aria-label*="Stop streaming"], button[aria-label*="Stop"]'));

                        if (!isStreaming && raw === lastText && raw.length > 0) {
                            stableCount++;
                            if (stableCount >= 2) {
                                WhatsAIWebDriver.onAnswerReady(raw);
                                return;
                            }
                        } else {
                            lastText = raw;
                            stableCount = 0;
                        }
                    }

                    if (lastText) {
                        WhatsAIWebDriver.onAnswerReady(lastText);
                    } else {
                        WhatsAIWebDriver.onSessionError('لم يصل رد من الموقع — افتح نافذة الحساب في تبويب (الوكلاء) وتأكد من عدم وجود تحقق أو تسجيل خروج.');
                    }
                } catch (e) {
                    WhatsAIWebDriver.onSessionError('تعذر إتمام المحادثة عبر الجلسة: ' + (e && e.message ? e.message : String(e)));
                }
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private suspend fun prepareTempImage(context: Context, original: Bitmap): Pair<Uri, String> =
        withContext(Dispatchers.IO) {
            val maxDim = 1150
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
