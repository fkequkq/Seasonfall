package io.github.fkequkq.seasonfall.physics

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Tidies up by itself: sweeps one row of objects after the other from top to bottom and the floor last, or
 * chases fireflies. (x, y) is the middle of the bristles or of the fan.
 */
class Cleaner(private val world: SnowWorld) {
    var x = 0f; private set
    var y = 0f; private set
    var active = false; private set

    private val u = world.u
    private val row = ArrayList<SnowSurface>()
    private var stroke = false
    private var floor = false
    private var lastY = 0f
    private var from = 0f
    private var to = 0f
    private var edge = 0f
    private var elapsed = 0f

    fun start(headX: Float, headY: Float) {
        x = headX; y = headY
        active = true; floor = false; elapsed = 0f; lastY = -Float.MAX_VALUE
        if (!world.config.matter.flies) { world.discard = true; next() }
    }

    fun stop() { if (active) { active = false; row.clear(); world.endSweep(); world.discard = false } }

    fun step(frame: Float) {
        if (!active) return
        val dt = min(frame, 0.05f)
        elapsed += dt
        if (elapsed > 12) { stop(); return }
        if (world.config.matter.flies) chase(dt) else tidy(dt)
    }

    // ---- Fireflies -----------------------------------------------------------------------

    private fun chase(dt: Float) {
        val f = world.flies
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until f.count) {
            if (f.state[i] == Fireflies.AWAY || f.state[i] == Fireflies.FLEE) continue
            if (f.y[i] < 0 || f.x[i] < 0 || f.x[i] > world.width) continue
            val d = hypot(f.x[i] - x, f.y[i] - y)
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0 || elapsed > 6) { stop(); return }
        val k = min(1f, 1000 * u * dt / max(1f, bestD))
        val ox = x
        val oy = y
        x += (f.x[best] - x) * k; y += (f.y[best] - y) * k
        f.scare(ox, oy, x, y, 62 * u, leave = true)
    }

    // ---- Deposits ------------------------------------------------------------------------

    private fun covered(s: SnowSurface): Boolean {
        if (s.x > world.width || s.x + s.width < 0) return false
        for (v in s.h) if (v > 1.2f * u) return true
        return false
    }

    /** Chooses the next row below the last one. */
    private fun next() {
        world.endSweep()
        row.clear(); stroke = false
        var top = Float.MAX_VALUE
        for (s in world.surfaces) if (!s.walls && s.y > lastY + 6 * u && s.y > 0 && s.y < world.height - 8 * u && covered(s)) top = min(top, s.y)
        if (top < Float.MAX_VALUE) {
            lastY = top
            for (s in world.surfaces) if (!s.walls && s.y >= top && s.y <= top + 14 * u && covered(s)) { row += s; lastY = max(lastY, s.y) }
        } else {
            val ground = world.surface(SnowWorld.FLOOR_ID)
            if (floor || ground == null) { stop(); return }
            floor = true
            row += ground
        }
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (s in row) { left = min(left, s.x); right = max(right, s.x + s.width) }
        left = max(left - 26 * u, -12 * u); right = min(right + 26 * u, world.width + 12 * u)
        val fromLeft = abs(x - left) < abs(x - right)
        from = if (fromLeft) left else right
        to = if (fromLeft) right else left
        edge = contour(from)
    }

    /** Height of the bristles above the row at [px]; between objects the last height is kept. */
    private fun contour(px: Float): Float {
        var best = Float.MAX_VALUE
        var near = Float.MAX_VALUE
        var nearest = edge
        for (s in row) {
            val c = ((px - s.x) / s.cell).toInt().coerceIn(0, s.columns - 1)
            val h = s.y + s.drop[c] - 6 * u
            if (px >= s.x && px < s.x + s.width) best = min(best, h)
            val d = if (px < s.x) s.x - px else px - s.x - s.width
            if (d < near) { near = d; nearest = h }
        }
        return if (best < Float.MAX_VALUE) best else nearest
    }

    private fun tidy(dt: Float) {
        if (!stroke) {
            val d = hypot(from - x, edge - y)
            val way = 1700 * u * dt
            if (d > way) { x += (from - x) / d * way; y += (edge - y) / d * way; return }
            x = from; y = edge
            stroke = true
        }
        // Objects that disappeared meanwhile are left out.
        for (k in row.indices.reversed()) if (world.surface(row[k].id) !== row[k]) row.removeAt(k)
        if (row.isEmpty()) { next(); return }
        val speed = (abs(to - from) / 0.32f).coerceIn(480 * u, 1300 * u)
        val ox = x
        val oy = y
        val rest = to - x
        x = if (abs(rest) <= speed * dt) to else x + (if (rest > 0) speed else -speed) * dt
        y += (contour(x) - y) * min(1f, dt * 28)
        world.sweep(ox, oy, x, y, dt)
        if (x == to) next()
    }
}
