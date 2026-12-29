package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Мультяшный лисёнок, целиком нарисованный кодом.
 *
 * Тело собрано из объёмных «шариков» и «капсул» в 3D (как у классических виртуальных питомцев):
 * каждая часть — точка в пространстве, на экране — простая фигура с контуром. Поэтому лисёнка можно
 * повернуть любой стороной (боком, спиной, мордочкой), он ходит на четырёх лапах, сидит, лежит и спит.
 *
 * Пространство вывода то же, что у [FoxRig]: 400×400, земля на y = 392, центр по x = 200.
 */
class DrawnFox {
    // ------------------------------------------------------------------ управление
    /** Куда смотрит телом, градусы: 0 — вправо, 90 — на зрителя, 180 — влево, 270 — спиной. */
    var heading = 90f
    /** 0 — стоит, 1 — сидит. */
    var sit = 1f
    /** 0..1 — лёг (сфинксом). */
    var lie = 0f
    /** 0..1 — спит клубком (поверх «лёг»). */
    var sleep = 0f
    /** Скорость по земле, единиц рига в секунду: длина и частота шага подбираются так, чтобы лапы не скользили. */
    var speed = 0f
    /** Точка взгляда в пространстве вывода 400×400 (или null — смотрит сам по себе). */
    var lookTarget: FloatArray? = null
    /** Веки: -1 — сами, 0.5 — прищур, 1 — закрыты. */
    var eyesOverride = -1f
    /** Протянутая лапка 0..1. */
    var pawHold = 0f
    /** Кружится голова или обморок — не стоит запускать другие действия. */
    val busy get() = faintT >= 0f || dizzyT >= 0f
    /** Куда смотреть: -1..1 по горизонтали (влево-вправо на экране) и вертикали. */
    var lookX = 0f
    var lookY = 0f
    var expression = "neutral"
    /** Мурчит 0..1. */
    var purr = 0f
    /** Хвост: размах 0..1 и частота. */
    var wag = 0.3f
    var wagHz = 0.7f
    /** Присел перед прыжком / вытянулся в прыжке. */
    var crouch = 0f
    var stretch = 0f
    /** Наклон головы, градусы. */
    var headTilt = 0f
    /** Высота над землёй (единицы рига): тень остаётся на земле. */
    var lift = 0f
    var palette = Palette.FIRE
    private var coatId = "fire"

    class Palette(val fur: Int, val furLight: Int, val furShade: Int, val cream: Int, val sock: Int,
                  val earIn: Int, val iris: Int, val line: Int) {
        companion object {
            val FIRE = Palette(0xFFF7953F.toInt(), 0xFFFFB866.toInt(), 0xFFE5702B.toInt(), 0xFFFFF7EC.toInt(), 0xFF5B3527.toInt(),
                0xFFFFB3A6.toInt(), 0xFFB5642A.toInt(), 0xFF7A3B1C.toInt())
        }
    }

    /** Окрас из [Coat]. */
    fun setCoat(id: String?) {
        val st = Coat.byId(id); coatId = st.id
        if (st.id == "fire") { palette = Palette.FIRE; return }
        val fur = mix(st.furDark, st.furLight, 0.62f)
        palette = Palette(fur, mix(st.furDark, st.furLight, 0.92f), mix(st.furDark, st.furLight, 0.45f),
            if (st.creamTint >= 0) mix(st.creamTint, 0xFFFFFF, 0.3f) else Palette.FIRE.cream,
            if (st.sockDark >= 0) mix(st.sockDark, st.sockLight, 0.4f) else Palette.FIRE.sock,
            Palette.FIRE.earIn, if (st.iris >= 0) st.iris or (0xFF shl 24) else Palette.FIRE.iris,
            mix(st.furDark, 0x000000, 0.25f))
    }
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    private fun withAlpha(c: Int, a: Float) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (c and 0xFFFFFF)

    // ------------------------------------------------------------------ живость
    private val earL = Spring(0f, 160f, 0.35f)
    private val earR = Spring(0f, 160f, 0.35f)
    private val headYaw = Spring(0f, 40f, 0.85f)
    private val headPitch = Spring(0f, 40f, 0.85f)
    private val sitS = Spring(1f, 60f, 0.9f)
    private val lieS = Spring(0f, 40f, 0.95f)
    private val sleepS = Spring(0f, 30f, 1f)
    private val walkS = Spring(0f, 30f, 1f)
    private val crouchS = Spring(0f, 900f, 0.5f)
    private val stretchS = Spring(0f, 800f, 0.6f)
    private val tiltS = Spring(0f, 60f, 0.8f)
    private val eyeOpen = Spring(1f, 300f, 1f)
    private val pupilX = Spring(0f, 600f, 0.9f)
    private val pupilY = Spring(0f, 600f, 0.9f)
    private var time = 0f
    private var walkPhase = 0f
    private var tailPhase = 0f
    private var breath = 0f
    private var blinkT = -1f
    private var nextBlink = 2f
    private var nextFlick = 3f
    private var nextGlance = 1.5f
    private var glanceX = 0f; private var glanceY = 0f
    // разовые действия: время с начала, -1 — не идёт
    private var waveT = -1f; private var groomT = -1f; private var batT = -1f; private var yawnT = -1f
    private var shakeT = -1f; private var listenT = -1f; private var listenSide = 1f; private var startleT = -1f
    private var sniffT = -1f; private var dizzyT = -1f; private var faintT = -1f; private var stepT = -1f; private var stepSide = 1f
    private var stars = 0f
    private var mouthOpen = 0f; private var tongue = 0f
    private var pawUp = 0f; private var pawX = 0f; private var pawY = 0f; private var pawZ = 0f   // поднятая лапа
    private var turn = 90f; private var turnV = 0f       // текущий курс и его скорость
    private var stride = 0f; private var paceV = 0f
    private var headShakeYaw = 0f; private var figTilt = 0f
    private var nextHeart = 0f
    private val hearts = ArrayList<FloatArray>()         // x, y, vx, возраст, жизнь


    fun impulse(name: String) {
        when (name) {
            "blink" -> if (blinkT < 0f) blinkT = 0f
            "flick" -> flick(Random.nextBoolean())
            "startle" -> { startleT = 0f; waveT = -1f; groomT = -1f; yawnT = -1f; earL.velocity -= 200f; earR.velocity -= 200f }
            "wave" -> { waveT = 0f; groomT = -1f }
            "groom" -> { groomT = 0f; waveT = -1f }
            "bat" -> { batT = 0f; waveT = -1f; groomT = -1f }
            "yawn" -> yawnT = 0f
            "shake" -> shakeT = 0f
            "sniff" -> sniffT = 0f
            "listenL" -> { listenT = 0f; listenSide = -1f; earR.velocity -= 240f }
            "listenR" -> { listenT = 0f; listenSide = 1f; earL.velocity -= 240f }
            "step" -> { stepT = 0f; stepSide = -stepSide }
            "stepL" -> { stepT = 0f; stepSide = 1f }
            "stepR" -> { stepT = 0f; stepSide = -1f }
            "dizzy" -> if (faintT < 0f) { dizzyT = 0f; waveT = -1f; groomT = -1f }
            "faint" -> { faintT = 0f; dizzyT = -1f; waveT = -1f; groomT = -1f; yawnT = -1f }
            "heart" -> spawnHeart()
            "hearts" -> repeat(4) { spawnHeart() }
        }
    }

