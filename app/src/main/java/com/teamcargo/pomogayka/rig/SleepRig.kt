package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Спящий лисёнок: один слой (поза «свернулся клубком»), оживлённый сеткой.
 * Глубокое медленное дыхание (спина поднимается, бок расширяется), во сне дёргаются уши,
 * иногда вздрагивают лапки — будто что-то снится.
 */
class SleepRig {
    private val layer = RigData.LAYERS.indexOfFirst { it.name == "sleep" }
    private val def = RigData.LAYERS[layer]
    private val verts = FloatArray((def.meshW + 1) * (def.meshH + 1) * 2)
    private val earUp = Spring(0f, 150f, 0.28f)
    private val earFlat = Spring(0f, 150f, 0.3f)
    private val paws = Spring(0f, 300f, 0.35f)
    private var time = 0f
    private var phase = 0f
    private var breath = 0f
    private var nextEar = 4f
    private var nextDream = 15f
    /** Глубина сна 0..1: чем глубже, тем медленнее и ровнее дыхание. */
    var depth = 1f

    fun update(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.1f)
        time += dt
        val rate = 0.30f - 0.09f * depth + 0.02f * sin(time * 0.13f)   // дыхание чуть неровное
        phase = (phase + dt * rate * 2f * PI.toFloat()) % (2f * PI.toFloat())
        breath = sin(phase + 0.4f * sin(phase))
        nextEar -= dt
        if (nextEar <= 0f) {
            if (Random.nextFloat() < 0.7f) earUp.velocity += (if (Random.nextBoolean()) 1f else -1f) * (120f + Random.nextFloat() * 120f)
            else earFlat.velocity += 160f + Random.nextFloat() * 80f
            nextEar = 3f + Random.nextFloat() * 9f
        }
        nextDream -= dt
        if (nextDream <= 0f) { paws.velocity += 90f; nextDream = 12f + Random.nextFloat() * 25f }
        earUp.update(dt); earFlat.update(dt); paws.update(dt)
    }

    private fun rot(x: Float, y: Float, px: Float, py: Float, deg: Float, out: FloatArray) {
        val a = deg * PI.toFloat() / 180f
        val c = cos(a); val s = sin(a)
        out[0] = px + (x - px) * c - (y - py) * s
        out[1] = py + (x - px) * s + (y - py) * c
    }

    private val tmp = FloatArray(2)

    private fun warp(x: Float, y: Float, out: FloatArray) {
        var nx = x; var ny = y
        // дыхание: спина и бок поднимаются, низ лежит на земле
        val h = ((385f - y) / 230f).coerceIn(0f, 1f)
        val back = exp(-((x - 300f) * (x - 300f)) / (2f * 90f * 90f) - ((y - 280f) * (y - 280f)) / (2f * 80f * 80f))
        ny -= breath * (2.2f * h + 2.6f * back)
        nx += (x - 300f) * 0.025f * breath * back
        // стоячее ухо
        val eu = earUp.value
        if (y < 245f && x > 215f && x < 296f) {
            val w = ((240f - y) / 14f).coerceIn(0f, 1f)
            rot(nx, ny, 262f, 230f, eu * w, tmp); nx = tmp[0]; ny = tmp[1]
        }
        // прижатое ухо
        val ef = earFlat.value
        if (x < 100f && y > 220f && y < 320f) {
            val w = ((100f - x) / 16f).coerceIn(0f, 1f)
            rot(nx, ny, 96f, 268f, -ef * 0.6f * w, tmp); nx = tmp[0]; ny = tmp[1]
        }
        // лапки вздрагивают
        val pw = paws.value
        if (pw != 0f) {
            val g = exp(-(hypot(x - 165f, y - 365f) / 30f).let { it * it })
            nx += pw * 0.04f * g; ny -= pw * 0.03f * g
        }
        out[0] = nx; out[1] = ny
    }

    fun draw(c: RigCanvas, alpha: Float = 1f) {
        var k = 0
        for (r in 0..def.meshH) for (col in 0..def.meshW) {
            warp(def.x + def.w * col / def.meshW, def.y + def.h * r / def.meshH, tmp)
            verts[k++] = tmp[0]; verts[k++] = tmp[1]
        }
        c.drawMesh(layer, verts, min(1f, alpha))
    }
}
