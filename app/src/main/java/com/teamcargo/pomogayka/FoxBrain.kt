package com.teamcargo.pomogayka

import android.content.Context
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Характер лисёнка: все значения 0..1. */
data class Personality(
    val id: String,
    val title: String,
    val activity: Float,     // насколько часто что-то затевает
    val curiosity: Float,    // тяга изучать экран
    val playfulness: Float,  // игривость
    val cuddliness: Float,   // ласковость, тяга к тебе
    val shyness: Float       // стеснительность
) {
    companion object {
        val PRESETS = listOf(
            Personality("gentle", "Ласковый", 0.45f, 0.5f, 0.5f, 0.9f, 0.15f),
            Personality("curious", "Любопытный", 0.6f, 0.95f, 0.55f, 0.5f, 0.3f),
            Personality("playful", "Игривый", 0.85f, 0.6f, 0.95f, 0.6f, 0.1f),
            Personality("sleepy", "Соня", 0.25f, 0.4f, 0.35f, 0.75f, 0.3f),
            Personality("shy", "Стеснительный", 0.4f, 0.7f, 0.5f, 0.5f, 0.85f)
        )
        fun byId(id: String?) = PRESETS.firstOrNull { it.id == id } ?: PRESETS[0]
    }
}

/**
 * «Мозг» лисёнка: потребности, характер, распорядок и реакции на касания.
 *
 * Поведение — очередь коротких шагов ([Step]): «посидеть», «посмотреть в сторону», «прыжок»,
 * «понюхать»… Когда очередь пуста, мозг выбирает следующее занятие по состоянию:
 * энергия (устаёт днём, ночью — сильнее; восстанавливается во сне), скука (растёт без внимания),
 * любопытство (растёт само), привязанность (растёт от ласки и игр, сохраняется между запусками).
 * Большую часть времени он спокойно сидит и делает мелочи — как живой зверёк.
 *
 * Передвигается только прыжками: окно сдвигается лишь пока он в воздухе, на земле стоит на месте.
 */
