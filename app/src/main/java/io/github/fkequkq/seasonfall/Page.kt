package io.github.fkequkq.seasonfall

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

internal fun Context.dp(v: Float) = v * resources.displayMetrics.density
internal fun Context.dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

/** A page in the plain style of the phone's own settings: a large title over white rounded cards. */
abstract class Page(private val heading: String, private val back: Boolean = true) : Activity() {
    private lateinit var small: TextView
    protected lateinit var content: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setBackgroundColor(getColor(R.color.page))
        }
        root.addView(bar(), LinearLayout.LayoutParams(-1, dp(52)))
        body(root)
        setContentView(root)
    }

    private fun bar() = FrameLayout(this).apply {
        small = text(17f, R.color.text, heading).apply { typeface = MEDIUM; alpha = 0f }
        small.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(small, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        if (back) addView(Glyph(context, Glyph.BACK, R.color.text).apply {
            contentDescription = "返回"; setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.START or Gravity.CENTER_VERTICAL))
    }

    /** What is below the bar; by default a scrolling column filled by [fill]. */
    protected open fun body(root: LinearLayout) {
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        val large = text(32f, R.color.text, heading).apply { setPadding(dp(16), dp(4), dp(16), dp(18)); isAccessibilityHeading = true }
        content.addView(large)
        fill()
        root.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
            // The large title scrolls away and a small one takes its place.
            setOnScrollChangeListener { _, _, y, _, _ -> small.alpha = ((y - large.height * 0.45f) / (large.height * 0.4f)).coerceIn(0f, 1f) }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    protected fun showSmallTitle() { small.alpha = 1f }
    protected open fun fill() = Unit

    protected fun text(size: Float, color: Int, value: String = "") =
        TextView(this).apply { text = value; textSize = size; setTextColor(getColor(color)) }

    protected fun caption(value: String) {
        content.addView(text(13f, R.color.text_weak, value).apply { setPadding(dp(16), dp(8), dp(16), dp(8)); isAccessibilityHeading = true })
    }

    protected fun rounded(radius: Float, color: Int) = GradientDrawable().apply { cornerRadius = dp(radius); setColor(getColor(color)) }

    protected fun button(label: String, action: () -> Unit) = text(16f, R.color.text, label).apply {
        typeface = MEDIUM; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.WHITE)
        background = rounded(16f, R.color.accent)
        setOnClickListener { action() }
    }

    protected fun card(vararg rows: View): LinearLayout = Card(this).apply {
        for (r in rows) addView(r, LinearLayout.LayoutParams(-1, -2))
        content.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    companion object { val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
}

/** A white rounded area. It reports its own class name, so the service knows that something can settle on it. */
class Card(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        background = GradientDrawable().apply { cornerRadius = context.dp(RADIUS); setColor(context.getColor(R.color.card)) }
        clipToOutline = true
    }

    override fun getAccessibilityClassName(): CharSequence = NAME

    companion object {
        const val NAME = "io.github.fkequkq.seasonfall.Card"
        const val RADIUS = 18f
    }
}

/** One line of a card: a title, an optional explanation below it, and something at the end. */
@SuppressLint("ViewConstructor")
class Row(context: Context, title: String, summary: String = "") : LinearLayout(context) {
    private enum class Role { PLAIN, SWITCH, CHOICE }
    private var role = Role.PLAIN
    private var toggle: Toggle? = null
    private var check: Glyph? = null
    private val name = TextView(context).apply { text = title; textSize = 16f; typeface = Page.MEDIUM; setTextColor(context.getColor(R.color.text)) }
    private val more = TextView(context).apply { textSize = 13f; setTextColor(context.getColor(R.color.text_weak)); setPadding(0, context.dp(2), 0, 0) }
    private var value: TextView? = null

    var summary: String
        get() = more.text.toString()
        set(v) { if (v != more.text.toString()) more.text = v; more.visibility = if (v.isEmpty()) GONE else VISIBLE }

    var on = false
        private set

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(58)
        setPadding(context.dp(16), context.dp(11), context.dp(16), context.dp(11))
        addView(LinearLayout(context).apply { orientation = VERTICAL; addView(name); addView(more) }, LayoutParams(0, -2, 1f))
        this.summary = summary
    }

    private fun end(v: View, w: Int, h: Int) = addView(v, LayoutParams(w, h).apply { marginStart = context.dp(12) })

    fun tap(action: () -> Unit): Row {
        background = StateListDrawable().apply {
            setExitFadeDuration(150)
            addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(context.getColor(R.color.pressed)))
            addState(intArrayOf(), ColorDrawable(0))
        }
        setOnClickListener { action() }
        return this
    }

    fun switch(value: Boolean, change: (Boolean) -> Unit): Row {
        role = Role.SWITCH; on = value
        toggle = Toggle(context, value).also { end(it, context.dp(49), context.dp(28)) }
        return tap { on = !on; toggle?.set(on); change(on) }
    }

    /** Leads to another page. */
    fun link(state: String = "", action: () -> Unit): Row {
        value = TextView(context).apply { textSize = 14f; setTextColor(context.getColor(R.color.text_weak)); text = state }.also { end(it, -2, -2) }
        end(Glyph(context, Glyph.NEXT, R.color.hint), context.dp(10), context.dp(16))
        return tap(action)
    }

    fun state(v: String) { if (value?.text?.toString() != v) value?.text = v }

    fun choice(chosen: Boolean, action: () -> Unit): Row {
        role = Role.CHOICE
        check = Glyph(context, Glyph.CHECK, R.color.accent).also { end(it, context.dp(20), context.dp(20)) }
        choose(chosen)
        return tap(action)
    }

    fun choose(chosen: Boolean) {
        on = chosen
        check?.visibility = if (chosen) VISIBLE else INVISIBLE
        name.setTextColor(context.getColor(if (chosen) R.color.accent else R.color.text))
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (role == Role.PLAIN) return
        info.className = if (role == Role.SWITCH) "android.widget.Switch" else "android.widget.RadioButton"
        info.isCheckable = true
        @Suppress("DEPRECATION")
        info.isChecked = on
    }
}

