package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Всё нарисованное сжимается и сдвигается целиком: масштаб вокруг точки (px, py) и сдвиг. */
internal class Stage : RigCanvas {
    lateinit var out: RigCanvas
    private var ax = 1f; private var bx = 0f; private var ay = 1f; private var by = 0f; private var w = 1f
    fun set(o: RigCanvas, px: Float, py: Float, kx: Float, ky: Float, tx: Float, ty: Float): Stage {
        out = o; ax = kx; bx = px - px * kx + tx; ay = ky; by = py - py * ky + ty; w = sqrt(abs(kx * ky)).coerceIn(0.05f, 1.3f); return this
    }
    private fun map(p: FloatArray): FloatArray { val o = Arena.take(p.size); var i = 0; while (i < o.size) { o[i] = p[i] * ax + bx; o[i + 1] = p[i + 1] * ay + by; i += 2 }; return o }
    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {}
    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {}
    override fun pushClip(poly: FloatArray) = out.pushClip(map(poly))
    override fun popClip() = out.popClip()
    override fun fillPolygon(poly: FloatArray, argb: Int) = out.fillPolygon(map(poly), argb)
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) = out.strokePolyline(map(pts), width * w, argb)
    override fun strokeLines(lines: List<FloatArray>, width: Float, argb: Int) = out.strokeLines(lines.map { map(it) }, width * w, argb)
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) =
        out.fillShapes(polys.map { map(it) }, cx * ax + bx, cy * ay + by, r * max(ax, ay), hold, inner, outer)
}

internal fun ell(x: Float, y: Float, rx: Float, ry: Float = rx, n: Int = 40) = ovalOf(x, y, rx, ry, n)

/** Плетёная корзинка с подушкой: домик питомца. Земля — y = 392, середина — x = 200, как у самого питомца. */
object Basket {
    private const val X = 200f; private const val RIM = 334f; private const val RX = 112f; private const val RY = 24f; private const val BOT = 386f; private const val BX = 88f
    private val INK = 0xFF6B4320.toInt(); private val DARK = 0xFF9C6431.toInt(); private val MID = 0xFFC98B4C.toInt(); private val LIGHT = 0xFFE6B574.toInt()

    /** Дуга обода: [a]..[b] в долях π. */
    private fun arc(rx: Float, ry: Float, y: Float, a: Float, b: Float, n: Int = 24) = FloatArray((n + 1) * 2) {
        val t = PI.toFloat() * (a + (b - a) * (it / 2) / n); if (it % 2 == 0) X + cos(t) * rx else y + sin(t) * ry
    }

    /** Где питомца видно: над корзинкой и внутри неё, но не под ней. */
    val OPEN = floatArrayOf(-300f, RIM + 6f, -300f, -500f, 700f, -500f, 700f, RIM + 6f, X + RX, RIM + 6f) + arc(BX, 10f, BOT - 8f, 0f, 1f) + floatArrayOf(X - RX, RIM + 6f)

    /** Задняя стенка и подушка — рисуется до питомца. */
    fun back(c: RigCanvas) {
        for (q in 0..5) c.fillPolygon(ell(X - 4f, 391f, 104f - q * 7f, 13f - q * 1.2f), 0x0B2A1A10)
        c.fillPolygon(ell(X, RIM, RX + 8f, RY + 8f), INK); c.fillPolygon(ell(X, RIM, RX + 5f, RY + 5f), MID)
        c.fillPolygon(ell(X, RIM + 2f, RX - 5f, RY - 3f), 0xFF7A4A22.toInt())
        // подушка пышно выглядывает изнутри
        c.fillShapes(listOf(ell(X - 46f, RIM + 6f, 50f, 19f), ell(X + 46f, RIM + 6f, 50f, 19f), ell(X, RIM + 2f, 62f, 20f)), X, RIM - 12f, 110f, 0.1f, 0xFFFFD9DF.toInt(), 0xFFF4A3B4.toInt())
        weave(c, arc(RX + 1.5f, RY + 2f, RIM, 1.02f, 1.98f))
    }

