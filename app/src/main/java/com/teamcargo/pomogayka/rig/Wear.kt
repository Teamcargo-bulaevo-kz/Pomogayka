package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Точки на голове: вперёд, вниз, вбок (радиус головы 60) → экран. Одежда строится из них, поэтому поворачивается вместе с головой. */
internal class HeadSpace(private val at: (Float, Float, Float) -> Unit, private val x: () -> Float, private val y: () -> Float, private val depth: () -> Float,
                         /** Пятно на голове: угол вбок, угол вниз, полуоси; null — не видно. */
                         val patch: (Float, Float, Float, Float) -> FloatArray?, val on: (Float, Float) -> Float) {
    fun p(a: Float, b: Float, s: Float): FloatArray { at(a, b, s); return floatArrayOf(x(), y()) }
    /** Ближе ли точка к зрителю, чем середина головы. */
    fun near(a: Float, b: Float, s: Float): Float { at(a, b, s); return depth() }
    /** Кольцо вокруг головы на высоте [b]. */
    fun ring(b: Float, r: Float, da: Float = 0f, n: Int = 28) = FloatArray(n * 2).also { o -> for (i in 0 until n) { val t = 2f * PI.toFloat() * i / n; val q = p(cos(t) * r + da, b, sin(t) * r); o[i * 2] = q[0]; o[i * 2 + 1] = q[1] } }
    /** Передняя половина кольца — линией. */
    fun front(b: Float, r: Float, da: Float = 0f): FloatArray {
        val n = 40; val pts = ArrayList<FloatArray>(); var start = -1
        fun q(i: Int) = 2f * PI.toFloat() * i / n
        for (i in 0 until n) if (near(cos(q(i)) * r, b, sin(q(i)) * r) - near(0f, b, 0f) < 0f && near(cos(q(i + 1)) * r, b, sin(q(i + 1)) * r) - near(0f, b, 0f) >= 0f) start = i + 1
        for (k in 0..n / 2) pts += p(cos(q(start + k)) * r + da, b, sin(q(start + k)) * r)
        return FloatArray(pts.size * 2) { pts[it / 2][it % 2] }
    }
    fun last() = floatArrayOf(x(), y())
}

/** Выпуклая оболочка набора точек. */
internal fun hull(vararg polys: FloatArray): FloatArray {
    val p = ArrayList<FloatArray>(); for (q in polys) for (i in 0 until q.size / 2) p += floatArrayOf(q[i * 2], q[i * 2 + 1])
    p.sortWith(compareBy({ it[0] }, { it[1] }))
    fun cross(o: FloatArray, a: FloatArray, b: FloatArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
    val h = ArrayList<FloatArray>()
    for (pass in 0..1) { val base = h.size; for (q in if (pass == 0) p else p.asReversed()) { while (h.size >= base + 2 && cross(h[h.size - 2], h[h.size - 1], q) <= 0f) h.removeAt(h.size - 1); h += q }; h.removeAt(h.size - 1) }
    return FloatArray(h.size * 2) { h[it / 2][it % 2] }
}
private fun wider(p: FloatArray, w: Float): FloatArray { val n = p.size / 2; var cx = 0f; var cy = 0f; for (i in 0 until n) { cx += p[i * 2]; cy += p[i * 2 + 1] }; cx /= n; cy /= n
    return FloatArray(p.size) { val i = it / 2; val dx = p[i * 2] - cx; val dy = p[i * 2 + 1] - cy; val l = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.1f); if (it % 2 == 0) p[it] + dx / l * w else p[it] + dy / l * w } }

/** Наряды. Рисуются поверх головы, уши выглядывают из-за шапки. */
internal object Wear {
    private const val INK = 0xFF4A2A22.toInt()
    private fun solid(c: RigCanvas, p: FloatArray, light: Int, dark: Int, ink: Int = INK, w: Float = 3.4f) {
        c.fillPolygon(wider(p, w), ink); var x = 0f; var y = 1e9f; for (i in 0 until p.size / 2) { x += p[i * 2]; y = minOf(y, p[i * 2 + 1]) }
        c.fillShapes(listOf(p), x / (p.size / 2) - 10f, y + 4f, 78f, 0.1f, light, dark)
    }
    private fun fluff(c: RigCanvas, h: HeadSpace, b: Float, r: Float, size: Float, da: Float) {
        val f = h.front(b, r, da); val o = ArrayList<FloatArray>(); val g = ArrayList<FloatArray>()
        for (i in 0 until f.size / 2 step 2) { val s = size * (if (i % 4 == 0) 1f else 0.88f); o += ell(f[i * 2], f[i * 2 + 1], s + 3f, n = 16); g += ell(f[i * 2], f[i * 2 + 1], s, n = 16) }
        c.fillShapes(o, 0f, 0f, 0f, 0f, 0, INK); c.fillShapes(g, f[f.size / 2 / 2 * 2], f[1] - 10f, 90f, 0.2f, 0xFFFFFFFF.toInt(), 0xFFE3EAF4.toInt())
    }

