package io.github.fkequkq.seasonfall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollReaderTest {
    /** Recorded from the Xiaomi launcher while turning a page. */
    @Test fun pageTurnIsCountedOnce() {
        val r = ScrollReader()
        var sum = 0f
        fun e(scrolled: Boolean, x: Int, dx: Int, t: Long) { sum += r.read("ScreenView", scrolled, x, 0, dx, if (dx == -1) -1 else 0, t)?.dx ?: 0f }
        e(false, 1052, -1, 42); e(false, 488, -1, 148); e(true, 488, -592, 148); e(false, 371, -1, 175)
        e(false, 130, -1, 257); e(true, 130, -358, 257); e(false, 22, -1, 364); e(false, 19, -1, 372)
        e(true, 19, -111, 373); e(false, 2, -1, 473); e(true, 2, -17, 481); e(false, 0, -1, 582); e(true, 0, -2, 588)
        assertEquals(1052f, sum, 0f)
    }

    @Test fun listsWithoutPositionsUseDistances() {
        val r = ScrollReader()
        assertEquals(-80f, r.read("List", true, 0, 0, 0, 80, 1000)!!.dy, 0f)
        val m = r.read("List", true, 0, 0, 0, 50, 1100)!!
        assertEquals(-50f, m.dy, 0f)
        assertEquals(0.1f, m.seconds, 0.001f)
        assertNull("other changes in the list", r.read("List", false, 0, 0, -1, -1, 1150))
    }

    @Test fun emptyPositionsInOtherEventsAreNotJumps() {
        val r = ScrollReader()
        r.read("Web", true, 0, 500, 0, 100, 0)
        assertNull(r.read("Web", false, 0, 0, -1, -1, 20))
        assertEquals(-60f, r.read("Web", true, 0, 560, 0, 60, 100)!!.dy, 0f)
    }

    @Test fun unknownDistanceIsIgnored() = assertNull(ScrollReader().read("A", true, 0, 0, -1, -1, 5))
}