    /** Передняя стенка — рисуется поверх питомца, он выглядывает над ней. */
    fun front(c: RigCanvas) {
        val top = arc(RX + 2f, RY, RIM, 1f, 0f); val low = arc(BX, 14f, BOT - 6f, 0f, 1f)
        val wall = top + low
        c.fillPolygon(arc(RX + 5f, RY + 2f, RIM, 1f, 0f) + arc(BX + 4f, 17f, BOT - 6f, 0f, 1f), INK)
        c.fillShapes(listOf(wall), X - 34f, RIM + 8f, 190f, 0.05f, LIGHT, DARK)
        c.pushClip(wall)
        // плетение: ряды прутьев со сдвигом через один
        for (r in rows) { c.strokePolyline(r.seam, 1.8f, 0x9A6B4320.toInt()); c.strokeLines(r.light, 7f, 0x66FFE3B5); c.strokeLines(r.dark, 9f, 0x7A6B4320) }
        c.popClip()
        // край подушки свешивается наружу, поверх — обод и сердечко
        c.strokePolyline(arc(RX + 2f, RY, RIM, 0f, 1f), 14f, INK); c.strokePolyline(arc(RX + 2f, RY, RIM, 0f, 1f), 9.5f, MID)
        weave(c, arc(RX + 2f, RY, RIM, 0.02f, 0.98f))
        val hx = X; val hy = RIM + RY + 20f
        for (g in floatArrayOf(2.6f, 0f)) c.fillPolygon(FloatArray(48) { val t = (it / 2) * 2f * PI.toFloat() / 24; val st = sin(t); val s = (13f + g) * 0.062f
            if (it % 2 == 0) hx + s * 16f * st * st * st else hy - s * (13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t)) }, if (g > 0f) 0xFF8E2F45.toInt() else 0xFFFF6F91.toInt())
    }
    /** Косые стежки по ободу. */
    private fun weave(c: RigCanvas, p: FloatArray) {
        c.strokeLines(p.asList().chunked(4).filter { it.size == 4 }.map { floatArrayOf(it[0] - 3f, it[1] - 3.5f, it[0] + 3f, it[1] + 3.5f) }, 2f, 0xB0FFE3B5.toInt())
    }
    // плетение не меняется — считается один раз
    private class Row(val seam: FloatArray, val light: List<FloatArray>, val dark: List<FloatArray>)
    private val rows by lazy { (0..4).map { row ->
        val u = (row + 0.7f) / 5.2f; val rx = RX + (BX - RX) * u; val ry = RY + (14f - RY) * u; val y = RIM + (BOT - 6f - RIM) * u + 3f
        val at = (0..9).map { (it + (if (row % 2 == 0) 0.25f else 0.75f)) / 10f }
        Row(arc(rx, ry, y + 5.5f, 0f, 1f), at.map { arc(rx, ry, y, it, it + 0.052f, 5) }, at.map { arc(rx, ry, y + 1f, it + 0.066f, it + 0.074f, 2) }) } }

    private val stage = Stage()
    /** Пустая корзинка. [k] — размер 0..1 (с перелётом), [hot] — питомца держат прямо над ней: раскрывается навстречу. */
    fun empty(c: RigCanvas, k: Float, hot: Float, t: Float) {
        if (k < 0.02f) return
        Arena.frame()
        val s = stage.set(c, X, 392f, k * (1f + 0.10f * hot), k * (1f - 0.05f * hot + 0.03f * hot * sin(t * 12f)), 0f, 0f)
        back(s); front(s)
        if (hot > 0.05f) for (q in -1..1) {   // стрелочка «сюда»
            val y = 262f + 7f * sin(t * 8f); if (q == 0) { val a = floatArrayOf(X - 15f, y, X, y + 15f, X + 15f, y); s.strokePolyline(a, 12f, ((hot * 255).toInt() shl 24) or 0xFFFFFF); s.strokePolyline(a, 6.5f, ((hot * 255).toInt() shl 24) or 0xF7953F) }
        }
    }
}

