import com.teamcargo.pomogayka.rig.*
import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.*
import kotlin.math.*
import kotlin.random.Random

/**
 * Помогайка для компьютера: лисёнок, котик или собачка живёт поверх всех окон.
 * Живёт сам по себе: играет, дремлет, копает, обходит экран; иногда бежит за курсором, подходит посмотреть, что ты печатаешь. Мурчит, если водить курсором по нему,
 * его можно взять мышкой (покачать — мурлычет, сильно потрясти — кружится голова и обморок),
 * двойной щелчок — клубок. Сам находит занятия: смотрит в экран спиной к тебе, валяется, ловит бабочку, крутится за хвостом.
 * Если его переставить, 5–10 секунд не лезет к курсору. Правая кнопка — меню: погладить, питомец, окрас, клубок, сон, выход.
 */
/** Размер окна лисёнка; меняется в настройках, остальное считается от него. */
var W = 220
val S get() = W / 400f * DrawnFox.SCALE   // пикселей в единице рига
val PAD get() = W / 4                     // запас над головой: прыжки, вылетевшие глаза, карандаш
val H get() = W + PAD
val GROUND get() = PAD + W * 0.90f        // где в окне земля
val BODY get() = W * 0.36f                // середина тела над землёй
val PETS = listOf("fox" to "Лисёнок", "cat" to "Котик", "dog" to "Собачка")
/** Который час и где мышь. Отдельно — чтобы проверка могла прожить часы за минуту (Soak.kt). */
var nowMs: () -> Long = { System.currentTimeMillis() }
var mouseAt: () -> Point? = { MouseInfo.getPointerInfo()?.location }
var LOG = false      // --log: печатать, чем занят
val prefs: Preferences = Preferences.userRoot().node("pomogayka")

private var boundsNow: Rectangle? = null; private var boundsAt = 0L
/** Где можно гулять. Спрашивать у системы десятки раз за кадр дорого, а меняется это редко — раз в секунду хватает. */
fun screenBounds(): Rectangle {
    boundsNow?.let { if (System.nanoTime() - boundsAt < 1_000_000_000L) return it }
    return askBounds().also { boundsNow = it; boundsAt = System.nanoTime() }
}
private fun askBounds(): Rectangle {
    val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
    // рабочая область основного экрана (без панели задач) + все остальные экраны
    var r = ge.maximumWindowBounds
    for (d in ge.screenDevices) if (d != ge.defaultScreenDevice) r = r.union(d.defaultConfiguration.bounds)
    return r
}

/** Сдвинуть окно, только если место правда другое. */
fun Window.moveTo(nx: Int, ny: Int) { if (x != nx || y != ny) setLocation(nx, ny) }

/**
 * Точные часы. Windows будит программы раз в 15,6 мс, и таймер на 16 мс срабатывает то вовремя, то через 31 — питомец идёт рывками.
 * Пока какой-то поток Java спит «некруглое» время, Windows держит точность в 1 мс. Питомец спит или убран — точность не нужна.
 */
object FineClock {
    @Volatile var on = true
    private val thread by lazy { Thread { while (true) try { Thread.sleep(if (on) 1003L else 1000L) } catch (_: InterruptedException) {} }.apply { isDaemon = true; name = "fine-clock"; start() } }
    fun start() { if (System.getProperty("os.name").startsWith("Windows")) thread }
}
/** Сколько раз в секунду на самом деле срабатывает таймер кадров — без точных часов и с ними. */
fun paceTest() {
    fun run(name: String) { val gaps = ArrayList<Long>(); var last = 0L; val t = Timer(16) { val n = System.nanoTime(); if (last != 0L) gaps += n - last; last = n }; t.start(); Thread.sleep(4_000); t.stop(); Thread.sleep(200)
        val g = gaps.sorted(); println("%s: %.0f кадров в секунду, обычный промежуток %.1f мс, дольше 25 мс — %d%%".format(name, 1e9 * g.size / g.sum(), g[g.size / 2] / 1e6, 100 * g.count { it > 25_000_000 } / g.size)) }
    run("как было"); FineClock.start(); Thread.sleep(1_100); run("точные часы")
}

fun transparentWindow(w: Int, h: Int): JWindow = JWindow().apply {
    type = Window.Type.UTILITY
    background = Color(0, 0, 0, 0)
    isAlwaysOnTop = true
    setSize(w, h)
    focusableWindowState = false
}

// =====================================================================
// Клубок
// =====================================================================
class Ball(startX: Float, startY: Float, private val onGone: () -> Unit) : Toy {
    val size = 48
    var x = startX - size / 2f; var y = startY - size / 2f
    var vx = 0f; var vy = 0f
    var squash = 0f
    private val art = YarnArt()
    private val sheet = Sheet(); private val beat = Beat()
    override var held = false
    override var gone = false; private set
    /** Когда бросили мышкой — «принеси». */
    var flungAt = 0L; private set
    private var inTeeth = false
    override fun carry(x: Float, y: Float) { inTeeth = true; vx = 0f; vy = 0f; this.x = x - size / 2f; this.y = y - size / 2f; place() }
    override fun drop() { if (inTeeth) { inTeeth = false; squash = 0.8f; vy = 60f; lastTouch = nowMs() } }
    var lastTouch = nowMs()
    override val cx get() = x + size / 2f
    override val cy get() = y + size / 2f
    val bottom get() = y + size
    override val moving get() = held || hypot(vx, vy) > 40f
    private val trail = ArrayDeque<FloatArray>()
    private var downAt = 0L; private var downP = Point()
    val win = transparentWindow(size, size)
    private val panel = object : JPanel() {
        init { isOpaque = true }
        override fun paintComponent(g0: Graphics) = sheet.paint(g0 as Graphics2D, width, height) { g ->
            g.scale(this@Ball.size / 100.0, this@Ball.size / 100.0); art.draw(sheet.canvas, squash)
        }
    }
    init {
        win.contentPane = panel
        val ma = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isRightMouseButton(e)) { remove(); return }
                held = true; inTeeth = false; vx = 0f; vy = 0f; downAt = nowMs(); downP = e.locationOnScreen
                trail.clear(); trail.addLast(floatArrayOf(0f, e.xOnScreen.toFloat(), e.yOnScreen.toFloat()))
                lastTouch = downAt
            }
            override fun mouseDragged(e: MouseEvent) {
                val now = nowMs()
                val ox = x; val oy = y
                x = e.xOnScreen - size / 2f; y = e.yOnScreen - size / 2f
                art.roll((x - ox) / (size * 0.38f), (y - oy) / (size * 0.38f), 0f)
                trail.addLast(floatArrayOf((now - downAt).toFloat(), e.xOnScreen.toFloat(), e.yOnScreen.toFloat()))
                while (trail.size > 2 && (now - downAt) - trail.first()[0] > 120) trail.removeFirst()
                lastTouch = now; place()
            }
            override fun mouseReleased(e: MouseEvent) {
                if (!held) return
                held = false
                val now = nowMs()
                val f = trail.first()
                val dt = (((now - downAt) - f[0]) / 1000f).coerceAtLeast(0.016f)
                vx = ((e.xOnScreen - f[1]) / dt).coerceIn(-4000f, 4000f); vy = ((e.yOnScreen - f[2]) / dt).coerceIn(-4000f, 4000f)
                if (e.locationOnScreen.distance(downP) < 6) kick((if (Random.nextBoolean()) 1 else -1) * 320f, -60f) else flungAt = now
                lastTouch = now
            }
        }
        panel.addMouseListener(ma); panel.addMouseMotionListener(ma)
        place(); win.isVisible = true
    }
    fun kick(dvx: Float, dvy: Float) { vx += dvx; vy += dvy; squash = 1f; lastTouch = nowMs() }
    fun remove() { gone = true; win.dispose(); onGone() }
    fun update(dt: Float) {
        if (!held && !inTeeth) {
            val fr = exp(-1.6f * dt); vx *= fr; vy *= fr
            if (hypot(vx, vy) < 8f) { vx = 0f; vy = 0f }
            x += vx * dt; y += vy * dt
            val b = screenBounds()
            if (x < b.x) { x = b.x.toFloat(); vx = abs(vx) * 0.6f; squash = 0.7f }
            if (x > b.maxX - size) { x = (b.maxX - size).toFloat(); vx = -abs(vx) * 0.6f; squash = 0.7f }
            if (y < b.y) { y = b.y.toFloat(); vy = abs(vy) * 0.6f; squash = 0.7f }
            if (y > b.maxY - size) { y = (b.maxY - size).toFloat(); vy = -abs(vy) * 0.6f; squash = 0.7f }
            place()
        }
        if (held || inTeeth) art.roll(0f, 0f, dt) else art.roll(vx * dt / (size * 0.38f), vy * dt / (size * 0.38f), dt)
        squash *= exp(-10f * dt)
        if (beat.due(if (held || inTeeth || vx != 0f || vy != 0f || squash > 0.02f) 0 else 90)) panel.repaint()
    }
    private fun place() { win.moveTo(x.roundToInt(), y.roundToInt()) }
}

// =====================================================================
// Корзинка: появляется, когда питомца взяли; отпусти над ней — он уснёт и пропадёт
// =====================================================================
class BasketBox {
    private val sheet = Sheet()
    var x = 0f; var y = 0f            // точка на земле под серединой
    var hot = false
    private var k = 0f; private var v = 0f; private var h = 0f; private var t = 0f; private var want = 0f
    val shown get() = want > 0f; private var rested = false
    private val win = transparentWindow(W, H)
    fun resize() { win.setSize(W, H); rested = false }
    private val panel = object : JPanel() {
        init { isOpaque = true }
        override fun paintComponent(g0: Graphics) = sheet.paint(g0 as Graphics2D, width, height) { g ->
            g.translate(W / 2.0, GROUND.toDouble()); g.scale(S.toDouble(), S.toDouble()); g.translate(-200.0, -392.0); Basket.empty(sheet.canvas, k, h, t)
        }
    }
    init { win.contentPane = panel }
    /** Появиться; [now] — сразу целиком (питомец только что был внутри). */
    fun show(now: Boolean = false) { want = 1f; if (now) { k = 1f; v = 0f; h = 0f } }
    fun hide(now: Boolean = false) { want = 0f; hot = false; if (now) { k = 0f; v = 0f } }
    fun update(dt: Float, above: JWindow) {
        t += dt; v += ((want - k) * 260f - v * 19f) * dt; k = max(0f, k + v * dt); h += ((if (hot) 1f else 0f) - h) * min(1f, dt * 12f)
        val see = want > 0f || k > 0.03f
        if (see) win.moveTo((x - W / 2f).roundToInt(), (y - GROUND).roundToInt())
        if (see != win.isVisible) { win.isVisible = see; if (see) above.toFront() }
        // встала и никого не ждёт — больше не перерисовываем
        val still = want == 1f && !hot && h < 0.01f && abs(k - 1f) < 0.002f && abs(v) < 0.02f
        if (see && !(still && rested)) panel.repaint(); rested = still && see
    }
    val bounds: Rectangle? get() = if (win.isVisible) win.bounds else null
}

