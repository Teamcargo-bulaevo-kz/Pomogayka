import android.graphics.Bitmap
import android.graphics.Canvas
import com.teamcargo.pomogayka.*
import com.teamcargo.pomogayka.rig.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.ThreadLocalRandom

private val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").let { it.isAccessible = true; it.get(null) as sun.misc.Unsafe }
@Suppress("DEPRECATION") private val seedAt = unsafe.objectFieldOffset(Thread::class.java.getDeclaredField("threadLocalRandomSeed"))
@Suppress("DEPRECATION") private fun seed(n: Long) { ThreadLocalRandom.current(); unsafe.putLong(Thread.currentThread(), seedAt, n) }

/** Настоящий рисовальщик Android (Skia): сколько стоит кадр. С -Dout=папка сохраняет кадры — сравнить картинку до и после ускорения. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], manifest = Config.NONE)
class SpeedTest {
    private val clips: List<Pair<String, DrawnFox.(Float) -> Unit>> = listOf(
        "сидит" to { t -> sit = 1f; heading = 60f + 20f * t }, "бежит" to { _ -> speed = 300f; heading = 0f }, "идёт на зрителя" to { _ -> speed = 120f; heading = 80f }, "спит" to { _ -> lie = 1f; sleep = 1f; heading = 50f },
        "в корзинке" to { _ -> boxOn(true); lie = 1f; sleep = 1f; heading = 90f }, "в наушниках" to { t -> sit = 1f; phones = true; groove = 1f; heading = 70f + 30f * t }, "наряд" to { _ -> sit = 1f; heading = 80f; wear = Outfit("santa", "dark", "scarf") })
    @Test fun frames() {
        val w = 288; val h = 389; val rc = AndroidRigCanvas(RuntimeEnvironment.getApplication().resources, null, true); val out = System.getProperty("sim.out").orEmpty()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val u = w / 400f * DrawnFox.SCALE; val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        if (out != "") File(out).mkdirs()
        for ((name, step) in clips) { var ns = 0L; var mem = 0L; var n = 0
            for (pet in listOf("fox", "cat", "dog")) for (round in 0..2) { seed(7L); val f = DrawnFox().apply { setPet(pet, null) }
                for (i in 0..75) { step(f, i / 30f); f.update(1f / 30f); f.noises.clear(); b.eraseColor(0); val m0 = mx.currentThreadAllocatedBytes; val t0 = System.nanoTime()
                    c.save(); c.translate(w / 2f, h - w * 0.1f); c.scale(u, u); c.translate(-200f, -392f); rc.canvas = c; f.draw(rc); rc.canvas = null; c.restore()
                    if (round > 0) { ns += System.nanoTime() - t0; mem += mx.currentThreadAllocatedBytes - m0; n++ }
                    if (round == 0 && out != "" && i % 15 == 0) File("$out/$name-$pet-$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
            println("%-16s %5.2f мс, %6.1f КБ на кадр".format(name, ns / 1e6 / n, mem / 1024.0 / n)); assertTrue("слишком много памяти на кадр", mem / n < 120_000) }
    }
}