/** Игрушки в лапах: ведёрко попкорна и клавиатура. */
internal object Toys {
    /** Ведёрко попкорна у ног. */
    fun popcorn(c: RigCanvas, x: Float, k: Float) {
        if (k < 0.03f) return
        val y = 394f; val h = 50f * k; val a = 24f * k; val b = 17f * k
        val w = floatArrayOf(x - a, y - h, x + a, y - h, x + b, y, x - b, y)
        val corn = listOf(ell(x - 14f * k, y - h - 3f * k, 10f * k, n = 14), ell(x + 13f * k, y - h - 3f * k, 10f * k, n = 14), ell(x, y - h - 9f * k, 12f * k, n = 14), ell(x - 6f * k, y - h - 14f * k, 7f * k, n = 12), ell(x + 8f * k, y - h - 12f * k, 7f * k, n = 12))
        c.fillShapes(corn.map { grow(it, x, y - h - 6f * k, 1.12f) }, 0f, 0f, 0f, 0f, 0, 0xFFB98A2E.toInt()); c.fillShapes(corn, x - 5f, y - h - 12f, 26f * k, 0.1f, 0xFFFFFBEA.toInt(), 0xFFFFDF8A.toInt())
        c.fillPolygon(floatArrayOf(x - a - 2.6f, y - h - 2f, x + a + 2.6f, y - h - 2f, x + b + 2.6f, y + 2.5f, x - b - 2.6f, y + 2.5f), 0xFF8E2331.toInt()); c.fillPolygon(w, 0xFFFFFAF3.toInt())
        for (i in 0..2) { val u0 = i * 0.4f; val u1 = u0 + 0.2f
            c.fillPolygon(floatArrayOf(x - a + 2 * a * u0, y - h, x - a + 2 * a * u1, y - h, x - b + 2 * b * u1, y, x - b + 2 * b * u0, y), 0xFFE5485D.toInt()) }
    }
    private fun grow(p: FloatArray, cx: Float, cy: Float, k: Float) = FloatArray(p.size) { if (it % 2 == 0) cx + (p[it] - cx) * k else cy + (p[it] - cy) * k }
    fun kernel(c: RigCanvas, x: Float, y: Float) { c.fillPolygon(ell(x, y, 7.4f, n = 14), 0xFFB98A2E.toInt()); c.fillPolygon(ell(x - 2f, y, 4.4f, n = 12), 0xFFFFFBEA.toInt()); c.fillPolygon(ell(x + 2.4f, y - 1f, 3.8f, n = 12), 0xFFFFE9A8.toInt()) }

    private val KEYS = intArrayOf(0xFFFF8FA3.toInt(), 0xFFFFC95C.toInt(), 0xFF8FD694.toInt(), 0xFF7FB8FF.toInt(), 0xFFC9A2F2.toInt())
    /** Игрушечная клавиатура перед питомцем; [down] — какая кнопка сейчас нажата (−1 — никакая). */
    fun keyboard(c: RigCanvas, k: Float, down: Int) {
        if (k < 0.03f) return
        fun q(x: Float, y: Float) = 200f + (x - 200f) * k to 398f + (y - 398f) * k
        fun quad(x0: Float, x1: Float, y0: Float, x2: Float, x3: Float, y1: Float): FloatArray { val a = q(x0, y0); val b = q(x1, y0); val d = q(x3, y1); val e = q(x2, y1); return floatArrayOf(a.first, a.second, b.first, b.second, d.first, d.second, e.first, e.second) }
        c.fillPolygon(quad(122f, 278f, 366f, 108f, 292f, 404f), 0xFF39404F.toInt()); c.fillPolygon(quad(125f, 275f, 368.5f, 112f, 288f, 398f), 0xFFE8EDF6.toInt())
        for (row in 0..2) for (i in 0..8) {
            val y0 = 371f + row * 9f; val y1 = y0 + 7f
            fun ex(y: Float): Float { return 73f + (y - 368f) * 0.42f }
            fun x(u: Float, y: Float): Float { return 200f + (u * 2f - 1f) * ex(y) }
            val a = (i + 0.1f) / 9f; val b = (i + 0.9f) / 9f; val hit = row * 9 + i == down; val d = if (hit) 1.6f else 0f
            c.fillPolygon(quad(x(a, y0), x(b, y0), y0 + d, x(a, y1), x(b, y1), y1 + d), if (hit) 0xFFFFFFFF.toInt() else KEYS[(i * 2 + row * 3) % 5])
        }
    }