// =====================================================================
// Полоски экрана: края окон, панелей, кнопок
// =====================================================================
/**
 * Находит на экране длинные прямые границы, чтобы питомец мог по ним лазить.
 * Кусок экрана вокруг питомца смотрится в памяти и сразу забывается: не сохраняется и никуда не отправляется.
 */
object ScreenLines {
    /** macOS спрашивает разрешение на запись экрана — там включается вручную из меню. */
    var on: Boolean
        get() = prefs.getBoolean("lines", !System.getProperty("os.name").lowercase().contains("mac"))
        set(v) { prefs.putBoolean("lines", v); bars = emptyList(); version++ }
    @Volatile var bars: List<Bar> = emptyList(); private set
    @Volatile var version = 0; private set
    @Volatile private var busy = false
    private val robot by lazy { try { Robot() } catch (_: Exception) { null } }
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "lines").apply { isDaemon = true } }

    /** Посмотреть вокруг точки; [skip] — окна самого питомца и клубка. */
    fun look(cx: Int, cy: Int, skip: List<Rectangle>) {
        if (!on || busy) return
        busy = true
        worker.execute {
            try {
                val area = Rectangle(cx - 520, cy - 620, 1040, 1000).intersection(screenBounds())
                val img = if (area.isEmpty) null else robot?.createScreenCapture(area)
                if (img != null) {
                    val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
                    val found = ScreenFrame.fromPixels(px, img.width, img.height, (W * 0.6f).toInt(),
                        skip.map { intArrayOf(it.x - area.x, it.y - area.y, it.x - area.x + it.width, it.y - area.y + it.height) })
                    bars = found.map { if (it.vertical) Bar(true, it.at + area.x, it.from + area.y, it.to + area.y) else Bar(false, it.at + area.y, it.from + area.x, it.to + area.x) }
                    version++
                }
            } catch (_: Exception) {} finally { busy = false }
        }
    }
}

// =====================================================================
// Лисёнок
// =====================================================================
class Fox(val opt: Options = Options(PrefStore(prefs)), val mem: Memory = Memory(opt.store)) {
    private val sheet = Sheet()
    private val rig = DrawnFox().apply { val p = prefs.get("pet", "fox"); setPet(p, prefs.get(Coat.key(p), null)) }
    val pet get() = rig.pet
    init { W = (220 * opt.scale).roundToInt() }
    val win = transparentWindow(W, H)

    // положение: (fx, fy) — точка на земле между лапами, в координатах экрана
    private var fx: Float; private var fy: Float
    private var facing = 1f          // 1 — смотрит вправо
    private var vx = 0f; private var vy = 0f      // скорость, пикселей в секунду
    private var goalX = 0f; private var goalY = 0f; private var goalSpeed = 0f   // куда идёт (0 — стоит)
    private var stillFor = 9f                     // сколько секунд не идёт
    private var sleeping = false
    val asleep get() = sleeping
    val frame: Rectangle get() = win.bounds
    private var lastMouse = mouseAt() ?: Point()
    private var lastMouseMove = nowMs()
    private var lastAction = nowMs()
    private var nextIdle = 3f
    // скука копится, пока им не занимаются; силы тратятся и восстанавливаются во сне
    private var bored = 0.2f; private var energy = 1f
    private val company = Company(); private val diary = Diary(); private var ownMode = ""
    private fun habit(h: Habit) = opt.on(h)
    private fun isNight() = Clock.at(nowMs()).hour.let { it >= 23 || it < 7 }
    /** Когда последний раз трогали мышь или клавиши. */
    private var lastInput = nowMs(); private var inputSeen = 0
    private var wakeAt = 0L; private var napEnd = 0L; private var napByHand = false
    // курсор как добыча
    private var huntAfter = nowMs() + 12_000; private var dartNo = 0f; private var dartPath = 0f; private var followEnd = 0L
    private var actionLock = 0f      // секунды, пока идёт действие (не прыгать)

    // гладят курсором
    private var strokePath = 0f
    private var petTime = 0f

    // на руках
    private var carried = false
    private var grabDX = 0f; private var grabDY = 0f
    private var cvx = 0f; private var cvy = 0f
    private var shakeE = 0f; private var shakeHard = 0f; private var gentle = 0f
    private var swing = 0f; private var swingV = 0f

    var ball: Ball? = null
    private var ballPlays = 0
    private var ballBoredUntil = 0L
    private var batAt = -1f

    private val panel = object : JPanel() {
        init { isOpaque = true }
        override fun paintComponent(g0: Graphics) = sheet.paint(g0 as Graphics2D, width, height) { drawFox(it) }
    }

