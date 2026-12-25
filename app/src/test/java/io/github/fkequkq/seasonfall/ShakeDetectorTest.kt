package io.github.fkequkq.seasonfall

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeDetectorTest {
    /** Feeds a 50 Hz signal and returns the time in ms at which a shake is found, or -1. */
    private fun feed(seconds: Float, signal: (Float) -> FloatArray): Long {
        val d = ShakeDetector()
        for (i in 0 until (seconds * 50).toInt()) {
            val v = signal(i / 50f)
            if (d.add(v[0], v[1], v[2], 1000L + i * 20)) return i * 20L
        }
        return -1
    }
    private fun wave(a: Float, hz: Float, t: Float) = a * sin(2 * PI.toFloat() * hz * t)

    @Test fun shakingIsFoundQuicklyInEveryDirection() {
        for (hz in listOf(2f, 3f, 4f, 5f)) for (axis in 0..2) {
            val t = feed(2f) { FloatArray(3).also { v -> v[axis] = wave(12f, hz, it) } }
            assertTrue("$hz Hz axis $axis: $t", t in 0..1200)
        }
    }

    @Test fun walkingIsNotAShake() = assertTrue(feed(20f) { floatArrayOf(wave(1.5f, 1f, it), wave(4.5f, 2f, it), wave(2f, 2f, it)) } < 0)

    @Test fun pickingUpIsNotAShake() = assertTrue(feed(2f) { floatArrayOf(0f, if (it < 0.3f) 9f else if (it < 0.6f) -9f else 0f, 3f) } < 0)

    @Test fun puttingDownHardIsNotAShake() =
        assertTrue(feed(1f) { floatArrayOf(0f, 0f, 30f * exp(-it * 25) * sin(2 * PI.toFloat() * 20 * it + 1)) } < 0)

    @Test fun lowerSensitivityNeedsMore() {
        val d = ShakeDetector().apply { threshold = 14f }
        for (i in 0 until 100) assertFalse(d.add(wave(12f, 4f, i / 50f), 0f, 0f, i * 20L))
    }
}
