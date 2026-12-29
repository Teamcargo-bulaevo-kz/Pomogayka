import com.teamcargo.pomogayka.rig.Coat
import com.teamcargo.pomogayka.rig.DrawnFox
import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.*
import kotlin.math.*
import kotlin.random.Random

/**
 * Помогайка для компьютера: лисёнок живёт поверх всех окон.
 * Ходит и бегает за курсором на четырёх лапах, засыпает, если мышь долго не двигается, мурчит, если водить курсором по нему,
 * его можно взять мышкой (покачать — мурлычет, сильно потрясти — кружится голова и обморок),
 * двойной щелчок — клубок. Правая кнопка — меню: окрас, клубок, сон, выход.
 */
const val W = 220                 // размер окна лисёнка
const val S = W / 400f * DrawnFox.SCALE   // пикселей в единице рига
const val GROUND = W * 0.90f              // где в окне земля
val prefs: Preferences = Preferences.userRoot().node("pomogayka")

fun screenBounds(): Rectangle {
    val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
    // рабочая область основного экрана (без панели задач) + все остальные экраны
    var r = ge.maximumWindowBounds
    for (d in ge.screenDevices) if (d != ge.defaultScreenDevice) r = r.union(d.defaultConfiguration.bounds)
    return r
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
class Ball(startX: Float, startY: Float, private val onGone: () -> Unit) {
    val size = 40
    var x = startX - size / 2f; var y = startY - size / 2f
    var vx = 0f; var vy = 0f
    var spin = 0f; var squash = 0f
    var held = false
    var lastTouch = System.currentTimeMillis()
    val cx get() = x + size / 2f
    val cy get() = y + size / 2f
    val bottom get() = y + size
    val moving get() = held || hypot(vx, vy) > 40f
    private val trail = ArrayDeque<FloatArray>()
    private var downAt = 0L; private var downP = Point()
    val win = transparentWindow(size, size)
    private val panel = object : JPanel() {
        init { isOpaque = false }
        override fun paintComponent(g0: Graphics) {
            val g = g0 as Graphics2D
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val s = this@Ball.size.toFloat(); val r = s * 0.4f; val o = s / 2f
            g.color = Color(0, 0, 0, 50); g.fillOval((o - r * 0.9f).toInt(), (o + r * 0.82f).toInt(), (r * 1.8f).toInt(), (r * 0.26f).toInt())
            val old = g.transform
            g.translate(o.toDouble(), (o + r).toDouble()); g.scale(1.0 + squash * 0.12, 1.0 - squash * 0.12); g.translate(-o.toDouble(), -(o + r).toDouble())
            g.paint = RadialGradientPaint(o - r * 0.35f, o - r * 0.4f, r * 1.5f, floatArrayOf(0f, 0.55f, 1f),
                arrayOf(Color(0xFF9EB0), Color(0xE5536B), Color(0x9E2440)))
            g.fill(java.awt.geom.Ellipse2D.Float(o - r, o - r, 2 * r, 2 * r))
            val clip = g.clip
            g.clip(java.awt.geom.Ellipse2D.Float(o - r, o - r, 2 * r, 2 * r))
            g.rotate(Math.toRadians(spin.toDouble()), o.toDouble(), o.toDouble())
            g.stroke = BasicStroke(s * 0.035f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            for (i in 0 until 5) {
                g.color = if (i % 2 == 0) Color(255, 211, 220, 170) else Color(184, 50, 82, 136)
                val k = 0.35f + i * 0.17f
                val t = g.transform
                g.rotate(Math.toRadians(i * 37.0), o.toDouble(), o.toDouble())
                g.draw(java.awt.geom.Arc2D.Float(o - r * 1.2f, o - r * k, r * 2.4f, r * 2 * k, 20f, 140f, java.awt.geom.Arc2D.OPEN))
                g.transform = t
            }
            g.clip = clip; g.transform = old
        }
    }
    init {
        win.contentPane = panel
        val ma = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isRightMouseButton(e)) { remove(); return }
                held = true; vx = 0f; vy = 0f; downAt = System.currentTimeMillis(); downP = e.locationOnScreen
                trail.clear(); trail.addLast(floatArrayOf(0f, e.xOnScreen.toFloat(), e.yOnScreen.toFloat()))
                lastTouch = downAt
            }
            override fun mouseDragged(e: MouseEvent) {
                val now = System.currentTimeMillis()
                x = e.xOnScreen - size / 2f; y = e.yOnScreen - size / 2f
                trail.addLast(floatArrayOf((now - downAt).toFloat(), e.xOnScreen.toFloat(), e.yOnScreen.toFloat()))
                while (trail.size > 2 && (now - downAt) - trail.first()[0] > 120) trail.removeFirst()
                lastTouch = now; place()
            }
            override fun mouseReleased(e: MouseEvent) {
                if (!held) return
                held = false
                val now = System.currentTimeMillis()
                val f = trail.first()
                val dt = (((now - downAt) - f[0]) / 1000f).coerceAtLeast(0.016f)
                vx = ((e.xOnScreen - f[1]) / dt).coerceIn(-4000f, 4000f); vy = ((e.yOnScreen - f[2]) / dt).coerceIn(-4000f, 4000f)
                if (e.locationOnScreen.distance(downP) < 6) kick((if (Random.nextBoolean()) 1 else -1) * 320f, -60f)
                lastTouch = now
            }
        }
        panel.addMouseListener(ma); panel.addMouseMotionListener(ma)
        place(); win.isVisible = true
    }
    fun kick(dvx: Float, dvy: Float) { vx += dvx; vy += dvy; squash = 1f; lastTouch = System.currentTimeMillis() }
    fun remove() { win.dispose(); onGone() }
    fun update(dt: Float) {
        if (!held) {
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
        spin += vx * dt / (size * 0.4f) * 57.3f
        squash *= exp(-10f * dt)
        panel.repaint()
    }
    private fun place() { win.setLocation(x.roundToInt(), y.roundToInt()) }
}

