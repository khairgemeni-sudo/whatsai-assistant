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
 * Multi-Answer Draggable Floating Bubble Overlay (v2.8):
 * - Handles multiple simultaneous incoming photos cleanly!
 * - Tracks `inFlightCount` so while Photo 2 & 3 are being solved, Photo 1's answer stays visible!
 * - Keeps a navigable stack of answers (`1/3`, `2/3`, `3/3`) with ◀ / ▶ switching and 1-tap Copy.
 */
class FloatingBubbleService : Service() {

    private data class BubbleAnswerItem(
        val sender: String,
        val answer: String
    )

    private var windowManager: WindowManager? = null
    private var rootContainer: LinearLayout? = null
    private var bubbleBadgeView: TextView? = null
    private var expandedCardView: LinearLayout? = null
    private var titleTextView: TextView? = null
    private var answerBodyView: TextView? = null
    private var prevBtnView: TextView? = null
    private var nextBtnView: TextView? = null

    private val answerStack = mutableListOf<BubbleAnswerItem>()
    private var currentIndex: Int = -1
    private var inFlightCount: Int = 0
    private var isCardExpanded: Boolean = true

    companion object {
        private const val ACTION_LOADING = "com.whatsai.assistant.overlay.LOADING"
        private const val ACTION_LOADING_DONE_EMPTY = "com.whatsai.assistant.overlay.LOADING_DONE_EMPTY"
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

        fun notifyLoadingFinishedWithoutAnswer(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(
                Intent(context, FloatingBubbleService::class.java).apply {
                    action = ACTION_LOADING_DONE_EMPTY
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
                answerStack.clear()
                currentIndex = -1
                inFlightCount = 0
                removeOverlay()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_LOADING -> {
                ensureOverlayAttached()
                inFlightCount++
                val sender = intent.getStringExtra(EXTRA_SENDER) ?: "واتساب"
                if (answerStack.isEmpty()) {
                    titleTextView?.text = "⏳ جاري تحليل ($inFlightCount) صورة ($sender)..."
                    answerBodyView?.text = "يتم استخراج النص وقراءة جميع الأسئلة بالذكاء الاصطناعي..."
                    setExpanded(false)
                }
                refreshBadgeAndNav()
            }

            ACTION_LOADING_DONE_EMPTY -> {
                inFlightCount = (inFlightCount - 1).coerceAtLeast(0)
                if (answerStack.isEmpty() && inFlightCount == 0) {
                    removeOverlay()
                    stopSelf()
                    return START_NOT_STICKY
                }
                refreshBadgeAndNav()
            }

            ACTION_SHOW_ANSWER -> {
                ensureOverlayAttached()
                inFlightCount = (inFlightCount - 1).coerceAtLeast(0)
                val sender = intent.getStringExtra(EXTRA_SENDER) ?: "واتساب"
                val answer = intent.getStringExtra(EXTRA_ANSWER).orEmpty()

                answerStack.add(BubbleAnswerItem(sender = sender, answer = answer))
                if (answerStack.size > 15) {
                    answerStack.removeAt(0)
                }
                currentIndex = answerStack.lastIndex
                renderCurrentAnswer()
                setExpanded(true)
            }
        }
        return START_NOT_STICKY
    }

    private fun renderCurrentAnswer() {
        val item = answerStack.getOrNull(currentIndex) ?: return
        val total = answerStack.size
        val indexBadge = if (total > 1) " (${currentIndex + 1}/$total)" else ""
        val loadingSuffix = if (inFlightCount > 0) " • ⏳ +$inFlightCount" else ""
        titleTextView?.text = "💡 إجابة$indexBadge • ${item.sender}$loadingSuffix"
        answerBodyView?.text = item.answer
        answerBodyView?.scrollTo(0, 0)
        refreshBadgeAndNav()
    }

    private fun refreshBadgeAndNav() {
        val total = answerStack.size
        bubbleBadgeView?.text = when {
            inFlightCount > 0 && total > 0 -> "💡 $total • ⏳ $inFlightCount"
            inFlightCount > 1 -> "⏳ $inFlightCount صور"
            inFlightCount == 1 -> "⏳ AI"
            total > 1 -> "💡 $total إجابات"
            else -> "💡 AI"
        }

        val showNav = total > 1
        prevBtnView?.visibility = if (showNav) View.VISIBLE else View.GONE
        nextBtnView?.visibility = if (showNav) View.VISIBLE else View.GONE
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

        // 1. Sculpted Periwinkle-Indigo Pill Floating Badge
        val badge = TextView(this).apply {
            text = "✨ WhatsAI"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(11), dp(18), dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#5D6BFF"), Color.parseColor("#232952"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setStroke(dp(2), Color.parseColor("#838FFF"))
            }
            elevation = dp(14).toFloat()
        }

        // 2. Glowing Midnight Indigo Answer Card right over WhatsApp
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F7232952"), Color.parseColor("#F7141833"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(26).toFloat()
                setStroke(dp(2), Color.parseColor("#6B78FF"))
            }
            elevation = dp(16).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(325), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }

        val title = TextView(this).apply {
            text = "✨ الإجابة الذكية الفورية"
            setTextColor(Color.parseColor("#838FFF"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }

        val body = TextView(this).apply {
            setTextColor(Color.parseColor("#F6F8FF"))
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1.08f)
            maxLines = 14
            movementMethod = ScrollingMovementMethod()
            setPadding(0, dp(10), 0, dp(14))
        }

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val prevBtn = createActionChip("◀", "#283063", "#E5E9F8") {
            if (answerStack.isNotEmpty() && currentIndex > 0) {
                currentIndex--
                renderCurrentAnswer()
            }
        }.apply { visibility = View.GONE }

        val nextBtn = createActionChip("▶", "#283063", "#E5E9F8") {
            if (answerStack.isNotEmpty() && currentIndex < answerStack.lastIndex) {
                currentIndex++
                renderCurrentAnswer()
            }
        }.apply { visibility = View.GONE }

        val copyBtn = createActionChip("📋 نسخ", "#5D6BFF", "#FFFFFF") {
            val currentText = answerStack.getOrNull(currentIndex)?.answer.orEmpty()
            if (currentText.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("WhatsAI Answer", currentText))
                Toast.makeText(this, "تم نسخ الإجابة للصقها في واتساب", Toast.LENGTH_SHORT).show()
            }
        }

        val minimizeBtn = createActionChip("تصغير", "#283063", "#E5E9F8") {
            setExpanded(false)
        }

        val closeBtn = createActionChip("✕", "#3B1D36", "#FDA4AF") {
            answerStack.clear()
            currentIndex = -1
            inFlightCount = 0
            removeOverlay()
            stopSelf()
        }

        actionsRow.addView(closeBtn)
        actionsRow.addView(minimizeBtn)
        actionsRow.addView(prevBtn)
        actionsRow.addView(nextBtn)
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
        prevBtnView = prevBtn
        nextBtnView = nextBtn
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
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(5)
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
        rootContainer?.let {
            runCatching { windowManager?.removeView(it) }
        }
        rootContainer = null
        bubbleBadgeView = null
        expandedCardView = null
        titleTextView = null
        answerBodyView = null
        prevBtnView = null
        nextBtnView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
