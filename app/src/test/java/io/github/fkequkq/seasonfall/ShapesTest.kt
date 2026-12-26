package io.github.fkequkq.seasonfall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    @Test fun sizesWithinAPixelOrTwoShareAShape() {
        val s = Shapes()
        s.looked("home", 192f, 468f, Fit(94f), 0, true)
        assertEquals(94f, s.fit("home", 191f, 469f, true)!!.radius, 0f)
        assertNull(s.fit("home", 157f, 157f, true))
        assertNull(s.fit("other", 192f, 468f, true))
    }

    @Test fun anAvatarAndAnIconOfOneSizeKeepTheirOwnShapes() {
        val s = Shapes()
        s.looked("video", 95f, 95f, Fit(0f), 0, true)
        s.looked("video", 95f, 95f, Fit(47f), 0, false)
        for (n in listOf(s, s.restarted())) {
            assertEquals(0f, n.fit("video", 95f, 95f, true)!!.radius, 0f)
            assertEquals(47f, n.fit("video", 95f, 95f, false)!!.radius, 0f)
        }
    }

    @Test fun oneUnclearLookDoesNotDecide() {
        val s = Shapes()
        s.looked("home", 192f, 468f, null, 0, true)
        assertNull(s.fit("home", 192f, 468f, true))
        s.looked("home", 192f, 468f, Fit(94f), 1300, true)
        s.looked("home", 192f, 468f, null, 9000, true)
        assertEquals(94f, s.fit("home", 192f, 468f, true)!!.radius, 0f)
        for (t in longArrayOf(0, 1300, 4400)) s.looked("home", 500f, 40f, null, t, false)
        assertTrue(s.fit("home", 500f, 40f, false)!!.radius.isNaN())
    }

    @Test fun looksDuringOneDisturbanceCountOnce() {
        val s = Shapes()
        for (t in 0L..1000L step 200) s.looked("home", 192f, 468f, null, t, true)
        assertNull("still open", s.fit("home", 192f, 468f, true))
        assertEquals(200, s.wait("home", 192f, 468f, true, 1000))
        assertEquals("new objects do not wait", 0, s.wait("home", 80f, 80f, true, 1000))
    }

    @Test fun iconsGetAnotherChanceLater() {
        val s = Shapes()
        for (t in longArrayOf(0, 1300, 4400)) {
            s.looked("home", 192f, 468f, null, t, true)
            s.looked("home", 500f, 40f, null, t, false)
            s.looked("home", 157f, 157f, Fit(40f), t, true)
        }
        s.retry(9000)
        assertTrue("not at once", s.fit("home", 192f, 468f, true)!!.radius.isNaN())
        s.retry(30_000)
        assertNull("looked at again", s.fit("home", 192f, 468f, true))
        assertTrue("text rows stay out", s.fit("home", 500f, 40f, false)!!.radius.isNaN())
        assertEquals("what is known stays", 40f, s.fit("home", 157f, 157f, true)!!.radius, 0f)
        s.looked("home", 192f, 468f, Fit(94f), 31_000, true)
        assertEquals(94f, s.fit("home", 192f, 468f, true)!!.radius, 0f)
    }

    private fun Shapes.restarted() = Shapes().also { it.read(write()) }

    @Test fun measuredShapesSurviveARestart() {
        val s = Shapes()
        s.looked("home", 192f, 468f, Fit(94.5f), 0, true)
        s.looked("chat", 419f, 164f, Fit(40f, 22f, 21f, 22f), 0, false)
        for (t in longArrayOf(0, 1300, 4400)) s.looked("home", 500f, 40f, null, t, false)
        assertTrue(s.dirty)
        val n = s.restarted()
        assertTrue(!s.dirty && !n.dirty)
        assertEquals(94.5f, n.fit("home", 192f, 468f, true)!!.radius, 0f)
        assertEquals(22f, n.fit("chat", 419f, 164f, false)!!.left, 0f)
        assertNull("unclear ones are measured again", n.fit("home", 500f, 40f, false))
    }

    @Test fun oneLookConfirmsAStoredShape() {
        val s = Shapes(); s.looked("home", 192f, 468f, Fit(94f), 0, true)
        for (seen in listOf(Fit(90f), null)) {
            val n = s.restarted()
            assertTrue(n.unconfirmed("home", 192f, 468f, true))
            n.looked("home", 192f, 468f, seen, 500, true)
            assertTrue(!n.unconfirmed("home", 192f, 468f, true))
            assertEquals(94f, n.fit("home", 192f, 468f, true)!!.radius, 0f)
        }
    }

    @Test fun aChangedIconIsMeasuredAgain() {
        val s = Shapes(); s.looked("home", 192f, 468f, Fit(94f), 0, true)
        val n = s.restarted()
        // Three icons of this size in one picture; snow may already lie on them.
        repeat(3) { n.looked("home", 192f, 468f, Fit(30f), 500, true) }
        assertNull("bare first", n.fit("home", 192f, 468f, true))
        assertTrue(n.dirty)
        n.looked("home", 192f, 468f, Fit(32f), 2000, true)
        assertEquals(32f, n.restarted().fit("home", 192f, 468f, true)!!.radius, 0f)
    }

    @Test fun unwantedAppsAndDamagedTextAreSkipped() {
        val s = Shapes()
        s.looked("home", 192f, 468f, Fit(94f), 0, true); s.looked("bank", 80f, 80f, Fit(20f), 0, true)
        s.drop { it == "bank" }
        assertTrue("bank" !in s.write())
        val n = Shapes()
        n.read("\nhome\nhome 1,2,x 80.0,80.0,NaN,0,0,0,1 80,80,900,0,0,0,1 80,80,20,0,0,0 157.0,157.0,34.0,0.0,0.0,0.0,1.0\n ,,, \n")
        assertEquals(34f, n.fit("home", 157f, 157f, true)!!.radius, 0f)
        assertNull(n.fit("home", 80f, 80f, true))
    }
}
