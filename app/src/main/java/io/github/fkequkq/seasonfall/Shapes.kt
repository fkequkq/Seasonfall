package io.github.fkequkq.seasonfall

import kotlin.math.abs

/**
 * Corner radii measured from the screen, by app, object size and kind: a round avatar may be as large as a square icon.
 * "certain" is the kind, see [io.github.fkequkq.seasonfall.physics.UiBox].
 * An object stays bare until its shape is known: snow in its corners would be measured as part of it.
 */
class Shapes {
    private class Shape(val w: Float, val h: Float, val certain: Boolean, var fit: Fit) {
        var unclear = 0
        var known = false
        var last = 0L
        /** Read from the memory of an earlier run and not compared with the screen yet. */
        var stored = false
        /** Time of the look that contradicted the stored shape. */
        var refuted = -1L
    }
    private val apps = HashMap<String, ArrayList<Shape>>()
    /** Something worth keeping has changed since the last [write]. */
    var dirty = false; private set

    /** Null while unknown; the radius is NaN when several looks showed no clear edge. */
    fun fit(app: String, w: Float, h: Float, certain: Boolean): Fit? = find(app, w, h, certain)?.let { if (it.known) it.fit else null }

    /** The shape comes from an earlier run; one look should confirm it, as icons may have changed since. */
    fun unconfirmed(app: String, w: Float, h: Float, certain: Boolean) = find(app, w, h, certain)?.stored == true

    /**
     * Stores one look at the time [now] in ms; [fit] is null when no clear edge was seen. Looks in quick succession
     * see the same passing disturbance, so they count as one.
     */
    fun looked(app: String, w: Float, h: Float, fit: Fit?, now: Long, certain: Boolean) {
        val s = find(app, w, h, certain) ?: Shape(w, h, certain, Fit(Float.NaN)).also {
            if (apps.size > 40) apps.clear()
            apps.getOrPut(app) { ArrayList() }.apply { if (size > 60) clear() } += it
        }
        if (s.refuted == now) return
        if (s.stored) {
            s.stored = false
            // Snow may already lie there, so a contradiction only leads to a new measurement on the bare object.
            if (fit != null && !alike(fit, s.fit)) {
                s.fit = Fit(Float.NaN); s.known = false; s.refuted = now
                dirty = true
            }
            return
        }
        if (fit != null) { s.fit = fit; s.known = true; dirty = true }
        else if (!s.known && (s.unclear == 0 || now - s.last >= pause(s.unclear))) {
            s.last = now
            if (++s.unclear > PAUSES.size) s.known = true
        }
    }

    /** How long to wait in ms before looking at such an object. */
    fun wait(app: String, w: Float, h: Float, certain: Boolean, now: Long): Long {
        val s = find(app, w, h, certain) ?: return 0
        return if (s.unclear == 0) 0 else (s.last + pause(s.unclear) - now).coerceAtLeast(0)
    }

    private fun pause(unclear: Int) = PAUSES[(unclear - 1).coerceIn(PAUSES.indices)]

    /** Gives pictures and icons without a clear edge another chance; something may have been in the way. */
    fun retry(now: Long) {
        for (l in apps.values) l.removeAll { it.known && it.certain && it.fit.radius.isNaN() && now - it.last > RETRY }
    }

    private fun alike(a: Fit, b: Fit) = abs(a.radius - b.radius) <= 8 + 0.1f * b.radius &&
        abs(a.left - b.left) <= 6 && abs(a.top - b.top) <= 6 && abs(a.right - b.right) <= 6

    /** Forgets apps that must not be looked at. */
    fun drop(unwanted: (String) -> Boolean) { if (apps.keys.removeAll { unwanted(it) }) dirty = true }

    /** Number of shapes from an earlier run that are in use. */
    var restored = 0; private set

    /** All measured shapes as text: an app per line, then size, radius, margins and kind of each shape. */
    fun write(): String {
        dirty = false
        return apps.entries.mapNotNull { (app, l) ->
            l.filter { it.known && !it.fit.radius.isNaN() }.takeIf { it.isNotEmpty() }?.joinToString(" ", "$app ") { s ->
                listOf(s.w, s.h, s.fit.radius, s.fit.left, s.fit.top, s.fit.right, if (s.certain) 1f else 0f).joinToString(",")
            }
        }.joinToString("\n")
    }

    /** Takes over what [write] returned in an earlier run; damaged entries are skipped. */
    fun read(text: String) {
        for (line in text.lines()) {
            val parts = line.split(' ')
            if (parts.size < 2 || parts[0].isEmpty()) continue
            val l = parts.drop(1).mapNotNull { p ->
                val v = p.split(',').mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
                if (v.size != 7 || v[0] <= 0 || v[1] <= 0 || v[2] !in 0f..minOf(v[0], v[1])) null
                else Shape(v[0], v[1], v[6] == 1f, Fit(v[2], v[3], v[4], v[5])).apply { known = true; stored = true }
            }
            if (l.isNotEmpty()) { apps[parts[0]] = ArrayList(l); restored += l.size }
        }
    }

    /** Scans of a resting object differ by a pixel or two. */
    private fun find(app: String, w: Float, h: Float, certain: Boolean) =
        apps[app]?.filter { it.certain == certain && abs(it.w - w) <= 4 && abs(it.h - h) <= 4 }?.minByOrNull { abs(it.w - w) + abs(it.h - h) }

    private companion object {
        /** Before the second and the third look. */
        val PAUSES = longArrayOf(1200, 3000)
        const val RETRY = 15_000L
    }
}
