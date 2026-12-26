package io.github.fkequkq.seasonfall.physics

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Snow simulation without Android dependencies. Units are px and seconds, y grows downwards;
 * [u] is px per dp. Not thread-safe: call everything from one thread.
 *
 * Airborne snow lives in fixed-size arrays, settled snow only in height fields, so memory is bounded.
 * Snow "mass" is its visible area in px².
 */
class SnowWorld(val u: Float, val config: SnowConfig = SnowConfig(), val capacity: Int = 1100, seed: Long = 1) {
    @JvmField val px = FloatArray(capacity)
    @JvmField val py = FloatArray(capacity)
    @JvmField val pvx = FloatArray(capacity)
    @JvmField val pvy = FloatArray(capacity)
    @JvmField val radius = FloatArray(capacity)
    @JvmField val phase = FloatArray(capacity)
    /** 0 = far (never lands), 1 = middle, 2 = near. */
    @JvmField val layer = ByteArray(capacity)
    @JvmField val fragment = BooleanArray(capacity)
    private val mass = FloatArray(capacity)
    /** Seconds during which a lump that broke loose passes in front of the object it came from. */
    private val slip = FloatArray(capacity)
    var count = 0; private set
    var ambientCount = 0; private set

    private val list = ArrayList<SnowSurface>()
    private val byId = HashMap<Long, SnowSurface>()
    val surfaces: List<SnowSurface> get() = list

    val flies = Fireflies(this)

    /** A shock wave on its way across the screen: its centre, the radius it has reached, and 0..1 of its course. */
    var waveX = 0f; private set
    var waveY = 0f; private set
    var waveR = 0f; private set
    var waveShare = 1f; private set
    val waving get() = waveShare < 1f
    private var waveReach = 1f

    var width = 0f; private set
    var height = 0f; private set
    var time = 0f; private set
    /** Area removed by compaction at the thickness limit; lets tests account for all snow. */
    var compacted = 0f; private set

    /** Sideways gravity, -1..1; positive means the right edge of the screen is lower. */
    var tilt = 0f
        set(v) { field = if (abs(v) < 0.2f) 0f else v.coerceIn(-1f, 1f) }

    private val rng = Random(seed)
    private val shares = FloatArray(16)
    private var shakeX = 0f
    private var shakeY = 0f
    private var clearUntil = -1f
    private var sweptAt = -10f
    private var occlusionDirty = true

    // Snow gathered by the finger. It leaves as whole clods, never as a stream of grains.
    private var handMass = 0f
    private var handX = 0f
    private var handY = 0f
    private var handSide = 1
    private var handSize = 0f
    private var vortexX = 0f
    private var vortexY = 0f
    private var vortexSpin = 0f
    private var vortexLife = 0f

    // Broad phase: surface indices by vertical strip.
    private val stripW = 48 * u
    private var strips = Array(1) { IntArray(MAX_PER_STRIP) }
    private var stripCount = IntArray(1)

    private fun rnd(a: Float, b: Float) = a + (b - a) * rng.nextFloat()

    // ---- Scene ---------------------------------------------------------------------------

    fun resize(w: Float, h: Float) {
        if (w == width && h == height) return
        width = w; height = h
        val n = max(1, ceil(w / stripW).toInt())
        strips = Array(n) { IntArray(MAX_PER_STRIP) }
        stripCount = IntArray(n)
        val floor = setSurface(FLOOR_ID, 0f, h, w, 1f, Contours.flat(w, CELL_DP * u), Int.MAX_VALUE, walls = true)
        floor.capScale = 3.2f
        flies.reset()
        for (i in count - 1 downTo 0) kill(i)
    }

    /** Adds an object or updates its place and shape. Existing snow is kept. */
    fun setSurface(
        id: Long, x: Float, y: Float, w: Float, objectHeight: Float, drop: FloatArray, z: Int,
        walls: Boolean = false,
    ): SnowSurface {
        val old = byId[id]
        occlusionDirty = true
        if (old != null) {
            if (old.width != w || !old.drop.contentEquals(drop)) old.reshape(w, drop)
            old.objectHeight = objectHeight; old.z = z
            old.targetX = x; old.targetY = y
            return old
        }
        val s = SnowSurface(id, w, objectHeight, drop, z, walls)
        s.x = x; s.y = y; s.targetX = x; s.targetY = y; s.prevX = x; s.prevY = y
        byId[id] = s
        list += s
        return s
    }

    /** Moves an object; its snow moves with it during the next [advance]. */
    fun moveSurface(id: Long, x: Float, y: Float) {
        val s = byId[id] ?: return
        s.targetX = x; s.targetY = y
    }

    fun surface(id: Long) = byId[id]

    /** True when lying snow or several falling pieces hide part of this area, so a picture would show them instead. */
    fun covers(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        for (s in list) {
            if (s.x > right || s.x + s.width < left) continue
            for (i in 0 until s.columns) {
                if (s.h[i] < 0.5f * u) continue
                val x = s.x + (i + 0.5f) * s.cell
                // Snow hangs a little below the edge it lies on.
                if (x in left..right && s.topAt(i) < bottom && s.y + s.drop[i] + 5 * u > top) return true
            }
        }
        var hidden = 0f
        for (i in 0 until count) if (fragment[i] && px[i] in left..right && py[i] in top..bottom) hidden += 2 * radius[i]
        return hidden > (right - left) * 0.15f
    }

