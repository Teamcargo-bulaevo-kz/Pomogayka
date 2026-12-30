import com.teamcargo.pomogayka.rig.RigCanvas
import com.teamcargo.pomogayka.rig.clockwise
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Paint
import java.awt.RadialGradientPaint
import java.awt.geom.Path2D

/** Фигуры лисёнка на Java2D. Картинок нет — всё рисуется кодом. Контур и краски переиспользуются: окно перерисовывается десятки раз в секунду. */
class VectorCanvas : RigCanvas {
    lateinit var g: Graphics2D
    private val clips = ArrayDeque<java.awt.Shape?>()
    private val shape = Path2D.Float(Path2D.WIND_NON_ZERO, 1024)
    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {}
    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {}
    private fun line(p: FloatArray) { var i = 0; while (i < p.size) { if (i == 0) shape.moveTo(p[0], p[1]) else shape.lineTo(p[i], p[i + 1]); i += 2 } }
    private fun path(p: FloatArray, close: Boolean): Path2D.Float { shape.reset(); line(p); if (close) shape.closePath(); return shape }
    override fun pushClip(poly: FloatArray) { clips.addLast(g.clip); g.clip(path(poly, true)) }
    override fun popClip() { g.clip = clips.removeLastOrNull() }
    override fun fillPolygon(poly: FloatArray, argb: Int) { if (argb ushr 24 == 0) return; g.color = Color(argb, true); g.fill(path(poly, true)) }

    // светотень считается один раз на несколько частей тела
    private class Light(val x: Float, val y: Float, val r: Float, val hold: Float, val inner: Int, val outer: Int, val paint: Paint)
    private val lights = arrayOfNulls<Light>(24); private var at = 0
    private fun light(x: Float, y: Float, r: Float, hold: Float, inner: Int, outer: Int): Paint {
        for (l in lights) if (l != null && l.x == x && l.y == y && l.r == r && l.inner == inner && l.outer == outer && l.hold == hold) return l.paint
        val p = RadialGradientPaint(x, y, r, floatArrayOf(hold.coerceIn(0f, 0.98f), 1f), arrayOf(Color(inner, true), Color(outer, true)))
        lights[at] = Light(x, y, r, hold, inner, outer, p); at = (at + 1) % lights.size; return p
    }
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) {
        if (outer ushr 24 == 0 && (r <= 0.5f || inner ushr 24 == 0)) return
        shape.reset()
        for (p in polys) {
            val n = p.size / 2; val cw = clockwise(p)
            for (k in 0 until n) { val i = if (cw) k else n - 1 - k; if (k == 0) shape.moveTo(p[i * 2], p[i * 2 + 1]) else shape.lineTo(p[i * 2], p[i * 2 + 1]) }
            shape.closePath()
        }
        g.paint = if (r <= 0.5f) Color(outer, true) else light(cx, cy, r, hold, inner, outer)
        g.fill(shape)
    }
    private fun pen(width: Float, argb: Int) { g.color = Color(argb, true); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND) }
    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) { if (argb ushr 24 == 0) return; pen(width, argb); g.draw(path(pts, false)) }
    override fun strokeLines(lines: List<FloatArray>, width: Float, argb: Int) { if (argb ushr 24 == 0) return; pen(width, argb); shape.reset(); for (l in lines) line(l); g.draw(shape) }
}

/** Просит перерисовать не каждый тик, а когда пора: [every] мс — в покое реже, в движении каждый раз. */
class Beat { private var last = 0L
    fun due(every: Int): Boolean { val now = System.nanoTime(); if (every > 0 && now - last < every * 1_000_000L) return false; last = now; return true } }

/**
 * Кадр собирается в обычной картинке в памяти и попадает в окно одним куском. Если рисовать сотню фигур прямо в окно,
 * каждая едет в видеокарту отдельно, мелкими плитками, — это в разы дороже самого рисования.
 * Панель должна быть isOpaque = true: тогда Swing не стирает окно перед каждым кадром.
 */
class Sheet {
    private var img: java.awt.image.BufferedImage? = null; private var clean = IntArray(0)
    val canvas = VectorCanvas()
    fun paint(to: Graphics2D, w: Int, h: Int, draw: (Graphics2D) -> Unit) {
        val kx = to.transform.scaleX; val ky = to.transform.scaleY       // крупный масштаб экрана: рисуем в настоящих точках
        val pw = Math.ceil(w * kx).toInt().coerceAtLeast(1); val ph = Math.ceil(h * ky).toInt().coerceAtLeast(1)
        val im = img?.takeIf { it.width == pw && it.height == ph } ?: java.awt.image.BufferedImage(pw, ph, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE).also { img = it; clean = IntArray(pw * ph) }
        im.raster.setDataElements(0, 0, pw, ph, clean)
        val g = im.createGraphics(); g.scale(kx, ky)
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE)
        canvas.g = g; draw(g); g.dispose()
        // новый кадр заменяет старый целиком, вместе с прозрачными местами: если сначала стирать окно, питомец мигает
        val old = to.transform; val mix = to.composite; to.composite = java.awt.AlphaComposite.Src
        to.scale(1 / kx, 1 / ky); to.drawImage(im, 0, 0, null); to.transform = old; to.composite = mix
    }
}