    fun head(c: RigCanvas, h: HeadSpace, what: String, time: Float) {
        when (what) {
            "cap" -> {
                val dome = hull(h.ring(-40f, 46f, -4f), h.ring(-60f, 34f, -5f), h.ring(-73f, 14f, -6f)); solid(c, dome, 0xFF6FB7E8.toInt(), 0xFF2E78B7.toInt())
                c.pushClip(dome); for (q in 0..1) c.strokePolyline(h.front(-55f - q * 9f, 39f - q * 9f, -5f), if (q == 0) 5f else 3f, if (q == 0) 0xFFFFFFFF.toInt() else 0xCCFFFFFF.toInt()); c.popClip()
                val band = hull(h.ring(-34f, 51f, -3f), h.ring(-46f, 45f, -4f)); solid(c, band, 0xFFFFFFFF.toInt(), 0xFFDCE7F2.toInt())
                c.pushClip(band); val f = h.front(-34f, 52f, -3f); val g = h.front(-46f, 46f, -4f); for (i in 1 until f.size / 2 - 1 step 2) c.strokePolyline(floatArrayOf(f[i * 2], f[i * 2 + 1], g[i * 2], g[i * 2 + 1]), 1.6f, 0x66567A9A); c.popClip()
                val q = h.p(-6f, -80f, 0f); c.fillPolygon(ell(q[0], q[1], 14f), INK); c.fillShapes(listOf(ell(q[0], q[1], 11f)), q[0] - 4f, q[1] - 4f, 18f, 0.1f, 0xFFFFFFFF.toInt(), 0xFFD5E2F0.toInt())
            }
            "santa", "nightcap" -> {
                val red = what == "santa"; val sway = 3f * sin(time * 1.7f)
                val tip = h.p(-34f, -58f + sway, 36f); val mid = h.p(-16f, -94f, 12f)
                val cone = hull(h.ring(-42f, 44f, -4f), h.ring(-64f, 30f, -6f), ell(mid[0], mid[1], 9f, n = 14)); val tail = hull(ell(mid[0], mid[1], 9f, n = 14), ell(tip[0], tip[1], 5f, n = 12))
                val a = if (red) 0xFFF2584F.toInt() else 0xFF8FA6F2.toInt(); val b = if (red) 0xFFC2242C.toInt() else 0xFF4C5FB8.toInt()
                c.fillShapes(listOf(wider(cone, 3.4f), wider(tail, 3.4f)), 0f, 0f, 0f, 0f, 0, INK); c.fillShapes(listOf(cone, tail), mid[0] - 14f, mid[1] + 6f, 80f, 0.1f, a, b)
                if (!red) for ((u, v, w) in listOf(Triple(38f, -52f, 0f), Triple(30f, -66f, -14f), Triple(30f, -60f, 20f), Triple(16f, -80f, 2f))) { val q = h.p(u - 4f, v, w); c.fillPolygon(star(q[0], q[1], 4.6f), 0xFFFFE27A.toInt()) }
                c.fillPolygon(ell(tip[0], tip[1], 12f), INK); c.fillPolygon(ell(tip[0], tip[1], 9f), if (red) 0xFFFFFFFF.toInt() else 0xFFFFE9A8.toInt())
                fluff(c, h, -39f, 47f, 8f, -3f)
            }
            "propeller" -> {
                val dome = hull(h.ring(-40f, 46f, -2f), h.ring(-58f, 34f, -2f), h.ring(-68f, 14f, -2f)); val v = hull(h.p(50f, -35f, 26f), h.p(50f, -35f, -26f), h.p(76f, -31f, 14f), h.p(76f, -31f, -14f), h.p(70f, -31f, 22f), h.p(70f, -31f, -22f))
                solid(c, dome, 0xFFFFD95A.toInt(), 0xFFF0A92B.toInt()); c.pushClip(dome)
                for (q in 0..2) { val a = q * 2f * PI.toFloat() / 3f; val e = a + PI.toFloat() / 3f; val o = ArrayList<FloatArray>(); for (k in 0..4) { val t = a + (e - a) * k / 4; if (h.near(cos(t) * 46f, -40f, sin(t) * 46f) > h.near(0f, -40f, 0f) - 12f) o += h.p(cos(t) * 48f - 2f, -40f, sin(t) * 48f) }
                    if (o.size > 1) { o += h.p(-2f, -70f, 0f); c.fillPolygon(FloatArray(o.size * 2) { o[it / 2][it % 2] }, 0xFFE8505B.toInt()) } }
                c.popClip()
                if (h.near(60f, -31f, 0f) > h.near(0f, -31f, 0f) - 8f) solid(c, v, 0xFF5AB4E8.toInt(), 0xFF2F7FC0.toInt())
                val q = h.p(-2f, -70f, 0f); val t = h.p(-2f, -84f, 0f); c.strokePolyline(floatArrayOf(q[0], q[1], t[0], t[1]), 5f, INK)
                val w = 26f * cos(time * 13f); for (g in floatArrayOf(2.6f, 0f)) { c.fillPolygon(ell(t[0] - w / 2f, t[1] - 1f, abs(w) / 2f + 3f + g, 4.4f + g, 20), if (g > 0) INK else 0xFFE8505B.toInt()); c.fillPolygon(ell(t[0] + w / 2f, t[1] - 1f, abs(w) / 2f + 3f + g, 4.4f + g, 20), if (g > 0) INK else 0xFF5AB4E8.toInt()) }
                c.fillPolygon(ell(t[0], t[1] - 1f, 4f), 0xFFFFFFFF.toInt())
            }
            "crown" -> {
                fun spike(k: Int): Pair<FloatArray, Float> { val t = k * 2f * PI.toFloat() / 7f; val d = 0.45f; val a = h.p(cos(t - d) * 31f, -56f, sin(t - d) * 31f); val b = h.p(cos(t + d) * 31f, -56f, sin(t + d) * 31f); val e = h.p(cos(t) * 36f, -82f, sin(t) * 36f)
                    val z = h.near(cos(t) * 31f, -56f, sin(t) * 31f) - h.near(0f, -56f, 0f); return floatArrayOf(a[0], a[1], e[0], e[1], b[0], b[1]) to z }
                val s = (0 until 7).map { spike(it) }.sortedBy { it.second }
                fun put(q: Pair<FloatArray, Float>) { c.fillPolygon(wider(q.first, 4f), INK); c.fillPolygon(q.first, if (q.second < 0) 0xFFD9971E.toInt() else 0xFFFFCB3D.toInt()); c.fillPolygon(ell(q.first[2], q.first[3], 5.4f, n = 14), INK); c.fillPolygon(ell(q.first[2], q.first[3], 3.6f, n = 14), 0xFFFF6F91.toInt()) }
                for (q in s) if (q.second < 0) put(q)
                val body = hull(h.ring(-44f, 31f), h.ring(-58f, 31f)); solid(c, body, 0xFFFFE07A.toInt(), 0xFFF0B02B.toInt()); for (q in s) if (q.second >= 0) { c.fillPolygon(q.first, 0xFFFFCB3D.toInt()); put(q) }
                val f = h.front(-49f, 32f); for (k in 1..3) { val i = f.size / 2 * k / 4; c.fillPolygon(ell(f[i * 2], f[i * 2 + 1], 4.6f, n = 14), INK); c.fillPolygon(ell(f[i * 2], f[i * 2 + 1], 3f, n = 14), if (k == 2) 0xFF5AB4E8.toInt() else 0xFF7ED08A.toInt()) }
            }
            "takiya" -> {
                val body = hull(h.ring(-41f, 42f, -2f), h.ring(-62f, 36f, -2f)); solid(c, body, 0xFF2F9C8C.toInt(), 0xFF14645C.toInt()); val top = h.ring(-62f, 35f, -2f); c.fillPolygon(top, 0xFF3FB3A1.toInt())
                c.pushClip(body); c.strokePolyline(h.front(-43f, 43f, -2f), 3.4f, 0xFFFFD35A.toInt()); c.strokePolyline(h.front(-59f, 37f, -2f), 2.4f, 0xFFFFD35A.toInt())
                val lo = h.front(-46f, 42f, -2f); val hi = h.front(-57f, 38f, -2f); val z = ArrayList<Float>(); for (i in 0 until lo.size / 2) { val s = if (i % 2 == 0) lo else hi; z += s[i * 2]; z += s[i * 2 + 1] }; c.strokePolyline(z.toFloatArray(), 2.2f, 0xFFFFE9A8.toInt()); c.popClip()
            }
            "flower" -> if (h.on(-34f, -50f) > -0.15f) { val q = h.last()
                for (g in floatArrayOf(2.8f, 0f)) { for (k in 0 until 5) { val a = k * 2f * PI.toFloat() / 5f + 0.3f; c.fillPolygon(ell(q[0] + cos(a) * 10f, q[1] + sin(a) * 10f, 8f + g, n = 18), if (g > 0) 0xFFA83862.toInt() else 0xFFFF8FB4.toInt()) } }
                c.fillPolygon(ell(q[0], q[1], 7f, n = 18), 0xFFD9971E.toInt()); c.fillPolygon(ell(q[0], q[1], 5.4f, n = 18), 0xFFFFDB4D.toInt()) }
            "foam" -> { val o = ArrayList<FloatArray>(); val g = ArrayList<FloatArray>()
                for ((a, b, s, r) in listOf(listOf(4f, -56f, 0f, 21f), listOf(2f, -50f, 24f, 15f), listOf(2f, -50f, -24f, 16f), listOf(0f, -74f, 8f, 15f), listOf(0f, -70f, -12f, 13f), listOf(0f, -88f, 0f, 9f))) { val q = h.p(a, b, s); val r1 = r + 0.8f * sin(time * 3f + s); o += ell(q[0], q[1], r1 + 2.6f, n = 22); g += ell(q[0], q[1], r1, n = 22) }
                c.fillShapes(o, 0f, 0f, 0f, 0f, 0, 0xFF8FB4D6.toInt()); val q = h.p(0f, -70f, 0f); c.fillShapes(g, q[0] - 8f, q[1] - 8f, 58f, 0.2f, 0xFFFFFFFF.toInt(), 0xFFDCEBFA.toInt()) }
            else -> {}
        }
    }

