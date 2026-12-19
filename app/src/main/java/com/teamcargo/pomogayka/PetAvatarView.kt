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
 * Котик и собачка остаются векторными и управляются старым способом через [setMood].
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
    private val rigCanvas: AndroidRigCanvas? = if (pet == "fox") AndroidRigCanvas(resources).takeIf { it.ready } else null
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
    /** Разовое движение рига: yawn, shake, startle, flick, blink, step. */
    fun rigImpulse(name: String) { rig.impulse(name) }

    /** Спрайтовый ли персонаж (управляется [FoxBrain]). */
    val selfAnimated: Boolean get() = frames.isNotEmpty()

    private val frames: Map<String, Bitmap> = if (pet == "fox") loadFox() else emptyMap()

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
        if (name == "yawn" && rigCanvas != null) rig.impulse("yawn")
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
        if (frames.isEmpty()) { drawVector(canvas); return }
        drawFox(canvas)
        postInvalidateDelayed(when {
            lift > 0f || prevFrame != null || turnStart >= 0 || dustStart >= 0 -> 16L
            frame == "sleep" -> 33L
            rigCanvas != null -> 16L     // риг: 60 кадров/с, чтобы мимика и дыхание были плавными
            else -> 33L
        })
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
