package io.github.fkequkq.seasonfall.physics

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirefliesTest {
    private val u = 2f
    private val dt = 1f / 30

    private fun world() = SnowWorld(u, SnowConfig().apply { matter = Matter.FIREFLIES; flakeCount = 320 }).apply {
        resize(800f, 1600f)
        for (k in 0 until 12) box(k + 1L, 40f + (k % 3) * 250f, 250f + k / 3 * 320f)
    }
    private fun SnowWorld.box(id: Long, x: Float, y: Float) =
        setSurface(id, x, y, 200f, 100f, Contours.roundRect(200f, 30f, SnowWorld.CELL_DP * u), 1)
    private fun SnowWorld.run(seconds: Float, each: (Int) -> Unit = {}) {
        for (i in 0 until (seconds / dt).toInt()) { each(i); advance(dt) }
    }
    private fun SnowWorld.resting() = (0 until flies.count).filter { flies.state[it] == Fireflies.REST }
    private fun SnowWorld.present() = (0 until flies.count).filter { flies.visible(it) }

    @Test fun theyFlyInAndSettleOnEdges() {
        val w = world()
        w.run(40f)
        assertEquals(14, w.flies.count)
        assertEquals("no flakes", 0, w.count)
        val r = w.resting()
        assertTrue("resting ${r.size}", r.size >= 3)
        for (i in r) assertTrue(w.surfaces.any { s ->
            val c = ((w.flies.x[i] - s.x) / s.cell).toInt()
            c in 0 until s.columns && abs(s.y + s.drop[c] - w.flies.y[i]) < 4 * u
        })
        for (i in r) for (k in r) if (i < k) assertTrue(hypot(w.flies.x[i] - w.flies.x[k], w.flies.y[i] - w.flies.y[k]) > 8 * u)
    }

    @Test fun flightIsCalmAndWithoutJumps() {
        val w = world(); w.run(3f)
        val x = w.flies.x.copyOf(); val y = w.flies.y.copyOf(); val s = w.flies.state.copyOf()
        w.run(40f) {
            for (i in 0 until w.flies.count) {
                if (s[i] != Fireflies.AWAY && w.flies.state[i] != Fireflies.AWAY)
                    assertTrue(hypot(w.flies.x[i] - x[i], w.flies.y[i] - y[i]) < 160 * u * dt)
                x[i] = w.flies.x[i]; y[i] = w.flies.y[i]; s[i] = w.flies.state[i]
            }
        }
    }

    @Test fun aSweepScaresOnlyThoseNearby() {
        val w = world(); w.run(40f)
        val i = w.resting().first()
        val far = w.resting().filter { hypot(w.flies.x[it] - w.flies.x[i], w.flies.y[it] - w.flies.y[i]) > 110 * u }
        val x = w.flies.x[i]; val y = w.flies.y[i]
        w.sweep(x - 20 * u, y, x - 10 * u, y, dt)
        assertEquals(Fireflies.FLEE, w.flies.state[i])
        assertTrue(w.isLively())
        for (k in far) assertEquals(Fireflies.REST, w.flies.state[k])
        w.run(0.5f)
        assertTrue(!w.flies.visible(i) || hypot(w.flies.x[i] - x, w.flies.y[i] - y) > 60 * u)
    }

    @Test fun shakingEmptiesTheScreenAndTheyReturn() {
        val w = world(); w.run(20f)
        val before = w.present()
        assertTrue(before.size > 8)
        w.clearAll(); w.run(2.6f)
        assertEquals(0, w.present().size)
        w.run(14f)
        assertTrue(w.present().size > 8)
    }

    @Test fun theyLeaveWhenTheirPlaceDisappearsOrRushesAway() {
        val w = world(); w.run(40f)
        assertTrue(w.resting().isNotEmpty())
        for (k in 1..12) w.removeSurface(k.toLong())
        w.run(0.1f)
        assertTrue(w.resting().all { abs(w.flies.y[it] - 1600f) < 1f })
        val v = world(); v.run(40f)
        v.run(0.4f) { n -> for (s in v.surfaces) if (!s.walls) v.moveSurface(s.id, s.x, s.y - 40 * u * 1f + n * 0f) }
        assertTrue(v.resting().all { abs(v.flies.y[it] - 1600f) < 1f })
    }

    @Test fun theyRideAlongWithSlowMovement() {
        val w = world(); w.run(40f)
        val i = w.resting().first { w.flies.y[it] in 500f..1300f }
        val y = w.flies.y[i]
        for (n in 0 until 15) { for (s in w.surfaces) if (!s.walls) w.moveSurface(s.id, s.x, s.y - 4f); w.advance(dt) }
        if (w.flies.state[i] == Fireflies.REST) assertEquals(y - 60f, w.flies.y[i], 6f)
        else assertFalse("stays unless its rest was over", w.flies.state[i] == Fireflies.FLEE)
    }

    @Test fun theShockWaveBlowsAllAway() {
        // Different moments, so some are always on their way towards the centre.
        for (seconds in 20..60 step 2) {
            val w = world(); w.run(seconds.toFloat())
            val here = w.present()
            w.blast(540f, 1000f); w.run(2f)
            assertEquals("after $seconds s", emptyList<Int>(), w.present().filter { it in here })
        }
    }
}
