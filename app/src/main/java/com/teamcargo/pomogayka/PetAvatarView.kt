package com.teamcargo.pomogayka

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

class PetAvatarView(context: Context, private val pet: String) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var mood = "idle"

    fun setMood(value: String) {
        mood = value
        invalidate()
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
        val s = width / 100f
        canvas.save(); canvas.scale(s, s)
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
