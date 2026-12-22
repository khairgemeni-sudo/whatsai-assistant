package com.whatsai.assistant.websession

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Direct Zero-Cost Consumer Subscription Engine (`gemini.google.com` & `chatgpt.com`)!
 *
 * Uses the user's logged-in Android WebView session cookies directly against:
 * - Google Gemini Pro / Advanced (`https://gemini.google.com/app`)
 * - OpenAI ChatGPT Plus (`https://chatgpt.com/`)
 *
 * ZERO API keys, ZERO Google Cloud / OpenAI Platform billing, ZERO extra expenses!
 * Everything runs directly under the user's existing consumer monthly subscription.
 *
 * How it works:
 * 1. Maintains persistent, offscreen headless WebView instances on the Main Looper sharing the app's
 *    `CookieManager` session (where the user logged in once to Gemini Pro or ChatGPT Plus).
 * 2. For images: attaches the JPEG directly to the web chat composer via BOTH:
 *    - Synthetic `ClipboardEvent('paste')` / `DataTransfer` `File` injection into the rich-text editor, AND
 *    - Native `WebChromeClient.onShowFileChooser` automatic `Uri` supply if the page opens a file input!
 *    Plus includes high-precision local ML Kit OCR text inside the prompt as instant reinforcement.
 * 3. Submits the prompt into Gemini's Quill/rich-textarea or ChatGPT's ProseMirror `#prompt-textarea`,
 *    waits until streaming finishes (text stabilizes and generation stop-button disappears), and extracts
 *    the clean latest assistant reply!
 */
object DirectSubscriptionWebEngine {

    const val GEMINI_WEB_URL = "https://gemini.google.com/app"
    const val CHATGPT_WEB_URL = "https://chatgpt.com/"

    private val geminiMutex = Mutex()
    private val chatGptMutex = Mutex()

    @SuppressLint("StaticFieldLeak")
    private var geminiHeadlessWebView: WebView? = null

    @SuppressLint("StaticFieldLeak")
    private var chatGptHeadlessWebView: WebView? = null

    private var pendingImageFileUri: Uri? = null
    private var activeCompletion: CompletableDeferred<String>? = null

    /**
     * Checks whether session cookies indicate the user has signed into `gemini.google.com` or `chatgpt.com`.
     */
    fun hasActiveCookies(isGemini: Boolean): Boolean {
        val cm = CookieManager.getInstance()
        return if (isGemini) {
            val gCookies = cm.getCookie("https://gemini.google.com").orEmpty() +
                cm.getCookie("https://google.com").orEmpty()
            gCookies.contains("SID=") || gCookies.contains("__Secure-1PSID=")
        } else {
            val oCookies = cm.getCookie("https://chatgpt.com").orEmpty()
            oCookies.contains("session-token") || oCookies.contains("oai-did") || oCookies.contains("cf_clearance")
        }
    }

