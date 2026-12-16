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
import kotlin.math.sin

/**
 * Animated premium background: deep navy → black gradient with slowly drifting
 * purple/blue/cyan/pink neon blooms and a few floating particles. Cheap to draw
 * (one animator, no allocations per frame beyond small shaders).
 */
class NeonBackgroundView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 16000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    private class Blob(
        val color: Int, val x: Float, val y: Float, val r: Float, val speed: Float
    )

    private val blobs = listOf(
        Blob(Color.parseColor("#9D4EDD"), 0.26f, 0.18f, 0.62f, 0.9f),
        Blob(Color.parseColor("#3A86FF"), 0.76f, 0.26f, 0.55f, -1.2f),
        Blob(Color.parseColor("#00E5FF"), 0.30f, 0.74f, 0.46f, 0.7f),
        Blob(Color.parseColor("#FF2E93"), 0.82f, 0.82f, 0.52f, 1.1f)
    )

    init { animator.start() }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        // Deep navy → black vertical gradient
        base.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#0B0B22"),
                Color.parseColor("#050510"),
                Color.parseColor("#02020A")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, base)

        // Drifting neon blooms
        val m = maxOf(w, h)
        for (b in blobs) {
            val a = (phase * 2.0 * Math.PI * b.speed).toFloat()
            val bx = b.x * w + cos(a) * w * 0.09f
            val by = b.y * h + sin(a * 0.9f) * h * 0.06f
            val radius = m * b.r
            blob.shader = RadialGradient(
                bx, by, radius,
                intArrayOf(withAlpha(b.color, 78), withAlpha(b.color, 30), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(bx, by, radius, blob)
        }

        // Floating dust particles rising slowly
        for (i in 0 until 26) {
            val t = (phase + i * 0.137f) % 1f
            val x = ((i * 0.618f) % 1f) * w
            val y = (1f - t) * h
            val a = (110 * sin(t * Math.PI)).toInt().coerceIn(0, 255)
            dot.color = Color.argb(a, 205, 195, 255)
            dot.setShadowLayer(6f, 0f, 0f, Color.argb(a, 157, 78, 221))
            canvas.drawCircle(x, y, 2.0f + 1.8f * sin((t * 6.0).toFloat()), dot)
        }
        dot.clearShadowLayer()
    }

    private fun withAlpha(c: Int, a: Int): Int =
        Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
