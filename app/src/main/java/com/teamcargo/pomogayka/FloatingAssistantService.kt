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
import kotlin.math.hypot

class FloatingAssistantService : Service() {
    private lateinit var windowManager: WindowManager
    private var bubble: PetAvatarView? = null
    private var hint: TextView? = null
    private lateinit var params: WindowManager.LayoutParams
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragTargetX = 24f
    private var dragTargetY = 260f
    private var isDragging = false
    private var dragChaseRunning = false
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
    private var brain: FoxBrain? = null
    private var screenOffAt = 0L
    private var petW = 88
    private var petH = 88

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false; screenUnlocked = false; screenOffAt = System.currentTimeMillis()
                    brain?.onScreenOff() ?: setPetMood("sleep")
                }
                Intent.ACTION_SCREEN_ON -> { screenOn = true; screenUnlocked = false; if (brain == null) setPetMood("sleep") }
                Intent.ACTION_USER_PRESENT -> {
                    screenUnlocked = true; lastInteraction = System.currentTimeMillis()
                    val b = brain
                    if (b != null) b.onUnlock(if (screenOffAt > 0) System.currentTimeMillis() - screenOffAt else 0L) else setPetMood("idle")
                }
            }
        }
    }

    private val timerTask = object : Runnable {
        override fun run() {
            if (breakSeconds > 0) {
                // Перерыв отсчитывается по реальному времени, даже при выключенном экране.
                breakSeconds--
                if (brain == null) setPetMood("sleep")
                if (breakSeconds == 0) {
                    activeSeconds = 0
                    reminderShown = false
                    if (screenOn && screenUnlocked) {
                        brain?.onBreakOver() ?: setPetMood("happy")
                        showMessage("Ура, ты отдохнул! Давай продолжим 😊", 4500L)
                        handler.postDelayed(wanderTask, 2500L)
                    }
                }
            } else if (screenOn && screenUnlocked) {
                brain?.att?.video(watchTogether || videoPlays(), android.os.SystemClock.uptimeMillis())
                activeSeconds++
                val limit = getSharedPreferences("pet_prefs", MODE_PRIVATE).getInt("break_minutes", 25) * 60
                if (!reminderShown && activeSeconds >= limit) showBreakPrompt()
                val idleFor = ((System.currentTimeMillis() - lastInteraction) / 1000L).toInt()
                // у лисёнка свой распорядок (FoxBrain), у остальных — простые настроения по таймеру
                if (brain == null) when {
                    idleFor >= 120 -> setPetMood("sleep")
                    idleFor >= 60 -> setPetMood("sleepy")
                    idleFor == 40 || idleFor == 41 -> setPetMood("yawn")
                    idleFor >= 5 -> setPetMood("idle")
                }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val blinkTask = object : Runnable {
        override fun run() {
            if (brain == null && screenOn && screenUnlocked && breakSeconds == 0 && (petMood == "idle" || petMood == "happy")) {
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
        Health.watch(this)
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
        handler.post(timerTask)
        handler.postDelayed(blinkTask, 3000L)
    }

    companion object {
        const val PET = "com.teamcargo.pomogayka.PET"
        const val BALL = "com.teamcargo.pomogayka.BALL"
        const val CLIMB = "com.teamcargo.pomogayka.CLIMB"
        const val GAG = "com.teamcargo.pomogayka.GAG"
        const val BALL_OFF = "com.teamcargo.pomogayka.BALL_OFF"
        /** Клубок: нет — дать, есть — убрать. */
        const val BALL_SWITCH = "com.teamcargo.pomogayka.BALL_SWITCH"
        /** В корзинку: уснёт и через 15 секунд пропадёт. */
        const val BASKET = "com.teamcargo.pomogayka.BASKET"
        /** Позвать: появится корзинка, он проснётся и вылезет. */
        const val CALL = "com.teamcargo.pomogayka.CALL"
        /** Смотреть кино вместе: включить или выключить. */
        const val WATCH = "com.teamcargo.pomogayka.WATCH"
        private const val SLEEPING = 2
    }

    private val prefs get() = getSharedPreferences("pet_prefs", MODE_PRIVATE)
    /** Убран в корзинку: сам не возвращается, пока не позовут. */
    private var putAway: Boolean
        get() = prefs.getBoolean("pet_away", false)
        set(v) { prefs.edit().putBoolean("pet_away", v).putBoolean("pet_on", !v).apply() }

    private var watchTogether = false

    /** Играет видео? Музыкальный плеер не считается, если экран не повёрнут набок. */
    private fun videoPlays(): Boolean = try {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val wide = resources.displayMetrics.let { it.widthPixels > it.heightPixels }
        am.isMusicActive && (wide || Build.VERSION.SDK_INT < 26 || am.activePlaybackConfigurations.any {
            it.audioAttributes.usage.let { u -> u == android.media.AudioAttributes.USAGE_MEDIA || u == android.media.AudioAttributes.USAGE_UNKNOWN } &&
                it.audioAttributes.contentType != android.media.AudioAttributes.CONTENT_TYPE_MUSIC })
    } catch (_: Exception) { false }

    /** Пропал вместе с корзинкой: всё выключаем, в шторке остаётся только кнопка «Позвать». */
    private fun goAway() {
        putAway = true
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("pomogayka_call", "Позвать Помогайку", NotificationManager.IMPORTANCE_LOW))
        val call = Intent(this, FloatingAssistantService::class.java).setAction(CALL)
        val f = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, 21, call, f) else PendingIntent.getService(this, 21, call, f)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "pomogayka_call") else Notification.Builder(this)
        val who = when (prefs.getString("pet", "fox")) { "cat" -> "Котик"; "dog" -> "Собачка"; else -> "Лисёнок" }
        nm.notify(SLEEPING, b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("$who спит в корзинке 💤").setContentText("Нажми, чтобы позвать").setContentIntent(pi)
            .setOngoing(true).setShowWhen(false).addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Позвать", pi).build()).build())
        @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    /** Команды с кнопок приложения и из уведомления. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (bubble == null) {
            // его нет на экране: любая кнопка зовёт обратно, а сам (после перезапуска системой) он не возвращается, если убран
            val wake = action == CALL || (putAway && action != null && action != BASKET)
            if (putAway && !wake) { goAway(); return START_NOT_STICKY }
            if (wake) putAway = false
            getSystemService(NotificationManager::class.java).cancel(SLEEPING)
            showBubble(fromBasket = wake)
            if (wake) return START_STICKY
        }
        when (action) {
            CALL -> brain?.call()
            BASKET -> brain?.toBasket()
            BALL_SWITCH -> if (brain?.ball != null) brain?.takeBall() else brain?.giveBall()
            WATCH -> { watchTogether = !watchTogether; brain?.att?.video(watchTogether, android.os.SystemClock.uptimeMillis()) }
            PET -> brain?.petFromButton()
            BALL -> brain?.giveBall()
            BALL_OFF -> brain?.takeBall()
            CLIMB -> brain?.climbFromButton()
            GAG -> brain?.gagFromButton()
        }
        return START_STICKY
    }

    /** Приложение смахнули из недавних: питомец остаётся, а если телефон всё же закроет — вернётся через пару секунд. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (putAway) { super.onTaskRemoved(rootIntent); return }
        val i = Intent(this, FloatingAssistantService::class.java)
        val pi = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        else PendingIntent.getService(this, 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (getSystemService(ALARM_SERVICE) as android.app.AlarmManager).set(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 2000, pi)
        super.onTaskRemoved(rootIntent)
    }

    private fun command(code: Int, title: String, action: String) = Notification.Action.Builder(
        null as android.graphics.drawable.Icon?, title,
        PendingIntent.getService(this, code, Intent(this, FloatingAssistantService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    ).build()

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("pomogayka", "Помогайка", NotificationManager.IMPORTANCE_MIN))
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "pomogayka") else Notification.Builder(this)
        startForeground(1, builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Помогайка активна").setContentText("Твой маленький спутник рядом").setContentIntent(openApp).setOngoing(true)
            .addAction(command(13, "В корзинку", BASKET)).addAction(command(11, "Погладить", PET)).addAction(command(12, "Клубок", BALL_SWITCH)).build())
    }

    private var basket: BasketWindow? = null

    private fun showBubble(fromBasket: Boolean = false) {
        if (bubble != null) return
        val pet = getSharedPreferences("pet_prefs", MODE_PRIVATE).getString("pet", "fox") ?: "fox"
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        petW = (resources.displayMetrics.density * 96).toInt()
        petH = (petW * PetAvatarView.HEIGHT_RATIO).toInt()
        params = WindowManager.LayoutParams(petW, petH, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 260
            title = "pomogayka-pet"
        }
        bubble = PetAvatarView(this, pet).apply {
            setOnTouchListener { view, event ->
                brain?.let { if (event.actionMasked == MotionEvent.ACTION_UP) lastInteraction = System.currentTimeMillis(); return@setOnTouchListener it.onTouch(event) }
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        moveAnimator?.cancel()
                        handler.removeCallbacks(wanderTask)
                        animator?.cancel()
                        animator = null
                        isDragging = true
                        downX = event.rawX; downY = event.rawY
                        startX = params.x; startY = params.y
                        dragTargetX = params.x.toFloat()
                        dragTargetY = params.y.toFloat()
                        lastInteraction = System.currentTimeMillis()
                        setPetMood("happy")
                        startDragChase()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val metrics = resources.displayMetrics
                        dragTargetX = (startX + event.rawX - downX).coerceIn(0f, (metrics.widthPixels - petW).coerceAtLeast(0).toFloat())
                        dragTargetY = (startY + event.rawY - downY).coerceIn(0f, (metrics.heightPixels - petH).coerceAtLeast(0).toFloat())
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        if (abs(event.rawX - downX) < 8 && abs(event.rawY - downY) < 8) {
                            setPetMood("play")
                            jump()
                            handler.postDelayed({ if (petMood == "play") setPetMood("idle") }, 1400L)
                            toggleHint()
                        } else {
                            setPetMood("idle")
                            handler.postDelayed(wanderTask, 3500L)
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        // тёмная тема телефона не должна перекрашивать лисёнка
        if (android.os.Build.VERSION.SDK_INT >= 29) bubble?.isForceDarkAllowed = false
        val view = bubble!!
        // корзинка создаётся раньше: её окошко всегда под питомцем
        if (view.cartoon) basket = BasketWindow(this, windowManager, petW, petH)
        windowManager.addView(view, params)
        if (view.selfAnimated) {
            // лисёнок живёт сам: передвижение, игры, сон и реакции решает FoxBrain
            brain = FoxBrain(this, view, petW, petH, params.x, params.y,
                moveWindow = { nx, ny ->
                    params.x = nx; params.y = ny
                    try { windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
                },
                say = { text -> showMessage(text, 3000L) },
                makeBall = { cx, cy -> YarnBall(this, windowManager, cx, cy) { brain?.ball = null } },
                pet = pet, basket = basket, onNest = { inside -> putAway = inside }, onAway = { handler.post { goAway() } }
            ).also { it.start(fromBasket) }
            registerVolume()
            ScreenLinesService.onKey = { brain?.att?.key(android.os.SystemClock.uptimeMillis()) }
            ScreenLinesService.onScroll = { brain?.att?.scroll(android.os.SystemClock.uptimeMillis()) }
            ScreenLinesService.onClick = { cx, cy -> brain?.onScreenTouch(cx, cy) }
            return
        }
        handler.postDelayed(wanderTask, 4500L)
        startIdleAnimation()
    }

    private fun startDragChase() {
        if (dragChaseRunning) return
        dragChaseRunning = true
        handler.post(object : Runnable {
            override fun run() {
                val pet = bubble
                if (pet == null || !::params.isInitialized) {
                    dragChaseRunning = false
                    return
                }

                val dx = dragTargetX - params.x
                val dy = dragTargetY - params.y
                val distance = hypot(dx, dy)

                if (distance > 1.2f) {
                    // Пружинящее следование: персонаж догоняет палец, а не приклеен к нему.
                    val follow = if (isDragging) 0.24f else 0.30f
                    val oldX = params.x
                    params.x += (dx * follow).toInt().let { if (it == 0 && abs(dx) > 1f) if (dx > 0) 1 else -1 else it }
                    params.y += (dy * follow).toInt().let { if (it == 0 && abs(dy) > 1f) if (dy > 0) 1 else -1 else it }
                    val velocityX = params.x - oldX
                    pet.rotation = (velocityX * 1.15f).coerceIn(-12f, 12f)
                    pet.translationY = -((distance * 0.035f).coerceIn(0f, 9f))
                    try {
                        windowManager.updateViewLayout(pet, params)
                    } catch (_: Exception) {
                        dragChaseRunning = false
                        return
                    }
                    handler.postDelayed(this, 16L)
                } else if (isDragging) {
                    handler.postDelayed(this, 16L)
                } else {
                    params.x = dragTargetX.toInt()
                    params.y = dragTargetY.toInt()
                    try { windowManager.updateViewLayout(pet, params) } catch (_: Exception) {}
                    pet.animate().rotation(0f).translationY(0f).setDuration(180L).withEndAction {
                        if (!isDragging && bubble === pet) startIdleAnimation()
                    }.start()
                    dragChaseRunning = false
                }
            }
        })
    }

    private fun startIdleAnimation() {
        val pet = bubble ?: return
        animator?.cancel()
        if (pet.selfAnimated) {
            // спрайтовый персонаж дышит и покачивается сам
            animator = null
            pet.scaleX = 1f; pet.scaleY = 1f; pet.rotation = 0f
            return
        }
        animator = ObjectAnimator.ofPropertyValuesHolder(
            pet,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.06f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f, 1f),
            PropertyValuesHolder.ofFloat(View.ROTATION, -3f, 3f, -3f)
        ).apply {
            duration = 2400L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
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
        if (bubble == null || !::params.isInitialized || !screenOn || breakSeconds > 0 || isDragging) return
        if (petMood == "sleep" || petMood == "sleepy" || petMood == "tired") return
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - petW - 12).coerceAtLeast(24)
        val maxY = (metrics.heightPixels - petH - 100).coerceAtLeast(180)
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
        brain?.onTired() ?: setPetMood("tired")
        showMessage("Я немного устал 💤 Давай отдохнём 5 минут? Встань, посмотри вдаль и попей воды. Нажми сюда, чтобы начать отдых.", 0L) {
            removeHint()
            breakSeconds = 5 * 60
            brain?.onBreakStart() ?: setPetMood("sleep")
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
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (params.x + petW + 4).coerceAtMost(resources.displayMetrics.widthPixels - 260); y = params.y }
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

    // громкость: лисёнок поворачивает ушки на звук
    private var lastVolume = -1
    private var volumeRegistered = false
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val v = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            if (lastVolume >= 0 && v != lastVolume) brain?.onVolume(v > lastVolume, v.toFloat() / max)
            lastVolume = v
        }
    }

    private fun registerVolume() {
        if (volumeRegistered) return
        val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(volumeReceiver, f, Context.RECEIVER_EXPORTED)
            else registerReceiver(volumeReceiver, f)
            volumeRegistered = true
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        if (volumeRegistered) try { unregisterReceiver(volumeReceiver) } catch (_: Exception) {}
        ScreenLinesService.onClick = null; ScreenLinesService.onKey = null; ScreenLinesService.onScroll = null
        basket?.remove(); basket = null
        brain?.ball?.remove()
        handler.removeCallbacks(timerTask)
        handler.removeCallbacks(blinkTask)
        handler.removeCallbacks(wanderTask)
        brain?.stop(); brain = null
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
