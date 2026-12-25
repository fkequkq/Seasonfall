package io.github.fkequkq.seasonfall

/**
 * Turns the numbers inside accessibility events into content movement. They arrive within about a millisecond,
 * while asking a busy app for positions can take half a second.
 */
class ScrollReader {
    class Move(@JvmField val dx: Float, @JvmField val dy: Float, @JvmField val seconds: Float)

    private class State(var x: Int, var y: Int, var time: Long) { var absolute = false }
    private val states = HashMap<String, State>()

    /**
     * [x], [y]: scroll position reported by the area; many lists always report 0.
     * [dx], [dy]: distance since its previous scroll event, -1/-1 when unknown. Null when nothing moved.
     */
    fun read(area: String, scrolled: Boolean, x: Int, y: Int, dx: Int, dy: Int, time: Long): Move? {
        // Some areas leave the position empty in everything but scroll events.
        if (!scrolled && x <= 0 && y <= 0) return null
        val s = states[area]
        if (s == null) {
            if (states.size > 50) states.clear()
            states[area] = State(x, y, time)
            return if (scrolled) move(dx, dy, 0.1f) else null
        }
        val mx = x - s.x
        val my = y - s.y
        val seconds = if (time - s.time in 1..200) (time - s.time) / 1000f else 0.1f
        s.x = x; s.y = y
        // Once an area has shown real positions, its distances would count the same movement twice.
        if (mx != 0 || my != 0) s.absolute = true
        val m = if (s.absolute) move(mx, my, seconds, known = true) else if (scrolled) move(dx, dy, seconds) else null
        if (m != null || scrolled) s.time = time
        return m
    }

    /** True when the area reports real positions, so its movements are neither late nor repeated. */
    fun exact(area: String) = states[area]?.absolute == true

    /** Content moves against the scroll direction. */
    private fun move(dx: Int, dy: Int, seconds: Float, known: Boolean = false): Move? =
        if (dx == 0 && dy == 0 || !known && dx == -1 && dy == -1) null else Move(-dx.toFloat(), -dy.toFloat(), seconds)
}