    /** Буквы, вылетающие из-под лап: набор штрихов в квадрате −1..1. */
    val GLYPHS = listOf(
        listOf(floatArrayOf(-0.8f, 1f, 0f, -1f, 0.8f, 1f), floatArrayOf(-0.45f, 0.25f, 0.45f, 0.25f)),                         // А
        listOf(floatArrayOf(-0.8f, 1f, -0.8f, -1f, 0f, 0.3f, 0.8f, -1f, 0.8f, 1f)),                                              // М
        listOf(floatArrayOf(-0.8f, -1f, 0.8f, -1f), floatArrayOf(0f, -1f, 0f, 1f)),                                              // Т
        listOf(floatArrayOf(-0.7f, -1f, 0.7f, 1f), floatArrayOf(0.7f, -1f, -0.7f, 1f)),                                          // Х
        listOf(floatArrayOf(-0.7f, 1f, -0.7f, -1f), floatArrayOf(0.7f, 1f, 0.7f, -1f), floatArrayOf(-0.7f, 0f, 0.7f, 0f)),         // Н
        listOf(floatArrayOf(0.6f, -1f, -0.6f, -1f, -0.6f, 1f, 0.6f, 1f), floatArrayOf(-0.6f, 0f, 0.4f, 0f)),                       // Е
        listOf(floatArrayOf(-0.7f, 1f, -0.7f, -1f), floatArrayOf(0.7f, -1f, -0.7f, 0f, 0.7f, 1f))                                 // К
    )
    /** «ГАВ!» в квадратиках шириной 1. */
    val WOOF = listOf(
        floatArrayOf(-1.75f, 0.6f, -1.75f, -0.6f, -1.05f, -0.6f), floatArrayOf(-0.75f, 0.6f, -0.35f, -0.6f, 0.05f, 0.6f), floatArrayOf(-0.6f, 0.2f, -0.1f, 0.2f),
        floatArrayOf(0.4f, 0.6f, 0.4f, -0.6f, 0.85f, -0.55f, 0.95f, -0.3f, 0.8f, -0.05f, 0.4f, -0.02f, 0.9f, 0.05f, 1.02f, 0.32f, 0.88f, 0.57f, 0.4f, 0.6f), floatArrayOf(1.6f, -0.65f, 1.52f, 0.15f), floatArrayOf(1.5f, 0.56f, 1.51f, 0.57f)
    )
    fun bone(c: RigCanvas, x: Float, y: Float, a: Float) {
        val ca = cos(a); val sa = sin(a); fun p(u: Float, v: Float) = x + u * ca - v * sa to y + u * sa + v * ca
        fun set(g: Float): List<FloatArray> { val o = ArrayList<FloatArray>()
            for (u in -1..1 step 2) for (v in -1..1 step 2) { val q = p(u * 17f, v * 5.5f); o += ell(q.first, q.second, 6.6f + g, n = 16) }
            val h = 4.6f + g; val b = listOf(p(-17f, -h), p(17f, -h), p(17f, h), p(-17f, h)); o += FloatArray(8) { if (it % 2 == 0) b[it / 2].first else b[it / 2].second }; return o }
        c.fillShapes(set(2.2f), 0f, 0f, 0f, 0f, 0, 0xFF9A8464.toInt()); c.fillShapes(set(0f), x - 5f, y - 6f, 34f, 0.2f, 0xFFFFFFFF.toInt(), 0xFFF3E6CC.toInt())
    }
}

