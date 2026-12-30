package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Клубок из витков пряжи: настоящий шар в 3D, катится в любую сторону. Рисуется в квадрате 100×100. */
class YarnArt {
    // поворот шара (матрица 3×3)
    private var m = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private var time = 0f
    private var tx = 0f; private var ty = 0f      // куда тянется хвостик нитки
    private var spd = 0f

    /** Прокатиться на [dx],[dy] в долях радиуса. */
    fun roll(dx: Float, dy: Float, dt: Float) {
        time += dt
        val a = hypot(dx, dy)
        val k = 1f - exp(-6f * dt)
        val v = if (dt > 0f) min(1f, a / dt / 8f) else 0f
        spd += (v - spd) * k
        if (a > 1e-5f) {
            tx += (-dx / a - tx) * k * v; ty += (-dy / a - ty) * k * v
            // вращение вокруг оси, лежащей в плоскости экрана поперёк движения
            val ux = -dy / a; val uy = dx / a; val c = cos(a); val s = sin(a); val n = 1f - c
            val r = floatArrayOf(c + ux * ux * n, ux * uy * n, uy * s, ux * uy * n, c + uy * uy * n, -ux * s, -uy * s, ux * s, c)
            val o = FloatArray(9)
            for (i in 0..2) for (j in 0..2) o[i * 3 + j] = r[i * 3] * m[j] + r[i * 3 + 1] * m[3 + j] + r[i * 3 + 2] * m[6 + j]
            m = o
        }
    }

    private val seg = 30; private val pts = FloatArray(70)
    private val turnCos = FloatArray(seg + 1) { cos(PI.toFloat() * (2f * it / seg - 1f)) }; private val turnSin = FloatArray(seg + 1) { sin(PI.toFloat() * (2f * it / seg - 1f)) }
    private class Wrap(val x: Float, val y: Float, val z: Float, val hs: FloatArray)
    private val wraps = listOf(
        wrap(0.2f, 1f, 0.15f, FloatArray(9) { -0.88f + it * 0.22f }),
        wrap(1f, 0.35f, 0.3f, floatArrayOf(-0.44f, -0.22f, 0f, 0.22f, 0.44f)),
        wrap(-0.55f, 0.6f, 0.8f, floatArrayOf(-0.33f, -0.11f, 0.11f, 0.33f)),
        wrap(0.5f, 0.5f, -0.9f, floatArrayOf(-0.24f, 0f, 0.24f))
    )
    private fun wrap(x: Float, y: Float, z: Float, hs: FloatArray): Wrap { val l = sqrt(x * x + y * y + z * z); return Wrap(x / l, y / l, z / l, hs) }

    private fun disc(x: Float, y: Float, rx: Float, ry: Float) = ovalOf(x, y, rx, ry, 36)

    fun draw(c: RigCanvas, squash: Float) {
        Arena.frame()
        val r = 38f; val cx = 50f; val cy = 49f
        for (i in 0 until 4) c.fillPolygon(disc(cx, 90f, r * (0.95f - i * 0.12f), 6.5f - i), 0x16000000)
        val kx = 1f + squash * 0.13f; val ky = 1f - squash * 0.13f; val by = cy + r
        fun px(x: Float) = cx + x * r * kx
        fun py(y: Float) = by + (cy + y * r - by) * ky
        // хвостик нитки
        val rest = 1f - spd
        val ex = 0.75f * rest + tx * spd * 1.0f; val ey = 0.95f * rest + ty * spd * 0.9f
        val tail = FloatArray(24)
        for (i in 0 until 12) { val u = i / 11f
            tail[i * 2] = px(ex * (0.75f + 0.55f * u)) + 2.4f * sin(u * 7f + time * 3f) * u * -ey; tail[i * 2 + 1] = min(91f, py(ey * (0.75f + 0.45f * u)) + 2.4f * sin(u * 7f + time * 3f) * u * ex) }
        c.strokePolyline(tail, 6f, 0xFF8E1F3F.toInt()); c.strokePolyline(tail, 3.4f, 0xFFF0627E.toInt())
        // контур и основа
        c.fillPolygon(disc(px(0f), py(0f), (r + 3.4f) * kx, (r + 3.4f) * ky), 0xFF8E1F3F.toInt())
        c.fillPolygon(disc(px(0f), py(0f), (r + 0.6f) * kx, (r + 0.6f) * ky), 0xFFC93A5C.toInt())
        // витки: каждый — тёмный край, нитка и светлая жилка; следующий моток ложится поверх
        c.pushClip(disc(px(0f), py(0f), (r + 2.2f) * kx, (r + 2.2f) * ky))
        for ((wi, w) in wraps.withIndex()) {
            val nx = m[0] * w.x + m[1] * w.y + m[2] * w.z; val ny = m[3] * w.x + m[4] * w.y + m[5] * w.z; val nz = m[6] * w.x + m[7] * w.y + m[8] * w.z
            // базис в плоскости витка: точка, ближняя к зрителю, — посередине дуги
            var ax = -nx * nz; var ay = -ny * nz; var az = 1f - nz * nz
            val l = sqrt(ax * ax + ay * ay + az * az)
            if (l < 0.02f) { ax = 1f; ay = 0f; az = 0f } else { ax /= l; ay /= l; az /= l }
            val bx = ny * az - nz * ay; val byy = nz * ax - nx * az; val bz = nx * ay - ny * ax
            val main = if (wi % 2 == 0) 0xFFEE5B79.toInt() else 0xFFF77E95.toInt()
            for (h in w.hs) {
                val q = sqrt(1f - h * h) * 0.985f
                var m2 = 2      // первая пара — запас под конец нитки
                for (i in 0..seg) { val ct = turnCos[i] * q; val st = turnSin[i] * q
                    if (nz * h + az * ct + bz * st >= -0.02f) { pts[m2++] = px(nx * h + ax * ct + bx * st); pts[m2++] = py(ny * h + ay * ct + byy * st) } }
                if (m2 < 8) continue
                // концы уводим за край шара, чтобы нитка «уходила» назад, а не обрывалась
                val whole = m2 == (seg + 1) * 2 + 2
                if (!whole) { val c0x = px(0f); val c0y = py(0f)
                    pts[m2] = c0x + (pts[m2 - 2] - c0x) * 1.25f; pts[m2 + 1] = c0y + (pts[m2 - 1] - c0y) * 1.25f; m2 += 2
                    pts[0] = c0x + (pts[2] - c0x) * 1.25f; pts[1] = c0y + (pts[3] - c0y) * 1.25f }
                val from = if (whole) 2 else 0; val a = Arena.take(m2 - from); System.arraycopy(pts, from, a, 0, a.size)
                c.strokePolyline(a, 8.6f, 0xFFB02A4C.toInt()); c.strokePolyline(a, 6.2f, main); c.strokePolyline(a, 1.6f, 0x70FFE3E8)
            }
        }
        c.popClip()
        // объём: тень снизу справа, мягкий блик сверху слева
        val ball = listOf(disc(px(0f), py(0f), (r + 2f) * kx, (r + 2f) * ky))
        c.fillShapes(ball, px(-0.32f), py(-0.38f), r * 1.75f, 0.35f, 0x00701030, 0xB0701030.toInt())
        c.fillShapes(ball, px(-0.38f), py(-0.45f), r * 0.75f, 0f, 0x66FFFFFF, 0x00FFFFFF)
    }
}
