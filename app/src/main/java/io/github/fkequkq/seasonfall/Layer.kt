package io.github.fkequkq.seasonfall

import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Keeps a drawing as a GPU texture, so repeating it costs one textured rectangle instead of new path geometry.
 * Falls back to drawing directly where that is not available.
 */
class Layer {
    private var node: Any? = null

    /** Marks the drawing as changed. */
    fun invalidate() { if (Build.VERSION.SDK_INT >= 29) (node as RenderNode?)?.discardDisplayList() }

    /** Draws [content], which must stay inside the given bounds, at the canvas origin. */
    inline fun draw(c: Canvas, l: Int, t: Int, r: Int, b: Int, content: (Canvas) -> Unit) {
        if (Build.VERSION.SDK_INT < 29 || !c.isHardwareAccelerated) { content(c); return }
        val n = prepared()
        if (!n.hasDisplayList()) {
            n.setPosition(l, t, r, b)
            val rec = n.beginRecording()
            try { rec.translate(-l.toFloat(), -t.toFloat()); content(rec) } finally { n.endRecording() }
        }
        c.drawRenderNode(n)
    }

    @PublishedApi @RequiresApi(29)
    internal fun prepared(): RenderNode = node as RenderNode?
        ?: RenderNode("snow").also { it.setUseCompositingLayer(true, null); node = it }
}
