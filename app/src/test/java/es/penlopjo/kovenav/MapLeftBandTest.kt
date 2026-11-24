package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The **left band**: the right edge of what the phone screen hangs from the left, measured by Compose
 * and paid by the camera padding. Today that is the **route line** ([RouteLine], `ui/PhoneRouteLine.kt`),
 * the vertical rail that fills with the ride and labels the POIs with what is left to them.
 *
 * The rule is the same as the top and bottom bands: a container publishes its own measured edge, the
 * band is the **max** of the slots, and `setPadding` is the door that moves the visible center to the
 * **right** of the labels. With the old left padding (the safe inset only), `newLatLngBounds` centered
 * a framed route in the middle of the screen, so the left half of the line ran behind the rail the
 * rider was reading.
 *
 * The phone the field measures: 1080x2400 at 450 dpi, density 3,0. The line card is
 * [KoveSize.LINE_W] (104 dp = 312 px, the floor of `📷 950 m` at `KoveSp.META`, the widest the rail prints)
 * hung at [KoveSpace.LINE_EDGE] (4 dp = 12 px) from the edge — the rail hangs **tight** to the screen
 * edge, the rider's request of 2026-11-29 — so its measured right edge is 324 px; the gap the padding
 * adds is 24 px (8 dp), and the right column rail
 * is `sysBar.right + 52 dp` = 156 px.
 */
class MapLeftBandTest {

    private val w = 1080
    private val sysLeft = 0
    private val sysRight = 156
    private val gap = (KoveSpace.SM * 3f).toInt()
    private val edge = (KoveSize.LINE_W * 3f + KoveSpace.LINE_EDGE * 3f).toInt()

    @Test
    fun `the_band_is_the_widest_left_container_and_closing_it_gives_the_screen_back`() {
        MapLeftBand.reset()
        assertEquals(0, MapLeftBand.edgePx.value)
        MapLeftBand.setSlot(MapLeftBand.SLOT_LINE, edge)
        assertEquals(324, MapLeftBand.edgePx.value)
        // a second left container that reaches further right is the band, not the sum of the two
        MapLeftBand.setSlot("eta-list", 400)
        assertEquals(400, MapLeftBand.edgePx.value)
        MapLeftBand.clearSlot("eta-list")
        assertEquals(324, MapLeftBand.edgePx.value)
        // the line goes out (no marks, no room, or the container leaves the composition): the map is back
        MapLeftBand.clearSlot(MapLeftBand.SLOT_LINE)
        assertEquals(0, MapLeftBand.edgePx.value)
        MapLeftBand.reset()
    }

    /** The padding pays the **card + the gap**, never the card alone: the labels are painted at the
     *  edge of the card, and a route framed with its left end exactly at the card's edge is a route
     *  behind the letters. With nothing on the left, the safe inset is all the padding, so the band
     *  never pushes the map right for nothing. */
    @Test
    fun `the_padding_pays_the_card_plus_the_gap`() {
        MapLeftBand.reset()
        MapLeftBand.setSlot(MapLeftBand.SLOT_LINE, edge)
        assertEquals(348, MapCentre.leftPaddingPx(MapLeftBand.edgePx.value, sysLeft, gap))
        // closed: the inset only, so a closed line never shifts the frame
        MapLeftBand.clearSlot(MapLeftBand.SLOT_LINE)
        assertEquals(0, MapCentre.leftPaddingPx(MapLeftBand.edgePx.value, sysLeft, gap))
        // a band measured before layout (0) pays the system inset, not a phantom card
        MapLeftBand.setSlot(MapLeftBand.SLOT_LINE, 0)
        assertEquals(60, MapCentre.leftPaddingPx(MapLeftBand.edgePx.value, 60, gap))
        MapLeftBand.reset()
    }