// =====================================================================
// Лисёнок
// =====================================================================
class Fox {
    private val canvas = VectorCanvas()
    private val rig = DrawnFox().apply { setCoat(prefs.get("coat", null)) }
    val win = transparentWindow(W, W)

    // положение: (fx, fy) — точка на земле между лапами, в координатах экрана
    private var fx: Float; private var fy: Float
    private var facing = 1f          // 1 — смотрит вправо
    private var vx = 0f; private var vy = 0f      // скорость, пикселей в секунду
    private var goalX = 0f; private var goalY = 0f; private var goalSpeed = 0f   // куда идёт (0 — стоит)
    private var stillFor = 9f                     // сколько секунд не идёт
    private var sleeping = false
    private var lastMouse = MouseInfo.getPointerInfo()?.location ?: Point()
    private var lastMouseMove = System.currentTimeMillis()
    private var lastAction = System.currentTimeMillis()
    private var nextIdle = 3f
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
        init { isOpaque = false }
        override fun paintComponent(g0: Graphics) { drawFox(g0 as Graphics2D) }
    }

    init {
        val b = screenBounds()
        fx = (b.maxX - 260).toFloat(); fy = (b.maxY - 20).toFloat()
        win.contentPane = panel
        val ma = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger) { showMenu(e); return }
                if (e.clickCount >= 2) { throwBall(); return }
                startCarry(e.xOnScreen, e.yOnScreen)
            }
            override fun mouseReleased(e: MouseEvent) { if (e.isPopupTrigger) { showMenu(e); return }; if (carried) endCarry() }
            override fun mouseDragged(e: MouseEvent) {}
        }
        panel.addMouseListener(ma); panel.addMouseMotionListener(ma)
        place(); win.isVisible = true
        rig.expression = "happy"; rig.impulse("wave"); actionLock = 2.3f
    }

    fun setCoat(id: String) {
        prefs.put("coat", id)
        rig.setCoat(id)
        rig.impulse("hearts"); rig.impulse("shake")
    }

    private fun showMenu(e: MouseEvent) {
        val m = JPopupMenu()
        val coats = JMenu("Окрас")
        for (c in Coat.STYLES) coats.add(JMenuItem(c.title).apply { addActionListener { setCoat(c.id) } })
        m.add(coats)
        m.add(JMenuItem("Клубок").apply { addActionListener { throwBall() } })
        m.add(JMenuItem(if (sleeping) "Разбудить" else "Уложить спать").apply { addActionListener { if (sleeping) wake() else sleep() } })
        m.addSeparator()
        m.add(JMenuItem("Выход").apply { addActionListener { System.exit(0) } })
        m.show(e.component, e.x, e.y)
    }

    fun throwBall() {
        if (sleeping) wake()
        val b = ball
        if (b != null) { b.kick(facing * 600f, (Random.nextFloat() - 0.5f) * 300f); return }
        ball = Ball(fx + facing * 90f, fy - 30f) { ball = null }.also { it.kick(facing * 650f, (Random.nextFloat() - 0.5f) * 300f) }
        ballPlays = 0; ballBoredUntil = 0L
        rig.expression = "excited"
    }

    private fun sleep() { sleeping = true; rig.purr = 0f }
    private fun wake() {
        if (!sleeping) return
        sleeping = false; lastMouseMove = System.currentTimeMillis()
        rig.expression = "sleepy"; rig.impulse("yawn"); actionLock = 2.4f
    }

    private fun startCarry(sx: Int, sy: Int) {
        if (sleeping) wake()
        carried = true; goalSpeed = 0f; vx = 0f; vy = 0f
        grabDX = sx - fx; grabDY = sy - fy
        cvx = 0f; cvy = 0f; shakeE = 0f; shakeHard = 0f; gentle = 0f; swing = 0f; swingV = 0f
        rig.expression = "surprised"; rig.impulse("startle"); rig.stretch = 0.55f
    }

    private fun endCarry() {
        carried = false; rig.stretch = 0f; rig.headTilt = 0f; stillFor = 0.1f; rig.purr = 0f; swing = 0f
        lastAction = System.currentTimeMillis()
        if (shakeHard > 1.0f) { rig.impulse("faint"); rig.expression = "neutral"; actionLock = 5f; return }
        rig.crouch = 1f; crouchRelease = 0.25f
        rig.expression = "neutral"; rig.impulse("shake"); actionLock = 1.0f
    }
    private var crouchRelease = -1f

    /** Идти к точке; вызывается каждый кадр, пока нужно идти. */
    private fun go(tx: Float, ty: Float, pxPerSec: Float) { goalX = tx; goalY = ty; goalSpeed = pxPerSec }

    private fun face(dir: Float) { facing = if (dir >= 0) 1f else -1f }

    fun update(dt: Float) {
        val now = System.currentTimeMillis()
        val mouse = MouseInfo.getPointerInfo()?.location ?: lastMouse
        val mdx = (mouse.x - lastMouse.x).toFloat(); val mdy = (mouse.y - lastMouse.y).toFloat()
        val moved = hypot(mdx, mdy)
        if (moved > 0.5f) lastMouseMove = now
        lastMouse = mouse
        actionLock -= dt
        ball?.update(dt)

        goalSpeed = 0f
        if (carried) updateCarry(mouse, dt)
        else if (sleeping) {
            if (now - lastMouseMove < 300 && hypot(mouse.x - fx, mouse.y - (fy - 100)) < 160 && moved > 25) wake()
        } else {
            if (actionLock <= 0f && !rig.busy) think(mouse, moved, now, dt)
        }
        if (!carried) walk(dt)
        if (crouchRelease >= 0f) { crouchRelease -= dt; if (crouchRelease < 0f) rig.crouch = 0f }

        // взгляд — на клубок или на курсор
        val b = ball
        val lookAt = if (b != null && !carried) Point(b.cx.toInt(), b.cy.toInt()) else mouse
        rig.lookTarget = if (sleeping) null else floatArrayOf(200f + (lookAt.x - fx) / S, 392f + (lookAt.y - fy) / S)
        rig.lie = if (sleeping) 1f else 0f; rig.sleep = rig.lie
        rig.sit = if (!sleeping && !carried && stillFor > 0.45f) 1f else 0f
        if (stillFor > 0f) rig.heading = if (carried || rig.purr > 0f) 90f else 90f - facing * 30f   // сидит вполоборота
        val excited = rig.expression == "excited" || rig.expression == "happy"
        rig.wag = if (excited) 1f else 0.35f; rig.wagHz = if (excited) 2.2f else 0.7f
        rig.update(dt)
        place()
        panel.repaint()
    }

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
        val over = mouse.x in win.x..(win.x + W) && mouse.y in (win.y + W / 5)..(win.y + W)
        if (over && moved > 0f) { strokePath += moved } else strokePath = max(0f, strokePath - dt * 300f)
        if (over && strokePath > 260f) petTime += dt else petTime = max(0f, petTime - dt * 2f)
        rig.purr = if (petTime > 0.4f) 1f else 0f
        if (rig.purr > 0f) { rig.expression = "content"; if (Random.nextFloat() < dt * 1.6f) rig.impulse(if (Random.nextBoolean()) "stepL" else "stepR"); lastAction = now; return }

        // клубок важнее курсора
        val b = ball
        if (b != null && !b.held && now > ballBoredUntil && now - b.lastTouch < 90_000) { playBall(b, now, dt); return }

        // засыпает, если мышь долго не двигается
        if (now - lastMouseMove > 50_000) { rig.expression = "sleepy"; if (now - lastMouseMove > 58_000) sleep(); return }

        // бежит к курсору и садится рядом
        val side = if (mouse.x < fx) 1f else -1f
        val tx = mouse.x + side * 70f; val ty = (mouse.y + 60f)
        val b2 = screenBounds()
        val gx = tx.coerceIn(b2.x + W * 0.5f, b2.maxX.toFloat() - W * 0.5f)
        val gy = ty.coerceIn(b2.y + W * 0.9f, b2.maxY.toFloat() - 4f)
        val d = hypot(gx - fx, gy - fy)
        if (d < 12f) following = false
        if ((d > 90f || following) && now - lastMouseMove < 20_000) {
            val run = d > 360f
            following = true
            rig.expression = if (run) "excited" else "curious"
            go(gx, gy, if (run) 440f else 150f)
            lastAction = now
            return
        }
        // сидит рядом и занимается мелочами
        nextIdle -= dt
        if (nextIdle <= 0f) {
            nextIdle = 2f + Random.nextFloat() * 5f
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

    private fun playBall(b: Ball, now: Long, dt: Float) {
        val side = if (b.cx < fx) 1f else -1f
        val tx = b.cx + side * 75f; val ty = b.bottom
        val d = hypot(tx - fx, ty - fy)
        if (d > 40f) {
            val run = d > 220f || b.moving
            rig.expression = if (b.moving) "excited" else "curious"
            if (!b.moving && stillFor > 0.5f && Random.nextFloat() < dt * 2f) { rig.crouch = 0.75f; crouchRelease = 0.6f; actionLock = 0.6f; return }   // крадётся
            go(tx, ty, if (run) 520f else 170f)
            return
        }
        face(b.cx - fx)
        rig.expression = "excited"; rig.impulse("bat")
        actionLock = 0.55f
        val dir = if (b.cx >= fx) 1f else -1f
        Timer(150) { b.kick(dir * (380f + Random.nextFloat() * 620f), (Random.nextFloat() - 0.5f) * 500f) }.apply { isRepeats = false; start() }
        ballPlays++
        if (ballPlays % 6 == 0) { ballBoredUntil = now + 20_000; rig.expression = "happy"; rig.impulse("groom"); actionLock = 4.2f }
    }

    private fun updateCarry(mouse: Point, dt: Float) {
        // висит за шкирку, догоняет курсор с запаздыванием, раскачивается
        val tx = mouse.x - grabDX; val ty = mouse.y - grabDY
        val k = 1f - exp(-12f * dt)
        val nx = fx + (tx - fx) * k; val ny = fy + (ty - fy) * k
        val vx = (nx - fx) / max(dt, 0.001f); val vy = (ny - fy) / max(dt, 0.001f)
        val ax = (vx - cvx) / max(dt, 0.001f); val ay = (vy - cvy) / max(dt, 0.001f)
        cvx = vx; cvy = vy; fx = nx; fy = ny
        swingV += (-60f * swing - 7f * swingV - ax * 0.0025f) * dt
        swing = (swing + swingV * dt).coerceIn(-28f, 28f)
        rig.headTilt = swing * 0.7f
        val an = hypot(ax, ay) / W
        shakeE += (an - shakeE) * (1f - exp(-dt / 0.45f))
        if (shakeE > 90f) shakeHard += dt else shakeHard = max(0f, shakeHard - dt * 0.4f)
        if (shakeE in 4f..45f) gentle += dt else gentle = max(0f, gentle - dt * 2f)
        rig.purr = if (gentle > 0.8f && shakeHard < 0.2f) 1f else 0f
        if (rig.purr > 0f) rig.expression = "content"
        if (shakeHard > 0.6f && !rig.busy) rig.impulse("dizzy")
    }

    private fun place() {
        // земля под лапами: точка (200, 392) рига совпадает с (fx, fy)
        win.setLocation((fx - W / 2f).roundToInt(), (fy - GROUND).roundToInt())
    }

    private fun drawFox(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.translate(W / 2.0, GROUND.toDouble()); g.scale(S.toDouble(), S.toDouble()); g.translate(-200.0, -392.0)
        canvas.g = g
        rig.draw(canvas)
    }
}