class FoxBrain(
    private val ctx: Context,
    private val view: PetAvatarView,
    private val petW: Int,
    private val petH: Int,
    startX: Int,
    startY: Int,
    private val moveWindow: (Int, Int) -> Unit,
    private val say: (String) -> Unit,
    private val awareness: ScreenAwareness = HeuristicScreenAwareness(),
    /** Создать клубок с центром в точке экрана (окно клубка делает сервис). */
    private val makeBall: ((Float, Float) -> YarnBall)? = null
) : Choreographer.FrameCallback {

    // ---- клубок ----
    var ball: YarnBall? = null
    private var ballPlays = 0
    private var ballBoredUntil = 0L
    private var ballPlanAt = 0L
    private var ballTouchSeen = 0L
    // ---- тряска на руках ----
    private var carryVY = 0f
    private var shakeE = 0f
    private var shakeHard = 0f
    private var gentle = 0f

    private class Step(
        var ms: Long,
        val onStart: (Step) -> Unit = {},
        val onUpdate: (Float) -> Unit = {}
    )

    private enum class Mode { AUTO, CHASE, PET, CARRY }
    private enum class ChaseStyle { PLAY, LAZY, SHY, CAUTIOUS }

    private val prefs = ctx.getSharedPreferences("pet_prefs", Context.MODE_PRIVATE)
    private val character = Personality.byId(prefs.getString("fox_char", null))

    // ---- потребности ----
    private var energy = prefs.getFloat("fox_energy", 0.8f)
    private var affection = prefs.getFloat("fox_affection", 0.4f)
    private var boredom = 0.3f
    private var curiosity = 0.5f

    // ---- положение окна (левый верхний угол) ----
    private var x = startX.toFloat()
    private var y = startY.toFloat()
    private var shownX = Int.MIN_VALUE
    private var shownY = Int.MIN_VALUE

    private val queue = ArrayDeque<Step>()
    private var cur: Step? = null
    private var curStart = 0L
    private var mode = Mode.AUTO
    private var sleeping = false
    private var tired = false          // после напоминания о перерыве
    private var screenAwake = true
    private var running = false
    private var lastFrameNs = 0L
    private var lastSave = 0L
    private var lastAttention = SystemClock.uptimeMillis()
    private var lastSpoke = 0L

    // ---- касания ----
    private val density = ctx.resources.displayMetrics.density
    private val slop = 10 * density
    private var downT = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastFX = 0f
    private var lastFY = 0f
    private var touching = false
    private var decided = false
    private var strokePath = 0f
    private val trail = ArrayDeque<FloatArray>()     // (время, x, y) пальца
    private var chaseStyle = ChaseStyle.PLAY
    private var chaseStart = 0L
    private var carryStart = 0L
    private var carryVX = 0f
    private var swing = 0f
    private var swingV = 0f
    private var petStart = 0L
    private var pendingTapAt = -1L
    private val tapTimes = ArrayDeque<Long>()

    private val dm get() = ctx.resources.displayMetrics
    private val maxX get() = (dm.widthPixels - petW).toFloat().coerceAtLeast(0f)
    private val minY get() = 24 * density
    private val maxY get() = (dm.heightPixels - petH).toFloat().coerceAtLeast(minY)
    private val centerOffY get() = petH - 0.45f * petW
    private val foxCX get() = x + petW / 2f
    private val foxCY get() = y + centerOffY

    // =====================================================================
    // Жизненный цикл
    // =====================================================================

    private var greeted = false
    private var stepLeft = false
    private var lastKnead = 0L

    fun start() {
        if (running) return
        running = true
        if (!greeted) { greeted = true; queue += pause(600); queue += hello(); queue += settle() }
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    /**
     * Разовые действия по запросу (совместимо с API спрайтового FoxAvatarView v2):
     * "jump" — подскок от радости, "hello" — помахать, "turn" — псевдо-3D разворот.
     */
    fun playOnce(name: String) {
        if (sleeping || mode != Mode.AUTO) return
        interrupt()
        when (name) {
            "jump" -> { queue += bounce(); queue += wagBurst(900) }
            "hello" -> queue += hello()
            "turn" -> queue += flipTurn()
            else -> return
        }
        queue += settle()
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        save()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNs == 0L) 0.016f else ((frameTimeNanos - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNs = frameTimeNanos
        update(dt)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun save() {
        prefs.edit().putFloat("fox_energy", energy).putFloat("fox_affection", affection).apply()
    }

    // =====================================================================
    // Главный цикл
    // =====================================================================

    private fun update(dt: Float) {
        val now = SystemClock.uptimeMillis()
        updateNeeds(dt, now)

        if (pendingTapAt >= 0 && now - pendingTapAt > 260) { pendingTapAt = -1; onSingleTap() }
        checkLongPress()

        if (touching && mode != Mode.AUTO) lookScreen(lastFX, lastFY)
        watchBall(now)
        when (mode) {
            Mode.CARRY -> updateCarry(dt)
            Mode.PET -> updatePet(dt, now)
            else -> runQueue(now)
        }

        x = x.coerceIn(0f, maxX); y = y.coerceIn(minY, maxY)
        val ix = x.toInt(); val iy = y.toInt()
        if (ix != shownX || iy != shownY) { shownX = ix; shownY = iy; moveWindow(ix, iy) }
        view.setWorld(x, y)
        if (now - lastSave > 30_000) { lastSave = now; save() }
    }

    private fun runQueue(now: Long) {
        var c = cur
        if (c == null) {
            if (queue.isEmpty()) planNext()
            c = queue.removeFirstOrNull() ?: return
            cur = c; curStart = now
            c.onStart(c)
        }
        val u = if (c.ms <= 0) 1f else ((now - curStart).toFloat() / c.ms).coerceIn(0f, 1f)
        c.onUpdate(u)
        if (u >= 1f && cur === c) cur = null
    }

    private fun interrupt() {
        queue.clear(); cur = null
        view.lift = 0f
        relax()
    }

    private fun isNight(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 7
    }

    private fun updateNeeds(dt: Float, now: Long) {
        if (sleeping) {
            energy += dt * 0.0012f
        } else {
            val busy = if (mode == Mode.CHASE) 0.002f else 0f
            energy -= dt * (0.00022f * (0.6f + character.activity) * (if (isNight()) 2.2f else 1f) + busy)
            val alone = (now - lastAttention) / 1000f
            boredom += dt * (if (alone > 20) 0.0025f else 0f)
            curiosity += dt * 0.004f * (0.3f + character.curiosity)
        }
        energy = energy.coerceIn(0f, 1f); boredom = boredom.coerceIn(0f, 1f)
        curiosity = curiosity.coerceIn(0f, 1f); affection = affection.coerceIn(0f, 1f)
    }

    /** Настроение 0..1 — от него зависит хвост и выражение. */
    private val happiness get() = (0.45f * affection + 0.35f * (1f - boredom) + 0.2f * energy).coerceIn(0f, 1f)

    private fun relax() {
        view.purr = 0f
        view.smoothing = 10f
        view.targetSx = 1f; view.targetSy = 1f; view.targetTilt = 0f
        view.eyes = 0; view.breath = 1f
        view.wagAmp = 3f + 6f * happiness
        view.wagMs = (2000 - 900 * happiness).toLong()
        view.showZ = false
        view.expression = null
        view.lookAway()
        view.crouch = 0f; view.stretch = 0f
    }

    /** Смотреть на точку экрана. */
    private fun lookScreen(sx: Float, sy: Float) = view.lookAt(sx - x, sy - y)

    private fun attention() {
        lastAttention = SystemClock.uptimeMillis()
        boredom = (boredom - 0.15f).coerceAtLeast(0f)
    }

    private fun speak(text: String, chance: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSpoke < 90_000 || Random.nextFloat() > chance) return
        lastSpoke = now
        say(text)
    }

    // =====================================================================
    // Кирпичики поведения
    // =====================================================================

    private fun hold(ms: Long, setup: () -> Unit = {}) = Step(ms, onStart = { setup() })

    private fun pose(frame: String, ms: Long, fade: Long = 260L, setup: () -> Unit = {}) =
        Step(ms, onStart = { view.setFrame(frame, fade); setup() })

    private fun turn(dir: Float) = Step(0, onStart = { st ->
        val target = if (dir >= 0) 1f else -1f
        if (target != view.facing) { view.face(dir); st.ms = 420 }
    })

    /** Развернуться в обратную сторону (направление берётся в момент шага). */
    private fun flipTurn() = Step(420, onStart = { view.face(-view.facing) })

    /** Один прыжок к точке (координаты окна). Окно двигается только в воздухе. */
    private fun hop(tx: Float, ty: Float, run: Boolean, big: Boolean = false, dust: Boolean = run): Step {
        var fx = 0f; var fy = 0f; var ex = 0f; var ey = 0f; var landed = false
        val height = if (big) 0.24f else if (run) 0.13f else 0.07f
        val dur = if (big) 640L else if (run) 380L else 470L
        val c = 0.22f
        // сила приседа/вытягивания: маленький шажок — чуть-чуть, большой прыжок — всем телом
        val power = if (big) 1f else if (run) 0.8f else 0.5f
        if (view.cartoon && !big) {
            // мультяшный лисёнок не прыгает, а идёт или бежит на четырёх лапах
            return Step(1, onStart = { st ->
                fx = x; fy = y; ex = tx.coerceIn(0f, maxX); ey = ty.coerceIn(minY, maxY)
                if (abs(ex - fx) > 6) view.face(ex - fx)
                if (frameNeedsReset()) view.setFrame("idle", 120)
                view.crouch = 0f; view.stretch = 0f; view.lift = 0f; view.targetTilt = 0f; view.targetSx = 1f; view.targetSy = 1f
                view.lookAt(petW / 2f + (ex - fx) * 1.5f, petH * 0.7f + (ey - fy))
                st.ms = (hypot(ex - fx, ey - fy) / (petW * if (run) 2.1f else 0.95f) * 1000f).toLong().coerceAtLeast(16L)
            }, onUpdate = { u -> x = fx + (ex - fx) * u; y = fy + (ey - fy) * u })
        }
        return Step(dur, onStart = {
            fx = x; fy = y; ex = tx.coerceIn(0f, maxX); ey = ty.coerceIn(minY, maxY); landed = false
            if (abs(ex - fx) > 6) view.face(ex - fx)
            view.smoothing = 22f
            if (view.rigged) {
                if (!run && !big) { stepLeft = !stepLeft; view.rigImpulse(if (stepLeft) "stepL" else "stepR") }
                // прыгает живым телом (риг), а не сменой картинок; смотрит, куда прыгает
                if (!view.isRigFrame) view.setFrame("idle", 120)
                if (abs(ex - fx) > 6 || abs(ey - fy) > 6) view.lookAt(petW / 2f + (ex - fx) * 1.5f, petH * 0.75f + (ey - fy))
            }
        }, onUpdate = { u ->
            val rigged = view.rigged
            when {
                u < c -> { // подготовка: присел, собрался
                    val k = u / c
                    view.lift = 0f
                    if (rigged) {
                        view.crouch = power * k * k * (3 - 2 * k); view.stretch = 0f
                        view.targetSx = 1f; view.targetSy = 1f
                    } else {
                        view.setFrame("stretch", 90)
                        view.targetSx = 1f + 0.07f * k; view.targetSy = 1f - 0.10f * k
                    }
                    view.targetTilt = 0f
                }
                u < 1f - c -> { // полёт: вытянулся, уши и хвост тянутся следом
                    val k = (u - c) / (1f - 2 * c)
                    val e = k * k * (3 - 2 * k)
                    x = fx + (ex - fx) * e; y = fy + (ey - fy) * e
                    view.lift = height * sin(PI.toFloat() * k)
                    if (rigged) {
                        view.crouch = 0f
                        view.stretch = power * sin(PI.toFloat() * min(1f, k * 1.25f))
                        view.targetSx = 0.99f; view.targetSy = 1.02f
                    } else {
                        view.setFrame("jump", 80)
                        view.targetSx = 0.96f; view.targetSy = 1.05f
                    }
                    view.targetTilt = -9f + 18f * k
                }
                else -> { // приземление: амортизирует, тело пружинит
                    val k = (u - (1f - c)) / c
                    x = ex; y = ey; view.lift = 0f
                    if (!landed) { landed = true; if (dust || big) view.puff() }
                    val s = sin(PI.toFloat() * k)
                    if (rigged) {
                        view.stretch = 0f; view.crouch = power * 1.1f * s
                        view.targetSx = 1f; view.targetSy = 1f
                    } else {
                        view.setFrame("stretch", 90)
                        view.targetSx = 1f + 0.08f * s; view.targetSy = 1f - 0.12f * s
                    }
                    view.targetTilt = 0f
                }
            }
            if (u >= 1f) { view.crouch = 0f; view.stretch = 0f }
        })
    }

    private fun frameNeedsReset() = !view.isRigFrame

    /** Прыжок на месте (подскок от радости). */
    private fun bounce(height: Float = 0.16f, ms: Long = 560L) = Step(ms, onStart = {
        view.smoothing = 22f
        if (view.rigged && !view.isRigFrame) view.setFrame("happy", 120)
    }, onUpdate = { u ->
        if (view.rigged) {
            when {
                u < 0.2f -> { val k = u / 0.2f; view.lift = 0f; view.crouch = 0.9f * k; view.stretch = 0f }
                u < 0.8f -> { val k = (u - 0.2f) / 0.6f; view.lift = height * sin(PI.toFloat() * k); view.crouch = 0f; view.stretch = sin(PI.toFloat() * min(1f, k * 1.2f)) }
                else -> { val k = (u - 0.8f) / 0.2f; view.lift = 0f; view.setFrame("happy", 120); view.stretch = 0f; view.crouch = 0.9f * sin(PI.toFloat() * k) }
            }
        } else when {
            u < 0.2f -> { view.lift = 0f; view.targetSy = 0.88f; view.targetSx = 1.08f }
            u < 0.8f -> { val k = (u - 0.2f) / 0.6f; view.setFrame("jump", 80); view.lift = height * sin(PI.toFloat() * k); view.targetSy = 1.06f; view.targetSx = 0.95f }
            else -> { view.lift = 0f; view.setFrame("happy", 120); view.targetSy = 0.9f; view.targetSx = 1.06f }
        }
        if (u >= 1f) { view.lift = 0f; view.targetSy = 1f; view.targetSx = 1f; view.crouch = 0f; view.stretch = 0f }
    })

    /** Сесть после передвижения. */
    private fun settle(frame: String = "idle") = Step(380, onStart = {
        view.setFrame(frame, 280); view.lift = 0f; view.smoothing = 9f
        view.targetSx = 1f; view.targetSy = 1f; view.targetTilt = 0f
        view.crouch = 0f; view.stretch = 0f; view.pawHold = 0f
        view.lookAway()
    })

    private fun pause(ms: Long) = Step(ms, onStart = { if (ms > 220) view.setFrame("idle", 160) })

    /** Добежать/допрыгать до точки (координаты окна) серией прыжков. */
    private fun travel(tx: Float, ty: Float, run: Boolean, thenSettle: Boolean = true) = Step(0, onStart = {
        val list = mutableListOf<Step>()
        val ex = tx.coerceIn(0f, maxX); val ey = ty.coerceIn(minY, maxY)
        val dx = ex - x; val dy = ey - y
        val d = hypot(dx, dy)
        val maxHop = petW * if (run) 0.95f else 0.5f
        val n = ceil(d / maxHop).toInt()
        if (n > 0) {
            list += turn(dx)
            for (i in 1..n) {
                val t = i.toFloat() / n
                list += hop(x + dx * t, y + dy * t, run)
                if (!run && i < n) {
                    // идёт не механически: паузы разной длины, иногда останавливается оглядеться
                    if (Random.nextFloat() < 0.12f) list += lookAround(Random.nextLong(700, 1400))
                    else if (!view.cartoon) list += pause(Random.nextLong(40, 260))
                }
            }
            if (thenSettle) list += settle()
        }
        list.asReversed().forEach { queue.addFirst(it) }
    })

    private fun travelToCenter(cx: Float, cy: Float, run: Boolean) = travel(cx - petW / 2f, cy - centerOffY, run)

    /** Оглядеться: иногда разворачивается всем телом, чаще — только головой и глазами. */
    private fun lookAround(ms: Long) = Step(ms, onStart = {
        view.setFrame("idle", 200)
        if (Random.nextFloat() < 0.35f) view.face(-view.facing)
        else view.lookAt(petW / 2f + (if (Random.nextBoolean()) 1f else -1f) * petW * rndF(1.5f, 4f), petH * rndF(0.0f, 0.9f))
        view.targetTilt = Random.nextFloat() * 8f - 4f
    }, onUpdate = { u -> if (u >= 1f) view.lookAway() })

    private fun headTilt(ms: Long) = Step(ms, onStart = { view.targetTilt = if (Random.nextBoolean()) 8f else -8f; view.smoothing = 7f },
        onUpdate = { u -> if (u >= 1f) view.targetTilt = 0f })

    private fun sniff(ms: Long) = Step(ms, onStart = { view.eyes = 1; view.smoothing = 30f; view.rigImpulse("sniff") }, onUpdate = { u ->
        view.targetSy = 1f + 0.018f * sin(u * ms / 1000f * 2f * PI.toFloat() * 6f)
        view.targetTilt = 4f
        if (u >= 1f) { view.eyes = 0; view.targetSy = 1f; view.targetTilt = 0f; view.smoothing = 10f }
    })

    private fun slowBlink() = Step(1100, onUpdate = { u ->
        view.eyes = when { u < 0.2f -> 1; u < 0.75f -> 2; u < 0.9f -> 1; else -> 0 }
    })

    private fun wagBurst(ms: Long, amp: Float = 14f) = Step(ms, onStart = { view.wagAmp = amp; view.wagMs = 520 },
        onUpdate = { u -> if (u >= 1f) relax() })

    private fun yawn() = Step(2400, onStart = { view.setFrame("yawn", 300); view.smoothing = 5f; view.targetSy = 1.03f; view.targetSx = 0.99f },
        onUpdate = { u -> if (u >= 1f) { view.setFrame("idle", 350); view.targetSy = 1f; view.targetSx = 1f } })

    /** Тянет лапку / трогает: на риге приподнимает переднюю лапу, без рига — кадр «машет». */
    private fun paw() = if (view.rigged) Step(1100, onStart = {
        if (!view.isRigFrame) view.setFrame("idle", 160)
        view.pawHold = 1f; view.expression = view.expression ?: "curious"
    }, onUpdate = { u ->
        view.targetTilt = 4f * sin(u * 2f * PI.toFloat())
        if (u > 0.75f) view.pawHold = 0f
        if (u >= 1f) view.targetTilt = 0f
    }) else Step(900, onStart = { view.setFrame("wave", 160) }, onUpdate = { u ->
        view.targetTilt = 5f * sin(u * 4f * PI.toFloat())
        if (u >= 1f) { view.setFrame("idle", 260); view.targetTilt = 0f }
    })

    /** Помахать лапкой (приветствие). */
    private fun wave() = if (view.rigged) Step(2300, onStart = {
        if (!view.isRigFrame) view.setFrame("idle", 160)
        view.rigImpulse("wave"); view.lookAtUser()
    }) else paw()

    /** Умывается: лижет лапку и трёт мордочку. */
    private fun groom() = Step(4200, onStart = {
        if (!view.isRigFrame) view.setFrame("idle", 200)
        view.expression = "content"; view.lookAway()
        view.rigImpulse("groom"); view.wagAmp = 3f; view.wagMs = 2200
    }, onUpdate = { u -> if (u >= 1f) view.expression = null })

    /** Прислушивается к «звуку»: ухо поворачивается, голова следом. */
    private fun listen() = Step(1600, onStart = {
        view.rigImpulse(if (Random.nextBoolean()) "listenL" else "listenR")
        view.expression = "curious"
    }, onUpdate = { u -> if (u >= 1f) view.expression = null })

    /** Приветствие: машет лапкой, покачиваясь ±6°, и довольно жмурится. */
    private fun hello() = if (view.rigged) Step(2400, onStart = {
        if (!view.isRigFrame) view.setFrame("idle", 160)
        view.smoothing = 14f
        view.expression = "happy"; view.lookAtUser(); view.rigImpulse("wave")
        view.wagAmp = 12f; view.wagMs = 600
    }, onUpdate = { u -> if (u >= 1f) relax() }) else Step(1300, onStart = {
        view.setFrame("wave", 160); view.smoothing = 14f
        view.expression = "happy"; view.lookAtUser()
        view.wagAmp = 12f; view.wagMs = 600
    }, onUpdate = { u ->
        if (u < 0.65f) view.targetTilt = 6f * sin(u / 0.65f * 3f * PI.toFloat())
        else { view.targetTilt = 0f; view.setFrame("happy", 220) }
        if (u >= 1f) relax()
    })

    private fun wiggle(ms: Long) = Step(ms, onStart = {
        view.smoothing = 30f; view.wagAmp = 16f; view.wagMs = 360
        if (view.rigged) {
            // охотничья стойка: прижался к земле, уши вперёд, взгляд прикован к «добыче»
            if (!view.isRigFrame) view.setFrame("idle", 160)
            view.expression = "curious"
            view.lookAt(petW / 2f + view.facing * petW * 1.6f, petH * 0.95f)
        } else view.setFrame("stretch", 180)
    }, onUpdate = { u ->
        // попой вертит перед прыжком, как котёнок на охоте
        val w = sin(u * ms / 1000f * 2f * PI.toFloat() * 5f)
        if (view.rigged) { view.crouch = 0.75f + 0.08f * w; view.targetSx = 1f + 0.015f * w; view.targetSy = 1f }
        else { view.targetSx = 1.04f + 0.03f * w; view.targetSy = 0.94f }
    })

    // =====================================================================
    // Выбор занятия
    // =====================================================================

    // ---------- клубок ----------

    private fun wantsBall(now: Long): Boolean {
        val b = ball ?: return false
        return !tired && !b.held && energy > 0.12f && now > ballBoredUntil && now - b.lastTouch < 90_000
    }

    /** Следит глазами за клубком; брошенный клубок — сигнал бросить всё и бежать за ним. */
    private fun watchBall(now: Long) {
        val b = ball ?: return
        if (mode != Mode.AUTO || sleeping) return
        if (b.moving) lookScreen(b.cx, b.cy)
        if (b.lastTouch != ballTouchSeen && !b.held) {
            ballTouchSeen = b.lastTouch
            if (now - ballPlanAt > 1500 && !view.rigBusy && now > ballBoredUntil) interrupt()
        }
    }

    private fun planBall() {
        val b = ball ?: return
        val now = SystemClock.uptimeMillis()
        ballPlanAt = now
        // встать сбоку от клубка, лапы на уровне его низа
        val side = if (b.cx < foxCX) 1f else -1f
        val tx = b.cx - petW / 2f + side * petW * 0.34f
        val ty = b.bottom - petH * 0.97f
        val d = hypot(tx - x, ty - y)
        if (d > petW * 0.22f) {
            val run = d > petW * 1.2f || b.moving
            if (!b.moving && Random.nextFloat() < 0.35f) queue += wiggle(Random.nextLong(500, 900))   // крадётся, вертит попой
            queue += hold(0) { view.expression = if (b.moving) "excited" else "curious" }
            val maxHop = petW * if (run) 0.95f else 0.55f
            val k = min(1f, maxHop / d)
            queue += hop(x + (tx - x) * k, y + (ty - y) * k, run)
            return
        }
        queue += turn(b.cx - foxCX)
        var kicked = false
        queue += Step(520, onStart = { view.crouch = 0f; view.expression = "excited"; lookScreen(b.cx, b.cy); view.rigImpulse("bat") }, onUpdate = { u ->
            if (u >= 0.3f && !kicked) {
                kicked = true
                val dir = if (b.cx >= foxCX) 1f else -1f
                b.kick(dir * (380f + Random.nextFloat() * 620f) * density, (Random.nextFloat() - 0.5f) * 500f * density)
            }
        })
        ballPlays++
        boredom = (boredom - 0.06f).coerceAtLeast(0f)
        energy -= 0.006f
        if (Random.nextFloat() < 0.3f) queue += bounce(0.14f, 480)
        queue += wagBurst(500, 16f)
        if (ballPlays % 6 == 0) {
            // наигрался: доволен, умывается и отдыхает от клубка
            ballBoredUntil = now + 20_000
            queue += pose("happy", 1100) { view.expression = "happy"; view.lookAtUser() }
            if (view.rigged) queue += groom()
            queue += settle()
        }
    }

    /** Громкость изменилась: ушки на звук. */
    fun onVolume(up: Boolean, level: Float) {
        if (!view.rigged) return
        if (sleeping) { if (up && level > 0.9f) view.rigImpulse("flick"); return }
        view.rigImpulse(if (up) "listenR" else "listenL")
        if (up && level >= 0.99f) view.rigImpulse("startle")
        if (!up && level <= 0.01f) view.rigImpulse("flick")
    }

    private fun planNext() {
        when (mode) {
            Mode.CHASE -> planChase()
            Mode.AUTO -> if (sleeping) planSleep() else if (wantsBall(SystemClock.uptimeMillis())) planBall() else planAuto()
            else -> {}
        }
        if (queue.isEmpty()) queue += hold(300)
    }

    private fun planAuto() {
        relax()
        if (tired) { planTired(); return }
        val night = isNight()
        val wIdle = 1.3f * (1.3f - character.activity)
        val wExplore = curiosity * energy * (0.4f + character.curiosity)
        val wPlay = boredom * energy * character.playfulness * 1.1f
        val wSeek = boredom * character.cuddliness * 0.7f
        val wStroll = energy * (0.25f + 0.5f * character.activity) * (if (night) 0.3f else 0.8f)
        val wRest = when {
            energy < 0.35f -> (0.35f - energy) * 10f
            night -> 0.4f
            else -> 0f
        }
        val total = wIdle + wExplore + wPlay + wSeek + wRest + wStroll
        var r = Random.nextFloat() * total
        r -= wRest; if (r < 0) { planRest(); return }
        r -= wExplore; if (r < 0) { planExplore(); return }
        r -= wPlay; if (r < 0) { planPlay(); return }
        r -= wSeek; if (r < 0) { planSeek(); return }
        r -= wStroll; if (r < 0) { planStroll(); return }
        planIdle()
    }

    /** Просто живёт: сидит, дышит, делает мелочи. Самое частое состояние. */
    private fun planIdle() {
        queue += settle()
        val calm = 1.25f - character.activity
        val n = Random.nextInt(2, 5)
        repeat(n) {
            queue += hold((Random.nextLong(1500, 4200) * calm).toLong())
            val r = Random.nextFloat()
            when {
                r < 0.22f -> { queue += lookAround(Random.nextLong(1200, 3000)); if (Random.nextBoolean()) queue += lookAround(Random.nextLong(800, 1800)) }
                r < 0.36f -> queue += headTilt(Random.nextLong(900, 1600))
                r < 0.48f && affection > 0.45f -> queue += slowBlink()
                r < 0.58f -> queue += wagBurst(Random.nextLong(900, 1800), 8f + 8f * happiness)
                r < 0.68f && energy < 0.6f -> queue += yawn()
                r < 0.78f -> queue += sniff(Random.nextLong(700, 1200))
                r < 0.80f && view.rigged -> queue += groom()
                r < 0.82f && view.rigged -> queue += listen()
                r < 0.86f -> { // переступить / пересесть
                    val dx = (if (Random.nextBoolean()) 1 else -1) * petW * rndF(0.1f, 0.3f)
                    queue += hop(x + dx, y, run = false); queue += settle()
                }
                else -> queue += hold(Random.nextLong(800, 2000)) { view.targetSy = 0.97f; view.smoothing = 3f } // вздох
            }
        }
    }

    /** Идёт рассматривать что-то на экране. */
    private fun planExplore() {
        val pois = awareness.pointsOfInterest(dm.widthPixels, dm.heightPixels)
        if (pois.isEmpty()) { planIdle(); return }
        val poi = pois.random()
        val side = if (poi.faceOutward) 0f else (if (poi.x > foxCX) -1f else 1f) * petW * 0.75f
        queue += travelToCenter(poi.x + side, poi.y, run = character.activity > 0.7f && Random.nextBoolean())
        queue += Step(0, onStart = {
            if (poi.faceOutward) view.face(if (poi.x < dm.widthPixels / 2) -1f else 1f) else view.face(poi.x - foxCX)
            view.expression = "curious"
            lookScreen(poi.x, poi.y)
        })
        queue += hold(500)
        queue += headTilt(Random.nextLong(900, 1400))
        queue += sniff(Random.nextLong(900, 1500))
        if (Random.nextFloat() < 0.5f) queue += headTilt(Random.nextLong(700, 1200))
        if (Random.nextFloat() < 0.35f) queue += paw()
        queue += Step(0, onStart = {
            awareness.onStudied(poi)
            poi.comment?.let { speak(it, 0.18f) }
        })
        queue += Step(0, onStart = { view.expression = null; view.lookAway() })
        if (Random.nextFloat() < 0.4f) queue += lookAround(Random.nextLong(1000, 2000))
        queue += hold(Random.nextLong(1500, 3500))
        curiosity = 0f
    }

    /**
     * Прогулка: неспешно идёт в случайное место, останавливается и вертит головой,
     * разглядывая разные точки экрана, потом выбирает следующее место.
     */
    private fun planStroll() {
        repeat(Random.nextInt(1, 4)) {
            queue += travel(Random.nextFloat() * maxX, minY + Random.nextFloat() * (maxY - minY), run = false)
            queue += pause(Random.nextLong(300, 800))
            repeat(Random.nextInt(2, 4)) {
                queue += Step(Random.nextLong(600, 1300), onStart = {
                    lookScreen(Random.nextFloat() * dm.widthPixels, Random.nextFloat() * dm.heightPixels)
                    view.targetTilt = Random.nextFloat() * 8f - 4f
                    if (Random.nextFloat() < 0.3f) view.expression = "curious"
                })
            }
            queue += Step(0, onStart = { view.expression = null; view.lookAway(); view.targetTilt = 0f })
            if (Random.nextFloat() < 0.3f) queue += sniff(Random.nextLong(600, 1000))
            queue += hold(Random.nextLong(800, 2200))
        }
        curiosity = (curiosity - 0.2f).coerceAtLeast(0f)
    }

    /** Играет сам с собой. */
    private fun planPlay() {
        boredom = (boredom - 0.35f).coerceAtLeast(0f)
        when (Random.nextInt(3)) {
            0 -> { // ловит свой хвост
                queue += wagBurst(400, 18f)
                repeat(Random.nextInt(3, 6)) { queue += flipTurn(); queue += bounce(0.05f, 300) }
                queue += settle("happy"); queue += hold(900)
            }
            1 -> { // охотится на воображаемого жучка
                val dir = if (Random.nextBoolean()) 1f else -1f
                queue += turn(dir)
                queue += wiggle(Random.nextLong(700, 1300))
                queue += hop(x + dir * petW * 0.9f, y, run = true, big = true)
                queue += settle("happy"); queue += sniff(800); queue += wagBurst(1200)
            }
            else -> { // носится — «зумиз»
                repeat(Random.nextInt(2, 4)) {
                    queue += travel(Random.nextFloat() * maxX, minY + Random.nextFloat() * (maxY - minY), run = true, thenSettle = false)
                }
                queue += settle("happy")
                queue += hold(1600) { view.breath = 2.2f; view.wagAmp = 14f; view.wagMs = 500 }
            }
        }
    }

    /** Ищет внимания: приходит поближе, смотрит на тебя, машет. */
    private fun planSeek() {
        val tx = dm.widthPixels * rndF(0.3f, 0.7f)
        val ty = dm.heightPixels * rndF(0.55f, 0.75f)
        queue += travelToCenter(tx, ty, run = false)
        queue += hold(400) { view.face(dm.widthPixels / 2f - foxCX); view.lookAtUser() }
        queue += headTilt(1200)
        queue += wave()
        queue += pose("happy", 1200) { view.wagAmp = 12f; view.wagMs = 600 }
        if (boredom > 0.75f) queue += Step(0, onStart = { speak(listOf("Поиграем? 🐾", "Мне скучно…", "Погладь меня?").random(), 0.3f) })
        queue += settle()
        queue += hold(2500)
    }

    /** Устал: зевает, кружится на месте и ложится спать. */
    private fun planRest() {
        queue += pose("sad", Random.nextLong(2500, 5000)) { view.expression = "sleepy"; view.wagAmp = 2f; view.wagMs = 3000; view.smoothing = 4f; view.targetSy = 0.98f }
        queue += slowBlink()
        queue += yawn()
        // как собаки и лисы: потоптаться и покрутиться перед сном
        queue += flipTurn(); queue += bounce(0.04f, 320)
        queue += flipTurn(); queue += bounce(0.04f, 320)
        if (view.rigged) {
            // ложится: оседает всем телом, голова клонится, глаза слипаются — и только потом клубочек
            queue += Step(1100, onStart = { view.setFrame("idle", 400); view.expression = "sleepy"; view.smoothing = 4f },
                onUpdate = { u -> view.crouch = 1.15f * u * u * (3 - 2 * u); view.eyes = if (u > 0.5f) 2 else 1 })
        }
        queue += Step(900, onStart = {
            sleeping = true
            view.setFrame("sleep", 700); view.smoothing = 4f
            view.targetSx = 1f; view.targetSy = 1f; view.targetTilt = 0f
            view.breath = 2f; view.wagAmp = 0f
        })
        queue += Step(0, onStart = { view.showZ = true })
    }

    private fun planSleep() {
        val night = isNight()
        val wakeAt = if (night) 1.01f else 0.95f   // ночью сам не просыпается
        if (energy >= wakeAt) { wake(); return }
        queue += hold(Random.nextLong(6000, 12000)) {
            view.setFrame("sleep", 500); view.showZ = true; view.breath = 2f; view.wagAmp = 0f
        }
        if (Random.nextFloat() < 0.25f) {
            // вздрагивает во сне — снится что-то
            queue += Step(500, onStart = { view.smoothing = 30f }, onUpdate = { u ->
                view.targetSx = 1f + 0.03f * sin(u * 6f * PI.toFloat()); if (u >= 1f) { view.targetSx = 1f; view.smoothing = 4f }
            })
        }
    }

    private fun wake(happy: Boolean = false) {
        sleeping = false
        queue.clear(); cur = null
        queue += Step(0, onStart = { view.showZ = false; view.breath = 1f })
        if (view.rigged) {
            // поднимается из клубочка: сначала сонный и присевший, потом выпрямляется
            queue += Step(1000, onStart = { view.setFrame("idle", 650); view.expression = "sleepy"; view.crouch = 1.15f; view.eyes = 2 },
                onUpdate = { u ->
                    view.crouch = 1.15f * (1f - u * u)
                    view.eyes = if (u < 0.55f) 2 else 1
                    if (u >= 1f) { view.crouch = 0f; view.eyes = 0; view.expression = null }
                })
        }
        queue += pose("stretch", 1400, 500) { view.smoothing = 3f; view.targetSx = 1.06f; view.targetSy = 0.96f }
        queue += yawn()
        queue += settle()
        queue += slowBlink()
        if (happy) { queue += bounce(); queue += wagBurst(1500) }
    }

    private fun planTired() {
        queue += pose("sad", 3000) { view.expression = "sleepy"; view.wagAmp = 1.5f; view.wagMs = 3500; view.smoothing = 4f }
        queue += slowBlink()
        if (Random.nextFloat() < 0.3f) queue += yawn()
    }

    // =====================================================================
    // События системы и помощника
    // =====================================================================

    fun onScreenOff() {
        screenAwake = false
        interrupt()
        sleeping = true
        view.setFrame("sleep", 0); view.showZ = true; view.breath = 2f; view.wagAmp = 0f
        save()
        stop()
    }

    /** Экран разблокирован. [awayMs] — сколько тебя не было. */
    fun onUnlock(awayMs: Long) {
        screenAwake = true
        start()
        mode = Mode.AUTO
        if (awayMs < 60_000L && energy > 0.3f) {
            // выключали ненадолго — просто открыл глаза
            sleeping = false; queue.clear(); cur = null; relax()
            queue += settle(); queue += slowBlink(); return
        }
        if (awayMs < 3 * 60_000L) { if (!isNight()) energy = max(energy, 0.5f); wake(); return }
        attention()
        affection += 0.01f
        energy = max(energy, if (isNight()) 0.3f else 0.6f)
        wake(happy = true)
        // встречает: подбегает поближе к середине, машет; если давно не виделись — носится от радости
        queue += travelToCenter(dm.widthPixels * 0.5f, dm.heightPixels * 0.6f, run = true)
        queue += Step(0, onStart = { view.face(1f) })
        if (awayMs > 60 * 60_000L) { queue += bounce(0.2f, 620); queue += flipTurn(); queue += flipTurn(); queue += bounce(0.16f) }
        queue += Step(0, onStart = { view.expression = "excited"; view.lookAtUser() })
        queue += wave()
        queue += wagBurst(2000, 16f)
        queue += Step(0, onStart = { speak(if (awayMs > 60 * 60_000L) "Ты вернулся! Я скучал 🧡" else "Привет! 🐾", 0.6f) })
    }

    /** Напоминание о перерыве: лисёнок устал. */
    fun onTired() { tired = true; interrupt() }

    /** Перерыв начался — засыпает. */
    fun onBreakStart() {
        tired = false
        if (sleeping) return
        interrupt(); mode = Mode.AUTO
        energy = min(energy, 0.3f)
        planRest()
    }

    /** Перерыв закончился — просыпается довольный. */
    fun onBreakOver() {
        tired = false
        energy = max(energy, 0.85f)
        mode = Mode.AUTO
        wake(happy = true)
    }

    // =====================================================================
    // Касания
    // =====================================================================

    fun onTouch(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        val fx = e.rawX; val fy = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; decided = false
                downT = now; downX = fx; downY = fy; lastFX = fx; lastFY = fy
                strokePath = 0f
                trail.clear(); trail.addLast(floatArrayOf(0f, fx, fy))
                attention()
            }
            MotionEvent.ACTION_MOVE -> {
                strokePath += hypot(fx - lastFX, fy - lastFY)
                lastFX = fx; lastFY = fy
                trail.addLast(floatArrayOf(rt(now), fx, fy))
                while (trail.size > 2 && rt(now) - trail.first()[0] > 1500) trail.removeFirst()
                if (!decided) decideGesture(now, fx, fy)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                awareness.rememberTouch(fx, fy)
                if (!decided && now - downT < 350 && hypot(fx - downX, fy - downY) < slop) registerTap(now)
                else when (mode) {
                    Mode.CHASE -> endChase(now, fx, fy)
                    Mode.PET -> endPet()
                    Mode.CARRY -> endCarry(now)
                    else -> {}
                }
            }
        }
        return true
    }

    /** Долгое удержание без движения — взять на руки. */
    private fun checkLongPress() {
        val now = SystemClock.uptimeMillis()
        if (touching && !decided && now - downT > 450 && hypot(lastFX - downX, lastFY - downY) < slop) startCarry(now)
    }

    /** Время относительно начала касания (float-точности хватает). */
    private fun rt(now: Long) = (now - downT).toFloat()

    private fun insideFox(fx: Float, fy: Float) = fx >= x && fx <= x + petW && fy >= y && fy <= y + petH

    private fun decideGesture(now: Long, fx: Float, fy: Float) {
        val moved = hypot(fx - downX, fy - downY)
        if (moved < slop) return
        if (insideFox(fx, fy)) {
            // палец водит по лисёнку туда-сюда — гладят
            if (strokePath > petW * 0.9f) startPet(now)
            return
        }
        startChase(now)
    }

    // ---------- погоня за пальцем ----------

    private fun startChase(now: Long) {
        decided = true
        val wasSleeping = sleeping
        interrupt()
        mode = Mode.CHASE
        chaseStart = now
        chaseStyle = when {
            energy < 0.22f -> ChaseStyle.LAZY
            character.shyness > 0.5f && affection < 0.6f && Random.nextFloat() < character.shyness -> ChaseStyle.SHY
            else -> ChaseStyle.PLAY
        }
        view.expression = when (chaseStyle) { ChaseStyle.PLAY -> "excited"; ChaseStyle.LAZY -> "sleepy"; else -> "curious" }
        if (wasSleeping) {
            sleeping = false; view.showZ = false; view.breath = 1f
            queue += pose("stretch", 600, 300); queue += settle()
        }
    }

    /** Где был палец [lagMs] назад — лисёнок бежит по следу с запаздыванием. */
    private fun lagged(now: Long, lagMs: Long): FloatArray {
        val t = rt(now) - lagMs
        var best = trail.first()
        for (p in trail) { if (p[0] <= t) best = p else break }
        return best
    }

    private fun fingerSpeed(now: Long): Float {
        if (trail.size < 2) return 0f
        val last = trail.last()
        var old = last
        for (p in trail.reversed()) { old = p; if (rt(now) - p[0] > 150) break }
        val dtS = ((last[0] - old[0]) / 1000f).coerceAtLeast(0.016f)
        return hypot(last[1] - old[1], last[2] - old[2]) / dtS
    }

    private fun planChase() {
        val now = SystemClock.uptimeMillis()
        if (trail.isEmpty()) { queue += hold(200); return }
        val finger = trail.last()
        val fd = hypot(finger[1] - foxCX, finger[2] - foxCY)
        val still = fingerSpeed(now) < 60 * density
        energy -= 0.003f
        when (chaseStyle) {
            ChaseStyle.LAZY -> {
                // лень бегать — следит глазами, иногда лениво тянет лапу
                view.face(finger[1] - foxCX)
                if (fd < petW * 1.3f && Random.nextFloat() < 0.35f) queue += paw()
                else queue += hold(350) { view.setFrame("idle", 250); view.targetTilt = ((finger[1] - foxCX) / petW * 4f).coerceIn(-7f, 7f) }
                if (fd > petW * 3f && Random.nextFloat() < 0.25f) queue += hop(finger[1] - petW / 2f, finger[2] - centerOffY, run = false)
            }
            ChaseStyle.SHY -> {
                if (now - chaseStart < 1300 && fd < petW * 2.5f) {
                    // сначала отскакивает…
                    val dx = foxCX - finger[1]; val dy = foxCY - finger[2]; val d = max(1f, hypot(dx, dy))
                    queue += hop(x + dx / d * petW * 0.8f, y + dy / d * petW * 0.5f, run = true)
                    queue += Step(0, onStart = { view.face(finger[1] - foxCX) })
                    queue += hold(Random.nextLong(500, 900)) { view.setFrame("idle", 200); view.expression = "surprised" }
                } else {
                    // …потом осторожно подкрадывается
                    chaseStyle = ChaseStyle.CAUTIOUS
                    view.expression = "curious"
                    queue += hold(400) { view.setFrame("idle", 250) }
                }
            }
            ChaseStyle.CAUTIOUS -> {
                val target = lagged(now, 750)
                approach(target[1], target[2], stopAt = petW * 0.95f, run = false)
                if (fd < petW * 1.2f) { queue += sniff(900); if (Random.nextFloat() < 0.3f) { chaseStyle = ChaseStyle.PLAY; affection += 0.02f } }
            }
            ChaseStyle.PLAY -> {
                val lag = (380 - 200 * character.playfulness).toLong()
                val movedAt = trail.lastOrNull { hypot(it[1] - finger[1], it[2] - finger[2]) > 12 * density }?.get(0) ?: rt(chaseStart)
                val stillFor = if (still) rt(now) - movedAt else 0f
                when {
                    fd < petW * 0.75f -> {
                        // догнал: бьёт лапкой или прыгает сверху
                        if (Random.nextBoolean()) queue += paw() else { queue += bounce(0.12f, 480) }
                        queue += wagBurst(500, 16f)
                        affection += 0.005f
                    }
                    still && stillFor > 450 && fd < petW * 4f && Random.nextFloat() < 0.65f -> {
                        // засада: прижался, виляет попой — и прыжок прямо на палец
                        queue += turn(finger[1] - foxCX)
                        queue += wiggle(Random.nextLong(500, 1000))
                        queue += hop(finger[1] - petW / 2f, finger[2] - centerOffY, run = true, big = true)
                        queue += pose("happy", 500, 150)
                    }
                    Random.nextFloat() < 0.08f -> {
                        // на секунду замер и следит
                        queue += hold(Random.nextLong(500, 1100)) { view.setFrame("idle", 200); view.face(finger[1] - foxCX); view.targetTilt = 6f }
                    }
                    else -> {
                        val target = lagged(now, lag)
                        approach(target[1], target[2], stopAt = petW * 0.5f, run = fd > petW * 2f)
                    }
                }
            }
        }
    }

    /** Один прыжок по направлению к точке экрана (центр лисёнка), не ближе [stopAt]. */
    private fun approach(px: Float, py: Float, stopAt: Float, run: Boolean) {
        val dx = px - foxCX; val dy = py - foxCY
        val d = hypot(dx, dy)
        if (d <= stopAt) { queue += hold(180) { view.face(dx) }; return }
        val step = min(d - stopAt, petW * if (run) 0.95f else 0.5f)
        queue += hop(x + dx / d * step, y + dy / d * step, run)
        if (!run) queue += pause(Random.nextLong(30, 160))
    }

    private fun endChase(now: Long, fx: Float, fy: Float) {
        mode = Mode.AUTO
        queue.clear()
        view.expression = "curious"
        lookScreen(fx, fy)
        boredom = (boredom - 0.4f).coerceAtLeast(0f)
        affection += 0.02f
        val v = fingerSpeed(now)
        val last = trail.lastOrNull()
        val prev = trail.firstOrNull { rt(now) - it[0] < 200 } ?: last
        if (last != null && prev != null && v > 1500 * density / 2.5f && chaseStyle == ChaseStyle.PLAY) {
            // бросили — несётся туда, куда «улетело»
            val dx = last[1] - prev[1]; val dy = last[2] - prev[2]; val d = max(1f, hypot(dx, dy))
            val dist = min(v * 0.35f, dm.widthPixels * 0.7f)
            queue += travelToCenter(fx + dx / d * dist, fy + dy / d * dist, run = true)
            queue += sniff(900); queue += pose("happy", 900) { view.wagAmp = 16f; view.wagMs = 450 }
            queue += settle()
        } else {
            // палец пропал — «а где?»: доходит до места, оглядывается, нюхает
            if (chaseStyle != ChaseStyle.LAZY && hypot(fx - foxCX, fy - foxCY) > petW) queue += travelToCenter(fx, fy, run = false)
            queue += lookAround(700); queue += lookAround(700)
            queue += headTilt(1000); queue += sniff(800)
        }
        queue += hold(1500)
    }

    // ---------- поглаживание ----------

    private fun startPet(now: Long) {
        decided = true
        queue.clear(); cur = null
        mode = Mode.PET
        petStart = now
        if (!sleeping) { view.setFrame("blink", 300); view.lift = 0f }
    }

    private fun updatePet(dt: Float, now: Long) {
        affection += dt * 0.02f
        boredom = (boredom - dt * 0.05f).coerceAtLeast(0f)
        view.smoothing = 6f
        if (sleeping) { view.targetSy = 1.01f; return }   // спит и млеет, не просыпаясь
        // прижимается к руке
        view.targetTilt = ((lastFX - foxCX) / petW * 10f).coerceIn(-8f, 8f)
        view.wagAmp = 10f; view.wagMs = 900; view.breath = 1.4f
        view.purr = if (now - petStart > 700) 1f else 0f      // мурчит, сердечки
        // от удовольствия «месит» лапками, как котёнок: то одной, то другой
        if (view.rigged && now - petStart > 1200 && now - lastKnead > 520) {
            lastKnead = now; stepLeft = !stepLeft
            view.rigImpulse(if (stepLeft) "stepL" else "stepR")
        }
        if (energy < 0.35f && now - petStart > 6000) {
            // разомлел и уснул под рукой
            mode = Mode.AUTO; decided = true; interrupt(); planRest()
            queue.removeFirstOrNull(); queue.removeFirstOrNull()
        }
    }

    private fun endPet() {
        mode = Mode.AUTO
        view.purr = 0f
        queue.clear()
        if (sleeping) return
        queue += slowBlink()
        queue += pose("happy", 1200) { view.wagAmp = 12f; view.wagMs = 650; view.lookAtUser() }
        queue += settle()
        if (affection > 0.7f) queue += Step(0, onStart = { speak("Мур… то есть тяф 🧡", 0.15f) })
    }

    // ---------- на руках ----------

    private fun startCarry(now: Long) {
        decided = true
        interrupt()
        if (sleeping) { sleeping = false; view.showZ = false; view.breath = 1f }
        mode = Mode.CARRY
        view.carried = true
        carryStart = now
        carryVX = 0f; swing = 0f; swingV = 0f
        carryVY = 0f; shakeE = 0f; shakeHard = 0f; gentle = 0f
        if (view.rigged) {
            // за шкирку: тело вытянулось и поджало лапки, уши и хвост болтаются по инерции
            if (!view.isRigFrame) view.setFrame("idle", 160)
            view.expression = "surprised"; view.stretch = 0.55f; view.crouch = 0f
        } else view.setFrame("jump", 200)
        view.smoothing = 30f
        view.lift = 0.08f
        view.rigImpulse("startle")
    }

    private fun updateCarry(dt: Float) {
        // висит за шкирку и догоняет палец с запаздыванием, раскачиваясь как маятник
        val tx = lastFX - petW / 2f
        val ty = lastFY - petH * 0.2f
        val k = 1f - exp(-12f * dt)
        val nx = x + (tx - x) * k
        val vx = (nx - x) / max(dt, 0.001f)
        val ax = (vx - carryVX) / max(dt, 0.001f)
        carryVX = vx
        val ny = y + (ty - y) * k
        val vy = (ny - y) / max(dt, 0.001f)
        val ay = (vy - carryVY) / max(dt, 0.001f)
        carryVY = vy
        x = nx; y = ny
        // трясут: аккуратное покачивание — мурчит, сильная тряска — кружится голова, дальше — обморок
        val an = hypot(ax, ay) / petW
        shakeE += (an - shakeE) * (1f - exp(-dt / 0.45f))
        if (shakeE > 90f) shakeHard += dt else shakeHard = max(0f, shakeHard - dt * 0.4f)
        if (shakeE in 4f..45f) gentle += dt else gentle = max(0f, gentle - dt * 2f)
        view.purr = if (gentle > 0.8f && shakeHard < 0.2f) 1f else 0f
        if (view.purr > 0f) view.expression = "content"
        if (shakeHard > 0.6f) { view.expression = null; if (!view.rigBusy) view.rigImpulse("dizzy") }
        swingV += (-60f * swing - 7f * swingV - ax * 0.0025f) * dt
        swing = (swing + swingV * dt).coerceIn(-28f, 28f)
        view.targetTilt = swing
        view.targetSy = 1.06f; view.targetSx = 0.96f
        view.wagAmp = if (affection > 0.5f) 14f else 6f; view.wagMs = 500
    }

    private fun endCarry(now: Long) {
        mode = Mode.AUTO
        view.carried = false
        queue.clear()
        view.purr = 0f
        if (view.rigged && shakeHard > 1.0f) {
            // перестарались: плюх — и в обморок, потом очнётся и отряхнётся
            queue += Step(200, onStart = { view.smoothing = 22f; view.targetTilt = 0f; view.expression = null }, onUpdate = { u ->
                view.lift = 0.08f * (1f - u * u)
                if (u >= 1f) { view.lift = 0f; view.puff(); view.stretch = 0f }
            })
            queue += Step(5000, onStart = { view.rigImpulse("faint") })
            queue += pose("sad", 1400) { view.expression = "annoyed"; view.lookAtUser() }
            queue += settle()
            affection -= 0.03f
            return
        }
        // плюх — приземлился
        queue += Step(200, onStart = { view.smoothing = 22f; view.targetTilt = 0f }, onUpdate = { u ->
            view.lift = 0.08f * (1f - u * u)
            if (u >= 1f) {
                view.lift = 0f; view.puff(); view.stretch = 0f
                if (view.rigged) { view.crouch = 1f; view.expression = null }
                else { view.setFrame("stretch", 100); view.targetSy = 0.86f; view.targetSx = 1.1f }
            }
        })
        queue += settle()
        if (now - carryStart > 5000 && character.shyness > 0.5f) {
            queue += pose("sad", 1000) { view.expression = "annoyed" }; queue += flipTurn()
        } else {
            queue += Step(800, onStart = { view.rigImpulse("shake") })   // отряхивается
            if (view.rigged && Random.nextFloat() < 0.4f) queue += groom()   // и приводит себя в порядок
            queue += wagBurst(1200)
        }
    }

    // ---------- тапы ----------

    private fun registerTap(now: Long) {
        tapTimes.addLast(now)
        while (tapTimes.isNotEmpty() && now - tapTimes.first() > 3000) tapTimes.removeFirst()
        if (pendingTapAt >= 0 && now - pendingTapAt < 260) { pendingTapAt = -1; onDoubleTap(); return }
        pendingTapAt = now
    }

    private fun onSingleTap() {
        attention()
        if (mode != Mode.AUTO) return
        if (tapTimes.size >= 5) {
            // затыкали — обиделся, отвернулся и отошёл
            tapTimes.clear()
            interrupt()
            affection -= 0.02f
            queue += pose("sad", 900) { view.expression = "annoyed" }
            queue += flipTurn()
            queue += hop(x - view.facing * petW * 0.6f, y, run = false)
            queue += settle("sad"); queue += hold(2500)
            return
        }
        if (sleeping) {
            if (tapTimes.size >= 2) { wake(); queue.add(3, pose("sad", 800) { view.expression = "annoyed" }) }   // разбудили — немного ворчит
            else { interrupt(); view.setFrame("sleep", 0); view.showZ = true
                queue += Step(400, onStart = { view.smoothing = 25f }, onUpdate = { u -> view.targetSy = 1f - 0.05f * sin(PI.toFloat() * u) }) }
            return
        }
        interrupt()
        when (Random.nextInt(8)) {
            0 -> { queue += bounce(); queue += wagBurst(1000) }
            1 -> { queue += wave(); queue += wagBurst(800) }
            2 -> { queue += hold(0) { view.lookAtUser(); view.expression = "curious" }; queue += headTilt(1100); queue += slowBlink() }
            6 -> { // вздрогнул от неожиданности, потом обрадовался
                queue += hold(700) { view.rigImpulse("startle"); view.expression = "surprised" }
                queue += pose("happy", 900) { view.expression = "happy"; view.lookAtUser() }
            }
            7 -> { // улыбается тебе и дёргает ушком
                queue += hold(1400) { view.expression = "happy"; view.lookAtUser(); view.rigImpulse("flick") }
            }
            3 -> { queue += flipTurn(); queue += flipTurn(); queue += pose("happy", 600) }
            4 -> { // «буп» в нос — щекотно
                queue += Step(450, onStart = { view.smoothing = 30f; view.eyes = 2 }, onUpdate = { u ->
                    view.targetSx = 1f + 0.10f * sin(PI.toFloat() * u); view.targetSy = 1f - 0.12f * sin(PI.toFloat() * u)
                    if (u >= 1f) view.eyes = 0
                })
                queue += pose("happy", 700)
            }
            else -> { queue += sniff(900); queue += pose("happy", 500) }
        }
        queue += settle()
        affection += 0.003f
    }

    private fun onDoubleTap() {
        attention()
        if (mode != Mode.AUTO) return
        if (sleeping) { wake(); return }
        interrupt()
        val mk = makeBall
        if (ball == null && mk != null) {
            // достал клубок и подкинул его
            val b = mk(foxCX + view.facing * petW * 0.55f, y + petH * 0.8f)
            ball = b
            ballPlays = 0; ballBoredUntil = 0L
            queue += bounce(0.18f, 520)
            queue += Step(0, onStart = { b.kick(view.facing * 520f * density, (Random.nextFloat() - 0.5f) * 300f * density) })
            return
        }
        queue += bounce(0.24f, 650)
        queue += flipTurn(); queue += flipTurn()
        queue += wagBurst(1200, 18f)
        queue += settle()
    }
}