    /** The center the route lands at: with the line open, the frame moves **right**, and the map strip
     *  left between the rail and the tile column is wide enough for the words floor (the road must be
     *  seen, not the labels). */
    @Test
    fun `the_line_moves_the_frame_to_the_right`() {
        MapLeftBand.reset()
        val closed = MapCentre.leftPaddingPx(0, sysLeft, gap)
        val xClosed = MapCentre.visibleCenterX(closed, sysRight, w)
        MapLeftBand.setSlot(MapLeftBand.SLOT_LINE, edge)
        val open = MapCentre.leftPaddingPx(MapLeftBand.edgePx.value, sysLeft, gap)
        val xOpen = MapCentre.visibleCenterX(open, sysRight, w)
        assertEquals(462, xClosed)
        assertEquals(636, xOpen)
        assertTrue("la línea mueve el centro a la derecha: $xOpen vs $xClosed", xOpen > xClosed)
        // the center is inside the visible area, and the strip that stays is a map, not a letter box
        assertTrue("el centro cae dentro del area visible", xOpen > open && xOpen < w - sysRight)
        assertTrue("queda carretera entre la línea y la columna de tejas: ${(w - open - sysRight) / 3f} dp",
            w - open - sysRight > KoveSize.WORDS_FLOOR * 1.5f)
        MapLeftBand.reset()
    }

    /** The rail is the room **between** the two measured walls (the bottom of the top band, the top of
     *  the route card), with a gap at each end. Open the layers panel `🗺` and the room shrinks: the
     *  line is painted only when the room is a line a rider reads, and when it is not, the line goes
     *  out and the band gives the room back to the map. */
    @Test
    fun `the_rail_is_the_room_between_the_two_walls`() {
        // walls far apart: the top band closed (the SDK top room), the route card short
        val room = MapCentre.railHeightPx(192, 1700, gap)
        assertTrue("la línea entra entre las dos paredes: $room px", room > KoveScroll.MIN * 3f)
        assertTrue("el rail entero está entre las paredes", 192 + gap + room + gap <= 1700)
        // the layers panel open (1224 px measured in the field) leaves less than a page: no line
        val tight = MapCentre.railHeightPx(1224, 1500, gap)
        assertTrue("con el panel abierto el rail no es una línea: $tight px",
            tight < KoveScroll.MIN * 3f)
        // no route card (the band is -1), the screen bottom is the wall: hiding the chart leaves the room
        assertEquals(2160, MapCentre.railHeightPx(192, -1, gap, 2400))
        assertTrue("sin carta la línea es tan alta como la pantalla bajo la banda",
            MapCentre.railHeightPx(192, -1, gap, 2400) > MapCentre.railHeightPx(192, 1500, gap, 2400))
        // walls closed in: 0, not a negative rail
        assertEquals(0, MapCentre.railHeightPx(1500, 1500, gap, 2400))
        // no screen bottom known (legacy call): no bottom wall, no rail to hang
        assertEquals(0, MapCentre.railHeightPx(192, -1, gap))
    }

