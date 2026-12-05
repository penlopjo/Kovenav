package es.penlopjo.kovenav.core

object AndroidAutoFrameFit {
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    fun calculate(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Bounds {
        require(width > 0 && height > 0 && targetWidth > 0 && targetHeight > 0)
        val scale = minOf(targetWidth.toFloat() / width, targetHeight.toFloat() / height)
        val left = (targetWidth - width * scale) / 2f
        val top = (targetHeight - height * scale) / 2f
        return Bounds(left, top, targetWidth - left, targetHeight - top)
    }
}
