import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.Switch
import com.teamcargo.pomogayka.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.io.File

/** Снимки экрана приложения и проверка выключателей. Картинки — в build/ui. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE, qualifiers = "w393dp-h830dp-xhdpi")
class UiTest {
    private fun save(v: View, name: String, w: Int = v.width, h: Int = v.height) { val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File("build/ui").mkdirs(); File("build/ui/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun long(a: MainActivity, name: String) { val s = all(a.window.decorView).first { it is ScrollView } as ScrollView; val c = s.getChildAt(0); val w = s.width; c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); c.layout(0, 0, w, c.measuredHeight); save(c, name) }
    private fun open(on: Boolean, vararg extra: Pair<String, Any>): MainActivity {
        ShadowSettings.setCanDrawOverlays(true); val app = RuntimeEnvironment.getApplication(); shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(true)
        app.getSharedPreferences("pet_prefs", 0).edit().clear().putBoolean("pet_on", on).apply { extra.forEach { (k, v) -> if (v is Boolean) putBoolean(k, v) else putString(k, v as String) } }.commit()
        MainActivity::class.java.getDeclaredField("yard").apply { isAccessible = true }.set(null, null)
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { shadowOf(android.os.Looper.getMainLooper()).idle() }
    }
    @Test fun off() { val a = open(false); save(a.window.decorView, "1_off"); long(a, "2_long")
        assertNotNull(MainActivity.yard); val sw = all(a.window.decorView).filterIsInstance<Switch>(); assertEquals(10, sw.count { it.isShown || it.contentDescription == "Питомец на экране" })
        // главный выключатель зовёт питомца
        sw.first { it.contentDescription == "Питомец на экране" }.performClick(); val i = shadowOf(a).nextStartedService; assertEquals(FloatingAssistantService.CALL, i?.action); assertTrue(Power.on(a)) }
    @Test fun on() { val a = open(true, "ui_open_habits" to true, "ui_open_lines" to true, "ui_open_live" to true, "ui_open_help" to true, "ui_open_album" to true, "pet_name" to "Мурзик", "album" to "PET,FLY,BALL", "pet" to "cat"); save(a.window.decorView, "3_on")
        val v = all(a.window.decorView); val b = v.filterIsInstance<android.widget.Button>(); b.first { it.text == "Включить всё" }.performClick()
        val o = com.teamcargo.pomogayka.rig.Options(PrefStore(a.getSharedPreferences("pet_prefs", 0))); assertTrue(com.teamcargo.pomogayka.rig.Feature.entries.all { o.on(it) })
        all(a.window.decorView).filterIsInstance<android.widget.LinearLayout>().filter { it.isClickable && it.childCount == 2 && it.getChildAt(0) is android.widget.TextView }.forEach { it.performClick() }
        long(a, "4_all")
        b.first { it.text == "Выключить всё" }.performClick(); assertFalse(com.teamcargo.pomogayka.rig.Feature.entries.any { o.on(it) }) }
    @Test @Config(qualifiers = "w393dp-h830dp-night-xhdpi") fun dark() { val a = open(false, "pet" to "dog", "ui_open_habits" to true); save(a.window.decorView, "5_dark") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun small() { val a = open(false); save(a.window.decorView, "6_small"); long(a, "7_small_long") }
    @Test @Config(qualifiers = "w830dp-h393dp-land-xhdpi") fun lying() { val a = open(true); save(a.window.decorView, "8_land"); assertNull(MainActivity.yard) }
    @Test fun noPermission() { ShadowSettings.setCanDrawOverlays(false); val a = open(false).also { ShadowSettings.setCanDrawOverlays(false) }; all(a.window.decorView).filterIsInstance<Switch>().first { it.contentDescription == "Питомец на экране" }.performClick()
        assertEquals(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, shadowOf(a).nextStartedActivity?.action); assertFalse(Power.on(a)) }
}
