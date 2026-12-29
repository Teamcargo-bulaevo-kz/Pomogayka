package com.teamcargo.pomogayka.rig

import kotlin.math.max
import kotlin.math.min

/**
 * Окрас лисёнка: перекрашивает слои рига без новых рисунков.
 * Рыжий мех переводится в новый цвет «градиентной картой» по яркости — светотень и шерстинки
 * сохраняются. Отдельно меняется цвет глаз (радужка) и, у светлых окрасов, тёмные «носочки».
 */
object Coat {
    class Style(
        val id: String, val title: String,
        val furDark: Int, val furLight: Int,          // рыжий мех -> этот градиент
        val creamTint: Int = -1,                      // светлая грудка (или -1 — оставить)
        val sockDark: Int = -1, val sockLight: Int = -1,   // тёмные лапки и кончики ушей (или -1)
        val iris: Int = -1,                           // цвет радужки (или -1)
        val mark: Int = -1                            // отметины: полоски котика, ушки и пятно собачки
    )

    val STYLES = listOf(
        Style("fire", "Рыжик", 0, 0),
        Style("ember", "Огонёк", 0x6E0F06, 0xFF7A3C, iris = 0x8A4A1C),
        Style("silver", "Чернобурка", 0x16161C, 0x9A9EAA, creamTint = 0xE6E8EE, iris = 0xD9A21E),
        Style("arctic", "Песец", 0x8E9BB0, 0xFFFFFF, creamTint = 0xFFFFFF, sockDark = 0x6E7686, sockLight = 0xC9D0DC, iris = 0x3D8FD8),
        Style("choco", "Шоколадка", 0x2E160C, 0xB8794E, iris = 0x6BA34A),
        Style("sakura", "Сакура", 0xA2455E, 0xFFC4D4, creamTint = 0xFFF2F5, iris = 0x7B4FC9)
    )

    val CATS = listOf(
        Style("smoke", "Дымок", 0x5E6478, 0xC9CFDD, creamTint = 0xFFFFFF, sockDark = 0xF2F2F6, sockLight = 0xFFFFFF, iris = 0x7CC26A, mark = 0x5A5F72),
        Style("ginger", "Апельсин", 0xC9561A, 0xFFB566, creamTint = 0xFFF6EA, sockDark = 0xFFEFDC, sockLight = 0xFFFFFF, iris = 0x6FB65A, mark = 0xBF4E17),
        Style("night", "Уголёк", 0x17161D, 0x5A586A, creamTint = 0xFFFFFF, sockDark = 0xF2F2F6, sockLight = 0xFFFFFF, iris = 0xF2C230, mark = 0x1C1B24),
        Style("milk", "Сметанка", 0xD9CDBF, 0xFFFFFF, creamTint = 0xFFFFFF, sockDark = 0xFFFFFF, sockLight = 0xFFFFFF, iris = 0x5AA9E0, mark = 0xE2A566)
    )
    val DOGS = listOf(
        Style("honey", "Медовый", 0xB9702E, 0xFFD08A, creamTint = 0xFFFAF0, sockDark = 0xFFF3E0, sockLight = 0xFFFFFF, iris = 0x8A5526, mark = 0x8A4A22),
        Style("cocoa", "Какао", 0x4A2817, 0xB07A50, creamTint = 0xFFEFDC, sockDark = 0xF6E2CA, sockLight = 0xFFF3E4, iris = 0xA8712F, mark = 0x4B2818),
        Style("cloud", "Облачко", 0xC9BFB4, 0xFFFFFF, creamTint = 0xFFFFFF, sockDark = 0xFFFFFF, sockLight = 0xFFFFFF, iris = 0x6B4A2E, mark = 0x7C5236)
    )
    /** Окрасы питомца: fox, cat, dog. */
    fun list(pet: String) = when (pet) { "cat" -> CATS; "dog" -> DOGS; else -> STYLES }
    /** Под каким ключом хранится окрас питомца. */
    fun key(pet: String) = pet + "_coat"
    fun of(pet: String, id: String?) = list(pet).firstOrNull { it.id == id } ?: list(pet)[0]
    fun byId(id: String?) = of("fox", id)