    fun eyes(c: RigCanvas, h: HeadSpace, what: String) {
        if (what == "") return
        val ink = when (what) { "hearts" -> 0xFFD63A62.toInt(); "dark" -> 0xFF20222B.toInt(); else -> 0xFF5A3A2C.toInt() }
        for (q in floatArrayOf(1f, -1f)) if (h.on(q * 50f, -8f) > 0.02f) { val o = ArrayList<FloatArray>(); for (a in 0..4) if (h.on(q * (46f + a * 11f), -9f - a * 1.5f) > 0f) o += h.last(); if (o.size > 1) c.strokePolyline(FloatArray(o.size * 2) { o[it / 2][it % 2] }, 3.6f, ink) }
        if (h.on(0f, -8f) > 0.05f) { val o = FloatArray(14); for (i in 0..6) { h.on(-9f + i * 3f, -7f - 2.5f * (1f - abs(i - 3) / 3f)); val l = h.last(); o[i * 2] = l[0]; o[i * 2 + 1] = l[1] }; c.strokePolyline(o, 3.6f, ink) }
        for (q in floatArrayOf(1f, -1f)) {
            if (h.on(q * 26f, -5f) < 0.12f) continue; val m = h.last(); val p = h.patch(q * 26f, -5f, 19.5f, 21f) ?: continue
            if (what == "hearts") { val r = 1.12f; val w = p.indices.filter { it % 2 == 0 }.let { i -> i.maxOf { p[it] } - i.minOf { p[it] } } / 2f
                fun heart(g: Float) = FloatArray(52) { val t = (it / 2) * 2f * PI.toFloat() / 26; val s = sin(t); if (it % 2 == 0) m[0] + (w * r + g) * s * s * s else m[1] - (22f * r + g) / 16f * (13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t)) }
                c.fillPolygon(heart(3f), ink); c.fillPolygon(heart(0f), 0xD9FF7F9F.toInt()); c.strokePolyline(floatArrayOf(m[0] - w * 0.45f, m[1] - 8f, m[0] - w * 0.15f, m[1] - 13f), 3.4f, 0xCCFFFFFF.toInt()); continue }
            c.fillPolygon(p, if (what == "dark") 0xE62A2D3A.toInt() else 0x2EDDF3FF); c.strokePolyline(p + floatArrayOf(p[0], p[1]), 3.6f, ink)
            c.strokePolyline(floatArrayOf(m[0] - 9f, m[1] - 3f, m[0] - 2f, m[1] - 11f), 2.6f, if (what == "dark") 0x99FFFFFF.toInt() else 0xB3FFFFFF.toInt())
        }
    }

    /**
     * Наушники: дужка-лента через макушку и две мягкие чашки. Рисуются в два захода: [back] — то, что за головой
     * (потом его закроет сама голова), и то, что перед ней.
     */
    fun phones(c: RigCanvas, h: HeadSpace, back: Boolean): FloatArray? {
        val mid = h.near(0f, 0f, 0f); var far: FloatArray? = null
        // сбоку дужка уходит за голову ровно по её краю; анфас всё лежит почти в одной плоскости — там с запасом, чтобы не мигало
        val fr = abs(h.near(60f, 0f, 0f) - mid) / 60f; val slack = 16f * fr * fr
        fun behind(a: Float, b: Float, s: Float): Boolean = h.near(a, b, s) < mid - slack
        val n = 48; val w0 = 11.5f - 5f * fr * fr      // анфас видна толщина дужки, сбоку — её ширина
        fun ang(i: Int) = (-86f + 172f * i / n) * PI.toFloat() / 180f
        fun hidden(i: Int): Boolean { val a = ang(i); return behind(-3f, 4f - 67f * cos(a), 68f * sin(a)) }
        fun line(on: (Int) -> Boolean, w: Float, col: Int, up: Float = 0f) { val o = ArrayList<Float>()
            for (i in 0..n + 1) if (i <= n && on(i)) { val a = ang(i); val p = h.p(-3f, 4f - (67f + up) * cos(a), (68f + up) * sin(a)); o += p[0]; o += p[1] } else { if (o.size >= 4) c.strokePolyline(o.toFloatArray(), w, col); o.clear() } }
        fun layer(k: Int, on: (Int) -> Boolean) = when (k) { 0 -> line(on, w0 + 5.4f, INK); 1 -> line(on, w0, 0xFF6A4BD0.toInt()); else -> line(on, w0 * 0.34f, 0xFF9C80F2.toInt(), 0.8f) }
        if (back) for (k in 0..2) layer(k) { hidden(it) } else {
            // дальняя половина видна поверх ушей, пока не скроется за краем макушки
            var hole: FloatArray? = null
            if ((0..n).any { hidden(it) }) { val o = h.p(0f, 0f, 0f); val m = 40; val out = FloatArray((m + 6) * 2); val r = 62.5f; val big = 300f; var q = 0
                fun put(x: Float, y: Float) { out[q++] = o[0] + x; out[q++] = o[1] + y }
                for (i in 0..m) { val t = i * 2f * PI.toFloat() / m; put(r * sin(t), r * cos(t)) }
                put(0f, big); put(-big, big); put(-big, -big); put(big, -big); put(big, big); hole = out }
            for (k in 0..2) { layer(k) { !hidden(it) }
                hole?.let { c.pushClip(it); layer(k) { i -> abs(ang(i)) < 1.0f && (hidden(i) || (i > 0 && hidden(i - 1)) || (i < n && hidden(i + 1))) }; c.popClip() } }
        }
        fun disc(s: Float, r: Float): FloatArray { val o = FloatArray(56); for (i in 0 until 28) { val t = i * 2f * PI.toFloat() / 28; val p = h.p(-3f + cos(t) * r, 6f + sin(t) * r * 1.12f, s); o[i * 2] = p[0]; o[i * 2 + 1] = p[1] }; return o }
        for (q in floatArrayOf(1f, -1f)) if (behind(0f, 6f, q * 60f) == back) {
            solid(c, hull(disc(q * 53f, 13f), disc(q * 55f, 16.5f), disc(q * 58f, 18.5f), disc(q * 64f, 18.5f), disc(q * 67f, 16.5f), disc(q * 69f, 13f)), 0xFF6B5A7C.toInt(), 0xFF43364F.toInt(), w = 2.8f)      // мягкий амбушюр
            solid(c, hull(disc(q * 68f, 15.5f), disc(q * 71f, 15.3f), disc(q * 74f, 13.5f), disc(q * 76.5f, 10.5f), disc(q * 78f, 6f)), 0xFFB9A2FA.toInt(), 0xFF7C5CE0.toInt(), w = 2.2f)      // корпус
            if (!back && abs(h.near(0f, 6f, q * 73f) - mid) > 34f) { c.fillPolygon(disc(q * 77f, 8f), 0xFF8F72EA.toInt()); c.fillPolygon(disc(q * 78.5f, 4f), 0xFFE4DAFF.toInt()) }
            if (back) far = wider(hull(disc(q * 54f, 19f), disc(q * 78f, 12f)), 5f)
        }
        return far
    }

    private fun star(x: Float, y: Float, r: Float) = FloatArray(20) { val a = -PI.toFloat() / 2f + (it / 2) * PI.toFloat() / 5f; val q = if (it / 2 % 2 == 0) r else r * 0.45f; if (it % 2 == 0) x + cos(a) * q else y + sin(a) * q }
}

