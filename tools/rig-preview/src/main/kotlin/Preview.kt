import com.teamcargo.pomogayka.rig.FoxRig
import com.teamcargo.pomogayka.rig.*
import com.teamcargo.pomogayka.rig.RigCanvas
import com.teamcargo.pomogayka.rig.RigData
import com.teamcargo.pomogayka.rig.SleepRig
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import javax.imageio.ImageIO

/** Программная отрисовка сеток (на телефоне это делает Canvas.drawBitmapMesh). */
class J2DCanvas(private val g: Graphics2D, private val layers: List<BufferedImage>, private val imgW: Int = 1, private val imgH: Int = 1) : RigCanvas {
    private val clips = ArrayDeque<Shape?>()
    init { g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE) }      // линии не прыгают по целым точкам

    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {
        val l = RigData.LAYERS[layer]; val img = layers[layer]
        val mw = l.meshW; val mh = l.meshH
        val sw = img.width.toDouble() / mw; val sh = img.height.toDouble() / mh
        val old = g.clip; val oldC = g.composite
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0f, 1f))
        fun vx(c: Int, r: Int) = verts[(r * (mw + 1) + c) * 2].toDouble()
        fun vy(c: Int, r: Int) = verts[(r * (mw + 1) + c) * 2 + 1].toDouble()
        for (r in 0 until mh) for (c in 0 until mw) {
            for (tri in 0..1) {
                val s = if (tri == 0) intArrayOf(c, r, c + 1, r, c, r + 1) else intArrayOf(c + 1, r, c + 1, r + 1, c, r + 1)
                val sx = DoubleArray(3) { s[it * 2] * sw }; val sy = DoubleArray(3) { s[it * 2 + 1] * sh }
                val dx = DoubleArray(3) { vx(s[it * 2], s[it * 2 + 1]) }; val dy = DoubleArray(3) { vy(s[it * 2], s[it * 2 + 1]) }
                val at = affine(sx, sy, dx, dy) ?: continue
                // треугольник чуть расширяем, чтобы не было швов
                val mx = dx.average(); val my = dy.average()
                val p = Path2D.Double()
                for (i in 0..2) {
                    val ex = dx[i] + (dx[i] - mx).let { if (it == 0.0) 0.0 else it / Math.abs(it) * 0.7 }
                    val ey = dy[i] + (dy[i] - my).let { if (it == 0.0) 0.0 else it / Math.abs(it) * 0.7 }
                    if (i == 0) p.moveTo(ex, ey) else p.lineTo(ex, ey)
                }
                p.closePath()
                g.clip = old; g.clip(p)
                val x0 = (sx.min()).toInt().coerceIn(0, img.width - 1); val y0 = (sy.min()).toInt().coerceIn(0, img.height - 1)
                val x1 = (sx.max() + 1).toInt().coerceIn(x0 + 1, img.width); val y1 = (sy.max() + 1).toInt().coerceIn(y0 + 1, img.height)
                val sub = img.getSubimage(x0, y0, x1 - x0, y1 - y0)
                val t = AffineTransform(at); t.translate(x0.toDouble(), y0.toDouble())
                g.drawImage(sub, t, null)
            }
        }
        g.clip = old; g.composite = oldC
    }

    private fun affine(sx: DoubleArray, sy: DoubleArray, dx: DoubleArray, dy: DoubleArray): AffineTransform? {
        val src = AffineTransform(sx[1] - sx[0], sy[1] - sy[0], sx[2] - sx[0], sy[2] - sy[0], sx[0], sy[0])
        val dst = AffineTransform(dx[1] - dx[0], dy[1] - dy[0], dx[2] - dx[0], dy[2] - dy[0], dx[0], dy[0])
        return try { dst.concatenate(src.createInverse()); dst } catch (e: Exception) { null }
    }

    private fun path(p: FloatArray, close: Boolean): Path2D.Double {
        val path = Path2D.Double()
        var i = 0
        while (i < p.size) { if (i == 0) path.moveTo(p[0].toDouble(), p[1].toDouble()) else path.lineTo(p[i].toDouble(), p[i + 1].toDouble()); i += 2 }
        if (close) path.closePath()
        return path
    }

    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {
        // рисуем слой во временную картинку и перекрашиваем непрозрачные пиксели
        val tmp = BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB)
        val tg = tmp.createGraphics(); tg.transform = g.transform
        J2DCanvas(tg, layers).drawMesh(layer, verts, 1f)
        tg.transform = AffineTransform()
        tg.composite = AlphaComposite.SrcIn; tg.color = Color(argb or (0xFF shl 24), true); tg.fillRect(0, 0, tmp.width, tmp.height)
        tg.dispose()
        val old = g.transform; val oc = g.composite
        g.transform = AffineTransform()
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, ((argb ushr 24) and 0xFF) / 255f)
        g.drawImage(tmp, 0, 0, null)
        g.transform = old; g.composite = oc
    }

    override fun pushClip(poly: FloatArray) { clips.addLast(g.clip); g.clip(path(poly, true)) }
    override fun popClip() { g.clip = clips.removeLast() }
    override fun fillPolygon(poly: FloatArray, argb: Int) { g.color = Color(argb, true); g.fill(path(poly, true)) }
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) {
        val path = java.awt.geom.Path2D.Float(1)
        for (p in polys) {
            val n = p.size / 2; val cw = com.teamcargo.pomogayka.rig.clockwise(p)
            for (k in 0 until n) { val i = if (cw) k else n - 1 - k; if (k == 0) path.moveTo(p[i * 2], p[i * 2 + 1]) else path.lineTo(p[i * 2], p[i * 2 + 1]) }
            path.closePath()
        }
        g.paint = if (r <= 0.5f) Color(outer, true)
            else java.awt.RadialGradientPaint(cx, cy, r, floatArrayOf(hold.coerceIn(0f, 0.98f), 1f), arrayOf(Color(inner, true), Color(outer, true)))
        g.fill(path)
    }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        g.color = Color(argb, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(path(pts, false))
    }
}

/** Сценарий: время (с) -> действие. */
fun showcase(rig: FoxRig, t: Float, prev: Float): String {
    fun at(s: Float) = prev < s && t >= s
    if (at(0f)) rig.setExpression("neutral")
    if (at(2.5f)) rig.lookTarget = floatArrayOf(380f, 330f)
    if (at(4.5f)) rig.lookTarget = floatArrayOf(-20f, 40f)
    if (at(6.5f)) rig.lookTarget = null
    if (at(7.5f)) rig.setExpression("happy")
    if (at(10f)) rig.setExpression("curious")
    if (at(12.5f)) rig.setExpression("content")
    if (at(15f)) rig.setExpression("sad")
    if (at(17.5f)) { rig.setExpression("neutral"); rig.impulse("yawn") }
    if (at(20.5f)) { rig.setExpression("surprised"); rig.impulse("startle") }
    if (at(22.5f)) rig.setExpression("excited")
    if (at(25f)) { rig.setExpression("neutral"); rig.impulse("shake") }
    if (at(26.5f)) rig.setExpression("sleepy")
    if (at(29f)) rig.setExpression("annoyed")
    return when {
        t < 2.5f -> "живёт: дыхание, взгляд, моргание"
        t < 6.5f -> "смотрит на точку"
        t < 7.5f -> "сам по себе"
        t < 10f -> "happy"
        t < 12.5f -> "curious"
        t < 15f -> "content"
        t < 17.5f -> "sad"
        t < 20.5f -> "yawn"
        t < 22.5f -> "surprised"
        t < 25f -> "excited"
        t < 26.5f -> "shake"
        t < 29f -> "sleepy"
        else -> "annoyed"
    }
}

/** Сцена «лапа»: помахать, умыться, показать лапкой, переступить. */
fun paws(rig: FoxRig, t: Float, prev: Float): String {
    fun at(x: Float) = prev < x && t >= x
    if (at(0.5f)) { rig.setExpression("happy"); rig.impulse("wave") }
    if (at(3.2f)) { rig.setExpression("content"); rig.impulse("groom") }
    if (at(8f)) { rig.setExpression("curious"); rig.pawHold = 1f; rig.lookTarget = floatArrayOf(330f, 360f) }
    if (at(10.2f)) { rig.setExpression("neutral"); rig.pawHold = 0f; rig.lookTarget = null }
    for (k in 0 until 4) if (at(11f + k * 0.45f)) rig.impulse(if (k % 2 == 0) "stepL" else "stepR")
    if (at(16.6f)) { rig.setExpression("content"); rig.lookTarget = floatArrayOf(170f, 175f) }
    for (k in 0 until 6) if (at(16.8f + k * 0.5f)) rig.impulse(if (k % 2 == 0) "stepL" else "stepR")
    if (at(13.2f)) rig.impulse("listenL")
    if (at(15f)) rig.impulse("listenR")
    return when { t < 3.2f -> "машет лапкой"; t < 8f -> "умывается"; t < 10.2f -> "тянет лапку"; t < 11f -> "сидит"; t < 13.2f -> "переступает"; t < 16.6f -> "прислушивается"; else -> "месит лапками" }
}

/** Сцена «движение»: те же фазы прыжка, что в FoxBrain.hop (присед → полёт → приземление). */
class HopSim {
    var x = 0f; var lift = 0f; var label = ""
    private data class Hop(val t0: Float, val dur: Float, val dx: Float, val h: Float, val power: Float, val name: String)
    private val hops = ArrayList<Hop>()
    init {
        var t = 1.0f; var px = 0f
        fun add(dur: Float, dx: Float, h: Float, p: Float, n: String, gap: Float) { hops += Hop(t, dur, dx, h, p, n); t += dur + gap; px += dx }
        repeat(3) { add(0.47f, 200f, 0.07f, 0.5f, "шагает", 0.15f) }
        t += 0.8f
        repeat(3) { add(0.38f, 380f, 0.13f, 0.8f, "бежит", 0.0f) }
        t += 0.9f
        add(0.64f, 0f, 0.24f, 1f, "подскок от радости", 0.8f)
        add(0.64f, -600f, 0.24f, 1f, "большой прыжок", 0.6f)
    }
    val total get() = hops.last().let { it.t0 + it.dur + 1.5f }
    fun update(t: Float, rig: FoxRig) {
        var base = 0f
        rig.crouch = 0f; rig.stretch = 0f; lift = 0f; label = "сидит"
        for (h in hops) {
            if (t < h.t0) break
            val u = (t - h.t0) / h.dur
            if (u >= 1f) { base += h.dx; continue }
            label = h.name
            val c = 0.22f
            when {
                u < c -> { val k = u / c; rig.crouch = h.power * k * k * (3 - 2 * k) }
                u < 1f - c -> {
                    val k = (u - c) / (1f - 2 * c); val e = k * k * (3 - 2 * k)
                    base += h.dx * e; lift = h.h * sin(PI.toFloat() * k)
                    rig.stretch = h.power * sin(PI.toFloat() * min(1f, k * 1.25f))
                }
                else -> { val k = (u - (1f - c)) / c; base += h.dx; rig.crouch = h.power * 1.1f * sin(PI.toFloat() * k) }
            }
            break
        }
        x = base
    }
}

