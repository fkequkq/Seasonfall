package io.github.fkequkq.seasonfall

import kotlin.math.max
import kotlin.math.min

/**
 * Lets the bristles reach every corner although a finger cannot: near the bottom the broom is held further
 * below the finger, and near the right edge it stands upright instead of leaning to the left.
 */
object BroomReach {
    /** Distance from the hand to the middle of the bristles, in dp. */
    const val HEAD = 44f
    /** Lean of a held broom in degrees. */
    const val LEAN = 24f
    /** The bristles touch the floor once the finger is this far above the bottom, in dp. */
    private const val FLOOR_AT = 72f
    private const val BLEND = 110f

    /** Height at which the broom is held for a finger at [fingerY]. Never decreases as the finger goes down. */
    fun handY(fingerY: Float, height: Float, u: Float): Float {
        // Middle of the bristles 6 dp above the bottom.
        val lowest = height - (HEAD * 0.914f + 6) * u
        val start = height - (FLOOR_AT + BLEND) * u
        if (fingerY <= start) return min(fingerY, lowest)
        val t = min(1f, (fingerY - start) / (BLEND * u))
        return min(lowest, start + t * (lowest - start))
    }

    fun lean(x: Float, width: Float, u: Float) = LEAN * max(0f, min(1f, (width - x) / (50 * u)))
}