    private fun spawnHeart() {
        if (hearts.size < 12) hearts += floatArrayOf(Random.nextFloat() * 90f - 45f, -50f - Random.nextFloat() * 20f, Random.nextFloat() * 20f - 10f, 0f, 1.3f + Random.nextFloat() * 0.6f)
    }
    private fun smooth(v: Float): Float { val k = v.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    /** Огибающая: нарастание [a], держится до [b], спад до [e]. */
    private fun env(t: Float, a: Float, b: Float, e: Float) = if (t < a) smooth(t / a) else if (t < b) 1f else 1f - smooth((t - b) / (e - b))

    private fun flick(left: Boolean) {
        val v = (if (Random.nextBoolean()) 1f else -1f) * (120f + Random.nextFloat() * 100f)
        if (left) earL.velocity += v else earR.velocity += v
    }

    fun update(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.1f)
        time += dt
        val pi2 = 2f * PI.toFloat()

        // --- разворот: по кратчайшей дуге, голова ведёт, тело догоняет
        val diff = ((heading - turn) % 360f + 540f) % 360f - 180f
        turnV += (diff * 70f - turnV * 14f) * dt
        turn = (turn + turnV * dt + 360f) % 360f

        // --- разовые действия
        var wantSit = sit; var wantLie = lie
        var lid = 0f; var mo = 0f; var tg = 0f; var ear = 0f; var pitch = 0f; var roll = headTilt; var yawAdd = 0f
        var up = 0f; var px = 0f; var py = 0f; var pz = 0f
        var st = 0f; var tilt = 0f
        fun adv(t: Float, len: Float) = if (t < 0f) -1f else if (t + dt > len) -1f else t + dt
        waveT = adv(waveT, 2.3f); groomT = adv(groomT, 4.1f); batT = adv(batT, 0.5f); yawnT = adv(yawnT, 2.4f); shakeT = adv(shakeT, 0.8f)
        listenT = adv(listenT, 1.6f); startleT = adv(startleT, 1f); sniffT = adv(sniffT, 1.1f); dizzyT = adv(dizzyT, 2.7f); stepT = adv(stepT, 0.35f)
        if (pawHold > 0.01f) { up = pawHold; px = 58f; py = -50f; pz = 16f }
        if (waveT >= 0f) {   // машет: лапка у щеки, качается
            up = env(waveT, 0.25f, 1.9f, 2.3f); val o = sin(waveT * pi2 * 2.6f)
            px = 34f; py = -112f - 6f * abs(o); pz = 62f + 13f * o; roll += 6f * up
        }
        if (groomT >= 0f) {  // умывается: лижет лапку, потом трёт мордочку
            up = env(groomT, 0.45f, 3.6f, 4.1f); val lick = groomT < 2.1f
            val o = sin(groomT * pi2 * (if (lick) 3f else 1.5f))
            px = 74f; pz = if (lick) 8f else 26f + 6f * o; py = if (lick) -106f + 3f * o else -132f + 14f * o
            lid = max(lid, up * (if (lick) 0.55f else 1f)); pitch += 9f * up; roll += (if (lick) 0f else 6f * o) * up
            if (lick) { mo = 0.35f * up; tg = up * (0.6f + 0.4f * o) }
        }
        if (batT >= 0f) {    // бьёт лапкой по клубку
            val t = batT
            up = env(t, 0.12f, 0.32f, 0.5f); px = if (t < 0.14f) 44f else 82f; py = if (t < 0.14f) -84f else -22f; pz = 14f
            pitch += 8f * up
        }
        if (yawnT >= 0f) { val k = env(yawnT, 0.8f, 1.6f, 2.3f); mo = 1.25f * k; lid = max(lid, min(1f, 1.3f * k)); pitch -= 13f * k; ear += 20f * k; tg = 0.6f * k }
        if (shakeT >= 0f) { val k = 1f - shakeT / 0.8f; yawAdd = 34f * k * sin(shakeT * pi2 * 5.5f); lid = max(lid, 0.8f * k); roll += 9f * k * sin(shakeT * pi2 * 5.5f + 0.8f) }
        if (listenT >= 0f) { val k = env(listenT, 0.15f, 1.2f, 1.6f); yawAdd += -listenSide * 26f * k * sin(turn * PI.toFloat() / 180f); ear -= 12f * k; roll += listenSide * 8f * k }
        if (startleT >= 0f) { val k = 1f - smooth(startleT); ear -= 16f * k; pitch -= 7f * k }
        if (sniffT >= 0f) pitch += 5f + 3f * sin(sniffT * pi2 * 5f)
        var swirl = false
        if (dizzyT >= 0f) {
            val k = env(dizzyT, 0.25f, 2.2f, 2.7f); val w = dizzyT * pi2 * 1.25f
            swirl = true; yawAdd += 16f * k * sin(w); pitch += 9f * k * cos(w); roll += 10f * k * sin(w + 0.6f); tilt = 6f * k * sin(w * 0.5f); st = k; ear += 20f * k; mo = max(mo, 0.25f * k)
        }
        if (faintT >= 0f) {
            faintT += dt; val t = faintT
            when {
                t < 0.8f -> { swirl = true; st = 1f; tilt = 9f * sin(t * pi2 * 2.2f) * t / 0.8f; roll += 12f * sin(t * pi2 * 1.4f); ear += 20f; mo = 0.25f }
                t < 3.4f -> { wantLie = 1f; wantSit = 0f; st = 1f; lid = 1f; ear += 34f; mo = 0.4f; tg = 1f; pitch += 16f; roll += 13f }   // плюх
                t < 4.2f -> { st = 1f - (t - 3.4f) / 0.8f; lid = 0.5f; ear += 12f }
                else -> { if (shakeT < 0f && t - dt < 4.2f) shakeT = 0f; if (t > 5f) faintT = -1f }
            }
        }
        swirlK = (swirlK + (if (swirl) dt else -dt) * 7f).coerceIn(0f, 1f)   // спирали включаются через моргание
        stars += (st - stars) * min(1f, dt * 7f)
        figTilt += (tilt - figTilt) * min(1f, dt * 25f)
        headShakeYaw = yawAdd
        val kp = min(1f, dt * 22f)
        pawUp += (up - pawUp) * kp
        if (up > 0f) { if (pawUp < 0.1f) { pawX = px; pawY = py; pawZ = pz } else { pawX += (px - pawX) * kp; pawY += (py - pawY) * kp; pawZ += (pz - pawZ) * kp } }

        // --- шаг: частота и длина из скорости, чтобы опорная лапа стояла на месте
        paceV += (abs(speed) - paceV) * min(1f, dt * 9f)   // шаг меняется плавно, лапы не дёргаются
        val v = paceV
        walkS.target = min(1f, v / 45f)
        val freq = min(3.6f, 1.3f + v / 220f)
        stride = min(v * 0.6f / freq, 84f)
        if (walkS.value > 0.02f) walkPhase = (walkPhase + dt * freq) % 1f
        sitS.target = wantSit; lieS.target = wantLie; sleepS.target = sleep
        crouchS.target = crouch; stretchS.target = stretch; tiltS.target = roll + 6f * purr
        tailPhase += dt * wagHz * pi2
        breath = sin(time * pi2 * (if (sleepS.value > 0.5f) 0.22f else 0.33f))

        // --- моргание и взгляд
        nextBlink -= dt
        if (nextBlink <= 0f && blinkT < 0f) { blinkT = 0f; nextBlink = if (Random.nextFloat() < 0.15f) 0.3f else 2f + Random.nextFloat() * 4f }
        var blink = 0f
        if (blinkT >= 0f) { blinkT += dt; blink = if (blinkT < 0.07f) blinkT / 0.07f else if (blinkT < 0.2f) 1f - (blinkT - 0.07f) / 0.13f else { blinkT = -1f; 0f } }
        val closed = when (expression) { "content" -> 1f; "sleepy" -> 0.5f; "sad" -> 0.2f; "annoyed" -> 0.35f; else -> 0f }
        eyeOpen.target = 1f - max(max(blink, closed), max(max(lid, eyesOverride), max(sleepS.value, purr)))
        nextGlance -= dt
        if (nextGlance <= 0f) { glanceX = Random.nextFloat() * 1.4f - 0.7f; glanceY = Random.nextFloat() * 0.7f - 0.35f; nextGlance = 0.8f + Random.nextFloat() * 2.8f }
        val lt = lookTarget
        val lx = if (lt != null) ((lt[0] - 200f) / 150f).coerceIn(-1f, 1f) else (lookX + glanceX * (1f - abs(lookX))).coerceIn(-1f, 1f)
        val ly = if (lt != null) ((lt[1] - 190f) / 150f).coerceIn(-1f, 1f) else (lookY + glanceY * (1f - abs(lookY))).coerceIn(-1f, 1f)
        pupilX.target = lx; pupilY.target = ly
        val ha = turn * PI.toFloat() / 180f
        // голова поворачивается за взглядом; в профиль чуть развёрнута к зрителю; при развороте опережает тело
        val toViewer = 26f * cos(ha) * ((sin(ha) + 0.5f) / 0.5f).coerceIn(0f, 1f)
        headYaw.target = ((-lx * 34f * sin(ha) + toViewer) * (1f - sleepS.value) + (diff * 0.5f).coerceIn(-45f, 45f)) * (1f - pawUp * 0.5f)
        headPitch.target = ly * 14f + pitch + (when (expression) { "sad" -> 11f; "sleepy" -> 7f; else -> 0f })

        // --- пасть и язычок
        if (expression == "excited") { mo = max(mo, 0.5f + 0.1f * sin(time * pi2 * 3f)); tg = max(tg, 0.55f) }
        if (expression == "happy") mo = max(mo, 0.35f)
        if (expression == "surprised") mo = max(mo, 0.22f)
        mouthOpen += (mo - mouthOpen) * min(1f, dt * 14f); tongue += (tg - tongue) * min(1f, dt * 14f)

        // --- уши: назад, когда грустит, мурчит, спит и на бегу; живые подёргивания
        val earBase = when (expression) { "sad" -> 30f; "content" -> 14f; "annoyed" -> 30f; "surprised", "curious" -> -10f; "sleepy" -> 18f; else -> 0f } +
            16f * purr + 18f * sleepS.value + ear + min(22f, v * 0.035f) + abs(turnV) * 0.02f
        earL.target = earBase; earR.target = earBase
        nextFlick -= dt
        if (nextFlick <= 0f) { flick(Random.nextBoolean()); nextFlick = 2.5f + Random.nextFloat() * 6f }

        // --- сердечки
        if (purr > 0.3f) { nextHeart -= dt; if (nextHeart <= 0f) { spawnHeart(); nextHeart = 0.7f + Random.nextFloat() * 0.6f } }
        val hi = hearts.iterator()
        while (hi.hasNext()) { val h = hi.next(); h[3] += dt; h[0] += (h[2] + 14f * sin(h[3] * 5f)) * dt; h[1] -= 55f * dt; if (h[3] > h[4]) hi.remove() }

        for (q in springs) q.update(dt)
    }
    private var swirlK = 0f

