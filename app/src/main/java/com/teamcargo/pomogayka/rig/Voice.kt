package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Голоса и шорохи питомца. Звуки не записаны, а считаются формулами — поэтому нет ни файлов, ни чужих записей.
 * [play] получает, как посчитать звук (моно, [RATE] отсчётов в секунду), и громкость 0..1; считать лучше в стороннем потоке.
 */
class Voice(private val play: (() -> ShortArray, Float) -> Unit) {
    private inline fun out(volume: Float, crossinline sound: () -> ShortArray) = play({ sound() }, volume)
    /** Идёт видео, музыка или звонок — молчит. */
    var hush = false
    private var purrIn = 0f; private var snoreIn = 0f; private var stepIn = 0f; private var talkIn = 0f

    /** Раз в кадр: слушает, что делает питомец. */
    fun update(dt: Float, f: DrawnFox) {
        purrIn -= dt; snoreIn -= dt; stepIn -= dt; talkIn -= dt
        while (true) {
            val n = f.noises.removeFirstOrNull() ?: break
            if (hush) continue
            val young = 1.35f - 0.35f * f.grow          // малыш пищит тоньше
            when (n) {
                "step" -> if (stepIn <= 0f) { stepIn = 0.09f; out(0.10f) { cached("step${Random.nextInt(3)}") { step() } } }
                "voice" -> if (talkIn <= 0f) { talkIn = 1.2f; val who = f.pet; out(0.34f) { vary(cached(who) { call(who) }, young * (0.94f + Random.nextFloat() * 0.12f)) } }
                "eep" -> if (talkIn <= 0f) { talkIn = 0.8f; out(0.22f) { vary(cached("eep") { eep() }, young) } }
                "yawn" -> out(0.2f) { vary(cached("yawn") { yawn() }, young) }
                "munch" -> out(0.22f) { cached("munch") { munch() } }
                "flap" -> out(0.2f) { cached("flap") { flap() } }
                "splash" -> out(0.2f) { vary(cached("splash") { splash() }, 0.85f + Random.nextFloat() * 0.4f) }
                "bell" -> out(0.4f) { cached("bell") { bell() } }
                "pop" -> out(0.25f) { cached("pop") { pop() } }
            }
        }
        if (hush) return
        if (f.purr > 0.4f || f.purrs) { if (purrIn <= 0f) { purrIn = 1.15f; out(0.3f) { cached("purr") { purr() } } } } else purrIn = 0f
        if (f.snoring) { if (snoreIn <= 0f) { snoreIn = 4.4f; out(0.13f) { vary(cached("snore") { snore() }, 0.9f + Random.nextFloat() * 0.2f) } } } else snoreIn = 1.5f
    }

