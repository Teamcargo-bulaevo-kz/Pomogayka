package com.teamcargo.pomogayka.rig

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Составлять хозяину компанию — но не приклеиваться: посидел рядом, отошёл по своим делам, вернулся.
 * Одно и то же место и поза держатся не дольше минуты, даже если хозяин занят одним делом весь вечер.
 */
class Company(private val rnd: Random = Random.Default) {
    /** with — делает то же самое в уголке, peek — подошёл посмотреть, что там у хозяина. */
    var style = "with"; private set
    private var last = ""; private var visits = 0
    private var began = 0L; private var till = 0L; private var rest = 0L; private var ended = -60_000L; private var forced = false
    private fun span(a: Int, b: Int) = rnd.nextInt(a, b) * 1000L

    /** Пора ли подсесть. Новое занятие интересно сразу, а к прежнему возвращается, когда отдохнёт. */
    fun wants(m: String, now: Long) = m != "" && (m == asked && now < askedTill || now >= rest || m != last && now - ended > 6_000)
    private var asked = ""; private var askedTill = 0L
    /** Хозяин позвал сам, кнопкой: отдыхать после прошлого занятия не время. */
    fun called(m: String, now: Long) = m != "" && m == asked && now < askedTill
    fun ask(m: String, now: Long) { asked = m; askedTill = now + 20_000 }
    fun begin(m: String, now: Long) {
        if (m == asked) { asked = ""; forced = true }
        if (m != last || now - ended > 180_000) { last = m; visits = 0 }
        style = when { forced -> "with"; m == "call" -> "with"; m == "type" -> if (visits == 0 || rnd.nextFloat() < 0.45f) "peek" else "with"; else -> if (visits > 0 && rnd.nextFloat() < 0.4f) "peek" else "with" }
        forced = false; visits++; began = now
        till = now + when (m) { "type" -> span(14, 28); "read" -> span(18, 34); "game" -> span(14, 28); "video" -> span(20, 38); "call" -> span(30, 55); else -> span(12, 24) }
    }
    /** Дошёл до места: дорога не считается. */
    fun arrived(now: Long) { till += (now - began).coerceIn(0L, 12_000L); began = now }
    /** Насиделся — пора размяться. */
    fun enough(now: Long) = now >= till
    /** Встал: сам насиделся или хозяин закончил. */
    fun end(now: Long) { ended = now; rest = now + if (last == "call") span(10, 20) else span(14, 34) }
    /** Посмотрел: теперь либо сядет делать то же самое, либо пойдёт дальше. */
    fun looked(now: Long) { ended = now; if (last == "type" || rnd.nextFloat() < 0.5f) { forced = true; rest = now } else rest = now + span(12, 28) }
    /** Занят своим (спит, бегает за пальцем) — к прежнему занятию хозяина не возвращается до [until]. */
    fun pause(until: Long) { if (until > rest) rest = until }
}

/** Помнит последние занятия, чтобы не повторяться. */
class Diary {
    private val names = ArrayDeque<String>()
    val last get() = names.lastOrNull() ?: ""
    fun add(n: String) { names.addLast(n); while (names.size > 5) names.removeFirst() }
    /** Во сколько раз меньше хочется: только что было — совсем не хочется. */
    fun taste(n: String): Float { val i = names.lastIndexOf(n); return if (i < 0) 1f else when (names.size - 1 - i) { 0 -> 0f; 1 -> 0.12f; 2 -> 0.3f; 3 -> 0.55f; else -> 0.8f } }
}

