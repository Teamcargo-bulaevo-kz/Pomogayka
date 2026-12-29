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

/** Отрисовка рига на Android: слои натягиваются на сетки через Canvas.drawBitmapMesh. */
/** [vectorOnly] — для лисёнка, нарисованного кодом: картинки слоёв не загружаются. */
class AndroidRigCanvas(res: Resources, coatId: String? = null, vectorOnly: Boolean = false) : RigCanvas {
    private val bitmaps: List<Bitmap?>
    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
        path.reset()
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

    override fun fillPolygon(poly: FloatArray, argb: Int) {
        fill.color = argb
        canvas?.drawPath(toPath(poly, true), fill)
    }

    private val grad = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun fillPolygonRadial(poly: FloatArray, cx: Float, cy: Float, r: Float, inner: Int, outer: Int) {
        if (r <= 0.5f) { fillPolygon(poly, outer); return }
        grad.shader = android.graphics.RadialGradient(cx, cy, r, inner, outer, android.graphics.Shader.TileMode.CLAMP)
        canvas?.drawPath(toPath(poly, true), grad)
    }

    override fun strokePolyline(pts: FloatArray, width: Float, argb: Int) {
        stroke.color = argb; stroke.strokeWidth = width
        canvas?.drawPath(toPath(pts, false), stroke)
    }
}