    private val hand: MouseAdapter by lazy { object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger) { showMenu(e); return }
                if (scene?.wantsTouch == true) { scene?.touch(); if (LOG) println("касание в сценке"); return }
                if (e.clickCount >= 2) { if (ball == null) throwBall() else removeBall(); return }
                startCarry(e.xOnScreen, e.yOnScreen)
            }
            override fun mouseReleased(e: MouseEvent) { if (e.isPopupTrigger) { showMenu(e); return }; if (carried) endCarry() }
    } }

    init {
        val b = screenBounds()
        fx = (b.maxX - 260).toFloat(); fy = (b.maxY - 20).toFloat()
        win.contentPane = panel
        panel.addMouseListener(hand); panel.addMouseMotionListener(hand)
    }

    fun setCoat(id: String) {
        prefs.put(Coat.key(pet), id)
        rig.setCoat(id)
        rig.impulse("hearts"); rig.impulse("shake")
    }

    fun setPet(id: String) {
        prefs.put("pet", id)
        rig.setPet(id, prefs.get(Coat.key(id), null))
        if (sleeping) wake()
        stopAct(); rig.expression = "happy"; rig.impulse("wave"); actionLock = 2.3f; apply()
    }

    // ---------- дополнения: всё выключено, пока не включат ----------
    val life = Life(opt, mem).also { l -> l.album.onNew = { s -> if (habit(Habit.TALK)) words.say("Новая наклейка: «${s.title}»!") } }
    private val words = Words()
    private var speaker: Speaker? = null; private var voice: Voice? = null; private var friendVoice: Voice? = null
    private var friend: Friend? = null; private var friendAt = 0L
    private var scene: Scene? = null; private var sceneAuto = false; private var sceneName = ""
    private var pending: Need? = null; private var pendingAt = 0L; private var pendingAuto = false
    private var secondAt = 0L; private var powerAt = 0L; private var wasHere = false; private var rub = 0f; private var petAt = 0L; private var fetched = 0L
    /** Таймер дозвонил, а питомец в корзинке. */
    var onTimer: () -> Unit = {}
    fun sayHello() { rig.impulse("voice") }
    /** Где гулять. Идёт видео — держится внизу, игра на весь экран — вверху: в середине мешал бы. */
    private fun area(): FloatArray { val b = screenBounds(); val top = b.y + W * 0.9f; val low = b.maxY.toFloat() - 5f; val m = att.mode(nowMs())
        return floatArrayOf(b.x + W * 0.5f, if (m == "video") max(top, low - W * 0.8f) else top, b.maxX.toFloat() - W * 0.5f, if (m == "game") min(low, top + W * 0.6f) else low) }

    /** Стать больше или меньше — сразу, не сходя с места. */
    fun setSize(id: String) {
        if (id == opt.size) return
        stopAct(); opt.size = id; W = (220 * opt.scale).roundToInt(); win.setSize(W, H); box.resize(); friend?.remove(); friend = null
        val a = area(); fx = fx.coerceIn(a[0], a[2]); fy = fy.coerceIn(a[1], a[3]); place(); rig.expression = "happy"; rig.impulse("shake"); apply()
    }
    fun rename(n: String) { val was = opt.name; opt.name = n; if (opt.name != was && opt.name != "" && !away) { words.say("Теперь я — ${opt.name}!"); if (nest == null && !carried && !rig.busy) rig.impulse("hearts") } }

    /** Настройки поменяли — применить сразу. */
    fun apply() {
        if (opt.on(Feature.SOUND)) { if (voice == null) { val sp = speaker ?: Speaker().also { speaker = it }; voice = Voice(sp::play); friendVoice = Voice { d, v -> sp.play(d, v * 0.8f) }; rig.noises.clear() } }
        else { voice = null; friendVoice = null }
        val who = opt.friend(pet)
        if (friend != null && (!opt.on(Feature.FRIEND) || friend?.buddy?.pet != who)) { friend?.remove(); friend = null }
        if (opt.on(Feature.FRIEND) && friend == null && !away && nest == null) {
            var coat = prefs.get(Coat.key(who), null); if (who == pet) coat = Coat.list(who).firstOrNull { it.id != Coat.of(who, coat).id }?.id ?: coat
            val b = screenBounds(); val a = area(); friend = Friend(who, coat, if (fx > b.centerX) b.x - W * 0.7f else b.maxX.toFloat() + W * 0.7f, fy.coerceIn(a[1], a[3]), { area() }, { p, far -> if (!away && nest == null && hypot(p.x - fx, p.y - fy + W * 0.36f) < far) hand else null }) { tell(it) }
            win.toFront(); if (LOG) println("друг пришёл: $who")
        }
        life.dress(rig, nowMs(), act == "own-read")
        friend?.let { it.buddy.rig.wear = if (opt.on(Feature.OUTFIT)) Outfit(neck = if (opt.neck == "bow") "scarf" else "bow") else Outfit() }
    }

    private fun everySecond(now: Long) {
        if (away) { if (opt.on(Feature.REMIND) && opt.lessonEnd in 1..now) { opt.lessonEnd = 0L; onTimer() }; return }
        val here = now - lastInput < 300_000 && nest == null
        val rest = sleeping || scene?.asleep == true
        energy = (energy + if (rest) 0.012f else if (act == "lounge" || act == "tv") 0.002f else -0.0015f).coerceIn(0.15f, 1f)
        bored = if (carried || rig.purr > 0f || act == "pet" || act == "climb") max(0f, bored - 0.12f) else (bored + 0.006f).coerceAtMost(1f)
        if (here && !wasHere) life.arrive(now)?.let { play(it) }
        wasHere = here; life.second(now, here); apply()
        val q = att.quiet(now); voice?.hush = q; friendVoice?.hush = q
        if (now - powerAt > 20_000 && opt.on(Feature.DEVICE)) { powerAt = now; Thread { Battery.read()?.let { (c, l) -> SwingUtilities.invokeLater { life.power(c, l) } } }.apply { isDaemon = true; start() } }
        // пора принести записку, порадоваться зарядке, обидеться
        if ((scene == null || sceneAuto) && !carried && nest == null && !rig.busy && climber == null) life.urgent(sleeping || scene?.asleep == true)?.let { play(it) }
    }

    /** Показать сценку; false — сейчас не до неё. */
    fun play(n: Need, auto: Boolean = false): Boolean {
        if (away || nest?.inside == true) { call(); return false }
        if (nest != null) return false
        if (carried || rig.busy) { if (!auto) { pending = n; pendingAuto = false; pendingAt = nowMs() + 400 }; return !auto }      // занят — просьбу не теряет
        if (n.kind == "fetch" && ball == null) throwBall()
        if (climber != null || nowMs() - climbEnd < 700) { stopAct(); pending = n; pendingAuto = auto; pendingAt = nowMs() + 750; return true }      // сначала слезает
        val a = area(); val b = screenBounds()
        val s: Scene? = when (n.kind) {
            "fetch" -> ball?.let { FetchScene(fx, fy, W.toFloat(), a, it, (b.centerX.toFloat() * 0.4f + fx * 0.6f), fy.coerceIn(a[1], a[3])) { floatArrayOf(fx + (rig.noseX - 200f) * S, fy + (rig.noseY - 392f) * S) } }
            "tag" -> friend?.let { TagScene(fx, fy, W.toFloat(), a, it.buddy) }
            "hunt" -> HuntScene(fx, fy, W.toFloat(), a, 7f + Random.nextFloat() * 7f) { if (nowMs() - lastMouseMove > 6_000) null else floatArrayOf(lastMouse.x.toFloat(), lastMouse.y.toFloat(), dartNo) }
            "peek" -> { val m = att.mode(nowMs()); val side = if (lastMouse.x > b.centerX) -1f else 1f
                PeekScene(fx, fy, W.toFloat(), a, (lastMouse.x + side * W * 0.7f).coerceIn(a[0], a[2]), if (m == "game") a[1] else if (m == "video") a[3] else (lastMouse.y + W * 0.4f).coerceIn(a[1], a[3]), m) }
            else -> { var spots = emptyList<FloatArray>()
                if (n.kind == "hide") { a[3] = b.maxY.toFloat(); val m = W * 0.6f; fun r(p: Float, q: Float) = p + Random.nextFloat() * max(0f, q - p)
                    spots = listOf(floatArrayOf(r(a[0] + m, a[2] - m), a[3], 0f), floatArrayOf(0f, r(b.y + b.height * 0.5f, a[3]), 1f), floatArrayOf(0f, r(b.y + b.height * 0.5f, a[3]), -1f)) +
                        ScreenLines.bars.filter { !it.vertical && it.at in a[1]..(a[3] - W * 0.4f) && it.to - it.from > W * 1.3f }.shuffled().take(4).map { floatArrayOf(r(it.from + m, it.to - m), it.at, 0f) } }
                life.scene(n, Place(fx, fy, W.toFloat(), a, spots), nowMs()) }
        }
        if (s == null) return false
        sleeping = false; startAct("scene", 1e9f); lastAct = n.kind; scene = s; sceneAuto = auto; sceneName = n.kind; rub = 0f; vx = 0f; vy = 0f
        if (LOG) println("сценка: ${n.kind}"); return true
    }

    private fun updateScene(s: Scene, dt: Float, mouse: Point, moved: Float) {
        s.update(dt); fx = s.x; fy = s.y; s.takeWords()?.let { if (!sceneAuto || habit(Habit.TALK)) words.say(it) }
        actT += dt; if (actT > 120f && !s.done) { if (LOG) println("сценка затянулась — хватит"); stopAct(); return }
        val over = win.bounds.contains(mouse)
        if (over && moved > 0f) { rub += moved; if (s.wantsTouch && s is BathScene && rub > 90f) { rub = 0f; s.touch() } } else rub = max(0f, rub - dt * 300f)
        if (s is SulkScene && rub > 420f) { stopAct(); life.petted(fraction()[0], fraction()[1]); rig.expression = "happy"; rig.impulse("hearts"); actionLock = 1.2f; return }      // погладили — простил
        rig.dress(s, S); rig.lookTarget = if (s.lookX.isNaN()) floatArrayOf(200f, 190f) else floatArrayOf(200f + (s.lookX - fx) / S, 392f + (s.lookY - fy) / S)
        stillFor = 1f; if (s.done) stopAct()
    }
    private fun dropScene() {
        val s = scene ?: return; scene = null; life.finished(s, nowMs())
        if (sceneName == "peek") company.looked(nowMs()); if (s is NapScene) energy = min(1f, energy + 0.4f)
        rig.sink = 0f; rig.mouth = ""; rig.dip = 0f; rig.blanket = false; rig.groove = 0f; rig.lift = 0f; rig.crouch = 0f; rig.stretch = 0f; rig.sleep = 0f; rig.lie = 0f; rig.shadow = 1f
        face(if (s.heading < 90f || s.heading > 270f) 1f else -1f); if (LOG) println("сценка кончилась${if (s.done) "" else " раньше времени"}")
    }
    private fun fraction(): FloatArray { val b = screenBounds(); return floatArrayOf((fx - b.x) / b.width, (fy - W * 0.35f - b.y) / b.height) }

    /** Что делает — для друга; и ответ на его затеи. */
    private fun tell(b: Buddy) {
        val m = b.mate; m.x = fx; m.y = fy; m.asleep = sleeping || scene?.asleep == true; m.moving = rig.speed > 5f; m.carried = carried; m.busy = scene != null || nest != null || ball != null || climber != null; m.watching = act.startsWith("own-")
        val i = b.takeInvite(); if (i == "" || pending != null || m.busy || m.asleep || m.carried || m.watching || rig.busy) return
        if (i == "tag") play(Need("tag"), true)
        else { stopAct(); face(b.x - fx); rig.expression = "surprised"; rig.impulse("startle"); actionLock = 1f; if (Random.nextFloat() < 0.6f) { pending = Need("tag"); pendingAuto = true; pendingAt = nowMs() + 900 } }
    }
    private fun live(dt: Float) { rig.update(dt); voice?.update(dt, rig) ?: rig.noises.clear(); friend?.let { it.update(dt); friendVoice?.update(dt, it.buddy.rig) ?: it.buddy.rig.noises.clear() }; words.update(fx, fy) }

    // ---------- корзинка: убрать и позвать ----------
    private val box = BasketBox()
    private var nest: NestShow? = null
    private var armed = false                 // уже отнесли от корзинки — можно в неё класть
    /** Убран: окна спрятаны, ничего не делает, ждёт, когда позовут. */
    var away = false; private set
    var onAway: () -> Unit = {}

    /** Корзинка у нижнего края, но не под самим питомцем. */
    private fun placeBox() {
        if (box.shown) return
        val b = screenBounds(); box.y = b.maxY.toFloat() - 16f
        val spots = listOf(0.5f, 0.72f, 0.28f).map { b.x + b.width * it }
        box.x = spots.firstOrNull { hypot(it - fx, box.y - fy) > W * 1.7f } ?: spots.maxBy { abs(it - fx) }
    }
    private val overBox get() = abs(fx - box.x) < W * 0.62f && abs(fy - box.y) < W * 0.75f

    /** В корзинку: запрыгивает, засыпает и через 15 секунд пропадает вместе с ней. */
    fun toBasket() {
        if (away || nest?.out == false) return
        if (carried) { carried = false; swing = 0f; rig.purr = 0f }
        sleeping = false; stopAct(); removeBall(); placeBox(); box.show(); roll = 0f; vx = 0f; vy = 0f
        rig.headTilt = 0f; rig.prop = ""
        friend?.buddy?.leave()
        nest = NestShow(false, fx, fy, box.x, box.y, W.toFloat()); life.album.add(Sticker.SLEEP); if (LOG) println("%tT  в корзинку".format(nowMs()))
    }

    /** Позвать: появляется корзинка, он просыпается и вылезает. */
    fun call() {
        if (nest?.out == true) return
        val inside = nest?.inside == true
        if (!away && !inside && nest != null) return
        if (!away && !inside && win.isVisible) { petHim(); return }
        val b = screenBounds()
        if (!inside) { box.hide(now = true); fx = b.maxX.toFloat() - 420f; box.x = fx.coerceAtLeast(b.x + W * 0.6f); box.y = b.maxY.toFloat() - 16f; rig.hideNow() }
        rig.away = 0f; rig.boxOn(true)
        val side = if (box.x > b.centerX) -1f else 1f
        nest = NestShow(true, box.x, box.y, box.x + side * W * 1.15f, box.y - 6f, W.toFloat(), if (inside) NestShow.POP else 0f)
        away = false; lastMouseMove = nowMs(); roll = 0f; fx = box.x; fy = box.y; place(); win.isVisible = true
        if (LOG) println("%tT  позвали".format(nowMs()))
    }

    /** Вытащили из корзинки: она стоит на месте, пока его держат. */
    private fun outOfBox() {
        val n = nest ?: return
        nest = null; rig.away = 0f; sleeping = false; rig.sleep = 0f; rig.lift = 0f; rig.crouch = 0f
        if (n.inside) { rig.boxOn(false); box.show(now = true) }
        armed = false
    }

    private fun updateNest(n: NestShow, dt: Float) {
        n.update(dt)
        fx = n.x; fy = n.y; rig.lift = n.lift * W / S; rig.crouch = n.crouch; rig.stretch = n.stretch; rig.expression = n.face
        rig.boxOn(n.inside); rig.away = if (n.gone) 1f else 0f
        if (n.alone) { if (!box.shown) box.show(now = true) } else if (box.shown) box.hide(now = true)
        n.takeImpulse()?.let { if (it == "thud") rig.boxThud() else if (it == "land") { rig.crouch = 1f; crouchRelease = 0.2f } else rig.impulse(it) }
        if (!n.done) return
        nest = null; rig.lift = 0f; rig.stretch = 0f; rig.crouch = 0f
        if (n.out) { box.hide(); face(n.x - box.x); rig.expression = "happy"; rig.impulse("wave"); actionLock = 2.3f; awayUntil = nowMs() + 4_000; friend?.remove(); friend = null }
        else { away = true; box.hide(now = true); win.isVisible = false; friend?.remove(); friend = null; words.update(-9999f, 0f); if (LOG) println("%tT  убран".format(nowMs())); onAway() }
    }

    // ---------- чем занят хозяин ----------
    val att = Attention()
    private val watcher = Watcher(att)
    val watches get() = watcher.works
    /** Показ без настоящего ввода (--demo): type, scroll, read, game или video. */
    var demo = ""
    /** Показ без настоящего звука (--hear music). */
    var hearing = ""
    val playing get() = scene != null || pending != null
    private var seenKeys = 0; private var seenScrolls = 0; private var seenPages = 0; private var stayUntil = 0L; private var nextMunch = 0f; private var follow = 0f
    private var cornerX = 0f; private var cornerY = 0f

    private fun pollOwner(now: Long) {
        watcher.mine = speaker?.usedAt ?: 0L
        if (hearing == "music") att.music(true, now)
        if (demo == "") { if (hearing == "") watcher.poll(now) }
        else { val f = (now / 16) % 1000; att.video(demo == "video", now); if (demo == "type" && f % 9 == 0L) att.key(now); if (demo == "scroll" && f % 100 == 0L) att.scroll(now); if (demo == "read" && now % 6_000 < 40) att.scroll(now); if (demo == "game") att.open("game", now) }
        val seen = att.keyCount * 7 + att.scrollCount; if (seen != inputSeen) { inputSeen = seen; lastInput = now }
        val m = if (habit(Habit.COMPANY)) att.mode(now) else ""; if (m == "") { ownMode = ""; return }
        if (act.startsWith("own-") || carried || sleeping || rig.busy || climber != null || ball?.held == true || act == "pet" || now < awayUntil || !company.wants(m, now)) return
        // свою затею бросает ради нового занятия хозяина, а не каждый раз
        if (scene != null && (!sceneAuto || m == ownMode || sceneName == "hunt" || sceneName == "peek")) return
        company.begin(m, now); life.album.company(m); ownMode = m; if (ownBall) removeBall()
        if (company.style == "peek" && now > stayUntil) { stopAct(); if (play(Need("peek"), true)) return }
        val b = screenBounds(); val right = fx > b.centerX
        if (now > stayUntil) { cornerX = if (right) b.maxX.toFloat() - W * 0.62f else b.x + W * 0.62f; cornerY = if (m == "game") b.y + W * 1.1f else b.maxY.toFloat() - 6f } else { cornerX = fx; cornerY = fy }
        seated = false; startAct("own-$m", 1e9f); seenKeys = att.keyCount; seenScrolls = att.scrollCount; seenPages = att.pageCount; nextMunch = 1.5f
    }

    /** Сидит в нижнем углу: печатает вместе с тобой, следит за лентой или смотрит видео с попкорном. */
    private fun updateOwn(now: Long) {
        val m = att.mode(now)
        if ("own-$m" != act) { val was = act; stopAct(); rig.expression = "happy"; if (was == "own-type") { rig.impulse("hearts"); actionLock = 1f }; return }
        // насиделся: потянулся и пошёл по своим делам, потом вернётся
        if (company.enough(now)) { stopAct(); rig.expression = "happy"; startAct("bow", 1.7f); leaving = true; return }
        if (hypot(cornerX - fx, cornerY - fy) > 12f && stillFor < 1.2f) { rig.expression = "curious"; rig.prop = ""; go(cornerX, cornerY, if (hypot(cornerX - fx, cornerY - fy) > 500f) 330f else 130f); stillFor = min(stillFor, 0.9f); return }
        if (stillFor < 0.4f) return
        if (!seated) { seated = true; company.arrived(now) }
        val b = screenBounds(); val side = if (fx > b.centerX) -1f else 1f; face(side)
        val mid = Point((fx + side * b.width * 0.35f).toInt(), (fy - b.height * 0.35f).toInt())
        val tick = actT >= actNext
        when (m) {
            "type" -> {
                rig.prop = "keys"; actA = 90f
                if (att.keyCount != seenKeys) { seenKeys = att.keyCount; rig.impulse("key") }
                val quiet = now - att.lastKey > 1_300; rig.expression = if (quiet) "curious" else "excited"
                gaze = if (quiet) null else Point(fx.toInt(), (fy + 40).toInt())
            }
            "scroll" -> {   // провожает ленту глазами, иногда сам смахивает лапкой
                actA = 90f - side * 48f; follow = max(0f, follow - 0.02f)
                if (att.scrollCount != seenScrolls) { seenScrolls = att.scrollCount; follow = 1f; rig.impulse(if (att.frantic(now)) "dizzy" else if (seenScrolls % 4 == 0) "bat" else "swipe") }
                gaze = Point(mid.x, (mid.y + b.height * 0.3f * (follow * 2f - 1f)).toInt())
                if (tick) { actNext = actT + 3f + Random.nextFloat() * 4f; rig.expression = listOf("curious", "happy", "neutral", "surprised").random(); if (Random.nextFloat() < 0.35f) rig.impulse("hearts") }
            }
            "read" -> {     // достал книжку: ты перелистнул — и он
                rig.prop = "book"; actA = 90f; gaze = Point(fx.toInt(), (fy + 30).toInt())
                if (att.pageCount != seenPages) { seenPages = att.pageCount; rig.impulse("page"); rig.expression = "curious"; actNext = actT + 4f }
                if (tick) { actNext = actT + 5f + Random.nextFloat() * 6f; rig.expression = listOf("curious", "happy", "surprised", "neutral").random(); if (Random.nextFloat() < 0.15f) rig.impulse("yawn") }
            }
            "game" -> {
                rig.prop = "pad"; actA = 90f; gaze = mid
                if (tick) { actNext = actT + 1.2f + Random.nextFloat() * 2.4f; rig.expression = listOf("excited", "excited", "surprised", "happy", "annoyed").random(); rig.impulse(listOf("key", "key", "key", "startle", "hearts").random()) }
            }
            else -> {       // спиной к тебе, рядом попкорн
                rig.prop = "popcorn"; actA = 270f + side * 52f
                if (att.scrollCount != seenScrolls) { seenScrolls = att.scrollCount; rig.impulse("swipe"); rig.expression = "curious"; actNext = actT + 2.5f }      // следующий ролик
                if (actT > nextMunch) { nextMunch = actT + 1.6f + Random.nextFloat() * 3f; rig.impulse("munch") }
                if (tick) { actNext = actT + 3f + Random.nextFloat() * 5f; val r = Random.nextFloat(); rig.headTurn = if (r < 0.2f) -side * 100f else 0f; rig.expression = if (r < 0.2f) "happy" else if (r < 0.35f) "surprised" else "neutral"
                    if (r in 0.2f..0.3f) rig.impulse("startle"); gaze = Point(mid.x + Random.nextInt(-200, 200), mid.y + Random.nextInt(-120, 120)) }
            }
        }
    }

    /** Погладить: появляется рука и гладит по голове. */
    fun petHim() { if (scene?.wantsTouch == true) { scene?.touch(); return }; if (away || nest?.inside == true) { call(); return }; if (carried || rig.busy || nest != null) return; startAct("pet", if (sleeping) 4.2f else 5f); remember() }
    private fun remember() { petAt = nowMs(); val f = fraction(); life.petted(f[0], f[1]) }

    fun removeBall() { ball?.remove(); ball = null; ownBall = false }
    /** Клубок достал сам, от скуки: поиграет и уберёт. */
    private var ownBall = false; private var ownBallUntil = 0L; private var ballRounds = 0; private var kickAt = 0L; private var kickDir = 1f

    // ---------- занятия: сам себя развлекает ----------
    private var act = ""; private var actT = 0f; private var actLen = 0f
    private var actA = 0f; private var actLie = false; private var actNext = 0f; private var lastAct = ""
    private var gaze: Point? = null
    private var awayUntil = 0L        // переставили — столько не лезет к курсору

    private fun startAct(name: String, len: Float) {
        if (LOG) println("%tT  %s".format(nowMs(), name))
        stopAct(); act = name; actT = 0f; actLen = len; actNext = 0f; lastAct = name
        actLie = Random.nextFloat() < 0.4f
        actA = when (name) { "tv" -> 270f + Random.nextFloat() * 28f - 14f; "lounge" -> 90f + Random.nextFloat() * 120f - 60f; "spin" -> if (Random.nextBoolean()) 1f else -1f; else -> Random.nextFloat() * 6f }
    }
    private var leaving = false; private var seated = false
    private fun stopAct() { dropScene(); if (act.startsWith("own-")) company.end(nowMs()); act = ""; rig.stopGag(); rig.prop = ""; rig.bow = 0f; rig.headTurn = 0f; rig.hand = 0f; rig.fly = null; rig.purr = 0f; rig.headTilt = 0f; gaze = null
        if (climber != null) { climber = null; rig.crouch = 0f; rig.stretch = 0f; rig.shadow = 1f; climbEnd = nowMs(); vx = 0f; vy = 0f; stillFor = 0.2f }
    }

    // ---------- лазает по полоскам ----------
    private var climber: Climber? = null
    private var roll = 0f; private var climbEnd = 0L; private var barsSeen = 0; private var lookAgain = 0f

    /** Мультяшный прикол, каждый раз другой. */
    fun prank(name: String = Gags.next(pet)) { if (away || nest != null) return; if (LOG) println("прикол: $name"); climb(name) }
    private var gag: String? = null; private var toss: FloatArray? = null; private var climbFrom = 0L

    fun climb(prank: String? = null) {
        if (away || nest != null || carried || rig.busy) return
        if (sleeping) { sleeping = false; lastMouseMove = nowMs() }
        startAct(if (prank == null) "climb" else "gag", 600f); gag = prank; toss = null; climbFrom = nowMs()
        ScreenLines.look(fx.toInt(), fy.toInt(), ownWindows())
    }
    private fun ownWindows() = listOfNotNull(win.bounds, ball?.win?.bounds, box.bounds, friend?.bounds)
    private fun allBars(): List<Bar> { val b = screenBounds(); return ScreenLines.bars + ScreenFrame.edges(b.x.toFloat(), b.y.toFloat(), b.maxX.toFloat(), b.maxY.toFloat()) }

    private fun updateClimb(dt: Float) {
        var c = climber
        if (c == null) {
            if (actT <= dt * 1.5f && gag == null && toss == null) rig.impulse("bulb")
            rig.expression = "curious"
            if (actT < (if (toss != null) 0f else if (gag == null) 0.7f else 0.15f)) return      // оглядывается, пока ищутся полоски
            val b = screenBounds(); barsSeen = ScreenLines.version; lookAgain = 0f
            c = Climber(fx, fy, W.toFloat(), allBars(), floatArrayOf(b.x + W * 0.5f, b.y + W * 0.9f, b.maxX.toFloat() - W * 0.5f, b.maxY.toFloat()),
                floatArrayOf(b.x.toFloat(), b.y.toFloat(), b.maxX.toFloat(), b.maxY.toFloat()), gag = gag, toss = toss,
                blocked = { px, py -> nowMs() < awayUntil && hypot(px - fromX, py - fromY) < W * 1.2f })
            climber = c
        }
        lookAgain += dt
        if (lookAgain > 0.9f && !c.air) { lookAgain = 0f; ScreenLines.look(fx.toInt(), fy.toInt(), ownWindows()) }
        if (barsSeen != ScreenLines.version) { barsSeen = ScreenLines.version; c.refresh(allBars()) }
        c.update(dt)
        fx = c.x; fy = c.y; roll = c.roll
        rig.expression = c.face; rig.crouch = c.crouch; rig.stretch = c.stretch; rig.shadow = if (c.air || abs(roll) > 20f) 0f else 1f
        gaze = if (c.lookX.isNaN()) null else Point(c.lookX.toInt(), c.lookY.toInt())
        c.takeImpulse()?.let { if (it != "land") rig.impulse(it) }
        if (c.done) { if (toss != null) { life.album.landed(c.bounces, c.onShelf); if (habit(Habit.TALK) && !words.shown && Random.nextFloat() < 0.3f) words.say(listOf("Ещё! Ещё!", "Ух, вот это полёт!", "Я лечу-у-у!").random()) } else if (gag != null) life.album.gag(gag!!) else if (nowMs() - climbFrom > 3_000) life.album.add(Sticker.CLIMB)
            if (c.heading != 90f) face(if (c.heading < 90f || c.heading > 270f) 1f else -1f); actT = actLen }
    }

    private val calm = setOf("tv", "lounge", "groom", "nap", "edge", "bow")
    private fun pickAct() {
        val now = nowMs(); val mode = att.mode(now); val hush = mode == "video" || mode == "game"; val night = isNight()
        val ideas = life.ideas(now, bored) + (if (att.musicOn(now)) listOf("dance" to 2.5f) else emptyList()) + Whims.list(pet, bored, energy, night).map { if (it.first == "nap" && (hush || now - lastInput < 30_000)) it.first to it.second * (if (hush) 0.25f else 0.45f) else it }      // хозяин рядом и занят — спать не так хочется
        val more = ideas.map { it.first }
        val all = (listOf("tv" to 0.45f, "lounge" to (if (pet == "cat") 0.6f else 0.35f), "spin" to (if (pet == "dog") 0.4f else 0.25f), "bow" to 0.2f, "fly" to 0.4f, "climb" to (if (!habit(Habit.CLIMB)) 0f else (if (!ScreenLines.on) 0.2f else if (pet == "cat") 0.9f else 0.6f) * (0.5f + bored)), "stroll" to 0.6f, "gag" to 0.4f, "wave" to 0.15f, "groom" to 0.35f,
            "ball" to (if (ball == null && mode == "" && !night) (0.08f + 0.5f * bored) * energy else 0f)) + ideas)
            .filter { !hush || it.first in calm }.map { it.first to it.second * diary.taste(it.first) }.filter { it.second > 0f }
        if (all.isEmpty()) return
        var r = Random.nextFloat() * all.sumOf { it.second.toDouble() }.toFloat()
        val name = (all.firstOrNull { r -= it.second; r <= 0f } ?: all.last()).first; diary.add(name)
        when (val a = name) {
            "ball" -> { throwBall(); ownBall = true; ownBallUntil = now + Random.nextLong(28_000, 50_000) }
            in more -> if (!play(Need(a), auto = true)) lastAct = a
            "tv" -> startAct(a, 9f + Random.nextFloat() * 9f)
            "lounge" -> startAct(a, 7f + Random.nextFloat() * 9f)
            "spin" -> startAct(a, 0.85f * Random.nextInt(2, 4))
            "bow" -> startAct(a, 1.7f)
            "climb" -> climb()
            "gag" -> prank()
            "fly" -> startAct(a, 4.5f + Random.nextFloat() * 3f)
            "stroll" -> stroll()
            else -> { lastAct = a; rig.expression = "happy"; rig.impulse(a); actionLock = if (a == "wave") 2.3f else 4.2f }
        }
    }
    private var strollX = 0f; private var strollY = 0f
    private fun stroll() { startAct("stroll", 12f); val a = area(); fun near(v: Float, d: Float, lo: Float, hi: Float) = (v + (Random.nextFloat() * 2f - 1f) * d).coerceIn(lo, hi)
        strollX = near(fx, 620f, a[0], a[2]); strollY = near(fy, 260f, a[1], a[3]) }

    private fun updateAct(dt: Float) {
        actT += dt; val u = actT / actLen
        if (u >= 1f) { stopAct(); rig.expression = "neutral"; if (leaving) { leaving = false; stroll() }; return }
        val tick = actT >= actNext
        when (act) {
            "pet" -> { rig.hand = if (u < 0.9f) 1f else 0f; rig.purr = if (u in 0.1f..0.95f) 1f else 0f; rig.expression = "content"; rig.headTilt = 6f * sin(actT * 3.1f) }
            "tv" -> {
                val glance = u in 0.45f..0.58f
                rig.headTurn = if (glance) (if (actA > 270f) 105f else -105f) else 0f
                rig.expression = if (glance) "happy" else "neutral"
                if (tick) { actNext = actT + 1.8f + Random.nextFloat() * 2f; gaze = Point((fx + (Random.nextFloat() * 2 - 1) * 300).toInt(), (fy - 100 - Random.nextFloat() * 350).toInt()); if (Random.nextFloat() < 0.3f) rig.impulse("listenL") }
            }
            "lounge" -> if (tick) { actNext = actT + 1.6f + Random.nextFloat() * 2.2f; rig.expression = if (Random.nextFloat() < 0.35f) "content" else "neutral"; gaze = Point((fx + (Random.nextFloat() * 2 - 1) * 400).toInt(), (fy - Random.nextFloat() * 300).toInt()) }
            "climb", "gag" -> { updateClimb(dt); if (actT > 45f) climber?.enough() }
            "own-type", "own-scroll", "own-video", "own-read", "own-game", "own-call" -> updateOwn(nowMs())
            "bow" -> { rig.bow = 1f; rig.expression = "content" }
            "spin" -> { rig.expression = "excited"; rig.speed = 190f }
            "fly" -> {
                val off = (1f - min(1f, u / 0.12f)) + max(0f, (u - 0.88f) / 0.12f)
                val bx = 200f + 105f * sin(actT * 1.5f + actA) + off * 260f; val by = 392f - (245f + 45f * sin(actT * 2.3f) + off * 90f)
                rig.fly = floatArrayOf(bx, by); gaze = Point((fx + (bx - 200f) * S).toInt(), (fy + (by - 392f) * S).toInt())
                rig.expression = "curious"
                if (tick) { actNext = actT + 1f + Random.nextFloat() * 1.2f; if (u in 0.2f..0.85f) rig.impulse("bat") }
            }
            "stroll" -> { rig.expression = "curious"; if (hypot(strollX - fx, strollY - fy) < 14f) actT = actLen else go(strollX, strollY, 115f) }
        }
    }

    var onSettings: () -> Unit = {}
    /** Включён: на экране или вылезает из корзинки. */
    val on get() = !away && nest?.out != false
    /** Включить или выключить — в любой момент, даже если он как раз забирается в корзинку. */
    fun power(want: Boolean) { if (want == on) return; if (want) call() else toBasket() }
    private fun showMenu(e: MouseEvent) {
        val m = JPopupMenu()
        val coats = JMenu("Окрас")
        for (c in Coat.list(pet)) coats.add(JMenuItem(c.title).apply { addActionListener { setCoat(c.id) } })
        m.add(JMenuItem("Погладить").apply { addActionListener { petHim() } }, 0)
        val pets = JMenu("Питомец")
        for ((id, t) in PETS) pets.add(JMenuItem(t).apply { addActionListener { setPet(id) } })
        m.add(pets); m.add(coats)
        m.add(JMenuItem(if (ball == null) "Дать клубок" else "Убрать клубок").apply { addActionListener { if (ball == null) throwBall() else removeBall() } })
        m.add(JMenuItem("Выключить (в корзинку)").apply { addActionListener { toBasket() } })
        m.add(JMenuItem("Настройки…").apply { addActionListener { onSettings() } })
        m.add(JMenuItem("Прикол").apply { addActionListener { prank() } })
        m.add(JMenuItem("Полазить").apply { addActionListener { climb() } })
        m.add(JCheckBoxMenuItem("Видит окна и лазает по ним", ScreenLines.on).apply { addActionListener { ScreenLines.on = isSelected } })
        m.add(JMenuItem(if (sleeping) "Разбудить" else "Уложить спать").apply { addActionListener { if (sleeping) wake() else sleep(true) } })
        m.addSeparator()
        m.add(JMenuItem(if (Guard.hotkey) "Закрыть совсем (Ctrl+Alt+P)" else "Закрыть совсем").apply { addActionListener { Guard.exit() } })
        m.show(e.component, e.x, e.y)
    }

    fun throwBall() {
        if (away || nest != null) return
        stopAct()
        if (sleeping) wake()
        val b = ball
        if (b != null) { b.kick(facing * 600f, (Random.nextFloat() - 0.5f) * 300f); return }
        ball = Ball(fx + facing * 90f, fy - 30f) { ball = null }.also { it.kick(facing * 650f, (Random.nextFloat() - 0.5f) * 300f) }
        ballPlays = 0; ballBoredUntil = 0L; ballRounds = 0; ownBall = false; life.album.add(Sticker.BALL)
        rig.expression = "excited"
    }

    /** Спит недолго и сам просыпается; уложил хозяин — спит подольше и от мышки не вскакивает. */
    private fun sleep(byHand: Boolean = false) { stopAct(); sleeping = true; wakeAt = 0L; napByHand = byHand; napEnd = nowMs() + if (byHand) Random.nextLong(240_000, 420_000) else if (isNight()) Random.nextLong(100_000, 220_000) else Random.nextLong(45_000, 95_000) }
    private fun wake() {
        if (!sleeping) return
        sleeping = false; wakeAt = 0L; energy = 1f; restUntil = nowMs() + Random.nextLong(100_000, 220_000)
        rig.expression = "sleepy"; rig.impulse("yawn"); actionLock = 2.4f
    }

    private fun startCarry(sx: Int, sy: Int) {
        if (nest?.landed == false) return
        val fromNest = nest?.inside == true; if (nest != null) outOfBox()
        if (sleeping) wake()
        stopAct(); fromX = fx; fromY = fy
        carried = true; goalSpeed = 0f; vx = 0f; vy = 0f
        grabDX = sx - fx; grabDY = sy - fy
        cvx = 0f; cvy = 0f; shakeE = 0f; shakeHard = 0f; gentle = 0f; swing = 0f; swingV = 0f
        rig.expression = "surprised"; rig.impulse("startle"); carryAt = nowMs()
        if (!fromNest) armed = true
    }

    private var carryAt = 0L

    private fun endCarry() {
        if (box.shown && armed && overBox) { toBasket(); return }
        box.hide()
        if (act.startsWith("own-") || att.mode(nowMs()) != "") stayUntil = nowMs() + 180_000   // посадили сюда — отсюда и смотрит
        carried = false; rig.stretch = 0f; rig.headTilt = 0f; stillFor = 0.1f; rig.purr = 0f; swing = 0f
        lastAction = nowMs()
        // переставили — понял: 5–10 секунд к курсору не лезет, занимается своим
        if (hypot(fx - fromX, fy - fromY) > 40f) { awayUntil = lastAction + Random.nextLong(5_000, 10_000); following = false }
        if (shakeHard > 1.0f) { life.shaken(lastAction); rig.impulse("faint"); rig.expression = "neutral"; actionLock = 5f; return }
        if (habit(Habit.TOSS) && hypot(cvx, cvy) > W * 5f) {      // отпустили на взмахе — полетел
            if (LOG) println("бросили: %.0f %.0f".format(cvx, cvy)); climb("toss"); gag = null; toss = floatArrayOf(cvx, cvy); return
        }
        rig.crouch = 1f; crouchRelease = 0.25f
        rig.expression = "neutral"; rig.impulse("shake"); actionLock = 1.0f
    }
    private var crouchRelease = -1f
    private var fromX = 0f; private var fromY = 0f

    /** Идти к точке; вызывается каждый кадр, пока нужно идти. */
    private fun go(tx: Float, ty: Float, pxPerSec: Float) { goalX = tx; goalY = ty; goalSpeed = pxPerSec }

    private fun face(dir: Float) { facing = if (dir >= 0) 1f else -1f }

    /** Чем занят — для проверки: сидит без дела тоже занятие. */
    fun doing() = if (carried) "на руках" else if (nest != null) "корзинка" else if (sleeping) "спит" else if (scene != null) sceneName else if (act != "") act else if (following) "за курсором" else if (ball != null && nowMs() > ballBoredUntil) "клубок" else "сидит"
    /** Другой питомец без записи в настройки и уборка окон — тоже для проверки. */
    fun show(id: String) { rig.setPet(id, null) }
    fun gone() { stopAct(); removeBall(); friend?.remove(); win.dispose() }
    /** Для журнала: где питомец, где корзинка и чем занят. */
    fun where() = "где %.0f %.0f корзинка %.0f %.0f %s".format(fx, fy, box.x, box.y, if (away) "убран" else if (nest != null) (if (nest!!.out) "вылезает" else "в корзинке") else if (carried) "на руках" else if (box.shown) "корзинка стоит" else act)
    fun update(dt: Float) {
        val now = nowMs()
        val mouse = mouseAt() ?: lastMouse
        val mdx = (mouse.x - lastMouse.x).toFloat(); val mdy = (mouse.y - lastMouse.y).toFloat()
        val moved = hypot(mdx, mdy)
        if (moved > 0.5f) { lastMouseMove = now; lastInput = now; dartPath += moved; if (dartPath > W * 0.8f) { dartPath = 0f; dartNo += 1f } }
        ball?.let { b -> if (b.held) { ownBall = false; ballRounds = 0; ballBoredUntil = 0L } else if (ownBall && now > ownBallUntil && !b.moving) removeBall()
            if (kickAt in 1..now) { kickAt = 0L; if (ball === b && !b.held) b.kick(kickDir * (380f + Random.nextFloat() * 620f), (Random.nextFloat() - 0.5f) * 500f) } }
        lastMouse = mouse
        actionLock -= dt
        if (now - secondAt >= 1000) { secondAt = now; everySecond(now) }
        rig.hang = if (carried) 1f else 0f      // висит за шкирку, только пока его держат
        if (away) return
        ball?.update(dt); box.update(dt, win)
        nest?.let { n -> updateNest(n, dt); if (away) return
            val s = nest; rig.sleep = if (s?.sleep == true) 1f else 0f; rig.lie = rig.sleep; rig.sit = if (s != null && s.landed && s.lift < 0.01f && rig.lie == 0f) 1f else 0f; rig.speed = 0f; stillFor = 0.1f
            rig.heading = 90f; rig.wag = 0.6f; rig.wagHz = 1.2f; rig.shadow = 1f
            rig.lookTarget = if (s?.toUser == true) floatArrayOf(200f, 190f) else floatArrayOf(200f + (mouse.x - fx) / S, 392f + (mouse.y - fy) / S)
            if (crouchRelease >= 0f) { crouchRelease -= dt; if (crouchRelease < 0f) rig.crouch = 0f }
            live(dt); place(); show(); return }
        pending?.let { if (now >= pendingAt) { pending = null; play(it, pendingAuto) } }
        pollOwner(now)
        rig.phones = att.musicOn(now) && !sleeping
        scene?.let { s -> updateScene(s, dt, mouse, moved); if (scene != null) { roll *= exp(-11f * dt); live(dt); place(); show(); return } }

        goalSpeed = 0f
        if (carried) updateCarry(mouse, dt)
        else if (sleeping) {
            // хозяин вернулся — услышал и через секунду-другую проснулся
            if (wakeAt == 0L && !napByHand && now - lastInput < 1_000 && napEnd - now > 5_000) { wakeAt = now + Random.nextLong(1_200, 4_500); rig.impulse("flick") }
            if (now > napEnd || wakeAt in 1..now || now - lastMouseMove < 300 && hypot(mouse.x - fx, mouse.y - (fy - 100)) < 160 && moved > 25) wake()
        } else {
            if (act != "" && act != "pet" && act != "gag" && !act.startsWith("own-") && (moved > 40f && hypot(mouse.x - fx, mouse.y - fy) < 90f || ball?.moving == true && now > ballBoredUntil)) stopAct()   // отвлекли
            if (act != "") updateAct(dt) else if (actionLock <= 0f && !rig.busy) think(mouse, moved, now, dt)
        }
        if (sleeping && act == "pet") updateAct(dt)
        if (climber == null) {
            if (!carried) walk(dt)
            roll = if (abs(roll) < 0.5f) 0f else roll * exp(-11f * dt)
            if (!carried && now - climbEnd < 900) {   // слез со стенки у края — отходит туда, где помещается целиком
                val b0 = screenBounds(); val k = 1f - exp(-12f * dt)
                fx += (fx.coerceIn(b0.x + W * 0.5f, b0.maxX.toFloat() - W * 0.5f) - fx) * k; fy += (fy.coerceIn(b0.y + W * 0.9f, b0.maxY.toFloat()) - fy) * k
            }
        }
        if (act == "spin") rig.speed = 190f
        if (crouchRelease >= 0f) { crouchRelease -= dt; if (crouchRelease < 0f) rig.crouch = 0f }

        // взгляд — на клубок или на курсор
        val b = ball
        val lookAt = gaze ?: if (b != null && !carried) Point(b.cx.toInt(), b.cy.toInt()) else mouse
        rig.lookTarget = if (sleeping) null else floatArrayOf(200f + (lookAt.x - fx) / S, 392f + (lookAt.y - fy) / S)
        val still = stillFor > 0.45f && !carried
        rig.sleep = if (sleeping) 1f else 0f
        rig.lie = if (sleeping || (still && (act == "lounge" || act == "tv" && actLie))) 1f else 0f
        rig.sit = if (still && rig.lie == 0f && act != "bow" && act != "spin") 1f else 0f
        if (stillFor > 0f) rig.heading = when {
            carried || rig.purr > 0f || act == "fly" -> 90f
            act == "tv" || act == "lounge" || act.startsWith("own-") && stillFor > 0.4f -> actA
            act == "bow" -> if (facing > 0) 25f else 155f
            act == "spin" -> ((90f + actA * 423f * actT) % 360f + 360f) % 360f
            else -> 90f - facing * 30f   // сидит вполоборота
        }
        climber?.let { c -> rig.heading = c.heading; rig.speed = c.speed / S; rig.sit = if (c.pose == "sit") 1f else 0f; rig.lie = if (c.pose == "lie") 1f else 0f; stillFor = 0.2f }
        val excited = rig.expression == "excited" || rig.expression == "happy"
        rig.wag = if (excited) 1f else 0.35f; rig.wagHz = if (excited) 2.2f else 0.7f
        rig.groove = if (rig.phones && rig.sit > 0f && act != "own-type" && act != "own-game") 1f else 0f
        live(dt)
        place()
        show()
    }
    private val beat = Beat(); private var stirred = 0L
    /** Спокойно сидит — 30 кадров в секунду, спит — 15: глаз разницы не видит, а компьютеру легче. Любое движение — снова 60. */
    private fun show() {
        val now = nowMs(); val s = scene
        if (rig.lively || rig.speed > 1f || carried || climber != null || rig.purr > 0f || rig.hand > 0f || rig.fly != null || rig.lift > 0f || abs(roll) >= 0.5f || (s != null && !s.asleep) || lastX != win.x || lastY != win.y) { stirred = now; lastX = win.x; lastY = win.y }
        if (beat.due(if (now - stirred < 700) 0 else if (rig.sleep > 0.5f) 60 else 28)) panel.repaint()
    }
    private var lastX = 0; private var lastY = 0

    /** Шагает к цели с разгоном и торможением; тело разворачивается по ходу — боком, к зрителю или спиной. */
    private fun walk(dt: Float) {
        val dx = goalX - fx; val dy = goalY - fy; val d = hypot(dx, dy)
        val want = if (goalSpeed > 0f && d > 3f) min(goalSpeed, d * 4f + 30f) else 0f
        val k = 1f - exp(-7f * dt)
        vx += ((if (want > 0f) dx / d * want else 0f) - vx) * k
        vy += ((if (want > 0f) dy / d * want else 0f) - vy) * k
        fx += vx * dt; fy += vy * dt
        val v = hypot(vx, vy)
        if (v > 22f) {
            stillFor = 0f
            rig.speed = v / S
            rig.heading = (Math.toDegrees(atan2(vy, vx).toDouble()).toFloat() + 360f) % 360f
            if (abs(vx) > 15f) facing = sign(vx)
        } else { stillFor += dt; rig.speed = 0f }
    }

    private fun think(mouse: Point, moved: Float, now: Long, dt: Float) {
        // гладят курсором: водят мышкой туда-сюда по лисёнку
        val over = mouse.x in win.x..(win.x + W) && mouse.y in (win.y + PAD + W / 5)..(win.y + H)
        if (over && moved > 0f) { strokePath += moved } else strokePath = max(0f, strokePath - dt * 300f)
        if (over && strokePath > 260f) petTime += dt else petTime = max(0f, petTime - dt * 2f)
        rig.purr = if (petTime > 0.4f) 1f else 0f
        if (rig.purr > 0f) { if (now - petAt > 6_000) remember(); rig.expression = "content"; if (Random.nextFloat() < dt * 1.6f) rig.impulse(if (Random.nextBoolean()) "stepL" else "stepR"); lastAction = now; return }

        // клубок важнее курсора
        val b = ball
        if (b != null && !b.held && now > ballBoredUntil && now - b.lastTouch < 90_000) { if (opt.on(Feature.GAMES) && b.flungAt != fetched && now - b.flungAt < 8_000) { fetched = b.flungAt; if (play(Need("fetch"))) return }; playBall(b, now, dt); return }

        // засыпает, если мышь долго не двигается
        if (now - lastInput > 90_000 && now > restUntil) { rig.expression = "sleepy"; if (now - max(lastInput + 90_000, restUntil) > 5_000) sleep(); return }
        // играл посреди экрана, а там началось видео или игра — уходит в сторонку
        val ar = area(); if (fy < ar[1] - W * 0.4f || fy > ar[3] + W * 0.4f) { rig.expression = "curious"; go(fx.coerceIn(ar[0], ar[2]), fy.coerceIn(ar[1], ar[3]), 330f); return }

        // бежит к курсору и садится рядом
        val side = if (mouse.x < fx) 1f else -1f
        val tx = mouse.x + side * 70f; val ty = (mouse.y + 60f)
        val b2 = screenBounds()
        val gx = tx.coerceIn(b2.x + W * 0.5f, b2.maxX.toFloat() - W * 0.5f)
        val gy = ty.coerceIn(b2.y + W * 0.9f, b2.maxY.toFloat() - 4f)
        val d = hypot(gx - fx, gy - fy)
        if (d < 12f) following = false
        // за курсором идёт не всегда: то увяжется, то занят своим
        val free = habit(Habit.FINGER) && now > awayUntil && att.mode(now).let { it != "video" && it != "game" }
        if (!following && free && d > 160f && now > huntAfter && now - lastMouseMove < 1_500 && Random.nextFloat() < dt * 0.6f) {
            huntAfter = now + Random.nextLong(24_000, 58_000); company.pause(now + 12_000)
            if (Random.nextFloat() < 0.6f && play(Need("hunt"), true)) return
            following = true; followEnd = now + Random.nextLong(6_000, 13_000)
        }
        if (now > followEnd || !free) following = false
        if (following && now - lastMouseMove < 20_000) {
            val run = d > 360f
            rig.expression = if (run) "excited" else "curious"
            go(gx, gy, if (run) 330f else 115f)
            lastAction = now
            return
        }
        // сидит рядом и занимается мелочами
        nextIdle -= dt
        if (nextIdle <= 0f) {
            nextIdle = 1f + Random.nextFloat() * 1.8f
            if (free && d < 200f && now - lastMouseMove < 15_000 && Random.nextFloat() < 0.22f) {   // балуется: трогает курсор лапкой
                rig.expression = "excited"; rig.impulse("bat"); actionLock = 0.6f; nextIdle = 0.7f; return
            }
            if (Random.nextFloat() < 0.75f) { pickAct(); return }
            if (mouse.x < fx - 30) face(-1f) else if (mouse.x > fx + 30) face(1f)
            when (Random.nextInt(10)) {
                0 -> { rig.impulse("wave"); rig.expression = "happy"; actionLock = 2.3f }
                1 -> { rig.impulse("groom"); actionLock = 4.2f }
                2 -> rig.impulse(if (Random.nextBoolean()) "listenL" else "listenR")
                3 -> { rig.impulse("yawn"); actionLock = 2.4f }
                4 -> rig.impulse("sniff")
                5 -> rig.impulse("step")
                6 -> rig.expression = "happy"
                7 -> rig.expression = "curious"
                else -> rig.expression = "neutral"
            }
        }
    }

    private var following = false
    private var restUntil = 0L

    private fun playBall(b: Ball, now: Long, dt: Float) {
        val side = if (b.cx < fx) 1f else -1f
        val tx = b.cx + side * 75f; val ty = b.bottom
        val d = hypot(tx - fx, ty - fy)
        if (d > 40f) {
            val run = d > 220f || b.moving
            rig.expression = if (b.moving) "excited" else "curious"
            if (!b.moving && stillFor > 0.5f && Random.nextFloat() < dt * 2f) { rig.crouch = 0.75f; crouchRelease = 0.6f; actionLock = 0.6f; return }   // крадётся
            go(tx, ty, if (run) 380f else 130f)
            return
        }
        face(b.cx - fx)
        rig.expression = "excited"; rig.impulse("bat")
        actionLock = 0.55f
        val dir = if (b.cx >= fx) 1f else -1f
        kickAt = now + 150; kickDir = dir
        ballPlays++
        if (ballPlays % 6 == 0) { ballBoredUntil = now + 20_000L * (1 shl min(ballRounds, 3)); ballRounds++; rig.expression = "happy"; rig.impulse("groom"); actionLock = 4.2f }
    }

    private fun updateCarry(mouse: Point, dt: Float) {
        // висит за шкирку, догоняет курсор с запаздыванием, раскачивается
        val tx = mouse.x - grabDX; val ty = mouse.y - grabDY
        val k = 1f - exp(-12f * dt)
        val nx = fx + (tx - fx) * k; val ny = fy + (ty - fy) * k
        val vx = (nx - fx) / max(dt, 0.001f); val vy = (ny - fy) / max(dt, 0.001f)
        val ax = (vx - cvx) / max(dt, 0.001f); val ay = (vy - cvy) / max(dt, 0.001f)
        cvx = vx; cvy = vy; fx = nx; fy = ny
        if (nowMs() - carryAt > 260) { placeBox(); if (!box.shown) box.show() }     // просто щёлкнули — корзинку не показываем
        if (!armed && hypot(fx - box.x, fy - box.y) > W * 1.1f) armed = true
        box.hot = armed && overBox
        swingV += (-60f * swing - 7f * swingV - ax * 0.0025f) * dt
        swing = (swing + swingV * dt).coerceIn(-28f, 28f)
        rig.headTilt = swing * 0.7f
        val an = hypot(ax, ay) / W
        shakeE += (an - shakeE) * (1f - exp(-dt / 0.45f))
        if (shakeE > 90f) shakeHard += dt else shakeHard = max(0f, shakeHard - dt * 0.4f)
        if (shakeE in 4f..45f) gentle += dt else gentle = max(0f, gentle - dt * 2f)
        rig.purr = if (gentle > 0.8f && shakeHard < 0.2f) 1f else 0f
        if (rig.purr > 0f) { rig.expression = "content"; life.album.add(Sticker.SWING) }
        if (shakeHard > 0.6f && !rig.busy) rig.impulse("dizzy")
    }

    private fun place() {
        // земля под лапами: точка (200, 392) рига совпадает с (fx, fy)
        // повёрнутое тело вращается вокруг середины, а лапы остаются на месте — окно сдвигается
        val a = roll * PI.toFloat() / 180f
        win.moveTo((fx - W / 2f + BODY * sin(a)).roundToInt(), (fy - GROUND + BODY * (1f - cos(a))).roundToInt())
    }

    private fun drawFox(g: Graphics2D) {
        if (roll != 0f) g.rotate(Math.toRadians(roll.toDouble()), W / 2.0, (GROUND - BODY).toDouble())
        g.translate(W / 2.0, GROUND.toDouble()); g.scale(S.toDouble(), S.toDouble()); g.translate(-200.0, -392.0)
        rig.draw(sheet.canvas)
    }
}

