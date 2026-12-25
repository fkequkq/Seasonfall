package io.github.fkequkq.seasonfall

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BroomReachTest {
    private val u = 2.75f
    private val w = 1080f
    private val h = 2400f
    private fun rad(d: Float) = Math.toRadians(d.toDouble())

    @Test fun bristlesTouchTheFloorAboveTheGestureArea() {
        val y = BroomReach.handY(h - 72 * u, h, u)
        val head = y + BroomReach.HEAD * u * cos(rad(BroomReach.LEAN)).toFloat()
        assertEquals(h - 6 * u, head, u)
    }

    @Test fun broomFollowsTheFingerWithoutJumps() {
        var last = BroomReach.handY(0f, h, u)
        for (y in 1..2400) {
            val now = BroomReach.handY(y.toFloat(), h, u)
            assertTrue("$y: $last -> $now", now - last in 0f..1.6f)
            last = now
        }
        assertEquals(1000f, BroomReach.handY(1000f, h, u), 0f)
    }

    @Test fun bristlesReachBothSides() {
        fun head(x: Float) = x - BroomReach.HEAD * u * sin(rad(BroomReach.lean(x, w, u))).toFloat()
        assertTrue(head(10f) < 0f)
        assertTrue("${head(1072f)}", head(1072f) > w - 10 * u)
        for (x in 1..1080) assertTrue(head(x.toFloat()) > head(x - 1f))
    }
}
