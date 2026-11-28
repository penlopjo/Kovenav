package es.penlopjo.kovenav.mirror

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * **Las bandas medidas de la pantalla pintada de la Kove.** Sale de `TftPanelOverlay.kt` por la norma dura
 * 4 de AGENTS.md: las bandas se miden, nunca se presupuestan. Aquí vive la única lectura de la franja de
 *  abajo (la telemetría y la carta de ruta apilada encima), la altura que la carta de capas ocupa en la
 *  banda de arriba, y la convergencia de los márgenes después del layout. La banda pintada con presupuesto
 *  saca la **flecha** del área que el rider ve, y el centro pintado lo lee ([TftPanelOverlay.visibleCentre]).
 */
/** **La banda de abajo medida de la Kove**, en px: la franja que las cartas colgadas del borde de abajo
 *  ocupan (la telemetría, y la carta de ruta apilada encima). `bottomStrip` solo es el fallback de la
 *  primera pasada, antes de medir; una banda pintada con presupuesto saca la **flecha** del área que el
 *  rider ve (norma dura 4, y el centro pintado lo lee: [visibleCentre]). */
internal fun TftPanelOverlay.bottomBandPx(): Int {
    val tel = if (telemetryCard.visibility == View.VISIBLE) telemetryHpx + skin.dp(KoveSpace.PAD.toInt()) else 0
    val rc = if (routeCard.visibility == View.VISIBLE && routeCard.top > 0) MirrorService.TFT_HEIGHT - routeCard.top else 0
    return tel.coerceAtLeast(rc).takeIf { it > 0 } ?: bottomStrip
}
/** The px the layers card really occupies at the top band when it is open, plus the gap. The tile
 *  column and the pill pay it, so a card that opens does not paint over the tiles: the phone
 *  measures the panel bottom (`MapTopBand.SLOT_PANEL`) and the tiles start below it; the panel
 *  window reads the card's measured height, which is the same rule with the phone asleep.
 *     Measured, never budgeted: 0 when the card is GONE, `layersCard.height` when it is drawn. */
internal fun TftPanelOverlay.layersBlockPx(): Int =
    if (layersCard.visibility == View.VISIBLE) layersCard.height + skin.dp(KoveSpace.GAP.toInt()) else 0

/** The band offsets of the open layers card: the tiles go down, the pill goes down. Applied on the
 *  render pass, after the card content is built; the layout pass measures the card, and the next
 *  render pass refines the margin with the measured height. */
internal fun TftPanelOverlay.applyBandOffsets() {
    // The burst of the mode announcement is not here: it pays no slot. The offsets are the measured
    // layers card only, exactly as the phone tiles pay the measured `MapTopBand.SLOT_PANEL`.
    val layersLp = layersCard.layoutParams as FrameLayout.LayoutParams
    if (layersLp.topMargin != bandTop) {
        layersLp.topMargin = bandTop
        layersCard.layoutParams = layersLp
    }
    val radarLp = radarStack.layoutParams as FrameLayout.LayoutParams
    if (radarLp.topMargin != bandTop) {
        radarLp.topMargin = bandTop
        radarStack.layoutParams = radarLp
    }
    val tilesLp = tilesBox.layoutParams as FrameLayout.LayoutParams
    val tilesTop = bandTop + layersBlockPx()
    if (tilesLp.topMargin != tilesTop) {
        tilesLp.topMargin = tilesTop
        tilesBox.layoutParams = tilesLp
    }
    val pillLp = pill.layoutParams as LinearLayout.LayoutParams
    val pillTop = (pillTopMarginPx + layersBlockPx()).toInt()
    if (pillLp.topMargin != pillTop) {
        pillLp.topMargin = pillTop
        pill.layoutParams = pillLp
    }
    // **La carta de telemetría es la banda de abajo, medida** (A35): la carta cuelga del borde, y la carta
    // de ruta queda apilada **encima**, así que su `bottomMargin` es la altura medida de la telemetría más
    // el PAD. La altura se lee después del layout, y el offset converge en la siguiente pasada de geometría
    // (`TELEMETRY` está en `PanelLayers.GEOMETRY`, así que `applyBandOffsets` se paga cuando la carta cambia).
    telemetryHpx = if (telemetryCard.visibility == View.VISIBLE) telemetryCard.measuredHeight else 0
    val rcLp = routeCard.layoutParams as FrameLayout.LayoutParams
    val rcBottom = telemetryHpx + skin.dp(KoveSpace.PAD.toInt())
    if (rcLp.bottomMargin != rcBottom) {
        rcLp.bottomMargin = rcBottom
        routeCard.layoutParams = rcLp
    }
}
/** The band centre, in px, where the burst of the mode announcement is hung, and the height of its
 *  box: the tiles log prints them, because the burst pays **no slot** and the field has to know the
 *  band was not pushed. */
internal fun TftPanelOverlay.burstEdgesLog(): String {
    val h = PanelBand.burstBoxPx(skin.density, skin.scale)
    val e = PanelBand.burstEdges(h, bandTop, bandBottom)
    return "${h.toInt()} px de caja, de y ${e.first.toInt()} a ${e.second.toInt()}"
}
