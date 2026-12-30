package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Мячик, который можно взять в зубы. */
interface Toy {
    val cx: Float; val cy: Float; val moving: Boolean; val held: Boolean; val gone: Boolean
    fun carry(x: Float, y: Float)
    fun drop()
}

/**
 * Сценка: что питомец делает и куда идёт, одинаково на телефоне и компьютере.
 * (x, y) — точка на земле под лапами, [w] — ширина окна питомца, [area] — где можно стоять (лево, верх, право, низ).
 * Сама сценка написана по порядку: «иди туда», «подожди», — а кадры отсчитывает [update].
 */
abstract class Scene(var x: Float, var y: Float, protected val w: Float, protected val area: FloatArray) {
    var heading = 90f; protected set
    /** Скорость, пикселей в секунду. */
    var speed = 0f; protected set
    /** stand, sit, lie. */
    var pose = "stand"; protected set
    var asleep = false; protected set
    var face: String? = null; protected set
    var prop = ""; protected set
    var mouth = ""; protected set
    var amount = 1f; protected set
    var dip = 0f; protected set
    /** Насколько спрятался, единицы рига; подъём — доли ширины окна. */
    var sink = 0f; protected set
    var lift = 0f; protected set
    var crouch = 0f; protected set
    var bow = 0f; protected set
    var stretch = 0f; protected set
    var purr = 0f; protected set
    var headTurn = 0f; protected set
    var groove = 0f; protected set
    var blanket = false; protected set
    var wag = 0.5f; protected set
    /** Куда смотрит (экран); NaN — на хозяина. */
    var lookX = Float.NaN; protected set
    var lookY = Float.NaN; protected set
    var done = false; protected set
    protected var dt = 0f
    protected var t = 0f
    /** До него дотронулись (или навели курсор, когда он спрятан). */
    protected var touched = false
    fun touch() { touched = true }
    /** Касание — часть игры: обычную реакцию на него не показывать. */
    open val wantsTouch get() = false

    private val cues = ArrayDeque<String>(); private val words = ArrayDeque<String>()
    fun takeImpulse(): String? = cues.removeFirstOrNull()
    fun takeWords(): String? = words.removeFirstOrNull()
    protected fun cue(n: String) { cues += n }
    protected fun say(vararg s: String) { s.random().let { if (it != "") words += it } }

    private var vel = 0f
    private val run: Iterator<Unit> by lazy { iterator { play() } }
    protected abstract suspend fun SequenceScope<Unit>.play()
    fun update(d: Float) { dt = d.coerceIn(0f, 0.1f); t += dt; if (!done) { if (run.hasNext()) run.next() else { done = true; speed = 0f } } }

