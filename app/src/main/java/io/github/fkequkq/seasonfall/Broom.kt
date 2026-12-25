package io.github.fkequkq.seasonfall

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.fkequkq.seasonfall.physics.Cleaner
import io.github.fkequkq.seasonfall.physics.SnowWorld
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * A small broom, in summer a round fan. A tap lets it tidy up by itself; while it does, a finger anywhere on the
 * screen takes over and leads it directly. It can also be dragged. The snow layer draws it, so it moves in step
 * with the snow; [Handle] is a separate window that receives the touches: small while the broom rests, the whole
 * screen while it is at work.
 */
class Broom(private val u: Float, private val world: SnowWorld) {
    private enum class Mode { REST, DRAG, AUTO, FINGER }
    private var mode = Mode.REST
    private val cleaner = Cleaner(world)
    var visible = true
    /** At work, whoever leads it. */
    val active get() = mode != Mode.REST
    /** Touches anywhere on the screen lead the broom. */
    val open get() = mode == Mode.AUTO || mode == Mode.FINGER
    private var touching = false
    /** Remaining time without a touch before the screen is handed back. */
    private var linger = 0f
    /** Where the bristles are in [open] modes. */
    private var tipX = 0f
    private var tipY = 0f

    /** A round silk fan instead of the broom. */
    var fan = false
        set(v) { if (field != v) { field = v; layerAngle = Float.NaN; rest(); x = restX; y = restY } }
    /** Where the finger holds the broom. */
    var x = 0f; private set
    var y = 0f; private set
    private var restX = 0f
    private var restY = 0f
    private var tilt = 0f
    /** 0 = parked upright at the edge, 1 = in the hand. */
    private var pose = 0f
    private var targetTilt = 0f
    private var lastT = 0L
    private var width = 0f
    private var height = 0f
    val resting get() = !active && x == restX && y == restY && pose == 0f