/** Картинка лисёнка (значок в трее, самопроверка). */
fun renderFox(f: DrawnFox, size: Int): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    val k = size / 400.0 * DrawnFox.SCALE
    g.translate(size / 2.0, size * 0.90); g.scale(k, k); g.translate(-200.0, -392.0)
    f.draw(VectorCanvas().also { it.g = g }); g.dispose()
    return img
}

/** Живая проверка на настоящем экране: снимает место, где питомец, и считает, сколько раз его там не оказалось (мигает), и сколько он ест процессора. */
fun blinkTest(fox: Fox) = Thread {
    Thread.sleep(8_000); val robot = Robot(); var none = 0; var times = 0; var gone = false; var shots = 0; var img: BufferedImage? = null; fun cpu() = ProcessHandle.current().info().totalCpuDuration().map { it.toMillis() }.orElse(0L)
    val c0 = cpu(); Thread.sleep(15_000); val load = (cpu() - c0) / 150
    repeat(120) { Thread.sleep(70); val b = fox.frame; val im = robot.createScreenCapture(b); var fur = 0
        for (y in 0 until im.height step 3) for (x in 0 until im.width step 3) { val p = im.getRGB(x, y); if ((p shr 16 and 255) > 180 && (p shr 8 and 255) in 80..190 && (p and 255) < 110) fur++ }
        shots++; if (fur < 20) { none++; if (!gone) times++; println("  пусто: снимок $it, окно ${b.x},${b.y} → ${fox.frame.x},${fox.frame.y}, рыжего $fur"); if (none == 1) ImageIO.write(im, "png", java.io.File("blink-empty.png")) }; gone = fur < 20; if (it == 60) img = im }
    img?.let { ImageIO.write(it, "png", java.io.File("blink.png")) }
    println("питомец пропадал $times раз (снимков без него $none из $shots); процессор: $load% одного ядра; масштаб экрана ${GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX}")
    // в «карандаше» и «норе» он нарочно исчезает на пару секунд — это один раз подряд; мигание — десятки раз
    Runtime.getRuntime().halt(if (times > 4) 1 else 0)
}.start()

