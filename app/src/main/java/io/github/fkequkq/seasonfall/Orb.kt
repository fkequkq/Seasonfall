package io.github.fkequkq.seasonfall

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.fkequkq.seasonfall.physics.SnowWorld
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A magic orb that floats wherever it was put. A tap sends out a shock wave that throws everything off; dragging
 * only moves it. The snow layer draws the orb and the wave, so they move in step with the snow; [Handle] is a
 * separate small window that receives the touches. Nothing else on the screen is ever covered.
 */
class Orb(private val u: Float, private val world: SnowWorld) {
    var visible = true
    var x = 0f; private set
    var y = 0f; private set
    private var width = 0f
    private var height = 0f
    private var dragging = false
    /** 1 right after a blast, then fading: the orb flares up. */
    private var flare = 0f
    /** 0 at rest, 1 in the hand. */
    private var held = 0f

    /** In the hand or sending out a wave. */
    val active get() = dragging || world.waving
    val resting get() = !active && flare == 0f && held == 0f

    /** Something started to move. */
    var onStart: () -> Unit = {}
    /** Put down at another place, given as shares of the screen. */
    var onPlaced: (Float, Float) -> Unit = { _, _ -> }
    /** The place to start at, as shares of the screen. */
    var shareX = 1f
    var shareY = 0.66f

    var season = Season.WINTER
        set(v) { if (field != v) { field = v; paints(); art.season = v } }

    fun place(w: Float, h: Float) {
        width = w; height = h
        dragging = false
        move(shareX * w, shareY * h)
    }

    fun tap() { blast() }

    fun grab() { dragging = true; onStart() }

    fun drag(nx: Float, ny: Float) = move(nx, ny)

    /** Stays where it is put down. */
    fun release() {
        if (!dragging) return
        dragging = false
        shareX = x / width; shareY = y / height
        onPlaced(shareX, shareY)
        onStart()
    }

    fun rest() { dragging = false }

    /** The whole orb stays on the screen. */
    private fun move(nx: Float, ny: Float) {
        val m = (RADIUS + 4) * u
        x = nx.coerceIn(m, max(m, width - m)); y = ny.coerceIn(m, max(m, height - m))
    }

    private fun blast() {
        world.blast(x, y)
        flare = 1f
        onStart()
    }

    fun frame(dt: Float) {
        // Turns slowly by itself, faster in the hand and right after a blast.
        spin = (spin + dt * (16 + 90 * held + 420 * flare)) % 1800
        flare *= exp(-dt * 5)
        if (flare < 0.01f) flare = 0f
        held += ((if (dragging) 1f else 0f) - held) * (1 - exp(-dt * 14))
        if (!dragging && held < 0.01f) held = 0f
    }

    // ---- Looks ---------------------------------------------------------------------------

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val matrix = Matrix()
    private val art = OrbArt(RADIUS * u)
    /** Degrees the petals have turned. */
    private var spin = 0f
    private var tint = 0
    private var deep = 0
    private lateinit var halo: Shader

