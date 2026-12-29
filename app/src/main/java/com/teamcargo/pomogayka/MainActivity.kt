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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.teamcargo.pomogayka.rig.Coat

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("pet_prefs", MODE_PRIVATE) }
    private val petButtons = LinkedHashMap<String, Button>()
    private lateinit var petTitle: TextView
    private lateinit var coatButton: Button
    private lateinit var styleButton: Button
    private lateinit var linesButton: Button
    private lateinit var batteryButton: Button
    private lateinit var stopInfo: TextView
    private lateinit var notifyButton: Button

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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }
        root.addView(label("Помогайка", 28f, cText))
        root.addView(label("Маленький спутник, который живёт поверх других приложений.", 15f, cHint, top = 4))

        // главное — всегда сверху
        root.addView(row(
            button("Позвать", accent = true) { enableAssistant() },
            button("В корзинку") {
                if (!prefs.getBoolean("pet_away", false) && Settings.canDrawOverlays(this)) {
                    startService(Intent(this, FloatingAssistantService::class.java).setAction(FloatingAssistantService.BASKET))
                    Toast.makeText(this, "Уснёт и через 15 секунд пропадёт. Позвать — кнопкой в шторке или здесь", Toast.LENGTH_LONG).show()
                }
            }
        ).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(16) })

        notifyButton = button("Разрешить кнопку «Позвать» в шторке") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } }
        root.addView(notifyButton)

        val pets = card(root, "Кто живёт на экране")
        for ((id, title) in listOf("fox" to "🦊\nЛисёнок", "cat" to "🐱\nКотик", "dog" to "🐶\nСобачка"))
            petButtons[id] = button(title) { prefs.edit().putString("pet", id).apply(); updateSelected(); restartAssistant() }
        pets.addView(row(*petButtons.values.toTypedArray()))

        val play = card(root, "Поиграть")
        play.addView(row(button("🤚\nПогладить") { command(FloatingAssistantService.PET) }, button("🧶\nДать клубок") { command(FloatingAssistantService.BALL) },
            button("🧺\nУбрать клубок") { command(FloatingAssistantService.BALL_OFF) }))

        play.addView(button("🤪  Прикол") { command(FloatingAssistantService.GAG) }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } })
        play.addView(button("🍿  Смотреть кино вместе (вкл/выкл)") { command(FloatingAssistantService.WATCH) }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } })
        play.addView(button("🧗  Полазить по экрану") { command(FloatingAssistantService.CLIMB) }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } })

        val lines = card(root, "Видеть полоски и чем ты занят")
        lines.addView(label("Без разрешения он лазает только по краям экрана и догадывается о твоих делах по частоте касаний. Если включить «Помогайка: лазанье по экрану» в специальных возможностях, увидит края кнопок, карточек и полей и точно поймёт, когда ты печатаешь или листаешь. " +
            "Берутся только прямоугольники, место нажатия и сам факт печати или прокрутки — буквы, тексты и пароли не читаются, интернета у приложения нет.", 13f, cHint))
        linesButton = button("") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Найди «Помогайка: лазанье по экрану» (на Xiaomi — в «Скачанных приложениях») и включи", Toast.LENGTH_LONG).show()
        }.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) } }
        lines.addView(linesButton)

        val live = card(root, "Чтобы не пропадал")
        stopInfo = label("", 14f, cText)
        live.addView(stopInfo)
        live.addView(label("Телефоны (особенно Xiaomi) закрывают приложения в фоне. Разреши работу без ограничений и автозапуск — и питомец будет жить дальше.", 13f, cHint, top = 6))
        batteryButton = button("") { allowBattery() }
        live.addView(row(batteryButton, button("Автозапуск") { openAutostart() }).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10) })

        val fox = card(root, "Лисёнок")
        petTitle = fox.getChildAt(0) as TextView
        fox.addView(cycler("Характер", { Personality.byId(prefs.getString("fox_char", null)).title }) {
            val list = Personality.PRESETS
            val i = list.indexOf(Personality.byId(prefs.getString("fox_char", null)))
            prefs.edit().putString("fox_char", list[(i + 1) % list.size].id).apply()
            restartAssistant()
        })
        fox.addView(label("Ласковый любит, когда гладят; любопытный изучает экран; игривый носится и охотится; соня много спит; стеснительный сначала отбегает, а потом подкрадывается.", 13f, cHint, top = 6))
        coatButton = cycler("Окрас", { Coat.of(pet, prefs.getString(Coat.key(pet), null)).title }) {
            val list = Coat.list(pet)
            val i = list.indexOf(Coat.of(pet, prefs.getString(Coat.key(pet), null)))
            prefs.edit().putString(Coat.key(pet), list[(i + 1) % list.size].id).apply()
            restartAssistant()
        }
        fox.addView(coatButton)
        styleButton = cycler("Вид", { if (prefs.getString("fox_style", "cartoon") == "photo") "пушистый (прежний)" else "мультяшный" }) {
            prefs.edit().putString("fox_style", if (prefs.getString("fox_style", "cartoon") == "photo") "cartoon" else "photo").apply()
            restartAssistant()
        }
        fox.addView(styleButton)

        val games = card(root, "Как играть")
        games.addView(label("• Води пальцем туда-сюда по питомцу — погладишь, замурчит.\n" +
            "• Быстро смахни его в сторону — поймёт и секунд 5–10 туда не полезет.\n" +
            "• Веди пальцем подальше — побежит догонять.\n" +
            "• Долгое нажатие — взять на руки. Покачай — мурлычет, потряси сильно — закружится голова.\n" +
            "• Дважды тапни — достанет клубок, ещё раз дважды — уберёт. Клубок можно бросать, а чтобы убрать — перетащи в кружок внизу.\n" +
            "• Взял на руки — внизу появится корзинка. Опусти его туда: уснёт и через 15 секунд пропадёт. Позвать — кнопкой в шторке.\n" +
            "• Печатаешь, листаешь ленту или смотришь видео — садится в уголок и делает то же самое.\n" +
            "• Привязанность растёт от ласки и игр и сохраняется.", 14f, cHint))

        val rest = card(root, "Напоминания о перерыве")
        rest.addView(cycler("Каждые", { "${prefs.getInt("break_minutes", 25)} минут" }) {
            val options = listOf(20, 25, 30, 45)
            val i = options.indexOf(prefs.getInt("break_minutes", 25)).coerceAtLeast(0)
            prefs.edit().putInt("break_minutes", options[(i + 1) % options.size]).apply()
        })
        rest.addView(label("Питомец предложит паузу на 5 минут. Считается время с разблокированным экраном, пока Помогайка работает. Это оценка, а не точная статистика.", 13f, cHint, top = 6))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(cBack)
            isFillViewport = true
            addView(root, MATCH_PARENT, WRAP_CONTENT)
            if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
        }
        window.statusBarColor = cBack
        window.navigationBarColor = cBack
        if (!night) scroll.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(scroll)
        updateSelected()
    }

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

    /** Кнопка «Название: значение» — каждое нажатие переключает на следующее. */
    private fun cycler(name: String, value: () -> String, next: () -> Unit): Button {
        lateinit var b: Button
        b = button("$name: ${value()}") { next(); b.text = "$name: ${value()}" }
        b.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        return b
    }

    /** Кнопки в ряд, одинаковой ширины и высоты. */
    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        for ((i, v) in views.withIndex()) addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = dp(10) })
    }

    private fun card(root: LinearLayout, title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(cCard, 20)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        addView(label(title, 18f, cText).apply { setPadding(0, 0, 0, dp(8)); gravity = Gravity.START })
        root.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
    }

    // ---------------------------------------------------------------- действия
    private val pet get() = prefs.getString("pet", "fox") ?: "fox"

    private fun command(action: String) {
        if (!Settings.canDrawOverlays(this)) { enableAssistant(); return }
        startService(Intent(this, FloatingAssistantService::class.java).setAction(action))
    }

    override fun onResume() {
        super.onResume()
        notifyButton.visibility = if (getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) View.GONE else View.VISIBLE
        linesButton.text = if (ScreenLinesService.enabled) "Полоски видит ✓" else "Разрешить видеть полоски"
        val free = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
        batteryButton.text = if (free) "Без ограничений ✓" else "Не усыплять"
        val why = Health.lastStop(this)
        stopInfo.text = if (why == null) "" else "Последняя остановка: $why"
        stopInfo.visibility = if (why == null) View.GONE else View.VISIBLE
        // питомец был включён, но телефон его закрыл — возвращаем
        if (prefs.getBoolean("pet_on", false) && Settings.canDrawOverlays(this)) startService(Intent(this, FloatingAssistantService::class.java))
    }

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

    private fun updateSelected() {
        for ((id, b) in petButtons) paint(b, id == pet)
        petTitle.text = when (pet) { "cat" -> "Котик"; "dog" -> "Собачка"; else -> "Лисёнок" }
        coatButton.text = "Окрас: " + Coat.of(pet, prefs.getString(Coat.key(pet), null)).title
        styleButton.visibility = if (pet == "fox") View.VISIBLE else View.GONE
    }

    /** Перезапустить помощника, чтобы настройка применилась сразу. */
    private fun restartAssistant() {
        if (!Settings.canDrawOverlays(this)) return
        stopService(Intent(this, FloatingAssistantService::class.java))
        // спал в корзинке — новый питомец вылезет из неё
        startService(Intent(this, FloatingAssistantService::class.java).apply { if (prefs.getBoolean("pet_away", false)) action = FloatingAssistantService.CALL })
    }

    private fun enableAssistant() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Разреши показ поверх других окон, вернись и нажми кнопку ещё раз", Toast.LENGTH_LONG).show()
            return
        }
        prefs.edit().putBoolean("pet_on", true).apply()
        startService(Intent(this, FloatingAssistantService::class.java).setAction(FloatingAssistantService.CALL))
        Toast.makeText(this, "Просыпается и вылезает из корзинки", Toast.LENGTH_SHORT).show()
    }
}
