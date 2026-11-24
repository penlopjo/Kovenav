package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PositionArrow
import es.penlopjo.kovenav.ui.theme.KoveSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rider's mark on the **left route line**: the **arrow**, not a disc.
 *
 * What the JVM can fix is the geometry the two canvas painters share: the chevron **points up** (the
 * rail runs bottom-to-top, `RouteLine.slotOf`: km 0 abajo, `🏁` arriba, so up is the direction the ride
 * climbs), the four points are the **table** (they fit the unit square and are symmetric around the
 * anchor), and `scaled` puts the tip at the head of the fill in the px of a canvas — the same numbers
 * the phone Compose canvas and the Kove panel `android.graphics.Path` use (rule 1: one design table,
 * the two surfaces cannot drift).
 *
 * The square is `KoveSize.ARROW` = `MARK_R` twice: the arrow spans the rail column and never reaches
 * the labels, and it is smaller than the row it rides in.
 */
class PositionArrowTest {

    @Test
    fun `the chevron points up`() {
        // tip, right wing, notch, left wing: the tip is the top of the square and the notch is below it
        assertEquals(4, PositionArrow.SHAPE.size)
        assertTrue("the tip is the top of the square", PositionArrow.pointsUp())
        assertEquals(0.5f, PositionArrow.SHAPE[0].first, 0.001f)
        assertEquals(0.5f, PositionArrow.SHAPE[2].first, 0.001f)
        // the wings are below the notch: the arrow is a chevron, not a triangle
        assertTrue("the wings are below the notch", PositionArrow.SHAPE[1].second > PositionArrow.SHAPE[2].second)
        // the shape is symmetric around the vertical axis, so the marker is centred on the rail
        assertEquals(
            PositionArrow.SHAPE[1].first - 0.5f,
            0.5f - PositionArrow.SHAPE[3].first,
            0.001f,
        )
    }

    @Test
    fun `the shape fits the unit square`() {
        PositionArrow.SHAPE.forEach { (x, y) ->
            assertTrue("the point $x,$y is inside the unit square", x in 0f..1f && y in 0f..1f)
        }
    }

    @Test
    fun `scaling puts the tip at the head of the fill`() {
        // a canvas of the rail: cx = 9 px, the head of the fill at y = 100 px, the arrow square 18 px
        val pts = PositionArrow.scaled(9f, 100f, 18f)
        // the tip touches the head of the fill, and the body hangs down into the painted fill
        assertEquals(9f, pts[0].first, 0.001f)
        assertEquals(100f, pts[0].second, 0.001f)
        assertEquals(100f, pts.minOf { it.second }, 0.001f)
        assertEquals(114.4f, pts.maxOf { it.second }, 0.01f)
        // the wings reach the edges of the rail column: the arrow spans the rail, not the labels
        assertEquals(0f, pts.minOf { it.first }, 0.001f)
        assertEquals(18f, pts.maxOf { it.first }, 0.001f)
    }

    @Test
    fun `the arrow is the rail column, not a painted literal`() {
        // the square is the width of the rail column (`MARK_R` twice), so the arrow spans the rail
        assertEquals(KoveSize.MARK_R * 2f, KoveSize.ARROW, 0.001f)
        // it is wider than the bar it rides on, and it fits inside the row the mark occupies
        assertTrue("the arrow (${KoveSize.ARROW} dp) is wider than the bar (${KoveSize.BAR_H} dp)",
            KoveSize.ARROW > KoveSize.BAR_H)
        assertTrue("the arrow (${KoveSize.ARROW} dp) fits the row (${KoveSize.BAR_ROW} dp)",
            KoveSize.ARROW < KoveSize.BAR_ROW)
    }
}