    /** Removes an object. With [release] its snow loses support and falls. */
    /** [carry]: released snow keeps the object's own movement instead of just falling. */
    fun removeSurface(id: Long, release: Boolean = true, carry: Boolean = true) {
        val s = byId.remove(id) ?: return
        list.remove(s)
        occlusionDirty = true
        if (release) shed(s, 0, s.columns, 1f, if (carry) s.vx else 0f, if (carry) s.vy else 0f, 12 * u, force = true)
    }

    fun clearSnow() {
        handMass = 0f
        for (s in list) { s.h.fill(0f); s.spillLeft = 0f; s.spillRight = 0f }
        for (i in count - 1 downTo 0) if (fragment[i]) kill(i)
    }

    /** Starts over, after another kind of matter was chosen. */
    fun restart() {
        clearSnow()
        waveShare = 1f
        for (s in list) { s.held.fill(0f); s.fresh.fill(0f) }
        flies.reset()
        for (i in count - 1 downTo 0) kill(i)
    }

    fun settledMass(): Float { var m = 0f; for (s in list) m += s.mass(); return m }
    /** Snow held by the finger that has not dropped yet. */
    fun carriedMass() = handMass
    fun fragmentMass(): Float { var m = 0f; for (i in 0 until count) if (fragment[i]) m += mass[i]; return m }

    /** A tap on an object knocks part of its snow off. */
    fun knock(id: Long, fraction: Float) {
        val s = byId[id] ?: return
        shed(s, 0, s.columns, fraction, 0f, -40 * u, 45 * u, force = false)
    }

    // ---- Device motion -------------------------------------------------------------------

    /**
     * Latest linear acceleration of the device in m/s², in screen axes (y down), gravity excluded.
     * The value is used by the next [advance] only.
     */
    fun shake(ax: Float, ay: Float) {
        // Keep the strongest sample since the last frame.
        if (ax * ax + ay * ay > shakeX * shakeX + shakeY * shakeY) { shakeX = ax; shakeY = ay }
    }

    private fun applyShake(dt: Float) {
        val a = hypot(shakeX, shakeY)
        if (a < 0.5f) return
        // Loose snow lags behind the device, so it moves the opposite way on screen.
        val kx = -shakeX * 14 * u
        val ky = -shakeY * 14 * u
        for (i in 0 until count) { pvx[i] += kx * dt; pvy[i] += ky * dt }
    }

    /**
     * Clears the screen: all snow breaks loose at once and falls past everything out of the screen, and the
     * snow at the bottom sinks away. New flakes settle again afterwards.
     */
    fun clearAll() {
        if (config.matter.flies) flies.scatter()
        if (time < clearUntil) return
        clearUntil = time + CLEAR_SECONDS
        handMass = 0f
        for (s in list) if (!s.walls) {
            shed(s, 0, s.columns, 1f, 0f, 40 * u, 16 * u, force = true)
            for (i in 0 until s.columns) { compacted += s.h[i] * s.cell; s.h[i] = 0f; s.held[i] = 0f }
            s.spillLeft = 0f; s.spillRight = 0f
        }
        for (i in 0 until count) if (fragment[i]) slip[i] = PASS
    }

    private fun sinkFloor(dt: Float) {
        if (time >= clearUntil) return
        val keep = if (clearUntil - time < 0.1f) 0f else 1 - min(1f, dt * 5)
        for (s in list) if (s.walls) for (i in 0 until s.columns) {
            compacted += s.h[i] * (1 - keep) * s.cell
            s.h[i] *= keep; s.held[i] = 0f
        }
    }

    /** Beyond about 40 degrees the layer loses its grip and breaks away in lumps. */
    private fun applyTilt(dt: Float) {
        val over = abs(tilt) - TILT_GRIP * config.stability
        if (over <= 0) return
        val side = if (tilt > 0) 1f else -1f
        for (s in list) shed(s, 0, s.columns, min(0.2f, over * 1.6f * dt), side * 70 * u, 0f, 10 * u, force = false)
    }

    // ---- Simulation ----------------------------------------------------------------------

    /** Advances by a frame. Long frames are clamped and split into bounded sub-steps. */
    /** True while something moves that the eye follows: falling lumps, slumping snow, moving objects, a shake. */
    fun isLively() = motionReason() != 0

    /** 0 calm, 1 shake, 2 falling snow, 3 moving object, 4 sweeping. */
    fun motionReason(): Int {
        if (time < clearUntil) return 1
        if (waving) return 2
        if (config.matter.flies && flies.startled()) return 2
        // Now and then a single lump slips off an edge by itself; that alone does not need a high rate.
        var falling = 0
        for (i in 0 until count) if (fragment[i]) { falling += if (isClod(i)) 3 else 1; if (falling > 9) return 2 }
        for (s in list) {
            if (abs(s.targetX - s.x) + abs(s.targetY - s.y) > 0.5f || abs(s.vx) + abs(s.vy) > 8 * u) return 3
        }
        return if (time - sweptAt < 0.3f) 4 else 0
    }

    fun advance(frameSeconds: Float) {
        if (width <= 0) return
        val total = frameSeconds.coerceIn(0f, 0.05f)
        if (total == 0f) return
        // Quiet snowfall needs no fine steps. The tolerance absorbs display timing jitter.
        val limit = if (isLively()) MAX_STEP else MAX_STEP * 2
        val steps = max(1, ceil(total / limit - 0.05f).toInt())
        val dt = total / steps
        for (k in 0 until steps) step(dt, 1f / (steps - k))
        shakeX = 0f; shakeY = 0f
    }

