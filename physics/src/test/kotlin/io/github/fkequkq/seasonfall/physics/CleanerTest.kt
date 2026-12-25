package io.github.fkequkq.seasonfall.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanerTest {
    private val u = 2.75f
    private val dt = 1f / 60

    private fun home(m: Matter) = SnowWorld(u, SnowConfig().apply { matter = m; flakeCount = 0 }).apply {
        resize(1080f, 2400f)
        var id = 1L
        fun box(x: Float, y: Float, w: Float, r: Float) =
            setSurface(id++, x, y, w, w, Contours.roundRect(w, r, SnowWorld.CELL_DP * u), 1).h.fill(7 * u)
        box(55f, 143f, 464f, 44f); box(563f, 143f, 464f, 44f)
        for (k in 0 until 3) box(64f + 254 * k, 758f, 192f, 94f)
        for (k in 0 until 4) { box(80f + 254 * k, 1370f, 158f, 40f); box(80f + 254 * k, 2124f, 158f, 40f) }
        surface(SnowWorld.FLOOR_ID)!!.h.fill(8 * u)
    }

    @Test fun oneTapTidiesTheWholeScreen() {
        for (m in listOf(Matter.SNOW, Matter.PETALS, Matter.LEAVES)) {
            val w = home(m)
            fun lying() = w.surfaces.sumOf { s -> (s.h.sum() * s.cell).toDouble() }.toFloat()
            val before = lying()
            val c = Cleaner(w); c.start(1050f, 1600f)
            var t = 0f
            while (c.active) { c.step(dt); w.advance(dt); t += dt; assertTrue("too slow", t < 6f) }
            for (i in 0 until 120) w.advance(dt)
            assertTrue("$m left ${lying() / before} after $t s", lying() < before * 0.05f)
        }
    }

    @Test fun itStopsAndCopesWithVanishingObjects() {
        val w = home(Matter.SNOW)
        val c = Cleaner(w); c.start(1050f, 1600f)
        for (i in 0 until 20) { c.step(dt); w.advance(dt) }
        for (k in 1..13) w.removeSurface(k.toLong())
        var t = 0f
        while (c.active) { c.step(dt); w.advance(dt); t += dt; assertTrue(t < 4f) }
        c.start(500f, 500f); c.stop()
        assertFalse(c.active)
        assertEquals(0f, w.carriedMass(), 0f)
    }
}
