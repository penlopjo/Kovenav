package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.LineMark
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
 * production panel factor (the letters floor: the 1.5 mm reading limit documented in `TftPanelScale`,
 * with the head unit pixel pitch 0.1 mm).
 */
class PanelBandTest {

    private val density = 2f
    private val scale = TftPanelScale.PANEL_SCALE
    private val bandH = 640
    private val bandTop = 128

    // Los dos tests flush de cabecera y pie murieron con las funciones flush (foto de campo
    // 2026-12-10 19:22, PantallaNoche.jpg): las piezas de guidance cuelgan ahora de los insets de
    // TftVisibleArea y su relleno es el hueco de diseño; la regla viva de las bandas se testea en
    // MapOverlayLayoutTest.

    @Test
    fun `telemetry hangs just above the flush arrival footer`() {
        val bottomStrip = 256
        val footerHeight = 180
        val gap = 10
        val inset = PanelBand.telemetryBottomInset(bottomStrip, footerHeight, gap)
        // Campo 2026-12-10 21:42 (rider): «la telemetría se pinta debajo del pie de navegación».
        // El pie ya no cuelga flush del lienzo sino del inset de TftVisibleArea, así que la
        // telemetría paga el inset más el pie más el hueco: bottomStrip + footerHeight + gap.
        assertEquals(bottomStrip + footerHeight + gap, inset)
        assertEquals(256, PanelBand.telemetryBottomInset(bottomStrip, 0, gap))
        val telemetryBottom = 1024 - inset
        val footerTop = 1024 - bottomStrip - footerHeight
        assertEquals(gap, footerTop - telemetryBottom)
        val measuredBandBottom = 1024 - bottomStrip - footerHeight
        val actualInset = PanelBand.telemetryBottomInset(1024 - measuredBandBottom - footerHeight, footerHeight, gap)
        assertEquals(footerTop - gap, 1024 - actualInset)
        assertEquals(400, PanelBand.tileAvailableHeight(200, 768, 610, gap))
        assertEquals(568, PanelBand.tileAvailableHeight(200, 768, null, gap))
    }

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
    fun `initial line height covers the fallback rail`() {
        val line = PanelBand.lineCardPx(density, scale)
        // rail (26 dp × 5 rows) + **one** META row (the title) + the card's own
        // padding (`LINE_PAD` twice): the card paints no POI summary under the rail, so it pays one
        // letter row, and the tight inner margin is the token, not a layout number
        assertEquals(
            PanelBand.px(density, scale, KoveSize.BAR_ROW * PanelBand.INITIAL_RAIL_ROWS) +
                PanelBand.px(density, scale, KoveSp.META) +
                2 * PanelBand.px(density, scale, KoveSpace.LINE_PAD),
            line,
            0.1f,
        )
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
        // The production scale must keep a META letter above 1.5 mm at the head unit pitch.
        val letterPx = PanelBand.px(density, scale, KoveSp.META)
        val mm = letterPx * 0.1f
        assertTrue("card letter ${letterPx}px = ${mm}mm must stay above 1.5 mm", mm >= 1.5f)
    }

    @Test
    fun `the production overlay is moderately smaller than the previous calibration`() {
        assertEquals(0.65f, scale, 0.001f)
        assertEquals(57.2f, PanelBand.px(density, scale, KoveSize.TILE), 0.01f)
        assertEquals(15.6f, PanelBand.px(density, scale, KoveSp.META), 0.01f)
        assertTrue(scale < 0.7f)
    }

    @Test
    fun `search ends before the measured route card and regains space when closed`() {
        assertEquals(352, PanelBand.searchHeight(640, 362, 10))
        assertEquals(640, PanelBand.searchHeight(640, null, 10))
        assertEquals(0, PanelBand.searchHeight(640, 5, 10))
    }

    @Test
    fun `guidance stays between measured layers and route cards`() {
        assertEquals(230, PanelBand.guidanceHeight(128, 768, 300, 550, 10))
        assertEquals(640, PanelBand.guidanceHeight(128, 768, null, null, 10))
        assertEquals(0, PanelBand.guidanceHeight(128, 768, 500, 450, 10))
    }

    @Test
    fun `guidance reaches the measured arrival footer unless a route card blocks it`() {
        val footerTop = 844
        val top = 210
        val gap = 10
        val full = PanelBand.guidanceHeight(top, footerTop, null, null, gap)
        assertEquals(634, full)
        assertEquals(824, top + PanelBand.lineHeight(full, 0, gap, gap))
        assertEquals(380, PanelBand.guidanceHeight(top, footerTop, null, 600, gap))
        assertEquals(270, PanelBand.guidanceHeight(top, footerTop, 400, 690, gap))
    }

