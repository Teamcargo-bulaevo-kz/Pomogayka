package com.teamcargo.pomogayka.rig

import java.util.Calendar
import kotlin.random.Random

/** Который час и какой день. */
class Clock(val month: Int, val day: Int, val hour: Int, val minute: Int, val date: String) {
    val minutes get() = hour * 60 + minute
    companion object { fun at(ms: Long): Clock { val c = Calendar.getInstance(); c.timeInMillis = ms; val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
        return Clock(m, d, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), "${c.get(Calendar.YEAR)}-$m-$d") } }
}

/** Где сейчас питомец и где можно ходить — всё, что нужно сценке. */
class Place(val x: Float, val y: Float, val w: Float, val area: FloatArray, val spots: List<FloatArray> = emptyList())

/** То, чего пора заняться прямо сейчас: [kind] сценки, картинка записки и слова. */
class Need(val kind: String, val icon: String = "", val text: String = "")

/**
 * Дополнения из [Feature]: помнит, напоминает, просит, замечает зарядку. Сам ничего не рисует и не двигает —
 * говорит, какую сценку показать. Всё, что выключено, здесь просто молчит.
 */
class Life(val opt: Options, val mem: Memory) {
    val album = Album(opt.store)
    private val needs = ArrayDeque<Need>()
    private fun need(n: Need) { if (needs.none { it.kind == n.kind && it.icon == n.icon }) needs += n }
    /** Очень важное (записка) будит спящего, остальное — нет. */
    fun urgent(asleep: Boolean): Need? { val i = needs.indexOfFirst { !asleep || it.kind == "note" }; return if (i < 0) null else needs.removeAt(i) }
    fun ask(kind: String) { needs.addFirst(Need(kind)) }

    // ------------------------------------------------------------------ раз в секунду
    private var drink = 0; private var sick = 0
    /** [here] — экран включён и им пользуются. */
    fun second(now: Long, here: Boolean) {
        val c = Clock.at(now)
        if (opt.on(Feature.REMIND)) {
            if (opt.lessonEnd in 1..now) { opt.lessonEnd = 0L; need(Need("note", "clock", listOf("Дзынь! Время вышло — отдохни 🎉", "Таймер! Ты молодец, перерыв ⏰").random())) }
            if (here) {
                drink++
                if (opt.water > 0 && drink >= opt.water * 60) { drink = 0; if (c.hour in 7..21) need(Need("note", "water", listOf("Попей водички 💧", "Я принёс записку: пора попить 💧").random())) }
                bedAt()?.let { b -> val late = (c.minutes - b + 1440) % 1440; val night = Clock.at(now - 12 * 3_600_000L).date      // одна ночь — одна записка, даже после полуночи
                    if (late < 180 && opt.store.text("r_bed_day") != night) { opt.store.put("r_bed_day", night); need(Need("note", "bed", listOf("Пора спать 🌙 Завтра поиграем ещё", "Уже поздно… Баиньки? 🌙").random())) } }
            }
        } else drink = 0
        if (here && opt.on(Feature.MEMORY) && sick++ % 60 == 0) mem.seen(now, c.date, c.hour)
        if (opt.on(Feature.MEMORY) && mem.hurtUntil > now && !sulked) { sulked = true; need(Need("sulk")) }
        if (mem.hurtUntil <= now) sulked = false
    }
    private var sulked = false
    private fun bedAt(): Int? = opt.bed.split(':').takeIf { it.size == 2 }?.let { (it[0].toIntOrNull() ?: return null) * 60 + (it[1].toIntOrNull() ?: return null) }

    /** Ты вернулся: пора ли бежать встречать. Вызывать до [second]. */
    fun arrive(now: Long): Need? {
        if (!opt.on(Feature.MEMORY) || mem.lastSeen == 0L) return null
        val h = mem.awayHours(now); if (h < 3f) return null
        val text = when { h > 48f -> "Наконец-то! Я так скучал! 🧡"; mem.usual(Clock.at(now).hour) -> "Я знал, что ты сейчас придёшь! 🧡"; h > 12f -> "Доброго дня! Я скучал 🧡"; else -> "Ты вернулся! 🧡" }
        return Need(if (h > 10f) "joy!" else "joy", text = text)
    }
    fun petted(fx: Float, fy: Float) { album.add(Sticker.PET); if (opt.on(Feature.MEMORY)) mem.petted(fx, fy) }
    /** Сильно трясли. */
    fun shaken(now: Long) { if (opt.on(Feature.MEMORY)) { mem.hurt(now); sulked = false } }
    val sulking get() = sulked && mem.hurtUntil > System.currentTimeMillis()

