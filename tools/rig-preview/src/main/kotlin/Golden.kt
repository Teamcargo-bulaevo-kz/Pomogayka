import com.teamcargo.pomogayka.rig.*
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ThreadLocalRandom
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max

// Эталон картинки: одни и те же ролики с одинаковыми «случайностями», чтобы сравнить кадры до и после ускорения точка в точку.
//   golden ПАПКА     — нарисовать кадры;   goldcmp А Б — сравнить две папки;   cost — сколько стоит один кадр

private val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").let { it.isAccessible = true; it.get(null) as sun.misc.Unsafe }
@Suppress("DEPRECATION") private val seedAt = unsafe.objectFieldOffset(Thread::class.java.getDeclaredField("threadLocalRandomSeed"))
/** Все «случайные» решения дальше пойдут одинаково. */
@Suppress("DEPRECATION") private fun seed(n: Long) { ThreadLocalRandom.current(); unsafe.putLong(Thread.currentThread(), seedAt, n) }

/** Ролик: что делать на каждом шаге; [t] — секунды. */
private class Clip(val name: String, val sec: Float = 3f, val every: Int = 9, val step: DrawnFox.(Float) -> Unit)

private fun once(t: Float, at: Float) = t >= at && t - 1f / 30f < at
private fun clips(): List<Clip> {
    val o = ArrayList<Clip>()
    o += Clip("sit") { sit = 1f; heading = 60f; if (once(it, 1f)) impulse("blink") }
    for (h in listOf(0, 45, 90, 135, 180, 225, 270, 315)) o += Clip("sit$h", 1.4f, 20) { sit = 1f; heading = h.toFloat() }
    o += Clip("turn", 4f, 6) { sit = if (it < 2f) 1f else 0f; heading = it * 100f % 360f }
    for (v in listOf(70, 190, 420)) for (h in listOf(0, 50, 90, 200, 270)) o += Clip("walk$v-$h", 1.6f, 11) { heading = h.toFloat(); speed = v.toFloat() }
    o += Clip("lie", 3f) { lie = 1f; heading = 40f }
    o += Clip("sleep", 12f, 30) { lie = 1f; sleep = 1f; heading = 60f }
    o += Clip("sleepbox", 5f, 15) { boxOn(true); lie = 1f; sleep = 1f; heading = 90f }
    o += Clip("box", 3f) { if (it < 0.05f) boxOn(true); sit = 1f; heading = 90f; if (once(it, 1f)) boxThud(); if (it > 2f) boxOn(false) }
    o += Clip("away", 2f, 4) { sit = 1f; heading = 90f; away = if (it > 0.5f) 1f else 0f }
    for (e in listOf("happy", "content", "curious", "sad", "sleepy", "surprised", "annoyed", "excited")) o += Clip("face-$e", 1.6f, 15) { sit = 1f; heading = 75f; expression = e }
    for (i in listOf("wave", "groom", "scratch", "bat", "yawn", "shake", "sniff", "listenL", "dizzy", "faint", "bang", "quest", "bulb", "note", "drop", "hearts", "munch", "woof", "startle", "splash"))
        o += Clip("do-$i", if (i == "faint") 5.5f else 2.6f, 11) { t -> sit = 1f; heading = 65f; if (once(t, 0.6f)) impulse(i) }
    for (g in Gags.ALL + listOf("pounce", "sneak", "knead", "dot", "dig", "bark")) o += Clip("gag-$g", 7f, 10) { sit = 1f; heading = 70f; if (once(it, 0.5f)) impulse(g) }
    for (p in listOf("popcorn", "keys", "bowl", "umbrella", "tub", "battery", "charge", "book", "pad")) o += Clip("prop-$p", 2.6f, 12) { t -> sit = 1f; heading = 90f; prop = p; amount = 1f - t / 3f; if (p == "keys" && t > 1f) impulse("key") }
    for ((h, _) in Outfit.HEAD) for (k in 0..1) { val e = Outfit.EYES[(h.length + k) % Outfit.EYES.size].first; val n = Outfit.NECK[(h.length + k) % Outfit.NECK.size].first
        o += Clip("wear-$h-$k", 2f, 14) { t -> wear = Outfit(h, e, n); if (k == 0) sit = 1f else speed = 120f; heading = if (k == 0) 70f + t * 60f else 20f } }
    o += Clip("phones", 3f) { sit = 1f; phones = true; groove = 1f; heading = 60f + it * 70f }
    o += Clip("baby", 2.5f) { grow = 0f; sit = if (it < 1.2f) 1f else 0f; speed = if (it < 1.2f) 0f else 120f; heading = 40f }
    o += Clip("half", 2f) { grow = 0.5f; sit = 1f; heading = 80f; sink = it * 40f }
    o += Clip("hang", 2f) { hang = 1f; heading = 62f; headTilt = 10f * it }
    o += Clip("hand", 2.5f) { sit = 1f; hand = 1f; purr = 1f; heading = 80f }
    o += Clip("fly", 2.5f) { sit = 1f; fly = floatArrayOf(150f + it * 40f, 180f); heading = 90f }
    o += Clip("jump", 1.5f, 5) { crouch = if (it < 0.4f) 1f else 0f; stretch = if (it in 0.4f..1f) 1f else 0f; lift = if (it in 0.4f..1f) 300f * (it - 0.4f) * (1f - it) * 4f else 0f; heading = 10f }
    o += Clip("bow", 2f) { bow = 1f; heading = 20f }
    o += Clip("blanket", 4f, 15) { lie = 1f; sleep = 1f; blanket = true; heading = 70f }
    o += Clip("dip", 2f) { dip = 1f; heading = 20f; mouth = "leaf" }
    o += Clip("look", 3f) { sit = 1f; heading = 90f; lookTarget = floatArrayOf(200f + 300f * kotlin.math.sin(it * 3f), 100f + 80f * it) }
    return o
}