/** Значок программы для Windows (.ico с картинкой PNG внутри). */
fun icon(out: String, stop: Boolean = false) {
    val b = java.io.ByteArrayOutputStream(); val im = renderFox(DrawnFox().apply { sit = 1f; heading = 75f; expression = if (stop) "sleepy" else "happy"; repeat(60) { update(0.03f) } }, 256)
    if (stop) { val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color.WHITE; g.fillOval(122, 122, 134, 134); g.color = Color(0xD9432F); g.fillOval(130, 130, 118, 118)
        g.color = Color.WHITE; g.stroke = BasicStroke(13f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.drawArc(161, 163, 56, 56, 125, 290); g.drawLine(189, 152, 189, 186); g.dispose() }
    ImageIO.write(im, "png", b); val png = b.toByteArray()
    val h = java.nio.ByteBuffer.allocate(22).order(java.nio.ByteOrder.LITTLE_ENDIAN); h.putShort(0).putShort(1).putShort(1).put(0).put(0).put(0).put(0).putShort(1).putShort(32).putInt(png.size).putInt(22)
    java.io.File(out).writeBytes(h.array() + png)
}

/** Проверка без экрана: рисует кадры рига в PNG и меряет скорость. */
fun selfTest(out: String) {
    val coats = listOf("fox", "cat", "dog").flatMap { p -> Coat.list(p).map { p to it } }
    val img = BufferedImage(W * coats.size, W, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    var total = 0L; var frames = 0
    for ((i, c) in coats.withIndex()) {
        val f = DrawnFox().apply { setPet(c.first, c.second.id); heading = 90f - i * 60f; if (i % 2 == 1) { sit = 0f; speed = 220f } }
        repeat(120) {
            f.update(1f / 60f)
            val t0 = System.nanoTime(); val im = renderFox(f, W); if (it > 60) { total += System.nanoTime() - t0; frames++ }
            if (it == 119) g.drawImage(im, i * W, 0, null)
        }
    }
    // приколы: каждый от начала до конца, на всех питомцах
    for (p in listOf("fox", "cat", "dog")) for (n in Gags.LEN.keys) {
        val f = DrawnFox().apply { setPet(p, null); repeat(20) { update(0.03f) }; impulse(n) }
        repeat(100) { f.update(0.09f); renderFox(f, 120) }
        check(!f.busy) { "прикол $n не закончился" }
    }
    g.dispose()
    ImageIO.write(img, "png", java.io.File(out))
    println("кадр: %.1f мс".format(total / 1e6 / frames))
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--stop") { Guard.stopOther(); return }
    if (args.firstOrNull() == "--icon") { icon(args[1], "stop" in args); return }
    if (args.firstOrNull() == "--selftest") { selfTest(args.getOrElse(1) { "selftest.png" }); return }
    // Windows: окошки маленькие и прозрачные, видеокарта только мешает — каждый кадр пришлось бы забирать из неё обратно.
    // Остальным нужен OpenGL: без него на Linux полупрозрачные места (тень, края) выходят слишком светлыми.
    val win = System.getProperty("os.name").startsWith("Windows")
    for ((k, v) in if (win) listOf("sun.java2d.opengl" to "false", "sun.java2d.d3d" to "false") else listOf("sun.java2d.opengl" to "true")) if (System.getProperty(k) == null) System.setProperty(k, v)
    LOG = "--log" in args
    if ("--watch" in args) { watchTest(); return }
    if ("--pace" in args) { paceTest(); System.exit(0) }
    args.indexOf("--life").takeIf { it >= 0 }?.let { i -> lifeTest(args[i + 1].toFloat(), args.getOrElse(i + 2) { "all" }, args.getOrElse(i + 3) { "" }); return }
    // запустили второй раз — просто зовём того, кто уже есть
    val door = if ("--new" in args) null else try { java.net.ServerSocket(Guard.PORT, 4, java.net.InetAddress.getLoopbackAddress()) } catch (_: Exception) {
        try { java.net.Socket(java.net.InetAddress.getLoopbackAddress(), Guard.PORT).close(); println("уже запущен — позвал"); return } catch (_: Exception) { null }
    }
    Guard.start()
    SwingUtilities.invokeLater {
        // --on all или --on f_care,f_games: дополнения только на этот запуск, настройки не трогаются
        val temp = args.indexOf("--on").takeIf { it >= 0 }?.let { i -> HashMap<String, String>().also { m -> Feature.entries.filter { args[i + 1] == "all" || it.key in args[i + 1].split(',') }.forEach { f -> m[f.key] = "1" } } }
        val fox = if (temp != null) Fox(Options(PrefStore(prefs, temp))) else Fox(); fox.call()
        val settings by lazy { Settings(fox, fox.opt, fox.mem) }; fox.onSettings = { settings.show() }
        if ("--settings" in args) settings.show()
        if ("--blink" in args) blinkTest(fox)
        if ("--hear" in args) fox.hearing = args[args.indexOf("--hear") + 1]
        args.indexOf("--play").takeIf { it >= 0 }?.let { i -> val list = args[i + 1].split(','); var k = 0; Timer(1500) { if (!fox.playing && k < list.size) { if (fox.play(Need(list[k], "water", "Попей водички 💧"))) k++ } }.apply { initialDelay = 9_500; start() } }
        if (LOG) println("ввод виден: ${fox.watches}")
        if (door != null) Guard.listen(door) { SwingUtilities.invokeLater { if (fox.away) fox.call() } }
        if ("--hang" in args) Timer(6_000) { println("нарочно завис"); while (true) Thread.sleep(1_000) }.start()      // проверка предохранителя
        args.indexOf("--demo").takeIf { it >= 0 }?.let { fox.demo = args[it + 1] }
        if ("--basket" in args) { Timer(9000) { fox.toBasket() }.apply { isRepeats = false; start() }; Timer(30_000) { fox.call() }.apply { isRepeats = false; start() } }
        if ("--climb" in args) Timer(3000) { fox.climb() }.apply { isRepeats = false; start() }   // сразу полазить — удобно проверять
        if ("--gag" in args) Timer(3000) { fox.prank() }.apply { delay = 12_000; start() }          // приколы один за другим
        // значок в трее: меню, даже если лисёнок убежал за край
        if (SystemTray.isSupported()) try {
            val icon = renderFox(DrawnFox().apply { repeat(30) { update(0.03f) } }, 64)
            val menu = PopupMenu()
            val power = CheckboxMenuItem("Питомец на экране", true); power.addItemListener { val v = power.state; SwingUtilities.invokeLater { fox.power(v) } }; menu.add(power)
            menu.add(MenuItem("Настройки…").apply { addActionListener { SwingUtilities.invokeLater { settings.show() } } })
            menu.addSeparator()
            val pets = Menu("Питомец")
            for ((id, t) in PETS) pets.add(MenuItem(t).apply { addActionListener { SwingUtilities.invokeLater { fox.setPet(id) } } })
            menu.add(MenuItem("Погладить").apply { addActionListener { SwingUtilities.invokeLater { fox.petHim() } } })
            menu.add(pets)
            menu.add(MenuItem("Дать клубок").apply { addActionListener { SwingUtilities.invokeLater { fox.throwBall() } } })
            menu.add(MenuItem("Убрать клубок").apply { addActionListener { SwingUtilities.invokeLater { fox.removeBall() } } })
            menu.add(MenuItem("Прикол").apply { addActionListener { SwingUtilities.invokeLater { fox.prank() } } })
            menu.add(MenuItem("Полазить").apply { addActionListener { SwingUtilities.invokeLater { fox.climb() } } })
            menu.add(MenuItem("Закрыть совсем").apply { addActionListener { Guard.exit() } })
            val tray = TrayIcon(icon, "Помогайка", menu).apply { isImageAutoSize = true; addActionListener { fox.call() } }
            tray.addMouseListener(object : MouseAdapter() { override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1 && fox.away) fox.call() } })
            SystemTray.getSystemTray().add(tray)
            fox.onTimer = { tray.displayMessage("Время вышло! ⏰", "Ты молодец — отдохни", TrayIcon.MessageType.INFO) }
            Timer(700) { if (power.state != fox.on) power.state = fox.on; val who = fox.opt.name.ifEmpty { "Помогайка" }; val tip = if (fox.on) "$who на экране" else "$who спит — нажми, чтобы позвать"; if (tray.toolTip != tip) tray.toolTip = tip }.start()
        } catch (_: Exception) {}
        // позвать неоткуда (нет значка у часов): убрали — значит выключили; позовёт повторный запуск
        else fox.onAway = { if ("--basket" !in args && "--keep" !in args && !settings.visible) System.exit(0) }; settings.onClose = { if (fox.away && !SystemTray.isSupported()) System.exit(0) }
        FineClock.start(); var last = System.nanoTime()
        Timer(16) {
            Guard.beat(); val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
            fox.update(dt); FineClock.on = fox.on && !fox.asleep
            if (LOG && now / 500_000_000L != (now - (dt * 1e9f).toLong()) / 500_000_000L) println(fox.where())
        }.start()
    }
}

