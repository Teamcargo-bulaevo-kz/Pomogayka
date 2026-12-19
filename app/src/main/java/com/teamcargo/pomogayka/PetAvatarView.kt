package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Персонаж помощника.
 *
 * Лисёнок рисуется из 9 спрайтов (res/drawable-nodpi/fox_*.webp) и анимируется
 * «псевдо-3D» приёмами: сжатие/растяжение, дуга прыжка с тенью, галоп из двух кадров
 * и разворот через сужение по ширине (как поворот карточки), с подсветкой в момент «ребром».
 * Котик и собачка остаются векторными.
 *
 * Высота вида = ширина * HEIGHT_RATIO: сверху запас под прыжок, чтобы персонаж не обрезался окном.
 */
class PetAvatarView(context: Context, private val pet: String) : View(context) {
    companion object {
        const val HEIGHT_RATIO = 1.35f
        private const val TURN_MS = 420L
        private const val GALLOP_MS = 440L
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FAKE_BOLD_TEXT_FLAG).apply { color = 0xFF6D5148.toInt() }
    private val m = Matrix()
    private val cm = ColorMatrix()
    private var mood = "idle"

    /** Спрайтовый ли персонаж (анимирует себя сам; внешние анимации масштаба/поворота не нужны). */
    val selfAnimated: Boolean get() = frames.isNotEmpty()

    private val frames: Map<String, Bitmap> = if (pet == "fox") loadFox() else emptyMap()

    /** Хвосты отдельным слоем (fox_*_tail.webp) и точка крепления хвоста в пикселях кадра 320×320. */
    private val tailPivot = mapOf(
        "idle" to (215f to 286f), "wave" to (204f to 282f), "sad" to (240f to 296f),
        "yawn" to (202f to 296f), "stretch" to (132f to 152f)
    )
    private val tm = Matrix()

    // --- моргание: 0..170 мс полуприкрыт → закрыт → полуприкрыт ---
    private var nextBlinkAt = SystemClock.uptimeMillis() + 2000L
    private var blinkStart = -1L

    // --- состояние анимации ---
    private var action: String? = null      // разовое действие: jump, wave, stretch, spin
    private var actionStart = 0L
    private var actionMs = 0L
    private var facing = 1f                 // 1 = смотрит вправо, -1 = влево
    private var turnFrom = 1f
    private var turnStart = -1L
    private var running = false
    private var runStart = 0L
    private var spinBack = 0f               // куда повернуться обратно после "spin"

    private fun loadFox(): Map<String, Bitmap> {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val ids = mapOf(
            "idle" to R.drawable.fox_idle, "blink" to R.drawable.fox_blink, "wave" to R.drawable.fox_wave,
            "yawn" to R.drawable.fox_yawn, "sleep" to R.drawable.fox_sleep, "stretch" to R.drawable.fox_stretch,
            "jump" to R.drawable.fox_jump, "happy" to R.drawable.fox_happy, "sad" to R.drawable.fox_sad,
            // моргание (b1 — полуприкрыт, b2 — закрыт)
            "idle_b1" to R.drawable.fox_idle_b1, "idle_b2" to R.drawable.fox_idle_b2,
            "wave_b1" to R.drawable.fox_wave_b1, "wave_b2" to R.drawable.fox_wave_b2,
            "happy_b1" to R.drawable.fox_happy_b1, "happy_b2" to R.drawable.fox_happy_b2,
            "sad_b2" to R.drawable.fox_sad_b2,
            // хвосты
            "idle_tail" to R.drawable.fox_idle_tail, "wave_tail" to R.drawable.fox_wave_tail,
            "sad_tail" to R.drawable.fox_sad_tail, "yawn_tail" to R.drawable.fox_yawn_tail,
            "stretch_tail" to R.drawable.fox_stretch_tail
        )
        return ids.mapNotNull { (k, id) -> BitmapFactory.decodeResource(resources, id, opts)?.let { k to it } }.toMap()
    }

