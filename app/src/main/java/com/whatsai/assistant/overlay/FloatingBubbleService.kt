package com.whatsai.assistant.overlay

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * Draggable Floating Bubble Overlay (فقاعة عائمة ذكية فوق واتساب):
 * - Appears right on top of WhatsApp as soon as an image question is detected.
 * - Can be dragged anywhere on the screen, collapsed into a compact emerald AI badge,
 *   expanded to read the full AI answer, copied with 1 tap, or dismissed immediately.
 */
class FloatingBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var rootContainer: LinearLayout? = null
    private var bubbleBadgeView: TextView? = null
    private var expandedCardView: LinearLayout? = null
    private var titleTextView: TextView? = null
    private var answerBodyView: TextView? = null
    private var latestAnswer: String = ""
    private var isCardExpanded: Boolean = true

    companion object {
        private const val ACTION_LOADING = "com.whatsai.assistant.overlay.LOADING"
        private const val ACTION_SHOW_ANSWER = "com.whatsai.assistant.overlay.SHOW_ANSWER"
        private const val ACTION_HIDE = "com.whatsai.assistant.overlay.HIDE"

        private const val EXTRA_SENDER = "extra_sender"
        private const val EXTRA_ANSWER = "extra_answer"

        fun showLoading(context: Context, sender: String) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(
                Intent(context, FloatingBubbleService::class.java).apply {
                    action = ACTION_LOADING
                    putExtra(EXTRA_SENDER, sender)
                }
            )
        }

        fun showAnswer(context: Context, sender: String, answer: String) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(
                Intent(context, FloatingBubbleService::class.java).apply {
                    action = ACTION_SHOW_ANSWER
                    putExtra(EXTRA_SENDER, sender)
                    putExtra(EXTRA_ANSWER, answer)
                }
            )
        }

        fun hide(context: Context) {
            context.startService(
                Intent(context, FloatingBubbleService::class.java).apply {
                    action = ACTION_HIDE
                }
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlay()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_LOADING -> {
                ensureOverlayAttached()
                val sender = intent.getStringExtra(EXTRA_SENDER) ?: "واتساب"
                latestAnswer = ""
                titleTextView?.text = "⏳ جاري تحليل صورة ($sender)..."
                answerBodyView?.text = "يتم استخراج النص واستنتاج الإجابة بالذكاء الاصطناعي..."
                setExpanded(false)
                bubbleBadgeView?.text = "⏳ AI"
            }

            ACTION_SHOW_ANSWER -> {
                ensureOverlayAttached()
                val sender = intent.getStringExtra(EXTRA_SENDER) ?: "واتساب"
                val answer = intent.getStringExtra(EXTRA_ANSWER).orEmpty()
                latestAnswer = answer
                titleTextView?.text = "💡 إجابة الذكاء الاصطناعي ($sender)"
                answerBodyView?.text = answer
                bubbleBadgeView?.text = "💡 AI"
                setExpanded(true)
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureOverlayAttached() {
        if (rootContainer != null) return

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(16)
            y = dp(140)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        // 1. Modern Gradient Pill Floating Badge
        val badge = TextView(this).apply {
            text = "✨ WhatsAI"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(11), dp(18), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#059669"), Color.parseColor("#0891B2"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setStroke(dp(2), Color.parseColor("#34D399"))
            }
            elevation = dp(12).toFloat()
        }

        // 2. Royal Midnight Glass Answer Card right over WhatsApp
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F5101924"), Color.parseColor("#F5070D14"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#34D399"))
            }
            elevation = dp(14).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(320), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        val title = TextView(this).apply {
            text = "✨ الإجابة الذكية الفورية"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
        }

        val body = TextView(this).apply {
            setTextColor(Color.parseColor("#F1F5F9"))
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1.08f)
            maxLines = 12
            movementMethod = ScrollingMovementMethod()
            setPadding(0, dp(10), 0, dp(14))
        }

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val copyBtn = createActionChip("📋 نسخ الحل", "#10B981", "#022C22") {
            if (latestAnswer.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("WhatsAI Answer", latestAnswer))
                Toast.makeText(this, "تم نسخ الحل للصقه في واتساب", Toast.LENGTH_SHORT).show()
            }
        }

        val shareOfficialBtn = createActionChip("↗ تطبيق رسمي", "#1E293B", "#38BDF8") {
            if (latestAnswer.isNotBlank()) {
                val preferGem = !com.whatsai.assistant.ai.NativeAiAppBridge.isAppInstalled(
                    this,
                    com.whatsai.assistant.ai.NativeAiAppBridge.CHATGPT_APP_PKG
                ) || com.whatsai.assistant.ai.NativeAiAppBridge.isAppInstalled(
                    this,
                    com.whatsai.assistant.ai.NativeAiAppBridge.GEMINI_APP_PKG
                )
                com.whatsai.assistant.ai.NativeAiAppBridge.shareTextToOfficialApp(
                    context = this,
                    preferGemini = preferGem,
                    text = latestAnswer
                )
            }
        }

        val minimizeBtn = createActionChip("تصغير", "#182433", "#E2E8F0") {
            setExpanded(false)
        }

        val closeBtn = createActionChip("✕", "#3A1520", "#FDA4AF") {
            removeOverlay()
            stopSelf()
        }

        actionsRow.addView(closeBtn)
        actionsRow.addView(minimizeBtn)
        actionsRow.addView(shareOfficialBtn)
        actionsRow.addView(copyBtn)

        card.addView(title)
        card.addView(body)
        card.addView(actionsRow)

        container.addView(badge)
        container.addView(card)

        attachDragAndTapListener(badge, params)

        wm.addView(container, params)

        rootContainer = container
        bubbleBadgeView = badge
        expandedCardView = card
        titleTextView = title
        answerBodyView = body
    }

    private fun createActionChip(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragAndTapListener(dragHandle: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchX - event.rawX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                        moved = true
                    }
                    params.x = (initialX + dx).coerceAtLeast(0)
                    params.y = (initialY + dy).coerceAtLeast(0)
                    rootContainer?.let { windowManager?.updateViewLayout(it, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        setExpanded(!isCardExpanded)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun setExpanded(expanded: Boolean) {
        isCardExpanded = expanded
        expandedCardView?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun removeOverlay() {
        rootContainer?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        rootContainer = null
        bubbleBadgeView = null
        expandedCardView = null
        titleTextView = null
        answerBodyView = null
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
