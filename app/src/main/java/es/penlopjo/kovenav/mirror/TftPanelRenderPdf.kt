package es.penlopjo.kovenav.mirror

import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.PdfStripStore

/**
 * **La hoja en PDF** (Todo T4.2, lote 5): la tira del Rodibook es una página con una imagen y
 * sin capa de texto, así que la hoja pinta rebanadas de [PdfStripStore] a lienzo completo
 * (norma dura 3: la misma mesa que lee el visor del móvil). Sólo lectura: sin clave de anillo
 * (norma dura 2); la mueven los `▲`/`▼` del móvil y, cuando lleguen, las claves del anillo.
 *
 * La sección del anillo (`PanelLayers.ROADBOOK`) la abre [renderRoadbook], que se despinta en
 * el mismo cambio: dos `beginSection` anidados del mismo recto recortarían dos veces.
 */
internal fun TftPanelOverlay.renderPdf(p: PanelSkin.Pal, uiMirrored: Boolean) {
    val strip = PdfStripStore.strip.value
    if (strip == null || !uiMirrored) {
        pdfSheet.isVisible = false
        return
    }
    pdfSheet.isVisible = true
    val w = if (pdfSheet.width > 0) pdfSheet.width else 600
    val h = if (pdfSheet.height > 0) pdfSheet.height else 900
    val bmp = PdfStripStore.render(w, h) ?: return
    pdfSheet.setImageBitmap(bmp)
}