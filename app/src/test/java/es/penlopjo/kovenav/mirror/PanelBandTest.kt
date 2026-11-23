package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.ui.theme.KoveSp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The band slots the painted panel pays, checked as pure math (no Android window, no density context).
 *
 * The field report of 2026-11-23: **el formato de la TFT difiere mucho de la pantalla del móvil, los
 * paneles se ven grandes y se tapan entre ellos**. The overlaps were layout numbers:
 * - the line card had `weight = 1`, so it filled the band and painted over the route card;
 * - the layers card hung at bottom-end, with the width the route card pays at bottom-start;
 * - the route card had no share cap.
 *
 * The panel band: `bandTop = 128`, `bandBottom = 768`, band height 640 px, panel density 2.0, panel
 * factor 0.7 (the letters floor: the 1.5 mm reading limit measured in `TftPanelOverlay.PANEL_SCALE`,
 * with the head unit pixel pitch 0.1 mm).
 */
class PanelBandTest {

    private val density = 2f
    private val scale = 0.7f
    private val bandH = 640
    private val bandTop = 128

    @Test
    fun `the tile column fits the band in planning and guiding`() {
        // 7 guiding tiles + 6 gaps, and the 6 planning tiles (`N ◎ + − 🗺 🛣`): both must be inside the
        // band, the `■` above the bike-data strip (a tile under the strip is refused by the ring). The
        // `📍` tile is out of the column on **both** surfaces: the chips row has one key, the pill, so
        // the column that the phone draws and the column that is painted are 6/7 tiles
        // (`MapCentreTest`, `tools/ring-keys.ps1`).
        val guiding = PanelBand.tilesColumnPx(density, scale, 7)
        val planning = PanelBand.tilesColumnPx(density, scale, 6)
        assertTrue("guiding column $guiding px must fit the band $bandH", guiding <= bandH)
        assertTrue("planning column $planning px must fit the band $bandH", planning <= bandH)
    }

    @Test
    fun `the line card pays the rail, not the band`() {
        val line = PanelBand.lineCardPx(density, scale)
        // rail (26 dp × 5 rows = 130 dp = 182 px) + **one** META row (the title) + the two SM margins:
        // the card paints no POI summary under the rail, so it pays one letter row
        assertEquals(182f + 1 * 16.8f + 2 * 11.2f, line, 0.1f)
        assertTrue("the line card ($line px) must not fill the band ($bandH px)", line < bandH)
    }

    @Test
    fun `the guidance stack and the route card share fit the band together`() {
        val stack = PanelBand.guidancePx(density, scale)
        val card = PanelBand.routeCardPx(bandH)
        assertTrue("guidance stack $stack px", stack <= bandH)
        // The two slots: guidance top-start, route card bottom-start. If the sum crosses the band,
        // the route card is painted under the line card — the cover the rider reported.
        assertTrue("guidance $stack + route card $card must fit the band $bandH", stack + card <= bandH)
    }

    @Test
    fun `the open layers card pushes the tiles, measured, never budgeted`() {
        // The phone tiles pay the measured panel bottom (`MapTopBand.SLOT_PANEL`). The panel window
        // pays the measured card height the same way.
        val cardH = 178
        val gap = PanelBand.px(density, scale, es.penlopjo.kovenav.ui.theme.KoveSpace.GAP)
        val tilesTop = PanelBand.bandAfterLayers(bandTop, cardH, gap)
        assertTrue("the tiles must start below the open card", tilesTop > bandTop)
        assertEquals(bandTop + cardH + gap.toInt(), tilesTop)
        // Closed card: the tiles start at the band top, no block is paid.
        assertEquals(bandTop, PanelBand.bandAfterLayers(bandTop, 0, 0f))
    }

    @Test
    fun `the letter floor survives the band numbers`() {
        // The scale cannot drop to make the cards fit: a card letter must stay above 1.5 mm at the
        // head unit pitch (0.1 mm/px), which is the field reading that fixed PANEL_SCALE = 0.7.
        val letterPx = PanelBand.px(density, scale, KoveSp.META)
        val mm = letterPx * 0.1f
        assertTrue("card letter ${letterPx}px = ${mm}mm must stay above 1.5 mm", mm >= 1.5f)
    }
}
