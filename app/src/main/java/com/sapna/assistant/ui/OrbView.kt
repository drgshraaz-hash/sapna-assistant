package com.sapna.assistant.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The animated SAPNA orb: a glowing sphere with rotating/breathing rings.
 * Reacts to voice state through [setMode] and to microphone loudness through
 * [setAmplitude].
 */
class OrbView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    enum class Mode { IDLE, LISTENING, PROCESSING, SPEAKING }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var phase = 0f
    private var amplitude = 0f
    private var mode = Mode.IDLE

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 4000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    private val colors = intArrayOf(
        Color.parseColor("#9D4EDD"),
        Color.parseColor("#3A86FF"),
        Color.parseColor("#FF2E93")
    )

    init { animator.start() }

    fun setMode(m: Mode) {
        mode = m
        invalidate()
    }

    /** 0..1 microphone loudness. */
    fun setAmplitude(a: Float) {
        amplitude = a.coerceIn(0f, 1f)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val base = min(width, height) / 2f
        val pulse = when (mode) {
            Mode.IDLE -> 1f + 0.03f * sin(phase * 2 * Math.PI).toFloat()
            Mode.LISTENING -> 1.06f + 0.10f * amplitude + 0.02f * sin(phase * 6 * Math.PI).toFloat()
            Mode.PROCESSING -> 1.02f + 0.04f * sin(phase * 10 * Math.PI).toFloat()
            Mode.SPEAKING -> 1.05f + 0.05f * sin(phase * 8 * Math.PI).toFloat()
        }

        // Outer glow
        val glowRadius = base * 1.9f * pulse
        glowPaint.shader = RadialGradient(
            cx, cy, glowRadius,
            intArrayOf(
                withAlpha(colors[1], 90),
                withAlpha(colors[0], 55),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.15f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)

        // Rotating rings (3, offset in phase)
        val ringCount = 3
        for (i in 0 until ringCount) {
            val t = (phase + i / ringCount.toFloat()) % 1f
            val r = base * (0.55f + 0.85f * t) * pulse
            val alpha = ((1f - t) * 120).toInt().coerceIn(0, 255)
            ringPaint.color = withAlpha(colors[i % colors.size], alpha)
            ringPaint.strokeWidth = 3f + 4f * (1f - t)
            canvas.drawCircle(cx, cy, r, ringPaint)
        }

        // Orbiting particles
        particlePaint.color = withAlpha(colors[2], 200)
        for (i in 0 until 24) {
            val a = (i / 24f) * 2 * Math.PI + phase * 2 * Math.PI
            val rr = base * 0.95f * pulse
            val px = cx + (rr * cos(a)).toFloat()
            val py = cy + (rr * sin(a)).toFloat()
            val sz = 2.5f + 3f * (0.5f + 0.5f * sin((phase * 4 + i) * Math.PI).toFloat())
            canvas.drawCircle(px, py, sz, particlePaint)
        }

        // Core sphere
        val coreRadius = base * 0.62f * pulse
        corePaint.shader = LinearGradient(
            cx - coreRadius, cy - coreRadius, cx + coreRadius, cy + coreRadius,
            colors, null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, coreRadius, corePaint)

        // Specular highlight
        val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - coreRadius * 0.35f, cy - coreRadius * 0.4f, coreRadius * 0.7f,
                Color.parseColor("#B3FFFFFF"), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, coreRadius, hi)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