    suspend fun askDirectWebSubscription(
        context: Context,
        isGemini: Boolean,
        promptText: String,
        bitmap: Bitmap? = null
    ): Result<String> {
        val mutex = if (isGemini) geminiMutex else chatGptMutex
        return mutex.withLock {
            runCatching {
                val appCtx = context.applicationContext
                val tempUriAndB64 = bitmap?.let { prepareTempImage(appCtx, it) }
                pendingImageFileUri = tempUriAndB64?.first

                val deferred = CompletableDeferred<String>()
                activeCompletion = deferred

                withContext(Dispatchers.Main) {
                    val webView = getOrCreateHeadlessWebView(appCtx, isGemini)
                    val targetUrl = if (isGemini) GEMINI_WEB_URL else CHATGPT_WEB_URL
                    val currentUrl = webView.url.orEmpty()

                    val startDriver = {
                        injectAutomationDriver(
                            webView = webView,
                            isGemini = isGemini,
                            promptText = promptText,
                            imageBase64 = tempUriAndB64?.second
                        )
                    }

                    val expectedHost = if (isGemini) "gemini.google.com" else "chatgpt.com"
                    if (!currentUrl.contains(expectedHost)) {
                        webView.webViewClient = object : WebViewClient() {
                            private var triggered = false
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (!triggered && url?.contains(expectedHost) == true) {
                                    triggered = true
                                    Handler(Looper.getMainLooper()).postDelayed({ startDriver() }, 2200L)
                                }
                            }
                        }
                        webView.loadUrl(targetUrl)
                    } else {
                        startDriver()
                    }
                }

                try {
                    withTimeout(75_000L) {
                        deferred.await()
                    }
                } finally {
                    pendingImageFileUri = null
                    activeCompletion = null
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateHeadlessWebView(appCtx: Context, isGemini: Boolean): WebView {
        val existing = if (isGemini) geminiHeadlessWebView else chatGptHeadlessWebView
        if (existing != null) return existing

        val wv = WebView(appCtx).apply {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            // Give the offscreen WebView realistic phone dimensions so responsive web UIs render the chat input box
            layout(0, 0, 1080, 1920)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                // Clean mobile Chrome UA (strip "; wv") so Google Gemini & ChatGPT Plus accept session seamlessly
                userAgentString = userAgentString.replace("; wv", "")
            }

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onAnswerReady(answer: String) {
                        activeCompletion?.complete(answer.trim())
                    }

                    @JavascriptInterface
                    fun onSessionError(errorMsg: String) {
                        activeCompletion?.completeExceptionally(IllegalStateException(errorMsg))
                    }
                },
                "WhatsAIWebDriver"
            )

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

        if (isGemini) {
            geminiHeadlessWebView = wv
        } else {
            chatGptHeadlessWebView = wv
        }
        return wv
    }

    private fun injectAutomationDriver(
        webView: WebView,
        isGemini: Boolean,
        promptText: String,
        imageBase64: String?
    ) {
        val escapedPrompt = JSONObject.quote(promptText)
        val escapedB64 = if (imageBase64 != null) JSONObject.quote(imageBase64) else "null"

        val js = """
            (async function() {
                try {
                    const isGemini = $isGemini;
                    const promptText = $escapedPrompt;
                    const imgB64 = $escapedB64;

                    const sleep = (ms) => new Promise(r => setTimeout(r, ms));

                    // Detect if redirected to sign-in screen
                    const href = window.location.href || '';
                    if (href.includes('accounts.google.com') || href.includes('auth.openai.com') || href.includes('/auth/login')) {
                        WhatsAIWebDriver.onSessionError('انتهت جلسة الدخول — افتح تبويب (الوكلاء) واضغط تسجيل الدخول لحسابك مرة واحدة.');
                        return;
                    }

                    // Wait up to 10s for chat input box to mount
                    let editor = null;
                    for (let i = 0; i < 20; i++) {
                        if (isGemini) {
                            editor = document.querySelector('div.ql-editor[contenteditable="true"]')
                                || document.querySelector('rich-textarea div[contenteditable="true"]')
                                || document.querySelector('div[contenteditable="true"][role="textbox"]')
                                || document.querySelector('textarea');
                        } else {
                            editor = document.querySelector('#prompt-textarea')
                                || document.querySelector('div[contenteditable="true"][id="prompt-textarea"]')
                                || document.querySelector('textarea');
                        }
                        if (editor) break;
                        await sleep(500);
                    }

                    if (!editor) {
                        WhatsAIWebDriver.onSessionError('يرجى تسجيل الدخول لحساب ' + (isGemini ? 'Gemini Pro' : 'ChatGPT Plus') + ' من نافذة الحساب داخل التطبيق أولاً.');
                        return;
                    }

                    // Count existing assistant responses before sending
                    const getResponses = () => {
                        if (isGemini) {
                            return Array.from(document.querySelectorAll('message-content, model-response .markdown, .model-response-text'));
                        } else {
                            return Array.from(document.querySelectorAll('[data-message-author-role="assistant"]'));
                        }
                    };
                    const baselineCount = getResponses().length;
                    const baselineLastText = baselineCount > 0 ? (getResponses()[baselineCount - 1].innerText || '').trim() : '';

                    editor.focus();

                    // Step 1: If we have an image, inject it via Clipboard Paste / File Input into Gemini Pro or ChatGPT Plus
                    if (imgB64) {
                        try {
                            const byteChars = atob(imgB64);
                            const byteNumbers = new Array(byteChars.length);
                            for (let i = 0; i < byteChars.length; i++) {
                                byteNumbers[i] = byteChars.charCodeAt(i);
                            }
                            const byteArray = new Uint8Array(byteNumbers);
                            const blob = new Blob([byteArray], { type: 'image/jpeg' });
                            const file = new File([blob], 'question.jpg', { type: 'image/jpeg' });

                            const dt = new DataTransfer();
                            dt.items.add(file);

                            // Try direct file input if present in DOM
                            const fileInput = document.querySelector('input[type="file"]');
                            if (fileInput) {
                                fileInput.files = dt.files;
                                fileInput.dispatchEvent(new Event('change', { bubbles: true }));
                            } else {
                                // Paste event works directly on both Gemini rich-textarea & ChatGPT ProseMirror!
                                const pasteEvent = new ClipboardEvent('paste', {
                                    bubbles: true,
                                    cancelable: true,
                                    clipboardData: dt
                                });
                                editor.dispatchEvent(pasteEvent);
                            }
                            await sleep(1800);
                        } catch (imgErr) {
                            // OCR text is already embedded in promptText as backup
                        }
                    }

                    // Step 2: Insert prompt text cleanly
                    editor.focus();
                    if (editor.tagName === 'TEXTAREA') {
                        const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value')?.set;
                        if (nativeSetter) {
                            nativeSetter.call(editor, promptText);
                        } else {
                            editor.value = promptText;
                        }
                        editor.dispatchEvent(new Event('input', { bubbles: true }));
                    } else {
                        document.execCommand('selectAll', false, null);
                        document.execCommand('insertText', false, promptText);
                        if (!(editor.innerText || '').trim()) {
                            editor.innerText = promptText;
                            editor.dispatchEvent(new InputEvent('input', { bubbles: true, data: promptText, inputType: 'insertText' }));
                        }
                    }

                    await sleep(600);

                    // Step 3: Click Send button (or press Enter)
                    let sendBtn = null;
                    if (isGemini) {
                        sendBtn = document.querySelector('button.send-button')
                            || document.querySelector('button[aria-label*="Send"]')
                            || document.querySelector('button[aria-label*="إرسال"]')
                            || document.querySelector('div.send-button-container button');
                    } else {
                        sendBtn = document.querySelector('button[data-testid="send-button"]')
                            || document.querySelector('button[aria-label*="Send"]')
                            || document.querySelector('button[aria-label*="إرسال"]');
                    }

                    if (sendBtn && !sendBtn.disabled) {
                        sendBtn.click();
                    } else {
                        editor.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                    }

                    // Step 4: Poll for new assistant response & wait until streaming stabilizes
                    let stableTicks = 0;
                    let lastCandidate = '';

                    for (let tick = 0; tick < 95; tick++) {
                        await sleep(700);
                        const nodes = getResponses();
                        if (nodes.length === 0) continue;

                        const latestNode = nodes[nodes.length - 1];
                        const currentText = (latestNode.innerText || '').trim();

                        const isNewResponse = (nodes.length > baselineCount) || (currentText && currentText !== baselineLastText);
                        if (!isNewResponse || !currentText) continue;

                        // Check if still actively streaming
                        const isGenerating = isGemini
                            ? Boolean(document.querySelector('button[aria-label*="Stop"], button[aria-label*="إيقاف"]'))
                            : Boolean(document.querySelector('button[data-testid="stop-button"], button[aria-label*="Stop"]'));

                        if (currentText === lastCandidate && !isGenerating) {
                            stableTicks++;
                            if (stableTicks >= 2) {
                                WhatsAIWebDriver.onAnswerReady(currentText);
                                return;
                            }
                        } else {
                            lastCandidate = currentText;
                            stableTicks = 0;
                        }
                    }

                    if (lastCandidate) {
                        WhatsAIWebDriver.onAnswerReady(lastCandidate);
                    } else {
                        WhatsAIWebDriver.onSessionError('انتهت مهلة انتظار الرد من الموقع — تأكد من أن حسابك مسجل الدخول.');
                    }
                } catch (e) {
                    WhatsAIWebDriver.onSessionError('خطأ جلسة الويب: ' + (e && e.message ? e.message : String(e)));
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
