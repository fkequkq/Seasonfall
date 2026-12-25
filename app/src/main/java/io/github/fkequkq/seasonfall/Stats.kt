package io.github.fkequkq.seasonfall

import android.os.Process
import android.os.SystemClock
import java.util.Locale

/** Bounded sample window with percentiles. */
class Samples(private val capacity: Int = 600) {
    private val data = FloatArray(capacity)
    private var count = 0L

    @Synchronized fun add(v: Float) { data[(count++ % capacity).toInt()] = v }
    @Synchronized fun clear() { count = 0 }
    @Synchronized fun percentile(p: Float): Float {
        val n = minOf(count, capacity.toLong()).toInt()
        if (n == 0) return Float.NaN
        val s = data.copyOf(n).also { it.sort() }
        return s[((n - 1) * p).toInt()]
    }
    @Synchronized fun total() = count
    fun summary(unit: String): String =
        if (total() == 0L) "无数据"
        else String.format(Locale.US, "p50 %.1f / p95 %.1f / max %.1f %s (n=%d)",
            percentile(.5f), percentile(.95f), percentile(1f), unit, total())
}

/** In-memory diagnostics for the report screen. */
object Stats {
    val frameMs = Samples()
    val physicsMs = Samples()
    val drawMs = Samples()
    val scanMs = Samples()
    val pollMs = Samples()
    /** Frames by cause of their rate, see SnowWorld.motionReason; 5 scrolling or broom in hand, 6 broom gliding. */
    val reasons = IntArray(7)
    /** Diagnostics: the next scan records class and bounds of every element, never its text. */
    @Volatile var listNodes = false
    @Volatile var nodeList = ArrayList<String>()
    @Volatile var rawNodes = 0
    @Volatile var objects = 0
    @Volatile var scene = "-"
    @Volatile var connectedAt = 0L

    private var cpuFrom = Process.getElapsedCpuTime()
    private var wallFrom = SystemClock.elapsedRealtime()
    /** Processor time of the whole app since the last reset, as a share of one core. */
    fun cpuPercent(): Long =
        (Process.getElapsedCpuTime() - cpuFrom) * 100 / (SystemClock.elapsedRealtime() - wallFrom).coerceAtLeast(1)

    fun reset() {
        reasons.fill(0)
        cpuFrom = Process.getElapsedCpuTime(); wallFrom = SystemClock.elapsedRealtime()
        for (s in listOf(frameMs, physicsMs, drawMs, scanMs, pollMs)) s.clear()
    }
}
