package com.teamcargo.pomogayka

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Включён ли питомец и как его включить и выключить — одинаково из приложения, шторки и после перезагрузки. */
object Power {
    private fun prefs(c: Context) = c.getSharedPreferences("pet_prefs", Context.MODE_PRIVATE)
    fun allowed(c: Context) = Settings.canDrawOverlays(c)
    fun on(c: Context) = allowed(c) && prefs(c).let { it.getBoolean("pet_on", false) && !it.getBoolean("pet_away", false) }
    fun send(c: Context, action: String?) {
        val i = Intent(c, FloatingAssistantService::class.java).setAction(action)
        try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (e: Exception) { android.util.Log.i("Pomogayka", "не запустился: ${e.message}") }
    }
    /** Выйдет из корзинки. */
    fun turnOn(c: Context) { prefs(c).edit().putBoolean("pet_on", true).apply(); send(c, FloatingAssistantService.CALL) }
    /** Уйдёт в корзинку, уснёт и пропадёт. */
    fun turnOff(c: Context) { if (on(c)) send(c, FloatingAssistantService.BASKET) }
}

/** Кнопка «Помогайка» в быстрых настройках шторки: включить или выключить, не открывая приложение. */
class PetTile : TileService() {
    override fun onStartListening() { show(Power.on(this)) }
    private fun show(on: Boolean) { val t = qsTile ?: return; t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; t.label = "Помогайка"; if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "Гуляет" else "Спит"; t.updateTile() }
    override fun onClick() {
        if (!Power.allowed(this)) { val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 30, i, android.app.PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION") startActivityAndCollapse(i); return }
        val on = Power.on(this); if (on) Power.turnOff(this) else Power.turnOn(this); show(!on)
    }
}

/** Телефон перезагрузили или приложение обновили: если питомец был включён — возвращается сам. */
class Comeback : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        if (i?.action != Intent.ACTION_BOOT_COMPLETED && i?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Power.on(c)) Power.send(c, null)
    }
}