    private fun paints() {
        when (season) {
            Season.SPRING -> { tint = Color.rgb(255, 158, 190); deep = Color.rgb(226, 84, 134) }
            Season.SUMMER -> { tint = Color.rgb(206, 242, 110); deep = Color.rgb(84, 158, 74) }
            Season.AUTUMN -> { tint = Color.rgb(255, 190, 98); deep = Color.rgb(222, 98, 40) }
            Season.WINTER -> { tint = Color.rgb(158, 208, 255); deep = Color.rgb(66, 122, 222) }
        }
        halo = RadialGradient(0f, 0f, 1f, intArrayOf(alpha(tint, 0.75f), alpha(tint, 0.28f), alpha(tint, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }

    private fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((255 * a).toInt() shl 24)

    init { paints() }

    private fun disc(c: Canvas, s: Shader, cx: Float, cy: Float, r: Float, a: Float) {
        matrix.setScale(r, r); matrix.postTranslate(cx, cy)
        s.setLocalMatrix(matrix)
        fill.shader = s
        fill.alpha = (255 * a.coerceIn(0f, 1f)).toInt()
        c.drawCircle(cx, cy, r, fill)
    }

    fun draw(c: Canvas) {
        if (world.waving) wave(c)
        if (!visible) return
        c.save()
        c.translate(x, y)
        paint(c)
        c.restore()
    }

    private fun paint(c: Canvas) {
        val size = 1 + 0.12f * held + 0.22f * flare
        disc(c, halo, 0f, 0f, RADIUS * u * size * (1.35f + 0.8f * flare), 0.45f + 0.4f * flare)
        c.scale(size, size)
        art.draw(c, spin)
    }

    /**
     * Rings on water: a train of swells follows the front, each lit from the upper left. The light and the dark
     * side are shifted against each other, which makes the rings look raised without touching what is below.
     */
    private fun wave(c: Canvas) {
        val s = world.waveShare
        val fade = min(1f, (1 - s) * 1.8f)
        val apart = (20 + 26 * s) * u
        for (k in SWELLS.indices) {
            val r = world.waveR - (k + 0.5f) * apart
            if (r < 3 * u) break
            val a = SWELLS[k] * fade
            val shift = apart * 0.1f
            swell(c, world.waveX + shift, world.waveY + shift, r - apart * 0.2f, apart * 0.34f, deep, 0.42f * a)
            swell(c, world.waveX - shift, world.waveY - shift, r + apart * 0.06f, apart * 0.3f, Color.WHITE, 0.72f * a)
        }
    }

    /** A soft ring of radius [r] that fades out over [w] to both sides. */
    private fun swell(c: Canvas, cx: Float, cy: Float, r: Float, w: Float, color: Int, a: Float) {
        if (r <= w * 0.5f || a < 0.01f) return
        val outer = r + w
        val inner = max(0f, r - w)
        line.shader = RadialGradient(cx, cy, outer,
            intArrayOf(alpha(color, 0f), alpha(color, a * 0.35f), alpha(color, a), alpha(color, a * 0.35f), alpha(color, 0f)),
            floatArrayOf(inner / outer, (inner + r) / 2 / outer, r / outer, (r + outer) / 2 / outer, 1f), Shader.TileMode.CLAMP)
        line.strokeWidth = outer - inner
        c.drawCircle(cx, cy, (inner + outer) / 2, line)
    }

    /** Touch area around the resting orb, in screen px. */
    fun bounds(out: Rect) {
        val r = (RADIUS + 4) * u
        out.set((x - r).toInt(), (y - r).toInt(), (x + r).toInt(), (y + r).toInt())
    }

    @SuppressLint("ViewConstructor")
    class Handle(context: Context, private val orb: Orb) : View(context) {
        private var offX = 0f
        private var offY = 0f
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val whole = listOf(Rect())

        init { contentDescription = "魔法光球，点一下发出冲击波，拖动可以换位置"; isClickable = true }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            // Keeps the back gesture from starting on the orb.
            whole[0].set(0, 0, width, height)
            if (Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = whole
        }

        private fun feel() = performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        override fun performClick(): Boolean { super.performClick(); feel(); orb.tap(); return true }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    downX = e.rawX; downY = e.rawY
                    offX = orb.x - e.rawX; offY = orb.y - e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.getPointerId(0) != 0) return true
                    if (!dragging) {
                        if (hypot(e.rawX - downX, e.rawY - downY) < slop) return true
                        dragging = true
                        orb.grab()
                    }
                    orb.drag(e.rawX + offX, e.rawY + offY)
                }
                MotionEvent.ACTION_UP -> if (dragging) { orb.release() } else performClick()
                MotionEvent.ACTION_CANCEL -> if (dragging) orb.release()
            }
            return true
        }
    }

    private companion object {
        /** In dp; large enough to hit without looking. */
        const val RADIUS = 24f
        /** Height of the swells from the front backwards. */
        val SWELLS = floatArrayOf(0.55f, 1f, 0.8f, 0.55f, 0.34f, 0.18f)
    }
}
