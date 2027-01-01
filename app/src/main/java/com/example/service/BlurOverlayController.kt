package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.example.model.BlurStyle
import com.example.model.DetectedTarget
import com.example.model.MaskTintColor
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * System-wide touch-safe blur overlay controller.
 *
 * Key real-device fixes for Android 12–17 (including Xiaomi MIUI/HyperOS, Oppo, Vivo, Samsung):
 * 1. NO permanent full-screen MATCH_PARENT overlay window! Each active blur target gets its own
 *    tightly-sized overlay window so untouched screen areas have zero window covering them.
 * 2. Every blur/NSFW mask window sets:
 *    FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_NOT_TOUCH_MODAL |
 *    FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED
 *    AND WindowManager.LayoutParams.alpha = 0.78f (strictly below Android 12+'s 0.80f
 *    MaximumObscuringOpacityForTouch) so scrolling, tapping, and clicking ALWAYS pass through!
 * 3. GPU hardware rendering only (removed slow software BlurMaskFilter layer that caused freezes).
 * 4. All WindowManager operations run strictly on the Main Looper Handler.
 */
class BlurOverlayController(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStopRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val targetWindows = ArrayList<OverlaySlot>(MAX_TARGET_SLOTS)
    private var nsfwSlot: OverlaySlot? = null
    private var pillView: QuickPillView? = null
    private var pillAttached = false
    private var isStarted = false
    private var temporarilyHidden = false

    private var lastTargets: List<DetectedTarget> = emptyList()
    private var lastStyle: BlurStyle = BlurStyle.FROSTED
    private var lastTint: MaskTintColor = MaskTintColor.FROST_MIST
    private var lastIntensity: Float = 0.85f
    private var lastShowDot: Boolean = true
    private var lastPaused: Boolean = false
    private var lastNsfwActive: Boolean = false
    private var lastNsfwScore: Float = 0f

    private class OverlaySlot(
        val view: MaskView,
        val params: WindowManager.LayoutParams,
        var attached: Boolean = false
    )

    fun show(showFloatingPill: Boolean) {
        mainHandler.post {
            isStarted = true
            setFloatingPillVisibleInternal(showFloatingPill)
        }
    }

    fun setFloatingPillVisible(visible: Boolean) {
        mainHandler.post {
            setFloatingPillVisibleInternal(visible)
        }
    }

    fun setTemporarilyHidden(hidden: Boolean) {
        mainHandler.post {
            if (temporarilyHidden == hidden) return@post
            temporarilyHidden = hidden
            if (hidden) {
                hideAllMasksInternal()
            } else {
                applyStateInternal()
            }
        }
    }

    fun updateTargets(
        targets: List<DetectedTarget>,
        style: BlurStyle,
        maskTint: MaskTintColor = MaskTintColor.FROST_MIST,
        intensity: Float,
        showIndicatorDot: Boolean,
        isPaused: Boolean,
        nsfwShieldActive: Boolean = false,
        nsfwScore: Float = 0f
    ) {
        mainHandler.post {
            lastTargets = targets.filter { it.shouldBlur }.take(MAX_TARGET_SLOTS)
            lastStyle = style
            lastTint = maskTint
            lastIntensity = intensity
            lastShowDot = showIndicatorDot
            lastPaused = isPaused
            lastNsfwActive = nsfwShieldActive
            lastNsfwScore = nsfwScore
            applyStateInternal()
        }
    }

    fun clearTargets() {
        mainHandler.post {
            lastTargets = emptyList()
            lastNsfwActive = false
            lastNsfwScore = 0f
            applyStateInternal()
        }
    }

    fun hideAll() {
        mainHandler.post {
            isStarted = false
            lastTargets = emptyList()
            lastNsfwActive = false
            temporarilyHidden = false
            removePillInternal()
            hideAllMasksInternal()
            targetWindows.clear()
            nsfwSlot = null
        }
    }

    private fun applyStateInternal() {
        pillView?.setPaused(lastPaused, lastTargets.size + if (lastNsfwActive) 1 else 0)

        if (!isStarted || lastPaused || temporarilyHidden) {
            hideAllMasksInternal()
            return
        }

        val metrics = getRealScreenSize()
        val sw = metrics.first.coerceAtLeast(1)
        val sh = metrics.second.coerceAtLeast(1)

        if (lastNsfwActive) {
            // Hide individual boxes and display a single touch-pass-through NSFW shield
            for (slot in targetWindows) {
                detachSlot(slot)
            }
            val slot = nsfwSlot ?: createMaskSlot(sw, sh).also { nsfwSlot = it }
            slot.params.x = 0
            slot.params.y = 0
            slot.params.width = sw
            slot.params.height = sh
            // Strictly < 0.80f so Android 12+ lets the user scroll/tap away from an NSFW post!
            slot.params.alpha = SAFE_TOUCH_OPACITY
            slot.view.configure(
                style = lastStyle,
                tint = lastTint,
                intensity = lastIntensity,
                showDot = false,
                isNsfwVeil = true,
                nsfwScore = lastNsfwScore
            )
            attachOrUpdateSlot(slot)
            return
        }

        // Hide NSFW veil if inactive
        nsfwSlot?.let { detachSlot(it) }

        if (lastTargets.isEmpty()) {
            for (slot in targetWindows) {
                detachSlot(slot)
            }
            return
        }

        // Ensure enough pooled slots
        while (targetWindows.size < lastTargets.size) {
            targetWindows.add(createMaskSlot(100, 100))
        }

        // Position & size each window tightly to its exact face/body rectangle
        for (i in targetWindows.indices) {
            val slot = targetWindows[i]
            if (i >= lastTargets.size) {
                detachSlot(slot)
                continue
            }
            val target = lastTargets[i]
            val rect = if (target.normalized) {
                RectF(
                    target.shieldBounds.left * sw,
                    target.shieldBounds.top * sh,
                    target.shieldBounds.right * sw,
                    target.shieldBounds.bottom * sh
                )
            } else {
                RectF(target.shieldBounds)
            }

            val left = rect.left.roundToInt().coerceIn(0, sw - 2)
            val top = rect.top.roundToInt().coerceIn(0, sh - 2)
            val right = rect.right.roundToInt().coerceIn(left + 2, sw)
            val bottom = rect.bottom.roundToInt().coerceIn(top + 2, sh)
            val w = (right - left).coerceAtLeast(16)
            val h = (bottom - top).coerceAtLeast(16)

            slot.params.x = left
            slot.params.y = top
            slot.params.width = w
            slot.params.height = h
            // Strictly < 0.80f for Android 12+ Untrusted Touch Pass-Through
            slot.params.alpha = SAFE_TOUCH_OPACITY
            slot.view.configure(
                style = lastStyle,
                tint = lastTint,
                intensity = lastIntensity,
                showDot = lastShowDot,
                isNsfwVeil = false,
                nsfwScore = 0f
            )
            attachOrUpdateSlot(slot)
        }
    }

    private fun hideAllMasksInternal() {
        nsfwSlot?.let { detachSlot(it) }
        for (slot in targetWindows) {
            detachSlot(slot)
        }
    }

    private fun createMaskSlot(widthPx: Int, heightPx: Int): OverlaySlot {
        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = SAFE_TOUCH_OPACITY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return OverlaySlot(view = MaskView(context), params = params, attached = false)
    }

    private fun attachOrUpdateSlot(slot: OverlaySlot) {
        try {
            if (!slot.attached) {
                windowManager.addView(slot.view, slot.params)
                slot.attached = true
            } else {
                windowManager.updateViewLayout(slot.view, slot.params)
            }
            slot.view.invalidate()
        } catch (_: Throwable) {
        }
    }

    private fun detachSlot(slot: OverlaySlot) {
        if (!slot.attached) return
        try {
            windowManager.removeView(slot.view)
        } catch (_: Throwable) {
        }
        slot.attached = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setFloatingPillVisibleInternal(visible: Boolean) {
        if (!visible) {
            removePillInternal()
            return
        }
        if (pillAttached) return

        val density = context.resources.displayMetrics.density
        val sizePx = (48 * density).toInt()
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (12 * density).toInt()
            y = (160 * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = QuickPillView(context).apply {
            var initialX = 0
            var initialY = 0
            var downX = 0f
            var downY = 0f
            var moved = false
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        downX = event.rawX
                        downY = event.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (downX - event.rawX).toInt()
                        val dy = (event.rawY - downY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) moved = true
                        params.x = (initialX + dx).coerceAtLeast(0)
                        params.y = (initialY + dy).coerceAtLeast(0)
                        if (pillAttached) {
                            try {
                                windowManager.updateViewLayout(this, params)
                            } catch (_: Throwable) {
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            val holdMs = event.eventTime - event.downTime
                            if (holdMs > 700L) onStopRequested() else onTogglePause()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        moved = false
                        false
                    }
                    else -> false
                }
            }
        }
        try {
            windowManager.addView(view, params)
            pillView = view
            pillAttached = true
        } catch (_: Throwable) {
        }
    }

    private fun removePillInternal() {
        if (pillAttached && pillView != null) {
            try {
                windowManager.removeView(pillView)
            } catch (_: Throwable) {
            }
            pillView = null
            pillAttached = false
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            val displayManager = context.getSystemService(DisplayManager::class.java)
            @Suppress("DEPRECATION")
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    /**
     * Lightweight GPU-accelerated single-target mask view.
     * Sized strictly to one blurred box (or the NSFW veil when triggered).
     */
    private class MaskView(context: Context) : View(context) {
        private var style: BlurStyle = BlurStyle.FROSTED
        private var tintColor: Int = Color.parseColor("#D2E4EB")
        private var intensity: Float = 0.85f
        private var showDot: Boolean = true
        private var isNsfwVeil: Boolean = false
        private var nsfwScore: Float = 0f

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2DD4BF")
            this.style = Paint.Style.FILL
        }
        private val nsfwTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FB7185")
            textSize = 40f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()

        fun configure(
            style: BlurStyle,
            tint: MaskTintColor,
            intensity: Float,
            showDot: Boolean,
            isNsfwVeil: Boolean,
            nsfwScore: Float
        ) {
            this.style = style
            this.tintColor = tint.argbHex.toInt()
            this.intensity = intensity
            this.showDot = showDot
            this.isNsfwVeil = isNsfwVeil
            this.nsfwScore = nsfwScore
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val vw = width.toFloat()
            val vh = height.toFloat()
            if (vw <= 0f || vh <= 0f) return

            val tr = Color.red(tintColor)
            val tg = Color.green(tintColor)
            val tb = Color.blue(tintColor)

            if (isNsfwVeil) {
                fillPaint.color = Color.argb(255, (tr / 4) + 8, (tg / 4) + 10, (tb / 4) + 14)
                canvas.drawRect(0f, 0f, vw, vh, fillPaint)
                strokePaint.color = Color.argb(180, 251, 113, 133)
                rect.set(vw * 0.10f, vh * 0.42f, vw * 0.90f, vh * 0.58f)
                fillPaint.color = Color.argb(255, 18, 24, 34)
                canvas.drawRoundRect(rect, 32f, 32f, fillPaint)
                canvas.drawRoundRect(rect, 32f, 32f, strokePaint)
                val label = "NSFW SHIELD • ${(nsfwScore * 100).toInt()}%"
                canvas.drawText(label, rect.centerX(), rect.centerY() - 10f, nsfwTextPaint)
                canvas.drawText("Scroll away to continue", rect.centerX(), rect.centerY() + 34f, hintTextPaint)
                return
            }

            rect.set(0f, 0f, vw, vh)
            val radius = min(vw, vh) * 0.22f

            when (style) {
                BlurStyle.FROSTED -> {
                    val alpha = (210 + intensity * 45).toInt().coerceIn(210, 255)
                    fillPaint.color = Color.argb(alpha, tr, tg, tb)
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    strokePaint.color = Color.argb(125, 45, 212, 191)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                }

                BlurStyle.MOSAIC -> {
                    val cells = (8 - (intensity * 4)).toInt().coerceIn(4, 8)
                    val cw = vw / cells
                    val ch = vh / cells
                    for (r in 0 until cells) {
                        for (c in 0 until cells) {
                            val delta = ((r * 17 + c * 31) % 42) - 21
                            gridPaint.color = Color.rgb(
                                (tr + delta).coerceIn(0, 255),
                                (tg + delta).coerceIn(0, 255),
                                (tb + delta).coerceIn(0, 255)
                            )
                            canvas.drawRect(c * cw, r * ch, (c + 1) * cw + 1f, (r + 1) * ch + 1f, gridPaint)
                        }
                    }
                    strokePaint.color = Color.argb(125, 45, 212, 191)
                    canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                }

                BlurStyle.SOLID -> {
                    fillPaint.color = Color.rgb(tr, tg, tb)
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    strokePaint.color = Color.argb(160, 45, 212, 191)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                }

                BlurStyle.DARK_VEIL -> {
                    fillPaint.color = Color.rgb(tr / 2, tg / 2, tb / 2)
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                }
            }

            if (showDot) {
                val dr = min(vw, vh).coerceAtLeast(40f) * 0.032f
                canvas.drawCircle(vw - dr * 2.5f, dr * 2.5f, dr.coerceIn(5f, 10f), dotPaint)
            }
        }
    }

    private class QuickPillView(context: Context) : View(context) {
        private var paused: Boolean = false
        private var count: Int = 0
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setPaused(isPaused: Boolean, blurredCount: Int) {
            if (paused != isPaused || count != blurredCount) {
                paused = isPaused
                count = blurredCount
                postInvalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = min(cx, cy) - 4f

            bgPaint.color = Color.argb(232, 11, 17, 23)
            canvas.drawCircle(cx, cy, r, bgPaint)

            ringPaint.color = when {
                paused -> Color.parseColor("#F59E0B")
                count > 0 -> Color.parseColor("#2DD4BF")
                else -> Color.parseColor("#38BDF8")
            }
            canvas.drawCircle(cx, cy, r - 2f, ringPaint)

            corePaint.color = ringPaint.color
            if (paused) {
                val barW = r * 0.16f
                val barH = r * 0.48f
                canvas.drawRoundRect(cx - barW * 1.6f, cy - barH / 2, cx - barW * 0.6f, cy + barH / 2, 4f, 4f, corePaint)
                canvas.drawRoundRect(cx + barW * 0.6f, cy - barH / 2, cx + barW * 1.6f, cy + barH / 2, 4f, 4f, corePaint)
            } else {
                canvas.drawCircle(cx, cy, r * 0.30f, corePaint)
            }
        }
    }

    companion object {
        private const val MAX_TARGET_SLOTS = 6
        // Strictly < 0.80f (Android 12+ MaximumObscuringOpacityForTouch) so touches ALWAYS pass through!
        private const val SAFE_TOUCH_OPACITY = 0.78f
    }
}