    private val springs = listOf(earL, earR, headYaw, headPitch, sitS, lieS, sleepS, walkS, crouchS, stretchS, tiltS, eyeOpen, pupilX, pupilY)

    // ------------------------------------------------------------------ 3D
    // локальная система лисёнка: x — вперёд (куда смотрит), y — вниз (земля y = 0), z — вбок
    private var hc = 0f; private var hs = 1f      // cos/sin курса
    private val camT = 14f * PI.toFloat() / 180f  // камера чуть сверху
    private val ct = cos(camT); private val st = sin(camT)

    private class P(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
        fun set(a: Float, b: Float, c: Float): P { x = a; y = b; z = c; return this }
        fun set(o: P): P { x = o.x; y = o.y; z = o.z; return this }
    }

    // экранная проекция локальной точки
    private var sx = 0f; private var sy = 0f; private var sd = 0f
    private fun proj(lx: Float, ly: Float, lz: Float) {
        val wx = lx * hc - lz * hs
        val wz = lx * hs + lz * hc
        sx = 200f + wx - ly * figTilt * 0.0175f; sy = 392f - lift + ly * ct + wz * st; sd = wz * ct - ly * st
    }
    private fun proj(p: P) = proj(p.x, p.y, p.z)

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    /** Смесь трёх поз: стоя / сидя / лёжа. */
    private fun pose(stand: Float, sitV: Float, lieV: Float): Float {
        val s = sitS.value.coerceIn(0f, 1f); val l = lieS.value.coerceIn(0f, 1f)
        return lerp(lerp(stand, sitV, s), lieV, l)
    }

    // ------------------------------------------------------------------ отрисовка
    /** Фигура: 0 — овал (x, y, rx, ry), 1 — капсула (ax, ay, ar, bx, by, br), 2 — многоугольник. */
    private class Shape(val kind: Int, val a: FloatArray)
    /**
     * Часть тела. Все части одного меха заливаются общим светом, поэтому на стыках не видно границ;
     * тёмный контур один — вокруг всего силуэта. [crease] — мягкая складка там, где часть лежит поверх тела.
     */
    private class Part {
        var depth = 0f; var crease = 0f
        val fur = ArrayList<Shape>()                       // мех: заливка общим светом
        val soft = ArrayList<Shape>()                      // мех без складки: слит с телом
        val extra = ArrayList<Shape>()                     // только в силуэт (носик)
        var paint: ((RigCanvas) -> Unit)? = null           // рисунок поверх меха
        fun reset() { depth = 0f; crease = 0f; fur.clear(); soft.clear(); extra.clear(); paint = null }
    }
    // хвост, 4 лапы, тело, грудка, голова
    private val parts = Array(8) { Part() }
    private val T = 0; private val BODY = 5; private val BIB = 6; private val HEAD = 7
    /** Порядок рисования помнится между кадрами: части меняются местами, только когда одна явно ближе. */
    private val order = IntArray(8) { it }

    private fun oval(x: Float, y: Float, rx: Float, ry: Float = rx) = Shape(0, floatArrayOf(x, y, rx, ry))
    private fun limb(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float) = Shape(1, floatArrayOf(ax, ay, ar, bx, by, br))

    // общий свет: сверху слева, привязан к голове
    private var lightX = 0f; private var lightY = 0f; private var lightR = 1f
    private val LW = 2.9f   // толщина контура
    private fun fur(c: RigCanvas, polys: List<FloatArray>, light: Int = palette.furLight, dark: Int = palette.furShade) =
        c.fillShapes(polys, lightX, lightY, lightR, 0.08f, light, dark)
    /** Пятно с мягким краем: цвет [argb] плавно сходит на нет к радиусу [r]. */
    private fun glow(c: RigCanvas, poly: FloatArray, x: Float, y: Float, r: Float, hold: Float, argb: Int) =
        c.fillShapes(listOf(poly), x, y, r, hold, argb, argb and 0xFFFFFF)

