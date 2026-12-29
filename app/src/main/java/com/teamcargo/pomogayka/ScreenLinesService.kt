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
 * Берёт ТОЛЬКО прямоугольники видимых элементов и место нажатия. Тексты, описания и содержимое полей
 * не запрашиваются. Смотрит на экран не постоянно, а лишь по просьбе питомца, пока он лазает.
 */
class ScreenLinesService : AccessibilityService() {
    companion object {
        @Volatile private var self: ScreenLinesService? = null
        /** Прямоугольники (лево, верх, право, низ) в координатах экрана и номер снимка. */
        @Volatile var rects: List<FloatArray> = emptyList(); private set
        @Volatile var version = 0; private set
        /** Где нажали в другом приложении — чтобы питомец мог прийти посмотреть. */
        var onClick: ((Float, Float) -> Unit)? = null
        val enabled get() = self != null
        fun request() { self?.scanSoon() }
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    @Volatile private var pending = false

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
        if (e?.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val f = onClick ?: return
        val r = Rect()
        try { (e.source ?: return).getBoundsInScreen(r) } catch (_: Exception) { return }
        if (!r.isEmpty) f(r.exactCenterX(), r.exactCenterY())
    }

    private fun scanSoon() {
        if (pending) return
        pending = true
        worker?.post { try { scan() } catch (_: Exception) {} finally { pending = false } } ?: run { pending = false }
    }

    private fun scan() {
        val out = ArrayList<FloatArray>()
        val r = Rect()
        fun add() { if (!r.isEmpty) out += floatArrayOf(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) }
        for (w in windows) if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { w.getBoundsInScreen(r); add() }   // клавиатура — тоже полка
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
        rects = out; version++
    }
}
