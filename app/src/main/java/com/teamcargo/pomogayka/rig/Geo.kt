package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Многоразовые массивы точек. За кадр рисуются десятки контуров; если под каждый просить новую память,
 * телефону приходится её постоянно убирать — и картинка подрагивает. Здесь массивы живут от кадра к кадру:
 * [frame] вызывается в начале рисования, и всё, что выдали в прошлый раз, раздаётся заново.
 * Хранить выданный массив дольше кадра нельзя.
 */
internal object Arena {
    private class Shelf { val items = ArrayList<FloatArray>(); var used = 0; var stamp = 0 }
    private const val TOP = 1200
    private val shelves = arrayOfNulls<Shelf>(TOP)
    private var stamp = 0
    private var owner: Thread? = null

    fun frame() { owner = Thread.currentThread(); stamp++ }

    /** Массив ровно из [size] чисел; внутри — что угодно, заполнить надо целиком. */
    fun take(size: Int): FloatArray {
        if (size >= TOP || Thread.currentThread() !== owner) return FloatArray(size)
        val s = shelves[size] ?: Shelf().also { shelves[size] = it }
        if (s.stamp != stamp) { s.stamp = stamp; s.used = 0 }
        if (s.used < s.items.size) return s.items[s.used++]
        val a = FloatArray(size)
        if (s.used < 256) { s.items += a; s.used++ }      // рисуют без [frame] — не копим
        return a
    }
}

/** Готовые точки единичной окружности: n штук подряд (cos, sin). Синусы для каждого овала заново не считаются. */
private val circles = arrayOfNulls<FloatArray>(97)
internal fun circle(n: Int): FloatArray {
    if (n < circles.size) circles[n]?.let { return it }
    val o = FloatArray(n * 2); for (i in 0 until n) { val t = 2f * PI.toFloat() * i / n; o[i * 2] = cos(t); o[i * 2 + 1] = sin(t) }
    if (n < circles.size) circles[n] = o
    return o
}

internal fun ovalOf(cx: Float, cy: Float, rx: Float, ry: Float, n: Int): FloatArray {
    val out = Arena.take(n * 2); val u = circle(n); var i = 0
    while (i < out.size) { out[i] = cx + rx * u[i]; out[i + 1] = cy + ry * u[i + 1]; i += 2 }
    return out
}

/** Дуга вокруг (cx, cy): [n]+1 точка от угла [from], всего на [span]. Угол наращивается поворотом, а не синусами на каждую точку. */
private fun arcTo(out: FloatArray, at: Int, cx: Float, cy: Float, r: Float, from: Double, span: Double, n: Int): Int {
    var c = cos(from); var s = sin(from); val dc = cos(span / n); val ds = sin(span / n); var k = at
    for (i in 0..n) { out[k++] = cx + c.toFloat() * r; out[k++] = cy + s.toFloat() * r; val q = c * dc - s * ds; s = s * dc + c * ds; c = q }
    return k
}

/** Капсула: два круга с общей касательной. Без касательной край срезан углом, а если малый круг внутри большого — форма скачет. */
internal fun capsuleOf(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float): FloatArray {
    val a = atan2(by - ay, bx - ax).toDouble(); val d = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay))
    val f = (if (d < 0.01f) (if (ar >= br) 0f else PI.toFloat()) else acos(((ar - br) / d).coerceIn(-1f, 1f))).toDouble()
    val n = 14; val out = Arena.take((n + 1) * 4)
    val k = arcTo(out, 0, ax, ay, ar, a + f, 2.0 * (PI - f), n); arcTo(out, k, bx, by, br, a - f, 2.0 * f, n)
    return out
}

private val keepX = FloatArray(64); private val keepY = FloatArray(64); private val keepR = FloatArray(64)
private val normal = FloatArray(4 * 64); private val trace = FloatArray(4000)
/**
 * Цепочка кругов (хвост) одним контуром: две боковые линии и закруглённые концы. Рисовать каждый круг отдельно —
 * в шесть раз больше точек при той же картинке. Круги от [from] до [to] включительно, каждый шире на [w].
 */
