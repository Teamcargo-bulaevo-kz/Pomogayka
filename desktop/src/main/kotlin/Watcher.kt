import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.teamcargo.pomogayka.rig.Attention
import java.awt.MouseInfo
import java.awt.Point

/**
 * Чем занят хозяин: печатает, крутит колесо, смотрит видео.
 * Система спрашивается только «когда был последний ввод» и «не держит ли кто-то экран включённым»:
 * какие именно клавиши нажаты, программа не знает и узнать этим способом не может (GetAsyncKeyState спрашивает только о кнопках мыши).
 * На экран смотрит другое место — ScreenLines: ищет полоски, картинка остаётся в памяти и тут же забывается.
 */
class Watcher(private val att: Attention) {
    private interface User32 : Library { fun GetLastInputInfo(p: LastInput): Boolean; fun GetAsyncKeyState(key: Int): Short }
    private interface Power : Library { fun CallNtPowerInformation(level: Int, i: Pointer?, il: Int, o: IntByReference, ol: Int): Int }
    private interface Shell : Library { fun SHQueryUserNotificationState(o: IntByReference): Int }
    private interface Graphics : Library { fun CGEventSourceCounterForEventType(state: Int, type: Int): Int }
    @Structure.FieldOrder("cbSize", "dwTime")
    class LastInput : Structure() { @JvmField var cbSize = 8; @JvmField var dwTime = 0 }

    private val os = System.getProperty("os.name").lowercase()
    private val user = if ("windows" in os) load { Native.load("user32", User32::class.java) } else null
    private val power = if ("windows" in os) load { Native.load("powrprof", Power::class.java) } else null
    private val shell = if ("windows" in os) load { Native.load("shell32", Shell::class.java) } else null
    private val mac = if ("mac" in os) load { Native.load("ApplicationServices", Graphics::class.java) } else null
    private fun <T> load(f: () -> T): T? = try { f() } catch (_: Throwable) { null }
    /** Умеет ли замечать печать и прокрутку на этой системе. */
    val works get() = user != null || mac != null

    private val info = LastInput()
    private var tick = 0; private var mouse = Point(); private var movedAt = 0L; private var clickAt = 0L
    private var lastAt = 0L; private var streak = 0; private var waiting = 0L; private var keyAt = 0L
    private var keys = 0; private var wheel = 0; private var first = true
    private var askedAt = 0L; @Volatile private var busy = false; @Volatile var video = false; private set
    @Volatile var music = false; private set
    @Volatile var game = false; private set
    /** До какого времени звучал сам питомец — это не музыка. */
    @Volatile var mine = 0L

    fun poll(now: Long) {
        // в игре клавиши — это бег и прыжки, а не печать
        if (!game) try { input(now) } catch (_: Throwable) {}
        if (now - askedAt > 2_000 && !busy) { askedAt = now; busy = true
            Thread { try { look() } catch (_: Throwable) {} finally { busy = false } }.apply { isDaemon = true; start() } }
        att.video(video, now); att.music(music && !video && now - mine > 2_500, now); att.open(if (game) "game" else "", now)
    }

    private fun input(now: Long) {
        val m = MouseInfo.getPointerInfo()?.location ?: mouse
        if (m != mouse) { mouse = m; movedAt = now }
        user?.let { u ->
            if (((1..6).any { it != 3 && u.GetAsyncKeyState(it) < 0 })) clickAt = now          // кнопки мыши — не печать
            if (waiting != 0L && now - waiting > 60) { waiting = 0L; if (streak < 3) single(now) }      // пачки не вышло — одиночное нажатие
            if (!u.GetLastInputInfo(info) || info.dwTime == tick) return
            val fresh = tick != 0; tick = info.dwTime
            if (!fresh || now - movedAt < 90 || now - clickAt < 150) return
            // колесо сыплет событиями пачкой, пальцы по клавишам — реже: ждём чуть-чуть, чтобы различить
            streak = if (now - lastAt < 50) streak + 1 else 1
            lastAt = now; waiting = now
            if (streak >= 3) att.scroll(now)
        }
        mac?.let { g ->
            val k = g.CGEventSourceCounterForEventType(0, 10); val w = g.CGEventSourceCounterForEventType(0, 22)
            if (!first) { if (k != keys) att.key(now); if (w != wheel) att.scroll(now) }
            keys = k; wheel = w; first = false
        }
    }

    /** Одиночное событие: рука только что водила мышью (и не щёлкала) — щёлкнуло колесо, иначе клавиша. */
    private fun single(now: Long) {
        if (movedAt > clickAt + 300 && now - movedAt < 4_000) att.scroll(now)
        else if (now - keyAt > 110) { keyAt = now; att.key(now) }                    // нажал и отпустил — одна буква
    }

    /**
     * Видео — кто-то просит не гасить экран (так делают браузеры и плееры), музыка — звук идёт, а экран гаснуть может,
     * игра — программа заняла весь экран целиком. Сам звук не слушается.
     */
    private fun look() {
        val p = power
        if (p != null) {
            val r = IntByReference(); val v = if (p.CallNtPowerInformation(16, null, 0, r, 4) == 0) r.value else 0
            video = v and 2 != 0; music = v and 1 != 0 && !video
            val q = IntByReference(); game = shell != null && shell.SHQueryUserNotificationState(q) == 0 && q.value == 3
        } else if (mac != null) {
            val t = ProcessBuilder("pmset", "-g", "assertions").redirectErrorStream(true).start().inputStream.bufferedReader().readText().lines().map { it.trim() }
            video = t.any { it.startsWith("PreventUserIdleDisplaySleep") && it.endsWith("1") }
            music = !video && t.any { "coreaudiod" in it && "audio" in it.lowercase() }
        } else music = java.io.File("/proc/asound").listFiles { f -> f.name.startsWith("card") }?.any { c -> c.listFiles { f -> f.name.matches(Regex("pcm\\d+p")) }?.any { d -> d.listFiles { f -> f.name.startsWith("sub") }?.any { runCatching { "RUNNING" in it.resolve("status").readText() }.getOrDefault(false) } == true } == true } == true
    }
}