    fun setMood(value: String) {
        // "blink" от сервиса — просто моргнуть сейчас, позу не менять
        if (value == "blink" && frames.isNotEmpty()) { blinkNow(); return }
        mood = value
        invalidate()
    }

    fun blinkNow() {
        if (blinkStart < 0) blinkStart = SystemClock.uptimeMillis()
        invalidate()
    }

    /** Разовое действие: "jump", "wave", "stretch" (игра), "spin" (разворот на месте туда-обратно). */
    fun play(name: String) {
        action = name
        actionStart = SystemClock.uptimeMillis()
        actionMs = when (name) { "jump" -> 900L; "wave" -> 1300L; "stretch" -> 1500L; "spin" -> TURN_MS * 2 + 250L; else -> 800L }
        if (name == "spin") { spinBack = facing; turnTo(-facing) }
        invalidate()
    }

    /** Повернуться лицом в сторону dir (>0 вправо, <0 влево) с анимацией разворота. */
    fun face(dir: Float) {
        val target = if (dir >= 0f) 1f else -1f
        if (target != facing) turnTo(target)
    }

    private fun turnTo(target: Float) {
        turnFrom = currentFlip()
        facing = target
        turnStart = SystemClock.uptimeMillis()
        invalidate()
    }

    /** Бег (галоп) в сторону dir; stopRun() — остановка. */
    fun startRun(dir: Float) {
        face(dir)
        if (!running) { running = true; runStart = SystemClock.uptimeMillis() }
        invalidate()
    }

    fun stopRun() {
        running = false
        invalidate()
    }

