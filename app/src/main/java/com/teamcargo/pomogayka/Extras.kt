package com.teamcargo.pomogayka

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.teamcargo.pomogayka.rig.Buddy
import com.teamcargo.pomogayka.rig.DrawnFox
import com.teamcargo.pomogayka.rig.Store
import com.teamcargo.pomogayka.rig.Voice
import kotlin.math.exp
import kotlin.math.hypot

/** Настройки приложения как хранилище дополнений. */
class PrefStore(private val p: SharedPreferences) : Store {
    override fun text(key: String): String? = p.getString(key, null)
    override fun put(key: String, value: String) { p.edit().putString(key, value).apply() }
}

/** Тихо проигрывает голос питомца — как системный звук: в беззвучном режиме молчит, музыку не перебивает. */
class Speaker(ctx: Context) {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val thread = HandlerThread("pet-voice").also { it.start() }
    private val h = Handler(thread.looper)
    private var alive = 0      // только из своего потока
    /** Спрашивает у системы — не звать с главного потока. */
    val silent get() = am.ringerMode != AudioManager.RINGER_MODE_NORMAL

    /** [sound] считается тоже здесь, в своём потоке: на это уходят десятки миллисекунд, рисование ждать не должно. */
    fun play(sound: () -> ShortArray, volume: Float) {
        h.post {
            if (alive >= 5) return@post
            val pcm = sound(); if (pcm.isEmpty()) return@post
            try {
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Voice.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                t.write(pcm, 0, pcm.size); t.setVolume(volume); t.play(); alive++
                h.postDelayed({ alive--; try { t.release() } catch (_: Exception) {} }, pcm.size * 1000L / Voice.RATE + 250L)
            } catch (e: Exception) { android.util.Log.i("Pomogayka", "звук не вышел: ${e.message}") }
        }
    }
    fun stop() { thread.quitSafely() }
}

/** Второй зверёк в своём окошке. Сам решает, чем заняться ([Buddy]); здесь только окно, касания и рисование. */
class BuddyWindow(ctx: Context, private val wm: WindowManager, pet: String, coat: String?, private val w: Int, private val h: Int,
                  private val foot: Float, startX: Float, startY: Float, private val area: () -> FloatArray,
                  /** Перед каждым кадром: рассказать, что делает главный. */
                  private val look: (Buddy) -> Unit, private val onFrame: (Float, DrawnFox) -> Unit,
                  /** Друг стоит вплотную и окном закрывает главного: если палец ближе к главному (до друга [Float] точек), касание — ему. */
                  private val hand: (MotionEvent, Float) -> ((MotionEvent) -> Unit)? = { _, _ -> null }) : Choreographer.FrameCallback {
    val buddy = Buddy(pet, coat, startX, startY, w.toFloat(), area)
    private val dm = ctx.resources.displayMetrics
    private val rc = AndroidRigCanvas(ctx.resources, null, true)
    private var shiftX = 0f; private var shiftY = 0f; private var lastNs = 0L; private var ticking = false
    private val view = object : View(ctx) {
        override fun onDraw(c: Canvas) {
            val u = w / 400f * DrawnFox.SCALE
            c.save(); c.translate(w / 2f + shiftX, foot + shiftY); c.scale(u, u); c.translate(-200f, -392f)
            rc.canvas = c; buddy.rig.draw(rc); rc.canvas = null; c.restore()
        }
    }
    private val params = WindowManager.LayoutParams(w, h, if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
        .apply { gravity = Gravity.TOP or Gravity.START; title = "pomogayka-friend" }

    // ---- касания: погладить или взять и перенести
    private var downT = 0L; private var downX = 0f; private var downY = 0f; private var fx = 0f; private var fy = 0f; private var touching = false; private var carrying = false; private var path = 0f
    private val slop = 10 * dm.density
    private var other: ((MotionEvent) -> Unit)? = null
    private fun onTouch(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { val at = IntArray(2); view.getLocationOnScreen(at); other = hand(e, hypot(e.rawX - at[0] - w / 2f - shiftX, e.rawY - at[1] - foot - shiftY + w * 0.36f)) }
        other?.let { it(e); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (ticking) Tempo.wake(this); touching = true; carrying = false; path = 0f; downT = e.eventTime; downX = e.rawX; downY = e.rawY; fx = downX; fy = downY }
            MotionEvent.ACTION_MOVE -> { path += hypot(e.rawX - fx, e.rawY - fy); fx = e.rawX; fy = e.rawY
                if (carrying) buddy.drag(fx, fy + w * 0.66f)
                else if (path > w * 0.5f && hypot(fx - downX, fy - downY) < path * 0.6f) { path = 0f; buddy.stroke() }      // водят туда-сюда — гладят
                else if (hypot(fx - downX, fy - downY) > w * 0.7f) take() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touching = false; if (carrying) { carrying = false; buddy.release() } else buddy.stroke() }
        }
        return true
    }
    private fun take() { carrying = true; buddy.grab(); buddy.drag(fx, fy + w * 0.66f) }

    init {
        if (Build.VERSION.SDK_INT >= 29) view.isForceDarkAllowed = false
        view.setOnTouchListener { _, e -> onTouch(e) }
        place()
        try { wm.addView(view, params) } catch (_: Exception) {}
        resume()
    }

    fun resume() { if (!ticking) { ticking = true; lastNs = 0L; Choreographer.getInstance().postFrameCallback(this) } }
    fun pause() { ticking = false; Choreographer.getInstance().removeFrameCallback(this) }
    fun remove() { pause(); try { wm.removeView(view) } catch (_: Exception) {} }

    /** Окно не вылезает за экран, а рисунок внутри него — может: так он убегает за край. */
    private fun place() {
        val x = buddy.x - w / 2f; val y = buddy.y - foot
        val wx = x.coerceIn(0f, (dm.widthPixels - w).toFloat().coerceAtLeast(0f)); val wy = y.coerceIn(0f, (dm.heightPixels - h).toFloat().coerceAtLeast(0f))
        shiftX = x - wx; shiftY = y - wy
        if (params.x == wx.toInt() && params.y == wy.toInt()) return
        params.x = wx.toInt(); params.y = wy.toInt()
        if (view.isAttachedToWindow) try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
    }

    override fun doFrame(ns: Long) {
        if (!ticking) return
        if (!Tempo.due(ns, lastNs, gap())) { Choreographer.getInstance().postFrameCallback(this); return }
        val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1e9f).coerceIn(0f, 0.1f); lastNs = ns
        if (touching && !carrying && android.os.SystemClock.uptimeMillis() - downT > 450 && path < slop) take()
        look(buddy); buddy.update(dt); onFrame(dt, buddy.rig); place()
        view.invalidate()
        if (ticking) Tempo.next(this, gap())
    }
    private fun gap() = if (buddy.rig.lively || buddy.rig.speed >= 1f || touching) Tempo.moving else if (buddy.rig.sleep > 0.5f) Tempo.NAP else Tempo.CALM
}
