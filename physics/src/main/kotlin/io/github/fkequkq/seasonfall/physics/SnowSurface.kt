package io.github.fkequkq.seasonfall.physics

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Upper contours: distance in px from the object's top to its visible edge, one value per column. */
object Contours {
    fun columns(width: Float, cell: Float) = max(2, (width / cell).roundToInt())

    fun flat(width: Float, cell: Float) = FloatArray(columns(width, cell))

    fun roundRect(width: Float, radius: Float, cell: Float): FloatArray {
        val r = min(radius, width / 2)
        return sample(width, cell) { x ->
            val d = r - min(x, width - x)
            if (d <= 0) 0f else r - sqrt(max(0f, r * r - d * d))
        }
    }

    inline fun sample(width: Float, cell: Float, f: (Float) -> Float): FloatArray {
        val n = columns(width, cell)
        return FloatArray(n) { f((it + 0.5f) * width / n) }
    }
}

/**
 * Height field on top of one object. Heights are stored relative to the object, so the deposit
 * follows it without any copying. All values are px; y grows downwards.
 */
class SnowSurface internal constructor(
    @JvmField val id: Long,
    @JvmField var width: Float,
    @JvmField var objectHeight: Float,
    drop: FloatArray,
    @JvmField var z: Int,
    /** A wall surface (the screen bottom) keeps snow at its ends instead of spilling it. */
    @JvmField val walls: Boolean,
) {
    @JvmField var drop = drop
    @JvmField var h = FloatArray(drop.size)
    @JvmField var blocked = BooleanArray(drop.size)
    /** Part of each column that has just landed and may still settle into its neighbours. */
    internal var fresh = FloatArray(drop.size)
    /** Height a broom has given each column; snow does not settle below it. */
    internal var held = FloatArray(drop.size)
    /** Joints between columns i and i+1 where an avalanche is running. */
    internal var sliding = BooleanArray(drop.size)
    @JvmField var x = 0f
    @JvmField var y = 0f
    @JvmField var vx = 0f
    @JvmField var vy = 0f
    @JvmField var capScale = 1f
    /** Relative full thickness per column, valid for [capWidth]. */
    internal var capShape = FloatArray(0)
    internal var capWidth = 0f
    internal var targetX = 0f
    internal var targetY = 0f
    internal var prevX = 0f
    internal var prevY = 0f
    internal var spillLeft = 0f
    internal var spillRight = 0f

    /** Free for the renderer to keep its prepared outline; the simulation never touches it. */
    @JvmField var picture: Any? = null

    val columns get() = drop.size
    val cell get() = width / drop.size

    /** Screen y of the snow top (or bare contour) in a column. */
    fun topAt(i: Int) = y + drop[i] - h[i]

    /** Snow area in px², including the small amount waiting to fall off the edges. */
    fun mass(): Float {
        var s = 0f
        for (v in h) s += v
        return s * cell + spillLeft + spillRight
    }

    /** Changes the shape while conserving snow area. */
    internal fun reshape(newWidth: Float, newDrop: FloatArray) {
        if (newDrop.size != drop.size) {
            val before = mass() - spillLeft - spillRight
            val old = h
            val n = newDrop.size
            h = FloatArray(n) { i ->
                val p = ((i + 0.5f) / n * old.size - 0.5f).coerceIn(0f, old.size - 1f)
                val a = p.toInt()
                val b = min(a + 1, old.size - 1)
                old[a] + (old[b] - old[a]) * (p - a)
            }
            blocked = BooleanArray(n)
            fresh = FloatArray(n)
            held = FloatArray(n)
            sliding = BooleanArray(n)
            drop = newDrop
            width = newWidth
            rescale(before)
        } else {
            val before = mass() - spillLeft - spillRight
            drop = newDrop
            width = newWidth
            rescale(before)
        }
    }

    private fun rescale(target: Float) {
        val now = mass() - spillLeft - spillRight
        if (now > 0) { val k = target / now; for (i in h.indices) h[i] *= k }
    }
}