/** Занятия, которые он придумывает себе сам, без всяких дополнений. */
object Whims {
    /** Название → насколько хочется. [bored], [energy] — 0..1. */
    fun list(pet: String, bored: Float, energy: Float, night: Boolean): List<Pair<String, Float>> = listOf(
        "nap" to (if (night) 0.7f else 0.10f + 0.30f * bored + 0.7f * (0.6f - energy).coerceAtLeast(0f)) * (if (pet == "cat") 1.4f else 1f),
        "zoom" to (if (night) 0.05f else 0.12f + 0.45f * bored) * energy * (if (pet == "dog") 1.3f else 1f),
        "bug" to (0.18f + 0.45f * bored) * energy * (if (pet == "cat") 1.4f else 1f),
        "dig" to (0.10f + 0.30f * bored) * energy * (when (pet) { "dog" -> 1.6f; "fox" -> 1.2f; else -> 0.4f }),
        "edge" to 0.14f + 0.15f * bored
    )
    fun scene(kind: String, p: Place): Scene? = with(p) {
        when (kind) {
            "nap" -> NapScene(x, y, w, area, 24f + Random.nextFloat() * 42f)
            "zoom" -> ZoomScene(x, y, w, area)
            "bug" -> BugScene(x, y, w, area)
            "dig" -> DigScene(x, y, w, area)
            "edge" -> EdgeScene(x, y, w, area)
            else -> null
        }
    }
}

/** Прилёг вздремнуть: выбрал место, потоптался, уснул; во сне дёргает ушком и переворачивается. Просыпается сам. */
class NapScene(x: Float, y: Float, w: Float, area: FloatArray, private val sec: Float) : Scene(x, y, w, area) {
    override val wantsTouch get() = asleep
    override suspend fun SequenceScope<Unit>.play() {
        face = "sleepy"; sit(); cue("yawn"); wait(2.2f)
        val s = if (Random.nextFloat() < 0.7f) -inward else inward
        if (Random.nextFloat() < 0.75f) go(if (s > 0) area[2] else area[0], area[1] + (area[3] - area[1]) * (0.75f + 0.25f * Random.nextFloat()), 0.5f)
        spin(if (Random.nextBoolean()) 1f else -1f, 1.6f); var side = if (inward > 0) 1f else -1f
        pose = "lie"; heading = 90f - side * 25f; wag = 0.1f; lookX = Float.NaN; wait(1.4f); face = "content"; wait(0.8f); asleep = true; wag = 0f; touched = false
        val t0 = t; var woke = false
        while (t - t0 < sec && !woke) {
            woke = waitFor(6f + Random.nextFloat() * 8f) { touched }; if (woke) break
            if (Random.nextFloat() < 0.35f) cue("flick") else { side = -side; val h0 = heading; val h1 = 90f - side * 25f; wait(1.3f) { heading = h0 + (h1 - h0) * it * it * (3f - 2f * it) } }
        }
        asleep = false; face = if (woke) "surprised" else "sleepy"; if (woke) cue("flick"); wait(0.8f); sit(); cue("yawn"); wait(2.2f)
        pose = "stand"; bow = 1f; heading = if (inward > 0) 25f else 155f; face = "content"; wait(1.3f); bow = 0f; cue("shake"); face = "happy"; wait(0.9f)
    }
}

/** Носится как угорелый: от края к краю, с заносами, потом падает отдышаться. */
class ZoomScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        face = "excited"; wag = 1.3f; bow = 1f; pose = "stand"; heading = if (inward > 0) 25f else 155f; cue("voice"); wait(0.8f); bow = 0f
        var side = inward
        repeat(Random.nextInt(3, 6)) {
            val far = if (side > 0) area[2] else area[0]; val x1 = this@ZoomScene.x + (far - this@ZoomScene.x) * (0.55f + 0.45f * Random.nextFloat())
            go(x1, (y + (Random.nextFloat() * 2f - 1f) * w * 1.6f), 2.0f); crouch = 0.6f; wait(0.16f); crouch = 0f; side = -side
        }
        if (Random.nextFloat() < 0.5f) spin(if (side > 0) 1.5f else -1.5f, 0.9f)
        pose = "lie"; heading = 90f; face = "happy"; lookX = Float.NaN; wait(2.6f); sit(); cue("shake"); wait(1f)
    }
}

