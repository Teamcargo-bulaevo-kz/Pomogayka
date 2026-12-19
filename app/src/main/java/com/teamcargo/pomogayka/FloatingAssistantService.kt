package com.teamcargo.pomogayka

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.widget.TextView
import android.widget.Toast

class FloatingAssistantService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: PetAvatarView? = null
    private var hint: TextView? = null
    private lateinit var params: WindowManager.LayoutParams
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var animator: ObjectAnimator? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("pomogayka", "Помогайка", NotificationManager.IMPORTANCE_MIN))
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "pomogayka") else Notification.Builder(this)
        startForeground(1, builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Помогайка активна").setContentText("Твой маленький спутник рядом").setContentIntent(openApp).setOngoing(true).build())
    }

    private fun showBubble() {
        if (bubble != null) return
        val pet = getSharedPreferences("pet_prefs", MODE_PRIVATE).getString("pet", "fox") ?: "fox"
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(68, 68, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 260
        }
        bubble = PetAvatarView(this, pet).apply {
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY
                        startX = params.x; startY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - downX).toInt()
                        params.y = startY + (event.rawY - downY).toInt()
                        windowManager.updateViewLayout(view, params)
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (kotlin.math.abs(event.rawX - downX) < 8 && kotlin.math.abs(event.rawY - downY) < 8) toggleHint()
                        true
                    }
                    else -> true
                }
            }
        }
        windowManager.addView(bubble, params)
        animator = ObjectAnimator.ofPropertyValuesHolder(
            bubble,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.10f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.10f, 1f),
            PropertyValuesHolder.ofFloat(View.ROTATION, -5f, 5f, -5f)
        ).apply { duration = 2100; repeatCount = ObjectAnimator.INFINITE; interpolator = AccelerateDecelerateInterpolator(); start() }
    }

    private fun toggleHint() {
        if (hint != null) {
            try { windowManager.removeView(hint) } catch (_: Exception) {}
            hint = null
            return
        }
        val hintParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = params.x + 72; y = params.y }
        hint = TextView(this).apply {
            text = "Привет! Я рядом 🐾\nПока умею махать хвостиком и ждать твоих идей."
            textSize = 14f; setTextColor(Color.WHITE); setPadding(18, 14, 18, 14)
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 22f; setColor(Color.rgb(43, 48, 58)) }
            setOnClickListener { toggleHint() }
        }
        windowManager.addView(hint, hintParams)
    }

    override fun onDestroy() {
        animator?.cancel(); animator = null
        try { hint?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        try { bubble?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        hint = null; bubble = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
