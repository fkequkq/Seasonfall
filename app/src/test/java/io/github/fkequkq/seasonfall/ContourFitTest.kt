package io.github.fkequkq.seasonfall

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContourFitTest {
    private val back = 0xff204020.toInt()

    /** Picture of one rounded box on a slightly graded background, with a few flakes in front. */
    private fun measure(w: Int, h: Int, r: Float, color: Int = 0xffffffff.toInt()): Float? {
        fun inside(x: Int, y: Int): Boolean {
            if (x < 100 || y < 200 || x >= 100 + w || y >= 200 + h) return false
            val cx = (x + 0.5f).coerceIn(100 + r, 100 + w - r)
            val cy = (y + 0.5f).coerceIn(200 + r, 200 + h - r)
            return hypot(x + 0.5f - cx, y + 0.5f - cy) <= r
        }
        return ContourFit.radius(100f, 200f, w.toFloat(), h.toFloat(), 2.6f) { x, y ->
            if (x in 112..118 && y in 192..198) 0xffeeeeff.toInt()
            else if (inside(x, y)) color else back + (y / 40) * 0x000100
        }
    }

    @Test fun findsPillIconAndCardCorners() {
        assertEquals(96f, measure(192, 468, 96f)!!, 6f)
        assertEquals(40f, measure(158, 158, 40f)!!, 5f)
        assertEquals(42f, measure(464, 466, 42f)!!, 5f)
        assertEquals(0f, measure(300, 120, 0f)!!, 4f)
    }

    @Test fun objectWithoutVisibleEdgeIsUnknown() = assertNull(measure(300, 200, 20f, color = back))

    private val d = 2.75f
    private val grey = 0xFFECECEE.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val ink = 0xFF202020.toInt()
    /** Rows of separate strokes, as text looks to the search. */
    private fun ink(x: Int, y: Int, l: Int, t: Int, r: Int, b: Int) = x in l until r && y in t until b && (y - t) % 58 < 38 && x % 14 < 5

    /** A bubble drawn 22 px inside its reported bounds, as QQ does. */
    @Test fun bubbleInsideAnInvisibleMarginIsFound() {
        val corner = 30f
        val pixel = { x: Int, y: Int ->
            val dx = maxOf(162 + corner - x, x - (537 - corner), 0f)
            val dy = maxOf(695 + corner - y, y - (815 - corner), 0f)
            val inBubble = x in 162..537 && y in 695..815 && dx * dx + dy * dy <= corner * corner
            if (!inBubble) grey else if (ink(x, y, 195, 730, 505, 780)) ink else white
        }
        org.junit.Assert.assertNull(ContourFit.radius(140f, 673f, 419f, 164f, d, pixel))
        val f = ContourFit.inside(140f, 673f, 419f, 164f, d, pixel)!!
        for (v in listOf(f.left, f.top, f.right)) org.junit.Assert.assertEquals(22f, v, 2.5f)
        org.junit.Assert.assertEquals(corner, f.radius, 6f)
    }

    @Test fun textWithoutABubbleIsNotAnObject() {
        for (margin in listOf(10, 22, 36)) {
            val f = ContourFit.inside(140f, 673f, 419f, 164f, d) { x, y ->
                if (ink(x, y, 140 + margin, 673 + margin, 559 - margin, 837 - margin)) ink else grey
            }
            org.junit.Assert.assertNull("margin $margin", f)
        }
        org.junit.Assert.assertNull(ContourFit.inside(140f, 673f, 419f, 164f, d) { _, _ -> grey })
    }
}
