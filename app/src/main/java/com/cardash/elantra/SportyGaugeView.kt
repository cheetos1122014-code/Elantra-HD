package com.cardash.elantra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SportyGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var speed: Int = 0
        set(value) {
            field = value.coerceIn(0, 220)
            invalidate()
        }

    var primaryColor: Int = Color.parseColor("#00E5FF")
    var secondaryColor: Int = Color.parseColor("#FF9100")
    var trackColor: Int = Color.parseColor("#1E293B")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = min(w, h)
        if (size <= 0f) return

        val stroke = size * 0.085f
        val pad = stroke * 1.1f
        val cx = w / 2f
        val cy = h / 2f
        val radius = (size / 2f) - pad

        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        trackPaint.color = trackColor
        trackPaint.strokeWidth = stroke
        canvas.drawArc(rect, 135f, 270f, false, trackPaint)

        // Draw tick marks around arc
        val tickCount = 24
        tickPaint.strokeWidth = size * 0.015f
        for (i in 0..tickCount) {
            val angleDeg = 135.0 + (270.0 * i / tickCount)
            val angleRad = Math.toRadians(angleDeg)
            val innerR = radius - stroke * 0.95f
            val outerR = radius - stroke * 0.55f
            tickPaint.color = if (i > 16) secondaryColor else primaryColor
            tickPaint.alpha = 180
            canvas.drawLine(
                cx + (innerR * cos(angleRad)).toFloat(),
                cy + (innerR * sin(angleRad)).toFloat(),
                cx + (outerR * cos(angleRad)).toFloat(),
                cy + (outerR * sin(angleRad)).toFloat(),
                tickPaint
            )
        }

        // Draw active speed arc
        val sweep = (speed / 200f).coerceIn(0f, 1f) * 270f
        if (sweep > 0f) {
            progressPaint.color = if (speed > 120) secondaryColor else primaryColor
            progressPaint.strokeWidth = stroke
            canvas.drawArc(rect, 135f, sweep, false, progressPaint)
        }
    }
}
