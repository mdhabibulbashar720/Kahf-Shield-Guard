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
 * System-wide touch-safe & ultra-deep blur overlay controller.
 *
 * Key real-device guarantees:
 * 1. Android 12+ (API 31+) with Cross-Window Blur enabled:
 *    Combines real hardware SurfaceFlinger Gaussian blur (FLAG_BLUR_BEHIND + blurBehindRadius 120–220px)
 *    with thick solid-pigment masks at alpha = 0.79f (< 0.80f MaximumObscuringOpacityForTouch) ->
 *    ZERO recognizable detail underneath AND 100% native touch/scroll/click/tap pass-through!
 * 2. Android 12+ with Cross-Window Blur disabled:
 *    Face/body boxes render 100% OPAQUE (alpha = 1.0f) strictly inside each target box (all untouched
 *    screen areas remain 100% touchable/scrollable!). NSFW Full Shield covers top 84% solidly opaque
 *    (alpha = 1.0f) + bottom 16% touch-pass-through scroll strip (alpha = 0.78f) so nudity is hidden
 *    while scrolling away always works!
 * 3. Android < 12 (API 24–30):
 *    100% opaque (alpha = 1.0f) with FLAG_NOT_TOUCHABLE -> zero bleed-through & full pass-through.
 * 4. All WindowManager operations run strictly on the Main Looper Handler using GPU rendering only.
 */
