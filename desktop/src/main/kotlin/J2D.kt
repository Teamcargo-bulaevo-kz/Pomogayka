import com.teamcargo.pomogayka.rig.RigCanvas
import com.teamcargo.pomogayka.rig.RigData
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.TexturePaint
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.image.BufferedImage

/**
 * Риг на Java2D. Каждый треугольник сетки заливается текстурой слоя через аффинное преобразование
 * (без клипов — так быстро хватает на 60 кадров в секунду).
 */
class J2DRigCanvas(private val layers: List<BufferedImage>) : RigCanvas {
    lateinit var g: Graphics2D
    private val paints = layers.map { TexturePaint(it, Rectangle(0, 0, it.width, it.height)) }
    private val tinted = HashMap<Long, TexturePaint>()
    private val clips = ArrayDeque<java.awt.Shape?>()
    private val tri = Path2D.Float()
    private val src = AffineTransform()
    private val dst = AffineTransform()
    private val sx = FloatArray(3); private val sy = FloatArray(3)
    private val dx = FloatArray(3); private val dy = FloatArray(3)

    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) = mesh(layer, verts, alpha, paints[layer])

    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {
        val rgb = argb and 0xFFFFFF
        val key = (layer.toLong() shl 32) or rgb.toLong()
        val p = tinted.getOrPut(key) {
            val s = layers[layer]
            val img = BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB)
            val tg = img.createGraphics(); tg.drawImage(s, 0, 0, null)
            tg.composite = AlphaComposite.SrcIn; tg.color = Color(rgb); tg.fillRect(0, 0, img.width, img.height); tg.dispose()
            TexturePaint(img, Rectangle(0, 0, img.width, img.height))
        }
        mesh(layer, verts, ((argb ushr 24) and 0xFF) / 255f, p)
    }

    private fun mesh(layer: Int, verts: FloatArray, alpha: Float, paint: TexturePaint) {
        if (alpha <= 0.003f) return
        val l = RigData.LAYERS[layer]; val img = layers[layer]
        val mw = l.meshW; val mh = l.meshH
        val cw = img.width.toFloat() / mw; val ch = img.height.toFloat() / mh
        val oldT = g.transform; val oldC = g.composite; val oldP = g.paint
        val oldAA = g.getRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING)
        // треугольники перекрываются — сглаживание краёв не нужно и только даёт швы (край силуэта задаёт прозрачность картинки)
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_OFF)
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0f, 1f))
        g.paint = paint
        for (r in 0 until mh) for (c in 0 until mw) {
            for (t in 0..1) {
                if (t == 0) { set(0, c, r, verts, mw, cw, ch); set(1, c + 1, r, verts, mw, cw, ch); set(2, c, r + 1, verts, mw, cw, ch) }
                else { set(0, c + 1, r, verts, mw, cw, ch); set(1, c + 1, r + 1, verts, mw, cw, ch); set(2, c, r + 1, verts, mw, cw, ch) }
                src.setTransform((sx[1] - sx[0]).toDouble(), (sy[1] - sy[0]).toDouble(), (sx[2] - sx[0]).toDouble(), (sy[2] - sy[0]).toDouble(), sx[0].toDouble(), sy[0].toDouble())
                dst.setTransform((dx[1] - dx[0]).toDouble(), (dy[1] - dy[0]).toDouble(), (dx[2] - dx[0]).toDouble(), (dy[2] - dy[0]).toDouble(), dx[0].toDouble(), dy[0].toDouble())
                try { dst.concatenate(src.createInverse()) } catch (e: Exception) { continue }
                // исходный треугольник чуть шире, чтобы между треугольниками не было швов
                val mx = (sx[0] + sx[1] + sx[2]) / 3f; val my = (sy[0] + sy[1] + sy[2]) / 3f
                tri.reset()
                for (i in 0..2) {
                    val ex = sx[i] + Math.signum(sx[i] - mx) * 0.9f; val ey = sy[i] + Math.signum(sy[i] - my) * 0.9f
                    if (i == 0) tri.moveTo(ex, ey) else tri.lineTo(ex, ey)
                }
                tri.closePath()
                g.transform = oldT; g.transform(dst)
                g.fill(tri)
            }
        }
        g.transform = oldT; g.composite = oldC; g.paint = oldP
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, oldAA)
    }

    private fun set(i: Int, c: Int, r: Int, v: FloatArray, mw: Int, cw: Float, ch: Float) {
        sx[i] = c * cw; sy[i] = r * ch
        val k = (r * (mw + 1) + c) * 2
        dx[i] = v[k]; dy[i] = v[k + 1]
    }

    private fun path(p: FloatArray, close: Boolean): Path2D.Float {
        val path = Path2D.Float()
        var i = 0
        while (i < p.size) { if (i == 0) path.moveTo(p[0], p[1]) else path.lineTo(p[i], p[i + 1]); i += 2 }
        if (close) path.closePath()
        return path
    }

    override fun pushClip(poly: FloatArray) { clips.addLast(g.clip); g.clip(path(poly, true)) }
    override fun popClip() { g.clip = clips.removeLastOrNull() }
    override fun fillPolygon(poly: FloatArray, argb: Int) { g.color = Color(argb, true); g.fill(path(poly, true)) }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        g.color = Color(argb, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(path(pts, false))
    }
}
