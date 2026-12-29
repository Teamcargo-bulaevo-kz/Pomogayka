package com.teamcargo.pomogayka.rig

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** Что сейчас делает главный питомец — друг смотрит на него и решает, чем заняться. */
class Mate { var x = 0f; var y = 0f; var asleep = false; var moving = false; var busy = false; var carried = false; var heading = 90f; var watching = false }

/**
 * Второй зверёк: сам рисуется ([rig]) и сам ходит. Окно двигает программа по [x], [y].
 * Держится рядом, играет в салки, дразнит, повторяет занятия и засыпает под боком.
 */
class Buddy(pet: String, coat: String?, var x: Float, var y: Float, private val w: Float, private val area: () -> FloatArray) {
    val rig = DrawnFox().apply { setPet(pet, coat); heading = 90f }
    val pet get() = rig.pet
    val mate = Mate()
    private var scene: Scene? = null
    /** Чем занят — для журнала. */
    var what = ""; private set
    /** Зовёт главного играть: tag — догоняй, joke — подразнил. Программа забирает и показывает ответ. */
    var invite = ""; private set
    fun takeInvite(): String { val i = invite; invite = ""; return i }
    private val unit = w / 400f * DrawnFox.SCALE
    private var idle = 0f; private var caughtT = -1f; private var petT = 0f; private var held = false; private var leaving = false
    private var hx = 0f; private var hy = 0f; private var teaseAt = 25f

    /** Главный его догнал. */
    fun caught() { caughtT = 0f }
    /** Погладили. */
    fun stroke() { petT = 2.2f; rig.impulse("heart") }
    fun grab() { held = true; scene = null; hx = x; hy = y; rig.impulse("startle") }
    fun drag(nx: Float, ny: Float) { hx = nx; hy = ny }
    fun release() { if (held) { held = false; rig.impulse("shake"); idle = 1.5f } }
    /** Главного убрали в корзинку: друг убегает за край и пропадает. */
    fun leave() { if (!leaving) { leaving = true; begin("leave") } }
    fun comeBack(nx: Float, ny: Float) { leaving = false; x = nx; y = ny; rig.hideNow(); rig.away = 0f; scene = null; idle = 1f; what = "" }
    var gone = false; private set

    private fun begin(name: String) { what = name; scene = object : Scene(x, y, w, area()) { override suspend fun SequenceScope<Unit>.play() { script(name, this@Buddy) } 
        private suspend fun SequenceScope<Unit>.script(n: String, b: Buddy) {
            val m = b.mate; fun side() = if (b.x < m.x) -1f else 1f
            when (n) {
                "near" -> { val s = if (m.x + side() * w * 0.75f in area[0]..area[2]) side() else -side(); face = "curious"; chase({ (m.x + s * w * 0.78f).coerceIn(area[0], area[2]) }, { m.y.coerceIn(area[1], area[3]) }, if (hypot(m.x - b.x, m.y - b.y) > w * 2.5f) 1.35f else 0.62f, 0.12f, 12f)
                    sit(if (s > 0) 130f else 50f); face = "happy"; wait(1f + Random.nextFloat() * 2f) }
                "sleep" -> { val s = if (m.x > midX) -1f else 1f; face = "sleepy"; go(m.x + s * w * 0.50f, m.y + 1f, 0.55f); heading = if (s > 0) 154f else 26f; pose = "sit"; cue("yawn"); wait(2.3f); pose = "lie"; wait(1.2f); asleep = true; wag = 0f
                    waitFor(3600f) { !m.asleep || hypot(m.x - b.x, m.y - b.y) > w * 1.2f }; asleep = false; face = "sleepy"; pose = "sit"; cue("yawn"); wait(2f) }
                "tease" -> { face = "curious"; val s = side(); crouch = 0.8f; heading = if (s < 0) 0f else 180f; pose = "stand"; wait(0.5f); chase({ (m.x + s * w * 0.6f).coerceIn(area[0], area[2]) }, { m.y }, 0.35f, 0.1f, 8f); crouch = 0f; heading = if (s < 0) 0f else 180f; lookX = m.x; lookY = m.y - w * 0.3f; cue("bat"); wait(0.35f); invite = "joke"; face = "happy"; bow = 1f; wag = 1.2f; wait(0.9f); bow = 0f; cue("voice") }
                "tag" -> { invite = "tag"; caughtT = -1f; face = "excited"; wag = 1f; val t0 = t
                    while (t - t0 < 7f && caughtT < 0f) { val tx = area[0] + Random.nextFloat() * (area[2] - area[0]); val ty = area[1] + (area[3] - area[1]) * (0.3f + 0.7f * Random.nextFloat()); if (hypot(tx - m.x, ty - m.y) < w * 1.2f) { yield(Unit); continue }; chase({ tx }, { ty }, 1.35f, 0.15f, 2.2f) { caughtT >= 0f } }
                    sit(); face = "happy"; cue("shake"); wait(1.6f) }
                "tail" -> { face = "excited"; pose = "stand"; cue("bat"); spin(if (Random.nextBoolean()) 2f else -2f, 1.7f); sit(); cue("dizzy"); wait(2.7f) }
                "leave" -> { face = "happy"; val s = if (b.x > midX) 1f else -1f; go(if (s > 0) area[2] else area[0], b.y, 1.5f); speed = 1.4f * w; heading = if (s > 0) 0f else 180f; val x0 = b.x; wait(0.9f) { this@Buddy.scene?.x = x0 + s * w * 1.3f * it }; speed = 0f; gone = true; wait(9999f) }
                else -> { sit(if (Random.nextFloat() < 0.5f) 90f else if (b.x < m.x) 50f else 130f); face = listOf(null, "happy", "curious", "content").random(); val i = listOf("groom", "yawn", "listenL", "listenR", "sniff", "wave", "").random(); if (i != "") cue(i); wait(3f + Random.nextFloat() * 3f) }
            }
        } } }

