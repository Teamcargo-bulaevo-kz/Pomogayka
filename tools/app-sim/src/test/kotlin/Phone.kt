import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.teamcargo.pomogayka.*
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.Calendar

/** Телефон без телефона: служба с питомцем, пальцы и ускоренное время. */
class Phone(hour: Int = 12, pet: String = "fox", set: Map<String, String> = emptyMap()) {
    val app = RuntimeEnvironment.getApplication()
    val prefs = app.getSharedPreferences("pet_prefs", 0)
    init {
        ShadowSettings.setCanDrawOverlays(true)
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(STEP))
        prefs.edit().clear().putString("pet", pet).putBoolean("pet_on", true).apply { set.forEach { (k, v) -> putString(k, v) } }.apply()
    }
    private val dayStart = Calendar.getInstance().apply { set(2026, 5, 17, hour, 0, 0) }.timeInMillis - SystemClock.uptimeMillis()
    init { wall = { dayStart + SystemClock.uptimeMillis() } }
    val service: FloatingAssistantService by lazy { Robolectric.buildService(FloatingAssistantService::class.java).create().get() }
    fun send(a: String?) { service.onStartCommand(Intent().setAction(a), 0, 1) }
    fun <T> get(o: Any, n: String): T { var c: Class<*>? = o.javaClass; while (c != null) { try { val f = c.getDeclaredField(n); f.isAccessible = true; @Suppress("UNCHECKED_CAST") return f.get(o) as T } catch (_: NoSuchFieldException) { c = c.superclass } }; error("нет поля $n") }
    val brain: FoxBrain? get() = get(service, "brain")
    val view: PetAvatarView? get() = get(service, "bubble")
    val params: WindowManager.LayoutParams get() = get(service, "params")
    val now get() = SystemClock.uptimeMillis()
    private val canvas = Blank()
    private var frame = 0
    /** Прожить один кадр: время, логика, рисование. */
    fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP))
        val v = view ?: return; if (v.width == 0) { v.measure(View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(params.height, View.MeasureSpec.EXACTLY)); v.layout(0, 0, params.width, params.height) }
        v.draw(canvas); frame++
    }
    fun live(sec: Float, each: () -> Unit = {}) { val end = now + (sec * 1000).toLong(); while (now < end) { step(); each() } }

    private var downAt = 0L
    fun touch(kind: Int, x: Float, y: Float) { if (kind == MotionEvent.ACTION_DOWN) downAt = now; val e = MotionEvent.obtain(downAt, now, kind, x, y, 0); brain?.onTouch(e); e.recycle() }
    fun centre() = floatArrayOf(params.x + params.width / 2f, params.y + params.height * 0.6f)
    fun journal() = ShadowLog.getLogsForTag("Pomogayka").map { it.msg }
    companion object { const val STEP = 50L }
}

/** Холст, на котором ничего не остаётся: для ускоренной жизни картинка не нужна, нужен только ход рисования. */
class Blank : Canvas() {
    override fun drawPath(p: android.graphics.Path, q: android.graphics.Paint) {}
    override fun drawOval(l: Float, t: Float, r: Float, b: Float, p: android.graphics.Paint) {}
    override fun drawOval(o: android.graphics.RectF, p: android.graphics.Paint) {}
    override fun drawCircle(x: Float, y: Float, r: Float, p: android.graphics.Paint) {}
    override fun drawLine(a: Float, b: Float, c: Float, d: Float, p: android.graphics.Paint) {}
    override fun drawLines(a: FloatArray, p: android.graphics.Paint) {}
    override fun drawText(t: String, x: Float, y: Float, p: android.graphics.Paint) {}
    override fun drawRect(a: Float, b: Float, c: Float, d: Float, p: android.graphics.Paint) {}
}