/** Вещи для заботы и занятий: миска, ванночка, книжка, геймпад, записка, зонт, батарейка. */
internal object Things {
    private const val INK = 0xFF4A2A22.toInt()
    private fun box(x0: Float, y0: Float, x1: Float, y1: Float, r: Float): FloatArray { val o = ArrayList<Float>(); for ((cx, cy, a) in listOf(Triple(x1 - r, y0 + r, -90f), Triple(x1 - r, y1 - r, 0f), Triple(x0 + r, y1 - r, 90f), Triple(x0 + r, y0 + r, 180f))) for (i in 0..5) { val t = (a + i * 18f) * PI.toFloat() / 180f; o += cx + cos(t) * r; o += cy + sin(t) * r }; return o.toFloatArray() }
    private fun turn(p: FloatArray, cx: Float, cy: Float, a: Float, k: Float = 1f) = FloatArray(p.size) { val i = it / 2 * 2; val x = p[i] * k; val y = p[i + 1] * k; if (it % 2 == 0) cx + x * cos(a) - y * sin(a) else cy + x * sin(a) + y * cos(a) }

    /** Миска у лап; [food] 1 — полная. */
    fun bowl(c: RigCanvas, k: Float, food: Float, pet: String) {
        val x = 200f; val y = 400f; val w = 46f * k; val h = 26f * k; val rim = y - h
        val wall = floatArrayOf(x - w, rim, x + w, rim, x + w * 0.8f, y - 3f, x + w * 0.66f, y, x - w * 0.66f, y, x - w * 0.8f, y - 3f)
        c.fillPolygon(ell(x, rim, w + 4f, 11f * k + 3.4f), INK); c.fillPolygon(ell(x, rim, w, 11f * k), 0xFF9DC6EE.toInt()); c.fillPolygon(ell(x, rim + 2f, w - 5f, 8f * k), 0xFF5E88B4.toInt())
        if (food > 0.03f) { val b = ArrayList<FloatArray>(); val n = 3 + (food * 8).toInt()
            for (i in 0 until n) { val a = i * 2.4f; val r = 0.7f * kotlin.math.sqrt((i + 0.3f) / 11f); b += ell(x + cos(a) * r * w, rim - 2f - 12f * food * (1f - r) * k + sin(a) * r * 7f, 9f * k, 7f * k, 14) }
            c.fillShapes(b.map { wider(it, 2f) }, 0f, 0f, 0f, 0f, 0, 0xFF6B3A1C.toInt()); c.fillShapes(b, x - 10f, rim - 14f, 50f, 0.1f, if (pet == "fox") 0xFFE86A7A.toInt() else 0xFFD9A066.toInt(), if (pet == "fox") 0xFFB3304B.toInt() else 0xFF9A6233.toInt()) }
        c.fillPolygon(wider(wall, 3.4f), INK); c.fillShapes(listOf(wall), x - 16f, rim + 2f, 80f * k, 0.1f, 0xFFC4E2FF.toInt(), 0xFF6FA8DC.toInt())
        val m = rim + h * 0.55f
        when (pet) { "cat" -> { c.fillPolygon(ell(x - 3f, m, 10f * k, 5.5f * k), 0xFFFFFFFF.toInt()); c.fillPolygon(floatArrayOf(x + 5f, m, x + 14f * k, m - 5f * k, x + 14f * k, m + 5f * k), 0xFFFFFFFF.toInt()) }
            "dog" -> { c.strokePolyline(floatArrayOf(x - 8f, m, x + 8f, m), 5f, 0xFFFFFFFF.toInt()); for (q in -1..1 step 2) for (v in -1..1 step 2) c.fillPolygon(ell(x + q * 9f, m + v * 3f, 3.6f, n = 12), 0xFFFFFFFF.toInt()) }
            else -> { c.fillPolygon(ell(x, m + 2f, 6f, 5f, 14), 0xFFFFFFFF.toInt()); for (q in -1..1) c.fillPolygon(ell(x + q * 6.5f, m - 5f + abs(q) * 2f, 2.7f, n = 12), 0xFFFFFFFF.toInt()) } }
    }

