package io.github.fkequkq.seasonfall.physics

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Fireflies do not fall: they wander downwards on their own, settle on the upper edge of an object, rest and
 * move on. Anything that comes close scares them off.
 */
class Fireflies internal constructor(private val world: SnowWorld, seed: Long = 5) {
    private val u = world.u
    @JvmField val x = FloatArray(MAX)
    /** Height of the lower side, which rests on an edge. */
    @JvmField val y = FloatArray(MAX)
    @JvmField val vx = FloatArray(MAX)
    @JvmField val vy = FloatArray(MAX)
    @JvmField val state = IntArray(MAX)
    /** Direction of the last movement: 1 right, -1 left. */
    private val facing = IntArray(MAX) { 1 }
    /** Fades in after entering, 0..1. */
    @JvmField val fade = FloatArray(MAX)
    var count = 0; private set

    private val phase = FloatArray(MAX)
    private val rate = FloatArray(MAX)
    private val pace = FloatArray(MAX)
    private val timer = FloatArray(MAX)
    private val goalX = FloatArray(MAX)
    private val goalY = FloatArray(MAX)
    private val hops = IntArray(MAX)
    private val leaving = BooleanArray(MAX)
    private val perch = arrayOfNulls<SnowSurface>(MAX)
    /** Place along the object, 0..1. */
    private val place = FloatArray(MAX)
    private val rng = Random(seed)
    private var time = 0f

    private fun rnd(a: Float, b: Float) = a + (b - a) * rng.nextFloat()

    fun reset() { count = 0; perch.fill(null) }

    /** Brightness of the tail, 0..1: slow breathing, brighter in flight, full when startled. */
    fun glow(i: Int): Float {
        if (state[i] == FLEE) return 1f
        val s = 0.5f + 0.5f * sin(phase[i] + time * rate[i] * (if (state[i] == REST) 0.6f else 1f))
        return (if (state[i] == REST) 0.16f else 0.3f) + (if (state[i] == REST) 0.6f else 0.7f) * s * s
    }

    fun visible(i: Int) = state[i] != AWAY

    fun startled(): Boolean { for (i in 0 until count) if (state[i] == FLEE) return true; return false }

    internal fun step(dt: Float) {
        time += dt
        val want = (world.config.flakeCount * 0.045f).toInt().coerceIn(1, MAX)
        while (count < want) {
            val i = count++
            phase[i] = rnd(0f, 6.283f); rate[i] = rnd(1.7f, 3f); pace[i] = rnd(0.8f, 1.25f)
            perch[i] = null; leaving[i] = false
            state[i] = AWAY; timer[i] = rnd(0f, 5f)
        }
        while (count > want) perch[--count] = null
        for (i in 0 until count) {
            fade[i] = min(1f, fade[i] + dt * 1.5f)
            when (state[i]) {
                AWAY -> { timer[i] -= dt; if (timer[i] <= 0) enter(i) }
                FLY -> fly(i, dt)
                LAND -> land(i, dt)
                REST -> rest(i, dt)
                FLEE -> flee(i, dt)
            }
        }
    }

    private fun enter(i: Int) {
        // Mostly from above, sometimes through a side of the upper half.
        if (rng.nextFloat() < 0.7f) { x[i] = rnd(0.05f, 0.95f) * world.width; y[i] = -12 * u }
        else { x[i] = if (rng.nextBoolean()) -12 * u else world.width + 12 * u; y[i] = rnd(0.05f, 0.45f) * world.height }
        vx[i] = 0f; vy[i] = 0f; fade[i] = 0f
        state[i] = FLY; leaving[i] = false
        hops[i] = 1 + rng.nextInt(3)
        wander(i)
    }

    private fun away(i: Int, seconds: Float) { state[i] = AWAY; timer[i] = seconds; perch[i] = null }

    /** The next stop on the way, usually a little further down. */
    private fun wander(i: Int) {
        val m = 14 * u
        goalX[i] = (x[i] + rnd(-130f, 130f) * u).coerceIn(m, max(m, world.width - m))
        goalY[i] = max(40 * u, y[i] + rnd(-45f, 150f) * u)
    }

