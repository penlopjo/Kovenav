package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.OpenRally
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RoadbookStrip
import es.penlopjo.kovenav.core.RoadbookStore
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSp
import java.util.Locale

/**
 * **La hoja del roadbook en la Kove** (Todo T4.2, lote 2d rehecho a petición del rider): el
 * roadbook se lee como roadbook — **cada viñeta en la TFT, no el mapa**. Hoja opaca a lienzo
 * completo con cabecera y la rejilla de lectura del estándar (rutasconroadbook.com, 2026-12-29:
 * fotos del rider): una fila por viñeta con tres columnas — kilometraje total y parcial a la
 * izquierda, el tulipán en su celda blanca en el centro, la nota a la derecha — y la fila actual
 * enmarcada en el acento. Pinta desde la misma mesa que la sección del móvil
 * ([RoadbookStore.book], `gpsIndex`, `manualOffset`; norma dura 3): el rider lee la misma fila en
 * el teléfono y en la TFT.
 *
 * Es **solo lectura**: no registra clave de anillo (norma dura 2) — la corrección manual vive en
 * el móvil, y la tira avanza sola con el GPS ([RoadbookWatcher]). Sin roadbook cargado la hoja
 * queda `GONE` y el mapa vuelve: una superficie vacía no pinta nada, igual que la línea del raíl.
 */
internal fun TftPanelOverlay.renderRoadbook(p: PanelSkin.Pal, uiMirrored: Boolean) {
    ring.beginSection(PanelLayers.ROADBOOK)
    val book = RoadbookStore.book.value
    // Con PDF cargado la hoja OpenRally se esconde: la tira de imagen manda (lote 5).
    if (book == null || book.rows.isEmpty() || !uiMirrored || PdfStripStore.strip.value != null) {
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
    roadbookRows.removeAllViews()
    // Rejilla de lectura: cinco filas (la actual en medio) con celdas blancas y separación oscura,
    // como la pantalla que el rider enseñó (C:\borrar\roadbook2.jpg, 2026-12-29).
    val parts = OpenRally.partials(book.rows)
    val first = (eff - GRID_BEFORE).coerceIn(0, maxOf(0, book.rows.size - 1))
    val rowH = skin.dp(KoveSize.ROADBOOK_ROW.toInt())
    val window = RoadbookStrip.sheetWindow(book.rows, eff, GRID_BEFORE, GRID_AFTER)
    for ((k, item) in window.withIndex()) {
        val idx = first + k
        val past = idx < eff
        val inkHere = if (past) p.soft else p.ink
        val cellBg = if (item.current) skin.rounded(KoveShape.CARD, p.accentSoft, 2f, p.accent)
        else skin.rounded(KoveShape.CARD, p.paper, 0f, 0)
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Columna 1: kilometraje total y, debajo, la parcial desde la viñeta anterior.
        val kmCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(skin.dp(6), 0, skin.dp(6), 0)
            background = cellBg
        }
        kmCol.addView(skin.tv("${item.row.distance} $units", KoveSp.CARD, inkHere, bold = !past))
        val prev = parts.getOrNull(idx - 1)
        if (prev != null) kmCol.addView(skin.tv(String.format(Locale.GERMANY, "%.2f", prev), KoveSp.META, p.soft))
        line.addView(kmCol, skin.lin(skin.dp(KoveSize.ROADBOOK_KM.toInt()), rowH).apply { marginEnd = skin.dp(4) })
        // Columna 2: el tulipán en su celda; sin PNG la celda queda en blanco, como en el papel.
        val tulipCell = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(skin.dp(8), skin.dp(8), skin.dp(8), skin.dp(8))
            background = cellBg
        }
        val png = OpenRally.tulipPng(item.row)
        if (png != null) tulipBitmap(item.row.tulip ?: item.row.notes ?: "", png)?.let { tulipCell.setImageBitmap(it) }
        line.addView(tulipCell, skin.lin(skin.dp(KoveSize.ROADBOOK_TULIP.toInt()), rowH).apply { marginEnd = skin.dp(4) })
        // Columna 3: la nota de la viñeta (labelOf ya ignora el dibujo `data:`/`<svg>`).
        val noteCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(skin.dp(8), 0, skin.dp(8), 0)
            background = cellBg
        }
        val label = RoadbookStrip.labelOf(item.row)
        noteCol.addView(skin.tv(label.ifEmpty { "—" }, KoveSp.BODY, inkHere, bold = item.current))
        line.addView(noteCol, skin.lin(0, rowH).apply { weight = 1f })
        roadbookRows.addView(line, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, rowH))
    }
}

/** Filas de la rejilla: una detrás de la actual y tres delante, como la pantalla de referencia. */
private const val GRID_BEFORE = 1
private const val GRID_AFTER = 3

/** Cuántos tulipanes guarda la caché: un roadbook de rally entero cabe, y el lienzo se repinta
 *  con cada latido de GPS sin decodificar el mismo PNG dos veces. */
private const val TULIP_CACHE_MAX = 64

private val tulipCache = HashMap<String, Bitmap?>()

/** Decodifica el PNG del tulipán una sola vez por roadbook (`OpenRally.pngBytes` ya validó la
 *  magia); `null` si el bitmap no decodifica, y la celda queda en blanco. */
private fun tulipBitmap(key: String, png: ByteArray): Bitmap? {
    if (tulipCache.containsKey(key)) return tulipCache[key]
    val bmp = BitmapFactory.decodeByteArray(png, 0, png.size)
    if (tulipCache.size >= TULIP_CACHE_MAX) tulipCache.clear()
    tulipCache[key] = bmp
    return bmp
}