/**
 * Чем занят хозяин. Знает только то, что говорит система: когда нажимали и листали, какой звук играет (музыка или видео),
 * идёт ли звонок и какого рода программа открыта (игра, видео, новости) — но не что в ней написано.
 */
class Attention {
    private val keys = ArrayDeque<Long>(); private val scrolls = ArrayDeque<Long>(); private val taps = ArrayDeque<Long>(); private val turns = ArrayDeque<Long>()
    private var videoSince = 0L; private var musicSince = 0L; private var musicEnd = 0L; private var callSince = 0L; private var appSince = 0L; private var lastScroll = 0L
    private var state = ""
    var keyCount = 0; private set
    var scrollCount = 0; private set
    /** Перелистнули: одно движение пальца — один раз. */
    var pageCount = 0; private set
    /** Какого рода программа открыта: game, video, audio, social, news или пусто — неизвестно. */
    var app = ""; private set
    val lastKey get() = keys.lastOrNull() ?: 0L
    private fun add(q: ArrayDeque<Long>, t: Long) { q.addLast(t); while (q.size > 24) q.removeFirst() }
    private fun count(q: ArrayDeque<Long>, now: Long, ms: Long) = q.count { now - it < ms }

    fun key(now: Long) { add(keys, now); keyCount++ }
    /** Прокрутка приходит пачкой событий: пока она не прервалась, это одно движение. */
    fun scroll(now: Long) {
        if (now - lastScroll > 450 || now - (turns.lastOrNull() ?: 0L) > 1_500) { if (now - (turns.lastOrNull() ?: 0L) > 1_900) pageCount++; add(turns, now) }
        lastScroll = now; val l = scrolls.lastOrNull(); if (l != null && now - l < 260) return; add(scrolls, now); scrollCount++
    }
    /** Коснулись где-то на экране, неизвестно зачем: частые касания подряд — печатает, размеренные — листает. В игре это просто игра. */
    fun tap(now: Long) { if (app == "game") return; add(taps, now); if (count(taps, now, 3_500) >= 8) key(now) else if (count(taps, now, 14_000) >= 5) scroll(now) }
    fun video(on: Boolean, now: Long) { if (!on) videoSince = 0L else if (videoSince == 0L) videoSince = now }
    fun music(on: Boolean, now: Long) { if (on) { if (musicSince == 0L) musicSince = now; musicEnd = now } else if (now - musicEnd > 4_000) musicSince = 0L }
    fun call(on: Boolean, now: Long) { if (!on) callSince = 0L else if (callSince == 0L) callSince = now }
    fun open(kind: String, now: Long) { if (kind != app) { app = kind; appSince = now; if (kind == "game") { taps.clear(); keys.clear() } } }

    /** Играет музыка (пауза между песнями не считается). Может идти вместе с любым занятием. */
    fun musicOn(now: Long) = musicSince != 0L && now - musicSince > 3_000
    /** Лучше помолчать: звонок, видео, музыка или игра. */
    fun quiet(now: Long) = callSince != 0L || videoSince != 0L || musicSince != 0L || app == "game"

    /** Читает: листает не спеша, с долгими остановками. */
    private fun reading(now: Long): Boolean {
        val p = ArrayList<Long>(); for (t in turns) if (p.isEmpty() || t - p.last() > 1_900) p += t
        val last = p.lastOrNull() ?: return false; if (now - last > (if (state == "read") 90_000 else 45_000) || count(turns, now, 9_000) >= 4) return false
        val need = if (app == "news" || state == "read") 2 else 3
        val recent = p.takeLast(need); return recent.size == need && recent.zipWithNext().all { (a, b) -> b - a in 3_500..60_000 }
    }

