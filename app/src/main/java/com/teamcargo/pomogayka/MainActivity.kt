package com.teamcargo.pomogayka

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("pet_prefs", MODE_PRIVATE) }
    private lateinit var selectedLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 34, 28, 24)
            setBackgroundColor(Color.rgb(248, 246, 242))
        }
        root.addView(TextView(this).apply { text = "Помогайка"; textSize = 30f; setTextColor(Color.rgb(48, 45, 42)) })
        root.addView(TextView(this).apply {
            text = "Выбери маленького спутника. Он будет жить поверх других приложений."
            textSize = 16f; setTextColor(Color.rgb(90, 84, 78)); setPadding(0, 12, 0, 18)
        })
        selectedLabel = TextView(this).apply { textSize = 18f; setTextColor(Color.rgb(48, 45, 42)); setPadding(0, 4, 0, 12) }
        root.addView(selectedLabel)
        addPetButton(root, "🦊 Лисёнок", "fox")
        addPetButton(root, "🐱 Котик", "cat")
        addPetButton(root, "🐶 Собачка", "dog")
        root.addView(TextView(this).apply {
            text = "Характер лисёнка"
            textSize = 19f; setTextColor(Color.rgb(48, 45, 42)); setPadding(0, 18, 0, 4)
        })
        val charButton = Button(this)
        fun updateCharButton() {
            charButton.text = "Характер: " + Personality.byId(prefs.getString("fox_char", null)).title
        }
        charButton.setOnClickListener {
            val list = Personality.PRESETS
            val current = list.indexOf(Personality.byId(prefs.getString("fox_char", null)))
            prefs.edit().putString("fox_char", list[(current + 1) % list.size].id).apply()
            updateCharButton()
            // перезапускаем помощника, чтобы характер применился сразу
            if (Settings.canDrawOverlays(this)) {
                stopService(Intent(this, FloatingAssistantService::class.java))
                startService(Intent(this, FloatingAssistantService::class.java))
            }
        }
        updateCharButton()
        root.addView(charButton)
        // окрас: перекрашивает лисёнка без новых рисунков
        val coatButton = Button(this)
        fun updateCoatButton() {
            coatButton.text = "Окрас: " + com.teamcargo.pomogayka.rig.Coat.byId(prefs.getString("fox_coat", null)).title
        }
        coatButton.setOnClickListener {
            val list = com.teamcargo.pomogayka.rig.Coat.STYLES
            val current = list.indexOf(com.teamcargo.pomogayka.rig.Coat.byId(prefs.getString("fox_coat", null)))
            prefs.edit().putString("fox_coat", list[(current + 1) % list.size].id).apply()
            updateCoatButton()
            if (Settings.canDrawOverlays(this)) {
                stopService(Intent(this, FloatingAssistantService::class.java))
                startService(Intent(this, FloatingAssistantService::class.java))
            }
        }
        updateCoatButton()
        root.addView(coatButton)
        val styleButton = Button(this)
        fun updateStyleButton() {
            styleButton.text = if (prefs.getString("fox_style", "cartoon") == "photo") "Вид: пушистый (прежний)" else "Вид: мультяшный"
        }
        styleButton.setOnClickListener {
            prefs.edit().putString("fox_style", if (prefs.getString("fox_style", "cartoon") == "photo") "cartoon" else "photo").apply()
            updateStyleButton()
            if (Settings.canDrawOverlays(this)) {
                stopService(Intent(this, FloatingAssistantService::class.java))
                startService(Intent(this, FloatingAssistantService::class.java))
            }
        }
        updateStyleButton()
        root.addView(styleButton)
        root.addView(TextView(this).apply {
            text = "Игры: дважды тапни лисёнка — достанет клубок. Клубок можно бросать пальцем, долгое нажатие убирает его. Гладь — мурчит. Возьми на руки (долгое нажатие) и аккуратно покачай — мурлычет, потряси сильно — закружится голова."
            textSize = 13f; setTextColor(Color.rgb(110, 100, 92)); setPadding(0, 8, 0, 16)
        })
        root.addView(TextView(this).apply {
            text = "Ласковый любит, когда гладят; любопытный изучает экран; игривый носится и охотится; соня много спит; стеснительный сначала отбегает, а потом подкрадывается. Привязанность растёт от ласки и игр и сохраняется."
            textSize = 13f; setTextColor(Color.rgb(100, 94, 88)); setPadding(0, 0, 0, 10)
        })
        root.addView(TextView(this).apply {
            text = "Напоминания о перерыве"
            textSize = 19f; setTextColor(Color.rgb(48, 45, 42)); setPadding(0, 18, 0, 4)
        })
        val breakButton = Button(this)
        fun updateBreakButton() {
            breakButton.text = "Напоминать каждые " + prefs.getInt("break_minutes", 25) + " минут"
        }
        breakButton.setOnClickListener {
            val options = listOf(20, 25, 30, 45)
            val current = prefs.getInt("break_minutes", 25)
            val next = options[(options.indexOf(current).coerceAtLeast(0) + 1) % options.size]
            prefs.edit().putInt("break_minutes", next).apply()
            updateBreakButton()
        }
        updateBreakButton()
        root.addView(breakButton)
        root.addView(TextView(this).apply {
            text = "Питомец предложит сделать паузу на 5 минут. Счётчик учитывает время с разблокированным экраном, пока Помогайка работает. Это оценка времени, а не точная статистика приложений."
            textSize = 13f; setTextColor(Color.rgb(100, 94, 88)); setPadding(0, 0, 0, 14)
        })
        root.addView(Button(this).apply {
            text = "Показать на экране"
            setOnClickListener { enableAssistant() }
        })
        root.addView(Button(this).apply {
            text = "Убрать помощника"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingAssistantService::class.java))
                Toast.makeText(this@MainActivity, "Помогайка убрана", Toast.LENGTH_SHORT).show()
            }
        })
        setContentView(root)
        updateSelected()
    }

    private fun addPetButton(root: LinearLayout, title: String, pet: String) {
        root.addView(Button(this).apply {
            text = title
            textSize = 18f
            setOnClickListener {
                prefs.edit().putString("pet", pet).apply()
                updateSelected()
                stopService(Intent(this@MainActivity, FloatingAssistantService::class.java))
                if (Settings.canDrawOverlays(this@MainActivity)) startService(Intent(this@MainActivity, FloatingAssistantService::class.java))
            }
        })
    }

    private fun updateSelected() {
        val pet = prefs.getString("pet", "fox") ?: "fox"
        selectedLabel.text = "Сейчас выбран: " + when (pet) {
            "cat" -> "🐱 Котик"
            "dog" -> "🐶 Собачка"
            else -> "🦊 Лисёнок"
        }
    }

    private fun enableAssistant() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Разреши показ поверх других окон, вернись и нажми кнопку ещё раз", Toast.LENGTH_LONG).show()
            return
        }
        startService(Intent(this, FloatingAssistantService::class.java))
        Toast.makeText(this, "Помогайка появилась на экране", Toast.LENGTH_SHORT).show()
    }
}
