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
import javax.imageio.ImageIO

/** Программная отрисовка сеток (на телефоне это делает Canvas.drawBitmapMesh). */
class J2DCanvas(private val g: Graphics2D, private val layers: List<BufferedImage>) : RigCanvas {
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

    override fun pushClip(poly: FloatArray) { clips.addLast(g.clip); g.clip(path(poly, true)) }
    override fun popClip() { g.clip = clips.removeLast() }
    override fun fillPolygon(poly: FloatArray, argb: Int) { g.color = Color(argb, true); g.fill(path(poly, true)) }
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

fun main(args: Array<String>) {
    val layersDir = File(args[0]); val out = File(args[1]); out.mkdirs()
    val seconds = args.getOrElse(2) { "31" }.toFloat()
    val fps = args.getOrElse(3) { "30" }.toInt()
    val scale = args.getOrElse(4) { "1" }.toDouble()
    val only = args.getOrNull(5)?.takeIf { it != "-" }?.split(",")?.map { it.toFloat() }
    val scene = args.getOrElse(6) { "showcase" }
    val sleep = SleepRig()
    val layers = RigData.LAYERS.map { ImageIO.read(File(layersDir, "rig_${it.name}.png")) }
    val rig = FoxRig()
    val n = (seconds * fps).toInt()
    var prev = -1f
    for (f in 0..n) {
        val t = f.toFloat() / fps
        val label = if (scene == "sleep") "спит: дыхание, уши, сны" else showcase(rig, t, prev)
        prev = t
        if (scene == "sleep") sleep.update(1f / fps) else rig.update(1f / fps)
        if (only != null && only.none { Math.abs(it - t) < 0.5f / fps }) continue
        val size = (400 * scale).toInt()
        val img = BufferedImage(size, size + (24 * scale).toInt(), BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
        g.color = Color(0, 0, 0, 40); g.fillOval((size * 0.25).toInt(), (size * 0.955).toInt(), (size * 0.6).toInt(), (size * 0.05).toInt())
        g.color = Color(90, 84, 78); g.font = Font("DejaVu Sans", Font.PLAIN, (13 * scale).toInt()); g.drawString(label, (6 * scale).toInt(), (size + 18 * scale).toInt())
        g.scale(scale, scale)
        if (scene == "sleep") sleep.draw(J2DCanvas(g, layers)) else rig.draw(J2DCanvas(g, layers))
        g.dispose()
        ImageIO.write(img, "png", File(out, "f_%04d.png".format(f)))
    }
}