    /** Текущий горизонтальный масштаб с учётом разворота: от -1 до 1. */
    private fun currentFlip(): Float {
        if (turnStart < 0) return facing
        val u = ((SystemClock.uptimeMillis() - turnStart).toFloat() / TURN_MS).coerceIn(0f, 1f)
        if (u >= 1f) { turnStart = -1; return facing }
        val e = (1f - cos(PI.toFloat() * u)) / 2f         // ease in-out
        val c = cos(PI.toFloat() * e)                       // 1 -> 0 -> -1
        return if (e < 0.5f) turnFrom * c else -facing * c
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize((w * HEIGHT_RATIO).toInt(), heightMeasureSpec))
    }

    private fun color(c: Int) { p.color = c; p.style = Paint.Style.FILL }
    private fun oval(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, fill: Int) {
        color(fill); c.drawOval(x-rx, y-ry, x+rx, y+ry, p)
    }
    private fun circle(c: Canvas, x: Float, y: Float, r: Float, fill: Int) {
        color(fill); c.drawCircle(x,y,r,p)
    }
    private fun triangle(c: Canvas, points: Array<Float>, fill: Int) {
        color(fill); val path=Path(); path.moveTo(points[0],points[1]); path.lineTo(points[2],points[3]); path.lineTo(points[4],points[5]); path.close(); c.drawPath(path,p)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (frames.isEmpty()) { drawVector(canvas); return }
        drawFox(canvas)
        // ~30 fps, во сне реже — бережём батарею
        postInvalidateDelayed(if (mood == "sleep" && action == null && !running) 66L else 33L)
    }

    private fun wave01(t: Long, period: Long): Float = sin(2f * PI.toFloat() * (t % period) / period)

    private fun drawFox(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val ground = height - w * 0.04f
        var frame = when (mood) {
            "happy" -> "happy"; "sleep" -> "sleep"; "yawn" -> "yawn"
            "tired", "sleepy" -> "sad"; "play" -> "wave"; else -> "idle"
        }
        var lift = 0f          // высота над землёй, в долях ширины
        var sx = 1f; var sy = 1f
        var rot = 0f

        var wagAmp = 6f; var wagMs = 1600L   // виляние хвостом: амплитуда в градусах и период
        // дыхание / фоновое покачивание
        when (mood) {
            "sleep" -> { sy = 1f + 0.03f * wave01(now, 3200); sx = 1f - 0.012f * wave01(now, 3200) }
            "tired", "sleepy" -> { sy = 1f + 0.012f * wave01(now, 2600); rot = 1.5f * wave01(now, 5200); wagAmp = 3f; wagMs = 3200L }
            "happy", "play" -> { wagAmp = 13f; wagMs = 520L; val h = wave01(now, 700); if (h > 0) lift = 0.05f * h; frame = if ((now / 1400) % 2 == 0L) "happy" else "wave" }
            "yawn" -> { sy = 1.04f; sx = 0.98f }
            else -> { sy = 1f + 0.018f * wave01(now, 2400); rot = 1.2f * wave01(now, 4800) }
        }

        // разовое действие
        val act = action
        if (act != null) {
            val u = (now - actionStart).toFloat() / actionMs
            if (u >= 1f) action = null else when (act) {
                "jump" -> when {
                    u < 0.18f -> { val k = u / 0.18f; frame = "idle"; sy = 1f - 0.16f * k; sx = 1f + 0.10f * k }
                    u < 0.78f -> { val k = (u - 0.18f) / 0.6f; frame = "jump"; lift = 0.25f * sin(PI.toFloat() * k); sy = 1.06f; sx = 0.95f; rot = -8f * (1f - 2f * k) }
                    else -> { val k = (u - 0.78f) / 0.22f; frame = "happy"; sy = 1f - 0.14f * sin(PI.toFloat() * k); sx = 1f + 0.08f * sin(PI.toFloat() * k) }
                }
                "wave" -> { frame = if (u < 0.5f || ((u * 10).toInt() % 2 == 0)) "wave" else "happy"; rot = 4f * sin(u * 6f * PI.toFloat()); lift = 0.03f * abs(sin(u * 4f * PI.toFloat())) }
                "stretch" -> { wagAmp = 16f; wagMs = 600L; when {
                    u < 0.45f -> { frame = "stretch"; sx = 1f + 0.05f * sin(u / 0.45f * PI.toFloat()); sy = 1f - 0.05f * sin(u / 0.45f * PI.toFloat()) }
                    else -> { val k = (u - 0.45f) / 0.55f; frame = "jump"; lift = 0.16f * abs(sin(k * 2f * PI.toFloat())); rot = 10f * sin(k * 2f * PI.toFloat()) }
                } }
                "spin" -> {
                    frame = "happy"
                    if (now - actionStart > TURN_MS + 120 && turnStart < 0 && facing != spinBack) turnTo(spinBack)
                    lift = 0.06f * sin(PI.toFloat() * u)
                }
            }
        }

        // бег: галоп из двух кадров (вытянутый — в полёте собранный)
        if (running && action == null) {
            val ph = ((now - runStart) % GALLOP_MS).toFloat() / GALLOP_MS
            lift = 0.13f * sin(PI.toFloat() * ph)
            frame = if (ph in 0.12f..0.88f) "jump" else "stretch"
            rot = 7f * cos(PI.toFloat() * ph)
            sx = if (frame == "stretch") 1.06f else 0.97f
            sy = if (frame == "stretch") 0.93f else 1.04f
        }

        if (act == "wave" || act == "jump" || act == "spin") { wagAmp = 12f; wagMs = 560L }

        // моргание — только для кадров с открытыми глазами
        if (blinkStart < 0 && now >= nextBlinkAt && mood != "sleep") blinkStart = now
        var face = frame
        if (blinkStart >= 0) {
            val e = now - blinkStart
            if (e > 170) {
                blinkStart = -1
                // иногда моргает дважды подряд
                nextBlinkAt = now + if (Math.random() < 0.2) 220L else (2500L + (Math.random() * 4000).toLong())
            } else {
                val stage = if (e in 50L..120L) "_b2" else "_b1"
                face = when {
                    frames.containsKey(frame + stage) -> frame + stage
                    frames.containsKey(frame + "_b2") -> frame + "_b2"
                    else -> frame
                }
            }
        }

        val flip = currentFlip()
        val bmp = frames[face] ?: frames["idle"] ?: return
        val liftPx = lift * w

        // тень: меньше и светлее, когда персонаж высоко
        val sh = (1f - lift * 2.2f).coerceIn(0.35f, 1f)
        val shW = w * 0.30f * sh * max(0.75f, abs(flip))
        shadowPaint.alpha = (60 * sh).toInt()
        canvas.drawOval(w / 2 - shW, ground - w * 0.045f * sh, w / 2 + shW, ground + w * 0.045f * sh, shadowPaint)

        // спрайт: квадрат w×w, «ноги» у нижнего края; масштаб относительно точки опоры
        val scale = w / bmp.width
        val edge = 1f - abs(flip)                       // 0 — анфас, 1 — «ребром» во время разворота
        val fx = (if (flip >= 0) 1f else -1f) * max(0.10f, abs(flip))
        m.reset()
        m.postTranslate(-bmp.width / 2f, -bmp.height.toFloat())
        m.postScale(scale * sx * fx, scale * sy * (1f + 0.04f * edge))
        m.postSkew(0f, 0.10f * edge * (if (turnFrom > 0) 1f else -1f))
        m.postRotate(rot * (if (flip >= 0) 1f else -1f))
        m.postTranslate(w / 2f, ground - liftPx)
        if (edge > 0.02f) {
            // в момент разворота бок слегка темнее — создаёт ощущение объёма
            val d = 1f - 0.28f * edge
            cm.setScale(d, d, d, 1f)
            spritePaint.colorFilter = ColorMatrixColorFilter(cm)
        } else spritePaint.colorFilter = null
        // хвост рисуем позади тела, поворачивая вокруг корня
        val tail = frames[frame + "_tail"]
        val piv = tailPivot[frame]
        if (tail != null && piv != null) {
            val k = (now % wagMs).toFloat() / wagMs
            val ang = wagAmp * sin(2f * PI.toFloat() * k) + wagAmp * 0.25f * sin(4f * PI.toFloat() * k)
            tm.reset()
            tm.postRotate(ang, piv.first, piv.second)
            tm.postConcat(m)
            canvas.drawBitmap(tail, tm, spritePaint)
        }
        canvas.drawBitmap(bmp, m, spritePaint)

        if (mood == "sleep" && action == null) {
            for (i in 0 until 3) {
                val ph = ((now + i * 900L) % 2700L) / 2700f
                zPaint.textSize = w * (0.10f + 0.06f * ph)
                zPaint.alpha = (255 * sin(PI.toFloat() * ph)).toInt().coerceIn(0, 255)
                canvas.drawText(if (i == 1) "Z" else "z", w * (0.62f + 0.18f * ph), height - w * (0.62f + 0.45f * ph), zPaint)
            }
        }
    }

    private fun drawVector(canvas: Canvas) {
        val s = width / 100f
        canvas.save(); canvas.translate(0f, (height - width).toFloat()); canvas.scale(s, s)
        val white=0xFFFFF7E8.toInt(); val dark=0xFF49372F.toInt(); val pink=0xFFF18F91.toInt()
        val sleeping = mood == "sleep"
        val yawning = mood == "yawn"
        val blinking = mood == "blink"
        val tired = mood == "tired" || mood == "sleepy" || sleeping || yawning
        val excited = mood == "happy" || mood == "play"
        when (pet) {
            "cat" -> {
                triangle(canvas,arrayOf(16f,42f,22f,5f,45f,30f),0xFF9C9AA8.toInt())
                triangle(canvas,arrayOf(55f,30f,79f,5f,84f,44f),0xFF9C9AA8.toInt())
                triangle(canvas,arrayOf(24f,30f,26f,15f,39f,30f),pink)
                triangle(canvas,arrayOf(61f,30f,75f,15f,77f,32f),pink)
                circle(canvas,50f,53f,38f,0xFFB9B7C4.toInt())
                if (tired || blinking) { oval(canvas,35f,53f,5f,2f,dark); oval(canvas,65f,53f,5f,2f,dark) }
                else { oval(canvas,35f,53f,4f,if (excited) 7f else 6f,dark); oval(canvas,65f,53f,4f,if (excited) 7f else 6f,dark); circle(canvas,36f,51f,1.5f,white); circle(canvas,66f,51f,1.5f,white) }
                circle(canvas,50f,65f,4f,pink)
                if (yawning) oval(canvas,50f,73f,5f,8f,dark) else oval(canvas,50f,73f,2f,5f,dark)
                circle(canvas,26f,67f,6f,0xFFFFB7B4.toInt()); circle(canvas,74f,67f,6f,0xFFFFB7B4.toInt())
            }
            "dog" -> {
                oval(canvas,16f,52f,15f,29f,0xFF9A633D.toInt()); oval(canvas,84f,52f,15f,29f,0xFF9A633D.toInt())
                circle(canvas,50f,53f,39f,0xFFDCA66D.toInt()); oval(canvas,50f,70f,21f,16f,white)
                if (tired || blinking) { oval(canvas,35f,51f,5f,2f,dark); oval(canvas,65f,51f,5f,2f,dark) }
                else { oval(canvas,35f,51f,4f,6f,dark); oval(canvas,65f,51f,4f,6f,dark); circle(canvas,36f,49f,1.5f,white); circle(canvas,66f,49f,1.5f,white) }
                circle(canvas,50f,67f,5f,dark)
                if (yawning) oval(canvas,50f,78f,5f,7f,dark) else oval(canvas,50f,77f,2f,4f,dark)
                circle(canvas,26f,68f,6f,0xFFFFB7B4.toInt()); circle(canvas,74f,68f,6f,0xFFFFB7B4.toInt())
            }
            else -> {
                triangle(canvas,arrayOf(13f,48f,24f,5f,47f,34f),0xFFE87932.toInt())
                triangle(canvas,arrayOf(53f,34f,78f,5f,88f,49f),0xFFE87932.toInt())
                triangle(canvas,arrayOf(23f,35f,26f,17f,39f,33f),0xFFFFD0A0.toInt())
                triangle(canvas,arrayOf(61f,33f,76f,17f,79f,36f),0xFFFFD0A0.toInt())
                circle(canvas,50f,55f,38f,0xFFEF8B3F.toInt()); oval(canvas,50f,70f,22f,15f,0xFFFFE8C8.toInt())
                if (tired) { oval(canvas,35f,53f,5f,2f,dark); oval(canvas,65f,53f,5f,2f,dark) }
                else { oval(canvas,35f,53f,4f,if (mood=="happy") 7f else 6f,dark); oval(canvas,65f,53f,4f,if (mood=="happy") 7f else 6f,dark) }
                circle(canvas,50f,68f,4f,dark)
                if (yawning) oval(canvas,50f,77f,5f,8f,dark) else oval(canvas,50f,76f,2f,4f,dark)
                circle(canvas,25f,68f,6f,0xFFFFB7B4.toInt()); circle(canvas,75f,68f,6f,0xFFFFB7B4.toInt())
            }
        }
        if (sleeping) {
            color(0xFF6D5148.toInt()); p.textSize=15f; canvas.drawText("z",72f,18f,p); canvas.drawText("Z",82f,8f,p)
        }
        if (mood == "play" || mood == "happy") {
            color(0xFFFFC85A.toInt()); circle(canvas,12f,24f,3f,p.color); circle(canvas,88f,27f,2.5f,p.color)
        }
        canvas.restore()
    }
}
