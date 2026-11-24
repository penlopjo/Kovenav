package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PositionArrow
import es.penlopjo.kovenav.ui.theme.KoveSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rider's position marker: **the arrow**, not Google's blue dot.
 *
 * The two rules the JVM can check are the ones the field cannot: the **heading** a fix is allowed to
 * paint (a parked phone wanders, and an arrow that spins at a stoplight is the bug the rider reads),
 * and the **shape** (the chevron points up = north = rotation 0, so the marker rotation is the road
 * heading, not a screen angle).
 *
 * The size is the design table: the phone map and the Kove panel map paint the same `KoveSize.ARROW`
 * square, so the rider sees one marker on both screens (rule 1, one design table).
 */
class PositionArrowTest {

    @Test
    fun `a bearing is normalized to the marker range`() {
        assertEquals(0f, PositionArrow.normDeg(0f), 0.001f)
        assertEquals(90f, PositionArrow.normDeg(90f), 0.001f)
        assertEquals(270f, PositionArrow.normDeg(-90f), 0.001f)
        assertEquals(10f, PositionArrow.normDeg(370f), 0.001f)
        assertEquals(0f, PositionArrow.normDeg(720f), 0.001f)
        assertEquals(359f, PositionArrow.normDeg(-1f), 0.001f)
    }

    @Test
    fun `a moving fix turns the arrow and a parked one does not`() {
        // 60 km/h is 16,7 m/s: the heading of the fix is the heading the rider carries
        assertEquals(270f, PositionArrow.bearingOf(10f, 270f, 16.7f), 0.001f)
        // a stationary fix (speed 0, the GPS bearing wanders) keeps the heading the arrow had
        assertEquals(270f, PositionArrow.bearingOf(270f, 45f, 0f), 0.001f)
        // walking pace is below the floor: a phone in a pocket at a stoplight does not spin the arrow
        assertEquals(270f, PositionArrow.bearingOf(270f, 120f, PositionArrow.MIN_SPEED_MPS - 0.1f), 0.001f)
        // the floor itself is a moving fix, and the fix's bearing is normalized on the way in
        assertEquals(10f, PositionArrow.bearingOf(270f, 370f, PositionArrow.MIN_SPEED_MPS), 0.001f)
    }

    @Test
    fun `the chevron points up and fits the unit square`() {
        // the tip is the top of the square, the notch is below it: rotation 0 = north = up
        assertTrue("the tip is the top of the square", PositionArrow.pointsUp())
        assertEquals(4, PositionArrow.SHAPE.size)
        PositionArrow.SHAPE.forEach { (x, y) ->
            assertTrue("the point $x,$y is inside the unit square", x in 0f..1f && y in 0f..1f)
        }
        // the tip is on the vertical axis, so the arrow is symmetric around the anchor (0.5, 0.5)
        assertEquals(0.5f, PositionArrow.SHAPE[0].first, 0.001f)
        assertEquals(0.5f, PositionArrow.SHAPE[2].first, 0.001f)
    }

    @Test
    fun `the arrow is a design token, not a painted literal`() {
        // the marker square is the table's number, and it is a control the rider reads, not a hairline
        assertTrue("the arrow square (${KoveSize.ARROW} dp) is bigger than the progress bar", KoveSize.ARROW > KoveSize.BAR_H)
        assertTrue("the arrow square (${KoveSize.ARROW} dp) is smaller than a map tile", KoveSize.ARROW < KoveSize.TILE)
    }
}
