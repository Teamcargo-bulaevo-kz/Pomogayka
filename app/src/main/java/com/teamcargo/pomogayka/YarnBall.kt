package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.teamcargo.pomogayka.rig.Toy
import com.teamcargo.pomogayka.rig.YarnArt
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Клубок ниток — игрушка лисёнка. Живёт в своём маленьком окошке поверх экрана:
 * катится с трением, отскакивает от краёв, крутится. Его можно взять пальцем и бросить.
 * Убрать: перетащить в кружок внизу, долгое нажатие, двойной тап по питомцу или кнопка.
 */
class YarnBall(ctx: Context, private val wm: WindowManager, startCX: Float, startCY: Float, private val onGone: () -> Unit) :
    Choreographer.FrameCallback, Toy {

    private val density = ctx.resources.displayMetrics.density
    private val dm = ctx.resources.displayMetrics
    val size = (46 * density).toInt()
    var x = startCX - size / 2f; private set
    var y = startCY - size / 2f; private set
    var vx = 0f; var vy = 0f
    private var squash = 0f
    override var held = false; private set
    /** Когда его бросили пальцем — «принеси». */
    var flungAt = 0L; private set
    private var inTeeth = false
    override val gone get() = !alive
    /** Несёт в зубах: центр клубка здесь. */
    override fun carry(x: Float, y: Float) { if (!inTeeth) Tempo.wake(this); inTeeth = true; vx = 0f; vy = 0f; val nx = x - size / 2f; art.roll((nx - this.x) / (size * 1.2f), 0f, 0f); this.x = nx; this.y = y - size / 2f; place() }
    override fun drop() { if (inTeeth) { inTeeth = false; squash = 0.8f; vy = 60f * density; clamp(); place(); lastTouch = SystemClock.uptimeMillis() } }
    /** Когда клубок последний раз трогали (палец или лапа). */
    var lastTouch = SystemClock.uptimeMillis(); private set
    private var alive = true
    private var lastNs = 0L
    private var downT = 0L
    private var downX = 0f; private var downY = 0f
    private var grabDX = 0f; private var grabDY = 0f
    private val trail = ArrayDeque<FloatArray>()

    override val cx get() = x + size / 2f
    override val cy get() = y + size / 2f
    val bottom get() = y + size
    val speed get() = hypot(vx, vy)
    override val moving get() = held || speed > 40 * density

    private val art = YarnArt()
    private val rc = AndroidRigCanvas(ctx.resources, null, true)
    private var drawScale = 1f

    private val view = object : View(ctx) {
        override fun onDraw(c: Canvas) {
            val s = width / 100f
            c.save(); c.scale(s * drawScale, s * drawScale); c.translate(50f / drawScale - 50f, 50f / drawScale - 50f)
            rc.canvas = c; art.draw(rc, squash); rc.canvas = null
            c.restore()
        }
    }

    // ---------- «корзинка»: пока тащишь клубок, внизу появляется кружок — отпусти над ним, и клубок уберётся ----------
    private var bin: View? = null
    private var overBin = false
    private val binSize = (84 * density).toInt()
    private val binCX get() = dm.widthPixels / 2f
    private val binCY get() = dm.heightPixels - 96 * density

    private fun showBin() {
        if (bin != null) return
        val v = object : View(view.context) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: Canvas) {
                val r = width / 2f; val k = if (overBin) 0.96f else 0.76f
                p.style = Paint.Style.FILL; p.color = if (overBin) 0xF0E5536B.toInt() else 0xCC2B303A.toInt(); c.drawCircle(r, r, r * k, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f * density; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFFFFFFFF.toInt()
                val a = r * 0.26f; c.drawLine(r - a, r - a, r + a, r + a, p); c.drawLine(r + a, r - a, r - a, r + a, p)
            }
        }
        val lp = WindowManager.LayoutParams(binSize, binSize, params.type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = (binCX - binSize / 2f).toInt(); y = (binCY - binSize / 2f).toInt() }
        try { wm.addView(v, lp); bin = v } catch (_: Exception) {}
    }
    private fun hideBin() { bin?.let { try { wm.removeView(it) } catch (_: Exception) {} }; bin = null; overBin = false }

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
        vx += dvx; vy += dvy; squash = 1f; lastTouch = SystemClock.uptimeMillis(); if (alive) Tempo.wake(this)
    }

    fun remove() {
        if (!alive) return
        alive = false
        hideBin()
        Choreographer.getInstance().removeFrameCallback(this)
        try { wm.removeView(view) } catch (_: Exception) {}
        onGone()
    }

    private fun onTouch(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                Tempo.wake(this); held = true; inTeeth = false; downT = now; downX = e.rawX; downY = e.rawY
                grabDX = e.rawX - x; grabDY = e.rawY - y; vx = 0f; vy = 0f
                trail.clear(); trail.addLast(floatArrayOf(now.toFloat(), e.rawX, e.rawY))
                lastTouch = now
            }
            MotionEvent.ACTION_MOVE -> {
                val ox = x; val oy = y
                x = e.rawX - grabDX; y = e.rawY - grabDY; clamp(); place()
                art.roll((x - ox) / (size * 0.38f), (y - oy) / (size * 0.38f), 0f)
                if (hypot(e.rawX - downX, e.rawY - downY) > 12 * density) showBin()
                val over = hypot(cx - binCX, cy - binCY) < 62 * density
                if (over != overBin) { overBin = over; bin?.invalidate() }
                trail.addLast(floatArrayOf(now.toFloat(), e.rawX, e.rawY))
                while (trail.size > 2 && now - trail.first()[0] > 120) trail.removeFirst()
                lastTouch = now
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false
                if (overBin) { remove(); return true }
                hideBin()
                val moved = hypot(e.rawX - downX, e.rawY - downY)
                if (moved < 12 * density && now - downT > 600) { remove(); return true }   // долгое нажатие — убрать
                val f = trail.first()
                val dt = ((now - f[0]) / 1000f).coerceAtLeast(0.016f)
                vx = ((e.rawX - f[1]) / dt).coerceIn(-4000 * density, 4000 * density)
                vy = ((e.rawY - f[2]) / dt).coerceIn(-4000 * density, 4000 * density)
                if (moved < 12 * density) kick((if (Math.random() < 0.5) -1 else 1) * 300 * density, -80 * density)   // тап — подтолкнуть
                else flungAt = now
                lastTouch = now
            }
        }
        return true
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!alive) return
        if (!Tempo.due(frameTimeNanos, lastNs, gap())) { Choreographer.getInstance().postFrameCallback(this); return }
        val dt = if (lastNs == 0L) 0.016f else ((frameTimeNanos - lastNs) / 1e9f).coerceIn(0f, 0.1f)
        lastNs = frameTimeNanos
        if (!held && !inTeeth) {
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
        if (inTeeth) art.roll(0f, 0f, dt) else if (!held) art.roll(vx * dt / (size * 0.38f), vy * dt / (size * 0.38f), dt) else art.roll(0f, 0f, dt)
        drawScale += ((if (overBin) 0.6f else 1f) - drawScale) * (1f - exp(-14f * dt))
        squash *= exp(-10f * dt)
        view.invalidate()
        if (alive) Tempo.next(this, gap())
    }
    /** Лежит — перерисовываем реже, бережём батарею. */
    private fun gap() = if (held || inTeeth || speed > 0f || squash > 0.02f) Tempo.moving else Tempo.STILL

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