    fun draw(c: RigCanvas, alpha: Float = 1f) {
        val h = turn * PI.toFloat() / 180f
        hc = cos(h); hs = sin(h)
        val pal = palette
        val sitV = sitS.value.coerceIn(0f, 1f)
        val lieV = lieS.value.coerceIn(0f, 1f)
        val slp = sleepS.value.coerceIn(0f, 1f)
        val wv = walkS.value.coerceIn(0f, 1f) * (1f - sitV) * (1f - lieV)
        val cr = crouchS.value; val sr = stretchS.value
        val bob = -abs(sin(walkPhase * 4f * PI.toFloat())) * 3.5f * wv
        val drop = cr * 14f - sr * 6f
        val br = breath * (1.2f + purr * 0.6f)
        val buzz = sin(time * 2f * PI.toFloat() * 23f) * 0.22f * purr

        // --- скелет
        val hip = P(pose(-36f, -20f, -40f), pose(-70f, -38f, -30f) + bob + drop * 0.8f, 0f)
        val chest = P(pose(30f, 8f, 30f), pose(-74f, -80f, -36f) + bob + drop - br * 0.4f + buzz, 0f)
        val headC = P(pose(62f, 20f, 56f), pose(-134f, -152f, -86f) + bob * 1.3f + drop * 1.2f - br * 0.8f + buzz, 0f)
        // во сне голова ложится на лапы и поворачивается к хвосту
        headC.x = lerp(headC.x, 46f, slp); headC.y = lerp(headC.y, -56f, slp); headC.z = lerp(headC.z, 16f, slp)
        val headR = 60f
        // вытягивание в прыжке: тело длиннее
        chest.x += sr * 10f; headC.x += sr * 14f; hip.x -= sr * 6f

        for (q in parts) q.reset()
        val P2 = PI.toFloat()

        // --- тень
        proj(0f, 0f, 0f)
        val shW = 92f + 30f * lieV + abs(hc) * 30f
        val shK = (1f - lift / 260f).coerceIn(0.4f, 1f)
        for (q in 0 until 7) c.fillPolygon(ellipse(sx - 4f, sy + lift, shW * shK * (1.04f - q * 0.07f), 15f * shK * (1.04f - q * 0.09f), 28), withAlpha(0x2A1A10, alpha * 0.036f))

        // --- тело: от бёдер к груди, одна гладкая форма
        proj(hip); val hipX = sx; val hipY = sy; val hipD = sd
        proj(chest); val chX = sx; val chY = sy; val chD = sd
        val hipR = pose(34f, 45f, 41f) + br * 0.5f; val chR = pose(41f, 36f, 38f) + br * 0.7f
        val body = parts[BODY]
        body.depth = (hipD + chD) / 2f
        body.fur += limb(hipX, hipY, hipR, chX, chY, chR)
        val bd = body.depth

        // --- хвост: пушистая кисть, сужается к корню и к кончику, белизна проступает плавно
        val tail = parts[T]
        val tailN = 24
        val tcx = FloatArray(tailN); val tcy = FloatArray(tailN); val tcr = FloatArray(tailN)
        var tailDepth = 0f
        for (i in 0 until tailN) {
            val t = i / (tailN - 1f)
            val swing = (sin(tailPhase - t * 3.3f) * (8f + 26f * wag) + (turnV * 0.09f).coerceIn(-40f, 40f) * t) * t * (1f - slp * 0.8f)   // при развороте хвост заносит
            // стоя: назад и вверх, кончик загибается
            val ax = -66f - t * 88f; val ay = -76f - t * 66f + t * t * 26f; val az = swing
            // сидя: идёт назад и вбок, потом вперёд по земле вокруг лап
            val ang = t * 2.35f
            val bx = -40f - 42f * sin(ang) + 34f * t; val by = -26f + 8f * t; val bz = 20f + 50f * (1f - cos(ang)) * 0.8f + swing * 0.3f
            // лёжа: по земле назад-вбок
            val lx = -66f - t * 74f; val ly = -28f + t * 8f; val lz = 10f + 48f * t + swing * 0.5f
            var x = pose(ax, bx, lx); var y = pose(ay, by, ly); var z = pose(az, bz, lz)
            // во сне — обёрнут вокруг мордочки
            x = lerp(x, -54f + 116f * t, slp); y = lerp(y, -21f, slp); z = lerp(z, 62f + 10f * sin(t * P2), slp)
            y += -sr * t * 20f
            proj(x, y, z)
            val r = if (t < 0.62f) lerp(12f, 28f, smooth(t / 0.62f)) else lerp(28f, 5f, ((t - 0.62f) / 0.38f).let { it * it })
            tcx[i] = sx; tcy[i] = sy; tcr[i] = r
            tail.fur += oval(sx, sy, r)
            tailDepth += sd / tailN
        }
        tail.depth = tailDepth + 45f * slp      // во сне укрывается хвостом
        tail.crease = ((tail.depth - bd) / 14f).coerceIn(0f, 1f)
        tail.paint = { cc ->
            val m = (tailN * 0.8f).toInt(); val from = (tailN * 0.45f).toInt()
            val r = max(sqrt((tcx[m] - tcx[from]) * (tcx[m] - tcx[from]) + (tcy[m] - tcy[from]) * (tcy[m] - tcy[from])), 24f) + 4f
            val white = (from until tailN).map { ellipse(tcx[it], tcy[it], tcr[it] + 0.2f, tcr[it] + 0.2f, 32) }
            cc.fillShapes(white, tcx[m], tcy[m], r, 0.62f, mix(pal.cream, 0xFFFFFF, 0.4f), pal.cream and 0xFFFFFF)
        }

        // --- лапы
        val legL1 = 39f; val legL2 = 39f
        var bibDepth = bd
        for (leg in 0 until 4) {
            val front = leg < 2
            val side = if (leg % 2 == 0) 1f else -1f
            val root = if (front) chest else hip
            val jx = root.x + (if (front) 6f else -4f); val jy = root.y + (if (front) 4f else 0f); val jz = side * (if (front) 19f else 17f)
            // цель лапы на земле
            var px = if (front) pose(36f, 24f, 72f) else pose(-40f, 4f, -16f)
            var py = 0f
            // шаг: рысь — диагональные лапы вместе
            if (wv > 0.01f) {
                val off = if ((front && side > 0) || (!front && side < 0)) 0f else 0.5f
                val p = (walkPhase + off) % 1f
                if (p < 0.6f) px += stride * (0.5f - p / 0.6f)
                else { val s = (p - 0.6f) / 0.4f; px += stride * (-0.5f + smooth(s)); py -= (9f + stride * 0.16f) * sin(P2 * s) * wv }
            }
            // присед / прыжок: лапы поджаты
            py -= sr * (if (front) 18f else 10f); px += sr * (if (front) 14f else -12f)
            var pz = side * (if (front) 15f else pose(17f, 27f, 24f))
            if (front && stepT >= 0f && side == stepSide) py -= 13f * sin(P2 * stepT / 0.35f)
            // поднятая лапа (машет, умывается, бьёт клубок) — та, что ближе к зрителю
            val near = if (hc >= 0f) 1f else -1f
            val raised = if (front && side == near) pawUp else 0f
            if (raised > 0.01f) {
                val lift = if (sitV > 0.5f) 0f else 14f
                px = lerp(px, pawX, raised); py = lerp(py, pawY + lift, raised); pz = lerp(pz, side * pawZ, raised)
            }
            val ik = ik2(jx, jy, px, py, legL1, legL2, if (front) -1f else 1f)
            val kx = ik[0]; val ky = ik[1]
            proj(jx, jy, jz); val ax = sx; val ay = sy; val d0 = sd
            proj(kx, ky, (jz + pz) / 2f); val bx = sx; val by = sy
            proj(px, py, pz); val cx2 = sx; val cy2 = sy; val d2 = sd
            proj(px + 7f, py - 6f, pz); val fx2 = sx; val fy2 = sy
            val part = parts[1 + leg]
            val up = if (front) 14f else 16f
            part.fur += limb(ax, ay, up, bx, by, 12f)
            part.fur += limb(bx, by, 12f, cx2, cy2 - 7f, 10.5f)
            part.fur += oval(fx2, fy2, 13.5f, 11f)
            if (!front) {   // бедро задней лапы — круглое, особенно когда сидит
                proj(hip.x + 2f, hip.y + 4f, side * pose(16f, 24f, 22f))
                val r = pose(25f, 33f, 30f); part.soft += oval(sx, sy, r)
            }
            part.depth = (d0 + d2) / 2f + side * 2f + (if (raised > 0.15f) 90f else 0f)
            part.crease = max(((part.depth - bd) / 16f).coerceIn(0f, 1f), raised)
            if (front && raised <= 0.15f) bibDepth = max(bibDepth, part.depth)
            part.paint = { cc ->
                // носочек: тёмный внизу, вверх плавно переходит в мех
                val sock = listOf(capsule(bx, by, 12.2f, cx2, cy2 - 7f, 10.7f), ellipse(fx2, fy2, 13.7f, 11.2f, 24))
                cc.fillShapes(sock, fx2, fy2, 44f, 0.42f, pal.sock, pal.sock and 0xFFFFFF)
                val toe = hs.coerceIn(0f, 1f) * (1f - raised)
                if (toe > 0.3f) for (q in -1..1 step 2) cc.strokePolyline(floatArrayOf(fx2 + q * 4.2f, fy2 + 4f, fx2 + q * 4.6f, fy2 + 9f), 1.7f, withAlpha(0x2A1510, 0.55f * toe))
            }
        }

        // --- светлая грудка: пятно на груди, огибает её при повороте; спереди — пушится поверх плеч
        val bibPoly = FloatArray(44 * 2)
        run {
            var seen = false
            for (k in 0 until 44) {
                val t = 2f * P2 * k / 44f; val ct1 = cos(t); val st1 = sin(t)
                val jag = if (st1 > 0f) 1f + 0.16f * st1 * abs(sin(t * 5.5f)) else 1f
                val yaw = ct1 * 0.72f * jag; val pit = 0.12f + st1 * (if (st1 > 0) 0.86f else 0.7f) * jag
                val q = chR + 1f
                proj(chest.x + cos(pit) * cos(yaw) * q, chest.y + sin(pit) * q, cos(pit) * sin(yaw) * q)
                val dd = sd - chD; var ox = sx - chX; var oy = sy - chY
                if (dd < 0f) { val l = sqrt(ox * ox + oy * oy).coerceAtLeast(0.01f); ox *= chR / l; oy *= chR / l } else seen = true
                bibPoly[k * 2] = chX + ox; bibPoly[k * 2 + 1] = chY + oy
            }
            if (seen) {
                val cr0 = withAlpha(pal.cream, 1f)
                body.paint = { cc -> cc.fillPolygon(scale(bibPoly, chX, chY, 1f), cr0) }
                val a = smooth((hs - 0.2f) / 0.45f)
                val bib = parts[BIB]; bib.depth = bibDepth + 4f
                if (a > 0.02f) bib.paint = { cc ->
                    val m = center(bibPoly)
                    cc.fillPolygon(scale(bibPoly, m[0], m[1], 1.05f), withAlpha(pal.cream, a * 0.45f))
                    cc.fillPolygon(bibPoly, withAlpha(pal.cream, a))
                }
            } else parts[BIB].depth = bibDepth + 4f
        }

        // --- голова
        val yawH = (headYaw.value + headShakeYaw + lerp(0f, 34f, slp)) * P2 / 180f
        val pitchH = (headPitch.value + 20f * slp) * P2 / 180f
        val roll = tiltS.value * P2 / 180f
        val cy0 = cos(yawH); val sy0 = sin(yawH); val cp = cos(pitchH); val sp0 = sin(pitchH); val cR = cos(roll); val sR = sin(roll)
        // точка на голове в её системе: вперёд a, вниз b, вбок s
        fun headPt(a: Float, b0: Float, s0: Float) {
            val b = b0 * cR - s0 * sR; val s = b0 * sR + s0 * cR
            proj(headC.x + cy0 * cp * a - cy0 * sp0 * b - sy0 * s, headC.y + sp0 * a + cp * b, headC.z + sy0 * cp * a - sy0 * sp0 * b + cy0 * s)
        }
        headPt(0f, 0f, 0f)
        val hx = sx; val hy = sy; val hd = sd
        lightX = hx - 26f; lightY = hy - 44f; lightR = 235f
        val faceZ = cp * (cy0 * hs + sy0 * hc)          // насколько мордочка повёрнута к зрителю
        val rad = P2 / 180f
        /** Точка на поверхности головы (углы в градусах: вбок и вниз); за краем прижимается к краю. Возвращает «видимость» −1..1. */
        fun onHead(yaw: Float, pit: Float): Float {
            val a = cos(pit * rad); headPt(headR * a * cos(yaw * rad), headR * sin(pit * rad), headR * a * sin(yaw * rad))
            val n = (sd - hd) / headR
            if (n < 0f) { val ox = sx - hx; val oy = sy - hy; val l = sqrt(ox * ox + oy * oy).coerceAtLeast(0.01f); sx = hx + ox * headR / l; sy = hy + oy * headR / l }
            return n
        }
        /** Овальное пятно на голове: при повороте само меняет форму. [top] — выше этого угла срезано (веко). */
        var lidDroop = 0f
        fun patch(yaw: Float, pit: Float, rx: Float, ry: Float, top: Float = -90f, n: Int = 26): FloatArray? {
            val out = FloatArray(n * 2); var seen = false
            for (k in 0 until n) { val t = 2f * P2 * k / n
                if (onHead(yaw + rx * cos(t), max(top + (if (top > -89f) 5f * cos(t) * cos(t) + lidDroop * cos(t) else 0f), pit + ry * sin(t))) > 0f) seen = true
                out[k * 2] = sx; out[k * 2 + 1] = sy }
            return if (seen) out else null
        }

        val head = parts[HEAD]
        head.depth = hd + 6f
        head.crease = 1f
        // уши всегда растут из-за головы — порядок не меняется, шва нет
        class Ear(val poly: FloatArray, val inner: FloatArray, val tx: Float, val ty: Float, val bx: Float, val by: Float, val len: Float)
        val ears = ArrayList<Ear>()
        for (sd0 in floatArrayOf(1f, -1f)) {
            val back = (if (sd0 > 0) earL else earR).value * rad      // назад
            val tipLen = 60f
            headPt(-4f, -headR * 0.60f, sd0 * headR * 0.45f); val ebx = sx; val eby = sy
            headPt(-8f - tipLen * sin(back) * 0.9f, -headR * 0.70f - tipLen * cos(back), sd0 * (headR * 0.74f + 10f * sin(back))); val tx = sx; val ty = sy
            val dirx = tx - ebx; val diry = ty - eby; val dl = max(1f, sqrt(dirx * dirx + diry * diry))
            val hw = 17f + 7f * abs(faceZ)
            val nxp = -diry / dl * hw; val nyp = dirx / dl * hw
            val tri = floatArrayOf(ebx - nxp, eby - nyp, tx, ty, ebx + nxp, eby + nyp)
            // внутренняя сторона: раскрывается, когда ухо смотрит на зрителя
            val open = smooth((faceZ * cos(back) + 0.05f) / 0.5f)
            val shift = 0.32f * (1f - open) * (if (sd0 * hs > 0f) 1f else -1f)
            val inn = FloatArray(6)
            val mx = ebx + nxp * shift; val my = eby + nyp * shift
            inn[0] = mx - nxp * 0.58f * open; inn[1] = my - nyp * 0.58f * open; inn[2] = lerp(mx, tx, 0.72f); inn[3] = lerp(my, ty, 0.72f)
            inn[4] = mx + nxp * 0.58f * open; inn[5] = my + nyp * 0.58f * open
            val e = Ear(round(bulge(tri, 0.17f)), round(bulge(inn, 0.17f)), tx, ty, ebx, eby, dl)
            ears += e
            head.fur += Shape(2, e.poly)
        }
        // щёки шире лба, по бокам пушок
        for (q in floatArrayOf(1f, -1f)) {
            headPt(8f, 15f, q * 25f); head.fur += oval(sx, sy, 41f, 40f)
            val t = FloatArray(10)
            headPt(-2f, 2f, q * headR * 0.98f); t[0] = sx; t[1] = sy
            headPt(-4f, 27f, q * headR * 1.38f); t[2] = sx; t[3] = sy
            headPt(-2f, 31f, q * headR * 1.04f); t[4] = sx; t[5] = sy
            headPt(-2f, 47f, q * headR * 1.16f); t[6] = sx; t[7] = sy
            headPt(4f, 46f, q * headR * 0.55f); t[8] = sx; t[9] = sy
            head.fur += Shape(2, round(t, 1))
        }
        val tu = FloatArray(14)
        headPt(8f, -headR * 0.78f, 17f); tu[0] = sx; tu[1] = sy
        headPt(12f, -headR * 1.17f, 14f); tu[2] = sx; tu[3] = sy
        headPt(12f, -headR * 1.02f, 6f); tu[4] = sx; tu[5] = sy
        headPt(16f, -headR * 1.30f, 0f); tu[6] = sx; tu[7] = sy
        headPt(12f, -headR * 1.03f, -6f); tu[8] = sx; tu[9] = sy
        headPt(12f, -headR * 1.15f, -13f); tu[10] = sx; tu[11] = sy
        headPt(8f, -headR * 0.78f, -17f); tu[12] = sx; tu[13] = sy
        head.fur += Shape(2, round(tu))
        val skull = oval(hx, hy, headR)
        head.fur += skull
        headPt(headR * 0.62f, 18f, 0f); val s0x = sx; val s0y = sy
        headPt(headR * 1.08f, 17f, 0f)
        val snout = limb(s0x, s0y, 21f, sx, sy, 12.5f)
        head.extra += snout
        headPt(headR * 1.22f, 9f, 0f); val nx = sx; val ny = sy
        val snoutVis = smooth((faceZ + 0.22f) / 0.24f)          // при развороте носик плавно уходит за голову
        val skullPolys = head.fur.subList(2, head.fur.size).map { poly(it, 0f) }

        head.paint = { cc ->
            // --- уши: розовое внутри, тёмный кончик растворяется в мехе
            for (e in ears) {
                glow(cc, e.poly, e.tx, e.ty, e.len * 0.62f, 0.3f, pal.sock)
                cc.fillShapes(listOf(e.inner), e.bx, e.by, e.len, 0.25f, mix(pal.earIn, pal.cream, 0.45f), pal.earIn)
            }
            // носик сзади: виден только краешек из-за головы
            fun muzzle(a: Float) {
                cc.fillPolygon(poly(snout, 0f), withAlpha(pal.cream, a))
                val nw = 8.2f * (0.72f + 0.28f * max(0f, faceZ))
                cc.fillPolygon(ellipse(nx, ny, nw, 6f, 20), withAlpha(0x3A1D16, a))
                cc.fillPolygon(ellipse(nx - 2.2f, ny - 2.2f, 2.8f, 1.6f, 12), withAlpha(0xFFFFFF, a * 0.75f))
            }
            if (snoutVis < 1f) muzzle(1f)
            fur(cc, skullPolys)
            // мягкий блик на лбу
            glow(cc, poly(skull, 0f), hx - 20f, hy - 34f, 46f, 0f, 0x38FFFFFF)

            // --- светлая маска: щёчки и мордочка, край мягкий
            for (l in 0 until 3) {
                val g = (2 - l) * 2.2f; val a = if (l == 2) 1f else 0.38f
                val m = ArrayList<FloatArray>()
                for (q in floatArrayOf(1f, -1f)) { patch(q * 33f, 27f, 27f + g, 19f + g)?.let { m += it }; patch(q * 47f, 16f, 13f + g, 15f + g)?.let { m += it } }
                patch(0f, 27f, 24f + g, 20f + g)?.let { m += it }
                if (m.isNotEmpty()) cc.fillShapes(m, hx, hy, 0f, 0f, withAlpha(pal.cream, a), withAlpha(pal.cream, a))
            }
            if (snoutVis > 0.01f) muzzle(snoutVis)
            // румянец
            for (q in floatArrayOf(1f, -1f)) { val n = onHead(q * 46f, 20f); val x = sx; val y = sy
                if (n > 0.05f) patch(q * 46f, 20f, 13f, 9f)?.let { glow(cc, it, x, y, 14f, 0.1f, withAlpha(0xFF6F7D, 0.5f * smooth(n * 2.5f))) } }

            // --- ротик: закрытый «ω» или открытая пасть с язычком
            if (faceZ > 0.02f) {
                val a = smooth(faceZ / 0.2f); val mo = mouthOpen
                headPt(headR * 1.12f, 24f, 0f); val mmx = sx; val mmy = sy
                val mw = 8.5f * (0.45f + 0.55f * faceZ.coerceIn(0f, 1f)); val ink = withAlpha(pal.line, a)
                if (mo > 0.08f) {
                    val mh = 3f + 13f * mo; val n = 14
                    val mp = FloatArray((n + 1) * 2)
                    for (k in 0..n) { val t = P2 * k / n; mp[k * 2] = mmx + cos(t) * mw * (0.9f + 0.25f * mo); mp[k * 2 + 1] = mmy + sin(t) * mh }
                    cc.fillPolygon(mp, withAlpha(0x8A2B38, a))
                    if (tongue > 0.05f) cc.fillPolygon(ellipse(mmx, mmy + mh * 0.72f + 3f * tongue, mw * 0.6f, mh * 0.36f + 2f * tongue, 16), withAlpha(0xFF8C9A, a))
                    cc.strokePolyline(mp.copyOf(mp.size + 2).also { it[it.size - 2] = mp[0]; it[it.size - 1] = mp[1] }, 1.9f, ink)
                } else {
                    val pts = FloatArray(26)
                    for (k in 0 until 13) { val u = -1f + k / 6f; pts[k * 2] = mmx + u * mw; pts[k * 2 + 1] = mmy + 3.8f * abs(sin(u * P2)) }
                    cc.strokePolyline(pts, 1.9f, ink)
                }
            }

            // --- глаза: большие, влажные; при повороте головы сужаются вместе с ней
            for (q in floatArrayOf(1f, -1f)) {
                val ew0 = 13.6f; val eh0 = 18f; val ey0 = -5f; val eyw = q * 26f
                val n = onHead(eyw, ey0); val vis = smooth((n - 0.2f) / 0.3f)
                if (vis <= 0.02f) continue
                val wide = if (startleT in 0f..0.6f || expression == "surprised") 1.14f else 1f
                val open = eyeOpen.value.coerceIn(0f, 1f) * (1f - 2f * swirlK).coerceAtLeast(0f)
                val sw = 2f * swirlK - 1f
                val scr = if (q * -hs >= 0f) 1f else -1f        // с какой стороны экрана глаз
                val ew = ew0 * (0.35f + 0.65f * vis); val eh = eh0 * wide
                fun line(y0: Float, bend: Float, w: Float, k: Float = 1f, slope: Float = 0f): FloatArray {
                    val m = 11; val o = FloatArray(m * 2)
                    for (i in 0 until m) { val u = -1f + 2f * i / (m - 1); onHead(eyw + u * w, y0 + bend * (1f - u * u) * k + slope * u); o[i * 2] = sx; o[i * 2 + 1] = sy }
                    return o
                }
                val ink = withAlpha(0x3A1D16, vis)
                // бровки: светлые пятнышки, у сердитого и грустного — чёрточки
                val brow = when (expression) { "annoyed" -> 1f; "sad" -> -1f; else -> 0f }
                val browUp = if (expression == "surprised" || expression == "curious") 6f else 0f
                patch(q * 21f, -33f - browUp, 6.5f, 3.6f)?.let { cc.fillPolygon(it, withAlpha(pal.cream, 0.75f * vis)) }
                if (brow != 0f) cc.strokePolyline(line(-28f, -2f, 9f, 1f, -q * brow * 4f), 2.8f, ink)
                if (sw > 0.05f) {
                    patch(eyw, ey0, ew + 1f, eh * sw + 1f)?.let { cc.fillPolygon(it, withAlpha(0xFFF6EC, vis)) }
                    val m = 34; val sp = FloatArray(m * 2)
                    for (k in 0 until m) { val u = k / (m - 1f); val a = time * 9f * q + u * 2.5f * 2f * P2; onHead(eyw + cos(a) * u * ew, ey0 + sin(a) * u * eh * 0.9f * sw); sp[k * 2] = sx; sp[k * 2 + 1] = sy }
                    cc.strokePolyline(sp, 2.1f, ink)
                } else if (open > 0.13f) {
                    // веко опускается сверху, а не сплющивает глаз
                    val top = ey0 - eh + 2f * eh * 0.86f * (1f - open) - 4f * smooth((1f - open) * 4f); lidDroop = 3f * q
                    val gx = pupilX.value * 3f * (if (hs >= 0f) -1f else 1f); val gy = pupilY.value * 2.4f
                    patch(eyw, ey0, ew + 1.4f, eh + 1.2f, top - 1.4f)?.let { cc.fillPolygon(it, ink) }
                    onHead(eyw + gx, ey0 + gy + eh * 0.62f); val ix = sx; val iy = sy
                    patch(eyw + gx * 0.5f, ey0 + gy * 0.5f, ew * 0.86f, eh * 0.86f, top)?.let { cc.fillShapes(listOf(it), ix, iy, eh * 1.25f, 0.05f, withAlpha(mix(pal.iris, 0xFFFFFF, 0.22f), vis), withAlpha(0x2A130C, vis)) }
                    patch(eyw + gx, ey0 + gy - 1f, ew * 0.46f, eh * 0.5f, top)?.let { cc.fillPolygon(it, withAlpha(0x170A06, vis)) }
                    // блики — главное в «живом» взгляде; всегда с одной стороны, как от одного окна
                    val hl = smooth((open - 0.35f) / 0.4f) * vis
                    if (hl > 0.03f) {
                        val drop1 = max(0f, top - (ey0 - eh)) * 0.8f
                        val left = if (hs >= 0f) 1f else -1f; val glide = -left * pupilX.value * 1.2f
                        patch(eyw + left * 4.6f + glide, ey0 - 7f + drop1, 5.2f * hl * (ew / ew0), 6.2f * hl, n = 18)?.let { cc.fillPolygon(it, withAlpha(0xFFFFFF, hl)) }
                        patch(eyw - left * 4.4f + glide, ey0 + 7.5f, 2.5f * hl * (ew / ew0), 2.8f * hl, n = 14)?.let { cc.fillPolygon(it, withAlpha(0xFFFFFF, 0.85f * hl)) }
                    }
                    // верхнее веко — чёткая линия с маленькой ресничкой наружу
                    if (open < 0.93f) cc.strokePolyline(line(top + 5f, -5f, ew * 1.02f, 1f, lidDroop), 2.8f, ink)
                    else { val m = 9; val o = FloatArray(m * 2)
                        for (i in 0 until m) { val a = P2 * (1.12f + 0.76f * i / (m - 1)); onHead(eyw + (ew + 0.8f) * cos(a), ey0 + (eh + 0.8f) * sin(a)); o[i * 2] = sx; o[i * 2 + 1] = sy }
                        cc.strokePolyline(o, 3f, ink) }
                } else {
                    // закрытые глаза: «‿» (спит, мурчит) или «^» (радуется)
                    val joy = expression == "happy" || expression == "excited" || purr > 0.3f
                    cc.strokePolyline(line(if (joy) 1f else -1f, if (joy) -8f else 6f, ew), 2.7f, ink)
                }
            }
        }

        // --- порядок: дальнее раньше, с запасом — соседние части не перескакивают туда-сюда
        for (pass in 0 until 8) for (i in 0 until 7) {
            val a = order[i]; val b = order[i + 1]
            if (parts[a].depth > parts[b].depth + (if (a == BIB || b == BIB) 0f else 7f)) { order[i] = b; order[i + 1] = a }
        }
        // один контур вокруг всего лисёнка
        for (i in order) { val q = parts[i]; if (q.fur.isNotEmpty()) c.fillShapes((q.fur + q.soft + q.extra).map { poly(it, LW) }, 0f, 0f, 0f, 0f, pal.line, pal.line) }
        val bodyPoly = poly(body.fur[0], 0f)
        var bodyDone = false
        for (i in order) {
            val q = parts[i]
            if (i == HEAD && bodyDone) {   // мягкая тень от головы на груди
                c.pushClip(bodyPoly)
                for (l in 0 until 3) c.fillPolygon(ellipse(hx, hy + 15f + l * 3f, 60f - l * 3f, 48f, 28), withAlpha(pal.line, 0.10f))
                c.popClip()
            }
            if (q.fur.isNotEmpty()) {
                if (q.crease > 0.02f) for (l in 0 until 3) {   // складка: не шире контура, поэтому за силуэт не выходит
                    val w = LW * (1f - l * 0.3f); val col = withAlpha(pal.line, 0.15f * q.crease)
                    c.fillShapes(q.fur.map { poly(it, w) }, 0f, 0f, 0f, 0f, col, col)
                    if (sitV > 0.05f && q.soft.isNotEmpty()) { val cs = withAlpha(pal.line, 0.09f * q.crease * sitV); c.fillShapes(q.soft.map { poly(it, w) }, 0f, 0f, 0f, 0f, cs, cs) }
                }
                fur(c, (q.fur + q.soft).map { poly(it, 0f) })
            }
            q.paint?.invoke(c)
            if (i == BODY) bodyDone = true
        }

        for (h1 in hearts) {
            val u = h1[3] / h1[4]
            val al = (if (u < 0.2f) u / 0.2f else 1f - smooth((u - 0.4f) / 0.6f)) * 255
            c.fillPolygon(heart(hx + h1[0], hy + h1[1], 8f + 5f * smooth(u * 3f)), (al.toInt().coerceIn(0, 255) shl 24) or 0xFF6F91)
        }
        if (stars > 0.03f) for (i in 0 until 3) {
            val a1 = time * 3.6f + i * 2f * PI.toFloat() / 3f
            val r1 = 10f * (0.75f + 0.25f * sin(a1)); val p1 = FloatArray(20)
            for (k in 0 until 10) { val t = -PI.toFloat() / 2f + k * PI.toFloat() / 5f + time * 2f; val rr = if (k % 2 == 0) r1 else r1 * 0.45f
                p1[k * 2] = hx + cos(a1) * 74f + cos(t) * rr; p1[k * 2 + 1] = hy - 62f + sin(a1) * 17f + sin(t) * rr }
            val a8 = (stars * 255).toInt().coerceIn(0, 255) shl 24
            c.fillPolygon(grow(p1, 1.8f), a8 or 0xB8781A); c.fillPolygon(p1, a8 or 0xFFD54A)
        }
        if (slp > 0.6f) {
            for (i in 0 until 3) {
                val ph = ((time * 0.4f + i / 3f) % 1f)
                val zx = hx + 62f + 26f * ph; val zy = hy - 50f - 70f * ph; val s = 6f + 6f * ph
                c.strokePolyline(floatArrayOf(zx - s, zy - s, zx + s, zy - s, zx - s, zy + s, zx + s, zy + s), 2.4f,
                    ((sin(PI.toFloat() * ph) * 255).toInt().coerceIn(0, 255) shl 24) or 0x6D5148)
            }
        }
    }

