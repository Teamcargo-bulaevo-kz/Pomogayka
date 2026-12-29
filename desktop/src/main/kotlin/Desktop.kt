import com.teamcargo.pomogayka.rig.Coat
import com.teamcargo.pomogayka.rig.FoxRig
import com.teamcargo.pomogayka.rig.RigData
import com.teamcargo.pomogayka.rig.SleepRig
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
 * Прыгает за курсором, засыпает, если мышь долго не двигается, мурчит, если водить курсором по нему,
 * его можно взять мышкой (покачать — мурлычет, сильно потрясти — кружится голова и обморок),
 * двойной щелчок — клубок. Правая кнопка — меню: окрас, клубок, сон, выход.
 */
const val W = 220                 // размер окна лисёнка
const val S = W / 400f            // масштаб рига
val prefs: Preferences = Preferences.userRoot().node("pomogayka")

fun loadLayers(coatId: String?): List<BufferedImage> {
    val coat = Coat.byId(coatId)
    return RigData.LAYERS.map { l ->
        val name = if (l.name == "sleep") "pose_sleep" else l.name
        val src = ImageIO.read(Fox::class.java.getResource("/$name.png"))
        val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
        img.createGraphics().apply { drawImage(src, 0, 0, null); dispose() }
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        Coat.apply(coat, l.name, px)
        img.setRGB(0, 0, img.width, img.height, px, 0, img.width)
        img
    }
}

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
    private var layers = loadLayers(prefs.get("coat", null))
    private var canvas = J2DRigCanvas(layers)
    private val rig = FoxRig()
    private val sleepRig = SleepRig()
    val win = transparentWindow(W, W)

    // положение: (fx, fy) — точка на земле между лапами, в координатах экрана
    private var fx: Float; private var fy: Float
    private var lift = 0f
    private var facing = 1f          // 1 — смотрит вправо
    private var flip = 1f
    private var sleeping = false
    private var sleepFade = 0f
    private var lastMouse = MouseInfo.getPointerInfo()?.location ?: Point()
    private var lastMouseMove = System.currentTimeMillis()
    private var lastAction = System.currentTimeMillis()
    private var nextIdle = 3f
    private var actionLock = 0f      // секунды, пока идёт действие (не прыгать)

    // прыжок
    private var hopT = -1f; private var hopDur = 0.4f; private var hopH = 0f; private var hopPow = 0.5f
    private var hx0 = 0f; private var hy0 = 0f; private var hx1 = 0f; private var hy1 = 0f; private var hopRun = false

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
        rig.setExpression("happy"); rig.impulse("wave")
    }

    fun setCoat(id: String) {
        prefs.put("coat", id)
        layers = loadLayers(id); canvas = J2DRigCanvas(layers)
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
        rig.setExpression("excited")
    }

    private fun sleep() { sleeping = true; rig.purr = 0f }
    private fun wake() {
        if (!sleeping) return
        sleeping = false; lastMouseMove = System.currentTimeMillis()
        rig.setExpression("sleepy"); rig.impulse("yawn"); actionLock = 2.4f
    }

    private fun startCarry(sx: Int, sy: Int) {
        if (sleeping) wake()
        carried = true; hopT = -1f; lift = 0f
        grabDX = sx - fx; grabDY = sy - fy
        cvx = 0f; cvy = 0f; shakeE = 0f; shakeHard = 0f; gentle = 0f; swing = 0f; swingV = 0f
        rig.setExpression("surprised"); rig.impulse("startle"); rig.stretch = 0.55f
    }

    private fun endCarry() {
        carried = false; rig.stretch = 0f; rig.purr = 0f; swing = 0f
        lastAction = System.currentTimeMillis()
        if (shakeHard > 1.0f) { rig.impulse("faint"); rig.setExpression("neutral"); actionLock = 5f; return }
        rig.crouch = 1f; crouchRelease = 0.25f
        rig.setExpression("neutral"); rig.impulse("shake"); actionLock = 1.0f
    }
    private var crouchRelease = -1f

    private fun hop(tx: Float, ty: Float, run: Boolean) {
        hx0 = fx; hy0 = fy; hx1 = tx; hy1 = ty; hopT = 0f; hopRun = run
        hopDur = if (run) 0.38f else 0.47f; hopH = if (run) 0.13f else 0.07f; hopPow = if (run) 0.8f else 0.5f
        if (abs(tx - fx) > 4) face(tx - fx)
    }

    private fun face(dir: Float) {
        val d = if (dir >= 0) 1f else -1f
        if (d != facing) { facing = d; rig.extraYaw = 0f }
    }

    fun update(dt: Float) {
        val now = System.currentTimeMillis()
        val mouse = MouseInfo.getPointerInfo()?.location ?: lastMouse
        val mdx = (mouse.x - lastMouse.x).toFloat(); val mdy = (mouse.y - lastMouse.y).toFloat()
        val moved = hypot(mdx, mdy)
        if (moved > 0.5f) lastMouseMove = now
        lastMouse = mouse
        actionLock -= dt
        ball?.update(dt)

        // поворот (мордочка опережает тело): flip плавно идёт к facing
        flip += (facing - flip) * min(1f, dt * 14f)

        if (carried) updateCarry(mouse, dt)
        else if (sleeping) {
            if (now - lastMouseMove < 300 && hypot(mouse.x - fx, mouse.y - (fy - 100)) < 160 && moved > 25) wake()
        } else {
            updateHop(dt)
            if (hopT < 0f && actionLock <= 0f && !rig.busy) think(mouse, moved, now, dt)
        }
        if (crouchRelease >= 0f) { crouchRelease -= dt; if (crouchRelease < 0f) rig.crouch = 0f }

        // взгляд — на клубок или на курсор
        val b = ball
        val lookAt = if (b != null && !carried) Point(b.cx.toInt(), b.cy.toInt()) else mouse
        val wx = win.x.toFloat(); val wy = win.y.toFloat()
        var lx = (lookAt.x - wx) / S; val ly = (lookAt.y - wy) / S
        if (flip < 0) lx = 400f - lx
        rig.lookTarget = if (sleeping) null else floatArrayOf(lx, ly)
        rig.extraYaw = (facing - flip) * -0.8f
        rig.motionVX = 0f; rig.motionVY = 0f
        rig.update(dt)
        sleepFade += ((if (sleeping) 1f else 0f) - sleepFade) * min(1f, dt * 4f)
        if (sleeping) sleepRig.update(dt)
        place()
        panel.repaint()
    }

    private var prevFX = 0f; private var prevFY = 0f
    private fun updateHop(dt: Float) {
        if (hopT < 0f) { rig.motionVX = 0f; return }
        hopT += dt / hopDur
        val c = 0.22f
        val u = hopT
        when {
            u < c -> { rig.crouch = hopPow * sin(u / c * PI.toFloat() / 2f); rig.stretch = 0f }
            u < 1f - c -> {
                val f = (u - c) / (1f - 2f * c)
                val e = f * f * (3f - 2f * f)
                fx = hx0 + (hx1 - hx0) * e; fy = hy0 + (hy1 - hy0) * e
                lift = sin(PI.toFloat() * f) * hopH
                rig.crouch = 0f; rig.stretch = hopPow * sin(PI.toFloat() * f) * 0.9f
            }
            u < 1f -> { fx = hx1; fy = hy1; lift = 0f; rig.stretch = 0f; rig.crouch = hopPow * 0.8f * sin((u - (1f - c)) / c * PI.toFloat()) }
            else -> { hopT = -1f; lift = 0f; rig.crouch = 0f; rig.stretch = 0f; fx = hx1; fy = hy1 }
        }
    }

    private fun think(mouse: Point, moved: Float, now: Long, dt: Float) {
        // гладят курсором: водят мышкой туда-сюда по лисёнку
        val over = mouse.x in win.x..(win.x + W) && mouse.y in (win.y + W / 5)..(win.y + W)
        if (over && moved > 0f) { strokePath += moved } else strokePath = max(0f, strokePath - dt * 300f)
        if (over && strokePath > 260f) petTime += dt else petTime = max(0f, petTime - dt * 2f)
        rig.purr = if (petTime > 0.4f) 1f else 0f
        if (rig.purr > 0f) { rig.setExpression("content"); if (Random.nextFloat() < dt * 1.6f) rig.impulse(if (Random.nextBoolean()) "stepL" else "stepR"); lastAction = now; return }

        // клубок важнее курсора
        val b = ball
        if (b != null && !b.held && now > ballBoredUntil && now - b.lastTouch < 90_000) { playBall(b, now); return }

        // засыпает, если мышь долго не двигается
        if (now - lastMouseMove > 50_000) { rig.setExpression("sleepy"); if (now - lastMouseMove > 58_000) sleep(); return }

        // бежит к курсору и садится рядом
        val side = if (mouse.x < fx) 1f else -1f
        val tx = mouse.x + side * 70f; val ty = (mouse.y + 60f)
        val b2 = screenBounds()
        val gx = tx.coerceIn(b2.x + W * 0.5f, b2.maxX.toFloat() - W * 0.5f)
        val gy = ty.coerceIn(b2.y + W * 0.9f, b2.maxY.toFloat() - 4f)
        val d = hypot(gx - fx, gy - fy)
        if (d > 90f && now - lastMouseMove < 20_000) {
            val run = d > 360f
            val step = if (run) W * 0.95f else W * 0.5f
            val k = min(1f, step / d)
            rig.setExpression(if (run) "excited" else "curious")
            hop(fx + (gx - fx) * k, fy + (gy - fy) * k, run)
            lastAction = now
            return
        }
        // сидит рядом и занимается мелочами
        nextIdle -= dt
        if (nextIdle <= 0f) {
            nextIdle = 2f + Random.nextFloat() * 5f
            if (mouse.x < fx - 30) face(-1f) else if (mouse.x > fx + 30) face(1f)
            when (Random.nextInt(10)) {
                0 -> { rig.impulse("wave"); rig.setExpression("happy"); actionLock = 2.3f }
                1 -> { rig.impulse("groom"); actionLock = 4.2f }
                2 -> rig.impulse(if (Random.nextBoolean()) "listenL" else "listenR")
                3 -> { rig.impulse("yawn"); actionLock = 2.4f }
                4 -> rig.impulse("sniff")
                5 -> rig.impulse("step")
                6 -> rig.setExpression("happy")
                7 -> rig.setExpression("curious")
                else -> rig.setExpression("neutral")
            }
        }
    }

    private fun playBall(b: Ball, now: Long) {
        val side = if (b.cx < fx) 1f else -1f
        val tx = b.cx + side * 75f; val ty = b.bottom
        val d = hypot(tx - fx, ty - fy)
        if (d > 40f) {
            val run = d > 220f || b.moving
            val step = if (run) W * 0.95f else W * 0.55f
            val k = min(1f, step / d)
            rig.setExpression(if (b.moving) "excited" else "curious")
            if (!b.moving && Random.nextFloat() < 0.3f) { rig.crouch = 0.75f; crouchRelease = 0.6f; actionLock = 0.6f; return }   // крадётся
            hop(fx + (tx - fx) * k, fy + (ty - fy) * k, run)
            return
        }
        face(b.cx - fx)
        rig.setExpression("excited"); rig.impulse("bat")
        actionLock = 0.55f
        val dir = if (b.cx >= fx) 1f else -1f
        Timer(150) { b.kick(dir * (380f + Random.nextFloat() * 620f), (Random.nextFloat() - 0.5f) * 500f) }.apply { isRepeats = false; start() }
        ballPlays++
        if (ballPlays % 6 == 0) { ballBoredUntil = now + 20_000; rig.setExpression("happy"); rig.impulse("groom"); actionLock = 4.2f }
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
        rig.extraRoll = swing * 0.7f
        val an = hypot(ax, ay) / W
        shakeE += (an - shakeE) * (1f - exp(-dt / 0.45f))
        if (shakeE > 90f) shakeHard += dt else shakeHard = max(0f, shakeHard - dt * 0.4f)
        if (shakeE in 4f..45f) gentle += dt else gentle = max(0f, gentle - dt * 2f)
        rig.purr = if (gentle > 0.8f && shakeHard < 0.2f) 1f else 0f
        if (rig.purr > 0f) rig.setExpression("content")
        if (shakeHard > 0.6f && !rig.busy) rig.impulse("dizzy")
        rig.motionVX = vx / S * flip.sign; rig.motionVY = vy / S
    }

    private fun place() {
        // окно: точка опоры рига (180, 392) совпадает с (fx, fy), в прыжке поднимаемся на lift
        val wx = fx - (if (flip >= 0) 180f else 220f) * S
        val wy = fy - 392f * S - lift * W
        win.setLocation(wx.roundToInt(), wy.roundToInt())
    }

    private fun drawFox(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        // тень
        val sh = (1f - lift * 2.2f).coerceIn(0.35f, 1f)
        g.color = Color(0, 0, 0, (45 * sh).toInt())
        val cx = (if (flip >= 0) 180f else 220f) * S
        g.fillOval((cx - W * 0.28f * sh).toInt(), (392f * S + lift * W - W * 0.03f).toInt(), (W * 0.56f * sh).toInt(), (W * 0.06f).toInt())
        val old = g.transform
        g.translate(0.0, (lift * W).toDouble() * 0.0)
        g.scale(S.toDouble(), S.toDouble())
        val fxs = (if (flip >= 0) 1.0 else -1.0) * max(0.12, abs(flip).toDouble())
        g.translate(200.0, 392.0); g.scale(fxs, 1.0); g.translate(-200.0, -392.0)
        canvas.g = g
        if (sleepFade > 0.5f) sleepRig.draw(canvas) else rig.draw(canvas)
        g.transform = old
        if (sleeping) {
            val t = System.currentTimeMillis()
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 14)
            for (i in 0 until 3) {
                val ph = ((t + i * 900L) % 2700L) / 2700f
                g.font = g.font.deriveFont(12f + 10f * ph)
                g.color = Color(109, 81, 72, (255 * sin(PI * ph)).toInt().coerceIn(0, 255))
                g.drawString(if (i == 1) "Z" else "z", W * (0.62f + 0.18f * ph), W * (0.55f - 0.4f * ph))
            }
        }
    }
}

