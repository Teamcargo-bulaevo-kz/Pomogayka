import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Предохранитель. Питомец никогда не должен мешать компьютеру, поэтому:
 * — закрыть его можно пятью способами, и два из них (сочетание клавиш и ярлык «Pomogayka STOP») действуют, даже когда он завис;
 * — если завис, съел память, грузит процессор или сыплет ошибками — закрывается сам и больше не запускается, пока не откроют;
 * — уступает процессор всем остальным программам.
 */
object Guard {
    const val PORT = 47613
    private const val OFF = 'x'.code
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val here: InetAddress get() = InetAddress.getLoopbackAddress()

    // ---------- закрыть ----------
    /** Закрыться прямо сейчас. Не ждёт ни окон, ни анимации; если Java замешкается — через секунду обрывает. */
    fun exit(why: String = "") {
        Thread { Thread.sleep(1_000); Runtime.getRuntime().halt(if (why == "") 0 else 3) }.apply { isDaemon = true; start() }
        try { if (why != "") { println("закрылся сам: $why"); prefs.put("guard_why", why); prefs.putLong("guard_at", System.currentTimeMillis()) }; prefs.flush() } catch (_: Throwable) {}
        Runtime.getRuntime().halt(if (why == "") 0 else 3)
    }
    /** Почему закрылся в прошлый раз; null — всё было хорошо. Помнит три дня. */
    val last: String? get() = prefs.get("guard_why", null)?.takeIf { System.currentTimeMillis() - prefs.getLong("guard_at", 0L) < 3 * 24 * 3_600_000L }

    /** Ярлык «Pomogayka STOP»: попросить по-хорошему, а не послушался за две секунды — остановить. */
    fun stopOther() {
        fun free() = try { Socket().use { it.connect(InetSocketAddress(here, PORT), 400) }; false } catch (_: Exception) { true }
        try { Socket().use { s -> s.connect(InetSocketAddress(here, PORT), 800); s.getOutputStream().apply { write(OFF); flush() }; s.soTimeout = 600; try { s.getInputStream().read() } catch (_: Exception) {} } } catch (_: Exception) {}
        // только сама программа из этой же папки; чужих с похожим именем не трогает
        val app = System.getProperty("jpackage.app-path")?.let { java.io.File(it).parentFile }?.let { java.io.File(it, if (windows) "Pomogayka.exe" else "Pomogayka").path }
        fun pets() = if (app == null) emptyList() else ProcessHandle.allProcesses().filter { p -> p.pid() != ProcessHandle.current().pid() && p.info().command().map { it.equals(app, ignoreCase = true) }.orElse(false) }.toList()
        for (i in 0 until 20) { if (pets().isEmpty() && (app != null || free())) break; Thread.sleep(100) }
        val left = pets(); left.forEach { it.destroyForcibly() }; left.forEach { try { it.onExit().get(3, TimeUnit.SECONDS) } catch (_: Exception) {} }
        println(if (pets().isEmpty()) "питомец выключен" else "не получилось выключить"); Runtime.getRuntime().halt(if (pets().isEmpty()) 0 else 1)
    }

    /** Дверь: второй запуск зовёт питомца, ярлык STOP — закрывает. Свой поток, поэтому работает и при зависшей картинке. */
    fun listen(door: ServerSocket, call: () -> Unit) = Thread {
        while (true) try { door.accept().use { s -> s.soTimeout = 500; val c = try { s.getInputStream().read() } catch (_: Exception) { -1 }; if (c == OFF) exit() else call() } } catch (_: Exception) { if (door.isClosed) break; Thread.sleep(200) }
    }.apply { isDaemon = true; name = "door"; start() }

    // ---------- Ctrl+Alt+P ----------
    private interface User32 : Library {
        fun RegisterHotKey(win: Pointer?, id: Int, mods: Int, key: Int): Boolean
        fun GetMessageW(m: Msg, win: Pointer?, from: Int, to: Int): Int
    }
    private interface Kernel : Library { fun GetCurrentProcess(): Pointer; fun SetPriorityClass(p: Pointer, c: Int): Boolean }
    private interface Reg : Library { fun RegDeleteKeyValueW(key: Pointer, path: WString, name: WString): Int }
    @Structure.FieldOrder("win", "message", "w", "l", "time", "x", "y", "extra")
    class Msg : Structure() { @JvmField var win: Pointer? = null; @JvmField var message = 0; @JvmField var w: Pointer? = null; @JvmField var l: Pointer? = null; @JvmField var time = 0; @JvmField var x = 0; @JvmField var y = 0; @JvmField var extra = 0 }
    /** Сочетание занято другой программой — работают остальные способы. Windows сообщает только об этом сочетании, других клавиш программа не видит. */
    @Volatile var hotkey = false; private set
    private fun keys() = Thread {
        try { val u = Native.load("user32", User32::class.java); hotkey = u.RegisterHotKey(null, 1, 0x0001 or 0x0002 or 0x4000, 'P'.code); println("Ctrl+Alt+P: $hotkey")
            val m = Msg(); while (hotkey && u.GetMessageW(m, null, 0, 0) > 0) if (m.message == 0x0312) exit() } catch (_: Throwable) { hotkey = false }
    }.apply { isDaemon = true; name = "hotkey"; start() }

    // ---------- сторож ----------
    private val beats = AtomicInteger(); private val errors = AtomicInteger()
    /** Кадр прошёл: окна отвечают. */
    fun beat() { beats.incrementAndGet() }
    private fun cpu() = ProcessHandle.current().info().totalCpuDuration().map { it.toNanos() }.orElse(0L)

    fun start() {
        Thread.setDefaultUncaughtExceptionHandler { t, e -> System.err.println("ошибка в ${t.name}"); e.printStackTrace(); if (e is OutOfMemoryError) exit("не хватило памяти"); errors.incrementAndGet() }
        if (windows) {
            keys()
            try { Native.load("kernel32", Kernel::class.java).let { it.SetPriorityClass(it.GetCurrentProcess(), 0x4000) } } catch (_: Throwable) {}      // ниже обычного: сначала все остальные
            // в версии 1.0.14 можно было включить запуск вместе с Windows; теперь его нет — убираем и след
            try { Native.load("advapi32", Reg::class.java).RegDeleteKeyValueW(Pointer.createConstant(0xFFFFFFFF80000001uL.toLong()), WString("Software\\Microsoft\\Windows\\CurrentVersion\\Run"), WString("Pomogayka")) } catch (_: Throwable) {}
        }
        Thread {
            // считает свои секунды, а не часы: компьютер спал — это не зависание
            var was = -1; var still = 0; var full = 0; var n = 0; var spent = cpu(); var at = System.nanoTime(); val r = Runtime.getRuntime()
            while (true) { Thread.sleep(1_000); n++
                val b = beats.get(); still = if (b == was && b > 0) still + 1 else 0; was = b
                if (still >= 15) exit("завис")
                full = if (r.totalMemory() - r.freeMemory() > r.maxMemory() * 0.92) full + 1 else 0
                if (full >= 20) exit("занял слишком много памяти")
                if (n % 60 == 0) { val c = cpu(); val t = System.nanoTime(); val load = (c - spent).toDouble() / (t - at); spent = c; at = t
                    if (load > 1.5) exit("слишком нагружал процессор"); if (errors.getAndSet(0) > 30) exit("слишком много ошибок") }
            }
        }.apply { isDaemon = true; name = "guard"; priority = Thread.MAX_PRIORITY; start() }
    }
}
