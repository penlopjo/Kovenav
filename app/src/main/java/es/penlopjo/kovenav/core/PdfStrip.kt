package es.penlopjo.kovenav.core

/**
 * T4.2, lote 5: el roadbook en PDF del rider (Rodibook 2021 Pro) es UNA página con UNA imagen
 * de 468x29998 px y capa de texto vacía (`pdftotext` da 0 líneas): no hay filas que parsear,
 * la tira sólo existe como píxeles. Este objeto es la geometría pura del lector: dada la altura
 * de la tira en píxeles, la altura de página en puntos y la ventana visible, calcula qué recto
 * de página recortar (`android.graphics.pdf.PdfRenderer` recorta en puntos de página).
 *
 * Pura: sin Android, testeable en JVM (`PdfStripTest`).
 */
object PdfStrip {

    /** Un recto de página en puntos, listo para `PdfRenderer.Page.render`. */
    data class Slice(val topPt: Float, val heightPt: Float)

    /** El desplazamiento nunca sale de la tira: ni antes del principio ni después del final. */
    fun clampOffset(offset: Int, stripH: Int, winH: Int): Int =
        offset.coerceIn(0, (stripH - winH).coerceAtLeast(0))

    /** Cuántos píxeles de tira caben en la ventana: si la ventana es más alta que la tira,
     *  la tira entera (el recorte no se inventa píxeles). */
    fun visiblePx(stripH: Int, winH: Int): Int = minOf(stripH, winH).coerceAtLeast(1)

    /** Puntos de página por píxel de tira: la página mide `pagePtH` y la tira `stripH`. */
    fun ptPerPx(pagePtH: Float, stripH: Int): Float =
        if (stripH <= 0) 0f else pagePtH / stripH

    /** El recto a pintar: desplazamiento recortado, alto limitado a lo que queda de página.
     *  Con `stripH <= 0` no hay tira y no hay recorte (`null`). */
    fun slice(pagePtH: Float, stripH: Int, winH: Int, offset: Int): Slice? {
        if (stripH <= 0) return null
        val pt = ptPerPx(pagePtH, stripH)
        val off = clampOffset(offset, stripH, winH)
        val visible = visiblePx(stripH, winH)
        val top = off * pt
        val height = minOf(visible * pt, pagePtH - top).coerceAtLeast(0f)
        return Slice(top, height)
    }

    /** Un paso del mando o del dedo: recortado igual que el offset manual. */
    fun step(offset: Int, deltaPx: Int, stripH: Int, winH: Int): Int =
        clampOffset(offset + deltaPx, stripH, winH)
}