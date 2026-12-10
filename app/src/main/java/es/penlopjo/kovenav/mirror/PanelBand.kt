package es.penlopjo.kovenav.mirror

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
 * - the line card fills the measured space left between the guidance walls,
 * - the tile column (`7 tiles + 6 gaps` guiding, `6` planning: `N ◎ + − 🗺 🛣` + `■`) must fit the band,
 *   **measured** layers card, exactly as the phone tiles pay the measured `MapTopBand.SLOT_PANEL`. No
 *   `📍` tile: the chips row has one key, the pill (`P`) of the painted column, as the phone bar has,
 *   and the pill (with the whole search surface) is painted **only with an empty card** ([SearchRules]).
 *
 * The letters floor is the field reading (a META letter must stay above 1.5 mm); the panel scale
 * and band slots must both respect it. The burst
 * of the mode announcement is **not** a band slot: it is drawn over the band, and the slots are checked
 * against the band without it.
 */
object PanelBand {
    const val INITIAL_RAIL_ROWS = 5
    // Las reservas flush de cabecera y pie (headerTopInset/arrivalBottomInset) murieron con la foto
    // de campo del 2026-12-10 19:22 (PantallaNoche.jpg): el chrome del firmware y el overscan se
    // comen los bordes del lienzo, así que las piezas de guidance cuelgan de los insets de
    // TftVisibleArea y su relleno es el hueco de diseño (attachGuidance), no una reserva flush.
    /** The arrival footer no longer hangs flush at the canvas edge: it hangs from the firmware inset
     *  ([TftVisibleArea.BOTTOM_PX], rule 10), so the telemetry has to pay that inset too or it lands
     *  behind the footer inside the chrome zone — field 2026-12-10 21:42, rider: «la telemetría se
     *  pinta debajo del pie de navegación». With a visible footer the telemetry hangs above it plus a
     *  gap; with no footer it keeps the plain inset. */
    fun telemetryBottomInset(bottomStrip: Int, footerHeight: Int, gap: Int): Int =
        if (footerHeight > 0) bottomStrip.coerceAtLeast(0) + footerHeight + gap.coerceAtLeast(0)
        else bottomStrip.coerceAtLeast(0)

    fun tileAvailableHeight(bandTop: Int, bandBottom: Int, telemetryTop: Int?, gap: Int): Int =
        (minOf(bandBottom, telemetryTop?.minus(gap.coerceAtLeast(0)) ?: bandBottom) - bandTop)
            .coerceAtLeast(0)

    /** The line occupies the measured guidance space remaining below the radar card. */
    fun lineHeight(guidanceHeight: Int, radarHeight: Int, topMargin: Int, bottomMargin: Int): Int =
        (guidanceHeight - radarHeight - topMargin - bottomMargin).coerceAtLeast(0)

    /** Space above the measured route card, in coordinates local to the visible band. */
    fun searchHeight(bandHeight: Int, routeTop: Int?, gap: Int): Int =
        ((routeTop ?: bandHeight) - if (routeTop == null) 0 else gap).coerceIn(0, bandHeight)

    /** Visible guidance area between the layers panel and the route card. */
    fun guidanceHeight(bandTop: Int, bandBottom: Int, layersBottom: Int?, routeTop: Int?, gap: Int): Int {
        val top = maxOf(bandTop, (layersBottom ?: bandTop) + if (layersBottom == null) 0 else gap)
        val bottom = minOf(bandBottom, (routeTop ?: bandBottom) - if (routeTop == null) 0 else gap)
        return (bottom - top).coerceAtLeast(0)
    }

    /** A page contains only complete result rows; a row's top margin is included. */
    fun resultRows(available: Int, rowHeight: Int, gap: Int, maximum: Int): Int {
        if (rowHeight <= 0 || maximum <= 0) return 1
        return ((available + gap) / (rowHeight + gap)).coerceIn(1, maximum)
    }

    /** One dp of the design table as px of the panel window. */
    fun px(density: Float, scale: Float, dp: Float): Float = dp * density * scale

    /** The vertical block of the tile column: `tiles` squares + the gaps between them. */
    fun tilesColumnPx(density: Float, scale: Float, tiles: Int): Float =
        tiles * px(density, scale, KoveSize.TILE) + (tiles - 1) * px(density, scale, KoveSpace.GAP)

    /** Initial line card height before measurement: rail rows + the **one** META row the card reads, plus its
     *  own padding (`KoveSpace.LINE_PAD`, the tight inner margin the rider asked for). The card paints
     *  no POI summary under the rail (the rider took it out on 2026-11-23), so the card pays one letter
     *  row and the rail gets the room the caption used to take. */
    fun lineCardPx(density: Float, scale: Float): Float =
        px(density, scale, KoveSize.BAR_ROW * INITIAL_RAIL_ROWS) +
            1 * px(density, scale, KoveSp.META) + 2 * px(density, scale, KoveSpace.LINE_PAD)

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
     * The **burst box** the announcement of `● largo` paints: the `KoveSp.TITLE` row (the name of the
     * mode) + the `KoveSp.BODY` row (what ▲▼◀▶ and `●` do in it) + the `KoveSpace.GAP` the two rows pay + the
     * two `KoveSpace.SM` paddings the card carries. It is drawn on the canvas layer **over** the band, so
     * the box pays **no slot**: no column, card, sheet or pill moves for it, and the band stays the band
     * of the ride.
     *
     * The two rows are the letters floor of the design table: TITLE 20 sp and BODY 14 sp at the panel
     * density (2,0) and the panel factor (0,65) are 26 px and 18,2 px = **2,6 mm and 1,82 mm** at the
     * head-unit pitch (0,1 mm/px), both above the 1,5 mm the field reading fixed. The line painted before
     * (2026-11-24, `KoveSp.META`, 16,8 px = 1,68 mm, over the tile column, `x 18..450`, 4 px under the
     * strip) is the letter the rider did not see, and the card that replaced it was a band slot the rider
     * refused: *what I see on the TFT is a fixed panel, not a toast* (2026-11-24, after the frames
     * started arriving).
     */
    fun burstBoxPx(density: Float, scale: Float): Float =
        px(density, scale, KoveSp.TITLE) + px(density, scale, KoveSpace.GAP) +
            px(density, scale, KoveSp.BODY) + 2 * px(density, scale, KoveSpace.SM)

    /** The band centre, in px, where the burst is hung, and the two edges the box occupies around it. */
    fun burstEdges(boxH: Float, bandTop: Int, bandBottom: Int): Pair<Float, Float> {
        val cy = (bandTop + bandBottom) / 2f
        return (cy - boxH / 2f) to (cy + boxH / 2f)
    }

    /** The mm a panel letter of [sp] paints at the head-unit pitch (0,1 mm/px, the field reading that
     *  fixed [TftPanelScale.PANEL_SCALE]). The type scale is checked against the 1,5 mm floor. */
    fun lettersMm(density: Float, scale: Float, sp: Float): Float = px(density, scale, sp) * 0.1f
}
