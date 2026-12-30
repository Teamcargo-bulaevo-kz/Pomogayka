package com.teamcargo.pomogayka

import android.view.Choreographer

/**
 * Темп рисования. Все окошки спрашивают здесь, пора ли показывать следующий кадр:
 * в движении — до 60–90 раз в секунду (экрану на 120 Гц чаще не нужно, глаз разницы не видит), спокойно сидит — 30, спит — 15.
 * Если телефон не успевает и кадры идут рвано, темп на время становится ровно 30: ровный шаг выглядит плавнее, чем скачущий.
 */
object Tempo {
    /** Наименьшие промежутки между кадрами, мс. Чуть меньше настоящих: кадр всё равно ждёт обновления экрана. */
    const val FAST = 10f
    const val CALM = 28f
    const val NAP = 55f
    const val STILL = 90f

    var weak = false; private set
    private var weakUntil = 0L; private var hold = 10_000L; private var seen = 0; private var late = 0
    /** Промежуток для движения — с поправкой на то, успевает ли телефон. */
    val moving: Float get() = if (weak) CALM else FAST

    /** Главный питомец сообщает, сколько на самом деле прошло между кадрами движения. Правда — темп сменился. */
    fun note(gapMs: Float, now: Long): Boolean {
        if (weak) { if (now < weakUntil) return false; weak = false; seen = 0; late = 0; return true }
        if (gapMs > 400f) return false      // разовая заминка — не медленный телефон
        seen++; if (gapMs > 25f) late++
        if (seen < 90) return false
        val bad = late > seen * 0.35f; if (!bad && late < seen * 0.05f) hold = 10_000L
        seen = 0; late = 0; if (!bad) return false
        weak = true; weakUntil = now + hold; hold = (hold * 2).coerceAtMost(160_000L); return true
    }

    fun due(ns: Long, last: Long, gap: Float) = last == 0L || ns - last >= gap * 1e6f

    /** Позвать к следующему кадру; в покое телефон до него спит, а не просыпается на каждое обновление экрана. */
    fun next(cb: Choreographer.FrameCallback, gap: Float) {
        if (gap < 20f) Choreographer.getInstance().postFrameCallback(cb) else Choreographer.getInstance().postFrameCallbackDelayed(cb, (gap - 12f).toLong())
    }
    /** Покой нарушили — не досыпать, а нарисовать ближайший кадр. */
    fun wake(cb: Choreographer.FrameCallback) { val c = Choreographer.getInstance(); c.removeFrameCallback(cb); c.postFrameCallback(cb) }
}
