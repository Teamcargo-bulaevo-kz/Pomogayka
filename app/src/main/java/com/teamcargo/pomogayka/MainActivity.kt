package com.teamcargo.pomogayka

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 36, 28, 24) }
        root.addView(TextView(this).apply { text = "Помогайка · тест"; textSize = 26f })
        root.addView(TextView(this).apply { text = "Лёгкая версия: только плавающий персонаж и базовая анимация. Голос, ИИ и дополнительные модули пока отключены."; textSize = 16f; setPadding(0, 18, 0, 24) })
        root.addView(Button(this).apply { text = "Включить плавающую кнопку"; setOnClickListener { enableAssistant() } })
        root.addView(Button(this).apply { text = "Остановить помощника"; setOnClickListener { stopService(Intent(this@MainActivity, FloatingAssistantService::class.java)); Toast.makeText(this@MainActivity, "Помогайка остановлена", Toast.LENGTH_SHORT).show() } })
        setContentView(root)
    }

    private fun enableAssistant() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
            Toast.makeText(this, "Разреши отображение поверх других окон, затем нажми кнопку ещё раз", Toast.LENGTH_LONG).show()
            return
        }
        startService(Intent(this, FloatingAssistantService::class.java))
        Toast.makeText(this, "Помогайка появилась на экране", Toast.LENGTH_SHORT).show()
    }
}