/** Сцена «разворот на 360°»: как в приложении — голова ведёт, тело сужается и отражается. */
class TurnSim {
    var facing = 1f; private var from = 1f; private var start = -1f
    val turns = floatArrayOf(0.8f, 2.6f)
    var flip = 1f; var edge = 0f; var yawBoost = 0f
    fun update(t: Float, rig: FoxRig): String {
        for (s in turns) if (start < s && t >= s) { from = flip; facing = -facing; start = s }
        val u = if (start < 0) 1f else ((t - start) / 0.46f).coerceIn(0f, 1f)
        if (u < 1f) {
            val e = (1f - kotlin.math.cos(PI.toFloat() * u)) / 2f
            val c = kotlin.math.cos(PI.toFloat() * e)
            flip = if (e < 0.5f) from * c else -facing * c
            yawBoost = facing * (if (flip >= 0f) 1f else -1f) * 0.85f * sin(PI.toFloat() * u)
            rig.lookTarget = floatArrayOf(200f + facing * (if (flip >= 0f) 1f else -1f) * 1200f, 170f)
        } else { flip = facing; yawBoost = 0f; if (t - start > 0.9f) rig.lookTarget = null }
        rig.extraYaw = yawBoost
        edge = 1f - kotlin.math.abs(flip)
        return if (u < 1f) "разворот" else "смотрит"
    }
}

/** Игровые реакции: мурчит, бьёт лапкой клубок, кружится голова, обморок. */
fun game(rig: FoxRig, t: Float, prev: Float): String {
    fun at(x: Float) = prev < x && t >= x
    rig.purr = if (t in 0.3f..4.2f) 1f else 0f
    if (at(4.6f)) rig.impulse("bat")
    if (at(5.4f)) rig.impulse("bat")
    if (at(6.4f)) rig.impulse("dizzy")
    if (at(9.4f)) rig.impulse("faint")
    return when { t < 4.4f -> "мурчит"; t < 6.3f -> "бьёт лапкой клубок"; t < 9.3f -> "кружится голова"; else -> "обморок" }
}

/** Нарисованный кодом лисёнок: показ всего, что умеет. */
fun drawn(f: com.teamcargo.pomogayka.rig.DrawnFox, t: Float, prev: Float): String {
    fun at(x: Float) = prev < x && t >= x
    f.speed = 0f; f.lie = 0f; f.sleep = 0f; f.sit = 1f; f.heading = 90f; f.expression = "neutral"; f.wag = 0.3f; f.wagHz = 0.7f; f.purr = 0f
    f.lookX = 0f; f.lookY = 0f; f.crouch = 0f; f.stretch = 0f; f.bow = 0f; f.headTurn = 0f; f.hand = 0f; f.lift = 0f
    if (at(1.8f)) f.impulse("wave"); if (at(4.3f)) f.impulse("groom")
    if (at(21.0f)) f.impulse("bat"); if (at(23.6f)) f.impulse("dizzy"); if (at(26.3f)) f.impulse("faint"); if (at(31.6f)) f.impulse("yawn")
    return when {
        t < 1.8f -> { f.lookX = sin(t * 3f) * 0.9f; "сидит, смотрит" }
        t < 4.2f -> { f.expression = "happy"; f.wag = 1f; f.wagHz = 2f; "машет" }
        t < 8.6f -> "умывается"
        t < 13f -> { f.sit = 0f; f.speed = 90f; f.heading = 90f + 360f * ((t - 8.9f) / 3.8f).coerceIn(0f, 1f); "разворот на 360°" }
        t < 15.5f -> { f.sit = 0f; f.heading = 8f; f.speed = 200f; "идёт" }
        t < 17.5f -> { f.sit = 0f; f.heading = 8f; f.speed = 520f; f.expression = "excited"; "бежит" }
        t < 19f -> { f.sit = 0f; f.heading = 135f; f.speed = 200f; "развернулся, идёт к тебе" }
        t < 20.8f -> { f.sit = 0f; f.heading = 285f; f.speed = 200f; "уходит, вид сзади" }
        t < 21.8f -> { f.heading = 40f; f.expression = "excited"; "бьёт лапкой" }
        t < 23.6f -> { f.heading = 70f; f.purr = 1f; "мурчит" }
        t < 26.3f -> "кружится голова"
        t < 31.5f -> { f.heading = 65f; "обморок" }
        t < 34f -> { f.heading = 60f; f.expression = "sleepy"; "зевает" }
        t < 35.5f -> { f.sit = 0f; f.lie = 1f; f.heading = 50f; "лёг" }
        t < 38f -> { f.sit = 0f; f.lie = 1f; f.sleep = 1f; f.heading = 40f; "спит" }
        t < 41.5f -> { f.heading = 270f; f.lookX = sin(t * 1.6f); f.lookY = -0.5f; f.wag = 0.6f; "смотрит на экран, как в телевизор" }
        t < 43.5f -> { f.heading = 262f; f.headTurn = -105f; f.expression = "happy"; "оглянулся на тебя" }
        t < 46f -> { f.sit = 0f; f.lie = 1f; f.heading = 235f; f.lookX = 0.6f * sin(t); f.wag = 0.5f; "смотрит лёжа" }
        t < 48f -> { f.sit = 0f; f.bow = 1f; f.heading = 20f; f.wag = 1f; f.wagHz = 2f; f.expression = "content"; "потягивается" }
        t < 51f -> { f.hand = 1f; f.purr = 1f; f.heading = 80f; "гладят" }
        t < 53f -> { f.sit = 0f; f.stretch = 0.55f; f.lift = 60f; f.expression = "surprised"; "на руках" }
        else -> "сидит"
    }
}

fun main(args: Array<String>) {
    when (args.getOrNull(0)) { "golden" -> { goldenMain(File(args[1])); return }; "goldcmp" -> { goldenCompare(File(args[1]), File(args[2])); return }; "cost" -> { costMain(); return } }
    if (args.getOrNull(6) == "drawn") { drawnMain(args); return }
    if (args.getOrNull(6) == "ball") { ballMain(args); return }
    if (args.getOrNull(6) == "anatomy") { anatomyMain(args); return }
    if (args.getOrNull(6) == "trio") { trioMain(args); return }
    if (args.getOrNull(6) == "sitting") { sittingMain(args[1], args[9]); return }
    if (args.getOrNull(6) == "sitbig") { sitBigMain(args[1]); return }
    if (args.getOrNull(6) == "shape") { shapeMain(); return }
    if (args.getOrNull(6) == "phonesbig") { phonesMain(args[1], true); return }
    if (args.getOrNull(6) == "frames") { framesMain(args[1], args[9], args[10].toFloat(), args[11].toInt()); return }
    if (args.getOrNull(6) == "phones") { phonesMain(args[1]); return }
    if (args.getOrNull(6) == "show") { showMain(args[1]); return }
    if (args.getOrNull(6) == "below") { belowMain(); return }
    if (args.getOrNull(6) == "sounds") { soundsMain(args[1]); return }
    if (args.getOrNull(6) == "scenes") { scenesMain(args); return }
    if (args.getOrNull(6) == "extras") { extrasMain(args); return }
    if (args.getOrNull(6) == "climb") { climbMain(args); return }
    if (args.getOrNull(6) == "toss") { tossMain(args); return }
    val layersDir = File(args[0]); val out = File(args[1]); out.mkdirs()
    val seconds = args.getOrElse(2) { "31" }.toFloat()
    val fps = args.getOrElse(3) { "30" }.toInt()
    val scale = args.getOrElse(4) { "1" }.toDouble()
    val only = args.getOrNull(5)?.takeIf { it != "-" }?.split(",")?.map { it.toFloat() }
    val scene = args.getOrElse(6) { "showcase" }
    // clean: прозрачный фон, без подписи и тени — кадры для использования в других программах
    val clean = args.getOrElse(7) { "" } == "clean"
    val sleep = SleepRig()
    val coat = com.teamcargo.pomogayka.rig.Coat.byId(args.getOrNull(8))
    val layers = RigData.LAYERS.map { l ->
        val src = ImageIO.read(File(layersDir, "rig_${l.name}.png"))
        val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { drawImage(src, 0, 0, null); dispose() }
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        com.teamcargo.pomogayka.rig.Coat.apply(coat, l.name, px)
        img.setRGB(0, 0, img.width, img.height, px, 0, img.width); img
    }
    val rig = FoxRig()
    val hop = HopSim()
    val turn = TurnSim()
    val n = (seconds * fps).toInt()
    var prev = -1f
    var px = 0f; var py = 0f
    for (f in 0..n) {
        val t = f.toFloat() / fps
        val label = when (scene) {
            "sleep" -> "спит: дыхание, уши, сны"
            "hop" -> { hop.update(t, rig); hop.label }
            "paw" -> paws(rig, t, prev)
            "turn" -> turn.update(t, rig)
            "idle" -> "живёт сам по себе"
            "game" -> game(rig, t, prev)
            else -> showcase(rig, t, prev)
        }
        prev = t
        if (scene == "hop") {
            val ny = -hop.lift * 400f
            rig.motionVX = (hop.x - px) * fps; rig.motionVY = (ny - py) * fps
            px = hop.x; py = ny
        }
        if (scene == "sleep") sleep.update(1f / fps) else rig.update(1f / fps)
        if (only != null && only.none { Math.abs(it - t) < 0.5f / fps }) continue
        val size = (400 * scale).toInt()
        val wide = if (scene == "hop" && !clean) (5.6 * size).toInt() else size
        val top = if (scene == "hop") (130 * scale).toInt() else 0
        val labelH = if (clean) 0 else (24 * scale).toInt()
        val img = BufferedImage(wide, size + top + labelH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val camX = if (scene == "hop" && !clean) px else 0f    // в чистых кадрах камера следует за лисёнком
        if (!clean) {
            g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
            val ox = if (scene == "hop") (40 + camX) * scale else 0.0
            val sh = if (scene == "hop") (1.0 - hop.lift * 2.2).coerceIn(0.35, 1.0) else 1.0
            g.color = Color(0, 0, 0, (40 * sh).toInt()); g.fillOval((ox + size * (0.55 - 0.3 * sh)).toInt(), top + (size * 0.955).toInt(), (size * 0.6 * sh).toInt(), (size * 0.05).toInt())
            g.color = Color(90, 84, 78); g.font = Font("DejaVu Sans", Font.PLAIN, (13 * scale).toInt()); g.drawString(label, (6 * scale).toInt(), top + (size + 18 * scale).toInt())
        }
        g.scale(scale, scale)
        if (scene == "hop") g.translate((if (clean) 0.0 else 40.0) + camX, 130.0 + py)
        if (scene == "turn") {
            val fx = (if (turn.flip >= 0) 1.0 else -1.0) * Math.max(0.10, Math.abs(turn.flip).toDouble())
            g.translate(200.0, 392.0)
            g.scale(fx, 1.0 + 0.04 * turn.edge)
            g.shear(0.0, 0.10 * turn.edge * (if (turn.facing < 0) 1.0 else -1.0))
            g.translate(-200.0, -392.0)
        }
        if (scene == "sleep") sleep.draw(J2DCanvas(g, layers)) else rig.draw(J2DCanvas(g, layers, img.width, img.height))
        g.dispose()
        if (scene == "turn" && turn.edge > 0.02f) {
            // ребром к зрителю — чуть темнее, как в приложении
            val d = 1f - 0.28f * turn.edge
            java.awt.image.RescaleOp(floatArrayOf(d, d, d, 1f), floatArrayOf(0f, 0f, 0f, 0f), null).filter(img, img)
        }
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(f)))
    }
}

