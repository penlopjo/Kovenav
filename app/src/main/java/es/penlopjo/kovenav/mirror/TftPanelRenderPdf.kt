package es.penlopjo.kovenav.mirror

import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.PdfStripStore

private var lastPdfProbe = ""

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
    // Lienzo fijo: el primer frame se compone antes de que la vista mida, y una rebanada
    // medida «a ojo» salía pequeña en la esquina; 600x1024 es el lienzo entero y FIT_XY
    // lo estira a la hoja.
    val bmp = PdfStripStore.render(600, 1024) ?: return
    pdfSheet.setImageBitmap(bmp)
    // Sonda temporal (lote 5): la hoja salía pequeña en la esquina y hay que dativar si el fallo
    // es la medida de la vista o el bitmap; se retira cuando el cuadro cierre.
    val tag = "${pdfSheet.width}x${pdfSheet.height}/${bmp.width}x${bmp.height}/${pdfSheet.isVisible}"
    if (tag != lastPdfProbe) {
        lastPdfProbe = tag
        KoveLog.add("roadbook", "hoja PDF: vista $tag")
    }
}