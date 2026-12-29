import com.teamcargo.pomogayka.rig.RigCanvas
import com.teamcargo.pomogayka.rig.clockwise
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
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) {
        val path = Path2D.Float(Path2D.WIND_NON_ZERO)
        for (p in polys) {
            val n = p.size / 2; val cw = clockwise(p)
            for (k in 0 until n) { val i = if (cw) k else n - 1 - k; if (k == 0) path.moveTo(p[i * 2], p[i * 2 + 1]) else path.lineTo(p[i * 2], p[i * 2 + 1]) }
            path.closePath()
        }
        g.paint = if (r <= 0.5f) Color(outer, true)
            else RadialGradientPaint(cx, cy, r, floatArrayOf(hold.coerceIn(0f, 0.98f), 1f), arrayOf(Color(inner, true), Color(outer, true)))
        g.fill(path)
    }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        g.color = Color(argb, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(path(pts, false))
    }
}
