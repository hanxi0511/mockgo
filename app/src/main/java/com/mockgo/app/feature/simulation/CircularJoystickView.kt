package com.mockgo.app.feature.simulation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Custom 360-degree analog joystick view emitting bearing degrees (0 = North, 90 = East) and strength [0, 1].
 */
class CircularJoystickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onVectorChanged: ((bearingDeg: Float, strength: Float) -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val innerGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 148, 163, 184)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 96, 165, 250)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val vectorLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 96, 165, 250)
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(59, 130, 246)
        style = Paint.Style.FILL
    }
    private val knobStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 219, 234, 254)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 203, 213, 225)
        textSize = 22f
        textAlign = Paint.Align.CENTER
    }

    private var knobX = 0f
    private var knobY = 0f
    private var isDragging = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cx = w / 2f
        val cy = h / 2f
        knobX = cx
        knobY = cy
        val radius = (min(cx, cy) - 10f).coerceAtLeast(1f)
        bgPaint.shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(Color.argb(220, 30, 41, 59), Color.argb(235, 15, 23, 42)),
            floatArrayOf(0.2f, 1.0f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 10f
        if (radius <= 0f) return

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.56f, innerGuidePaint)

        canvas.drawLine(cx - radius * 0.72f, cy, cx + radius * 0.72f, cy, innerGuidePaint)
        canvas.drawLine(cx, cy - radius * 0.72f, cx, cy + radius * 0.72f, innerGuidePaint)

        labelPaint.textSize = (radius * 0.2f).coerceIn(16f, 26f)
        canvas.drawText("N", cx, cy - radius + labelPaint.textSize + 5f, labelPaint)
        canvas.drawText("S", cx, cy + radius - 8f, labelPaint)

        if (isDragging) {
            canvas.drawLine(cx, cy, knobX, knobY, vectorLinePaint)
        }

        val knobRadius = radius * 0.32f
        canvas.drawCircle(knobX, knobY, knobRadius, knobPaint)
        canvas.drawCircle(knobX, knobY, knobRadius, knobStrokePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val maxRadius = (min(cx, cy) - 10f) * 0.68f
        if (maxRadius <= 0f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                isDragging = true
                val dx = event.x - cx
                val dy = event.y - cy
                val dist = hypot(dx, dy)
                val clamped = min(dist, maxRadius)
                val screenAngle = atan2(dy, dx)
                knobX = cx + clamped * cos(screenAngle)
                knobY = cy + clamped * sin(screenAngle)

                val compassDeg = ((Math.toDegrees(atan2(dx.toDouble(), (-dy).toDouble())) + 360.0) % 360.0).toFloat()
                val strength = (clamped / maxRadius).coerceIn(0f, 1f)
                onVectorChanged?.invoke(compassDeg, strength)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                knobX = cx
                knobY = cy
                onVectorChanged?.invoke(0f, 0f)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