fun drawnMain(args: Array<String>) {
    val out = File(args[1]); out.mkdirs()
    val seconds = args[2].toFloat(); val fps = args[3].toInt(); val scale = args[4].toDouble()
    val only = args.getOrNull(5)?.takeIf { it != "-" }?.split(",")?.map { it.toFloat() }
    val fox = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(args.getOrElse(9) { "fox" }, args.getOrNull(8)) }
    var show: com.teamcargo.pomogayka.rig.NestShow? = null
    val up = if (args.getOrElse(7) { "" }.contains("+call")) (120 * scale).toInt() else 0      // место для прыжка
    for (i in 0..(seconds * fps).toInt()) {
        val t = i.toFloat() / fps
        val nap = args.getOrNull(7)?.takeIf { it.startsWith("nap:") }?.substring(4)?.split(",")
        val label = if (nap != null) {   // сон и значки: каждая поза по 12 секунд
            val n = nap[(t / 12f).toInt() % nap.size]
            if (n.startsWith("+")) {   // корзинка и игрушки
                val q = t % 12f; val now = q < 1f / fps
                fox.sleep = 0f; fox.lie = 0f; fox.sit = 1f; if (n != "+basket" && n != "+call") fox.boxOn(false); if (n != "+call") fox.away = 0f; fox.prop = ""; fox.expression = "neutral"
                when (n) {
                    "+basket" -> { if (now) { fox.boxOn(true); fox.boxThud() }; fox.basket = 1f; fox.expression = if (q < 2f) "happy" else "neutral"; if (q > 4f) { fox.sleep = 1f; fox.lie = 1f }; if (q > 11f) fox.away = 1f }
                    "+call" -> {   // позвали: корзинка появилась, он проснулся и выпрыгнул
                        if (now) { show = com.teamcargo.pomogayka.rig.NestShow(true, 0f, 0f, 0f, 0f, 330f); fox.hideNow() }
                        show?.let { s -> s.update(1f / fps); fox.boxOn(s.inside); fox.away = if (s.gone) 1f else 0f; fox.sleep = if (s.sleep) 1f else 0f; fox.lie = fox.sleep; fox.sit = 1f - fox.lie
                            fox.lift = if (s.done) 0f else s.lift * 333f; fox.crouch = s.crouch; fox.expression = if (s.done) "happy" else s.face; s.takeImpulse()?.let { if (it != "land" && it != "thud") fox.impulse(it) else fox.impulse("wave") } }
                    }
                    "+popcorn" -> { fox.prop = "popcorn"; fox.heading = 328f; if (((q * 0.5f).toInt() != ((q - 1f / fps) * 0.5f).toInt())) fox.impulse("munch") }
                    "+keys" -> { fox.prop = "keys"; fox.heading = 90f; fox.expression = if (q > 5f) "excited" else "curious"; if (q in 1f..10f && (q * 7f).toInt() != ((q - 1f / fps) * 7f).toInt()) fox.impulse("key") }
                }
                if (n != "+popcorn") fox.heading = 90f
            } else if (n.startsWith("!")) { fox.prop = ""; fox.sleep = 0f; fox.lie = 0f; fox.sit = 1f; if (t % 12f < 1f / fps) fox.impulse(n.substring(1)) }
            else { fox.sit = 1f; fox.lie = 1f; fox.sleep = if (t % 12f < 0.4f) 0f else 1f; fox.napPose = n }
            n } else drawn(fox, t, t - 1f / fps)
        repeat(4) { fox.update(0.25f / fps) }
        if (only != null && only.none { Math.abs(it - t) < 0.5f / fps }) continue
        val sz = (400 * scale).toInt()
        val img = BufferedImage(sz, sz + 24 + up, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
        g.color = Color(90, 84, 78); g.font = Font("DejaVu Sans", Font.PLAIN, 13); if (up == 0) g.drawString(label, 6, sz + 16)
        g.translate(0, up); g.scale(scale, scale); g.translate(200.0, 384.0); g.scale(1.2, 1.2); g.translate(-200.0, -392.0)
        fox.draw(J2DCanvas(g, emptyList()))
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(i)))
    }
}

/** Клубок: катится по кругу. rig-preview - ПАПКА секунды кадры масштаб - ball */
fun ballMain(args: Array<String>) {
    val out = File(args[1]); out.mkdirs(); val fps = args[3].toInt(); val scale = args[4].toDouble()
    val y = com.teamcargo.pomogayka.rig.YarnArt()
    for (i in 0..(args[2].toFloat() * fps).toInt()) {
        val t = i / fps.toFloat(); val v = if (t < 1f) 0f else 0.09f
        y.roll(v * Math.cos(t * 1.5).toFloat(), v * Math.sin(t * 1.5).toFloat(), 1f / fps)
        val sz = (100 * scale).toInt(); val img = BufferedImage(sz, sz, BufferedImage.TYPE_INT_ARGB); val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(238, 243, 250); g.fillRect(0, 0, sz, sz); g.scale(scale, scale); y.draw(J2DCanvas(g, emptyList()), 0f); g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(i)))
    }
}

/**
 * Лазанье по полоскам. rig-preview - ПАПКА секунды кадры масштаб - climb - - ПИТОМЕЦ ЭКРАН.png
 * Полоски находятся по картинке экрана; потом тысячи секунд прогоняются без рисования и проверяются.
 */
fun climbMain(args: Array<String>) {
    val out = File(args[1]); out.mkdirs()
    val seconds = args[2].toFloat(); val fps = args[3].toInt()
    val bg = ImageIO.read(File(args[10])); val w = bg.width; val h = bg.height
    val size = w * 0.25f; val gnd = 0.36f * size
    val px = bg.getRGB(0, 0, w, h, null, 0, w)
    val t0 = System.nanoTime()
    val found = com.teamcargo.pomogayka.rig.ScreenFrame.fromPixels(px, w, h, (size * 0.7f).toInt())
    val bars = found + com.teamcargo.pomogayka.rig.ScreenFrame.edges(0f, 0f, w.toFloat(), h.toFloat())
    println("полоски: ${found.size} за ${(System.nanoTime() - t0) / 1000000} мс")
    val stand = floatArrayOf(size * 0.5f, size, w - size * 0.5f, h.toFloat()); val scr = floatArrayOf(0f, 0f, w.toFloat(), h.toFloat())
    // ---- проверка
    var maxV = 0f; var ends = 0; var walls = 0; var leaps = 0; var out0 = 0; var off = 0; var longest = 0f; val used = HashSet<com.teamcargo.pomogayka.rig.Bar>()
    for (seed in 0 until 400) {
        val r = kotlin.random.Random(seed)
        var c = com.teamcargo.pomogayka.rig.Climber(stand[0] + r.nextFloat() * (stand[2] - stand[0]), stand[1] + r.nextFloat() * (stand[3] - stand[1]), size, bars, stand, scr, r)
        var t = 0f; var wasAir = false
        while (!c.done && t < 300f) {
            val ox = c.x; val oy = c.y; c.update(1f / 60f); t += 1f / 60f
            maxV = maxOf(maxV, kotlin.math.hypot(c.x - ox, c.y - oy) * 60f / size)
            if (c.air && !wasAir) leaps++; wasAir = c.air
            if (c.x < -1f || c.x > w + 1f || c.y < -1f || c.y > h + 1f) out0++
            c.onBar?.let { b -> used += b; if (b.vertical) walls++; if (!c.air && kotlin.math.abs((if (b.vertical) c.x else c.y) - b.at) > 2f) off++
                val p = if (b.vertical) c.y else c.x; if (p < b.from - 2f || p > b.to + 2f) off++ }
        }
        if (c.done) ends++; longest = maxOf(longest, t)
    }
    println("прогонов 400, закончились сами: $ends, самый долгий: ${longest.toInt()} с, прыжков: $leaps, на стенках: ${walls / 60} с, полосок использовано: ${used.size} из ${bars.size}")
    println("вне экрана: $out0 кадров, мимо полоски: $off кадров, макс. скорость: ${"%.1f".format(maxV)} ширины/с")
    // приколы из любого места экрана: заканчиваются сами, возвращаются туда, где питомец помещается
    for (gag in com.teamcargo.pomogayka.rig.Gags.ALL + com.teamcargo.pomogayka.rig.Gags.HABITS.values.flatten()) {
        var bad = 0; var far = 0f; var len = 0f
        for (seed in 0 until 200) {
            val r = kotlin.random.Random(seed)
            val c = com.teamcargo.pomogayka.rig.Climber(stand[0] + r.nextFloat() * (stand[2] - stand[0]), stand[1] + r.nextFloat() * (stand[3] - stand[1]), size, bars, stand, scr, r, gag = gag)
            var t = 0f
            while (!c.done && t < 60f) { c.update(1f / 60f); t += 1f / 60f; far = maxOf(far, stand[0] - c.x, c.x - stand[2]) }
            if (!c.done || c.air || c.x < stand[0] - 1f || c.x > stand[2] + 1f || c.y < stand[1] - 1f || c.y > stand[3] + 1f) bad++
            len = maxOf(len, t)
        }
        println("прикол $gag: плохих $bad из 200, до ${"%.1f".format(len)} с, заходит за край на ${"%.2f".format(maxOf(0f, far) / size)} ширины")
    }
    // ---- кадры
    if (seconds <= 0f) return
    val gags = args.getOrNull(12)?.split(","); var gi = 0
    fun nextGag() = gags?.let { it[gi++ % it.size] }
    val fox = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(args.getOrElse(9) { "fox" }, null) }
    val rnd = kotlin.random.Random(args.getOrElse(11) { "3" }.toInt())
    var c = com.teamcargo.pomogayka.rig.Climber(w * 0.6f, h * 0.9f, size, bars, stand, scr, rnd, gag = nextGag())
    val u = size / 400f * com.teamcargo.pomogayka.rig.DrawnFox.SCALE
    for (i in 0..(seconds * fps).toInt()) {
        if (c.done) c = com.teamcargo.pomogayka.rig.Climber(c.x, c.y, size, bars, stand, scr, rnd, gag = nextGag())
        repeat(60 / fps) {
            c.update(1f / 60f); c.takeImpulse()?.let { if (it != "land") fox.impulse(it) }
            fox.heading = c.heading; fox.speed = c.speed / u; fox.crouch = c.crouch; fox.stretch = c.stretch
            fox.sit = if (c.pose == "sit") 1f else 0f; fox.lie = if (c.pose == "lie") 1f else 0f; fox.expression = c.face; fox.shadow = if (c.air || kotlin.math.abs(c.roll) > 20f) 0f else 1f
            fox.lookTarget = if (c.lookX.isNaN()) null else floatArrayOf(200f + (c.lookX - c.x) / u, 392f + (c.lookY - c.y) / u)
            fox.update(1f / 60f)
        }
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(bg, 0, 0, null)
        if (args.getOrNull(5) == "bars") { g.color = Color(0, 160, 90); g.stroke = java.awt.BasicStroke(3f); for (b in bars) if (b.vertical) g.drawLine(b.at.toInt(), b.from.toInt(), b.at.toInt(), b.to.toInt()) else g.drawLine(b.from.toInt(), b.at.toInt(), b.to.toInt(), b.at.toInt()) }
        g.translate(c.x.toDouble(), c.y.toDouble()); g.rotate(Math.toRadians(c.roll.toDouble())); g.scale(u.toDouble(), u.toDouble()); g.translate(-200.0, -392.0)
        fox.draw(J2DCanvas(g, emptyList())); g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(i)))
    }
}

