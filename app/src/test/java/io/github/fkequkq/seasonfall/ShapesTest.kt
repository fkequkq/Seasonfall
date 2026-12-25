package io.github.fkequkq.seasonfall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    @Test fun sizesWithinAPixelOrTwoShareAShape() {
        val s = Shapes()
        s.looked("home", 192f, 468f, Fit(94f))
        assertEquals(94f, s.fit("home", 191f, 469f)!!.radius, 0f)
        assertNull(s.fit("home", 157f, 157f))
        assertNull(s.fit("other", 192f, 468f))
    }

    @Test fun oneUnclearLookDoesNotDecide() {
        val s = Shapes()
        s.looked("home", 192f, 468f, null)
        assertNull(s.fit("home", 192f, 468f))
        s.looked("home", 192f, 468f, Fit(94f))
        s.looked("home", 192f, 468f, null)
        assertEquals(94f, s.fit("home", 192f, 468f)!!.radius, 0f)
        repeat(3) { s.looked("home", 500f, 40f, null) }
        assertTrue(s.fit("home", 500f, 40f)!!.radius.isNaN())
    }
}
