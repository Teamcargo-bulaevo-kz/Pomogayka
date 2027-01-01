package com.teamcargo.pomogayka.rig

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/**
 * Полоска на экране: край окна, кнопки, строки списка, разделитель.
 * Горизонтальная: y = [at], x от [from] до [to]. Вертикальная: x = [at], y от [from] до [to].
 */
class Bar(val vertical: Boolean, val at: Float, val from: Float, val to: Float) {
    val length get() = to - from
}

/** «Каркас» экрана: из прямоугольников элементов или прямо из картинки — набор полосок, по которым можно лазить. */
object ScreenFrame {
    /** Края экрана есть всегда, даже если больше ничего не известно. */
    fun edges(l: Float, t: Float, r: Float, b: Float) = listOf(Bar(true, l, t, b), Bar(true, r, t, b), Bar(false, b, l, r))

    /** [rects] — по четыре числа (лево, верх, право, низ). Верх прямоугольника — полка, бока — стенки. */
    fun fromRects(rects: List<FloatArray>, w: Float, h: Float, minLen: Float): List<Bar> {
        val out = ArrayList<Bar>()
        for (q in rects) {
            val l = q[0].coerceIn(0f, w); val r = q[2].coerceIn(0f, w); val t = q[1].coerceIn(0f, h); val b = q[3].coerceIn(0f, h)
            if (r - l < 1f || b - t < 1f) continue
            if (q[1] > h * 0.02f && r - l >= minLen) out += Bar(false, t, l, r)
            if (b - t >= minLen) {
                if (l > w * 0.03f) out += Bar(true, l, t, b)
                if (r < w * 0.97f) out += Bar(true, r, t, b)
            }
        }
        return merge(out, minLen * 0.12f)
    }

    /**
     * Ищет длинные прямые границы в картинке экрана. [skip] — прямоугольники, которые не смотреть
     * (сам питомец, клубок): линия сквозь них считается продолжающейся.
     */
    fun fromPixels(px: IntArray, w: Int, h: Int, minLen: Int, skip: List<IntArray> = emptyList()): List<Bar> {
        val out = ArrayList<Bar>()
        fun diff(a: Int, b: Int) = abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))
        fun masked(x: Int, y: Int) = skip.any { x >= it[0] && x < it[2] && y >= it[1] && y < it[3] }
        for (dir in 0..1) {
            val n = if (dir == 0) h else w; val m = if (dir == 0) w else h
            for (i in 1 until n) {
                var start = -1; var gap = 0; var real = 0
                for (j in 0..m) {
                    var ok = false; var hid = false
                    if (j < m) {
                        val x = if (dir == 0) j else i; val y = if (dir == 0) i else j
                        val p = y * w + x
                        ok = diff(px[p], px[if (dir == 0) p - w else p - 1]) > 18
                        if (!ok && start >= 0) hid = masked(x, y)
                        else if (ok && skip.isNotEmpty() && masked(x, y)) ok = false
                    }
                    if (ok) { if (start < 0) { start = j; real = 0 }; gap = 0; real++ }
                    else if (hid) { /* за питомцем не видно — линия, скорее всего, продолжается */ }
                    else if (start >= 0) {
                        gap++
                        if (gap > 2 || j == m) {
                            val end = j - gap + 1
                            if (end - start >= minLen && real >= minLen * 0.6f) out += Bar(dir == 1, i.toFloat(), start.toFloat(), end.toFloat())
                            start = -1; gap = 0
                        }
                    }
                }
            }
        }
        return merge(out, max(6f, minLen * 0.08f))
    }

    /** Почти совпадающие линии сливает в одну; оставляет самые длинные. */
    fun merge(list: List<Bar>, tol: Float, limit: Int = 90): List<Bar> {
        val out = ArrayList<Bar>()
        for (b in list.sortedByDescending { it.length }) {
            val twin = out.any { it.vertical == b.vertical && abs(it.at - b.at) <= tol && min(it.to, b.to) - max(it.from, b.from) > b.length * 0.6f }
            if (!twin) { out += b; if (out.size >= limit) break }
        }
        return out
    }
}

/**
 * Лазанье по полоскам: ходит по ним, прыгает с одной на другую, карабкается по вертикальным, балансирует,
 * иногда соскальзывает, усаживается наверху. Считает только движение; рисует и выбирает момент хозяин.
 *
 * ([x], [y]) — точка под лапами; [roll] — поворот тела: 0 — стоит, −90 — на стенке справа от себя, 90 — на стенке слева.
 * [size] — ширина окошка питомца. [stand] — где может стоять точка под лапами, [screen] — весь экран (лево, верх, право, низ).
 */
