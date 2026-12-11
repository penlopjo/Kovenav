package es.penlopjo.kovenav.mirror

import android.view.View
import android.graphics.Rect
import android.widget.FrameLayout
import android.widget.LinearLayout
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * **Las bandas medidas de la pantalla pintada de la Kove.** Sale de `TftPanelOverlay.kt` por la norma dura
 * 4 de AGENTS.md: las bandas se miden, nunca se presupuestan. Aquí vive la única lectura de la franja de
 *  abajo (la telemetría y la carta de ruta), la altura que la carta de capas ocupa en la
 *  banda de arriba, y la convergencia de los márgenes después del layout. La banda pintada con presupuesto
 *  saca la **flecha** del área que el rider ve, y el centro pintado lo lee ([TftPanelOverlay.visibleCentre]).
 */
/** **La banda de abajo medida de la Kove**, en px: la franja que las cartas colgadas del borde de abajo
 *  ocupan (la telemetría y la carta de ruta). `bottomStrip` solo es el fallback de la
 *  primera pasada, antes de medir; una banda pintada con presupuesto saca la **flecha** del área que el
 *  rider ve (norma dura 4, y el centro pintado lo lee: [visibleCentre]). */
internal fun TftPanelOverlay.bottomBandPx(): Int {
    val tel = if (telemetryCard.visibility == View.VISIBLE && telemetryCard.height > 0)
        MirrorService.TFT_HEIGHT - telemetryCard.top else 0
    val rc = if (routeCard.visibility == View.VISIBLE && routeCard.height > 0) MirrorService.TFT_HEIGHT - (bandTop + routeCard.top) else 0
    return maxOf(tel, rc, MirrorService.TFT_HEIGHT - bandBottom)
}

/** Bounds in panel coordinates, only when the view and all its ancestors are visible and laid out. */
internal fun TftPanelOverlay.visibleBounds(view: View): Rect? {
    var current: View = view
    while (current !== this) {
        if (current.visibility != View.VISIBLE) return null
        current = current.parent as? View ?: return null
    }
    if (view.width <= 0 || view.height <= 0) return null
    return Rect(0, 0, view.width, view.height).also { offsetDescendantRectToMyCoords(view, it) }
}

/** The actual arrival card is lower than the conservative planning band. */
internal fun TftPanelOverlay.guidanceBottomPx(): Int =
    visibleBounds(guidance.footer)?.top?.coerceIn(0, MirrorService.TFT_HEIGHT) ?: bandBottom

internal fun TftPanelOverlay.riderBottomBandPx(x: Int): Int {
    val cards = listOfNotNull(visibleBounds(telemetryCard), visibleBounds(routeCard))
        .map { intArrayOf(it.left, it.top, it.right, it.bottom) }
    val halfWidth = (KoveSize.TILE * resources.displayMetrics.density / 2f + skin.dpf(KoveSpace.SM)).toInt()
    return es.penlopjo.kovenav.core.MapCentre.riderBottomPx(
        MirrorService.TFT_HEIGHT - guidanceBottomPx(), MirrorService.TFT_HEIGHT, x, halfWidth, cards,
    )
}

/** The visible left-hand guidance cards in this overlay's coordinate space. */
internal fun TftPanelOverlay.leftBandPx(): Int {
    fun edge(view: View): Int = visibleBounds(view)?.right?.coerceIn(0, width) ?: 0
    return maxOf(edge(lineCard), edge(radarCard))
}
/** The px the layers card really occupies at the top band when it is open, plus the gap. The pill
 *  and guidance pay it; the tile column remains beside the card.
 *     Measured, never budgeted: 0 when the card is GONE, `layersCard.height` when it is drawn. */
internal fun TftPanelOverlay.layersBlockPx(): Int =
    if (layersCard.visibility == View.VISIBLE) layersCard.height + skin.dp(KoveSpace.GAP.toInt()) else 0

/** The band offsets of the open layers card: the pill goes down. Applied on the
 *  render pass, after the card content is built; the layout pass measures the card, and the next
 *  render pass refines the margin with the measured height. */