private const val W = 288; private const val H = 389
private fun canvasOf(img: BufferedImage): Pair<RigCanvas, java.awt.Graphics2D> {
    val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    val u = W / 400.0 * DrawnFox.SCALE
    g.translate(W / 2.0, H - W * 0.10); g.scale(u, u); g.translate(-200.0, -392.0)
    return J2DCanvas(g, emptyList()) to g
}

fun goldenMain(dir: File) {
    dir.mkdirs(); var frames = 0
    for (pet in listOf("fox", "cat", "dog")) for ((ci, clip) in clips().withIndex()) {
        seed(1000L + ci * 77 + pet.hashCode())
        val f = DrawnFox().apply { setPet(pet, if (ci % 5 == 4) Coat.list(pet).last().id else null) }
        val n = (clip.sec * 30).toInt()
        for (i in 0..n) {
            clip.step(f, i / 30f); f.update(1f / 30f); f.noises.clear()
            if (i % clip.every != 0) continue
            val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); val (c, g) = canvasOf(img); f.draw(c); g.dispose()
            ImageIO.write(img, "png", File(dir, "$pet-${clip.name}-${"%03d".format(i)}.png")); frames++
        }
    }
    for (i in 0..12) {   // клубок и корзинка
        val y = File(dir, "yarn-$i.png"); val img = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); val (c, g) = canvasOf(img)
        val a = YarnArt(); repeat(i * 5) { a.roll(0.21f, 0.08f, 1f / 30f) }; a.draw(c, i / 12f); g.dispose(); ImageIO.write(img, "png", y)
        val b = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); val (c2, g2) = canvasOf(b); Basket.empty(c2, i / 10f, i / 12f, i * 0.3f); g2.dispose(); ImageIO.write(b, "png", File(dir, "basket-$i.png")); frames += 2
    }
    println("кадров: $frames")
}

/** Сравнить две папки: наибольшая разница цвета точки и сколько точек отличается заметно (больше [soft] из 255). */
fun goldenCompare(a: File, b: File, soft: Int = 6) {
    val names = a.list()!!.filter { it.endsWith(".png") }.sorted(); var worst = 0; var worstName = ""; var differ = 0; var noticeable = 0L; var missing = 0; val bad = ArrayList<Triple<Int, Long, String>>()
    for (n in names) {
        val fb = File(b, n); if (!fb.exists()) { missing++; continue }
        val p = ImageIO.read(File(a, n)); val q = ImageIO.read(fb); val pa = p.getRGB(0, 0, W, H, null, 0, W); val qa = q.getRGB(0, 0, W, H, null, 0, W); var m = 0; var cnt = 0L
        for (i in pa.indices) { if (pa[i] == qa[i]) continue; val x = over(pa[i]); val y = over(qa[i]); var d = 0; for (s in 0..16 step 8) d = max(d, abs((x shr s and 255) - (y shr s and 255))); if (d > soft) cnt++; m = max(m, d) }
        if (m > 0) differ++; noticeable += cnt; if (m > worst) { worst = m; worstName = n }; if (cnt > 0) bad += Triple(m, cnt, n)
    }
    println("кадров ${names.size}, нет пары $missing, отличаются $differ, наибольшая разница $worst из 255 ($worstName), заметных точек $noticeable")
    for (x in bad.sortedByDescending { it.second }.take(12)) println("  ${x.third}: разница до ${x.first}, точек ${x.second}")
}
/** На белом: невидимые точки не считаются. */
private fun over(p: Int): Int { val a = p ushr 24; var o = 0; for (s in 0..16 step 8) o = o or (((p shr s and 255) * a + 255 * (255 - a)) / 255 shl s); return o }

/** Сколько стоит кадр: время расчёта, память, фигуры и точки. */
private class Count : RigCanvas {
    var fills = 0L; var points = 0L; var strokes = 0L; var clips = 0L
    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {}
    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {}
    override fun pushClip(poly: FloatArray) { clips++; points += poly.size / 2 }
    override fun popClip() {}
    override fun fillPolygon(poly: FloatArray, argb: Int) { fills++; points += poly.size / 2 }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) { strokes++; points += pts.size / 2 }
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) { fills++; for (p in polys) points += p.size / 2 }
}
fun costMain() {
    val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean; val me = Thread.currentThread().id
    val want = listOf("sit", "walk190-0", "walk420-50", "sleep", "sleepbox", "gag-hole", "prop-tub", "phones", "baby")
    println("ролик          фигур  линий  точек  память/кадр  расчёт")
    for (pet in listOf("fox", "cat", "dog")) for (clip in clips().filter { it.name in want }) {
        val c = Count(); var bytes = 0L; var ns = 0L; var n = 0L
        for (round in 0 until 12) { seed(5L); val f = DrawnFox().apply { setPet(pet, null) }
            for (i in 0..(clip.sec * 30).toInt()) { clip.step(f, i / 30f); f.update(1f / 30f); f.noises.clear()
                if (round < 6) { f.draw(c); if (round == 5) { c.fills = 0; c.points = 0; c.strokes = 0 }; continue }
                val b0 = mx.getThreadAllocatedBytes(me); val t0 = System.nanoTime(); f.draw(c); ns += System.nanoTime() - t0; bytes += mx.getThreadAllocatedBytes(me) - b0; n++ } }
        println("%-14s %5d %5d %6d  %7.1f КБ  %5.3f мс".format("$pet ${clip.name}", c.fills / n, c.strokes / n, c.points / n, bytes / 1024.0 / n, ns / 1e6 / n))
    }
}
