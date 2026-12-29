package es.penlopjo.kovenav.mirror

import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RoadbookStrip
import es.penlopjo.kovenav.core.RoadbookStore

/**
 * **La tira del roadbook en la Kove** (Todo T4.2, lote 2d): la superficie de solo lectura de la
 * tira OpenRally. Pinta desde la misma mesa que la sección del móvil ([RoadbookStore.book],
 * `gpsIndex`, `manualOffset`; norma dura 3), con la ventana y la fila efectiva de
 * [RoadbookStrip]: el rider lee la misma fila en el teléfono y en la TFT.
 *
 * Es **solo lectura**: no registra clave de anillo (norma dura 2) — la corrección manual vive en
 * el móvil, y la tira avanza sola con el GPS ([RoadbookWatcher]). Sin roadbook cargado la carta
 * queda `GONE`: una superficie vacía no pinta nada, igual que la línea del raíl.
 */
internal fun TftPanelOverlay.renderRoadbook(p: PanelSkin.Pal, uiMirrored: Boolean) {
    ring.beginSection(PanelLayers.ROADBOOK)
    val book = RoadbookStore.book.value
    if (book == null || book.rows.isEmpty() || !uiMirrored) {
        roadbookCard.isVisible = false
        return
    }
    roadbookCard.isVisible = true
    roadbookText.setTextColor(p.ink)
    val units = if (book.units == "statute") "mi" else "km"
    val off = RoadbookStore.manualOffset.value
    val eff = RoadbookStrip.effectiveIndex(RoadbookStore.gpsIndex.value, off, book.rows.size)
    val first = (eff - 1).coerceIn(0, book.rows.size - 1)
    val sb = StringBuilder()
    sb.append("ROA ${eff + 1}/${book.rows.size} · ${book.rows[eff].distance} $units")
    RoadbookStrip.visibleWindow(book.rows, first, 5).forEachIndexed { i, row ->
        val label = RoadbookStrip.labelOf(row)
        sb.append('\n')
        sb.append(if (first + i == eff) "▸ " else "   ")
        sb.append("${row.distance} $units")
        if (label.isNotEmpty()) sb.append(" · $label")
    }
    if (off != 0) sb.append("\ncorrección manual ${if (off > 0) "+" else ""}$off fila(s)")
    roadbookText.text = sb.toString()
    roadbookCard.paint(p, p.accent)
}