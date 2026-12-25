package io.github.fkequkq.seasonfall.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ShockWaveTest {
    private val u = 2.75f
    private val dt = 1f / 60

    private fun home(m: Matter, flakes: Int = 0, thick: Float = 7f) = SnowWorld(u, SnowConfig().apply { matter = m; flakeCount = flakes }).apply {
        resize(1080f, 2400f)
        var id = 1L
        fun box(x: Float, y: Float, w: Float, r: Float) =
            setSurface(id++, x, y, w, w, Contours.roundRect(w, r, SnowWorld.CELL_DP * u), 1).h.fill(thick * u)
        box(55f, 143f, 464f, 44f); box(563f, 143f, 464f, 44f)
        for (k in 0 until 3) box(64f + 254 * k, 758f, 192f, 94f)
        for (k in 0 until 4) { box(80f + 254 * k, 1370f, 158f, 40f); box(80f + 254 * k, 2124f, 158f, 40f) }
        surface(SnowWorld.FLOOR_ID)!!.h.fill(thick * u)
    }

    private fun SnowWorld.lying() = surfaces.sumOf { s -> (s.h.sum() * s.cell).toDouble() }.toFloat()
    private fun SnowWorld.loose() = (0 until count).count { fragment[it] }

    @Test fun oneBlastClearsTheScreen() {
        for (m in listOf(Matter.SNOW, Matter.PETALS, Matter.LEAVES)) {
            val w = home(m)
            w.blast(1040f, 1580f)
            var t = 0f
            while (w.waving) { w.advance(dt); t += dt; assertTrue(t < 1.4f) }
            assertEquals("$m", 0f, w.lying(), 1f)
            assertTrue("$m flies", w.loose() > 40)
            // Pieces thrown up from the top take the longest way, about 3.5 s in all.
            for (i in 0 until 190) w.advance(dt)
            assertEquals("$m has left the screen", 0, w.loose())
            assertEquals("$m has not landed again", 0f, w.lying(), 1f)
        }
    }

    @Test fun piecesFlyAwayFromTheCentreAndNearOnesFirst() {
        val w = home(Matter.SNOW)
        w.surface(SnowWorld.FLOOR_ID)!!.h.fill(0f)
        val x = 540f; val y = 1200f
        w.blast(x, y)
        for (i in 0 until 9) w.advance(dt)
        assertEquals("far snow still lies", 7 * u, w.surface(1)!!.h[20], 0.5f)
        assertTrue("near snow is gone", w.surface(8)!!.h.max() == 0f)
        var outwards = 0
        for (i in 0 until w.count) if ((w.px[i] - x) * w.pvx[i] > 0) outwards++
        assertTrue("$outwards of ${w.count}", outwards > w.count * 0.85f)
    }

    @Test fun fallingFlakesArePushedAsideAndComeBack() {
        val w = home(Matter.SNOW, flakes = 150, thick = 0f)
        for (i in 0 until 120) w.advance(dt)
        w.blast(540f, 1200f)
        for (i in 0 until 30) w.advance(dt)
        val near = (0 until w.count).count { hypot(w.px[it] - 540f, w.py[it] - 1200f) < 150 * u * 0.6f }
        assertTrue("near $near", near <= 3)
        for (i in 0 until 600) w.advance(dt)
        assertEquals(150, w.ambientCount)
    }

    @Test fun hugeAmountsAndVanishingObjectsAreFine() {
        val w = home(Matter.PETALS, flakes = 300, thick = 60f)
        w.blast(20f, 20f)
        for (i in 0 until 8) w.advance(dt)
        for (k in 1..13) w.removeSurface(k.toLong())
        w.blast(900f, 2000f)
        for (i in 0 until 200) { w.advance(dt); assertTrue(w.count <= w.capacity) }
        assertFalse(w.waving)
        for (i in 0 until w.count) assertTrue(w.px[i].isFinite() && w.py[i].isFinite())
    }
}
