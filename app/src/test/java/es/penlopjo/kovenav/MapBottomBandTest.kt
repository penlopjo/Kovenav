package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom band: the top edge of what the phone screen hangs from the bottom, measured by Compose
 * and read by the camera padding. Today that is the **route card** — the only route surface, anchored
 * bottom-left in planning **and** guiding — plus the `🛣` routes block that opens **inside** it
 * (`Calcular` + the 4 rows of the types), which makes the card taller and raises its measured top.
 * The rule it pays is the one [MapTopBand] writes on the top side: **a framed route is framed in the
 * area the rider can see**, and a card of stops on the left is part of what the rider cannot see.
 *
 * The phone is the one the field measures (1080x2400 at 450 dpi, density 3,0): the SDK footer
 * (168 dp) is 504 px, the nav bar 60 px, the 8 dp of gap 24 px. The card is anchored bottom-left, so
 * its top is where its height leaves it, and the room the route has to clear is from that top
 * down to the bottom of the screen.
 */
class MapBottomBandTest {

    private val h = 2400
    private val base = 504   // 168 dp of SDK footer at density 3,0
    private val sysBottom = 60
    private val gap = 24      // 8 dp

    @Test
    fun `theBandIsTheTopmostSlotAndClosingTheCardGivesTheScreenBack`() {
        MapBottomBand.reset()
        assertEquals(-1, MapBottomBand.topPx.value)
        // The card hangs at the bottom of the map column: its measured top is 1500 px.
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1500)
        assertEquals(1500, MapBottomBand.topPx.value)
        // A second bottom container that reaches higher is the band, not the sum of the two.
        MapBottomBand.setSlot("eta-list", 1200)
        assertEquals(1200, MapBottomBand.topPx.value)
        // Closing the taller container leaves the card: the band is the card again.
        MapBottomBand.clearSlot("eta-list")
        assertEquals(1500, MapBottomBand.topPx.value)
        // The card closing (the route is cleared, the container leaves the composition) gives the
        // whole screen back: the padding falls to the footer.
        MapBottomBand.clearSlot(MapBottomBand.SLOT_ROUTE_CARD)
        assertEquals(-1, MapBottomBand.topPx.value)
        MapBottomBand.reset()
    }

    /** The room the padding pays is measured from the container's **top**, not from its bottom: the
     *  card hangs at the bottom, so its bottom edge measures the 16 dp of padding under it, which
     *  is not the room the route has to clear. */
    @Test
    fun `the_room_is_the_card_not_the_gap_under_it`() {
        MapBottomBand.reset()
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1500)
        // The card is drawn from 1500 px to 2352 px (the 16 dp of bottom padding at density 3,0).
        assertEquals(900, MapBottomBand.roomPx(MapBottomBand.topPx.value, h))
        assertEquals(48, h - 2352)
        val pad = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        // 900 px of card + the 24 px of gap, not the 48 px of gap under the card.
        assertEquals(924, pad)
        MapBottomBand.reset()
    }

    /**
     * The center the route lands at, on the phone the field measures: with the card on screen the
     * frame moves **up** (the line is out of the card), and with the card closed it goes back down.
     */
    @Test
    fun `the_card_moves_the_frame_out_of_the_card`() {
        MapBottomBand.reset()
        val top = MapCentre.topPaddingPx(bandPx = 0, basePx = 192, sysBarPx = 60, gapPx = 24)
        val closed = MapCentre.bottomPaddingPx(-1, h, base, sysBottom, gap)
        assertEquals(564, closed)
        val yClosed = MapCentre.visibleCenterY(top, closed, h)
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1500)
        val open = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        val yOpen = MapCentre.visibleCenterY(top, open, h)
        assertTrue("la carta sube el encuadre por encima de la carta: $yOpen vs $yClosed",
            yOpen < yClosed)
        assertTrue("la carta mueve el encuadre mas de una fila de la tarjeta", yClosed - yOpen > 150)
        // The visible area exists: the center is inside the padded rectangle.
        assertTrue("el centro cae dentro del area visible", yOpen > top && yOpen < h - open)
        MapBottomBand.reset()
    }

    /** A card that reaches half the screen cannot take the whole visible area: the padding is capped,
     *  because a padding that swallows the screen makes `newLatLngBounds` answer a degenerate zoom. */
    @Test
    fun `a_card_of_more_than_half_the_screen_leaves_a_visible_area`() {
        MapBottomBand.reset()
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1000)
        val pad = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        assertEquals(1200, pad)
        val top = MapCentre.topPaddingPx(bandPx = 0, basePx = 192, sysBarPx = 60, gapPx = 24)
        assertTrue("quedan px visibles para encuadrar", h - top - pad > 0)
        MapBottomBand.reset()
    }

    /**
     * The two bands are the walls the route fits between: the layers panel `🗺` is at the top (1224 px
     * measured in the field), the route card is at the bottom (1500 px). The route lands between them,
     * and the strip that is left is where it is framed.
     */
    @Test
    fun `the_route_fits_between_the_panel_and_the_card`() {
        MapBottomBand.reset()
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1500)
        val top = MapCentre.topPaddingPx(bandPx = 1224, basePx = 192, sysBarPx = 60, gapPx = 24)
        val bottom = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        val y = MapCentre.visibleCenterY(top, bottom, h)
        assertEquals(1308, top)
        assertEquals(924, bottom)
        // The strip the two walls leave, and the center inside it: below the panel's rows, above
        // the card's rows.
        assertTrue("la franja entre las dos paredes existe", top < h - bottom)
        assertTrue("el encuadre cae entre el panel y la carta: $y",
            y > top && y < h - bottom)
        MapBottomBand.reset()
    }

    /** `🛣` opens the routes block **inside** the card: `Calcular` and the 4 rows of the types make
     *  the card **taller**, so its measured top rises, and the framed route has to clear the rows of
     *  the route types, not only the stops. Closing the block gives the room back, and clearing the
     *  route gives the whole screen back: the card exists in **both** modes, so this is the band a
     *  rider guiding sees. */
    @Test
    fun `the_routes_block_inside_the_card_raises_the_band`() {
        MapBottomBand.reset()
        // Stops only: a short card, its top measured at 1700 px.
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1700)
        val stops = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        assertEquals(724, stops)
        // `🛣` open, inside the **same** card: `Calcular` + the 4 rows of the types.
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 1380)
        val block = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        assertEquals(1044, block)
        assertTrue("la banda sube con el bloque de rutas: $block vs $stops", block > stops)
        // The route is framed between the layers panel (the top wall) and the routes block (bottom).
        val top = MapCentre.topPaddingPx(bandPx = 1224, basePx = 192, sysBarPx = 60, gapPx = 24)
        val y = MapCentre.visibleCenterY(top, block, h)
        assertTrue("el encuadre cae entre el panel y el bloque: $y", y > top && y < h - block)
        MapBottomBand.clearSlot(MapBottomBand.SLOT_ROUTE_CARD)
        assertEquals(-1, MapBottomBand.topPx.value)
        MapBottomBand.reset()
    }

    /**
     * la carta de tiempo/llegada del SDK es la pared de abajo cuando la app no tiene carta de ruta:
     * su top se mide en px de la raíz, la línea para antes de ella, y la cámara deja el hueco del
     * panel. La carta del SDK es más corta que la base del footer, así que la cámara paga el footer
     * (nav bar incluido), y la línea deja un gap sobre la carta.
     */
    @Test
    fun `the_sdk_eta_card_is_the_bottom_wall_the_line_stops_at`() {
        MapBottomBand.reset()
        MapBottomBand.setSlot(MapBottomBand.SLOT_SDK, 2064)
        assertEquals(2064, MapBottomBand.topPx.value)
        assertEquals(2064, MapBottomBand.slotPx(MapBottomBand.SLOT_SDK))
        val topBand = 515
        val rail = MapCentre.railHeightPx(topBand, MapBottomBand.topPx.value, gap, h)
        // top band + gap + rail = SDK card top - gap: 515 + 24 + 1501 = 2040, 24 px antes de 2064.
        assertEquals(1501, rail)
        assertEquals(2040, topBand + gap + rail)
        val pad = MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap)
        assertEquals(564, pad)
        MapBottomBand.clearSlot(MapBottomBand.SLOT_SDK)
        assertEquals(-1, MapBottomBand.topPx.value)
        MapBottomBand.reset()
    }

    /** No card on screen: the band is not a band, and the SDK footer stays the bottom padding. */
    @Test
    fun `with_no_card_the_footer_is_the_padding`() {
        MapBottomBand.reset()
        assertEquals(564, MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap))
        assertEquals(564, MapCentre.bottomPaddingPx(-1, h, base, sysBottom, gap))
        // A card measured before it is laid out (0) pays the whole screen, and the cap keeps the
        // visible area: the band is never a padding that swallows the map.
        MapBottomBand.setSlot(MapBottomBand.SLOT_ROUTE_CARD, 0)
        assertEquals(1200, MapCentre.bottomPaddingPx(MapBottomBand.topPx.value, h, base, sysBottom, gap))
        MapBottomBand.reset()
    }
}
