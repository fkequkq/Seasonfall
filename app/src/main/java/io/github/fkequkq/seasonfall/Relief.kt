package io.github.fkequkq.seasonfall

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import kotlin.math.max
import kotlin.math.min

/**
 * Light and shade that give a drift its volume. The light comes from the upper left: crests and slopes facing it
 * stay white, slopes turned away, hollows and the lower part go blue, and the drift casts a soft shadow on its object.
 * Everything is one mesh of coloured triangles per object, made only when the shape of the snow changes.
 */
class Relief(private val u: Float) {
    /** Triangles between rows of points; one group is the shade on the snow, the other the shadow below it. */
    private class Mesh(val rows: Int) {
        var points = FloatArray(0)
        var colours = IntArray(0)
        var corners = ShortArray(0)
        var n = 0
        var c = 0

        fun room(columns: Int) {
            if (colours.size < columns * rows) {
                points = points.copyOf(columns * rows * 2); colours = colours.copyOf(columns * rows)
                corners = corners.copyOf(columns * (rows - 1) * 6)
            }
        }

        fun add(x: Float, y: Float, colour: Int) { points[n * 2] = x; points[n * 2 + 1] = y; colours[n++] = colour }

        /** Joins the last two columns. */
        fun join() {
            for (r in 0 until rows - 1) {
                val b = n - rows + r
                val a = b - rows
                corners[c++] = a.toShort(); corners[c++] = b.toShort(); corners[c++] = (a + 1).toShort()
                corners[c++] = b.toShort(); corners[c++] = (b + 1).toShort(); corners[c++] = (a + 1).toShort()
            }
        }

        fun draw(canvas: Canvas, paint: Paint) {
            if (c > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, points, 0, null, 0, colours, 0, corners, 0, c, paint)
        }
    }

    private val snow = Mesh(6)
    private val cast = Mesh(3)
    private val paint = Paint().apply { color = Color.WHITE }

    fun clear() { snow.n = 0; snow.c = 0; cast.n = 0; cast.c = 0 }

    /**
     * Adds a connected drift of columns [a, b), each [cell] wide, whose surface is at [top] and lower edge at [low].
     * [left] and [right] are its outer ends. [resting] drifts lie on an object that can take a shadow.
     */
    inline fun add(a: Int, b: Int, columns: Int, cell: Float, left: Float, right: Float, resting: Boolean, top: (Int) -> Float, low: (Int) -> Float) {
        begin(columns)
        for (q in a until b) {
            val l = max(a, q - 3)
            val r = min(b - 1, q + 3)
            val slope = if (r > l) (top(l) - top(r)) / ((r - l) * cell) else 0f
            val hollow = top(q) - (top(max(a, q - 7)) + top(min(b - 1, q + 7))) / 2
            val x = (q + 0.5f) * cell
            if (q == a) column(left, x - left, right - x, slope, hollow, top(q), low(q), resting, first = true)
            column(x, x - left, right - x, slope, hollow, top(q), low(q), resting, first = false)
            if (q == b - 1) column(right, x - left, right - x, slope, hollow, top(q), low(q), resting, first = false)
        }
    }

    @PublishedApi internal fun begin(columns: Int) { snow.room(columns * 2 + 4); cast.room(columns * 2 + 4) }

    @PublishedApi internal fun column(
        x: Float, fromLeft: Float, fromRight: Float, slope: Float, hollow: Float, top: Float, low: Float, resting: Boolean, first: Boolean,
    ) {
        val thick = low - top
        val body = min(1f, thick / (8 * u))
        // The ends curve down, so the left one faces the light and the right one turns away from it.
        val ends = 0.6f * (max(0f, 1 - fromLeft / (6 * u)) - max(0f, 1 - fromRight / (9 * u)))
        val lit = (slope * 1.3f + ends).coerceIn(-1f, 1f)
        val away = max(0f, -lit)
        val toward = max(0f, lit)
        val deep = (hollow / (5 * u)).coerceIn(0f, 1f)
        val k = 0.4f + 0.6f * body
        val crest = shade(((0.5f * away + 0.12f * deep) * k), 0.9f * (1 - min(1f, away * 1.8f)))
        val upper = shade((0.07f + 0.38f * away + 0.16f * deep) * k, 0.7f * toward)
        val middle = blue((0.24f + 0.32f * away - 0.12f * toward + 0.18f * deep) * k)
        val lower = blue((0.46f + 0.2f * away - 0.12f * toward + 0.1f * deep) * k)
        snow.add(x, top - 2 * u, crest)
        snow.add(x, top + min(0.2f * thick, 1.8f * u), crest)
        snow.add(x, top + min(0.45f * thick, 4.5f * u), upper)
        snow.add(x, top + 0.72f * thick, middle)
        snow.add(x, low, lower)
        snow.add(x, low + 2 * u, lower)
        if (!first) snow.join()
        if (!resting) return
        // Nothing beside the object: the ends of the snow may hang over its sides.
        val fade = ((min(fromLeft, fromRight) - 5 * u) / (8 * u)).coerceIn(0f, 1f) * body
        val reach = min(6 * u, 1.5f * u + 0.45f * thick)
        cast.add(x + u, low - u, Color.argb((78 * fade).toInt(), 24, 34, 62))
        cast.add(x + u, low + reach * 0.4f, Color.argb((34 * fade).toInt(), 24, 34, 62))
        cast.add(x + u, low + reach, Color.argb(0, 24, 34, 62))
        if (!first) cast.join()
    }

    private fun blue(share: Float) = Color.argb((255 * share.coerceIn(0f, 1f)).toInt(), 98, 132, 194)

    /** Either [white] light or [dark] shade, whichever is stronger here. */
    private fun shade(dark: Float, white: Float) =
        if (white > dark) Color.argb((255 * (white - dark)).toInt(), 255, 255, 255) else blue(dark - white)

    /** Hardware canvases cannot draw triangles before Android 10; there the snow stays flat. */
    private fun able(c: Canvas) = Build.VERSION.SDK_INT >= 29 || !c.isHardwareAccelerated

    fun drawShadow(c: Canvas) { if (able(c)) cast.draw(c, paint) }

    fun drawShade(c: Canvas, outline: Path) {
        if (!able(c)) return
        c.save()
        c.clipPath(outline)
        snow.draw(c, paint)
        c.restore()
    }
}