internal fun chainOf(cx: FloatArray, cy: FloatArray, cr: FloatArray, from: Int, to: Int, w: Float): FloatArray {
    // круги, целиком спрятанные в соседнем, не нужны (хвост смотрит на зрителя)
    var m = 0
    for (i in from..to) {
        val x = cx[i]; val y = cy[i]; val r = cr[i] + w; var hidden = false
        while (m > 0) {
            val dx = x - keepX[m - 1]; val dy = y - keepY[m - 1]; val d = sqrt(dx * dx + dy * dy)
            if (d + r <= keepR[m - 1] + 0.02f) { hidden = true; break }
            if (d + keepR[m - 1] <= r + 0.02f) m-- else break
        }
        if (!hidden) { keepX[m] = x; keepY[m] = y; keepR[m++] = r }
    }
    if (m < 2) return ovalOf(keepX[0], keepY[0], keepR[0], keepR[0], 32)
    // касательные отрезков: наклон нормали учитывает, что хвост то толще, то тоньше
    for (i in 0 until m - 1) {
        val dx = keepX[i + 1] - keepX[i]; val dy = keepY[i + 1] - keepY[i]; val d = sqrt(dx * dx + dy * dy)
        val ux = dx / d; val uy = dy / d; val c = ((keepR[i] - keepR[i + 1]) / d).coerceIn(-1f, 1f); val s = sqrt(1f - c * c)
        normal[i * 4] = ux * c - uy * s; normal[i * 4 + 1] = uy * c + ux * s; normal[i * 4 + 2] = ux * c + uy * s; normal[i * 4 + 3] = uy * c - ux * s
    }
    val o = trace; var k = 0; val last = m - 2
    for (i in 0..last) {
        if (i > 0) k = joint(o, k, i, normal[i * 4 - 4], normal[i * 4 - 3], normal[i * 4], normal[i * 4 + 1])
        for (e in i..i + 1) { o[k++] = keepX[e] + normal[i * 4] * keepR[e]; o[k++] = keepY[e] + normal[i * 4 + 1] * keepR[e] }
    }
    k = cap(o, k, m - 1, normal[last * 4], normal[last * 4 + 1], normal[last * 4 + 2], normal[last * 4 + 3])
    for (i in last downTo 0) {
        if (i < last) k = joint(o, k, i + 1, normal[i * 4 + 6], normal[i * 4 + 7], normal[i * 4 + 2], normal[i * 4 + 3])
        for (e in i + 1 downTo i) { o[k++] = keepX[e] + normal[i * 4 + 2] * keepR[e]; o[k++] = keepY[e] + normal[i * 4 + 3] * keepR[e] }
    }
    k = cap(o, k, 0, normal[2], normal[3], normal[0], normal[1])
    val out = Arena.take(k); System.arraycopy(o, 0, out, 0, k); return out
}
/** Стык двух отрезков: снаружи изгиба — дуга, изнутри — через середину круга, иначе там останется дырочка. */
private fun joint(o: FloatArray, at: Int, i: Int, ax: Float, ay: Float, bx: Float, by: Float): Int {
    var k = at; val cross = ax * by - ay * bx; if (abs(cross) < 0.002f && ax * bx + ay * by > 0f) return k
    if (cross >= 0f) { o[k++] = keepX[i]; o[k++] = keepY[i]; return k }
    val a = atan2(cross, ax * bx + ay * by).toDouble(); val n = (abs(a) / 0.2).toInt(); if (n == 0) return k
    return arcTo(o, k, keepX[i], keepY[i], keepR[i], atan2(ay, ax).toDouble(), a, n)
}
private fun cap(o: FloatArray, at: Int, i: Int, ax: Float, ay: Float, bx: Float, by: Float): Int {
    var a = atan2(ax * by - ay * bx, ax * bx + ay * by).toDouble(); if (a > 0) a -= 2 * PI
    return arcTo(o, at, keepX[i], keepY[i], keepR[i], atan2(ay, ax).toDouble(), a, 1 + (abs(a) / 0.2).toInt())
}

/** Выпуклая оболочка нескольких контуров. */
internal fun hull(polys: List<FloatArray>): FloatArray {
    var n = 0; for (q in polys) n += q.size / 2
    val xs = Arena.take(n); val ys = Arena.take(n); var k = 0
    for (q in polys) { var i = 0; while (i < q.size) { xs[k] = q[i]; ys[k++] = q[i + 1]; i += 2 } }
    // сортировка Шелла: слева направо, при равных — сверху вниз
    var gap = n / 2
    while (gap > 0) { for (i in gap until n) { val x = xs[i]; val y = ys[i]; var j = i; while (j >= gap && (xs[j - gap] > x || xs[j - gap] == x && ys[j - gap] > y)) { xs[j] = xs[j - gap]; ys[j] = ys[j - gap]; j -= gap }; xs[j] = x; ys[j] = y }; gap /= 2 }
    val hx = Arena.take(n * 2 + 2); val hy = FloatArray(n * 2 + 2); var h = 0
    for (pass in 0..1) { val base = h
        for (t in 0 until n) { val i = if (pass == 0) t else n - 1 - t; val x = xs[i]; val y = ys[i]
            while (h >= base + 2 && (hx[h - 1] - hx[h - 2]) * (y - hy[h - 2]) - (hy[h - 1] - hy[h - 2]) * (x - hx[h - 2]) <= 0f) h--
            hx[h] = x; hy[h++] = y }
        h-- }
    val o = Arena.take(h * 2); for (i in 0 until h) { o[i * 2] = hx[i]; o[i * 2 + 1] = hy[i] }
    return o
}
