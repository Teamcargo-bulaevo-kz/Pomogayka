package com.teamcargo.pomogayka.rig

// Сгенерировано build_rig.py — координаты слоёв лисёнка в пространстве рига 400×400.
object RigData {
    const val SIZE = 400f
    /** имя, x, y, ширина, высота, ячеек сетки по X и Y */
    val LAYERS = listOf(
        LayerDef("tail", 242f, 223f, 118f, 156f, 10, 12),
        LayerDef("body", 99f, 208f, 208f, 179f, 14, 14),
        LayerDef("ear_l", 50f, 19f, 115f, 150f, 6, 9),
        LayerDef("ear_r", 200f, 42f, 129f, 143f, 7, 8),
        LayerDef("head", 40f, 54f, 253f, 210f, 22, 18),
        LayerDef("eye_l", 91f, 139f, 63f, 66f, 12, 12),
        LayerDef("eye_r", 181f, 155f, 64f, 62f, 12, 12),
        LayerDef("lid_l", 83f, 130f, 80f, 83f, 6, 6),
        LayerDef("lid_r", 173f, 146f, 80f, 80f, 6, 6),
        LayerDef("sleep", 10f, 146f, 380f, 246f, 24, 16),
        LayerDef("paw", 112f, 288f, 61f, 100f, 8, 14),
        LayerDef("paw_b", 162f, 290f, 56f, 100f, 6, 14),
    )
    val EYE_L = floatArrayOf(122.4f, 171.3f, 25.7f, 27.4f)
    val EYE_R = floatArrayOf(212.6f, 185.6f, 25.9f, 25.9f)
    /** Блики роговицы: x, y, радиус. */
    val CATCH_L = floatArrayOf(138.6f, 167.5f, 3.4f)
    val CATCH_R = floatArrayOf(217.4f, 177.9f, 3.8f)
}

class LayerDef(val name: String, val x: Float, val y: Float, val w: Float, val h: Float, val meshW: Int, val meshH: Int)
