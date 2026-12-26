package io.github.fkequkq.seasonfall.physics

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A visible object found in the interface, in px. [scrollers] identifies the scrolling areas around it. */
class UiBox(
    @JvmField val left: Float, @JvmField val top: Float, @JvmField val width: Float, @JvmField val height: Float,
    @JvmField val radius: Float, @JvmField val z: Int, @JvmField val scrollers: IntArray = NO_SCROLLERS,
    /** False when only the structure suggests an object and its edge still has to be seen on screen. */
    @JvmField val certain: Boolean = true,
) {
    companion object { val NO_SCROLLERS = IntArray(0) }
}

/**
 * Gives detected boxes stable identities across scans and moves their snow surfaces smoothly.
 * Must be used on the same thread as [world].
 */
class ObjectTracker(private val world: SnowWorld) {
    class Track internal constructor(@JvmField val id: Long, box: UiBox) {
        @JvmField var box = box
        internal val ax = Axis(box.left)
        internal val ay = Axis(box.top)
        /** Last measured position. */
        internal val goalX get() = ax.goal
        internal val goalY get() = ay.goal
        internal var age = 0f
        @JvmField var x = box.left
        @JvmField var y = box.top
        internal var misses = 0
        internal val moving get() = ax.v != 0f || ay.v != 0f
    }

    /**
     * Speed along one axis from repeated position readings. Apps move their content once per display frame while
     * readings come more often, so many repeat the last position. Only changes count as samples; otherwise the speed
     * would swing between nothing and double.
     */
    internal class Axis(start: Float) {
        /** Last measured position. */
        var goal = start; private set
        var v = 0f; private set
        private var speed = 0f
        private var changedAt = 0.0
        private var patience = MIN_PATIENCE
        private val times = DoubleArray(SAMPLES)
        private val places = FloatArray(SAMPLES)
        private var n = 0

        /** [since]: for a movement known from an event, the seconds it took; 0 for a direct reading. */
        fun read(place: Float, at: Double, since: Float, least: Float) {
            if (place != goal) {
                val now = max(at, changedAt)
                if (n > 0 && now - changedAt > REST) n = 0
                if (n == 0 && since > 0) add(goal, now - since)
                add(place, now)
                speed = slope()
                // Readings go on while it rests; events only come again with the next movement, so their gap has to be bridged.
                patience = if (n < 2 || since == 0f) MIN_PATIENCE else ((times[n - 1] - times[n - 2]) * 1.5).coerceIn(MIN_PATIENCE, MAX_PATIENCE)
                changedAt = now
                goal = place
            }
            // Still at the same place after more than one app frame: it is stopping.
            val still = ((at - changedAt - patience) / FADE).toFloat().coerceIn(0f, 1f)
            v = speed * (1 - still)
            if (abs(v) < least) v = 0f
        }

        private fun add(place: Float, at: Double) {
            if (n == SAMPLES) {
                times.copyInto(times, 0, 1); places.copyInto(places, 0, 1)
                n--
            }
            times[n] = at; places[n] = place
            n++
        }

        private fun slope(): Float {
            if (n < 2) return 0f
            val z = n - 1
            var k = z - 1
            while (k > 0 && times[z] - times[k] < WINDOW) k--
            val mean = (places[z] - places[k]) / max(times[z] - times[k], 0.008).toFloat()
            val last = (places[z] - places[z - 1]) / max(times[z] - times[z - 1], 0.012).toFloat()
            // While slowing down the latest step is the better guess; running ahead would have to be taken back.
            return if (mean * last <= 0) 0f else if (abs(last) < abs(mean)) last else mean
        }

        fun predict(at: Double) = goal + v * ((at - changedAt).coerceIn(0.0, patience) + LEAD).toFloat()

        /** Puts it to rest at [place]. */
        fun rest(place: Float) { goal = place; v = 0f; speed = 0f; n = 0 }

        private companion object {
            const val SAMPLES = 8
            /** Seconds over which speed is measured. */
            const val WINDOW = 0.03
            const val REST = 0.25
            const val MIN_PATIENCE = 0.021
            const val MAX_PATIENCE = 0.1
            const val FADE = 0.016
            /** Makes up for most of the delay of the smoothing in [frame]. */
            const val LEAD = 0.002
        }
    }