/** Картинка лисёнка (значок в трее, самопроверка). */
fun renderFox(f: DrawnFox, size: Int): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val k = size / 400.0 * DrawnFox.SCALE
    g.translate(size / 2.0, size * 0.90); g.scale(k, k); g.translate(-200.0, -392.0)
    f.draw(VectorCanvas().also { it.g = g }); g.dispose()
    return img
}

/** Проверка без экрана: рисует кадры рига в PNG и меряет скорость. */
fun selfTest(out: String) {
    val coats = Coat.STYLES
    val img = BufferedImage(W * coats.size, W, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    var total = 0L; var frames = 0
    for ((i, c) in coats.withIndex()) {
        val f = DrawnFox().apply { setCoat(c.id); heading = 90f - i * 60f; if (i % 2 == 1) { sit = 0f; speed = 220f } }
        repeat(120) {
            f.update(1f / 60f)
            val t0 = System.nanoTime(); val im = renderFox(f, W); if (it > 60) { total += System.nanoTime() - t0; frames++ }
            if (it == 119) g.drawImage(im, i * W, 0, null)
        }
    }
    g.dispose()
    ImageIO.write(img, "png", java.io.File(out))
    println("кадр: %.1f мс".format(total / 1e6 / frames))
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--selftest") { selfTest(args.getOrElse(1) { "selftest.png" }); return }
    System.setProperty("sun.java2d.opengl", "true")
    SwingUtilities.invokeLater {
        val fox = Fox()
        // значок в трее: меню, даже если лисёнок убежал за край
        if (SystemTray.isSupported()) try {
            val icon = renderFox(DrawnFox().apply { repeat(30) { update(0.03f) } }, 64)
            val menu = PopupMenu()
            val coats = Menu("Окрас")
            for (c in Coat.STYLES) coats.add(MenuItem(c.title).apply { addActionListener { SwingUtilities.invokeLater { fox.setCoat(c.id) } } })
            menu.add(coats)
            menu.add(MenuItem("Клубок").apply { addActionListener { SwingUtilities.invokeLater { fox.throwBall() } } })
            menu.add(MenuItem("Выход").apply { addActionListener { System.exit(0) } })
            SystemTray.getSystemTray().add(TrayIcon(icon, "Помогайка", menu).apply { isImageAutoSize = true })
        } catch (_: Exception) {}
        var last = System.nanoTime()
        Timer(16) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
            fox.update(dt)
        }.start()
    }
}
