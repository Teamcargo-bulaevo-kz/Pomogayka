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
 * Мультяшный питомец (лисёнок, котик или собачка — см. [setPet]), целиком нарисованный кодом.
 *
 * Скелет с настоящими суставами и костями постоянной длины (см. [Build] и [Gait]) в 3D; тело не мнётся и не тянется.
 * Каждая часть — точка в пространстве, на экране — простая фигура с контуром. Поэтому лисёнка можно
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
    /** Поза сна: nod (клюёт носом сидя), curl (клубком), loaf (буханкой), side (на боку), back (пузом кверху); null — сам выбирает и переворачивается. */
    var napPose: String? = null
    private var nap = ""; private var napT = 0f; private var napLen = 0f; private var napSide = 1f; private var napAge = 0f
    private val curlS = Spring(1f, 26f, 1f)
    private val rollS = Spring(0f, 20f, 0.8f)       // перекат вокруг своей оси: 0 — на животе, 58 — на боку, 172 — на спине
    private var bubble = 0f; private var bubbleOn = false; private var popT = -1f
    private var dream = 0f; private var dreamKind = 0
    /** Рисованные вставки, как в мультиках: вид, возраст, x, y, vx. */
    private class Mark(val kind: String, var x: Float, var y: Float, val vx: Float, val life: Float) { var t = 0f; var n = 0 }
    private val marks = ArrayList<Mark>()
    private var nextPuff = 0f; private var nextNote = 5f

    private fun pickNap(): String {
        napPose?.let { return it }
        if (basket > 0.5f) return "curl"
        if (blanket) return if (nap == "curl") "loaf" else "curl"      // под одеялом на спине не спят
        val w = when (pet) { "cat" -> listOf("curl" to 3, "loaf" to 3, "side" to 2, "back" to 3); "dog" -> listOf("curl" to 1, "loaf" to 2, "side" to 3, "back" to 3); else -> listOf("curl" to 3, "loaf" to 2, "side" to 2, "back" to 1) }.filter { it.first != nap }
        var r = Random.nextInt(w.sumOf { it.second })
        return w.first { r -= it.second; r < 0 }.first
    }

    /** Сон: задремал сидя, улёгся, время от времени переворачивается. Возвращает, куда повернуться. */
    private fun napping(dt: Float): Float {
        if (sleep < 0.5f) { nap = ""; napAge = 0f; curlS.target = 1f; rollS.target = 0f; bubbleOn = false; popT = -1f; bubble = max(0f, bubble - dt * 5f); dream = max(0f, dream - dt * 4f); return heading }
        napAge += dt
        if (nap == "" || napT > napLen) {
            val first = nap == ""
            nap = if (first && napPose == null && basket < 0.5f && lie < 1.5f && sitS.value > 0.5f && !blanket && Random.nextFloat() < 0.6f) "nod" else pickNap()
            napT = 0f; napLen = if (nap == "nod") 5.2f else 16f + Random.nextFloat() * 22f
            napSide = if (cos(turn * PI.toFloat() / 180f) >= 0f) 1f else -1f
            dreamKind = Random.nextInt(5)
        }
        napT += dt
        curlS.target = if (nap == "curl") 1f else 0f
        rollS.target = when (nap) { "side" -> 58f; "back" -> 172f; else -> 0f } * napSide
        val settled = nap != "nod" && napT > 3f
        // сопелка: надувается и сдувается с дыханием, потом лопается
        bubbleOn = settled && napT % 19f in 0f..11f && popT < 0f
        if (settled && napT % 19f > 11f && bubble > 0.3f && popT < 0f) { popT = 0f; earL.velocity -= 160f; earR.velocity -= 160f }
        if (popT >= 0f) { popT += dt; bubble = 0f; if (popT > 0.35f) popT = -1f }
        bubble += ((if (bubbleOn) 1f else 0f) - bubble) * min(1f, dt * 1.6f)
        dream += ((if (settled && napT % 26f in 9f..18f) 1f else 0f) - dream) * min(1f, dt * 5f)
        return when (nap) { "side" -> if (napSide > 0) 14f else 166f; "back" -> if (napSide > 0) 52f else 128f; "loaf" -> if (napSide > 0) 58f else 122f; "nod" -> if (napSide > 0) 72f else 108f; "curl" -> if (napSide > 0) 26f else 154f; else -> heading }
    }

    /** Скорость по земле, единиц рига в секунду: длина и частота шага подбираются так, чтобы лапы не скользили. */
    var speed = 0f
    /** Точка взгляда в пространстве вывода 400×400 (или null — смотрит сам по себе). */
    var lookTarget: FloatArray? = null
    /** Веки: -1 — сами, 0.5 — прищур, 1 — закрыты. */
    var eyesOverride = -1f
    /** Протянутая лапка 0..1. */
    var pawHold = 0f
    /** Кружится голова или обморок — не стоит запускать другие действия. */
    /** Сейчас что-то делает: рисовать на полной частоте; иначе хватает и половины. */
    val lively get() = busy || groove > 0f || dip > 0f || mouth != "" || sink > 0.5f || pageT < 0.7f || abs(blanketS.velocity) > 0.05f || wear.head == "propeller" || gag.on || abs(basketS.velocity) > 0.05f || awayS.value > 0.01f || prop != "" || swipeT >= 0f || waveT >= 0f || groomT >= 0f || batT >= 0f || scratchT >= 0f || yawnT >= 0f || shakeT >= 0f || listenT >= 0f || startleT >= 0f || sniffT >= 0f || stepT >= 0f || pawUp > 0.03f || paceV > 8f || abs(turnV) > 6f
    val busy get() = faintT >= 0f || dizzyT >= 0f || gag.busy
    /** Куда смотреть: -1..1 по горизонтали (влево-вправо на экране) и вертикали. */
    var lookX = 0f
    var lookY = 0f
    var expression = "neutral"
    private val gag = Gag()
    private val mood get() = gag.face ?: expression
    /** Прервать мультяшный прикол (взяли на руки, отвлекли). */
    fun stopGag() = gag.stop()
    /** Мурчит 0..1. */
    var purr = 0f
    private val purrK get() = max(purr, gag.purr)
    /** Сидит в корзинке (1) или нет (0). */
    var basket = 0f
    /** Исчезает вместе с корзинкой: 0 — виден, 1 — пропал. */
    var away = 0f
    private val basketS = Spring(0f, 260f, 0.42f)
    private val awayS = Spring(0f, 120f, 0.8f)
    /** Сразу в корзинке или сразу без неё: рисуется вместе с питомцем, пока он внутри. */
    fun boxOn(on: Boolean) { val v = if (on) 1f else 0f; if (basket == v) return; basket = v; basketS.value = v; basketS.velocity = 0f; basketS.target = v }
    /** Плюхнулся — корзинка просела и пружинит. */
    fun boxThud() { basketS.velocity = -2.2f }
    /** Сразу невидимый — чтобы потом появиться вместе с корзинкой. */
    fun hideNow() { away = 1f; awayS.value = 1f; awayS.velocity = 0f }
    /** Игрушка: popcorn — ведёрко попкорна, keys — клавиатура, пусто — ничего. */
    var prop = ""
    private var propShown = ""; private val propS = Spring(0f, 220f, 0.55f)
    private var munchT = -1f; private var swipeT = -1f
    private var keyT = 9f; private var keySide = 1f; private var keyDown = -1; private var keyHeat = 0f; private var nextSmoke = 0f

    /** Сколько осталось в миске, пены в ванночке или заряда в батарейке, 0..1. */
    var amount = 1f
    private var pageT = 9f
    /** Что держит в зубах: water, bed, clock, pause — записка с картинкой; пусто — ничего. */
    var mouth = ""
    /** Наклонился к миске 0..1. */
    var dip = 0f
    private val dipS = Spring(0f, 60f, 0.9f)
    /** Укрыт одеялом. */
    var blanket = false
    private val blanketS = Spring(0f, 40f, 1f)
    /** Двигается в такт музыке 0..1. */
    var groove = 0f
    private val grooveS = Spring(0f, 30f, 1f); private var beatT = 0f
    var phones = false
    internal var noTail = false          // только для проверок формы тела
    /** Что надето (см. [Outfit]). */
    var wear = Outfit()
    /** Возраст: 0 — малыш, 1 — взрослый. */
    var grow = 1f
    private val size get() = 0.66f + 0.34f * grow
    /** Спрятался: на столько единиц ушёл вниз за край, видно только то, что выше. */
    var sink = 0f
    /** Что было слышно с прошлого кадра — для [Voice]. */
    val noises = ArrayDeque<String>()
    private fun noise(n: String) { if (noises.size < 12) noises.addLast(n) }
    val snoring get() = sleep > 0.5f && nap != "" && nap != "nod" && napT > 3f && away < 0.5f
    val purrs get() = gag.purr > 0.4f
    /** Где носик в пространстве вывода — чтобы нести мячик. */
    val noseX get() = 200f + (gag.noseX - 200f) * size
    val noseY get() = 392f + (gag.noseY - 392f) * size + sink

    /** Хвост: размах 0..1 и частота. */
    var wag = 0.3f
    var wagHz = 0.7f
    /** Присел перед прыжком / вытянулся в прыжке. */
    var crouch = 0f
    var stretch = 0f
    /** Наклон головы, градусы. */
    var headTilt = 0f
    /** Тень на земле 0..1: в прыжке между полосками и на стенке её нет. */
    var shadow = 1f
    private var shadowV = 1f
    /** Высота над землёй (единицы рига): тень остаётся на земле. */
    var lift = 0f
    /** Потянулся: грудь к земле, попа вверх 0..1 (только стоя). */
    var bow = 0f
    /** Голова дополнительно повёрнута, градусы (оглянуться через плечо). */
    var headTurn = 0f
    /** Бабочка рядом (x, y в пространстве вывода) или null. */
    var fly: FloatArray? = null
    /** Рука, которая гладит по голове, 0..1. */
    var hand = 0f
    var palette = Palette.FIRE
    /** Держат за шкирку: тело висит, лапы расслабленно вниз. */
    var hang = 0f
    private val hangS = Spring(0f, 70f, 0.8f)
    private val gait = Gait()
    private var climbV = 0f; private var lastLift = 0f      // взлетает или падает: корпус наклоняется по дуге
    /** fox, cat, dog. */
    var pet = "fox"; private set
    private val cat get() = pet == "cat"
    private val dog get() = pet == "dog"
    fun setPet(id: String, coat: String?) { pet = id; setCoat(coat) }
    private var coatId = "fire"

    class Palette(val fur: Int, val furLight: Int, val furShade: Int, val cream: Int, val sock: Int,
                  val earIn: Int, val iris: Int, val line: Int, val mark: Int = line) {
        companion object {
            val FIRE = Palette(0xFFF27F2A.toInt(), 0xFFFFA24A.toInt(), 0xFFDB5A1B.toInt(), 0xFFFFF7EC.toInt(), 0xFF54301F.toInt(),
                0xFFFFB3A6.toInt(), 0xFFB5642A.toInt(), 0xFF76310F.toInt())
        }
    }

    /** Окрас из [Coat]. */
    fun setCoat(id: String?) {
        val st = Coat.of(pet, id); coatId = st.id
        if (st.id == "fire") { palette = Palette.FIRE; return }
        val fur = mix(st.furDark, st.furLight, 0.62f)
        palette = Palette(fur, mix(st.furDark, st.furLight, 0.92f), mix(st.furDark, st.furLight, 0.45f),
            if (st.creamTint >= 0) mix(st.creamTint, 0xFFFFFF, 0.3f) else Palette.FIRE.cream,
            if (st.sockDark >= 0) mix(st.sockDark, st.sockLight, 0.4f) else Palette.FIRE.sock,
            Palette.FIRE.earIn, if (st.iris >= 0) st.iris or (0xFF shl 24) else Palette.FIRE.iris,
            mix(st.furDark, 0x000000, if (pet == "fox") 0.25f else 0.45f), if (st.mark >= 0) st.mark or (0xFF shl 24) else mix(st.furDark, 0, 0.2f))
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
    private val crouchS = Spring(0f, 260f, 0.75f)
    private val stretchS = Spring(0f, 220f, 0.8f)
    private val tiltS = Spring(0f, 60f, 0.8f)
    private val bowS = Spring(0f, 40f, 0.9f)
    private val handS = Spring(0f, 50f, 1f)
    private val eyeOpen = Spring(1f, 300f, 1f)
    private val pupilX = Spring(0f, 600f, 0.9f)
    private val pupilY = Spring(0f, 600f, 0.9f)
    private var time = 0f
    private var tailPhase = 0f
    private var breath = 0f; private var breathT = 0f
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
    private var scratchT = -1f; private var scratchK = 0f   // чешет за ухом задней лапой
    private var pant = 0f                                  // запыхалась: собака дышит с языком
    private var slowBlink = false
    private var tuck = 0f; private var tuckWant = 0f       // кошка лежит «буханкой»: передние лапки подвёрнуты
    private var waveK = 0f; private var waveSwing = 0f     // машет: локоть в сторону, качается предплечье
    private var mouthOpen = 0f; private var tongue = 0f
    private var pawUp = 0f; private var pawX = 0f; private var pawY = 0f; private var pawZ = 0f   // поднятая лапа
    private var turn = 90f; private var turnV = 0f       // текущий курс и его скорость
    private var paceV = 0f
    private var headShakeYaw = 0f; private var figTilt = 0f
    private var nextHeart = 0f
    private val hearts = ArrayList<FloatArray>()         // x, y, vx, возраст, жизнь


    fun impulse(name: String) {
        when (name) {
            "blink" -> if (blinkT < 0f) blinkT = 0f
            "flick" -> flick(Random.nextBoolean())
            "startle" -> { noise("eep"); startleT = 0f; mark("bang"); waveT = -1f; groomT = -1f; scratchT = -1f; yawnT = -1f; earL.velocity -= 200f; earR.velocity -= 200f }
            "wave" -> { noise("voice"); waveT = 0f; groomT = -1f }
            "groom" -> { if (cat || pet == "fox" && Random.nextFloat() < 0.35f) groomT = 0f else scratchT = 0f; waveT = -1f }      // лапкой умывается кошка, а собака и лиса чешут за ухом
            "scratch" -> { scratchT = 0f; groomT = -1f; waveT = -1f }
            "bat" -> { batT = 0f; waveT = -1f; groomT = -1f }
            "yawn" -> { noise("yawn"); yawnT = 0f }
            "shake" -> { noise("flap"); shakeT = 0f }
            "sniff" -> sniffT = 0f
            "listenL" -> { if (Random.nextFloat() < 0.35f) mark("quest"); listenT = 0f; listenSide = -1f; earR.velocity -= 240f }
            "listenR" -> { if (Random.nextFloat() < 0.35f) mark("quest"); listenT = 0f; listenSide = 1f; earL.velocity -= 240f }
            "step" -> { stepT = 0f; stepSide = -stepSide }
            "stepL" -> { stepT = 0f; stepSide = 1f }
            "stepR" -> { stepT = 0f; stepSide = -1f }
            "dizzy" -> if (faintT < 0f) { dizzyT = 0f; waveT = -1f; groomT = -1f }
            "faint" -> { faintT = 0f; dizzyT = -1f; waveT = -1f; groomT = -1f; yawnT = -1f }
            "heart" -> spawnHeart()
            "bang", "quest", "bulb", "note", "drop" -> mark(name)
            "hearts" -> repeat(4) { spawnHeart() }
            "munch" -> { noise("munch"); munchT = 0f }
            "swipe" -> swipeT = 0f
            "woof" -> { noise("voice"); mark("woof") }
            "voice", "bell", "pop" -> noise(name)
            "page" -> pageT = 0f
            "splash" -> { noise("splash"); repeat(7) { if (marks.size < 18) marks += Mark("spray", 200f + Random.nextFloat() * 90f - 45f, 300f - Random.nextFloat() * 50f, Random.nextFloat() * 260f - 130f, 0.7f) } }
            "key" -> {   // нажали клавишу — лапка бьёт по своей
                keyT = 0f; keySide = -keySide; keyDown = Random.nextInt(3) * 9 + (if (keySide < 0f) Random.nextInt(1, 4) else Random.nextInt(5, 8)); keyHeat = min(1.6f, keyHeat + 0.09f)
                if (marks.count { it.kind == "letter" } < 5) marks += Mark("letter", 200f + keySide * 34f, 352f, keySide * (18f + Random.nextFloat() * 40f), 0.9f).also { it.n = Random.nextInt(Toys.GLYPHS.size) }
            }
            in Gags.LEN -> { gag.start(name); waveT = -1f; groomT = -1f; scratchT = -1f; yawnT = -1f; dizzyT = -1f; batT = -1f }
        }
    }

    private fun mark(kind: String) { marks.removeAll { it.kind == kind }; marks += Mark(kind, 0f, 0f, 0f, if (kind == "note") 1.8f else if (kind == "woof") 0.55f else 1.25f) }

    private fun spawnHeart() {
        if (hearts.size < 12) hearts += floatArrayOf(Random.nextFloat() * 90f - 45f, -50f - Random.nextFloat() * 20f, Random.nextFloat() * 20f - 10f, 0f, 1.3f + Random.nextFloat() * 0.6f)
    }
    private fun smooth(v: Float): Float { val k = v.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    /** Огибающая: нарастание [a], держится до [b], спад до [e]. */
    private fun env(t: Float, a: Float, b: Float, e: Float) = if (t < a) smooth(t / a) else if (t < b) 1f else 1f - smooth((t - b) / (e - b))

    private fun flick(left: Boolean) {
        val v = (if (Random.nextBoolean()) 1f else -1f) * (80f + Random.nextFloat() * 60f)
        if (left) earL.velocity += v else earR.velocity += v
    }

    fun update(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.1f)
        time += dt
        shadowV += (shadow - shadowV) * min(1f, dt * 16f)
        val pi2 = 2f * PI.toFloat()

        // --- разворот: по кратчайшей дуге, голова ведёт, тело догоняет
        gag.update(dt); gag.fire?.let { gag.fire = null; impulse(it) }
        val aim = napping(dt).let { if (gag.heading.isNaN()) it else gag.heading }
        val diff = ((aim - turn) % 360f + 540f) % 360f - 180f
        turnV += (diff * 42f - turnV * 12.5f) * dt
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
            up = env(waveT, 0.35f, 1.85f, 2.3f)
            waveSwing = sin((waveT - 0.3f) * pi2 * 1.9f) * smooth((waveT - 0.2f) / 0.25f)
            px = 26f; py = -122f; pz = 70f; roll += 5f * up
        }
        if (groomT >= 0f) {  // умывается: лижет лапку, потом трёт мордочку
            up = env(groomT, 0.45f, 3.6f, 4.1f); val lick = groomT < 2.1f
            val o = sin(groomT * pi2 * (if (lick) 3f else 1.5f))
            px = if (lick) 66f else 58f; pz = if (lick) 6f else 24f + 6f * o; py = if (lick) -112f + 3f * o else -142f + 12f * o
            lid = max(lid, up * (if (lick) 0.55f else 1f)); pitch += 9f * up; roll += (if (lick) 0f else 6f * o) * up
            if (lick) { mo = 0.35f * up; tg = up * (0.6f + 0.4f * o) }
        }
        scratchT = adv(scratchT, 2.6f)
        val scr = if (scratchT >= 0f) env(scratchT, 0.45f, 2.1f, 2.6f) else 0f
        scratchK += (scr - scratchK) * min(1f, dt * 14f)
        if (scratchT >= 0f) {  // голова наклоняется навстречу лапе, глаза зажмурены
            wantSit = 1f; wantLie = 0f; val near = if (cos(turn * PI.toFloat() / 180f) > -0.05f) 1f else -1f; val o = sin(scratchT * pi2 * 6f)
            roll += near * (17f + 2.5f * o) * scr; pitch += 7f * scr; lid = max(lid, 0.9f * scr); ear += 12f * scr
        }
        if (batT >= 0f) {    // бьёт лапкой по клубку
            val t = batT
            up = env(t, 0.12f, 0.32f, 0.5f); px = if (t < 0.14f) 44f else 82f; py = if (t < 0.14f) -84f else -22f; pz = 14f
            pitch += 8f * up
        }
        if (yawnT >= 0f) { val k = env(yawnT, 0.8f, 1.6f, 2.3f); mo = 1.25f * k; lid = max(lid, min(1f, 1.3f * k)); pitch -= 13f * k; ear += 20f * k; tg = 0.6f * k }
        if (shakeT >= 0f) { val k = 1f - shakeT / 0.8f; yawAdd = 34f * k * sin(shakeT * pi2 * 5.5f); lid = max(lid, min(1f, 2.2f * k)); roll += 9f * k * sin(shakeT * pi2 * 5.5f + 0.8f) }
        if (listenT >= 0f) { val k = env(listenT, 0.15f, 1.2f, 1.6f); yawAdd += -listenSide * 26f * k * sin(turn * PI.toFloat() / 180f); ear -= 12f * k; roll += listenSide * (if (dog) 21f else 9f) * k }      // собака забавно наклоняет голову
        if (startleT >= 0f) { val k = 1f - smooth(startleT); ear -= 16f * k; pitch -= 7f * k }
        if (sniffT >= 0f) pitch += 5f + 3f * sin(sniffT * pi2 * 5f)
        var slpWant = sleep
        if (nap == "nod") {   // клюёт носом: голова клонится, вздрагивает и снова клонится
            val u = (napT % 2.6f) / 2.6f; val k = if (u < 0.8f) smooth(u / 0.8f) else 1f - smooth((u - 0.8f) / 0.12f)
            wantSit = 1f; wantLie = 0f; slpWant = 0f; pitch += 30f * k; roll += 9f * k; lid = max(lid, 0.45f + 0.6f * k); ear += 16f * k
        }
        if (munchT >= 0f) { munchT += dt; mo = max(mo, if (munchT < 0.5f) 0.9f * smooth(munchT / 0.2f) else 0.3f + 0.3f * sin(munchT * 26f)); if (munchT > 1.1f) munchT = -1f }
        if (swipeT >= 0f) { swipeT += dt; pitch -= 20f * env(swipeT, 0.1f, 0.16f, 0.55f); if (swipeT > 0.55f) swipeT = -1f }
        keyT += dt; keyHeat = max(0f, keyHeat - dt * 0.28f); if (prop == "keys" && keyT < 0.12f) { pitch += 5f; roll += 3f * keySide }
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
        if (gag.busy) { if (!gag.sit.isNaN()) { wantSit = gag.sit; wantLie = 0f; slpWant = 0f }; yawAdd += gag.yaw; pitch += gag.pitch; ear += gag.ear; mo = max(mo, gag.mouth); st = max(st, gag.stars); swirl = swirl || gag.swirl }
        swirlK = (swirlK + (if (swirl) dt else -dt) * 7f).coerceIn(0f, 1f)   // спирали включаются через моргание
        stars += (st - stars) * min(1f, dt * 7f)
        figTilt += (tilt - figTilt) * min(1f, dt * 25f)
        headShakeYaw = yawAdd
        waveK += ((if (waveT >= 0f) 1f else 0f) - waveK) * min(1f, dt * 14f)
        val kp = min(1f, dt * (if (waveT >= 0f) 13f else 22f))
        pawUp += (up - pawUp) * kp
        if (up > 0f) { if (pawUp < 0.1f) { pawX = px; pawY = py; pawZ = pz } else { pawX += (px - pawX) * kp; pawY += (py - pawY) * kp; pawZ += (pz - pawZ) * kp } }

        // --- шаг: частота и длина из скорости, чтобы опорная лапа стояла на месте
        val spin = if (wantLie > 0.5f) 0f else min(75f, max(0f, abs(turnV) - 45f) * 0.6f)      // на месте разворачивается, переступая лапами
        paceV += (max(max(abs(speed) / size, gag.pace), spin) - paceV) * min(1f, dt * 9f)   // шаг меняется плавно, лапы не дёргаются
        val v = paceV
        walkS.target = min(1f, v / 45f)
        val beat0 = gait.beat
        gait.update(dt, v, pet)
        if (v > 40f && walkS.value > 0.5f && ((beat0 < 0.5f) != (gait.beat < 0.5f))) noise("step")
        pageT += dt; beatT += dt; grooveS.target = groove; dipS.target = dip; blanketS.target = if (blanket) 1f else 0f
        val gr = grooveS.value; if (gr > 0.02f) { roll += 9f * gr * sin(beatT * pi2 * 0.95f); pitch += 7f * gr * abs(sin(beatT * pi2 * 0.95f)) }
        pitch += 22f * dipS.value
        // настоящий зверь ложится через «сидя» и встаёт так же: сначала передние лапы, потом задние; сидя разворачивается — привстаёт и переступает
        val rush = abs(speed) > 60f || basket > 0.5f || faintT >= 0f
        sitS.target = if (!rush && (wantLie > 0.5f || lieS.value > 0.3f)) 1f else if (wantSit > 0.5f && abs(diff) > 48f && basket < 0.5f) 0.35f else wantSit
        lieS.target = if (!rush && wantLie > 0.5f && lieS.value < 0.2f && sitS.value < 0.7f) 0f else wantLie
        sleepS.target = if (lieS.value < 0.6f && wantLie > 0.5f) min(slpWant, 0.3f) else slpWant
        if (wantLie < 0.5f) { tuckWant = -1f } else if (tuckWant < 0f) tuckWant = if (cat && Random.nextFloat() < 0.5f) 1f else 0f
        tuck += (max(0f, tuckWant) - tuck) * min(1f, dt * 4f)
        pant = if (dog && v > 250f) min(1f, pant + dt * 0.5f) else max(0f, pant - dt * 0.16f)
        crouchS.target = max(crouch, gag.crouch); stretchS.target = stretch; tiltS.target = roll + 6f * purrK
        tailPhase += dt * wagHz * pi2
        breathT += dt * lerp(if (sleepS.value > 0.5f) 0.22f else 0.33f, 2.2f, pant * 0.6f); breath = sin(breathT * pi2)

        // --- моргание и взгляд
        nextBlink -= dt
        if (nextBlink <= 0f && blinkT < 0f) { blinkT = 0f; nextBlink = if (Random.nextFloat() < 0.15f) 0.3f else 2f + Random.nextFloat() * 4f; slowBlink = cat && Random.nextFloat() < 0.3f }      // кошка медленно моргает тем, кому доверяет
        var blink = 0f
        if (blinkT >= 0f) { blinkT += dt * (if (slowBlink) 0.16f else 1f); blink = if (blinkT < 0.07f) blinkT / 0.07f else if (blinkT < 0.2f) 1f - (blinkT - 0.07f) / 0.13f else { blinkT = -1f; 0f } }
        val closed = when (mood) { "content" -> 1f; "sleepy" -> 0.5f; "sad" -> 0.2f; "annoyed" -> 0.35f; else -> 0f }
        eyeOpen.target = 1f - max(max(blink, closed), max(max(lid, eyesOverride), max(sleepS.value, purrK)))
        nextGlance -= dt
        if (nextGlance <= 0f) { glanceX = Random.nextFloat() * 1.4f - 0.7f; glanceY = Random.nextFloat() * 0.7f - 0.35f; nextGlance = 2f + Random.nextFloat() * 4f }
        val lt = lookTarget
        val lx = if (lt != null) ((lt[0] - 200f) / 150f).coerceIn(-1f, 1f) else (lookX + glanceX * (1f - abs(lookX))).coerceIn(-1f, 1f)
        val ly = if (lt != null) ((lt[1] - 190f) / 150f).coerceIn(-1f, 1f) else (lookY + glanceY * (1f - abs(lookY))).coerceIn(-1f, 1f)
        pupilX.target = lx; pupilY.target = ly
        val ha = turn * PI.toFloat() / 180f
        // голова поворачивается за взглядом; в профиль чуть развёрнута к зрителю; при развороте опережает тело
        val toViewer = 26f * cos(ha) * ((sin(ha) + 0.5f) / 0.5f).coerceIn(0f, 1f)
        headYaw.target = ((-lx * 34f * sin(ha) + toViewer) * (1f - sleepS.value) + (diff * 0.5f).coerceIn(-45f, 45f) + headTurn) * (1f - pawUp * 0.5f)
        headPitch.target = ly * 14f + pitch + (when (mood) { "sad" -> 11f; "sleepy" -> 7f; else -> 0f })

        // --- пасть и язычок
        if (mood == "excited") { mo = max(mo, 0.5f + 0.1f * sin(time * pi2 * 3f)); tg = max(tg, 0.55f) }
        if (mood == "happy") mo = max(mo, 0.35f)
        if (pant > 0.05f && slpWant < 0.5f) { mo = max(mo, pant * (0.55f + 0.14f * sin(time * pi2 * 3.2f))); tg = max(tg, 0.9f * pant) }
        if (mood == "surprised") mo = max(mo, 0.22f)
        mouthOpen += (mo - mouthOpen) * min(1f, dt * 14f); tongue += (tg - tongue) * min(1f, dt * 14f)

        // --- уши: назад, когда грустит, мурчит, спит и на бегу; живые подёргивания
        val earBase = when (mood) { "sad" -> 30f; "content" -> 14f; "annoyed" -> 30f; "surprised", "curious" -> -10f; "sleepy" -> 18f; else -> 0f } +
            16f * purrK + 18f * sleepS.value + ear + min(22f, v * 0.035f) + abs(turnV) * 0.02f
        earL.target = earBase; earR.target = earBase
        nextFlick -= dt
        if (nextFlick <= 0f) { flick(Random.nextBoolean()); nextFlick = 6f + Random.nextFloat() * 10f }

        // --- сердечки
        if (purrK > 0.3f) { nextHeart -= dt; if (nextHeart <= 0f) { spawnHeart(); nextHeart = 0.7f + Random.nextFloat() * 0.6f } }
        val hi = hearts.iterator()
        while (hi.hasNext()) { val h = hi.next(); h[3] += dt; h[0] += (h[2] + 14f * sin(h[3] * 5f)) * dt; h[1] -= 55f * dt; if (h[3] > h[4]) hi.remove() }

        bowS.target = max(bow, gag.bow); handS.target = hand
        hangS.target = hang
        climbV += ((lift + gag.lift - lastLift) / max(dt, 0.001f) - climbV) * min(1f, dt * 14f); lastLift = lift + gag.lift
        // --- рисованные вставки
        basketS.target = basket; awayS.target = away; basketS.update(dt); awayS.update(dt)
        if (prop != propShown && propS.value < 0.05f) { propShown = prop }
        propS.target = if (prop != "" && prop == propShown) 1f else 0f; propS.update(dt)
        nextSmoke -= dt
        if (propShown == "keys" && keyHeat > 0.95f && nextSmoke <= 0f && marks.size < 14) { nextSmoke = 0.16f; marks += Mark("smoke", 200f + Random.nextFloat() * 90f - 45f, 366f, Random.nextFloat() * 16f - 8f, 0.9f) }
        val mi = marks.iterator()
        while (mi.hasNext()) { val m = mi.next(); m.t += dt; m.x += m.vx * dt; if (m.t > m.life) mi.remove() }
        nextPuff -= dt; nextNote -= dt
        if (paceV > 170f && shadow > 0.5f && walkS.value > 0.6f && nextPuff <= 0f) {   // пыль из-под лап на бегу
            nextPuff = 0.13f + Random.nextFloat() * 0.06f
            if (marks.size < 14) marks += Mark("puff", 200f - 50f * cos(ha), 388f - Random.nextFloat() * 5f, -paceV * 0.55f * cos(ha), 0.45f)
        }
        if (mood == "happy" && nextNote <= 0f) { nextNote = 7f + Random.nextFloat() * 9f; mark("note") }
        for (q in springs) q.update(dt)
    }
    private var swirlK = 0f

    private val springs = listOf(grooveS, dipS, blanketS, curlS, rollS, earL, earR, headYaw, headPitch, sitS, lieS, sleepS, walkS, crouchS, stretchS, tiltS, bowS, handS, hangS, eyeOpen, pupilX, pupilY)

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
    private var rolled = false; private var rc = 1f; private var rs = 0f     // перекатился на бок или на спину
    private val up0 get() = lift / size + gag.lift + napUp
    /** Спящий клубком и на спине свешивает ушки ниже земли — чуть приподнят, чтобы их не срезало краем окошка. */
    private val napUp get() = 9f * sleepS.value.coerceIn(0f, 1f) * lieS.value.coerceIn(0f, 1f) * max(curlS.value.coerceIn(0f, 1f), smooth((abs(rollS.value) - 90f) / 60f))
    private fun proj(lx: Float, ly: Float, lz: Float) {
        var y = ly; var z = lz
        if (rolled) { val d = ly + 34f; y = -34f + d * rc - lz * rs; z = d * rs + lz * rc }
        val wx = lx * hc - z * hs
        val wz = lx * hs + z * hc
        sx = 200f + wx - y * figTilt * 0.0175f; sy = 392f - up0 + y * ct + wz * st; sd = wz * ct - y * st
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
    private val headStage = Stage()
    /** Мех головы: тот же общий свет, хотя сама голова рисуется в своём масштабе. */
    private fun headFur(c: RigCanvas, polys: List<FloatArray>, x: Float, y: Float, k: Float) =
        c.fillShapes(polys, x + (lightX - x) / k, y + (lightY - y) / k, lightR / k, 0.08f, palette.furLight, palette.furShade)
    /** Пятно с мягким краем: цвет [argb] плавно сходит на нет к радиусу [r]. */
    private fun glow(c: RigCanvas, poly: FloatArray, x: Float, y: Float, r: Float, hold: Float, argb: Int) =
        c.fillShapes(listOf(poly), x, y, r, hold, argb, argb and 0xFFFFFF)

    fun draw(c0: RigCanvas, alpha: Float = 1f) {
        val aw = awayS.value.coerceIn(0f, 1f); if (aw > 0.985f) return
        val c = if (aw > 0.005f) outer.set(c0, 200f, 392f, 1f - aw, 1f - aw, 0f, 0f) else c0
        val b = basketS.value
        if (b > 0.02f) {
            val k = b.coerceIn(0f, 1.2f); val wide = 1f + (1f - k) * 0.5f
            nest.set(c, 200f, 392f, min(1f, k * 1.05f) * (if (k < 0.8f) 1f else wide), k, 0f, 0f)
            // внутри чуть меньше и стоит на подушке; спит — голова лежит у самого края, чтобы видно было мордочку
            val up = smooth(lift / 80f); val l = lieS.value.coerceIn(0f, 1f); val q = 0.84f + 0.16f * up
            Basket.back(nest); nest.pushClip(Basket.OPEN); val u = min(1f, k); show(inside.set(c, 200f, 392f, q * u, q * u, 0f, (-13f - 47f * l) * (1f - up) * u), alpha); nest.popClip(); Basket.front(nest)
        } else show(c, alpha)
    }
    private val outer = Stage(); private val nest = Stage(); private val inside = Stage()

    private val aged = Stage()
    /** Малыш меньше целиком; спрятавшийся опущен за край, ниже земли его не видно. */
    private fun show(cx: RigCanvas, alpha: Float) {
        val hid = sink > 0.5f
        if (hid) cx.pushClip(floatArrayOf(-300f, 393f, -300f, -500f, 700f, -500f, 700f, 393f))
        body(if (hid || grow < 0.999f) aged.set(cx, 200f, 392f, size, size, 0f, sink) else cx, alpha)
        if (hid) cx.popClip()
    }
    private fun body(c0: RigCanvas, alpha: Float) {
        val k = propS.value.coerceIn(0f, 1.1f)
        if (k > 0.03f && propShown == "umbrella") Things.umbrella(c0, k, time, false)
        if (k > 0.03f && propShown == "tub") {
            Things.tubBack(c0, k); c0.pushClip(Things.OPEN); paint(inside.set(c0, 200f, 392f, 0.96f, 0.96f, 0f, -12f), alpha); c0.popClip(); Things.tubFront(c0, k, amount, time); return
        }
        if (!gag.on) { paint(c0, alpha); toys(c0); return }
        gag.headDir = cos(turn * PI.toFloat() / 180f)
        gag.paw = if (pet == "fox") palette.sock or (0xFF shl 24) else palette.cream or (0xFF shl 24); gag.line = palette.line or (0xFF shl 24)
        gag.peek = if (cat) 40f else if (dog) 58f else 60f
        gag.draw(c0, palette.furLight or (0xFF shl 24)) { paint(it, alpha) }
    }

    /** Попкорн, клавиатура и лапки на ней — поверх питомца. */
    private fun toys(c: RigCanvas) {
        val k = propS.value.coerceIn(0f, 1.15f); if (k < 0.03f) return
        if (propShown == "popcorn") {
            val x = 200f + (if (hc >= 0f) 104f else -104f); Toys.popcorn(c, x, k)
            if (munchT in 0f..0.45f) { val u = munchT / 0.45f; Toys.kernel(c, lerp(x, gag.noseX, u), lerp(330f, gag.noseY + 14f, u) - 4f * 40f * u * (1f - u)) }
        } else if (propShown == "bowl") Things.bowl(c, k, amount, pet)
        else if (propShown == "umbrella") Things.umbrella(c, k, time, true)
        else if (propShown == "battery" || propShown == "charge") Things.battery(c, k, amount, propShown == "charge", 200f + (if (hc >= 0f) 104f else -104f), time)
        else if (propShown == "book" || propShown == "pad") {
            if (propShown == "book") Things.book(c, k, pageT / 0.7f) else Things.pad(c, k, time, if (mood == "excited") 1f else 0.3f)
            val o = withAlpha(palette.line, 1f); val f = withAlpha(if (pet == "fox") palette.sock else palette.cream, 1f)
            for (q in -1..1 step 2) { val x = 200f + q * (if (propShown == "book") 63f else 53f) * k; val y = if (propShown == "book") 382f else 384f; c.fillPolygon(ellipse(x, y, 13f + LW, 11f + LW, 22), o); c.fillPolygon(ellipse(x, y, 13f, 11f, 22), f) }
        } else if (propShown == "keys") {
            Toys.keyboard(c, k, if (keyT < 0.13f) keyDown else -1)
            val fur = if (pet == "fox") palette.sock else palette.cream; val o = withAlpha(palette.line, 1f)
            for (q in -1..1 step 2) {   // лапки: одна бьёт, другая уже наготове
                val hit = if (q.toFloat() == keySide) 1f - smooth((keyT - 0.09f) / 0.14f) else 0f; val rest = smooth((keyT - 0.9f) / 0.4f)
                val x = 200f + q * (if (q.toFloat() == keySide && keyDown >= 0) lerp(33f, abs(keyDown % 9 - 4) * 17f, hit) else 33f); val y = lerp(364f - 9f * (1f - rest), 382f, max(hit, rest * 0.8f)); val jx = 200f + q * 25f; val jy = 336f
                if (k > 0.6f) { c.fillShapes(listOf(capsule(jx, jy, 12.5f + LW, x, y, 11.5f + LW), ellipse(x, y + 1f, 16f + LW, 12f + LW, 24)), 0f, 0f, 0f, 0f, 0, o)
                    c.fillShapes(listOf(capsule(jx, jy - 3f, 12.5f, x, y, 11.5f)), jx, jy - 4f, 40f, 0.2f, withAlpha(if (pet == "fox") palette.furLight else palette.fur, 1f), withAlpha(if (pet == "fox") palette.sock else palette.fur, 1f))
                    c.fillPolygon(ellipse(x, y + 1f, 16f, 12f, 24), withAlpha(fur, 1f)) }
            }
        }
    }

    private fun paint(c0: RigCanvas, alpha: Float) {
        val h = turn * PI.toFloat() / 180f
        hc = cos(h); hs = sin(h)
        val pal = palette
        val sitV = sitS.value.coerceIn(0f, 1f)
        val lieV = lieS.value.coerceIn(0f, 1f)
        val slp = sleepS.value.coerceIn(0f, 1f)
        val crl = slp * curlS.value.coerceIn(0f, 1f)          // клубком
        val ra = rollS.value * lieV; val rw = smooth(abs(ra) / 50f); val onBack = smooth((abs(ra) - 90f) / 60f)
        val loaf = slp * (1f - curlS.value.coerceIn(0f, 1f)) * (1f - rw)
        val twitch = rw * smooth(dream) * sin(time * 11f) * smooth(sin(time * 1.7f) * 3f)     // бежит во сне
        rolled = false; rc = cos(ra * PI.toFloat() / 180f); rs = sin(ra * PI.toFloat() / 180f)
        val wv = walkS.value.coerceIn(0f, 1f) * (1f - sitV) * (1f - lieV)
        val cr = crouchS.value.coerceIn(0f, 1.1f); val sr = stretchS.value.coerceIn(0f, 1f); val hg = hangS.value.coerceIn(0f, 1f)
        val b = Build.of(pet, grow); val HS = b.head
        val gl = gait.gallop * wv; val tr = gait.trot * wv; val wk0 = (1f - gait.gallop - gait.trot).coerceIn(0f, 1f) * wv
        val br = breath * (0.9f + purrK * 0.5f)
        val buzz = sin(time * 2f * PI.toFloat() * 23f) * 0.22f * purrK
        // тело покачивается дважды за такт; на галопе — раз: то таз ниже, то грудь, спина складывается и распрямляется
        val bob = -1.6f * gait.wave(0.1f, 2) * wk0 - (if (dog) 5.5f else 3f) * gait.wave(0.02f, 2) * tr
        val pitchG = 7f * gait.wave(0.2f) * gl; val flex = gait.wave(0.97f) * gl * b.spine
        val fall = (climbV / 420f).coerceIn(-1f, 1f) * sr      // в прыжке: вверх — нос вверх, вниз — тянется передними к земле
        val shake = if (shakeT >= 0f) sin(shakeT * 2f * PI.toFloat() * 5.5f) * (1f - shakeT / 0.8f) else 0f     // отряхивается: волна идёт от головы к хвосту
        val idle = (1f - wv) * (1f - sitV) * (1f - lieV)

        // --- скелет
        val hip = P(pose(-b.half, -24f, -b.half + 2f), pose(-b.rump, -b.hipR - 5f, -b.hipR - 2f) + bob + pitchG + cr * 20f, 3f * sin(time * 0.7f) * idle + 2.5f * gait.wave(0.3f) * wk0 - 4f * shake)
        val chest = P(pose(b.half - 6f, 12f, b.half - 10f), pose(-b.withers, -b.withers - 5f, -b.chestR - 3f) + bob - pitchG * 1.1f + cr * 23f - br * 0.4f + buzz, 4f * shake)
        hip.x += 15f * flex; hip.y += 3f * flex; chest.x -= 4f * flex
        chest.y -= 11f * fall; hip.y += 9f * fall
        // потягивается: грудь к земле, передние лапы далеко вперёд, таз остаётся наверху
        val bw = bowS.value.coerceIn(0f, 1f) * (1f - sitV) * (1f - lieV); val face = if (hc >= 0f) 1f else -1f
        if (dog) hip.z += 3.5f * wag * sin(tailPhase + 0.6f) * (1f - lieV) * (1f - wv)      // виляет — ходит весь зад
        chest.y = lerp(chest.y, -b.chestR - 9f, bw); chest.x += 2f * bw; hip.x -= 3f * bw
        // голова держится ровно, хотя тело качается; у собаки чуть кивает в такт
        val neckY = pose(if (cat) -43f else if (dog) -49f else -51f, if (cat) -47f else -53f, if (cat) -36f else -40f)
        val headC = P(chest.x + pose(if (dog) 27f else 29f, 12f, 22f), chest.y + neckY - (bob - pitchG * 1.1f) * 0.65f + b.nod * 3f * gait.wave(0.35f, 2) * wk0 - br * 0.3f, 0f)
        headC.x += cr * 9f + gl * 8f; headC.y += cr * 15f + gl * 13f + tr * (if (pet == "fox") 7f else 2f) + bw * 12f; headC.x += bw * 10f; headC.y += 8f * fall
        val dp = dipS.value.coerceIn(0f, 1f); headC.y += 34f * dp; headC.x += 12f * dp; chest.y += 7f * dp
        val gv = grooveS.value; if (gv > 0.01f) { val o = abs(sin(beatT * 2f * PI.toFloat() * 0.95f)); headC.y += 6f * gv * o; chest.y += 3.5f * gv * o; hip.z += 4f * gv * sin(beatT * 2f * PI.toFloat() * 0.95f) }
        // клубком: спина дугой, голова ложится на лапы к хвосту
        hip.z += 7f * crl * face; chest.z -= 5f * crl * face; chest.x -= 6f * crl; hip.x += 8f * crl
        headC.x = lerp(headC.x, 32f, crl); headC.y = lerp(headC.y, -HS * 46f, crl); headC.z = lerp(headC.z, 28f * face, crl); headC.y += 9f * scratchK; headC.z += 5f * scratchK * face
        headC.x = lerp(headC.x, chest.x + 34f, loaf); headC.y = lerp(headC.y, -HS * 56f, loaf)       // подбородок на лапах
        val headR = 60f
        if (rw > 0.001f) { headC.x = lerp(headC.x, chest.x + 42f, rw); headC.y = lerp(headC.y, -34f - (12f + 8f * onBack) * rc, rw); headC.z = lerp(headC.z, 14f * rs, rw) }
        if (hg > 0.001f) {   // висит за шкирку: корпус вниз, голова чуть опущена
            chest.x = lerp(chest.x, 6f, hg); chest.y = lerp(chest.y, -100f, hg); hip.x = lerp(hip.x, 0f, hg); hip.y = lerp(hip.y, -56f, hg); hip.z *= 1f - hg
            headC.x = lerp(headC.x, 18f, hg); headC.y = lerp(headC.y, -148f, hg)
            val sw = -headTilt * 1.1f * hg; hip.x += sw * hc; hip.z -= sw * hs; chest.x += sw * 0.25f * hc; chest.z -= sw * 0.25f * hs
        }

        for (q in parts) q.reset()
        val P2 = PI.toFloat()

        // --- тень
        proj(0f, 0f, 0f)
        val shW = 62f + 16f * lieV + abs(hc) * 34f
        val shK = (1f - up0 / 260f).coerceIn(0.4f, 1f)
        for (q in 0 until 7) c0.fillPolygon(ellipse(sx - 4f, sy + up0, shW * shK * (1.04f - q * 0.07f), 15f * shK * (1.04f - q * 0.09f), 28), withAlpha(0x2A1A10, alpha * 0.036f * shadowV * gag.shadow * (1f - basketS.value.coerceIn(0f, 1f))))

        val c = c0
        rolled = rw > 0.001f

        // --- тело: таз — талия — грудная клетка — шея; линия спины ровная, живот подтянут
        proj(hip); val hipD = sd; val hipX = sx; val hipY = sy
        proj(chest); val chX = sx; val chY = sy; val chD = sd
        val hipR = b.hipR + pose(0f, 3f, 1f) + br * 0.4f
        val chR = b.chestR + br * 0.8f
        val waR = b.waistR + pose(0f, 3f, 3f) + br * 0.6f
        val body = parts[BODY]
        body.depth = (hipD + chD) / 2f
        val arch = 9f * flex + (if (cat) 5f else 2f) * lieV + 3f * sitV - 7f * bw + 6f * crl
        proj((hip.x + chest.x) / 2f, (hip.y - hipR + chest.y - chR) / 2f - arch + waR, (hip.z + chest.z) / 2f - 6f * crl * face); val waX = sx; val waY = sy
        val nkX = lerp(chest.x, headC.x, 0.72f); val nkY = lerp(chest.y - chR * 0.35f, headC.y, 0.72f)
        proj(chest.x + 4f, chest.y - chR * 0.30f, chest.z); val n0x = sx; val n0y = sy
        proj(nkX - 3f, nkY, lerp(chest.z, headC.z, 0.72f))
        // рёбра и бока — бочонком: спереди и сзади тело той же полноты, что и сбоку, стоя и сидя
        val wZ = (hip.z + chest.z) / 2f - 6f * crl * face; val wX = (hip.x + chest.x) / 2f; val wY = (hip.y - hipR + chest.y - chR) / 2f - arch + waR
        for (q in floatArrayOf(-1f, 1f)) { val o = q * b.barrel
            proj(wX, wY, wZ + o); val mx = sx; val my = sy
            proj(chest.x, chest.y, chest.z + o); body.fur += limb(mx, my, waR, sx, sy, chR)
            proj(hip.x, hip.y, hip.z + o); body.fur += limb(sx, sy, hipR, mx, my, waR) }
        body.fur += limb(n0x, n0y, chR * 0.86f, sx, sy, chR * (if (cat) 0.70f else 0.66f))
        val bd = body.depth

        // --- хвост: цепочка позвонков постоянной длины; направление задаёт поза, волна бежит от корня к кончику
        val tail = parts[T]
        val tailN = 24
        val tcx = FloatArray(tailN); val tcy = FloatArray(tailN); val tcr = FloatArray(tailN)
        var tailDepth = 0f
        val tailL = if (cat) 100f else if (dog) 56f else 98f
        val rad0 = PI.toFloat() / 180f
        var tx0 = hip.x - hipR * lerp(0.80f, 0.55f, sitV); var ty0 = hip.y - hipR * pose(0.52f, -0.35f, 0.05f); var tz0 = hip.z
        if (hg > 0f) { tx0 = lerp(tx0, hip.x - hipR * 0.75f, hg); ty0 = lerp(ty0, hip.y + 8f, hg) }
        val low = max(cr, gl * 0.7f)       // крадётся или мчится — хвост вытянут назад
        for (i in 0 until tailN) {
            val t = i / (tailN - 1f)
            val r = if (cat) lerp(8.5f, 6.8f, t) else if (dog) (if (t < 0.5f) lerp(8f, 12f, smooth(t / 0.5f)) else lerp(12f, 5f, ((t - 0.5f) / 0.5f).let { it * it })) else if (t < 0.6f) lerp(9f, 22.5f, smooth(t / 0.6f)) else lerp(22.5f, 4f, ((t - 0.6f) / 0.4f).let { it * it })
            // вверх-вниз (0 — назад, 90 — вверх) и вбок (0 — назад, 90 — в сторону, 180 — вперёд)
            var up1: Float; var side1: Float
            if (cat) { up1 = pose(lerp(18f + 80f * smooth(t / 0.6f) - 50f * smooth((t - 0.75f) / 0.25f), 2f + 14f * smooth((t - 0.7f) / 0.3f), low), 0f, 0f); side1 = pose(0f, 35f + 135f * t, 20f + 95f * t) }
            else if (dog) { up1 = pose(lerp(38f + 92f * t, 14f + 20f * t, gl * 0.6f), 6f, 4f); side1 = pose(0f, 12f + 30f * t, 10f + 30f * t) }
            else { up1 = pose(lerp(-34f + 40f * t, 4f - 6f * t, max(low, tr * 0.75f)), 0f, 0f); side1 = pose(0f, 30f + 128f * t, 20f + 70f * t) }
            side1 = lerp(side1, (28f + 168f * t) * face, crl); up1 = lerp(up1, 0f, crl)
            up1 = lerp(up1, -78f + 18f * t, hg); side1 *= 1f - hg
            val swing = sin(tailPhase - t * 2.6f) * (5f + (if (dog) 46f else if (cat) 13f else 20f) * wag) * (0.35f + 0.65f * t) * (1f - slp * 0.85f) + (turnV * 0.12f).coerceIn(-38f, 38f) * t + 12f * twitch * t + 26f * shake * t
            side1 += swing * (if (cat) lerp(1f, 0.6f, sitV) else 1f); if (cat && idle > 0.3f) up1 += 7f * sin(time * 1.9f - t * 3f) * t
            if (i > 0) { val step = tailL / (tailN - 1); val cu = cos(up1 * rad0); tx0 -= cu * cos(side1 * rad0) * step; tz0 += cu * sin(side1 * rad0) * step; ty0 -= sin(up1 * rad0) * step }
            ty0 = min(ty0, -r * 0.92f)                         // лежит на земле, а не проваливается
            proj(tx0, ty0, tz0)
            tcx[i] = sx; tcy[i] = sy; tcr[i] = r
            tail.fur += oval(sx, sy, r)
            tailDepth += sd / tailN
        }
        tail.depth = tailDepth + 45f * crl      // во сне укрывается хвостом
        tail.crease = ((tail.depth - bd) / 14f).coerceIn(0f, 1f)
        tail.paint = if (cat) { cc ->   // полосатый хвост с тёмным кончиком
            for (i in 0 until tailN) { val t = i / (tailN - 1f); val k = if (t > 0.86f) 1f else smooth((sin(t * 34f) - 0.25f) / 0.5f) * smooth((t - 0.12f) / 0.1f)
                if (k > 0.03f) cc.fillPolygon(ellipse(tcx[i], tcy[i], tcr[i] + 0.1f, tcr[i] + 0.1f, 20), withAlpha(pal.mark, 0.75f * k)) }
        } else { cc ->
            val m = (tailN * 0.8f).toInt(); val from = (tailN * (if (dog) 0.62f else 0.45f)).toInt()
            val r = max(sqrt((tcx[m] - tcx[from]) * (tcx[m] - tcx[from]) + (tcy[m] - tcy[from]) * (tcy[m] - tcy[from])), 24f) + 4f
            val white = (from until tailN).map { ellipse(tcx[it], tcy[it], tcr[it] + 0.2f, tcr[it] + 0.2f, 32) }
            cc.fillShapes(white, tcx[m], tcy[m], r, 0.62f, mix(pal.cream, 0xFFFFFF, 0.4f), pal.cream and 0xFFFFFF)
        }

        if (noTail) { tail.fur.clear(); tail.paint = null }

        // --- лапы: каждая кость своей длины, гнутся только суставы
        var bibDepth = bd
        val L = b.limb
        for (leg in 0 until 4) {
            val front = leg < 2
            val side = if (leg % 2 == 0) 1f else -1f
            gait.foot(leg, wv)
            val gx = gait.fx; val gy = gait.fy; val fold = gait.fold; val push = gait.push; val load = gait.load
            val root = if (front) chest else hip
            val jx = root.x + (if (front) 3f else 1f); val jy = root.y + (if (front) 5f - b.blade * (load * 5f + cr * 4f) else 2f); val jz = root.z + side * (if (front) b.chestR * 0.52f else b.hipR * pose(0.50f, 0.64f, 0.70f))
            // где стоит лапа
            var px = if (front) pose(chest.x + 6f, chest.x + 13f, chest.x + (if (dog) 62f else 56f)) else pose(hip.x - 5f, hip.x + 33f, hip.x + 31f)
            if (front) px = lerp(px, chest.x + 60f, bw)
            var py = 0f
            val wide = pose(lerp(if (front) 13f else 14f, b.track, wv), if (front) (if (cat) 8f else if (dog) 14f else 9.5f) else (if (dog) 31f else 25f), if (front) 15f else 27f)
            var pz = side * wide + (if (front) chest.z else hip.z) * (0.4f + 0.6f * hg)
            px += gx; py -= gy
            // углы: запястье (0 — над лапой, −90 — предплечье лежит) и пятка (0 — над пальцами, 90 — стоит на пятке)
            var bend = if (front) pose(-6f, -4f, -84f) else pose(20f, 84f, 84f)
            if (front) { bend = lerp(bend, -78f, bw); bend += 78f * fold - 14f * push } else bend += 34f * fold + 26f * push - 8f * load
            if (cat && lieV > 0.01f && front) { val tuck = max(loaf * 0.9f, tuck * lieV * 0.95f); px = lerp(px, chest.x + 34f, tuck) }       // буханка: лапки под грудью
            // прыжок: передние вперёд, задние вытянуты назад; перед землёй передние тянутся вниз
            if (sr > 0.001f) { val dn = (-fall).coerceIn(0f, 1f); val s1 = sr.coerceIn(0f, 1f)
                if (front) { px = lerp(px, chest.x + lerp(56f, 34f, dn), s1); py = lerp(py, chest.y + lerp(34f, 66f, dn), s1); bend = lerp(bend, 30f, s1) }
                else { px = lerp(px, hip.x + lerp(-54f, 14f, dn), s1); py = lerp(py, hip.y + lerp(50f, 44f, dn), s1); bend = lerp(bend, 58f, s1) } }
            if (hg > 0.001f) { val w = 3f * sin(time * 2.1f + leg * 1.7f)      // висит — лапки расслаблены
                if (front) { px = lerp(px, chest.x + 22f + w, hg); py = lerp(py, chest.y + 56f, hg); bend = lerp(bend, 40f, hg) } else { px = lerp(px, hip.x + 24f - w, hg); py = lerp(py, hip.y + 52f, hg); bend = lerp(bend, 50f, hg) } }
            if (rw > 0.001f) {   // на боку лапы вытянуты, на спине — расслабленно торчат вверх
                val w = twitch * (if ((front && side > 0) || (!front && side < 0)) 1f else -1f)
                px = lerp(px, (if (front) lerp(chest.x + 46f, chest.x + 14f, onBack) else lerp(hip.x - 22f, hip.x - 2f, onBack)) + 9f * w, rw); py = lerp(py, (if (front) lerp(8f, 20f, onBack) else lerp(10f, 18f, onBack)) + 3f * w, rw)
                bend = lerp(bend, if (front) 46f * onBack else 40f, rw)
            }
            if (front && stepT >= 0f && side == stepSide) { val s1 = sin(PI.toFloat() * stepT / 0.35f); py -= 11f * s1; bend += 60f * s1 }
            // поднятая лапа (машет, умывается, бьёт клубок) — та, что ближе к зрителю
            val near = if (hc > -0.05f) 1f else -1f
            val raised = if (front && side == near) pawUp else 0f
            if (raised > 0.01f) { px = lerp(px, pawX, raised); py = lerp(py, pawY + (if (sitV > 0.5f) 0f else 14f), raised); pz = lerp(pz, side * pawZ, raised) }
            val sc = if (!front && side == near) scratchK else 0f
            if (sc > 0.01f) { val o = sin(scratchT * 2f * PI.toFloat() * 6f)
                px = lerp(px, headC.x - 13f + 3f * o, sc); py = lerp(py, headC.y + 27f + 7f * o, sc); pz = lerp(pz, headC.z + side * (HS * 47f), sc) }
            val reach = max(raised, sc)
            var wx: Float; var wy: Float; var wz: Float
            val a0 = bend * rad0; val l3 = if (front) b.wrist else b.hock; val l1 = if (front) b.arm else b.thigh; val l2 = if (front) b.fore else b.shank
            wx = px + sin(a0) * l3 * (if (front) 1f else -1f); wy = py - cos(a0) * l3; wz = pz
            if (reach > 0.01f) {      // поднятая лапка продолжает предплечье
                val dx = px - jx; val dy = py - jy; val dl = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                wx = lerp(wx, px - dx / dl * l3 * (if (front) 1f else 0.9f), reach); wy = lerp(wy, py - dy / dl * l3, reach)
            }
            // нога не длиннее своих костей: если цель далеко, лапа отрывается от земли, а не растягивается
            run { val dx = wx - jx; val dy = wy - jy; val d = sqrt(dx * dx + dy * dy); val m = l1 + l2 - 0.5f; if (d > m) { val nx1 = jx + dx * m / d; val ny1 = jy + dy * m / d; px += nx1 - wx; py += ny1 - wy; wx = nx1; wy = ny1 } }
            val ik = ik2(jx, jy, wx, wy, l1, l2, if (front) 1f else -1f)
            var kx = ik[0]; var ky = min(ik[1], if (rw > 0.3f) 99f else -4f); var kz = lerp(jz, wz, 0.45f) + (if (front) 0f else side * pose(1f, 5f, 5f))
            val wk = waveK * raised
            if (wk > 0.01f) {   // локоть отведён вбок и вниз, предплечье поднято рядом с головой
                val ex0 = chest.x + 14f; val ey0 = chest.y + 6f; val ez0 = side * (b.chestR + 17f); val a = 0.36f + 0.40f * waveSwing
                kx = lerp(kx, ex0, wk); ky = lerp(ky, ey0, wk); kz = lerp(kz, ez0, wk)
                px = lerp(px, ex0 + 6f, wk); py = lerp(py, ey0 - (b.fore + b.wrist) * cos(a), wk); pz = lerp(pz, ez0 + side * (b.fore + b.wrist) * sin(a), wk)
                wx = lerp(wx, lerp(ex0, px, 0.76f), wk); wy = lerp(wy, lerp(ey0, py, 0.76f), wk); wz = lerp(wz, lerp(ez0, pz, 0.76f), wk)
            }
            proj(jx, jy, jz); val ax = sx; val ay = sy; val d0 = sd
            proj(kx, ky, kz); val bx = sx; val by = sy
            proj(wx, wy, wz); val cx1 = sx; val cy1 = sy
            // лапа: пальцы смотрят вперёд, в воздухе свисают
            val hangP = if (front) fold * 0.9f + sr * 0.5f + hg * 0.9f else fold * 0.7f + push * 0.5f + sr * 0.9f + hg * 0.9f
            proj(px, py - b.paw * 0.62f, pz); val cx2 = sx; val cy2 = sy; val d2 = sd
            proj(px + lerp(6.5f, 1.5f, max(wk, hangP.coerceIn(0f, 1f))), py - lerp(b.paw * 0.72f, b.paw * 0.35f, max(wk, hangP.coerceIn(0f, 1f))), pz); val fx2 = sx; val fy2 = sy
            val part = parts[1 + leg]
            if (front) part.soft += limb(ax, ay, 14.5f * L, bx, by, 9.8f * L) else {   // мощное бедро сужается к колену
                proj(lerp(jx, kx, 0.35f), lerp(jy, ky, 0.35f), lerp(jz, kz, 0.35f)); part.soft += limb(sx, sy, b.hipR * pose(0.80f, 0.90f, 0.94f), bx, by, pose(12f, 18f, 16f) * L)
                // сидя бок плавно сходит от груди к бедру — ни «шеи», ни шаров по бокам
                if (sitV > 0.01f) body.fur += limb(waX, waY, waR * 0.96f, sx, sy, b.hipR * lerp(0.5f, 0.88f, sitV))
            }
            val up = if (front) 9.8f * L else 11.5f * L; val an = if (front) 7.4f * L else 7f * L
            part.fur += limb(bx, by, up, cx1, cy1, an)
            part.fur += limb(cx1, cy1, an, cx2, cy2, an * 1.02f)
            part.fur += oval(fx2, fy2, b.paw * (0.92f + 0.12f * abs(hc)), b.paw * lerp(0.76f, 0.95f, wk))
            part.depth = (d0 + d2) / 2f + side * 2f + (if (reach > 0.15f) 90f else 0f)
            part.crease = max(((part.depth - bd) / 16f).coerceIn(0f, 1f), reach)
            if (front && raised <= 0.15f) bibDepth = max(bibDepth, part.depth)
            part.paint = { cc ->
                // носочек: тёмный внизу, вверх плавно переходит в мех
                val sock = listOf(capsule(bx, by, up + 0.2f, cx1, cy1, an + 0.2f), capsule(cx1, cy1, an + 0.2f, cx2, cy2, an * 1.02f + 0.2f), ellipse(fx2, fy2, b.paw * (0.92f + 0.12f * abs(hc)) + 0.2f, b.paw * lerp(0.76f, 0.95f, wk) + 0.2f, 24))
                cc.fillShapes(sock, fx2, fy2, if (pet == "fox") 50f else 26f, if (pet == "fox") 0.45f else 0.6f, pal.sock, pal.sock and 0xFFFFFF)
                if (wk > 0.3f && hs > 0.2f) {   // подушечки
                    val a = smooth((wk - 0.3f) / 0.4f); val pad = withAlpha(0xF2A0A0, a); val t = side * 0.4f * -waveSwing; val q0 = b.paw / 13.5f
                    cc.fillPolygon(ellipse(fx2, fy2 + 3f * q0, 5.6f * q0, 4.4f * q0, 16), pad)
                    for (q in -1..1) cc.fillPolygon(ellipse(fx2 + (q * 5.6f + t * 4f) * q0, fy2 - (5f + (if (q == 0) 2f else 0f)) * q0, 2.4f * q0, 2.7f * q0, 12), pad)
                }
                val toe = hs.coerceIn(0f, 1f) * (1f - raised) * (1f - hangP.coerceIn(0f, 1f))
                if (toe > 0.3f) for (q in -1..1 step 2) cc.strokePolyline(floatArrayOf(fx2 + q * 3.4f, fy2 + 2f, fx2 + q * 3.8f, fy2 + 6.4f), 1.6f, withAlpha(if (pet == "fox") 0x2A1510 else pal.line, 0.55f * toe))
            }
        }
        // лопатки: у кошки ходят вверх-вниз под шкурой, особенно когда крадётся
        if (b.blade > 0.5f && max(wv, cr) > 0.05f && rw < 0.01f && hg < 0.01f) for (leg in 0..1) { gait.foot(leg, wv); val q = if (leg == 0) 1f else -1f
            proj(chest.x - 5f, chest.y - chR * 0.62f - (3f + 5f * gait.load + 3f * cr) * max(wv, cr), chest.z + q * 9f); body.soft += oval(sx, sy, 11f, 10f) }

        // --- светлая грудка: пятно на груди, огибает её при повороте; спереди — пушится поверх плеч
        val bibPoly = FloatArray(44 * 2)
        run {
            var seen = false; var most = 0f
            for (k in 0 until 44) {
                val t = 2f * P2 * k / 44f; val ct1 = cos(t); val st1 = sin(t)
                val jag = if (st1 > 0f) 1f + 0.16f * st1 * abs(sin(t * 5.5f)) else 1f
                val yaw = ct1 * (if (cat) 0.55f else 0.72f) * jag; val pit = 0.12f + (if (cat) 0.75f else 1f) * st1 * (if (st1 > 0) 0.86f else 0.7f) * jag
                val q = chR + 1f
                proj(chest.x + cos(pit) * cos(yaw) * q, chest.y + sin(pit) * q, cos(pit) * sin(yaw) * q)
                val dd = sd - chD; var ox = sx - chX; var oy = sy - chY
                if (dd < 0f) { val l = sqrt(ox * ox + oy * oy).coerceAtLeast(0.01f); ox *= chR / l; oy *= chR / l } else { seen = true; most = max(most, dd / chR) }
                bibPoly[k * 2] = chX + ox; bibPoly[k * 2 + 1] = chY + oy
            }
            if (seen) {
                val cr0 = withAlpha(pal.cream, smooth((most - 0.12f) / 0.3f))
                body.paint = { cc -> cc.fillPolygon(bibPoly, cr0) }
                val a = smooth((hs - 0.35f) / 0.4f) * (1f - bw) * (1f - rw)
                val bib = parts[BIB]; bib.depth = bibDepth + 4f
                if (a > 0.02f) bib.paint = { cc ->
                    val m = center(bibPoly)
                    cc.fillPolygon(scale(bibPoly, m[0], m[1], 1.05f), withAlpha(pal.cream, a * 0.45f))
                    cc.fillPolygon(bibPoly, withAlpha(pal.cream, a))
                    if (dog) collar(cc, chest, chX, chY, chD, chR, a)
                }
            } else parts[BIB].depth = bibDepth + 4f
        }

        // --- голова
        val yawH = (headYaw.value + headShakeYaw + lerp(0f, 34f * face, crl)) * P2 / 180f
        val pitchH = (headPitch.value + 20f * crl + 10f * loaf + (62f * onBack - 8f) * rw) * P2 / 180f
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
        val hcv = headStage.set(c, hx, hy, HS, HS, 0f, 0f)      // мордочка нарисована крупной, здесь — в пропорции к телу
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

        fun headSpace() = HeadSpace({ a, bb, s -> headPt(a, bb, s) }, { sx }, { sy }, { sd }, { yw, pt, rx, ry -> patch(yw, pt, rx, ry) }, { yw, pt -> onHead(yw, pt) })

        val head = parts[HEAD]
        head.depth = hd + 6f; if (faceZ > 0.1f) parts[BIB].depth = min(parts[BIB].depth, head.depth - 1f)
        head.crease = 1f
        // уши всегда растут из-за головы — порядок не меняется, шва нет
        class Ear(val poly: FloatArray, val inner: FloatArray, val tx: Float, val ty: Float, val bx: Float, val by: Float, val len: Float)
        val ears = ArrayList<Ear>()
        for (sd0 in floatArrayOf(1f, -1f)) {
            val back = (if (sd0 > 0) earL else earR).value * rad      // назад
            if (dog) continue
            val tipLen = if (cat) 40f else 60f
            headPt(-4f, -headR * 0.60f, sd0 * headR * (if (cat) 0.54f else 0.45f)); val ebx = sx; val eby = sy
            headPt(-8f - tipLen * sin(back) * 0.9f, -headR * 0.70f - tipLen * cos(back), sd0 * (headR * (if (cat) 0.84f else 0.74f) + 10f * sin(back))); val tx = sx; val ty = sy
            val dirx = tx - ebx; val diry = ty - eby; val dl = max(1f, sqrt(dirx * dirx + diry * diry))
            val hw = if (cat) 18f + 6f * abs(faceZ) else 17f + 7f * abs(faceZ)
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
        // висячие ушки собачки: качаются, растут сбоку; дальнее — за головой, ближнее — поверх
        val flops = ArrayList<Pair<Shape, Float>>()
        if (dog) for (sd0 in floatArrayOf(1f, -1f)) {
            val e = (if (sd0 > 0) earL else earR)
            val flare = (16f - e.value * 0.5f - e.velocity * 0.02f + 14f * stretchS.value).coerceIn(-4f, 62f) * rad
            headPt(-6f, -headR * 0.56f, sd0 * headR * 0.74f); val rx = sx; val ry = sy
            headPt(-8f - 0.3f * e.value, -headR * 0.56f + 52f * cos(flare), sd0 * (headR * 0.86f + 52f * sin(flare)))
            val f = limb(rx, ry, 12f, sx, sy, 18.5f)
            headPt(0f, 0f, sd0 * headR); val turned = (sd - hd) / headR      // дальнее ухо сразу прячется за голову, пока не дошло до глаза
            flops += f to smooth((turned + 0.16f) / 0.07f); head.extra += f
        }
        // щёки шире лба, по бокам пушок
        for (q in floatArrayOf(1f, -1f)) {
            if (cat) { headPt(6f, 14f, q * 31f); head.fur += oval(sx, sy, 41f, 37f); continue }
            headPt(8f, 15f, q * 25f); head.fur += oval(sx, sy, 41f, 40f)
            if (dog) continue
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
        if (!cat) head.fur += Shape(2, round(tu))
        val skull = oval(hx, hy, headR)
        head.fur += skull
        headPt(headR * (if (cat) 0.72f else 0.62f), if (cat) 21f else 18f, 0f); val s0x = sx; val s0y = sy
        headPt(headR * (if (cat) 0.93f else if (dog) 1.14f else 1.08f), if (cat) 20f else if (dog) 20f else 17f, 0f)
        val snout = if (cat) limb(s0x, s0y, 19f, sx, sy, 13f) else if (dog) limb(s0x, s0y, 26f, sx, sy, 18.5f) else limb(s0x, s0y, 21f, sx, sy, 12.5f)
        head.extra += snout
        headPt(headR * (if (cat) 1.10f else if (dog) 1.40f else 1.22f), if (cat) 12f else if (dog) 7f else 9f, 0f); val nx = sx; val ny = sy
        val snoutVis = smooth((faceZ + 0.22f) / 0.24f)          // при развороте носик плавно уходит за голову
        val skullPolys = head.fur.subList(ears.size, head.fur.size).map { poly(it, 0f) }

        head.paint = { cc ->
            // --- уши: розовое внутри, тёмный кончик растворяется в мехе
            for (e in ears) {
                if (!cat) glow(cc, e.poly, e.tx, e.ty, e.len * 0.62f, 0.3f, pal.sock)
                cc.fillShapes(listOf(e.inner), e.bx, e.by, e.len, 0.25f, mix(pal.earIn, pal.cream, 0.45f), pal.earIn)
            }
            for (f in flops) flop(cc, f.first, 1f)
            // носик сзади: виден только краешек из-за головы
            gag.noseX = hx + (nx - hx) * HS; gag.noseY = hy + (ny - hy) * HS
            fun muzzle(a: Float) {
                cc.fillPolygon(poly(snout, 0f), withAlpha(pal.cream, a))
                val nw = (if (cat) 6.2f else if (dog) 10.5f else 8.2f) * (0.72f + 0.28f * max(0f, faceZ))
                if (cat) cc.fillPolygon(round(floatArrayOf(nx - nw, ny - 3.4f, nx + nw, ny - 3.4f, nx, ny + 5f)), withAlpha(0xE27F8B, a))
                else cc.fillPolygon(ellipse(nx, ny, nw, if (dog) 7.6f else 6f, 20), withAlpha(0x3A1D16, a))
                cc.fillPolygon(ellipse(nx - 2.2f, ny - 2.2f, 2.8f, 1.6f, 12), withAlpha(0xFFFFFF, a * 0.75f))
            }
            if (snoutVis < 1f) muzzle(1f)
            headFur(cc, skullPolys, hx, hy, HS)
            // мягкий блик на лбу
            glow(cc, poly(skull, 0f), hx - 20f, hy - 34f, 46f, 0f, 0x38FFFFFF)

            if (cat) {   // полоски на лбу и на щеках
                for (q in -1..1) { val o = FloatArray(12); var ok = true
                    for (i in 0 until 6) { if (onHead(q * (13f + i * 0.8f), -78f + i * (if (q == 0) 7.5f else 6f)) < 0f) ok = false; o[i * 2] = sx; o[i * 2 + 1] = sy }
                    if (ok) cc.strokePolyline(o, 5.2f, withAlpha(pal.mark, 0.7f)) }
                for (q in -1..1) { val o = FloatArray(12); var ok = true
                    for (i in 0 until 6) { if (onHead(180f + q * 15f, -62f + i * 9f) < 0.05f) ok = false; o[i * 2] = sx; o[i * 2 + 1] = sy }
                    if (ok) cc.strokePolyline(o, 5.2f, withAlpha(pal.mark, 0.6f)) }
                for (q in floatArrayOf(1f, -1f)) for (l in 0..1) { val o = FloatArray(10); var ok = true
                    for (i in 0 until 5) { if (onHead(q * (58f + i * 6f), 2f + l * 13f - i * 1.5f) < 0.02f) ok = false; o[i * 2] = sx; o[i * 2 + 1] = sy }
                    if (ok) cc.strokePolyline(o, 4f, withAlpha(pal.mark, 0.55f)) }
            }
            if (dog) for (l in 0 until 3) patch(27f, -7f, 21f + (2 - l) * 2f, 25f + (2 - l) * 2f)?.let { cc.fillPolygon(it, withAlpha(pal.mark, if (l == 2) 0.9f else 0.35f)) }   // пятно у глаза
            // --- светлая маска: щёчки и мордочка, край мягкий
            for (l in 0 until 3) {
                val g = (2 - l) * 2.2f; val a = if (l == 2) 1f else 0.38f
                val m = ArrayList<FloatArray>()
                if (cat) for (q in floatArrayOf(1f, -1f)) patch(q * 16f, 26f, 20f + g, 15f + g)?.let { m += it }
                else if (dog) { for (q in floatArrayOf(1f, -1f)) patch(q * 20f, 29f, 24f + g, 19f + g)?.let { m += it }; patch(0f, -14f, 8f + g, 40f + g)?.let { m += it } }
                else for (q in floatArrayOf(1f, -1f)) { patch(q * 33f, 27f, 27f + g, 19f + g)?.let { m += it }; patch(q * 47f, 16f, 13f + g, 15f + g)?.let { m += it } }
                patch(0f, 27f, (if (cat) 15f else 24f) + g, (if (cat) 13f else 20f) + g)?.let { m += it }
                if (m.isNotEmpty()) cc.fillShapes(m, hx, hy, 0f, 0f, withAlpha(pal.cream, a), withAlpha(pal.cream, a))
            }
            if (snoutVis > 0.01f) muzzle(snoutVis)
            // румянец
            for (q in floatArrayOf(1f, -1f)) { val n = onHead(q * 46f, 20f); val x = sx; val y = sy
                if (n > 0.05f) patch(q * 46f, 20f, 13f, 9f)?.let { glow(cc, it, x, y, 14f, 0.1f, withAlpha(0xFF6F7D, 0.5f * smooth(n * 2.5f))) } }

            // --- ротик: закрытый «ω» или открытая пасть с язычком
            if (faceZ > 0.02f) {
                val a = smooth(faceZ / 0.2f); val mo = mouthOpen
                headPt(headR * (if (cat) 1.03f else if (dog) 1.27f else 1.12f), if (cat) 20f else if (dog) 27f else 24f, 0f); val mmx = sx; val mmy = sy
                val mw = (if (dog) 11f else 8.5f) * (0.45f + 0.55f * faceZ.coerceIn(0f, 1f)); val ink = withAlpha(pal.line, a)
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

            if (cat) for (q in floatArrayOf(1f, -1f)) {   // усы
                val a = smooth((onHead(q * 38f, 24f) + 0.05f) / 0.3f)
                if (a > 0.03f) for (l in 0..2) {
                    headPt(headR * 0.80f, 19f + l * 5f, q * 30f); val ax = sx; val ay = sy
                    headPt(headR * 0.74f, 13f + l * 10f, q * 58f); val mx = sx; val my = sy
                    headPt(headR * 0.60f, 11f + l * 13f + 2f * sin(time * 2f + l), q * 84f)
                    cc.strokePolyline(floatArrayOf(ax, ay, mx, my, sx, sy), 1.5f, withAlpha(pal.line, 0.5f * a))
                }
            }
            for (f in flops) if (f.second in 0.02f..0.97f) flop(cc, f.first, f.second)      // дальнее ухо уходит за голову и глаз не закрывает
            // --- глаза: большие, влажные; при повороте головы сужаются вместе с ней
            for (q in floatArrayOf(1f, -1f)) {
                val ew0 = 13.6f; val eh0 = 18f; val ey0 = -5f; val eyw = q * 26f
                val n = onHead(eyw, ey0); val vis = smooth((n - 0.2f) / 0.3f)
                if (vis <= 0.02f) continue
                val wide = if (startleT in 0f..0.6f || mood == "surprised") 1.14f else 1f
                val open = eyeOpen.value.coerceIn(0f, 1f) * (1f - 2f * swirlK).coerceAtLeast(0f)
                val sw = 2f * swirlK - 1f
                val scr = if (q * -hs >= 0f) 1f else -1f        // с какой стороны экрана глаз
                val ew = ew0 * (0.35f + 0.65f * vis); val eh = eh0 * wide
                fun line(y0: Float, bend: Float, w: Float, k: Float = 1f, slope: Float = 0f): FloatArray {
                    val m = 11; val o = FloatArray(m * 2)
                    for (i in 0 until m) { val u = -1f + 2f * i / (m - 1); onHead(eyw + u * w, y0 + bend * (1f - u * u) * k + slope * u); o[i * 2] = sx; o[i * 2 + 1] = sy }
                    return o
                }
                val ink = withAlpha(if (cat) 0x23222C else 0x3A1D16, vis)
                // бровки: светлые пятнышки, у сердитого и грустного — чёрточки
                val brow = when (mood) { "annoyed" -> 1f; "sad" -> -1f; else -> 0f }
                val browUp = if (mood == "surprised" || mood == "curious") 6f else 0f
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
                    patch(eyw + gx * 0.5f, ey0 + gy * 0.5f, ew * 0.86f, eh * 0.86f, top)?.let { cc.fillShapes(listOf(it), ix, iy, eh * 1.25f, 0.05f, withAlpha(mix(pal.iris, 0xFFFFFF, if (cat) 0.35f else 0.22f), vis), withAlpha(if (cat) mix(pal.iris, 0x10200C, 0.55f) else 0x2A130C, vis)) }
                    patch(eyw + gx, ey0 + gy - 1f, ew * (if (cat) 0.36f else 0.46f), eh * (if (cat) 0.6f else 0.5f), top)?.let { cc.fillPolygon(it, withAlpha(0x170A06, vis)) }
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
                    val joy = mood == "happy" || mood == "excited" || purrK > 0.3f
                    cc.strokePolyline(line(if (joy) 1f else -1f, if (joy) -8f else 6f, ew), 2.7f, ink)
                }
            }
            for (f in flops) if (f.second > 0.97f) flop(cc, f.first, 1f)
            val hat = if (propShown == "tub" && amount > 0.25f && propS.value > 0.5f) "foam" else wear.head
            if (hat != "" || wear.eyes != "" || phones) {
                val sp = headSpace()
                if (hat != "foam") Wear.eyes(cc, sp, wear.eyes)
                if (hat != "") Wear.head(cc, sp, hat, time)
                if (phones && hat != "foam") Wear.phones(cc, sp, back = false)
            }
            if (mouth != "" && faceZ > 0.12f) Things.note(cc, nx, ny + 17f, mouth, time)
        }

        // --- порядок: дальнее раньше, с запасом — соседние части не перескакивают туда-сюда
        for (pass in 0 until 8) for (i in 0 until 7) {
            val a = order[i]; val b = order[i + 1]
            if (parts[a].depth > parts[b].depth + (if (a == BIB || b == BIB) 0f else 7f)) { order[i] = b; order[i + 1] = a }
        }
        // один контур вокруг всего лисёнка
        for (i in order) { val q = parts[i]; val hd1 = i == HEAD; if (q.fur.isNotEmpty()) (if (hd1) hcv else c).fillShapes((q.fur + q.soft + q.extra).map { poly(it, if (hd1) LW / HS else LW) }, 0f, 0f, 0f, 0f, pal.line, pal.line) }
        val bodyPoly = poly(body.fur[0], 0f)
        var bodyDone = false
        // шея: ось от груди к голове; шарфик — кольцо вокруг неё
        val nq = pose(0.34f, 0.30f, 0.36f); val nx0 = lerp(chest.x, headC.x, nq); val ny0 = lerp(chest.y, headC.y, nq); val nz0 = lerp(chest.z, headC.z, nq)
        fun neckwear() { if (wear.neck != "" && slp < 0.5f && hg < 0.5f) neckwear(c, wear.neck, nx0, ny0, nz0, headC.x - chest.x, headC.y - chest.y, chR * (if (cat) 0.92f else 0.90f), 1f - 0.5f * lieV, wv) }
        fun cover() { val k = blanketS.value; if (k > 0.03f) { val l = (body.fur + parts[3].fur + parts[4].fur + parts[3].soft + parts[4].soft + body.fur.take(1)).map { poly(it, 0f) }; Things.blanket(c, hull(*l.toTypedArray()), k.coerceIn(0f, 1f)) } }
        var headDone = false
        for (i in order) {
            val q = parts[i]
            if (i == HEAD) { headDone = true; if (bodyDone) { cover(); neckwear() } }
            if (i == HEAD && bodyDone) {   // мягкая тень от головы на груди
                c.pushClip(bodyPoly)      // грудная клетка
                for (l in 0 until 3) c.fillPolygon(ellipse(hx, hy + (15f + l * 3f) * HS, (60f - l * 3f) * HS, 48f * HS, 28), withAlpha(pal.line, 0.10f))
                c.popClip()
            }
            if (q.fur.isNotEmpty()) {
                if (q.crease > 0.02f) for (l in 0 until 3) {   // складка: не шире контура, поэтому за силуэт не выходит
                    val w = LW * (1f - l * 0.3f); val col = withAlpha(pal.line, 0.15f * q.crease)
                    (if (i == HEAD) hcv else c).fillShapes(q.fur.map { poly(it, if (i == HEAD) w / HS else w) }, 0f, 0f, 0f, 0f, col, col)
                    if (sitV > 0.05f && q.soft.isNotEmpty()) { val cs = withAlpha(pal.line, 0.09f * q.crease * sitV); c.fillShapes(q.soft.map { poly(it, w) }, 0f, 0f, 0f, 0f, cs, cs) }
                }
                if (i == HEAD && phones && slp < 0.5f && propShown != "tub") Wear.phones(hcv, headSpace(), back = true)?.let { cup ->      // дальняя чашка выглядывает из-за головы
                    hcv.pushClip(cup); hcv.fillShapes((q.fur + q.extra).map { poly(it, LW / HS) }, 0f, 0f, 0f, 0f, pal.line, pal.line); hcv.popClip() }
                if (i == HEAD) headFur(hcv, q.fur.map { poly(it, 0f) }, hx, hy, HS) else fur(c, (q.fur + q.soft).map { poly(it, 0f) })
            }
            q.paint?.invoke(if (i == HEAD) hcv else c)
            if (i == BODY) { bodyDone = true; if (headDone) neckwear() }
        }

        fly?.let { b ->
            val flap = 0.25f + 0.75f * abs(sin(time * 17f)); val y = b[1] + 3f * sin(time * 8f)
            for (q in -1..1 step 2) { for (l in 0..1) { val g = if (l == 0) 1.6f else 0f; val col = if (l == 0) 0xFF3B4C8A.toInt() else if (q < 0) 0xFF7FA6FF.toInt() else 0xFF9DBBFF.toInt()
                c0.fillPolygon(ellipse(b[0] + q * 7f * flap, y - 4f, 7.5f * flap + g, 8.5f + g, 16), col); c0.fillPolygon(ellipse(b[0] + q * 5f * flap, y + 5f, 5f * flap + g, 5.5f + g, 14), col) } }
            c0.fillPolygon(capsule(b[0], y - 7f, 1.6f, b[0], y + 7f, 1.2f), 0xFF2B3357.toInt())
        }
        // --- рука гладит по голове
        val hv = handS.value.coerceIn(0f, 1f)
        if (hv > 0.02f) {
            val ph = sin(time * 3.1f); val x = hx + 6f + 24f * ph; val y = hy - headR * HS * 0.98f + 5f * ph * ph - 60f * (1f - hv); val a = hv
            val sh = listOf(oval(x, y, 19f, 13f), limb(x + 10f, y - 3f, 11f, x + 34f, y - 30f, 12f),
                limb(x - 8f, y - 3f, 7f, x - 27f, y + 5f, 6f), limb(x - 7f, y + 3f, 7f, x - 23f, y + 13f, 6f), limb(x - 1f, y + 6f, 7f, x - 13f, y + 18f, 6f), limb(x + 9f, y + 6f, 6.5f, x + 3f, y + 19f, 5.5f))
            c.fillShapes(sh.map { poly(it, LW) }, 0f, 0f, 0f, 0f, 0, withAlpha(0x8A5A44, a))
            c.fillShapes(sh.map { poly(it, 0f) }, x - 8f, y - 12f, 60f, 0.1f, withAlpha(0xFFE9D6, a), withAlpha(0xF3B892, a))
            for (k in 0..2) c.strokePolyline(floatArrayOf(x - 12f + k * 7f, y + 2f + k * 3f, x - 20f + k * 8f, y + 8f + k * 4f), 1.4f, withAlpha(0x8A5A44, 0.45f * a))
            c.fillShapes(listOf(capsule(x + 27f, y - 22f, 14.5f, x + 38f, y - 35f, 15.5f)), 0f, 0f, 0f, 0f, 0, withAlpha(0x4F86C6, a))
        }
        for (h1 in hearts) {
            val u = h1[3] / h1[4]
            val al = (if (u < 0.2f) u / 0.2f else 1f - smooth((u - 0.4f) / 0.6f)) * 255
            c.fillPolygon(heart(hx + h1[0] * HS, hy + h1[1] * HS, 8f + 5f * smooth(u * 3f)), (al.toInt().coerceIn(0, 255) shl 24) or 0xFF6F91)
        }
        if (stars > 0.03f) for (i in 0 until 3) {
            val a1 = time * 3.6f + i * 2f * PI.toFloat() / 3f
            val r1 = 10f * (0.75f + 0.25f * sin(a1)); val p1 = FloatArray(20)
            for (k in 0 until 10) { val t = -PI.toFloat() / 2f + k * PI.toFloat() / 5f + time * 2f; val rr = if (k % 2 == 0) r1 else r1 * 0.45f
                p1[k * 2] = hx + cos(a1) * 60f + cos(t) * rr; p1[k * 2 + 1] = hy - 50f + sin(a1) * 17f + sin(t) * rr }
            val a8 = (stars * 255).toInt().coerceIn(0, 255) shl 24
            c.fillPolygon(grow(p1, 1.8f), a8 or 0xB8781A); c.fillPolygon(p1, a8 or 0xFFD54A)
        }
        // --- сопелка у носа
        if (bubble > 0.05f || popT >= 0f) {
            headPt(headR * (if (cat) 1.06f else 1.24f), headR * 0.36f, headR * 0.10f); val seen = sd - hd + 30f; val x = hx + (sx - hx) * HS + 3f; val y = hy + (sy - hy) * HS + 2f
            if (seen > 0f && popT < 0f) {
                val r = (5f + 8f * (0.5f + 0.5f * breath)) * bubble
                c.fillPolygon(ellipse(x + r * 0.7f, y + r * 0.2f, r + 1.4f, r + 1.4f, 24), withAlpha(0x5B8FB8, 0.75f)); c.fillPolygon(ellipse(x + r * 0.7f, y + r * 0.2f, r, r, 24), withAlpha(0xCDEBFF, 0.8f))
                c.fillPolygon(ellipse(x + r * 0.4f, y - r * 0.2f, r * 0.26f, r * 0.2f, 12), withAlpha(0xFFFFFF, 0.95f))
            } else if (popT >= 0f) for (k in 0 until 7) { val a = k * 0.9f; val r = 9f + 40f * popT
                c.strokePolyline(floatArrayOf(x + 6f + cos(a) * r, y + sin(a) * r, x + 6f + cos(a) * (r + 5f), y + sin(a) * (r + 5f)), 2.2f, withAlpha(0x5B8FB8, 1f - popT / 0.35f)) }
        }
        // --- Zzz: вырастают, покачиваются и уплывают
        if (slp > 0.6f) for (i in 0 until 3) {
            val ph = ((time * 0.3f + i / 3f) % 1f); val a = sin(PI.toFloat() * ph)
            val zx = min(hx + 54f, 318f) + 24f * ph + 7f * sin(ph * 9f); val zy = hy - 46f - 82f * ph; val s = 4.5f + 7.5f * ph; val r = 0.25f * sin(ph * 7f + i)
            val z = floatArrayOf(-s, -s, s, -s, -s, s, s, s); val o = FloatArray(8)
            for (k in 0..3) { o[k * 2] = zx + z[k * 2] * cos(r) - z[k * 2 + 1] * sin(r); o[k * 2 + 1] = zy + z[k * 2] * sin(r) + z[k * 2 + 1] * cos(r) }
            c0.strokePolyline(o, 6.4f, withAlpha(0xFFFFFF, 0.85f * a)); c0.strokePolyline(o, 3f, withAlpha(0x5A6FB0, a))
        }
        if (dream > 0.03f) dreamCloud(c0, (hx - 62f).coerceIn(98f, 250f), (hy - 104f).coerceAtLeast(150f), hx - 20f, hy - 52f, smooth(dream))
        for (m in marks) drawMark(c0, m, hx, hy + 14f)
    }

    /** Облачко со сном: рыбка, косточка, клубок, сердечко или бабочка. */
    private fun dreamCloud(c: RigCanvas, x: Float, y: Float, fx: Float, fy: Float, k: Float) {
        val puff = listOf(oval(x, y, 30f * k, 21f * k), oval(x - 24f * k, y + 6f * k, 18f * k), oval(x + 24f * k, y + 5f * k, 19f * k), oval(x - 10f * k, y - 13f * k, 18f * k), oval(x + 13f * k, y - 12f * k, 17f * k))
        val dots = listOf(oval(lerp(fx, x, 0.25f), lerp(fy, y + 26f, 0.25f), 4f * k), oval(lerp(fx, x, 0.6f), lerp(fy, y + 26f, 0.6f), 6.5f * k))
        val all = puff + dots
        val line = 0xFF7F8FB5.toInt()
        c.fillShapes(all.map { poly(it, 2.2f) }, 0f, 0f, 0f, 0f, 0, line); c.fillShapes(all.map { poly(it, 0f) }, x, y - 10f, 60f, 0.2f, 0xFFFFFFFF.toInt(), 0xFFE6EDFC.toInt())
        if (k < 0.6f) return
        val w = sin(time * 3f) * 3f
        when (if (dreamKind == 0) (when (pet) { "dog" -> 1; else -> 0 }) else dreamKind) {
            0 -> { val p = listOf(oval(x + w - 3f, y, 13f, 8f), Shape(2, floatArrayOf(x + w + 6f, y, x + w + 19f, y - 8f, x + w + 16f, y, x + w + 19f, y + 8f)))
                c.fillShapes(p.map { poly(it, 1.8f) }, 0f, 0f, 0f, 0f, 0, 0xFF2F6F93.toInt()); c.fillShapes(p.map { poly(it, 0f) }, 0f, 0f, 0f, 0f, 0, 0xFF7CC7EA.toInt()); c.fillPolygon(ellipse(x + w - 9f, y - 2f, 1.7f, 1.7f, 10), 0xFF1F2A44.toInt()) }
            1 -> { val p = listOf(limb(x - 10f, y + w * 0.4f, 4f, x + 10f, y - w * 0.4f, 4f), oval(x - 13f, y - 5f + w * 0.4f, 5.5f), oval(x - 13f, y + 5f + w * 0.4f, 5.5f), oval(x + 13f, y - 5f - w * 0.4f, 5.5f), oval(x + 13f, y + 5f - w * 0.4f, 5.5f))
                c.fillShapes(p.map { poly(it, 1.8f) }, 0f, 0f, 0f, 0f, 0, 0xFF9A8464.toInt()); c.fillShapes(p.map { poly(it, 0f) }, 0f, 0f, 0f, 0f, 0, 0xFFFFF6E2.toInt()) }
            2 -> { c.fillPolygon(ellipse(x, y - abs(w) * 2f, 13f, 13f, 24), 0xFFA32450.toInt()); c.fillPolygon(ellipse(x, y - abs(w) * 2f, 11.4f, 11.4f, 24), 0xFFF0637F.toInt())
                for (q in -1..1) c.strokePolyline(floatArrayOf(x - 9f, y - abs(w) * 2f + q * 5f - 2f, x, y - abs(w) * 2f + q * 5f + 1.5f, x + 9f, y - abs(w) * 2f + q * 5f - 2f), 1.6f, 0xFFA32450.toInt()) }
            3 -> c.fillPolygon(heart(x, y, 14f + w * 0.6f), 0xFFFF6F91.toInt())
            else -> for (q in -1..1 step 2) { val fl = 0.4f + 0.6f * abs(sin(time * 9f)); c.fillPolygon(ellipse(x + q * 8f * fl, y - 4f, 8f * fl, 9f, 16), 0xFF7FA6FF.toInt()); c.fillPolygon(ellipse(x + q * 6f * fl, y + 6f, 5.5f * fl, 6f, 14), 0xFF9DBBFF.toInt()) }
        }
    }

    /** Мультяшный значок: выскакивает с перелётом, чуть качается и исчезает. */
    private fun drawMark(c: RigCanvas, m: Mark, hx: Float, hy: Float) {
        val u = m.t / m.life; val a = if (u > 0.75f) 1f - smooth((u - 0.75f) / 0.25f) else 1f
        if (m.kind == "puff") {
            val r = 5f + 13f * smooth(u); val y = m.y - 12f * u
            for (q in 0..2) c.fillPolygon(ellipse(m.x + (q - 1) * r * 0.8f, y - (if (q == 1) r * 0.4f else 0f), r * (if (q == 1) 0.9f else 0.7f), r * (if (q == 1) 0.8f else 0.6f), 16), withAlpha(0xE9DDCB, 0.75f * (1f - u)))
            return
        }
        if (m.kind == "spray") { val y = m.y - 190f * m.t + 520f * m.t * m.t; c.fillPolygon(ellipse(m.x, y, 5.4f, 6.4f, 14), withAlpha(0x3E86C8, 1f - u)); c.fillPolygon(ellipse(m.x, y, 3.8f, 4.8f, 14), withAlpha(0xBFE6FF, 1f - u)); return }
        if (m.kind == "smoke") {
            val r = 6f + 13f * u; for (q in 0..1) c.fillPolygon(ellipse(m.x + q * r * 0.7f + 5f * sin(u * 6f), m.y - 74f * u, r, r * 0.9f, 16), withAlpha(0xB8BEC9, 0.6f * (1f - u)))
            return
        }
        if (m.kind == "letter") {   // буква вылетела из-под лапы
            val s = 8.5f * min(1f, u * 5f); val x = m.x; val y = m.y - 108f * u + 46f * u * u; val r = 0.5f * sin(u * 4f + m.n); val al = 1f - smooth((u - 0.65f) / 0.35f)
            val col = intArrayOf(0xE8423F, 0x3F7BE8, 0x2FA36B, 0x7A4FD0, 0xF08A24)[m.n % 5]
            for (pass in 0..1) for (g in Toys.GLYPHS[m.n]) { val o = FloatArray(g.size) { val gx = g[it and 1.inv()] * s; val gy = g[it or 1] * s; if (it % 2 == 0) x + gx * cos(r) - gy * sin(r) else y + gx * sin(r) + gy * cos(r) }
                c.strokePolyline(o, if (pass == 0) 7f else 3.4f, withAlpha(if (pass == 0) 0xFFFFFF else col, al)) }
            return
        }
        if (m.kind == "woof") {
            val s = (if (u < 0.3f) smooth(u / 0.3f) * 1.15f else 1.15f - 0.15f * smooth((u - 0.3f) / 0.2f)); val al = 1f - smooth((u - 0.7f) / 0.3f)
            val x = (hx + (if (hc >= 0f) 100f else -100f)).coerceIn(98f, 302f); val y = (hy - 78f).coerceAtLeast(96f)
            fun star(g: Float) = FloatArray(44) { val i = it / 2; val a = i * 2f * PI.toFloat() / 22f; val rr = if (i % 2 == 0) 1f else 0.78f; if (it % 2 == 0) x + cos(a) * (55f * rr + g) * s else y + sin(a) * (34f * rr + g) * s }
            c.fillPolygon(star(3.4f), withAlpha(0x3A1D16, al)); c.fillPolygon(star(0f), withAlpha(0xFFE45C, al))
            for (g in Toys.WOOF) c.strokePolyline(FloatArray(g.size) { if (it % 2 == 0) x + g[it] * 18f * s else y + g[it] * 19f * s }, 5f * s, withAlpha(0xC8322B, al))
            return
        }
        val p = m.t / 0.22f; val k = if (p < 1f) smooth(p) * 1.25f else 1f + 0.25f * kotlin.math.exp(-(p - 1f) * 2.5f) * cos((p - 1f) * 4f)
        val x = (hx + (if (hc >= 0f) 62f else -62f)).coerceIn(70f, 330f); val y = (hy - 84f - (if (m.kind == "note") 26f * u else 0f)).coerceAtLeast(108f)
        fun ink(pts: FloatArray, w: Float, col: Int) { val o = FloatArray(pts.size) { (if (it % 2 == 0) x else y) + pts[it] * k }; c.strokePolyline(o, (w + 5f) * k, withAlpha(0xFFFFFF, a)); c.strokePolyline(o, w * k, withAlpha(col, a)) }
        fun dot(dx: Float, dy: Float, r: Float, col: Int) { c.fillPolygon(ellipse(x + dx * k, y + dy * k, (r + 2.5f) * k, (r + 2.5f) * k, 18), withAlpha(0xFFFFFF, a)); c.fillPolygon(ellipse(x + dx * k, y + dy * k, r * k, r * k, 18), withAlpha(col, a)) }
        when (m.kind) {
            "bang" -> { ink(floatArrayOf(1.5f, -20f, 0f, 2f), 8f, 0xE8423F); dot(-0.5f, 13f, 4.4f, 0xE8423F) }
            "quest" -> { ink(FloatArray(20) { val t = -PI.toFloat() + (it / 2) * (1.45f * PI.toFloat()) / 9f; if (it % 2 == 0) 9f * cos(t) else -11f + 9f * sin(t) } + floatArrayOf(0f, 3f), 6f, 0x3F7BE8); dot(0f, 13f, 3.9f, 0x3F7BE8) }
            "note" -> { ink(floatArrayOf(-7f, 8f, -7f, -14f, 9f, -18f, 9f, 4f), 3.6f, 0x7A4FD0); dot(-10f, 9f, 4.6f, 0x7A4FD0); dot(6f, 5f, 4.6f, 0x7A4FD0) }
            "drop" -> { c.fillPolygon(floatArrayOf(x - 11f * k, y - 1f * k, x, y - 23f * k, x + 11f * k, y - 1f * k), withAlpha(0xFFFFFF, a)); dot(0f, 3f, 9f, 0x58B7F0); c.fillPolygon(floatArrayOf(x - 8.4f * k, y - 0.5f * k, x, y - 18f * k, x + 8.4f * k, y - 0.5f * k), withAlpha(0x58B7F0, a)) }
            "bulb" -> {
                for (q in 0 until 7) { val t = -PI.toFloat() + q * PI.toFloat() / 6f; c.strokePolyline(floatArrayOf(x + 18f * k * cos(t), y - 8f * k + 18f * k * sin(t), x + 25f * k * cos(t), y - 8f * k + 25f * k * sin(t)), 2.6f, withAlpha(0xF5B21E, a)) }
                dot(0f, -8f, 11.5f, 0xB07A12); c.fillPolygon(ellipse(x, y - 8f * k, 10f * k, 10f * k, 20), withAlpha(0xFFDB4D, a)); c.fillPolygon(ellipse(x - 3f * k, y - 12f * k, 2.6f * k, 2f * k, 10), withAlpha(0xFFFFFF, a)); ink(floatArrayOf(-4f, 7f, 4f, 7f), 5f, 0x7B8494)
            }
        }
    }

    private fun flop(c: RigCanvas, s: Shape, a: Float) {
        val m = palette.mark; val col = withAlpha(palette.line, 0.16f * a)
        for (l in 0 until 3) c.fillPolygon(poly(s, LW * (1f - l * 0.3f)), col)
        c.fillShapes(listOf(poly(s, 0f)), s.a[0], s.a[1], 78f, 0.05f, withAlpha(mix(m, 0xFFFFFF, 0.18f), a), withAlpha(mix(m, 0, 0.12f), a))
    }
    /** Шарфик или бантик: кольцо поперёк шеи, концы свисают на грудь. */
    private fun neckwear(c: RigCanvas, what: String, x: Float, y: Float, z: Float, ax: Float, ay: Float, r: Float, ends: Float, wv: Float) {
        val l = sqrt(ax * ax + ay * ay).coerceAtLeast(1f); val ux = ax / l; val uy = ay / l; val n = 26; val fat = Build.of(pet, grow).barrel      // тело с боков шире — и шарф тоже
        fun ring(h: Float, r1: Float) = FloatArray(n * 2).also { o -> for (i in 0 until n) { val t = i * 2f * PI.toFloat() / n; val q = cos(t) * r1; proj(x + ux * h - uy * q, y + uy * h + ux * q, z + sin(t) * (r1 + fat)); o[i * 2] = sx; o[i * 2 + 1] = sy } }
        // передняя точка кольца: со стороны груди
        val sg = if (-uy >= 0f) 1f else -1f
        proj(x - uy * sg * (r + 5f) , y + ux * sg * (r + 5f) + 5f, z); val fx = sx; val fy = sy; val fd = sd; proj(x, y, z); val seen = smooth((fd - sd) / 14f + 0.35f)
        if (what == "bow") {
            if (seen < 0.05f) return; val w = (15f * (0.45f + 0.55f * hs.coerceIn(0f, 1f)))
            for (g in floatArrayOf(3f, 0f)) for (q in -1..1 step 2) c.fillPolygon(floatArrayOf(fx, fy - 4f - g * 0.4f, fx + q * (w + g), fy - 12f - g, fx + q * (w + 4f + g), fy, fx + q * (w + g), fy + 12f + g, fx, fy + 4f + g * 0.4f), withAlpha(if (g > 0f) 0x7A1F36 else if (q < 0) 0xF0506E else 0xE23F60, seen))
            c.fillPolygon(ellipse(fx, fy, 7.4f, 7.8f, 18), withAlpha(0x7A1F36, seen)); c.fillPolygon(ellipse(fx, fy, 4.8f, 5.2f, 18), withAlpha(0xFF8096, seen)); return
        }
        val band = hull(ring(-11f, r + 6f), ring(9f, r + 2f)); val ink = 0xFF7A1F26.toInt(); val red = 0xFFE5484D.toInt()
        if (seen > 0.05f) for (q in 0..1) {      // концы: качаются на ходу
            val sw = (4f * sin(time * 2.1f + q) + 10f * wv * sin(time * 9f + q * 0.7f)); val x0 = fx + (if (q == 0) -5f else 7f); val y0 = fy + 2f; val x1 = x0 + (if (q == 0) -9f else 6f) + sw; val y1 = y0 + (34f - q * 7f) * ends
            c.fillShapes(listOf(capsule(x0, y0, 9f + LW, x1, y1, 8f + LW)), 0f, 0f, 0f, 0f, 0, withAlpha(ink, seen)); c.fillShapes(listOf(capsule(x0, y0, 9f, x1, y1, 8f)), 0f, 0f, 0f, 0f, 0, withAlpha(red, seen))
            for (k in 0..1) { val u = 0.45f + k * 0.38f; c.strokePolyline(floatArrayOf(lerp(x0, x1, u) - 7f, lerp(y0, y1, u), lerp(x0, x1, u) + 7f, lerp(y0, y1, u)), 3.6f, withAlpha(0xFFFFFF, 0.9f * seen)) }
        }
        c.fillPolygon(grow(band, LW), ink); c.fillShapes(listOf(band), fx - 14f, fy - 16f, 70f, 0.1f, 0xFFFF7468.toInt(), 0xFFD6343C.toInt())
        c.pushClip(band); for (i in 0 until n / 2) { val t = i * 4f * PI.toFloat() / n; val q0 = FloatArray(4); for (e in 0..1) { val q = cos(t) * (r + 6f); proj(x + ux * (-10f + e * 18f) - uy * q, y + uy * (-10f + e * 18f) + ux * q, z + sin(t) * (r + 6f + fat)); q0[e * 2] = sx; q0[e * 2 + 1] = sy; if (e == 0) q0[2] = sd }
            val near = q0[2]; proj(x, y, z); if (near > sd - 6f) { proj(x + ux * 8f - uy * cos(t) * (r + 6f), y + uy * 8f + ux * cos(t) * (r + 6f), z + sin(t) * (r + 6f + fat)); c.strokePolyline(floatArrayOf(q0[0], q0[1], sx, sy), 4f, 0xE6FFFFFF.toInt()) } }
        c.popClip()
    }
    /** Ошейник с медалькой. */
    private fun collar(c: RigCanvas, ch: P, x0: Float, y0: Float, d0: Float, r: Float, a: Float) {
        val n = 15; val o = FloatArray(n * 2)
        for (i in 0 until n) { val yaw = -1.5f + 3f * i / (n - 1); val pit = -0.42f + 0.34f * cos(yaw); val q = r + 1f
            proj(ch.x + cos(pit) * cos(yaw) * q, ch.y + sin(pit) * q, cos(pit) * sin(yaw) * q)
            if (sd < d0) { val ox = sx - x0; val oy = sy - y0; val l = sqrt(ox * ox + oy * oy).coerceAtLeast(0.01f); sx = x0 + ox * r / l; sy = y0 + oy * r / l }
            o[i * 2] = sx; o[i * 2 + 1] = sy }
        c.strokePolyline(o, 8.5f, withAlpha(0x1F6E72, a)); c.strokePolyline(o, 5.5f, withAlpha(0x38A6A5, a))
        val x = o[n / 2 * 2]; val y = o[n / 2 * 2 + 1] + 9f
        c.fillPolygon(ellipse(x, y, 7.5f, 7.5f, 20), withAlpha(0x9A6A12, a)); c.fillPolygon(ellipse(x, y, 5.6f, 5.6f, 20), withAlpha(0xFFD35A, a)); c.fillPolygon(ellipse(x - 1.6f, y - 1.8f, 1.8f, 1.4f, 10), withAlpha(0xFFFFFF, 0.8f * a))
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
        // общая касательная двух разных кругов: без неё край срезан углом, а если малый круг внутри большого — форма скачет
        val a = atan2(by - ay, bx - ax); val d = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay))
        val f = if (d < 0.01f) (if (ar >= br) 0f else PI.toFloat()) else kotlin.math.acos(((ar - br) / d).coerceIn(-1f, 1f))
        val n = 14
        val out = FloatArray((n + 1) * 4)
        var k = 0
        for (i in 0..n) { val t = a + f + 2f * (PI.toFloat() - f) * i / n; out[k++] = ax + cos(t) * ar; out[k++] = ay + sin(t) * ar }
        for (i in 0..n) { val t = a - f + 2f * f * i / n; out[k++] = bx + cos(t) * br; out[k++] = by + sin(t) * br }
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