    // ---- кирпичики
    protected suspend fun SequenceScope<Unit>.wait(sec: Float, each: (Float) -> Unit = {}) { var q = 0f; while (q < sec) { q += dt; each((q / sec).coerceAtMost(1f)); yield(Unit) } }
    /** Ждать не дольше [sec], пока не случится [stop]; вернёт, случилось ли. */
    protected suspend fun SequenceScope<Unit>.waitFor(sec: Float, each: (Float) -> Unit = {}, stop: () -> Boolean): Boolean { var q = 0f; while (q < sec) { if (stop()) return true; q += dt; each(q); yield(Unit) }; return false }
    protected suspend fun SequenceScope<Unit>.go(tx: Float, ty: Float, v: Float, stop: () -> Boolean = { false }) = chase({ tx.coerceIn(area[0], area[2]) }, { ty.coerceIn(area[1], area[3]) }, v, 0.03f, 25f, stop)
    /** Идти к цели, которая может двигаться; [v] — ширин в секунду. */
    protected suspend fun SequenceScope<Unit>.chase(tx: () -> Float, ty: () -> Float, v: Float, near: Float, limit: Float, stop: () -> Boolean = { false }): Boolean {
        pose = "stand"; asleep = false; var q = 0f
        while (q < limit && !stop()) {
            val dx = tx() - x; val dy = ty() - y; val d = hypot(dx, dy); if (d < w * near + 1f) break
            q += dt; vel += (min(v * w, d * 4.5f + 0.2f * w) - vel) * (1f - exp(-8f * dt)); val s = min(d, vel * dt)
            x += dx / d * s; y += dy / d * s; if (d > w * 0.04f) heading = (atan2(dy, dx) * 180f / PI.toFloat() + 360f) % 360f
            speed = vel; lookX = tx(); lookY = ty() - w * 0.3f; yield(Unit)
        }
        speed = 0f; vel = 0f; return q < limit
    }
    /** Сел лицом к хозяину (или боком [h]). */
    protected fun sit(h: Float = 90f, look: Boolean = true) { pose = "sit"; heading = h; if (look) { lookX = Float.NaN; lookY = Float.NaN } }
    protected suspend fun SequenceScope<Unit>.jump(h: Float, sec: Float, dx: Float = 0f, dy: Float = 0f) {
        val x0 = x; val y0 = y; pose = "stand"
        wait(0.13f) { crouch = it * 0.8f }; crouch = 0f; stretch = 0.6f
        wait(sec) { lift = h * 4f * it * (1f - it); x = x0 + dx * it; y = y0 + dy * it }
        lift = 0f; stretch = 0f; cue("land"); wait(0.14f) { crouch = 0.7f * (1f - it) }; crouch = 0f
    }
    /** Крутится на месте; [turns] со знаком. */
    protected suspend fun SequenceScope<Unit>.spin(turns: Float, sec: Float) { pose = "stand"; val h0 = heading; speed = w * 0.7f; wait(sec) { heading = ((h0 + 360f * turns * it) % 360f + 360f) % 360f }; speed = 0f }
    protected val midX get() = (area[0] + area[2]) / 2f
    protected val inward get() = if (x > midX) -1f else 1f
}

/** Прятки. [spots] — где прятаться: x, y, вид (0 — за нижней границей, ±1 — за правым или левым краем экрана). */
class HideScene(x: Float, y: Float, w: Float, area: FloatArray, private val spots: List<FloatArray>, private val rounds: Int = 3) : Scene(x, y, w, area) {
    var hidden = false; private set
    var found = 0; private set
    override val wantsTouch get() = hidden
    override suspend fun SequenceScope<Unit>.play() {
        sit(); face = "excited"; say("Прячусь! Ищи меня 👀", "Чур я прячусь!", "Закрой глаза… Ищи!"); cue("wave"); wait(1.6f)
        var last: FloatArray? = null
        for (r in 0 until rounds) {
            val s = spots.filter { it !== last }.maxByOrNull { min(hypot(it[0] - this@HideScene.x, it[1] - this@HideScene.y), w * 4f) * (0.4f + Random.nextFloat()) } ?: spots.firstOrNull() ?: break; last = s
            face = "excited"; val side = s[2]
            if (side == 0f) { go(s[0], s[1], 1.5f); heading = 90f; pose = "sit"; wait(0.25f); wait(0.35f) { sink = 250f * it * it } }
            else { go(if (side > 0) area[2] else area[0], s[1], 1.5f); heading = if (side > 0) 0f else 180f; val x0 = this@HideScene.x; speed = w * 0.8f; wait(0.7f) { this@HideScene.x = x0 + side * w * 1.02f * it }; speed = 0f; heading = if (side > 0) 180f else 0f; pose = "sit" }
            hidden = true; touched = false; val edge = this@HideScene.x; var peek = 0f; var want = 0f; var next = 1.6f + Random.nextFloat(); var hold = 0f
            // выглядывает: сначала уши, потом глаза; посмотрит — и опять прячется
            val got = waitFor(16f, { q ->
                if (q > next) { if (want == 0f) { want = 0.55f + Random.nextFloat() * 0.45f; hold = q + 1.1f + Random.nextFloat() * 1.3f; next = hold; face = "curious"; if (Random.nextFloat() < 0.35f) cue("voice") } else { want = 0f; next = q + 1.4f + Random.nextFloat() * 1.8f } }
                peek += (want - peek) * (1f - exp(-5f * dt))
                if (side == 0f) sink = 250f - 165f * peek else this@HideScene.x = edge - side * w * 0.62f * peek
            }) { touched }
            hidden = false; touched = false
            if (got) { found++; face = "surprised"; cue("startle") } else { face = "happy" }
            if (side == 0f) { val s0 = sink; wait(0.22f) { sink = s0 * (1f - it) }; sink = 0f; jump(0.22f, 0.42f) } else { heading = if (side > 0) 180f else 0f; speed = w; val x0 = this@HideScene.x; val x1 = if (side > 0) area[2] - w * 0.25f else area[0] + w * 0.25f; pose = "stand"; wait(0.5f) { this@HideScene.x = x0 + (x1 - x0) * it }; speed = 0f }
            sit(); face = "happy"; wag = 1f; cue(if (got) "hearts" else "wave")
            if (got) say("Нашёл! 😄", "Ой! Как ты догадался?", "Ладно-ладно, нашёл!") else say("А я тут! 🙈", "Не нашёл, не нашёл!")
            wait(1.9f)
            if (!got) break      // никто не ищет — дальше не прячется
        }
        face = "happy"; bow = 1f; pose = "stand"; heading = if (inward > 0) 25f else 155f; wait(1.2f); bow = 0f; sit(); wait(0.5f)
    }
}