    private const val RIM = 336f
    /** Где питомца видно, когда он в ванночке: над краем. */
    val OPEN = floatArrayOf(-300f, RIM + 8f, -300f, -500f, 700f, -500f, 700f, RIM + 8f, 312f, RIM + 8f, 292f, 390f, 108f, 390f, 88f, RIM + 8f)
    fun tubBack(c: RigCanvas, k: Float) { c.fillPolygon(ell(200f, RIM, 118f * k, 25f * k), INK); c.fillPolygon(ell(200f, RIM, 114f * k, 21f * k), 0xFFFFFFFF.toInt()); c.fillPolygon(ell(200f, RIM + 3f, 106f * k, 16f * k), 0xFF8CCBF0.toInt()) }
    fun tubFront(c: RigCanvas, k: Float, foam: Float, t: Float) {
        fun q(x: Float, y: Float) = floatArrayOf(200f + (x - 200f) * k, 394f + (y - 394f) * k)
        for (s in -1..1 step 2) { val a = q(200f + s * 66f, 384f); c.fillPolygon(ell(a[0], a[1] + 6f, 13f * k, 9f * k), INK); c.fillPolygon(ell(a[0], a[1] + 6f, 9.6f * k, 5.8f * k), 0xFFFFCB3D.toInt()) }
        val o = ArrayList<Float>(); for (i in 0..24) { val a = PI.toFloat() * i / 24; val p = q(200f - cos(a) * 114f, RIM + sin(a) * 21f); o += p[0]; o += p[1] }; for (i in 0..16) { val a = PI.toFloat() * i / 16; val p = q(200f + cos(a) * 88f, 366f + sin(a) * 22f); o += p[0]; o += p[1] }
        val w = o.toFloatArray(); c.fillPolygon(wider(w, 3.4f), INK); c.fillShapes(listOf(w), 160f, RIM + 14f, 170f * k, 0.1f, 0xFFFFFFFF.toInt(), 0xFFF3B9CB.toInt())
        c.strokePolyline(FloatArray(50) { o[it] }, 6f * k, 0xFFFFFFFF.toInt())
        if (foam > 0.05f) { val b = ArrayList<FloatArray>(); for (i in 0..10) { val a = PI.toFloat() * (0.06f + 0.88f * i / 10); val p = q(200f - cos(a) * 106f, RIM + 2f + sin(a) * 19f); b += ell(p[0], p[1] - 5f * foam, (11f + 5f * sin(i * 2.3f) + sin(t * 2f + i)) * foam * k, n = 18) }
            c.fillShapes(b.map { wider(it, 2.4f) }, 0f, 0f, 0f, 0f, 0, 0xFF8FB4D6.toInt()); c.fillShapes(b, 170f, RIM - 10f, 130f, 0.2f, 0xFFFFFFFF.toInt(), 0xFFDCEBFA.toInt())
            for (i in 0..5) { val u = (t * 0.32f + i * 0.17f) % 1f; val x = 200f + (i * 47 % 170 - 85) + 10f * sin(t * 2f + i); val y = RIM - 20f - 150f * u; val r = (5f + i % 3 * 2.5f) * k * foam; val a = ((1f - u) * 200).toInt() shl 24
                c.fillPolygon(ell(x, y, r + 1.4f, n = 18), a or 0x6FA8DC); c.fillPolygon(ell(x, y, r, n = 18), a or 0xDFF2FF); c.fillPolygon(ell(x - r * 0.35f, y - r * 0.35f, r * 0.28f, n = 10), a or 0xFFFFFF) } }
    }