    @Test
    fun `the rail uses all measured room and contracts when cards open`() {
        assertEquals(620, PanelBand.lineHeight(640, 0, 10, 10))
        assertEquals(160, PanelBand.lineHeight(280, 100, 10, 10))
        assertEquals(0, PanelBand.lineHeight(80, 100, 10, 10))
    }

    @Test
    fun `long rail keeps destination and nearby marks at their route positions`() {
        val marks = (1..6).map { km ->
            LineMark("gas", "⛽", "station", km * 5.0, km * 5.0, 0.0)
        } + LineMark(RouteLine.DEST, "🏁", "finish", 36.0, 36.0, 0.0)
        val placed = RouteLine.lay(marks, 36.0, 580, 34, RouteLine.origin(0.0, 36.0))
        assertEquals(8, placed.size)
        assertEquals(RouteLine.DEST, placed.first().mark.kind)
        assertEquals(0, placed.first().y)
        assertEquals(RouteLine.START, placed.last().mark.kind)
        assertEquals(546, placed.last().y)
    }

    @Test
    fun `result pages use complete rows in the measured search area`() {
        assertEquals(1, PanelBand.resultRows(175, 90, 8, 4))
        assertEquals(2, PanelBand.resultRows(188, 90, 8, 4))
        assertEquals(4, PanelBand.resultRows(640, 90, 8, 4))
        assertEquals(1, PanelBand.resultRows(20, 90, 8, 4))
    }

    @Test
    fun `tiles use only complete rows between measured guidance and arrival cards`() {
        val tile = PanelBand.px(density, scale, KoveSize.TILE).toInt()
        val gap = PanelBand.px(density, scale, KoveSpace.GAP).toInt()
        for (height in listOf(180, 300, 400, 640)) {
            val rows = PanelBand.resultRows(height, tile, gap, 7)
            assertTrue(rows * tile + (rows - 1) * gap <= height)
            if (rows < 7) assertTrue((rows + 1) * tile + rows * gap > height)
        }
    }

    @Test
    fun `the burst of the mode announcement pays no band slot`() {
        // The rider's reading of 2026-11-24, after the first fix: *what I see on the TFT is a fixed
        // panel, not a toast; the announcement has to sit over the rest of the elements and last a small
        // time*. The mode card that answered the press was a band slot at the band top, and the band paid
        // it: the radar card, the layers sheet, the tile column and the pill went down. The announcement
        // is a burst painted **over** the band, so the band is not pushed: the slots are checked with no
        // mode block inside them, and the burst box is checked inside the band.
        val boxH = PanelBand.burstBoxPx(density, scale)
        // The two rows are the letters floor, not the caption line the ring canvas used (1,68 mm).
        assertTrue("the mode name letter must read at speed", PanelBand.lettersMm(density, scale, KoveSp.TITLE) >= 1.5f)
        assertTrue("the mode keys letter must read at speed", PanelBand.lettersMm(density, scale, KoveSp.BODY) >= 1.5f)
        assertTrue("the burst box ($boxH px) carries two rows over the floor", boxH > PanelBand.px(density, scale, KoveSp.META))
        // The box is hung at the band centre, and its edges stay inside the band: over the band does not
        // mean over the bike-data strip, where the head unit paints its own dashboard.
        val bandBottom = bandTop + bandH
        val e = PanelBand.burstEdges(boxH, bandTop, bandBottom)
        assertTrue("the burst box starts at ${e.first}, inside the band", e.first >= bandTop.toFloat())
        assertTrue("the burst box ends at ${e.second}, above the bike-data strip", e.second <= bandBottom.toFloat())
        // With no burst slot, the 7 guiding tiles + the measured layers card + the guidance stack + the
        // route card share still fit the band (the tap the rider reported 2026-11-23 cannot come back).
        val tilesTop = PanelBand.bandAfterLayers(bandTop, 0, PanelBand.px(density, scale, KoveSpace.GAP))
        val tilesBottom = tilesTop + PanelBand.tilesColumnPx(density, scale, 7)
        assertTrue("the 7 guiding tiles run from $tilesTop to $tilesBottom, inside the band", tilesBottom <= bandBottom)
        val stack = PanelBand.guidancePx(density, scale) + PanelBand.routeCardPx(bandH)
        assertTrue("the guidance stack + the route card share fit the band", stack <= bandH.toFloat())
    }
}
