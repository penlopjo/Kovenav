package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapTopBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The top band: the bottom edge of what the phone screen hangs from the top, measured by Compose
 * and read by the camera padding. The layers panel is at the top, so the route the rider asks to
 * see has to land **below** it, in the lower part of the map. The top-left guidance stack is a
 * top slot too: the turn card, the radar card and the strip are one column, and closing that column
 * gives the band back.
 *
 * The band is the **max** of the slots (the panel, the pill column, the radar card, the strip): the
 * tallest thing is the wall the route must clear. The padding is what turns that wall into the
 * visible area, and `newLatLngBounds` centers the bounds in the visible area.
 */
class MapTopBandTest {

    @Test
    fun `theBandIsTheTallestSlotAndClosingASlotGivesTheScreenBack`() {
        MapTopBand.reset()
        assertEquals(0, MapTopBand.bandPx.value)
        // The pill column with a results list: 400 px.
        MapTopBand.setSlot(MapTopBand.SLOT_SEARCH_PLANNING, 400)
        assertEquals(400, MapTopBand.bandPx.value)
        // The `🛣` panel is taller: the band is the panel, not the sum.
        MapTopBand.setSlot(MapTopBand.SLOT_PANEL, 850)
        assertEquals(850, MapTopBand.bandPx.value)
        // Closing the panel (the container leaves the composition) gives the screen back to the pill.
        MapTopBand.clearSlot(MapTopBand.SLOT_PANEL)
        assertEquals(400, MapTopBand.bandPx.value)
        // The last container closing gives the whole screen back: the padding falls to the base.
        MapTopBand.clearSlot(MapTopBand.SLOT_SEARCH_PLANNING)
        assertEquals(0, MapTopBand.bandPx.value)
        MapTopBand.reset()
    }

    /**
     * The same phone the field measures (1080x2400 at 450 dpi, so density 3,0, ~800 dp tall): the
     * routes panel of 300 dp from its 96 dp top offset lands its bottom at ~1224 px. The base top
     * padding (the SDK turn card, 64 dp) is 192 px, the status bar 60 px, the bottom padding
     * (168 dp + nav bar) 564 px.
     */
    @Test
    fun `theOpenPanelCentersTheRouteInTheLowerHalf`() {
        val h = 2400
        val base = 192
        val sysTop = 60
        val bottom = 564
        val panelPx = 1224
        val topClosed = MapCentre.topPaddingPx(bandPx = 0, basePx = base, sysBarPx = sysTop, gapPx = 24)
        val topOpen = MapCentre.topPaddingPx(bandPx = panelPx, basePx = base, sysBarPx = sysTop, gapPx = 24)
        assertEquals(252, topClosed)
        // The band is the bottom of the panel (1224 px) plus the 8 dp of gap (24 px), plus the status
        // bar (60 px): 1308 px of padding, so the visible area starts under the panel.
        assertEquals(1308, topOpen)
        val yClosed = MapCentre.visibleCenterY(topClosed, bottom, h)
        val yOpen = MapCentre.visibleCenterY(topOpen, bottom, h)
        // With the panel open, the route centers at 1572 px of 2400: the lower third of the screen,
        // below the panel's own rows. With the panel closed, the middle of what the cards leave.
        assertTrue("la ruta cae en la mitad baja", yOpen > h / 2)
        assertTrue("la ruta sube por encima de la mitad con el panel cerrado", yClosed < h / 2)
        assertTrue("la franja visible existe", yOpen - yClosed > 250)
    }

    @Test
    fun `theGuidanceStackIsATopSlotAndClosesFromTheBand`() {
        MapTopBand.reset()
        MapTopBand.setSlot(MapTopBand.SLOT_GUIDANCE, 220)
        assertEquals(220, MapTopBand.bandPx.value)
        MapTopBand.setSlot(MapTopBand.SLOT_PANEL, 1224)
        assertEquals(1224, MapTopBand.bandPx.value)
        MapTopBand.clearSlot(MapTopBand.SLOT_PANEL)
        assertEquals(220, MapTopBand.bandPx.value)
        MapTopBand.clearSlot(MapTopBand.SLOT_GUIDANCE)
        assertEquals(0, MapTopBand.bandPx.value)
        MapTopBand.reset()
    }

    /** The band is a px number, never negative: a container measured before it is laid out (0) does
     *  not make the padding negative, and the base stays the floor. */
    @Test
    fun `theBandNeverSqueezesTheBasePadding`() {
        val top = MapCentre.topPaddingPx(bandPx = 0, basePx = 192, sysBarPx = 60, gapPx = 24)
        assertTrue(top >= 192 + 60)
        MapTopBand.setSlot(MapTopBand.SLOT_RADAR, 300)
        assertEquals(300, MapTopBand.bandPx.value)
        MapTopBand.reset()
    }

    /**
     * el panel de giros del **SDK** es un slot de la banda: la app pinta su carta de giros y la línea
     * de progreso, y ninguna de las dos puede tocar el panel del SDK, que es del SDK y repinta él. La
     * medida la da la vista del SDK (`trip_pager_container`, carta de giro + siguiente maniobra), y la
     * app deja de pintar su carta y su línea cuando la medida entra en la banda.
     */
    @Test
    fun `the_sdk_card_is_a_slot_the_app_paints_below`() {
        MapTopBand.reset()
        // la carta del SDK medida en la app de giros (px de arriba, sin la barra del sistema)
        MapTopBand.setSlot(MapTopBand.SLOT_SDK, 264)
        assertEquals(264, MapTopBand.bandPx.value)
        assertEquals(264, MapTopBand.slotPx(MapTopBand.SLOT_SDK))
        // la carta de la app empuja más abajo: la banda es la más alta de las dos, no la suma
        MapTopBand.setSlot(MapTopBand.SLOT_GUIDANCE, 480)
        assertEquals(480, MapTopBand.bandPx.value)
        // la guía parada: el SDK retira su carta, y la banda vuelve a ser la app sola
        MapTopBand.clearSlot(MapTopBand.SLOT_SDK)
        assertEquals(480, MapTopBand.bandPx.value)
        assertEquals(0, MapTopBand.slotPx(MapTopBand.SLOT_SDK))
        MapTopBand.clearSlot(MapTopBand.SLOT_GUIDANCE)
        assertEquals(0, MapTopBand.bandPx.value)
        MapTopBand.reset()
    }
}
