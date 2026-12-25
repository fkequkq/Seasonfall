package io.github.fkequkq.seasonfall

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * The look of the orb: petals of light that turn slowly around a bright core, open to all sides.
 * Each part is a finished picture that is only turned, so the movement costs next to nothing.
 */
class OrbArt(private val radius: Float) {
    /** Soft shade behind the light, which keeps it visible on white; large soft petals, slim bright petals, their second colour. */
    private class Tones(val shade: Int, val soft: Int, val slim: Int, val accent: Int)

    var season = Season.WINTER
        set(v) { if (field != v) { field = v; for (l in layers) l.invalidate() } }

    private val shade = Layer()
    private val back = Layer()
    private val front = Layer()
    private val layers = listOf(shade, back, front)

    private val tones get() = when (season) {
        Season.SPRING -> Tones(0x8A1C5C, 0xE8407E, 0xFF9CC4, 0xB890FF)
        Season.SUMMER -> Tones(0x0C5A44, 0x1FA36A, 0xC8F25A, 0x4FE0D0)
        Season.AUTUMN -> Tones(0x8A2414, 0xD8402A, 0xFFB040, 0xFF6F91)
        Season.WINTER -> Tones(0x1C2C90, 0x4A5CF0, 0x58D0FF, 0xB49CFF)
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)

    // In units of the radius, pointing right from the centre. Curved to one side, like a petal in a draught.
    private val softPetal = Path().apply {
        moveTo(-0.12f, 0.05f); cubicTo(0.02f, -0.62f, 0.62f, -0.82f, 0.8f, -0.36f)
        cubicTo(0.94f, 0.04f, 0.5f, 0.42f, -0.12f, 0.05f); close()
    }
    private val slimPetal = Path().apply {
        moveTo(0f, 0f); cubicTo(0.26f, -0.34f, 0.62f, -0.36f, 0.88f, -0.1f)
        cubicTo(0.66f, -0.12f, 0.38f, 0.02f, 0f, 0f); close()
    }
    private val slimEdge = Path().apply { moveTo(0f, 0f); cubicTo(0.26f, -0.34f, 0.62f, -0.36f, 0.88f, -0.1f) }

    private fun tone(rgb: Int, a: Float) = Color.argb((255 * a).toInt(), rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255)

    /** Draws it around the origin; [spin] in degrees. */
    fun draw(c: Canvas, spin: Float) {
        part(c, shade, 0f, ::paintShade)
        part(c, back, -spin * 0.6f, ::paintBack)
        part(c, front, spin, ::paintFront)
    }

    private fun part(c: Canvas, layer: Layer, turn: Float, content: (Canvas) -> Unit) {
        val r = (radius * 1.2f).toInt() + 1
        c.save()
        c.rotate(turn)
        layer.draw(c, -r, -r, r, r) {
            // The light adds up among the petals only, never with what is behind them: on white it would vanish.
            it.saveLayer(-r.toFloat(), -r.toFloat(), r.toFloat(), r.toFloat(), null)
            it.scale(radius, radius)
            content(it)
            it.restore()
        }
        c.restore()
    }

    /** Fades out to nothing, so there is no outline anywhere. */
    private fun paintShade(c: Canvas) {
        val t = tones
        fill.xfermode = null
        fill.shader = RadialGradient(0f, 0f, 1.1f, intArrayOf(tone(t.shade, 0.55f), tone(t.shade, 0.3f), tone(t.shade, 0.08f), tone(t.shade, 0f)),
            floatArrayOf(0f, 0.45f, 0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, 1.1f, fill)
    }

    private fun paintBack(c: Canvas) {
        val t = tones
        fill.xfermode = add
        for (i in 0 until 3) {
            c.save(); c.rotate(SOFT_TURN[i]); c.scale(SOFT_SIZE[i], SOFT_SIZE[i])
            fill.shader = LinearGradient(0f, 0.2f, 0.75f, -0.5f, tone(if (i == 1) t.accent else t.soft, 0.3f),
                tone(if (i == 1) t.accent else t.soft, if (i == 1) 0.6f else 0.85f), Shader.TileMode.CLAMP)
            c.drawPath(softPetal, fill)
            c.restore()
        }
    }

    private fun paintFront(c: Canvas) {
        val t = tones
        fill.xfermode = add; line.xfermode = add
        for (i in 0 until 5) {
            val color = if (i % 2 == 0) t.slim else t.accent
            c.save(); c.rotate(TURN[i]); c.scale(LONG[i], WIDE[i])
            fill.shader = RadialGradient(0f, 0f, 0.9f, intArrayOf(tone(0xFFFFFF, 0.85f), tone(color, 0.78f), tone(color, 0.5f)),
                floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(slimPetal, fill)
            line.strokeWidth = 0.022f
            line.shader = RadialGradient(0f, 0f, 0.9f, intArrayOf(tone(0xFFFFFF, 0.9f), tone(color, 0.7f), tone(color, 0.1f)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(slimEdge, line)
            c.restore()
        }
        fill.shader = RadialGradient(0f, 0f, 0.42f, intArrayOf(tone(0xFFFFFF, 1f), tone(0xFFFFFF, 0.7f), tone(t.slim, 0.25f), tone(t.slim, 0f)),
            floatArrayOf(0f, 0.25f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, 0.42f, fill)
    }

    // Uneven on purpose: like petals in the wind, not like a star.
    private companion object {
        val TURN = floatArrayOf(0f, 58f, 141f, 196f, 288f)
        val LONG = floatArrayOf(1.2f, 0.9f, 1.14f, 0.86f, 1.18f)
        val WIDE = floatArrayOf(1.7f, 1.3f, 1.95f, 1.4f, 1.45f)
        val SOFT_TURN = floatArrayOf(10f, 118f, 222f)
        val SOFT_SIZE = floatArrayOf(1.2f, 0.92f, 1.08f)
    }
}
