package com.teamcargo.pomogayka

import android.content.Context
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import com.teamcargo.pomogayka.rig.Attention
import com.teamcargo.pomogayka.rig.Climber
import com.teamcargo.pomogayka.rig.Company
import com.teamcargo.pomogayka.rig.Diary
import com.teamcargo.pomogayka.rig.Habit
import com.teamcargo.pomogayka.rig.HuntScene
import com.teamcargo.pomogayka.rig.PeekScene
import com.teamcargo.pomogayka.rig.Whims
import com.teamcargo.pomogayka.rig.Gags
import com.teamcargo.pomogayka.rig.Bar
import com.teamcargo.pomogayka.rig.NestShow
import com.teamcargo.pomogayka.rig.Buddy
import com.teamcargo.pomogayka.rig.DrawnFox
import com.teamcargo.pomogayka.rig.Feature
import com.teamcargo.pomogayka.rig.FetchScene
import com.teamcargo.pomogayka.rig.Sticker
import com.teamcargo.pomogayka.rig.Life
import com.teamcargo.pomogayka.rig.Need
import com.teamcargo.pomogayka.rig.Place
import com.teamcargo.pomogayka.rig.Scene
import com.teamcargo.pomogayka.rig.TagScene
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
    private val makeBall: ((Float, Float) -> YarnBall)? = null,
    /** fox, cat, dog — от этого зависят привычки и реплики. */
    private val pet: String = "fox",
    /** Корзинка; null — убирать некуда (пушистый лисёнок из картинок). */
    private val basket: BasketWindow? = null,
    /** Улёгся в корзинку (true) или вылез из неё (false). */
    private val onNest: (Boolean) -> Unit = {},
    /** Пропал вместе с корзинкой — можно всё выключать. */
    private val onAway: () -> Unit = {},
    /** Дополнения: память, напоминания, просьбы. null — их нет. */
    private val life: Life? = null
) : Choreographer.FrameCallback {

    // ---- клубок ----
    var ball: YarnBall? = null
    private var ballPlays = 0
    private var ballBoredUntil = 0L
    private var ballPlanAt = 0L
    private var ballTouchSeen = 0L
    // ---- отодвинули: какое-то время туда не ходит ----
    private var avoidX = 0f
    private var avoidY = 0f
    private var avoidUntil = 0L
    private var originX = 0f
    private var originY = 0f
    // ---- касания экрана мимо питомца ----
    private var touchSeenAt = -100_000L
    private var touchX = Float.NaN
    private var touchY = Float.NaN
    private var mischiefAfter = 0L
    /** Чем занимался: недавнее повторяет неохотно. */
    private val diary = Diary()
    private var lastPlan: String get() = diary.last; set(v) { if (v != diary.last) diary.add(v) }
    private val QUIET = setOf("tv", "lounge", "idle", "fly", "nap", "rest", "edge")
    /** Когда хозяину нельзя мешать: только тихое. */
    private val CALM = setOf("idle", "lounge", "nap", "rest", "edge")
    // ---- за пальцем ----
    private var touchNo = 0f
    private var guessX = 0f
    private var guessY = 0f
    private var huntAfter = tick() + 15_000
    private fun habit(h: Habit) = life?.opt?.on(h) ?: true
    // ---- сам достал клубок, сам и уберёт ----
    private var ownBall = false
    private var ownBallUntil = 0L
    private var ballRounds = 0
    // ---- сон короткий: поспал и встал ----
    private var napEnd = 0L
    private var longNap = false
    private var tiredUntil = 0L
    // ---- лазанье по полоскам ----
    private var climbAt = -10_000L          // последний кадр, когда лазал
    private var winX = startX.toFloat()     // где окно на самом деле (на стенке оно сдвинуто относительно лап)
    private var winY = startY.toFloat()
    private var originSX = 0f               // координаты окна и экрана могут отличаться на высоту строки состояния
    private var originSY = 0f
    private var stillSince = 0L
    private val loc = IntArray(2)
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
    private var character = Personality.byId(prefs.getString("fox_char", null))
    fun newCharacter() { character = Personality.byId(prefs.getString("fox_char", null)) }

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
    private var lastAttention = tick()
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
    /**
     * Где сейчас гулять (верх и низ для окна питомца). Открыто наше приложение — на своей полянке, чтобы не садиться на кнопки;
     * хозяин играет или смотрит видео — у края, чтобы не загораживать.
     */
    private fun roam(): FloatArray {
        MainActivity.yard?.let { val b = (it[3] - originSY - petH).coerceIn(minY, maxY); return floatArrayOf((b - max(0f, it[3] - it[1] - petH)).coerceIn(minY, b), b) }
        val low = (maxY - 26 * density).coerceAtLeast(minY)
        return when (if (view.cartoon) att.mode(tick()) else "") {
            "game" -> floatArrayOf(minY, min(low, minY + petW * 1.1f)); "video", "call" -> floatArrayOf(max(minY, low - petW * 1.1f), low)
            "type" -> floatArrayOf(minY, corner("type")[1].coerceIn(minY, low)); else -> floatArrayOf(minY, low)
        }
    }
    private val foxCX get() = x + petW / 2f
    private val foxCY get() = y + centerOffY

    // =====================================================================
    // Жизненный цикл
    // =====================================================================

    private var greeted = false
    private var stepLeft = false
    private var lastKnead = 0L

    /** [fromBasket] — позвали: появляется корзинка, он просыпается и вылезает. */
    fun start(fromBasket: Boolean = false) {
        if (running) return
        running = true
        if (fromBasket && basket != null && view.cartoon) { greeted = true; view.vanish(true, now = true); placeBasket(); climbOut(true) }
        else if (!greeted) { greeted = true; val joy = life?.arrive(wall()); if (joy == null || !playScene(joy)) { queue += pause(600); queue += hello(); queue += settle() } }
        lastFrameNs = 0L; view.driven = view.cartoon
        Choreographer.getInstance().postFrameCallback(this)
    }

    /**
     * Разовые действия по запросу (совместимо с API спрайтового FoxAvatarView v2):
     * "jump" — подскок от радости, "hello" — помахать, "turn" — псевдо-3D разворот.
     */
    fun playOnce(name: String) {
        if (nest != null || sleeping || mode != Mode.AUTO) return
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
        running = false; view.driven = false; view.invalidate()
        Choreographer.getInstance().removeFrameCallback(this)
        save()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (lastFrameNs != 0L && frameTimeNanos - lastFrameNs > 300_000_000L) log("заминка ${(frameTimeNanos - lastFrameNs) / 1_000_000} мс, режим $mode")
        val gap = gap()
        if (!Tempo.due(frameTimeNanos, lastFrameNs, gap)) { Choreographer.getInstance().postFrameCallback(this); return }
        val dt = if (lastFrameNs == 0L) 0.016f else ((frameTimeNanos - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
        if (gap == Tempo.moving && lastGap == gap && lastFrameNs != 0L && Tempo.note((frameTimeNanos - lastFrameNs) / 1e6f, tick())) log(if (Tempo.weak) "телефон не успевает: рисую ровно 30 раз в секунду" else "пробую рисовать чаще")
        lastGap = gap; lastFrameNs = frameTimeNanos
        frameMs = (frameTimeNanos / 1_000_000L).coerceIn(SystemClock.uptimeMillis() - 60L, SystemClock.uptimeMillis())
        try { update(dt) } finally { frameMs = 0L }
        if (view.cartoon) view.invalidate()
        if (running) Tempo.next(this, gap())
    }
    /** Сейчас. Внутри кадра — время самого кадра, одинаковое для всех: иначе шаг дрожит на те миллисекунды, что телефон был занят другим. */
    private fun tick() = if (frameMs != 0L) frameMs else SystemClock.uptimeMillis()
    private var frameMs = 0L
    private var lastGap = 0f
    private fun gap() = if (!view.cartoon || touching || mode != Mode.AUTO) Tempo.moving else view.restGap()

    // =====================================================================
    // Корзинка: убрать и позвать
    // =====================================================================

    private var nest: NestShow? = null
    private var nestArmed = false          // уже отнесли в сторону — можно класть
    private val foot get() = petH - PetAvatarView.GROUND * petW
    private val basketY get() = maxY - 40 * density      // над кнопками навигации

    /** Корзинка у нижнего края, но не под самим питомцем. */
    private fun placeBasket() {
        val b = basket ?: return
        if (b.shown) return
        val spots = listOf(0.5f, 0.95f, 0.05f).map { it * maxX }
        b.place(spots.firstOrNull { hypot(it - x, basketY - y) > petW * 1.6f } ?: spots.maxByOrNull { abs(it - x) }!!, basketY)
    }
    private val overBasket get() = basket != null && abs(x - basket.x) < petW * 0.75f && y > basket.y - petW * 0.9f

    /** В корзинку: запрыгивает, засыпает и через 15 секунд пропадает вместе с ней. */
    fun toBasket() {
        val b = basket
        if (b == null || !view.cartoon) { onNest(true); onAway(); return }
        if (nest?.out == false) return
        log("в корзинку")
        touching = false; mode = Mode.AUTO; view.carried = false
        interrupt(); sleeping = false; view.showZ = false; view.roll = 0f; pendingTapAt = -1
        takeBall(); placeBasket(); if (!b.shown) b.show()
        nest = NestShow(false, x, y, b.x, b.y, petW.toFloat())
        onNest(true); life?.album?.add(Sticker.SLEEP)
    }

    /** Позвать обратно. Если он и так гуляет — поздоровается. */
    fun call() {
        val n = nest
        if (n == null) { if (mode == Mode.AUTO && !sleeping && !view.rigBusy) playOnce("hello"); return }
        if (!n.out && n.landed) climbOut(false)
    }

    private fun climbOut(fresh: Boolean) {
        val b = basket ?: return
        log("вылезает из корзинки")
        interrupt(); sleeping = false; view.showZ = false
        val side = if (b.x > maxX / 2f) -1f else 1f
        x = b.x; y = b.y; view.boxOn(true); view.vanish(false)
        nest = NestShow(true, b.x, b.y, (b.x + side * petW * 1.2f).coerceIn(0f, maxX), maxY.coerceAtMost(b.y), petW.toFloat(), if (fresh) 0f else NestShow.POP)
        onNest(false)
    }

    /** Вытащили из корзинки: она стоит на месте, пока его держат. */
    private fun pulledOut() {
        val n = nest ?: return
        nest = null; view.nesting = false; view.vanish(false); view.lift = 0f
        if (n.inside) { view.boxOn(false); basket?.show(now = true) }
        nestArmed = false; onNest(false)
    }

    private fun updateNest(n: NestShow, dt: Float) {
        val b = basket ?: return
        n.update(dt)
        x = n.x; y = n.y
        view.nesting = true; view.lift = n.lift; view.crouch = n.crouch; view.stretch = n.stretch; view.expression = n.face
        view.headingTo = 90f; view.pose = if (n.lift > 0.01f) "stand" else null
        view.setFrame(if (n.sleep) "sleep" else "idle")
        view.boxOn(n.inside); view.vanish(n.gone)
        if (n.alone) { if (!b.shown) b.show(now = true) } else if (b.shown) b.hide(now = true)
        if (n.toUser) view.lookAtUser() else view.lookAway()
        n.takeImpulse()?.let { if (it == "thud") view.boxThud() else if (it == "land") view.puff() else view.rigImpulse(it) }
        if (!n.done) return
        nest = null; view.nesting = false
        if (n.out) { b.hide(); view.face(n.x - b.x); relax(); queue += hello(); queue += settle(); lastPlan = "seek" }
        else { log("убран"); stop(); onAway() }
    }

    // =====================================================================
    // Сценки дополнений: игры, забота, записки, настроение
    // =====================================================================

    private var scene: Scene? = null
    private var sceneStep: Step? = null
    private var sceneAuto = false          // затеял сам, а не попросили: ради хозяина бросит
    private var sceneTouch = false
    private var scenePath = 0f
    private var urgentAt = 0L
    /** Точка на земле под лапами и где можно ходить. */
    val groundX get() = x + petW / 2f
    val groundY get() = y + foot
    fun walkArea(): FloatArray { val r = roam(); return floatArrayOf(petW / 2f, r[0] + foot, dm.widthPixels - petW / 2f, r[1] + foot) }

    private fun place(hide: Boolean): Place {
        val a = walkArea(); val h = dm.heightPixels.toFloat(); var spots = emptyList<FloatArray>()
        if (hide) {
            a[3] = h
            val m = petW * 0.6f
            // прячется за нижним краем, за боками экрана и за краями карточек и кнопок, если их разрешено видеть
            spots = listOf(floatArrayOf(rndF(a[0] + m, a[2] - m), h, 0f), floatArrayOf(0f, rndF(h * 0.35f, h * 0.85f), 1f), floatArrayOf(0f, rndF(h * 0.35f, h * 0.85f), -1f)) +
                screenBars().filter { !it.vertical && it.at in (minY + petH)..(h - petW * 0.4f) && it.to - it.from > petW * 1.3f }.shuffled().take(4).map { floatArrayOf(rndF(it.from + m, it.to - m), it.at, 0f) }
        }
        return Place(groundX, groundY, petW.toFloat(), a, spots)
    }

    /** Показать сценку. Вернёт false, если сейчас не до неё. */
    private fun playScene(n: Need, auto: Boolean = false): Boolean {
        val l = life ?: return false
        if (n.kind == "fetch") return fetch()
        return runScene(n.kind, auto) { l.scene(n, place(n.kind == "hide"), wall()) }
    }

    private fun fetch(): Boolean {
        val b = ball ?: return false; val a = walkArea()
        return runScene("fetch", false) { FetchScene(groundX, groundY, petW.toFloat(), a, b, dm.widthPixels * 0.5f, a[1] + (a[3] - a[1]) * 0.72f) {
            val u = petW / 400f * DrawnFox.SCALE; floatArrayOf(groundX + (view.art.noseX - 200f) * u, groundY + (view.art.noseY - 392f) * u) } }
    }

    private fun runScene(name: String, auto: Boolean, make: () -> Scene?): Boolean {
        if (!view.cartoon || nest != null || mode != Mode.AUTO || touching || view.rigBusy) return false
        if (name == "hide") awareness.refreshBars()
        val wall = tick() - climbAt < 900
        interrupt(); if (sleeping) { sleeping = false; view.showZ = false; view.breath = 1f }
        if (wall) queue += Step(700)      // сначала слезает со стенки
        lateinit var me: Step; var last = 0L
        var began = 0L
        me = Step(36_000_000L, onStart = {
            resetPose(); view.setFrame("idle"); last = tick(); began = last; sceneAuto = auto
            scene = make(); view.scene = scene; log("сценка: $name${if (scene == null) " — не вышла" else ""}")
        }, onUpdate = { _ ->
            val s = scene; val now = tick()
            if (s == null) me.ms = 0
            else {
                val dt = ((now - last) / 1000f).coerceIn(0f, 0.1f); last = now
                climbAt = now; s.update(dt); x = s.x - petW / 2f; y = s.y - foot
                view.roll *= exp(-11f * dt)
                if (s.lookX.isNaN()) view.lookAtUser() else lookScreen(s.lookX, s.lookY)
                s.takeWords()?.let { if (!sceneAuto || habit(Habit.TALK)) say(it) }
                if (s.asleep) began = now
                if (s.done || now - began > 120_000) { if (!s.done) log("сценка затянулась — хватит"); dropScene(); me.ms = 0 }
            }
        })
        sceneStep = me; queue += me; queue += Step(250, onStart = { relax() })
        lastPlan = name; boredom = (boredom - 0.4f).coerceAtLeast(0f)
        return true
    }

    private fun dropScene() {
        val s = scene ?: return
        scene = null; view.scene = null; life?.finished(s, wall())
        val now = tick(); if (s is PeekScene) { if (s.done) company.looked(now) else company.end(now) }
        view.face(if (s.heading < 90f || s.heading > 270f) 1f else -1f); log("сценка кончилась${if (s.done) "" else " раньше времени"}")
    }

    /** Кнопки приложения: hide, fetch, tail, food, bath, bed. */
    fun playFromButton(kind: String) {
        if (nest != null) { call(); return }
        if (kind == "fetch" && ball == null) giveBall()
        // занят (ловит клубок, доигрывает прикол) — не теряем просьбу, начнёт чуть позже
        if (!playScene(Need(kind))) { wish = kind; wishUntil = tick() + 9_000 } else wish = ""
    }
    private var wish = ""; private var wishUntil = 0L
    /** Хозяин уже попросил, но сценка ещё не началась: друг со своими догонялками подождёт. */
    private val asked get() = wish != "" || scene == null && queue.any { it === sceneStep }

    /** Что делает — для друга. */
    fun tell(b: Buddy) {
        val m = b.mate; m.x = groundX; m.y = groundY; m.carried = mode == Mode.CARRY
        m.asleep = sleeping || scene?.asleep == true; m.moving = view.art.speed > 5f; m.busy = asked || scene != null || nest != null || mode != Mode.AUTO || (ball != null && wantsBall(tick())); m.watching = attending != ""
        when (b.takeInvite()) {
            "" -> {}
            "tag" -> tagWith(b)
            else -> if (!asked && scene == null && !sleeping && attending == "" && mode == Mode.AUTO && nest == null && !touching && !view.rigBusy) {
                // подразнили: вздрогнул, обернулся — и в погоню
                interrupt(); queue += Step(900, onStart = { view.face(b.x - groundX); view.expression = "surprised"; view.rigImpulse("startle"); lookScreen(b.x, b.y - petW * 0.3f) })
                if (Random.nextFloat() < 0.6f) queue += Step(0, onStart = { tagWith(b) }) else { queue += Step(1300, onStart = { view.expression = "annoyed"; view.rigImpulse("bat") }); queue += Step(200, onStart = { relax() }) }
            }
        }
    }
    private fun tagWith(b: Buddy) { if (!asked && scene == null && !sleeping && attending == "" && !tired && energy > 0.2f) runScene("tag", true) { TagScene(groundX, groundY, petW.toFloat(), walkArea(), b) } }
    val asleep get() = sleeping || scene?.asleep == true || nest?.sleep == true
    val inBasket get() = nest != null

    // =====================================================================
    // Чем занят хозяин: печатает, листает, смотрит видео
    // =====================================================================

    /** Сюда сервис сообщает о нажатиях и прокрутках; сюда же потом расскажет ИИ. */
    val att = Attention()
    private var attending = ""
    private var stayUntil = 0L            // посадили в другое место — смотрит оттуда, в угол не бежит
    private var seenKeys = 0
    private var seenScrolls = 0

    /** Сколько сидеть рядом и когда вернуться. */
    private val company = Company()
    /** Кнопка «Кино вместе». */
    fun watchTogether(on: Boolean) { val now = tick(); att.video(on, now); if (on) company.ask("video", now) }

    private fun watchOwner(now: Long) {
        if (attending != "" || (scene != null && !sceneAuto) || mode != Mode.AUTO || touching || sleeping || tired || nest != null || view.rigBusy || (now - climbAt < 400 && scene == null && !company.called(att.mode(now), now)) || now < avoidUntil || !view.cartoon) return
        val m = att.mode(now)
        if (!company.wants(m, now) || !habit(Habit.COMPANY) || MainActivity.yard != null || (ball != null && !ownBall && wantsBall(now)) || queue.any { it === sceneStep }) return
        company.begin(m, now); life?.album?.company(m); if (ownBall) takeBall()
        if (company.style == "peek" && now > stayUntil && peek(m)) return
        interrupt(); planAttend(m)
    }

    /** Подошёл посмотреть, что там делают: сел рядом, поводил носом по экрану, оглянулся на хозяина. */
    private fun peek(m: String): Boolean {
        val now = tick(); val c = corner(m); val near = !touchX.isNaN() && now - touchSeenAt < 30_000
        val px = (if (near) touchX - originSX + (if (touchX > dm.widthPixels / 2f) -1f else 1f) * petW * 0.7f else dm.widthPixels * rndF(0.25f, 0.75f)).coerceIn(petW / 2f, dm.widthPixels - petW / 2f)
        val py = c[1] + foot - (if (m == "type" || m == "game") 0f else petW * rndF(0f, 0.7f))
        company.pause(now + 25_000); log("занятие: вместе с хозяином — $m, подошёл посмотреть")
        return runScene("peek", true) { PeekScene(groundX, groundY, petW.toFloat(), floatArrayOf(petW / 2f, minY + foot, dm.widthPixels - petW / 2f, maxY + foot), px, py, m) }
    }

    /** Бежит за пальцем. */
    private fun hunt(): Boolean {
        val now = tick(); huntAfter = now + Random.nextLong(22_000, 55_000); company.pause(now + 12_000)
        return runScene("hunt", true) { HuntScene(groundX, groundY, petW.toFloat(), walkArea(), rndF(7f, 14f)) { finger() } }
    }
    /** Где палец (x, y, номер касания). Чужие касания Android показывает без места — тогда догадывается. */
    private fun finger(): FloatArray? = if (tick() - touchSeenAt > 6_000) null
        else if (touchX.isNaN()) floatArrayOf(guessX, guessY, touchNo) else floatArrayOf(touchX - originSX, touchY - originSY, touchNo)

    /** Где сидеть: нижний угол, а когда печатают — над клавиатурой. */
    private fun corner(m: String): FloatArray {
        val cx = if (x > maxX / 2f) maxX else 0f
        if (m == "game") return floatArrayOf(cx, minY + 30 * density)              // внизу в играх кнопки
        if (m == "call") return floatArrayOf(cx, minY + (maxY - minY) * 0.45f)
        if (m != "type") return floatArrayOf(cx, maxY - 36 * density)
        val top = ScreenLinesService.keyboardTop.takeIf { it > dm.heightPixels * 0.3f }?.minus(originSY) ?: (dm.heightPixels * 0.58f)
        return floatArrayOf(cx, (top - 58 * density - foot).coerceIn(minY, maxY))      // строка ввода остаётся видна
    }

    /** Сидит в уголке: печатает вместе с тобой, провожает ленту глазами или смотрит видео с попкорном. */
    private fun planAttend(m: String) {
        attending = m; lastPlan = m; log("занятие: вместе с хозяином — $m")
        val now0 = tick()
        if (now0 > stayUntil) { val c = corner(m); queue += travel(c[0], c[1], run = m == "type" || hypot(c[0] - x, c[1] - y) > petW * 2f) }
        var next = 0L; var munch = 0L; var follow = 0f; var last = 0L; var pages = 0
        lateinit var me: Step
        me = Step(36_000_000L, onStart = {
            company.arrived(tick()); resetPose(); view.setFrame("idle"); seenKeys = att.keyCount; seenScrolls = att.scrollCount; pages = att.pageCount
            last = tick(); munch = last + 1_500; next = last + 2_500
            view.face(if (x > maxX / 2f) -1f else 1f)
        }, onUpdate = { _ ->
            val now = tick(); val dt = (now - last) / 1000f; last = now
            val side = if (x > maxX / 2f) -1f else 1f; val w = dm.widthPixels; val h = dm.heightPixels
            if (att.mode(now) != m || company.enough(now)) { me.ms = 0; view.prop = "" }
            else when (m) {
                "type" -> {
                    view.prop = "keys"; view.headingTo = 90f
                    if (att.keyCount != seenKeys) { seenKeys = att.keyCount; view.rigImpulse("key") }
                    val quiet = now - att.lastKey > 1_300
                    view.expression = if (quiet) "curious" else "excited"
                    if (quiet) view.lookAtUser() else view.lookAt(petW / 2f, petH * 1.1f)
                }
                "scroll" -> {
                    view.headingTo = 90f - side * 48f; follow = max(0f, follow - dt * 1.3f)
                    if (att.scrollCount != seenScrolls) { seenScrolls = att.scrollCount; follow = 1f
                        view.rigImpulse(if (att.frantic(now)) "dizzy" else if (seenScrolls % 4 == 0) "bat" else "swipe") }
                    lookScreen(w * 0.5f, h * (0.45f + 0.35f * (follow * 2f - 1f)))
                    if (now > next) { next = now + Random.nextLong(3_000, 7_000); view.expression = listOf("curious", "happy", "surprised", null).random(); if (Random.nextFloat() < 0.35f) view.rigImpulse("hearts") }
                }
                "read" -> {
                    view.prop = "book"; view.headingTo = 90f; view.lookAt(petW / 2f, petH * 1.05f)
                    if (att.pageCount != pages) { pages = att.pageCount; view.rigImpulse("page"); view.expression = "curious"; next = now + 4_000 }      // ты перелистнул — и он
                    if (now > next) { next = now + Random.nextLong(5_000, 11_000); view.expression = listOf("curious", "happy", "surprised", null, null).random(); if (Random.nextFloat() < 0.15f) view.rigImpulse("yawn") }
                }
                "game" -> {
                    view.prop = "pad"; view.headingTo = 90f; if (now % 9_000 < 1_500) view.lookAtUser() else lookScreen(w * 0.5f, h * 0.5f)
                    if (now > next) { next = now + Random.nextLong(1_200, 3_600); view.expression = listOf("excited", "excited", "surprised", "happy", "annoyed").random(); view.rigImpulse(listOf("key", "key", "key", "startle", "hearts").random()) }
                }
                "call" -> {      // не мешает: прилёг и молчит
                    view.pose = "lie"; view.headingTo = 90f - side * 30f; view.expression = "content"
                    if (now > next) { next = now + Random.nextLong(4_000, 9_000); view.rigImpulse(if (Random.nextBoolean()) "listenL" else "listenR"); if (Random.nextFloat() < 0.4f) view.lookAtUser() else view.lookAway() }
                }
                else -> {
                    view.prop = "popcorn"; view.headingTo = 270f + side * 52f; lookScreen(w * 0.5f, h * 0.4f)
                    if (att.scrollCount != seenScrolls) { seenScrolls = att.scrollCount; view.rigImpulse("swipe"); view.expression = "curious"; next = now + 2_500 }      // следующий ролик
                    if (now > munch) { munch = now + Random.nextLong(1_600, 4_600); view.rigImpulse("munch") }
                    if (now > next) { next = now + Random.nextLong(3_000, 8_000); val r = Random.nextFloat()
                        view.headTurn = if (r < 0.2f) -side * 100f else 0f; view.expression = if (r < 0.2f) "happy" else if (r < 0.35f) "surprised" else null
                        if (r in 0.2f..0.3f) view.rigImpulse("startle") }
                }
            }
        })
        queue += me
        var over = true      // хозяин закончил — или сам насиделся
        queue += Step(900, onStart = { val now = tick(); over = att.mode(now) != m; attending = ""; company.end(now); relax(); view.expression = "happy"
            if (!over) queue.addFirst(stretchOut()) else if (m == "type") view.rigImpulse("hearts") else view.lookAtUser() })
        queue += Step(0, onStart = { relax(); if (!over) {} else if (m == "video") speak(listOf("А ещё серию?", "Хорошее кино!", "Попкорн кончился…").random(), 0.3f) else if (m == "type") speak(listOf("Уф, мы всё написали!", "Я тоже печатал!").random(), 0.3f)
            else if (m == "read") speak(listOf("Интересная история!", "А что дальше было?").random(), 0.3f) else if (m == "game") speak(listOf("Я почти выиграл!", "Ещё разок?").random(), 0.3f) })
        boredom = (boredom - 0.3f).coerceAtLeast(0f)
    }

    private fun save() {
        prefs.edit().putFloat("fox_energy", energy).putFloat("fox_affection", affection).putFloat("pet_x", x).putFloat("pet_y", y).apply()
    }

    // =====================================================================
    // Главный цикл
    // =====================================================================

    private fun update(dt: Float) {
        val now = tick()
        updateNeeds(dt, now)
        // сценку прервали: взяли на руки, погладили, убрали в корзинку
        if (scene != null && (cur !== sceneStep || mode != Mode.AUTO || nest != null)) dropScene()
        watchOwner(now)
        // открыли наше приложение — бежит на свою полянку, чтобы не сидеть на кнопках
        val yard = MainActivity.yard != null
        if (yard != onYard && mode == Mode.AUTO && nest == null && !touching && (scene == null || sceneAuto) && !view.rigBusy) {
            onYard = yard; if (yard && view.cartoon) { interrupt(); if (sleeping) { sleeping = false; view.breath = 1f }; queue += travel(rndF(0.1f, 0.8f) * maxX, roam()[1], run = true) } }
        if (ownBall) { val b = ball; if (b == null || b.held) ownBall = false else if (now > ownBallUntil && !b.moving) takeBall() }
        if (now - urgentAt > 500) { urgentAt = now; urgent(now) }
        view.phones = att.musicOn(now) && attending != "call"

        if (pendingTapAt >= 0 && now - pendingTapAt > 260) { pendingTapAt = -1; onSingleTap() }
        checkLongPress()

        if (touching && mode != Mode.AUTO) lookScreen(lastFX, lastFY)
        watchBall(now)
        when (mode) {
            Mode.CARRY -> updateCarry(dt)
            Mode.PET -> updatePet(dt, now)
            // коснулись — замирает и ждёт, что будет: погладят, толкнут или возьмут; из-под пальца не уходит
            else -> if (nest != null) { if (!(touching && nest!!.landed)) updateNest(nest!!, dt); if (!running) return }
            else if (touching && !decided) {
                curStart += (dt * 1000f).toLong()
                if (now - climbAt < 200) { climbAt = now; view.climbSpeed = 0f }
            } else runQueue(now)
        }

        val climbing = now - climbAt < 100
        if (!climbing) {
            view.roll = if (abs(view.roll) < 0.5f) 0f else view.roll * exp(-11f * dt)
            // слез со стенки у края — плавно отходит туда, где помещается целиком
            val k = if (now - climbAt < 900) 1f - exp(-12f * dt) else 1f
            x += (x.coerceIn(0f, maxX) - x) * k; y += (y.coerceIn(minY, maxY) - y) * k
        }
        // повёрнутое тело вращается вокруг середины, а под лапами остаётся точка (x, y): окно сдвигается
        val a = view.roll * PI.toFloat() / 180f; val h = petW * PetAvatarView.BODY
        val ideX = x + h * sin(a); val ideY = y + h * (1f - kotlin.math.cos(a))
        winX = ideX.coerceIn(0f, maxX); winY = ideY.coerceIn(0f, maxY)
        view.shiftX = ideX - winX; view.shiftY = ideY - winY
        val ix = winX.toInt(); val iy = winY.toInt()
        if (ix != shownX || iy != shownY) { shownX = ix; shownY = iy; stillSince = now; moveWindow(ix, iy) }
        else if (now - stillSince > 400 && now - stillSince < 2_000 && view.isAttachedToWindow) { view.getLocationOnScreen(loc); originSX = (loc[0] - ix).toFloat(); originSY = (loc[1] - iy).toFloat() }
        view.setWorld(x, y)
        if (now - lastSave > 30_000) { lastSave = now; save() }
    }

    private var onYard = false

    /** Пора принести записку, порадоваться зарядке или обидеться. */
    private fun urgent(now: Long) {
        val l = life ?: return
        if (wish != "") { if (now > wishUntil || nest != null || (if (wish == "gag") gagNow() else playScene(Need(wish)))) wish = "" else return }
        if (scene != null && !sceneAuto || mode != Mode.AUTO || touching || nest != null || tired || !view.cartoon || view.rigBusy || (now - climbAt < 400 && scene == null) || att.mode(now) == "call") return
        val n = l.urgent(asleep) ?: return
        playScene(n)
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
        queue.clear(); cur = null; if (attending != "") { attending = ""; company.end(tick()) }
        view.lift = 0f
        relax()
    }

    private fun isNight(): Boolean {
        val h = com.teamcargo.pomogayka.rig.Clock.at(wall()).hour
        return h >= 23 || h < 7
    }

    private fun updateNeeds(dt: Float, now: Long) {
        if (asleep) {
            energy += dt * 0.004f
        } else {
            val busy = if (mode == Mode.CHASE) 0.002f else 0f
            energy -= dt * (0.00022f * (0.6f + character.activity) * (if (isNight()) 2.2f else 1f) + busy)
            val alone = (now - lastAttention) / 1000f
            boredom += dt * (if (alone > 10) 0.006f else 0f)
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
        resetPose()
    }

    /** Сидит как обычно: не лежит, не отвернулся, рука и бабочка убраны. */
    private fun resetPose() {
        view.pose = null; view.headingTo = Float.NaN; view.headTurn = 0f; view.bowing = false
        view.pace = 0f; view.hand = 0f; view.fly = null; view.prop = ""
        view.climbHeading = Float.NaN; view.airborne = false
        view.stopGag()
    }

    /** Смотреть на точку экрана. */
    private fun lookScreen(sx: Float, sy: Float) = view.lookAt(sx - winX, sy - winY)

    /** Журнал занятий и жестов (виден только через adb logcat -s Pomogayka). */
    private fun log(s: String) { android.util.Log.i("Pomogayka", s) }

    private fun attention() {
        lastAttention = tick()
        boredom = (boredom - 0.15f).coerceAtLeast(0f)
    }

    private fun speak(text: String, chance: Float) {
        val now = tick()
        if (now - lastSpoke < 90_000 || Random.nextFloat() > chance || !habit(Habit.TALK) || att.quiet(now)) return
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
                resetPose()
                view.crouch = 0f; view.stretch = 0f; view.lift = 0f; view.targetTilt = 0f; view.targetSx = 1f; view.targetSy = 1f
                view.lookAt(petW / 2f + (ex - fx) * 1.5f, petH * 0.7f + (ey - fy))
                st.ms = (hypot(ex - fx, ey - fy) / (petW * if (run) 1.45f else 0.62f) * 1000f).toLong().coerceAtLeast(16L)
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
        val a = around(tx, ty)
        val g = roam(); val ex = a[0].coerceIn(0f, maxX); val ey = if (attending != "") a[1].coerceIn(minY, maxY) else a[1].coerceIn(g[0], g[1])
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

    /** Если место «запретное» (оттуда только что отодвинули) — выбрать точку снаружи от него. */
    private fun around(tx: Float, ty: Float): FloatArray {
        if (tick() > avoidUntil) return floatArrayOf(tx, ty)
        val r = petW * 2f
        var dx = tx - avoidX; var dy = ty - avoidY; val d = hypot(dx, dy)
        if (d >= r) return floatArrayOf(tx, ty)
        if (d < 1f) { dx = x - avoidX; dy = y - avoidY }
        val l = max(1f, hypot(dx, dy)); dx /= l; dy /= l
        // не упереться в край: если снаружи экран кончился — с другой стороны
        val sx = if (avoidX + dx * r !in 0f..maxX) -dx else dx
        val sy = if (avoidY + dy * r !in minY..maxY) -dy else dy
        return floatArrayOf(avoidX + sx * r, avoidY + sy * r)
    }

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
        if (now < avoidUntil && hypot(b.cx - petW / 2f - avoidX, b.cy - centerOffY - avoidY) < petW * 1.6f) return false
        return !tired && !b.held && energy > 0.12f && now > ballBoredUntil && now - b.lastTouch < 90_000
    }

    /** Следит глазами за клубком; брошенный клубок — сигнал бросить всё и бежать за ним. */
    private fun watchBall(now: Long) {
        val b = ball ?: return
        if (mode != Mode.AUTO || sleeping || scene != null) return
        if (queue.any { it === sceneStep }) { ballTouchSeen = b.lastTouch; return }      // сценка вот-вот начнётся: новый клубок её не сбивает
        if (b.moving) lookScreen(b.cx, b.cy)
        if (b.held) { ballRounds = 0; ballBoredUntil = 0L }      // хозяин сам взял клубок — снова интересно
        if (b.lastTouch != ballTouchSeen && !b.held) {
            ballTouchSeen = b.lastTouch
            if (now - ballPlanAt > 1500 && !view.rigBusy && now > ballBoredUntil && wantsBall(now)) interrupt()
        }
    }

    private var fetched = 0L
    private fun planBall() {
        val b = ball ?: return
        val now = tick()
        ballPlanAt = now
        // бросили пальцем — принесёт в зубах
        if (life?.opt?.on(Feature.GAMES) == true && b.flungAt != fetched && now - b.flungAt < 8_000) { fetched = b.flungAt; if (fetch()) return }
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
            ballBoredUntil = now + 25_000L * (1 shl min(ballRounds, 3)); ballRounds++      // с каждым разом клубок занимает его меньше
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
            Mode.AUTO -> if (sleeping) planSleep() else if (wantsBall(tick())) planBall() else planAuto()
            else -> {}
        }
        if (queue.isEmpty()) queue += hold(300)
    }

    private fun planAuto() {
        relax(); attending = ""
        if (tired) { planTired(); return }
        // занесло туда, где сейчас мешает (на кнопки приложения, на игру) — сначала уходит
        val g = roam(); if (view.cartoon && (y < g[0] - petW * 0.4f || y > g[1] + petW * 0.4f)) { queue += travel(x, y.coerceIn(g[0], g[1]), run = true); return }
        val night = isNight()
        val now = tick()
        val calm = 1.2f - character.activity
        val touched = now - touchSeenAt < 60_000
        val music = att.musicOn(now); val busy = att.mode(now); val yard = MainActivity.yard != null
        val hush = busy == "game" || busy == "video" || busy == "call"
        val more = if (!view.cartoon) emptyList() else Whims.list(pet, boredom, energy, night) + (life?.ideas(wall(), boredom) ?: emptyList()).filter { !night || it.first.startsWith("ask") } + (if (music) listOf("dance" to 2.2f * energy) else emptyList())
        val plans = (listOf<Triple<String, Float, () -> Unit>>(
            Triple("rest", when { energy < 0.35f -> (0.35f - energy) * 10f; night -> 0.6f; else -> 0f }, ::planRest),
            Triple("idle", 0.35f * calm, ::planIdle),
            Triple("explore", 0.25f + curiosity * energy * (0.4f + character.curiosity), ::planExplore),
            Triple("play", 0.25f * energy + boredom * energy * character.playfulness * 1.1f, ::planPlay),
            Triple("seek", boredom * character.cuddliness * 0.7f, ::planSeek),
            Triple("stroll", energy * (0.2f + 0.4f * character.activity) * (if (night) 0.3f else 0.8f), ::planStroll),
            Triple("tv", if (view.cartoon) 0.5f else 0f, ::planTV),
            Triple("lounge", if (view.cartoon) 0.2f + 0.3f * calm + (if (pet == "cat") 0.25f else 0f) else 0f, ::planLounge),
            Triple("fly", if (view.cartoon) (0.2f + 0.35f * character.playfulness) * energy else 0f, ::planButterfly),
            Triple("ball", if (view.cartoon && ball == null && makeBall != null && !night && !yard) (0.08f + 0.5f * boredom) * energy * (0.5f + character.playfulness) else 0f, ::planOwnBall),
            Triple("climb", if (view.cartoon && !yard && habit(Habit.CLIMB)) (0.15f + 0.9f * boredom + 0.35f * character.activity) * energy * (if (awareness.seesBars) 1.4f else 0.45f) * (if (pet == "cat") 1.4f else 1f) else 0f, ::planClimb),
            Triple("gag", if (view.cartoon && !night) (0.2f + 0.45f * character.playfulness) * energy else 0f, ::planGag),
            Triple("mischief", if (now > mischiefAfter && now > avoidUntil && !yard && habit(Habit.FINGER)) (0.15f + 0.35f * character.playfulness) * energy * (if (touched) 1.8f else 0.6f) else 0f, ::planMischief)
        ) + more.map { (n, w) -> Triple<String, Float, () -> Unit>(n, w) { if (!playScene(Need(n), auto = true)) planIdle() } })
            .filter { if (hush) it.first in CALM else busy != "type" || it.first !in setOf("mischief", "seek", "ball") }
            // только что было — не хочется; после спокойного занятия тянет размяться, а не усесться ещё раз
            .map { Triple(it.first, it.second * diary.taste(it.first) * (if (hush && it.first == "nap") 0.2f else 1f) * (if (lastPlan in QUIET && it.first in QUIET && !hush) 0.2f else 1f), it.third) }
        var r = Random.nextFloat() * plans.sumOf { it.second.toDouble() }.toFloat()
        val p = plans.firstOrNull { r -= it.second; r < 0f } ?: plans.first { it.first != "rest" }
        lastPlan = p.first; if (p.first == "nap") company.pause(now + 60_000)
        log("занятие: ${p.first}, сил ${(energy * 100).toInt()}%, скука ${(boredom * 100).toInt()}%")
        p.third()
    }

    /** Смотрит в экран, как в телевизор: устраивается спиной к тебе, следит, иногда оглядывается. */
    private fun planTV() {
        if (Random.nextFloat() < 0.9f) queue += travel(rndF(0.1f, 0.9f) * maxX, minY + rndF(0.45f, 0.85f) * (maxY - minY), run = false)
        val lying = Random.nextFloat() < 0.4f
        val back = 270f + rndF(-14f, 14f)
        fun watch() = Step(Random.nextLong(1800, 3800), onStart = {
            view.setFrame("idle"); view.headingTo = back; view.pose = if (lying) "lie" else null; view.headTurn = 0f; view.expression = null
            view.wagAmp = rndF(4f, 12f); view.wagMs = Random.nextLong(1100, 2000)
            lookScreen(foxCX + rndF(-1.6f, 1.6f) * petW, foxCY - rndF(0.4f, 2.2f) * petW)
            if (Random.nextFloat() < 0.3f) view.rigImpulse(if (Random.nextBoolean()) "listenL" else "listenR")
        })
        repeat(Random.nextInt(2, 4)) { queue += watch() }
        // оглянулся через плечо: «ты это видел?»
        queue += Step(1500, onStart = { view.headTurn = if (Random.nextBoolean()) 105f else -105f; view.expression = "happy"; view.wagAmp = 14f; view.wagMs = 600 })
        queue += Step(0, onStart = { speak(listOf("О, интересное показывают!", "А что дальше будет?", "Переключи на мультики!").random(), 0.25f) })
        repeat(Random.nextInt(2, 5)) { queue += watch() }
        if (Random.nextFloat() < 0.35f) queue += Step(1400, onStart = { view.expression = "surprised"; view.rigImpulse("startle") })
        queue += Step(300, onStart = { relax() })
        boredom = (boredom - 0.2f).coerceAtLeast(0f)
    }

    /** Разлёгся и смотрит по сторонам (котик — растёкся лужицей). */
    private fun planLounge() {
        if (Random.nextFloat() < 0.8f) queue += travel(rndF(0f, 1f) * maxX, minY + rndF(0.5f, 1f) * (maxY - minY), run = false)
        if (Random.nextFloat() < 0.6f) queue += stretchOut()
        val h = 90f + rndF(-60f, 60f)
        queue += Step(700, onStart = { view.setFrame("idle"); view.pose = "lie"; view.headingTo = h; view.expression = "content" })
        repeat(Random.nextInt(2, 5)) {
            queue += Step(Random.nextLong(1600, 3600), onStart = {
                view.expression = if (Random.nextFloat() < 0.35f) "content" else null
                view.wagAmp = rndF(2f, 8f); view.wagMs = Random.nextLong(1600, 2600)
                if (Random.nextFloat() < 0.3f) view.lookAtUser() else lookScreen(foxCX + rndF(-3f, 3f) * petW, foxCY + rndF(-2f, 1f) * petW)
                if (Random.nextFloat() < 0.25f) view.rigImpulse("flick")
            })
        }
        if (Random.nextFloat() < 0.3f) queue += yawn()
        queue += Step(300, onStart = { relax() })
    }

    /** Сладко потянулся: передние лапы вперёд, попа вверх. */
    private fun stretchOut() = Step(1700, onStart = {
        view.setFrame("idle"); view.bowing = true; view.headingTo = if (view.facing > 0) 25f else 155f; view.expression = "content"; view.wagAmp = 12f; view.wagMs = 700
    }, onUpdate = { u -> if (u >= 1f) { view.bowing = false; view.headingTo = Float.NaN; view.expression = null } })

    /** Крутится за своим хвостом — настоящим поворотом, перебирая лапами. */
    private fun chaseTail(): Step {
        val dir = if (Random.nextBoolean()) 1f else -1f
        val turns = Random.nextInt(2, 4)
        return Step(850L * turns, onStart = { view.setFrame("idle"); view.pose = "stand"; view.pace = 190f; view.expression = "excited"; view.wagAmp = 16f; view.wagMs = 500 },
            onUpdate = { u -> view.headingTo = ((90f + dir * 360f * turns * u) % 360f + 360f) % 360f
                if (u >= 1f) { view.pace = 0f; view.pose = null; view.headingTo = Float.NaN } })
    }

    /** Полоски экрана в координатах окна питомца. */
    private fun screenBars(): List<Bar> = awareness.bars(dm.widthPixels.toFloat(), dm.heightPixels + originSY, petW * 0.7f)
        .map { if (it.vertical) Bar(true, it.at - originSX, it.from - originSY, it.to - originSY) else Bar(false, it.at - originSY, it.from - originSX, it.to - originSX) }

    /** Скучно — лазает по каркасу экрана: по краям, а если разрешено видеть полоски — по кнопкам, карточкам и полям. */
    private fun planClimb() = climbOrGag(null)

    private fun climbOrGag(gag: String?, toss: FloatArray? = null) {
        awareness.refreshBars()
        if (gag == null && toss == null) queue += Step(700, onStart = { view.setFrame("idle"); view.expression = "curious"; view.rigImpulse("bulb"); lookScreen(foxCX + rndF(-2f, 2f) * petW, foxCY - petW * 2f) })
        var c: Climber? = null
        var last = 0L; var askAt = 0L; var seen = 0; var climbStart = 0L; val stand = if ((gag != null || toss != null) && MainActivity.yard != null) walkArea() else null
        val foot = petH - PetAvatarView.GROUND * petW
        lateinit var me: Step
        me = Step(600_000L, onStart = {
            resetPose(); climbStart = tick()
            seen = awareness.barsVersion
            val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
            c = Climber(x + petW / 2f, y + foot, petW.toFloat(), screenBars(), stand ?: floatArrayOf(petW / 2f, minY + foot, w - petW / 2f, maxY + foot), floatArrayOf(0f, 0f, w, h), gag = gag, toss = toss,
                blocked = { px, py -> tick() < avoidUntil && hypot(px - petW / 2f - avoidX, py - foot - avoidY) < petW * 1.5f })
            last = tick(); askAt = last
        }, onUpdate = { _ ->
            val q = c; val now = tick()
            if (q != null && !q.done) {
                climbAt = now
                if (now - askAt > 700) { askAt = now; awareness.refreshBars() }
                if (now - climbStart > 45_000) q.enough()
                if (awareness.barsVersion != seen) { seen = awareness.barsVersion; q.refresh(screenBars()) }
                // палец на нём — замирает и ждёт, что будет
                if (!touching || toss != null) q.update((now - last) / 1000f)
                last = now
                x = q.x - petW / 2f; y = q.y - foot
                view.roll = q.roll; view.climbHeading = q.heading; view.climbSpeed = if (touching) 0f else q.speed; view.airborne = q.air
                view.crouch = q.crouch; view.stretch = q.stretch; view.expression = q.face
                view.pose = if (q.pose == "sit" || q.pose == "lie") q.pose else "stand"
                view.wagAmp = 9f; view.wagMs = 900
                if (q.lookX.isNaN()) view.lookAway() else lookScreen(q.lookX, q.lookY)
                q.takeImpulse()?.let { if (it == "land") { if (abs(q.roll) < 20f) view.puff() } else view.rigImpulse(it) }
            } else {
                me.ms = 0
                if (q != null && toss != null) { life?.album?.landed(q.bounces, q.onShelf); speak(listOf("Ещё! Ещё! 🚀", "Ух, вот это полёт!", "Я лечу-у-у!").random(), 0.5f) }
                else if (q != null && gag != null) life?.album?.gag(gag) else if (q != null && now - climbStart > 3_000) life?.album?.add(Sticker.CLIMB)
                val h = view.climbHeading
                resetPose(); view.crouch = 0f; view.stretch = 0f
                if (!h.isNaN() && h != 90f) view.face(if (h < 90f || h > 270f) 1f else -1f)
            }
        })
        queue += me
        queue += Step(300, onStart = { relax() })
        boredom = (boredom - 0.4f).coerceAtLeast(0f); energy = (energy - 0.02f).coerceAtLeast(0f)
    }

    /** Повадка зверька или мультяшный прикол: бег по воздуху, ткнулся носом в край экрана, карандашный набросок, дырка в экране. */
    private fun planGag() {
        val g = Gags.next(pet); log("прикол: $g")
        boredom = (boredom - 0.3f).coerceAtLeast(0f)
        climbOrGag(g)
        queue += pose("happy", 700) { view.lookAtUser() }
    }

    /** Кнопка «Прикол». */
    fun gagFromButton() {
        if (nest != null) { call(); return }
        if (!view.cartoon) return
        if (gagNow()) wish = "" else { wish = "gag"; wishUntil = tick() + 9_000 }      // занят — покажет чуть позже
    }
    private fun gagNow(): Boolean {
        if (mode != Mode.AUTO || touching || view.rigBusy) return false
        if (sleeping) { sleeping = false; view.showZ = false; view.breath = 1f }
        interrupt(); lastPlan = "gag"; planGag(); return true
    }

    /** Кнопка «Полазить». */
    fun climbFromButton() {
        if (nest != null) { call(); return }
        if (mode != Mode.AUTO || view.rigBusy) return
        if (sleeping) { sleeping = false; view.showZ = false; view.breath = 1f }
        interrupt(); lastPlan = "climb"; planClimb()
    }

    /** Прилетела бабочка: следит, пробует поймать лапкой, она улетает. */
    private fun planButterfly() {
        boredom = (boredom - 0.25f).coerceAtLeast(0f)
        val ms = Random.nextLong(4500, 7500); val a = rndF(0f, 6f); val dir = if (Random.nextBoolean()) 1f else -1f
        var next = 0.35f
        queue += Step(ms, onStart = { view.setFrame("idle"); view.headingTo = 90f; view.expression = "curious"; view.wagAmp = 9f; view.wagMs = 800 }, onUpdate = { u ->
            val t = u * ms / 1000f
            val off = (1f - min(1f, u / 0.12f)) + max(0f, (u - 0.88f) / 0.12f)      // влетает и улетает за край окошка
            val fx = 0.5f + 0.33f * sin(t * 1.5f + a) + dir * off * 0.8f; val fh = 0.80f + 0.16f * sin(t * 2.3f) + off * 0.3f
            view.fly = floatArrayOf(fx, fh)
            view.lookAt(fx * petW, petH - (0.10f + fh) * petW)
            if (u > next && u < 0.85f) { next += rndF(0.18f, 0.3f); view.face(fx - 0.5f); view.rigImpulse("bat"); view.expression = "excited" }
            if (u >= 1f) { view.fly = null; view.headingTo = Float.NaN }
        })
        queue += Step(900, onStart = { view.expression = "surprised"; view.lookAt(petW / 2f + dir * petW * 4f, 0f) })
        if (Random.nextFloat() < 0.5f) queue += travel(x + dir * petW * rndF(1f, 2.5f), y - petW * rndF(0f, 1f), run = true)
        queue += pose("happy", 700)
    }

    /**
     * Балуется: лезет туда, где ты трогаешь экран, трогает лапкой, нюхает, иногда усаживается прямо там.
     * Если его отодвинуть — поймёт и 5–10 секунд туда не полезет.
     */
    private fun planMischief() {
        val now = tick()
        mischiefAfter = now + Random.nextLong(12_000, 30_000)
        // чужие касания Android показывает без координат: тогда идёт туда, где обычно работает палец
        val known = !touchX.isNaN() && now - touchSeenAt < 90_000
        val cx = if (known) touchX else dm.widthPixels * rndF(0.25f, 0.85f)
        val cy = if (known) touchY else dm.heightPixels * rndF(0.5f, 0.85f)
        val side = if (cx > foxCX) -1f else 1f
        queue += Step(450, onStart = { view.expression = "curious"; lookScreen(cx, cy); view.rigImpulse("flick") })
        queue += travelToCenter(cx + side * petW * 0.35f, cy - petW * 0.1f, run = Random.nextFloat() < character.playfulness)
        queue += Step(700, onStart = { view.face(-side); view.expression = "curious"; lookScreen(cx, cy) })
        queue += sniff(900)
        repeat(Random.nextInt(2, 5)) {
            queue += Step(560, onStart = { view.face(-side); view.expression = "excited"; lookScreen(cx, cy); view.rigImpulse("bat"); view.wagAmp = 14f; view.wagMs = 500 })
            if (Random.nextFloat() < 0.4f) queue += Step(Random.nextLong(400, 900), onStart = { view.targetTilt = if (Random.nextBoolean()) 8f else -8f })
        }
        queue += Step(0, onStart = { view.targetTilt = 0f; speak(listOf("А что это ты тут нажимал?", "Я тоже хочу нажать!", "Тык! Тык-тык!", "Помогаю!").random(), 0.3f) })
        if (Random.nextFloat() < 0.45f) {
            // улёгся прямо тут и хитро смотрит
            queue += Step(Random.nextLong(2500, 5000), onStart = { view.pose = "lie"; view.headingTo = 90f; view.expression = "happy"; view.lookAtUser(); view.wagAmp = 12f; view.wagMs = 700 })
        } else queue += Step(1300, onStart = { view.expression = "happy"; view.lookAtUser() })
        queue += Step(200, onStart = { relax() })
        curiosity = (curiosity - 0.3f).coerceAtLeast(0f); boredom = (boredom - 0.2f).coerceAtLeast(0f)
    }

    /** Коснулись экрана мимо питомца. Координаты бывают неизвестны (0, 0). */
    fun onScreenTouch(sx: Float, sy: Float) {
        val now = tick(); val known = sx > 1f || sy > 1f
        // служба подсказала место того же самого касания
        val same = known && touchX.isNaN() && now - touchSeenAt < 500
        if (!same) touchNo++
        if (known) { touchX = sx; touchY = sy; awareness.rememberTouch(sx, sy) }
        else {
            touchX = Float.NaN; touchY = Float.NaN
            // места не видно: считает, что палец там, где он обычно бывает, и каждый раз чуть в стороне
            if (now - touchSeenAt > 20_000) { guessX = dm.widthPixels * rndF(0.3f, 0.85f); guessY = dm.heightPixels * rndF(0.5f, 0.85f) }
            else { guessX = (guessX + petW * rndF(-1.3f, 1.3f)).coerceIn(petW * 0.4f, dm.widthPixels - petW * 0.4f); guessY = (guessY + petW * rndF(-1f, 1f)).coerceIn(dm.heightPixels * 0.35f, dm.heightPixels * 0.9f) }
        }
        touchSeenAt = now
        if (same) return
        if (!ScreenLinesService.enabled) att.tap(now)      // без разрешения видны только сами касания: по их частоте и догадывается
        if (nest != null || scene != null || attending != "" || mode != Mode.AUTO || sleeping || tired || view.rigBusy || ball?.held == true || now < avoidUntil || now - climbAt < 400) return
        if (!touchX.isNaN()) lookScreen(touchX, touchY)
        val busy = att.mode(now)
        if (busy == "game" || busy == "video" || busy == "call" || busy == "type" || !habit(Habit.FINGER)) return
        if (view.cartoon && now > huntAfter && energy > 0.15f && !(ball != null && wantsBall(now)) && Random.nextFloat() < 0.08f + 0.2f * character.playfulness + 0.3f * boredom && hunt()) return
        if (MainActivity.yard != null) return
        if (now < mischiefAfter || lastPlan == "mischief") return
        if (Random.nextFloat() < 0.05f + 0.10f * character.playfulness + 0.06f * character.curiosity) {
            interrupt(); lastPlan = "mischief"; planMischief()
        }
    }

    /** Просто живёт: сидит, дышит, делает мелочи. Самое частое состояние. */
    private fun planIdle() {
        queue += settle()
        val calm = 1.25f - character.activity
        repeat(Random.nextInt(1, 3)) {
            queue += hold((Random.nextLong(1300, 2800) * calm).toLong())
            val r = Random.nextFloat()
            when {
                r < 0.22f -> { queue += lookAround(Random.nextLong(1200, 3000)); if (Random.nextBoolean()) queue += lookAround(Random.nextLong(800, 1800)) }
                r < 0.36f -> queue += headTilt(Random.nextLong(900, 1600))
                r < 0.48f && affection > 0.45f -> queue += slowBlink()
                r < 0.58f -> queue += wagBurst(Random.nextLong(900, 1800), 8f + 8f * happiness)
                r < 0.64f && energy < 0.6f -> queue += yawn()
                r < 0.70f && view.cartoon -> queue += stretchOut()
                r < 0.78f -> queue += sniff(Random.nextLong(700, 1200))
                r < 0.84f && view.rigged -> queue += groom()
                r < 0.90f && view.rigged -> queue += listen()
                r < 0.95f -> { // переступить / пересесть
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
                if (view.cartoon) queue += chaseTail() else repeat(Random.nextInt(3, 6)) { queue += flipTurn(); queue += bounce(0.05f, 300) }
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
        if (view.cartoon) queue += Step(1500, onStart = { view.pose = "stand"; view.pace = 110f }, onUpdate = { u ->
            view.headingTo = (90f + 360f * u) % 360f; if (u >= 1f) { view.pace = 0f; view.pose = null; view.headingTo = Float.NaN } })
        else { queue += flipTurn(); queue += bounce(0.04f, 320); queue += flipTurn(); queue += bounce(0.04f, 320) }
        if (view.rigged) {
            // ложится: оседает всем телом, голова клонится, глаза слипаются — и только потом клубочек
            queue += Step(1100, onStart = { view.setFrame("idle", 400); view.expression = "sleepy"; view.smoothing = 4f },
                onUpdate = { u -> view.crouch = 1.15f * u * u * (3 - 2 * u); view.eyes = if (u > 0.5f) 2 else 1 })
        }
        queue += Step(900, onStart = {
            sleeping = true; lastPlan = "rest"
            napEnd = tick() + (if (longNap) 300_000L else if (isNight()) Random.nextLong(100_000, 240_000) else Random.nextLong(40_000, 90_000)); longNap = false
            view.setFrame("sleep", 700); view.smoothing = 4f
            view.targetSx = 1f; view.targetSy = 1f; view.targetTilt = 0f
            view.breath = 2f; view.wagAmp = 0f
        })
        queue += Step(0, onStart = { view.showZ = true })
    }

    private fun planSleep() {
        // поспал — встал: днём через минуту, ночью через несколько; потом может лечь опять
        val left = napEnd - tick()
        if (left <= 0) { log("выспался"); wake(); return }
        queue += hold(Random.nextLong(5000, 10000).coerceAtMost(left)) {
            view.setFrame("sleep", 500); view.showZ = true; view.breath = 2f; view.wagAmp = 0f
        }
        // переворачивается на другой бок
        if (view.cartoon && Random.nextFloat() < 0.4f) queue += Step(600, onStart = { view.face(-view.facing) })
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
        if (tick() > tiredUntil) { tired = false; return }
        queue += pose("sad", 3000) { view.expression = "sleepy"; view.wagAmp = 1.5f; view.wagMs = 3500; view.smoothing = 4f }
        queue += slowBlink()
        if (Random.nextFloat() < 0.3f) queue += yawn()
    }

    // =====================================================================
    // События системы и помощника
    // =====================================================================

    fun onScreenOff() {
        // погасили экран, пока он засыпал в корзинке, — досматривать некому, убираем сразу
        nest?.let { if (!it.out && it.landed) { nest = null; log("убран"); stop(); onAway() }; return }
        screenAwake = false
        // держали пальцем, когда экран погас: «отпустили» уже не придёт
        touching = false; decided = false; sceneTouch = false; pendingTapAt = -1; mode = Mode.AUTO
        if (view.carried) { view.carried = false; basket?.hide() }
        interrupt()
        sleeping = true
        view.setFrame("sleep", 0); view.showZ = true; view.breath = 2f; view.wagAmp = 0f
        save()
        stop()
    }

    /** Экран разблокирован. [awayMs] — сколько тебя не было. */
    fun onUnlock(awayMs: Long) {
        if (nest != null) return
        screenAwake = true
        start()
        mode = Mode.AUTO
        life?.arrive(wall())?.let { sleeping = false; view.showZ = false; view.breath = 1f; energy = max(energy, 0.6f); if (playScene(it)) return }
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
        queue += Step(0, onStart = { speak(if (awayMs > 60 * 60_000L) "Ты вернулся! Я скучал 🧡" else if (life?.opt?.name.isNullOrEmpty()) "Привет! 🐾" else "Привет! Я ${life?.opt?.name} 🐾", 0.6f) })
    }

    /** Напоминание о перерыве: лисёнок устал. */
    fun onTired() { if (nest != null) return; tired = true; tiredUntil = tick() + 45_000; interrupt() }

    /** Перерыв начался — засыпает. */
    fun onBreakStart() {
        if (nest != null) return
        tired = false
        if (sleeping) { napEnd = tick() + 300_000L; return }
        interrupt(); mode = Mode.AUTO; longNap = true
        energy = min(energy, 0.3f)
        planRest()
    }

    /** Перерыв закончился — просыпается довольный. */
    fun onBreakOver() {
        if (nest != null) return
        tired = false
        energy = max(energy, 0.85f)
        mode = Mode.AUTO
        wake(happy = true)
    }

    // =====================================================================
    // Касания
    // =====================================================================

    fun onTouch(e: MotionEvent): Boolean {
        val now = e.eventTime      // время самого касания: если телефон подтормозил, жест всё равно распознаётся верно
        val fx = e.rawX; val fy = e.rawY
        if (running && e.actionMasked == MotionEvent.ACTION_DOWN) Tempo.wake(this)
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { onScreenTouch(fx, fy); return true }
        // касание — часть сценки: нашли в прятках, потёрли в ванночке, взяли записку
        val s = scene
        if (e.actionMasked == MotionEvent.ACTION_DOWN && s?.wantsTouch == true) { sceneTouch = true; scenePath = 0f; lastFX = fx; lastFY = fy; s.touch(); attention(); log("касание в сценке"); return true }
        if (sceneTouch) {
            if (e.actionMasked == MotionEvent.ACTION_MOVE) { scenePath += hypot(fx - lastFX, fy - lastFY); lastFX = fx; lastFY = fy; if (scenePath > 45 * density) { scenePath = 0f; s?.touch() } }
            else if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) sceneTouch = false
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; decided = false
                log("касание, режим $mode, задержка ${tick() - now} мс")
                downT = now; downX = fx; downY = fy; lastFX = fx; lastFY = fy
                strokePath = 0f; originX = x; originY = y
                trail.clear(); trail.addLast(floatArrayOf(0f, fx, fy))
                if (nest == null) attention()
            }
            MotionEvent.ACTION_MOVE -> {
                strokePath += hypot(fx - lastFX, fy - lastFY)
                lastFX = fx; lastFY = fy
                trail.addLast(floatArrayOf(rt(now), fx, fy))
                while (trail.size > 2 && rt(now) - trail.first()[0] > 1500) trail.removeFirst()
                if (nest != null) { if (!decided && nest!!.landed && hypot(fx - downX, fy - downY) > slop * 2f) startCarry(now) }      // потянули — вытащили из корзинки
                else if (!decided) decideGesture(now, fx, fy)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                awareness.rememberTouch(fx, fy)
                if (nest != null) { if (mode == Mode.CARRY) endCarry(now) else view.rigImpulse("flick"); return true }      // ткнули спящего — только ушком дёрнул
                if (!decided && now - downT < 350 && hypot(fx - downX, fy - downY) < slop) registerTap(now)
                else if (!decided) {
                    // коротко смахнули — отодвинули; провели медленно — погладили
                    val moved = hypot(fx - downX, fy - downY); val ms = now - downT
                    val straight = moved > strokePath * 0.85f && moved > petW * 0.18f      // прямой толчок, а не туда-сюда
                    val push = ms < 450 || (straight && ms < 1000)
                    log("жест: ${if (push) "отодвинули" else "погладили"}, $ms мс, сдвиг ${moved.toInt()}, путь ${strokePath.toInt()}")
                    if (push) shove(fx - downX, fy - downY) else if (!sleeping) petFor(2200, false)
                } else when (mode) {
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
        val now = tick()
        if (touching && !decided && nest?.landed != false && now - downT > 450 && hypot(lastFX - downX, lastFY - downY) < slop) startCarry(now)
    }

    /** Время относительно начала касания (float-точности хватает). */
    private fun rt(now: Long) = (now - downT).toFloat()

    /** Палец на питомце (с запасом, чтобы удобно было гладить). */
    private fun insideFox(fx: Float, fy: Float): Boolean {
        val m = petW * 0.35f
        return fx >= winX - m && fx <= winX + petW + m && fy >= winY - m * 0.5f && fy <= winY + petH + m
    }

    /** Его отодвинули: послушно отходит в ту сторону и 5–10 секунд не лезет обратно. */
    private fun shove(dx: Float, dy: Float) {
        mode = Mode.AUTO
        if (sleeping) { sleeping = false; view.showZ = false; view.breath = 1f }
        if (attending != "" || att.mode(tick()) != "") stayUntil = tick() + 180_000
        interrupt()
        keepAway()
        val d = max(1f, hypot(dx, dy)); val dist = petW * rndF(1.7f, 2.4f)
        var tx = originX + dx / d * dist; var ty = originY + dy / d * dist
        // упёрся в край — обходит в сторону
        if (tx !in 0f..maxX && abs(dx) > abs(dy)) ty += (if (y > (minY + maxY) / 2f) -1f else 1f) * petW * 1.6f
        if (ty !in minY..maxY && abs(dy) >= abs(dx)) tx += (if (x > maxX / 2f) -1f else 1f) * petW * 1.6f
        tx = tx.coerceIn(0f, maxX); ty = ty.coerceIn(minY, maxY)
        queue += Step(0, onStart = { view.expression = "surprised"; view.rigImpulse("startle") })
        queue += hop(tx, ty, run = true)
        queue += settle()
        queue += Step(1500, onStart = { view.expression = if (Random.nextFloat() < 0.5f) "sad" else null; view.lookAtUser() })
        queue += Step(0, onStart = { view.expression = null; speak(listOf("Ладно-ладно, не мешаю", "Понял, отошёл", "Уже ушёл!").random(), 0.4f) })
        lastPlan = "mischief"
    }

    private fun keepAway() {
        avoidX = originX; avoidY = originY
        val now = tick()
        avoidUntil = now + Random.nextLong(5_000, 10_000)
        mischiefAfter = max(mischiefAfter, avoidUntil + 3_000)
    }

    private fun decideGesture(now: Long, fx: Float, fy: Float) {
        val moved = hypot(fx - downX, fy - downY)
        if (insideFox(fx, fy)) {
            // палец водит туда-сюда — гладят (путь заметно длиннее, чем сдвиг)
            if (strokePath - moved > petW * 0.28f) startPet(now)
            return
        }
        startChase(now)
    }

    // ---------- погоня за пальцем ----------

    private fun startChase(now: Long) {
        log("жест: зовут побегать")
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
        val now = tick()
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
        if (now - downT < 750) { shove(fx - downX, fy - downY); return }   // быстро смахнули — это «отойди», а не игра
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
        log("жест: гладят")
        decided = true
        queue.clear(); cur = null
        mode = Mode.PET
        petStart = now
        if (!sleeping) { resetPose(); view.setFrame("blink", 300); view.lift = 0f; view.expression = "content"; view.headingTo = 90f }
    }

    /** Погладить: появляется рука и гладит по голове [ms] мс. */
    private fun petFor(ms: Long, withHand: Boolean) {
        interrupt()
        mode = Mode.AUTO
        var hearts = 0f
        queue += Step(ms, onStart = {
            view.setFrame("blink", 200); view.expression = "content"; view.headingTo = 90f
            view.hand = if (withHand) 1f else 0f; view.wagAmp = 11f; view.wagMs = 800; view.breath = 1.4f
        }, onUpdate = { u ->
            view.purr = if (u > 0.12f && u < 0.95f) 1f else 0f
            view.targetTilt = 6f * sin(u * ms / 1000f * 3.1f)
            if (u > hearts) { hearts += 0.25f; view.rigImpulse("heart") }
            if (u > 0.9f) view.hand = 0f
            if (u >= 1f) { view.purr = 0f; view.targetTilt = 0f }
        })
        queue += pose("happy", 1100) { view.expression = "happy"; view.lookAtUser(); view.wagAmp = 14f; view.wagMs = 550 }
        queue += Step(0, onStart = { relax() })
        attention(); boredom = (boredom - 0.3f).coerceAtLeast(0f); affection += 0.02f; remember()
    }

    /** Кнопка «Погладить». */
    fun petFromButton() {
        if (nest != null) { call(); return }
        if (mode != Mode.AUTO || view.rigBusy) return
        if (sleeping) {   // спящего гладят тихонько, не будя
            interrupt()
            queue += Step(4200, onStart = { view.setFrame("sleep", 0); view.showZ = true; view.hand = 1f }, onUpdate = { u -> view.purr = if (u < 0.9f) 1f else 0f; if (u > 0.9f) view.hand = 0f })
            affection += 0.01f
            return
        }
        petFor(4800, true)
    }

    /** Запомнил, где его погладили. */
    private fun remember() { life?.petted(foxCX / dm.widthPixels, foxCY / dm.heightPixels) }

    /** Дать клубок. */
    fun giveBall() {
        life?.album?.add(Sticker.BALL)
        if (nest != null) { call(); return }
        ownBall = false; ballRounds = 0
        if (ball != null) { ballBoredUntil = 0L; ball?.kick(view.facing * 500f * density, 0f); return }
        if (sleeping) wake()
        val b = makeBall?.invoke(foxCX + view.facing * petW * 0.55f, y + petH * 0.8f) ?: return
        ball = b; ballPlays = 0; ballBoredUntil = 0L
        b.kick(view.facing * 520f * density, (Random.nextFloat() - 0.5f) * 300f * density)
    }

    /** Убрать клубок. */
    fun takeBall() { ball?.remove(); ball = null; ownBall = false }

    /** Скучно — сам достал клубок, поиграл и убрал. */
    private fun planOwnBall() {
        val b = makeBall?.invoke(foxCX + view.facing * petW * 0.5f, y + petH * 0.8f) ?: return planIdle()
        ball = b; ownBall = true; ownBallUntil = tick() + Random.nextLong(20_000, 36_000); ballPlays = 0; ballBoredUntil = 0L; ballRounds = 0
        queue += Step(700, onStart = { view.expression = "excited"; view.rigImpulse("bulb"); b.kick(view.facing * 420f * density, (Random.nextFloat() - 0.5f) * 260f * density) })
    }

    private fun updatePet(dt: Float, now: Long) {
        affection += dt * 0.02f
        boredom = (boredom - dt * 0.05f).coerceAtLeast(0f)
        view.smoothing = 6f
        if (sleeping) { view.targetSy = 1.01f; return }   // спит и млеет, не просыпаясь
        // прижимается к руке
        view.targetTilt = ((lastFX - foxCX) / petW * 10f).coerceIn(-8f, 8f)
        view.wagAmp = 10f; view.wagMs = 900; view.breath = 1.4f
        view.purr = if (now - petStart > 500) 1f else 0f      // мурчит, сердечки
        if (now - petStart > 4000 && view.cartoon) view.pose = "lie"      // разомлел и прилёг
        // от удовольствия «месит» лапками, как котёнок: то одной, то другой
        if (view.rigged && view.pose != "lie" && now - petStart > 1200 && now - lastKnead > 900) {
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
        queue.clear(); remember()
        if (sleeping) return
        queue += slowBlink()
        queue += pose("happy", 1200) { view.wagAmp = 12f; view.wagMs = 650; view.lookAtUser() }
        queue += settle()
        if (affection > 0.7f) queue += Step(0, onStart = { speak(when (pet) { "cat" -> "Муррр… 💛"; "dog" -> "Гав! Ещё! 💛"; else -> "Мур… то есть тяф 🧡" }, 0.15f) })
    }

    // ---------- на руках ----------

    private fun startCarry(now: Long) {
        log("жест: взяли на руки, ${now - downT} мс")
        decided = true
        if (attending != "" || att.mode(now) != "") stayUntil = now + 180_000      // пересадят — оттуда и будет смотреть
        nestArmed = true
        if (nest != null) pulledOut()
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
            view.expression = "surprised"; view.stretch = if (view.cartoon) 0f else 0.55f; view.crouch = 0f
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
        basket?.let { b ->
            if (view.cartoon && tick() - carryStart > 250) { placeBasket(); if (!b.shown) b.show() }
            if (!nestArmed && hypot(x - b.x, min(y, maxY) - b.y) > petW * 1.1f) nestArmed = true
            b.hot = b.shown && nestArmed && overBasket
        }
        // трясут: аккуратное покачивание — мурчит, сильная тряска — кружится голова, дальше — обморок
        val an = hypot(ax, ay) / petW
        shakeE += (an - shakeE) * (1f - exp(-dt / 0.45f))
        if (shakeE > 90f) shakeHard += dt else shakeHard = max(0f, shakeHard - dt * 0.4f)
        if (shakeE in 4f..45f) gentle += dt else gentle = max(0f, gentle - dt * 2f)
        view.purr = if (gentle > 0.8f && shakeHard < 0.2f) 1f else 0f
        if (view.purr > 0f) { view.expression = "content"; life?.album?.add(Sticker.SWING) }
        if (shakeHard > 0.6f) { view.expression = null; if (!view.rigBusy) view.rigImpulse("dizzy") }
        swingV += (-60f * swing - 7f * swingV - ax * 0.0025f) * dt
        swing = (swing + swingV * dt).coerceIn(-28f, 28f)
        view.targetTilt = swing
        view.targetSy = 1.06f; view.targetSx = 0.96f
        view.wagAmp = if (affection > 0.5f) 14f else 6f; view.wagMs = 500
    }

    private fun endCarry(now: Long) {
        log("отпустили: питомец ${x.toInt()},${y.toInt()}, корзинка ${basket?.x?.toInt()},${basket?.y?.toInt()} ${if (basket?.shown == true) "стоит" else "спрятана"}, через ${now - carryStart} мс")
        if (basket?.shown == true && nestArmed && overBasket) { toBasket(); return }
        basket?.hide()
        mode = Mode.AUTO
        view.carried = false
        queue.clear()
        if (hypot(x - originX, y - originY) > petW * 1.2f) keepAway()     // переставили — на старое место не бежит
        view.purr = 0f
        if (view.cartoon && habit(Habit.TOSS) && shakeHard <= 1.0f && hypot(carryVX, carryVY) > petW * 5f) {      // отпустили на взмахе — полетел
            log("бросили: ${carryVX.toInt()},${carryVY.toInt()}"); view.stretch = 0f; view.targetTilt = 0f; view.lift = 0f; affection += 0.005f; boredom = (boredom - 0.2f).coerceAtLeast(0f)
            climbOrGag(null, floatArrayOf(carryVX, carryVY)); return
        }
        if (view.rigged && shakeHard > 1.0f) {
            life?.shaken(wall())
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
            affection -= 0.02f; life?.shaken(wall())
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
        if (ball != null) { takeBall(); queue += bounce(0.16f, 500); queue += settle(); return }   // ещё раз дважды — убрать клубок
        if (makeBall != null) {
            queue += bounce(0.18f, 520)
            queue += Step(0, onStart = { giveBall() })
            return
        }
        queue += bounce(0.24f, 650)
        queue += flipTurn(); queue += flipTurn()
        queue += wagBurst(1200, 18f)
        queue += settle()
    }
}