    /** "call", "type", "game", "video", "scroll", "read" или пусто. Чтобы не дёргаться, начинается не сразу и кончается с задержкой. */
    fun mode(now: Long): String {
        val typing = count(keys, now, 7_000) >= 4 || (state == "type" && now - lastKey < 5_000)
        val scrolling = count(turns, now, 12_000) >= 3 && count(turns, now, 5_000) >= 1 || (state == "scroll" && now - lastScroll < 10_000)
        state = when {
            callSince != 0L && now - callSince > 1_500 -> "call"
            typing -> "type"
            app == "game" && now - appSince > 3_000 -> "game"
            videoSince != 0L && now - videoSince > 2_500 -> "video"
            reading(now) -> "read"
            scrolling -> "scroll"
            else -> ""
        }
        return state
    }
    /** Листает так быстро, что голова кругом. */
    fun frantic(now: Long) = count(scrolls, now, 9_000) >= 13
}

/**
 * Сценарий корзинки, общий для телефона и компьютера.
 * Убрать: запрыгнул, устроился, зевнул, уснул и через [STAY] секунд пропал вместе с корзинкой.
 * Позвать ([out]): корзинка появилась, он проснулся, зевнул, потянулся наружу и выпрыгнул.
 * Координаты — точка на земле под лапами; [size] — ширина окна питомца.
 */
class NestShow(val out: Boolean, private val x0: Float, private val y0: Float, private val x1: Float, private val y1: Float, size: Float, startAt: Float = 0f) {
    companion object { const val STAY = 15f; const val POP = 0.9f }
    var x = x0; private set
    var y = y0; private set
    /** Подъём в долях ширины окна. */
    var lift = 0f; private set
    /** Питомец внутри: корзинку рисует он сам. Иначе она стоит отдельно ([alone]) или её нет. */
    var inside = out; private set
    var alone = !out; private set
    var sleep = out; private set
    var gone = out && startAt < POP * 0.2f; private set
    var landed = out; private set
    var done = false; private set
    var face = "sleepy"; private set
    var crouch = 0f; private set
    var stretch = 0f; private set
    /** Смотрит на хозяина. */
    var toUser = false; private set
    private val cues = ArrayDeque<String>()
    fun takeImpulse(): String? = cues.removeFirstOrNull()
    private var t = startAt
    private val fly = 0.66f + (sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0)) / size * 0.10f).coerceAtMost(0.6f)
    private fun ease(v: Float): Float { val c = v.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }

    fun update(dt: Float) {
        val was = t; t += dt
        fun at(q: Float) = was < q && t >= q
        if (out) {
            gone = t < POP * 0.2f; sleep = t < 1.9f; val go = 5.5f
            face = if (t < 4.5f) "sleepy" else if (t < go) "curious" else "excited"; toUser = t in 2.0f..(go - 0.4f)
            if (at(1.5f)) cues += "flick"; if (at(2.3f)) cues += "yawn"; if (at(4.8f)) cues += "listenR"
            crouch = 0.9f * ease((t - go + 0.35f) / 0.3f) * (1f - ease((t - go) / 0.08f))
            val u = ((t - go) / fly).coerceIn(0f, 1f); lift = 0.42f * sin(PI.toFloat() * u); stretch = if (u > 0f && u < 1f) 0.7f else 0f
            alone = u > 0.30f; inside = u < 0.42f; val k = ease((u - 0.42f) / 0.58f)
            x = x0 + (x1 - x0) * k; y = y0 + (y1 - y0) * k
            if (u >= 1f) { done = true; cues += "land" }
            return
        }
        val u = (t / fly).coerceIn(0f, 1f); val k = ease(u / 0.60f)
        x = x0 + (x1 - x0) * k; y = y0 + (y1 - y0) * k; lift = 0.42f * sin(PI.toFloat() * u); stretch = if (u < 1f) 0.7f else 0f
        inside = u >= 0.60f; alone = u < 0.74f
        if (u >= 1f && !landed) { landed = true; cues += "thud" }
        val s = t - fly
        sleep = s > 4.6f; toUser = s in 0f..4.6f; face = if (s < 1.9f) "happy" else if (s < 4.6f) "sleepy" else "neutral"
        if (at(fly + 0.5f)) cues += "hearts"; if (at(fly + 2.1f)) cues += "yawn"
        gone = s >= STAY; done = s >= STAY + 0.9f
    }
}
