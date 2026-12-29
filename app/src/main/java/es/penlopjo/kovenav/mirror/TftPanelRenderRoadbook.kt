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
    val square = skin.dp(KoveSize.TULIP.toInt())
    for (item in RoadbookStrip.sheetWindow(book.rows, eff)) {
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, skin.dp(2), 0, skin.dp(2))
            if (item.current) background = skin.rounded(KoveShape.CARD, p.accentSoft, 0f, 0)
        }
        val png = OpenRally.tulipPng(item.row)
        if (png != null) {
            val bmp = tulipBitmap(item.row.tulip ?: item.row.notes ?: "", png)
            if (bmp != null) {
                val img = ImageView(context)
                img.setImageBitmap(bmp)
                img.scaleType = ImageView.ScaleType.FIT_CENTER
                img.setPadding(skin.dp(2), skin.dp(2), skin.dp(2), skin.dp(2))
                img.background = skin.rounded(KoveShape.CARD, p.paper, 0f, 0)
                img.layoutParams = skin.lin(square, square)
                line.addView(img)
            }
        }
        val words = StringBuilder("${item.row.distance} $units")
        val label = RoadbookStrip.labelOf(item.row)
        if (label.isNotEmpty()) words.append(" · $label")
        val tv = skin.tv(words.toString(), KoveSp.CARD, if (item.current) p.accent else p.ink, bold = item.current)
        tv.layoutParams = skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f }
        line.addView(tv)
        roadbookRows.addView(line, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

/** Cuántos tulipanes guarda la caché: un roadbook de rally entero cabe, y el lienzo se repinta
 *  con cada latido de GPS sin decodificar el mismo PNG dos veces. */
private const val TULIP_CACHE_MAX = 64

private val tulipCache = HashMap<String, Bitmap?>()

/** Decodifica el PNG del tulipán una sola vez por roadbook (`OpenRally.pngBytes` ya validó la
 *  magia); `null` si el bitmap no decodifica, y la viñeta cae a su etiqueta de texto. */
private fun tulipBitmap(key: String, png: ByteArray): Bitmap? {
    if (tulipCache.containsKey(key)) return tulipCache[key]
    val bmp = BitmapFactory.decodeByteArray(png, 0, png.size)
    if (tulipCache.size >= TULIP_CACHE_MAX) tulipCache.clear()
    tulipCache[key] = bmp
    return bmp
}