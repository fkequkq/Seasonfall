package io.github.fkequkq.seasonfall

import io.github.fkequkq.seasonfall.physics.UiBox
import kotlin.math.abs
import kotlin.math.min

/** Raw interface node. [parent] is an index into the same list, or -1. */
class NodeBox(
    @JvmField val left: Int, @JvmField val top: Int, @JvmField val right: Int, @JvmField val bottom: Int,
    @JvmField val parent: Int = -1,
    @JvmField val clickable: Boolean = false,
    @JvmField val image: Boolean = false,
    @JvmField val text: Boolean = false,
    @JvmField val editable: Boolean = false,
    /** Whole windows such as the keyboard. */
    @JvmField val panel: Boolean = false,
    /** The upper edge is cut off by a scrolling area, so there is no visible ledge. */
    @JvmField val topHidden: Boolean = false,
    @JvmField val scrollers: IntArray = UiBox.NO_SCROLLERS,
    /** A [Card] of our own pages, whose shape is known. */
    @JvmField val card: Boolean = false,
) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Picks nodes that look like separate objects. Works on structure only and never sees text content.
 * Nodes are in drawing order, parents before children.
 */
object GeometryFilter {
    fun filter(nodes: List<NodeBox>, screenW: Int, screenH: Int, density: Float): List<UiBox> {
        val screen = screenW.toLong() * screenH
        val kept = ArrayList<Int>()
        // A clickable cell around an icon or bubble is a touch target, not something visible.
        val holdsObject = BooleanArray(nodes.size)
        for (i in nodes.indices.reversed()) {
            val n = nodes[i]
            val wide = n.width >= screenW * 0.92f
            val big = n.width.toLong() * n.height > screen * 0.45
            val small = n.width < 22 * density || n.height < 18 * density
            val outside = n.right <= 0 || n.left >= screenW || n.bottom <= 0 || n.top >= screenH
            val candidate = n.image || n.editable || n.clickable
            var keep = n.panel || (candidate && !big && !small && !outside)
            // Rows from edge to edge have no visible sides; a wide picture or input field does have a top edge.
            if (keep && wide && !n.panel && !n.image && !n.editable) keep = false
            if (keep && holdsObject[i] && !n.image && !n.editable && !n.panel) keep = false
            if (n.card && !outside) keep = true
            if (keep || holdsObject[i]) if (n.parent >= 0) holdsObject[n.parent] = true
            if (keep && !n.topHidden) kept += i
        }
        kept.reverse()
        val out = ArrayList<UiBox>()
        val chosen = ArrayList<NodeBox>()
        val same = 5 * density
        for (i in kept) {
            val n = nodes[i]
            val twin = chosen.any {
                abs(it.left - n.left) <= same && abs(it.top - n.top) <= same &&
                    abs(it.right - n.right) <= same && abs(it.bottom - n.bottom) <= same
            }
            if (twin) continue
            chosen += n
            out += toBox(n, i, density)
        }
        return out
    }

    private fun toBox(n: NodeBox, z: Int, density: Float): UiBox {
        val w = n.width.toFloat()
        val h = n.height.toFloat()
        val icon = n.image && w <= 110 * density && abs(w - h) < 0.12f * w
        // Launcher icons are drawn slightly inside their bounds.
        val inset = if (icon) 0.04f * w else 0f
        val radius = when {
            n.panel -> 0f
            n.card -> Card.RADIUS * density
            icon -> 0.25f * w
            n.editable -> min(h / 2, 12 * density)
            else -> min(h / 2, 10 * density)
        }
        return UiBox(n.left + inset, n.top + inset, w - 2 * inset, h - 2 * inset, radius, z, n.scrollers, certain = n.image || n.panel || n.card)
    }
}