internal fun TftPanelOverlay.applyBandOffsets() {
    // The burst of the mode announcement is not here: it pays no slot. The offsets are the measured
    // layers card only, and the tile column remains in its own right-hand rail.
    val layersLp = layersCard.layoutParams as FrameLayout.LayoutParams
    if (layersLp.topMargin != bandTop) {
        layersLp.topMargin = bandTop
        layersCard.layoutParams = layersLp
    }
    val tilesLp = tilesBox.layoutParams as FrameLayout.LayoutParams
    val tilesTop = bandTop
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
    telemetryHpx = if (telemetryCard.visibility == View.VISIBLE) telemetryCard.measuredHeight else 0
}

/** Reconcile the actual card bounds after layout, including changes made without another state event. */
internal fun TftPanelOverlay.applyMeasuredPanelBounds(): Boolean {
    val gap = skin.dp(KoveSpace.SM.toInt())
    val routeTop = if (routeCard.visibility == View.VISIBLE && routeCard.height > 0) routeCard.top else null
    val layersBottom = if (layersCard.visibility == View.VISIBLE && layersCard.height > 0) layersCard.bottom else null
    var changed = false
    val planLp = planClip.layoutParams as FrameLayout.LayoutParams
    if (planLp.topMargin != bandTop || planLp.height != strip) {
        planLp.topMargin = bandTop
        planLp.height = strip
        planClip.layoutParams = planLp
        changed = true
    }
    val telemetryLp = telemetryCard.layoutParams as FrameLayout.LayoutParams
    val footerHeight = if (guidance.footer.visibility == View.VISIBLE) guidance.footer.measuredHeight else 0
    val telemetryBottom = PanelBand.telemetryBottomInset(
        MirrorService.TFT_HEIGHT - bandBottom - footerHeight, footerHeight, gap,
    )
    if (telemetryLp.bottomMargin != telemetryBottom) {
        telemetryLp.bottomMargin = telemetryBottom
        telemetryCard.layoutParams = telemetryLp
        changed = true
    }
    val layersLp = layersCard.layoutParams as FrameLayout.LayoutParams
    if (layersLp.topMargin != bandTop) {
        layersLp.topMargin = bandTop
        layersCard.layoutParams = layersLp
        changed = true
    }
    val tilesLp = tilesBox.layoutParams as FrameLayout.LayoutParams
    if (tilesLp.topMargin != bandTop) {
        tilesLp.topMargin = bandTop
        tilesBox.layoutParams = tilesLp
        changed = true
    }
    val tileSize = skin.dpf(KoveSize.TILE).toInt()
    val tileGap = skin.dp(KoveSpace.GAP.toInt())
    val telemetryTop = if (telemetryCard.visibility == View.VISIBLE && telemetryCard.measuredHeight > 0)
        MirrorService.TFT_HEIGHT - telemetryBottom - telemetryCard.measuredHeight else null
    val tileHeight = PanelBand.tileAvailableHeight(bandTop, bandBottom, telemetryTop, gap)
    val tileRows = PanelBand.resultRows(tileHeight, tileSize, tileGap, 7)
    if (tileRowsMax != tileRows) {
        tileRowsMax = tileRows
        pendingTilesLayout = true
        changed = true
    }
    val routeMax = PanelBand.routeCardPx(strip).toInt()
    if (routeCard.maxHeightPx != routeMax) {
        routeCard.maxHeightPx = routeMax
        routeCard.requestLayout()
        changed = true
    }
    val telemetryHeight = if (telemetryCard.visibility == View.VISIBLE) telemetryCard.height else 0
    if (telemetryHpx != telemetryHeight) {
        telemetryHpx = telemetryHeight
        changed = true
    }
    val searchHeight = PanelBand.searchHeight(strip, routeTop, gap)
    val searchLp = searchClip.layoutParams as FrameLayout.LayoutParams
    if (searchLp.height != searchHeight) {
        searchLp.height = searchHeight
        searchClip.layoutParams = searchLp
        changed = true
    }
    val radarTop = maxOf(bandTop, (layersBottom ?: bandTop) + if (layersBottom == null) 0 else gap)
    val guidanceBottom = guidanceBottomPx()
    val radarHeight = PanelBand.guidanceHeight(bandTop, guidanceBottom, layersBottom, routeTop?.plus(bandTop), gap)
    val radarLp = radarClip.layoutParams as FrameLayout.LayoutParams
    if (radarLp.topMargin != radarTop || radarLp.height != radarHeight) {
        radarLp.topMargin = radarTop
        radarLp.height = radarHeight
        radarClip.layoutParams = radarLp
        changed = true
    }
    val lineLp = lineCard.layoutParams as LinearLayout.LayoutParams
    val radarHeightUsed = if (radarCard.visibility == View.VISIBLE) radarCard.height else 0
    val lineHeight = PanelBand.lineHeight(radarHeight, radarHeightUsed, lineLp.topMargin, lineLp.bottomMargin)
    if (lineLp.height != lineHeight) {
        lineLp.height = lineHeight
        lineCard.layoutParams = lineLp
        changed = true
    }
    val layersHeight = layersBlockPx()
    val pillLp = pill.layoutParams as LinearLayout.LayoutParams
    val pillTop = (pillTopMarginPx + layersHeight).toInt()
    if (pillLp.topMargin != pillTop) {
        pillLp.topMargin = pillTop
        pill.layoutParams = pillLp
        changed = true
    }
    val row = if (resultsBox.childCount > 0) resultsBox.getChildAt(0) else null
    if (row != null && row.height > 0) {
        val rows = PanelBand.resultRows(
            searchHeight - resultsBox.top,
            row.height,
            skin.dp(KoveSpace.GAP.toInt()),
            TftPanelScale.RESULTS_PAGE,
        )
        if (rows != pillRowsMax) {
            pillRowsMax = rows
            pendingResultsLayout = true
            changed = true
        }
    }
    if (lineView.height > 0 && lineView.height != lastMeasuredRailHeight) {
        lastMeasuredRailHeight = lineView.height
        pendingLineLayout = true
        changed = true
    }
    if (changed) {
        KoveLog.add("TFT", "bandas: búsqueda ${searchHeight}px · guía ${radarHeight}px hasta $guidanceBottom · raíl ${lineView.height}px · resultados $pillRowsMax por página")
    }
    return changed
}