/**
 * Броски. rig-preview - ФАЙЛ.png - - - - toss - - ПИТОМЕЦ
 * Тысячи случайных бросков на разных экранах и частотах кадров: всегда приземляется, не улетает, не дёргается. Потом — след одного полёта.
 */
fun tossMain(args: Array<String>) {
    var bad = 0; var shelf = 0; var wall = 0; var len = 0f; var far = 0f; var jump = 0f; var differ = 0f; val why = HashMap<String, Int>()
    for (seed in 0 until 6000) {
        val r = kotlin.random.Random(seed); val w = 1080f; val h = if (seed % 3 == 0) 900f else 2300f; val size = if (seed % 2 == 0) 270f else 160f
        val stand = floatArrayOf(size * 0.5f, size * 0.9f, w - size * 0.5f, h - 10f)
        val bars = List(r.nextInt(0, 7)) { val a = r.nextFloat() * w * 0.7f; com.teamcargo.pomogayka.rig.Bar(false, r.nextFloat() * h, a, a + 120f + r.nextFloat() * 700f) } + com.teamcargo.pomogayka.rig.ScreenFrame.edges(0f, 0f, w, h)
        val x = r.nextFloat() * (w + 100f) - 50f; val y = r.nextFloat() * (h + 100f) - 50f; val a = r.nextFloat() * 6.283f; val v = size * (5f + r.nextFloat() * 20f)
        fun go(fps: Float): com.teamcargo.pomogayka.rig.Climber {
            val c = com.teamcargo.pomogayka.rig.Climber(x, y, size, bars, stand, floatArrayOf(0f, 0f, w, h), kotlin.random.Random(seed), toss = floatArrayOf(v * kotlin.math.cos(a), v * kotlin.math.sin(a)))
            var t = 0f
            while (!c.done && t < 30f) { val ox = c.x; val oy = c.y; val or = c.roll; c.update(1f / fps); t += 1f / fps; jump = maxOf(jump, kotlin.math.hypot(c.x - ox, c.y - oy) * fps / size)
                far = maxOf(far, (stand[0] - c.x) / size - 0.7f, (c.x - stand[2]) / size - 0.7f); if (kotlin.math.abs(c.roll - or) * fps > 900f || c.roll.isNaN()) why.merge("кувырок рывком", 1, Int::plus) }
            len = maxOf(len, t)
            val p = if (!c.done) "не кончился" else if (c.roll != 0f || c.air) "не на лапах" else if (c.x < stand[0] - 1f || c.x > stand[2] + 1f || c.y < stand[1] - 1f || c.y > stand[3] + 1f) "за краем" else ""
            if (p != "") { bad++; why.merge(p, 1, Int::plus) }
            return c
        }
        val c = go(60f); val d = go(24f); differ = maxOf(differ, kotlin.math.hypot(c.x - d.x, c.y - d.y) / size); if (c.onShelf) shelf++; if (c.bounces > 0) wall++
    }
    println("бросков 12000: плохих $bad $why; на полку $shelf, с отскоком $wall из 6000; дольше всего %.1f с; быстрее всего %.1f ширины/с; за край дальше обычного на %.2f; 60 и 24 кадра расходятся на %.2f ширины".format(len, jump, far, differ))
    val W = 1500; val H = 900; val size = 210f; val u = size / 400f * com.teamcargo.pomogayka.rig.DrawnFox.SCALE
    val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = Color(238, 243, 250); g.fillRect(0, 0, W, H); g.color = Color(120, 150, 180); g.fillRect(980, 560, 360, 6); g.fillRect(0, H - 12, W, 6)
    val bars = listOf(com.teamcargo.pomogayka.rig.Bar(false, 560f, 980f, 1340f)); val stand = floatArrayOf(size * 0.5f, size * 0.9f, W - size * 0.5f, H - 12f)
    for ((k, v) in listOf(floatArrayOf(size * 5.6f, -size * 8f), floatArrayOf(-size * 9f, -size * 5f)).withIndex()) {
        val c = com.teamcargo.pomogayka.rig.Climber(if (k == 0) 260f else 560f, if (k == 0) 700f else 820f, size, bars, stand, floatArrayOf(0f, 0f, W.toFloat(), H.toFloat()), toss = v)
        val fox = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(args.getOrElse(9) { "fox" }, null); hang = 1f; sit = 0f; repeat(60) { update(1f / 60f) }; hang = 0f }; var n = 0
        while (!c.done && n < 200) {
            if (n % 11 == 0 && n < 130) { val b = g.create() as java.awt.Graphics2D; b.translate(c.x.toDouble(), c.y.toDouble())
                // как в окне: повёрнут вокруг середины тела, и всё, что не влезло в окно, обрезано
                val o = size * 0.36; val a = Math.toRadians(c.roll.toDouble()); b.translate(o * kotlin.math.sin(a), o * (1 - kotlin.math.cos(a))); b.clip(java.awt.geom.Rectangle2D.Double(-size / 2.0, -size * 1.15, size.toDouble(), size * 1.25)); b.translate(0.0, -o); b.rotate(a); b.translate(0.0, o)
                b.scale(u.toDouble(), u.toDouble()); b.translate(-200.0, -392.0); fox.draw(J2DCanvas(b, emptyList())); b.dispose() }
            c.update(1f / 60f); c.takeImpulse()?.let { if (it != "land") fox.impulse(it) }; n++
            fox.heading = c.heading; fox.speed = c.speed / u; fox.crouch = c.crouch; fox.stretch = c.stretch; fox.sit = if (c.pose == "sit") 1f else 0f; fox.expression = c.face; fox.shadow = if (c.air) 0f else 1f; fox.update(1f / 60f)
        }
    }
    g.dispose(); ImageIO.write(img, "png", File(args[1]))
}

/** Лист поз и походок. rig-preview - ФАЙЛ.png - - масштаб - anatomy - - ПИТОМЕЦ */
fun anatomyMain(args: Array<String>) {
    val k = args[4].toDouble(); val pet = args[9]; val sz = (400 * k).toInt()
    class Shot(val name: String, val head: Float, val time: Float, val set: (com.teamcargo.pomogayka.rig.DrawnFox) -> Unit)
    val rows = ArrayList<List<Shot>>()
    for ((n, v) in listOf("шаг" to 170f, "рысь" to 300f, "бег" to 500f)) rows += (0 until 10).map { i -> Shot(n, 0f, 2f + i * (if (v > 400) 0.042f else if (v > 200) 0.05f else 0.075f)) { it.sit = 0f; it.speed = v } }
    rows += listOf(0f, 45f, 90f, 135f, 215f, 270f).map { h -> Shot("стоит", h, 2f) { it.sit = 0f } } + listOf(45f, 90f, 215f, 270f).map { h -> Shot("идёт", h, 2.2f) { it.sit = 0f; it.speed = 170f } }
    rows += listOf(0f, 40f, 90f, 140f, 215f, 270f).map { h -> Shot("сидит", h, 2f) { } } + listOf(0f, 60f, 90f, 235f).map { h -> Shot("лежит", h, 2f) { it.sit = 0f; it.lie = 1f } }
    rows += listOf("curl" to 60f, "loaf" to 60f, "side" to 0f, "back" to 60f).map { (p, h) -> Shot(p, h, 6f) { it.sit = 0f; it.lie = 1f; it.sleep = 1f; it.napPose = p } } +
        listOf(Shot("потянулся", 15f, 2f) { it.sit = 0f; it.bow = 1f }, Shot("крадётся", 0f, 2f) { it.sit = 0f; it.crouch = 0.9f; it.speed = 110f }, Shot("прыжок", 0f, 1f) { it.sit = 0f; it.stretch = 0.7f; it.lift = 40f }, Shot("на руках", 90f, 2f) { it.sit = 0f; it.hang = 1f; it.lift = 50f },
            Shot("машет", 90f, 1.9f) { if (it.expression != "happy") { it.impulse("wave"); it.expression = "happy" } }, Shot("умывается", 50f, 1.4f) { if (it.expression != "content") { it.impulse("groom"); it.expression = "content" } })
    val one = { n: String, i: Int, t0: Float, dt: Float, h: Float, imp: String, set: (com.teamcargo.pomogayka.rig.DrawnFox) -> Unit -> val at = t0 + i * dt
        Shot(n, h, at) { f -> if (f.wagHz != 0.71f) { f.wagHz = 0.71f; f.heading = h; if (imp != "") f.impulse(imp) }; set(f) } }
    rows += (0 until 10).map { one(if (pet == "cat") "умывается" else "чешется", it, 0.3f, 0.13f, 40f, if (pet == "cat") "groom" else "scratch") { } }
    // лёг, встал: время считает сам риг
    val clock = java.util.WeakHashMap<Any, Float>()
    rows += (0 until 10).map { i -> val n = i * 0.3f; Shot("лёг и встал", 25f, 0.8f + n) { f -> val c = (clock[f] ?: 0f) + 1f / 120f; clock[f] = c; f.sit = 0f; f.lie = if (c in 0.8f..2.1f) 1f else 0f } }
    rows += (0 until 10).map { i -> Shot("прыжок", 0f, 0.6f + i * 0.075f) { f -> val c = (clock[f] ?: 0f) + 1f / 120f; clock[f] = c; f.sit = 0f; val u = (c - 0.75f) / 0.45f; f.crouch = if (c > 0.45f && u < 0f) 0.95f else if (u in 1f..1.35f) 1f else 0f; f.stretch = if (u in 0f..1f) 0.8f else 0f; f.lift = if (u in 0f..1f) 75f * 4f * u * (1f - u) else 0f } }
    rows += (0 until 10).map { i -> Shot("разворот сидя", 90f, 0.3f + i * 0.13f) { f -> val c = (clock[f] ?: 0f) + 1f / 120f; clock[f] = c; f.heading = if (c > 0.3f) 270f else 90f } }
    rows += (0 until 10).map { i -> Shot("на руках", 62f, 0.9f + i * 0.13f) { f -> val c = (clock[f] ?: 0f) + 1f / 120f; clock[f] = c; f.hang = 1f; f.lift = 50f; f.headTilt = 18f * sin(c * 5f) } }
    val img = BufferedImage(sz * 10, (sz + 18) * rows.size, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics()
    g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.font = Font("DejaVu Sans", Font.PLAIN, 12)
    for ((r, row) in rows.withIndex()) for ((i, s) in row.withIndex()) {
        val f = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(pet, null); heading = s.head }
        var t = 0f; while (t < s.time) { s.set(f); f.update(1f / 120f); t += 1f / 120f }
        val b = g.create() as java.awt.Graphics2D; b.clipRect(i * sz, r * (sz + 18), sz, sz + 18); b.color = Color(90, 84, 78); b.drawString(s.name + " " + s.head.toInt(), i * sz + 4, r * (sz + 18) + sz + 13)
        b.translate(i * sz, r * (sz + 18)); b.scale(k, k); b.translate(200.0, 384.0); b.scale(1.2, 1.2); b.translate(-200.0, -392.0); f.draw(J2DCanvas(b, emptyList())); b.dispose()
    }
    g.dispose(); ImageIO.write(img, "png", File(args[1]))
}

