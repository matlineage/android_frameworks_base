/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.pipeline.shared.ui.drawable

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.LayoutDirection
import com.android.settingslib.Utils
import com.android.settingslib.R as SettingsLibR
import com.android.systemui.statusbar.core.NewStatusBarIcons

/**
 * Continuous signal indicator drawable. Renders signal strength as a single filled shape
 * with fine-grained level [0, 255].
 */
class ContinuousSignalDrawable(
    private val context: Context,
    private val shape: Shape = Shape.MOBILE,
) : Drawable() {

    enum class Shape { MOBILE, WIFI }

    private val foregroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cutPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val signalPath = Path()
    private val fillPath = Path()
    private val clipRect = RectF()
    private val boundsRect = RectF()

    private var fineLevel: Int = 0
    private var showExclamation: Boolean = false
    private var carrierChange: Boolean = false
    private var alphaValue: Int = 255
    private val density: Float = context.resources.displayMetrics.density
    private val intrinsicWidth: Int =
        when {
            shape == Shape.WIFI && NewStatusBarIcons.isEnabled -> (17f * density).toInt()
            shape == Shape.WIFI -> (24f * density).toInt()
            NewStatusBarIcons.isEnabled -> (17f * density).toInt() // mobile 4-bar
            else -> context.resources.getDimensionPixelSize(SettingsLibR.dimen.signal_icon_size)
        }
    private val intrinsicHeight: Int =
        when {
            shape == Shape.WIFI && NewStatusBarIcons.isEnabled -> (12.58f * density).toInt()
            shape == Shape.WIFI -> (24f * density).toInt()
            NewStatusBarIcons.isEnabled -> (12f * density).toInt() // mobile 4-bar
            else -> context.resources.getDimensionPixelSize(SettingsLibR.dimen.signal_icon_size)
        }

    private val defaultColor =
        Utils.getColorAttrDefaultColor(context, android.R.attr.colorForeground)

    init {
        foregroundPaint.color = defaultColor
        dotPaint.color = defaultColor
        backgroundPaint.color = defaultColor
        backgroundPaint.alpha = 77 // ~30% background
    }

    fun setSignalState(fineLevel: Int, showExclamation: Boolean, carrierChange: Boolean) {
        val clamped = fineLevel.coerceIn(0, MAX_LEVEL)
        if (
            this.fineLevel == clamped &&
                this.showExclamation == showExclamation &&
                this.carrierChange == carrierChange
        ) {
            return
        }
        this.fineLevel = clamped
        this.showExclamation = showExclamation
        this.carrierChange = carrierChange
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val needsLayer = carrierChange || showExclamation
        val save =
            if (needsLayer) {
                boundsRect.set(b)
                canvas.saveLayer(boundsRect, null)
            } else {
                canvas.save()
            }
        val isRtl = layoutDirection == LayoutDirection.RTL
        if (isRtl) {
            canvas.translate(b.width().toFloat(), 0f)
            canvas.scale(-1f, 1f)
        }

        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val hPad = 0f
        val vPad = 0f
        val l = b.left.toFloat() + hPad
        val t = b.top.toFloat() + vPad
        val r = b.right.toFloat() - hPad
        val bo = b.bottom.toFloat() - vPad

        buildSignalPath(l, t, r, bo)
        canvas.drawPath(signalPath, backgroundPaint)

        val fraction = fineLevel / MAX_LEVEL.toFloat()
        if (fraction > 0f && !carrierChange) {
            canvas.save()
            canvas.clipPath(signalPath)
            when (shape) {
                Shape.MOBILE -> {
                    val fillRight = l + (r - l) * fraction
                    canvas.drawRect(l, t, fillRight, bo, foregroundPaint)
                }
                Shape.WIFI -> {
                    val wf = r - l
                    val hf = bo - t
                    val dy = hf * (1f - fraction)
                    fun x(f: Float) = l + wf * f
                    fun y(f: Float) = t + hf * f
                    fillPath.reset()
                    fillPath.moveTo(x(0f), y(0.27f) + dy)
                    fillPath.cubicTo(x(0.124f), y(0.10f) + dy, x(0.302f), y(0f) + dy, x(0.5f), y(0f) + dy)
                    fillPath.cubicTo(x(0.698f), y(0f) + dy, x(0.876f), y(0.10f) + dy, x(1f), y(0.27f) + dy)
                    fillPath.lineTo(r, bo)
                    fillPath.lineTo(l, bo)
                    fillPath.close()
                    canvas.drawPath(fillPath, foregroundPaint)
                }
            }
            canvas.restore()
        }

        if (carrierChange) {
            drawCarrierDots(canvas, r, bo, w)
        } else if (showExclamation) {
            drawExclamationCutout(canvas, r, bo, w, h)
        }

        canvas.restoreToCount(save)
    }

    private fun buildSignalPath(l: Float, t: Float, r: Float, bo: Float) {
        signalPath.reset()
        when (shape) {
            Shape.WIFI -> buildWifiPiePath(l, t, r, bo)
            Shape.MOBILE -> buildMobileBarsPath(l, t, r, bo)
        }
    }

    private fun buildWifiPiePath(l: Float, t: Float, r: Float, bo: Float) {
        // Fan shape matching original WiFi icon proportions.
        val w = r - l
        val h = bo - t
        fun x(f: Float) = l + w * f
        fun y(f: Float) = t + h * f
        signalPath.moveTo(x(0.5f), y(1.0f))
        signalPath.lineTo(x(0f), y(0.27f))
        signalPath.cubicTo(x(0.124f), y(0.10f), x(0.302f), y(0f), x(0.5f), y(0f))
        signalPath.cubicTo(x(0.698f), y(0f), x(0.876f), y(0.10f), x(1f), y(0.27f))
        signalPath.close()
    }

    private fun buildMobileBarsPath(l: Float, t: Float, r: Float, bo: Float) {
        // Ascending triangle wedge (cellular signal): bottom-left, bottom-right, top-right.
        signalPath.moveTo(l, bo)
        signalPath.lineTo(r, bo)
        signalPath.lineTo(r, t)
        signalPath.close()
    }

    private fun drawCarrierDots(canvas: Canvas, r: Float, bo: Float, w: Float) {
        val dot = w * 0.07f
        val gap = dot * 0.5f
        val y = bo - dot
        var x = r - dot
        for (i in 0 until 3) {
            canvas.drawRect(x - gap / 2, y - gap / 2, x + dot + gap / 2, y + dot + gap / 2, cutPaint)
            canvas.drawRect(x, y, x + dot, y + dot, dotPaint)
            x -= dot + gap
        }
    }

    private fun drawExclamationCutout(canvas: Canvas, r: Float, bo: Float, w: Float, h: Float) {
        // Draw exclamation on top of the icon, matching original AOSP proportions.
        val sp = context.resources.displayMetrics.scaledDensity
        val exclamationDiameterPx = 1.5f * sp
        val exclamationRadiusPx = exclamationDiameterPx / 2f
        val exclamationHeightPx = 4.5f * sp
        val exclamationVerticalSpacingPx = 1f * sp
        val exclamationTotalHeight =
            exclamationHeightPx + exclamationVerticalSpacingPx + exclamationDiameterPx
        val exclamationHorizontalOffsetPx = 1f * sp

        val cx = r - exclamationHorizontalOffsetPx
        val exclamationDotCenterY = bo - exclamationRadiusPx
        val exclamationMarkTop = bo - exclamationTotalHeight

        val cutoutRadius = 5f * sp
        val cutoutCenterY = bo - exclamationTotalHeight / 2f
        canvas.drawCircle(cx, cutoutCenterY, cutoutRadius, cutPaint)

        val barRect = RectF(
            cx - exclamationRadiusPx,
            exclamationMarkTop,
            cx + exclamationRadiusPx,
            exclamationMarkTop + exclamationHeightPx,
        )
        canvas.drawRoundRect(barRect, exclamationRadiusPx, exclamationRadiusPx, dotPaint)
        canvas.drawCircle(cx, exclamationDotCenterY, exclamationRadiusPx, dotPaint)
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        boundsRect.set(bounds)
    }

    override fun setAlpha(alpha: Int) {
        if (alphaValue == alpha) return
        alphaValue = alpha
        foregroundPaint.alpha = alpha
        dotPaint.alpha = alpha
        backgroundPaint.alpha = (alpha * 77 / 255).coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        foregroundPaint.colorFilter = colorFilter
        dotPaint.colorFilter = colorFilter
        backgroundPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = intrinsicWidth

    override fun getIntrinsicHeight(): Int = intrinsicHeight

    // Also called by setTint and by ImageView
    override fun setTintList(tint: ColorStateList?) {
        val tintColor = tint?.defaultColor ?: defaultColor
        foregroundPaint.color = tintColor
        dotPaint.color = tintColor
        backgroundPaint.color = tintColor
        foregroundPaint.alpha = alphaValue
        dotPaint.alpha = alphaValue
        backgroundPaint.alpha = (alphaValue * 77 / 255).coerceIn(0, 255)
        invalidateSelf()
    }

    companion object {
        const val MAX_LEVEL = 255
    }
}