    private val u = world.u
    private val list = ArrayList<Track>()
    val tracks: List<Track> get() = list
    private var nextId = 1000L
    private var scene: String? = null
    /** Seconds; the time of the latest frame. */
    private var clock = 0.0

    /** Applies a full scan. A new [sceneKey] means another window: objects that are gone drop their snow at once. */
    fun update(boxes: List<UiBox>, sceneKey: String) {
        val changed = scene != null && scene != sceneKey
        scene = sceneKey
        val free = BooleanArray(boxes.size) { true }
        val match = IntArray(list.size) { NONE }

        // 1. Objects that are still where they were expected.
        assign(boxes, free, match, 0f, 0f, 6 * u)
        // Snow that has scrolled out of the screen is gone; it must not reappear on look-alikes of a new page.
        for (k in list.indices) if (match[k] == NONE && outside(list[k])) match[k] = GONE
        if (!changed) {
            // 2. Objects that moved together. Pairs of equal size vote for a common displacement.
            val vote = commonShift(boxes, free, match)
            if (vote != null) assign(boxes, free, match, vote[0], vote[1], 6 * u)
            // 3. Single objects that moved a little.
            assign(boxes, free, match, 0f, 0f, 40 * u)
        }
        val limit = if (changed) 0 else 1
        for (k in list.indices.reversed()) {
            val t = list[k]
            val m = match[k]
            if (m >= 0) {
                val b = boxes[m]
                val reshape = abs(b.width - t.box.width) > 0.5f || abs(b.height - t.box.height) > 0.5f ||
                    b.radius != t.box.radius || b.z != t.box.z
                t.box = b
                t.misses = 0
                // Detection noise of a pixel or two must not make resting snow tremble.
                if (t.moving || abs(b.left - t.goalX) > 2f || abs(b.top - t.goalY) > 2f) { t.ax.rest(b.left); t.ay.rest(b.top) }
                t.age = 0f
                if (reshape) place(t)
            } else if (m == GONE) {
                list.removeAt(k)
                world.removeSurface(t.id, release = false)
            } else if (t.misses++ >= limit) {
                list.removeAt(k)
                val leaving = t.moving || t.x < 0 || t.x + t.box.width > world.width || t.y < 0 || t.y > world.height
                world.removeSurface(t.id, release = changed || !leaving)
            }
        }
        for (i in boxes.indices) if (free[i]) {
            val t = Track(nextId++, boxes[i])
            list += t
            place(t)
        }
    }

    private fun assign(boxes: List<UiBox>, free: BooleanArray, match: IntArray, dx: Float, dy: Float, reach: Float) {
        for (k in list.indices) {
            if (match[k] != NONE) continue
            val t = list[k]
            var best = -1
            var bestCost = reach
            for (i in boxes.indices) {
                if (!free[i] || !sameSize(t.box, boxes[i])) continue
                val cost = max(abs(boxes[i].left - t.goalX - dx), abs(boxes[i].top - t.goalY - dy))
                if (cost < bestCost) { bestCost = cost; best = i }
            }
            if (best >= 0) { match[k] = best; free[best] = false }
        }
    }

    private fun outside(t: Track) = t.goalX >= world.width || t.goalX + t.box.width <= 0 ||
        t.goalY >= world.height || t.goalY + t.box.height <= 0

    private fun sameSize(a: UiBox, b: UiBox) =
        abs(a.width - b.width) < 6 * u && abs(a.height - b.height) < 6 * u

    private fun commonShift(boxes: List<UiBox>, free: BooleanArray, match: IntArray): FloatArray? {
        val votes = HashMap<Long, Int>()
        val q = 4 * u
        var best: FloatArray? = null
        var bestScore = 1.5f
        for (k in list.indices) if (match[k] == NONE) for (i in boxes.indices) {
            if (!free[i] || !sameSize(list[k].box, boxes[i])) continue
            val dx = boxes[i].left - list[k].goalX
            val dy = boxes[i].top - list[k].goalY
            val key = (dx / q).roundToInt().toLong() * 100003L + (dy / q).roundToInt()
            val n = (votes[key] ?: 0) + 1
            votes[key] = n
            // Rows in a list look alike, so prefer the smaller of two equally supported moves.
            val score = n - 0.5f * min(1f, (abs(dx) + abs(dy)) / (world.width + world.height))
            if (score > bestScore) { bestScore = score; best = floatArrayOf(dx, dy) }
        }
        return best
    }