class Climber(
    var x: Float, var y: Float, private val size: Float, bars: List<Bar>,
    private val stand: FloatArray, private val screen: FloatArray,
    private val rnd: Random = Random.Default,
    /** Место, куда сейчас нельзя (оттуда отодвинули). */
    private val blocked: (Float, Float) -> Boolean = { _, _ -> false },
    /** Вместо лазанья показать один прикол из [Gags.ALL] и закончить. */
    gag: String? = null,
    /** Бросили: скорость (вправо, вниз), пикселей в секунду. Летит, отскакивает от краёв и приземляется на лапы. */
    toss: FloatArray? = null
) {
    private class Move(val kind: String, val x: Float = 0f, val y: Float = 0f, val roll: Float = 0f, val bar: Bar? = null, val sec: Float = 0f, val v: Float = 0f, val name: String = "")

    // ---- что показывать ----
    var roll = 0f; private set
    /** Скорость, пикселей в секунду (для шага лап), и куда повёрнут: 0 — вправо, 180 — влево, 90 — к зрителю. */
    var speed = 0f; private set
    var heading = 0f; private set
    var crouch = 0f; private set
    var stretch = 0f; private set
    var air = false; private set
    /** walk, stand, sit, lie. */
    var pose = "stand"; private set
    var face = "curious"; private set
    /** Куда смотрит, точка экрана; NaN — сам. */
    var lookX = Float.NaN; private set
    var lookY = Float.NaN; private set
    var done = false; private set
    private val impulses = ArrayDeque<String>()
    private var impulse: String?
        get() = impulses.firstOrNull()
        set(v) { if (v != null && impulses.size < 4) impulses += v }
    /** Разовое движение для рига (startle, shake…) — забрать один раз. */
    fun takeImpulse(): String? = impulses.removeFirstOrNull()
    /** Стоит на полоске (для проверок). */
    val onBar: Bar? get() = bar

    private var bars = bars
    private var bar: Bar? = null
    private val queue = ArrayDeque<Move>()
    private var cur: Move? = null
    private var t = 0f; private var x0 = 0f; private var y0 = 0f; private var r0 = 0f; private var landed = false
    private var left = 8 + rnd.nextInt(8)      // сколько ещё затей
    /** Хватит: доделывает начатое и слезает. */
    fun enough() { left = 0 }
    private val seen = ArrayList<Bar>()
    private var lost = 0
    private var wantAt = Float.NaN

    private var flyX = 0f; private var flyY = 0f; private var spare = 0f; private var aloft = 0f; private var downAt = 0f; private var downY = 0f; private var downX = 0f; private var hard = false
    init {
        if (toss != null) { left = 0; flyX = toss[0]; flyY = toss[1]; val s = hypot(flyX, flyY); val top = size * 12f; if (s > top) { flyX *= top / s; flyY *= top / s }; queue += Move("toss") }
        else if (gag != null) { left = 0; show(gag) }
    }

    // ---- полёт ----
    /** Стоит выше земли: на окне, кнопке, карточке. */
    val onShelf get() = bar?.let { !it.vertical && it.at < stand[3] - size * 0.4f } ?: false
    /** Сколько раз отскочил от краёв. */
    var bounces = 0; private set

    /** Кусочек полёта; true — коснулся земли или полоски. Всё время одинаковыми шагами, чтобы на медленном телефоне летел так же. */
    private fun fly(h: Float): Boolean {
        aloft += h; flyY += size * 13f * h; flyX *= 1f - 0.3f * h
        val was = y; x += flyX * h; y += flyY * h
        if (x < stand[0] && flyX < 0f || x > stand[2] && flyX > 0f) { flyX *= -0.55f; flyY = min(flyY, -size * 0.8f); bounces++; impulse = "startle" }
        if (y < stand[1] && flyY < 0f) flyY *= -0.25f
        if (flyY <= 0f) return false
        // на полоску под лапами — если уже летит вниз и не в самый момент броска
        val b = if (aloft < 0.12f) null else bars.filter { !it.vertical && it.at > was && it.at <= y }.mapNotNull { q -> spot(q, x)?.takeIf { abs(it - x) < size * 0.3f }?.let { q to it } }.minByOrNull { it.first.at }
        if (b == null && y < stand[3]) return false
        bar = b?.first; downY = b?.first?.at ?: stand[3]; downX = b?.second ?: clampX(x); hard = flyY > size * 8f
        return true
    }

    /** Прикол с места, где стоит. */
    private fun show(gag: String) {
        val room = if (x < (stand[0] + stand[2]) / 2f) 1f else -1f
        when (gag) {
            "coyote" -> {   // разбежался — и дальше по воздуху, пока не посмотрит вниз
                val x1 = clampX(x + room * size * 0.7f); val up = clampY(min(y - size * 0.8f, stand[3] - size * 1.15f))
                queue += Move("dash", x1, y, v = size * 1.7f)
                offLedge(room, up, x1, y, null)
            }
            "bonk" -> {   // разбежался, не успел затормозить и ткнулся носом в край экрана
                val d = -room; val wall = if (d > 0) screen[2] - size * 0.3f else screen[0] + size * 0.3f
                val from = clampX(wall - d * size * 1.7f)
                if (abs(from - x) > size * 0.2f && (wall - x) * d < size * 1.4f) queue += go(from, y)
                queue += Move("aim", wall, y - size * 0.3f, sec = 0.5f)
                queue += Move("dash", wall - d * size * 0.35f, y, v = size * 2.5f); queue += Move("skid", wall, y, v = size * 1.7f)
                queue += act(if (d > 0) "bonkR" else "bonkL")
                queue += go(clampX(wall - d * size * 0.6f), y)
            }
            "pounce" -> {   // лисёнок мышкует: прислушался, подобрался, высоко подпрыгнул и нырнул носом вниз
                val x1 = clampX(x + room * size * 1.05f)
                queue += Move("aim", x1, y, sec = 0.5f); queue += Move("cue", name = if (room > 0) "listenR" else "listenL"); queue += Move("aim", x1, y, sec = 0.9f)
                queue += Move("cue", name = "listenR"); queue += Move("wiggle", x1, y, sec = 0.85f)
                queue += Move("dive", x1, y); queue += Move("stuck", sec = 1.25f); queue += Move("cue", name = "shake"); queue += Move("sit", sec = 1.1f)
            }
            "sneak" -> {   // крадётся на полусогнутых, замирает, оглядывается — и прыг
                val a = clampX(x + room * size * 0.55f); val b = clampX(x + room * size * 1.0f)
                queue += Move("creep", a, y, v = size * 0.33f); queue += Move("freeze", sec = 1f); queue += Move("creep", b, y, v = size * 0.33f); queue += Move("freeze", sec = 0.7f)
                queue += Move("wiggle", b + room * size, y, sec = 0.6f); queue += Move("leap", clampX(x + room * size * 1.7f), y); queue += Move("cue", name = "hearts"); queue += Move("sit", sec = 1.2f)
            }
            "dot" -> {   // котик гоняется за солнечным зайчиком
                val a = clampX(x + room * size * 1.1f); val b = clampX(a - room * size * 1.7f); val e = clampX(b + room * size * 0.9f)
                queue += Move("cue", name = "dot"); queue += Move("wiggle", a, y, sec = 0.8f); queue += Move("dash", a, y, v = size * 1.9f)
                queue += Move("aim", b, y, sec = 0.4f); queue += Move("dash", b, y, v = size * 2.1f); queue += Move("wiggle", e, y, sec = 0.7f); queue += Move("leap", e, y)
                queue += act("dotnose")
            }
            else -> queue += act(gag)
        }
    }
    private fun act(name: String) = Move("act", sec = (Gags.LEN[name] ?: 1f) + 0.08f, name = name)

    /** По воздуху от ([x1]) на уровень [up], завис, посмотрел вниз — и упал на [down]. */
    private fun offLedge(dir: Float, up: Float, x1: Float, down: Float, b: Bar?, to: Float = clampX(x1 + dir * size * 1.25f)) {
        queue += Move("airrun", to, up, v = size * 1.5f)
        queue += Move("hover", sec = 1.75f)
        queue += Move("drop", to, down, bar = b)
        if (down - up > size * 0.45f) queue += act("oops")
    }

    /** Полка кончается, а рядом пусто — есть где пробежать по воздуху. */
    private fun ledge(b: Bar): (() -> Unit)? {
        for (d in listOf(1f, -1f).shuffled(rnd)) {
            val end = if (d > 0) b.to else b.from
            val to = end + d * size * 0.95f
            if (abs(end - x) > size * 3f || to < stand[0] || to > stand[2] || end < stand[0] || end > stand[2]) continue
            val q = bars.filter { !it.vertical && it !== b && it.at > y + size * 0.6f && it.at < y + size * 3f && spot(it, to) == to }.minByOrNull { it.at }
            val down = q?.at ?: clampY(y + size * 1.4f)
            if (down - y < size * 0.6f || blocked(to, down)) continue
            return { queue += Move("dash", end, y, v = size * 1.6f); offLedge(d, y, end, down, q, to) }
        }
        return null
    }

    /** Есть ли вообще куда залезть отсюда. */
    val possible: Boolean get() = bars.any { !it.vertical && spot(it, x) != null } || bars.any { it.vertical && climbable(it) != null }

    private fun clampX(v: Float) = v.coerceIn(stand[0], stand[2])
    private fun clampY(v: Float) = v.coerceIn(stand[1], stand[3])

    /** Где на горизонтальной полоске можно стоять ближе всего к [nx]; null — нигде. */
    private fun spot(b: Bar, nx: Float): Float? {
        if (b.vertical || b.at < stand[1] || b.at > stand[3]) return null
        val pad = min(size * 0.22f, b.length * 0.3f)
        val a = max(b.from + pad, stand[0]); val z = min(b.to - pad, stand[2])
        if (z < a) return null
        return nx.coerceIn(a, z).takeIf { !blocked(it, b.at) }
    }

    /** Часть стенки, где помещается питомец. */
    private fun climbable(b: Bar): FloatArray? {
        val a = max(b.from + size * 0.3f, screen[1] + size * 0.5f); val z = min(b.to - size * 0.1f, screen[3] - size * 0.45f)
        return if (b.vertical && z - a > size * 0.5f) floatArrayOf(a, z) else null
    }
    private fun roomLeft(b: Bar) = b.at - screen[0] > size * 0.85f
    private fun roomRight(b: Bar) = screen[2] - b.at > size * 0.85f

    /** Экран изменился (прокрутили, открыли другое): полоска уехала — едет с ней, исчезла — спрыгивает. */
    fun refresh(list: List<Bar>) {
        bars = list
        val b = bar ?: return
        val pos = if (b.vertical) y else x; val at = if (b.vertical) x else y
        val m = list.filter { it.vertical == b.vertical && pos >= it.from - size * 0.2f && pos <= it.to + size * 0.2f && abs(it.at - at) < size * 0.3f }.minByOrNull { abs(it.at - at) }
        if (m != null) { bar = m; lost = 0; if (!air) wantAt = m.at; return }
        if (++lost < 2 || air) return
        lost = 0; bar = null; queue.clear(); cur = null; left = min(left, 2)
        impulse = "startle"; face = "surprised"
        fall()
    }

    /** Спрыгнуть на ближайшую полку ниже или просто вниз. */
    private fun fall() {
        val from = y
        val b = bars.filter { !it.vertical && it !== bar && it.at > from + size * 0.35f && it.at < from + size * 3.2f }
            .mapNotNull { q -> spot(q, x)?.takeIf { abs(it - x) < size * 0.9f }?.let { q to it } }.minByOrNull { it.first.at }
        if (b != null) queue += Move("leap", b.second, b.first.at, 0f, b.first)
        else queue += Move("leap", clampX(x - sign(roll) * -size * 0.5f), clampY(y + size * 0.9f), 0f, null)
    }

    private fun go(tx: Float, ty: Float, run: Boolean = false) = Move("go", tx, ty, v = size * if (run) 1.35f else 0.62f)

    /** Придумать следующую затею. */
    private fun plan() {
        val b = bar
        if (b == null) { if (left <= 0) { done = true; return }; left--; mount(); return }
        if (seen.lastOrNull() !== b) { seen += b; if (seen.size > 6) seen.removeAt(0) }
        left--
        if (b.vertical) { onWall(b); return }
        if (left <= 0) {   // хватит: усаживается наверху и смотрит вокруг
            queue += Move(if (rnd.nextFloat() < 0.45f) "lie" else "sit", sec = 3f + rnd.nextFloat() * 4f); queue += Move("end"); return
        }
        val opts = ArrayList<Pair<Float, () -> Unit>>()
        val a = spot(b, b.from); val z = spot(b, b.to)
        if (a != null && z != null && z - a > size * 0.6f) opts += 1.1f to {
            var to = a + rnd.nextFloat() * (z - a)
            if (abs(to - x) < size * 0.5f) to = if (x - a > z - x) a else z
            to = to.coerceIn(x - size * 3.5f, x + size * 3.5f)
            val run = rnd.nextFloat() < 0.3f
            if (!run && rnd.nextFloat() < 0.4f) { queue += go((x + to) / 2f, b.at); queue += Move("wobble", sec = 1.3f) }
            queue += go(to, b.at, run)
            Unit
        }
        opts += 0.55f to { queue += Move("peek", sec = 1.4f + rnd.nextFloat() * 1.6f); Unit }
        opts += 0.3f to { queue += Move("sit", sec = 1.6f + rnd.nextFloat() * 2f); Unit }
        ledge(b)?.let { opts += 0.35f to it }
        opts += 0.16f to { queue += Move("wobble", sec = 1f); queue += Move("slip"); Unit }
        jumps(b).forEach { (w, m) -> opts += w to { approach(b, m); Unit } }
        pick(opts)
    }

    /** Подойти по полоске к удобному месту и прыгнуть. */
    private fun approach(b: Bar, m: Move) {
        // под дальний прыжок подбегает к краю
        val s = spot(b, m.x)
        if (s != null && abs(s - x) > size * 0.25f && abs(m.x - x) > size * 0.9f) queue += go(s + (x - s).coerceIn(-size * 0.7f, size * 0.7f), b.at, run = true)
        queue += Move("aim", m.x, m.y, sec = 0.5f + rnd.nextFloat() * 0.5f)
        queue += m
    }

    private fun pick(opts: List<Pair<Float, () -> Unit>>) {
        if (opts.isEmpty()) { fall(); return }
        var r = rnd.nextFloat() * opts.fold(0f) { s, o -> s + o.first }
        for (o in opts) { r -= o.first; if (r <= 0f) { o.second(); return } }
        opts.last().second()
    }

    /** Куда можно прыгнуть отсюда: соседние полки и стенки. */
    private fun jumps(from: Bar): List<Pair<Float, Move>> {
        val out = ArrayList<Pair<Float, Move>>()
        for (q in bars) {
            if (q === from) continue
            val fresh = if (seen.any { it === q }) 0.35f else 1f
            if (!q.vertical) {
                val s = spot(q, x + (rnd.nextFloat() - 0.5f) * size * 1.6f) ?: continue
                val dy = q.at - y; val dx = abs(s - x)
                if (dx > size * 2.1f || dy < -size * 1.6f || dy > size * 2.6f || abs(dy) < size * 0.18f && dx < size * 0.6f) continue
                out += (if (dy < 0) 1.7f else 0.5f) * (if (q.at > screen[3] - 2f) 0.4f else 1f) * fresh to Move("leap", s, q.at, 0f, q)
            } else {
                val c = climbable(q) ?: continue
                val toRight = q.at >= x      // стенка справа — тело слева от неё
                if (abs(q.at - x) > size * 1.9f || (if (toRight) !roomLeft(q) else !roomRight(q))) continue
                val ty = (y - size * (0.45f + rnd.nextFloat() * 0.4f)).coerceIn(c[0], c[1])
                if (abs(ty - y) > size * 1.5f || blocked(q.at, ty)) continue
                out += 1.1f * fresh to Move("leap", q.at, ty, if (toRight) -90f else 90f, q)
            }
        }
        // не давать десяткам мелких полок задавить остальные затеи
        val total = out.fold(0f) { s, o -> s + o.first }
        return if (total > 2.6f) out.map { it.first * 2.6f / total to it.second } else out
    }

    private fun onWall(b: Bar) {
        val c = climbable(b)
        if (c == null) { fall(); return }
        val hops = bars.filter { !it.vertical && it !== b }.mapNotNull { q ->
            // верх стенки — часто угол: переваливается через край; или спрыгивает на соседнюю полку
            val side = if (roll < 0) -1f else 1f
            val s = spot(q, b.at + side * size * 0.45f) ?: spot(q, b.at - side * size * 0.4f) ?: return@mapNotNull null
            if (abs(s - b.at) < size * 1.7f) q to s else null
        }
        val target = hops.filter { it.first.at > c[0] - size * 0.9f && it.first.at < c[1] + size * 0.6f }.let { l -> l.filter { q -> seen.none { it === q.first } }.ifEmpty { l } }.randomOrNull(rnd)
        if (target == null || left <= 0) {
            if (left > 0) queue += Move("go", b.at, c[0] + rnd.nextFloat() * (c[1] - c[0]), v = size * 0.5f)
            if (left <= 0 && target != null) queue += Move("leap", target.second, target.first.at, 0f, target.first) else fall()
            return
        }
        // лезет на уровень чуть выше полки, иногда съезжает вниз, прежде чем прыгнуть
        val ty = (target.first.at - size * 0.25f).coerceIn(c[0], c[1])
        if (rnd.nextFloat() < 0.25f && y + size * 0.8f < c[1]) queue += Move("slide", b.at, y + size * 0.6f, sec = 0.9f)
        val far = (ty - y).coerceIn(-size * 5f, size * 5f)
        queue += Move("go", b.at, y + far, v = size * 0.55f)
        if (abs(target.first.at - (y + far)) < size * 1.5f) queue += Move("leap", target.second, target.first.at, 0f, target.first)
    }

    /** С пустого места — на ближайшую подходящую полоску. */
    private fun mount() {
        val c = ArrayList<Pair<Float, () -> Unit>>()
        for (q in bars) {
            if (!q.vertical) {
                val s = spot(q, x + (rnd.nextFloat() - 0.5f) * size * 2f) ?: continue
                val d = hypot(s - x, q.at - y)
                c += d to {
                    val side = if (x < s) -1f else 1f
                    val ax = clampX(s + side * size * 0.7f); val ay = clampY(q.at + size * 0.8f)
                    if (hypot(ax - x, ay - y) > size * 0.3f) queue += go(ax, ay, run = d > size * 3f)
                    queue += Move("aim", s, q.at, sec = 0.6f); queue += Move("leap", s, q.at, 0f, q); Unit
                }
            } else {
                val r = climbable(q) ?: continue
                val toRight = if (!roomLeft(q)) false else if (!roomRight(q)) true else x < q.at
                val ty = (y - size * 0.4f).coerceIn(r[0], r[1])
                if (blocked(q.at, ty)) continue
                c += hypot(q.at - x, ty - y) * 1.15f to {
                    val ax = clampX(q.at + (if (toRight) -1f else 1f) * size * 0.8f); val ay = clampY(ty + size * 0.45f)
                    if (hypot(ax - x, ay - y) > size * 0.3f) queue += go(ax, ay)
                    queue += Move("aim", q.at, ty, sec = 0.5f); queue += Move("leap", q.at, ty, if (toRight) -90f else 90f, q); Unit
                }
            }
        }
        val near = c.sortedBy { it.first }.take(5)
        if (near.isEmpty()) { done = true; return }
        near[rnd.nextInt(near.size)].second()
    }

    private fun smooth(v: Float): Float { val u = v.coerceIn(0f, 1f); return u * u * (3f - 2f * u) }

    fun update(dt0: Float) {
        if (done) return
        val dt = dt0.coerceIn(0f, 0.1f)
        if (!wantAt.isNaN()) {   // полоска сдвинулась под лапами — плавно едет вместе с ней
            val k = 1f - exp(-10f * dt)
            if (bar?.vertical == true) x += (wantAt - x) * k else y += (wantAt - y) * k
        }
        var m = cur
        if (m == null) {
            if (queue.isEmpty()) plan()
            m = queue.removeFirstOrNull() ?: return
            cur = m; t = 0f; x0 = x; y0 = y; r0 = roll; landed = false; start(m)
        }
        t += dt
        speed = 0f
        val over = step(m, dt)
        if (over && cur === m) { cur = null; air = air && queue.firstOrNull()?.kind in FLY; crouch = 0f; stretch = 0f }
    }

    private val FLY = setOf("airrun", "hover", "drop")
    private var v0 = 0f

    private fun start(m: Move) {
        lookX = Float.NaN; lookY = Float.NaN; crouch = 0f; stretch = 0f; pose = "stand"
        when (m.kind) {
            "go" -> { pose = "walk"; face = "curious" }
            "aim" -> { face = "curious"; lookX = m.x; lookY = m.y; if (roll == 0f && abs(m.x - x) > 4f) heading = if (m.x > x) 0f else 180f }
            "leap" -> { face = "excited"; lookX = m.x; lookY = m.y; if (abs(m.x - x) > size * 0.12f) heading = if (m.x > x) 0f else 180f else if (m.roll != 0f) heading = if (m.roll < 0) 0f else 180f }
            "sit" -> { pose = "sit"; face = "happy"; heading = 90f }
            "lie" -> { pose = "lie"; face = "content"; heading = if (rnd.nextBoolean()) 50f else 130f }
            "peek" -> { pose = "sit"; face = "curious"; heading = if (heading > 90f) 130f else 50f; lookX = x + (rnd.nextFloat() - 0.5f) * size * 2f; lookY = y + size * 2f }
            "wobble" -> { face = "surprised"; impulse = "startle" }
            "slide" -> { face = "surprised"; impulse = "startle" }
            "slip" -> { face = "surprised"; bar?.let { val me = it; bar = me }; fall(); }
            "dash" -> { pose = "walk"; face = "excited"; if (abs(m.x - x) > 1f) heading = if (m.x > x) 0f else 180f }
            "skid" -> { pose = "walk"; face = "surprised" }
            "airrun" -> { pose = "walk"; face = "excited"; air = true; bar = null; wantAt = Float.NaN }
            "hover" -> { pose = "walk"; face = "excited"; air = true }
            "drop" -> { face = "surprised"; air = true; heading = 90f }
            "toss" -> { air = true; bar = null; wantAt = Float.NaN; face = if (hypot(flyX, flyY) > size * 8f) "surprised" else "excited"; heading = if (flyX > size * 0.8f) 0f else if (flyX < -size * 0.8f) 180f else 90f }
            "cue" -> impulse = m.name
            "wiggle" -> { face = "excited"; lookX = m.x; lookY = m.y; if (abs(m.x - x) > 4f) heading = if (m.x > x) 0f else 180f }
            "creep" -> { pose = "walk"; face = "curious"; if (abs(m.x - x) > 1f) heading = if (m.x > x) 0f else 180f }
            "freeze" -> { face = "curious"; heading = if (heading > 90f) 128f else 52f }
            "dive" -> { face = "excited"; heading = if (m.x >= x) 0f else 180f }
            "stuck" -> face = "excited"
            "act" -> { pose = "sit"; heading = 90f; face = "happy"; impulse = m.name }
            "end" -> done = true
        }
    }

    private fun step(m: Move, dt: Float): Boolean = when (m.kind) {
        "go" -> {
            val dx = m.x - x; val dy = m.y - y
            // вдоль полоски едет только своя координата: поперёк держит wantAt
            val b = bar
            val d = if (b == null) hypot(dx, dy) else if (b.vertical) abs(dy) else abs(dx)
            // по стенке карабкается рывками
            val v = min(m.v * (if (b?.vertical == true) 0.65f + 0.7f * abs(sin(t * 5f)) else 1f), d * 5f + size * 0.12f) * min(1f, 0.25f + t * 3f)
            val s = min(d, v * dt)
            if (d > 0.5f) {
                if (b == null) { x += dx / d * s; y += dy / d * s; heading = (Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()).toFloat() + 360f) % 360f }
                else if (b.vertical) { y += sign(dy) * s; heading = if ((dy < 0) == (roll < 0)) 0f else 180f }
                else { x += sign(dx) * s; heading = if (dx > 0) 0f else 180f }
                speed = v
            }
            d <= 0.5f + s || t > 12f
        }
        "leap" -> {
            val d = hypot(m.x - x0, m.y - y0) / size
            val c = 0.26f; val f = 0.34f + 0.16f * min(d, 3f); val u = ((t - c) / f).coerceIn(0f, 1f)
            if (t < c) { crouch = smooth(t / c) }
            else {
                if (!air && u < 1f) { air = true; bar = null; wantAt = Float.NaN; stretch = 0.65f }
                val arc = size * (0.22f + 0.10f * min(d, 2.5f)) * (if (m.y - y0 > size * 0.4f) 0.55f else 1f)
                // вверх — резко в начале, вниз — с ускорением: как настоящий прыжок
                x = x0 + (m.x - x0) * u; y = y0 + (m.y - y0) * u - 4f * arc * u * (1f - u)
                roll = r0 + (m.roll - r0) * smooth(u)
                crouch = 0f; stretch = 0.65f - u * 0.4f
                if (u >= 1f) {
                    if (!landed) { landed = true; air = false; x = m.x; y = m.y; roll = m.roll; bar = m.bar; wantAt = Float.NaN; stretch = 0f; impulse = "land" }
                    crouch = 1f - smooth((t - c - f) / 0.24f)
                }
            }
            t >= c + f + 0.24f
        }
        "wobble" -> { val k = 1f - t / m.sec; roll = 10f * sin(t * 10f) * k; stretch = 0f; val o = t >= m.sec; if (o) roll = 0f; o }
        "slide" -> {   // не удержался — съезжает по стенке
            val u = smooth(t / m.sec); y = y0 + (m.y - y0) * u; crouch = 0.4f; t >= m.sec
        }
        "slip", "cue" -> true
        "toss" -> if (downAt == 0f) {
            spare += dt; var down = false
            while (spare >= 1f / 120f && !down) { spare -= 1f / 120f; down = fly(1f / 120f) }
            // нос смотрит туда, куда летит; перед землёй выравнивается и тянет к ней лапы
            val d = if (heading == 90f) 0f else if (flyX >= 0f) 1f else -1f
            if (d != 0f) heading = if (d > 0f) 0f else 180f
            val near = smooth((stand[3] - y) / (size * 1.1f))
            val want = d * Math.toDegrees(kotlin.math.atan2(flyY, abs(flyX) + size * 2f).toDouble()).toFloat().coerceIn(-42f, 42f) * near
            roll += (want - roll) * (1f - exp(-9f * dt)); stretch = 0.5f; speed = 0f
            if (bounces > 0) face = "surprised"
            if (down) { downAt = t; x0 = x; y0 = downY; y = if (bar == null && y > downY + size * 0.3f) y else downY; y0 = y; r0 = roll; stretch = 0f; air = false; impulse = "land" }
            false
        } else {   // приземлился: присел, выпрямился
            val u = t - downAt; val k = smooth(u / 0.14f)
            roll = r0 * (1f - k); x = x0 + (downX - x0) * k; y = y0 + (downY - y0) * k
            crouch = smooth(u / 0.06f) * (1f - smooth((u - 0.12f) / 0.3f))
            val o = u > 0.45f
            if (o) { roll = 0f; x = downX; y = downY; face = "happy"; if (hard || bounces > 0) queue += Move("cue", name = "shake"); queue += Move("sit", sec = if (hard) 1.9f else 1.1f); queue += Move("end") }
            o
        }
        "wiggle" -> { crouch = 0.95f * smooth(t / 0.2f); roll = 2.2f * sin(t * 24f) * smooth((t - 0.2f) / 0.1f); val o = t >= m.sec; if (o) roll = 0f; o }      // виляет попой перед прыжком
        "skid" -> {   // тормозит: присел и едет по инерции
            val u = min(1f, t * m.v / (2f * max(1f, abs(m.x - x0)))); x = x0 + (m.x - x0) * (1f - (1f - u) * (1f - u)); crouch = 0.75f * smooth(t / 0.1f); speed = 0f; u >= 1f
        }
        "creep" -> { crouch = 0.9f; val s = min(abs(m.x - x), m.v * dt); x += sign(m.x - x) * s; speed = m.v; abs(m.x - x) < 0.5f }
        "freeze" -> { crouch = 0.9f; t >= m.sec }
        "dive" -> {
            val u = min(1f, t / 0.85f); val d = if (heading < 90f) 1f else -1f; air = u < 1f; stretch = 0.6f
            x = x0 + (m.x - x0) * u; y = y0 - 4f * min(size * 0.85f, max(size * 0.2f, y0 - stand[1])) * u * (1f - u); roll = d * (-30f + 78f * smooth(u))
            if (u >= 1f) { y = y0; stretch = 0f; impulse = "land" }; u >= 1f
        }
        "stuck" -> {   // нос в «снегу», попа кверху, хвост виляет
            val d = if (heading < 90f) 1f else -1f; val k = 1f - smooth((t - m.sec + 0.3f) / 0.3f)
            roll = d * (48f + 4f * sin(t * 19f)) * k; crouch = 0.3f * k; val o = t >= m.sec; if (o) roll = 0f; o
        }
        "dash", "airrun" -> {   // бежит, не притормаживая
            val total = max(1f, abs(m.x - x0)); val v = m.v * (if (m.kind == "airrun") 1f else min(1f, 0.35f + t * 2.5f))
            val s = min(abs(m.x - x), v * dt); x += sign(m.x - x) * s
            y = y0 + (m.y - y0) * smooth(abs(x - x0) / total)
            speed = v; v0 = v
            val o = abs(m.x - x) < 0.5f; if (o) { x = m.x; y = m.y }; o
        }
        "hover" -> {   // лапы ещё бегут… улыбается тебе… смотрит вниз… ой
            speed = v0 * (1f - smooth(t / 0.55f)); y = y0 + size * 0.02f * sin(t * 6f) * min(1f, t * 3f)
            if (t > 0.45f) heading = 90f
            face = if (t < 0.85f) "happy" else if (t < 1.35f) "curious" else "surprised"
            if (t in 0.85f..1.35f) { lookX = x; lookY = y + size * 3f } else { lookX = Float.NaN; lookY = Float.NaN }
            if (t - dt < 1.35f && t >= 1.35f) impulse = "startle"
            t >= m.sec
        }
        "drop" -> {
            val f = 0.24f + 0.15f * kotlin.math.sqrt(max(0f, m.y - y0) / size); val u = min(1f, t / f)
            y = y0 + (m.y - y0) * u * u; stretch = 0.65f
            if (u >= 1f) { air = false; bar = m.bar; stretch = 0f; impulse = "land" }
            u >= 1f
        }
        "act" -> {
            t >= m.sec
        }
        else -> t >= m.sec
    }
}