    private fun pick(): String {
        val d = hypot(mate.x - x, mate.y - y); val free = !mate.busy && !mate.carried && !mate.moving && !mate.watching
        if (mate.asleep) return "sleep"
        if (teaseAt <= 0f && free) { teaseAt = 25f + Random.nextFloat() * 40f; return if (Random.nextFloat() < 0.55f) "tag" else "tease" }
        if (d > w * 1.5f) return "near"
        return if (Random.nextFloat() < 0.12f) "tail" else if (Random.nextFloat() < 0.25f) "near" else "rest"
    }

    fun update(dt: Float) {
        teaseAt -= dt; val f = rig
        if (caughtT >= 0f) caughtT += dt
        if (held) { val k = min(1f, dt * 12f); x += (hx - x) * k; y += (hy - y) * k; what = "" }
        else {
            var s = scene
            if (petT > 0f) { petT -= dt; if (what == "sleep" && s != null) s.update(dt) }
            else {
                // друг заснул или убежал далеко — бросает мелочи и идёт к нему
                if (s != null && !leaving && what == "rest" && (mate.asleep || hypot(mate.x - x, mate.y - y) > w * 2.2f)) { scene = null; s = null }
                if (s == null || s.done) { idle -= dt; if (idle <= 0f) { idle = 0.3f; begin(pick()); s = scene } }
                s?.update(dt)
            }
            if (s != null && petT <= 0f) { x = s.x; y = s.y }
        }
        val s = scene
        f.dress(s?.takeIf { petT <= 0f || what == "sleep" }, unit, held)
        if (petT > 0f && what != "sleep") { f.purr = 1f; f.expression = "content" }
        f.lookTarget = if (s == null || s.asleep) null else { val lx = if (s.lookX.isNaN()) (if (petT > 0f) x else mate.x) else s.lookX; val ly = if (s.lookY.isNaN()) (if (petT > 0f) y else mate.y - w * 0.35f) else s.lookY; floatArrayOf(200f + (lx - x) / unit, 392f + (ly - y) / unit) }
        f.update(dt)
    }
}

/** Показать сценку на рисунке: повороты, поза, лицо, вещи. [unit] — пикселей в единице рига. */
fun DrawnFox.dress(s: Scene?, unit: Float, held: Boolean = false) {
    hang = if (held) 1f else 0f
    if (s == null || held) { speed = 0f; sit = 1f; lie = 0f; sleep = 0f; bow = 0f; crouch = 0f; stretch = 0f; lift = 0f; sink = 0f; purr = 0f; headTurn = 0f; heading = if (held) 62f else 90f; expression = if (held) "surprised" else "happy"; wag = 0.6f; wagHz = 1.2f; prop = ""; mouth = ""; dip = 0f; blanket = false; return }
    heading = s.heading; speed = s.speed / unit; sit = if (s.pose == "sit") 1f else 0f; lie = if (s.pose == "lie") 1f else 0f; sleep = if (s.asleep) 1f else 0f
    expression = s.face ?: "neutral"; prop = s.prop; mouth = s.mouth; amount = s.amount; dip = s.dip; sink = s.sink; lift = s.lift * 400f / SCALE_W; crouch = s.crouch; bow = s.bow; stretch = s.stretch
    purr = s.purr; headTurn = s.headTurn; if (s.groove > 0f || !phones) groove = s.groove; blanket = s.blanket; wag = s.wag; wagHz = if (s.wag > 0.8f) 2f else 1f; shadow = if (s.sink > 1f) 0f else 1f
    if (s.asleep) phones = false
    while (true) { val i = s.takeImpulse() ?: break; if (i != "land") impulse(i) }
}
private const val SCALE_W = DrawnFox.SCALE
