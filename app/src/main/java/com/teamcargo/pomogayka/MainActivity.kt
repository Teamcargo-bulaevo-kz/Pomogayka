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
