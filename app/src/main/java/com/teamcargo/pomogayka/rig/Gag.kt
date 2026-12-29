package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Мультяшные приколы: какие бывают и сколько секунд идут. */
object Gags {
    /** То, что можно попросить у [Climber] (кнопка «Прикол»). */
    val ALL = listOf("coyote", "splat", "sketch", "hole")
    /** Повадки: у каждого зверька свои. */
    val HABITS = mapOf("fox" to listOf("pounce", "sneak"), "cat" to listOf("knead", "dot"), "dog" to listOf("dig", "bark"))
    val LEN = mapOf("pancake" to 1.9f, "splatL" to 3.3f, "splatR" to 3.3f, "sketch" to 4.4f, "hole" to 8.1f,
        "knead" to 5.6f, "dig" to 5.4f, "bark" to 2.7f, "dot" to 9f, "dotnose" to 3.2f, "pop" to 0.35f)

    private val bag = ArrayList<String>(); private var whose = ""; private var last = ""
    /** Случайный прикол или повадка зверька; не повторяется, пока не покажет все. */
    fun next(pet: String): String {
        if (pet != whose) { bag.clear(); whose = pet }
        if (bag.isEmpty()) { bag += (ALL + HABITS.getValue(pet)).shuffled(); if (bag[0] == last) bag += bag.removeAt(0) }
        last = bag.removeAt(0); return last
    }
}

/**
 * Рисованный прикол поверх обычного питомца: ведёт своё время, подсказывает ригу позу и мимику
 * и меняет картинку целиком — сплющивает, превращает в карандашный набросок, прячет в дырку.
 */
internal class Gag {
    var name = ""; private set
    var t = 0f; private set
    val on get() = name != ""
    val busy get() = on && name != "pop"

    // ---- подсказки ригу ----
    var heading = Float.NaN; private set
    var face: String? = null; private set
    var yaw = 0f; private set
    var pitch = 0f; private set
    var ear = 0f; private set
    var mouth = 0f; private set
    var lift = 0f; private set
    var shadow = 1f; private set
    var stars = 0f; private set
    var swirl = false; private set
    /** Поза и движение; NaN — как решил хозяин. */
    var sit = Float.NaN; private set
    var bow = 0f; private set
    var pace = 0f; private set
    var purr = 0f; private set
    private var dir = 1f
    /** Движение, которое ригу надо начать сейчас. */
    var fire: String? = null

    private val tall = Spring(1f, 700f, 0.5f)      // высота: 1 — обычная, 0.27 — блин
    private var kx = 1f; private var px = 200f

    fun start(n: String) {
        name = n; t = 0f; dir = if (kotlin.random.Random.nextBoolean()) 1f else -1f
        tall.value = 1f; tall.velocity = 0f; tall.target = 1f; kx = 1f; px = 200f
        reset()
    }
    /** Отвлекли посреди прикола — сразу собирается обратно. */
    fun stop() { if (busy) { start("pop"); fire = null } }
    private fun reset() { heading = Float.NaN; face = null; yaw = 0f; pitch = 0f; ear = 0f; mouth = 0f; lift = 0f; shadow = 1f; stars = 0f; swirl = false; sit = Float.NaN; bow = 0f; pace = 0f; purr = 0f }

