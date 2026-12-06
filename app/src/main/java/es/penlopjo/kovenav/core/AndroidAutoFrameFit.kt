package es.penlopjo.kovenav.core

object AndroidAutoFrameFit {
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Letterbox: el frame entero dentro del lienzo, con bandas (la alternativa a [cover]). */
    fun calculate(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Bounds {
        require(width > 0 && height > 0 && targetWidth > 0 && targetHeight > 0)
        val scale = minOf(targetWidth.toFloat() / width, targetHeight.toFloat() / height)
        val left = (targetWidth - width * scale) / 2f
        val top = (targetHeight - height * scale) / 2f
        return Bounds(left, top, targetWidth - left, targetHeight - top)
    }

    /**
     * **Cover**: el frame llena el lienzo entero y el excedente se recorta centrado. La TFT de la
     * moto es vertical (600x1024) y Android Auto proyecta apaisado (800x480): letterbox dejaba
     * bandas negras arriba y abajo (campo 2026-12-06, el rider pidió pantalla completa). Cover
     * escala 2,13x y muestra la franja central -- la proporción se conserva, no se estira.
     */
    fun cover(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Bounds {
        require(width > 0 && height > 0 && targetWidth > 0 && targetHeight > 0)
        val scale = maxOf(targetWidth.toFloat() / width, targetHeight.toFloat() / height)
        val left = (targetWidth - width * scale) / 2f
        val top = (targetHeight - height * scale) / 2f
        return Bounds(left, top, targetWidth - left, targetHeight - top)
    }
}
