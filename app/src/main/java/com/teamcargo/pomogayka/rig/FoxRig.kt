package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Куда риг рисует. Реализации: Android Canvas (drawBitmapMesh) и просмотрщик на компьютере.
 * Все координаты — в пространстве рига 400×400.
 */
/** Обход многоугольника по часовой стрелке: так слитые фигуры не вычитаются друг из друга. */
fun clockwise(p: FloatArray): Boolean {
    var a = 0f; val n = p.size / 2
    for (i in 0 until n) { val j = (i + 1) % n; a += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1] }
    return a >= 0f
}

interface RigCanvas {
    /** Слой [layer] (индекс в [RigData.LAYERS]), натянутый на сетку вершин [verts] (x,y по строкам). */
    fun drawMesh(layer: Int, verts: FloatArray, alpha: Float)
    /** Силуэт слоя одним цветом (тень): [argb] — цвет вместе с прозрачностью. */
    fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int)
    fun pushClip(poly: FloatArray)
    fun popClip()
    fun fillPolygon(poly: FloatArray, argb: Int)
    fun strokePolyline(pts: FloatArray, width: Float, argb: Int)
    /** Много отдельных линий одного цвета и толщины за раз. */
    fun strokeLines(lines: List<FloatArray>, width: Float, argb: Int) { for (l in lines) strokePolyline(l, width, argb) }
    /**
     * Несколько фигур, слитых в одну (без наложения полупрозрачности). Цвет — радиальный градиент с центром
     * [cx],[cy] и радиусом [r]: до доли [hold] держится [inner], дальше плавно переходит в [outer]. При r = 0 — просто [outer].
     */
    fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) { for (p in polys) fillPolygon(p, outer) }
}

/** Пружина второго порядка: всё в риге двигается с инерцией, без рывков. */
class Spring(var value: Float, var stiffness: Float, var damping: Float = 1f) {
    var target = value
    var velocity = 0f
    fun update(dt: Float): Float {
        var t = dt
        val c = 2f * sqrt(stiffness) * damping
        while (t > 0f) {
            val h = min(t, 1f / 240f)
            velocity += (stiffness * (target - value) - c * velocity) * h
            value += velocity * h
            t -= h
        }
        return value
    }
    fun snap(v: Float) { value = v; target = v; velocity = 0f }
}

/**
 * Риг лисёнка: картинка разрезана на слои (хвост, тело, уши, голова, глаза, веки),
 * каждый слой натянут на сетку, а сетки плавно деформируются — как в Rive/Live2D.
 *
 * Сам по себе риг «живёт»: дышит (вдох быстрее выдоха), моргает (иногда дважды, чаще при повороте
 * головы), водит глазами с микродвижениями, дёргает ушами, переминается с лапы на лапу,
 * хвост качается волной от корня к кончику. Снаружи задаются только намерения: выражение,
 * куда смотреть, разовые действия (зевнуть, отряхнуться, вздрогнуть…).
 */
class FoxRig {
    // ------------------------------------------------------------------ входы
    /** Выражение: neutral, happy, content, curious, sad, sleepy, surprised, annoyed, excited. */
    var expression = "neutral"
        private set
    /** Точка в пространстве рига, куда смотреть; null — смотрит сам по себе. */
    var lookTarget: FloatArray? = null
    /** Принудительно глаза: -1 — как велит выражение, иначе прикрытость 0..1. */
    var eyesOverride = -1f
    /** Наклон головы от мозга, градусы. */
    var extraRoll = 0f
    /** Виляние хвоста от мозга: амплитуда (°) и частота (Гц); < 0 — по выражению. */
    var wagAmpOverride = -1f
    var wagHzOverride = -1f
    /** Сила дыхания от мозга: 1 — спокойно, 2+ — запыхался (часто дышит открытым ртом). */
    var breathBoost = 1f
    /** Присед 0..1: подготовка к прыжку, приземление, охотничья стойка. */
    var crouch = 0f
    /** Вытягивание 0..1: тело в полёте (лапы поджаты, корпус вытянут). */
    var stretch = 0f
    /**
     * Скорость перемещения персонажа в пространстве рига (ед./с; x — с учётом разворота, y вниз).
     * От неё уши, голова и хвост двигаются по инерции: отстают при разгоне, догоняют при остановке.
     */
    var motionVX = 0f
    var motionVY = 0f
    /**
     * Передняя лапа приподнята вперёд, к зрителю: 0 — стоит, 1 — «дай лапу» / замер на охоте.
     * Разовые жесты лапой (помахать, умыться) — через [impulse].
     */
    var pawHold = 0f
    /** Дополнительный поворот головы без инерции (−1..1) — им вид ведёт разворот «головой вперёд». */
    var extraYaw = 0f
    /** Мурчит от удовольствия 0..1: глаза-щёлочки, тело мелко вибрирует, вылетают сердечки. */
    var purr = 0f
    /** Сейчас в обмороке или кружится голова — хозяину не стоит запускать другие действия. */
    val busy get() = faintT >= 0f || dizzyT >= 0f

    private var dizzyT = -1f
    private var faintT = -1f
    private var faintSide = 1f
    private var faintShook = false
    private var batT = -1f
    private val purrS = Spring(0f, 30f, 1f)
    private var purrBuzz = 0f
    private var swirl = 0f          // глаза-спирали
    private var stars = 0f          // звёздочки вокруг головы
    private var figTilt = 0f        // наклон всей фигуры (обморок), градусы
    private var figCos = 1f
    private var figSin = 0f
    private var figSq = 1f
    private var tongue = 0f
    private var nextHeart = 0f
    private val hearts = ArrayList<FloatArray>()   // x, y, vx, vy, возраст, жизнь, размер

    // ------------------------------------------------------------------ пружины
    private val yaw = Spring(0f, 28f, 0.9f)
    private val pitch = Spring(0f, 28f, 0.9f)
    private val roll = Spring(0f, 22f, 0.75f)
    private val lean = Spring(0f, 10f, 0.9f)
    private val earL = Spring(0f, 140f, 0.32f)
    private val earR = Spring(0f, 140f, 0.32f)
    private val lidL = Spring(0f, 120f, 1f)
    private val lidR = Spring(0f, 120f, 1f)
    private val lower = Spring(0f, 60f, 1f)
    private val brow = Spring(0f, 70f, 0.9f)
    private val sad = Spring(0f, 50f, 1f)
    private val lookX = Spring(0f, 1400f, 0.95f)
    private val lookY = Spring(0f, 1400f, 0.95f)
    private val pupil = Spring(1f, 60f, 0.8f)
    private val mouth = Spring(0f, 70f, 0.85f)
    private val tailBase = Spring(0f, 12f, 1f)
    private val tailAmp = Spring(5f, 3f, 1f)
    private val pawL = Spring(0f, 260f, 0.7f)
    private val pawR = Spring(0f, 260f, 0.7f)
    private val breathAmp = Spring(1f, 4f, 1f)
    private val crouchS = Spring(0f, 1400f, 0.45f)      // мягкая пружина: после приземления тело «доигрывает»
    private val stretchS = Spring(0f, 1200f, 0.6f)
    private val lagX = Spring(0f, 90f, 0.42f)          // инерция головы и груди
    private val lagY = Spring(0f, 110f, 0.42f)
    private val tailDrag = Spring(0f, 45f, 0.55f)      // хвост тянется следом за движением
    private var prevVX = 0f
    private val pawAng = Spring(0f, 170f, 0.55f)        // передняя лапа: подъём у плеча
    private val pawCurl = Spring(0f, 200f, 0.6f)       // сгиб в запястье
    private val pawElbow = Spring(0f, 190f, 0.55f)     // сгиб в локте
    private val pawUp = Spring(0f, 220f, 0.55f)        // приподнять лапу (к зрителю), ед. рига
    // вторая передняя лапа (в центре) — те же кости, зеркально
    private val pawBAng = Spring(0f, 170f, 0.55f)
    private val pawBCurl = Spring(0f, 200f, 0.6f)
    private val pawBElbow = Spring(0f, 190f, 0.55f)
    private val pawBUp = Spring(0f, 220f, 0.55f)
    private var waveT = -1f
    private var groomT = -1f
    private var stepLeft = true
    private var listenT = -1f
    private var listenSide = 1f
    private var prevVY = 0f
    private var crouch2 = 0f
    private var crouchExtra = 0f