    private fun s(v: Float): Float { val k = v.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    private fun s(a: Float, b: Float) = s((t - a) / (b - a))
    private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

    fun update(dt: Float) {
        if (!on) return
        val was = t; t += dt
        if (t > (Gags.LEN[name] ?: 1f)) { name = ""; reset(); return }
        fun at(m: Float) = was < m && t >= m
        reset()
        when (name) {
            "knead" -> {   // котик месит лапками подушку и мурчит
                heading = 90f - dir * 24f; sit = 1f; purr = s(0.3f, 0.7f) * (1f - s(4.9f, 5.3f)); face = "content"
                if (t in 0.5f..4.9f && ((t / 0.36f).toInt() != (was / 0.36f).toInt())) fire = if ((t / 0.36f).toInt() % 2 == 0) "stepL" else "stepR"
            }
            "dig" -> {   // собачка роет ямку и достаёт косточку
                val digging = s(0.45f, 0.7f) * (1f - s(2.7f, 2.95f))
                heading = if (t < 2.9f) 90f - dir * 66f else 90f - dir * 32f; sit = if (t < 2.9f) 0f else 1f
                bow = 0.9f * digging; pace = 330f * digging; face = if (t < 0.45f) "curious" else "excited"; pitch = 10f * digging
                if (at(0.05f)) fire = "sniff"; if (at(3.3f)) fire = "hearts"
            }
            "bark" -> {
                heading = 90f - dir * 44f; sit = 0f; face = if (t < 2f) "excited" else "happy"
                for (b in floatArrayOf(0.35f, 0.85f, 1.6f)) { if (at(b)) fire = "woof"; val k = s(b - 0.06f, b + 0.03f) * (1f - s(b + 0.13f, b + 0.3f)); mouth += 1.35f * k; pitch -= 15f * k; lift += 15f * k; ear += 14f * k }
            }
            "dot" -> { face = "excited" }      // бегает за светлым пятнышком: бег ведёт Climber
            "dotnose" -> {   // поймал! …а где же оно?
                heading = 90f; sit = 1f; face = if (t < 2.5f) "curious" else "surprised"
                yaw = 30f * sin(s(0.7f, 2.3f) * 2f * PI.toFloat()); pitch = 12f * s(0.1f, 0.4f) * (1f - s(2.4f, 2.6f))
                if (at(0.75f)) fire = "quest"; if (at(2.55f)) fire = "bat"
            }
            "pancake" -> {
                heading = 90f; sit = 1f; swirl = t < 0.95f; stars = 1f - s(1.5f, 1.9f); face = if (t < 1.3f) "surprised" else "happy"
                flat(dt, 0f, 0.95f)
                if (at(1.35f)) fire = "shake"
            }
            "splatL", "splatR" -> {   // влетел в край экрана, прилип, сполз и шлёпнулся блином
                val d = if (name == "splatR") 1f else -1f
                heading = 90f; sit = 1f; swirl = t < 2.35f; stars = s(0.1f, 0.3f) * (1f - s(2.9f, 3.3f)); face = if (t < 2.6f) "surprised" else "happy"
                if (t < 1.25f) {
                    tall.target = 1.16f; tall.stiffness = 500f; tall.damping = 0.35f; tall.update(dt)
                    kx = lerp(1f, 0.42f, s(0f, 0.07f)) + 0.05f * sin(t * 26f) * exp(-t * 4f); px = 200f + d * 100f; shadow = 0f
                } else {
                    flat(dt, 1.25f, 2.35f)
                    val k = s(1.25f, 1.45f); kx = lerp(0.42f, wide(), k); px = lerp(200f + d * 100f, 200f, k); shadow = k
                }
                if (at(2.7f)) fire = "shake"
            }
            "sketch" -> {
                heading = 90f; sit = 1f; face = if (t < 1.3f || t in 2.9f..3.7f) "curious" else "happy"
                if (at(1.3f)) fire = "wave"
                pitch = if (t < 1.2f) lerp(-14f, 16f, s(0.2f, 1.2f)) else if (t > 2.9f) lerp(16f, -8f, s(2.9f, 3.9f)) else 0f
            }
            "hole" -> {
                heading = if (t < 3.4f) 270f else 90f; sit = 1f
                face = if (t < 6.1f) "curious" else "happy"
                shadow = if (t < 2.2f) 1f else s(7.0f, 7.3f)
                yaw = if (t < 2f) 14f * sin(t * 5f) else -36f * s(4.75f, 4.95f) * (1f - s(5.35f, 5.6f)) + 36f * s(5.4f, 5.65f) * (1f - s(6.05f, 6.25f))
                tall.stiffness = 300f; tall.damping = 0.3f; tall.target = 1f
                if (at(7.3f)) { tall.velocity = -5f; fire = "note" }
                tall.update(dt); kx = 1f / sqrt(tall.value.coerceIn(0.5f, 1.5f))
            }
            "pop" -> { kx = lerp(0.75f, 1f, s(0f, 0.3f)); tall.value = kx }
        }
    }

    private fun wide() = if (tall.value < 1f) 1f + (1f - tall.value) * 0.42f else 1f - (tall.value - 1f) * 0.4f
    /** Блин с [a] до [b], потом с пружиной распрямляется. */
    private fun flat(dt: Float, a: Float, b: Float) {
        if (t < b) { tall.stiffness = 900f; tall.damping = 0.55f; tall.target = 0.27f + (if (t > a + 0.4f) 0.015f * sin(t * 30f) else 0f) }
        else { tall.stiffness = 330f; tall.damping = 0.2f; tall.target = 1f }
        tall.update(dt); tall.value = tall.value.coerceAtLeast(0.2f)
        kx = wide()
    }

    // ------------------------------------------------------------------ рисование
    private val stage = Stage()
    private val pencil = Sketch()
    private val HX = 200f; private val HY = 272f; private val HR = 112f

    /** Нарисовать питомца ([paint]) вместе с приколом. [fur] — цвет краски для кисти. */
    fun draw(c: RigCanvas, fur: Int, paint: (RigCanvas) -> Unit) {
        when (name) {
            "sketch" -> drawSketch(c, fur, paint)
            "hole" -> drawHole(c, paint)
            "knead" -> {
                val k = s(0f, 0.3f) * (1f - s(5.3f, 5.6f)); val q = sin(t * 17.4f)
                if (k > 0.03f) { val x = 200f + dir * 14f; val pl = { g: Float -> listOf(ell(x - 34f, 391f + q * 1.6f, (52f + g) * k, (15f - q * 2f + g) * k), ell(x + 34f, 391f - q * 1.6f, (52f + g) * k, (15f + q * 2f + g) * k), ell(x, 392f, (66f + g) * k, (16f + g) * k)) }
                    c.fillShapes(pl(3f), 0f, 0f, 0f, 0f, 0, 0xFF7A4B8C.toInt()); c.fillShapes(pl(0f), x - 20f, 380f, 110f, 0.05f, 0xFFE3C2F5.toInt(), 0xFFB98AD6.toInt()) }
                paint(c)
            }
            "dig" -> drawDig(c, paint)
            "bark" -> paint(c)
            "dot" -> { paint(c); val a = headDir; spot(c, 200f + a * (128f + 14f * sin(t * 9f)), 388f, s(0f, 0.2f)) }
            "dotnose" -> { paint(c); spot(c, noseX, noseY, 1f - s(2.4f, 2.5f)) }
            else -> { stage.set(c, px, 392f, kx, tall.value, 0f, 0f); paint(stage) }
        }
    }

    /** Куда бежит (−1..1 по горизонтали) и где носик — подсказывает риг. */
    var headDir = 1f; var noseX = 200f; var noseY = 240f

    /** Светлое пятнышко: солнечный зайчик. */
    private fun spot(c: RigCanvas, x: Float, y: Float, k: Float) {
        if (k < 0.03f) return
        val r = (13f + 1.5f * sin(t * 21f)) * k
        c.fillShapes(listOf(ell(x, y, r * 2f, r * 1.7f)), x, y, r * 2f, 0.15f, 0x90FF5A4D.toInt(), 0x00FF5A4D); c.fillPolygon(ell(x, y, r * 0.55f, r * 0.45f), 0xFFFF3B30.toInt()); c.fillPolygon(ell(x, y, r * 0.24f, r * 0.2f), 0xFFFFFFFF.toInt())
    }

    private fun drawDig(c: RigCanvas, paint: (RigCanvas) -> Unit) {
        val hx = 200f + dir * 92f; val k = s(0.6f, 1.6f) * (1f - s(5f, 5.35f))
        if (k > 0.03f) { c.fillPolygon(ell(hx, 395f, 40f * k, 12f * k), 0xFF8A5A33.toInt()); c.fillPolygon(ell(hx, 396f, 31f * k, 8f * k), 0xFF3E2614.toInt()) }
        paint(c)
        if (t > 0.6f) for (i in 0 until 16) {   // земля летит из-под лап назад
            val born = 0.6f + i * 0.137f; val age = ((t - born) % 2.2f); if (t < born || t - age > 2.75f || age > 0.62f) continue
            val u = age / 0.62f; val h = 60f + 75f * abs(sin(i * 2.7f)); val x = hx - dir * (20f + (120f + 60f * sin(i * 1.9f)) * u); val y = 390f - 4f * h * u * (1f - u); val r = 4f + 3.2f * abs(sin(i * 5.1f))
            c.fillPolygon(ell(x, y, r + 1.4f, n = 12), 0xFF5A371C.toInt()); c.fillPolygon(ell(x, y, r, n = 12), if (i % 3 == 0) 0xFFB07A48.toInt() else 0xFF8F5E35.toInt())
        }
        if (t > 2.75f) {   // косточка вылетает из ямки и ложится рядом
            val u = ((t - 2.75f) / 0.55f).coerceIn(0f, 1f); val g = 1f - s(5f, 5.35f)
            if (g > 0.05f) Toys.bone(stage.set(c, hx, 392f, g, g, 0f, 0f), hx - dir * 26f * u, 386f - 4f * 88f * u * (1f - u), dir * (6.6f * (1f - u) - 0.2f))
        }
    }

    private fun drawSketch(c: RigCanvas, fur: Int, paint: (RigCanvas) -> Unit) {
        val top = 84f; val bottom = 424f
        pencil.out = c; pencil.seed = (t * 8f).toInt()
        val going = t < 1.2f
        val e = if (going) lerp(top, bottom, s(0.2f, 1.2f)) else lerp(bottom, top, s(2.9f, 3.9f))   // выше черты — набросок, ниже — в цвете
        if (e >= bottom - 1f) { paint(pencil); if (t > 2.6f) tool(c, 200f + 95f * sin(t * 15f), e, fur, false); return }
        if (e <= top + 1f) { paint(c); return }
        // край неровный, как от штрихов
        val n = 16; val edge = FloatArray((n + 1) * 2)
        for (i in 0..n) { edge[i * 2] = 380f * i / n + 10f; edge[i * 2 + 1] = e + 7f * sin(i * 2.3f + pencil.seed) }
        c.pushClip(edge + floatArrayOf(390f, 460f, 10f, 460f)); paint(c); c.popClip()
        c.pushClip(edge + floatArrayOf(390f, 0f, 10f, 0f)); paint(pencil); c.popClip()
        tool(c, 200f + 95f * sin(t * 15f), e, fur, going)
    }

    /** Карандаш (или кисть с краской), кончик в точке ([x], [y]). */
    private fun tool(c: RigCanvas, x: Float, y: Float, fur: Int, isPencil: Boolean) {
        val ux = 0.62f; val uy = -0.785f      // куда смотрит тупой конец
        fun p(l: Float, w: Float) = floatArrayOf(x + ux * l - uy * w, y + uy * l + ux * w)
        fun quad(a: Float, wa: Float, b: Float, wb: Float) = p(a, -wa) + p(b, -wb) + p(b, wb) + p(a, wa)
        val ink = 0xFF4A3B32.toInt()
        c.fillPolygon(quad(-3f, 1.5f, 18f, 9.5f) , ink); c.fillPolygon(quad(16f, 9.5f, 82f, 9.5f), ink)
        if (isPencil) {
            c.fillPolygon(quad(1f, 0.6f, 18f, 7.3f), 0xFFF6D9B0.toInt()); c.fillPolygon(quad(-1f, 0.8f, 6f, 3f), 0xFF3C3C44.toInt())
            c.fillPolygon(quad(18f, 7.3f, 66f, 7.3f), 0xFFFFC83D.toInt()); c.fillPolygon(quad(18f, -1f, 66f, -7.3f).let { quad(18f, 2f, 66f, 2f) }, 0xFFFFE08A.toInt())
            c.fillPolygon(quad(66f, 7.3f, 71f, 7.3f), 0xFFB8C0CC.toInt()); c.fillPolygon(quad(71f, 7.3f, 80f, 6.5f), 0xFFFF8FA3.toInt())
        } else {
            c.fillPolygon(quad(-1f, 0.8f, 18f, 7.3f), fur); c.fillPolygon(quad(18f, 7.3f, 28f, 6f), 0xFFB8C0CC.toInt()); c.fillPolygon(quad(28f, 6f, 80f, 4f), 0xFF5B8DEF.toInt())
        }
    }

    private fun drawHole(c: RigCanvas, paint: (RigCanvas) -> Unit) {
        val open = if (t < 1.7f) 0f else if (t < 7.4f) 1f else 1f - s(7.4f, 7.7f)
        if (open > 0.02f) {
            val r = HR * open
            c.fillPolygon(ell(HX, HY, r + 7f), 0xFFB9AE9F.toInt()); c.fillPolygon(ell(HX, HY + 1.5f, r + 5f), 0xFFF4EEE4.toInt())
            c.fillShapes(listOf(ell(HX, HY, r)), HX, HY + 20f, HR * 1.15f, 0.1f, 0xFF3A2F6B.toInt(), 0xFF120E2A.toInt())
            if (open > 0.8f) for (i in 0 until 11) {   // а внутри — космос
                val a = i * 2.4f; val d = (18f + i * 8.2f) * open; val tw = 1.2f + 1.1f * abs(sin(t * 2.2f + i * 1.7f))
                c.fillPolygon(ell(HX + cos(a) * d, HY + sin(a) * d, tw, tw, 8), if (i % 3 == 0) 0xFFFFE08A.toInt() else 0xFFE8E6FF.toInt())
            }
        }
        if (t < 1.7f) cut(c, s(0.3f, 1.6f))
        val rim = ell(HX, HY, HR)
        when {
            t < 2.2f -> { place(c, lerp(1f, 0.82f, s(0f, 0.35f)), 0f); paint(stage) }
            t < 2.9f -> {   // запрыгивает внутрь
                val u = (t - 2.2f) / 0.7f; val sc = lerp(0.82f, 0.55f, s(u / 0.45f))
                if (u < 0.45f) { place(c, sc, -45f * s(u / 0.45f)); paint(stage) }
                else { val v = (u - 0.45f) / 0.55f; c.pushClip(rim); place(c, sc, -45f + 260f * v * v); paint(stage); c.popClip() }
            }
            t < 4.2f -> {   // темно, видно только глаза
                val x = HX + 22f * s(3.35f, 3.5f) - 44f * s(3.7f, 3.85f); val k = s(3.0f, 3.12f) * (1f - s(4.05f, 4.15f)) * (if (t in 3.52f..3.64f) 0.12f else 1f)
                if (k > 0.03f) for (q in -1..1 step 2) { c.fillPolygon(ell(x + q * 25f, HY + 14f, 15f, 19f * k), 0xFFFFF7D6.toInt()); c.fillPolygon(ell(x + q * 25f + (x - HX) * 0.25f, HY + 15f, 6.5f, 9.5f * k), 0xFF1A1230.toInt()) }
            }
            t < 6.7f -> {   // выглядывает
                val u = t - 4.2f; val spring = 1f - exp(-7f * u) * cos(u * 11f)
                val ty = lerp(230f, peek, spring) + 20f * s(6.35f, 6.65f) + 3f * sin(t * 4f)
                c.pushClip(rim); place(c, 0.9f, ty); paint(stage); c.popClip()
                paws(c, s(0.25f, 0.4f, u), fur0)
            }
            else -> {   // выпрыгивает обратно
                val u = ((t - 6.7f) / 0.6f).coerceIn(0f, 1f)
                place(c, lerp(0.9f, 1f, s(u)), (peek + 20f) * (1f - u) - 4f * 62f * u * (1f - u)); paint(stage)
            }
        }
        if (t in 1.7f..2.4f) {   // вырезанный кружок отваливается
            val u = (t - 1.7f) / 0.7f; val y = HY + 210f * u * u; val a = ((1f - s((u - 0.45f) / 0.55f)) * 255).toInt() shl 24
            c.fillPolygon(ell(HX + 26f * u, y, HR * (1f - 0.2f * u), HR * max(0.06f, 1f - 1.25f * u)), a or 0xB9AE9F); c.fillPolygon(ell(HX + 26f * u, y - 2f, HR * (1f - 0.2f * u) - 3f, max(2f, HR * (1f - 1.25f * u) - 3f)), a or 0xF4EEE4)
        }
    }
    private fun s(a: Float, b: Float, v: Float) = s((v - a) / (b - a))
    private fun place(c: RigCanvas, sc: Float, ty: Float) = stage.set(c, 200f, 392f, sc * kx, sc * tall.value, 0f, ty)

    /** Цвета лапок на краю дырки: лапа и контур. */
    var peek = 62f      // насколько высовывается: голова у котика ниже
    var paw = 0xFFFFFFFF.toInt(); var line = 0xFF000000.toInt()
    private val fur0 get() = paw
    private fun paws(c: RigCanvas, k: Float, col: Int) {
        if (k < 0.03f) return
        for (q in -1..1 step 2) {
            val x = HX + q * 62f; val y = HY + sqrt(HR * HR - 62f * 62f) + 3f + 26f * (1f - k)
            c.fillPolygon(ell(x, y, 21f * k, 14.5f * k), line); c.fillPolygon(ell(x, y, 18.4f * k, 12f * k), col)
            for (i in -1..1 step 2) c.strokePolyline(floatArrayOf(x + i * 6f, y + 3f, x + i * 6f, y + 10f * k), 2f, line)
        }
    }

    /** Пунктир по кругу и ножницы на его конце. */
    private fun cut(c: RigCanvas, k: Float) {
        val n = 34; val p2 = 2f * PI.toFloat(); val a0 = -PI.toFloat() * 0.5f
        for (i in 0 until (n * k).toInt()) {
            val a = a0 + p2 * i / n; val b = a + p2 / n * 0.55f
            val o = FloatArray(8) { val g = a + (b - a) * (it / 2) / 3f; if (it % 2 == 0) HX + cos(g) * HR else HY + sin(g) * HR }
            c.strokePolyline(o, 7.5f, 0xE6FFFFFF.toInt()); c.strokePolyline(o, 4f, 0xFF5B6478.toInt())
        }
        val a = a0 + p2 * k; val x = HX + cos(a) * HR; val y = HY + sin(a) * HR
        val dx = -sin(a); val dy = cos(a)      // вперёд по кругу
        val op = 0.16f + 0.2f * abs(sin(t * 11f))
        for (pass in 0..1) for (q in -1..1 step 2) {
            val ca = cos(op * q); val sa = sin(op * q); val fx = dx * ca - dy * sa; val fy = dx * sa + dy * ca
            val bx = dx * ca + dy * sa; val by = -dx * sa + dy * ca     // ручка — с другой стороны от винта
            val g = if (pass == 0) 2.6f else 0f
            c.strokePolyline(floatArrayOf(x, y, x + fx * 34f, y + fy * 34f), 6f + g * 2f, if (pass == 0) 0xFF39404F.toInt() else 0xFFD5DCE8.toInt())
            c.strokePolyline(ell(x - bx * 24f - dy * q * 7f, y - by * 24f + dx * q * 7f, 9f, 9f, 18).let { it + floatArrayOf(it[0], it[1]) }, 5f + g * 2f, if (pass == 0) 0xFF39404F.toInt() else 0xFFFF6B5E.toInt())
        }
        c.fillPolygon(ell(x, y, 3f, 3f, 10), 0xFF39404F.toInt())
    }

    /** Карандашный набросок: бумага вместо меха, дрожащие графитовые линии и штриховка. */
    private class Sketch : RigCanvas {
        lateinit var out: RigCanvas
        var seed = 0
        private fun lum(c: Int) = ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) / 255f
        private fun gray(c: Int): Int {
            val l = lum(c); if (l < 0.34f) return (c and (0xFF shl 24)) or 0x55565E
            val g = (218 + 37 * min(1f, (l - 0.34f) / 0.5f)).toInt(); return (c and (0xFF shl 24)) or (g shl 16) or (g shl 8) or (g - 3)
        }
        private fun shake(p: FloatArray, a: Float) = FloatArray(p.size) {
            val x = p[it and 1.inv()]; val y = p[it or 1]
            p[it] + a * (if (it % 2 == 0) sin(y * 0.11f + seed * 2.1f) + 0.6f * sin(y * 0.31f - seed * 1.3f) else sin(x * 0.12f + seed * 1.7f) + 0.6f * sin(x * 0.27f + seed * 2.9f))
        }
        override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {}
        override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {}
        override fun pushClip(poly: FloatArray) = out.pushClip(poly)
        override fun popClip() = out.popClip()
        override fun fillPolygon(poly: FloatArray, argb: Int) = out.fillPolygon(shake(poly, 0.35f), gray(argb))
        override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) = out.strokePolyline(shake(pts, 0.7f), width * 0.85f, gray(argb))
        override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) {
            val solid = (outer ushr 24) > 250 && (inner ushr 24) > 250
            val outline = r == 0f && (outer ushr 24) > 250 && lum(outer) < 0.45f
            val flat = if (r > 0f && !solid) inner else outer
            // большие тёмные пятна (носочки) — лёгким грифелем, линии — густым
            val col = if (outline) 0xFF55565E.toInt() else if (r > 0f && lum(flat) < 0.34f) (flat and (0xFF shl 24)) or 0x8E9099 else gray(flat)
            out.fillShapes(polys.map { shake(it, if (outline) 1.5f else 0.35f) }, cx, cy, 0f, 0f, 0, col)
            if (!solid || r < 60f) return
            for (p in polys) {   // штриховка с теневой стороны
                var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
                for (i in p.indices step 2) { x0 = min(x0, p[i]); x1 = max(x1, p[i]); y0 = min(y0, p[i + 1]); y1 = max(y1, p[i + 1]) }
                if (x1 - x0 < 40f || y1 - y0 < 40f) continue
                out.pushClip(p)
                val w = x1 - x0; val h = y1 - y0
                for (i in 0 until 7) { val x = x0 + w * (0.62f + i * 0.07f) + 1.5f * sin(seed * 1.9f + i); out.strokePolyline(floatArrayOf(x + h * 0.16f, y0 + h * (0.38f + 0.03f * i), x - h * 0.08f, y0 + h * 0.95f), 1.5f, 0x8055565E.toInt()) }
                out.popClip()
            }
        }
    }
}