    private fun step(dt: Float, motionShare: Float) {
        time += dt
        moveSurfaces(dt, motionShare)
        if (occlusionDirty) updateOcclusion()
        buildStrips()
        applyShake(dt)
        sinkFloor(dt)
        applyTilt(dt)
        if (waving) spreadWave(dt)
        spawnAmbient()
        updateVortex(dt)
        moveParticles(dt)
        for (s in list) relax(s, dt)
        if (config.matter.flies) flies.step(dt)
    }

    private fun moveSurfaces(dt: Float, share: Float) {
        val threshold = 700 * u * config.stability
        for (s in list) {
            s.prevX = s.x; s.prevY = s.y
            s.x += (s.targetX - s.x) * share
            s.y += (s.targetY - s.y) * share
            if (s.x != s.prevX || s.y != s.prevY) occlusionDirty = true
            val nvx = (s.x - s.prevX) / dt
            val nvy = (s.y - s.prevY) / dt
            val jerk = hypot(nvx - s.vx, nvy - s.vy)
            if (jerk > threshold) {
                val frac = min(0.5f, (jerk - threshold) / (2500 * u) * 10 * dt)
                shed(s, 0, s.columns, frac, s.vx * 0.6f, s.vy * 0.6f - 20 * u, 4 * u, force = false)
            }
            val k = min(1f, dt * 25)
            s.vx += (nvx - s.vx) * k
            s.vy += (nvy - s.vy) * k
        }
    }

    /** A ledge hidden behind a higher object cannot hold snow. */
    private fun updateOcclusion() {
        occlusionDirty = false
        for (a in list) {
            a.blocked.fill(false)
            if (a.walls) continue
            for (b in list) {
                if (b === a || b.walls || b.z <= a.z) continue
                if (b.x > a.x + a.width || b.x + b.width < a.x || b.y > a.y + a.objectHeight) continue
                for (i in 0 until a.columns) {
                    val x = a.x + (i + 0.5f) * a.cell
                    val j = ((x - b.x) / b.cell).toInt()
                    if (x < b.x || j >= b.columns) continue
                    val y = a.y + a.drop[i]
                    if (y > b.y + b.drop[j] && y < b.y + b.objectHeight) a.blocked[i] = true
                }
            }
            var i = 0
            while (i < a.columns) {
                if (!a.blocked[i]) { i++; continue }
                val start = i
                while (i < a.columns && a.blocked[i]) i++
                shed(a, start, i, 1f, a.vx, a.vy, 4 * u, force = true)
            }
        }
    }

    private fun buildStrips() {
        stripCount.fill(0)
        for (k in list.indices) {
            val s = list[k]
            if (s.x > width || s.x + s.width < 0) continue
            val a = (s.x / stripW).toInt().coerceIn(0, strips.size - 1)
            val b = ((s.x + s.width) / stripW).toInt().coerceIn(0, strips.size - 1)
            for (c in a..b) if (stripCount[c] < MAX_PER_STRIP) strips[c][stripCount[c]++] = k
        }
    }

    private fun spawnAmbient() {
        val target = min((config.flakeCount * config.matter.amount).toInt(), capacity / 2)
        // The first fill covers the whole screen; later flakes enter from above.
        val fill = ambientCount == 0
        var budget = if (fill) target else 6
        while (ambientCount < target && budget-- > 0 && count < capacity) {
            val i = count++
            ambientCount++
            fragment[i] = false
            resetFlake(i)
            if (fill) py[i] = rnd(-0.1f, 0.9f) * height
        }
        if (ambientCount > target) for (i in count - 1 downTo 0) if (!fragment[i]) {
            kill(i); if (ambientCount <= target) break
        }
    }

    private fun resetFlake(i: Int) {
        val q = rng.nextFloat()
        val l = if (q < 0.4f) 0 else if (q < 0.8f) 1 else 2
        layer[i] = l.toByte()
        val r = config.matter.sizes.let { rnd(it[l * 2], it[l * 2 + 1]) }
        radius[i] = r * config.sizeScale * u
        mass[i] = PI.toFloat() * radius[i] * radius[i]
        phase[i] = rnd(0f, 6.283f)
        slip[i] = 0f
        px[i] = rnd(-0.05f, 1.05f) * width
        py[i] = -radius[i] - rnd(0f, 40f) * u
        pvx[i] = config.wind * u
        pvy[i] = terminal(i)
    }

    /** Falls in front of everything and leaves the screen. */
    private fun passes(i: Int) = slip[i] > PASS / 2

    /** Thrown by a shock wave: also passes everything, but flies in a wide arc first. */
    private fun flung(i: Int) = slip[i] > FLUNG / 2

    private fun terminal(i: Int) =
        if (fragment[i] && !config.matter.lumps && !passes(i)) config.matter.looseFall * (0.75f + 0.5f * phase[i] / 6.283f) * u
        else if (fragment[i]) (135 + 18 * min(5f, radius[i] / u)) * (if (passes(i)) 2.6f else 1f) * u
        else (config.matter.fall + radius[i] / u / config.sizeScale * config.matter.fallBySize) * (0.85f + 0.3f * phase[i] / 6.283f) * config.speedScale * u

    private fun kill(i: Int) {
        if (!fragment[i]) ambientCount--
        val l = --count
        if (i == l) return
        px[i] = px[l]; py[i] = py[l]; pvx[i] = pvx[l]; pvy[i] = pvy[l]
        radius[i] = radius[l]; phase[i] = phase[l]; layer[i] = layer[l]
        fragment[i] = fragment[l]; mass[i] = mass[l]; slip[i] = slip[l]
    }