    private fun steer(i: Int, wantX: Float, wantY: Float, quick: Float, dt: Float) {
        val k = min(1f, quick * dt)
        vx[i] += (wantX - vx[i]) * k
        vy[i] += (wantY - vy[i]) * k
        x[i] += vx[i] * dt
        y[i] += vy[i] * dt
        if (abs(vx[i]) > 9 * u) facing[i] = if (vx[i] > 0) 1 else -1
    }

    private fun fly(i: Int, dt: Float) {
        val dx = goalX[i] - x[i]
        val dy = goalY[i] - y[i]
        val d = max(1f, hypot(dx, dy))
        if (d < 20 * u) {
            if (--hops[i] > 0 || !choose(i)) wander(i)
            if (state[i] != FLY) return
        }
        if (y[i] > world.height + 16 * u) { away(i, rnd(1f, 5f)); return }
        val v = 46 * u * pace[i] * (0.7f + 0.3f * world.config.speedScale)
        // Meanders around the straight line; every insect with its own rhythm.
        val t = time * pace[i]
        val bend = 0.9f * sin(t * 1.9f + phase[i] * 3) + 0.5f * sin(t * 3.7f + phase[i] * 5)
        steer(i, (dx / d - dy / d * bend) * v, (dy / d + dx / d * bend) * v + 9 * u * sin(t * 5 + phase[i]), 2.4f, dt)
    }

    /** Picks a free spot on an upper edge, preferably further down. */
    private fun choose(i: Int): Boolean {
        val list = world.surfaces
        if (list.isEmpty()) return false
        for (attempt in 0 until 14) {
            val s = list[rng.nextInt(list.size)]
            val p = rnd(0.12f, 0.88f)
            val px = s.x + p * s.width
            val py = footing(s, p)
            if (py.isNaN() || px < 10 * u || px > world.width - 10 * u || py < 44 * u || py > world.height) continue
            if (py < y[i] - 60 * u && attempt < 9 || hypot(px - x[i], py - y[i]) > 420 * u) continue
            if (moving(s)) continue
            var free = true
            for (k in 0 until count) if (k != i && (state[k] == REST || state[k] == LAND)) {
                val o = perch[k] ?: continue
                if (hypot(o.x + place[k] * o.width - px, footing(o, place[k]) - py) < 26 * u) free = false
            }
            if (!free) continue
            perch[i] = s; place[i] = p; state[i] = LAND; timer[i] = 9f
            return true
        }
        return false
    }

    /** Height of the visible edge, or NaN where it is covered. */
    private fun footing(s: SnowSurface, p: Float): Float {
        val c = (p * s.columns).toInt().coerceIn(0, s.columns - 1)
        return if (s.blocked[c]) Float.NaN else s.y + s.drop[c]
    }

    private fun moving(s: SnowSurface) = abs(s.vx) + abs(s.vy) > 420 * u

    /** The place it sits on or flies to, while that is still there. */
    private fun hold(i: Int): SnowSurface? {
        val s = perch[i] ?: return null
        val py = footing(s, place[i])
        return if (world.surface(s.id) !== s || py.isNaN() || moving(s) || py < 20 * u || py > world.height + 2 * u) null else s
    }

    private fun land(i: Int, dt: Float) {
        timer[i] -= dt
        val s = hold(i)
        if (s == null || timer[i] < 0) { takeOff(i); return }
        val px = s.x + place[i] * s.width
        val py = footing(s, place[i])
        val dx = px - x[i]
        // Comes in from above and sinks onto the edge.
        val dy = py - min(16 * u, abs(dx) * 0.6f) - y[i]
        val d = hypot(dx, dy)
        if (abs(dx) < 1.2f * u && abs(py - y[i]) < 1.2f * u) {
            state[i] = REST; timer[i] = rnd(7f, 22f); vx[i] = 0f; vy[i] = 0f; x[i] = px; y[i] = py
            return
        }
        val v = min(46 * u * pace[i], d * 2.4f + 5 * u)
        val sway = min(1f, d / (60 * u)) * 16 * u * sin(time * 2.6f + phase[i])
        steer(i, dx / max(1f, d) * v, dy / max(1f, d) * v + sway, 5f, dt)
    }