/** Фильм: три зверька рядом делают одно и то же, каждый по-своему. rig-preview - ПАПКА - КАДРОВ_В_СЕКУНДУ - - trio */
fun trioMain(args: Array<String>) {
    val out = File(args[1]).apply { mkdirs() }; val fps = args[3].toInt(); val pets = listOf("fox" to "лиса", "cat" to "кошка", "dog" to "собака")
    class Part(val sec: Float, val name: String, val set: (com.teamcargo.pomogayka.rig.DrawnFox, Float, (Float) -> Boolean) -> Unit)
    val parts = listOf(
        Part(3.6f, "идут шагом") { f, _, _ -> f.sit = 0f; f.heading = 0f; f.speed = 115f; f.wag = 0.5f; f.wagHz = 1.6f },
        Part(3.2f, "прибавили") { f, _, _ -> f.sit = 0f; f.heading = 0f; f.speed = 270f; f.wag = 0.3f },
        Part(3.2f, "бегут") { f, _, _ -> f.sit = 0f; f.heading = 0f; f.speed = 520f; f.expression = "excited" },
        Part(2.6f, "прыгают") { f, t, _ -> f.sit = 0f; f.heading = 0f; val c = t % 1.3f; val u = (c - 0.45f) / 0.45f; f.crouch = if (c < 0.45f) 0.95f * (c / 0.25f).coerceAtMost(1f) else if (u in 1f..1.35f) 1f else 0f; f.stretch = if (u in 0f..1f) 0.75f else 0f; f.lift = if (u in 0f..1f) 80f * 4f * u * (1f - u) else 0f },
        Part(3.2f, "разворачиваются") { f, t, _ -> f.sit = if (t > 2.6f) 1f else 0f; f.heading = if (t < 1.2f) 180f else if (t < 2.4f) 300f else 50f },
        Part(3.6f, "кошка умывается, остальные чешутся") { f, _, at -> f.heading = 40f; if (at(0.2f)) f.impulse(if (f.pet == "cat") "groom" else "scratch") },
        Part(2.4f, "прислушались") { f, _, at -> f.heading = 70f; f.expression = "curious"; if (at(0.2f)) f.impulse("listenR") },
        Part(2.6f, "потягиваются") { f, t, _ -> f.sit = 0f; f.heading = 20f; f.bow = if (t < 1.9f) 1f else 0f; f.expression = "content" },
        Part(2.4f, "крадутся") { f, _, _ -> f.sit = 0f; f.heading = 0f; f.crouch = 0.9f; f.speed = 85f; f.expression = "curious" },
        Part(2.6f, "ложатся") { f, _, _ -> f.sit = 0f; f.lie = 1f; f.heading = 30f },
        Part(4.4f, "спят") { f, _, _ -> f.sit = 0f; f.lie = 1f; f.sleep = 1f; f.napPose = when (f.pet) { "fox" -> "curl"; "cat" -> "loaf"; else -> "side" } },
        Part(2.2f, "встают") { f, _, _ -> f.sit = 0f; f.heading = 30f },
        Part(3f, "на руках") { f, t, _ -> f.sit = 0f; f.heading = 62f; f.hang = 1f; f.lift = 55f * (t * 3f).coerceAtMost(1f); f.headTilt = 16f * sin(t * 4f); f.expression = "surprised" })
    val W = 1260; val H = 460; val rigs = pets.map { p -> com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(p.first, null) } }; val road = FloatArray(3)
    var n = 0; val names = HashMap<Int, Double>(); val prev = arrayOfNulls<BufferedImage>(1)
    for (part in parts) { var t = 0f; val frames = (part.sec * fps).toInt()
        for (i in 0 until frames) {
            val t1 = (i + 1f) / fps; val was = t; val at = { x: Float -> x >= was && x < t1 }
            for ((k, f) in rigs.withIndex()) { f.speed = 0f; f.sit = 1f; f.lie = 0f; f.sleep = 0f; f.crouch = 0f; f.stretch = 0f; f.lift = 0f; f.bow = 0f; f.hang = 0f; f.headTilt = 0f; f.wag = 0.3f; f.wagHz = 0.8f; f.expression = "neutral"
                part.set(f, was, at); f.update(1f / fps); road[k] += f.speed / fps }
            t = t1
            val img = BufferedImage(W, H, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(238, 243, 250); g.fillRect(0, 0, W, H)
            g.color = Color(214, 224, 236); g.fillRect(0, 384, W, H - 384)
            for ((k, f) in rigs.withIndex()) { val b = g.create() as java.awt.Graphics2D; b.clipRect(k * 420, 0, 420, H)
                b.color = Color(150, 168, 190); for (q in -6..6) { val x = 210.0 + ((q * 70f - road[k] % 70f) * 1.2f); b.fillRect((k * 420 + x).toInt(), 392, 5, 12) }
                b.font = Font("DejaVu Sans", Font.BOLD, 18); b.color = Color(90, 84, 78); b.drawString(pets[k].second, k * 420 + 180, 436)
                b.translate(k * 420.0 + 210, 390.0); b.scale(1.2, 1.2); b.translate(-200.0, -392.0); f.draw(J2DCanvas(b, emptyList())); b.dispose() }
            g.color = Color(60, 56, 52); g.font = Font("DejaVu Sans", Font.BOLD, 24); g.drawString(part.name, 24, 38); g.dispose()
            ImageIO.write(img, "png", File(out, "%04d.png".format(n++)))
        } }
}

/** Лист дополнений: наряды с разных сторон, вещи, возраст. rig-preview - ФАЙЛ.png - - масштаб - extras - - ПИТОМЕЦ */
fun extrasMain(args: Array<String>) {
    val k = args[4].toDouble(); val pet = args[9]; val sz = (400 * k).toInt()
    class Shot(val name: String, val head: Float, val set: (com.teamcargo.pomogayka.rig.DrawnFox) -> Unit, val time: Float = 2f)
    val rows = ArrayList<List<Shot>>(); val O = com.teamcargo.pomogayka.rig.Outfit
    val turns = listOf(90f, 55f, 0f, 180f, 270f)
    val wears = O.HEAD.drop(1).map { it.first to com.teamcargo.pomogayka.rig.Outfit(head = it.first, neck = "scarf") } + ("nightcap" to com.teamcargo.pomogayka.rig.Outfit(head = "nightcap", neck = "bow")) + O.EYES.drop(1).map { it.first to com.teamcargo.pomogayka.rig.Outfit(eyes = it.first, neck = "bow") }
    for (two in wears.chunked(2)) rows += two.flatMap { (n, w) -> turns.mapIndexed { i, h -> Shot(n, h, { it.wear = w; if (i in 2..3) { it.sit = 0f; it.speed = 170f } }) } }
    rows += turns.map { h -> Shot("наушники", h, { it.phones = true; it.groove = 1f }) } + listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { g -> Shot("рост $g", 90f, { it.grow = g }) }
    rows += (0 until 5).map { i -> Shot("малыш идёт", 20f, { it.grow = 0f; it.sit = 0f; it.speed = 120f }, 2f + i * 0.09f) } + listOf(0f, 180f, 270f).map { Shot("малыш сидит", it, { f -> f.grow = 0f }) } + Shot("малыш спит", 60f, { it.grow = 0f; it.sit = 0f; it.lie = 1f; it.sleep = 1f; it.napPose = "curl" }, 6f) + Shot("малыш лежит", 60f, { it.grow = 0f; it.sit = 0f; it.lie = 1f })
    rows += listOf(1f, 0.5f, 0f).map { a -> Shot("миска $a", 90f, { it.prop = "bowl"; it.amount = a; it.dip = if (a == 0f) 0f else 1f }) } + listOf(0.1f, 1f).map { a -> Shot("ванночка", 90f, { it.prop = "tub"; it.amount = a }) } + Shot("книжка", 90f, { it.prop = "book"; it.wear = com.teamcargo.pomogayka.rig.Outfit(eyes = "glasses") }) + Shot("страница", 90f, { if (it.prop == "") it.prop = "book"; if (it.wagHz != 0.72f && it.amount == 1f) { it.amount = 0.99f }; it.impulse("page") }) + Shot("геймпад", 90f, { it.prop = "pad"; it.expression = "excited" }) + Shot("зонт", 90f, { it.prop = "umbrella" }) + Shot("заряжается", 90f, { it.prop = "charge"; it.amount = 0.4f })
    rows += listOf("water", "bed", "clock", "pause").map { m -> Shot("записка", 90f, { it.mouth = m }) } + Shot("несёт", 40f, { it.mouth = "clock"; it.sit = 0f; it.speed = 170f }) + Shot("села батарея", 90f, { it.prop = "battery"; it.amount = 0.12f; it.expression = "sleepy" }) + listOf(60f, 105f, 150f).map { s -> Shot("спрятался $s", 90f, { it.sink = s; it.expression = "curious" }) } + Shot("брызги", 90f, { it.prop = "tub"; if (it.amount == 1f) { it.amount = 0.9f }; if (it.expression != "happy") { it.expression = "happy"; it.impulse("splash"); it.impulse("shake") } }, 0.35f)
    rows += listOf("curl", "loaf", "side", "back").flatMap { p -> listOf(false, true).map { b -> Shot(if (b) "одеяло $p" else "шарф $p", if (p == "side") 0f else 60f, { it.sit = 0f; it.lie = 1f; it.sleep = 1f; it.napPose = p; it.blanket = b; it.wear = com.teamcargo.pomogayka.rig.Outfit(head = if (b) "nightcap" else "", neck = "scarf") }, 6f) } } + Shot("лежит", 60f, { it.sit = 0f; it.lie = 1f; it.wear = com.teamcargo.pomogayka.rig.Outfit(neck = "scarf") }) + Shot("бег", 0f, { it.sit = 0f; it.speed = 480f; it.wear = com.teamcargo.pomogayka.rig.Outfit(head = "cap", neck = "scarf") })
    val img = BufferedImage(sz * 10, (sz + 18) * rows.size, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics()
    g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height); g.font = Font("DejaVu Sans", Font.PLAIN, 12)
    for ((r, row) in rows.withIndex()) for ((i, s) in row.withIndex()) {
        val f = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(pet, null); heading = s.head }
        var t = 0f; while (t < s.time) { s.set(f); f.update(1f / 120f); t += 1f / 120f }
        val b = g.create() as java.awt.Graphics2D; b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); b.clipRect(i * sz, r * (sz + 18), sz, sz + 18); b.color = Color(90, 84, 78); b.drawString(s.name + " " + s.head.toInt(), i * sz + 4, r * (sz + 18) + sz + 13)
        b.translate(i * sz, r * (sz + 18)); b.scale(k, k); b.translate(200.0, 384.0); b.scale(1.2, 1.2); b.translate(-200.0, -392.0); f.draw(J2DCanvas(b, emptyList())); b.dispose()
    }
    g.dispose(); ImageIO.write(img, "png", File(args[1]))
}