/** Заметил жучка: следит, крадётся, прыгает — а тот удирает. */
class BugScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        var dir = inward; var bx = this@BugScene.x + dir * w * 0.9f; face = "curious"; pose = "sit"; heading = 90f - dir * 45f; cue("quest"); lookY = y
        waitFor(1.6f, { bx += dir * w * 0.25f * dt; lookX = bx }) { false }
        repeat(Random.nextInt(2, 4)) {
            if (bx !in area[0]..area[2]) { dir = -dir; bx = this@BugScene.x + dir * w * 0.8f }
            heading = if (dir > 0) 0f else 180f; pose = "stand"; face = "excited"; wag = 1.2f; lookX = bx; lookY = y
            wait(0.75f) { crouch = 0.75f + 0.08f * kotlin.math.sin(it * 24f) }; crouch = 0f
            jump(0.16f, 0.36f, (bx - this@BugScene.x).coerceIn(-w, w) * 0.8f); cue("bat"); wait(0.55f)
            dir = if (Random.nextFloat() < 0.3f) -dir else dir; bx = this@BugScene.x + dir * w * 1f; lookX = bx; face = "surprised"; wait(0.5f)
        }
        // улетел: провожает взглядом вверх
        pose = "sit"; heading = 90f - dir * 30f; lookX = this@BugScene.x + dir * w * 2f; lookY = y - w * 3f; face = "curious"; wait(1.3f)
        sit(); face = if (Random.nextFloat() < 0.4f) "annoyed" else "happy"; wait(1.1f)
    }
}

/** Копает: нюхает, роет передними лапами — и радуется находке. */
class DigScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        val s = inward; pose = "stand"; heading = if (s > 0) 20f else 160f; face = "curious"; lookX = this@DigScene.x + s * w * 0.6f; lookY = y + w * 0.2f
        repeat(2) { cue("sniff"); wait(0.8f); go(this@DigScene.x + s * w * 0.18f, y, 0.4f); heading = if (s > 0) 20f else 160f }
        face = "excited"; wag = 1.2f; repeat(2) { bow = 0.55f; repeat(9) { cue(if (it % 2 == 0) "stepL" else "stepR"); if (it % 3 == 0) cue("land"); wait(0.17f) }; bow = 0f; cue("sniff"); wait(0.7f) }
        cue("bulb"); face = "surprised"; wait(0.8f); sit(); face = "happy"; cue("hearts"); say("Нашёл! …Ой, это пиксель", "Клад! Почти", ""); wait(1.8f)
    }
}

/** Обходит владения: дошёл до края, выглянул наружу, пошёл к другому. */
class EdgeScene(x: Float, y: Float, w: Float, area: FloatArray) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        var s = -inward; val gy = area[1] + (area[3] - area[1]) * (0.5f + 0.5f * Random.nextFloat())
        repeat(Random.nextInt(1, 3)) {
            face = "neutral"; go(if (s > 0) area[2] else area[0], gy, 0.6f); pose = "sit"; heading = if (s > 0) 20f else 160f; face = "curious"
            lookX = this@EdgeScene.x + s * w * 2f; lookY = gy - w * 0.4f; cue("sniff"); wait(1.6f); cue(if (s > 0) "listenR" else "listenL"); wait(1.4f)
            if (Random.nextFloat() < 0.35f) { cue("woof"); wait(0.7f) }
            s = -s
        }
        sit(); face = "happy"; wait(0.9f)
    }
}

/**
 * Бежит за пальцем (или курсором): заметил, прижался — и вдогонку, встал рядом, тронул лапкой.
 * [finger] — где палец: x, y и номер касания (сменился — палец уже в другом месте); null — пропал.
 */
