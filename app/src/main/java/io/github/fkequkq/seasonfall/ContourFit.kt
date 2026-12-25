package io.github.fkequkq.seasonfall

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Upper corner radius of an object, and how far its visible edges lie inside the reported bounds, in px. */
class Fit(@JvmField val radius: Float, @JvmField val left: Float = 0f, @JvmField val top: Float = 0f, @JvmField val right: Float = 0f)

/** Measures how round the upper corners of an object really are, from pixels around its bounds. */
object ContourFit {
    /**
     * [pixel] returns an ARGB colour, or 0 outside the picture. All lengths in px.
     * Returns null when the object has no clear upper edge.
     */
    fun radius(left: Float, top: Float, width: Float, height: Float, density: Float, pixel: (Int, Int) -> Int): Float? {
        val limit = min(width, height) / 2
        val reach = min(limit, 60 * density)
        val step = max(2f, density)
        val dist = ArrayList<Float>()
        val drop = ArrayList<Float>()
        var d = step
        while (d < reach) {
            for (x in floatArrayOf(left + d, left + width - d)) {
                val e = edge(x.toInt(), top, reach + 3 * density, density, pixel)
                if (e != null) { dist += d; drop += e }
            }
            d += step
        }
        if (dist.size < 8) return null
        var best = 0f
        var bestErr = Float.MAX_VALUE
        var r = 0f
        while (r <= limit) {
            // Large errors are capped, so flakes or picture details in some columns do not decide.
            var err = 0f
            for (i in dist.indices) err += min(abs(model(dist[i], r) - drop[i]), 6 * density)
            err /= dist.size
            if (err < bestErr - 0.01f) { bestErr = err; best = r }
            r += max(1f, density / 2)
        }
        return if (bestErr < 1.8f * density) best else null
    }

    /**
     * For objects whose reported bounds include an invisible margin, such as chat bubbles: finds the visible
     * edges up to 16 dp further in. Null unless a solid area with a clear outline is there; text alone is not solid.
     */
    fun inside(left: Float, top: Float, width: Float, height: Float, density: Float, pixel: (Int, Int) -> Int): Fit? {
        val deep = 16 * density
        if (width < 2 * deep || height < 2 * deep) return null
        val t = median(SPREAD.map { edge((left + width * it).toInt(), top, deep, density, pixel) }) ?: return null
        // The same search from the sides, with the axes exchanged or mirrored.
        val l = median(SPREAD.map { edge((top + height * it).toInt(), left, deep, density) { y, x -> pixel(x, y) } }) ?: return null
        val r = median(SPREAD.map { edge((top + height * it).toInt(), -(left + width), deep, density) { y, x -> pixel(-x, y) } }) ?: return null
        val x0 = left + l
        val y0 = top + t
        val w = width - l - r
        val h = height - 2 * t
        if (w < 2 * deep || h < 6 * density) return null
        val radius = radius(x0, y0, w, h, density, pixel) ?: return null
        // Just below the upper edge everything must stand out from the background.
        val y = (y0 + 3 * density).toInt()
        val from = x0 + radius + 2 * density
        val to = x0 + w - radius - 2 * density
        val ref = pixel((x0 + w / 2).toInt(), (y0 - 4 * density).toInt())
        var solid = 0
        for (k in 0 until SAMPLES) if (differs(ref, pixel((from + (to - from) * k / (SAMPLES - 1)).toInt(), y))) solid++
        return if (to > from && solid >= SAMPLES * 0.92f) Fit(radius, l, t, r) else null
    }

    private val SPREAD = floatArrayOf(0.3f, 0.4f, 0.5f, 0.6f, 0.7f)
    private const val SAMPLES = 50

    /** Null unless most of the values are there. */
    private fun median(v: List<Float?>): Float? = v.filterNotNull().sorted().let { if (it.size * 2 > v.size) it[it.size / 2] else null }

    private fun model(d: Float, r: Float) = if (d >= r) 0f else r - sqrt(max(0f, r * r - (r - d) * (r - d)))

    /** Distance from [top] to the first pixel that differs clearly from what lies above the object. */
    private fun edge(x: Int, top: Float, depth: Float, density: Float, pixel: (Int, Int) -> Int): Float? {
        val start = (top - 4 * density).toInt()
        val ref = pixel(x, start)
        if (ref == 0) return null
        var y = start + 1
        val end = (top + depth).toInt()
        while (y < end) {
            val a = pixel(x, y)
            val b = pixel(x, y + 2)
            if (a == 0 || b == 0) return null
            if (differs(ref, a) && differs(ref, b)) return max(0f, y - top)
            y++
        }
        return null
    }

    private fun differs(a: Int, b: Int) =
        abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255)) > 26
}