    /** Раскрытая книжка; [flip] 0..1 — страница переворачивается. */
    fun book(c: RigCanvas, k: Float, flip: Float) {
        val x = 200f; val y = 398f; val w = 62f * k; val h = 46f * k
        fun page(u: Float, lift: Float) = floatArrayOf(x, y - h + 5f, x + w * u * 0.55f, y - h - 4f - lift, x + w * u, y - h + 1f - lift, x + w * u * 1.06f, y - 5f - lift * 0.4f, x + w * u * 0.55f, y - 9f, x, y)
        for (q in -1..1 step 2) { val p = page(q.toFloat(), 0f); c.fillPolygon(FloatArray(p.size) { if (it % 2 == 0) p[it] + q * 3f else p[it] + 3f }.let { wider(it, 3.4f) }, INK); c.fillPolygon(FloatArray(p.size) { if (it % 2 == 0) p[it] + q * 3f else p[it] + 3f }, 0xFFE8505B.toInt()) }
        for (q in -1..1 step 2) { c.fillPolygon(page(q.toFloat(), 0f), 0xFFFFFBF0.toInt()); for (l in 0..3) { val yy = y - h + 13f + l * 8f * k; c.strokePolyline(floatArrayOf(x + q * w * 0.14f, yy, x + q * w * 0.5f, yy - 5f, x + q * w * (if (l == 3) 0.6f else 0.88f), yy - 3f), 2.2f, 0x99A08C7A.toInt()) } }
        if (flip in 0.01f..0.99f) { val u = cos(flip * PI.toFloat()); c.fillPolygon(wider(page(u, 22f * sin(flip * PI.toFloat())), 1.6f), 0xFF9A8464.toInt()); c.fillPolygon(page(u, 22f * sin(flip * PI.toFloat())), 0xFFFFFFFF.toInt()) }
        c.strokePolyline(floatArrayOf(x, y - h + 5f, x, y), 2.4f, 0x994A2A22.toInt())
    }

