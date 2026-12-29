import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Structure
import com.teamcargo.pomogayka.rig.*
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.RoundRectangle2D
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.prefs.Preferences
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.swing.*
import kotlin.math.*

/** Настройки пользователя как хранилище дополнений. [temp] — не записывать (для проверок). */
class PrefStore(private val p: Preferences, private val temp: MutableMap<String, String>? = null) : Store {
    override fun text(key: String): String? = temp?.get(key) ?: if (temp != null) null else p.get(key, null)
    override fun put(key: String, value: String) { if (temp != null) temp[key] = value else p.put(key, value) }
}

/** Проигрывает голос питомца. Нет звуковой карты — просто молчит. */
class Speaker {
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "voice").apply { isDaemon = true } }
    private val alive = AtomicInteger()
    /** Когда сам звучал: чтобы не принять свой голос за музыку. */
    @Volatile var usedAt = 0L; private set
    fun play(pcm: ShortArray, volume: Float) {
        if (alive.get() >= 5) return
        alive.incrementAndGet(); usedAt = System.currentTimeMillis() + pcm.size * 1000L / Voice.RATE
        pool.execute {
            try {
                val f = AudioFormat(Voice.RATE.toFloat(), 16, 1, true, false)
                AudioSystem.getSourceDataLine(f).use { l ->
                    l.open(f); l.start()
                    val b = ByteArray(pcm.size * 2); for (i in pcm.indices) { val v = (pcm[i] * volume).toInt(); b[i * 2] = v.toByte(); b[i * 2 + 1] = (v shr 8).toByte() }
                    l.write(b, 0, b.size); l.drain()
                }
            } catch (_: Throwable) {} finally { alive.decrementAndGet() }
        }
    }
}

/** Облачко с репликой над питомцем. */
class Words {
    private var text = ""; private var until = 0L
    private val font = Font(Font.SANS_SERIF, Font.PLAIN, 14)
    private var lines = listOf<String>()
    private val win = transparentWindow(10, 10)
    private val panel = object : JPanel() {
        init { isOpaque = false }
        override fun paintComponent(g0: Graphics) {
            val g = g0 as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(43, 48, 58); g.fill(RoundRectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat(), 26f, 26f)); g.color = Color.WHITE; g.font = font
            val m = g.fontMetrics; lines.forEachIndexed { i, s -> g.drawString(s, 14, 9 + m.ascent + i * m.height) }
        }
    }
    init { win.contentPane = panel; panel.addMouseListener(object : MouseAdapter() { override fun mousePressed(e: MouseEvent) { until = 0L } }) }
    val shown get() = win.isVisible
    fun say(s: String) {
        text = s; until = System.currentTimeMillis() + 2200 + 60 * s.length
        val m = panel.getFontMetrics(font); val out = ArrayList<String>(); var cur = ""
        for (word in s.split(' ')) { val t = if (cur == "") word else "$cur $word"; if (m.stringWidth(t) > 240 && cur != "") { out += cur; cur = word } else cur = t }
        lines = out + cur; win.setSize(lines.maxOf { m.stringWidth(it) } + 28, lines.size * m.height + 18); panel.repaint()
    }
    /** Держится над головой: (x, y) — земля под питомцем. */
    fun update(x: Float, y: Float) {
        val see = System.currentTimeMillis() < until
        if (see) { val b = screenBounds(); val top = (y - W * 0.86f - win.height).toInt(); win.setLocation((x - win.width / 2f).toInt().coerceIn(b.x + 4, max(b.x + 4, b.maxX.toInt() - win.width - 4)), if (top > b.y) top else y.toInt() + 8) }
        if (see != win.isVisible) win.isVisible = see
    }
}

