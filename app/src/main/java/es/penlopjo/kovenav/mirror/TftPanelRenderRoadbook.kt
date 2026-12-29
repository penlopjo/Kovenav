package es.penlopjo.kovenav.mirror

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RoadbookStrip
import es.penlopjo.kovenav.core.RoadbookStore

/**
 * **La hoja del roadbook en la Kove** (Todo T4.2, lote 2d rehecho a petición del rider): el
 * roadbook se lee como roadbook — **cada viñeta en la TFT, no el mapa**. Hoja opaca a lienzo
 * completo con cabecera y once viñetas ([RoadbookStrip.sheetWindow]); pinta desde la misma mesa
 * que la sección del móvil ([RoadbookStore.book], `gpsIndex`, `manualOffset`; norma dura 3),
 * con la fila efectiva de [RoadbookStrip]: el rider lee la misma fila en el teléfono y en la TFT.
 * La viñeta actual va en negrita y con el acento; las demás, en tinta normal.
 *
 * Es **solo lectura**: no registra clave de anillo (norma dura 2) — la corrección manual vive en
 * el móvil, y la tira avanza sola con el GPS ([RoadbookWatcher]). Sin roadbook cargado la hoja
 * queda `GONE` y el mapa vuelve: una superficie vacía no pinta nada, igual que la línea del raíl.
 */
internal fun TftPanelOverlay.renderRoadbook(p: PanelSkin.Pal, uiMirrored: Boolean) {
    ring.beginSection(PanelLayers.ROADBOOK)
    val book = RoadbookStore.book.value
    if (book == null || book.rows.isEmpty() || !uiMirrored) {
        roadbookSheet.isVisible = false
        return
    }
    roadbookSheet.isVisible = true
    roadbookSheet.paint(p, p.accent)
    // El `fill` de carta lleva el alfa del corredor de transparencia de Ajustes y por detrás se
    // verían el mapa y las cartas: la hoja es la pantalla entera, así que su pigmento es el
    // `screen` de la mesa, opaco (norma dura 1: un color de la mesa, nunca un literal).
    roadbookSheet.bg.setColor(p.screen)
    val units = if (book.units == "statute") "mi" else "km"
    val off = RoadbookStore.manualOffset.value
    val eff = RoadbookStrip.effectiveIndex(RoadbookStore.gpsIndex.value, off, book.rows.size)
    roadbookHeader.setTextColor(p.ink)
    roadbookHeader.text =
        "ROA ${eff + 1}/${book.rows.size} · ${book.rows[eff].distance} $units" +
            if (off != 0) " · corrección ${if (off > 0) "+" else ""}$off" else ""
    roadbookRows.setTextColor(p.ink)
    val sb = SpannableStringBuilder()
    RoadbookStrip.sheetWindow(book.rows, eff).forEachIndexed { i, item ->
        if (i > 0) sb.append('\n')
        val from = sb.length
        sb.append(if (item.current) "▸ " else "  ")
        sb.append("${item.row.distance} $units")
        val label = RoadbookStrip.labelOf(item.row)
        if (label.isNotEmpty()) sb.append(" · $label")
        if (item.current) {
            sb.setSpan(StyleSpan(Typeface.BOLD), from, sb.length, 0)
            sb.setSpan(ForegroundColorSpan(p.accent), from, sb.length, 0)
        }
    }
    roadbookRows.text = sb
}