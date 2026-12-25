package io.github.fkequkq.seasonfall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import io.github.fkequkq.seasonfall.physics.Fireflies

/** Fireflies as one sees them at night: only their light, a small bright core in a wide soft glow. */
class FireflyArt(private val u: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val area = RectF()
    /** Pale light for dark screens, a deeper one that still shows on white. */
    private val haloDark = spot(Color.rgb(212, 250, 100), 200, 0.34f)
    private val haloLight = spot(Color.rgb(172, 208, 0), 200, 0.34f)
    private val coreDark = spot(Color.rgb(250, 255, 196), 255, 0.5f)
    private val coreLight = spot(Color.rgb(206, 226, 20), 255, 0.5f)

    /** Fades like light does: quickly near the middle, then slowly to nothing. [hold] is the share of the steep part. */
    private fun spot(color: Int, strength: Int, hold: Float): Bitmap {
        val n = 160
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        fun a(share: Float) = (color and 0xFFFFFF) or ((strength * share).toInt() shl 24)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.shader = RadialGradient(n / 2f, n / 2f, n / 2f, intArrayOf(a(1f), a(0.62f), a(0.26f), a(0.08f), a(0f)),
            floatArrayOf(0f, hold * 0.45f, hold, hold + (1 - hold) * 0.45f, 1f), Shader.TileMode.CLAMP)
        Canvas(bmp).drawCircle(n / 2f, n / 2f, n / 2f, p)
        return bmp
    }

    fun draw(c: Canvas, f: Fireflies, light: Boolean, opacity: Float) {
        for (i in 0 until f.count) {
            if (!f.visible(i)) continue
            val g = f.glow(i)
            val shown = 255 * f.fade[i] * opacity
            val y = f.y[i] - 3.5f * u
            spot(c, if (light) haloLight else haloDark, f.x[i], y, (30 + 24 * g) * u, shown * (0.15f + 0.85f * g))
            spot(c, if (light) coreLight else coreDark, f.x[i], y, (5.5f + 4.5f * g) * u, shown * (0.35f + 0.65f * g))
        }
    }

    private fun spot(c: Canvas, b: Bitmap, x: Float, y: Float, r: Float, alpha: Float) {
        paint.alpha = alpha.toInt()
        area.set(x - r, y - r, x + r, y + r)
        c.drawBitmap(b, null, area, paint)
    }
}
