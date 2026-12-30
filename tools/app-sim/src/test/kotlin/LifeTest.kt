import android.view.MotionEvent
import com.teamcargo.pomogayka.*
import com.teamcargo.pomogayka.rig.Scene
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

private const val PHONE = "w411dp-h869dp-xxhdpi"
/** Прожить с хозяином разные дела и посмотреть, не застревает ли питомец в одном состоянии. */
abstract class Living {
    protected class Watch(val p: Phone) {
        val log = LinkedHashMap<String, Float>(); var name = ""; var since = 0L; var longest = 0f; var longestName = ""
        val still = HashMap<String, Float>(); private var pose = ""; private var poseAt = 0L; var frozen = 0f; var frozenName = ""; val order = ArrayList<String>()
        fun state(): String { val b = p.brain!!; val s = p.get<Scene?>(b, "scene"); val at = p.get<String>(b, "attending"); val last = b.javaClass.getDeclaredMethod("getLastPlan").apply { isAccessible = true }.invoke(b) as String
            return if (at != "") "вместе:$at" else if (s != null) s.javaClass.simpleName else if (p.get(b, "sleeping")) "спит" else last }
        fun look() {
            val n = p.now; val s = state(); if (s != name) { if (name != "") end(n); name = s; since = n; order += s }
            // поза: место, как сидит, куда повёрнут; если совсем не меняется — застыл
            val v = p.view!!; val sc = v.scene; val q = "${p.params.x / 6},${p.params.y / 6},${sc?.pose ?: v.pose},${((sc?.heading ?: v.headingTo).let { if (it.isNaN()) 90f else it } / 25).toInt()},${v.frame},${v.prop}"
            if (q != pose) { if (n - poseAt > frozen * 1000 && poseAt > 0) { frozen = (n - poseAt) / 1000f; frozenName = name }; pose = q; poseAt = n }
        }
        fun end(n: Long) { val d = (n - since) / 1000f; log[name] = (log[name] ?: 0f) + d; if (d > longest) { longest = d; longestName = name } }
        fun report(title: String): String { end(p.now); since = p.now; val all = log.values.sum(); if ((p.now - poseAt) / 1000f > frozen) { frozen = (p.now - poseAt) / 1000f; frozenName = name }
            return "%-26s дольше всего %5.0f с (%s), в одной позе %4.0f с (%s), занятий %d, смен в минуту %.1f\n    %s".format(title, longest, longestName, frozen, frozenName, log.size, order.size / (all / 60), log.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${(it.value / all * 100).toInt()}%" }) }
    }
    protected fun run(title: String, min: Float, hour: Int = 12, pet: String = "fox", set: Map<String, String> = emptyMap(), limit: Float = 95f, seed: Int = 1, act: (Phone, Float) -> Unit = { _, _ -> }) {
        val p = Phone(hour, pet, set); p.send(null); p.live(4f); val w = Watch(p); val t0 = p.now
        p.live(min * 60 * (System.getProperty("sim.hours").toFloatOrNull() ?: 0.35f)) { act(p, (p.now - t0) / 1000f); w.look() }
        println(w.report(title)); if (System.getProperty("sim.out") == "log") p.journal().forEach { println("      $it") }
        assertTrue("$title: залип в «${w.longestName}» на ${w.longest} с", w.longest <= limit)
        assertTrue("$title: застыл на ${w.frozen} с", w.frozen <= limit); p.service.onDestroy()
    }
    protected fun every(p: Phone, sec: Float) = Random.nextFloat() < Phone.STEP / 1000f / sec
    protected val att = { p: Phone -> p.brain!!.att }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class AloneTest : Living() {
    @Test fun alone() { for (pet in listOf("fox", "cat", "dog")) run("один, $pet", 20f, pet = pet) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class NightTest : Living() {
    @Test fun night() = run("один ночью", 40f, hour = 1, limit = 260f)
    @Test fun call() = run("говорит по телефону", 15f) { p, _ -> p.app.getSystemService(android.media.AudioManager::class.java).mode = android.media.AudioManager.MODE_IN_CALL }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class TypeTest : Living() {
    @Test fun typing() = run("печатает полчаса", 30f) { p, t -> if (t % 60 < 50 && every(p, 0.25f)) att(p).key(p.now) }
    @Test fun reading() { var next = 0f; run("читает полчаса", 30f) { p, t -> if (t > next) { next = t + 8f + Random.nextFloat() * 12f; att(p).scroll(p.now) } } }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class ScrollTest : Living() {
    @Test fun scrolling() = run("листает полчаса", 30f) { p, _ -> if (every(p, 2f)) { p.touch(MotionEvent.ACTION_OUTSIDE, 0f, 0f); att(p).scroll(p.now) } }
    @Test fun game() = run("играет в игру", 25f) { p, _ -> att(p).open("game", p.now); if (every(p, 0.7f)) p.touch(MotionEvent.ACTION_OUTSIDE, 0f, 0f) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class VideoTest : Living() {
    @Test fun video() = run("смотрит кино", 30f) { p, t -> if (t < 0.06f) p.send(FloatingAssistantService.WATCH) }
    @Test fun ballStays() = run("клубок лежит", 25f) { p, t -> if (t < 0.05f) p.brain!!.giveBall() }
    /** «Кино вместе» сразу после чтения: зовут — значит, не время отдыхать. */
    @Test fun calledRightAfterReading() { val p = Phone(); p.send(null); p.live(12f); val c = p.get<com.teamcargo.pomogayka.rig.Company>(p.brain!!, "company"); var tries = 0
        repeat(40) { if (tries < 6 && p.get<Scene?>(p.brain!!, "scene") == null && !p.brain!!.asleep) { tries++; c.begin("read", p.now); c.end(p.now); val n = p.journal().count { it.endsWith("— video") }
                p.send(FloatingAssistantService.WATCH); p.live(9f); assertTrue("на кнопку не откликнулся за 9 секунд", p.journal().count { it.endsWith("— video") } > n); p.send(FloatingAssistantService.WATCH) }; p.live(12f) }
        assertTrue("ни разу не проверили", tries > 2) }

}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class ExtrasTest : Living() {
    @Test fun allExtras() = run("все дополнения, музыка", 30f, set = "f_sound f_memory f_growth f_care f_games f_outfit f_friend f_remind f_device".split(' ').associateWith { "1" }, limit = 130f) { p, t -> if (every(p, 6f)) p.touch(MotionEvent.ACTION_OUTSIDE, 0f, 0f) }
    /** Попросили уложить, и в тот же миг друг зовёт в догонялки: просьба хозяина важнее. */
    @Test fun askBeatsFriend() { val p = Phone(set = mapOf("f_friend" to "1", "f_care" to "1")); p.send(null); p.live(12f); var tries = 0
        repeat(12) { val b = p.brain!!; if (p.get<Any?>(b, "scene") == null) { tries++; b.playFromButton("bed")
                val f = com.teamcargo.pomogayka.rig.Buddy("cat", null, 300f, 900f, 200f) { floatArrayOf(0f, 0f, 1000f, 1800f) }; f.javaClass.getDeclaredField("invite").apply { isAccessible = true }.set(f, "tag"); b.tell(f)
                p.live(12f); assertTrue("друг перебил просьбу", p.journal().count { it == "сценка: bed" } >= tries); p.touch(MotionEvent.ACTION_OUTSIDE, 0f, 0f); b.playFromButton("food") }; p.live(20f) }
        assertTrue("ни разу не проверили", tries > 2) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class MonkeyTest : Living() {
    /** Случайные пальцы: тычут, гладят, хватают, бросают, трясут, гасят экран, жмут все кнопки. Ничего не падает и не застревает. */
    @Test fun monkey() {
        for (seed in 1..3) {
            val r = Random(seed); val p = Phone(set = "f_care f_games f_friend f_memory f_sound f_remind".split(' ').associateWith { "1" }); p.send(null); p.live(3f)
            val cmds = listOf("PET", "BALL", "BALL_OFF", "CLIMB", "GAG", "BALL_SWITCH", "WATCH", "FEED", "BATH", "BED", "HIDE", "FETCH", "TAIL", "VOICE", "CALL", "BASKET")
            repeat(150) { i ->
                if (p.view == null) { p.live(2f); p.send(FloatingAssistantService.CALL); p.live(3f) }
                val c = p.centre(); val what = r.nextInt(9)
                try { when (what) {
                    0 -> { p.touch(0, c[0], c[1]); p.live(0.06f); p.touch(1, c[0], c[1]) }
                    1 -> { p.touch(0, c[0], c[1]); repeat(12) { p.live(0.05f); p.touch(2, c[0] + (if (it % 2 == 0) 60f else -60f), c[1]) }; p.touch(1, c[0], c[1]) }
                    2 -> { p.touch(0, c[0], c[1]); p.live(0.7f); repeat(r.nextInt(5, 40)) { p.touch(2, r.nextFloat() * 1200, r.nextFloat() * 2500); p.live(0.05f) }; p.touch(1, r.nextFloat() * 1200, r.nextFloat() * 2500) }
                    3 -> { p.touch(0, c[0], c[1]); p.live(0.05f); p.touch(2, c[0] + 200, c[1]); p.touch(1, c[0] + 260, c[1]) }
                    4 -> { p.touch(0, c[0], c[1]); repeat(20) { p.live(0.06f); p.touch(2, c[0] + it * 40, c[1] - it * 30) }; p.touch(3, c[0], c[1]) }
                    5, 6 -> p.send("com.teamcargo.pomogayka." + cmds[r.nextInt(cmds.size)])
                    7 -> { if (r.nextFloat() < 0.4f) { p.touch(0, c[0], c[1]); p.live(0.6f) }; p.brain?.onScreenOff(); p.live(1f); p.brain?.onUnlock(r.nextLong(1000, 9_000_000)) }
                    else -> repeat(8) { p.touch(4, 0f, 0f); p.live(0.3f) }
                } } catch (e: Throwable) { throw AssertionError("семя $seed, шаг $i, действие $what", e) }
                p.live(r.nextFloat() * 5f)
                val v = p.view; if (v != null) { val q = p.params; assertTrue("за экраном: ${q.x},${q.y}", q.x in 0..(1233 - q.width + 2) && q.y in 0..(2607 - q.height + 2)) }
            }
            if (p.view == null) { p.send(FloatingAssistantService.CALL); p.live(12f) }
            p.live(150f); val w = Watch(p); p.live(240f) { w.look() }; println(w.report("после тряски $seed")); assertTrue("после тряски застрял: ${w.longestName}", w.longest <= 135f); p.service.onDestroy()
        }
    }
}


/** Начали листать посреди любого занятия — доходит до уголка, а не садится там, где застали. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = PHONE)
class CornerTest : Living() {
    @Test fun corner() {
        var bad = 0; var n = 0
        for (k in 0 until 40) {
            val p = Phone(); p.send(null); p.live(8f + k * 2.3f); var at = 0L; val b = p.brain!!; var before = ""
            fun plan() = b.javaClass.getDeclaredMethod("getLastPlan").apply { isAccessible = true }.invoke(b) as String
            var last = plan()
            for (i in 0 until 1200) { if (i % 20 == 0) att(p).scroll(p.now); p.step(); if (at == 0L && p.get<String>(b, "attending") != "") { at = p.now; before = last }; if (at == 0L) last = plan(); if (at != 0L && p.now - at > 8000) break }
            if (at != 0L) { n++; val q = p.params; val ok = q.y > 2607 * 0.6f && (q.x < 80 || q.x + q.width > 1233 - 80); if (!ok) { bad++; println("не дошёл: был занят «$before», теперь ${q.x},${q.y}, вместе «${p.get<String>(b, "attending")}»\n   " + p.journal().takeLast(4).joinToString("\n   ")) } }
            p.service.onDestroy()
        }
        println("подсел $n раз, не дошёл $bad"); assertTrue("не дошёл до уголка: $bad из $n", bad == 0)
    }
}
