package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.example.model.BlurStyle
import com.example.model.DetectedTarget
import com.example.model.MaskTintColor
import kotlin.math.max
import kotlin.math.min

/**
 * High-speed local Bitmap blur renderer supporting Frosted Glass, Pixel Mosaic,
 * Solid Privacy Shield, and Dark Veil modes with customizable tint color.
 */
object BitmapBlurProcessor {

    fun renderProtectedBitmap(
        source: Bitmap,
        targets: List<DetectedTarget>,
        blurStyle: BlurStyle,
        maskTint: MaskTintColor = MaskTintColor.FROST_MIST,
        intensity: Float,
        shieldEnabled: Boolean,
        showTrackingBoxes: Boolean,
        showIndicatorDot: Boolean,
        nsfwTriggered: Boolean = false,
        nsfwScore: Float = 0f
    ): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val w = output.width.toFloat()
        val h = output.height.toFloat()
        val tintColor = maskTint.argbHex.toInt()

        // If NSFW nudity shield triggers, veil the entire image (body + face) immediately
        if (shieldEnabled && nsfwTriggered) {
            val fullRect = RectF(0f, 0f, w, h)
            applyPrivacyMask(canvas, source, fullRect, blurStyle, tintColor, max(intensity, 0.88f), showIndicatorDot = false)

            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(230, 11, 17, 23)
                this.style = Paint.Style.FILL
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FB7185")
                this.style = Paint.Style.STROKE
                strokeWidth = max(2f, min(w, h) * 0.005f)
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FB7185")
                textSize = max(22f, min(w, h) * 0.044f)
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            val label = "NSFW FULL SHIELD (${(nsfwScore * 100).toInt()}%)"
            val tw = textPaint.measureText(label)
            val padX = textPaint.textSize * 0.8f
            val padY = textPaint.textSize * 0.55f
            val pill = RectF(
                w / 2f - tw / 2f - padX,
                h / 2f - textPaint.textSize / 2f - padY,
                w / 2f + tw / 2f + padX,
                h / 2f + textPaint.textSize / 2f + padY
            )
            canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, badgePaint)
            canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, borderPaint)
            val textY = pill.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, w / 2f, textY, textPaint)
            return output
        }

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = max(2f, min(w, h) * 0.0045f)
        }
        val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
        }
        val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = max(18f, min(w, h) * 0.028f)
            isFakeBoldText = true
        }

        targets.forEach { target ->
            val rawRect = if (target.normalized) {
                RectF(
                    target.rawFaceBounds.left * w,
                    target.rawFaceBounds.top * h,
                    target.rawFaceBounds.right * w,
                    target.rawFaceBounds.bottom * h
                )
            } else RectF(target.rawFaceBounds)

            val shieldRect = if (target.normalized) {
                RectF(
                    target.shieldBounds.left * w,
                    target.shieldBounds.top * h,
                    target.shieldBounds.right * w,
                    target.shieldBounds.bottom * h
                )
            } else RectF(target.shieldBounds)

            if (shieldEnabled && target.shouldBlur) {
                applyPrivacyMask(canvas, source, shieldRect, blurStyle, tintColor, intensity, showIndicatorDot)
            }

            if (showTrackingBoxes) {
                val accent = if (target.shouldBlur) Color.parseColor("#2DD4BF") else Color.parseColor("#38BDF8")
                borderPaint.color = accent
                val radius = max(10f, rawRect.width() * 0.08f)
                canvas.drawRoundRect(
                    if (shieldEnabled && target.shouldBlur) shieldRect else rawRect,
                    radius,
                    radius,
                    borderPaint
                )

                val pct = (target.matchConfidence * 100).toInt()
                val label = if (target.shouldBlur) {
                    if (target.isFullBodyMask) "${target.matchedGenderLabel} BODY $pct%"
                    else "${target.matchedGenderLabel} $pct%"
                } else {
                    "PASS $pct%"
                }
                val textWidth = labelTextPaint.measureText(label)
                val padH = max(10f, labelTextPaint.textSize * 0.45f)
                val padV = max(6f, labelTextPaint.textSize * 0.25f)
                val anchorRect = if (shieldEnabled && target.shouldBlur) shieldRect else rawRect
                val pillTop = (anchorRect.top - labelTextPaint.textSize - padV * 2.2f).coerceAtLeast(4f)
                val pillRect = RectF(
                    anchorRect.left.coerceAtLeast(4f),
                    pillTop,
                    (anchorRect.left + textWidth + padH * 2f).coerceAtMost(w - 4f),
                    pillTop + labelTextPaint.textSize + padV * 1.8f
                )
                labelBgPaint.color = if (target.shouldBlur) Color.parseColor("#DD0F2929") else Color.parseColor("#DD0E2538")
                canvas.drawRoundRect(pillRect, 12f, 12f, labelBgPaint)
                labelTextPaint.color = accent
                canvas.drawText(label, pillRect.left + padH, pillRect.bottom - padV, labelTextPaint)
            }
        }
        return output
    }

    private fun applyPrivacyMask(
        canvas: Canvas,
        source: Bitmap,
        bounds: RectF,
        style: BlurStyle,
        tintColor: Int,
        intensity: Float,
        showIndicatorDot: Boolean
    ) {
        val left = bounds.left.toInt().coerceIn(0, source.width - 1)
        val top = bounds.top.toInt().coerceIn(0, source.height - 1)
        val right = bounds.right.toInt().coerceIn(left + 1, source.width)
        val bottom = bounds.bottom.toInt().coerceIn(top + 1, source.height)
        val regionW = right - left
        val regionH = bottom - top
        if (regionW < 4 || regionH < 4) return

        val cornerRadius = min(regionW, regionH) * 0.14f
        val clipPath = Path().apply {
            addRoundRect(bounds, cornerRadius, cornerRadius, Path.Direction.CW)
        }

        val r = Color.red(tintColor)
        val g = Color.green(tintColor)
        val b = Color.blue(tintColor)

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        when (style) {
            BlurStyle.FROSTED -> {
                val crop = Bitmap.createBitmap(source, left, top, regionW, regionH)
                val factor = (12f + intensity.coerceIn(0.2f, 1f) * 32f).toInt().coerceAtLeast(8)
                val smallW = (regionW / factor).coerceIn(3, 40)
                val smallH = (regionH / factor).coerceIn(3, 40)
                val down = Bitmap.createScaledBitmap(crop, smallW, smallH, true)
                val smooth = Bitmap.createScaledBitmap(down, regionW, regionH, true)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(smooth, left.toFloat(), top.toFloat(), paint)

                paint.color = Color.argb((84 + (intensity * 100)).toInt().coerceIn(0, 210), r, g, b)
                canvas.drawRect(bounds, paint)
                crop.recycle()
                down.recycle()
                smooth.recycle()
            }

            BlurStyle.MOSAIC -> {
                val crop = Bitmap.createBitmap(source, left, top, regionW, regionH)
                val cellFactor = (16f + intensity.coerceIn(0.2f, 1f) * 24f).toInt().coerceAtLeast(8)
                val cols = (regionW / cellFactor).coerceIn(4, 18)
                val rows = (regionH / cellFactor).coerceIn(4, 18)
                val tiny = Bitmap.createScaledBitmap(crop, cols, rows, false)
                val mosaic = Bitmap.createScaledBitmap(tiny, regionW, regionH, false)
                val paint = Paint().apply { isFilterBitmap = false }
                canvas.drawBitmap(mosaic, left.toFloat(), top.toFloat(), paint)
                // Subtle color tint over mosaic
                paint.color = Color.argb((42 + intensity * 65).toInt().coerceIn(0, 120), r, g, b)
                canvas.drawRect(bounds, paint)
                crop.recycle()
                tiny.recycle()
                mosaic.recycle()
            }

            BlurStyle.SOLID -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(r, g, b)
                    this.style = Paint.Style.FILL
                }
                canvas.drawRect(bounds, paint)
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(145, 45, 212, 191)
                    this.style = Paint.Style.STROKE
                    strokeWidth = max(2f, min(regionW, regionH) * 0.012f)
                }
                canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, stroke)
            }

            BlurStyle.DARK_VEIL -> {
                val crop = Bitmap.createBitmap(source, left, top, regionW, regionH)
                val smallW = (regionW / 24).coerceIn(3, 28)
                val smallH = (regionH / 24).coerceIn(3, 28)
                val down = Bitmap.createScaledBitmap(crop, smallW, smallH, true)
                val blurred = Bitmap.createScaledBitmap(down, regionW, regionH, true)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(blurred, left.toFloat(), top.toFloat(), paint)
                paint.color = Color.argb((178 + intensity * 68).toInt().coerceIn(155, 245), r / 2, g / 2, b / 2)
                canvas.drawRect(bounds, paint)
                crop.recycle()
                down.recycle()
                blurred.recycle()
            }
        }

        canvas.restoreToCount(saveCount)

        if (showIndicatorDot) {
            val dotRadius = max(5f, min(regionW, regionH) * 0.025f)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#2DD4BF")
                this.style = Paint.Style.FILL
            }
            val dotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(190, 11, 17, 23)
                this.style = Paint.Style.STROKE
                strokeWidth = dotRadius * 0.45f
            }
            val cx = (bounds.right - dotRadius * 2.2f).coerceIn(bounds.left + dotRadius, bounds.right - dotRadius)
            val cy = (bounds.top + dotRadius * 2.2f).coerceIn(bounds.top + dotRadius, bounds.bottom - dotRadius)
            canvas.drawCircle(cx, cy, dotRadius, dotPaint)
            canvas.drawCircle(cx, cy, dotRadius, dotRing)
        }
    }
}
