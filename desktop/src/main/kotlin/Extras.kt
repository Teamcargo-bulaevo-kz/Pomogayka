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
    fun play(sound: () -> ShortArray, volume: Float) {
        if (alive.get() >= 5) return
        alive.incrementAndGet(); usedAt = nowMs() + 1500L      // точнее — когда звук посчитан
        pool.execute {
            try {
                val pcm = sound(); usedAt = nowMs() + pcm.size * 1000L / Voice.RATE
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
        text = s; until = nowMs() + 2200 + 60 * s.length
        val m = panel.getFontMetrics(font); val out = ArrayList<String>(); var cur = ""
        for (word in s.split(' ')) { val t = if (cur == "") word else "$cur $word"; if (m.stringWidth(t) > 240 && cur != "") { out += cur; cur = word } else cur = t }
        lines = out + cur; win.setSize(lines.maxOf { m.stringWidth(it) } + 28, lines.size * m.height + 18); panel.repaint()
    }
    /** Держится над головой: (x, y) — земля под питомцем. */
    fun update(x: Float, y: Float) {
        val see = nowMs() < until
        if (see) { val b = screenBounds(); val top = (y - W * 0.86f - win.height).toInt(); win.setLocation((x - win.width / 2f).toInt().coerceIn(b.x + 4, max(b.x + 4, b.maxX.toInt() - win.width - 4)), if (top > b.y) top else y.toInt() + 8) }
        if (see != win.isVisible) win.isVisible = see
    }
}

/** Второй зверёк в своём окне. */
class Friend(pet: String, coat: String?, x: Float, y: Float, area: () -> FloatArray, private val hand: (Point, Float) -> MouseAdapter?, private val look: (Buddy) -> Unit) {
    val buddy = Buddy(pet, coat, x, y, W.toFloat(), area)
    private val sheet = Sheet()
    private val win = transparentWindow(W, H)
    private var hold = false; private var path = 0f; private var last = Point(); private var down = Point()
    private val panel = object : JPanel() {
        init { isOpaque = true }
        override fun paintComponent(g0: Graphics) = sheet.paint(g0 as Graphics2D, width, height) { g ->
            g.translate(W / 2.0, GROUND.toDouble()); g.scale(S.toDouble(), S.toDouble()); g.translate(-200.0, -392.0); buddy.rig.draw(sheet.canvas)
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
    private val beat = Beat()
    private fun place() { win.moveTo((buddy.x - W / 2f).roundToInt(), (buddy.y - GROUND).roundToInt()) }
    fun update(dt: Float) { look(buddy); buddy.update(dt); place(); val r = buddy.rig; if (beat.due(if (r.lively || r.speed > 1f || r.hang > 0f) 0 else if (r.sleep > 0.5f) 60 else 28)) panel.repaint() }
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

/**
 * Запуск вместе с Windows: одна строчка в настройках самого пользователя (HKCU\\…\\Run), которую видно и в Диспетчере задач.
 * Появляется, только если включить переключатель; выключил — исчезает.
 */
object Autostart {
    private interface Reg : Library {
        fun RegSetKeyValueW(key: com.sun.jna.Pointer, path: com.sun.jna.WString, name: com.sun.jna.WString, type: Int, data: com.sun.jna.WString, bytes: Int): Int
        fun RegDeleteKeyValueW(key: com.sun.jna.Pointer, path: com.sun.jna.WString, name: com.sun.jna.WString): Int
        fun RegGetValueW(key: com.sun.jna.Pointer, path: com.sun.jna.WString, name: com.sun.jna.WString, flags: Int, type: com.sun.jna.Pointer?, data: com.sun.jna.Pointer?, bytes: com.sun.jna.ptr.IntByReference): Int
    }
    private fun w(s: String) = com.sun.jna.WString(s)
    private val user = com.sun.jna.Pointer.createConstant(0xFFFFFFFF80000001uL.toLong())      // HKEY_CURRENT_USER
    private const val PATH = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"; private const val NAME = "Pomogayka"
    private val reg by lazy { if ("windows" in System.getProperty("os.name").lowercase()) try { Native.load("advapi32", Reg::class.java) } catch (_: Throwable) { null } else null }
    /** Где лежит сама программа; нет — запущена не из установленной, включать нечего. */
    private val exe: String? get() = System.getProperty("jpackage.app-path")
    val can get() = exe != null && reg != null
    var on: Boolean
        get() = try { reg?.RegGetValueW(user, w(PATH), w(NAME), 2, null, null, com.sun.jna.ptr.IntByReference()) == 0 } catch (_: Throwable) { false }
        set(v) { try { val e = exe ?: return; val line = "\"$e\""; if (v) reg?.RegSetKeyValueW(user, w(PATH), w(NAME), 1, w(line), (line.length + 1) * 2) else reg?.RegDeleteKeyValueW(user, w(PATH), w(NAME)) } catch (_: Throwable) {} }
    /** Проверка: включается, выключается и возвращает как было. */
    fun check(): Boolean { val was = on; on = true; val a = on; on = false; val b = !on; if (was) on = true; println("автозапуск: можно $can, включился $a, выключился $b"); return can && a && b }
}

/** Кружок наклейки: открыта или ещё нет. */
class Dot(private val on: Boolean) : Icon {
    override fun getIconWidth() = 18; override fun getIconHeight() = 18
    override fun paintIcon(c: Component, g0: Graphics, x: Int, y: Int) {
        val g = g0.create() as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = if (on) Color(247, 149, 63) else Color(222, 216, 208); g.fillOval(x, y, 18, 18)
        if (on) { g.color = Color.WHITE; g.stroke = BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.drawPolyline(intArrayOf(x + 5, x + 8, x + 13), intArrayOf(y + 9, y + 12, y + 6), 3) }; g.dispose()
    }
}

/** Переключатель вместо галочки: сразу видно, включено или нет. */
class SwitchIcon(private val on: Boolean, private val h: Int = 22) : Icon {
    override fun getIconWidth() = h * 2; override fun getIconHeight() = h
    override fun paintIcon(c: Component, g0: Graphics, x: Int, y: Int) {
        val g = g0.create() as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); val w = iconWidth - 4f
        g.color = if (on) Color(247, 149, 63) else Color(190, 183, 175); g.fill(RoundRectangle2D.Float(x.toFloat(), y.toFloat(), w, h.toFloat(), h.toFloat(), h.toFloat()))
        g.color = Color.WHITE; g.fillOval((x + if (on) w - h + 3 else 3f).toInt(), y + 3, h - 6, h - 6)
        if (c.isFocusOwner) { g.color = Color(90, 70, 50, 140); g.draw(RoundRectangle2D.Float(x.toFloat(), y.toFloat(), w - 1, h - 1f, h.toFloat(), h.toFloat())) }; g.dispose()
    }
}

/** Кнопка в стиле питомца; [dot] — кружок цвета. Выбранная — оранжевая. */
class Chip(t: String, private val dot: Color? = null) : JToggleButton(t) {
    init { isContentAreaFilled = false; isFocusPainted = false; isBorderPainted = false; isOpaque = false; font = font.deriveFont(Font.PLAIN, 14f); foreground = Color(48, 45, 42); border = BorderFactory.createEmptyBorder(8, if (dot == null) 14 else 34, 8, 14); cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) }
    override fun paintComponent(g0: Graphics) {
        val g = g0.create() as Graphics2D; g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = if (isSelected) Color(247, 149, 63) else if (model.isPressed) Color(222, 214, 204) else if (model.isRollover) Color(233, 226, 217) else Color(241, 236, 229)
        g.fill(RoundRectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat(), 20f, 20f))
        if (dot != null) { g.color = dot; g.fillOval(12, height / 2 - 7, 14, 14); g.color = Color(0, 0, 0, 90); g.drawOval(12, height / 2 - 7, 14, 14) }
        if (isFocusOwner) { g.color = Color(90, 70, 50, 140); g.draw(RoundRectangle2D.Float(1f, 1f, width - 3f, height - 3f, 18f, 18f)) }
        super.paintComponent(g); g.dispose()
    }
}

/** Окно настроек: большой выключатель, кто живёт, повадки и девять дополнений (выключены, пока не включат). */
class Settings(private val fox: Fox, private val opt: Options, private val mem: Memory) {
    private val win = JFrame("Помогайка — настройки")
    private val fresh = ArrayList<() -> Unit>()
    private fun refresh() { for (f in fresh) f() }
    val visible get() = win.isVisible
    var onClose: () -> Unit = {}
    private fun switch(t: String, now: () -> Boolean, size: Int = 22, set: (Boolean) -> Unit) = JCheckBox(t).apply { isOpaque = false; alignmentX = 0f; icon = SwitchIcon(false, size); selectedIcon = SwitchIcon(true, size); iconTextGap = 10; isFocusPainted = false
        font = font.deriveFont(Font.BOLD, 15f); isSelected = now(); addActionListener { set(isSelected); refresh() }; fresh += { if (isSelected != now()) isSelected = now() } }
    private fun head(t: String) = JLabel(t).apply { alignmentX = 0f; font = font.deriveFont(Font.BOLD, 17f); border = BorderFactory.createEmptyBorder(16, 0, 6, 0) }
    private fun about(t: String) = JLabel("<html><div style='width:315px;color:#6b645c'>$t</div></html>").apply { alignmentX = 0f; border = BorderFactory.createEmptyBorder(0, 54, 6, 0) }
    private fun button(t: String, f: () -> Unit) = Chip(t).apply { addActionListener { isSelected = false; f(); refresh() } }
    private fun left(vararg c: Component) = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2)).apply { isOpaque = false; alignmentX = 0f; c.forEach { add(it) } }
    private fun <T> pick(title: String, list: List<Pair<T, String>>, now: () -> T, set: (T) -> Unit): JPanel {
        val b = JComboBox(list.map { it.second }.toTypedArray()); b.selectedIndex = list.indexOfFirst { it.first == now() }.coerceAtLeast(0)
        b.addActionListener { if (b.selectedIndex >= 0) set(list[b.selectedIndex].first) }; return left(JLabel(title), b)
    }
    private fun note(f: () -> String) = JLabel().also { l -> fresh += { l.text = f() } }

    private fun more(f: Feature): List<JComponent> = when (f) {
        Feature.SOUND -> listOf(left(button("Послушать") { fox.sayHello() }))
        Feature.MEMORY -> listOf(left(note { val h = mem.usualHours(); if (mem.days == 0) "Пока только знакомится с тобой." else "Дней вместе: ${mem.days}." + if (h.isEmpty()) " Привычки ещё запоминает." else " Ждёт тебя в ${h.joinToString(", ") { "$it:00" }}." }))
        Feature.GROWTH -> listOf(left(note { val now = nowMs(); val g = if (opt.on(f)) mem.grown(now) else 0f; "Ему дней: ${mem.ageDays(now).toInt()}. " + if (g >= 1f) "Уже взрослый!" else "Подрос на ${(g * 100).toInt()}%." }, button("Снова малыш") { mem.born = nowMs(); fox.apply() }))
        Feature.CARE -> listOf(left(button("Покормить") { fox.play(Need("food")) }, button("Искупать") { fox.play(Need("bath")) }, button("Уложить") { fox.play(Need("bed")) }))
        Feature.GAMES -> listOf(left(button("Прятки") { fox.play(Need("hide")) }, button("Принеси мячик") { fox.play(Need("fetch")) }, button("Поймай хвост") { fox.play(Need("tail")) }))
        Feature.OUTFIT -> listOf(pick("Голова", Outfit.HEAD, { opt.head }) { opt.head = it; fox.apply() }, pick("Глаза", Outfit.EYES, { opt.eyes }) { opt.eyes = it; fox.apply() }, pick("Шея", Outfit.NECK, { opt.neck }) { opt.neck = it; fox.apply() },
            left(JCheckBox("На праздники переодевается сам", opt.holidays).apply { isOpaque = false; addActionListener { opt.holidays = isSelected; fox.apply() } }))
        Feature.FRIEND -> listOf(pick("Кто", PETS, { opt.friend(fox.pet) }) { opt.setFriend(it); fox.apply() })
        Feature.REMIND -> listOf(pick("Попить воды", Options.WATER.map { it to if (it == 0) "не напоминать" else "каждые $it мин" }, { opt.water }) { opt.water = it }, pick("Пора спать", Options.BED.map { it to it.ifEmpty { "не напоминать" } }, { opt.bed }) { opt.bed = it },
            pick("Урок", Options.LESSON.map { it to "$it мин" }, { opt.lesson }) { opt.lesson = it },
            left(button("") { opt.lessonEnd = if (opt.lessonEnd > nowMs()) 0L else nowMs() + opt.lesson * 60_000L }.also { b -> fresh += { val e = opt.lessonEnd; b.text = if (e > nowMs()) "Остановить таймер (до ${"%tR".format(e)})" else "Начать урок" } }))
        Feature.DEVICE -> listOf(left(note { if (Battery.read() == null) "Батареи нет, а барометра у компьютера не бывает: остаётся ночной колпак." else "Замечает зарядку, севшую батарею и ночь. Дождь — только на телефоне с барометром." }))
    }

    init {
        val root = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS); border = BorderFactory.createEmptyBorder(14, 16, 16, 16); background = Color(250, 248, 244) }
        root.add(switch("Питомец на экране", { fox.on }, 34) { fox.power(it) }.apply { font = font.deriveFont(Font.BOLD, 20f) })
        root.add(about("Выключишь — уснёт в корзинке и через 15 секунд пропадёт. Включишь — вылезет."))

        root.add(head("Кто живёт на экране"))
        val pets = left(); for ((id, t) in PETS) pets.add(Chip(t).apply { addActionListener { if (fox.pet != id) fox.setPet(id); refresh() }; fresh += { isSelected = fox.pet == id } }); root.add(pets)
        val coats = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS); isOpaque = false; alignmentX = 0f }; root.add(coats); var shown = ""; val marks = ArrayList<Pair<String, Chip>>()
        fresh += {
            if (shown != fox.pet) { shown = fox.pet; coats.removeAll(); marks.clear()
                for (part in Coat.list(shown).chunked(3)) coats.add(left(*part.map { c -> Chip(c.title, Color(if (c.furLight == 0) 0xF27F2A else c.furLight)).apply { addActionListener { fox.setCoat(c.id); refresh() } }.also { marks += c.id to it } }.toTypedArray())); coats.revalidate(); coats.repaint() }
            val now = Coat.of(shown, prefs.get(Coat.key(shown), null)).id; marks.forEach { (id, b) -> b.isSelected = id == now }
        }
        val name = JTextField(opt.name, 14).apply { addActionListener { fox.rename(text); text = opt.name }; addFocusListener(object : java.awt.event.FocusAdapter() { override fun focusLost(e: java.awt.event.FocusEvent) { fox.rename(text); text = opt.name } }) }
        root.add(left(JLabel("Как зовут"), name, button("Готово") { fox.rename(name.text); name.text = opt.name }))
        root.add(pick("Размер", Options.SIZES, { opt.size }) { fox.setSize(it) })
        root.add(left(button("Погладить") { fox.petHim() }, button("Клубок") { if (fox.ball == null) fox.throwBall() else fox.removeBall() }, button("Прикол") { fox.prank() }, button("Полазить") { fox.climb() }))

        if (Autostart.can) { root.add(Box.createVerticalStrut(8)); root.add(switch("Запускаться вместе с компьютером", { Autostart.on }) { Autostart.on = it }); root.add(about("Включишь компьютер — питомец сам вылезет из корзинки.")) }

        root.add(head("Как себя ведёт"))
        for (h in Habit.entries) { root.add(switch(h.title.replace("пальцем", "курсором"), { opt.on(h) }) { opt.set(h, it) }); root.add(about(h.about.replace("туда, где ты трогаешь экран", "за мышкой").replace("кнопкам и карточкам", "краям окон"))) }

        root.add(head("Дополнения")); val rows = ArrayList<Pair<Feature, (Boolean) -> Unit>>()
        root.add(left(button("Включить всё") { rows.forEach { it.second(true) } }, button("Выключить всё") { rows.forEach { it.second(false) } }))
        for (f in Feature.entries) {
            val box = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS); isOpaque = false; alignmentX = 0f; border = BorderFactory.createEmptyBorder(0, 48, 0, 0) }
            more(f).forEach { it.alignmentX = 0f; box.add(it) }; fresh += { if (box.isVisible != opt.on(f)) { box.isVisible = opt.on(f); root.revalidate() } }
            val set = { v: Boolean -> opt.set(f, v); if (f == Feature.REMIND && !v) opt.lessonEnd = 0L; fox.apply() }; rows += f to set
            root.add(Box.createVerticalStrut(8)); root.add(switch(f.title.replace("телефон", "компьютер"), { opt.on(f) }, set = set))
            root.add(about(f.about.replace(", перерыв", "").replace("видео, музыка или звонок", "видео или музыка").replace(", ночь и перемену погоды", " и ночь"))); root.add(box)
        }
        root.add(head("Альбом открытий")); val album = fox.life.album
        root.add(left(note { if (album.count == Sticker.entries.size) "Собраны все наклейки — ты лучший друг!" else "Открыто ${album.count} из ${Sticker.entries.size}. Играй с питомцем — появятся новые." }))
        for (s in Sticker.entries) { val l = JLabel().apply { alignmentX = 0f; border = BorderFactory.createEmptyBorder(3, 6, 3, 0) }; root.add(l)
            fresh += { val has = album.has(s); l.icon = Dot(has); l.iconTextGap = 10; l.text = "<html><div style='width:350px'>" + (if (has) "<b>${s.title}</b>" else "<span style='color:#6b645c'>${s.title} — ${s.hint}</span>") + "</div></html>" } }
        refresh()
        win.contentPane = JScrollPane(root).apply { verticalScrollBar.unitIncrement = 18; horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER }
        win.setSize(520, min(760, screenBounds().height - 60)); win.setLocationRelativeTo(null); win.defaultCloseOperation = JFrame.HIDE_ON_CLOSE
        win.addWindowListener(object : java.awt.event.WindowAdapter() { override fun windowClosing(e: java.awt.event.WindowEvent) = onClose() })
        Timer(600) { if (win.isVisible) refresh() }.start()      // убрали мышкой или из меню — переключатель это покажет
    }
    fun show() { refresh(); win.isVisible = true; win.toFront() }
}