/** «Принеси мячик»: догнал, взял в зубы, принёс к [homeX], [homeY], положил и ждёт. [nose] — где сейчас носик на экране. */
class FetchScene(x: Float, y: Float, w: Float, area: FloatArray, private val toy: Toy, private val homeX: Float, private val homeY: Float, private val nose: () -> FloatArray) : Scene(x, y, w, area) {
    var brought = false; private set
    override suspend fun SequenceScope<Unit>.play() {
        fun side() = if (toy.cx < this@FetchScene.x) 1f else -1f
        fun lost() = toy.gone || toy.held
        face = "excited"; wag = 1f
        chase({ (toy.cx + side() * w * 0.24f).coerceIn(area[0], area[2]) }, { (toy.cy + w * 0.12f).coerceIn(area[1], area[3]) }, 1.75f, 0.09f, 14f) { lost() }
        if (lost()) return
        heading = if (toy.cx < this@FetchScene.x) 160f else 20f; lookX = toy.cx; lookY = toy.cy
        wait(0.28f) { dip = it; crouch = 0.35f * it }; if (lost()) { dip = 0f; crouch = 0f; return }
        cue("munch"); face = "happy"
        fun hold() { val n = nose(); toy.carry(n[0], n[1] + w * 0.035f) }
        waitFor(0.25f, { dip = max(0f, 1f - it * 4f); crouch = 0f; hold() }) { lost() }; dip = 0f
        val ok = chase({ homeX.coerceIn(area[0], area[2]) }, { homeY.coerceIn(area[1], area[3]) }, 1.15f, 0.06f, 9f) { hold(); lost() }
        if (toy.gone || toy.held) return
        heading = 90f; pose = "stand"; waitFor(0.45f, { hold(); dip = min(1f, it * 2.6f) }) { lost() }; if (toy.gone) return
        toy.drop(); brought = ok; wait(0.25f) { dip = 1f - it }; dip = 0f
        sit(); face = "excited"; cue("voice"); if (Random.nextFloat() < 0.4f) say("Кидай ещё! 🎾", "Принёс! Ещё?", "А теперь подальше!")
        // сидит, виляет и ждёт следующего броска
        lookX = toy.cx; lookY = toy.cy; waitFor(5f, { if (it > 1.4f) { lookX = Float.NaN; lookY = Float.NaN } }) { toy.gone || toy.held || toy.moving }
    }
}