    private fun rest(i: Int, dt: Float) {
        val s = hold(i)
        timer[i] -= dt
        if (s == null || timer[i] < 0) { takeOff(i); return }
        // Crawls a few steps now and then.
        if (sin(time * 0.5f + phase[i] * 4) > 0.86f) {
            val p = (place[i] + facing[i] * 5 * u * dt / s.width).coerceIn(0.1f, 0.9f)
            if (!footing(s, p).isNaN()) place[i] = p
        }
        x[i] = s.x + place[i] * s.width
        y[i] = footing(s, place[i])
    }

    private fun takeOff(i: Int) {
        perch[i] = null
        state[i] = FLY; hops[i] = 2 + rng.nextInt(3)
        vy[i] = -30 * u
        wander(i)
        goalY[i] = max(40 * u, y[i] - rnd(10f, 50f) * u)
    }

    private fun flee(i: Int, dt: Float) {
        timer[i] -= dt
        val out = x[i] < -14 * u || x[i] > world.width + 14 * u || y[i] < -14 * u || y[i] > world.height + 16 * u
        if (out) { away(i, if (leaving[i]) rnd(3f, 10f) else rnd(1f, 4f)); return }
        if (!leaving[i] && timer[i] < 0) { state[i] = FLY; hops[i] = 2 + rng.nextInt(3); wander(i); return }
        // Darts away in a zigzag and calms down slowly.
        val v = (if (leaving[i]) 400f else 130f + 230f * min(1f, timer[i])) * u * pace[i]
        val bend = 0.5f * sin(time * 13 + phase[i] * 5)
        steer(i, (goalX[i] - goalY[i] * bend) * v, (goalY[i] + goalX[i] * bend) * v, 9f, dt)
    }

    /**
     * Something passes from (x0, y0) to (x1, y1): everything nearer than [r] flies off, with [leave] out of the
     * screen for a while.
     */
    fun scare(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, leave: Boolean) {
        for (i in 0 until count) {
            if (state[i] == AWAY || state[i] == FLEE && (leaving[i] || !leave) && timer[i] > 0.6f) continue
            val dx = x1 - x0
            val dy = y1 - y0
            val l = dx * dx + dy * dy
            val t = if (l < 1e-6f) 0f else (((x[i] - x0) * dx + (y[i] - y0) * dy) / l).coerceIn(0f, 1f)
            val ax = x[i] - x0 - dx * t
            val ay = y[i] - 5 * u - y0 - dy * t
            val d = hypot(ax, ay)
            if (d < r) startle(i, if (d > 1) ax / d else rnd(-1f, 1f), if (d > 1) ay / d else -1f, leave)
        }
    }

    /**
     * A shock wave from (cx, cy) has reached the distance [r] and blows them out of the screen. Also catches those
     * that flew towards the centre and slipped through the front between two steps.
     */
    internal fun blow(cx: Float, cy: Float, r: Float) {
        for (i in 0 until count) {
            if (state[i] == AWAY || state[i] == FLEE && leaving[i]) continue
            val dx = x[i] - cx
            val dy = y[i] - cy
            val d = hypot(dx, dy)
            if (d >= r) continue
            val n = max(1f, d)
            startle(i, dx / n, dy / n, leave = true)
            vx[i] = dx / n * 700 * u; vy[i] = dy / n * 700 * u
        }
    }

    /** All leave the screen in different directions. */
    fun scatter() {
        for (i in 0 until count) if (state[i] != AWAY) {
            val a = rnd(0f, 2 * PI.toFloat())
            startle(i, (x[i] / world.width - 0.5f) * 2 + 0.5f * cos(a), -0.35f + 0.5f * sin(a), leave = true)
        }
    }

    private fun startle(i: Int, dx: Float, dy: Float, leave: Boolean) {
        perch[i] = null
        // Upwards a little more than away, as insects do.
        val a = rnd(-0.5f, 0.5f)
        val nx = dx * cos(a) - dy * sin(a)
        val ny = dx * sin(a) + dy * cos(a) - 0.35f
        val n = max(0.01f, hypot(nx, ny))
        goalX[i] = nx / n; goalY[i] = ny / n
        state[i] = FLEE; leaving[i] = leave; timer[i] = rnd(1f, 1.7f)
    }

    companion object {
        const val MAX = 32
        const val AWAY = 0
        const val FLY = 1
        const val LAND = 2
        const val REST = 3
        /** In this state the goal is a direction instead of a place. */
        const val FLEE = 4
    }
}