    private fun updateVortex(dt: Float) {
        if (vortexLife > 0) {
            vortexLife -= dt
            vortexX += config.wind * u * dt
            vortexY += 18 * u * dt
        } else if (rng.nextFloat() < dt / 7) {
            vortexLife = rnd(2.5f, 5f)
            vortexX = rnd(0.1f, 0.9f) * width
            vortexY = rnd(0.1f, 0.7f) * height
            vortexSpin = rnd(25f, 55f) * (if (rng.nextBoolean()) 1 else -1)
        }
    }

    private fun moveParticles(dt: Float) {
        val gust = wave(time * 0.31f) * 0.6f + wave(time * 0.13f + 1.7f) * 0.8f
        val scale = 1 / (120 * u)
        val vr = 85 * u
        val sway = config.matter.sway * u
        var i = 0
        while (i < count) {
            val oldY = py[i]
            val vt = terminal(i)
            if (fragment[i]) {
                val k = GRAVITY * (if (flung(i)) 2.6f else if (passes(i)) 5f else 1f) * u / vt
                val f = min(1f, k * dt)
                pvy[i] += (vt - pvy[i]) * f
                val swing = if (sway > 0 && !passes(i)) sway * 1.3f * swing(i) else 0f
                pvx[i] += (tilt * vt + swing - pvx[i]) * min(1f, k * (if (flung(i)) 0.12f else 0.45f) * dt)
            } else {
                val depth = 0.55f + 0.35f * layer[i]
                val turb = config.turbulence * 13 * u * depth
                val sx = px[i] * scale
                val sy = py[i] * scale
                // Smooth space-time field plus a private flutter so neighbours do not move in step.
                var tx = (config.wind * (1 + gust)) * u * depth + tilt * vt * 1.5f +
                    turb * (wave(sy * 2.1f + time * 0.7f) + 0.6f * wave(sx * 3.3f - time * 0.9f + sy) +
                        0.7f * wave(time * (0.9f + phase[i] * 0.16f) + phase[i] * 5))
                var ty = vt + turb * 0.45f * wave(sx * 2.4f + time * 0.6f + phase[i])
                if (sway > 0) {
                    // A petal glides sideways and drops at the turning points.
                    val s = swing(i)
                    tx += sway * depth * s
                    ty += vt * 0.35f * (1 - 2 * s * s)
                }
                if (vortexLife > 0) {
                    val dx = px[i] - vortexX
                    val dy = py[i] - vortexY
                    val d2 = (dx * dx + dy * dy) / (vr * vr)
                    if (d2 < 1) {
                        val g = (1 - d2) * min(1f, vortexLife) * vortexSpin * config.turbulence * u / vr * 2
                        tx -= dy * g; ty += dx * g
                    }
                }
                val f = min(1f, 2.4f * dt)
                pvx[i] += (tx - pvx[i]) * f
                pvy[i] += (ty - pvy[i]) * f
            }
            px[i] += pvx[i] * dt
            py[i] += pvy[i] * dt

            if (slip[i] > 0) slip[i] -= dt
            if (layer[i] > 0 && slip[i] <= 0 && config.accumulate && pvy[i] > 0 && land(i, oldY)) {
                if (fragment[i]) { kill(i); continue }
                resetFlake(i)
            } else if (fragment[i]) {
                // Sweeps and shakes may throw snow off the sides; it is gone then.
                if (py[i] > height + 30 * u || flung(i) && py[i] < -40 * u || px[i] < -40 * u || px[i] > width + 40 * u) { kill(i); continue }
            } else {
                if (py[i] > height + radius[i]) resetFlake(i)
                val m = 0.05f * width
                if (px[i] < -m) px[i] += width + 2 * m else if (px[i] > width + m) px[i] -= width + 2 * m
            }
            i++
        }
    }

    /** Position within the side-to-side swing of a petal or leaf, -1..1. */
    fun swing(i: Int) = wave(time * (1.3f + 0.16f * phase[i]) + phase[i] * 7)

    /** Swept test against the snow tops, relative to surface motion. Returns true when absorbed. */
    private fun land(i: Int, oldY: Float): Boolean {
        val x = px[i]
        if (x < 0 || x >= width) return false
        val strip = min(strips.size - 1, (x / stripW).toInt())
        val foot = radius[i] * 0.6f
        val tolerance = 3 * u
        var best: SnowSurface? = null
        var bestCol = 0
        var bestTop = Float.MAX_VALUE
        for (k in 0 until stripCount[strip]) {
            val s = list[strips[strip][k]]
            if (x < s.x) continue
            val c = ((x - s.x) / s.cell).toInt()
            if (c >= s.columns || s.blocked[c]) continue
            val local = s.drop[c] - s.h[c]
            // Being inside the deposit counts as contact: snow may have risen past the particle this step.
            if (oldY + foot - (s.prevY + s.drop[c]) > tolerance || py[i] + foot < s.y + local) continue
            if (s.y + local < bestTop) { bestTop = s.y + local; best = s; bestCol = c }
        }
        val s = best ?: return false
        if (isClod(i)) { shatter(i, s, bestCol, bestTop); return true }
        val m = if (fragment[i]) mass[i] else mass[i] * config.accumulationRate
        deposit(s, bestCol, m, radius[i], limited = !fragment[i])
        return true
    }

    fun isClod(i: Int) = config.matter.lumps && fragment[i] && radius[i] >= CLOD_RADIUS * u

