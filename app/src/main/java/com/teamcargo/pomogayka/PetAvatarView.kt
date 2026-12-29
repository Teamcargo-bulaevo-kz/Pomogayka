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
import com.teamcargo.pomogayka.rig.DrawnFox
import com.teamcargo.pomogayka.rig.FoxRig
import com.teamcargo.pomogayka.rig.SleepRig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Персонаж помощника — только отрисовка.
 *
 * Лисёнок рисуется из спрайтов (res/drawable-nodpi/fox_*.webp). Что он делает, решает [FoxBrain]:
 * он каждый кадр задаёт позу ([frame]), подъём, сжатие/растяжение, наклон, виляние хвоста и глаза.
 * Сам вид отвечает за «живые мелочи»: дыхание, моргание, плавную смену поз (перетекание кадров),
 * сглаживание трансформаций, разворот «как 3D», тень, пыль при приземлении и Zzz во сне.
 *
 * Котик и собачка — объёмная векторная графика (градиенты, блики, мимика), управляются через [setMood].
 */
class PetAvatarView(context: Context, private val pet: String) : View(context) {
    companion object {
        const val HEIGHT_RATIO = 1.35f
        private const val TURN_MS = 460L
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD8C8B4.toInt() }
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FAKE_BOLD_TEXT_FLAG).apply { color = 0xFF6D5148.toInt() }
    private val m = Matrix()
    private val tm = Matrix()
    private val cm = ColorMatrix()
    private var mood = "idle"

    // ---------- риг: сидячие позы рисуются деформацией сеток (дыхание, мимика, взгляд, уши, хвост) ----------
    private val petPrefs = context.getSharedPreferences("pet_prefs", Context.MODE_PRIVATE)
    /** Мультяшный лисёнок, нарисованный кодом (по умолчанию); "photo" — прежний пушистый. */
    val cartoon = pet == "fox" && petPrefs.getString("fox_style", "cartoon") != "photo"
    private val drawn = DrawnFox().apply { setCoat(petPrefs.getString("fox_coat", null)) }
    private var lastMoveAt = 0L
    /** Лисёнка держат в руках: окно двигается, но он не идёт. */
    var carried = false
    private val rigCanvas: AndroidRigCanvas? = if (pet == "fox")
        AndroidRigCanvas(resources, petPrefs.getString("fox_coat", null), cartoon).takeIf { it.ready } else null
    private val rig = FoxRig()
    private val sleepRig = SleepRig()
    private val rigFrames = mapOf("idle" to "neutral", "blink" to "content", "happy" to "happy", "sad" to "sad", "yawn" to "neutral")
    private val mRig = Matrix()
    private val mInv = Matrix()
    private val pt = FloatArray(2)
    private var rigExpr = ""
    /** Выражение лица от мозга (neutral, happy, content, curious, sad, sleepy, surprised, annoyed, excited); null — по позе. */
    var expression: String? = null
    private var lookView: FloatArray? = null

    /** Смотреть на точку в координатах этого вида; null — смотрит сам по себе. */
    fun lookAt(vx: Float, vy: Float) { lookView = floatArrayOf(vx, vy) }
    fun lookAway() { lookView = null }
    /** Смотреть прямо на пользователя. */
    fun lookAtUser() { lookView = floatArrayOf(Float.NaN, Float.NaN) }
    /** Риг доступен: прыжки и стойки делаются деформацией тела, а не сменой картинок. */
    val rigged: Boolean get() = rigCanvas != null
    /** Текущий кадр рисуется ригом. */
    val isRigFrame: Boolean get() = rigged && rigFrames.containsKey(frame)
    /** Присед 0..1 и вытягивание 0..1 (только для рига). */
    var crouch = 0f
    var stretch = 0f
    /** Передняя лапа приподнята 0..1 («дай лапу», тянется потрогать). */
    var pawHold = 0f
    /** Мурчит 0..1 (риг). */
    var purr = 0f
    /** Риг занят головокружением или обмороком. */
    val rigBusy: Boolean get() = if (cartoon) drawn.busy else rigged && rig.busy
    private var worldX = Float.NaN
    private var worldY = 0f
    private var prevMX = Float.NaN
    private var prevMY = 0f
    private var velX = 0f
    private var velY = 0f
    /** Положение окна на экране — по нему риг считает инерцию ушей, головы и хвоста. */
    fun setWorld(x: Float, y: Float) { worldX = x; worldY = y }

    /** Разовое движение рига: yawn, shake, startle, flick, blink, step. */
    fun rigImpulse(name: String) { if (cartoon) drawn.impulse(name) else rig.impulse(name) }

    /** Спрайтовый ли персонаж (управляется [FoxBrain]). */
    val selfAnimated: Boolean get() = cartoon || frames.isNotEmpty()

    private val frames: Map<String, Bitmap> = if (pet == "fox" && !cartoon) loadFox() else emptyMap()

    /** Точка крепления хвоста в пикселях кадра 320×320. */
    private val tailPivot = mapOf(
        "idle" to (215f to 286f), "wave" to (204f to 282f), "sad" to (240f to 296f),
        "yawn" to (202f to 296f), "stretch" to (132f to 152f)
    )

    // ---------- управляемая поза (задаёт мозг) ----------
    /** Кадр: idle, blink (довольный с закрытыми глазами), wave, happy, sad, yawn, sleep, stretch, jump. */
    var frame = "idle"; private set
    /** Подъём над землёй в долях ширины. Применяется сразу (прыжки должны быть точными). */
    var lift = 0f
    /** Целевые масштаб по ширине/высоте и наклон в градусах — сглаживаются. */
    var targetSx = 1f
    var targetSy = 1f
    var targetTilt = 0f
    /** Скорость сглаживания трансформаций (1/с). Больше — резче. */
    var smoothing = 14f
    /** Виляние хвоста: амплитуда (°) и период (мс); плавно меняются. */
    var wagAmp = 5f
    var wagMs = 1700L
    /** Глаза: 0 — сами моргают, 1 — прищур, 2 — закрыты. */
    var eyes = 0
    /** Сила дыхания (0 — нет, 1 — обычное, 2 — глубокое сонное). */
    var breath = 1f
    var showZ = false
    var facing = 1f; private set

    // ---------- внутреннее состояние ----------
    private var prevFrame: String? = null
    private var fadeStart = 0L
    private var fadeMs = 180L
    private var sx = 1f; private var sy = 1f; private var tilt = 0f
    private var curWagAmp = 5f; private var wagPhase = 0f
    private var lastT = SystemClock.uptimeMillis()
    private var turnFrom = 1f
    private var turnStart = -1L
    private var nextBlinkAt = SystemClock.uptimeMillis() + 2500L
    private var blinkStart = -1L
    private var dustStart = -1L

    private fun loadFox(): Map<String, Bitmap> {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val ids = mapOf(
            "idle" to R.drawable.fox_idle, "blink" to R.drawable.fox_blink, "wave" to R.drawable.fox_wave,
            "yawn" to R.drawable.fox_yawn, "sleep" to R.drawable.fox_sleep, "stretch" to R.drawable.fox_stretch,
            "jump" to R.drawable.fox_jump, "happy" to R.drawable.fox_happy, "sad" to R.drawable.fox_sad,
            "idle_b1" to R.drawable.fox_idle_b1, "idle_b2" to R.drawable.fox_idle_b2,
            "wave_b1" to R.drawable.fox_wave_b1, "wave_b2" to R.drawable.fox_wave_b2,
            "happy_b1" to R.drawable.fox_happy_b1, "happy_b2" to R.drawable.fox_happy_b2,
            "sad_b2" to R.drawable.fox_sad_b2,
            "idle_tail" to R.drawable.fox_idle_tail, "wave_tail" to R.drawable.fox_wave_tail,
            "sad_tail" to R.drawable.fox_sad_tail, "yawn_tail" to R.drawable.fox_yawn_tail,
            "stretch_tail" to R.drawable.fox_stretch_tail
        )
        return ids.mapNotNull { (k, id) -> BitmapFactory.decodeResource(resources, id, opts)?.let { k to it } }.toMap()
    }

    /** Для векторных питомцев. */
    fun setMood(value: String) {
        mood = value
        invalidate()
    }

    /** Сменить позу с плавным перетеканием за [fade] мс. */
    fun setFrame(name: String, fade: Long = 200L) {
        if (name == frame || !frames.containsKey(name)) return
        if (name == "yawn" && rigCanvas != null) rigImpulse("yawn")
        prevFrame = frame
        frame = name
        fadeMs = fade
        fadeStart = SystemClock.uptimeMillis()
    }

    /** Моргнуть прямо сейчас. */
    fun blinkNow() { if (blinkStart < 0) blinkStart = SystemClock.uptimeMillis() }

    /** Пыль из-под лап — при приземлении. */
    fun puff() { dustStart = SystemClock.uptimeMillis() }

    /** Повернуться в сторону dir (>0 вправо) с анимацией разворота. */
    fun face(dir: Float) {
        val target = if (dir >= 0f) 1f else -1f
        if (target == facing) return
        turnFrom = currentFlip()
        facing = target
        turnStart = SystemClock.uptimeMillis()
    }

    val isTurning: Boolean get() = turnStart >= 0

    private fun currentFlip(): Float {
        if (turnStart < 0) return facing
        val u = ((SystemClock.uptimeMillis() - turnStart).toFloat() / TURN_MS).coerceIn(0f, 1f)
        if (u >= 1f) { turnStart = -1; return facing }
        val e = (1f - cos(PI.toFloat() * u)) / 2f
        val c = cos(PI.toFloat() * e)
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
        if (cartoon) { drawCartoon(canvas); postInvalidateOnAnimation(); return }
        if (frames.isEmpty()) { drawVector(canvas); return }
        drawFox(canvas)
        postInvalidateDelayed(when {
            lift > 0f || prevFrame != null || turnStart >= 0 || dustStart >= 0 -> 16L
            frame == "sleep" -> 33L
            rigCanvas != null -> 16L     // риг: 60 кадров/с, чтобы мимика и дыхание были плавными
            else -> 33L
        })
    }

    /** Лисёнок, нарисованный кодом: сам встаёт, идёт в сторону движения окна (боком, к зрителю, спиной) и садится. */
    private fun drawCartoon(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastT).coerceIn(0L, 100L)) / 1000f
        lastT = now
        val w = width.toFloat()
        val ground = height - w * 0.05f
        val k = 1f - exp(-smoothing * dt)
        sx += (targetSx - sx) * k; sy += (targetSy - sy) * k; tilt += (targetTilt - tilt) * k
        curWagAmp += (wagAmp - curWagAmp) * (1f - exp(-4f * dt))
        if (!worldX.isNaN()) {
            if (!prevMX.isNaN() && dt > 0f) {
                val kv = 1f - exp(-14f * dt)
                velX += ((worldX - prevMX) / dt - velX) * kv; velY += ((worldY - prevMY) / dt - velY) * kv
            }
            prevMX = worldX; prevMY = worldY
        }
        val unit = w / 400f * DrawnFox.SCALE            // пикселей в единице рига
        val v = kotlin.math.hypot(velX, velY) / unit
        val f = drawn
        val moving = !carried && v > 28f
        if (moving) { lastMoveAt = now; f.heading = (kotlin.math.atan2(velY, velX) * 180f / PI.toFloat() + 360f) % 360f }
        f.speed = if (moving && lift < 0.01f) v else 0f
        val asleep = frame == "sleep"
        val resting = now - lastMoveAt > 420 && lift < 0.01f && !carried
        val toUser = lookView?.get(0)?.isNaN() == true
        if (!moving) f.heading = if (carried || toUser) 90f else 90f - facing * 30f   // сидит вполоборота
        f.lie = if (asleep) 1f else 0f; f.sleep = f.lie
        f.sit = if (resting && !asleep) 1f else 0f
        f.expression = expression ?: rigFrames[frame] ?: "neutral"
        f.eyesOverride = when (eyes) { 1 -> 0.5f; 2 -> 1f; else -> -1f }
        f.headTilt = tilt * 0.7f
        f.wag = (curWagAmp / 18f).coerceIn(0f, 1.2f); f.wagHz = 1000f / wagMs.coerceAtLeast(120L)
        f.crouch = crouch; f.stretch = stretch; f.pawHold = pawHold; f.purr = purr
        f.lift = lift * w / unit
        mRig.reset()
        mRig.postTranslate(-200f, -392f); mRig.postScale(unit * sx, unit * sy); mRig.postTranslate(w / 2f, ground)
        val lv = lookView
        f.lookTarget = when {
            lv == null -> null
            lv[0].isNaN() -> floatArrayOf(200f, 190f)
            mRig.invert(mInv) -> { pt[0] = lv[0]; pt[1] = lv[1]; mInv.mapPoints(pt); floatArrayOf(pt[0], pt[1]) }
            else -> null
        }
        f.update(dt)
        if (dustStart >= 0) {
            val u = (now - dustStart) / 420f
            if (u >= 1f) dustStart = -1 else for (i in 0 until 5) {
                val dir = if (i % 2 == 0) 1f else -1f
                dustPaint.alpha = (150 * (1f - u)).toInt()
                canvas.drawCircle(w / 2 + dir * w * (0.18f + 0.05f * i + 0.22f * u), ground - w * (0.02f + 0.05f * u * (1 + i % 3)), w * (0.025f + 0.02f * u), dustPaint)
            }
        }
        val rc = rigCanvas ?: return
        val save = canvas.save()
        canvas.concat(mRig); rc.canvas = canvas
        f.draw(rc)
        rc.canvas = null; canvas.restoreToCount(save)
    }

    private fun drawFox(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastT).coerceIn(0L, 100L)) / 1000f
        lastT = now
        val w = width.toFloat()
        val ground = height - w * 0.05f

        // сглаживание: персонаж не «щёлкает» из одного состояния в другое
        val k = 1f - exp(-smoothing * dt)
        sx += (targetSx - sx) * k; sy += (targetSy - sy) * k; tilt += (targetTilt - tilt) * k
        curWagAmp += (wagAmp - curWagAmp) * (1f - exp(-4f * dt))
        wagPhase = (wagPhase + dt * 1000f / wagMs.coerceAtLeast(120L)) % 1f

        // дыхание
        val br = breath * if (frame == "sleep") 0.03f else 0.012f
        val breathPeriod = if (frame == "sleep") 3400f else 2600f
        val b = sin(2f * PI.toFloat() * (now % breathPeriod.toLong()) / breathPeriod)
        val bsy = 1f + br * b
        val bsx = 1f - br * 0.4f * b

        // моргание
        var eyeStage = eyes
        if (eyes == 0 && frame != "sleep" && frame != "blink") {
            if (blinkStart < 0 && now >= nextBlinkAt) blinkStart = now
            if (blinkStart >= 0) {
                val e = now - blinkStart
                if (e > 180) {
                    blinkStart = -1
                    nextBlinkAt = now + if (Math.random() < 0.18) 260L else (2800L + (Math.random() * 4500).toLong())
                } else eyeStage = if (e in 55L..125L) 2 else 1
            }
        }

        val flip = currentFlip()
        val edge = 1f - abs(flip)

        // риг живёт всегда, даже когда показан кадр, — чтобы переход был без скачка
        if (rigCanvas != null) {
            val ex = expression ?: rigFrames[frame] ?: "neutral"
            if (ex != rigExpr) { rigExpr = ex; rig.setExpression(ex) }
            rig.eyesOverride = when (eyes) { 1 -> 0.5f; 2 -> 1f; else -> -1f }
            rig.extraRoll = tilt * 0.7f
            rig.wagAmpOverride = curWagAmp * 1.1f
            rig.wagHzOverride = 1000f / wagMs.coerceAtLeast(120L)
            rig.breathBoost = breath
            rig.crouch = crouch; rig.stretch = stretch; rig.pawHold = pawHold; rig.purr = purr
            // скорость тела на экране (окно + подъём в прыжке) -> в пространство рига
            val mx = if (worldX.isNaN()) 0f else worldX
            val my = (if (worldX.isNaN()) 0f else worldY) - lift * w
            if (!prevMX.isNaN() && dt > 0f) {
                val kv = 1f - exp(-28f * dt)
                velX += ((mx - prevMX) / dt - velX) * kv
                velY += ((my - prevMY) / dt - velY) * kv
            }
            prevMX = mx; prevMY = my
            val toRig = 400f / w
            rig.motionVX = velX * toRig * (if (flip >= 0f) 1f else -1f)
            rig.motionVY = velY * toRig
            // разворот «головой вперёд»: мордочка поворачивается к новой стороне раньше тела
            rig.extraYaw = if (turnStart >= 0) {
                val u = ((now - turnStart).toFloat() / TURN_MS).coerceIn(0f, 1f)
                facing * (if (flip >= 0f) 1f else -1f) * 0.85f * sin(PI.toFloat() * u)
            } else 0f
            rig.update(dt)
            if (frame == "sleep" || prevFrame == "sleep") sleepRig.update(dt)
        }

        // тень
        val sh = (1f - lift * 2.2f).coerceIn(0.35f, 1f)
        val shW = w * 0.30f * sh * max(0.75f, abs(flip))
        shadowPaint.alpha = (55 * sh).toInt()
        canvas.drawOval(w / 2 - shW, ground - w * 0.045f * sh, w / 2 + shW, ground + w * 0.045f * sh, shadowPaint)

        // пыль при приземлении
        if (dustStart >= 0) {
            val u = (now - dustStart) / 420f
            if (u >= 1f) dustStart = -1 else for (i in 0 until 5) {
                val dir = if (i % 2 == 0) 1f else -1f
                val dx = dir * w * (0.18f + 0.05f * i + 0.22f * u)
                dustPaint.alpha = (150 * (1f - u)).toInt()
                canvas.drawCircle(w / 2 + dx, ground - w * (0.02f + 0.05f * u * (1 + i % 3)), w * (0.025f + 0.02f * u), dustPaint)
            }
        }

        if (edge > 0.02f) {
            val d = 1f - 0.28f * edge
            cm.setScale(d, d, d, 1f)
            spritePaint.colorFilter = ColorMatrixColorFilter(cm)
        } else spritePaint.colorFilter = null

        // перетекание кадров: старый под новым, новый проявляется
        val fu = if (prevFrame == null) 1f else ((now - fadeStart).toFloat() / fadeMs).coerceIn(0f, 1f)
        if (fu >= 1f) prevFrame = null
        val prev = prevFrame
        if (prev != null) drawLayer(canvas, prev, 0, flip, edge, w, ground, bsx, bsy, (255 * (1f - fu * fu * fu)).toInt())
        drawLayer(canvas, frame, eyeStage, flip, edge, w, ground, bsx, bsy, (255 * if (prev != null) fu else 1f).toInt())

        if (showZ) {
            for (i in 0 until 3) {
                val ph = ((now + i * 900L) % 2700L) / 2700f
                zPaint.textSize = w * (0.10f + 0.06f * ph)
                zPaint.alpha = (255 * sin(PI.toFloat() * ph)).toInt().coerceIn(0, 255)
                canvas.drawText(if (i == 1) "Z" else "z", w * (0.60f + 0.18f * ph), height - w * (0.55f + 0.45f * ph), zPaint)
            }
        }
    }

    private fun drawLayer(canvas: Canvas, name: String, eyeStage: Int, flip: Float, edge: Float,
                          w: Float, ground: Float, bsx: Float, bsy: Float, alpha: Int) {
        val rc = rigCanvas
        if (rc != null && (rigFrames.containsKey(name) || name == "sleep")) { drawRig(canvas, rc, name == "sleep", flip, edge, w, ground, alpha); return }
        val face = when (eyeStage) {
            1 -> if (frames.containsKey(name + "_b1")) name + "_b1" else name
            2 -> when { frames.containsKey(name + "_b2") -> name + "_b2"; name == "idle" -> "blink"; else -> name }
            else -> name
        }
        val bmp = frames[face] ?: return
        val scale = w / bmp.width
        val fx = (if (flip >= 0) 1f else -1f) * max(0.10f, abs(flip))
        m.reset()
        m.postTranslate(-bmp.width / 2f, -bmp.height.toFloat())
        m.postScale(scale * sx * bsx * fx, scale * sy * bsy * (1f + 0.04f * edge))
        m.postSkew(0f, 0.10f * edge * (if (turnFrom > 0) 1f else -1f))
        m.postRotate(tilt * (if (flip >= 0) 1f else -1f))
        m.postTranslate(w / 2f, ground - lift * w)
        spritePaint.alpha = alpha.coerceIn(0, 255)
        val tail = frames[name + "_tail"]
        val piv = tailPivot[name]
        if (tail != null && piv != null) {
            val ph = 2f * PI.toFloat() * wagPhase
            val ang = curWagAmp * sin(ph) + curWagAmp * 0.25f * sin(2f * ph)
            tm.reset(); tm.postRotate(ang, piv.first, piv.second); tm.postConcat(m)
            canvas.drawBitmap(tail, tm, spritePaint)
        }
        canvas.drawBitmap(bmp, m, spritePaint)
        spritePaint.alpha = 255
    }

    private fun drawRig(canvas: Canvas, rc: AndroidRigCanvas, sleeping: Boolean, flip: Float, edge: Float, w: Float, ground: Float, alpha: Int) {
        val size = 400f
        val scale = w / size
        val fx = (if (flip >= 0) 1f else -1f) * max(0.10f, abs(flip))
        mRig.reset()
        mRig.postTranslate(-size / 2f, -size)
        mRig.postScale(scale * sx * fx, scale * sy * (1f + 0.04f * edge))
        mRig.postSkew(0f, 0.10f * edge * (if (turnFrom > 0) 1f else -1f))
        mRig.postRotate(tilt * 0.3f * (if (flip >= 0) 1f else -1f))
        mRig.postTranslate(w / 2f, ground - lift * w)
        // взгляд: точку из координат вида переводим в пространство рига.
        // при развороте голова и глаза опережают тело — сначала смотрит туда, куда повернётся
        val lv = if (turnStart >= 0) floatArrayOf(w / 2f + facing * w * 3f, height * 0.45f) else lookView
        rig.lookTarget = when {
            lv == null -> null
            lv[0].isNaN() -> floatArrayOf(168f, 175f)
            mRig.invert(mInv) -> { pt[0] = lv[0]; pt[1] = lv[1]; mInv.mapPoints(pt); floatArrayOf(pt[0], pt[1]) }
            else -> null
        }
        val a = alpha.coerceIn(0, 255)
        val layer = if (a < 255) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), a) else canvas.save()
        canvas.concat(mRig)
        rc.canvas = canvas
        if (sleeping) sleepRig.draw(rc) else rig.draw(rc)
        rc.canvas = null
        canvas.restoreToCount(layer)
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
