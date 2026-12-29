package es.penlopjo.kovenav.core

/**
 * T4.2, lote 5: el roadbook en PDF del rider (Rodibook 2021 Pro) es UNA página con UNA imagen
 * de 468x29998 px y capa de texto vacía (`pdftotext` da 0 líneas): no hay filas que parsear,
 * la tira sólo existe como píxeles. Este objeto es la geometría pura del lector: dada la altura
 * de la página en puntos y la ventana visible en puntos, calcula qué recto de página recortar
 * (`android.graphics.pdf.PdfRenderer.Page.render` recorta en puntos de página).
 *
 * Todo en puntos de página a propósito: en el dispositivo sólo se conoce la página
 * (`PdfRenderer.Page.getWidth/getHeight`, en puntos); los píxeles de la imagen embebida no se
 * leen sin una librería de PDF, y la escala se elige al renderizar (ancho del bitmap / ancho de
 * página). Pura: sin Android, testeable en JVM (`PdfStripTest`).
 */
object PdfStrip {

    /** Un recto de página en puntos, listo para `PdfRenderer.Page.render`. */
    data class Slice(val topPt: Float, val heightPt: Float)

    /** El desplazamiento nunca sale de la tira: ni antes del principio ni después del final. */
    fun clampOffset(offsetPt: Float, pagePtH: Float, winPtH: Float): Float =
        offsetPt.coerceIn(0f, (pagePtH - winPtH).coerceAtLeast(0f))

    /** Cuántos puntos de página caben en la ventana: si la ventana es más alta que la página,
     *  la página entera (el recorte no se inventa puntos). */
    fun visiblePt(pagePtH: Float, winPtH: Float): Float =
        minOf(pagePtH, winPtH).coerceAtLeast(0f)

    /** El recto a pintar: desplazamiento recortado y alto limitado a lo que queda de página.
     *  Con `pagePtH <= 0` no hay tira y no hay recorte (`null`). */
    fun slice(pagePtH: Float, winPtH: Float, offsetPt: Float): Slice? {
        if (pagePtH <= 0f) return null
        val off = clampOffset(offsetPt, pagePtH, winPtH)
        val top = off
        val height = minOf(visiblePt(pagePtH, winPtH), pagePtH - top).coerceAtLeast(0f)
        return Slice(top, height)
    }

    /** Un paso del mando o del dedo, en puntos de página; recortado igual que el offset. */
    fun step(offsetPt: Float, deltaPt: Float, pagePtH: Float, winPtH: Float): Float =
        clampOffset(offsetPt + deltaPt, pagePtH, winPtH)
}