    // ------------------------------------------------------------------ состояние жизни
    private var time = 0f
    private var breathPhase = 0f
    private var breathRate = 0.32f          // вдохов в секунду
    private var breathRateTarget = 0.32f
    private var tailPhase = 0f
    private var tailHz = 0.5f
    private var tailHzTarget = 0.5f
    private var breath = 0f

    private var blinkT = -1f
    private var nextBlink = 1.5f
    private var nextSaccade = 0.5f
    private var nextMicro = 0.3f
    private var fixX = 0f
    private var fixY = 0f
    private var microX = 0f
    private var microY = 0f
    private var nextEarFlick = 3f
    private var nextShift = 6f
    private var pawResetAt = -1f
    private var yawnT = -1f
    private var shakeT = -1f
    private var startleT = -1f
    private var sniffT = -1f

    // базовые значения выражения
    private var eLid = 0f; private var eLower = 0f; private var eBrow = 0f; private var eSad = 0f
    private var eEar = 0f; private var eMouth = 0f; private var ePupil = 1f; private var ePitch = 0f
    private var eRoll = 0f; private var eTailBase = 0f; private var eTailAmp = 5f; private var eTailHz = 0.5f
    private var eBreathRate = 0.32f; private var eBreathAmp = 1f; private var ePant = false

    init { setExpression("neutral") }