    /** Контур фигуры, расширенный на [w]. */
    private fun poly(s: Shape, w: Float): FloatArray = when (s.kind) {
        0 -> ellipse(s.a[0], s.a[1], s.a[2] + w, s.a[3] + w, 32)
        1 -> capsule(s.a[0], s.a[1], s.a[2] + w, s.a[3], s.a[4], s.a[5] + w)
        else -> if (w == 0f) s.a else grow(s.a, w)
    }
    private fun center(p: FloatArray): FloatArray {
        var x = 0f; var y = 0f; val n = p.size / 2
        for (i in 0 until n) { x += p[i * 2]; y += p[i * 2 + 1] }
        return floatArrayOf(x / n, y / n)
    }
    private fun scale(p: FloatArray, cx: Float, cy: Float, k: Float) = FloatArray(p.size) { if (it % 2 == 0) cx + (p[it] - cx) * k else cy + (p[it] - cy) * k }
    /** Скруглить углы (срезание углов). */
    private fun round(p0: FloatArray, times: Int = 2): FloatArray {
        var p = p0
        repeat(times) {
            val n = p.size / 2; val o = FloatArray(n * 4)
            for (i in 0 until n) { val j = (i + 1) % n
                o[i * 4] = p[i * 2] * 0.75f + p[j * 2] * 0.25f; o[i * 4 + 1] = p[i * 2 + 1] * 0.75f + p[j * 2 + 1] * 0.25f
                o[i * 4 + 2] = p[i * 2] * 0.25f + p[j * 2] * 0.75f; o[i * 4 + 3] = p[i * 2 + 1] * 0.25f + p[j * 2 + 1] * 0.75f }
            p = o
        }
        return p
    }

