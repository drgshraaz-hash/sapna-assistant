package com.sapna.assistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * A live audio waveform: bars react to the microphone loudness ([setLevel]) while
 * [setActive] is true, and fall back to a gentle idle ripple otherwise.
 */
class WaveformView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var level = 0f
    private var active = false
    private var phase = 0f

    private val barCount = 32
    private val colors = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#9D4EDD"),
        Color.parseColor("#FF2E93")
    )

    private val ticker = object : Runnable {
        override fun run() {
            phase += 0.09f
            invalidate()
            if (isAttachedToWindow) postDelayed(this, 33)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun setActive(a: Boolean) { active = a }

    /** 0..1 microphone loudness. */
    fun setLevel(v: Float) { level = v.coerceIn(0f, 1f) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return

        val mid = h / 2f
        val gap = w / barCount
        val bw = (gap * 0.42f).coerceAtLeast(2.2f)
        val r = bw / 2f

        paint.shader = LinearGradient(0f, 0f, 0f, h, colors, null, Shader.TileMode.CLAMP)

        val energy = if (active) (0.22f + 0.78f * level) else 0.16f
        for (i in 0 until barCount) {
            val cx = gap * i + gap / 2f
            val seed = sin((phase + i * 0.55f).toDouble()).toFloat()
            val half = (h * 0.46f) * energy * (0.35f + 0.65f * abs(seed)) + 2.4f
            canvas.drawRoundRect(cx - bw / 2f, mid - half, cx + bw / 2f, mid + half, r, r, paint)
        }
    }
}
