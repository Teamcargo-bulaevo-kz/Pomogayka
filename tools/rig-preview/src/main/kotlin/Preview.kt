import com.teamcargo.pomogayka.rig.FoxRig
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
    if (args.getOrNull(6) == "drawn") { drawnMain(args); return }
    if (args.getOrNull(6) == "ball") { ballMain(args); return }
    if (args.getOrNull(6) == "anatomy") { anatomyMain(args); return }
    if (args.getOrNull(6) == "trio") { trioMain(args); return }
    if (args.getOrNull(6) == "climb") { climbMain(args); return }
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