internal fun TftPanelOverlay.layoutPaintedPanel(width: Int, height: Int) {
    for (pass in 0 until 4) {
        bandLayoutPending = false
        measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        layout(0, 0, width, height)
        val rebuilt = flushMeasuredContent()
        if (!rebuilt && !isLayoutRequested && !bandLayoutPending) break
        // A detached root can clear a requestLayout made inside its own onLayout.
        forceLayout()
    }
}

internal fun TftPanelOverlay.flushMeasuredContent(): Boolean {
    val changed = pendingResultsLayout || pendingLineLayout || pendingTilesLayout
    if (pendingTilesLayout) {
        pendingTilesLayout = false
        renderTiles(skin.pal(KoveState.nightMode.value), KoveState.nightMode.value)
    }
    if (pendingResultsLayout) {
        pendingResultsLayout = false
        renderResults(skin.pal(KoveState.nightMode.value))
    }
    if (pendingLineLayout) {
        pendingLineLayout = false
        renderLine(skin.pal(KoveState.nightMode.value), KoveState.tftUiMirror.value)
    }
    if (changed) invalidateTagged("contenido-medido")
    return changed
}
/** The band centre, in px, where the burst of the mode announcement is hung, and the height of its
 *  box: the tiles log prints them, because the burst pays **no slot** and the field has to know the
 *  band was not pushed. */
internal fun TftPanelOverlay.burstEdgesLog(): String {
    val h = PanelBand.burstBoxPx(skin.density, skin.scale)
    val e = PanelBand.burstEdges(h, bandTop, bandBottom)
    return "${h.toInt()} px de caja, de y ${e.first.toInt()} a ${e.second.toInt()}"
}