class HuntScene(x: Float, y: Float, w: Float, area: FloatArray, private val sec: Float, private val finger: () -> FloatArray?) : Scene(x, y, w, area) {
    var caught = 0; private set
    override suspend fun SequenceScope<Unit>.play() {
        val me = this@HuntScene; var p = finger() ?: return
        fun see() { finger()?.let { p = it } }
        fun turn(): Float = if (p[0] > me.x) 1f else -1f
        face = "curious"; pose = "sit"; heading = 90f - turn() * 40f; lookX = p[0]; lookY = p[1]; cue("flick"); waitFor(0.45f, { see(); lookX = p[0]; lookY = p[1] }) { false }
        if (hypot(p[0] - me.x, p[1] - me.y) > w) { heading = if (turn() > 0) 0f else 180f; pose = "stand"; face = "excited"; wag = 1.3f; wait(0.5f) { crouch = 0.75f + 0.07f * kotlin.math.sin(it * 20f) }; crouch = 0f }
        val t0 = t; var seen = -1f; var idle = 0f
        while (t - t0 < sec) {
            see(); var s = -turn()
            // встаёт сбоку, а не на палец; у края экрана — с другой стороны
            if (p[0] + s * w * 0.55f !in area[0]..area[2]) s = -s
            val ty = { (p[1] + w * 0.28f).coerceIn(area[1], area[3]) }; val tx = { (p[0] + s * w * 0.55f).coerceIn(area[0], area[2]) }
            if (hypot(tx() - me.x, ty() - me.y) > w * 0.25f) { face = "excited"; wag = 1.3f; idle = 0f; chase({ see(); tx() }, { ty() }, 1.7f, 0.1f, 3f); if (t - t0 >= sec) break }
            heading = if (turn() > 0) 15f else 165f; lookX = p[0]; lookY = p[1]
            if (p[2] != seen) { seen = p[2]; idle = 0f; caught++; cue("bat"); wait(0.5f) } else { pose = "sit"; heading = 90f - turn() * 45f; face = "curious"; idle += dt; yield(Unit) }
            if (idle > 2.2f) break
        }
        sit(); if (caught > 1 || Random.nextFloat() < 0.4f) { face = "happy"; cue("hearts") } else { face = "curious"; cue("sniff") }; wait(1.5f)
    }
}

/**
 * Подошёл посмотреть, что делает хозяин: сел рядом спиной, водит носом по строчкам, оглянулся — «ого!».
 * ([px], [py]) — где сесть; [kind] — чем занят хозяин.
 */
class PeekScene(x: Float, y: Float, w: Float, area: FloatArray, private val px: Float, private val py: Float, private val kind: String) : Scene(x, y, w, area) {
    override suspend fun SequenceScope<Unit>.play() {
        val me = this@PeekScene; face = "curious"; go(px, py, if (kind == "type") 1.4f else 0.8f)
        val s = inward; pose = "sit"; heading = if (s > 0) 318f else 222f; wag = 0.7f; cue("sniff")
        fun look(u: Float, v: Float) { lookX = me.x + s * w * (0.3f + 1.7f * u); lookY = me.y - w * (1.15f - 0.35f * v) }
        when (kind) {
            "type", "read" -> repeat(3) { n -> wait(1.05f) { look(if (s > 0) it else 1f - it, n / 2f) }; if (n == 1) { cue(if (s > 0) "listenR" else "listenL") } }      // читает по строчкам
            "scroll" -> repeat(3) { wait(0.95f) { look(0.5f, it * 2.4f - 1f) } }                                                                                      // провожает ленту
            else -> repeat(3) { val u = Random.nextFloat(); look(u, Random.nextFloat()); if (it == 1) { face = "surprised"; cue("startle") }; wait(0.95f) }
        }
        headTurn = if (s > 0) 95f else -95f; face = "happy"; wait(1f); headTurn = 0f
        heading = 90f - s * 30f; lookX = Float.NaN; lookY = Float.NaN; face = listOf("happy", "surprised", "curious").random(); if (Random.nextFloat() < 0.4f) cue("bat")
        when (kind) {
            "type" -> say("О чём пишешь?", "Ого, сколько букв!", "Тут нужна запятая… наверное", "", "", ""); "scroll" -> say("Ой, а это что было?", "Листай, листай!", "", "", "")
            "read" -> say("Интересно?", "А картинки есть?", "", "", ""); "game" -> say("Давай, давай!", "Осторожно!", "", "", ""); else -> {}
        }
        wait(1.3f)
    }
}