/** Проверка сценок и «понимания»: каждая сценка от начала до конца, без скачков и вылетов. rig-preview - ПАПКА - - - scenes */
fun scenesMain(args: Array<String>) {
    var bad = 0; fun check(n: String, ok: Boolean, x: Any = "") { if (!ok) bad++; println((if (ok) "OK    " else "ПЛОХО ") + n + " " + x) }
    // ---- чем занят хозяин
    fun mode(f: (com.teamcargo.pomogayka.rig.Attention, Long) -> Unit, sec: Int): String { val a = com.teamcargo.pomogayka.rig.Attention(); val seen = LinkedHashSet<String>(); var t = 100_000L; val end = t + sec * 1000; while (t < end) { f(a, t); val m = a.mode(t); if (m != "") seen += m; if (a.musicOn(t)) seen += "+music"; t += 20 }; return seen.joinToString(",") }
    check("листает ленту", mode({ a, t -> if (t % 1500 < 400 && t % 100 == 0L) a.scroll(t) }, 20) == "scroll")
    val rd = mode({ a, t -> if (t % 14000 < 500 && t % 100 == 0L) a.scroll(t) }, 80); check("читает", rd == "read", rd)
    val nw = mode({ a, t -> a.open("news", t); if (t % 20000 < 500 && t % 100 == 0L) a.scroll(t) }, 60); check("новости", nw == "read", nw)
    check("печатает", mode({ a, t -> if (t % 260 == 0L) a.key(t) }, 10) == "type")
    val slow = com.teamcargo.pomogayka.rig.Attention(); var typedAt = 0L; for (t in 100_000L..112_000L step 20) { if (t % 1_600 == 0L) slow.key(t); if (typedAt == 0L && slow.mode(t) == "type") typedAt = t - 100_000L }
    check("печатает одним пальцем", typedAt in 1..7_000, typedAt)
    check("музыка", mode({ a, t -> a.music(t % 30000 > 2000, t) }, 40) == "+music"); check("видео", mode({ a, t -> a.video(true, t) }, 8) == "video"); check("звонок", mode({ a, t -> a.call(true, t) }, 5) == "call"); check("игра", mode({ a, t -> a.open("game", t); if (t % 400 == 0L) a.tap(t) }, 6) == "game")
    check("тишина", mode({ _, _ -> }, 60) == "")
    // ---- сценки
    val area = floatArrayOf(110f, 260f, 970f, 2100f); val w = 220f
    class T : com.teamcargo.pomogayka.rig.Toy { override var cx = 700f; override var cy = 1500f; var vx = 500f; override val moving get() = kotlin.math.abs(vx) > 40; override val held = false; override val gone = false; var bitten = 0; override fun carry(x: Float, y: Float) { cx = x; cy = y; vx = 0f; bitten++ }; override fun drop() { cy += 20f } ; fun step(dt: Float) { cx = (cx + vx * dt).coerceIn(30f, 1050f); vx *= kotlin.math.exp(-1.6f * dt) } }
    val R = com.teamcargo.pomogayka.rig.DrawnFox.SCALE; val unit = w / 400f * R
    val names = listOf("hide", "hide+", "fetch", "tail", "ask", "ask+", "eat", "bath", "bed", "note", "note+", "joy", "sulk", "wait", "dance", "charge", "battery", "rain", "nap", "nap+", "zoom", "bug", "dig", "edge", "hunt", "peek type", "peek scroll", "peek video")
    val pets = listOf("fox", "cat", "dog"); val dir = File(args[1]); dir.mkdirs()
    for ((ni, n) in names.withIndex()) {
        val pet = pets[ni % 3]; var longest = 0f; var jump = 0f; var out = 0f; var ok = true; var words = 0; var extra = ""
        val shots = ArrayList<BufferedImage>()
        for (r in 0 until 30) {
            val toy = T(); val f = com.teamcargo.pomogayka.rig.DrawnFox().apply { setPet(pets[(ni + r) % 3], null); grow = if (r % 4 == 1) 0f else 1f; if (r == 0) setPet(pet, null) }
            val x0 = 110f + Math.random().toFloat() * 860f; val y0 = 260f + Math.random().toFloat() * 1840f
            val s: com.teamcargo.pomogayka.rig.Scene = run { when (n) { "hide", "hide+" -> HideScene(x0, y0, w, area, listOf(floatArrayOf(300f, 900f, 0f), floatArrayOf(700f, 2100f, 0f), floatArrayOf(0f, 1200f, -1f), floatArrayOf(0f, 1700f, 1f)))
                "fetch" -> FetchScene(x0, y0, w, area, toy, 540f, 1700f) { floatArrayOf(curX + (f.noseX - 200f) * unit, curY + (f.noseY - 392f) * unit) }; "tail" -> TailScene(x0, y0, w, area); "nap", "nap+", "zoom", "bug", "dig", "edge" -> Whims.scene(n.trimEnd('+'), Place(x0, y0, w, area, emptyList()))!!
                "hunt" -> { var at = floatArrayOf(300f, 900f, 0f); var k = 0; HuntScene(x0, y0, w, area, 10f) { if (++k % 160 == 0) at = floatArrayOf(110f + Math.random().toFloat() * 860f, 260f + Math.random().toFloat() * 1840f, at[2] + 1f); at } }
                "peek type", "peek scroll", "peek video" -> PeekScene(x0, y0, w, area, 300f + 400f * Math.random().toFloat(), 1300f, n.substringAfter(' ')); "ask", "ask+" -> AskScene(x0, y0, w, area, "food"); "eat" -> EatScene(x0, y0, w, area); "bath" -> BathScene(x0, y0, w, area); "bed" -> BedScene(x0, y0, w, area, 20f)
                "note", "note+" -> NoteScene(x0, y0, w, area, "water", "пей"); "joy" -> JoyScene(x0, y0, w, area, "ура", true); "sulk" -> SulkScene(x0, y0, w, area, 12f); "wait" -> WaitScene(x0, y0, w, area, 300f, 900f, "тут"); "dance" -> DanceScene(x0, y0, w, area, 10f); else -> DeviceScene(x0, y0, w, area, n, 0.4f) } }
            var t = 0f; var px = s.x; var py = s.y; var next = 0f
            while (!s.done && t < 200f) {
                val dt = 0.016f; t += dt; toy.step(dt); if (n.endsWith("+") && s.wantsTouch && Math.random() < 0.02) s.touch(); curX = s.x; curY = s.y; s.update(dt); s.takeWords()?.let { words++ }
                jump = maxOf(jump, kotlin.math.hypot(s.x - px, s.y - py)); px = s.x; py = s.y; out = maxOf(out, area[0] - s.x, s.x - area[2]); if (s.y < area[1] - 2 || s.y > area[3] + 2 || s.x.isNaN() || s.y.isNaN() || s.heading.isNaN()) ok = false
                f.dress(s, unit); f.lookTarget = null; f.update(dt)
                if (r == 0 && t >= next && shots.size < 90) { next += 0.45f; val im = BufferedImage(150, 170, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.color = Color(238, 243, 250); g.fillRect(0, 0, 150, 170); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(150, 150, 160); g.font = Font("DejaVu Sans", Font.PLAIN, 9); g.drawString("%.1f %s".format(t, if (s.wantsTouch) "жми" else ""), 3, 10); g.translate(75, 150); g.scale(0.36, 0.36); g.translate(-200, -392); f.draw(J2DCanvas(g, emptyList())); g.dispose(); shots += im }
            }
            longest = maxOf(longest, t); if (!s.done) ok = false
            if (s is com.teamcargo.pomogayka.rig.HideScene) extra = "нашли ${s.found}"; if (s is com.teamcargo.pomogayka.rig.FetchScene) { extra = "принёс ${s.brought}"; if (!s.brought) ok = false }; if (s is com.teamcargo.pomogayka.rig.AskScene) extra = "дали ${s.granted}"
        }
        check("%-7s".format(n), ok && jump < 14f, "до %.0f с, рывок %.1f px, за край %.0f px, реплик %d %s".format(longest, jump, out, words, extra))
        val cols = 15; val rows = (shots.size + cols - 1) / cols; val sheet = BufferedImage(cols * 150, rows * 170, BufferedImage.TYPE_INT_RGB); val g = sheet.createGraphics(); g.color = Color(238, 243, 250); g.fillRect(0, 0, sheet.width, sheet.height); shots.forEachIndexed { i, b -> g.drawImage(b, i % cols * 150, i / cols * 170, null) }; g.dispose(); ImageIO.write(sheet, "png", File(dir, "s_$n.png"))
    }
    // ---- друг: пять минут рядом с главным, который ходит, сидит и спит
    run { val m = floatArrayOf(500f, 1500f); val b = com.teamcargo.pomogayka.rig.Buddy("cat", null, 300f, 1400f, w, { area }); val did = LinkedHashMap<String, Int>(); var jump = 0f; var t = 0f; var was = ""; var tx = 500f; var ty = 1500f; var close = 9999f; var out = false
        while (t < 600f) { val dt = 0.016f; t += dt; val sleep = t % 200f > 140f; if (!sleep && (t % 12f) < dt) { tx = 110f + Math.random().toFloat() * 860f; ty = 260f + Math.random().toFloat() * 1840f }; val d = kotlin.math.hypot(tx - m[0], ty - m[1]); val mv = !sleep && d > 5; if (mv) { m[0] += (tx - m[0]) / d * 150f * dt; m[1] += (ty - m[1]) / d * 150f * dt }
            b.mate.x = m[0]; b.mate.y = m[1]; b.mate.asleep = sleep; b.mate.moving = mv; val px = b.x; val py = b.y; b.update(dt); jump = maxOf(jump, kotlin.math.hypot(b.x - px, b.y - py)); if (b.what != was) { was = b.what; did[was] = (did[was] ?: 0) + 1 }; b.takeInvite(); if (sleep && t % 200f > 190f) close = minOf(close, kotlin.math.hypot(b.x - m[0], b.y - m[1])); if (b.x !in 100f..980f || b.y !in 250f..2110f) out = true; if (b.rig.lie > 0.5f && b.rig.sleep > 0.5f) did["спит"] = 1 }
        check("друг", jump < 14f && !out && close < w * 0.7f && "спит" in did, "$did рывок %.1f, во сне рядом %.0f px".format(jump, close)); b.leave(); t = 0f; while (t < 15f && !b.gone) { t += 0.016f; b.update(0.016f) }; check("друг ушёл", b.gone, "за %.1f с".format(t)) }
    // ---- память, напоминания, телефон
    run { val m = HashMap<String, String>(); val st = object : com.teamcargo.pomogayka.rig.Store { override fun text(key: String) = m[key]; override fun put(key: String, value: String) { m[key] = value } }
        val F = com.teamcargo.pomogayka.rig.Feature.entries; val o = com.teamcargo.pomogayka.rig.Options(st); fun life() = com.teamcargo.pomogayka.rig.Life(o, com.teamcargo.pomogayka.rig.Memory(st))
        check("по умолчанию всё выключено", F.size == 9 && F.none { o.on(it) }); val day = java.util.GregorianCalendar(2026, 4, 12, 15, 0).timeInMillis
        fun run(l: com.teamcargo.pomogayka.rig.Life, from: Long, sec: Int): List<String> { val r = ArrayList<String>(); for (i in 0 until sec) { l.second(from + i * 1000L, true); l.urgent(false)?.let { r += it.kind + ":" + it.icon } }; return r }
        val off = life(); off.power(false, 0.5f); off.power(true, 0.5f); off.power(false, 0.1f); off.shaken(day); off.petted(0.5f, 0.5f); o.lessonEnd = day + 5000; check("выключено — молчит", run(off, day, 8000).isEmpty() && off.ideas(day, 1f).isEmpty() && off.arrive(day) == null)
        o.lessonEnd = 0L; for (f in F) o.set(f, true); val l = life(); o.lessonEnd = day + 60_000; val got = run(l, day, 7300); check("вода раз в час и таймер", got == listOf("note:clock", "note:water", "note:water"), got)
        val eve = java.util.GregorianCalendar(2026, 4, 12, 21, 0).timeInMillis; val g2 = run(l, eve, 3 * 3600 + 1800).filter { "bed" in it }; check("пора спать — один раз за вечер", g2.size == 1, g2)
        l.power(false, 0.5f); l.power(true, 0.5f); val c1 = l.urgent(false)?.kind; l.power(false, 0.14f); val c2 = l.urgent(false)?.kind; l.power(false, 0.13f); check("зарядка и батарея", c1 == "charge" && c2 == "battery" && l.urgent(false) == null, "$c1 $c2")
        for (i in 0..12) l.pressure(day + i * 700_000L, 1012f - i * 0.25f); check("к дождю", l.urgent(false)?.kind == "rain"); val l3 = life(); for (i in 0..12) l3.pressure(day + i * 700_000L, if (i < 6) 1012f else 1008f); check("лифт — не дождь", l3.urgent(false) == null)
        repeat(4) { l.petted(0.1f, 0.9f) }; val l2 = life(); val fv = l2.mem.favourite(); check("помнит место после перезапуска", fv != null && fv[0] < 0.25f && fv[1] > 0.8f, fv?.toList() ?: ""); val j = l2.arrive(l2.mem.lastSeen + 20 * 3_600_000L); check("скучал", j?.kind == "joy!", j?.text ?: "")
        val r0 = com.teamcargo.pomogayka.rig.DrawnFox(); l2.mem.born = day; l2.dress(r0, day, false); val a0 = r0.grow; l2.dress(r0, day + 7 * 86_400_000L, false); val a1 = r0.grow; l2.dress(r0, day + 15 * 86_400_000L, false); check("растёт", a0 < 0.01f && a1 in 0.45f..0.55f && r0.grow == 1f)
        val ny = java.util.GregorianCalendar(2026, 11, 31, 12, 0).timeInMillis; l2.dress(r0, ny, false); check("наряд на Новый год", r0.wear.head == "santa", r0.wear); l2.dress(r0, eve + 2 * 3_600_000L, false); check("ночью колпак", r0.wear.head == "nightcap", r0.wear) }
    println(if (bad == 0) "ИТОГ: всё хорошо" else "ИТОГ: ПЛОХО $bad"); if (bad > 0) System.exit(1)
}
private var curX = 0f; private var curY = 0f

/** Все звуки подряд в один WAV и их мерки: длина, громкость, основная частота, щелчки на краях. */
fun soundsMain(out: String) {
    val all = java.io.ByteArrayOutputStream(); var bad = 0
    for ((n, a) in Voice.all()) {
        val s = Voice.pack(a); val r = Voice.RATE; val rms = kotlin.math.sqrt(s.sumOf { it.toDouble() * it } / s.size); val peak = s.maxOf { kotlin.math.abs(it.toInt()) }
        var best = 0; var bm = 0.0; val mid = s.size / 3; val m = minOf(4096, s.size - mid)
        for (f in 20..6000 step (if (m < 2000) 40 else 10)) { var x = 0.0; var y = 0.0; for (i in 0 until m) { val p = 2 * Math.PI * f * i / r; x += s[mid + i] * kotlin.math.cos(p); y += s[mid + i] * kotlin.math.sin(p) }; val e = x * x + y * y; if (e > bm) { bm = e; best = f } }
        val clip = s.count { kotlin.math.abs(it.toInt()) >= 32760 }; val edge = maxOf(kotlin.math.abs(s.first().toInt()), kotlin.math.abs(s.last().toInt())); val ok = clip < 3 && edge < 900 && peak > 3000 && !a.any { it.isNaN() }; if (!ok) bad++
        println("%s %-7s %.2f с, пик %d, средняя %.0f, громче всего %d Гц, края %d, срезано %d".format(if (ok) "OK   " else "ПЛОХО", n, s.size / r.toFloat(), peak, rms, best, edge, clip))
        for (v in s) { all.write(v.toInt() / 2 and 255); all.write(v.toInt() / 2 shr 8) }; repeat(r / 2 * 2) { all.write(0) }
    }
    val b = all.toByteArray(); javax.sound.sampled.AudioSystem.write(javax.sound.sampled.AudioInputStream(b.inputStream(), javax.sound.sampled.AudioFormat(Voice.RATE.toFloat(), 16, 1, true, false), (b.size / 2).toLong()), javax.sound.sampled.AudioFileFormat.Type.WAVE, File(out))
    println(if (bad == 0) "ИТОГ: звуки в порядке" else "ИТОГ: ПЛОХО $bad")
}

/** Не свисает ли спящий ниже окошка: сколько единиц рига рисуется под землёй. На телефоне и ПК внизу есть 33. */
fun belowMain() {
    var bad = 0
    for (pet in listOf("fox", "cat", "dog")) for (pose in listOf("curl", "loaf", "side", "back")) for (cover in listOf(false, true)) {
        val f = com.teamcargo.pomogayka.rig.DrawnFox(); f.setPet(pet, null); f.sit = 0f; f.lie = 1f; f.sleep = 1f; f.napPose = pose; f.blanket = cover; f.shadow = 0f; f.heading = 30f; var low = 0
        for (i in 0 until 30 * 9) { f.update(1f / 30f); if (i < 120 || i % 15 != 0) continue
            val im = BufferedImage(400, 500, BufferedImage.TYPE_INT_ARGB); val g = im.createGraphics(); f.draw(J2DCanvas(g, emptyList())); g.dispose()
            for (y in 499 downTo 393) if ((0 until 400).any { im.getRGB(it, y) ushr 24 > 90 }) { low = maxOf(low, y - 392); break } }
        if (low > 32) bad++; println("%s %s %s%s: %d".format(if (low > 32) "ПЛОХО" else "OK   ", pet, pose, if (cover) " под одеялом" else "", low)) }
    println(if (bad == 0) "ИТОГ: всё хорошо" else "ИТОГ: ПЛОХО $bad")
}

/** Ролик о дополнениях, со звуком: rig-preview - ФАЙЛ.mp4 - - - - show */
fun showMain(out: String) {
    val W = 960; val H = 640; val fps = 25; val w = 300f; val unit = w / 400f * com.teamcargo.pomogayka.rig.DrawnFox.SCALE; val area = floatArrayOf(150f, 300f, W - 150f, 560f); val rate = Voice.RATE
    val raw = File("$out.wav"); val tmp = File("$out.tmp.mp4"); val snd = FloatArray(rate * 150); var n = 0
    val ff = ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", "${W}x$H", "-r", "$fps", "-i", "-", "-pix_fmt", "yuv420p", "-crf", "20", tmp.path).redirectError(ProcessBuilder.Redirect.INHERIT).start(); val pipe = ff.outputStream.buffered(1 shl 20)
    fun voice(k: Float = 1f) = Voice { make, v -> val d = make(); val at = (n.toLong() * rate / fps).toInt(); for (i in d.indices) if (at + i < snd.size) snd[at + i] += d[i] / 32768f * v * k }
    class Yarn : com.teamcargo.pomogayka.rig.Toy { val art = YarnArt(); override var cx = 780f; override var cy = 500f; var vx = -420f; var vy = -160f; override val moving get() = kotlin.math.hypot(vx, vy) > 40; override val held = false; override val gone = false; var teeth = false
        override fun carry(x: Float, y: Float) { teeth = true; cx = x; cy = y; vx = 0f; vy = 0f }; override fun drop() { teeth = false; vy = 60f }
        fun step(dt: Float) { if (!teeth) { cx += vx * dt; cy += vy * dt; if (cx !in 40f..920f) { vx = -vx * 0.7f; cx = cx.coerceIn(40f, 920f) }; if (cy !in 330f..545f) { vy = -vy * 0.6f; cy = cy.coerceIn(330f, 545f) } }; art.roll(vx * dt / 24f, vy * dt / 24f, dt); val k = kotlin.math.exp(-1.3f * dt); vx *= k; vy *= k } }
    fun part(title: String, sec: Float, pets: List<DrawnFox>, sceneOf: ((DrawnFox) -> Scene)?, toy: Yarn? = null, touchAt: List<Float> = emptyList(), buddy: Buddy? = null, frame: (Float) -> Unit = {}) {
        val f = pets[0]; val s = sceneOf?.invoke(f); val vs = pets.map { voice(if (pets.size > 1) 0.7f else 1f) }; val bv = voice(0.8f); var words = ""; var until = 0f; var t = 0f
        while (t < sec) { val dt = 1f / fps
            if (touchAt.any { it in t..(t + dt) }) s?.touch(); toy?.step(dt)
            if (s != null) { curX = s.x; curY = s.y; if (!s.done) s.update(dt); s.takeWords()?.let { words = it; until = t + 3.2f }; f.dress(if (s.done) null else s, unit); if (buddy != null) { buddy.mate.x = s.x; buddy.mate.y = s.y; buddy.mate.busy = true } }
            frame(t); pets.forEachIndexed { i, q -> q.update(dt); vs[i].update(dt, q) }; buddy?.let { it.update(dt); bv.update(dt, it.rig) }
            val img = BufferedImage(W, H, BufferedImage.TYPE_3BYTE_BGR); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(238, 243, 250); g.fillRect(0, 0, W, H)
            fun pet(q: DrawnFox, x: Float, y: Float) { val b = g.create() as java.awt.Graphics2D; b.translate(x.toDouble(), y.toDouble()); b.scale(unit.toDouble(), unit.toDouble()); b.translate(-200.0, -392.0); q.draw(J2DCanvas(b, emptyList())); b.dispose() }
            buddy?.let { if (it.y <= (s?.y ?: 0f)) pet(it.rig, it.x, it.y) }
            pets.forEachIndexed { i, q -> if (s != null) pet(q, s.x, s.y) else pet(q, W * (i + 0.5f) / pets.size, 540f) }
            buddy?.let { if (it.y > (s?.y ?: 0f)) pet(it.rig, it.x, it.y) }
            toy?.let { val b = g.create() as java.awt.Graphics2D; b.translate(it.cx.toDouble(), it.cy.toDouble()); b.scale(0.65, 0.65); b.translate(-50.0, -50.0); it.art.draw(J2DCanvas(b, emptyList()), 1f); b.dispose() }
            g.font = Font("DejaVu Sans", Font.BOLD, 26); g.color = Color(60, 56, 52); g.drawString(title, 26, 44)
            if (t < until && s != null) { g.font = Font("DejaVu Sans", Font.PLAIN, 18); val tw = g.fontMetrics.stringWidth(words); val bx = (s.x - tw / 2f - 14).coerceIn(8f, W - tw - 36f).toInt(); val by = (s.y - w * 1.0f - 40).coerceAtLeast(60f).toInt(); g.color = Color(43, 48, 58); g.fillRoundRect(bx, by, tw + 28, 38, 26, 26); g.color = Color.WHITE; g.drawString(words, bx + 14, by + 25) }
            g.dispose(); pipe.write((img.raster.dataBuffer as java.awt.image.DataBufferByte).data); n++; t += dt }
    }
    fun rig(p: String, grown: Float = 1f) = DrawnFox().apply { setPet(p, null); grow = grown }
    part("Малыш обедает", 9.5f, listOf(rig("fox", 0f)), { EatScene(480f, 540f, w, area) })
    part("Купание: потри — будет пена", 10f, listOf(rig("cat")), { BathScene(480f, 540f, w, area) }, touchAt = listOf(2f, 2.7f, 3.4f, 4.1f))
    val ball = Yarn(); part("«Принеси мячик»", 9f, listOf(rig("dog")), { f -> FetchScene(300f, 540f, w, area, ball, 480f, 540f) { floatArrayOf(curX + (f.noseX - 200f) * unit, curY + (f.noseY - 392f) * unit) } }, toy = ball)
    part("Прятки", 15f, listOf(rig("fox")), { HideScene(480f, 540f, w, floatArrayOf(150f, 300f, W - 150f, 640f), listOf(floatArrayOf(0f, 520f, -1f), floatArrayOf(0f, 480f, 1f), floatArrayOf(500f, 640f, 0f))) }, touchAt = listOf(7f, 13f))
    val trio = listOf(rig("fox"), rig("cat"), rig("dog")); part("Наряды", 5f, trio, null) { t -> trio[0].wear = Outfit("cap", "glasses", "scarf"); trio[1].wear = Outfit("crown", "", "bow"); trio[2].wear = Outfit("propeller", "dark", "scarf"); trio.forEachIndexed { i, q -> q.sit = 1f; q.heading = 90f + 38f * kotlin.math.sin(t * 1.3f + i) } }
    val b = Buddy("cat", null, 760f, 540f, w, { area }); part("Второй зверёк: салки", 8f, listOf(rig("fox")), { TagScene(300f, 520f, w, area, b) }, buddy = b)
    part("Записка в зубах", 7.5f, listOf(rig("dog")), { NoteScene(200f, 540f, w, area, "water", "Попей водички") })
    val dj = rig("cat"); part("Играет музыка", 8f, listOf(dj), { DanceScene(480f, 540f, w, area, 7f) }) { dj.phones = true }
    val rd = rig("fox"); part("Ты читаешь — и он читает", 6f, listOf(rd), null) { t -> rd.sit = 1f; rd.prop = "book"; rd.heading = 90f; if (t % 2f < 1f / fps) rd.impulse("page") }
    part("Поставили на зарядку", 6f, listOf(rig("dog")), { DeviceScene(480f, 540f, w, area, "charge", 0.6f) })
    part("Спокойной ночи", 13f, listOf(rig("fox").apply { wear = Outfit("nightcap") }), { BedScene(480f, 540f, w, area, 30f) })
    pipe.close(); ff.waitFor(); val len = (n.toLong() * rate / fps).toInt(); val pcm = ByteArray(len * 2); for (i in 0 until len) { val v = (kotlin.math.tanh(snd[i] * 1.6f) * 30000).toInt(); pcm[i * 2] = v.toByte(); pcm[i * 2 + 1] = (v shr 8).toByte() }
    javax.sound.sampled.AudioSystem.write(javax.sound.sampled.AudioInputStream(pcm.inputStream(), javax.sound.sampled.AudioFormat(rate.toFloat(), 16, 1, true, false), len.toLong()), javax.sound.sampled.AudioFileFormat.Type.WAVE, raw)
    ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-i", tmp.path, "-i", raw.path, "-c:v", "copy", "-c:a", "aac", "-b:a", "128k", "-shortest", out).inheritIO().start().waitFor(); tmp.delete(); raw.delete(); println("$out: ${n / fps} с")
}

/** Как садится и встаёт: строки — ракурсы, столбцы — кадры. rig-preview - ФАЙЛ.png - - - - sitting - - ПИТОМЕЦ */
fun sittingMain(out: String, pet: String) {
    val hs = listOf(0f, 30f, 60f, 90f, 135f, 180f, 270f); val n = 16; val c = 200; val img = BufferedImage(n * c, hs.size * c, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    for ((r, h) in hs.withIndex()) { val f = DrawnFox(); f.setPet(pet, null); f.heading = h; f.sit = 0f; repeat(80) { f.update(1f / 60f) }
        for (i in 0 until n) { f.sit = if (i in 1..10) 1f else 0f; val b = g.create(i * c, r * c, c, c) as Graphics2D; b.scale(0.5, 0.5); f.draw(J2DCanvas(b, emptyList())); b.dispose(); repeat(if (i in 7..9) 20 else 5) { f.update(1f / 60f) } } }
    ImageIO.write(img, "png", File(out))
}

/** Кадры подряд. rig-preview - ФАЙЛ.png - - - - frames - - ПИТОМЕЦ УГОЛ С_КАДРА */
fun framesMain(out: String, pet: String, h: Float, from: Int) { val c = 300; val img = BufferedImage(6 * c, c, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, c)
    val f = DrawnFox(); f.setPet(pet, null); f.shadow = 0f; f.heading = h; f.sit = 0f; repeat(150) { f.update(1f / 60f) }
    for (i in 0 until from + 6) { f.sit = if (i < 50) 1f else 0f; f.update(1f / 60f); if (i >= from) { val b = g.create((i - from) * c, 0, c, c) as Graphics2D; b.translate(-50.0, -110.0); f.draw(J2DCanvas(b, emptyList())); b.dispose() } }
    ImageIO.write(img, "png", File(out)) }

/** Крупно: посадка в середине и в конце. rig-preview - ФАЙЛ.png - - - - sitbig */
fun sitBigMain(out: String) {
    val hs = listOf(0f, 45f, 90f, 135f, 225f, 270f); val c = 300; val steps = listOf(0, 7, 12, 18, 60); val img = BufferedImage(hs.size * c, 3 * steps.size * c, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    for ((r, pet) in listOf("cat", "fox", "dog").withIndex()) for ((k, h) in hs.withIndex()) { val f = DrawnFox(); f.setPet(pet, null); f.heading = h; f.sit = 0f; repeat(80) { f.update(1f / 60f) }; f.sit = 1f; var t = 0
        for ((q, st) in steps.withIndex()) { while (t < st) { f.update(1f / 60f); t++ }; val b = g.create(k * c, (r * steps.size + q) * c, c, c) as Graphics2D; b.scale(0.95, 0.95); b.translate(-42.0, -108.0); f.draw(J2DCanvas(b, emptyList())); b.dispose() } }
    ImageIO.write(img, "png", File(out))
}

/** Наушники: каждый питомец с разных сторон. */
fun phonesMain(out: String, big: Boolean = false) {
    val hs = if (big) listOf(0f, 30f, 60f, 75f, 90f, 240f) else (0 until 12).map { it * 30f }; val c = if (big) 340 else 260; val img = BufferedImage(hs.size * c, 4 * c, BufferedImage.TYPE_INT_RGB); val g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    for ((r, q) in listOf("fox" to 1f, "cat" to 1f, "dog" to 1f, "cat" to 0f).withIndex()) for ((k, h) in hs.withIndex()) { val f = DrawnFox(); f.setPet(q.first, null); f.grow = q.second; f.phones = true; f.heading = h; f.sit = 1f; repeat(90) { f.update(1f / 60f) }; val b = g.create(k * c, r * c, c, c) as Graphics2D; if (big) { b.scale(1.7, 1.7); b.translate(-100.0, -140.0) } else { b.scale(0.9, 0.9); b.translate(-56.0, -140.0) }; f.draw(J2DCanvas(b, emptyList())); b.dispose() }
    ImageIO.write(img, "png", File(out))
}

/**
 * Не скачет ли форма. Рывок — насколько площадь силуэта сорвалась с плавного хода между соседними кадрами
 * (просто быстрое движение рывком не считается); полнота — ширина туловища; хвост не считается, он часто уходит за голову. rig-preview - x - - - - shape
 */
fun shapeMain() {
    val out = listOf("fox" to 1f, "cat" to 1f, "dog" to 1f, "cat" to 0f).parallelStream().map { (pet, grow) ->
        fun shot(f: DrawnFox): IntArray { val im = BufferedImage(400, 460, BufferedImage.TYPE_INT_ARGB); val g = im.createGraphics(); f.draw(J2DCanvas(g, emptyList())); g.dispose(); return (im.raster.dataBuffer as java.awt.image.DataBufferInt).data }
        fun area(f: DrawnFox) = shot(f).count { it ushr 24 > 200 }.toFloat()
        fun wide(f: DrawnFox): Int { val px = shot(f); return (330..372).maxOf { y -> var l = 0; var r = 0; while (px[y * 400 + 199 - l] ushr 24 > 200) l++; while (px[y * 400 + 200 + r] ushr 24 > 200) r++; 2 * minOf(l, r) } }
        fun rig(h: Float, sit: Float) = DrawnFox().apply { setPet(pet, null); this.grow = grow; noTail = true; shadow = 0f; heading = h; this.sit = sit; repeat(150) { update(1f / 60f) } }
        class Track { var worst = 0f; var at = ""; var a = -1f; var b = -1f
            fun next(v: Float, name: String) { if (b > 0f) { val j = kotlin.math.abs(v - 2f * a + b) / a; if (j > worst) { worst = j; at = name } }; b = a; a = v } }
        val sits = Track(); for (h in listOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)) { val f = rig(h, 0f); sits.a = -1f; sits.b = -1f
            for (i in 0 until 100) { f.sit = if (i < 50) 1f else 0f; f.update(1f / 60f); sits.next(area(f), "${h.toInt()}°, кадр $i") } }
        val turn = Track(); for (sit in listOf(0f, 1f)) { val f = rig(0f, sit); turn.a = -1f; turn.b = -1f; for (i in 1..240) { f.heading = i * 1.5f; f.update(1f / 60f); turn.next(area(f), "${(i * 1.5f).toInt()}° ${if (sit > 0f) "сидя" else "стоя"}") } }
        val w = listOf(90f, 270f).map { h -> wide(rig(h, 0f)) to wide(rig(h, 1f)) }
        val ok = sits.worst < 0.015f && turn.worst < 0.015f && w.all { it.second < it.first * 1.45f }
        "%s %s%s: рывок при посадке %.2f%% (%s), при повороте %.2f%% (%s); ширина тела стоя → сидя: спереди %d → %d, сзади %d → %d".format(if (ok) "OK   " else "ПЛОХО", pet, if (grow < 1f) " малыш" else "", sits.worst * 100, sits.at, turn.worst * 100, turn.at, w[0].first, w[0].second, w[1].first, w[1].second)
    }.toList()
    out.forEach { println(it) }; val bad = out.count { it.startsWith("ПЛОХО") }
    println(if (bad == 0) "ИТОГ: форма не скачет" else "ИТОГ: ПЛОХО $bad")
}