    /**
     * Places everything in a scrolling area at its scanned position plus an offset measured since that scan.
     * [at]: when it was measured, in seconds on the clock given to [frame].
     */
    fun offset(scroller: Int, dx: Float, dy: Float, at: Double = clock) {
        for (t in list) {
            if (scroller !in t.box.scrollers) continue
            t.ax.read(t.box.left + dx, at, 0f, 6 * u)
            t.ay.read(t.box.top + dy, at, 0f, 6 * u)
            t.age = 0f
        }
        turnPage(scroller)
    }

    /** Measured movement of a scrolling area over [seconds]; everything inside it moves along. */
    fun shift(scroller: Int, dx: Float, dy: Float, seconds: Float, at: Double = clock) {
        val dt = seconds.coerceIn(0.004f, 0.2f)
        for (t in list) {
            if (scroller !in t.box.scrollers) continue
            t.age = 0f
            t.ax.read(t.goalX + dx, at, dt, 6 * u)
            t.ay.read(t.goalY + dy, at, dt, 6 * u)
        }
        turnPage(scroller)
    }

    /**
     * When a page is pulled away sideways or a list scrolls, its snow stays behind and falls straight down. It lands
     * on whatever is below once the content has been scanned again. A small nudge does not count.
     */
    private fun turnPage(scroller: Int) {
        for (k in list.indices.reversed()) {
            val t = list[k]
            if (scroller !in t.box.scrollers) continue
            val dx = abs(t.goalX - t.box.left)
            val dy = abs(t.goalY - t.box.top)
            if (dy < NUDGE * u && (dx < world.width * PAGE_TURN || dx < dy)) continue
            list.removeAt(k)
            world.removeSurface(t.id, release = true, carry = false)
        }
    }

    /**
     * Moves the surfaces towards the predicted position of their objects. Call once per frame before the physics.
     * [at]: time of this frame in seconds.
     */
    fun frame(dt: Float, at: Double = clock + dt) {
        clock = at
        val follow = 1 - exp(-dt * 90)
        for (t in list) {
            t.age += dt
            if (t.age > 0.15f && t.moving) {
                // No news: stay at the predicted place. Taking the prediction back would look like a jump.
                t.ax.rest(t.ax.predict(at)); t.ay.rest(t.ay.predict(at))
            }
            val px = t.ax.predict(at)
            val py = t.ay.predict(at)
            // After predicting too far, wait for the object to catch up instead of stepping back.
            if (!ahead(px - t.x, t.ax.v)) t.x += (px - t.x) * follow
            if (!ahead(py - t.y, t.ay.v)) t.y += (py - t.y) * follow
            if (!t.moving && abs(px - t.x) < 0.5f && abs(py - t.y) < 0.5f) { t.x = px; t.y = py }
            world.moveSurface(t.id, t.x, t.y)
        }
    }

    private fun ahead(toGo: Float, v: Float) = toGo * v < 0 && abs(toGo) < 60 * u

    private fun place(t: Track) {
        val b = t.box
        world.setSurface(t.id, t.x, t.y, b.width, b.height, Contours.roundRect(b.width, b.radius, SnowWorld.CELL_DP * u), b.z)
    }

    /** True while snow in a scrolling area still moves along with it. */
    fun follows(scroller: Int) = list.any { scroller in it.box.scrollers }

    /** Topmost object at a screen position. */
    fun at(x: Float, y: Float): Track? = list
        .filter { x >= it.x && x <= it.x + it.box.width && y >= it.y && y <= it.y + it.box.height }
        .maxByOrNull { it.box.z }

    /** Everything known in a scrolling area has left the screen, so its moving snow has left as well. */
    fun left(scroller: Int) {
        for (k in list.indices.reversed()) {
            val t = list[k]
            val shifted = abs(t.goalX - t.box.left) + abs(t.goalY - t.box.top) > 2f
            if (scroller !in t.box.scrollers || !t.moving && !shifted) continue
            list.removeAt(k)
            world.removeSurface(t.id, release = false)
        }
    }

    private companion object {
        const val NONE = -1
        const val GONE = -2
        /** Share of the screen width after which a sideways movement is a page turn. */
        const val PAGE_TURN = 0.08f
        /** Distance in dp after which an upward or downward movement is a scroll. */
        const val NUDGE = 8
    }

    fun clear() {
        for (t in list) world.removeSurface(t.id, release = false)
        list.clear(); scene = null
    }
}
