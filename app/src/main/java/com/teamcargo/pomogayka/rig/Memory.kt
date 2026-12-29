package com.teamcargo.pomogayka.rig

import kotlin.math.min

/**
 * Память питомца: где гладят, в какие часы приходят, когда виделись, обижен ли, сколько ему дней, когда кормили.
 * Лежит только в настройках самого приложения.
 */
class Memory(private val s: Store) {
    private fun long(k: String) = s.text(k)?.toLongOrNull() ?: 0L
    private fun ints(k: String, n: Int) = IntArray(n).also { a -> s.text(k)?.split(',')?.forEachIndexed { i, v -> if (i < n) a[i] = v.toIntOrNull() ?: 0 } }

    // ---- где гладят: экран поделён на клетки 4×6
    private val spots = ints("m_spots", GX * GY)
    fun petted(fx: Float, fy: Float) {
        val i = (fy.coerceIn(0f, 0.999f) * GY).toInt() * GX + (fx.coerceIn(0f, 0.999f) * GX).toInt()
        spots[i] += 4; if (spots[i] > 400) for (k in spots.indices) spots[k] /= 2      // старые привычки понемногу забываются
        s.put("m_spots", spots.joinToString(",")); forgive()
    }
    /** Место, где его чаще всего гладят, в долях экрана; null — ещё не запомнил. */
    fun favourite(): FloatArray? { val i = spots.indices.maxByOrNull { spots[it] } ?: return null; return if (spots[i] < 12) null else floatArrayOf((i % GX + 0.5f) / GX, (i / GX + 0.5f) / GY) }

    // ---- когда приходишь
    private val hours = ints("m_hours", 24)
    var lastSeen = long("m_seen"); private set
    private var lastDay = s.text("m_day") ?: ""
    var days = long("m_days").toInt(); private set
    /** Ты здесь: вызывается раз в минуту. [day] — дата, [hour] — час. */
    fun seen(now: Long, day: String, hour: Int) {
        if (day != lastDay) { lastDay = day; days++; came = 0; s.put("m_day", day); s.put("m_days", days.toString()) }
        if (came and (1 shl hour) == 0) { came = came or (1 shl hour); hours[hour] += 1; if (hours.max() > 60) for (k in hours.indices) hours[k] /= 2; s.put("m_hours", hours.joinToString(",")) }
        lastSeen = now; s.put("m_seen", now.toString())
    }
    private var came = 0
    /** В этот час ты обычно приходишь. */
    fun usual(hour: Int) = days >= 3 && hours[hour] * 2 >= days.coerceAtMost(60)
    fun awayHours(now: Long) = if (lastSeen == 0L) 0f else (now - lastSeen) / 3_600_000f
    fun usualHours() = (0..23).filter { usual(it) }

    // ---- обида: проходит сама, а если погладить — сразу
    var hurtUntil = 0L; private set
    fun hurt(now: Long) { hurtUntil = now + 90_000 }
    fun forgive() { hurtUntil = 0L }

    // ---- рост: день рождения — когда включили «Растёт»
    var born: Long get() = long("m_born"); set(v) = s.put("m_born", v.toString())
    fun ageDays(now: Long) = if (born == 0L) 0f else ((now - born).coerceAtLeast(0L)) / DAY
    /** 0 — малыш, 1 — взрослый. */
    fun grown(now: Long): Float { if (born == 0L) born = now; return min(1f, ageDays(now) / GROW_DAYS) }

    // ---- забота
    var fed: Long get() = long("m_fed"); set(v) = s.put("m_fed", v.toString())
    var washed: Long get() = long("m_washed"); set(v) = s.put("m_washed", v.toString())
    var asked: Long get() = long("m_asked"); set(v) = s.put("m_asked", v.toString())

    companion object { private const val GX = 4; private const val GY = 6; private const val DAY = 86_400_000f; const val GROW_DAYS = 14f }
}