    /** A clod bursts on impact: part stays as a heap, the rest scatters as crumbs. */
    private fun shatter(i: Int, s: SnowSurface, col: Int, top: Float) {
        val m = mass[i]
        val x = px[i]
        val r = radius[i]
        val hit = min(1f, abs(pvy[i] - s.vy) / (220 * u))
        val along = (pvx[i] - s.vx) * 0.12f
        // Snow is light and soft: it slumps where it lands and only a little powder rolls aside.
        val loose = m * (0.1f + 0.14f * hit)
        val crumbs = 3 + rng.nextInt(3)
        var weights = 0f
        for (k in 0 until crumbs) { shares[k] = rnd(0.3f, 1.7f); weights += shares[k] }
        var kept = m - loose
        for (k in 0 until crumbs) {
            val part = loose * shares[k] / weights
            val side = if (k % 2 == 0) 1 else -1
            val ok = emit(x + side * r * rnd(0.2f, 0.9f), top - rnd(1f, 4f) * u,
                s.vx + along + side * rnd(6f, 34f) * (0.5f + 0.5f * hit) * u,
                s.vy - rnd(14f, 36f) * (0.5f + 0.5f * hit) * u, part)
            if (!ok) kept += part
        }
        deposit(s, col, kept, r * 1.5f, limited = false)
    }

    private fun cap(s: SnowSurface, i: Int): Float {
        if (s.capShape.size != s.columns || s.capWidth != s.width) {
            s.capWidth = s.width
            s.capShape = FloatArray(s.columns) { capShape(s, it) }
        }
        return config.maxThickness * s.capScale * u * s.capShape[i]
    }

    /** Slow variation along the object keeps full deposits from looking machine-made. */
    private fun capShape(s: SnowSurface, i: Int): Float {
        val p = i * s.cell / u
        val seed = (s.id % 997) * 1.37f
        if (s.walls) {
            // Long dunes along the bottom of the screen.
            val d = 0.5f + 0.32f * sin(p * 0.019f + seed) + 0.18f * sin(p * 0.043f + seed * 1.9f)
            return 0.3f + 0.7f * d
        }
        val n = 0.5f + 0.28f * sin(p * 0.11f + seed) + 0.22f * sin(p * 0.27f + seed * 2.3f)
        return 0.72f + 0.28f * n
    }

    /** Spreads [m] over a few columns. [limited] deposits shrink as the thickness limit is reached. */
    private fun deposit(s: SnowSurface, col: Int, m: Float, r: Float, limited: Boolean) {
        val w = max(1, (r * 1.7f / s.cell).toInt())
        val a = max(0, col - w)
        val b = min(s.columns - 1, col + w)
        var sum = 0f
        for (i in a..b) if (!s.blocked[i]) sum += kernel(i - col, w)
        if (sum <= 0f) { compacted += m; return }
        for (i in a..b) if (!s.blocked[i]) {
            var add = m * kernel(i - col, w) / sum
            if (limited) {
                val q = min(1f, s.h[i] / cap(s, i))
                compacted += add * q * q
                add *= 1 - q * q
            }
            s.h[i] += add / s.cell
            if (limited) s.fresh[i] += add / s.cell
        }
    }

    private fun kernel(d: Int, w: Int) = 0.5f + 0.5f * cos(PI.toFloat() * d / (w + 1))

    // ---- Settled snow --------------------------------------------------------------------

    private fun relax(s: SnowSurface, dt: Float) {
        val n = s.columns
        val h = s.h
        var bare = s.spillLeft == 0f && s.spillRight == 0f
        if (bare) for (v in h) if (v != 0f) { bare = false; break }
        if (bare) return
        val cell = s.cell
        // Settled snow is held by cohesion. A slope has to exceed the static limit to break loose and
        // then slides until it is below the lower dynamic limit; otherwise nothing moves at all.
        val dynamic = REPOSE * config.stability * cell
        val static = STATIC_REPOSE * config.stability * cell
        val slide = min(0.35f, dt * 9)
        // Flakes merge into a layer; petals and leaves stay where they came down.
        val settle = if (config.matter.lumps) min(0.2f, dt * 2.5f) else 0f
        val fresh = s.fresh
        for (pass in 0 until 2) {
            for (q in 0 until n - 1) {
                val i = if (pass == 0) q else n - 2 - q
                val j = i + 1
                if (s.blocked[i] || s.blocked[j]) { s.sliding[i] = false; continue }
                if (h[i] == 0f && h[j] == 0f) { s.sliding[i] = false; continue }
                val d = (h[i] - s.drop[i]) - (h[j] - s.drop[j])
                val steep = abs(d)
                if (steep > static) s.sliding[i] = true else if (steep <= dynamic) s.sliding[i] = false
                var flow = 0f
                if (s.sliding[i]) {
                    flow = if (d > 0) min(h[i], (d - dynamic) * slide) else -min(h[j], (-d - dynamic) * slide)
                } else if (pass == 0) {
                    // Only snow that has just landed evens out, joining single flakes into a layer.
                    val want = (h[i] - h[j]) * settle
                    flow = if (want > 0) min(want, fresh[i]) else -min(-want, fresh[j])
                    if (flow > 0) { fresh[i] -= flow; fresh[j] += flow } else { fresh[j] += flow; fresh[i] -= flow }
                }
                h[i] = max(0f, h[i] - flow); h[j] = max(0f, h[j] + flow)
            }
        }
        val set = max(0f, 1 - dt * 0.7f)
        val rest = config.maxThickness * 1.1f * u
        for (i in 0 until n) fresh[i] = min(h[i], fresh[i] * set)
        for (i in 0 until n) {
            // A swept heap keeps its outline and only sinks slowly under its own weight where it is high.
            if (s.held[i] > rest) s.held[i] -= (s.held[i] - rest) * min(1f, dt * SINKING)
            val limit = if (s.held[i] > 0) max(rest, s.held[i]) else cap(s, i) * 1.8f
            if (h[i] > limit) {
                val c = (h[i] - limit) * min(1f, dt * 0.8f)
                h[i] -= c; compacted += c * cell
            }
        }
        if (s.walls) return
        s.spillLeft += spill(s, 0, static - max(0f, s.drop[0] - s.drop[1]), dt)
        s.spillRight += spill(s, n - 1, static - max(0f, s.drop[n - 1] - s.drop[n - 2]), dt)
        // Overhanging snow breaks off as a lump, not as a stream.
        val chunk = 48 * u * u
        if (s.spillLeft >= chunk && drip(s, 0, -1, s.spillLeft)) s.spillLeft = 0f
        if (s.spillRight >= chunk && drip(s, n - 1, 1, s.spillRight)) s.spillRight = 0f
    }