    // ------------------------------------------------------------------ геометрия
    /** Двухзвенная нога от сустава (jx,jy) к лапе (px,py): возвращает колено. [bend] — в какую сторону гнётся. */
    private val ikOut = FloatArray(2)
    private fun ik2(jx: Float, jy: Float, px: Float, py: Float, l1: Float, l2: Float, bend: Float): FloatArray {
        val dx = px - jx; val dy = py - jy
        val d = sqrt(dx * dx + dy * dy).coerceIn(1f, l1 + l2 - 0.01f)
        val a = acos(((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-1f, 1f))
        val base = atan2(dy, dx)
        val ang = base + bend * a
        ikOut[0] = jx + cos(ang) * l1; ikOut[1] = jy + sin(ang) * l1
        return ikOut
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, n: Int): FloatArray {
        val out = FloatArray(n * 2)
        for (i in 0 until n) { val t = 2f * PI.toFloat() * i / n; out[i * 2] = cx + rx * cos(t); out[i * 2 + 1] = cy + ry * sin(t) }
        return out
    }

    private fun capsule(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float): FloatArray {
        val a = atan2(by - ay, bx - ax)
        val n = 12
        val out = FloatArray((n + 1) * 4)
        var k = 0
        for (i in 0..n) { val t = a + PI.toFloat() / 2f + PI.toFloat() * i / n; out[k++] = ax + cos(t) * ar; out[k++] = ay + sin(t) * ar }
        for (i in 0..n) { val t = a - PI.toFloat() / 2f + PI.toFloat() * i / n; out[k++] = bx + cos(t) * br; out[k++] = by + sin(t) * br }
        return out
    }

    /** Треугольник с выпуклыми сторонами (мягкое ухо). */
    private fun bulge(p: FloatArray, k: Float): FloatArray {
        val n = p.size / 2
        val seg = 6
        val out = FloatArray(n * seg * 2)
        val cx = (0 until n).map { p[it * 2] }.average().toFloat(); val cy = (0 until n).map { p[it * 2 + 1] }.average().toFloat()
        var o = 0
        for (i in 0 until n) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[(i + 1) % n * 2]; val by = p[(i + 1) % n * 2 + 1]
            for (j in 0 until seg) {
                val t = j / seg.toFloat()
                var x = ax + (bx - ax) * t; var y = ay + (by - ay) * t
                val b = 4f * t * (1f - t) * k
                x += (x - cx) * b; y += (y - cy) * b
                out[o++] = x; out[o++] = y
            }
        }
        return out
    }

