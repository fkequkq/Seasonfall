package io.github.fkequkq.seasonfall.physics

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectTrackerTest {
    private val u = 2f
    private val dt = 1f / 60
    private val world = SnowWorld(u, SnowConfig().apply { flakeCount = 0 }).apply { resize(800f, 1600f) }
    private val tracker = ObjectTracker(world)
    private val area = intArrayOf(7)

    private fun box(x: Float, y: Float, w: Float = 100f, h: Float = 100f, s: IntArray = area) = UiBox(x, y, w, h, 10f, 1, s)
    private fun ids() = tracker.tracks.associate { it.id to it.box }
    private fun run(n: Int) = repeat(n) { tracker.frame(dt); world.advance(dt) }
    private fun rows(offset: Float) = (0 until 8).map { box(50f, 200f + it * 150f + offset, 500f, 120f) }

    @Test fun identitySurvivesRescanAndJitter() {
        tracker.update(listOf(box(100f, 300f), box(300f, 300f)), "home")
        val before = tracker.tracks.map { it.id }
        run(3)
        tracker.update(listOf(box(301f, 299f), box(101f, 301f)), "home")
        run(5)
        assertEquals(before, tracker.tracks.map { it.id })
        assertEquals("no jitter", 100f, tracker.tracks[0].x, 0f)
    }

    @Test fun lookalikeRowsKeepTheirIdentityWhileScrolling() {
        tracker.update(rows(0f), "list")
        val before = ids()
        tracker.update(rows(-60f), "list")
        for ((id, b) in ids()) assertEquals(before.getValue(id).top - 60f, b.top, 0.01f)
    }

    @Test fun snowTravelsWithMeasuredScroll() {
        tracker.update(listOf(box(100f, 900f), box(500f, 900f, s = UiBox.NO_SCROLLERS)), "list")
        val moving = tracker.tracks[0]
        val fixed = tracker.tracks[1]
        world.surface(moving.id)!!.h.fill(3f * u)
        val mass = world.surface(moving.id)!!.mass()
        var y = 900f
        var worst = 0f
        for (i in 0 until 60) {
            // The object moves 8 px per frame; the measurement is one frame old.
            y -= 8f
            if (i > 0) tracker.shift(7, 0f, -8f, dt)
            run(1)
            if (i > 10) worst = maxOf(worst, abs(moving.y - y))
        }
        assertTrue("lag $worst", worst < 16f)
        tracker.shift(7, 0f, -8f, dt)
        // The follower keeps reading for a while and sees that the list has stopped.
        repeat(12) { tracker.shift(7, 0f, 0f, dt); run(1) }
        run(20)
        assertEquals(y, moving.y, 0.5f)
        assertEquals(900f, fixed.y, 0f)
        assertEquals(mass, world.surface(moving.id)!!.mass(), mass * 0.1f)
    }

    @Test fun turningAPageDropsItsSnowOntoTheNewPage() {
        val page = { y: Float -> (0 until 4).map { box(50f + 150f * it, y) } }
        tracker.update(page(300f), "home")
        for (t in tracker.tracks) world.surface(t.id)!!.h.fill(3f * u)
        val before = tracker.tracks.sumOf { world.surface(it.id)!!.mass().toDouble() }.toFloat()
        tracker.offset(7, 30f, 0f, 0.05f); run(3)
        assertEquals("a nudge keeps the snow", 4, tracker.tracks.size)
        for (i in 1..8) { tracker.offset(7, 30f + 90f * i, 0f, 0.05f); run(3) }
        assertEquals(0, tracker.tracks.size)
        assertEquals("all of it falls", before, world.fragmentMass(), before * 0.05f)
        for (i in 0 until world.count) if (world.fragment[i]) assertTrue("straight down", abs(world.pvx[i]) < 40 * u)
        tracker.update(page(1000f), "home")
        assertEquals("new icons start bare", 0f, tracker.tracks.sumOf { world.surface(it.id)!!.mass().toDouble() }.toFloat(), 0f)
        run(60 * 6)
        val caught = tracker.tracks.sumOf { world.surface(it.id)!!.mass().toDouble() }.toFloat()
        assertTrue("caught $caught of $before", caught > before * 0.3f)
    }

    @Test fun repeatedAndMissingReadingsNeverAddUp() {
        tracker.update(listOf(box(100f, 900f)), "list")
        val t = tracker.tracks[0]
        var last = t.y
        var backwards = 0f
        for (i in 1..60) {
            val y = -8f * i
            // An event reports the same movement again now and then; some readings are missing.
            if (i % 7 == 0) tracker.shift(7, 0f, -8f, dt)
            if (i % 5 != 0) tracker.offset(7, 0f, y, dt)
            run(1)
            backwards = maxOf(backwards, t.y - last); last = t.y
        }
        repeat(20) { tracker.offset(7, 0f, -480f, dt); run(1) }
        assertEquals(420f, t.y, 0.5f)
        assertTrue("jumped back $backwards", backwards < 4f)
    }

    @Test fun snowNeverSpringsBackWhenReadingsStop() {
        tracker.update(listOf(box(100f, 1400f)), "list")
        val t = tracker.tracks[0]
        for (i in 1..12) { tracker.offset(7, 0f, -60f * i, dt); run(1) }
        var last = t.y
        repeat(40) {
            run(1)
            assertTrue("back from $last to ${t.y}", t.y <= last + 0.5f)
            last = t.y
        }
        tracker.offset(7, 0f, -800f, dt)
        tracker.left(7)
        assertEquals(0, tracker.tracks.size)
    }

    @Test fun oneMissedScanIsForgivenThenSnowFalls() {
        tracker.update(listOf(box(100f, 300f)), "home")
        val id = tracker.tracks[0].id
        world.surface(id)!!.h.fill(8f * u)
        tracker.update(emptyList(), "home")
        assertEquals(1, tracker.tracks.size)
        tracker.update(emptyList(), "home")
        assertEquals(0, tracker.tracks.size)
        assertTrue(world.fragmentMass() > 0)
    }

    @Test fun switchingAppsReleasesSnowImmediately() {
        tracker.update(listOf(box(100f, 300f)), "home")
        val old = tracker.tracks[0].id
        world.surface(old)!!.h.fill(8f * u)
        tracker.update(listOf(box(400f, 700f)), "chat")
        assertEquals(1, tracker.tracks.size)
        assertNotEquals(old, tracker.tracks[0].id)
        assertTrue(world.fragmentMass() > 0)
    }

    @Test fun rowsScrolledOffScreenVanishWithoutDebris() {
        tracker.update(listOf(box(100f, 10f)), "list")
        world.surface(tracker.tracks[0].id)!!.h.fill(4f * u)
        repeat(4) { tracker.shift(7, 0f, -10f, dt); run(1) }
        val falling = world.fragmentMass()
        tracker.update(emptyList(), "list"); tracker.update(emptyList(), "list")
        assertEquals(0, tracker.tracks.size)
        assertEquals(falling, world.fragmentMass(), 0.01f)
    }
}
