package io.github.fkequkq.seasonfall

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs

/** An element inside a scrolling area and where the last full scan saw it. */
class Landmark(val node: AccessibilityNodeInfo, val rect: Rect)

/** Landmarks of one full scan by scrolling area. Every offset is measured against exactly this scan. */
class Landmarks(val byArea: Map<Int, List<Landmark>>)

/**
 * Tells how far a scrolling area has moved since the last full scan by looking at a single element in it.
 * Offsets are absolute, so a lost, late or repeated reading can never add up to an error.
 * Used on its own thread only, so a slow scan does not hold it up.
 */
class ScrollFollower {
    /** [at]: uptime in ms when it was read. */
    class Offset(val area: Int, val dx: Float, val dy: Float, val at: Long)

    private var source: Landmarks? = null
    private var area = 0
    private var current: Landmark? = null
    private val lost = HashSet<Landmark>()
    private var x = 0f
    private var y = 0f
    private var readAt = 0L
    private val now = Rect()

    /**
     * Finds an area that is no longer where [marks] saw it and starts following it. Area [known] has already been
     * followed to ([knownX], [knownY]) and counts only once it leaves that place.
     */
    fun detect(marks: Landmarks, known: Int = 0, knownX: Float = 0f, knownY: Float = 0f): Offset? {
        for ((id, list) in marks.byArea.entries.take(4)) {
            source = marks; area = id; current = null; lost.clear(); readAt = 0
            val fromX = if (id == known) knownX else 0f
            val fromY = if (id == known) knownY else 0f
            x = fromX; y = fromY
            val o = read(list) ?: continue
            if ((abs(o.dx - fromX) >= 2 || abs(o.dy - fromY) >= 2) && confirmed(list, o)) return o
        }
        return null
    }

    /** A single element may also move because a row was inserted or reused; a scroll moves its neighbours as well. */
    private fun confirmed(list: List<Landmark>, o: Offset): Boolean {
        val others = list.filter { it !== current && it !in lost }.sortedBy { distance(it, list) }.take(4)
        if (others.isEmpty()) return true
        for (m in others) {
            if (!m.node.refresh() || !m.node.isVisibleToUser) continue
            m.node.getBoundsInScreen(now)
            if (abs(now.width() - m.rect.width()) > 1 || abs(now.height() - m.rect.height()) > 1) continue
            // It is read a few milliseconds later, so it may be a little further along.
            return abs(now.left - m.rect.left - o.dx) < 90 && abs(now.top - m.rect.top - o.dy) < 90
        }
        return false
    }

    /** Next position of the area found by [detect]; null when none of its elements can be seen any more. */
    fun next(marks: Landmarks): Offset? = if (marks !== source) null else marks.byArea[area]?.let(::read)

    private fun read(list: List<Landmark>): Offset? {
        repeat(6) {
            val m = current ?: list.filter { it !in lost }.minByOrNull { distance(it, list) }.also { current = it } ?: return null
            val ok = m.node.refresh() && m.node.isVisibleToUser
            val time = SystemClock.uptimeMillis()
            if (ok) {
                m.node.getBoundsInScreen(now)
                val dx = (now.left - m.rect.left).toFloat()
                val dy = (now.top - m.rect.top).toFloat()
                val ms = if (readAt == 0L) 40L else (time - readAt).coerceAtLeast(1)
                // Lists reuse elements for other rows; those jump to the opposite end or change size.
                val sameSize = abs(now.width() - m.rect.width()) <= 1 && abs(now.height() - m.rect.height()) <= 1
                if (sameSize && plausible(dx - x, dy - y, ms)) {
                    x = dx; y = dy; readAt = time
                    return Offset(area, dx, dy, time)
                }
            }
            lost += m
            current = null
        }
        return null
    }

    /** Prefers elements that should now be near the middle of the area, because they stay visible longest. */
    private fun distance(m: Landmark, list: List<Landmark>): Float {
        val cx = (list.minOf { it.rect.left } + list.maxOf { it.rect.right }) / 2f
        val cy = (list.minOf { it.rect.top } + list.maxOf { it.rect.bottom }) / 2f
        return abs(m.rect.exactCenterX() + x - cx) + abs(m.rect.exactCenterY() + y - cy)
    }

    companion object {
        /** Up to 15 px per millisecond, plus some room for the start of a movement. */
        fun plausible(dx: Float, dy: Float, ms: Long) = maxOf(abs(dx), abs(dy)) <= 300 + 15f * ms
    }
}
