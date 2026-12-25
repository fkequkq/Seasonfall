package io.github.fkequkq.seasonfall

import kotlin.math.sqrt

/**
 * Recognises shaking back and forth in any direction from linear acceleration.
 * Picking the phone up, putting it down or walking gives one or two swings, or only weak ones.
 */
class ShakeDetector {
    /** Acceleration in m/s² that counts as a swing. */
    var threshold = 6.5f
    /** Strongest acceleration and longest series so far, for diagnostics. */
    var peak = 0f; private set
    var longest = 0; private set

    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var swingMs = 0L
    private var swings = 0

    /** Returns true once when a shake is complete. */
    fun add(ax: Float, ay: Float, az: Float, ms: Long): Boolean {
        val a = sqrt(ax * ax + ay * ay + az * az)
        if (a > peak) peak = a
        if (a < threshold) return false
        val gap = ms - swingMs
        if (gap > MAX_GAP) swings = 0
        // A swing in the opposite direction; the first rebound of a bump comes sooner than a hand can turn.
        if (swings > 0 && (ax * x + ay * y + az * z >= 0 || gap < MIN_GAP)) return false
        x = ax; y = ay; z = az; swingMs = ms
        swings++
        if (swings > longest) longest = swings
        if (swings < NEEDED) return false
        swings = 0
        return true
    }

    fun reset() { swings = 0 }
    fun clearStatistics() { peak = 0f; longest = 0 }

    private companion object {
        const val NEEDED = 4
        const val MIN_GAP = 45L
        const val MAX_GAP = 500L
    }
}