class BlurOverlayController(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStopRequested: () -> Unit,
    private val onForceRescan: () -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val targetWindows = ArrayList<OverlaySlot>(MAX_TARGET_SLOTS)
    private var nsfwSlot: OverlaySlot? = null
    private var nsfwScrollStripSlot: OverlaySlot? = null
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
            nsfwScrollStripSlot = null
        }
    }

    private fun isCrossWindowBlurSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            try {
                windowManager.isCrossWindowBlurEnabled
            } catch (_: Throwable) {
                false
            }
    }

    private fun applyBlurParams(params: WindowManager.LayoutParams, useRealBlurBehind: Boolean, blurRadiusPx: Int, alpha: Float) {
        params.alpha = alpha
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (useRealBlurBehind) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                params.blurBehindRadius = blurRadiusPx.coerceIn(80, 240)
            } else {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                params.blurBehindRadius = 0
            }
        }
    }

    private fun applyStateInternal() {
        pillView?.setState(lastPaused, lastTargets.size + if (lastNsfwActive) 1 else 0, lastNsfwActive)

        if (!isStarted || lastPaused || temporarilyHidden) {
            hideAllMasksInternal()
            return
        }

        val metrics = getRealScreenSize()
        val sw = metrics.first.coerceAtLeast(1)
        val sh = metrics.second.coerceAtLeast(1)
        val gpuBlurAvailable = isCrossWindowBlurSupported()
        val deepBlurRadius = (125f + lastIntensity.coerceIn(0.3f, 1f) * 105f).roundToInt()

        if (lastNsfwActive) {
            for (slot in targetWindows) detachSlot(slot)

            if (gpuBlurAvailable || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                // Full-screen GPU-blurred deep veil (API 31+: 230px real blur + 0.79f alpha -> 0% detail, 100% scroll!)
                // Or API < 31: 1.0f solid opaque + touch pass-through!
                nsfwScrollStripSlot?.let { detachSlot(it) }
                val slot = nsfwSlot ?: createMaskSlot(sw, sh).also { nsfwSlot = it }
                slot.params.x = 0
                slot.params.y = 0
                slot.params.width = sw
                slot.params.height = sh
                val alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SAFE_TOUCH_OPACITY else 1.0f
                applyBlurParams(slot.params, gpuBlurAvailable, deepBlurRadius.coerceAtLeast(190), alpha)
                slot.view.configure(
                    style = lastStyle,
                    tint = lastTint,
                    intensity = 1.0f,
                    showDot = false,
                    isNsfwVeil = true,
                    isScrollStrip = false,
                    nsfwScore = lastNsfwScore
                )
                attachOrUpdateSlot(slot)
            } else {
                // API 31+ with GPU cross-window blur turned OFF by OEM/battery saver:
                // Cover top 84% completely OPAQUE (1.0f = zero nudity visible!) + bottom 16% touch-safe scroll strip (0.78f).
                val topH = (sh * 0.84f).roundToInt().coerceAtLeast(100)
                val stripH = (sh - topH).coerceAtLeast(80)

                val mainSlot = nsfwSlot ?: createMaskSlot(sw, topH).also { nsfwSlot = it }
                mainSlot.params.x = 0
                mainSlot.params.y = 0
                mainSlot.params.width = sw
                mainSlot.params.height = topH
                applyBlurParams(mainSlot.params, false, 0, 1.0f)
                mainSlot.view.configure(
                    style = BlurStyle.SOLID,
                    tint = lastTint,
                    intensity = 1.0f,
                    showDot = false,
                    isNsfwVeil = true,
                    isScrollStrip = false,
                    nsfwScore = lastNsfwScore
                )
                attachOrUpdateSlot(mainSlot)

                val stripSlot = nsfwScrollStripSlot ?: createMaskSlot(sw, stripH).also { nsfwScrollStripSlot = it }
                stripSlot.params.x = 0
                stripSlot.params.y = topH
                stripSlot.params.width = sw
                stripSlot.params.height = stripH
                applyBlurParams(stripSlot.params, false, 0, SAFE_TOUCH_OPACITY)
                stripSlot.view.configure(
                    style = BlurStyle.DARK_VEIL,
                    tint = lastTint,
                    intensity = 1.0f,
                    showDot = false,
                    isNsfwVeil = false,
                    isScrollStrip = true,
                    nsfwScore = lastNsfwScore
                )
                attachOrUpdateSlot(stripSlot)
            }
            return
        }

        // Hide NSFW veil if inactive
        nsfwSlot?.let { detachSlot(it) }
        nsfwScrollStripSlot?.let { detachSlot(it) }

        if (lastTargets.isEmpty()) {
            for (slot in targetWindows) detachSlot(slot)
            return
        }

        while (targetWindows.size < lastTargets.size) {
            targetWindows.add(createMaskSlot(100, 100))
        }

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
            val w = (right - left).coerceAtLeast(24)
            val h = (bottom - top).coerceAtLeast(24)

            slot.params.x = left
            slot.params.y = top
            slot.params.width = w
            slot.params.height = h

            // Deep hiding strategy:
            // - API 31+ with GPU blur enabled: 125–230px REAL Gaussian blur + 0.79f alpha -> 0% detail + 100% scroll!
            // - API < 31 OR no GPU blur: 1.0f solid opaque inside strictly the face/body box -> 0% detail!
            //   (Untouched screen outside the box stays 100% natively touchable/scrollable!)
            val alpha = if (gpuBlurAvailable) SAFE_TOUCH_OPACITY else 1.0f
            applyBlurParams(slot.params, gpuBlurAvailable, deepBlurRadius, alpha)

            slot.view.configure(
                style = lastStyle,
                tint = lastTint,
                intensity = lastIntensity,
                showDot = lastShowDot,
                isNsfwVeil = false,
                isScrollStrip = false,
                nsfwScore = 0f
            )
            attachOrUpdateSlot(slot)
        }
    }

    private fun hideAllMasksInternal() {
        nsfwSlot?.let { detachSlot(it) }
        nsfwScrollStripSlot?.let { detachSlot(it) }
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
            alpha = 1.0f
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
                            when {
                                holdMs > 700L -> onStopRequested()
                                lastNsfwActive -> onForceRescan()
                                else -> onTogglePause()
                            }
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

    private class MaskView(context: Context) : View(context) {
        private var style: BlurStyle = BlurStyle.FROSTED
        private var tintColor: Int = Color.parseColor("#D2E4EB")
        private var intensity: Float = 0.85f
        private var showDot: Boolean = true
        private var isNsfwVeil: Boolean = false
        private var isScrollStrip: Boolean = false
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
            textSize = 42f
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
            isScrollStrip: Boolean,
            nsfwScore: Float
        ) {
            this.style = style
            this.tintColor = tint.argbHex.toInt()
            this.intensity = intensity
            this.showDot = showDot
            this.isNsfwVeil = isNsfwVeil
            this.isScrollStrip = isScrollStrip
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

            if (isScrollStrip) {
                fillPaint.color = Color.rgb((tr / 5) + 8, (tg / 5) + 10, (tb / 5) + 14)
                canvas.drawRect(0f, 0f, vw, vh, fillPaint)
                canvas.drawText("Swipe up here to scroll past", vw / 2f, vh / 2f + 10f, hintTextPaint)
                return
            }

            if (isNsfwVeil) {
                // Full solid deep pigment — zero nudity leakage
                fillPaint.color = Color.rgb((tr / 5) + 6, (tg / 5) + 8, (tb / 5) + 12)
                canvas.drawRect(0f, 0f, vw, vh, fillPaint)
                strokePaint.color = Color.argb(200, 251, 113, 133)
                rect.set(vw * 0.08f, vh * 0.40f, vw * 0.92f, vh * 0.58f)
                fillPaint.color = Color.rgb(16, 22, 32)
                canvas.drawRoundRect(rect, 34f, 34f, fillPaint)
                canvas.drawRoundRect(rect, 34f, 34f, strokePaint)
                val label = "NSFW SHIELD • ${(nsfwScore * 100).toInt()}%"
                canvas.drawText(label, rect.centerX(), rect.centerY() - 12f, nsfwTextPaint)
                canvas.drawText("Scroll away or tap floating pill to re-scan", rect.centerX(), rect.centerY() + 34f, hintTextPaint)
                return
            }

            rect.set(0f, 0f, vw, vh)
            val radius = min(vw, vh) * 0.20f

            // Always draw 100% opaque pigment inside MaskView so the only transparency is the controlled window alpha
            when (style) {
                BlurStyle.FROSTED -> {
                    // Rich opaque frosted shield (layered with real GPU blur behind on Android 12+)
                    fillPaint.color = Color.rgb(
                        (tr * 0.85f).roundToInt(),
                        (tg * 0.85f).roundToInt(),
                        (tb * 0.85f).roundToInt()
                    )
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    strokePaint.color = Color.argb(145, 45, 212, 191)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                }

                BlurStyle.MOSAIC -> {
                    val cells = (7 - (intensity * 3)).toInt().coerceIn(4, 7)
                    val cw = vw / cells
                    val ch = vh / cells
                    for (r in 0 until cells) {
                        for (c in 0 until cells) {
                            val delta = ((r * 23 + c * 37) % 54) - 27
                            gridPaint.color = Color.rgb(
                                (tr + delta).coerceIn(0, 255),
                                (tg + delta).coerceIn(0, 255),
                                (tb + delta).coerceIn(0, 255)
                            )
                            canvas.drawRect(c * cw, r * ch, (c + 1) * cw + 1f, (r + 1) * ch + 1f, gridPaint)
                        }
                    }
                    strokePaint.color = Color.argb(145, 45, 212, 191)
                    canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                }

                BlurStyle.SOLID -> {
                    fillPaint.color = Color.rgb(tr, tg, tb)
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    strokePaint.color = Color.argb(175, 45, 212, 191)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                }

                BlurStyle.DARK_VEIL -> {
                    fillPaint.color = Color.rgb(tr / 3, tg / 3, tb / 3)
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
        private var nsfwMode: Boolean = false
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun setState(isPaused: Boolean, blurredCount: Int, isNsfwActive: Boolean) {
            if (paused != isPaused || count != blurredCount || nsfwMode != isNsfwActive) {
                paused = isPaused
                count = blurredCount
                nsfwMode = isNsfwActive
                postInvalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = min(cx, cy) - 4f

            bgPaint.color = Color.argb(238, 11, 17, 23)
            canvas.drawCircle(cx, cy, r, bgPaint)

            ringPaint.color = when {
                paused -> Color.parseColor("#F59E0B")
                nsfwMode -> Color.parseColor("#FB7185")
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
        private const val SAFE_TOUCH_OPACITY = 0.79f
    }
}
