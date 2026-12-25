package io.github.fkequkq.seasonfall

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView

/** Four small pictures to choose a season from. */
@SuppressLint("ViewConstructor")
class SeasonPicker(context: Context, private var chosen: Season, private val change: (Season) -> Unit) : LinearLayout(context) {
    private val tiles = Season.entries.map { Tile(it) }

    init {
        setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(14))
        for (t in tiles) addView(t, LayoutParams(0, -2, 1f))
        show()
    }

    private fun show() = tiles.forEach { it.show(it.season == chosen) }

    private inner class Tile(val season: Season) : LinearLayout(context) {
        private val picture = SeasonPicture(context, season)
        private val name = TextView(context).apply { text = season.label; textSize = 13f; gravity = Gravity.CENTER; setPadding(0, context.dp(6), 0, 0) }

        init {
            orientation = VERTICAL
            setPadding(context.dp(6), context.dp(4), context.dp(6), 0)
            addView(picture, LayoutParams(-1, -2)); addView(name, LayoutParams(-1, -2))
            setOnClickListener { if (chosen != season) { chosen = season; this@SeasonPicker.show(); change(season) } }
        }

        fun show(on: Boolean) {
            isSelected = on
            picture.chosen = on
            name.setTextColor(context.getColor(if (on) R.color.accent else R.color.text_weak))
            name.typeface = if (on) Page.MEDIUM else null
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.RadioButton"
            info.isCheckable = true
            @Suppress("DEPRECATION")
            info.isChecked = isSelected
        }
    }
}

/** What falls in a season, drawn with the same pictures that fall over the screen. */
@SuppressLint("ViewConstructor")
class SeasonPicture(context: Context, private val season: Season) : View(context) {
    private class Piece(val picture: Bitmap, val x: Float, val y: Float, val size: Float, val turn: Float)

    var chosen = false
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f); color = context.getColor(R.color.accent) }
    private val area = RectF()
    private var pieces = emptyList<Piece>()

    override fun getAccessibilityClassName(): CharSequence = "android.widget.ImageView"
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = w.toFloat()
        val (top, bottom) = when (season) {
            Season.SPRING -> Color.rgb(255, 240, 244) to Color.rgb(252, 214, 225)
            Season.SUMMER -> Color.rgb(24, 38, 66) to Color.rgb(20, 62, 62)
            Season.AUTUMN -> Color.rgb(255, 244, 224) to Color.rgb(252, 220, 176)
            Season.WINTER -> Color.rgb(142, 186, 232) to Color.rgb(92, 142, 204)
        }
        ground.shader = LinearGradient(0f, 0f, 0f, s, top, bottom, Shader.TileMode.CLAMP)
        fun art(seed: Int, x: Float, y: Float, size: Float, turn: Float) =
            Piece(season.art!!.piece(seed, (size * s).toInt().coerceAtLeast(1), true), x * s, y * s, size * s, turn)
        pieces = when (season) {
            Season.SPRING -> listOf(art(11, 0.42f, 0.44f, 0.5f, 0f), art(1, 0.76f, 0.7f, 0.3f, 40f), art(2, 0.78f, 0.26f, 0.22f, -50f))
            Season.AUTUMN -> listOf(art(0, 0.4f, 0.42f, 0.56f, -16f), art(1, 0.7f, 0.7f, 0.42f, 24f))
            else -> emptyList()
        }
    }

    override fun onDraw(c: Canvas) {
        val s = width.toFloat()
        val gap = context.dp(3.5f)
        val r = context.dp(15f)
        area.set(gap, gap, s - gap, s - gap)
        c.drawRoundRect(area, r, r, ground)
        for (p in pieces) {
            c.save()
            c.translate(p.x, p.y); c.rotate(p.turn)
            c.drawBitmap(p.picture, -p.size / 2, -p.size / 2, paint)
            c.restore()
        }
        when (season) {
            Season.SUMMER -> { light(c, 0.4f * s, 0.42f * s, 0.3f * s); light(c, 0.7f * s, 0.7f * s, 0.18f * s); light(c, 0.74f * s, 0.27f * s, 0.12f * s) }
            Season.WINTER -> { flake(c, 0.42f * s, 0.44f * s, 0.21f * s); flake(c, 0.74f * s, 0.73f * s, 0.1f * s); flake(c, 0.77f * s, 0.27f * s, 0.07f * s) }
            else -> Unit
        }
        if (chosen) {
            val e = ring.strokeWidth / 2
            area.set(e, e, s - e, s - e)
            c.drawRoundRect(area, r + gap - e, r + gap - e, ring)
        }
    }

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.rgb(252, 255, 214), Color.argb(200, 214, 248, 110), Color.argb(60, 196, 240, 90), 0x00C4F05A),
            floatArrayOf(0f, 0.16f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    private fun light(c: Canvas, x: Float, y: Float, r: Float) {
        c.save(); c.translate(x, y); c.scale(r, r); c.drawCircle(0f, 0f, 1f, glow); c.restore()
    }

    private val frost = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.WHITE }

    private fun flake(c: Canvas, x: Float, y: Float, r: Float) {
        frost.strokeWidth = r * 0.13f
        c.save(); c.translate(x, y)
        repeat(6) {
            c.drawLine(0f, 0f, 0f, -r, frost)
            c.drawLine(0f, -r * 0.55f, r * 0.27f, -r * 0.82f, frost)
            c.drawLine(0f, -r * 0.55f, -r * 0.27f, -r * 0.82f, frost)
            c.rotate(60f)
        }
        c.restore()
    }
}