    /**
     * Gives snow that a broom has just moved its final shape, at once: too steep parts slide down until the
     * heap has a rounded top. Afterwards nothing moves by itself. Only touched columns [a, b] and what their
     * snow slides onto are affected. [travel] is the length of the stroke in px.
     */
    private fun shape(s: SnowSurface, a: Int, b: Int, travel: Float) {
        val h = s.h
        var from = a
        var to = b
        val steepest = HEAP_SLOPE * min(1f, config.stability) * s.cell
        val top = config.maxThickness * HEAP_HEIGHT * u
        // Takes the point off a peak. Depends on the distance, not on how many touch samples it came in.
        val round = 0.2f * min(1f, travel / (12 * u))
        for (pass in 0 until 120) {
            var worst = 0f
            val first = max(0, from - 1)
            val last = min(s.columns - 2, to)
            for (q in first..last) {
                val i = if (pass % 2 == 0) q else last - (q - first)
                val j = i + 1
                if (s.blocked[i] || s.blocked[j]) continue
                val d = (h[i] - s.drop[i]) - (h[j] - s.drop[j])
                // The higher, the flatter: heaps become domes and grow wide instead of tall.
                val limit = steepest * max(0.04f, 1 - max(h[i], h[j]) / top)
                val excess = if (d > limit) d - limit else if (d < -limit) d + limit else 0f
                var flow = excess * 0.45f
                if (pass < 3 && i in a until b) flow += (h[i] - h[j]) * round
                flow = if (flow > 0) min(flow, h[i]) else -min(-flow, h[j])
                if (abs(flow) < 0.002f * u) continue
                h[i] = max(0f, h[i] - flow); h[j] = max(0f, h[j] + flow)
                worst = max(worst, abs(flow))
                if (i < from) from = i
                if (j > to) to = j
            }
            if (pass >= 3 && worst < 0.02f * u) break
        }
        for (i in from..to) { s.fresh[i] = 0f; s.held[i] = h[i] }
    }

    private fun spill(s: SnowSurface, i: Int, limit: Float, dt: Float): Float {
        val over = s.h[i] - max(0f, limit * 1.2f)
        if (over <= 0) return 0f
        val out = over * min(1f, dt * 8)
        s.h[i] -= out
        return out * s.cell
    }

    private fun drip(s: SnowSurface, col: Int, side: Int, m: Float): Boolean {
        val edge = if (side < 0) s.x - 2 * u else s.x + s.width + 2 * u
        val ok = emit(edge, s.topAt(col) + s.h[col] * 0.5f, s.vx + side * rnd(6f, 24f) * u, s.vy + rnd(0f, 20f) * u, m)
        return ok
    }

    private fun emit(x: Float, y: Float, vx: Float, vy: Float, m: Float): Boolean {
        if (count >= capacity) return false
        val i = count++
        fragment[i] = true
        px[i] = x; py[i] = y
        val limit = 1500 * u
        pvx[i] = vx.coerceIn(-limit, limit); pvy[i] = vy.coerceIn(-limit, limit)
        mass[i] = m
        radius[i] = sqrt(m / PI.toFloat())
        phase[i] = rnd(0f, 6.283f)
        layer[i] = 2
        slip[i] = 0f
        return true
    }

    /** Turns a fraction of the snow in [from, to) into falling clumps. */
    private fun shed(s: SnowSurface, from: Int, to: Int, frac: Float, vx: Float, vy: Float, spread: Float, force: Boolean) {
        val group = max(1, (15 * u / s.cell).toInt())
        val biggest = config.matter.pieceArea * u * u
        val smallest = if (force) 0.3f * u * u else 1.5f * u * u
        var a = from
        while (a < to) {
            val b = min(to, a + group)
            var total = 0f
            for (i in a until b) total += s.h[i]
            total *= s.cell
            var want = total * frac
            // Small expected amounts are released as whole clumps with matching probability.
            if (!force && want > 0 && want < CLOD_AREA * u * u) {
                val clump = min(total, CLOD_AREA * u * u)
                want = if (rng.nextFloat() < want / clump) clump else 0f
            }
            if (want >= smallest) {
                val chunks = ceil(want / biggest).toInt()
                val each = want / chunks
                var sent = 0f
                for (k in 0 until chunks) {
                    val c = a + rng.nextInt(b - a)
                    val ok = emit(s.x + (c + rng.nextFloat()) * s.cell, s.topAt(c) - rnd(0f, 3f) * u,
                        vx * rnd(0.6f, 1.2f) + rnd(-spread, spread), vy * rnd(0.6f, 1.2f), each)
                    if (ok) { sent += each; if (!force) slip[count - 1] = 0.3f }
                }
                val keep = 1 - sent / total
                for (i in a until b) s.h[i] = max(0f, s.h[i] * keep)
            }
            a = b
        }
    }

    // ---- Shock wave ----------------------------------------------------------------------

