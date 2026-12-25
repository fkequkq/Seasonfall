package io.github.fkequkq.seasonfall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryFilterTest {
    private fun run(vararg n: NodeBox) = GeometryFilter.filter(n.toList(), 1080, 2400, 3f)

    @Test fun dropsBackgroundsTinyAndOffscreenNodes() {
        assertTrue(run(
            NodeBox(0, 0, 1080, 2400, image = true),
            NodeBox(10, 10, 30, 30, clickable = true),
            NodeBox(100, 2500, 300, 2700, image = true),
            NodeBox(100, 300, 500, 400),
        ).isEmpty())
    }

    @Test fun invisibleCellAroundIconIsDropped() {
        val out = run(NodeBox(540, 740, 795, 1038, clickable = true), NodeBox(580, 750, 755, 925, parent = 0, image = true))
        assertEquals(1, out.size)
        assertEquals(587f, out[0].left, 0.01f)
        assertTrue(out[0].radius > 30f)
    }

    @Test fun nestedCellsAreDroppedThroughPlainGroups() {
        val out = run(
            NodeBox(30, 100, 540, 700, clickable = true),
            NodeBox(40, 110, 530, 690, parent = 0),
            NodeBox(100, 200, 260, 360, parent = 1, image = true),
        )
        assertEquals(1, out.size)
    }

    @Test fun edgeToEdgeRowIsDroppedButItsIconStays() {
        val out = run(NodeBox(0, 420, 1080, 600, clickable = true), NodeBox(77, 468, 159, 550, parent = 0, image = true))
        assertEquals(1, out.size)
        assertTrue(out[0].width < 100)
    }

    @Test fun bubbleStaysAndPlainLabelDoesNot() {
        val out = run(NodeBox(100, 500, 700, 650, clickable = true, text = true), NodeBox(100, 700, 400, 760, text = true))
        assertEquals(1, out.size)
        assertEquals(600f, out[0].width, 0f)
    }

    @Test fun hiddenUpperEdgeAndDuplicatesAreIgnored() {
        assertEquals(1, run(
            NodeBox(100, 300, 300, 500, image = true, topHidden = true),
            NodeBox(400, 300, 600, 500, image = true),
            NodeBox(402, 301, 600, 500, image = true),
        ).size)
    }

    @Test fun cardsOfOurOwnPagesStayWithTheirRowsLeftOut() {
        val out = run(NodeBox(33, 600, 1047, 900, card = true), NodeBox(33, 600, 1047, 750, parent = 0, clickable = true))
        assertEquals(1, out.size)
        assertEquals(54f, out[0].radius, 0.1f)
        assertTrue(out[0].certain)
    }

    @Test fun keyboardIsOneLedge() {
        assertEquals(1, run(NodeBox(0, 1500, 1080, 2400, panel = true)).size)
    }

    @Test fun samplesReportPercentilesAndStayBounded() {
        val s = Samples(4)
        for (i in 1..8) s.add(i.toFloat())
        assertEquals(5f, s.percentile(0f), 0f)
        assertEquals(8f, s.percentile(1f), 0f)
        assertEquals(8L, s.total())
    }
}
