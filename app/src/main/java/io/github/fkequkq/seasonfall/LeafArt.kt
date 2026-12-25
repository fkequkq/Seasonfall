package io.github.fkequkq.seasonfall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private fun rad(degrees: Float) = degrees * PI.toFloat() / 180

/** Maple and ginkgo leaves, half and half. */
object AutumnArt : PieceArt {
    override val pileMin = 5f
    override val pileMax = 6.6f
    override fun inside(light: Boolean) = Color.rgb(158, 84, 24)
    override fun piece(seed: Int, n: Int, light: Boolean) =
        if (seed % 2 == 0) MapleLeaf.draw(seed / 2, n) else GinkgoLeaf.draw(seed / 2, n, light)
}

/** Japanese maple: seven slender lobes, from orange to deep red. */
private object MapleLeaf {
    private val colours = intArrayOf(
        Color.rgb(214, 58, 34), Color.rgb(232, 98, 36), Color.rgb(188, 34, 32), Color.rgb(240, 134, 44), Color.rgb(222, 74, 30), Color.rgb(164, 30, 34))
    private val angles = floatArrayOf(-128f, -84f, -42f, 0f, 42f, 84f, 128f)
    private val lengths = floatArrayOf(0.5f, 0.8f, 0.95f, 1f, 0.95f, 0.8f, 0.5f)

    fun draw(seed: Int, n: Int): Bitmap {
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(seed * 3571L + 5)
        val x = n * 0.5f
        val y = n * 0.58f
        val size = n * 0.55f
        fun px(a: Float, r: Float) = x + sin(rad(a)) * r * size
        fun py(a: Float, r: Float) = y - cos(rad(a)) * r * size
        val tips = FloatArray(7) { angles[it] + (rng.nextFloat() - 0.5f) * 9 }
        val reach = FloatArray(7) { lengths[it] * (0.92f + 0.08f * rng.nextFloat()) }
        val leaf = Path()
        leaf.moveTo(px(180f, 0.1f), py(180f, 0.1f))
        for (k in 0 until 7) {
            val a = tips[k]
            // Each lobe is widest a little below its middle and ends in a fine point.
            leaf.quadTo(px(a - 21, reach[k] * 0.62f), py(a - 21, reach[k] * 0.62f), px(a, reach[k]), py(a, reach[k]))
            val valley = if (k < 6) (a + tips[k + 1]) / 2 else 180f
            val low = if (k < 6) 0.38f else 0.1f
            leaf.quadTo(px(a + 21, reach[k] * 0.62f), py(a + 21, reach[k] * 0.62f), px(valley, low), py(valley, low))
        }
        leaf.close()
        val base = colours[seed % colours.size]
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(x, y, size, mixColour(base, Color.rgb(250, 176, 66), 0.35f), base, Shader.TileMode.CLAMP)
        c.drawPath(leaf, p)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = mixColour(base, Color.rgb(90, 16, 16), 0.5f) }
        line.strokeWidth = n * 0.014f; line.alpha = 150
        for (k in 0 until 7) c.drawLine(x, y, px(tips[k], reach[k] * 0.8f), py(tips[k], reach[k] * 0.8f), line)
        line.strokeWidth = n * 0.03f; line.alpha = 255
        c.drawLine(x, y, px(176f, 0.7f), py(176f, 0.7f), line)
        return bmp
    }
}

/** Ginkgo: a yellow fan with a wavy edge, usually split in the middle. */
private object GinkgoLeaf {
    fun draw(seed: Int, n: Int, light: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(seed * 2917L + 3)
        val x = n * 0.5f
        val y = n * 0.7f
        val size = n * 0.62f
        val spread = 48f + 8 * rng.nextFloat()
        val split = 0.12f + 0.3f * rng.nextFloat()
        val phase = rng.nextFloat() * 6
        fun px(a: Float, r: Float) = x + sin(rad(a)) * r * size
        fun py(a: Float, r: Float) = y - cos(rad(a)) * r * size
        val leaf = Path()
        leaf.moveTo(x, y)
        leaf.quadTo(px(-spread * 0.86f, 0.5f), py(-spread * 0.86f, 0.5f), px(-spread, 0.94f), py(-spread, 0.94f))
        for (k in 1..32) {
            val a = -spread + 2 * spread * k / 32
            val notch = split * (1 - abs(a) / 7).coerceAtLeast(0f)
            val r = 0.955f + 0.03f * sin(k * 0.9f + phase) - 0.05f * abs(a) / spread - notch
            leaf.lineTo(px(a, r), py(a, r))
        }
        leaf.quadTo(px(spread * 0.86f, 0.5f), py(spread * 0.86f, 0.5f), x, y)
        leaf.close()
        val tone = rng.nextFloat()
        val edge = if (light) mixColour(Color.rgb(250, 200, 48), Color.rgb(226, 150, 20), tone) else mixColour(Color.rgb(255, 222, 84), Color.rgb(236, 164, 30), tone)
        val inner = mixColour(edge, Color.rgb(188, 176, 60), 0.4f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(x, y, size, intArrayOf(inner, edge, edge), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(leaf, p)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.rgb(176, 116, 16) }
        // A darker edge keeps the leaves of a pile apart.
        line.strokeWidth = n * 0.022f; line.alpha = 170
        c.drawPath(leaf, line)
        line.strokeWidth = n * 0.011f; line.alpha = 120
        for (k in -4..4) if (k != 0) c.drawLine(px(k * spread / 5.6f, 0.15f), py(k * spread / 5.6f, 0.15f), px(k * spread / 5.6f, 0.86f), py(k * spread / 5.6f, 0.86f), line)
        line.strokeWidth = n * 0.03f; line.alpha = 255; line.color = Color.rgb(200, 158, 48)
        c.drawLine(x, y, x + n * 0.03f, n * 0.97f, line)
        return bmp
    }
}
