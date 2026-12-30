package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.teamcargo.pomogayka.rig.DrawnFox

/** Кладёт детей в ряд и переносит на новую строку, когда не помещаются. */
class Flow(ctx: Context, private val gap: Int) : ViewGroup(ctx) {
    private fun arrange(width: Int, put: ((View, Int, Int) -> Unit)?): Int {
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i); if (v.visibility == GONE) continue
            if (x > 0 && x + v.measuredWidth > width) { x = 0; y += line + gap; line = 0 }
            put?.invoke(v, x, y); x += v.measuredWidth + gap; line = maxOf(line, v.measuredHeight)
        }
        return y + line
    }
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(w, arrange(w, null))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { arrange(r - l) { v, x, y -> v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight) } }
}

/**
 * Полянка вверху приложения. Пока приложение открыто, питомец гуляет здесь, а не по кнопкам.
 * Когда он выключен — спит тут в корзинке, нарисованный: видно, кого выбрали и какого окраса.
 */
class YardView(ctx: Context, private val night: Boolean) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    private val rc = AndroidRigCanvas(resources, null, true)
    private val rig = DrawnFox()
    private var last = 0L
    /** Показывать спящего в корзинке. */
    var sleeper = false; set(v) { field = v; last = 0L; invalidate() }
    fun pet(id: String, coat: String?) { rig.setPet(id, coat); repeat(8) { rig.update(0.05f) }; invalidate() }

    init { rig.boxOn(true); rig.heading = 90f; rig.lie = 1f; rig.sleep = 1f; repeat(60) { rig.update(0.05f) }; clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 22 * d) } }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val g = h - 34 * d
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, if (night) 0xFF1E2A44.toInt() else 0xFFCBE9FA.toInt(), if (night) 0xFF33415F.toInt() else 0xFFF1FAFD.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p); p.shader = null
        if (night) { p.color = 0xFFF6E7B0.toInt(); c.drawCircle(w - 40 * d, 32 * d, 13 * d, p); p.color = 0xFF22304C.toInt(); c.drawCircle(w - 46 * d, 28 * d, 12 * d, p); p.color = 0xCCFFFFFF.toInt(); for (i in 0 until 14) c.drawCircle((i * 73 % 97) / 97f * w, (i * 41 % 53) / 53f * g * 0.7f, (0.8f + i % 3 * 0.4f) * d, p) }
        else { p.color = 0xFFFFD968.toInt(); c.drawCircle(w - 40 * d, 32 * d, 14 * d, p); p.color = 0xE6FFFFFF.toInt(); for ((cx, cy, s) in listOf(Triple(0.2f, 26f, 1f), Triple(0.58f, 40f, 0.75f))) for ((dx, r) in listOf(-15f to 8f, 0f to 12f, 15f to 9f)) c.drawCircle(cx * w + dx * s * d, (cy - r * 0.3f) * d, r * s * d, p) }
        path.reset(); path.moveTo(0f, g + 4 * d); path.quadTo(w * 0.28f, g - 10 * d, w * 0.55f, g + 2 * d); path.quadTo(w * 0.8f, g + 10 * d, w, g - 4 * d); path.lineTo(w, h); path.lineTo(0f, h); path.close()
        p.color = if (night) 0xFF3E5B40.toInt() else 0xFFA9D98B.toInt(); c.drawPath(path, p)
        p.color = if (night) 0xFF4B6B4B.toInt() else 0xFF8CC76E.toInt(); p.strokeWidth = 1.6f * d; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 16) { val x = (i * 61 % 101) / 101f * w; val y = g + (9 + i * 37 % 20) * d; c.drawLine(x, y, x - 2 * d, y - 6 * d, p); c.drawLine(x, y, x + 2.5f * d, y - 7 * d, p) }
        p.style = Paint.Style.FILL
        for (i in 0 until 6) { val x = (i * 47 % 89) / 89f * w + 9 * d; val y = g + (12 + i * 23 % 15) * d; p.color = if (i % 2 == 0) 0xFFFFFFFF.toInt() else 0xFFFFB3C7.toInt(); for (k in 0 until 5) { val a = k * 1.2566f; c.drawCircle(x + 2.4f * d * kotlin.math.cos(a), y + 2.4f * d * kotlin.math.sin(a), 1.7f * d, p) }; p.color = 0xFFFFC93C.toInt(); c.drawCircle(x, y, 1.5f * d, p) }
        if (!sleeper) return
        val now = SystemClock.uptimeMillis(); if (last != 0L) rig.update(((now - last) / 1000f).coerceIn(0f, 0.1f)); last = now
        val u = 96 * d / 400f * DrawnFox.SCALE
        c.save(); c.translate(w / 2f, h - 12 * d); c.scale(u, u); c.translate(-200f, -392f); rc.canvas = c; rig.draw(rc); rc.canvas = null; c.restore()
        if (isShown) postInvalidateDelayed(60)
    }
}