    /** Перекрасить пиксели слоя [layer] (ARGB, на месте). */
    fun apply(style: Style, layer: String, px: IntArray) {
        if (style.id == "fire") return
        val eye = layer == "eye_l" || layer == "eye_r"
        val hsv = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            toHsv(r, g, b, hsv)
            val h = hsv[0]; val s = hsv[1]; val v = hsv[2]
            val lum = (0.30f * r + 0.59f * g + 0.11f * b) / 255f
            var nr = r.toFloat(); var ng = g.toFloat(); var nb = b.toFloat()
            if (eye) {
                // радужка: коричневая, насыщенная, не слишком тёмная (зрачок и блик не трогаем)
                if (style.iris >= 0) {
                    val w = band(h, 8f, 48f, 8f) * ramp(s, 0.25f, 0.45f) * ramp(v, 0.16f, 0.32f)
                    if (w > 0f) {
                        val t = min(1f, lum * 1.9f)
                        val ir = (style.iris shr 16) and 0xFF; val ig = (style.iris shr 8) and 0xFF; val ib = style.iris and 0xFF
                        nr = mix(nr, ir * t * 1.1f, w); ng = mix(ng, ig * t * 1.1f, w); nb = mix(nb, ib * t * 1.1f, w)
                    }
                }
            } else {
                // рыжий мех
                val wFur = band(h, 6f, 48f, 7f) * ramp(s, 0.32f, 0.55f) * ramp(v, 0.25f, 0.4f)
                // светлая грудка/мордочка: тёплая, малонасыщенная, яркая
                val wCream = if (style.creamTint >= 0) band(h, 10f, 55f, 12f) * (1f - ramp(s, 0.32f, 0.55f)) * ramp(v, 0.62f, 0.8f) else 0f
                // тёмные носочки и кончики ушей
                val wSock = if (style.sockDark >= 0) (1f - ramp(v, 0.22f, 0.42f)) * (1f - wFur) else 0f
                if (wFur > 0f) {
                    val t = ((lum - 0.18f) / 0.62f).coerceIn(0f, 1f)
                    nr = mix(nr, grad(style.furDark, style.furLight, t, 16), wFur)
                    ng = mix(ng, grad(style.furDark, style.furLight, t, 8), wFur)
                    nb = mix(nb, grad(style.furDark, style.furLight, t, 0), wFur)
                }
                if (wCream > 0f) {
                    val k = lum.coerceIn(0f, 1f)
                    nr = mix(nr, ((style.creamTint shr 16) and 0xFF) * k * 1.08f, wCream * 0.85f)
                    ng = mix(ng, ((style.creamTint shr 8) and 0xFF) * k * 1.08f, wCream * 0.85f)
                    nb = mix(nb, (style.creamTint and 0xFF) * k * 1.12f, wCream * 0.85f)
                }
                if (wSock > 0f) {
                    val t = (v / 0.42f).coerceIn(0f, 1f)
                    nr = mix(nr, grad(style.sockDark, style.sockLight, t, 16), wSock)
                    ng = mix(ng, grad(style.sockDark, style.sockLight, t, 8), wSock)
                    nb = mix(nb, grad(style.sockDark, style.sockLight, t, 0), wSock)
                }
            }
            px[i] = (a shl 24) or (cl(nr) shl 16) or (cl(ng) shl 8) or cl(nb)
        }
    }

    private fun grad(d: Int, l: Int, t: Float, sh: Int) = ((d shr sh) and 0xFF) * (1f - t) + ((l shr sh) and 0xFF) * t
    private fun mix(a: Float, b: Float, w: Float) = a + (b - a) * w
    private fun cl(v: Float) = v.toInt().coerceIn(0, 255)
    private fun ramp(x: Float, a: Float, b: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f)
    /** 1 внутри диапазона оттенков [lo, hi], плавный спад шириной [soft]. */
    private fun band(h: Float, lo: Float, hi: Float, soft: Float) = min(ramp(h, lo - soft, lo), 1f - ramp(h, hi, hi + soft))

    private fun toHsv(r: Int, g: Int, b: Int, out: FloatArray) {
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val d = (mx - mn).toFloat()
        out[2] = mx / 255f
        out[1] = if (mx == 0) 0f else d / mx
        out[0] = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f).let { if (it < 0) it + 6f else it }
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
    }
}