/** «Поймай хвост»: разгоняется, хватает (или промахивается), садится, кружится голова. */
class TailScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        heading = if (inward > 0) 20f else 160f; pose = "stand"; face = "curious"; headTurn = if (inward > 0) 100f else -100f; lookX = this@TailScene.x - inward * w; lookY = y; wag = 1f; wait(0.9f)
        cue("quest"); wait(0.5f); headTurn = 0f; face = "excited"; val dir = if (Random.nextBoolean()) 1f else -1f
        crouch = 0.7f; wait(0.45f); crouch = 0f; val h0 = heading; var a = 0f; var v = 120f; val all = 360f * (2.4f + Random.nextFloat())
        speed = w * 0.8f; while (a < all) { v = min(560f, v + 330f * dt); a += v * dt; heading = ((h0 + dir * a) % 360f + 360f) % 360f; speed = w * v / 560f; yield(Unit) }; speed = 0f
        if (Random.nextFloat() < 0.5f) { face = "happy"; heading = 60f; pose = "sit"; headTurn = 70f; cue("munch"); cue("hearts"); say("Поймал! А, это же мой…", "Есть! Хвост мой!"); wait(1.8f); headTurn = 0f }
        sit(); face = null; cue("dizzy"); wait(2.7f); face = "happy"; cue("shake"); wait(1f)
    }
}

/** Просит: принёс пустую миску, хочет купаться или спать. Дотронулись — [granted]. */
class AskScene(x: Float, y: Float, w: Float, area: FloatArray, val wish: String) : Scene(x, y, w, area) {
    var granted = false; private set
    override val wantsTouch get() = true
    override suspend fun SequenceScope<Unit>.play() {
        go(midX + (Random.nextFloat() - 0.5f) * (area[2] - area[0]) * 0.4f, area[1] + (area[3] - area[1]) * 0.72f, 0.65f); sit(); touched = false
        when (wish) { "food" -> { prop = "bowl"; amount = 0f; face = "curious"; say("Можно покушать? Нажми на меня 🥣") }; "bath" -> { cue("scratch"); face = "curious"; say("Я бы искупался… Нажми на меня 🛁") }; else -> { cue("yawn"); face = "sleepy"; say("Уложишь меня? Нажми 🌙") } }
        granted = waitFor(16f, { if (it > 3f && Random.nextFloat() < dt * 0.35f) cue(listOf("wave", "voice", "stepL", "listenL").random()) }) { touched }
        if (!granted) { face = "neutral"; prop = ""; cue("flick"); wait(0.8f) }      // не дождался — и ладно
    }
}

class EatScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    var full = false; private set
    override suspend fun SequenceScope<Unit>.play() {
        sit(); face = "excited"; prop = "bowl"; amount = 1f; wag = 1f; cue("sniff"); wait(1.1f)
        while (amount > 0.02f) { wait(0.3f) { dip = max(dip, it) }; cue("munch"); face = "happy"; val a = amount; wait(1.1f) { amount = max(0f, a - 0.21f * it) }; if (Random.nextFloat() < 0.35f) { wait(0.3f) { dip = 1f - it }; face = "content"; wait(0.8f) } }
        full = true; wait(0.3f) { dip = min(dip, 1f - it) }; dip = 0f; face = "content"; cue("groom"); wait(1.2f); prop = ""; cue("hearts"); face = "happy"; say("Спасибо! Вкусно 😋", "Ням! Самое вкусное!", "Мммм, спасибо!"); wait(2.6f)
    }
}

class BathScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    var clean = false; private set
    override val wantsTouch get() = prop == "tub"
    override suspend fun SequenceScope<Unit>.play() {
        sit(); prop = "tub"; amount = 0f; face = "surprised"; cue("splash"); wait(1f); say("Потри меня пальцем — будет пена! 🫧"); face = "happy"
        var foam = 0.15f; var next = 1.5f; touched = false
        wait(11f) { foam = min(1f, foam + dt * 0.055f); if (touched) { touched = false; foam = min(1f, foam + 0.22f); cue("splash"); face = "happy" }; amount += (foam - amount) * min(1f, dt * 4f); next -= dt; if (next < 0f) { next = 1.8f + Random.nextFloat() * 2f; cue(listOf("splash", "stepL", "flick", "shake", "bat").random()); face = listOf("happy", "content", "excited").random() } }
        face = "excited"; cue("splash"); cue("shake"); wait(0.9f) { amount = 1f - it }; clean = true; prop = ""; wait(0.5f)
        cue("shake"); cue("splash"); wait(1f); cue("hearts"); face = "happy"; say("Чистый-чистый! ✨", "Уф, свежесть!"); wait(2f)
    }
}