    fun setExpression(name: String) {
        expression = name
        // lid, lower, brow, sad, ear, mouth, pupil, pitch, roll, tailBase, tailAmp, tailHz, breathRate, breathAmp
        val v = when (name) {
            "happy" -> floatArrayOf(0.12f, 0.42f, 0.35f, 0f, -5f, 0.32f, 1.04f, -0.05f, 0f, 6f, 14f, 1.7f, 0.42f, 1.1f)
            "excited" -> floatArrayOf(0f, 0.25f, 0.5f, 0f, -8f, 0.45f, 1.06f, -0.1f, 0f, 10f, 17f, 2.4f, 0.75f, 1.4f)
            "content" -> floatArrayOf(1f, 0.55f, 0.15f, 0f, 14f, 0.06f, 1f, 0.05f, 6f, 0f, 9f, 0.9f, 0.26f, 1.2f)
            "curious" -> floatArrayOf(0f, 0f, 0.55f, 0f, -9f, 0f, 1.05f, -0.08f, 9f, 3f, 6f, 0.7f, 0.36f, 0.9f)
            "sad" -> floatArrayOf(0.42f, 0f, -0.1f, 0.85f, 30f, 0f, 1f, 0.35f, -3f, -12f, 2f, 0.3f, 0.24f, 1.2f)
            "sleepy" -> floatArrayOf(0.62f, 0.05f, -0.05f, 0.3f, 20f, 0f, 0.95f, 0.28f, 0f, -6f, 2f, 0.3f, 0.2f, 1.3f)
            "surprised" -> floatArrayOf(-0.08f, 0f, 1f, 0f, -16f, 0.22f, 0.9f, -0.12f, 0f, 4f, 3f, 0.6f, 0.6f, 1.1f)
            "annoyed" -> floatArrayOf(0.38f, 0.05f, -0.65f, 0f, 26f, 0f, 0.95f, 0.08f, -4f, -4f, 0f, 0.4f, 0.4f, 1f)
            else -> floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 5f, 0.5f, 0.32f, 1f)
        }
        eLid = v[0]; eLower = v[1]; eBrow = v[2]; eSad = v[3]; eEar = v[4]; eMouth = v[5]; ePupil = v[6]
        ePitch = v[7]; eRoll = v[8]; eTailBase = v[9]; eTailAmp = v[10]; eTailHz = v[11]
        eBreathRate = v[12]; eBreathAmp = v[13]
        ePant = name == "excited"
    }

    /** Разовые действия: yawn, shake, startle, flick, blink, step. */
    fun impulse(name: String) {
        when (name) {
            "yawn" -> yawnT = 0f
            "shake" -> shakeT = 0f
            "startle" -> { startleT = 0f; earL.velocity -= 160f; earR.velocity -= 160f }
            "flick" -> flickEar(Random.nextBoolean())
            "blink" -> if (blinkT < 0) blinkT = 0f
            "step" -> stepPaw()
            "sniff" -> sniffT = 0f
            "wave" -> { waveT = 0f; groomT = -1f }
            "groom" -> { groomT = 0f; waveT = -1f }
            "listenL" -> { listenT = 0f; listenSide = -1f; earL.velocity -= 240f }
            "listenR" -> { listenT = 0f; listenSide = 1f; earR.velocity -= 240f }
            "stepL" -> { pawUp.velocity += 230f; pawCurl.velocity += 260f }
            "stepR" -> { pawBUp.velocity += 230f; pawBCurl.velocity += 260f }
            "dizzy" -> if (faintT < 0f) dizzyT = 0f
            "faint" -> { faintT = 0f; dizzyT = -1f; faintSide = if (Random.nextBoolean()) 1f else -1f; faintShook = false }
            "bat" -> { batT = 0f; waveT = -1f; groomT = -1f }
            "heart" -> spawnHeart()
            "hearts" -> repeat(4) { spawnHeart() }
        }
    }

    private fun spawnHeart() {
        if (hearts.size > 12) return
        hearts += floatArrayOf(rnd(205f, 265f), rnd(95f, 135f), rnd(-12f, 22f), rnd(-75f, -50f), 0f, rnd(1.4f, 2.0f), rnd(0.8f, 1.15f))
    }

    private fun flickEar(left: Boolean) {
        val s = if (Random.nextBoolean()) 1f else -1f
        val v = s * (Random.nextFloat() * 110f + 110f)
        if (left) earL.velocity += v else earR.velocity += v
    }

    private fun stepPaw() {
        // переступает: то передней лапой (отдельный слой), то второй
        stepLeft = !stepLeft
        if (stepLeft) { pawUp.velocity += 170f; pawCurl.velocity += 200f }
        else { pawBUp.velocity += 170f; pawBCurl.velocity += 200f }
    }

    // ------------------------------------------------------------------ обновление
    fun update(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.1f)
        time += dt

        // --- выражение -> цели
        var lid = eLid; var low = eLower; var br = eBrow; var sd = eSad; var ear = eEar; var mo = eMouth
        var pu = ePupil; var pi = ePitch; var ro = eRoll + extraRoll
        tailHzTarget = if (wagHzOverride > 0) wagHzOverride else eTailHz
        tailAmp.target = if (wagAmpOverride >= 0) wagAmpOverride else eTailAmp
        tailBase.target = eTailBase
        val boost = breathBoost.coerceIn(0.5f, 3f)
        breathRateTarget = eBreathRate * (1f + (boost - 1f) * 1.4f)
        breathAmp.target = eBreathAmp * (0.6f + 0.4f * boost)
        val panting = ePant || boost > 1.7f
        if (eyesOverride >= 0f) { lid = max(lid, eyesOverride); if (eyesOverride >= 0.9f) low = max(low, 0.2f) }

        // --- зевок: вдох с открытой пастью, глаза зажмурены, уши назад
        if (yawnT >= 0f) {
            yawnT += dt
            val t = yawnT
            val open = when { t < 0.9f -> smooth(t / 0.9f); t < 1.7f -> 1f; t < 2.3f -> 1f - smooth((t - 1.7f) / 0.6f); else -> 0f }
            mo = max(mo, 1.55f * open); lid = max(lid, min(1f, open * 1.3f)); low = max(low, 0.35f * open)
            pi -= 0.45f * open; ear += 18f * open; br += 0.35f * open
            breathRateTarget = 0.15f
            if (t > 2.4f) yawnT = -1f
        }
        // --- вздрогнул: глаза шире, уши торчком, откинулся назад
        if (startleT >= 0f) {
            startleT += dt
            val k = if (startleT < 0.15f) startleT / 0.15f else max(0f, 1f - (startleT - 0.15f) / 0.9f)
            br += 0.9f * k; lid = min(lid, -0.1f * k); pu -= 0.12f * k; ear -= 16f * k; pi -= 0.15f * k
            if (startleT > 1.05f) startleT = -1f
        }
        // --- отряхивается: голова мотается из стороны в сторону, уши хлопают
        var shakeYaw = 0f
        if (shakeT >= 0f) {
            shakeT += dt
            val k = max(0f, 1f - shakeT / 0.8f)
            shakeYaw = sin(shakeT * 2f * PI.toFloat() * 5.5f) * k
            lid = max(lid, 0.7f * k)
            if (shakeT > 0.8f) shakeT = -1f
        }

        // --- прислушивается: ухо со стороны звука встаёт торчком и разворачивается, голова и взгляд — туда
        var listenYaw = 0f
        if (listenT >= 0f) {
            listenT += dt
            val k = when { listenT < 0.15f -> listenT / 0.15f; listenT < 1.2f -> 1f; else -> max(0f, 1f - (listenT - 1.2f) / 0.4f) }
            listenYaw = listenSide * 0.55f * k
            br += 0.4f * k; ear -= 6f * k
            if (listenT > 1.6f) listenT = -1f
        }
        // --- передняя лапа: удержание, жесты, «тянется вперёд» в полёте
        var pa = 0f
        var pc = 0f
        // в полёте передние лапы тянутся вперёд, «дай лапу» — плечо вперёд, кисть свисает
        val reach = (pawHold + 0.6f * stretchS.value).coerceIn(0f, 1.3f)
        var pup = 28f * reach
        pa = 6f * reach
        var pe = 0f
        pc = 30f * reach
        if (waveT >= 0f) {
            // помахать: поднял, машет ладошкой из стороны в сторону, опустил
            waveT += dt
            val t = waveT
            val up = when { t < 0.3f -> smooth(t / 0.3f); t < 1.9f -> 1f; t < 2.3f -> 1f - smooth((t - 1.9f) / 0.4f); else -> 0f }
            val osc = if (t in 0.3f..1.9f) sin((t - 0.3f) * 2f * PI.toFloat() * 2.6f) else 0f
            pup = 0f
            pa = max(pa, 84f * up + 6f * osc * up)
            pe = 96f * up + 18f * osc * up
            pc = -6f * up - 24f * osc * up
            ro += 4f * up
            if (t > 2.3f) waveT = -1f
        }
        if (groomT >= 0f) {
            // умывается: подносит лапу ко рту, лижет, трёт мордочку, опускает
            groomT += dt
            val t = groomT
            val up = when { t < 0.5f -> smooth(t / 0.5f); t < 3.6f -> 1f; t < 4.1f -> 1f - smooth((t - 3.6f) / 0.5f); else -> 0f }
            val lick = t in 0.5f..2.1f
            val wipe = t in 2.1f..3.6f
            val wo = if (wipe) sin((t - 2.1f) * 2f * PI.toFloat() * 1.4f) else 0f
            pup = 0f
            pa = max(pa, 100f * up + 10f * wo)
            pe = 112f * up + (if (lick) 6f * sin(t * 2f * PI.toFloat() * 3f) else 0f) + 14f * wo
            pc = 38f * up + 10f * wo
            pi += 0.5f * up + 0.06f * wo
            ro += 7f * wo * up - 3f * up
            lid = max(lid, if (wipe) 0.85f else 0.55f * up)
            low = max(low, 0.3f * up)
            if (lick) mo = max(mo, 0.18f + 0.16f * (0.5f + 0.5f * sin(t * 2f * PI.toFloat() * 3f)))
            if (t > 4.1f) groomT = -1f
        }
        // --- бьёт лапкой по клубку: замах, удар сверху вниз, лапа возвращается
        if (batT >= 0f) {
            batT += dt
            val t = batT
            val up = when { t < 0.14f -> smooth(t / 0.14f); t < 0.24f -> 1f - 1.4f * smooth((t - 0.14f) / 0.1f); t < 0.5f -> -0.4f * (1f - smooth((t - 0.24f) / 0.26f)); else -> 0f }
            pup = max(0f, 22f * up)
            pa = max(pa, 58f * up); pe = 44f * max(0f, up); pc = -20f * up
            pi += 0.12f * max(0f, up)
            if (t > 0.5f) batT = -1f
        }
        // --- мурчит: блаженно жмурится, ушки расслаблены, голова склонена, тело мелко вибрирует
        purrS.target = purr.coerceIn(0f, 1f)
        val pr = purrS.value
        if (pr > 0.01f) {
            lid = max(lid, 0.88f * pr); low = max(low, 0.5f * pr); ear += 12f * pr; ro += 6f * pr
            br += 0.1f * pr; mo = max(mo, 0f)
            tailAmp.target = max(tailAmp.target, 9f * pr); tailHzTarget = min(tailHzTarget, 0.7f)
            breathRateTarget = min(breathRateTarget, 0.26f)
            nextHeart -= dt * pr
            if (nextHeart <= 0f) { spawnHeart(); nextHeart = rnd(0.7f, 1.3f) }
        }
        purrBuzz = sin(time * 2f * PI.toFloat() * 23f) * 0.55f * pr
        // --- кружится голова: глаза-спирали, голова ходит по кругу, звёздочки, шатается
        var sw = 0f; var st = 0f; var tilt = 0f; var tg = 0f; var dizzyYaw = 0f; var squash = 1f
        if (dizzyT >= 0f) {
            dizzyT += dt
            val t = dizzyT
            val k = when { t < 0.25f -> t / 0.25f; t < 2.2f -> 1f; else -> max(0f, 1f - (t - 2.2f) / 0.5f) }
            val w = t * 2f * PI.toFloat() * 1.25f
            dizzyYaw = 0.38f * k * sin(w); pi += 0.22f * k * cos(w); ro += 9f * k * sin(w + 0.6f)
            tilt = 6f * k * sin(w * 0.5f)
            sw = k; st = k
            lid = max(lid, 0.2f * k); ear += 20f * k; mo = max(mo, 0.14f * k); br -= 0.2f * k
            if (t > 2.7f) dizzyT = -1f
        }
        // --- обморок: пошатался, плюх на бок, звёздочки, полежал, очнулся и отряхнулся
        if (faintT >= 0f) {
            faintT += dt
            val t = faintT
            val w = t * 2f * PI.toFloat() * 1.4f
            when {
                t < 0.8f -> { val k = t / 0.8f
                    dizzyYaw = 0.4f * sin(w); pi += 0.2f * cos(w); ro += 10f * sin(w + 0.6f)
                    tilt = faintSide * 9f * k * sin(t * 2f * PI.toFloat() * 2.2f); sw = 1f; st = k; ear += 20f * k; mo = max(mo, 0.14f) }
                t < 3.3f -> { // падает с ускорением, отскакивает и лежит
                    val ft = t - 0.8f
                    val f = min(1f, ft / 0.32f)
                    val b = if (ft > 0.32f) exp(-7f * (ft - 0.32f)) * abs(sin((ft - 0.32f) * 16f)) else 0f
                    tilt = faintSide * (10f * f * f - 3f * b); squash = 1f - 0.1f * f * f + 0.06f * b
                    crouch2 = 1.2f * f
                    lid = max(lid, if (ft > 0.25f) 1f else 0.4f); sw = if (ft > 0.25f) 0f else 1f
                    st = 1f; ear += 30f; mo = max(mo, 0.28f); tg = if (ft > 0.4f) 1f else 0f; pi += 0.45f * f; ro += faintSide * 14f * f; br -= 0.3f
                    breathRateTarget = 0.5f }
                t < 4.1f -> { val u = smooth((t - 3.3f) / 0.8f)  // очнулся: встаёт, ещё немного в звёздочках
                    tilt = faintSide * 10f * (1f - u); crouch2 = 1.2f * (1f - u); squash = 1f - 0.1f * (1f - u)
                    lid = max(lid, 0.5f * (1f - u)); st = 1f - u; ear += 30f * (1f - u); br += 0.4f * u }
                else -> { if (!faintShook) { faintShook = true; shakeT = 0f }; if (t > 4.9f) faintT = -1f }
            }
        }
        swirl += (sw - swirl) * min(1f, dt * 10f)
        stars += (st - stars) * min(1f, dt * 6f)
        tongue += (tg - tongue) * min(1f, dt * 8f)
        figTilt += (tilt - figTilt) * min(1f, dt * 30f)
        val fa = figTilt * PI.toFloat() / 180f
        figCos = cos(fa); figSin = sin(fa)
        figSq += (squash - figSq) * min(1f, dt * 25f)
        crouchExtra = crouch2; crouch2 = 0f
        // сердечки всплывают, покачиваясь
        val hi = hearts.iterator()
        while (hi.hasNext()) {
            val h = hi.next()
            h[4] += dt
            h[0] += (h[2] + 14f * sin(h[4] * 5f + h[6] * 7f)) * dt; h[1] += h[3] * dt
            if (h[4] > h[5]) hi.remove()
        }

        pawAng.target = pa
        pawCurl.target = pc
        pawElbow.target = pe
        pawUp.target = pup
        pawBUp.target = 17f * stretchS.value
        pawBCurl.target = 18f * stretchS.value

        // --- взгляд: саккады, микросаккады, голова догоняет глаза
        val target = lookTarget
        var gx: Float; var gy: Float
        if (target != null) {
            gx = ((target[0] - 168f) / 150f).coerceIn(-1f, 1f)
            gy = ((target[1] - 175f) / 150f).coerceIn(-1f, 1f)
            fixX = gx; fixY = gy
        } else {
            nextSaccade -= dt
            if (nextSaccade <= 0f) {
                val nx: Float; val ny: Float
                if (Random.nextFloat() < 0.55f) { nx = rnd(-0.25f, 0.25f); ny = rnd(-0.15f, 0.2f) }
                else { nx = rnd(-0.9f, 0.9f); ny = rnd(-0.5f, 0.5f) }
                if (abs(nx - fixX) > 0.55f && Random.nextFloat() < 0.45f && blinkT < 0f) blinkT = 0f
                fixX = nx; fixY = ny
                nextSaccade = rnd(0.7f, 3.2f)
            }
            gx = fixX; gy = fixY
        }
        nextMicro -= dt
        if (nextMicro <= 0f) { microX = rnd(-0.06f, 0.06f); microY = rnd(-0.05f, 0.05f); nextMicro = rnd(0.25f, 0.7f) }
        if (listenYaw != 0f) { gx = gx * 0.3f + listenYaw * 1.3f; gy *= 0.3f }
        lookX.target = (gx + microX).coerceIn(-1f, 1f)
        lookY.target = (gy + microY).coerceIn(-1f, 1f)

        // голова: часть поворота к цели взгляда + живой шум
        val n1 = noise(time * 0.35f); val n2 = noise(time * 0.29f + 7f); val n3 = noise(time * 0.41f + 3f)
        yaw.target = gx * 0.55f + n1 * 0.06f + shakeYaw * 0.9f + dizzyYaw
        pitch.target = pi + gy * 0.35f + n2 * 0.05f
        roll.target = ro + n3 * 1.6f + shakeYaw * 10f
        if (shakeT >= 0f) { yaw.stiffness = 400f } else yaw.stiffness = 28f

        // --- моргание
        nextBlink -= dt
        if (nextBlink <= 0f && blinkT < 0f) {
            blinkT = 0f
            nextBlink = if (Random.nextFloat() < 0.15f) 0.28f else rnd(2.2f, 6.0f) * (if (expression == "sleepy") 0.7f else 1f)
        }
        var blink = 0f
        if (blinkT >= 0f) {
            blinkT += dt
            val slow = if (expression == "sleepy" || expression == "sad") 1.8f else 1f
            val t = blinkT / slow
            blink = when { t < 0.07f -> t / 0.07f; t < 0.1f -> 1f; t < 0.23f -> 1f - smooth((t - 0.1f) / 0.13f); else -> { blinkT = -1f; 0f } }
        }
        // сонный: веки тяжелеют и медленно «клюёт»
        if (expression == "sleepy") lid += 0.18f * (0.5f + 0.5f * sin(time * 0.9f))

        lidL.target = max(lid, blink); lidR.target = max(lid, blink)
        lower.target = low
        brow.target = br; sad.target = sd
        pupil.target = pu
        mouth.target = (if (panting) max(mo, 0.35f) else mo) + if (panting) 0.12f * sin(time * 2f * PI.toFloat() * 3.2f) else 0f
        if (sniffT >= 0f) { sniffT += dt; if (sniffT > 1.1f) sniffT = -1f }

        // --- уши: базовое положение + случайные подёргивания + отклик на поворот головы
        // при отряхивании уши хлопают в противофазе
        earL.target = ear + yaw.velocity * 3f + shakeYaw * 22f
        earR.target = ear - yaw.velocity * 3f - shakeYaw * 22f
        nextEarFlick -= dt
        if (nextEarFlick <= 0f) {
            flickEar(Random.nextBoolean())
            if (Random.nextFloat() < 0.25f) flickEar(Random.nextBoolean())
            nextEarFlick = rnd(2.5f, 9f)
        }

        // --- переминается с лапы на лапу
        nextShift -= dt
        if (nextShift <= 0f) {
            val nl = rnd(-0.35f, 0.35f)
            if (abs(nl - lean.target) > 0.15f) stepPaw()
            lean.target = nl
            nextShift = rnd(5f, 15f)
        }
        if (pawResetAt in 0f..time) { pawL.target = 0f; pawR.target = 0f; pawResetAt = -1f }

        // --- дыхание: вдох чуть быстрее выдоха
        breathRate += (breathRateTarget - breathRate) * min(1f, dt * 1.5f)
        breathPhase = (breathPhase + dt * breathRate * 2f * PI.toFloat()) % (2f * PI.toFloat())
        breath = sin(breathPhase + 0.35f * sin(breathPhase)) * breathAmp.update(dt)

        // --- хвост: частота меняется плавно, фаза не прыгает
        tailHz += (tailHzTarget - tailHz) * min(1f, dt * 2f)
        tailPhase = (tailPhase + dt * tailHz * 2f * PI.toFloat()) % (2f * PI.toFloat() * 100f)

        // --- тело в движении: присед/вытягивание и инерция (перекрывающееся действие)
        crouchS.target = max(crouch, crouchExtra).coerceIn(0f, 1.2f)
        stretchS.target = stretch.coerceIn(0f, 1.2f)
        val dvx = (motionVX - prevVX).coerceIn(-1500f, 1500f)
        val dvy = (motionVY - prevVY).coerceIn(-1500f, 1500f)
        prevVX = motionVX; prevVY = motionVY
        // голова и грудь «не успевают» за разгоном тела и потом догоняют с затухающим покачиванием
        lagX.velocity -= dvx * 0.06f
        lagY.velocity -= dvy * 0.06f
        // уши по инерции хлопают вниз при толчке и при приземлении, расходятся при рывке вбок;
        // на скорости их прижимает встречным воздухом
        val speed = hypot(motionVX, motionVY)
        earL.velocity += abs(dvy) * 0.16f + dvx * 0.08f
        earR.velocity += abs(dvy) * 0.16f - dvx * 0.08f
        val wind = min(speed * 0.014f, 16f) + crouchS.value * 8f
        earL.target += wind; earR.target += wind
        // хвост развевается позади, при рывке его «закидывает»
        tailDrag.target = (-motionVX * 0.03f + motionVY * 0.02f).coerceIn(-38f, 38f)
        tailDrag.velocity -= dvx * 0.12f
        // в приседе голова чуть опущена, в полёте — тянется вперёд-вверх
        pitch.target += 0.12f * crouchS.value - 0.16f * stretchS.value


        for (s in springs) s.update(dt)
    }

    private val springs = listOf(yaw, pitch, roll, lean, earL, earR, lidL, lidR, lower, brow, sad, lookX, lookY, pupil, mouth, tailBase, tailAmp, pawL, pawR,
        crouchS, stretchS, lagX, lagY, tailDrag, pawAng, pawCurl, pawElbow, pawUp, pawBAng, pawBCurl, pawBElbow, pawBUp, purrS)

    // ------------------------------------------------------------------ геометрия
    private val tmp = FloatArray(2)
    private val neckOff = FloatArray(2)

    private fun bodyWarp(x: Float, y: Float, out: FloatArray) {
        val h = ((392f - y) / 190f).coerceIn(0f, 1.3f)
        var dx = 0f; var dy = 0f
        val chest = exp(-((x - 178f) * (x - 178f)) / (2f * 75f * 75f) - ((y - 285f) * (y - 285f)) / (2f * 50f * 50f))
        dx += (x - 178f) * 0.04f * breath * chest
        dy += -breath * 2.6f * h.pow(1.3f) + purrBuzz * h
        dx += lean.value * 12f * h * h
        if (y > 325f) {
            val gl = gauss(x - 145f, y - 378f, 24f)
            val gr = gauss(x - 188f, y - 378f, 20f)
            val foot = ((y - 325f) / 40f).coerceIn(0f, 1f)
            dy -= (pawL.value * gl + pawR.value * gr) * 9f * foot
        }
        // присед: корпус оседает к земле и раздаётся вширь; вытягивание: тянется вверх, сужается,
        // лапы поджимаются к животу. Опора (низ лап, y≈392) остаётся на месте.
        val cr = crouchS.value; val st = stretchS.value
        if (cr != 0f || st != 0f) {
            val above = (392f - y).coerceAtLeast(0f)
            // вес тела: верх оседает сильнее, чем лапы (квадратично по высоте)
            val hk = above / 200f
            dy += above * (0.15f * cr * (0.6f + 0.4f * hk) - 0.12f * st)
            dx += (x - 178f) * (0.10f * cr - 0.06f * st) * min(1f, above / 120f)
            if (y > 290f) dy -= st * 24f * ((y - 290f) / 102f).coerceIn(0f, 1f)
        }
        // инерция: чем выше точка, тем сильнее она отстаёт
        val hl = h.pow(1.5f) * 0.6f
        dx += lagX.value * hl; dy += lagY.value * hl
        out[0] = x + dx; out[1] = y + dy
    }

    private val LIP_KEYS = floatArrayOf(135f, 211f, 143f, 219f, 150f, 222f, 157f, 221f, 161f, 218f, 166f, 222f, 174f, 224f, 182f, 222f, 189f, 216f)
    /** Линия губ, сглаженная сплайном Катмулла–Рома. */
    private val LIP: FloatArray = run {
        val k = LIP_KEYS; val n = k.size / 2; val per = 4
        val out = ArrayList<Float>()
        for (i in 0 until n - 1) {
            val i0 = max(0, i - 1); val i3 = min(n - 1, i + 2)
            for (s in 0 until per) {
                val t = s.toFloat() / per
                for (d in 0..1) {
                    val p0 = k[i0 * 2 + d]; val p1 = k[i * 2 + d]; val p2 = k[(i + 1) * 2 + d]; val p3 = k[i3 * 2 + d]
                    out += 0.5f * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t * t * t)
                }
            }
        }
        out += k[k.size - 2]; out += k[k.size - 1]
        out.toFloatArray()
    }

    private fun lipY(x: Float): Float {
        if (x <= LIP[0]) return LIP[1]
        var i = 0
        while (i < LIP.size - 2) {
            val x0 = LIP[i]; val x1 = LIP[i + 2]
            if (x <= x1) { val t = (x - x0) / (x1 - x0); return LIP[i + 1] + (LIP[i + 3] - LIP[i + 1]) * t }
            i += 2
        }
        return LIP[LIP.size - 1]
    }

    /** Деформация головы (поворот «как 3D», челюсть, брови, щёки, наклон) + крепление к телу. */
    private fun headWarp(x: Float, y: Float, out: FloatArray) {
        val u = ((x - 168f) / 125f).coerceIn(-1.2f, 1.2f)
        val v = ((y - 165f) / 105f).coerceIn(-1.2f, 1.2f)
        val w = max(0f, cos(u * PI.toFloat() / 2.4f)) * max(0f, cos(v * PI.toFloat() / 2.4f))
        val yv = yaw.value + extraYaw
        var dx = yv * 17f * w
        var dy = pitch.value * 13f * w + pitch.value * 4f
        // челюсть: всё ниже губ уходит вниз
        val m = mouth.value
        if (m > 0.001f) {
            val ly = lipY(x)
            val um = ((x - 162f) / 30f)
            if (y > ly && abs(um) < 1.2f) {
                val across = max(0f, 1f - um * um)
                val below = max(0f, 1f - (y - ly) / 55f)
                dy += m * 15f * across * smooth(below) * min(1f, (y - ly) / 1.5f)
            }
        }
        // брови
        val b = brow.value; val s = sad.value
        val gL = gauss(x - 130f, y - 126f, 19f); val gR = gauss(x - 222f, y - 136f, 19f)
        val inL = ((x - 116f) / 28f).coerceIn(0f, 1f); val inR = ((236f - x) / 28f).coerceIn(0f, 1f)
        dy -= gL * (if (b > 0) b * 5f else b * 5f * inL) + gR * (if (b > 0) b * 5f else b * 5f * inR)
        dy -= s * 6f * (gL * inL + gR * inR)
        // носик шевелится, когда принюхивается
        if (sniffT >= 0f) {
            val k = sin(sniffT * 2f * PI.toFloat() * 7f) * (1f - sniffT / 1.1f)
            val g = gauss(x - 162f, y - 207f, 11f)
            dy -= k * 1.6f * g; dx += k * 0.4f * g
        }
        // щёки поднимаются в улыбке
        dy -= lower.value * 3.5f * (gauss(x - 138f, y - 214f, 16f) + gauss(x - 190f, y - 218f, 16f))
        var nx = x + dx; var ny = y + dy
        // наклон вокруг шеи
        val a = roll.value * PI.toFloat() / 180f
        val cx = 172f; val cy = 250f
        val ca = cos(a); val sa = sin(a)
        val rx = cx + (nx - cx) * ca - (ny - cy) * sa
        val ry = cy + (nx - cx) * sa + (ny - cy) * ca
        out[0] = rx + neckOff[0] + lagX.value * 0.5f; out[1] = ry + neckOff[1] - breath * 0.9f + lagY.value * 0.5f + purrBuzz * 0.5f
    }

    private fun earWarp(left: Boolean, x: Float, y: Float, out: FloatArray) {
        val px = if (left) 112f else 255f; val py = if (left) 118f else 128f
        val sp = if (left) earL else earR
        val d = hypot(x - px, y - py)
        val t = (d / 105f).coerceIn(0f, 1.2f)
        // кончик запаздывает — уши мягкие
        val deg = (sp.value - sp.velocity * 0.035f * t) * (if (left) -1f else 1f)
        val a = deg * PI.toFloat() / 180f
        val ca = cos(a); val sa = sin(a)
        headWarp(px + (x - px) * ca - (y - py) * sa, py + (x - px) * sa + (y - py) * ca, out)
    }

    private fun tailWarp(x: Float, y: Float, out: FloatArray) {
        val rx = 269f; val ry = 358f
        val t = (hypot(x - rx, y - ry) / 150f).coerceIn(0f, 1.2f)
        val wave = tailAmp.value * sin(tailPhase - 1.7f * t) * (0.25f + 0.75f * t)
        val drift = 3f * sin(time * 0.37f) * t
        val deg = tailBase.value * t + wave + drift - lean.value * 6f * t + tailDrag.value * t * (0.6f + 0.4f * t)
        val a = deg * PI.toFloat() / 180f
        val ca = cos(a); val sa = sin(a)
        bodyWarp(rx, ry, tmp)
        out[0] = rx + (x - rx) * ca - (y - ry) * sa + (tmp[0] - rx)
        out[1] = ry + (x - rx) * sa + (y - ry) * ca + (tmp[1] - ry)
    }

    /**
     * Передняя лапа: два звена. Сначала кисть сгибается в запястье, потом вся лапа
     * поворачивается у плеча. Плечо остаётся приросшим к груди, а в покое лапа просто
     * повторяет деформацию тела (присед, дыхание, вес).
     */
    private fun pawWarp(x: Float, y: Float, out: FloatArray) =
        limbWarp(x, y, out, 148f, 300f, 147f, 334f, 150f, 358f, 1f, pawAng.value, pawElbow.value, pawCurl.value, pawUp.value)

    private fun pawBWarp(x: Float, y: Float, out: FloatArray) =
        limbWarp(x, y, out, 189f, 300f, 190f, 334f, 189f, 358f, -1f, pawBAng.value, pawBElbow.value, pawBCurl.value, pawBUp.value)

    /**
     * Лапа из костей «плечо S → локоть E → запястье W». Углы положительные — к середине тела
     * ([mir] = 1 для левой лапы, −1 для правой: правая гнётся зеркально).
     */
    private fun limbWarp(x: Float, y: Float, out: FloatArray, sx: Float, sy: Float, ex: Float, ey: Float, wx: Float, wy: Float,
                         mir: Float, ang: Float, elbow: Float, curl: Float, up: Float) {
        var px = x; var py = y
        // 1) кисть в запястье (подушечки к мордочке / кисть свисает)
        val ww = smoothstep(wy - 6f, wy + 8f, y)
        if (ww > 0f && curl != 0f) { rot(px, py, wx, wy, mir * curl * ww); px = rot0; py = rot1 }
        // 2) предплечье в локте
        val we = smoothstep(ey - 8f, ey + 8f, y)
        if (we > 0f && elbow != 0f) { rot(px, py, ex, ey, mir * elbow * we); px = rot0; py = rot1 }
        // 3) вся лапа в плече; самый верх прирос к груди и гнётся плавно
        val wsh = smoothstep(sy - 4f, sy + 22f, y)
        if (ang != 0f && wsh > 0f) { rot(px, py, sx, sy, mir * ang * wsh); px = rot0; py = rot1 }
        // приподнять: всё ниже плеча поднимается, кисть свисает
        if (up != 0f) py -= up * smoothstep(sy + 4f, ey + 6f, y)
        // 4) крепление к телу: в покое лапа целиком повторяет тело (присед, дыхание, вес)
        bodyWarp(sx, sy, tmp)
        val ox = tmp[0] - sx; val oy = tmp[1] - sy
        bodyWarp(x, y, tmp)
        val k = smoothstep(0.02f, 0.2f, (abs(ang) + abs(elbow) + abs(curl) + 3f * abs(up)) / 60f) * wsh
        out[0] = tmp[0] + (px + ox - tmp[0]) * k
        out[1] = tmp[1] + (py + oy - tmp[1]) * k
    }

    private var rot0 = 0f
    private var rot1 = 0f
    /** Поворот точки вокруг (cx, cy) на [deg] визуально против часовой (ось y вниз). */
    private fun rot(x: Float, y: Float, cx: Float, cy: Float, deg: Float) {
        val a = deg * PI.toFloat() / 180f
        val dx = x - cx; val dy = y - cy
        rot0 = cx + dx * cos(a) + dy * sin(a); rot1 = cy - dx * sin(a) + dy * cos(a)
    }

    /** Насколько лапа «оторвана» от тела — для тени под ней. */
    private fun raised(ang: Float, elbow: Float, up: Float) = ((abs(ang) + abs(elbow)) / 120f + abs(up) / 20f).coerceIn(0f, 1f)

    // ------------------------------------------------------------------ отрисовка
    private val verts = RigData.LAYERS.map { FloatArray((it.meshW + 1) * (it.meshH + 1) * 2) }

    private inline fun fillMesh(i: Int, warp: (Float, Float, FloatArray) -> Unit) {
        val l = RigData.LAYERS[i]; val v = verts[i]
        var k = 0
        for (r in 0..l.meshH) for (c in 0..l.meshW) {
            warp(l.x + l.w * c / l.meshW, l.y + l.h * r / l.meshH, tmp)
            fig(tmp)
            v[k++] = tmp[0]; v[k++] = tmp[1]
        }
    }

    private fun eyeFore(right: Boolean) = 1f - (yaw.value + extraYaw) * 0.12f * (if (right) 1f else -1f)

    fun draw(c: RigCanvas, alpha: Float = 1f) {
        bodyWarp(172f, 250f, neckOff); neckOff[0] -= 172f; neckOff[1] -= 250f

        fillMesh(0) { x, y, o -> tailWarp(x, y, o) }
        c.drawMesh(0, verts[0], alpha)
        fillMesh(1) { x, y, o -> bodyWarp(x, y, o) }
        c.drawMesh(1, verts[1], alpha)
        fillMesh(2) { x, y, o -> earWarp(true, x, y, o) }
        c.drawMesh(2, verts[2], alpha)
        fillMesh(3) { x, y, o -> earWarp(false, x, y, o) }
        c.drawMesh(3, verts[3], alpha)
        fillMesh(4) { x, y, o -> headWarp(x, y, o) }
        c.drawMesh(4, verts[4], alpha)

        drawEye(c, false, alpha)
        drawEye(c, true, alpha)
        drawMouth(c, alpha)
        // лапы поверх: поднятая лапа может закрыть грудь и даже мордочку (умывание)
        if (RigData.LAYERS.size > PAW_B) {
            fillMesh(PAW_B) { x, y, o -> pawBWarp(x, y, o) }
            drawLimb(c, PAW_B, raised(pawBAng.value, pawBElbow.value, pawBUp.value), shadowB, alpha)
            fillMesh(PAW) { x, y, o -> pawWarp(x, y, o) }
            drawLimb(c, PAW, raised(pawAng.value, pawElbow.value, pawUp.value), shadowA, alpha)
        }
        drawStars(c, alpha)
        drawHearts(c, alpha)
    }

    private fun drawStars(c: RigCanvas, alpha: Float) {
        if (stars < 0.02f) return
        headWarp(172f, 70f, tmp); fig(tmp)
        val ox = tmp[0]; val oy = tmp[1]
        for (i in 0 until 3) {
            val a = time * 3.6f + i * 2f * PI.toFloat() / 3f
            val depth = 0.75f + 0.25f * sin(a)
            val x = ox + cos(a) * 92f; val y = oy + sin(a) * 20f
            val r = 11f * depth * (0.6f + 0.4f * stars)
            val p = FloatArray(20)
            for (k in 0 until 10) {
                val t = -PI.toFloat() / 2f + k * PI.toFloat() / 5f + time * 2f
                val rr = if (k % 2 == 0) r else r * 0.45f
                p[k * 2] = x + cos(t) * rr; p[k * 2 + 1] = y + sin(t) * rr
            }
            val a8 = (alpha * stars * 255).toInt()
            c.fillPolygon(p, (a8 shl 24) or 0xFFD54A)
            c.strokePolyline(p.copyOf(22).also { it[20] = p[0]; it[21] = p[1] }, 1.4f, ((a8 * 0.8f).toInt() shl 24) or 0xC9861A)
        }
    }

    private fun drawHearts(c: RigCanvas, alpha: Float) {
        for (h in hearts) {
            val u = h[4] / h[5]
            val a = (if (u < 0.2f) u / 0.2f else 1f - smooth((u - 0.4f) / 0.6f)) * alpha
            val s = h[6] * (7f + 5f * smooth(u * 3f))
            val n = 24
            val p = FloatArray(n * 2)
            for (k in 0 until n) {
                val t = k * 2f * PI.toFloat() / n
                val st = sin(t)
                p[k * 2] = h[0] + s * 0.062f * 16f * st * st * st
                p[k * 2 + 1] = h[1] - s * 0.062f * (13f * cos(t) - 5f * cos(2f * t) - 2f * cos(3f * t) - cos(4f * t))
            }
            val a8 = (a * 255).toInt()
            c.fillPolygon(p, (a8 shl 24) or 0xFF6F91)
            c.fillPolygon(ellipse(h[0] - s * 0.38f, h[1] - s * 0.42f, s * 0.18f, s * 0.13f, 10), ((a8 * 0.75f).toInt() shl 24) or 0xFFFFFF)
        }
    }

    private fun drawLimb(c: RigCanvas, layer: Int, r: Float, sh: FloatArray, alpha: Float) {
        val v = verts[layer]
        if (r > 0.03f) {
            // мягкая тень от поднятой лапы на грудь и бедро
            for (i in v.indices) sh[i] = v[i] + if (i % 2 == 0) 3f * r else 6f * r
            c.drawMeshTinted(layer, sh, ((alpha * 70 * r).toInt() shl 24) or 0x2A1208)
        }
        c.drawMesh(layer, v, alpha)
    }

    private val PAW = 10
    private val PAW_B = 11
    private val shadowA by lazy { FloatArray(verts[PAW].size) }
    private val shadowB by lazy { FloatArray(verts[PAW_B].size) }

    private fun drawEye(c: RigCanvas, right: Boolean, alpha: Float) {
        val e = if (right) RigData.EYE_R else RigData.EYE_L
        val cx = e[0]; val cy = e[1]; val rx = e[2]; val ry = e[3]
        val fore = eyeFore(right)
        val pu = pupil.value
        val lx = lookX.value * 4.2f; val ly = lookY.value * 3.4f
        // содержимое глаза: сдвиг взгляда + размер зрачка + ракурс
        val idx = if (right) 6 else 5
        // как глазное яблоко: радужка и зрачок сдвигаются внутри, у контура смещение сходит на нет
        fillMesh(idx) { x, y, o ->
            val nx = (x - cx) / rx; val ny = (y - cy) / ry
            val k = max(0f, 1f - (nx * nx + ny * ny) / 0.92f)
            val f = k * k * (3f - 2f * k)
            val sc = 1f + (pu - 1f) * f
            headWarp(cx + ((x - cx) * sc + lx * f) * fore, cy + (y - cy) * sc + ly * f, o)
        }
        c.pushClip(warpPoly(ellipse(cx, cy, (rx + 0.6f) * fore, ry + 0.6f, 28)))
        c.drawMesh(idx, verts[idx], alpha)
        // блик роговицы: почти стоит на месте (это отражение света), радужка двигается под ним
        val h = if (right) RigData.CATCH_R else RigData.CATCH_L
        val hx = cx + (h[0] - cx) * fore + lx * 0.18f; val hy = h[1] + ly * 0.15f
        val hr = h[2] * (0.92f + 0.08f * pu)
        val a8 = (alpha * 255).toInt()
        if (swirl > 0.02f) {
            // глаза-спирали: закручиваются, пока кружится голова
            c.fillPolygon(warpPoly(ellipse(cx, cy, rx * fore + 1f, ry + 1f, 28)), ((a8 * 0.92f * swirl).toInt() shl 24) or 0xFFF3E6)
            val n = 46
            val sp = FloatArray(n * 2)
            val rot = time * 9f * (if (right) 1f else -1f)
            for (i in 0 until n) {
                val u = i / (n - 1f)
                val ang = rot + u * 2.6f * 2f * PI.toFloat()
                val r = u * 0.86f
                sp[i * 2] = cx + cos(ang) * r * rx * fore; sp[i * 2 + 1] = cy + sin(ang) * r * ry
            }
            c.strokePolyline(warpPoly(sp), 2.6f, ((a8 * swirl).toInt() shl 24) or 0x3A2018)
        }
        val hk = 1f - swirl
        c.fillPolygon(warpPoly(ellipse(hx, hy, hr * 1.9f, hr * 1.7f, 16)), ((a8 * 0.16f * hk).toInt() shl 24) or 0xFFFFFF)
        c.fillPolygon(warpPoly(ellipse(hx, hy, hr, hr * 0.92f, 16)), ((a8 * 0.96f * hk).toInt() shl 24) or 0xFFFFFF)
        // второй, маленький отражённый блик снизу с другой стороны
        val sx2 = cx - (hx - cx) * 0.55f; val sy2 = cy + (cy - hy) * 0.9f + ry * 0.25f
        c.fillPolygon(warpPoly(ellipse(sx2, sy2, hr * 0.5f, hr * 0.38f, 12)), ((a8 * 0.42f * hk).toInt() shl 24) or 0xFFF4E6)
        c.popClip()

        // веки
        val lid = (if (right) lidR else lidL).value.coerceIn(-0.2f, 1f)
        val low = max(lower.value, smoothstep(0.55f, 1f, lid) * 0.9f).coerceIn(0f, 1f)
        val lidIdx = if (right) 8 else 7
        fillMesh(lidIdx) { x, y, o -> headWarp(cx + (x - cx) * fore, y, o) }
        val g = 5.5f
        val n = 18
        val up = FloatArray((n + 1) * 2); val top = FloatArray((n + 1) * 2)
        val lo = FloatArray((n + 1) * 2); val bot = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val u = -1f + 2f * i / n
            val sq = sqrt(max(0f, 1f - u * u))
            val x = cx + u * (rx + g) * fore
            val yt = cy - (ry + g) * sq
            val yb = cy + (ry + g) * sq
            val mid = cy + ry * 0.28f + ry * 0.12f * (1f - u * u)        // линия сомкнутых век «‿» (совпадает с нарисованными ресницами)
            val ye = yt + (min(mid, yb) - yt) * lid.coerceAtLeast(0f)
            val yl = yb + (min(mid, yb) - yb) * low
            put(top, i, x, yt); put(up, i, x, ye); put(bot, i, x, yb); put(lo, i, x, yl)
        }
        if (lid > 0.01f) {
            val poly = warpPoly(concatRev(top, up))
            c.pushClip(poly); c.drawMesh(lidIdx, verts[lidIdx], alpha); c.popClip()
        }
        if (low > 0.01f) {
            val poly = warpPoly(concatRev(bot, lo))
            c.pushClip(poly); c.drawMesh(lidIdx, verts[lidIdx], alpha); c.popClip()
        }
        // ресницы по краю века
        if (lid > 0.06f && lid < 0.98f) {
            // при полном закрытии видны нарисованные ресницы, своя линия гаснет
            val k = min(1f, (lid - 0.06f) * 4f) * (1f - smoothstep(0.8f, 0.98f, lid)) * alpha
            val edge = warpPoly(trim(up, 1))
            // мягкая тень от века на глаз, потом сама линия ресниц
            val sh = FloatArray(edge.size) { if (it % 2 == 1) edge[it] + 2.2f else edge[it] }
            c.strokePolyline(sh, 5f, ((k * 70).toInt() shl 24) or 0x1A0D08)
            c.strokePolyline(edge, 1.3f + 1.8f * lid, ((k * 225).toInt() shl 24) or 0x2E1A12)
        }
        if (low > 0.12f && lid < 0.97f) {
            val a = (min(1f, (low - 0.12f) * 3f) * 0.7f * alpha * 255).toInt()
            c.strokePolyline(warpPoly(trim(lo, 2)), 1.5f, (a shl 24) or 0x5A3320)
        }
    }

    private fun drawMouth(c: RigCanvas, alpha: Float) {
        val m = max(mouth.value, 0.3f * tongue)
        if (m < 0.03f) return
        val n = LIP.size / 2
        val top = FloatArray(n * 2); val bot = FloatArray(n * 2)
        for (i in 0 until n) {
            val x = LIP[i * 2]; val y = LIP[i * 2 + 1]
            headWarp(x, y, tmp); fig(tmp); top[i * 2] = tmp[0]; top[i * 2 + 1] = tmp[1]
            headWarp(x, y + 1.6f + 9f * tongue, tmp); fig(tmp); bot[i * 2] = tmp[0]; bot[i * 2 + 1] = tmp[1]
        }
        val poly = concatRev(top, bot)
        val a = (min(1f, m * 6f) * alpha * 255).toInt() shl 24
        c.fillPolygon(poly, a or 0x5E1C22)
        // язычок и клычки
        c.pushClip(poly)
        val mid = n / 2
        val cxm = (top[mid * 2] + bot[mid * 2]) / 2f
        val bottomY = bot[mid * 2 + 1]
        val tr = 6f + 7f * min(1f, m)
        c.fillPolygon(ellipse(cxm, bottomY - tr * 0.35f, tr * 1.25f, tr * 0.8f, 16), a or 0xE07A86)
        c.popClip()
        if (tongue > 0.05f) {
            // язычок высунулся набок — классическое «отключился»
            val ta = ((tongue * alpha * 255).toInt() shl 24)
            val tx = cxm + 4f; val ty = bottomY + 3f * tongue
            c.fillPolygon(ellipse(tx, ty, 6.5f, 8f * tongue, 16), ta or 0xE86F80)
            c.strokePolyline(floatArrayOf(tx, ty - 6f * tongue, tx + 0.5f, ty + 3f * tongue), 1.2f, ((tongue * alpha * 150).toInt() shl 24) or 0xB04050)
        }
        c.pushClip(poly)
        if (m > 0.2f) {
            val l = 5; val r = n - 6
            val fl = 3.5f + 2f * min(1f, m)
            c.fillPolygon(floatArrayOf(top[l * 2] - 2.5f, top[l * 2 + 1] - 1f, top[l * 2] + 2.5f, top[l * 2 + 1] - 1f, top[l * 2], top[l * 2 + 1] + fl), a or 0xF4ECE4)
            c.fillPolygon(floatArrayOf(top[r * 2] - 2.5f, top[r * 2 + 1] - 1f, top[r * 2] + 2.5f, top[r * 2 + 1] - 1f, top[r * 2], top[r * 2 + 1] + fl), a or 0xF4ECE4)
        }
        c.popClip()
        val la = min(1f, (m - 0.03f) * 5f) * alpha
        c.strokePolyline(top, 2.2f, ((la * 235).toInt() shl 24) or 0x3A2018)
        c.strokePolyline(bot, 1.3f, ((la * 120).toInt() shl 24) or 0x5A2A20)
    }

    // ------------------------------------------------------------------ утилиты
    private fun warpPoly(p: FloatArray): FloatArray {
        val out = FloatArray(p.size)
        var i = 0
        while (i < p.size) { headWarp(p[i], p[i + 1], tmp); fig(tmp); out[i] = tmp[0]; out[i + 1] = tmp[1]; i += 2 }
        return out
    }
    /** Наклон всей фигуры вокруг точки опоры между лапами (обморок). */
    private fun fig(p: FloatArray) {
        if (figSin == 0f && figSq == 1f) return
        val dx = (p[0] - 180f) * (2f - figSq); val dy = (p[1] - 392f) * figSq
        p[0] = 180f + dx * figCos - dy * figSin; p[1] = 392f + dx * figSin + dy * figCos
    }
    private fun put(a: FloatArray, i: Int, x: Float, y: Float) { a[i * 2] = x; a[i * 2 + 1] = y }
    private fun concatRev(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(a.size + b.size)
        a.copyInto(out)
        val n = b.size / 2
        for (i in 0 until n) { out[a.size + i * 2] = b[(n - 1 - i) * 2]; out[a.size + i * 2 + 1] = b[(n - 1 - i) * 2 + 1] }
        return out
    }
    private fun trim(a: FloatArray, k: Int) = a.copyOfRange(k * 2, a.size - k * 2)
    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, n: Int): FloatArray {
        val out = FloatArray(n * 2)
        for (i in 0 until n) { val t = 2f * PI.toFloat() * i / n; out[i * 2] = cx + rx * cos(t); out[i * 2 + 1] = cy + ry * sin(t) }
        return out
    }
    private fun gauss(dx: Float, dy: Float, r: Float) = exp(-(dx * dx + dy * dy) / (2f * r * r))
    private fun smooth(t: Float): Float { val k = t.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    private fun smoothstep(a: Float, b: Float, x: Float) = smooth((x - a) / (b - a))
    private fun rnd(a: Float, b: Float) = a + Random.nextFloat() * (b - a)
    /** Плавный шум из нескольких синусов — для микродвижений. */
    private fun noise(t: Float) = 0.55f * sin(t * 1.0f) + 0.3f * sin(t * 2.31f + 1.7f) + 0.15f * sin(t * 4.13f + 0.4f)
}
