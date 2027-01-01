import com.teamcargo.pomogayka.rig.*
import java.awt.Point
import javax.swing.SwingUtilities
import kotlin.random.Random

/**
 * Ускоренная жизнь на компьютере: `--life минут [alone|type|read|video|game|mouse|all] [cat]`.
 * Время и мышь ненастоящие, настройки пользователя не трогаются. Показывает, чем питомец занимался и где засиделся.
 */
fun lifeTest(minutes: Float, what: String, pet: String) {
    var bad = 0
    for (w in if (what == "all") listOf("alone", "type", "read", "video", "game", "mouse") else listOf(what)) SwingUtilities.invokeAndWait {
        val real = System.nanoTime(); var now = java.util.Calendar.getInstance().apply { set(2026, 5, 17, 13, 0, 0) }.timeInMillis; val b = screenBounds(); val m = Point(b.centerX.toInt(), b.centerY.toInt()); var tx = m.x; var ty = m.y; var rest = 0
        nowMs = { now }; mouseAt = { Point(m) }
        val fox = Fox(Options(PrefStore(prefs, HashMap()))); fox.demo = if (w in listOf("type", "read", "video", "game")) w else "none"; if (pet != "") fox.show(pet); fox.call()
        val sum = LinkedHashMap<String, Float>(); var name = ""; var len = 0f; var top = 0f; var topName = ""; var n = 0; val dt = 0.04f
        for (i in 0 until (minutes * 60 / dt).toInt()) {
            now += 40
            if (w == "mouse") { if (rest > 0) rest-- else { val dx = tx - m.x; val dy = ty - m.y; if (dx * dx + dy * dy < 900) { tx = b.x + Random.nextInt(b.width); ty = b.y + Random.nextInt(b.height); rest = Random.nextInt(10, 120) } else m.translate(dx / 8 + Integer.signum(dx), dy / 8 + Integer.signum(dy)) } }
            if (i % 9000 == 8999) fox.setSize(listOf("s", "m", "l").random())      // раз в шесть минут другого размера
            fox.update(dt); val s = fox.doing()
            if (s != name) { if (LOG && name != "") println("   %-14s %.0f с".format(name, len)); name = s; len = 0f; n++ }; len += dt; sum[s] = (sum[s] ?: 0f) + dt; if (len > top) { top = len; topName = s }
        }
        val all = sum.values.sum(); if (top > 125f) bad++
        println("%-6s дольше всего %3.0f с (%s), занятий %d, смен в минуту %.1f, посчитано за %.0f с%n   %s".format(w, top, topName, sum.size, n / minutes, (System.nanoTime() - real) / 1e9, sum.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${(it.value / all * 100).toInt()}%" }))
        fox.gone()
    }
    println(if (bad == 0) "не залипает" else "ЗАЛИПАЕТ: $bad"); System.exit(if (bad == 0) 0 else 1)
}