/** Уложили: зевнул, лёг, укрылся одеялом. Спит, пока не разбудят, но не дольше [sec]. */
class BedScene(x: Float, y: Float, w: Float, area: FloatArray, private val sec: Float) : Scene(x, y, w, area) {
    var slept = false; private set
    override val wantsTouch get() = asleep
    override suspend fun SequenceScope<Unit>.play() {
        go(if (this@BedScene.x > midX) area[2] else area[0], area[3] - w * 0.15f, 0.55f); sit(); face = "sleepy"; cue("yawn"); wait(2.5f)
        spin(1f, 1.4f); pose = "lie"; heading = 70f; wait(1.3f); face = "content"; blanket = true; wait(1f); asleep = true; slept = true; wag = 0f; touched = false
        val woke = waitFor(sec) { touched }
        asleep = false; blanket = false; face = "sleepy"; if (woke) cue("flick"); wait(0.8f); sit(); cue("yawn"); wait(2.4f); bow = 1f; pose = "stand"; heading = if (inward > 0) 25f else 155f; face = "content"; wait(1.4f); bow = 0f; sit(); face = "happy"; cue("hearts"); wait(1f)
    }
}

/** Убежал за край и вернулся с запиской в зубах; [text] показывает рядом. */
class NoteScene(x: Float, y: Float, w: Float, area: FloatArray, private val icon: String, private val text: String) : Scene(x, y, w, area) {
    var read = false; private set
    override val wantsTouch get() = mouth != ""
    override suspend fun SequenceScope<Unit>.play() {
        val side = -inward; cue("bulb"); face = "surprised"; sit(); wait(0.7f); face = "excited"
        go(if (side > 0) area[2] else area[0], y, 1.6f); val x0 = this@NoteScene.x; heading = if (side > 0) 0f else 180f; speed = 1.4f * w; pose = "stand"; wait(0.75f) { this@NoteScene.x = x0 + side * 1.1f * w * it }; speed = 0f; wait(0.5f)
        mouth = icon; face = "happy"; speed = w; heading = if (side > 0) 180f else 0f; val x1 = this@NoteScene.x; wait(0.9f) { this@NoteScene.x = x1 + (x0 - x1) * it }
        go(midX, area[1] + (area[3] - area[1]) * 0.66f, 0.85f); sit(); wag = 1f; if (icon == "clock") cue("bell") else cue("pop"); say(text); touched = false
        read = waitFor(22f, { if (it > 4f && Random.nextFloat() < dt * 0.3f) cue(listOf("stepL", "stepR", "listenL", "flick").random()) }) { touched }
        mouth = ""; if (read) { face = "happy"; cue("hearts"); wait(1.4f) } else { face = "neutral"; wait(0.4f) }
    }
}

/** Ты вернулся: несётся навстречу, прыгает, крутится. [text] — что скажет. */
class JoyScene(x: Float, y: Float, w: Float, area: FloatArray, private val text: String, private val strong: Boolean) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        face = "excited"; wag = 1.2f; cue("voice"); go(midX, area[1] + (area[3] - area[1]) * 0.62f, 1.7f); jump(0.24f, 0.45f)
        if (strong) { spin(1f, 0.7f); jump(0.2f, 0.4f); spin(-1f, 0.7f) }
        sit(); face = "happy"; cue("wave"); cue("hearts"); say(text); wait(2.4f); purr = 1f; face = "content"; wait(1.8f); purr = 0f; cue("hearts"); wait(0.6f)
    }
}

/** Обиделся: отошёл, сел спиной, иногда косится. Погладишь — простит сразу, иначе отойдёт сам. */
class SulkScene(x: Float, y: Float, w: Float, area: FloatArray, private val sec: Float) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        face = "annoyed"; sit(); cue("flick"); wait(0.9f); go(this@SulkScene.x + inward * w * 1.3f, y - w * 0.3f, 0.6f); wag = 0f
        pose = "sit"; heading = 270f; lookX = this@SulkScene.x; lookY = y - 3f * w
        val t0 = t; while (t - t0 < sec) { wait(2.5f + Random.nextFloat() * 2f); headTurn = if (Random.nextBoolean()) 105f else -105f; face = "annoyed"; wait(1.1f); headTurn = 0f; face = "sad" }
        sit(); face = "sad"; wait(1.2f); go(midX, area[1] + (area[3] - area[1]) * 0.7f, 0.5f); sit(); face = "curious"; cue("wave"); say("Ладно, мир? 🐾", "Я уже не сержусь"); wait(2.5f)
    }
}