    fun pad(c: RigCanvas, k: Float, t: Float, hot: Float) {
        val x = 200f + 2.5f * sin(t * 9f) * hot; val y = 380f
        val b = listOf(ell(x - 34f * k, y + 3f, 21f * k, 19f * k), ell(x + 34f * k, y + 3f, 21f * k, 19f * k), box(x - 40f * k, y - 15f * k, x + 40f * k, y + 11f * k, 9f * k))
        c.fillShapes(b.map { wider(it, 3.4f) }, 0f, 0f, 0f, 0f, 0, 0xFF26283A.toInt()); c.fillShapes(b, x - 12f, y - 16f, 76f, 0.1f, 0xFF7A83B8.toInt(), 0xFF4B5288.toInt())
        c.strokePolyline(floatArrayOf(x - 40f * k, y - 1f, x - 24f * k, y - 1f), 5f * k, 0xFFFFFFFF.toInt()); c.strokePolyline(floatArrayOf(x - 32f * k, y - 9f * k, x - 32f * k, y + 7f * k), 5f * k, 0xFFFFFFFF.toInt())
        val cols = intArrayOf(0xFFFF6F7D.toInt(), 0xFFFFD95A.toInt(), 0xFF7ED08A.toInt(), 0xFF6FB7E8.toInt()); val on = (t * 5f).toInt() % 4
        for (i in 0..3) { val a = i * PI.toFloat() / 2; c.fillPolygon(ell(x + 32f * k + cos(a) * 8.5f * k, y - 1f + sin(a) * 8.5f * k, (if (i == on && hot > 0.3f) 5f else 4f) * k, n = 14), cols[i]) }
    }

    /** Записка: water, bed, clock, pause. (x, y) — верх листка, его держат зубами. */
    fun note(c: RigCanvas, x: Float, y: Float, what: String, t: Float) {
        val a = 0.09f * sin(t * 2.6f); fun p(q: FloatArray) = turn(q, x, y, a)
        val sheet = p(floatArrayOf(-31f, -6f, 31f, -6f, 31f, 44f, 21f, 54f, -31f, 54f)); c.fillPolygon(wider(sheet, 3f), INK); c.fillPolygon(sheet, 0xFFFFFBEA.toInt()); c.fillPolygon(p(floatArrayOf(31f, 44f, 21f, 54f, 20f, 43f)), 0xFFE6D9B4.toInt())
        when (what) {
            "water" -> { c.fillPolygon(p(floatArrayOf(-13f, 6f, 13f, 6f, 9f, 42f, -9f, 42f)), 0xFF5B7F9E.toInt()); c.fillPolygon(p(floatArrayOf(-10.4f, 8.6f, 10.4f, 8.6f, 7f, 39.4f, -7f, 39.4f)), 0xFFEAF6FF.toInt()); c.fillPolygon(p(floatArrayOf(-9.4f, 17f, 9.4f, 17f, 7f, 39.4f, -7f, 39.4f)), 0xFF58B7F0.toInt()) }
            "bed" -> { val m = p(floatArrayOf(0f, 24f)); c.fillPolygon(ell(m[0], m[1], 17f), 0xFFE2A72A.toInt()); c.fillPolygon(ell(m[0], m[1], 14.6f), 0xFFFFD95A.toInt()); c.fillPolygon(ell(m[0] + 8f, m[1] - 5f, 14f), 0xFFFFFBEA.toInt()) }
            "clock" -> { val m = p(floatArrayOf(0f, 24f)); c.fillPolygon(ell(m[0], m[1], 18f), 0xFFE8505B.toInt()); c.fillPolygon(ell(m[0], m[1], 14f), 0xFFFFFFFF.toInt()); c.strokePolyline(floatArrayOf(m[0], m[1] - 9f, m[0], m[1], m[0] + 7f, m[1] + 4f), 3f, INK) }
            else -> for (q in -1..1 step 2) c.strokePolyline(p(floatArrayOf(q * 8f, 11f, q * 8f, 37f)), 7f, 0xFF4F9E6B.toInt())
        }
    }

