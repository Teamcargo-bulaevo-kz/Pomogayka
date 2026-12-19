package com.teamcargo.pomogayka

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.app.KeyguardManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.animation.PropertyValuesHolder
import android.widget.TextView
import kotlin.random.Random
import kotlin.math.abs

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
    private var moveAnimator: ValueAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var screenOn = true
    private var screenUnlocked = true
    private var activeSeconds = 0
    private var breakSeconds = 0
    private var reminderShown = false
    private var lastInteraction = System.currentTimeMillis()
    private var petMood = "idle"
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; screenUnlocked = false; setPetMood("sleep") }
                Intent.ACTION_SCREEN_ON -> { screenOn = true; screenUnlocked = false; setPetMood("sleep") }
                Intent.ACTION_USER_PRESENT -> { screenUnlocked = true; lastInteraction = System.currentTimeMillis(); setPetMood("idle") }
            }
        }
    }

    private val timerTask = object : Runnable {
        override fun run() {
            if (screenOn && screenUnlocked) {
                if (breakSeconds > 0) {
                    breakSeconds--
                    setPetMood("sleep")
                    if (breakSeconds == 0) {
                        activeSeconds = 0
                        reminderShown = false
                        setPetMood("happy")
                        showMessage("Ура, ты отдохнул! Давай продолжим 😊", 4500L)
                    }
                } else {
                    activeSeconds++
                    val limit = getSharedPreferences("pet_prefs", MODE_PRIVATE).getInt("break_minutes", 25) * 60
                    if (!reminderShown && activeSeconds >= limit) showBreakPrompt()
                    val idleFor = ((System.currentTimeMillis() - lastInteraction) / 1000L).toInt()
                    when {
                        idleFor >= 120 -> setPetMood("sleep")
                        idleFor >= 60 -> setPetMood("sleepy")
                        idleFor == 40 || idleFor == 41 -> setPetMood("yawn")
                        idleFor >= 5 -> setPetMood("idle")
                    }
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val blinkTask = object : Runnable {
        override fun run() {
            if (screenOn && screenUnlocked && breakSeconds == 0 && (petMood == "idle" || petMood == "happy")) {
                val previous = petMood
                setPetMood("blink")
                handler.postDelayed({ if (petMood == "blink") setPetMood(previous) }, 180L)
            }
            handler.postDelayed(this, Random.nextLong(5200L, 9200L))
        }
    }

    private val wanderTask = object : Runnable {
        override fun run() {
            wander()
            handler.postDelayed(this, 6500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        screenOn = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        screenUnlocked = !(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, filter)
        }
        receiverRegistered = true
        showBubble()
        handler.post(timerTask)
        handler.postDelayed(blinkTask, 3000L)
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
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(88, 88, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 260
        }
        bubble = PetAvatarView(this, pet).apply {
            setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        moveAnimator?.cancel()
                        handler.removeCallbacks(wanderTask)
                        downX = event.rawX; downY = event.rawY
                        startX = params.x; startY = params.y
                        lastInteraction = System.currentTimeMillis()
                        setPetMood("happy")
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - downX).toInt()
                        params.y = startY + (event.rawY - downY).toInt()
                        windowManager.updateViewLayout(view, params)
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.postDelayed(wanderTask, 3500L)
                        if (abs(event.rawX - downX) < 8 && abs(event.rawY - downY) < 8) {
                            setPetMood("play")
                            jump()
                            handler.postDelayed({ if (petMood == "play") setPetMood("idle") }, 1400L)
                            toggleHint()
                        } else setPetMood("idle")
                        true
                    }
                    else -> true
                }
            }
        }
        windowManager.addView(bubble, params)
        handler.postDelayed(wanderTask, 4500L)
        animator = ObjectAnimator.ofPropertyValuesHolder(
            bubble,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.06f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f, 1f),
            PropertyValuesHolder.ofFloat(View.ROTATION, -3f, 3f, -3f)
        ).apply { duration = 2400; repeatCount = ObjectAnimator.INFINITE; interpolator = AccelerateDecelerateInterpolator(); start() }
    }

    private fun setPetMood(value: String) {
        if (petMood == value) return
        petMood = value
        bubble?.setMood(value)
    }

    private fun jump() {
        val pet = bubble ?: return
        setPetMood("happy")
        ObjectAnimator.ofFloat(pet, View.TRANSLATION_Y, 0f, -34f, 0f).apply {
            duration = 520L
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun wander() {
        if (bubble == null || !::params.isInitialized || !screenOn || breakSeconds > 0) return
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - 100).coerceAtLeast(24)
        val maxY = (metrics.heightPixels - 190).coerceAtLeast(180)
        val fromX = params.x
        val fromY = params.y
        val toX = (fromX + Random.nextInt(-100, 101)).coerceIn(16, maxX)
        val toY = (fromY + Random.nextInt(-65, 66)).coerceIn(120, maxY)
        moveAnimator?.cancel()
        moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { value ->
                val f = value.animatedValue as Float
                params.x = (fromX + (toX - fromX) * f).toInt()
                params.y = (fromY + (toY - fromY) * f).toInt()
                try { bubble?.let { windowManager.updateViewLayout(it, params) } } catch (_: Exception) { cancel() }
            }
            start()
        }
    }

    private fun showBreakPrompt() {
        reminderShown = true
        setPetMood("tired")
        showMessage("Я немного устал 💤 Давай отдохнём 5 минут? Встань, посмотри вдаль и попей воды. Нажми сюда, когда закончишь.", 0L) {
            removeHint()
            breakSeconds = 5 * 60
            setPetMood("sleep")
            handler.removeCallbacks(wanderTask)
        }
    }

    private fun showMessage(message: String, duration: Long, onTap: (() -> Unit)? = null) {
        removeHint()
        val hintParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (params.x + 92).coerceAtMost(resources.displayMetrics.widthPixels - 260); y = params.y }
        hint = TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(18, 14, 18, 14)
            background = GradientDrawable().apply { cornerRadius = 22f; setColor(Color.rgb(43, 48, 58)) }
            setOnClickListener {
                if (onTap != null) onTap() else removeHint()
            }
        }
        try { windowManager.addView(hint, hintParams) } catch (_: Exception) { hint = null }
        if (duration > 0) handler.postDelayed({ removeHint() }, duration)
    }

    private fun toggleHint() {
        if (hint != null) { removeHint(); return }
        showMessage("Привет! Давай поиграем? Потрогай меня или перенеси в другое место 🐾", 5000L)
    }

    private fun removeHint() {
        try { hint?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        hint = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerTask)
        handler.removeCallbacks(blinkTask)
        handler.removeCallbacks(wanderTask)
        if (receiverRegistered) try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        moveAnimator?.cancel(); moveAnimator = null
        animator?.cancel(); animator = null
        removeHint()
        try { bubble?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        bubble = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