/** Пришёл на любимое место, где его гладят, или ждёт тебя в привычный час. */
class WaitScene(x: Float, y: Float, w: Float, area: FloatArray, private val tx: Float, private val ty: Float, private val text: String) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        go(tx, ty, 0.6f); sit(); face = "curious"; wait(1f); cue("wave"); if (text != "") say(text); wait(2.4f); purr = 0.6f; face = "content"; wait(1.6f); purr = 0f; face = "happy"; wait(3f)
    }
}

/** Танцует под музыку. */
class DanceScene(x: Float, y: Float, w: Float, area: FloatArray, private val sec: Float) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        face = "happy"; groove = 1f; wag = 1f; val t0 = t; val x0 = this@DanceScene.x.coerceIn(area[0] + w * 0.4f, max(area[0] + w * 0.4f, area[2] - w * 0.4f))
        go(x0, y, 0.6f)
        while (t - t0 < sec) when (Random.nextInt(5)) {
            0 -> { cue("note"); spin(if (Random.nextBoolean()) 1f else -1f, 1.05f); heading = 90f }
            1 -> { heading = 90f; repeat(2) { jump(0.1f, 0.3f); wait(0.1f) }; cue("note") }
            2 -> for (s in listOf(1f, -1f)) { chase({ x0 + s * w * 0.3f }, { y }, 0.7f, 0.04f, 1.2f); heading = 90f; wait(0.2f) }
            3 -> { sit(); face = "content"; cue("note"); wait(2.1f); face = "happy" }
            else -> { heading = 90f; pose = "stand"; repeat(4) { cue(if (it % 2 == 0) "stepL" else "stepR"); wait(0.52f) } }
        }
        sit(); groove = 0f; wait(0.4f)
    }
}

/** Телефон: charge — поставили заряжать, battery — садится, rain — к дождю, night — пора спать. */
class DeviceScene(x: Float, y: Float, w: Float, area: FloatArray, private val what: String, private val level: Float) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        amount = level
        when (what) {
            "charge" -> { face = "excited"; go(midX, area[3], 1.3f); sit(); prop = "charge"; cue("bulb"); say("О, вкусное электричество! ⚡", "Заряжаемся! ⚡"); wait(2.5f); face = "content"; purr = 0.7f; wait(4f); purr = 0f; cue("hearts"); wait(1f) }
            "battery" -> { face = "sleepy"; go(midX, area[1] + (area[3] - area[1]) * 0.7f, 0.45f); sit(); prop = "battery"; cue("yawn"); say("Батарейка садится… Поставь на зарядку 🔋"); wait(4f); pose = "lie"; wait(5f) }
            "rain" -> { face = "curious"; cue("sniff"); sit(); wait(1.2f); prop = "umbrella"; say("Пахнет дождём! Возьми зонтик ☔"); face = "happy"; wait(8f) }
        }
        prop = ""; sit(); wait(0.6f)
    }
}

/** Догоняет друга и трогает его лапкой: салки. */
class TagScene(x: Float, y: Float, w: Float, area: FloatArray, private val who: Buddy) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        face = "excited"; wag = 1f; crouch = 0.8f; heading = if (who.x > this@TagScene.x) 0f else 180f; pose = "stand"; wait(0.4f); crouch = 0f
        chase({ who.x.coerceIn(area[0], area[2]) }, { who.y.coerceIn(area[1], area[3]) }, 1.55f, 0.62f, 7f)
        heading = if (who.x > this@TagScene.x) 0f else 180f; lookX = who.x; lookY = who.y; cue("bat"); wait(0.3f); who.caught(); face = "happy"; wait(0.6f); sit(); cue("hearts"); wait(1.4f)
    }
}