/** Проверка на настоящей системе: сам «печатает» и крутит колесо, а программа должна это заметить. */
fun watchTest() {
    val att = Attention(); val w = Watcher(att); val r = Robot()
    println("ввод виден: ${w.works}")
    fun run(name: String, sec: Int, every: Long, f: () -> Unit): String {
        val end = System.currentTimeMillis() + sec * 1000L; var next = 0L; var seen = ""
        while (System.currentTimeMillis() < end) { val now = System.currentTimeMillis(); if (now > next) { next = now + every; f() }; w.poll(now); att.mode(now).let { if (it != "") seen = it }; Thread.sleep(12) }
        println("$name → «$seen», клавиш ${att.keyCount}, прокруток ${att.scrollCount}, видео ${w.video}"); return seen
    }
    run("ничего", 5, 1000) {}
    val a = run("печатаю", 6, 190) { r.keyPress(KeyEvent.VK_SHIFT); r.keyRelease(KeyEvent.VK_SHIFT) }
    run("пауза", 14, 1000) {}
    val b = run("кручу колесо", 8, 900) { repeat(6) { r.mouseWheel(1); Thread.sleep(16); w.poll(System.currentTimeMillis()) } }
    println(if (!w.works) "ИТОГ: эта система не подсказывает" else if (a == "type" && b == "scroll") "ИТОГ: всё хорошо" else "ИТОГ: ПЛОХО")
}
