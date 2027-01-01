package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.example.model.BlurStyle
import com.example.model.DetectedTarget
import kotlin.math.abs
import kotlin.math.min

/**
 * Manages the system-wide transparent non-touchable blur overlay and optional draggable
 * quick-pause pill rendered over any app when PrivacyGuardService is active.
 */
class BlurOverlayController(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStopRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: BlurOverlayView? = null
    private var pillView: QuickPillView? = null
    private var overlayAttached = false
    private var pillAttached = false

    fun show(showFloatingPill: Boolean) {
        if (!overlayAttached) {
            val view = BlurOverlayView(context)
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            try {
                windowManager.addView(view, params)
                overlayView = view
                overlayAttached = true
            } catch (_: Throwable) {
            }
        }
        setFloatingPillVisible(showFloatingPill)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun setFloatingPillVisible(visible: Boolean) {
        if (!visible) {
            removePill()
            return
        }
        if (pillAttached) return

        val density = context.resources.displayMetrics.density
        val sizePx = (48 * density).toInt()
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (12 * density).toInt()
            y = (140 * density).toInt()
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

    fun updateTargets(
        targets: List<DetectedTarget>,
        style: BlurStyle,
        maskTint: com.example.model.MaskTintColor = com.example.model.MaskTintColor.FROST_MIST,
        intensity: Float,
        showIndicatorDot: Boolean,
        isPaused: Boolean,
        nsfwShieldActive: Boolean = false,
        nsfwScore: Float = 0f
    ) {
        overlayView?.updateState(targets, style, maskTint, intensity, showIndicatorDot, isPaused, nsfwShieldActive, nsfwScore)
        pillView?.setPaused(isPaused, targets.count { it.shouldBlur } + if (nsfwShieldActive) 1 else 0)
    }

    fun clearTargets() {
        overlayView?.updateState(emptyList(), BlurStyle.FROSTED, com.example.model.MaskTintColor.FROST_MIST, 0.85f, true, false, false, 0f)
    }

    fun hideAll() {
        removePill()
        if (overlayAttached && overlayView != null) {
            try {
                windowManager.removeView(overlayView)
            } catch (_: Throwable) {
            }
            overlayView = null
            overlayAttached = false
        }
    }

    private fun removePill() {
        if (pillAttached && pillView != null) {
            try {
                windowManager.removeView(pillView)
            } catch (_: Throwable) {
            }
            pillView = null
            pillAttached = false
        }
    }

    private class BlurOverlayView(context: Context) : View(context) {
        private var targets: List<DetectedTarget> = emptyList()
        private var style: BlurStyle = BlurStyle.FROSTED
        private var tintColor: Int = Color.parseColor("#D2E4EB")
        private var intensity: Float = 0.85f
        private var showDot: Boolean = true
        private var isPaused: Boolean = false
        private var nsfwShieldActive: Boolean = false
        private var nsfwScore: Float = 0f

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
        }
        private val frostEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            maskFilter = BlurMaskFilter(22f, BlurMaskFilter.Blur.NORMAL)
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

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        fun updateState(
            newTargets: List<DetectedTarget>,
            newStyle: BlurStyle,
            newTint: com.example.model.MaskTintColor,
            newIntensity: Float,
            newShowDot: Boolean,
            newPaused: Boolean,
            newNsfwActive: Boolean,
            newNsfwScore: Float
        ) {
            targets = newTargets
            style = newStyle
            tintColor = newTint.argbHex.toInt()
            intensity = newIntensity
            showDot = newShowDot
            isPaused = newPaused
            nsfwShieldActive = newNsfwActive
            nsfwScore = newNsfwScore
            postInvalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (isPaused) return

            val vw = width.toFloat()
            val vh = height.toFloat()
            if (vw <= 0f || vh <= 0f) return

            val tr = Color.red(tintColor)
            val tg = Color.green(tintColor)
            val tb = Color.blue(tintColor)

            if (nsfwShieldActive) {
                fillPaint.color = Color.argb(246, tr / 3 + 6, tg / 3 + 8, tb / 3 + 12)
                canvas.drawRect(0f, 0f, vw, vh, fillPaint)
                strokePaint.color = Color.argb(145, 251, 113, 133)
                val badge = RectF(vw * 0.12f, vh * 0.44f, vw * 0.88f, vh * 0.56f)
                fillPaint.color = Color.argb(255, 20, 26, 36)
                canvas.drawRoundRect(badge, 32f, 32f, fillPaint)
                canvas.drawRoundRect(badge, 32f, 32f, strokePaint)
                val label = "NSFW FULL SHIELD • ${(nsfwScore * 100).toInt()}%"
                val textY = badge.centerY() - (nsfwTextPaint.descent() + nsfwTextPaint.ascent()) / 2f
                canvas.drawText(label, badge.centerX(), textY, nsfwTextPaint)
                return
            }

            if (targets.isEmpty()) return

            for (target in targets) {
                if (!target.shouldBlur) continue
                val rect = if (target.normalized) {
                    RectF(
                        target.shieldBounds.left * vw,
                        target.shieldBounds.top * vh,
                        target.shieldBounds.right * vw,
                        target.shieldBounds.bottom * vh
                    )
                } else {
                    target.shieldBounds
                }
                val radius = min(rect.width(), rect.height()) * 0.24f

                when (style) {
                    BlurStyle.FROSTED -> {
                        val alpha = (202 + intensity * 48).toInt().coerceIn(195, 252)
                        frostEdgePaint.color = Color.argb((alpha * 0.55f).toInt(), tr / 2, tg / 2, tb / 2)
                        canvas.drawRoundRect(rect, radius, radius, frostEdgePaint)
                        fillPaint.color = Color.argb(alpha, tr, tg, tb)
                        canvas.drawRoundRect(rect, radius, radius, fillPaint)
                        strokePaint.color = Color.argb(120, 45, 212, 191)
                        canvas.drawRoundRect(rect, radius, radius, strokePaint)
                    }

                    BlurStyle.MOSAIC -> {
                        val cells = (9 - (intensity * 4)).toInt().coerceIn(4, 9)
                        val cw = rect.width() / cells
                        val ch = rect.height() / cells
                        for (r in 0 until cells) {
                            for (c in 0 until cells) {
                                val delta = ((r * 17 + c * 31) % 36) - 18
                                gridPaint.color = Color.argb(
                                    246,
                                    (tr + delta).coerceIn(0, 255),
                                    (tg + delta).coerceIn(0, 255),
                                    (tb + delta).coerceIn(0, 255)
                                )
                                canvas.drawRect(
                                    rect.left + c * cw,
                                    rect.top + r * ch,
                                    rect.left + (c + 1) * cw + 1f,
                                    rect.top + (r + 1) * ch + 1f,
                                    gridPaint
                                )
                            }
                        }
                        strokePaint.color = Color.argb(120, 45, 212, 191)
                        canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                    }

                    BlurStyle.SOLID -> {
                        fillPaint.color = Color.rgb(tr, tg, tb)
                        canvas.drawRoundRect(rect, radius, radius, fillPaint)
                        strokePaint.color = Color.argb(160, 45, 212, 191)
                        canvas.drawRoundRect(rect, radius, radius, strokePaint)
                    }

                    BlurStyle.DARK_VEIL -> {
                        val alpha = (218 + intensity * 34).toInt().coerceIn(210, 252)
                        fillPaint.color = Color.argb(alpha, tr / 2, tg / 2, tb / 2)
                        canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    }
                }

                if (showDot) {
                    val dr = min(rect.width(), rect.height()).coerceAtLeast(40f) * 0.032f
                    canvas.drawCircle(
                        rect.right - dr * 2.5f,
                        rect.top + dr * 2.5f,
                        dr.coerceIn(5f, 10f),
                        dotPaint
                    )
                }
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

            bgPaint.color = Color.argb(228, 11, 17, 23)
            canvas.drawCircle(cx, cy, r, bgPaint)

            ringPaint.color = when {
                paused -> Color.parseColor("#F59E0B")
                count > 0 -> Color.parseColor("#2DD4BF")
                else -> Color.parseColor("#38BDF8")
            }
            canvas.drawCircle(cx, cy, r - 2f, ringPaint)

            corePaint.color = ringPaint.color
            if (paused) {
                // Pause bars
                val barW = r * 0.16f
                val barH = r * 0.48f
                canvas.drawRoundRect(cx - barW * 1.6f, cy - barH / 2, cx - barW * 0.6f, cy + barH / 2, 4f, 4f, corePaint)
                canvas.drawRoundRect(cx + barW * 0.6f, cy - barH / 2, cx + barW * 1.6f, cy + barH / 2, 4f, 4f, corePaint)
            } else {
                canvas.drawCircle(cx, cy, r * 0.30f, corePaint)
            }
        }
    }
}
