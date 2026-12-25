package com.snowtouch.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import com.snowtouch.physics.SnowWorld
import kotlin.math.abs
import kotlin.math.exp

/**
 * A small broom that sweeps snow with its bristles. The snow layer draws it, so it moves in step with the snow;
 * [Handle] is a separate small window that receives the touches.
 */
class Broom(private val u: Float) {
    var visible = true
    var held = false; private set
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
    val resting get() = !held && x == restX && y == restY && pose == 0f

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
        x = restX; y = restY; held = false
    }

    // Bristles point down and a little to the left of the hand, so they stay visible and reach the floor.
    private fun angle(px: Float = x) = 180f + pose * BroomReach.lean(px, width, u) + tilt
    private fun headX(px: Float) = px - BroomReach.HEAD * u * kotlin.math.sin(Math.toRadians(-angle(px).toDouble())).toFloat()
    private fun headY(px: Float, py: Float) = py - BroomReach.HEAD * u * kotlin.math.cos(Math.toRadians(angle(px).toDouble())).toFloat()

    var onGrab: () -> Unit = {}
    fun grab(t: Long) { held = true; lastT = t; onGrab() }

    fun drag(nx: Float, fingerY: Float, t: Long, world: SnowWorld) {
        val ny = BroomReach.handY(fingerY, height, u)
        val dt = ((t - lastT).coerceAtLeast(1)) / 1000f
        world.sweep(headX(x), headY(x, y), headX(nx), headY(nx, ny), dt)
        // Bristles trail behind the movement a little.
        targetTilt = ((nx - x) / dt / u * 0.03f).coerceIn(-22f, 22f)
        x = nx; y = ny; lastT = t
    }

    /** Lets go: the broom glides to the nearer side so it does not cover the content. */
    fun release(world: SnowWorld) {
        held = false
        world.endSweep()
        targetTilt = 0f
        restX = if (x < width / 2) EDGE * u else width - EDGE * u
        restY = y.coerceIn(height * 0.14f, height * 0.9f)
    }

    fun frame(dt: Float) {
        pose += ((if (held) 1f else 0f) - pose) * (1 - exp(-dt * 14))
        if (!held && pose < 0.01f) pose = 0f
        tilt += (targetTilt - tilt) * (1 - exp(-dt * 12))
        targetTilt *= exp(-dt * 6)
        if (held) return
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
            if (layerAngle != 180f) { layerAngle = 180f; layer.invalidate() }
            tilt = 0f
            val r = (20 * u).toInt()
            layer.draw(c, -r, -r, r, (46 * u).toInt(), ::paint)
        } else { layerAngle = Float.NaN; paint(c) }
        c.restore()
    }

    /** Draws the broom with the hand at the origin. */
    private fun paint(c: Canvas) {
        c.save()
        c.rotate(angle())
        val scale = 0.68f + 0.32f * pose
        c.scale(scale, scale)
        c.drawLine(0f, 16 * u, 0f, -27 * u, wood)
        c.drawLine(-0.9f * u, 14 * u, -0.9f * u, -25 * u, woodLight)
        c.drawPath(head, straw)
        for (i in -3..3) c.drawLine(i * 1.2f * u, -30 * u, i * 4.1f * u, (-48.5f + abs(i) * 0.5f) * u, strand)
        c.drawPath(head, outline)
        c.drawLine(-4.6f * u, -28.5f * u, 4.6f * u, -28.5f * u, band)
        c.restore()
    }

    /** Touch area covering the resting broom, in screen px. */
    fun bounds(out: Rect) = out.set((x - 14 * u).toInt(), (y - 16 * u).toInt(), (x + 14 * u).toInt(), (y + 40 * u).toInt())

    @SuppressLint("ViewConstructor")
    class Handle(context: Context, private val broom: Broom, private val world: SnowWorld) : View(context) {
        private var offX = 0f
        private var offY = 0f

        init { contentDescription = "扫把，按住拖动可以扫雪" }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // Keeps the back gesture from starting on the broom.
            if (android.os.Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { offX = broom.x - e.rawX; offY = broom.y - e.rawY; broom.grab(e.eventTime) }
                MotionEvent.ACTION_MOVE -> {
                    if (e.getPointerId(0) != 0) return true
                    // The window does not move during a drag, so local history maps to the screen by a constant.
                    val sx = e.rawX - e.x + offX
                    val sy = e.rawY - e.y + offY
                    for (k in 0 until e.historySize)
                        broom.drag(e.getHistoricalX(k) + sx, e.getHistoricalY(k) + sy, e.getHistoricalEventTime(k), world)
                    broom.drag(e.x + sx, e.y + sy, e.eventTime, world)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> broom.release(world)
            }
            return true
        }
    }

    private companion object {
        const val EDGE = 12f
    }
}
