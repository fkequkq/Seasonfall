package io.github.fkequkq.seasonfall

import kotlin.math.abs

/**
 * Corner radii measured from the screen, by app and object size.
 * An object stays bare until its shape is known: snow in its corners would be measured as part of it.
 */
class Shapes {
    private class Shape(val w: Float, val h: Float, var fit: Fit, var unclear: Int, var known: Boolean)
    private val apps = HashMap<String, ArrayList<Shape>>()

    /** Null while unknown; the radius is NaN when several looks showed no clear edge. */
    fun fit(app: String, w: Float, h: Float): Fit? = find(app, w, h)?.let { if (it.known) it.fit else null }

    /** Stores one look; [fit] is null when no clear edge was seen. */
    fun looked(app: String, w: Float, h: Float, fit: Fit?) {
        val s = find(app, w, h) ?: Shape(w, h, Fit(Float.NaN), 0, false).also {
            if (apps.size > 40) apps.clear()
            apps.getOrPut(app) { ArrayList() }.apply { if (size > 60) clear() } += it
        }
        if (fit != null) { s.fit = fit; s.known = true }
        else if (!s.known && ++s.unclear >= LOOKS) s.known = true
    }

    /** Scans of a resting object differ by a pixel or two. */
    private fun find(app: String, w: Float, h: Float) =
        apps[app]?.filter { abs(it.w - w) <= 4 && abs(it.h - h) <= 4 }?.minByOrNull { abs(it.w - w) + abs(it.h - h) }

    private companion object { const val LOOKS = 3 }
}
