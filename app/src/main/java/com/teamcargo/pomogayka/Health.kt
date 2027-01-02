package com.teamcargo.pomogayka

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Почему помощник пропадал: запоминает ошибки и спрашивает у Android причину последней остановки. */
object Health {
    private var hooked = false

    fun watch(ctx: Context) {
        if (hooked) return
        hooked = true
        val prefs = ctx.applicationContext.getSharedPreferences("health", Context.MODE_PRIVATE)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { prefs.edit().putLong("crash_at", System.currentTimeMillis()).putString("crash", e.stackTraceToString().take(1500))
                .putString("crashes", ((prefs.getString("crashes", "") ?: "").split(',').filter { it != "" }.takeLast(4) + System.currentTimeMillis().toString()).joinToString(",")).commit() } catch (_: Throwable) {}
            old?.uncaughtException(t, e)
        }
    }

    /** Падает раз за разом (трижды за десять минут): сам больше не поднимается, ждёт, когда включат. */
    fun looping(ctx: Context): Boolean = (ctx.getSharedPreferences("health", Context.MODE_PRIVATE).getString("crashes", "") ?: "").split(',').count { System.currentTimeMillis() - (it.toLongOrNull() ?: 0L) < 600_000 } >= 3

    private fun time(ms: Long) = SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(ms))

    /** Одна-две строки для экрана приложения; null — ничего подозрительного. */
    fun lastStop(ctx: Context): String? {
        val prefs = ctx.getSharedPreferences("health", Context.MODE_PRIVATE)
        val crashAt = prefs.getLong("crash_at", 0L)
        if (System.currentTimeMillis() - crashAt < 3 * 24 * 3600_000L) return "${time(crashAt)} — ошибка в приложении. Пришли это разработчику:\n${prefs.getString("crash", "")!!.lines().take(6).joinToString("\n")}"
        if (Build.VERSION.SDK_INT < 30) return null
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val last = try { am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() } catch (_: Exception) { null } ?: return null
        val why = when (last.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "телефону не хватило памяти, и он закрыл приложение"
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "ошибка в приложении"
            ApplicationExitInfo.REASON_ANR -> "приложение зависло"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "телефон решил, что приложение тратит слишком много ресурсов"
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "закрыто вручную, очисткой недавних приложений или обновлением"
            ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_FREEZER -> "телефон закрыл приложение в фоне (экономия батареи)"
            else -> return null
        }
        return "${time(last.timestamp)} — $why."
    }
}
