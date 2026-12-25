package io.github.fkequkq.seasonfall

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Debug
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import io.github.fkequkq.seasonfall.physics.Contours
import io.github.fkequkq.seasonfall.physics.SnowWorld
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Self-drawn interface with real snow physics; needs no system permission. */
class SceneView(context: Context, private val motion: MotionInput) : View(context) {
    private val u = resources.displayMetrics.density
    val world = SnowWorld(u)
    private val renderer = SnowRenderer(u)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * u }
    private val cloud = Path()
    private val finger = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = u; color = Color.RED }

    var scrollMode = false
    var fastSnow = false
        set(v) { field = v; world.config.accumulationRate = if (v) 4f else 0.5f }
    var dark = true
        set(v) { field = v; renderer.lightBackground = !v; invalidate() }
    var debug: Boolean
        get() = renderer.debug
        set(v) { renderer.debug = v }
    var cardVisible = true
        set(v) {
            field = v
            if (width > 0) { if (v) placeCard() else world.removeSurface(CARD) }
        }

    private var running = false
    private var lastNs = 0L
    private var scroll = 0f
    private var fling = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var touching = false
    private var tracker: VelocityTracker? = null
    private val physicsMs = Samples(240)
    private val renderMs = Samples(240)
    private val frameMs = Samples(240)
    private var status = ""
    private var statusAt = 0f

    // Chat list, in content coordinates.
    private val bubbleW = floatArrayOf(210f, 150f, 250f, 120f, 230f, 180f, 260f, 140f, 200f, 240f, 130f, 220f)
    private val bubbleH = floatArrayOf(44f, 44f, 64f, 44f, 84f, 44f, 64f, 44f, 44f, 64f, 44f, 44f)
    private val gap = 22f
    private val bubbleDrop = Array(bubbleW.size) { Contours.roundRect(bubbleW[it] * u, 18 * u, cell) }
    private val cell get() = SnowWorld.CELL_DP * u
    private val iconDrop by lazy { Contours.roundRect(ICON * u, 15 * u, cell) }
    private val contentHeight = bubbleH.sum() + gap * bubbleH.size

    private val chatTop get() = height * 0.47f
    private val chatBottom get() = height * 0.83f
    private val cardX get() = 24 * u
    private val cardY get() = height * 0.285f
    private val cloudX get() = width - 150 * u
    private val cloudY get() = height * 0.31f
    private var pillX = 0f
    private var pillY = 0f

    fun resume() {
        val season = Settings(context).season
        if (renderer.season != season) { renderer.season = season; world.config.matter = season.matter; world.restart() }
        motion.onShake = world::clearAll; running = true; lastNs = 0; motion.start(); invalidate() }
    fun pause() { running = false; motion.stop() }
    fun simulateShake() = world.clearAll()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        world.resize(w.toFloat(), h.toFloat())
        for (i in 0 until 4) world.setSurface(ICONS + i, iconX(i), iconY, ICON * u, ICON * u, iconDrop, 1)
        world.setSurface(BACK, cardX + 60 * u, cardY - 26 * u, 110 * u, 80 * u, Contours.roundRect(110 * u, 12 * u, cell), 1)
        if (cardVisible) placeCard()
        val drop = Contours.sample(CLOUD_W * u, cell) { cloudDrop(it) }
        world.setSurface(CLOUD, cloudX, cloudY, CLOUD_W * u, 90 * u, drop, 1)
        cloud.rewind()
        cloud.moveTo(0f, 90 * u)
        for (i in drop.indices) cloud.lineTo((i + 0.5f) * CLOUD_W * u / drop.size, drop[i])
        cloud.lineTo(CLOUD_W * u, 90 * u); cloud.close()
        world.setSurface(INPUT, 16 * u, height * 0.86f, w - 32 * u, 46 * u, Contours.roundRect(w - 32 * u, 23 * u, cell), 3)
        updateMoving()
    }

    private val iconY get() = height * 0.17f
    private fun iconX(i: Int) = (width - 4 * ICON * u) / 5 * (i + 1) + i * ICON * u
    private fun placeCard() {
        world.setSurface(CARD, cardX, cardY, 120 * u, 86 * u, Contours.roundRect(120 * u, 14 * u, cell), 2)
    }
    private fun cloudDrop(x: Float): Float {
        val t = x / (CLOUD_W * u)
        return (90 - 62 * sin(PI.toFloat() * t) * (0.72f + 0.28f * abs(sin(t * 9f)))) * u
    }

    private fun updateMoving() {
        pillX = (width - 110 * u) * (0.5f + 0.42f * sin(world.time * 0.45f))
        pillY = height * 0.435f
        world.setSurface(PILL, pillX, pillY, 110 * u, 26 * u, Contours.roundRect(110 * u, 13 * u, cell), 1)
        var y = chatTop + gap * u - scroll
        for (i in bubbleW.indices) {
            val id = BUBBLES + i
            if (y > chatTop - 2 * u && y < chatBottom) {
                val exists = world.surface(id) != null
                val x = bubbleX(i)
                if (exists) world.moveSurface(id, x, y)
                else world.setSurface(id, x, y, bubbleW[i] * u, bubbleH[i] * u, bubbleDrop[i], 1)
            } else if (world.surface(id) != null) world.removeSurface(id, release = false)
            y += (bubbleH[i] + gap) * u
        }
    }

    private fun bubbleX(i: Int) = if (i % 3 == 1) width - bubbleW[i] * u - 16 * u else 16 * u

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0f else (now - lastNs) / 1e9f
        if (lastNs != 0L) frameMs.add(dt * 1000)
        lastNs = now
        if (!touching && fling != 0f) {
            scroll += fling * dt
            fling *= exp(-2.6f * dt)
            if (abs(fling) < 8 * u) fling = 0f
        }
        scroll = scroll.coerceIn(0f, maxOf(0f, contentHeight * u - (chatBottom - chatTop) + gap * u))
        updateMoving()
        motion.consume { x, y -> world.shake(x, y) }
        world.tilt = motion.tilt
        world.advance(dt)
        val t1 = System.nanoTime()
        drawInterface(c)
        val t2 = System.nanoTime()
        renderer.draw(c, world)
        val t3 = System.nanoTime()
        physicsMs.add((t1 - now) / 1e6f)
        renderMs.add((t3 - t2) / 1e6f)
        if (debug) drawStatus(c)
        if (running) postInvalidateOnAnimation()
    }

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
        paint.color = color
        c.drawRoundRect(x, y, x + w, y + h, r, r, paint)
    }

    private fun drawInterface(c: Canvas) {
        c.drawColor(if (dark) Color.rgb(24, 34, 48) else Color.WHITE)
        for (i in 0 until 4) box(c, iconX(i), iconY, ICON * u, ICON * u, 15 * u, ICON_COLORS[i])
        box(c, cardX + 60 * u, cardY - 26 * u, 110 * u, 80 * u, 12 * u, Color.rgb(196, 134, 74))
        if (cardVisible) box(c, cardX, cardY, 120 * u, 86 * u, 14 * u, Color.rgb(70, 122, 168))
        paint.color = if (dark) Color.rgb(92, 108, 128) else Color.rgb(170, 184, 200)
        c.save(); c.translate(cloudX, cloudY); c.drawPath(cloud, paint); c.restore()
        box(c, pillX, pillY, 110 * u, 26 * u, 13 * u, Color.rgb(150, 92, 120))
        c.save()
        c.clipRect(0f, chatTop, width.toFloat(), chatBottom)
        var y = chatTop + gap * u - scroll
        for (i in bubbleW.indices) {
            val mine = i % 3 == 1
            box(c, bubbleX(i), y, bubbleW[i] * u, bubbleH[i] * u, 18 * u,
                if (mine) Color.rgb(82, 160, 98) else if (dark) Color.rgb(58, 70, 88) else Color.rgb(232, 236, 241))
            label.color = if (mine || dark) Color.WHITE else Color.rgb(40, 48, 58)
            c.drawText("消息 ${i + 1}", bubbleX(i) + 16 * u, y + 27 * u, label)
            y += (bubbleH[i] + gap) * u
        }
        c.restore()
        box(c, 16 * u, height * 0.86f, width - 32 * u, 46 * u, 23 * u, if (dark) Color.rgb(44, 54, 70) else Color.rgb(222, 227, 234))
    }

    private fun drawStatus(c: Canvas) {
        if (world.time - statusAt > 0.5f) {
            statusAt = world.time
            val heap = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1048576
            status = String.format(Locale.US,
                "frame %.1f/%.1f ms  physics %.2f/%.2f  draw %.2f/%.2f (p50/p95)\nparticles %d  surfaces %d  heap %d MB  native %d MB\ntilt %.2f  shake peak %.1f",
                frameMs.percentile(.5f), frameMs.percentile(.95f), physicsMs.percentile(.5f), physicsMs.percentile(.95f),
                renderMs.percentile(.5f), renderMs.percentile(.95f), world.count, world.surfaces.size, heap,
                Debug.getNativeHeapAllocatedSize() / 1048576, motion.tilt, motion.peak)
        }
        label.color = Color.rgb(255, 90, 90)
        var y = height * 0.145f - 24 * u
        for (line in status.split('\n')) { c.drawText(line, 8 * u, y, label); y += 15 * u }
        if (touching && !scrollMode) c.drawCircle(lastX, lastY, world.config.sweepRadius * u, finger)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; fling = 0f
                lastX = e.x; lastY = e.y; lastT = e.eventTime
                tracker = VelocityTracker.obtain().also { it.addMovement(e) }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(e)
                // Batched samples keep the path of quick swipes accurate.
                for (k in 0 until e.historySize) moveTo(e.getHistoricalX(k), e.getHistoricalY(k), e.getHistoricalEventTime(k))
                moveTo(e.x, e.y, e.eventTime)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                world.endSweep()
                tracker?.let { it.computeCurrentVelocity(1000); if (scrollMode) fling = -it.yVelocity; it.recycle() }
                tracker = null
            }
        }
        return true
    }

    private fun moveTo(x: Float, y: Float, t: Long) {
        if (scrollMode) scroll -= y - lastY
        else world.sweep(lastX, lastY, x, y, (t - lastT).coerceAtLeast(1) / 1000f)
        lastX = x; lastY = y; lastT = t
    }

    private companion object {
        const val ICON = 60f
        const val CLOUD_W = 130f
        const val ICONS = 10L
        const val CARD = 20L
        const val BACK = 21L
        const val CLOUD = 22L
        const val PILL = 23L
        const val INPUT = 24L
        const val BUBBLES = 100L
        val ICON_COLORS = intArrayOf(Color.rgb(64, 132, 214), Color.rgb(222, 122, 62), Color.rgb(76, 158, 112), Color.rgb(146, 104, 184))
    }
}
