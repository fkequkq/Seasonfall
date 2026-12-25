package io.github.fkequkq.seasonfall

import kotlin.math.abs

/**
 * Corner radii measured from the screen, by app and object size.
 * An object stays bare until its shape is known: snow in its corners would be measured as part of it.
 */
class Shapes {
    private class Shape(val w: Float, val h: Float, var fit: Fit) {
        var unclear = 0
        var known = false
        var certain = false
        var last = 0L
    }
    private val apps = HashMap<String, ArrayList<Shape>>()

    /** Null while unknown; the radius is NaN when several looks showed no clear edge. */
    fun fit(app: String, w: Float, h: Float): Fit? = find(app, w, h)?.let { if (it.known) it.fit else null }

    /**
     * Stores one look at the time [now] in ms; [fit] is null when no clear edge was seen. Looks in quick succession
     * see the same passing disturbance, so they count as one.
     */
    fun looked(app: String, w: Float, h: Float, fit: Fit?, now: Long, certain: Boolean) {
        val s = find(app, w, h) ?: Shape(w, h, Fit(Float.NaN)).also {
            if (apps.size > 40) apps.clear()
            apps.getOrPut(app) { ArrayList() }.apply { if (size > 60) clear() } += it
        }
        if (fit != null) { s.fit = fit; s.known = true }
        else if (!s.known && (s.unclear == 0 || now - s.last >= pause(s.unclear))) {
            s.last = now
            s.certain = certain
            if (++s.unclear > PAUSES.size) s.known = true
        }
    }

    /** How long to wait in ms before looking at such an object. */
    fun wait(app: String, w: Float, h: Float, now: Long): Long {
        val s = find(app, w, h) ?: return 0
        return if (s.unclear == 0) 0 else (s.last + pause(s.unclear) - now).coerceAtLeast(0)
    }

    private fun pause(unclear: Int) = PAUSES[(unclear - 1).coerceIn(PAUSES.indices)]

    /** Gives pictures and icons without a clear edge another chance; something may have been in the way. */
    fun retry(now: Long) {
        for (l in apps.values) l.removeAll { it.known && it.certain && it.fit.radius.isNaN() && now - it.last > RETRY }
    }

    /** Scans of a resting object differ by a pixel or two. */
    private fun find(app: String, w: Float, h: Float) =
        apps[app]?.filter { abs(it.w - w) <= 4 && abs(it.h - h) <= 4 }?.minByOrNull { abs(it.w - w) + abs(it.h - h) }

    private companion object {
        /** Before the second and the third look. */
        val PAUSES = longArrayOf(1200, 3000)
        const val RETRY = 15_000L
    }
}
