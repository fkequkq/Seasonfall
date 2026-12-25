package io.github.fkequkq.seasonfall

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import io.github.fkequkq.seasonfall.physics.SnowSurface
import io.github.fkequkq.seasonfall.physics.SnowWorld
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Picture-book look: small irregular chips in the air, soft rounded drifts with grainy pale-blue shade.
 * Draws a [SnowWorld] on a hardware canvas without allocating per frame.
 */
class SnowRenderer(private val u: Float) {
    var opacity = 1f
    private val shade = shadeTexture()
    private val flies by lazy { FireflyArt(u) }
    var debug = false
    /** White snow needs blue chips to be visible on light interfaces. */
    var lightBackground = false

    /** Petals and leaves instead of snow when the season has its own pictures. */
    var season = Season.WINTER
        set(v) {
            if (field == v) return
            field = v
            atlas = pictures()
            chipPaint.shader = BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }

    /**
     * All flakes and lumps in one picture at four sizes, so the GPU can draw them with a single call.
     * Rows per size: flakes for light screens, flakes for dark screens, lumps.
     */
    private var atlas = pictures()

    private fun pictures(): Bitmap = Bitmap.createBitmap(CHIPS * slot(0), rowY(LEVELS, 0), Bitmap.Config.ARGB_8888).also { all ->
        val c = Canvas(all)
        for (i in 0 until CHIPS) for (row in 0 until 3) {
            val art = season.art
            var b = if (art != null) art.piece(i, PIC, light = row == 0) else when (row) {
                0 -> chip(i, Color.rgb(166, 194, 232))
                1 -> chip(i, if (i % 3 == 0) Color.rgb(198, 217, 243) else Color.rgb(238, 245, 255))
                else -> clod(i)
            }
            for (l in 0 until LEVELS) {
                c.drawBitmap(b, i * slot(l) + GAP.toFloat(), rowY(l, row) + GAP.toFloat(), null)
                if (l < LEVELS - 1) b = Bitmap.createScaledBitmap(b, PIC shr (l + 1), PIC shr (l + 1), true)
            }
        }
    }
    private var verts = FloatArray(0)
    private var texs = FloatArray(0)
    private var tints = IntArray(0)
    private var corners = ShortArray(0)
    private val chipPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(atlas, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val oldPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()
    private val matrix = Matrix()
    private val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = u
        color = Color.rgb(176, 198, 228)
    }
    private var soft = FloatArray(256)
    private var temp = FloatArray(256)
    private val debugLine = Paint().apply { color = Color.rgb(255, 70, 70); strokeWidth = 1.2f * u }
    private val debugVector = Paint().apply { color = Color.rgb(255, 170, 0); strokeWidth = u }
    private val debugText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 70, 70); textSize = 10 * u }

    /** A flat, lopsided paper-like chip; some have a second small lobe. */
    private fun chip(seed: Int, color: Int): Bitmap {
        val n = PIC
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(seed * 7919L + 17)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun lobe(cx: Float, cy: Float, rx: Float, ry: Float) {
            val k = 7
            val x = FloatArray(k)
            val y = FloatArray(k)
            for (i in 0 until k) {
                val a = (i + 0.5f * rng.nextFloat()) * 2 * PI.toFloat() / k
                val r = 0.68f + 0.32f * rng.nextFloat()
                x[i] = cx + cos(a) * rx * r; y[i] = cy + sin(a) * ry * r
            }
            val o = Path()
            o.moveTo((x[k - 1] + x[0]) / 2, (y[k - 1] + y[0]) / 2)
            for (i in 0 until k) {
                val j = (i + 1) % k
                o.quadTo(x[i], y[i], (x[i] + x[j]) / 2, (y[i] + y[j]) / 2)
            }
            o.close()
            c.drawPath(o, p)
        }
        val mid = n / 2f
        val rx = mid * (0.72f + 0.22f * rng.nextFloat())
        lobe(mid, mid, rx, rx * (0.5f + 0.3f * rng.nextFloat()))
        if (seed % 3 == 1) lobe(mid + rx * 0.5f, mid + rx * 0.42f, rx * 0.42f, rx * 0.36f)
        return bmp
    }

    /** A rough lump cut from the same grainy snow as the drifts. */
    private fun clod(seed: Int): Bitmap {
        val n = PIC
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(seed * 6151L + 29)
        val k = 9
        val mid = n / 2f
        val x = FloatArray(k)
        val y = FloatArray(k)
        val flat = 0.72f + 0.2f * rng.nextFloat()
        for (i in 0 until k) {
            val a = (i + 0.55f * rng.nextFloat()) * 2 * PI.toFloat() / k
            val r = mid * (0.7f + 0.26f * rng.nextFloat())
            x[i] = mid + cos(a) * r; y[i] = mid + sin(a) * r * flat
        }
        val o = Path()
        o.moveTo((x[k - 1] + x[0]) / 2, (y[k - 1] + y[0]) / 2)
        for (i in 0 until k) {
            val j = (i + 1) % k
            o.quadTo(x[i], y[i], (x[i] + x[j]) / 2, (y[i] + y[j]) / 2)
        }
        o.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = Matrix()
        m.setScale(0.75f, 0.75f)
        m.postTranslate(-seed * 62f, -15f)
        p.shader = BitmapShader(shade, Shader.TileMode.REPEAT, Shader.TileMode.MIRROR).apply { setLocalMatrix(m) }
        c.drawPath(o, p)
        // Lit from the upper left like the drifts.
        p.shader = RadialGradient(mid * 0.7f, mid * 0.62f, mid * 1.25f,
            intArrayOf(Color.argb(210, 255, 255, 255), Color.argb(20, 98, 132, 194), Color.argb(125, 98, 132, 194)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(o, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f; p.color = Color.rgb(184, 205, 233)
        c.drawPath(o, p)
        return bmp
    }

    /**
     * Near-white snow with sweeping shadows: each starts at a curved edge and dissolves into grain.
     * Repeats horizontally without a seam.
     */
    private fun shadeTexture(): Bitmap {
        val w = TEX_W
        val h = TEX_H
        val rng = Random(42)
        val starts = floatArrayOf(0.06f, 0.36f, 0.71f)
        val lengths = floatArrayOf(0.24f, 0.29f, 0.27f)
        val strengths = floatArrayOf(0.95f, 0.75f, 1f)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val v = y / h.toFloat()
            for (x in 0 until w) {
                var shade = 0.1f
                for (k in starts.indices) {
                    // The lit edge bulges right near the top, then sweeps down to the left.
                    val edge = starts[k] + 0.035f * sin(v * 5f + k) - 0.10f * v * v
                    var d = x / w.toFloat() - edge
                    d -= kotlin.math.floor(d)
                    if (d < lengths[k]) {
                        val t = d / lengths[k]
                        val rise = min(1f, d / 0.012f)
                        shade = max(shade, strengths[k] * rise * (1 - t * t * 0.9f))
                    }
                }
                // Stippling: grain decides between lit and shaded paper.
                val grain = rng.nextFloat()
                val hit = ((shade * 1.25f - grain) * 2.2f + 0.5f).coerceIn(0f, 1f)
                val q = hit * 0.72f + shade * 0.28f
                pixels[y * w + x] = Color.rgb((254 - 27 * q).toInt(), (254 - 17 * q).toInt(), (255 - 4 * q).toInt())
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun draw(c: Canvas, w: SnowWorld) {
        drawChips(c, w, far = true)
        val lively = w.isLively()
        for (s in w.surfaces) drawDeposit(c, s, w, lively)
        drawChips(c, w, far = false)
        if (season == Season.SUMMER) flies.draw(c, w.flies, lightBackground, opacity)
        if (debug) drawDebug(c, w)
    }

    private fun drawChips(c: Canvas, w: SnowWorld, far: Boolean) {
        room(w.px.size)
        val art = season.art
        val row = if (lightBackground) 0 else 1
        val fade = 70 * u
        for (i in 0 until w.count) {
            val l = w.layer[i].toInt()
            if ((l == 0) != far) continue
            val y = w.py[i]
            var alpha = when { w.fragment[i] -> 250f; l == 0 -> 120f; l == 1 -> 190f; else -> 235f }
            if (art != null && !w.fragment[i]) alpha = 160 + l * 45f
            if (!w.fragment[i]) alpha *= (y / fade).coerceIn(0f, 1f)
            if (alpha < 4) continue
            val ph = w.phase[i]
            val index = (ph * 1000).toInt() % CHIPS
            val tint = ((alpha * opacity).toInt() shl 24) or 0xFFFFFF
            if (art != null) {
                // Loose pieces all look alike, whatever amount they stand for.
                val r = (if (w.fragment[i]) w.radius[i].coerceIn(art.pileMin * 0.92f * u, art.pileMax * 0.96f * u) else w.radius[i]) * 1.2f
                // Rocks with its swing and turns over now and then, seen as a change of its breadth.
                val a = ph + w.time * (ph - 3.14f) * 0.16f + 0.7f * w.swing(i)
                val turn = cos(w.time * (0.8f + ph * 0.22f) + ph * 3)
                val f = (0.3f + 0.7f * abs(turn)) * r
                val co = cos(a)
                val si = sin(a)
                piece(w.px[i], y, co * f, si * f, -si * r, co * r, r, index, row, tint)
            } else {
                val clod = w.isClod(i)
                val r = w.radius[i] * (if (clod) 1.25f else 1.15f)
                val a = ph * 0.995f + w.time * (ph - 3.14f) * (if (clod) 0.785f else 0.209f)
                val co = cos(a) * r
                val si = sin(a) * r
                piece(w.px[i], y, co, si, -si, co, r, index, if (clod) 2 else row, tint)
            }
        }
        flush(c)
    }

    /** Pieces collected for the next [flush]. */
    private var n = 0

    private fun room(pieces: Int) {
        if (verts.size >= pieces * 8) return
        verts = FloatArray(pieces * 8); texs = FloatArray(pieces * 8); tints = IntArray(pieces * 4)
        corners = ShortArray(pieces * 6) { (it / 6 * 4 + CORNERS[it % 6]).toShort() }
    }

    /** Adds a picture centred at (x, y); (ux, uy) and (vx, vy) are its half axes, [r] its half size. */
    private fun piece(x: Float, y: Float, ux: Float, uy: Float, vx: Float, vy: Float, r: Float, index: Int, row: Int, tint: Int) {
        val v = n * 8
        verts[v] = x - ux - vx; verts[v + 1] = y - uy - vy
        verts[v + 2] = x + ux - vx; verts[v + 3] = y + uy - vy
        verts[v + 4] = x + ux + vx; verts[v + 5] = y + uy + vy
        verts[v + 6] = x - ux + vx; verts[v + 7] = y - uy + vy
        var level = 0
        while (level < LEVELS - 1 && (PIC shr (level + 1)) >= r * 2) level++
        val size = PIC shr level
        val sx = (index * slot(level) + GAP).toFloat()
        val sy = (rowY(level, row) + GAP).toFloat()
        texs[v] = sx; texs[v + 1] = sy
        texs[v + 2] = sx + size; texs[v + 3] = sy
        texs[v + 4] = sx + size; texs[v + 5] = sy + size
        texs[v + 6] = sx; texs[v + 7] = sy + size
        tints.fill(tint, n * 4, n * 4 + 4)
        n++
    }

    private fun flush(c: Canvas) {
        val n = n
        this.n = 0
        if (n == 0) return
        if (Build.VERSION.SDK_INT >= 29 || !c.isHardwareAccelerated) {
            c.drawVertices(Canvas.VertexMode.TRIANGLES, n * 8, verts, 0, texs, 0, tints, 0, corners, 0, n * 6, chipPaint)
        } else for (k in 0 until n) {
            // Hardware canvases cannot draw triangles before Android 10; there flakes do not turn.
            val v = k * 8
            val x = (verts[v] + verts[v + 4]) / 2
            val y = (verts[v + 1] + verts[v + 5]) / 2
            val r = kotlin.math.hypot(verts[v] - x, verts[v + 1] - y) * 0.707f
            src.set(texs[v].toInt(), texs[v + 1].toInt(), texs[v + 4].toInt(), texs[v + 5].toInt())
            dst.set(x - r, y - r, x + r, y + r)
            oldPaint.alpha = tints[k * 4] ushr 24
            c.drawBitmap(atlas, src, dst, oldPaint)
        }
    }

    /** Prepared outline of one object's snow, relative to the object, so moving it costs nothing. */
    private inner class Picture(s: SnowSurface) {
        val path = Path()
        val layer = Layer()
        val relief = Relief(u)
        private var light = false
        private var season = Season.WINTER
        /** Smoothed heights, for placing single pieces. */
        var tops = FloatArray(0)
        val shader = BitmapShader(shade, Shader.TileMode.REPEAT, Shader.TileMode.MIRROR)
        var h = FloatArray(0)
        var blocked = BooleanArray(0)
        var drop: FloatArray? = null
        var width = 0f
        var builtAt = 0f
        var top = 0f
        var bottom = 0f

        init {
            // The shade is anchored to the object, so it travels with the snow.
            val k = (if (s.walls) 1.1f else 0.62f) * u
            matrix.setScale(k, k)
            matrix.postTranslate(-(s.id % 89) * 37f * u, -TEX_H * k * (if (s.walls) 0.5f else 0.35f))
            shader.setLocalMatrix(matrix)
        }

        /** Visible changes are redrawn at once; the slow growth from single flakes a few times per second. */
        fun outdated(s: SnowSurface, now: Float, lively: Boolean): Boolean {
            if (light != lightBackground || season != this@SnowRenderer.season || drop !== s.drop || width != s.width || h.size != s.columns) return true
            var d = 0f
            for (i in h.indices) {
                if (blocked[i] != s.blocked[i]) return true
                d = max(d, abs(h[i] - s.h[i]))
            }
            return d > (if (lively) 0.1f else if (season.art != null) 0.35f else 0.75f) * u || (d > 0.03f * u && (now - builtAt > 0.6f || now < builtAt))
        }

        fun build(s: SnowSurface, now: Float) {
            val n = s.columns
            if (h.size != n) { h = FloatArray(n); blocked = BooleanArray(n) }
            System.arraycopy(s.h, 0, h, 0, n)
            System.arraycopy(s.blocked, 0, blocked, 0, n)
            drop = s.drop; width = s.width; builtAt = now; light = lightBackground; season = this@SnowRenderer.season
            layer.invalidate()
            top = Float.MAX_VALUE; bottom = -Float.MAX_VALUE
            path.rewind()
            relief.clear()
            if (soft.size < n) { soft = FloatArray(n); temp = FloatArray(n) }
            // Blur only for drawing; the simulation keeps its own heights.
            System.arraycopy(h, 0, soft, 0, n)
            for (pass in 0 until 3) {
                for (i in 0 until n) temp[i] = (soft[max(0, i - 1)] + 2 * soft[i] + soft[min(n - 1, i + 1)]) * 0.25f
                val t = soft; soft = temp; temp = t
            }
            if (season.art != null) {
                tops = soft.copyOf(n)
                // The body only fills the gaps deep inside.
                for (k in 0 until n) soft[k] = max(0f, soft[k] - 3 * u)
            }
            val least = 0.5f * u
            if (season.art != null) for (q in 0 until n) if (tops[q] > 0.2f * u && !blocked[q]) {
                top = min(top, drop!![q] - tops[q]); bottom = max(bottom, drop!![q])
            }
            var i = 0
            while (i < n) {
                if (soft[i] < least || s.blocked[i]) { i++; continue }
                val a = i
                while (i < n && soft[i] >= least && !s.blocked[i]) i++
                if (i - a < 3) continue
                for (q in a until i) { top = min(top, s.drop[q] - soft[q]); bottom = max(bottom, s.drop[q]) }
                drift(path, s, a, i)
                if (season.art == null) relief.add(a, i, n, s.cell, leftEnd(s, a), rightEnd(s, i), !s.walls, { s.drop[it] - soft[it] }, { s.drop[it] + sag(s, it) })
            }
        }
    }

    private fun drawDeposit(c: Canvas, s: SnowSurface, w: SnowWorld, lively: Boolean) {
        val p = s.picture as? Picture ?: Picture(s).also { s.picture = it }
        if (p.outdated(s, w.time, lively)) p.build(s, w.time)
        val art = season.art
        if ((if (art != null) p.bottom < p.top else p.path.isEmpty) || s.y + p.bottom <= 0 || s.y + p.top >= w.height + 20 * u) return
        c.save()
        c.translate(s.x, s.y)
        // Room for the overhang at both ends, the sagging lower edge and the outline.
        val m = ((if (art != null) art.pileMax * 1.5f + 2 else 6f) * u).toInt() + 1
        p.layer.draw(c, -m, p.top.toInt() - m, s.width.toInt() + 1 + m, p.bottom.toInt() + 1 + (if (art != null) m else m + (7 * u).toInt())) {
            if (art != null) { pile(it, p, s, art); return@draw }
            p.relief.drawShadow(it)
            rim.alpha = ((if (lightBackground) 150 else 70) * opacity).toInt()
            it.drawPath(p.path, rim)
            body.shader = p.shader
            body.alpha = (255 * opacity).toInt()
            it.drawPath(p.path, body)
            p.relief.drawShade(it, p.path)
        }
        c.restore()
    }

    /**
     * Single pieces lying on each other. Each has a fixed place and shows once the deposit is high enough there,
     * so piles grow, shrink and get swept without anything flickering.
     */
    private fun pile(c: Canvas, p: Picture, s: SnowSurface, art: PieceArt) {
        if (!p.path.isEmpty) {
            body.shader = null
            body.color = art.inside(lightBackground)
            body.alpha = (255 * opacity).toInt()
            c.drawPath(p.path, body)
        }
        val across = art.pileMin * 0.97f * u
        val up = art.pileMin * 0.6f * u
        val deep = art.pileMin * 3 * u
        val count = (s.width / across).toInt().coerceAtLeast(1)
        var most = 0f
        for (t in p.tops) most = max(most, t)
        // Only the uppermost pieces of a thick pile can be seen.
        room(count * (min(most, deep) / up + 3).toInt())
        val row = if (lightBackground) 0 else 1
        for (k in 0 until count) {
            val x = (k + 0.5f + 0.7f * (noise(s.id, k, -1) - 0.5f)) * s.width / count
            val col = (x / s.cell).toInt().coerceIn(0, s.columns - 1)
            if (p.blocked[col]) continue
            val h = p.tops[col]
            var j = max(0, ((h - deep) / up).toInt())
            while (true) {
                val y = 0.25f * u + up * (j + 0.77f * noise(s.id, k, j * 5))
                if (y - 0.77f * up > h) break
                if (y <= h) {
                    val r = (art.pileMin + (art.pileMax - art.pileMin) * noise(s.id, k, j * 5 + 1)) * u
                    val a = noise(s.id, k, j * 5 + 2) * 6.283f
                    // Seen from the side, a lying piece looks flat.
                    val flat = 0.42f + 0.33f * noise(s.id, k, j * 5 + 3)
                    val co = cos(a) * r
                    val si = sin(a) * r
                    // Shade that keeps the hue: red darkens least.
                    val g = 206 + (49 * noise(s.id, k, j * 5 + 4)).toInt()
                    val tint = ((255 * opacity).toInt() shl 24) or ((255 + g) / 2 shl 16) or (g shl 8) or min(255, g + 8)
                    piece(x, p.drop!![col] - y, co, si * flat, -si, co * flat, r, ((a * 1000).toInt() + k) % CHIPS, row, tint)
                }
                j++
            }
        }
        flush(c)
    }

    /** Fixed pseudo-random value from 0 to 1. */
    private fun noise(id: Long, a: Int, b: Int): Float {
        var x = id.toInt() * 374761393 + a * 668265263 + b * 1274126177
        x = (x xor (x ushr 13)) * 1274126177
        x = (x xor (x ushr 16)) * 668265263
        return ((x ushr 8) and 0xFFFF) / 65536f
    }

    /** How far snow hangs below the object's edge; grows with thickness and varies along it. */
    private fun sag(s: SnowSurface, i: Int): Float {
        if (season.art != null) return 0f
        val p = i * s.cell / u + (s.id % 97) * 11f
        return min(4.5f * u, soft[i] * 0.4f) * (0.65f + 0.35f * sin(p * 0.09f)) + 0.6f * u
    }

    /** Thick ends bulge over the object's sides. */
    private fun leftEnd(s: SnowSurface, a: Int) = a * s.cell - (if (a == 0) min(4 * u, soft[a] * 0.5f) else 0f)
    private fun rightEnd(s: SnowSurface, b: Int) = b * s.cell + (if (b == s.columns) min(4 * u, soft[b - 1] * 0.5f) else 0f)

    /** Adds one connected drift between columns [a, b). */
    private fun drift(path: Path, s: SnowSurface, a: Int, b: Int) {
        val cell = s.cell
        fun cx(i: Int) = (i + 0.5f) * cell
        fun top(i: Int) = s.drop[i] - soft[i]
        fun low(i: Int) = s.drop[i] + sag(s, i)
        val left = leftEnd(s, a)
        val right = rightEnd(s, b)
        val startY = (top(a) + low(a)) / 2
        path.moveTo(left, startY)
        var px = left
        var py = top(a)
        for (i in a until b) {
            val x = cx(i)
            val y = top(i)
            path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
            px = x; py = y
        }
        val endY = (top(b - 1) + low(b - 1)) / 2
        path.quadTo(px, py, (px + right) / 2, (py + top(b - 1)) / 2)
        path.quadTo(right, top(b - 1), right, endY)
        px = right; py = low(b - 1)
        for (i in b - 1 downTo a) {
            val x = cx(i)
            val y = low(i)
            path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
            px = x; py = y
        }
        path.quadTo(px, py, (px + left) / 2, (py + low(a)) / 2)
        path.quadTo(left, low(a), left, startY)
        path.close()
    }

    private fun drawDebug(c: Canvas, w: SnowWorld) {
        for (s in w.surfaces) {
            for (i in 0 until s.columns) {
                if (s.blocked[i]) continue
                val x = s.x + i * s.cell
                c.drawLine(x, s.y + s.drop[i], x + s.cell, s.y + s.drop[i], debugLine)
            }
            c.drawText("#${s.id}", s.x + 2 * u, s.y + 12 * u, debugText)
        }
        for (i in 0 until w.count) if (w.layer[i] > 0)
            c.drawLine(w.px[i], w.py[i], w.px[i] + w.pvx[i] * 0.08f, w.py[i] + w.pvy[i] * 0.08f, debugVector)
    }

    private companion object {
        const val CHIPS = 12
        /** Largest picture size; each further level is half as large. */
        const val PIC = 72
        const val LEVELS = 4
        /** Empty border, so neighbours do not bleed in. */
        const val GAP = 2
        val CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)
        fun slot(level: Int) = (PIC shr level) + 2 * GAP
        fun rowY(level: Int, row: Int): Int {
            var y = 0
            for (l in 0 until level) y += 3 * slot(l)
            return y + (if (row > 0) row * slot(level) else 0)
        }
        const val TEX_W = 512
        const val TEX_H = 160
    }
}