/** Проверка без экрана: рисует кадры рига в PNG и меряет скорость. */
fun selfTest(out: String) {
    val img = BufferedImage(W * 4, W, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.color = Color(238, 243, 250); g.fillRect(0, 0, img.width, img.height)
    val rig = FoxRig()
    val coats = listOf("fire", "arctic", "silver", "sakura")
    var total = 0L; var frames = 0
    for ((i, c) in coats.withIndex()) {
        val cv = J2DRigCanvas(loadLayers(c))
        rig.purr = if (i == 1) 1f else 0f
        if (i == 2) rig.impulse("dizzy")
        repeat(40) {
            rig.update(1f / 60f)
            val tile = BufferedImage(W, W, BufferedImage.TYPE_INT_ARGB)
            val tg = tile.createGraphics()
            tg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            tg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            tg.scale(S.toDouble(), S.toDouble())
            cv.g = tg
            val t0 = System.nanoTime(); rig.draw(cv); if (it > 10) { total += System.nanoTime() - t0; frames++ }
            tg.dispose()
            if (it == 39) g.drawImage(tile, i * W, 0, null)
        }
    }
    g.dispose()
    ImageIO.write(img, "png", java.io.File(out))
    println("кадр рига: %.1f мс".format(total / 1e6 / frames))
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--selftest") { selfTest(args.getOrElse(1) { "selftest.png" }); return }
    System.setProperty("sun.java2d.opengl", "true")
    SwingUtilities.invokeLater {
        val fox = Fox()
        // значок в трее: меню, даже если лисёнок убежал за край
        if (SystemTray.isSupported()) try {
            val icon = ImageIO.read(Fox::class.java.getResource("/head.png"))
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
