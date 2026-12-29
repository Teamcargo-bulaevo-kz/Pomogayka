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
            val FIRE = Palette(0xFFF28C3A.toInt(), 0xFFFFB066.toInt(), 0xFFD9692A.toInt(), 0xFFFFF4E6.toInt(), 0xFF4A2C20.toInt(),
                0xFFFFB9A8.toInt(), 0xFF8A4A20.toInt(), 0xFF5A2E18.toInt())
        }
    }

    /** Окрас из [Coat]. */
    fun setCoat(id: String?) {
        val st = Coat.byId(id); coatId = st.id
        if (st.id == "fire") { palette = Palette.FIRE; return }
        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        val fur = mix(st.furDark, st.furLight, 0.62f)
        palette = Palette(fur, mix(st.furDark, st.furLight, 0.85f), mix(st.furDark, st.furLight, 0.42f),
            if (st.creamTint >= 0) mix(st.creamTint, 0xFFFFFF, 0.3f) else Palette.FIRE.cream,
            if (st.sockDark >= 0) mix(st.sockDark, st.sockLight, 0.4f) else Palette.FIRE.sock,
            Palette.FIRE.earIn, if (st.iris >= 0) st.iris or (0xFF shl 24) else Palette.FIRE.iris,
            mix(st.furDark, 0x000000, 0.45f))
    }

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
    private var stride = 0f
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
        swirlEyes = swirl
        stars += (st - stars) * min(1f, dt * 7f)
        figTilt += (tilt - figTilt) * min(1f, dt * 25f)
        headShakeYaw = yawAdd
        val kp = min(1f, dt * 22f)
        pawUp += (up - pawUp) * kp
        if (up > 0f) { if (pawUp < 0.1f) { pawX = px; pawY = py; pawZ = pz } else { pawX += (px - pawX) * kp; pawY += (py - pawY) * kp; pawZ += (pz - pawZ) * kp } }

        // --- шаг: частота и длина из скорости, чтобы опорная лапа стояла на месте
        val v = abs(speed)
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
    private var swirlEyes = false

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
    private class Shape(val kind: Int, val a: FloatArray, val fill: Int, val light: Int, val outline: Boolean)
    private class Group(val depth: Float) { val shapes = ArrayList<Shape>(); val decor = ArrayList<(RigCanvas) -> Unit>() }
    private val groups = ArrayList<Group>()

    private fun circleShape(x: Float, y: Float, r: Float, fill: Int, light: Int = fill, outline: Boolean = true) = Shape(0, floatArrayOf(x, y, r), fill, light, outline)
    private fun capsuleShape(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float, fill: Int, outline: Boolean = true) =
        Shape(1, floatArrayOf(ax, ay, ar, bx, by, br), fill, fill, outline)
    private fun polyShape(pts: FloatArray, fill: Int, outline: Boolean = true) = Shape(2, pts, fill, fill, outline)

    private var lightX = 0f; private var lightY = 0f; private var lightR = 1f
    private val LW = 3.4f   // толщина контура

    fun draw(c: RigCanvas, alpha: Float = 1f) {
        val h = turn * PI.toFloat() / 180f
        hc = cos(h); hs = sin(h)
        groups.clear()
        val pal = palette
        val sitV = sitS.value.coerceIn(0f, 1f)
        val lieV = lieS.value.coerceIn(0f, 1f)
        val slp = sleepS.value.coerceIn(0f, 1f)
        val wv = walkS.value.coerceIn(0f, 1f) * (1f - sitV) * (1f - lieV)
        val cr = crouchS.value; val sr = stretchS.value
        val bob = -abs(sin(walkPhase * 4f * PI.toFloat())) * 3.5f * wv
        val drop = cr * 14f - sr * 6f
        val br = breath * (1.2f + purr * 0.6f)
        val buzz = sin(time * 2f * PI.toFloat() * 23f) * 0.5f * purr

        // --- скелет
        val hip = P(pose(-36f, -20f, -40f), pose(-70f, -38f, -30f) + bob + drop * 0.8f, 0f)
        val chest = P(pose(30f, 8f, 30f), pose(-74f, -80f, -36f) + bob + drop - br * 0.4f + buzz, 0f)
        val headC = P(pose(62f, 20f, 56f), pose(-134f, -152f, -86f) + bob * 1.3f + drop * 1.2f - br * 0.8f + buzz, 0f)
        // во сне голова ложится на лапы и поворачивается к хвосту
        headC.x = lerp(headC.x, 46f, slp); headC.y = lerp(headC.y, -56f, slp); headC.z = lerp(headC.z, 16f, slp)
        val headR = 60f
        // вытягивание в прыжке: тело длиннее
        chest.x += sr * 10f; headC.x += sr * 14f; hip.x -= sr * 6f

        // --- тень
        proj(0f, 0f, 0f)
        val shW = 92f + 30f * lieV + abs(hc) * 30f
        val shK = (1f - lift / 260f).coerceIn(0.4f, 1f)
        c.fillPolygon(ellipse(sx - 4f, sy + lift, shW * shK, 14f * shK, 24), ((alpha * 46).toInt() shl 24) or 0x2A1A10)

        // --- хвост: цепочка шариков; стоя — назад и вверх, сидя — обёрнут вокруг лап
        val tailN = 7
        val tailR = floatArrayOf(11f, 17f, 23f, 27f, 27f, 22f, 13f)
        val tg = Group(0f)
        var tailDepth = 0f
        for (i in 0 until tailN) {
            val t = i / (tailN - 1f)
            val swing = (sin(tailPhase - i * 0.55f) * (8f + 26f * wag) + (turnV * 0.09f).coerceIn(-40f, 40f) * t) * t * (1f - slp * 0.8f)   // при развороте хвост заносит
            // стоя
            val ax = -74f - t * 74f; val ay = -74f - t * 50f + t * t * 10f; val az = swing
            // сидя: идёт назад и вбок, потом вперёд по земле вокруг лап
            val ang = t * 2.2f
            val bx = -40f - 40f * sin(ang) + 30f * t; val by = -24f + 16f * t; val bz = 20f + 46f * (1f - cos(ang)) * 0.8f + swing * 0.3f
            // лёжа: по земле назад-вбок
            val lx = -70f - t * 66f; val ly = -26f + t * 10f; val lz = 10f + 44f * t + swing * 0.5f
            var x = pose(ax, bx, lx); var y = pose(ay, by, ly); var z = pose(az, bz, lz)
            // во сне — обёрнут вокруг мордочки
            x = lerp(x, -50f + 110f * t, slp); y = lerp(y, -20f, slp); z = lerp(z, 62f + 10f * sin(t * PI.toFloat()), slp)
            y += -sr * t * 20f
            proj(x, y, z)
            val col = if (i >= tailN - 2) pal.cream else pal.fur
            tg.shapes += circleShape(sx, sy, tailR[i], col, if (i >= tailN - 2) 0xFFFFFFFF.toInt() else pal.furLight)
            tailDepth += sd
        }
        groups += Group(tailDepth / tailN).also { it.shapes += tg.shapes }

        // --- лапы
        val legL1 = 39f; val legL2 = 39f
        for (leg in 0 until 4) {
            val front = leg < 2
            val side = if (leg % 2 == 0) 1f else -1f
            val root = if (front) chest else hip
            val jx = root.x + (if (front) 6f else -4f); val jy = root.y + (if (front) 4f else 0f); val jz = side * 17f
            // цель лапы на земле
            var px: Float; var py: Float
            val baseX = if (front) pose(36f, 24f, 72f) else pose(-40f, 4f, -16f)
            px = baseX; py = 0f
            // шаг: рысь — диагональные лапы вместе
            if (wv > 0.01f) {
                val off = if ((front && side > 0) || (!front && side < 0)) 0f else 0.5f
                val p = (walkPhase + off) % 1f
                if (p < 0.6f) px += stride * (0.5f - p / 0.6f)
                else { val s = (p - 0.6f) / 0.4f; px += stride * (-0.5f + smooth(s)); py -= (9f + stride * 0.16f) * sin(PI.toFloat() * s) * wv }
            }
            // присед / прыжок: лапы поджаты
            py -= sr * (if (front) 18f else 10f); px += sr * (if (front) 14f else -12f)
            var pz = side * (if (front) 15f else pose(17f, 22f, 22f))
            if (front && stepT >= 0f && side == stepSide) py -= 13f * sin(PI.toFloat() * stepT / 0.35f)
            // поднятая лапа (машет, умывается, бьёт клубок) — та, что ближе к зрителю
            val near = if (hc >= 0f) 1f else -1f
            val raised = if (front && side == near) pawUp else 0f
            if (raised > 0.01f) {
                val lift = if (sitV > 0.5f) 0f else 14f
                px = lerp(px, pawX, raised); py = lerp(py, pawY + lift, raised); pz = lerp(pz, side * pawZ, raised)
            }
            val ik = ik2(jx, jy, px, py, legL1, legL2, if (front) -1f else 1f)
            val kx = ik[0]; val ky = ik[1]
            val g = Group(0f)
            proj(jx, jy, jz); val ax = sx; val ay = sy; val d0 = sd
            proj(kx, ky, (jz + pz) / 2f); val bx = sx; val by = sy
            proj(px, py, pz); val cx2 = sx; val cy2 = sy; val d2 = sd
            val thick = if (front) 13f else 15f
            g.shapes += capsuleShape(ax, ay, thick, bx, by, thick * 0.9f, pal.fur)
            g.shapes += capsuleShape(bx, by, thick * 0.9f, cx2, cy2 - 4f, thick * 0.8f, pal.sock)
            // лапка — овал, вытянутый вперёд
            proj(px + 6f, py - 5f, pz)
            g.shapes += circleShape(sx, sy, 12f, pal.sock)
            if (!front) {
                // бедро задней лапы — круглое, особенно когда сидит
                proj(hip.x + 2f, hip.y + 4f, side * pose(16f, 24f, 22f))
                g.shapes.add(1, circleShape(sx, sy, pose(26f, 33f, 30f), pal.fur, pal.furLight, outline = sitV > 0.4f || lieV > 0.4f))
            }
            groups += Group((d0 + d2) / 2f + side * 2f + raised * 90f).also { it.shapes += g.shapes }
        }

        // --- тело: бедро + живот + грудь, единый силуэт
        val body = Group(0f)
        proj(hip); val gx0 = sx - 42f; val gy0 = sy - 42f; val gx1 = sx + 42f; val gy1 = sy + 42f
        proj(chest); val bx0 = min(gx0, sx - 40f); val by0 = min(gy0, sy - 40f); val bx1 = max(gx1, sx + 40f); val by1 = max(gy1, sy + 40f)
        lightX = bx0 + (bx1 - bx0) * 0.36f; lightY = by0 + (by1 - by0) * 0.22f; lightR = max(bx1 - bx0, by1 - by0) * 0.8f
        proj(hip); body.shapes += circleShape(sx, sy, 42f + br * 0.5f, pal.fur, pal.furLight); var bd = sd
        proj((hip.x + chest.x) / 2f, (hip.y + chest.y) / 2f + 2f, 0f); body.shapes += circleShape(sx, sy, 41f + br * 0.8f, pal.fur, pal.furLight)
        proj(chest); body.shapes += circleShape(sx, sy, 40f + br * 0.6f, pal.fur, pal.furLight); bd = (bd + sd) / 2f
        // светлая грудка — пятно без контура спереди груди
        proj(chest.x + 26f, chest.y + 10f, 0f)
        val bibX = sx; val bibY = sy; val bibD = sd
        // спереди она закрывает плечи, сбоку её частично закрывает ближняя лапа, со спины не видна
        proj(headC)
        if (hs > -0.35f) groups += Group(min(bibD + 6f, sd - 1f)).also { g ->
            g.decor += { cc -> cc.fillPolygon(tuft(bibX, bibY - 4f, 17f + 9f * max(0f, hs), 30f), pal.cream) }
        }
        groups += Group(bd).also { it.shapes += body.shapes; it.decor += body.decor }

        // --- голова
        val yawH = (headYaw.value + headShakeYaw + lerp(0f, 34f, slp)) * PI.toFloat() / 180f
        val pitchH = (headPitch.value + 20f * slp) * PI.toFloat() / 180f
        val roll = tiltS.value * PI.toFloat() / 180f
        // направление «вперёд» головы в локальных координатах
        val fx = cos(yawH) * cos(pitchH); val fy = sin(pitchH); val fz = sin(yawH) * cos(pitchH)
        // «вбок» головы
        val sxv = -sin(yawH); val szv = cos(yawH)
        // точка на голове в её системе: (вперёд a, вниз b, вбок s) с наклоном roll
        fun headPt(a: Float, b0: Float, s0: Float) {
            val b = b0 * cos(roll) - s0 * sin(roll); val s = b0 * sin(roll) + s0 * cos(roll)
            proj(headC.x + fx * a + sxv * s, headC.y + fy * a + b, headC.z + fz * a + szv * s)
        }
        headPt(0f, 0f, 0f)
        val hx = sx; val hy = sy; val hd = sd
        val head = Group(hd)
        // носик-мордочка выступает вперёд; пушистые острые щёчки; хохолок
        val away = fx * hs + fz * hc < -0.15f
        headPt(headR * 0.55f, 17f, 0f); val s0x = sx; val s0y = sy
        headPt(headR * 1.08f, 17f, 0f)
        val snout = capsuleShape(s0x, s0y, 21f, sx, sy, 12f, pal.cream)
        if (away) head.shapes += snout
        for (q in floatArrayOf(1f, -1f)) {
            val t = FloatArray(6)
            headPt(2f, -4f, q * headR * 0.86f); t[0] = sx; t[1] = sy
            headPt(-6f, 34f, q * headR * 1.24f); t[2] = sx; t[3] = sy
            headPt(6f, 48f, q * headR * 0.45f); t[4] = sx; t[5] = sy
            head.shapes += polyShape(bulge(t, 0.16f), pal.fur)
        }
        val tu = FloatArray(10)
        headPt(8f, -headR * 0.9f, 15f); tu[0] = sx; tu[1] = sy
        headPt(12f, -headR * 1.28f, 12f); tu[2] = sx; tu[3] = sy
        headPt(12f, -headR * 1.02f, 3f); tu[4] = sx; tu[5] = sy
        headPt(14f, -headR * 1.36f, -4f); tu[6] = sx; tu[7] = sy
        headPt(8f, -headR * 0.9f, -13f); tu[8] = sx; tu[9] = sy
        head.shapes += polyShape(tu, pal.fur)
        head.shapes += circleShape(hx, hy, headR, pal.fur, pal.furLight)
        if (!away) head.shapes += snout
        // насколько мордочка повёрнута к зрителю (z-компонента «вперёд» головы на экране)
        val faceZ = (fx * hs + fz * hc)
        val faceX = (fx * hc - fz * hs)

        // светлые щёчки и мордочка (без контура)
        val decor = ArrayList<Pair<Float, (RigCanvas) -> Unit>>()
        for (sd0 in floatArrayOf(1f, -1f)) {
            headPt(headR * 0.6f, 24f, sd0 * 30f)
            val cxx = sx; val cyy = sy; val dd = sd
            val cv = ((dd - hd) / 22f).coerceIn(0f, 1f)      // уходит за край головы — сужается и пропадает
            if (cv <= 0.05f) continue
            decor += dd to { cc -> cc.fillPolygon(ellipse(cxx, cyy, 25f * cv, 19f * (0.6f + 0.4f * cv), 20), pal.cream) }
        }
        // нос
        headPt(headR * 1.2f, 10f, 0f)
        val nx = sx; val ny = sy; val nd = sd
        decor += nd to { cc ->
            if (faceZ > -0.25f) {
                cc.fillPolygon(ellipse(nx, ny, 8f, 6f, 16), pal.line or (0xFF shl 24))
                cc.fillPolygon(ellipse(nx - 2f, ny - 2f, 2.4f, 1.6f, 10), 0xCCFFFFFF.toInt())
            }
        }
        // ротик: закрытый «ω» или открытая пасть с язычком
        if (faceZ > 0.1f) {
            val mo = mouthOpen
            headPt(headR * 1.12f, 25f, 0f)
            val mmx = sx; val mmy = sy
            val mw = 8f * (0.45f + 0.55f * faceZ.coerceIn(0f, 1f))
            decor += (nd - 0.5f) to { cc ->
                if (mo > 0.08f) {
                    val mh = 3f + 13f * mo; val n = 10
                    val poly = FloatArray((n + 1) * 2)
                    for (k in 0..n) { val t = PI.toFloat() * k / n; poly[k * 2] = mmx + cos(t) * mw * (0.9f + 0.25f * mo); poly[k * 2 + 1] = mmy + sin(t) * mh }
                    cc.fillPolygon(poly, 0xFF7A2430.toInt())
                    if (tongue > 0.05f) cc.fillPolygon(ellipse(mmx, mmy + mh * 0.72f + 3f * tongue, mw * 0.6f, mh * 0.36f + 2f * tongue, 14), 0xFFF0808E.toInt())
                    cc.strokePolyline(poly.copyOf(poly.size + 2).also { it[it.size - 2] = poly[0]; it[it.size - 1] = poly[1] }, 2.2f, pal.line)
                } else {
                    val pts = FloatArray(18)
                    for (k in 0 until 9) { val u = -1f + k / 4f; pts[k * 2] = mmx + u * mw; pts[k * 2 + 1] = mmy + 3.6f * abs(sin(u * PI.toFloat())) }
                    cc.strokePolyline(pts, 2.2f, pal.line)
                }
            }
        }
        // глаза — большие, мультяшные
        for (sd0 in floatArrayOf(1f, -1f)) {
            headPt(headR * 0.80f, -5f, sd0 * 27f)
            val ex = sx; val ey = sy; val ed = sd
            // насколько глаз смотрит на зрителя
            val n = faceZ * 0.85f + (sd0 * (sxv * hs + szv * hc)) * 0.5f
            if (n > -0.05f) {
                val vis = n.coerceIn(0f, 1f)
                val ew = 14f * (0.12f + 0.88f * min(1f, vis * 1.3f)); val eh = 18f
                val open = eyeOpen.value.coerceIn(0f, 1f)
                val px = pupilX.value * 3.2f; val py = pupilY.value * 2.6f
                val swirlEyes = swirlEyes
                val brow = when (expression) { "annoyed" -> 1f; "sad" -> -1f; "surprised", "curious" -> 0.01f; else -> 0f }
                val scr = if (sd0 * -hs >= 0f) 1f else -1f        // с какой стороны экрана глаз
                val wide = if (startleT in 0f..0.6f || expression == "surprised") 1.14f else 1f
                decor += ed to { cc ->
                    if (brow != 0f) {
                        val by0 = ey - eh - 8f
                        cc.strokePolyline(floatArrayOf(ex - ew * 0.7f, by0 - scr * brow * -4f, ex, by0 - 2.5f, ex + ew * 0.7f, by0 + scr * brow * -4f), 3f, pal.line)
                    }
                    if (open > 0.15f && !swirlEyes) {
                        val h2 = eh * open * wide
                        cc.fillPolygon(ellipse(ex, ey, ew + 1.5f, h2 + 1.5f, 24), pal.line)
                        cc.fillPolygonRadial(ellipse(ex + px * vis, ey + py, ew * 0.82f, h2 * 0.82f, 24), ex + px, ey + py + h2 * 0.4f, eh, pal.iris, 0xFF1E120C.toInt())
                        cc.fillPolygon(ellipse(ex + px * vis, ey + py, ew * 0.45f, h2 * 0.5f, 18), 0xFF140A06.toInt())
                        // блики — главное в «живом» взгляде
                        cc.fillPolygon(ellipse(ex - ew * 0.3f + px * 0.3f, ey - h2 * 0.38f, ew * 0.36f, eh * 0.3f * open, 14), 0xFFFFFFFF.toInt())
                        cc.fillPolygon(ellipse(ex + ew * 0.32f, ey + h2 * 0.35f, ew * 0.16f, eh * 0.13f * open, 10), 0xCCFFFFFF.toInt())
                    } else if (swirlEyes) {
                        cc.fillPolygon(ellipse(ex, ey, ew + 1.5f, eh + 1.5f, 24), 0xFFFFF6EC.toInt())
                        val m = 30; val sp = FloatArray(m * 2)
                        for (k in 0 until m) { val u = k / (m - 1f); val a = time * 9f * sd0 + u * 2.5f * 2f * PI.toFloat()
                            sp[k * 2] = ex + cos(a) * u * ew; sp[k * 2 + 1] = ey + sin(a) * u * eh }
                        cc.strokePolyline(sp, 2.2f, pal.line)
                    } else {
                        // закрытые глаза: «‿» (спит, мурчит) или «^» (радуется)
                        val m = 9; val arc = FloatArray(m * 2)
                        val up = expression == "happy" || expression == "excited"
                        for (k in 0 until m) { val u = -1f + 2f * k / (m - 1)
                            arc[k * 2] = ex + u * ew; arc[k * 2 + 1] = ey + (if (up) -1f else 1f) * (1f - u * u) * 5f - (if (up) -2f else 0f) }
                        cc.strokePolyline(arc, 2.6f, pal.line)
                    }
                }
            }
        }
        // румянец
        if (faceZ > 0.2f) for (sd0 in floatArrayOf(1f, -1f)) {
            headPt(headR * 0.72f, 19f, sd0 * 40f)
            val bx = sx; val by = sy
            decor += (sd + 0.5f) to { cc -> cc.fillPolygon(ellipse(bx, by, 7f, 4.5f, 14), 0x55FF7A8A) }
        }
        decor.sortBy { it.first }
        val faceGroup = Group(hd)
        faceGroup.shapes += head.shapes
        for (d in decor) faceGroup.decor += d.second
        groups += faceGroup

        // --- уши: треугольники, тёмный кончик, розовое внутри (если видно)
        for (sd0 in floatArrayOf(1f, -1f)) {
            val e = (if (sd0 > 0) earL else earR).value      // градусы назад
            val back = e * PI.toFloat() / 180f
            // ухо — объёмный конус: при повороте головы сужается, но не исчезает
            val tipLen = 56f
            headPt(-4f, -headR * 0.70f, sd0 * headR * 0.52f); val ebx = sx; val eby = sy; val d1 = sd
            headPt(-8f - tipLen * sin(back) * 0.9f, -headR * 0.72f - tipLen * cos(back), sd0 * (headR * 0.66f + 8f * sin(back)))
            val dirx = sx - ebx; val diry = sy - eby; val dl = max(1f, sqrt(dirx * dirx + diry * diry))
            val hw = 15f + 7f * abs(faceZ)
            val nxp = -diry / dl * hw; val nyp = dirx / dl * hw; val d3 = d1
            val pts = floatArrayOf(ebx - nxp, eby - nyp, sx, sy, ebx + nxp, eby + nyp)
            val earPoly = bulge(pts, 0.12f)
            val tip = FloatArray(6)
            tip[0] = lerp(pts[2], pts[0], 0.36f); tip[1] = lerp(pts[3], pts[1], 0.36f); tip[2] = pts[2]; tip[3] = pts[3]
            tip[4] = lerp(pts[2], pts[4], 0.36f); tip[5] = lerp(pts[3], pts[5], 0.36f)
            // внутренняя сторона уха видна, если ухо «смотрит» на зрителя
            val inner = faceZ * cos(back) > 0.05f
            val ear = Group((d1 + d3) / 2f - 6f + (if (faceZ < 0) 14f else 0f))
            ear.shapes += polyShape(earPoly, pal.fur)
            val inPoly = FloatArray(6)
            val cxE = (pts[0] + pts[2] + pts[4]) / 3f; val cyE = (pts[1] + pts[3] + pts[5]) / 3f
            for (k in 0..2) { inPoly[k * 2] = lerp(pts[k * 2], cxE, 0.42f) + 3f * faceX * (1f - abs(faceZ)); inPoly[k * 2 + 1] = lerp(pts[k * 2 + 1], cyE, 0.38f) + 3f }
            ear.decor += { cc ->
                cc.fillPolygon(bulge(tip, 0.1f), pal.sock)
                if (inner) cc.fillPolygon(bulge(inPoly, 0.1f), pal.earIn)
            }
            groups += ear
        }

        // --- рисуем по глубине: сначала дальнее
        groups.sortBy { it.depth }
        for (g in groups) drawGroup(c, g)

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
                val zx = hx + 40f + 30f * ph; val zy = hy - 50f - 70f * ph; val s = 6f + 6f * ph
                c.strokePolyline(floatArrayOf(zx - s, zy - s, zx + s, zy - s, zx - s, zy + s, zx + s, zy + s), 2.4f,
                    ((sin(PI.toFloat() * ph) * 255).toInt().coerceIn(0, 255) shl 24) or 0x6D5148)
            }
        }
    }

    private fun drawGroup(c: RigCanvas, g: Group) {
        // контур всей группы, потом заливка — внутри группы швов нет
        for (s in g.shapes) if (s.outline) c.fillPolygon(outlinePoly(s), palette.line)
        // свет один на всю группу (сверху слева) — шарики сливаются в цельную форму
        var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        for (s in g.shapes) if (s.kind == 0) { x0 = min(x0, s.a[0] - s.a[2]); y0 = min(y0, s.a[1] - s.a[2]); x1 = max(x1, s.a[0] + s.a[2]); y1 = max(y1, s.a[1] + s.a[2]) }
        for (s in g.shapes) {
            val p = fillPoly(s)
            if (s.kind == 0 && !s.outline) c.fillPolygonRadial(p, lightX, lightY, lightR, s.light, s.fill)   // бедро сливается с телом
            else if (s.kind == 0 && s.light != s.fill)
                c.fillPolygonRadial(p, x0 + (x1 - x0) * 0.36f, y0 + (y1 - y0) * 0.22f, max(x1 - x0, y1 - y0) * 0.8f, s.light, s.fill)
            else c.fillPolygon(p, s.fill)
        }
        for (d in g.decor) d(c)
    }

    private fun outlinePoly(s: Shape): FloatArray = when (s.kind) {
        0 -> ellipse(s.a[0], s.a[1], s.a[2] + LW, s.a[2] + LW, 28)
        1 -> capsule(s.a[0], s.a[1], s.a[2] + LW, s.a[3], s.a[4], s.a[5] + LW)
        else -> grow(s.a, LW)
    }
    private fun fillPoly(s: Shape): FloatArray = when (s.kind) {
        0 -> ellipse(s.a[0], s.a[1], s.a[2], s.a[2], 28)
        1 -> capsule(s.a[0], s.a[1], s.a[2], s.a[3], s.a[4], s.a[5])
        else -> s.a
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

    /** Многоугольник, раздутый от центра на [w] (контур). */
    private fun grow(p: FloatArray, w: Float): FloatArray {
        val n = p.size / 2
        var cx = 0f; var cy = 0f
        for (i in 0 until n) { cx += p[i * 2]; cy += p[i * 2 + 1] }
        cx /= n; cy /= n
        val out = FloatArray(p.size)
        for (i in 0 until n) {
            val dx = p[i * 2] - cx; val dy = p[i * 2 + 1] - cy
            val l = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
            out[i * 2] = p[i * 2] + dx / l * w; out[i * 2 + 1] = p[i * 2 + 1] + dy / l * w
        }
        return out
    }

    /** Пушистая грудка: капля с зубчиками внизу. */
    private fun tuft(x: Float, y: Float, w: Float, h: Float): FloatArray {
        val p = ArrayList<Float>()
        for (i in 0..12) { val t = PI.toFloat() + PI.toFloat() * i / 12f; p += x + cos(t) * w; p += y + sin(t) * h * 0.75f }
        val k = floatArrayOf(0.72f, 0.42f, 0.55f, 0.75f, 0.24f, 0.55f, 0f, 1f, -0.24f, 0.55f, -0.55f, 0.75f, -0.72f, 0.42f)
        for (i in 0 until k.size / 2) { p += x + k[i * 2] * w; p += y + k[i * 2 + 1] * h }
        return p.toFloatArray()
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