    // ------------------------------------------------------------------ телефон
    private var plugged: Boolean? = null; private var lowSaid = false; private var level = 1f
    fun power(charging: Boolean, lev: Float) {
        level = lev; val was = plugged; plugged = charging
        if (charging || lev > 0.25f) lowSaid = false
        if (!opt.on(Feature.DEVICE)) return
        if (was == false && charging) need(Need("charge"))
        if (!charging && lev <= 0.15f && !lowSaid) { lowSaid = true; need(Need("battery")) }
    }
    private val air = ArrayDeque<Pair<Long, Float>>(); private var rainAt = -1L
    /** Давление воздуха, гПа: если за три часа заметно упало — к дождю. */
    fun pressure(now: Long, hpa: Float) {
        if (!opt.on(Feature.DEVICE) || hpa !in 700f..1100f) return
        if (air.isEmpty() || now - air.last().first > 600_000) air += now to hpa
        while (air.isNotEmpty() && now - air.first().first > 3 * 3_600_000L) air.removeFirst()
        // лифт и лестница меняют давление рывком, погода — понемногу
        val steady = air.zipWithNext().all { (a, b) -> kotlin.math.abs(a.second - b.second) < 1.2f }
        if (air.size >= 6 && steady && air.first().second - air.last().second > 2f && (rainAt < 0 || now - rainAt > 8 * 3_600_000L)) { rainAt = now; need(Need("rain")) }
    }

    // ------------------------------------------------------------------ чем заняться от скуки
    /** Занятия дополнений и насколько их хочется: название → вес. */
    fun ideas(now: Long, bored: Float): List<Pair<String, Float>> {
        val o = ArrayList<Pair<String, Float>>()
        if (opt.on(Feature.GAMES)) { o += "hide" to 0.25f + 0.5f * bored; o += "tail" to 0.3f }
        if (opt.on(Feature.CARE) && now - mem.asked > 2 * 3_600_000L) wish(now)?.let { o += "ask:$it" to 0.8f }
        if (opt.on(Feature.MEMORY)) { mem.favourite()?.let { o += "spot" to 0.25f + 0.4f * bored } }
        return o
    }
    private fun wish(now: Long): String? = when { now - mem.fed > 5 * 3_600_000L -> "food"; now - mem.washed > 48 * 3_600_000L -> "bath"; Clock.at(now).let { it.hour >= 21 || it.hour < 6 } -> "bed"; else -> null }

    /** Сценка по названию; null — такой нет или нельзя. */
    fun scene(n: Need, p: Place, now: Long): Scene? = with(p) {
        when {
            n.kind == "note" -> NoteScene(x, y, w, area, n.icon, n.text)
            n.kind == "joy" || n.kind == "joy!" -> JoyScene(x, y, w, area, n.text, n.kind == "joy!")
            n.kind == "sulk" -> SulkScene(x, y, w, area, 24f)
            n.kind in setOf("charge", "battery", "rain") -> DeviceScene(x, y, w, area, n.kind, level)
            n.kind == "hide" -> if (spots.isEmpty()) null else HideScene(x, y, w, area, spots)
            n.kind == "tail" -> TailScene(x, y, w, area)
            n.kind.startsWith("ask:") -> { mem.asked = now; AskScene(x, y, w, area, n.kind.substring(4)) }
            n.kind == "food" -> EatScene(x, y, w, area)
            n.kind == "bath" -> BathScene(x, y, w, area)
            n.kind == "bed" -> BedScene(x, y, w, area, if (Clock.at(now).let { it.hour >= 20 || it.hour < 7 }) 900f else 120f)
            n.kind == "dance" -> DanceScene(x, y, w, area, 9f + Random.nextFloat() * 8f)
            n.kind == "spot" -> mem.favourite()?.let { WaitScene(x, y, w, area, area[0] + (area[2] - area[0]) * it[0], area[1] + (area[3] - area[1]) * it[1], listOf("", "Вот тут меня обычно гладят 🐾", "Погладишь?").random()) }
            else -> Whims.scene(n.kind, p)
        }
    }
    /** Сценка кончилась или её прервали. */
    fun finished(s: Scene, now: Long) {
        when (s) { is AskScene -> if (s.granted) ask(s.wish); is EatScene -> if (s.full) { mem.fed = now; album.add(Sticker.FEED) }; is BathScene -> if (s.clean) { mem.washed = now; album.add(Sticker.BATH) }
            is HideScene -> if (s.found > 0) album.add(Sticker.HIDE); is FetchScene -> if (s.brought) album.add(Sticker.FETCH); is TagScene -> if (s.done) album.add(Sticker.TAG); is BedScene -> if (s.slept) album.add(Sticker.SLEEP); else -> {} }
    }

    // ------------------------------------------------------------------ вид
    fun dress(rig: DrawnFox, now: Long, reading: Boolean) {
        val c = Clock.at(now); val o = opt.outfit(c.month, c.day, c.hour)
        rig.wear = if (reading && o.eyes == "") o.copy(eyes = "glasses") else o
        rig.grow = if (opt.on(Feature.GROWTH)) mem.grown(now) else 1f
    }
}
