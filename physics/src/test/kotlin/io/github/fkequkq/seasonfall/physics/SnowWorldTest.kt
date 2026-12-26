package io.github.fkequkq.seasonfall.physics

import kotlin.math.abs
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnowWorldTest {
    private val u = 2f
    private val dt = 1f / 60

    private fun world(flakes: Int = 0, seed: Long = 7) =
        SnowWorld(u, SnowConfig().apply { flakeCount = flakes; wind = 0f }, seed = seed).apply { resize(800f, 1600f) }

    private fun SnowWorld.box(id: Long, x: Float, y: Float, w: Float = 200f, z: Int = 1, hgt: Float = 100f) =
        setSurface(id, x, y, w, hgt, Contours.flat(w, SnowWorld.CELL_DP * u), z)

    private fun SnowWorld.run(seconds: Float, each: (Int) -> Unit = {}) {
        for (i in 0 until (seconds / dt).toInt()) { each(i); advance(dt) }
    }
    private fun SnowSurface.fill(v: Float) = h.fill(v)

    @Test fun flakesAccumulateThroughCollisions() {
        val w = world(300)
        val s = w.box(1, 300f, 800f)
        assertEquals(0f, s.mass(), 0f)
        w.run(20f)
        val early = s.mass()
        w.run(40f)
        assertTrue("early=$early later=${s.mass()}", early > 0 && s.mass() > early * 1.5f)
        assertTrue("floor bank", w.surface(SnowWorld.FLOOR_ID)!!.mass() > 0)
        assertTrue("profile must not be uniform", s.h.max() - s.h.min() > 0.5f * u)
    }

    @Test fun knowsWhereSnowWouldSpoilAPicture() {
        val w = world()
        val s = w.box(1, 300f, 800f)
        assertTrue("bare", !w.covers(300f, 790f, 500f, 850f))
        s.fill(4f * u)
        assertTrue(w.covers(300f, 790f, 500f, 850f))
        assertTrue("beside it", !w.covers(520f, 790f, 700f, 850f))
        assertTrue("far below it", !w.covers(300f, 850f, 500f, 900f))
    }

    @Test fun disabledAccumulationLeavesSurfacesBare() {
        val w = world(300); w.config.accumulate = false
        w.box(1, 300f, 400f); w.run(20f)
        assertEquals(0f, w.settledMass(), 0f)
    }

    @Test fun thicknessStaysBounded() {
        val w = world(500); w.config.accumulationRate = 8f
        val s = w.box(1, 200f, 800f, 400f)
        w.run(90f)
        val limit = w.config.maxThickness * u * 1.6f
        assertTrue("max=${s.h.max()} limit=$limit", s.h.max() in limit * 0.3f..limit)
    }

    @Test fun steepPileSlidesToReposeAndKeepsMass() {
        val w = world()
        val s = w.box(1, 200f, 800f, 400f)
        s.h[s.columns / 2] = 25f * u
        val before = s.mass()
        w.run(10f)
        assertEquals(before, w.settledMass() + w.fragmentMass() + w.compacted, before * 0.01f)
        for (i in 0 until s.columns - 1)
            assertTrue("slope at $i", abs(s.h[i] - s.h[i + 1]) <= SnowWorld.STATIC_REPOSE * s.cell * 1.02f)
    }

    @Test fun overflowFallsOntoLowerObject() {
        val w = world()
        val top = w.box(1, 300f, 600f, 100f)
        val low = w.box(2, 200f, 900f, 300f)
        top.fill(14f * u)
        w.run(14f)
        assertTrue("lower=${low.mass()}", low.mass() > 50 * u * u)
    }

    @Test fun removedSupportReleasesAllSnow() {
        val w = world()
        val s = w.box(1, 300f, 600f); s.fill(8f * u)
        val before = s.mass()
        w.removeSurface(1)
        assertEquals(before, w.fragmentMass(), before * 0.01f)
        w.run(3f)
        w.run(12f)
        assertEquals(0f, w.fragmentMass(), 0f)
        assertEquals(before, w.surface(SnowWorld.FLOOR_ID)!!.mass() + w.compacted, before * 0.02f)
    }

    @Test fun fastStrokeLeavesNoGapsAndDropsSnowOverTheEdge() {
        val w = world()
        val s = w.box(1, 100f, 800f, 600f); s.fill(8f * u)
        val before = s.mass()
        // One huge touch step across the whole object.
        w.sweep(80f, 795f, 720f, 795f, 0.016f)
        w.endSweep()
        assertTrue("left=${s.h.max()}", s.h.max() < 0.5f)
        assertEquals(before, w.settledMass() + w.fragmentMass(), before * 0.01f)
        for (i in 0 until w.count) {
            assertTrue("falls beside the edge", w.px[i] in 700f..700f + 40 * u)
            assertTrue("never thrown", w.pvy[i] >= 0f && w.pvx[i] < 40 * u)
        }
    }

    @Test fun fastStrokeHeapsSnowUpWithoutThrowingIt() {
        val w = world()
        val s = w.box(1, 100f, 800f, 600f); s.fill(4f * u)
        val before = s.mass()
        var x = 120f
        // About 1500 dp/s, ending in the middle of the object.
        while (x < 380f) { w.sweep(x, 795f, x + 12f, 795f, 0.004f); w.advance(0.004f); x += 12f }
        w.endSweep()
        assertEquals("nothing in the air", 0, w.count)
        assertEquals(before, s.mass(), before * 0.01f)
        val peak = s.h.indices.maxBy { s.h[it] }
        assertTrue("heap ${s.h[peak]}", s.h[peak] > 7f * u)
        assertTrue("ahead of the broom", s.x + peak * s.cell > x)
        val swept = ((250f - s.x) / s.cell).toInt()
        assertTrue("clean behind", s.h[swept] < 1f * u)
    }

    @Test fun slowSwipePushesInsteadOfThrowing() {
        val w = world()
        val s = w.box(1, 100f, 800f, 600f); s.fill(6f * u)
        val before = s.mass()
        var x = 250f
        repeat(60) { w.sweep(x, 795f, x + 1.5f, 795f, dt); w.advance(dt); x += 1.5f }
        assertTrue("on object ${s.mass()} of $before", s.mass() > before * 0.85f)
        fun at(px: Float) = s.h[((px - s.x) / s.cell).toInt()]
        assertTrue("cleared ${at(290f)} pile ${at(x + 50f)}", at(290f) < 4f * u && at(x + 50f) > 7f * u)
    }

    @Test fun sweptSurfaceGrowsBack() {
        val w = world(400); w.config.accumulationRate = 2f
        val s = w.box(1, 300f, 800f); s.fill(8f * u)
        w.sweep(280f, 795f, 520f, 795f, 0.03f)
        val cleared = s.mass()
        w.run(25f)
        assertTrue("cleared=$cleared now=${s.mass()}", s.mass() > cleared + 100 * u * u)
    }

    @Test fun snowFollowsSmoothMotion() {
        val w = world()
        val s = w.box(1, 300f, 800f); s.fill(3f * u)
        w.run(1f)
        val before = s.mass()
        w.run(2f) { w.moveSurface(1, 300f, 800f - it * 2f) }
        assertEquals(before, s.mass(), before * 0.05f)
        assertEquals(s.targetY, s.y, 0.01f)
        assertEquals(s.y + s.drop[5] - s.h[5], s.topAt(5), 0f)
    }

    @Test fun violentObjectMotionShedsSnow() {
        val w = world()
        val s = w.box(1, 300f, 800f); s.fill(8f * u)
        w.run(1f)
        val before = s.mass()
        w.run(1f) { w.moveSurface(1, if (it / 5 % 2 == 0) 300f else 500f, 800f) }
        assertTrue("before=$before after=${s.mass()}", s.mass() < before * 0.8f)
    }

    @Test fun heapsAreRoundAtAnySpeed() {
        for (step in floatArrayOf(6f, 30f, 90f, 210f)) for (floor in listOf(false, true)) {
            val w = world()
            val s = if (floor) w.surface(SnowWorld.FLOOR_ID)!! else w.box(1, 0f, 800f, 800f)
            val y = s.y - 5f
            s.fill(4f * u)
            var x = 60f
            while (x < 420f) { w.sweep(x, y, x + step, y, dt); w.advance(dt); x += step }
            w.endSweep()
            val shape = s.h.copyOf()
            val high = SnowConfig().maxThickness * 1.1f * u
            w.run(10f)
            // Away from the ends, where snow may drop off, nothing spreads; only high parts sink a little.
            for (i in 30 until s.columns - 12) {
                val name = "step=$step floor=$floor column $i ${shape[i] / u} -> ${s.h[i] / u}"
                assertTrue(name, s.h[i] <= shape[i] + 0.3f * u)
                assertTrue(name, s.h[i] >= min(shape[i], high) - 0.3f * u && s.h[i] >= shape[i] * 0.85f - 0.3f * u)
            }
            val peak = s.h.indices.maxBy { s.h[it] }
            val name = "step=$step floor=$floor peak=${s.h[peak] / u}dp"
            assertTrue(name, s.h[peak] in 7f * u..34f * u)
            // The first columns are the cut edge of snow that was not swept; at the last ones snow drops off.
            for (i in 30 until s.columns - 4)
                assertTrue("$name slope at $i", abs(s.h[i] - s.h[i + 1]) <= 0.95f * s.cell)
            // Round top: 10 dp to either side the heap is still nearly as high.
            val d = (10 * u / s.cell).toInt()
            for (i in intArrayOf(peak - d, peak + d)) if (i in s.h.indices)
                assertTrue("$name shoulder ${s.h[i] / u}", s.h[i] > s.h[peak] * 0.7f)
        }
    }

    private fun petals(seed: Long = 1) = world(seed = seed).also { it.config.matter = Matter.PETALS; it.restart() }

    @Test fun petalsFallSlowlySwingAndSettle() {
        val w = petals(); w.config.accumulationRate = 1f; w.config.flakeCount = 130
        val s = w.box(1, 0f, 800f, 800f)
        w.run(30f)
        assertTrue("settled ${s.mass()}", s.mass() > 100 * u * u)
        assertTrue(w.ambientCount in 50..60)
        var left = false; var right = false; var sum = 0f; var k = 0
        for (i in 0 until w.count) if (!w.fragment[i]) { sum += w.pvy[i]; k++; if (w.pvx[i] < 0) left = true else right = true }
        assertTrue("speed ${sum / k / u}", sum / k / u in 30f..80f)
        assertTrue(left && right)
    }

    @Test fun petalsComeOffOneByOneAndNothingIsLost() {
        val w = petals()
        val s = w.box(1, 200f, 400f, 400f); s.fill(6f * u)
        val before = s.mass()
        w.removeSurface(1)
        val pieces = (0 until w.count).filter { w.fragment[it] }
        assertTrue("${pieces.size}", pieces.size >= before / (60 * u * u))
        assertTrue(pieces.none { w.isClod(it) })
        assertEquals(before, w.fragmentMass(), before * 0.01f)
        w.run(20f)
        assertEquals(0f, w.fragmentMass(), 0f)
        assertEquals(before, w.surface(SnowWorld.FLOOR_ID)!!.mass() + w.compacted, before * 0.05f)
    }

    @Test fun leavesAndPetalsAreClearedAsFastAsSnow() = listOf(Matter.PETALS, Matter.LEAVES).forEach { matter ->
        val w = petals(); w.config.matter = matter; w.restart()
        for (k in 0 until 6) w.box(k + 1L, (k % 3) * 260f, 200f + k / 3 * 320f, 220f).fill(8f * u)
        w.surface(SnowWorld.FLOOR_ID)!!.fill(12f * u)
        w.clearAll(); w.run(3.7f)
        assertEquals(0f, w.fragmentMass(), 0f)
    }

    @Test fun highHeapsSinkSlowly() {
        val w = world()
        val s = w.box(1, 0f, 800f, 800f); s.fill(8f * u)
        var x = 60f
        while (x < 380f) { w.sweep(x, 795f, x + 10f, 795f, dt); w.advance(dt); x += 10f }
        w.endSweep()
        val start = s.h.max()
        w.run(5f)
        val soon = s.h.max()
        w.run(90f)
        val later = s.h.max()
        val name = "${start / u} -> ${soon / u} -> ${later / u}"
        assertTrue(name, soon > start * 0.9f)
        assertTrue(name, later < start * 0.8f && later >= 14f * u)
    }

    @Test fun onlyVisibleMotionCountsAsLively() {
        val w = world()
        val s = w.box(1, 100f, 800f, 600f)
        w.run(3f)
        assertTrue("quiet snowfall", !w.isLively())
        s.fill(8f * u)
        var x = 100f
        while (x < 760f) { w.sweep(x, 795f, x + 6f, 795f, 0.004f); x += 6f }
        w.endSweep()
        assertTrue("falling clods", w.isLively())
        w.run(8f)
        assertTrue("calm again", !w.isLively())
    }

    @Test fun accumulationDoesNotDependOnTheFrameRate() {
        val mass = floatArrayOf(1f / 60, 1f / 30).map { step ->
            val w = world()
            val s = w.box(1, 100f, 800f, 600f)
            repeat((40 / step).toInt()) { w.advance(step) }
            s.mass()
        }
        assertTrue("mass=$mass", mass[1] in mass[0] * 0.8f..mass[0] * 1.25f)
    }

    @Test fun snowPushedOverAnEdgeFallsAsAFewWholeClods() {
        val w = world()
        val s = w.box(1, 100f, 800f, 600f); s.fill(8f * u)
        val before = s.mass()
        // Many small touch samples, as a real finger delivers them.
        var x = 100f
        while (x < 760f) { w.sweep(x, 795f, x + 6f, 795f, 0.004f); x += 6f }
        w.endSweep()
        assertEquals(0f, w.carriedMass(), 0.01f)
        assertEquals(before, w.settledMass() + w.fragmentMass(), before * 0.01f)
        assertTrue("clods=${w.count}", w.count in 5..60)
        val big = (0 until w.count).count { w.isClod(it) }
        assertTrue("big=$big of ${w.count}", big >= w.count * 0.8)
    }

    @Test fun clodsBurstIntoCrumbsAndSettle() {
        val w = world()
        w.box(1, 380f, 1200f, 24f).fill(8f * u)
        val before = w.settledMass()
        w.removeSurface(1)
        val clods = w.count
        assertTrue((0 until clods).any { w.isClod(it) })
        var most = 0
        w.run(12f) { most = maxOf(most, w.count) }
        assertTrue("clods=$clods crumbs=$most", most >= clods + 2)
        assertEquals(0, w.count)
        val floor = w.surface(SnowWorld.FLOOR_ID)!!
        assertEquals(before, floor.mass() + w.compacted, before * 0.02f)
        val spread = floor.h.indexOfLast { it > 0.05f } - floor.h.indexOfFirst { it > 0.05f }
        assertTrue("spread=$spread", spread * floor.cell in 20 * u..110 * u)
    }

    @Test fun clearingEmptiesTheWholeScreen() {
        val w = world()
        for (k in 0 until 12) w.box(k + 1L, (k % 3) * 260f, 200f + k / 3 * 320f, 220f).fill(8f * u)
        val floor = w.surface(SnowWorld.FLOOR_ID)!!; floor.fill(20f * u)
        w.run(0.5f)
        w.clearAll()
        w.run(1.7f)
        assertEquals("nothing lands again", 0f, w.settledMass(), 1f)
        w.run(2f)
        assertEquals("everything has left the screen", 0f, w.fragmentMass(), 0f)
        assertTrue("snow settles again", w.config.accumulate)
    }

    @Test fun floorSnowCanBeSweptOutOfTheScreen() {
        for (right in listOf(true, false)) {
            val w = world()
            val floor = w.surface(SnowWorld.FLOOR_ID)!!; floor.fill(12f * u)
            // The broom's head cannot get closer than a few dp to the side of the screen.
            var k = 0f
            while (k <= 780f) {
                val a = if (right) k + 10f else 790f - k
                w.sweep(a, 1595f, if (right) a + 10f else a - 10f, 1595f, dt); w.advance(dt); k += 10f
            }
            w.endSweep(); w.run(1f)
            assertTrue("right=$right left over ${floor.mass()}", floor.mass() < 800f * 12f * u * 0.03f)
        }
    }

    @Test fun ordinaryTiltHoldsAndSteepTiltBreaksLumpsOff() {
        fun after(tilt: Float): Float {
            val w = world()
            val s = w.box(1, 300f, 800f, 300f); s.fill(4f * u)
            w.run(1f)
            val before = s.mass()
            w.tilt = tilt
            w.run(4f)
            return s.mass() / before
        }
        assertEquals("30 degrees", 1f, after(0.5f), 1e-4f)
        assertTrue("60 degrees ${after(0.87f)}", after(0.87f) < 0.6f)
    }

    @Test fun settledSnowDoesNotCreep() {
        val w = world()
        val s = w.box(1, 200f, 800f, 400f)
        // A bump that is steeper than flat but within the static limit must keep its exact shape.
        for (i in s.h.indices) s.h[i] = if (i in 30..45) 6f * u else 4f * u + (i % 3) * 0.5f * u
        s.h[29] = 5f * u; s.h[46] = 5f * u
        w.run(1f)
        val shape = s.h.copyOf()
        w.run(30f)
        for (i in shape.indices) assertEquals(shape[i], s.h[i], 1e-4f)
    }

    @Test fun hiddenLedgesHoldNoSnow() {
        val w = world(400); w.config.accumulationRate = 4f
        val back = w.box(1, 200f, 800f, 300f, z = 1)
        w.box(2, 300f, 700f, 100f, z = 2, hgt = 300f)
        w.run(20f)
        val hidden = ((350f - 200f) / back.cell).toInt()
        assertEquals(0f, back.h[hidden], 0f)
        assertTrue(back.h[5] > 0f)
    }

    @Test fun fastParticlesDoNotTunnel() {
        val w = world()
        w.config.speedScale = 60f
        w.config.flakeCount = 300
        w.setSurface(1, 0f, 800f, 800f, 4f, Contours.flat(800f, 5f), 1)
        w.config.turbulence = 0f
        // Flakes of the initial fill that start below the ledge may reach the floor first.
        w.run(2f)
        val floor = w.surface(SnowWorld.FLOOR_ID)!!.mass()
        w.run(10f)
        assertEquals(floor, w.surface(SnowWorld.FLOOR_ID)!!.mass(), 0.01f)
        assertTrue(w.surface(1)!!.mass() > 0)
    }

    @Test fun resizingAnObjectConservesSnow() {
        val w = world()
        val s = w.box(1, 300f, 800f); s.fill(5f * u)
        val before = s.mass()
        w.box(1, 300f, 800f, 260f)
        assertEquals(before, s.mass(), before * 0.001f)
    }

    @Test fun longMixedRunStaysFiniteAndBounded() {
        val w = world(400); w.config.accumulationRate = 5f
        for (k in 0 until 20) w.box(k + 1L, (k % 5) * 160f, 200f + k / 5 * 300f, 130f)
        w.run(60f) {
            w.moveSurface(3, 320f + (it % 100) * 4f, 200f)
            if (it % 7 == 0) w.sweep((it * 37 % 800).toFloat(), (it * 53 % 1600).toFloat(), (it * 91 % 800).toFloat(), 700f, 0.01f)
            if (it % 300 < 30) w.shake(20f, 15f)
            if (it % 900 == 0) w.clearAll()
            w.tilt = if (it % 500 < 250) 0.5f else -0.5f
        }
        assertTrue(w.count <= w.capacity)
        for (i in 0 until w.count) assertTrue(w.px[i].isFinite() && w.py[i].isFinite() && w.radius[i].isFinite())
        for (s in w.surfaces) for (v in s.h) assertTrue("h=$v", v.isFinite() && v >= 0f && v < 200 * u)
    }

    @Test fun roundedContourIsHighestInTheMiddle() {
        val c = Contours.roundRect(100f, 25f, 5f)
        assertEquals(20, c.size)
        assertEquals(0f, c[10], 0f)
        assertTrue(c[0] > c[1] && c[1] > c[2])
        assertEquals(c[0], c[19], 0.001f)
    }
}