    /** Sends a shock wave out from (x, y). Whatever it reaches is thrown away from there and leaves the screen. */
    fun blast(x: Float, y: Float) {
        waveX = x; waveY = y; waveR = 0f; waveShare = 0f
        waveReach = max(hypot(max(x, width - x), max(y, height - y)), 1f) + 30 * u
        handMass = 0f
    }

    private fun spreadWave(dt: Float) {
        val before = waveR
        waveShare = min(1f, waveShare + dt / WAVE_SECONDS)
        waveR = waveReach * (1 - (1 - waveShare) * (1 - waveShare))
        // Pieces in the air first: what is thrown up below must not be pushed twice.
        for (i in 0 until count) {
            val dx = px[i] - waveX
            val dy = py[i] - waveY
            val d = hypot(dx, dy)
            // Loose pieces that come off an edge behind the front are caught as well.
            if (d >= waveR || flung(i) || d < before && !fragment[i]) continue
            val n = max(d, 1f)
            val v = force(d) * (if (fragment[i]) 1f else 0.5f + 0.25f * layer[i])
            pvx[i] = dx / n * v; pvy[i] = dy / n * v - 60 * u
            // Flakes only drift aside for a moment; loose pieces are gone for good.
            slip[i] = if (fragment[i]) FLUNG else 0.6f
        }
        val group = max(1, (15 * u / (CELL_DP * u)).toInt())
        for (s in list) {
            var a = 0
            while (a < s.columns) {
                val b = min(s.columns, a + group)
                val x = s.x + (a + b) * 0.5f * s.cell
                val y = s.topAt((a + b) / 2)
                if (hypot(x - waveX, y - waveY) < waveR) fling(s, a, b)
                a = b
            }
            if (!s.walls && hypot(s.x + s.width / 2 - waveX, s.y - waveY) < waveR) { s.spillLeft = 0f; s.spillRight = 0f }
        }
        if (config.matter.flies) flies.blow(waveX, waveY, waveR)
    }

    /** Speed given to something at distance [d]; the wave weakens on its way. */
    private fun force(d: Float) = 760 * u * (1 - 0.45f * min(1f, d / waveReach))

    /** Throws all snow in the columns [a, b) away from the centre of the wave. */
    private fun fling(s: SnowSurface, a: Int, b: Int) {
        var total = 0f
        for (i in a until b) { total += s.h[i]; s.held[i] = 0f; s.fresh[i] = 0f; s.sliding[i] = false }
        if (total <= 0f) return
        total *= s.cell
        var left = total
        val piece = config.matter.pieceArea * u * u
        while (left > 0.4f * u * u) {
            val m = min(left, piece * rnd(0.25f, 1.1f))
            val c = a + rng.nextInt(b - a)
            val x = s.x + (c + rng.nextFloat()) * s.cell
            val y = s.topAt(c) + s.h[c] * rng.nextFloat()
            val dx = x - waveX
            val dy = y - waveY
            val d = max(1f, hypot(dx, dy))
            val v = force(d) * rnd(0.6f, 1.25f)
            val turn = rnd(-0.3f, 0.3f)
            var vx = (dx * cos(turn) - dy * sin(turn)) / d * v
            var vy = (dx * sin(turn) + dy * cos(turn)) / d * v - rnd(60f, 220f) * u
            // Snow on the bottom cannot go down, so it splashes up.
            if (s.walls) { vx *= 0.8f; vy = -v * rnd(0.35f, 0.85f) }
            if (!emit(x, y, vx, vy, m)) break
            slip[count - 1] = FLUNG
            left -= m
        }
        compacted += left
        for (i in a until b) s.h[i] = 0f
    }

    // ---- Sweeping ------------------------------------------------------------------------

    /**
     * Moves a broom from (x0,y0) to (x1,y1) in [dt] seconds. The whole capsule between both samples is
     * tested, so fast strokes leave no gaps. Snow is pushed ahead and heaps up in front of the broom; it only
     * leaves an object by being pushed over its edge.
     */
    fun sweep(x0: Float, y0: Float, x1: Float, y1: Float, dt: Float) {
        val r = config.sweepRadius * u
        if (config.matter.flies) { flies.scare(x0, y0, x1, y1, r + 42 * u, leave = false); return }
        val left = min(x0, x1) - r
        val right = max(x0, x1) + r
        for (s in list) {
            if (s.x > right || s.x + s.width < left) continue
            val cell = s.cell
            val a = max(0, ((left - s.x) / cell).toInt())
            val b = min(s.columns - 1, ((right - s.x) / cell).toInt())
            var pushLeft = 0f
            var pushRight = 0f
            for (i in a..b) {
                if (s.h[i] <= 0f) continue
                val x = s.x + (i + 0.5f) * cell
                val base = s.y + s.drop[i]
                val cut = covered(x, base - s.h[i], base, x0, y0, x1, y1, r)
                if (cut <= 0) continue
                s.h[i] = max(0f, s.h[i] - cut)
                s.held[i] = s.h[i]; s.fresh[i] = 0f
                sweptAt = time
                val side = if (abs(x1 - x0) > 0.5f * u) x1 - x0 else x - x1
                if (side < 0) pushLeft += cut * cell else pushRight += cut * cell
            }
            if (pushLeft > 0) push(s, min(x0, x1) - r, -1, pushLeft, abs(x1 - x0))
            if (pushRight > 0) push(s, max(x0, x1) + r, 1, pushRight, abs(x1 - x0))
        }
        // Flakes in the air only feel a light draught.
        val t = max(dt, 0.001f)
        val limit = 120 * u
        val wx = ((x1 - x0) / t * 0.2f).coerceIn(-limit, limit)
        val wy = ((y1 - y0) / t * 0.2f).coerceIn(-limit, limit)
        for (i in 0 until count) {
            if (fragment[i]) continue
            val d = distance(px[i], py[i], x0, y0, x1, y1)
            if (d < r) {
                val k = (1 - d / r) * 0.4f
                pvx[i] += (wx - pvx[i]) * k
                pvy[i] += (wy - pvy[i]) * k
            }
        }
    }

