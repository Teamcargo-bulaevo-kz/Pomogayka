package com.teamcargo.pomogayka

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * «Каркас» экрана для лазанья — необязательная служба, включается вручную в «Специальных возможностях».
 *
 * Берёт ТОЛЬКО прямоугольники видимых элементов, место нажатия и сам факт «сейчас печатают / листают» —
 * чтобы питомец повторял за хозяином, да какого рода программа открыта (игра, видео, новости). Тексты, описания и содержимое полей не запрашиваются. Смотрит на экран не постоянно, а лишь по просьбе питомца, пока он лазает.
 */
class ScreenLinesService : AccessibilityService() {
    companion object {
        @Volatile private var self: ScreenLinesService? = null
        /** Прямоугольники (лево, верх, право, низ) в координатах экрана и номер снимка. */
        @Volatile var rects: List<FloatArray> = emptyList(); private set
        @Volatile var version = 0; private set
        /** Где нажали в другом приложении — чтобы питомец мог прийти посмотреть. */
        var onClick: ((Float, Float) -> Unit)? = null
        /** Набрали букву / прокрутили. Что именно — неизвестно. */
        var onKey: (() -> Unit)? = null
        var onScroll: (() -> Unit)? = null
        /** Сменилась программа: game, video, audio, social, news или пусто. Название никуда не попадает. */
        var onApp: ((String) -> Unit)? = null
        /** Верх клавиатуры на экране; 0 — её нет. */
        @Volatile var keyboardTop = 0f; private set
        val enabled get() = self != null
        fun request() { self?.scanSoon() }
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    @Volatile private var pending = false
    private var keyboardAt = 0L

    override fun onServiceConnected() {
        thread = HandlerThread("screen-lines").also { it.start(); worker = Handler(it.looper) }
        self = this
        scanSoon()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        self = null; rects = emptyList(); version++
        thread?.quitSafely(); thread = null; worker = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        when (e?.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> { onKey?.invoke(); if (SystemClock.uptimeMillis() - keyboardAt > 2_000) { keyboardAt = SystemClock.uptimeMillis(); changed = true; scanSoon() }; return }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> { changed = true; onScroll?.invoke(); return }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> { changed = true; val pkg = e.packageName?.toString() ?: return; if (pkg != lastPkg) worker?.post { opened(pkg) }; return }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> changed = true
            else -> return
        }
        val f = onClick ?: return
        // где нажали, отвечает сама та программа, и иногда не сразу: спрашиваем из своего потока, питомец тем временем двигается
        @Suppress("DEPRECATION") val copy = AccessibilityEvent.obtain(e)
        worker?.post {
            val r = Rect()
            try { copy.source?.getBoundsInScreen(r) } catch (_: Exception) {}
            if (!r.isEmpty) main.post { f(r.exactCenterX(), r.exactCenterY()) }
        }
    }
    private val main = Handler(android.os.Looper.getMainLooper())
    /** На экране что-то сдвинулось с прошлого осмотра. */
    @Volatile private var changed = true
    private var scannedAt = 0L

    // ---- какого рода программа открыта
    @Volatile private var lastPkg = ""
    private val kinds = HashMap<String, String>()
    private fun opened(pkg: String) {
        // клавиатура, шторка и сам питомец — не программы
        if (pkg == lastPkg || pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        val ime = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        if (pkg == ime) return
        lastPkg = pkg; val kind = kinds.getOrPut(pkg) { kindOf(pkg) }; main.post { onApp?.invoke(kind) }
    }
    /** Род программы сообщает сам телефон (так её отметил разработчик). */
    private fun kindOf(pkg: String): String = try {
        val a = packageManager.getApplicationInfo(pkg, 0)
        @Suppress("DEPRECATION") val oldGame = a.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME != 0
        when (if (android.os.Build.VERSION.SDK_INT >= 26) a.category else -1) {
            android.content.pm.ApplicationInfo.CATEGORY_GAME -> "game"; android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> "video"; android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> "audio"
            android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "social"; android.content.pm.ApplicationInfo.CATEGORY_NEWS -> "news"; else -> if (oldGame) "game" else ""
        }
    } catch (_: Exception) { "" }

    private fun scanSoon() {
        // осмотр отвлекает открытую программу; если там ничего не менялось, хватит и раза в четыре секунды
        if (pending || !changed && SystemClock.uptimeMillis() - scannedAt < 4_000) return
        pending = true; changed = false; scannedAt = SystemClock.uptimeMillis()
        worker?.post { try { scan() } catch (_: Exception) {} finally { pending = false } } ?: run { pending = false }
    }

    private fun scan() {
        val out = ArrayList<FloatArray>()
        val r = Rect()
        fun add() { if (!r.isEmpty) out += floatArrayOf(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) }
        keyboardTop = 0f
        for (w in windows) if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { w.getBoundsInScreen(r); add(); if (!r.isEmpty) keyboardTop = r.top.toFloat() }   // клавиатура — тоже полка
        val until = SystemClock.uptimeMillis() + 150
        var budget = 350
        val todo = ArrayDeque<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { todo += it }
        while (todo.isNotEmpty() && budget-- > 0 && SystemClock.uptimeMillis() < until) {
            val n = todo.removeFirst()
            if (n.isVisibleToUser) {
                // видимые границы обычно у нажимаемого, полей ввода и «листьев»; пустые обёртки пропускаем
                if (n.isClickable || n.isEditable || n.childCount == 0) { n.getBoundsInScreen(r); add() }
                for (i in 0 until n.childCount) n.getChild(i)?.let { todo += it }
            }
            @Suppress("DEPRECATION") n.recycle()
        }
        val same = out.size == rects.size && out.indices.all { out[it].contentEquals(rects[it]) }
        if (!same) { rects = out; version++ }
    }
}
