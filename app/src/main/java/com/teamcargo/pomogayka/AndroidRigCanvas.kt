package com.teamcargo.pomogayka

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import com.teamcargo.pomogayka.rig.Coat
import com.teamcargo.pomogayka.rig.RigCanvas
import com.teamcargo.pomogayka.rig.RigData

/**
 * Отрисовка рига на Android: слои натягиваются на сетки через Canvas.drawBitmapMesh.
 * [vectorOnly] — для лисёнка, нарисованного кодом: картинки слоёв не загружаются.
 */
class AndroidRigCanvas(res: Resources, coatId: String? = null, vectorOnly: Boolean = false) : RigCanvas {
    private val bitmaps: List<Bitmap?>
    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    var canvas: Canvas? = null

    val ready: Boolean

    init {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val ids = mapOf(
            "tail" to R.drawable.rig_tail, "body" to R.drawable.rig_body,
            "ear_l" to R.drawable.rig_ear_l, "ear_r" to R.drawable.rig_ear_r,
            "head" to R.drawable.rig_head, "eye_l" to R.drawable.rig_eye_l, "eye_r" to R.drawable.rig_eye_r,
            "lid_l" to R.drawable.rig_lid_l, "lid_r" to R.drawable.rig_lid_r,
            "sleep" to R.drawable.rig_sleep, "paw" to R.drawable.rig_paw, "paw_b" to R.drawable.rig_paw_b
        )
        val coat = Coat.byId(coatId)
        bitmaps = if (vectorOnly) emptyList() else RigData.LAYERS.map { l ->
            val b = ids[l.name]?.let { BitmapFactory.decodeResource(res, it, opts) }
            if (b == null || coat.id == "fire") b else {
                // перекраска окраса: один раз при загрузке
                val m = b.copy(Bitmap.Config.ARGB_8888, true)
                val px = IntArray(m.width * m.height)
                m.getPixels(px, 0, m.width, 0, 0, m.width, m.height)
                Coat.apply(coat, l.name, px)
                m.setPixels(px, 0, m.width, 0, 0, m.width, m.height)
                m
            }
        }
        ready = bitmaps.all { it != null }
    }

    override fun drawMesh(layer: Int, verts: FloatArray, alpha: Float) {
        val c = canvas ?: return
        val b = bitmaps[layer] ?: return
        val l = RigData.LAYERS[layer]
        meshPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawBitmapMesh(b, l.meshW, l.meshH, verts, 0, null, 0, meshPaint)
    }

    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var tintColor = -1

    override fun drawMeshTinted(layer: Int, verts: FloatArray, argb: Int) {
        val c = canvas ?: return
        val b = bitmaps[layer] ?: return
        val l = RigData.LAYERS[layer]
        val rgb = argb and 0xFFFFFF
        if (rgb != tintColor) {   // фильтр — только при смене цвета, прозрачность меняется без выделения памяти
            tintColor = rgb
            tintPaint.colorFilter = PorterDuffColorFilter(rgb or (0xFF shl 24), PorterDuff.Mode.SRC_IN)
        }
        tintPaint.alpha = (argb ushr 24) and 0xFF
        c.drawBitmapMesh(b, l.meshW, l.meshH, verts, 0, null, 0, tintPaint)
    }

    private fun toPath(p: FloatArray, close: Boolean): Path {
        path.rewind()
        var i = 0
        while (i < p.size) {
            if (i == 0) path.moveTo(p[0], p[1]) else path.lineTo(p[i], p[i + 1])
            i += 2
        }
        if (close) path.close()
        return path
    }

    override fun pushClip(poly: FloatArray) {
        val c = canvas ?: return
        c.save()
        c.clipPath(toPath(poly, true))
    }

    override fun popClip() { canvas?.restore() }

    // Тёмная тема (особенно MIUI) сама перекрашивает сплошные светлые заливки в чёрные, а радиальные
    // градиенты не трогает — поэтому даже ровный цвет кладём градиентом из двух одинаковых цветов.
    // Шейдеров мало: цвет хранится непрозрачным, а прозрачность задаёт кисть — поэтому угасающие тени и искры новых не создают.
    private val solidKeys = IntArray(256); private val solids = arrayOfNulls<android.graphics.Shader>(256)
    private fun solid(p: Paint, argb: Int) {
        val c = argb or (0xFF shl 24); var i = (c * -0x61c88647) ushr 24; var n = 0
        while (solids[i] != null && solidKeys[i] != c && n < 8) { i = (i + 1) and 255; n++ }
        if (solids[i] == null || solidKeys[i] != c) { solidKeys[i] = c; solids[i] = android.graphics.RadialGradient(0f, 0f, 1000f, c, c, android.graphics.Shader.TileMode.CLAMP) }
        val s = solids[i]; if (p.shader !== s) p.shader = s
        val a = argb ushr 24; if (p.alpha != a) p.alpha = a
    }
    override fun fillPolygon(poly: FloatArray, argb: Int) {
        if (argb ushr 24 == 0) return
        solid(grad, argb); canvas?.drawPath(toPath(poly, true), grad)
    }

    private val grad = Paint(Paint.ANTI_ALIAS_FLAG)
    private val union = Path()
    // за кадр одни и те же светотени нужны по нескольку раз вперемешку — помним последние
    private class Light(val x: Float, val y: Float, val r: Float, val hold: Float, val inner: Int, val outer: Int, val shader: android.graphics.Shader)
    private val lights = arrayOfNulls<Light>(24); private var lightAt = 0
    private fun light(cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int): android.graphics.Shader {
        for (l in lights) if (l != null && l.x == cx && l.y == cy && l.r == r && l.inner == inner && l.outer == outer && l.hold == hold) return l.shader
        val s = android.graphics.RadialGradient(cx, cy, r, intArrayOf(inner, outer), floatArrayOf(hold.coerceIn(0f, 0.98f), 1f), android.graphics.Shader.TileMode.CLAMP)
        lights[lightAt] = Light(cx, cy, r, hold, inner, outer, s); lightAt = (lightAt + 1) % lights.size; return s
    }
    override fun fillShapes(polys: List<FloatArray>, cx: Float, cy: Float, r: Float, hold: Float, inner: Int, outer: Int) {
        if (outer ushr 24 == 0 && (r <= 0.5f || inner ushr 24 == 0)) return
        union.rewind(); union.fillType = Path.FillType.WINDING
        for (q in polys.indices) {
            val p = polys[q]; val n = p.size / 2; val cw = com.teamcargo.pomogayka.rig.clockwise(p)
            for (k in 0 until n) { val i = if (cw) k else n - 1 - k; if (k == 0) union.moveTo(p[i * 2], p[i * 2 + 1]) else union.lineTo(p[i * 2], p[i * 2 + 1]) }
            union.close()
        }
        if (r <= 0.5f) solid(grad, outer) else { grad.shader = light(cx, cy, r, hold, inner, outer); if (grad.alpha != 255) grad.alpha = 255 }
        canvas?.drawPath(union, grad)
    }

    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        if (argb ushr 24 == 0) return
        solid(stroke, argb); stroke.strokeWidth = width
        canvas?.drawPath(toPath(pts, false), stroke)
    }
    override fun strokeLines(lines: List<FloatArray>, width: Float, argb: Int) {
        if (argb ushr 24 == 0) return
        union.rewind()
        for (q in lines.indices) { val p = lines[q]; union.moveTo(p[0], p[1]); var i = 2; while (i < p.size) { union.lineTo(p[i], p[i + 1]); i += 2 } }
        solid(stroke, argb); stroke.strokeWidth = width; canvas?.drawPath(union, stroke)
    }
}