/** The switch of a [Row], which handles the touches. */
@SuppressLint("ViewConstructor")
class Toggle(context: Context, private var on: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var at = if (on) 1f else 0f
    private var motion: ValueAnimator? = null

    fun set(v: Boolean, animate: Boolean = true) {
        if (v == on) return
        on = v
        motion?.cancel()
        val goal = if (v) 1f else 0f
        if (!animate) { at = goal; invalidate(); return }
        motion = ValueAnimator.ofFloat(at, goal).apply { duration = 180; addUpdateListener { at = it.animatedValue as Float; invalidate() }; start() }
    }

    override fun onDraw(c: Canvas) {
        val r = height / 2f
        paint.color = blend(context.getColor(R.color.off), context.getColor(R.color.accent), at)
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.color = android.graphics.Color.WHITE
        c.drawCircle(r + (width - 2 * r) * at, r, r - context.dp(4f), paint)
    }

    private fun blend(a: Int, b: Int, t: Float) = mixColour(a, b, t)
}

/** Arrows and the check mark. */
@SuppressLint("ViewConstructor")
class Glyph(context: Context, private val kind: Int, color: Int) : View(context) {
    private val line = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        strokeWidth = context.dp(if (kind == NEXT) 1.8f else 2.1f); this.color = context.getColor(color)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val x = w / 2f; val y = h / 2f
        fun u(v: Float) = context.dp(v)
        line.rewind()
        when (kind) {
            NEXT -> { line.moveTo(x - u(2.4f), y - u(5f)); line.lineTo(x + u(2.6f), y); line.lineTo(x - u(2.4f), y + u(5f)) }
            CHECK -> { line.moveTo(x - u(7f), y + u(0.5f)); line.lineTo(x - u(2f), y + u(5.5f)); line.lineTo(x + u(7.5f), y - u(5f)) }
            else -> {
                line.moveTo(x - u(1.5f), y - u(7f)); line.lineTo(x - u(8.5f), y); line.lineTo(x - u(1.5f), y + u(7f))
                line.moveTo(x - u(8f), y); line.lineTo(x + u(8.5f), y)
            }
        }
    }

    override fun onDraw(c: Canvas) = c.drawPath(line, paint)

    companion object { const val NEXT = 0; const val BACK = 1; const val CHECK = 2 }
}

/** A thick rounded bar, filled up to a white dot. It takes its position from the level that the [SeekBar] sets. */
class SliderBar(context: Context) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = context.getColor(R.color.track)
    private val fill = context.getColor(R.color.accent)
    private val r = context.dp(12f)
    private val dot = context.dp(8f)

    override fun draw(c: Canvas) {
        val b = bounds
        val y = b.exactCenterY()
        val l = b.left.toFloat(); val x = l + r + (b.width() - 2 * r) * level / 10000f
        paint.color = track
        c.drawRoundRect(l, y - r, b.right.toFloat(), y + r, r, r, paint)
        paint.color = fill
        c.drawRoundRect(l, y - r, x + r, y + r, r, r, paint)
        paint.color = android.graphics.Color.WHITE
        c.drawCircle(x, y, dot, paint)
    }

    override fun onLevelChange(level: Int): Boolean { invalidateSelf(); return true }
    override fun setAlpha(a: Int) = Unit
    override fun setColorFilter(f: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
