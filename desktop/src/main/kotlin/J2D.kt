import com.teamcargo.pomogayka.rig.RigCanvas
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.geom.Path2D

/** Фигуры лисёнка на Java2D. Картинок нет — всё рисуется кодом. */
class VectorCanvas : RigCanvas {
    lateinit var g: Graphics2D
    private val clips = ArrayDeque<java.awt.Shape?>()
    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {}
    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {}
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
    override fun fillPolygonRadial(poly: FloatArray, cx: Float, cy: Float, r: Float, inner: Int, outer: Int) {
        if (r <= 0.5f) { fillPolygon(poly, outer); return }
        g.paint = RadialGradientPaint(cx, cy, r, floatArrayOf(0f, 1f), arrayOf(Color(inner, true), Color(outer, true)))
        g.fill(path(poly, true))
    }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        g.color = Color(argb, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(path(pts, false))
    }
}
