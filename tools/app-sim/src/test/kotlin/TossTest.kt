import android.view.MotionEvent
import com.teamcargo.pomogayka.rig.Album
import com.teamcargo.pomogayka.rig.Sticker
import com.teamcargo.pomogayka.PrefStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Бросок пальцем, размер, имя и альбом — на настоящем коде приложения. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = "w393dp-h830dp-xhdpi")
class TossTest {
    /** Взять на руки, подержать и отпустить на взмахе: [vx], [vy] — пикселей за кадр. */
    private fun Phone.fling(vx: Float, vy: Float, n: Int = 5) {
        var (x, y) = centre(); touch(MotionEvent.ACTION_DOWN, x, y); live(0.9f)
        x = 393f; y = 1000f; touch(MotionEvent.ACTION_MOVE, x, y); live(1f)
        repeat(n) { x += vx; y += vy; touch(MotionEvent.ACTION_MOVE, x, y); step() }
        touch(MotionEvent.ACTION_UP, x, y)
    }
    private fun Phone.ready() { send(null); live(4f); var n = 0; while ((view?.rigBusy != false) && n++ < 200) step() }

    @Test fun flies() {
        for (pet in listOf("fox", "cat", "dog")) for ((i, v) in listOf(150f to -120f, -150f to -60f, 20f to -170f).withIndex()) {
            val p = Phone(pet = pet); p.ready(); val before = p.journal().count { it.startsWith("бросили") }
            p.fling(v.first, v.second)
            val x0 = p.params.x; val y0 = p.params.y; var top = y0; var side = 0
            p.live(6f) { top = minOf(top, p.params.y); side = maxOf(side, abs(p.params.x - x0)) }
            assertEquals("$pet $i: бросок не замечен", before + 1, p.journal().count { it.startsWith("бросили") })
            val dm = p.app.resources.displayMetrics
            println("$pet $i: из $x0,$y0 поднялся на ${y0 - top}, вбок $side, теперь ${p.params.x},${p.params.y}")
            assertTrue("не взлетел", y0 - top > 40); assertTrue("за экраном", p.params.x in -p.params.width / 2..dm.widthPixels - p.params.width / 2 && p.params.y in -p.params.height / 2..dm.heightPixels)
            assertTrue("нет наклейки", Album(PrefStore(p.prefs)).has(Sticker.FLY)); p.service.onDestroy()
        }
    }
    @Test fun gentleStays() {   // просто переставили — не летит; выключено — тоже
        for (off in listOf(false, true)) {
            val p = Phone(set = if (off) mapOf("h_toss" to "0") else emptyMap()); p.ready()
            val before = p.journal().count { it.startsWith("бросили") }
            if (off) p.fling(150f, -120f) else { p.fling(12f, -8f) }
            p.live(3f); assertEquals(before, p.journal().count { it.startsWith("бросили") }); p.service.onDestroy()
        }
    }
    @Test fun sizes() {
        val w = listOf("s", "m", "l").map { s -> val p = Phone(set = mapOf("pet_size" to s)); p.ready(); p.live(20f); p.params.width.also { p.service.onDestroy() } }
        println("ширина окна: $w"); assertTrue(w[0] < w[1] && w[1] < w[2])
    }
}
