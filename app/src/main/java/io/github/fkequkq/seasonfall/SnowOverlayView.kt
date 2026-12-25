package io.github.fkequkq.seasonfall

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.View
import io.github.fkequkq.seasonfall.physics.ObjectTracker
import io.github.fkequkq.seasonfall.physics.SnowWorld
import io.github.fkequkq.seasonfall.physics.UiBox

/** The system-wide snow layer. It never receives touches. */
@SuppressLint("ViewConstructor")
class SnowOverlayView(context: Context, val motion: MotionInput) : View(context), Choreographer.FrameCallback {
    private val u = resources.displayMetrics.density
    val world = SnowWorld(u)
    val tracker = ObjectTracker(world)
    val renderer = SnowRenderer(u)
    val broom = Broom(u, world).also { it.onGrab = ::wake; it.onOpen = { onBroomRest() } }
    /** Called when the touch area of the broom has changed. */
    var onBroomRest: () -> Unit = {}
    private var broomMoved = true
    init { motion.onShake = { world.clearAll(); wake() } }
    private val loc = IntArray(2)
    private var lastNs = 0L
    private val tracing = android.util.Log.isLoggable("SnowTrace", android.util.Log.DEBUG)
    private var scheduled = false
    /** Full display rate while something scrolls. */
    var fullRate = false
        set(v) { if (field != v) { field = v; if (v) wake() } }
    /** Keeps about 60 FPS even when only flakes are falling. */
    var smooth = false

    var running = false
        set(v) {
            if (field == v) return
            field = v
            lastNs = 0
            if (v) { motion.start(); schedule(); invalidate() } else { motion.stop(); broom.rest(); invalidate() }
        }

    fun setSeason(s: Season) {
        renderer.season = s
        broom.fan = s == Season.SUMMER
        broomMoved = true
        world.restart()
        wake()
    }

    private fun schedule() {
        if (scheduled) return
        scheduled = true
        val c = Choreographer.getInstance()
        // Waiting before the callback, instead of skipping frames, lets the CPU sleep in between.
        // Each delay ends a little before the display refresh that should show the frame.
        when {
            fullRate || broom.active -> c.postFrameCallback(this)
            smooth || !broom.resting || world.isLively() -> c.postFrameCallbackDelayed(this, 10)
            else -> c.postFrameCallbackDelayed(this, 27)
        }
    }

    /** Skips the rest of a long wait because something started to move. */
    fun wake() {
        if (!running) return
        Choreographer.getInstance().removeFrameCallback(this)
        scheduled = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(now: Long) {
        scheduled = false
        if (!running) return
        if (lastNs == 0L) { lastNs = now; schedule(); return }
        val dt = (now - lastNs) / 1e9f
        lastNs = now
        Stats.frameMs.add(dt * 1000)
        val t = System.nanoTime()
        motion.consume { x, y -> world.shake(x, y) }
        world.tilt = motion.tilt
        tracker.frame(dt)
        world.advance(dt)
        if (tracing && fullRate) tracker.tracks.filter { it.box.scrollers.isNotEmpty() }.take(3).let { some ->
            android.util.Log.d("SnowTrace", "${android.os.SystemClock.uptimeMillis()} frame " + some.joinToString { "#${it.id} ${it.x.toInt()},${it.y.toInt()}" })
        }
        broom.frame(dt)
        if (!broom.resting) broomMoved = true
        else if (broomMoved) { broomMoved = false; onBroomRest() }
        Stats.reasons[if (fullRate || broom.active) 5 else if (!broom.resting) 6 else world.motionReason()]++
        Stats.physicsMs.add((System.nanoTime() - t) / 1e6f)
        invalidate()
        schedule()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        tracker.clear()
        world.resize(w.toFloat(), h.toFloat())
        broom.place(w.toFloat(), h.toFloat())
        broomMoved = true
    }

    /** Boxes arrive in screen coordinates. */
    fun show(boxes: List<UiBox>, scene: String) {
        getLocationOnScreen(loc)
        val local = if (loc[0] == 0 && loc[1] == 0) boxes
            else boxes.map { UiBox(it.left - loc[0], it.top - loc[1], it.width, it.height, it.radius, it.z, it.scrollers, it.certain) }
        tracker.update(local, scene)
    }

    override fun onDraw(c: Canvas) {
        if (!running) return
        val t = System.nanoTime()
        renderer.draw(c, world)
        broom.draw(c)
        Stats.drawMs.add((System.nanoTime() - t) / 1e6f)
    }

    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
}