    fun umbrella(c: RigCanvas, k: Float, t: Float, front: Boolean) {
        val x = 214f; val top = 150f - 0f; val r = 92f * k; val y = top + 34f * (1f - k)
        if (!front) { c.strokePolyline(floatArrayOf(x + 40f, 386f, x + 6f, y), 8f, INK); c.strokePolyline(floatArrayOf(x + 40f, 386f, x + 6f, y), 4.4f, 0xFFC98B4C.toInt()); return }
        for (i in 0..11) { val u = (t * 1.5f + i * 0.37f) % 1f; val dx = 60f + (i * 53 % 330); val a = (sin(PI.toFloat() * u) * 200).toInt() shl 24; if (dx < x - r || dx > x + r || u < 0.2f) c.strokePolyline(floatArrayOf(dx, 70f + 300f * u, dx - 3f, 84f + 300f * u), 3.4f, a or 0x58A8E0) }
        val o = ArrayList<Float>(); for (i in 0..20) { val a = PI.toFloat() * i / 20; o += x - cos(a) * r; o += y - sin(a) * 54f * k }
        for (s in 3 downTo 0) for (i in 0..5) { val a = PI.toFloat() * i / 5; val cx = x + r * (1f - 2f * (3 - s) / 4f) - r / 4f; o += cx + r / 4f * cos(a); o += y - 7f * sin(a) }
        val p = o.toFloatArray(); c.fillPolygon(wider(p, 3.4f), INK); c.fillShapes(listOf(p), x - 20f, y - 46f, 110f, 0.1f, 0xFFFF9DB0.toInt(), 0xFFE0486C.toInt())
        for (s in -1..1) c.strokePolyline(FloatArray(18) { val u = (it / 2) / 8f; if (it % 2 == 0) x + s * r * 0.5f * sin(u * PI.toFloat() / 2f) else y - 53f * k * cos(u * PI.toFloat() / 2f) }, 2.2f, 0x99FFFFFF.toInt())
        c.fillPolygon(ell(x, y - 56f * k, 4.6f), INK)
    }

    /** Батарейка рядом с питомцем; [level] 0..1, [charge] — заряжается. */
    fun battery(c: RigCanvas, k: Float, level: Float, charge: Boolean, x: Float, t: Float) {
        val y = 340f + 3f * sin(t * 3f); val w = 21f * k; val h = 36f * k
        c.fillPolygon(box(x - 9f * k, y - h - 9f * k, x + 9f * k, y - h + 6f, 3f * k), INK); c.fillPolygon(wider(box(x - w, y - h, x + w, y + h, 8f * k), 3.4f), INK); c.fillPolygon(box(x - w, y - h, x + w, y + h, 8f * k), 0xFFF4F7FB.toInt())
        val u = if (charge) level + (1f - level) * ((t * 0.5f) % 1f) else level; val col = if (charge || level > 0.3f) 0xFF62C46B.toInt() else if (sin(t * 6f) > 0f) 0xFFF0504C.toInt() else 0xFFF79A92.toInt()
        val b = y + h - 4f * k; val hh = (2f * h - 8f * k) * u.coerceIn(0.08f, 1f); c.fillPolygon(box(x - w + 4f * k, b - hh, x + w - 4f * k, b, 4f * k), col)
        if (charge) { val z = floatArrayOf(3f, -20f, -11f, 3f, -1f, 3f, -4f, 20f, 11f, -4f, 1f, -4f); val s = FloatArray(12) { if (it % 2 == 0) x + z[it] * k else y + z[it] * k }; c.fillPolygon(wider(s, 3f), INK); c.fillPolygon(s, 0xFFFFDB4D.toInt()) }
    }

    /** Одеяло поверх спящего: [shape] — очертания тела. */
    fun blanket(c: RigCanvas, shape: FloatArray, k: Float) {
        val big = wider(shape, 9f); val p = FloatArray(big.size) { if (it % 2 == 1) minOf(big[it], 394f) else big[it] }
        var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; for (i in 0 until p.size / 2) { x0 = minOf(x0, p[i * 2]); x1 = max(x1, p[i * 2]); y0 = minOf(y0, p[i * 2 + 1]) }
        val cut = 394f - (394f - y0 + 6f) * k; c.pushClip(floatArrayOf(x0 - 9f, cut, x1 + 9f, cut, x1 + 9f, 402f, x0 - 9f, 402f)); c.fillPolygon(wider(p, 3.4f), 0xFF3B4C8A.toInt()); c.fillShapes(listOf(p), x0 + 40f, y0, 170f, 0.1f, 0xFF9DBBFF.toInt(), 0xFF5F7FD6.toInt())
        c.pushClip(p); for (i in 0..8) for (j in 0..3) { val x = x0 + 12f + i * 25f + (j % 2) * 12f; val y = y0 + 16f + j * 21f; c.fillPolygon(FloatArray(20) { val a = -PI.toFloat() / 2f + (it / 2) * PI.toFloat() / 5f; val q = if (it / 2 % 2 == 0) 5.4f else 2.4f; if (it % 2 == 0) x + cos(a) * q else y + sin(a) * q }, 0xCCFFF3B8.toInt()) }
        c.popClip(); c.popClip()
    }
}
