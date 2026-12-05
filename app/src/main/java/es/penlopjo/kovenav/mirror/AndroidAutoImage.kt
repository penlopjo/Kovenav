package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.media.Image

/** Copies flexible YUV output before the decoder reuses its buffer. */
internal fun androidAutoImageToBitmap(image: Image): Bitmap {
    val crop = image.cropRect
    val width = crop.width()
    val height = crop.height()
    require(width in 1..4096 && height in 1..4096)
    val planes = image.planes
    require(planes.size == 3)
    val buffers = planes.map { it.buffer.duplicate() }
    val offsets = buffers.map { it.position() }
    val pixels = IntArray(width * height)
    for (row in 0 until height) {
        val y = crop.top + row
        for (col in 0 until width) {
            val x = crop.left + col
            fun sample(plane: Int, px: Int, py: Int): Int {
                val p = planes[plane]
                return buffers[plane].get(offsets[plane] + py * p.rowStride + px * p.pixelStride).toInt() and 0xff
            }
            val luma = (sample(0, x, y) - 16).coerceAtLeast(0)
            val u = sample(1, x / 2, y / 2) - 128
            val v = sample(2, x / 2, y / 2) - 128
            val r = ((298 * luma + 409 * v + 128) shr 8).coerceIn(0, 255)
            val g = ((298 * luma - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
            val b = ((298 * luma + 516 * u + 128) shr 8).coerceIn(0, 255)
            pixels[row * width + col] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
