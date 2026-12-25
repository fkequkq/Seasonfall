package io.github.fkequkq.seasonfall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    @Test fun sizesWithinAPixelOrTwoShareAShape() {
        val s = Shapes()
        s.looked("home", 192f, 468f, Fit(94f), 0, true)
        assertEquals(94f, s.fit("home", 191f, 469f)!!.radius, 0f)
        assertNull(s.fit("home", 157f, 157f))
        assertNull(s.fit("other", 192f, 468f))
    }

    @Test fun oneUnclearLookDoesNotDecide() {
        val s = Shapes()
        s.looked("home", 192f, 468f, null, 0, true)
        assertNull(s.fit("home", 192f, 468f))
        s.looked("home", 192f, 468f, Fit(94f), 1300, true)
        s.looked("home", 192f, 468f, null, 9000, true)
        assertEquals(94f, s.fit("home", 192f, 468f)!!.radius, 0f)
        for (t in longArrayOf(0, 1300, 4400)) s.looked("home", 500f, 40f, null, t, false)
        assertTrue(s.fit("home", 500f, 40f)!!.radius.isNaN())
    }

    @Test fun looksDuringOneDisturbanceCountOnce() {
        val s = Shapes()
        for (t in 0L..1000L step 200) s.looked("home", 192f, 468f, null, t, true)
        assertNull("still open", s.fit("home", 192f, 468f))
        assertEquals(200, s.wait("home", 192f, 468f, 1000))
        assertEquals("new objects do not wait", 0, s.wait("home", 80f, 80f, 1000))
    }

    @Test fun iconsGetAnotherChanceLater() {
        val s = Shapes()
        for (t in longArrayOf(0, 1300, 4400)) {
            s.looked("home", 192f, 468f, null, t, true)
            s.looked("home", 500f, 40f, null, t, false)
            s.looked("home", 157f, 157f, Fit(40f), t, true)
        }
        s.retry(9000)
        assertTrue("not at once", s.fit("home", 192f, 468f)!!.radius.isNaN())
        s.retry(30_000)
        assertNull("looked at again", s.fit("home", 192f, 468f))
        assertTrue("text rows stay out", s.fit("home", 500f, 40f)!!.radius.isNaN())
        assertEquals("what is known stays", 40f, s.fit("home", 157f, 157f)!!.radius, 0f)
        s.looked("home", 192f, 468f, Fit(94f), 31_000, true)
        assertEquals(94f, s.fit("home", 192f, 468f)!!.radius, 0f)
    }
}