    /** Многоугольник, расширенный наружу на [w] по нормалям. */
    private fun grow(p: FloatArray, w: Float): FloatArray {
        val n = p.size / 2
        var area = 0f
        for (i in 0 until n) { val j = (i + 1) % n; area += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1] }
        val sg = if (area >= 0f) 1f else -1f
        val out = FloatArray(p.size)
        for (i in 0 until n) {
            val a = (i + n - 1) % n; val b = (i + 1) % n
            var ax = p[i * 2] - p[a * 2]; var ay = p[i * 2 + 1] - p[a * 2 + 1]; var bx = p[b * 2] - p[i * 2]; var by = p[b * 2 + 1] - p[i * 2 + 1]
            val la = sqrt(ax * ax + ay * ay).coerceAtLeast(1e-4f); val lb = sqrt(bx * bx + by * by).coerceAtLeast(1e-4f)
            ax /= la; ay /= la; bx /= lb; by /= lb
            var nx = (ay + by) * sg; var ny = -(ax + bx) * sg
            val l = sqrt(nx * nx + ny * ny).coerceAtLeast(1e-4f); nx /= l; ny /= l
            val m = w / max(0.6f, nx * ay * sg - ny * ax * sg)
            out[i * 2] = p[i * 2] + nx * m; out[i * 2 + 1] = p[i * 2 + 1] + ny * m
        }
        return out
    }

    companion object {
        /** Во сколько раз увеличить вокруг точки (200, 392), чтобы лисёнок заполнил кадр 400×400. */
        const val SCALE = 1.2f
    }

    private fun heart(x: Float, y: Float, s: Float): FloatArray {
        val n = 24; val p = FloatArray(n * 2)
        for (k in 0 until n) { val t = k * 2f * PI.toFloat() / n; val st = sin(t)
            p[k * 2] = x + s * 0.062f * 16f * st * st * st
            p[k * 2 + 1] = y - s * 0.062f * (13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t)) }
        return p
    }
}