/** Второй зверёк в своём окне. */
class Friend(pet: String, coat: String?, x: Float, y: Float, area: () -> FloatArray, private val hand: (Point, Float) -> MouseAdapter?, private val look: (Buddy) -> Unit) {
    val buddy = Buddy(pet, coat, x, y, W.toFloat(), area)
    private val canvas = VectorCanvas()
    private val win = transparentWindow(W, H)
    private var hold = false; private var path = 0f; private var last = Point(); private var down = Point()
    private val panel = object : JPanel() {
        init { isOpaque = false }
        override fun paintComponent(g0: Graphics) {
            val g = g0 as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.translate(W / 2.0, GROUND.toDouble()); g.scale(S.toDouble(), S.toDouble()); g.translate(-200.0, -392.0); canvas.g = g; buddy.rig.draw(canvas)
        }
    }
    val bounds: Rectangle get() = win.bounds
    init {
        win.contentPane = panel
        val ma = object : MouseAdapter() {
            private var other: MouseAdapter? = null      // стоит вплотную и закрывает главного: ближе к главному — значит, мышь для него
            override fun mousePressed(e: MouseEvent) { down = e.locationOnScreen; hold = false; other = hand(down, hypot(down.x - buddy.x, down.y - buddy.y + W * 0.36f)); other?.mousePressed(e) }
            override fun mouseDragged(e: MouseEvent) { if (other != null) return; val p = e.locationOnScreen; if (!hold && p.distance(down) > 8) { hold = true; buddy.grab() }; if (hold) buddy.drag(p.x.toFloat(), p.y + W * 0.6f) }
            override fun mouseReleased(e: MouseEvent) { other?.let { it.mouseReleased(e); other = null; return }; if (hold) buddy.release() else buddy.stroke(); hold = false }
            override fun mouseMoved(e: MouseEvent) { path += e.locationOnScreen.distance(last).toFloat().coerceAtMost(60f); last = e.locationOnScreen; if (path > 420f) { path = 0f; buddy.stroke() } }
            override fun mouseExited(e: MouseEvent) { path = 0f }
        }
        panel.addMouseListener(ma); panel.addMouseMotionListener(ma)
        place(); win.isVisible = true
    }
    private fun place() { win.setLocation((buddy.x - W / 2f).roundToInt(), (buddy.y - GROUND).roundToInt()) }
    fun update(dt: Float) { look(buddy); buddy.update(dt); place(); panel.repaint() }
    fun remove() { win.dispose() }
}

/** Батарея ноутбука; на настольном компьютере её нет. */
object Battery {
    private interface Kernel : Library { fun GetSystemPowerStatus(p: Status): Boolean }
    @Structure.FieldOrder("ac", "flag", "percent", "saver", "life", "full")
    class Status : Structure() { @JvmField var ac: Byte = 0; @JvmField var flag: Byte = 0; @JvmField var percent: Byte = 0; @JvmField var saver: Byte = 0; @JvmField var life = 0; @JvmField var full = 0 }
    private val os = System.getProperty("os.name").lowercase()
    private val kernel by lazy { if ("windows" in os) try { Native.load("kernel32", Kernel::class.java) } catch (_: Throwable) { null } else null }
    /** (заряжается, заряд 0..1) или null, если батареи нет. */
    fun read(): Pair<Boolean, Float>? = try {
        when {
            "windows" in os -> Status().let { s -> if (kernel?.GetSystemPowerStatus(s) != true || s.percent.toInt() !in 0..100 || s.flag.toInt() and 128 != 0) null else (s.ac.toInt() == 1) to s.percent / 100f }
            "mac" in os -> ProcessBuilder("pmset", "-g", "batt").start().inputStream.bufferedReader().readText().let { t -> Regex("(\\d+)%").find(t)?.let { ("AC Power" in t) to it.groupValues[1].toInt() / 100f } }
            else -> java.io.File("/sys/class/power_supply").listFiles()?.firstOrNull { it.name.startsWith("BAT") }?.let { d -> (d.resolve("status").readText().trim() != "Discharging") to d.resolve("capacity").readText().trim().toInt() / 100f }
        }
    } catch (_: Throwable) { null }
}

