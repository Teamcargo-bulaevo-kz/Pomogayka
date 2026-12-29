package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Клубок ниток — игрушка лисёнка. Живёт в своём маленьком окошке поверх экрана:
 * катится с трением, отскакивает от краёв, крутится. Его можно взять пальцем и бросить.
 * Долгое нажатие убирает клубок.
 */
class YarnBall(ctx: Context, private val wm: WindowManager, startCX: Float, startCY: Float, private val onGone: () -> Unit) :
    Choreographer.FrameCallback {

    private val density = ctx.resources.displayMetrics.density
    private val dm = ctx.resources.displayMetrics
    val size = (38 * density).toInt()
    var x = startCX - size / 2f; private set
    var y = startCY - size / 2f; private set
    var vx = 0f; var vy = 0f
    private var spin = 0f
    private var squash = 0f
    var held = false; private set
    /** Когда клубок последний раз трогали (палец или лапа). */
    var lastTouch = SystemClock.uptimeMillis(); private set
    private var alive = true
    private var lastNs = 0L
    private var downT = 0L
    private var downX = 0f; private var downY = 0f
    private var grabDX = 0f; private var grabDY = 0f
    private val trail = ArrayDeque<FloatArray>()

    val cx get() = x + size / 2f
    val cy get() = y + size / 2f
    val bottom get() = y + size
    val speed get() = hypot(vx, vy)
    val moving get() = held || speed > 40 * density

    private val view = object : View(ctx) {
        private val body = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        private val path = Path()
        private val oval = RectF()
        override fun onDraw(c: Canvas) {
            val s = width.toFloat()
            val r = s * 0.40f
            val ox = s / 2f; val oy = s / 2f
            c.drawOval(ox - r * 0.9f, oy + r * 0.82f, ox + r * 0.9f, oy + r * 1.08f, shadow)
            c.save()
            c.scale(1f + squash * 0.12f, 1f - squash * 0.12f, ox, oy + r)
            body.shader = RadialGradient(ox - r * 0.35f, oy - r * 0.4f, r * 1.5f, intArrayOf(0xFFFF9EB0.toInt(), 0xFFE5536B.toInt(), 0xFF9E2440.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(ox, oy, r, body)
            // нитки: дуги, которые поворачиваются вместе с клубком
            c.save()
            c.clipPath(path.apply { reset(); addCircle(ox, oy, r, Path.Direction.CW) })
            c.rotate(spin, ox, oy)
            strand.strokeWidth = s * 0.035f
            for (i in 0 until 5) {
                strand.color = if (i % 2 == 0) 0xAAFFD3DC.toInt() else 0x88B83252.toInt()
                val k = 0.35f + i * 0.17f
                oval.set(ox - r * 1.2f, oy - r * k, ox + r * 1.2f, oy + r * k)
                c.save(); c.rotate(i * 37f, ox, oy); c.drawArc(oval, 200f, 140f, false, strand); c.restore()
            }
            c.restore()
            c.restore()
            // хвостик нитки
            strand.color = 0xFFE5536B.toInt(); strand.strokeWidth = s * 0.04f
            val t = SystemClock.uptimeMillis() / 300f
            path.reset(); path.moveTo(ox + r * 0.7f, oy + r * 0.55f)
            path.quadTo(ox + r * 1.05f, oy + r * (0.9f + 0.08f * sin(t)), ox + r * 1.22f, oy + r * 0.98f)
            c.drawPath(path, strand)
        }
    }

    private val params = WindowManager.LayoutParams(
        size, size,
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    init {
        if (android.os.Build.VERSION.SDK_INT >= 29) view.isForceDarkAllowed = false
        view.setOnTouchListener { _, e -> onTouch(e) }
        clamp(); place()
        try { wm.addView(view, params) } catch (_: Exception) { alive = false }
        if (alive) Choreographer.getInstance().postFrameCallback(this)
    }

    /** Лапа поддала клубок. */
    fun kick(dvx: Float, dvy: Float) {
        vx += dvx; vy += dvy; squash = 1f; lastTouch = SystemClock.uptimeMillis()
    }

    fun remove() {
        if (!alive) return
        alive = false
        Choreographer.getInstance().removeFrameCallback(this)
        try { wm.removeView(view) } catch (_: Exception) {}
        onGone()
    }

    private fun onTouch(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = true; downT = now; downX = e.rawX; downY = e.rawY
                grabDX = e.rawX - x; grabDY = e.rawY - y; vx = 0f; vy = 0f
                trail.clear(); trail.addLast(floatArrayOf(now.toFloat(), e.rawX, e.rawY))
                lastTouch = now
            }
            MotionEvent.ACTION_MOVE -> {
                x = e.rawX - grabDX; y = e.rawY - grabDY; clamp(); place()
                trail.addLast(floatArrayOf(now.toFloat(), e.rawX, e.rawY))
                while (trail.size > 2 && now - trail.first()[0] > 120) trail.removeFirst()
                lastTouch = now
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false
                val moved = hypot(e.rawX - downX, e.rawY - downY)
                if (moved < 12 * density && now - downT > 600) { remove(); return true }   // долгое нажатие — убрать
                val f = trail.first()
                val dt = ((now - f[0]) / 1000f).coerceAtLeast(0.016f)
                vx = ((e.rawX - f[1]) / dt).coerceIn(-4000 * density, 4000 * density)
                vy = ((e.rawY - f[2]) / dt).coerceIn(-4000 * density, 4000 * density)
                if (moved < 12 * density) kick((if (Math.random() < 0.5) -1 else 1) * 300 * density, -80 * density)   // тап — подтолкнуть
                lastTouch = now
            }
        }
        return true
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!alive) return
        val dt = if (lastNs == 0L) 0.016f else ((frameTimeNanos - lastNs) / 1e9f).coerceIn(0f, 0.05f)
        lastNs = frameTimeNanos
        if (!held) {
            // катится по экрану с трением, отскакивает от краёв
            val fr = exp(-1.6f * dt)
            vx *= fr; vy *= fr
            if (speed < 8 * density) { vx = 0f; vy = 0f }
            x += vx * dt; y += vy * dt
            val maxX = (dm.widthPixels - size).toFloat(); val maxY = (dm.heightPixels - size).toFloat()
            if (x < 0f) { x = 0f; vx = abs(vx) * 0.6f; squash = 0.7f }
            if (x > maxX) { x = maxX; vx = -abs(vx) * 0.6f; squash = 0.7f }
            if (y < 24 * density) { y = 24 * density; vy = abs(vy) * 0.6f; squash = 0.7f }
            if (y > maxY) { y = maxY; vy = -abs(vy) * 0.6f; squash = 0.7f }
            place()
        }
        spin += vx * dt / (size * 0.4f) * 57.3f
        squash *= exp(-10f * dt)
        view.invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun clamp() {
        x = x.coerceIn(0f, (dm.widthPixels - size).toFloat().coerceAtLeast(0f))
        y = y.coerceIn(24 * density, (dm.heightPixels - size).toFloat().coerceAtLeast(24 * density))
    }

    private fun place() {
        if (params.x == x.toInt() && params.y == y.toInt()) return
        params.x = x.toInt(); params.y = y.toInt()
        try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
    }
}
