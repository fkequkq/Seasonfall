package io.github.fkequkq.seasonfall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import java.util.Random

/** Pictures of single pieces, for seasons whose deposits consist of recognisable pieces. */
interface PieceArt {
    /** A square picture with [n] px sides; [light] is for light screens, where pale colours would vanish. */
    fun piece(seed: Int, n: Int, light: Boolean): Bitmap
    /** Radius of lying pieces in dp. */
    val pileMin: Float
    val pileMax: Float
    /** Seen between the pieces of a thick pile. */
    fun inside(light: Boolean): Int
}

/** Cherry blossom: notched petals, some folded, and now and then a whole flower. */
object PetalArt : PieceArt {
    override val pileMin = 3.7f
    override val pileMax = 5f
    override fun inside(light: Boolean) = if (light) Color.rgb(226, 132, 160) else Color.rgb(224, 148, 172)

    override fun piece(seed: Int, n: Int, light: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(seed * 4241L + 7)
        val s = n.toFloat()
        if (seed == 11) {
            for (k in 0 until 5) {
                c.save()
                c.rotate(k * 72f + 8, s / 2, s / 2)
                petal(c, s / 2, s * 0.5f, s * 0.47f, s * 0.2f, 0f, 0.5f, light, false)
                c.restore()
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(206, 72, 110) }
            c.drawCircle(s / 2, s / 2, s * 0.055f, p)
            p.color = Color.rgb(250, 214, 120)
            for (k in 0 until 7) {
                val a = k * 0.898f
                c.drawCircle(s / 2 + kotlin.math.cos(a) * s * 0.13f, s / 2 + kotlin.math.sin(a) * s * 0.13f, s * 0.02f, p)
            }
            return bmp
        }
        petal(c, s / 2, s * 0.95f, s * 0.88f, s * (0.3f + 0.09f * rng.nextFloat()), (rng.nextFloat() - 0.5f) * 0.2f, rng.nextFloat(), light, seed % 4 == 2)
        return bmp
    }

    /** One petal from its base at (x, y) upwards; [bend] moves the tip sideways, [tone] varies the colour. */
    private fun petal(c: Canvas, x: Float, y: Float, length: Float, half: Float, bend: Float, tone: Float, light: Boolean, folded: Boolean) {
        val tipX = x + bend * length
        val tip = y - length
        fun outline(side: Float, p: Path) {
            p.cubicTo(x + side * half * 0.55f, y - length * 0.12f, x + side * half * 1.28f, y - length * 0.42f, tipX + side * half * 0.86f, tip + length * 0.16f)
            p.quadTo(tipX + side * half * 0.55f, tip - length * 0.01f, tipX + side * half * 0.24f, tip + length * 0.02f)
            p.lineTo(tipX, tip + length * 0.12f)
        }
        val right = Path().apply { moveTo(x, y); outline(1f, this); close() }
        val left = Path().apply { moveTo(x, y); outline(-1f, this); close() }
        val pale = if (light) mixColour(Color.rgb(252, 190, 208), Color.rgb(248, 170, 194), tone) else mixColour(Color.rgb(255, 236, 241), Color.rgb(255, 214, 225), tone)
        val deep = if (light) mixColour(Color.rgb(236, 120, 156), Color.rgb(228, 104, 146), tone) else mixColour(Color.rgb(246, 158, 184), Color.rgb(240, 142, 172), tone)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(x, y, tipX, tip, intArrayOf(deep, pale, pale), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        val whole = Path(left).apply { op(right, Path.Op.UNION) }
        c.drawPath(whole, fill)
        if (folded) {
            fill.shader = LinearGradient(x, y, tipX, tip, deep, mixColour(pale, deep, 0.55f), Shader.TileMode.CLAMP)
            c.drawPath(right, fill)
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = length * 0.018f; color = deep; alpha = 90 }
        for (k in -1..1) {
            val v = Path()
            v.moveTo(x, y - length * 0.08f)
            v.quadTo(x + k * half * 0.5f, y - length * 0.4f, tipX + k * half * 0.45f, y - length * 0.7f)
            c.drawPath(v, line)
        }
        line.alpha = if (light) 150 else 110; line.strokeWidth = length * 0.022f
        c.drawPath(whole, line)
    }
}

internal fun mixColour(a: Int, b: Int, t: Float) = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