    private val wood = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(176, 124, 78); style = Paint.Style.STROKE; strokeWidth = 5 * u; strokeCap = Paint.Cap.ROUND
    }
    private val woodLight = Paint(wood).apply { color = Color.rgb(206, 158, 108); strokeWidth = 1.6f * u }
    private val straw = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(232, 190, 112) }
    private val strand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(196, 148, 76); style = Paint.Style.STROKE; strokeWidth = 1.1f * u; strokeCap = Paint.Cap.ROUND
    }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(196, 84, 72); style = Paint.Style.STROKE; strokeWidth = 4 * u; strokeCap = Paint.Cap.ROUND
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 70, 50, 30); style = Paint.Style.STROKE; strokeWidth = u; strokeJoin = Paint.Join.ROUND
    }
    // Drawn along the negative y axis from the hand at (0,0) and turned over by angle().
    private val head = Path().apply {
        moveTo(-5 * u, -27 * u)
        quadTo(-9 * u, -38 * u, -15 * u, -50 * u)
        quadTo(-7 * u, -53.5f * u, 0f, -52 * u)
        quadTo(8 * u, -54.5f * u, 15 * u, -49 * u)
        quadTo(9 * u, -38 * u, 5 * u, -27 * u)
        close()
    }

    fun place(w: Float, h: Float) {
        width = w; height = h
        restX = w - EDGE * u; restY = h * 0.66f
        cleaner.stop(); mode = Mode.REST; touching = false
        x = restX; y = restY
    }

    // Bristles point down and a little to the left of the hand, so they stay visible and reach the floor.
    // The fan is held at its lower end, with the face above the hand.
    private fun angle(px: Float = x) = (if (fan) -pose * BroomReach.LEAN else 180f + pose * BroomReach.lean(px, width, u)) + tilt
    private fun headX(px: Float) = px - BroomReach.HEAD * u * kotlin.math.sin(Math.toRadians(-angle(px).toDouble())).toFloat()
    private fun headY(px: Float, py: Float) = py - BroomReach.HEAD * u * kotlin.math.cos(Math.toRadians(angle(px).toDouble())).toFloat()

    /** Something started to move. */
    var onGrab: () -> Unit = {}
    /** [open] changed, so the touch window has to grow or shrink. */
    var onOpen: () -> Unit = {}

    fun grab(t: Long) { rest(); mode = Mode.DRAG; lastT = t; onGrab() }

    fun drag(nx: Float, fingerY: Float, t: Long) {
        val ny = if (fan) fingerY else BroomReach.handY(fingerY, height, u)
        val dt = ((t - lastT).coerceAtLeast(1)) / 1000f
        world.sweep(headX(x), headY(x, y), headX(nx), headY(nx, ny), dt)
        trail(nx - x, dt)
        x = nx; y = ny; lastT = t
    }

    /** Bristles trail behind the movement a little. */
    private fun trail(dx: Float, dt: Float) {
        val a = (dx / dt / u * 0.03f).coerceIn(-22f, 22f)
        targetTilt = if (fan) -a else a
    }

    /** Lets go: the broom glides to the nearer side so it does not cover the content. */
    fun release() {
        restX = if (x < width / 2) EDGE * u else width - EDGE * u
        restY = y.coerceIn(height * 0.14f, height * 0.9f)
        rest()
    }

    /** Back to its place, wherever it is. */
    fun rest() {
        if (mode == Mode.REST) return
        val was = open
        cleaner.stop(); world.endSweep()
        mode = Mode.REST; touching = false; targetTilt = 0f
        if (was) onOpen()
    }

    /** Tidies up by itself. */
    fun tap() {
        if (active) return
        mode = Mode.AUTO
        tipX = headX(x); tipY = headY(x, y)
        cleaner.start(tipX, tipY)
        onOpen(); onGrab()
    }

    /** A finger on the screen while the broom is at work. */
    fun touch(fx: Float, fy: Float, t: Long, down: Boolean) {
        if (!open) return
        if (down) {
            cleaner.stop(); mode = Mode.FINGER; touching = true
            tipX = fx; tipY = fy; lastT = t
        }
        val dt = ((t - lastT).coerceAtLeast(1)) / 1000f
        world.sweep(tipX, tipY, fx, fy, dt)
        if (!down) trail(fx - tipX, dt)
        tipX = fx; tipY = fy; lastT = t
    }

    fun lift() { touching = false; linger = LINGER; world.endSweep() }

    fun frame(dt: Float) {
        if (mode == Mode.AUTO) {
            val ox = cleaner.x
            cleaner.step(dt)
            tipX = cleaner.x; tipY = cleaner.y
            if (dt > 0) trail(tipX - ox, dt)
            // Nothing left to do: stay open for a moment, so a finger can go on.
            if (!cleaner.active) { mode = Mode.FINGER; linger = if (fan) 0.6f else 0.3f }
        } else if (mode == Mode.FINGER && !touching) { linger -= dt; if (linger <= 0) rest() }
        pose += ((if (active) 1f else 0f) - pose) * (1 - exp(-dt * 14))
        if (!active && pose < 0.01f) pose = 0f
        tilt += (targetTilt - tilt) * (1 - exp(-dt * 12))
        targetTilt *= exp(-dt * 6)
        if (open) {
            // The hand belongs where the bristles end up at the right place.
            val gx = tipX - (headX(x) - x)
            val gy = tipY - (headY(x, y) - y)
            val k = 1 - exp(-dt * 40)
            x += (gx - x) * k; y += (gy - y) * k
        }
        if (active) return
        val k = 1 - exp(-dt * 9)
        x += (restX - x) * k; y += (restY - y) * k
        if (abs(restX - x) < 0.5f && abs(restY - y) < 0.5f) { x = restX; y = restY }
    }

    private val layer = Layer()
    private var layerAngle = Float.NaN

    fun draw(c: Canvas) {
        if (!visible) return
        c.save()
        c.translate(x, y)
        if (resting && abs(tilt) < 0.05f) {
            tilt = 0f
            if (layerAngle != angle()) { layerAngle = angle(); layer.invalidate() }
            val r = (20 * u).toInt()
            val far = (46 * u).toInt()
            if (fan) layer.draw(c, -r, -far, r, r, ::paint) else layer.draw(c, -r, -r, r, far, ::paint)
        } else { layerAngle = Float.NaN; paint(c) }
        c.restore()
    }

    /** Draws the broom with the hand at the origin. */
    private fun paint(c: Canvas) {
        c.save()
        c.rotate(angle())
        val scale = 0.68f + 0.32f * pose
        c.scale(scale, scale)
        if (fan) { paintFan(c); c.restore(); return }
        c.drawLine(0f, 16 * u, 0f, -27 * u, wood)
        c.drawLine(-0.9f * u, 14 * u, -0.9f * u, -25 * u, woodLight)
        c.drawPath(head, straw)
        for (i in -3..3) c.drawLine(i * 1.2f * u, -30 * u, i * 4.1f * u, (-48.5f + abs(i) * 0.5f) * u, strand)
        c.drawPath(head, outline)
        c.drawLine(-4.6f * u, -28.5f * u, 4.6f * u, -28.5f * u, band)
        c.restore()
    }

    private val silk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(232, 246, 240, 222) }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(150, 98, 58); style = Paint.Style.STROKE; strokeWidth = 1.8f * u }
    private val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(74, 128, 92); style = Paint.Style.STROKE; strokeWidth = 1.5f * u; strokeCap = Paint.Cap.ROUND }
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(224, 112, 120) }
    private val grass = Path().apply {
        moveTo(-9 * u, -33 * u); quadTo(-5 * u, -45 * u, 7 * u, -49 * u)
        moveTo(-8 * u, -33 * u); quadTo(-8 * u, -44 * u, -4 * u, -52 * u)
        moveTo(-7 * u, -32.5f * u); quadTo(0f, -39 * u, 9 * u, -39 * u)
    }

    private fun paintFan(c: Canvas) {
        c.drawLine(0f, 12 * u, 0f, -26 * u, wood)
        c.drawLine(-0.9f * u, 10 * u, -0.9f * u, -26 * u, woodLight)
        // Tassel.
        band.strokeWidth = 1.4f * u
        c.drawLine(0f, 13 * u, 0f, 19 * u, band)
        band.strokeWidth = 4 * u
        c.drawCircle(0f, -42 * u, 16.5f * u, silk)
        c.drawPath(grass, leaf)
        c.drawCircle(7.5f * u, -49 * u, 1.9f * u, bloom)
        c.drawCircle(-3.8f * u, -52.5f * u, 1.5f * u, bloom)
        c.drawCircle(9.5f * u, -39 * u, 1.3f * u, bloom)
        c.drawCircle(0f, -42 * u, 16.5f * u, frame)
    }

    /** Touch area: around the resting broom, or everything while touches lead it. In screen px. */
    fun bounds(out: Rect) {
        if (open) { out.set(0, 0, width.toInt(), height.toInt()); return }
        val up = if (fan) 44 else 18
        val down = if (fan) 18 else 42
        out.set((restX - 16 * u).toInt(), (restY - up * u).toInt(), (restX + 16 * u).toInt(), (restY + down * u).toInt())
    }

    @SuppressLint("ViewConstructor")
    class Handle(context: Context, private val broom: Broom) : View(context) {
        private var offX = 0f
        private var offY = 0f
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var leading = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        init { contentDescription = "扫把，点一下自动清扫，也可以拖动"; isClickable = true }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // Keeps the back gesture from starting on the resting broom.
            if (android.os.Build.VERSION.SDK_INT >= 29)
                systemGestureExclusionRects = if (broom.open) emptyList() else listOf(Rect(0, 0, width, height))
        }

        override fun performClick(): Boolean { super.performClick(); broom.tap(); return true }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            // Local history maps to the screen by a constant as long as the window stays where it is.
            val sx = e.rawX - e.x
            val sy = e.rawY - e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    leading = broom.open; dragging = false
                    downX = e.rawX; downY = e.rawY
                    offX = broom.x - e.rawX; offY = broom.y - e.rawY
                    if (leading) broom.touch(e.rawX, e.rawY, e.eventTime, down = true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.getPointerId(0) != 0) return true
                    if (leading) {
                        for (k in 0 until e.historySize)
                            broom.touch(e.getHistoricalX(k) + sx, e.getHistoricalY(k) + sy, e.getHistoricalEventTime(k), down = false)
                        broom.touch(e.rawX, e.rawY, e.eventTime, down = false)
                        return true
                    }
                    if (!dragging) {
                        if (hypot(e.rawX - downX, e.rawY - downY) < slop) return true
                        dragging = true
                        broom.grab(e.eventTime)
                    }
                    for (k in 0 until e.historySize)
                        broom.drag(e.getHistoricalX(k) + sx + offX, e.getHistoricalY(k) + sy + offY, e.getHistoricalEventTime(k))
                    broom.drag(e.rawX + offX, e.rawY + offY, e.eventTime)
                }
                MotionEvent.ACTION_UP -> if (leading) broom.lift() else if (dragging) broom.release() else performClick()
                MotionEvent.ACTION_CANCEL -> if (leading) broom.lift() else if (dragging) broom.release()
            }
            return true
        }
    }

    private companion object {
        const val EDGE = 12f
        /** Seconds without a touch until the screen belongs to the app below again. */
        const val LINGER = 1.5f
    }
}
