package com.teamcargo.pomogayka

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.Switch
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.view.ViewGroup
import com.teamcargo.pomogayka.rig.Album
import com.teamcargo.pomogayka.rig.Coat
import com.teamcargo.pomogayka.rig.Feature
import com.teamcargo.pomogayka.rig.Habit
import com.teamcargo.pomogayka.rig.Memory
import com.teamcargo.pomogayka.rig.Options
import com.teamcargo.pomogayka.rig.Outfit
import com.teamcargo.pomogayka.rig.Sticker

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("pet_prefs", MODE_PRIVATE) }
    private lateinit var yardView: YardView
    private lateinit var master: Switch
    private lateinit var status: TextView
    private lateinit var allow: LinearLayout
    private lateinit var petCard: LinearLayout

    // цвета свои для светлой и тёмной темы, чтобы телефон не перекрашивал экран сам
    private val night by lazy { (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES }
    private val cBack get() = if (night) Color.rgb(28, 26, 24) else Color.rgb(248, 246, 242)
    private val cCard get() = if (night) Color.rgb(42, 39, 36) else Color.WHITE
    private val cButton get() = if (night) Color.rgb(61, 56, 52) else Color.rgb(241, 236, 229)
    private val cText get() = if (night) Color.rgb(241, 236, 230) else Color.rgb(48, 45, 42)
    private val cHint get() = if (night) Color.rgb(184, 175, 166) else Color.rgb(100, 94, 88)
    private val cAccent = Color.rgb(247, 149, 63)
    private val cOnAccent = Color.rgb(52, 28, 12)

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Health.watch(this)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cBack); if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false }

        // ---- всегда на виду: включить, выключить и полянка, где он гуляет
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(10)) }
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(label("Помогайка", 24f, cText)); status = label("", 14f, cHint); names.addView(status)
        master = switch("Питомец на экране", Power.on(this)) { on -> if (on != Power.on(this)) { if (on) enableAssistant() else turnOff() } }.apply { scaleX = 1.3f; scaleY = 1.3f }
        top.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); setPadding(0, 0, dp(10), 0)
            addView(names, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); addView(master); setOnClickListener { master.toggle() } })
        yardView = YardView(this, night).apply { setOnClickListener { if (!Power.on(this@MainActivity)) master.toggle() }; contentDescription = "Полянка"; addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { showYard() } } }
        // на низком экране (телефон лежит боком) полянка заняла бы всё место
        if (resources.configuration.screenHeightDp >= 480) top.addView(yardView, LinearLayout.LayoutParams(MATCH_PARENT, dp(146)).apply { topMargin = dp(10) })
        page.addView(top)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), dp(32)) }
        allow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; root.addView(allow)

        petCard = card(root, "Кто живёт на экране")
        fillPet()

        val play = card(root, "Поиграть")
        play.addView(row(tile("🤚", "Погладить", FloatingAssistantService.PET), tile("🧶", "Клубок", FloatingAssistantService.BALL_SWITCH), tile("🤪", "Прикол", FloatingAssistantService.GAG)))
        play.addView(spaced(row(tile("🧗", "Полазить", FloatingAssistantService.CLIMB), tile("🍿", "Кино вместе", FloatingAssistantService.WATCH), tile("👋", "Привет!", FloatingAssistantService.CALL))))

        val habits = card(root, "Как себя ведёт", "habits")
        for (h in Habit.entries) toggle(habits, h.title, h.about, opt.on(h)) { opt.set(h, it) }
        habits.addView(choiceOf("Характер", Personality.PRESETS.map { it.id to it.title }, { Personality.byId(prefs.getString("fox_char", null)).id }) { prefs.edit().putString("fox_char", it).apply() })
        habits.addView(label("Ласковый любит, когда гладят; любопытный изучает экран; игривый носится и охотится; соня много спит; стеснительный сначала отбегает, а потом подкрадывается.", 13f, cHint, top = 6))

        extras(root)

        val album = card(root, "Альбом открытий", "album"); val found = label("", 14f, cText); album.addView(found)
        val stickers = Sticker.entries.map { s -> s to label("", 14f, cHint, top = 8).also { album.addView(it) } }
        fresh += { val a = Album(PrefStore(prefs)); found.text = if (a.count == stickers.size) "Собраны все наклейки — ты лучший друг!" else "Открыто ${a.count} из ${stickers.size}. Играй с питомцем — появятся новые."
            for ((s, v) in stickers) { val has = a.has(s); v.text = if (has) "${s.icon}  ${s.title}" else "🔒  ${s.title} — ${s.hint}"; v.setTextColor(if (has) cText else cHint) } }

        val lines = card(root, "Видеть кнопки и чем ты занят", "lines")
        lines.addView(label("Без разрешения он лазает только по краям экрана и догадывается о твоих делах по частоте касаний. Если включить «Помогайка: лазанье по экрану» в специальных возможностях, увидит края кнопок, карточек и полей и точно поймёт, когда ты печатаешь, листаешь, читаешь или играешь. " +
            "Берутся только прямоугольники, место нажатия, сам факт печати или прокрутки и какого рода программа открыта — буквы, тексты и пароли не читаются, интернета у приложения нет.", 13f, cHint))
        val linesButton = button("") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Найди «Помогайка: лазанье по экрану» (на Xiaomi — в «Скачанных приложениях») и включи", Toast.LENGTH_LONG).show()
        }
        fresh += { linesButton.text = if (ScreenLinesService.enabled) "Видит ✓" else "Разрешить" }
        lines.addView(spaced(linesButton))

        val live = card(root, "Чтобы не пропадал", "live")
        val stopInfo = label("", 14f, cText)
        live.addView(stopInfo)
        live.addView(label("Телефоны (особенно Xiaomi) закрывают приложения в фоне. Разреши работу без ограничений и автозапуск — и питомец будет жить дальше. После перезагрузки телефона он возвращается сам.", 13f, cHint, top = 6))
        val batteryButton = button("") { allowBattery() }
        live.addView(spaced(row(batteryButton, button("Автозапуск") { openAutostart() })))
        fresh += {
            batteryButton.text = if ((getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)) "Без ограничений ✓" else "Не усыплять"
            val why = Health.lastStop(this); stopInfo.text = if (why == null) "" else "Последняя остановка: $why"; stopInfo.visibility = if (why == null) View.GONE else View.VISIBLE
        }

        val games = card(root, "Как играть", "help")
        games.addView(label("• Води пальцем туда-сюда по питомцу — погладишь, замурчит.\n" +
            "• Быстро смахни его в сторону — поймёт и секунд 5–10 туда не полезет.\n" +
            "• Веди пальцем от него подальше — побежит догонять.\n" +
            "• Долгое нажатие — взять на руки. Покачай — мурлычет, потряси сильно — закружится голова.\n" +
            "• Взял на руки и отпустил на взмахе — полетит, отскочит от края и встанет на лапы.\n" +
            "• Дважды тапни — достанет клубок, ещё раз дважды — уберёт. Клубок можно бросать, а чтобы убрать — перетащи в кружок внизу.\n" +
            "• Взял на руки — внизу появится корзинка. Опусти его туда: уснёт и через 15 секунд пропадёт.\n" +
            "• Включать и выключать можно прямо из шторки: добавь кнопку «Помогайка» в быстрые настройки (карандаш в шторке).\n" +
            "• Печатаешь, листаешь, читаешь, играешь или смотришь видео — подойдёт посмотреть, посидит рядом и убежит по своим делам. Под музыку танцует, а при звонке не мешает.\n" +
            "• Привязанность растёт от ласки и игр и сохраняется.", 14f, cHint))

        page.addView(ScrollView(this).apply { addView(root, MATCH_PARENT, WRAP_CONTENT) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        window.statusBarColor = cBack
        window.navigationBarColor = cBack
        if (!night) page.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(page)
        refresh()
    }

    /** Кто живёт и какого окраса. */
    private fun fillPet() {
        while (petCard.childCount > 1) petCard.removeViewAt(1)
        petCard.addView(row(*listOf("fox" to "🦊\nЛисёнок", "cat" to "🐱\nКотик", "dog" to "🐶\nСобачка").map { (id, title) ->
            button(title, accent = id == pet) { if (id != pet) { prefs.edit().putString("pet", id).apply(); fillPet(); restartAssistant(); refresh() } }.apply { textSize = 15f; setPadding(dp(2), dp(10), dp(2), dp(10)) } }.toTypedArray()))
        petCard.addView(choiceOf("Окрас", Coat.list(pet).map { it.id to it.title }, { Coat.of(pet, prefs.getString(Coat.key(pet), null)).id }, { id -> 0xFF000000.toInt() or Coat.of(pet, id).furLight.let { if (it == 0) 0xF27F2A else it } }) {
            prefs.edit().putString(Coat.key(pet), it).apply(); if (photo) restartAssistant(); refresh() })
        petCard.addView(nameRow())
        petCard.addView(choiceOf("Размер", Options.SIZES, { opt.size }) { if (it != opt.size) { opt.size = it; restartAssistant() } })
        if (pet == "fox") petCard.addView(choiceOf("Вид", listOf("cartoon" to "мультяшный", "photo" to "пушистый (прежний)"), { if (photo) "photo" else "cartoon" }) { prefs.edit().putString("fox_style", it).apply(); restartAssistant() })
    }
    /** Имя: нажал — написал. */
    private fun nameRow(): View = button("") {
        val edit = android.widget.EditText(this).apply { setText(opt.name); hint = "Например, Рыжик"; isSingleLine = true; filters = arrayOf(android.text.InputFilter.LengthFilter(16)); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS; setSelection(text.length) }
        val box = android.widget.FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(edit) }
        android.app.AlertDialog.Builder(this).setTitle("Как его зовут?").setView(box).setPositiveButton("Готово") { _, _ -> opt.name = edit.text.toString(); refresh() }.setNegativeButton("Отмена", null).show()
    }.also { b -> fresh += { b.text = if (opt.name == "") "✏️  Дать имя" else "✏️  ${opt.name}" }; spaced(b) }
    private val photo get() = pet == "fox" && prefs.getString("fox_style", "cartoon") == "photo"

    // ---------------------------------------------------------------- дополнения
    private val opt by lazy { Options(PrefStore(prefs)) }
    /** Обновить подписи, которые меняются сами: возраст, таймер, что запомнил. */
    private val fresh = ArrayList<() -> Unit>()
    private val featureSwitches = LinkedHashMap<Feature, Switch>()

    private fun extras(root: LinearLayout) {
        val c = card(root, "Дополнения")
        val count = label("", 13f, cHint); c.addView(count)
        fresh += { val n = Feature.entries.count { opt.on(it) }; count.text = if (n == 0) "Пока всё выключено. Включай, что нравится, — подействует сразу." else "Включено $n из ${Feature.entries.size}. Нажми на название — откроются настройки." }
        c.addView(spaced(row(button("Включить всё") { all(true) }, button("Выключить всё") { all(false) })))
        val icons = mapOf(Feature.SOUND to "🔊", Feature.MEMORY to "💛", Feature.GROWTH to "🍼", Feature.CARE to "🥣", Feature.GAMES to "🎾", Feature.OUTFIT to "🧣", Feature.FRIEND to "🐾", Feature.REMIND to "⏰", Feature.DEVICE to "🔋")
        for (f in Feature.entries) {
            val more = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            featureSwitches[f] = toggle(c, f.title, f.about, opt.on(f), icons[f] ?: "", more) { on ->
                opt.set(f, on); if (f == Feature.REMIND) { if (!on) opt.lessonEnd = 0L; FloatingAssistantService.setAlarm(this) }
                more.visibility = if (on && !bulk) View.VISIBLE else View.GONE; if (!bulk) refresh()
            }
            controls(f, more)
            c.addView(more, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private var bulk = false
    private fun all(on: Boolean) { bulk = true; featureSwitches.values.forEach { it.isChecked = on }; bulk = false; refresh() }

    private fun choice(name: String, list: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit) = choiceOf(name, list, get, null, set)
    private fun spaced(v: View) = v.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } }

    private fun controls(f: Feature, box: LinearLayout) {
        when (f) {
            Feature.SOUND -> box.addView(spaced(button("🔊  Послушать") { command(FloatingAssistantService.VOICE) }))
            Feature.MEMORY -> { val t = label("", 13f, cText, top = 6); box.addView(t)
                fresh += { val m = Memory(PrefStore(prefs)); val h = m.usualHours(); t.text = when { m.days == 0 -> "Пока только знакомится с тобой."; h.isEmpty() -> "Дней вместе: ${m.days}. Привычки ещё запоминает."; else -> "Дней вместе: ${m.days}. Ждёт тебя в ${h.joinToString(", ") { "$it:00" }}." } } }
            Feature.GROWTH -> { val t = label("", 13f, cText, top = 6); box.addView(t)
                fresh += { val m = Memory(PrefStore(prefs)); val g = if (opt.on(f)) m.grown(System.currentTimeMillis()) else 0f; t.text = "Ему дней: ${m.ageDays(System.currentTimeMillis()).toInt()}. " + if (g >= 1f) "Уже взрослый!" else "Подрос на ${(g * 100).toInt()}%." }
                box.addView(spaced(button("🍼  Снова малыш") { Memory(PrefStore(prefs)).born = System.currentTimeMillis(); refresh() })) }
            Feature.CARE -> box.addView(spaced(row(button("🥣\nПокормить") { command(FloatingAssistantService.FEED) }, button("🛁\nИскупать") { command(FloatingAssistantService.BATH) }, button("🌙\nУложить") { command(FloatingAssistantService.BED) })))
            Feature.GAMES -> box.addView(spaced(row(button("🙈\nПрятки") { command(FloatingAssistantService.HIDE) }, button("🎾\nПринеси") { command(FloatingAssistantService.FETCH) }, button("🌀\nХвост") { command(FloatingAssistantService.TAIL) })))
            Feature.OUTFIT -> { box.addView(choice("Голова", Outfit.HEAD, { opt.head }) { opt.head = it }); box.addView(choice("Глаза", Outfit.EYES, { opt.eyes }) { opt.eyes = it }); box.addView(choice("Шея", Outfit.NECK, { opt.neck }) { opt.neck = it })
                box.addView(choice("Праздничные наряды", listOf("1" to "сами", "0" to "не надо"), { if (opt.holidays) "1" else "0" }) { opt.holidays = it == "1" }) }
            Feature.FRIEND -> box.addView(choice("Кто", listOf("fox" to "🦊 лисёнок", "cat" to "🐱 котик", "dog" to "🐶 собачка"), { opt.friend(pet) }) { opt.setFriend(it) })
            Feature.REMIND -> {
                box.addView(choice("Попить воды", Options.WATER.map { "$it" to if (it == 0) "не напоминать" else "каждые $it мин" }, { "${opt.water}" }) { opt.water = it.toInt() })
                box.addView(choice("Пора спать", Options.BED.map { it to it.ifEmpty { "не напоминать" } }, { opt.bed }) { opt.bed = it })
                box.addView(choice("Перерыв", listOf(20, 25, 30, 45).map { "$it" to "каждые $it мин" }, { "${prefs.getInt("break_minutes", 25)}" }) { prefs.edit().putInt("break_minutes", it.toInt()).apply() })
                box.addView(choice("Урок", Options.LESSON.map { "$it" to "$it мин" }, { "${opt.lesson}" }) { opt.lesson = it.toInt(); refresh() })
                lateinit var go: Button
                go = button("") { opt.lessonEnd = if (opt.lessonEnd > System.currentTimeMillis()) 0L else System.currentTimeMillis() + opt.lesson * 60_000L; FloatingAssistantService.setAlarm(this); refresh() }
                fresh += { val e = opt.lessonEnd; go.text = if (e > System.currentTimeMillis()) "⏹  Остановить таймер (до ${android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(e))})" else "⏰  Начать урок" }
                box.addView(spaced(go)); box.addView(label("Время считается, пока экран включён. Таймер дозвонит, даже если питомец в корзинке.", 13f, cHint, top = 6))
            }
            Feature.DEVICE -> { val has = (getSystemService(SENSOR_SERVICE) as android.hardware.SensorManager).getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE) != null
                box.addView(label(if (has) "Барометр есть: если давление падает, достанет зонтик." else "Барометра в этом телефоне нет, поэтому дождь не угадает — остальное работает.", 13f, cText, top = 6)) }
        }
    }
    private fun refresh() {
        for (f in fresh) f()
        val on = Power.on(this); if (master.isChecked != on) master.isChecked = on
        val n = opt.name; status.text = if (!Power.allowed(this)) "Нужно одно разрешение" else (if (n == "") "" else "$n ") + if (on) (if (n == "") "Гуляет по экрану" else "гуляет по экрану") else if (n == "") "Спит в корзинке" else "спит в корзинке"
        yardView.pet(pet, prefs.getString(Coat.key(pet), null)); yardView.sleeper = !on
        // чего не хватает — сразу сверху, а если всё есть, место не занимает
        allow.removeAllViews()
        if (!Power.allowed(this)) allow.addView(spaced(button("Разрешить показ поверх других приложений", accent = true) { enableAssistant() }))
        if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) allow.addView(spaced(button("Разрешить кнопку «Позвать» в шторке") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }))
    }
    /** Включили, выключили или убрали в корзинку в другом месте — экран сразу это показывает. */
    private val onPrefs = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k == "pet_on" || k == "pet_away") window.decorView.post { refresh() } }

    // ---------------------------------------------------------------- кирпичики экрана
    private fun label(s: String, size: Float, color: Int, top: Int = 0) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); setPadding(0, dp(top), 0, 0)
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun paint(b: Button, accent: Boolean) {
        val ripple = ColorStateList.valueOf(if (night) 0x40FFFFFF else 0x22000000)
        b.background = RippleDrawable(ripple, shape(if (accent) cAccent else cButton, 14), null)
        b.setTextColor(if (accent) cOnAccent else cText)
    }

    private fun button(title: String, accent: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = title; textSize = 16f; isAllCaps = false; stateListAnimator = null
        minHeight = dp(52); minimumHeight = dp(52); minWidth = 0; minimumWidth = 0
        setPadding(dp(8), dp(10), dp(8), dp(10))
        paint(this, accent)
        setOnClickListener { onClick() }
    }
    private fun tile(icon: String, title: String, action: String) = button("$icon\n$title") { command(action) }.apply { textSize = 14f; setPadding(dp(2), dp(10), dp(2), dp(10)) }

    private fun switch(name: String, on: Boolean, set: (Boolean) -> Unit) = Switch(this).apply {
        isChecked = on; contentDescription = name
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(cAccent, if (night) Color.rgb(150, 143, 136) else Color.rgb(250, 248, 245)))
        trackTintList = ColorStateList(states, intArrayOf(cAccent, if (night) Color.rgb(120, 113, 106) else Color.rgb(170, 163, 156)))
        setOnCheckedChangeListener { _, v -> set(v) }
    }

    /** Строка «название, пояснение — переключатель». Нажатие на текст открывает настройки, если они есть, а иначе переключает. */
    private fun toggle(box: LinearLayout, title: String, about: String, on: Boolean, icon: String = "", more: View? = null, set: (Boolean) -> Unit): Switch {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); setPadding(0, dp(6), 0, dp(6)) }
        val name = label("", 16f, cText); val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(12), 0) }
        val sw = switch(title, on, set)
        fun title() { name.text = (if (icon == "") "" else "$icon  ") + title + if (more == null || !sw.isChecked) "" else if (more.visibility == View.VISIBLE) "  ▴" else "  ▾" }
        texts.addView(name); texts.addView(label(about, 13f, cHint, top = 2))
        texts.setOnClickListener { if (more == null || !sw.isChecked) sw.toggle() else more.visibility = if (more.visibility == View.VISIBLE) View.GONE else View.VISIBLE; if (more != null && sw.isChecked) refresh(); title() }
        fresh += { title() }; title()
        line.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); line.addView(sw)
        box.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        return sw
    }

    /** Выбор из нескольких: видно всё сразу, выбранное — яркое. [color] — кружок цвета перед названием. */
    private fun choiceOf(name: String, list: List<Pair<String, String>>, get: () -> String, color: ((String) -> Int)? = null, set: (String) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; box.addView(label(name, 14f, cHint, top = 12))
        val flow = Flow(this, dp(8)); val chips = ArrayList<Pair<String, Button>>()
        fun show() { val v = get(); for ((id, b) in chips) { paint(b, id == v); b.isSelected = id == v } }
        for ((id, title) in list) {
            val b = button(title) { set(id); show() }.apply { textSize = 14f; minHeight = dp(44); minimumHeight = dp(44); setPadding(dp(14), dp(6), dp(14), dp(6)) }
            if (color != null) { b.setCompoundDrawables(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color(id)); setStroke(dp(1), 0x55000000); setSize(dp(16), dp(16)); setBounds(0, 0, dp(16), dp(16)) }, null, null, null); b.compoundDrawablePadding = dp(8) }
            chips += id to b; flow.addView(b)
        }
        show(); fresh += { show() }
        box.addView(flow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }); return box
    }

    /** Кнопки в ряд, одинаковой ширины и высоты. */
    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        for ((i, v) in views.withIndex()) addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = dp(10) })
    }

    /** Карточка. С [fold] — сворачивается нажатием на заголовок и запоминает, как её оставили. */
    private fun card(root: LinearLayout, title: String, fold: String? = null): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = shape(cCard, 20); setPadding(dp(16), dp(10), dp(16), dp(14)) }
        root.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        val name = label(title, 18f, cText).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = dp(44) }; box.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (fold == null) return box
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; box.addView(inner); val key = "ui_open_$fold"
        fun show() { val open = prefs.getBoolean(key, false); inner.visibility = if (open) View.VISIBLE else View.GONE; name.text = title + if (open) "  ▴" else "  ▾" }
        name.setOnClickListener { prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply(); show() }; show()
        return inner
    }

    // ---------------------------------------------------------------- действия
    private val pet get() = prefs.getString("pet", "fox") ?: "fox"

    private fun command(action: String) { if (!Power.allowed(this)) enableAssistant() else if (Power.on(this)) Power.send(this, action) else Power.turnOn(this) }

    /** Место полянки на экране — питомец гуляет по ней, пока приложение открыто. */
    private fun showYard() {
        if (!open || yardView.parent == null || yardView.height == 0) { yard = null; return }
        val at = IntArray(2); yardView.getLocationOnScreen(at); yard = floatArrayOf(at[0].toFloat(), at[1].toFloat(), (at[0] + yardView.width).toFloat(), (at[1] + yardView.height - dp(4)).toFloat())
    }

    override fun onPause() { open = false; yard = null; prefs.unregisterOnSharedPreferenceChangeListener(onPrefs); super.onPause() }

    companion object {
        private var open = false
        /** Полянка (лево, верх, право, низ), если открыто само приложение: там питомец никому не мешает. */
        @Volatile var yard: FloatArray? = null; private set
    }

    override fun onResume() {
        super.onResume(); open = true; prefs.registerOnSharedPreferenceChangeListener(onPrefs)
        // вернулись из настроек с разрешением — включается сразу, второй раз нажимать не надо
        if (wantOn && Power.allowed(this)) { wantOn = false; Power.turnOn(this) }
        // питомец был включён, но телефон его закрыл — возвращаем
        else if (Power.on(this)) Power.send(this, null)
        refresh(); yardView.post { showYard() }
    }
    private var wantOn = false

    private fun allowBattery() {
        try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) { openDetails() }
    }

    /** Настройка автозапуска Xiaomi; на других телефонах — страница приложения. */
    private fun openAutostart() {
        try {
            startActivity(Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        } catch (_: Exception) { openDetails() }
    }

    private fun openDetails() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    /** Другой питомец: помощник перезапускается. Выключенного не включает — покажется на полянке. */
    private fun restartAssistant() {
        if (!Power.on(this)) return
        stopService(Intent(this, FloatingAssistantService::class.java)); Power.send(this, null)
    }

    private fun enableAssistant() {
        if (!Power.allowed(this)) {
            wantOn = true; master.isChecked = false
            Toast.makeText(this, "Включи «Помогайка» и вернись — питомец выйдет сам", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        Power.turnOn(this)
    }

    private fun turnOff() { Power.turnOff(this); Toast.makeText(this, "Уснёт и через 15 секунд пропадёт", Toast.LENGTH_SHORT).show() }
}
