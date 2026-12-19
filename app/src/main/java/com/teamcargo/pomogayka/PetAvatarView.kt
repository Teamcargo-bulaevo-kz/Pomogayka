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
 * Котик и собачка используют объёмную векторную графику с градиентами, бликами и мимикой.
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
        val scale = width / 100f
        canvas.save()
        canvas.translate(0f, (height - width).toFloat())
        canvas.scale(scale, scale)

        val dark = 0xFF49372F.toInt()
        val white = 0xFFFFF8EE.toInt()
        val pink = 0xFFF18F91.toInt()
        val softPink = 0xFFFFB8B5.toInt()
        val sleeping = mood == "sleep"
        val yawning = mood == "yawn"
        val blinking = mood == "blink"
        val tired = mood == "tired" || mood == "sleepy" || sleeping || yawning
        val happy = mood == "happy" || mood == "play"
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)

        fun gradientOval(cx: Float, cy: Float, rx: Float, ry: Float, light: Int, base: Int, darkEdge: Int) {
            gp.style = Paint.Style.FILL
            gp.shader = android.graphics.RadialGradient(
                cx - rx * 0.28f, cy - ry * 0.32f, max(rx, ry) * 1.35f,
                intArrayOf(light, base, darkEdge), floatArrayOf(0f, 0.62f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawOval(cx-rx, cy-ry, cx+rx, cy+ry, gp)
            gp.shader = null
        }
        fun gradientCircle(cx: Float, cy: Float, r: Float, light: Int, base: Int, edge: Int) {
            gradientOval(cx, cy, r, r, light, base, edge)
        }
        fun stroke(points: FloatArray, color: Int, width: Float = 1.8f) {
            gp.shader = null
            gp.color = color
            gp.style = Paint.Style.STROKE
            gp.strokeWidth = width
            gp.strokeCap = Paint.Cap.ROUND
            gp.strokeJoin = Paint.Join.ROUND
            val path = Path()
            path.moveTo(points[0], points[1])
            var i = 2
            while (i + 1 < points.size) { path.lineTo(points[i], points[i+1]); i += 2 }
            canvas.drawPath(path, gp)
            gp.style = Paint.Style.FILL
        }
        fun eye(x: Float, y: Float, iris: Int) {
            if (tired || blinking) {
                stroke(floatArrayOf(x-5f,y, x-2f,y-1.5f, x+2f,y-1.5f, x+5f,y), dark, 2.2f)
            } else {
                gradientOval(x, y, 5.2f, if (happy) 7.4f else 6.5f, 0xFFFFFFFF.toInt(), iris, 0xFF30251F.toInt())
                oval(canvas, x, y+1f, 2.4f, 4.4f, 0xFF211B1A.toInt())
                circle(canvas, x-1.5f, y-2.2f, 1.8f, white)
                circle(canvas, x+1.6f, y+2f, 0.8f, 0xFFFFD9B7.toInt())
            }
        }

        // Тень и маленькое туловище, чтобы персонаж выглядел объёмнее.
        oval(canvas, 50f, 94f, 27f, 5f, 0x26000000)
        when (pet) {
            "cat" -> {
                gradientOval(50f, 88f, 24f, 16f, 0xFFE9E7F0.toInt(), 0xFFAAA9B8.toInt(), 0xFF777887.toInt())
                gradientOval(17f, 51f, 12f, 27f, 0xFFD0CEDB.toInt(), 0xFF8E8D9D.toInt(), 0xFF656575.toInt())
                gradientOval(83f, 51f, 12f, 27f, 0xFFD0CEDB.toInt(), 0xFF8E8D9D.toInt(), 0xFF656575.toInt())
                triangle(canvas, arrayOf(12f,43f,22f,5f,46f,31f), 0xFF9C9BAA.toInt())
                triangle(canvas, arrayOf(54f,31f,78f,5f,89f,43f), 0xFF9C9BAA.toInt())
                triangle(canvas, arrayOf(22f,31f,25f,15f,39f,31f), 0xFFF5A5B0.toInt())
                triangle(canvas, arrayOf(62f,31f,76f,15f,79f,31f), 0xFFF5A5B0.toInt())
                gradientCircle(50f, 55f, 39f, 0xFFF4F2F8.toInt(), 0xFFB9B8C7.toInt(), 0xFF777887.toInt())
                gradientOval(50f, 69f, 23f, 16f, white, 0xFFF0EDF0.toInt(), 0xFFCCC8D0.toInt())
                eye(35f, 53f, 0xFF77A99A.toInt()); eye(65f, 53f, 0xFF77A99A.toInt())
                circle(canvas, 26f, 68f, 7f, softPink); circle(canvas, 74f, 68f, 7f, softPink)
                triangle(canvas, arrayOf(46f,66f,54f,66f,50f,71f), pink)
                stroke(floatArrayOf(50f,71f,50f,75f,46f,77f), dark, 1.5f)
                stroke(floatArrayOf(50f,75f,54f,77f), dark, 1.5f)
                stroke(floatArrayOf(31f,69f,18f,66f), 0xFF777887.toInt(), 1.1f)
                stroke(floatArrayOf(31f,73f,17f,74f), 0xFF777887.toInt(), 1.1f)
                stroke(floatArrayOf(69f,69f,82f,66f), 0xFF777887.toInt(), 1.1f)
                stroke(floatArrayOf(69f,73f,83f,74f), 0xFF777887.toInt(), 1.1f)
                if (yawning) oval(canvas,50f,80f,5f,7f,0xFF6B3542.toInt())
                // Маленький ошейник с подвеской.
                stroke(floatArrayOf(32f,85f,50f,91f,68f,85f), 0xFF8C83B8.toInt(), 3f)
                circle(canvas, 50f, 91f, 3f, 0xFFFFD36B.toInt())
            }
            "dog" -> {
                gradientOval(50f, 88f, 25f, 17f, 0xFFFFD9A5.toInt(), 0xFFC78B55.toInt(), 0xFF8E5738.toInt())
                gradientOval(17f, 52f, 14f, 30f, 0xFFD99A68.toInt(), 0xFF9B603F.toInt(), 0xFF68412F.toInt())
                gradientOval(83f, 52f, 14f, 30f, 0xFFD99A68.toInt(), 0xFF9B603F.toInt(), 0xFF68412F.toInt())
                gradientCircle(50f, 55f, 39f, 0xFFFFE0B2.toInt(), 0xFFDCA66D.toInt(), 0xFF98603C.toInt())
                gradientOval(50f, 72f, 23f, 17f, white, 0xFFF0D9BD.toInt(), 0xFFD1A987.toInt())
                eye(35f, 52f, 0xFF8B6548.toInt()); eye(65f, 52f, 0xFF8B6548.toInt())
                circle(canvas, 25f, 68f, 6f, softPink); circle(canvas, 75f, 68f, 6f, softPink)
                gradientOval(50f, 68f, 7f, 5f, 0xFF55505A.toInt(), 0xFF29252B.toInt(), 0xFF17151A.toInt())
                stroke(floatArrayOf(50f,72f,50f,77f,44f,79f), dark, 1.7f)
                stroke(floatArrayOf(50f,77f,56f,79f), dark, 1.7f)
                if (yawning) oval(canvas,50f,81f,5f,7f,0xFF71394A.toInt())
                // Светлая отметина на лбу и мягкие блики на ушах.
                gradientOval(50f, 30f, 8f, 17f, 0xFFFFE8CC.toInt(), 0x55FFFFFF, 0x00FFFFFF)
                stroke(floatArrayOf(32f,85f,50f,91f,68f,85f), 0xFF5F9F9A.toInt(), 3f)
                circle(canvas, 50f, 91f, 3f, 0xFFFFD36B.toInt())
            }
            else -> {
                gradientOval(50f, 88f, 24f, 16f, 0xFFFFD4A0.toInt(), 0xFFCF6F32.toInt(), 0xFF8F4328.toInt())
                triangle(canvas, arrayOf(12f,45f,23f,4f,47f,32f), 0xFFE87932.toInt())
                triangle(canvas, arrayOf(53f,32f,78f,4f,89f,45f), 0xFFE87932.toInt())
                triangle(canvas, arrayOf(22f,33f,26f,15f,40f,32f), 0xFFFFD0A0.toInt())
                triangle(canvas, arrayOf(61f,32f,76f,15f,79f,33f), 0xFFFFD0A0.toInt())
                gradientCircle(50f, 55f, 39f, 0xFFFFC27D.toInt(), 0xFFEF8B3F.toInt(), 0xFF9D4D2D.toInt())
                gradientOval(50f, 71f, 23f, 16f, white, 0xFFFFE8C8.toInt(), 0xFFD9A878.toInt())
                eye(35f, 53f, 0xFF75A9A1.toInt()); eye(65f, 53f, 0xFF75A9A1.toInt())
                circle(canvas, 25f, 68f, 6f, softPink); circle(canvas, 75f, 68f, 6f, softPink)
                triangle(canvas, arrayOf(46f,67f,54f,67f,50f,72f), dark)
                stroke(floatArrayOf(50f,72f,50f,77f,45f,79f), dark, 1.6f)
                stroke(floatArrayOf(50f,77f,55f,79f), dark, 1.6f)
                if (yawning) oval(canvas,50f,81f,5f,7f,0xFF71394A.toInt())
            }
        }

        if (sleeping) {
            color(0xFF6D5148.toInt()); p.textSize=15f
            canvas.drawText("z",72f,18f,p); canvas.drawText("Z",82f,8f,p)
        }
        if (happy) {
            color(0xFFFFC85A.toInt())
            circle(canvas,12f,24f,3f,p.color); circle(canvas,88f,27f,2.5f,p.color)
            circle(canvas,18f,36f,1.4f,p.color)
        }
        canvas.restore()
    }
}
}