    companion object {
        const val RATE = 22050
        private val cache = HashMap<String, ShortArray>()
        private fun cached(n: String, make: () -> FloatArray): ShortArray = synchronized(cache) { cache.getOrPut(n) { pack(make()) } }
        /** Все звуки по именам — для проверки. */
        fun all(): Map<String, FloatArray> = mapOf("fox" to call("fox"), "cat" to call("cat"), "dog" to call("dog"), "eep" to eep(), "yawn" to yawn(), "munch" to munch(), "flap" to flap(), "splash" to splash(), "bell" to bell(), "pop" to pop(), "purr" to purr(), "snore" to snore(), "step" to step())

        fun pack(a: FloatArray): ShortArray {
            val top = max(0.001f, a.maxOf { abs(it) }); val n = a.size; val edge = min(110, n / 4)
            return ShortArray(n) { val e = min(1f, min(it, n - 1 - it) / edge.toFloat()); (a[it] / top * 0.92f * e * 32767f).toInt().toShort() }      // без щелчков на краях
        }
        /** Тот же звук чуть выше ([k] > 1) или ниже. */
        private fun vary(a: ShortArray, k: Float): ShortArray { val n = (a.size / k).toInt(); return ShortArray(n) { val p = it * k; val i = p.toInt().coerceAtMost(a.size - 2); (a[i] + (a[i + 1] - a[i]) * (p - i)).toInt().toShort() } }

        private fun len(sec: Float) = (sec * RATE).toInt()
        private fun bump(u: Float, a: Float, b: Float): Float { if (u <= 0f || u >= 1f) return 0f; val r = min(1f, u / a); val f = min(1f, (1f - u) / b); return r * r * (3 - 2 * r) * f * f * (3 - 2 * f) }
        private fun at(u: Float, vararg p: Float): Float { val n = p.size - 1; val q = u.coerceIn(0f, 0.9999f) * n; val i = q.toInt(); val k = q - i; val s = k * k * (3 - 2 * k); return p[i] + (p[i + 1] - p[i]) * s }
        /** Простой фильтр: пропускает полосу вокруг частоты. */
        private class Band(private val res: Float) { private var lo = 0f; private var bd = 0f
            fun go(x: Float, f: Float): Float { val k = 2f * sin(PI.toFloat() * min(f, RATE / 7f) / RATE); lo += k * bd; val hi = x - lo - res * bd; bd += k * hi; return bd } }
        /** Голос: связки (гармоники) сквозь рот (две полосы, которые открываются и закрываются). */
        private fun sing(sec: Float, pitch: (Float) -> Float, f1: (Float) -> Float, f2: (Float) -> Float, breath: Float, env: (Float) -> Float): FloatArray {
            val n = len(sec); var ph = 0f; val a = Band(0.16f); val b = Band(0.2f); val r = Random(7)
            return FloatArray(n) { val u = it / n.toFloat(); ph += pitch(u) / RATE; ph -= ph.toInt()
                val src = (1f - 2f * ph) + sin(2f * PI.toFloat() * ph) * 0.6f + (r.nextFloat() * 2f - 1f) * breath
                (a.go(src, f1(u)) + 0.55f * b.go(src, f2(u)) + 0.12f * src) * env(u) }
        }
        private fun join(vararg p: FloatArray) = FloatArray(p.sumOf { it.size }).also { o -> var i = 0; for (q in p) { q.copyInto(o, i); i += q.size } }

        private fun call(pet: String) = when (pet) {
            // «мяу»: м — закрытый рот, я — открылся, у — закрывается; тон поднимается и опадает
            "cat" -> sing(0.62f, { u -> at(u, 480f, 690f, 720f, 610f, 450f) * (1f + 0.012f * sin(u * 34f)) }, { u -> at(u, 420f, 1150f, 1250f, 850f, 520f) }, { u -> at(u, 1300f, 2300f, 2100f, 1500f, 1000f) }, 0.05f) { bump(it, 0.16f, 0.45f) }
            // «гав»: короткий резкий выдох
            "dog" -> join(sing(0.17f, { u -> at(u, 330f, 430f, 300f, 200f) }, { u -> at(u, 500f, 1000f, 800f, 450f) }, { u -> at(u, 1200f, 1700f, 1300f, 900f) }, 0.45f) { u -> min(1f, u / 0.06f) * exp(-3.2f * u) }, FloatArray(len(0.09f)),
                sing(0.15f, { u -> at(u, 350f, 460f, 320f, 220f) }, { u -> at(u, 520f, 1050f, 800f, 450f) }, { u -> at(u, 1200f, 1750f, 1300f, 900f) }, 0.45f) { u -> min(1f, u / 0.06f) * exp(-3.4f * u) })
            // «тяф»: выше и отрывистее, с хрипотцой
            else -> join(sing(0.12f, { u -> at(u, 760f, 1120f, 820f, 560f) }, { u -> at(u, 900f, 1500f, 1200f, 800f) }, { u -> at(u, 2100f, 2900f, 2300f, 1700f) }, 0.22f) { u -> min(1f, u / 0.08f) * exp(-3f * u) }, FloatArray(len(0.07f)),
                sing(0.13f, { u -> at(u, 800f, 1240f, 860f, 540f) }, { u -> at(u, 900f, 1600f, 1200f, 800f) }, { u -> at(u, 2100f, 3000f, 2300f, 1700f) }, 0.22f) { u -> min(1f, u / 0.08f) * exp(-3f * u) })
        }
        private fun eep() = sing(0.16f, { u -> at(u, 900f, 1350f, 1250f) }, { 1400f }, { 2600f }, 0.05f) { bump(it, 0.15f, 0.5f) }
        private fun yawn() = sing(1.25f, { u -> at(u, 330f, 470f, 420f, 300f, 230f) }, { u -> at(u, 450f, 900f, 950f, 700f, 420f) }, { u -> at(u, 1300f, 1900f, 1700f, 1200f, 900f) }, 0.5f) { bump(it, 0.35f, 0.5f) * 0.9f }
        /** 25 толчков в секунду, вдох и выдох чуть разные. */
        private fun purr(): FloatArray { val n = len(1.2f); val b = Band(0.5f); val r = Random(3); var lp = 0f
            return FloatArray(n) { val t = it / RATE.toFloat(); val inn = t < 0.58f; val hz = if (inn) 26f else 23f; val p = (t * hz) % 1f
                val puls = exp(-p * 7f); val x = (r.nextFloat() * 2f - 1f) * puls + 0.9f * puls * sin(2f * PI.toFloat() * p * 3.2f); lp += (b.go(x, if (inn) 420f else 300f) - lp) * 0.35f
                lp * (if (inn) bump(t / 0.58f, 0.2f, 0.2f) else 0.8f * bump((t - 0.58f) / 0.62f, 0.2f, 0.25f)) } }
        private fun snore(): FloatArray { val n = len(1.9f); val b = Band(0.7f); val r = Random(5)
            return FloatArray(n) { val u = it / n.toFloat(); val inn = u < 0.46f; val e = if (inn) bump(u / 0.46f, 0.5f, 0.3f) else 0.7f * bump((u - 0.5f) / 0.5f, 0.3f, 0.6f)
                b.go(r.nextFloat() * 2f - 1f, if (inn) 520f + 500f * u else 760f - 300f * u) * e * (if (inn) 0.75f + 0.25f * sin(2f * PI.toFloat() * 31f * it / RATE) else 1f) } }
        private fun step(): FloatArray { val n = len(0.045f); val b = Band(0.8f); val f = 330f + Random.nextFloat() * 160f; return FloatArray(n) { b.go(Random.nextFloat() * 2f - 1f, f) * exp(-it / (0.009f * RATE)) } }
        private fun munch(): FloatArray { val n = len(0.62f); val b = Band(0.5f); val r = Random(9); return FloatArray(n) { val t = it / RATE.toFloat(); var e = 0f; for (q in floatArrayOf(0.02f, 0.21f, 0.4f)) if (t > q) e += exp(-(t - q) * 34f); tanh(b.go(r.nextFloat() * 2f - 1f, 1500f) * 2f) * e * (0.5f + 0.5f * r.nextFloat()) } }
        private fun flap(): FloatArray { val n = len(0.6f); val b = Band(0.7f); val r = Random(11); return FloatArray(n) { val t = it / RATE.toFloat(); val p = (t * 11f) % 1f; b.go(r.nextFloat() * 2f - 1f, 700f + 500f * p) * exp(-p * 6f) * (1f - t / 0.6f) } }
        private fun splash(): FloatArray { val n = len(0.5f); val b = Band(0.3f); val r = Random(13); return FloatArray(n) { val t = it / RATE.toFloat(); val e = exp(-t * 8f) * min(1f, t * 60f); b.go(r.nextFloat() * 2f - 1f, 900f + 1300f * exp(-t * 5f)) * e + 0.25f * sin(2f * PI.toFloat() * (500f + 700f * t) * t) * exp(-abs(t - 0.2f) * 26f) } }
        private fun bell(): FloatArray { val n = len(1.5f); return FloatArray(n) { val t = it / RATE.toFloat(); var v = 0f; for ((k, d) in listOf(0f to 0f, 1f to 0.22f, 2f to 0.44f)) { val q = t - d; if (q > 0f) { val f = floatArrayOf(784f, 988f, 1175f)[k.toInt()]; v += (sin(2f * PI.toFloat() * f * q) + 0.3f * sin(2f * PI.toFloat() * f * 2.76f * q) * exp(-q * 6f)) * exp(-q * 4f) } }; v } }
        private fun pop(): FloatArray { val n = len(0.08f); return FloatArray(n) { val t = it / RATE.toFloat(); sin(2f * PI.toFloat() * (420f + 5200f * t) * t) * exp(-t * 45f) } }
    }
}