/** Окно «Дополнения»: девять переключателей и настройки к ним. Все выключены, пока не включат. */
class Settings(private val fox: Fox, private val opt: Options, private val mem: Memory) {
    private val win = JFrame("Помогайка — дополнения")
    private val fresh = ArrayList<() -> Unit>()
    private fun refresh() { for (f in fresh) f() }
    private fun button(t: String, f: () -> Unit) = JButton(t).apply { addActionListener { f(); refresh() } }
    private fun left(vararg c: Component) = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2)).apply { isOpaque = false; alignmentX = 0f; c.forEach { add(it) } }
    private fun <T> pick(title: String, list: List<Pair<T, String>>, now: () -> T, set: (T) -> Unit): JPanel {
        val b = JComboBox(list.map { it.second }.toTypedArray()); b.selectedIndex = list.indexOfFirst { it.first == now() }.coerceAtLeast(0)
        b.addActionListener { if (b.selectedIndex >= 0) set(list[b.selectedIndex].first) }; return left(JLabel(title), b)
    }
    private fun note(f: () -> String) = JLabel().also { l -> fresh += { l.text = f() } }

    private fun more(f: Feature): List<JComponent> = when (f) {
        Feature.SOUND -> listOf(left(button("Послушать") { fox.sayHello() }))
        Feature.MEMORY -> listOf(left(note { val h = mem.usualHours(); if (mem.days == 0) "Пока только знакомится с тобой." else "Дней вместе: ${mem.days}." + if (h.isEmpty()) " Привычки ещё запоминает." else " Ждёт тебя в ${h.joinToString(", ") { "$it:00" }}." }))
        Feature.GROWTH -> listOf(left(note { val now = System.currentTimeMillis(); val g = if (opt.on(f)) mem.grown(now) else 0f; "Ему дней: ${mem.ageDays(now).toInt()}. " + if (g >= 1f) "Уже взрослый!" else "Подрос на ${(g * 100).toInt()}%." }, button("Снова малыш") { mem.born = System.currentTimeMillis(); fox.apply() }))
        Feature.CARE -> listOf(left(button("Покормить") { fox.play(Need("food")) }, button("Искупать") { fox.play(Need("bath")) }, button("Уложить") { fox.play(Need("bed")) }))
        Feature.GAMES -> listOf(left(button("Прятки") { fox.play(Need("hide")) }, button("Принеси мячик") { fox.play(Need("fetch")) }, button("Поймай хвост") { fox.play(Need("tail")) }))
        Feature.OUTFIT -> listOf(pick("Голова", Outfit.HEAD, { opt.head }) { opt.head = it; fox.apply() }, pick("Глаза", Outfit.EYES, { opt.eyes }) { opt.eyes = it; fox.apply() }, pick("Шея", Outfit.NECK, { opt.neck }) { opt.neck = it; fox.apply() },
            left(JCheckBox("На праздники переодевается сам", opt.holidays).apply { isOpaque = false; addActionListener { opt.holidays = isSelected; fox.apply() } }))
        Feature.FRIEND -> listOf(pick("Кто", PETS, { opt.friend(fox.pet) }) { opt.setFriend(it); fox.apply() })
        Feature.REMIND -> listOf(pick("Попить воды", Options.WATER.map { it to if (it == 0) "не напоминать" else "каждые $it мин" }, { opt.water }) { opt.water = it }, pick("Пора спать", Options.BED.map { it to it.ifEmpty { "не напоминать" } }, { opt.bed }) { opt.bed = it },
            pick("Урок", Options.LESSON.map { it to "$it мин" }, { opt.lesson }) { opt.lesson = it },
            left(button("") { opt.lessonEnd = if (opt.lessonEnd > System.currentTimeMillis()) 0L else System.currentTimeMillis() + opt.lesson * 60_000L }.also { b -> fresh += { val e = opt.lessonEnd; b.text = if (e > System.currentTimeMillis()) "Остановить таймер (до ${"%tR".format(e)})" else "Начать урок" } }))
        Feature.DEVICE -> listOf(left(note { if (Battery.read() == null) "Батареи нет, а барометра у компьютера не бывает: остаётся ночной колпак." else "Замечает зарядку, севшую батарею и ночь. Дождь — только на телефоне с барометром." }))
    }

    init {
        val root = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS); border = BorderFactory.createEmptyBorder(14, 16, 16, 16); background = Color(250, 248, 244) }
        root.add(JLabel("Сначала всё выключено. Включай, что нравится, — подействует сразу.").apply { alignmentX = 0f })
        for (f in Feature.entries) {
            val box = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS); isOpaque = false; alignmentX = 0f; border = BorderFactory.createEmptyBorder(0, 18, 0, 0) }
            more(f).forEach { it.alignmentX = 0f; box.add(it) }; box.isVisible = opt.on(f)
            root.add(Box.createVerticalStrut(10))
            root.add(JCheckBox(f.title.replace("телефон", "компьютер"), opt.on(f)).apply { isOpaque = false; alignmentX = 0f; font = font.deriveFont(Font.BOLD, 15f)
                addActionListener { opt.set(f, isSelected); if (f == Feature.REMIND && !isSelected) opt.lessonEnd = 0L; box.isVisible = isSelected; fox.apply(); refresh(); root.revalidate() } })
            root.add(JLabel("<html><div style='width:360px;color:#6b645c'>${f.about.replace(", перерыв", "").replace("видео, музыка или звонок", "видео или музыка").replace(", ночь и перемену погоды", " и ночь")}</div></html>").apply { alignmentX = 0f; border = BorderFactory.createEmptyBorder(0, 22, 0, 0) }); root.add(box)
        }
        refresh()
        win.contentPane = JScrollPane(root).apply { verticalScrollBar.unitIncrement = 18; horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER }
        win.setSize(520, min(760, screenBounds().height - 60)); win.setLocationRelativeTo(null); win.defaultCloseOperation = JFrame.HIDE_ON_CLOSE
    }
    fun show() { refresh(); win.isVisible = true; win.toFront() }
}
