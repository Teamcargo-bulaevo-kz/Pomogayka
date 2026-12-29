package com.teamcargo.pomogayka.rig

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Телосложение зверька: длины костей не меняются никогда — двигаются только суставы.
 * Передняя нога: плечо → локоть (гнётся назад) → запястье → лапа. Задняя: таз → колено (вперёд) → скакательный сустав (назад) → лапа.
 */
internal class Build(
    val head: Float,                                        // размер головы относительно нарисованной
    val chestR: Float, val waistR: Float, val hipR: Float,  // грудная клетка, талия, таз
    val withers: Float, val rump: Float, val half: Float,   // высота плеч и таза, половина длины корпуса
    val arm: Float, val fore: Float, val wrist: Float,
    val thigh: Float, val shank: Float, val hock: Float,
    val limb: Float, val paw: Float,                        // толщина ног и размер лапы
    val track: Float,                                       // как широко ставит лапы на ходу: лиса — в одну линию
    val spine: Float,                                       // гибкость спины на бегу
    val blade: Float,                                       // как заметно ходят лопатки
    val nod: Float                                          // кивает ли головой в такт шагу
) {
    val barrel = chestR * 0.26f                             // насколько корпус шире, чем кажется сбоку
    companion object {
        private val FOX = Build(0.77f, 28f, 22f, 25f, 82f, 84f, 40f, 36f, 42f, 13f, 35f, 38f, 28f, 0.86f, 10.5f, 5f, 0.75f, 0.35f, 0.5f)
        private val CAT = Build(0.75f, 26f, 25f, 28f, 71f, 77f, 43f, 32f, 38f, 11f, 34f, 36f, 26f, 0.92f, 10.5f, 6f, 1.25f, 1f, 0.15f)
        private val DOG = Build(0.80f, 33f, 26f, 28f, 80f, 79f, 37f, 36f, 40f, 14f, 34f, 36f, 26f, 1.12f, 13.5f, 12f, 0.6f, 0.2f, 1f)
        fun of(pet: String) = when (pet) { "cat" -> CAT; "dog" -> DOG; else -> FOX }
        private val kids = HashMap<String, Build>()
        /** Малыш ([grow] < 1): ножки короче, голова и лапы относительно тела крупнее. */
        fun of(pet: String, grow: Float): Build { if (grow > 0.995f) return of(pet); val g = (grow.coerceIn(0f, 1f) * 40).toInt()
            return kids.getOrPut("$pet$g") { val b = of(pet); val u = 1f - g / 40f; val leg = 1f - 0.24f * u
                Build(b.head * (1f + 0.26f * u), b.chestR * (1f - 0.04f * u), b.waistR * (1f + 0.04f * u), b.hipR, b.withers - (b.arm + b.fore + b.wrist) * (1f - leg) * 0.92f, b.rump - (b.thigh + b.shank + b.hock) * (1f - leg) * 0.78f, b.half * (1f - 0.12f * u),
                    b.arm * leg, b.fore * leg, b.wrist * leg, b.thigh * leg, b.shank * leg, b.hock * leg, b.limb * (1f + 0.10f * u), b.paw * (1f + 0.10f * u), b.track, b.spine, b.blade * (1f - u), b.nod) } }
    }
}

/**
 * Походка. Шаг — четыре отдельных касания (задняя, за ней передняя с той же стороны), рысь — диагональные пары, галоп — задние,
 * полёт, передние. Смена походки плавная: лапы понемногу сдвигаются по такту. Опорная лапа стоит на земле и не скользит.
 * Кошка до последнего идёт шагом и сразу срывается в скачки, лиса почти всегда семенит рысью, собака переходит по очереди.
 */
internal class Gait {
    private var phase = 0f
    // сдвиг по такту: передняя +, передняя −, задняя +, задняя −
    private val off = floatArrayOf(-0.25f, 0.25f, 0f, 0.5f)
    private var duty = 0.64f; private var stride = 0f; private var high = 10f
    /** Насколько это галоп и насколько рысь, 0..1. */
    var gallop = 0f; private set
    var trot = 0f; private set
    /** Фаза такта: 0 — касается задняя лапа. */
    val beat get() = phase

    // что сейчас с лапой после вызова [foot]
    var fx = 0f; private set          // вперёд-назад от точки под суставом
    var fy = 0f; private set          // высота над землёй
    var fold = 0f; private set        // лапа в воздухе: запястье и пятка согнуты
    var push = 0f; private set        // конец опоры: отталкивается, пятка поднялась
    var load = 0f; private set        // середина опоры: на ноге вес, лопатка поднимается

    fun update(dt: Float, v: Float, pet: String) {
        val toTrot = when (pet) { "fox" -> 120f; "cat" -> 285f; else -> 215f }; val toGallop = when (pet) { "cat" -> 320f; else -> 370f }
        val kind = if (v > toGallop) 2 else if (v > toTrot) 1 else 0
        val k = min(1f, dt * 6f)
        gallop += ((if (kind == 2) 1f else 0f) - gallop) * k; trot += ((if (kind == 1) 1f else 0f) - trot) * k
        val pair = if (pet == "cat") 0.05f else 0.12f
        for (i in 0..3) {
            val want = when (kind) {
                0 -> floatArrayOf(-0.25f, 0.25f, 0f, 0.5f)[i]
                1 -> floatArrayOf(0.5f, 0f, 0f, 0.5f)[i]
                else -> floatArrayOf(-0.46f, -0.46f - pair, 0f, -pair)[i]
            }
            val d = ((want - off[i]) % 1f + 1.5f) % 1f - 0.5f
            off[i] = (off[i] + d.coerceIn(-1.6f * dt, 1.6f * dt) + 1f) % 1f
        }
        duty += (when (kind) { 0 -> 0.64f; 1 -> 0.5f; else -> 0.36f } - duty) * k
        val freq = when (kind) { 0 -> 0.75f + v / 290f; 1 -> 1.2f + v / 330f; else -> 1.55f + v / 560f } * (if (v < 1f) 0f else 1f)
        phase = (phase + dt * freq) % 1f
        // пока лапа на земле, тело проезжает ровно её шаг
        stride += (min(if (freq > 0f) v * duty / freq else 0f, 104f) - stride) * min(1f, dt * 10f)
        high += (when (kind) { 0 -> 9f; 1 -> if (pet == "dog") 17f else 13f; else -> 22f } - high) * k
    }

    fun foot(leg: Int, w: Float) {
        val p = (phase + off[leg] + 1f) % 1f
        if (p < duty) {
            val u = p / duty; fx = stride * (0.5f - u) * w; fy = 0f; fold = 0f
            push = ((u - 0.6f) / 0.4f).coerceIn(0f, 1f) * w; load = sin(PI.toFloat() * u) * w
        } else {
            val u = (p - duty) / (1f - duty); val e = u * u * (3f - 2f * u)
            fx = stride * (e - 0.5f) * w; fy = high * sin(PI.toFloat() * u.pow(0.8f)) * w
            fold = sin(PI.toFloat() * u.pow(0.75f)) * w; push = (1f - u * 4f).coerceAtLeast(0f) * w; load = 0f
        }
    }
    /** Волна в такте: +1 в фазе [at]. */
    fun wave(at: Float, times: Int = 1) = kotlin.math.cos(2f * PI.toFloat() * times * (phase - at))
}
