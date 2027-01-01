import com.teamcargo.pomogayka.*
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.LEGACY) @Config(sdk = [34], manifest = Config.NONE, qualifiers = "w393dp-h830dp-xhdpi")
class CallTest {
    /** Позвали смотреть кино прямо посреди лазанья или прикола. */
    @Test fun calledWhileClimbing() { var bad = 0; var n = 0; val waits = ArrayList<Long>()
        for (k in 0 until 9) { val p = Phone(pet = listOf("fox", "cat", "dog")[k % 3]); p.send(null); p.live(8f); var g = 0; while (p.view!!.rigBusy && g++ < 200) p.step()
            p.send(if (k % 2 == 0) FloatingAssistantService.CLIMB else FloatingAssistantService.GAG); p.live(2f + k % 5); n++; val c = p.journal().count { it.endsWith("— video") }; val t = p.now
            p.send(FloatingAssistantService.WATCH); while (p.now - t < 15000 && p.journal().count { it.endsWith("— video") } == c) p.step(); if (p.now - t >= 15000) bad++; waits += p.now - t; p.live(2f); p.service.onDestroy() }
        assertEquals("не откликнулся из $n, ждал: $waits", 0, bad); println("не откликнулся $bad из $n; ждал, мс: $waits") }
}
