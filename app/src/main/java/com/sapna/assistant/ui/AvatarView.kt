package com.sapna.assistant.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/**
 * A lightweight, fully-animated, stylised 3D-look female AI avatar rendered on a
 * plain [Canvas] (no GL, no bitmaps) so it stays fast on phones.
 *
 * It is genuinely animated, not a static picture:
 *  - natural [blink]ing eyes (random interval + lash sweep),
 *  - subtle breathing + head sway that increases while listening/speaking,
 *  - real **lip-sync**: [setSpeaking]/[pulseMouth]/[setMouthLevel] drive the mouth
 *    open/close against the actual TTS audio range callbacks,
 *  - eye/expression changes per state ([Mode.IDLE]/[LISTENING]/[THINKING]/[SPEAKING]).
 *
 * All shaders are built once in [onSizeChanged]; [onDraw] allocates nothing.
 */
class AvatarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }

    // ---- paints (reused, no per-frame allocation) ----
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    // ---- animation state ----
    private var phase = 0f            // 0..1 loop (breathing / sway)
    private var blink = 0f            // 0 open .. 1 closed
    private var mouthOpen = 0f        // smoothed
    private var speechEnergy = 0f     // decays; pulsed by TTS range callbacks
    private var lookX = 0f            // eye gaze offset
    private var lookY = 0f
    private var mode = Mode.IDLE
    private var speaking = false

    private val handler = Handler(Looper.getMainLooper())
    private val blinkRunnable = object : Runnable {
        override fun run() {
            blinkOnce()
            handler.postDelayed(this, (2200 + Math.random() * 3400).toLong())
        }
    }

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 9000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            advance()
            invalidate()
        }
    }

    // ---- colours ----
    private val skin = Color.parseColor("#E7B591")
    private val skinHi = Color.parseColor("#F7D6BA")
    private val skinSh = Color.parseColor("#C4895F")
    private val hairCol = Color.parseColor("#1B1524")
    private val hairHi = Color.parseColor("#4A3566")
    private val lipCol = Color.parseColor("#C7496F")
    private val lipHi = Color.parseColor("#E06D8E")
    private val irisCol = Color.parseColor("#6C4CE0")
    private val purple = Color.parseColor("#9D4EDD")
    private val purpleDeep = Color.parseColor("#5B21B6")
    private val blue = Color.parseColor("#3A86FF")
    private val cyan = Color.parseColor("#00E5FF")
    private val pink = Color.parseColor("#FF2E93")
    private val gold = Color.parseColor("#F5C542")

    // ---- geometry (computed in onSizeChanged) ----
    private var cx = 0f
    private var hy = 0f          // head centre y
    private var headRx = 0f
    private var headRy = 0f
    private var eyeY = 0f
    private var eyeDX = 0f
    private var eyeRx = 0f
    private var eyeRy = 0f
    private var mouthY = 0f
    private var mouthW = 0f
    private var neckY = 0f
    private var shoulderY = 0f
    private var shoulderW = 0f
    private var pivotY = 0f
    private var unit = 0f

    // ---- prebuilt shaders ----
    private var faceShader: Shader? = null
    private var hairShader: Shader? = null
    private var outfitShader: Shader? = null
    private var bgGlowShader: Shader? = null
    private var lipShader: Shader? = null
    private var blushShader: Shader? = null
    private var irisShader: Shader? = null

    init { animator.start() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
        handler.postDelayed(blinkRunnable, 1500)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        handler.removeCallbacks(blinkRunnable)
        super.onDetachedFromWindow()
    }

    fun setMode(m: Mode) {
        if (mode == m) return
        mode = m
        invalidate()
    }

    fun setSpeaking(v: Boolean) {
        speaking = v
        if (!v) speechEnergy = 0f
        invalidate()
    }

    /** Called by [TtsManager.onRange] for each spoken range → a mouth "pulse". */
    fun pulseMouth(strength: Float = 1f) {
        speechEnergy = (speechEnergy + strength).coerceAtMost(1.6f)
    }

    /** Direct 0..1 mouth level (e.g. from mic while the user talks back). */
    fun setMouthLevel(v: Float) {
        speechEnergy = v.coerceIn(0f, 1.5f)
    }

    private fun blinkOnce() {
        val a = ValueAnimator.ofFloat(0f, 1f, 0f)
        a.duration = 190
        a.addUpdateListener { blink = it.animatedValue as Float }
        a.start()
    }

    /** Per-frame state advance (called before invalidate). */
    private fun advance() {
        // speech envelope decays and drives mouth opening
        speechEnergy *= 0.80f
        val target: Float = when {
            speaking -> {
                val jitter = 0.5f + 0.5f * sin((phase * 90f)).toFloat()
                (0.18f + 0.82f * speechEnergy * (0.55f + 0.45f * jitter)).coerceIn(0.05f, 0.95f)
            }
            mode == Mode.LISTENING || mode == Mode.SPEAKING -> 0.16f
            else -> 0.03f
        }
        mouthOpen += (target - mouthOpen) * 0.45f

        // gaze: look gently around; while thinking, look up and to the side
        val tx = when (mode) {
            Mode.THINKING -> -0.35f * headRx
            Mode.LISTENING -> 0.10f * headRx * sin((phase * 6.0).toFloat())
            else -> 0.10f * headRx * sin((phase * 2.0).toFloat())
        }
        val ty = when (mode) {
            Mode.THINKING -> -0.22f * headRy
            else -> -0.02f * headRy
        }
        lookX += (tx - lookX) * 0.06f
        lookY += (ty - lookY) * 0.06f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val s = min(w, h).toFloat()
        unit = s
        cx = w / 2f
        hy = h * 0.34f
        headRx = s * 0.150f
        headRy = s * 0.190f
        eyeY = hy - headRy * 0.10f
        eyeDX = headRx * 0.42f
        eyeRx = headRx * 0.235f
        eyeRy = headRy * 0.115f
        mouthY = hy + headRy * 0.52f
        mouthW = headRx * 0.62f
        neckY = hy + headRy * 1.02f
        shoulderY = hy + headRy * 2.05f
        shoulderW = s * 0.52f
        pivotY = shoulderY
        buildShaders(h.toFloat())
    }

    private fun buildShaders(h: Float) {
        faceShader = RadialGradient(
            cx - headRx * 0.30f, hy - headRy * 0.35f, headRx * 1.9f,
            intArrayOf(skinHi, skin, skinSh),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        hairShader = LinearGradient(
            cx - headRx, hy - headRy * 1.3f, cx + headRx, hy + headRy * 1.3f,
            intArrayOf(hairHi, hairCol, hairCol),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        outfitShader = LinearGradient(
            0f, neckY, 0f, h,
            intArrayOf(purple, purpleDeep, Color.parseColor("#2A0A45")),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        bgGlowShader = RadialGradient(
            cx, hy + headRy * 0.4f, unit * 0.62f,
            intArrayOf(withAlpha(purple, 90), withAlpha(blue, 45), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        lipShader = LinearGradient(
            cx - mouthW, mouthY, cx + mouthW, mouthY + mouthW * 0.5f,
            intArrayOf(lipHi, lipCol), null, Shader.TileMode.CLAMP
        )
        blushShader = RadialGradient(
            0f, 0f, headRx * 0.5f,
            intArrayOf(withAlpha(pink, 70), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        irisShader = RadialGradient(
            0f, 0f, eyeRx * 0.6f,
            intArrayOf(cyan, irisCol, Color.parseColor("#2A1660")),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        val breathe = sin((phase * 2.0 * Math.PI)).toFloat()
        val swayDeg = when (mode) {
            Mode.IDLE -> 1.1f * sin((phase * 2.0 * Math.PI)).toFloat()
            Mode.LISTENING -> 1.8f * sin((phase * 4.0 * Math.PI)).toFloat()
            Mode.THINKING -> 1.2f * sin((phase * 3.0 * Math.PI)).toFloat()
            Mode.SPEAKING -> 2.6f * sin((phase * 5.0 * Math.PI)).toFloat()
        }
        val bob = breathe * (unit * 0.006f)

        // backlight glow
        glow.shader = bgGlowShader
        canvas.drawCircle(cx, hy + headRy * 0.4f, unit * 0.62f, glow)

        // premium orbit rings behind the shoulders
        drawOrbitRings(canvas)

        canvas.save()
        canvas.translate(cx, pivotY + bob)
        canvas.rotate(swayDeg)
        canvas.translate(-cx, -pivotY)

        drawBody(canvas)
        drawHairBack(canvas)
        drawNeck(canvas)
        drawFace(canvas)
        drawBrowsAndEyes(canvas)
        drawNose(canvas)
        drawMouth(canvas)
        drawBindi(canvas)
        drawHairFront(canvas)

        canvas.restore()
    }

    private fun drawOrbitRings(canvas: Canvas) {
        val cyr = hy + headRy * 0.3f
        for (i in 0 until 2) {
            val t = (phase + i * 0.5f) % 1f
            val rx = unit * (0.30f + 0.16f * t)
            val ry = rx * 0.34f
            val a = ((1f - t) * 70).toInt().coerceIn(0, 255)
            stroke.color = withAlpha(if (i == 0) cyan else pink, a)
            stroke.strokeWidth = 2.5f
            rect.set(cx - rx, cyr - ry, cx + rx, cyr + ry)
            canvas.drawOval(rect, stroke)
        }
    }

    private fun drawBody(canvas: Canvas) {
        // shoulders / saree
        fill.shader = outfitShader
        path.reset()
        path.moveTo(cx - shoulderW * 0.62f, height.toFloat())
        path.cubicTo(
            cx - shoulderW * 0.60f, shoulderY - unit * 0.02f,
            cx - shoulderW * 0.30f, shoulderY - unit * 0.06f,
            cx, shoulderY - unit * 0.06f
        )
        path.cubicTo(
            cx + shoulderW * 0.30f, shoulderY - unit * 0.06f,
            cx + shoulderW * 0.60f, shoulderY - unit * 0.02f,
            cx + shoulderW * 0.62f, height.toFloat()
        )
        path.close()
        canvas.drawPath(path, fill)

        // gold saree border
        stroke.color = withAlpha(gold, 210)
        stroke.strokeWidth = unit * 0.006f
        rect.set(
            cx - shoulderW * 0.24f, shoulderY - unit * 0.045f,
            cx + shoulderW * 0.16f, shoulderY + unit * 0.05f
        )
        canvas.drawArc(rect, 200f, 120f, false, stroke)

        // necklace
        stroke.color = withAlpha(gold, 230)
        stroke.strokeWidth = unit * 0.004f
        rect.set(cx - headRx * 0.55f, neckY - headRy * 0.10f, cx + headRx * 0.55f, neckY + headRy * 0.55f)
        canvas.drawArc(rect, 20f, 140f, false, stroke)
        fill.shader = null
        fill.color = withAlpha(gold, 255)
        canvas.drawCircle(cx, neckY + headRy * 0.42f, unit * 0.010f, fill)
    }

    private fun drawNeck(canvas: Canvas) {
        fill.shader = null
        fill.color = skinSh
        rect.set(cx - headRx * 0.34f, neckY - headRy * 0.3f, cx + headRx * 0.34f, shoulderY)
        canvas.drawRoundRect(rect, headRx * 0.3f, headRx * 0.3f, fill)
    }

    private fun drawHairBack(canvas: Canvas) {
        hairPaint.shader = hairShader
        rect.set(
            cx - headRx * 1.30f, hy - headRy * 1.28f,
            cx + headRx * 1.30f, hy + headRy * 1.70f
        )
        canvas.drawOval(rect, hairPaint)
    }

    private fun drawFace(canvas: Canvas) {
        fill.shader = faceShader
        rect.set(cx - headRx, hy - headRy, cx + headRx, hy + headRy * 1.08f)
        canvas.drawOval(rect, fill)

        // subtle cheek blush
        fill.shader = blushShader
        canvas.save()
        canvas.translate(cx - headRx * 0.55f, hy + headRy * 0.30f)
        canvas.drawCircle(0f, 0f, headRx * 0.5f, fill)
        canvas.translate(headRx * 1.10f, 0f)
        canvas.drawCircle(0f, 0f, headRx * 0.5f, fill)
        canvas.restore()

        // ears + jhumka earrings
        fill.shader = null
        fill.color = skin
        for (s in intArrayOf(-1, 1)) {
            val ex = cx + s * headRx * 1.0f
            val ey = hy + headRy * 0.10f
            rect.set(ex - headRx * 0.13f, ey - headRy * 0.16f, ex + headRx * 0.13f, ey + headRy * 0.16f)
            canvas.drawOval(rect, fill)
            // earring
            fill.color = gold
            canvas.drawCircle(ex, ey + headRy * 0.30f, unit * 0.014f, fill)
            fill.color = withAlpha(gold, 200)
            canvas.drawCircle(ex, ey + headRy * 0.42f, unit * 0.020f, fill)
        }
    }

    private fun drawBrowsAndEyes(canvas: Canvas) {
        fill.shader = null
        val browY = eyeY - eyeRy * 2.0f
        stroke.color = hairCol
        stroke.strokeWidth = eyeRy * 0.55f
        stroke.strokeCap = Paint.Cap.ROUND
        for (s in intArrayOf(-1, 1)) {
            val ex = cx + s * eyeDX
            rect.set(ex - eyeRx * 1.2f, browY - eyeRy * 0.5f, ex + eyeRx * 1.2f, browY + eyeRy * 1.2f)
            canvas.drawArc(rect, 200f, 140f, false, stroke)
        }

        for (s in intArrayOf(-1, 1)) {
            drawEye(canvas, cx + s * eyeDX + lookX, eyeY + lookY)
        }
    }

    private fun drawEye(canvas: Canvas, ex: Float, ey: Float) {
        val open = 1f - blink
        // eye socket shadow
        fill.color = withAlpha(skinSh, 90)
        rect.set(ex - eyeRx * 1.25f, ey - eyeRy * 1.5f, ex + eyeRx * 1.25f, ey + eyeRy * 1.6f)
        canvas.drawOval(rect, fill)

        val visRy = eyeRy * (open * 0.95f + 0.05f)
        // white
        fill.color = Color.parseColor("#FBF7FF")
        rect.set(ex - eyeRx, ey - visRy, ex + eyeRx, ey + visRy)
        canvas.drawOval(rect, fill)

        // iris
        if (open > 0.25f) {
            canvas.save()
            rect.set(ex - eyeRx, ey - visRy, ex + eyeRx, ey + visRy)
            canvas.clipRect(rect)
            fill.shader = irisShader
            canvas.save()
            canvas.translate(ex + lookX * 0.3f, ey + lookY * 0.3f)
            canvas.drawCircle(0f, 0f, eyeRx * 0.60f, fill)
            // pupil
            fill.shader = null
            fill.color = Color.parseColor("#120B26")
            canvas.drawCircle(0f, 0f, eyeRx * 0.28f, fill)
            // specular highlights
            fill.color = Color.parseColor("#FFFFFF")
            canvas.drawCircle(-eyeRx * 0.22f, -eyeRx * 0.24f, eyeRx * 0.16f, fill)
            canvas.drawCircle(eyeRx * 0.18f, eyeRx * 0.10f, eyeRx * 0.08f, fill)
            canvas.restore()
            canvas.restore()
        }

        // upper lash line + lid (covers eye as it blinks)
        stroke.color = hairCol
        stroke.strokeWidth = eyeRy * 0.42f
        stroke.strokeCap = Paint.Cap.ROUND
        val lidY = ey - visRy + (2f * visRy) * blink
        rect.set(ex - eyeRx * 1.08f, lidY - visRy, ex + eyeRx * 1.08f, lidY + visRy)
        canvas.drawArc(rect, 190f, 160f, false, stroke)
        // lid fill on blink
        if (blink > 0.15f) {
            fill.shader = null
            fill.color = skin
            rect.set(ex - eyeRx * 1.05f, ey - eyeRy * 1.4f, ex + eyeRx * 1.05f, ey - eyeRy * 1.4f + eyeRy * 2.9f * blink)
            canvas.drawOval(rect, fill)
        }
    }

    private fun drawNose(canvas: Canvas) {
        stroke.color = withAlpha(skinSh, 150)
        stroke.strokeWidth = unit * 0.004f
        stroke.strokeCap = Paint.Cap.ROUND
        path.reset()
        path.moveTo(cx, hy - headRy * 0.05f)
        path.lineTo(cx - headRx * 0.09f, hy + headRy * 0.22f)
        path.quadTo(cx, hy + headRy * 0.30f, cx + headRx * 0.07f, hy + headRy * 0.22f)
        canvas.drawPath(path, stroke)
        fill.shader = null
        fill.color = withAlpha(skinSh, 120)
        canvas.drawCircle(cx - headRx * 0.08f, hy + headRy * 0.27f, unit * 0.006f, fill)
        canvas.drawCircle(cx + headRx * 0.07f, hy + headRy * 0.27f, unit * 0.006f, fill)
    }

    private fun drawMouth(canvas: Canvas) {
        val halfW = mouthW / 2f
        val open = mouthOpen

        // mouth cavity (visible when open)
        if (open > 0.03f) {
            fill.shader = null
            fill.color = Color.parseColor("#4A1220")
            rect.set(cx - halfW * 0.9f, mouthY - open * mouthW * 0.35f, cx + halfW * 0.9f, mouthY + open * mouthW * 0.62f)
            canvas.drawOval(rect, fill)
            // teeth hint
            fill.color = Color.parseColor("#FDF7F0")
            rect.set(cx - halfW * 0.7f, mouthY - open * mouthW * 0.30f, cx + halfW * 0.7f, mouthY - open * mouthW * 0.10f)
            canvas.drawOval(rect, fill)
        }

        // lips (upper + lower) with slight smile
        fill.shader = lipShader
        val smile = if (mode == Mode.LISTENING || mode == Mode.IDLE) headRy * 0.03f else 0f
        // lower lip
        path.reset()
        path.moveTo(cx - halfW, mouthY)
        path.quadTo(cx, mouthY + mouthW * 0.34f + open * mouthW * 0.40f, cx + halfW, mouthY)
        path.quadTo(cx, mouthY + mouthW * 0.06f + open * mouthW * 0.16f, cx - halfW, mouthY)
        path.close()
        canvas.drawPath(path, fill)
        // upper lip (cupid's bow)
        path.reset()
        path.moveTo(cx - halfW, mouthY - smile)
        path.quadTo(cx - halfW * 0.5f, mouthY - mouthW * 0.24f - smile, cx, mouthY - mouthW * 0.08f - smile)
        path.quadTo(cx + halfW * 0.5f, mouthY - mouthW * 0.24f - smile, cx + halfW, mouthY - smile)
        path.quadTo(cx, mouthY + mouthW * 0.04f, cx - halfW, mouthY - smile)
        path.close()
        canvas.drawPath(path, fill)

        // lip highlight
        fill.shader = null
        fill.color = withAlpha(lipHi, 160)
        rect.set(cx - halfW * 0.5f, mouthY + mouthW * 0.10f, cx + halfW * 0.5f, mouthY + mouthW * 0.20f)
        canvas.drawOval(rect, fill)
    }

    private fun drawBindi(canvas: Canvas) {
        fill.shader = null
        fill.color = withAlpha(pink, 235)
        canvas.drawCircle(cx, hy - headRy * 0.42f, unit * 0.009f, fill)
    }

    private fun drawHairFront(canvas: Canvas) {
        hairPaint.shader = hairShader
        // side sweeps framing the face
        path.reset()
        path.moveTo(cx - headRx * 1.02f, hy - headRy * 1.10f)
        path.quadTo(cx - headRx * 0.55f, hy - headRy * 0.20f, cx - headRx * 0.86f, hy + headRy * 1.15f)
        path.quadTo(cx - headRx * 1.15f, hy + headRy * 0.20f, cx - headRx * 1.02f, hy - headRy * 1.10f)
        path.close()
        canvas.drawPath(path, hairPaint)

        path.reset()
        path.moveTo(cx + headRx * 1.02f, hy - headRy * 1.10f)
        path.quadTo(cx + headRx * 0.55f, hy - headRy * 0.20f, cx + headRx * 0.86f, hy + headRy * 1.15f)
        path.quadTo(cx + headRx * 1.15f, hy + headRy * 0.20f, cx + headRx * 1.02f, hy - headRy * 1.10f)
        path.close()
        canvas.drawPath(path, hairPaint)

        // centre parting / hairline
        path.reset()
        path.moveTo(cx - headRx * 0.55f, hy - headRy * 0.98f)
        path.quadTo(cx, hy - headRy * 0.72f, cx + headRx * 0.55f, hy - headRy * 0.98f)
        path.quadTo(cx, hy - headRy * 1.10f, cx - headRx * 0.55f, hy - headRy * 0.98f)
        path.close()
        hairPaint.shader = hairShader
        canvas.drawPath(path, hairPaint)

        // glossy highlight on the crown
        fill.shader = null
        fill.color = withAlpha(Color.WHITE, 40)
        rect.set(cx - headRx * 0.5f, hy - headRy * 1.18f, cx + headRx * 0.05f, hy - headRy * 0.88f)
        canvas.drawOval(rect, fill)
    }

    private fun withAlpha(c: Int, a: Int): Int =
        Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