    /** Ends a gesture: whatever the finger still carries drops. */
    fun endSweep() { if (handMass > 0) dropClod(handMass) }

    /** Collects snow pushed over an edge until there is enough for a clod. */
    private fun gather(m: Float, x: Float, y: Float, side: Int) {
        // Do not drag snow from one object to a distant one.
        if (handMass > 0 && hypot(x - handX, y - handY) > 60 * u) dropClod(handMass)
        if (handMass <= 0f) handSize = rnd(0.5f, 1.4f) * config.matter.pieceArea * u * u
        handX = x; handY = y; handSide = side
        handMass += m
        while (handMass >= handSize) {
            if (!dropClod(handSize)) break
            handSize = rnd(0.5f, 1.4f) * config.matter.pieceArea * u * u
        }
    }

    /** The clod tips over the edge and falls; it is never thrown. */
    private fun dropClod(m: Float): Boolean {
        val r = sqrt(m / PI.toFloat())
        val x = handX + handSide * (r * 0.6f + rnd(0f, 14f) * u)
        if (!emit(x, handY - r * rnd(0.2f, 1.4f), handSide * rnd(6f, 30f) * u, rnd(0f, 20f) * u, m)) return false
        handMass = max(0f, handMass - m)
        return true
    }

    private fun push(s: SnowSurface, front: Float, side: Int, m: Float, travel: Float) {
        // A heap about as wide as it is high, lying just ahead of the bristles.
        val size = max(5 * u, max(sqrt(m) * 1.2f, m / (config.maxThickness * 0.8f * u)))
        val x = front + side * size * 0.8f
        val outside = x < s.x || x >= s.x + s.width
        if (outside && s.walls) { compacted += m; return }
        if (!outside) {
            val col = ((x - s.x) / s.cell).toInt().coerceIn(0, s.columns - 1)
            deposit(s, col, m, size, limited = false)
            val w = (size * 2 / s.cell).toInt() + 2
            shape(s, max(0, col - w), min(s.columns - 1, col + w), travel)
            return
        }
        val edgeCol = if (side < 0) 0 else s.columns - 1
        gather(m, if (side < 0) s.x else s.x + s.width, s.y + s.drop[edgeCol], side)
    }

    /** Length of the vertical span [top, bottom] at [x] that lies inside the finger capsule. */
    private fun covered(
        x: Float, top: Float, bottom: Float, x0: Float, y0: Float, x1: Float, y1: Float, r: Float,
    ): Float {
        val dx = x1 - x0
        var t0 = 0f
        var t1 = 1f
        if (abs(dx) > 1e-3f) {
            val a = (x - r - x0) / dx
            val b = (x + r - x0) / dx
            t0 = max(0f, min(a, b)); t1 = min(1f, max(a, b))
            if (t0 >= t1) return 0f
        } else if (abs(x - x0) >= r) return 0f
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (k in 0..6) {
            val t = t0 + (t1 - t0) * k / 6
            val ox = x0 + dx * t - x
            val half = sqrt(max(0f, r * r - ox * ox))
            val cy = y0 + (y1 - y0) * t
            lo = min(lo, cy - half); hi = max(hi, cy + half)
        }
        return max(0f, min(bottom, hi) - max(top, lo))
    }

    private fun distance(x: Float, y: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        val l = dx * dx + dy * dy
        val t = if (l < 1e-6f) 0f else (((x - x0) * dx + (y - y0) * dy) / l).coerceIn(0f, 1f)
        return hypot(x - x0 - dx * t, y - y0 - dy * t)
    }

    companion object {
        const val FLOOR_ID = -1L
        const val CELL_DP = 2.5f
        /** Lumps at least this large (dp) stay whole in the air and burst on impact. */
        const val CLOD_RADIUS = 3.2f
        private const val CLOD_AREA = 62f
        /** Slope at which an avalanche stops, and the steeper one needed to start it. */
        const val REPOSE = 1f
        const val STATIC_REPOSE = 1.6f
        /** Slope at the foot of a swept heap, a little below what rests by itself. */
        const val HEAP_SLOPE = 0.85f
        /** Swept heaps stop growing in height at this multiple of the usual full thickness. */
        private const val HEAP_HEIGHT = 3f
        /** Share of the extra height that a swept heap loses per second: half of it in about 23 s. */
        private const val SINKING = 0.03f
        /** Sine of the sideways tilt that settled snow withstands. */
        const val TILT_GRIP = 0.64f
        private const val CLEAR_SECONDS = 1.5f
        private const val PASS = 99f
        private const val FLUNG = 400f
        /** Seconds a shock wave takes to cross the screen. */
        private const val WAVE_SECONDS = 1.1f
        private const val GRAVITY = 420f
        private const val MAX_STEP = 1f / 60
        private val WAVE = FloatArray(2048) { sin(it * 2 * PI.toFloat() / 2048) }
        /** Sine from a table: exact enough for drifting flakes and much cheaper. */
        private fun wave(x: Float) = WAVE[floor(x * (2048 / (2 * PI.toFloat()))).toInt() and 2047]
        private const val MAX_PER_STRIP = 96
    }
}