    /** The three bands are the walls of one screen: the top band (guidance, panels), the bottom band
     *  (the route card, and the `🛣` block inside it), the left band (the line). The framed route
     *  lands inside the rectangle all four paddings leave, and the rail hangs in the same rectangle,
     *  so the line never runs behind the card and the line never reaches the SDK footer. */
    @Test
    fun `the_three_bands_leave_one_visible_rectangle`() {
        MapTopBand.reset()
        MapBottomBand.reset()
        MapLeftBand.reset()
        MapTopBand.setSlot(MapTopBand.SLOT_GUIDANCE, 700)
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1700)
        MapLeftBand.setSlot(MapLeftBand.SLOT_LINE, edge)
        val top = MapCentre.topPaddingPx(MapTopBand.bandPx.value, 192, 60, gap)
        val bottom = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, 2400, 504, 60, gap)
        val left = MapCentre.leftPaddingPx(MapLeftBand.edgePx.value, sysLeft, gap)
        val rail = MapCentre.railHeightPx(top, MapBottomBand.topPx.value, gap)
        val y = MapCentre.visibleCenterY(top, bottom, 2400)
        val x = MapCentre.visibleCenterX(left, sysRight, w)
        // the rail starts below the top band, ends above the card, and the frame center is inside
        assertTrue("el rail empieza por debajo de la banda de arriba: $rail", rail > 0)
        assertTrue("la carta de ruta no se traga el rail", top + gap + rail + gap <= MapBottomBand.topPx.value)
        assertTrue("el encuadre cae en el rectángulo que las tres bandas dejan",
            x > left && x < w - sysRight && y > top && y < 2400 - bottom)
        MapTopBand.reset()
        MapBottomBand.reset()
        MapLeftBand.reset()
    }

    /** Phone field guiding (1080x2400, density 3): the bottom of the guidance column (top band wall,
     *  1224 px) and the top of the route card (bottom band wall, 1500 px) leave 228 px = **76 dp** of
     *  rail. That is **less** than the 120 dp page floor `KoveScroll.MIN` scrolls pay, so the floor that
     *  kept the line from painting is the old page floor — the field symptom the rider reported ("la
     *  línea de la izquierda no se pinta"). The line's own floor `KoveScroll.LINE` (2 rows of `BAR_ROW`:
     *  the rider dot and one mark) paints it, and the rail takes the whole room, so the marks spread
     *  over the available vertical line. */
    @Test
    fun `the_room_guiding_leaves_is_enough_for_the_line`() {
        // Phone field guiding: the guidance column bottom is the top wall, the route card top is the bottom wall.
        val roomDp = MapCentre.railHeightPx(1224, 1500, 24, 2400) / 3f
        val closedCardRoomDp = MapCentre.railHeightPx(1224, -1, 24, 2400) / 3f
        assertTrue("la carta cerrada devuelve la sala de abajo a la línea", closedCardRoomDp > roomDp)
        assertEquals(76f, roomDp, 0.5f)
        assertTrue("el suelo viejo de las páginas (120 dp) no pintaba la línea", roomDp < KoveScroll.MIN)
        assertTrue("el suelo de la línea (2 filas de raíl) sí la pinta", roomDp >= KoveScroll.LINE)
        val railDp = roomDp
        val marks = RouteLine.marks(
            listOf(Prediction("a", "Salida", "a"), Prediction("b", "Meta", "b")),
            mapOf("a" to (40.0 to 0.0), "b" to (40.4 to 0.0)),
            listOf(RoadPoi("Gas", "Gas", 40.2, 0.0, "gas", "⛽", 0.0, 100)),
            emptyList(), RouteLine.DEFAULT_KINDS, 0.0, 44.4, listOf(40.0 to 0.0, 40.4 to 0.0),
        )
        // The rider at km 0 drops the start: ahead are ⛽ and 🏁.
        assertEquals(2, marks.size)
        val placed = RouteLine.lay(marks, 44.4, railDp.toInt(), KoveSize.BAR_ROW.toInt())
        // The floor of the line is 2 rows of rail: the `🏁` **opens** the rail at the top row (the rail runs
        // bottom-to-top), and the ⛽ of the middle is **dropped**
        // (the priority `🏁` > `●` > `📷` > el corredor, see `RouteLine.rankOf`), because painting the gas
        // at its own km would put it over the flag. The rider reads the count of what is not painted.
        assertEquals(listOf(RouteLine.DEST), placed.map { it.mark.kind })
        assertEquals("gas", RouteLine.dropped(marks, placed).first().kind)
        // la carta de la línea no pinta resumen de POIs, así que la cuenta no está en la carta
        assertTrue("el raíl pinta las filas que caben en la sala",
            placed.last().y + KoveSize.BAR_ROW <= railDp)
        // Planning (the pill column ends higher, the card keeps its top): the rail is the whole room,
        // not a short row stack, and both rows fit.
        val railPlan = MapCentre.railHeightPx(600, 1700, 24) / 3f
        assertTrue("en planeación la línea es más larga que el tope viejo", railPlan > KoveSize.BAR_ROW * RouteLine.MAX_MARKS)
        val placedPlan = RouteLine.lay(marks, 44.4, railPlan.toInt(), KoveSize.BAR_ROW.toInt())
        assertEquals(2, placedPlan.size)
        // el raíl corre de abajo hacia arriba: la `🏁` abre por arriba, el ⛽ del medio cae por debajo
        assertEquals(RouteLine.DEST, placedPlan.first().mark.kind)
        assertEquals("gas", placedPlan.last().mark.kind)
    }
}
