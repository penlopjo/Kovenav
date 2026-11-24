package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp

/**
 * The band slots the painted panel pays, as **pure math** so the JVM test can check them.
 *
 * Measured in the field (2026-11-23, the rider's report): *el formato de la TFT difiere mucho de la
 * pantalla del móvil; los paneles se ven grandes y se tapan entre ellos*. The three overlaps were
 * layout numbers, not scale: the line card had `weight = 1` (it filled the whole band and painted over
 * the route card), the layers card hung at **bottom-end** with the width `PANEL_W - PANEL_INSET` (the
 * same width the route card pays at **bottom-start**, and the band is only 600 px wide), and the route
 * card had no share cap (the phone caps it at `heightIn(max = cardH)` with `cardH = maxHeight * 0.35`).
 *
 * The panel pays the phone rule, scaled by the panel density and the panel factor:
 * - the line card pays the rail (`BAR_ROW × MAX_PANEL_MARKS`) plus the two META rows,
 * - the guidance stack (radar card + gap + line card) and the route card share must fit the band,
 * - the tile column (`7 tiles + 6 gaps` guiding, `6` planning: `N ◎ + − 🗺 🛣` + `■`) must fit the band,
 *   **measured** layers card, exactly as the phone tiles pay the measured `MapTopBand.SLOT_PANEL`. No
 *   `📍` tile: the chips row has one key, the pill (`P`) of the painted column, as the phone bar has,
 *   and the pill (with the whole search surface) is painted **only with an empty card** ([SearchRules]).
 *
 * The letters floor is the field reading of [TftPanelOverlay.PANEL_SCALE] (a card letter must stay
 * above 1.5 mm), so the scale cannot drop; the band slots are the numbers that fit inside it.
 */
object PanelBand {
    /** One dp of the design table as px of the panel window. */
    fun px(density: Float, scale: Float, dp: Float): Float = dp * density * scale

    /** The vertical block of the tile column: `tiles` squares + the gaps between them. */
    fun tilesColumnPx(density: Float, scale: Float, tiles: Int): Float =
        tiles * px(density, scale, KoveSize.TILE) + (tiles - 1) * px(density, scale, KoveSpace.GAP)

    /** The line card: the rail rows + the **one** META row the card reads (the title). The card paints
     *  no POI summary under the rail (the rider took it out on 2026-11-23), so the card pays one letter
     *  row and the rail gets the room the caption used to take. */
    fun lineCardPx(density: Float, scale: Float): Float =
        px(density, scale, KoveSize.BAR_ROW * RouteLine.MAX_PANEL_MARKS) +
            1 * px(density, scale, KoveSp.META) + 2 * px(density, scale, KoveSpace.SM)

    /** The radar card: the speed circle + the card padding top and bottom. */
    fun radarCardPx(density: Float, scale: Float): Float =
        px(density, scale, KoveSize.LIMIT_CIRCLE) + 2 * px(density, scale, KoveSpace.PAD)

    /** The guidance stack the top-start slot occupies: radar card + gap + line card. */
    fun guidancePx(density: Float, scale: Float): Float =
        radarCardPx(density, scale) + px(density, scale, KoveSpace.SM) + lineCardPx(density, scale)

    /** The route card share: `heightIn(max = cardH)` with `cardH = band * 0.35` (the phone rule). */
    fun routeCardPx(bandH: Int): Float = bandH * 0.35f

    /** The px the open layers card occupies at the top band, plus the gap the tiles pay after it.
     *  Measured on the layout pass (`layersCard.height`), never budgeted. */
    fun bandAfterLayers(bandTop: Int, layersH: Int, gapPx: Float): Int =
        bandTop + layersH + gapPx.toInt()

    /**
     * The mode card row the band pays at the **top** of the visible band: the `KoveSp.TITLE` row (the
     * name of the mode) + the `KoveSp.BODY` row (what ▲▼◀▶ and `●` do in it) + the two `KoveSpace.SM`
     * paddings the card carries. It is the row the rider reads when `● largo` switches the mode, so it
     * is **paid as a slot**, not painted on the ring canvas at the strip edge.
     *
     * The two lines are the letters floor of the design table: TITLE 20 sp and BODY 14 sp at the panel
     * density (2,0) and the panel factor (0,7) are 28 px and 19,6 px = **2,8 mm and 1,96 mm** at the
     * head-unit pitch (0,1 mm/px), both above the 1,5 mm the field reading fixed. The line painted
     * before (2026-11-24, `KoveSp.META`, 16,8 px = 1,68 mm, over the tile column, `x 18..450`, 4 px under
     * the strip) is the letter the rider did not see: `tmp/field/2026-11-24-toast-tft`.
     */
    fun modeCardPx(density: Float, scale: Float): Float =
        px(density, scale, KoveSp.TITLE) + px(density, scale, KoveSp.BODY) +
            2 * px(density, scale, KoveSpace.SM)

    /** The block the mode card pays at the band top: its measured height + the gap the cards pay after. */
    fun modeBlockPx(cardH: Int, gapPx: Int): Int = cardH + gapPx

    /** The mm a panel letter of [sp] paints at the head-unit pitch (0,1 mm/px, the field reading that
     *  fixed [TftPanelOverlay.PANEL_SCALE]). The type scale is checked against the 1,5 mm floor. */
    fun lettersMm(density: Float, scale: Float, sp: Float): Float = px(density, scale, sp) * 0.1f
}
