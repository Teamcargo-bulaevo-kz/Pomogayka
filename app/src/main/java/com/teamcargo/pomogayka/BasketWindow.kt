package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.teamcargo.pomogayka.rig.Basket
import com.teamcargo.pomogayka.rig.DrawnFox

/**
 * Корзинка в своём окошке под питомцем: выпрыгивает, когда его взяли на руки, и ждёт внизу экрана.
 * Касания не ловит. Пока питомец внутри, корзинку рисует он сам, а это окошко спрятано.
 */
class BasketWindow(ctx: Context, private val wm: WindowManager, private val w: Int, private val h: Int) : Choreographer.FrameCallback {
    /** Левый верхний угол окна — как у окна питомца, который в ней сидит. */
    var x = 0f; private set
    var y = 0f; private set
    var shown = false; private set
    /** Питомца держат прямо над ней. */
    var hot = false
        set(v) { if (field != v) { field = v; tick() } }
    private var k = 0f; private var v = 0f; private var heat = 0f; private var t = 0f; private var lastNs = 0L; private var ticking = false
    private val rc = AndroidRigCanvas(ctx.resources, null, true)
    private val view = object : View(ctx) {
        override fun onDraw(c: Canvas) {
            if (!drawn) { drawn = true; android.util.Log.i("Pomogayka", "корзинка: нарисована через ${android.os.SystemClock.uptimeMillis() - shownAt} мс") }
            val u = width / 400f * DrawnFox.SCALE
            c.save(); c.translate(width / 2f, height - width * PetAvatarView.GROUND); c.scale(u, u); c.translate(-200f, -392f)
            rc.canvas = c; Basket.empty(rc, k, heat, t); rc.canvas = null
            c.restore()
        }
    }
    private val params = WindowManager.LayoutParams(
        w, h, if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; title = "pomogayka-basket"; alpha = 0f }

    init {
        if (Build.VERSION.SDK_INT >= 29) view.isForceDarkAllowed = false
        try { wm.addView(view, params) } catch (_: Exception) {}
    }

    fun place(nx: Float, ny: Float) {
        x = nx; y = ny; params.x = nx.toInt(); params.y = ny.toInt()
        try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    // Окно всегда на месте (под питомцем), но спрятанное — совсем прозрачное: окно, добавленное как GONE, в первый раз не показывалось
    private var shownAt = 0L; private var drawn = true
    private fun visible(on: Boolean) {
        val a = if (on) 1f else 0f
        if (params.alpha == a) return
        if (on) { shownAt = android.os.SystemClock.uptimeMillis(); drawn = false }
        params.alpha = a
        try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    /** Появиться; [now] — сразу целиком: питомец только что был внутри. */
    fun show(now: Boolean = false) {
        shown = true
        if (now) { k = 1f; v = 0f; heat = 0f }
        visible(true); view.invalidate(); tick()
    }
    fun hide(now: Boolean = false) {
        shown = false; hot = false
        if (now) { k = 0f; v = 0f; visible(false) } else tick()
    }
    fun remove() { ticking = false; Choreographer.getInstance().removeFrameCallback(this); try { wm.removeView(view) } catch (_: Exception) {} }

    private fun tick() { if (!ticking) { ticking = true; lastNs = 0L; Choreographer.getInstance().postFrameCallback(this) } }

    override fun doFrame(ns: Long) {
        if (!ticking) return
        if (!Tempo.due(ns, lastNs, Tempo.moving)) { Choreographer.getInstance().postFrameCallback(this); return }
        val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1e9f).coerceIn(0f, 0.04f); lastNs = ns
        t += dt; v += (((if (shown) 1f else 0f) - k) * 260f - v * 19f) * dt; k = (k + v * dt).coerceAtLeast(0f)
        heat += ((if (hot) 1f else 0f) - heat) * (dt * 12f).coerceAtMost(1f)
        if (!shown && k < 0.03f) { ticking = false; visible(false); return }
        view.invalidate()
        // встала и никого не ждёт — больше не перерисовываем
        if (shown && !hot && heat < 0.01f && kotlin.math.abs(k - 1f) < 0.002f && kotlin.math.abs(v) < 0.02f) { k = 1f; v = 0f; heat = 0f; ticking = false; return }
        Choreographer.getInstance().postFrameCallback(this)
    }
}
