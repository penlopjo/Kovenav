package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.media.Image
import androidx.core.graphics.get

/**
 * True when the content area (above the footer, banco 2026-12-07 20:49) is pure black on a
 * sparse grid: what gearhead paints after "Salir" in the launcher, with the footer still alive.
 */
internal fun androidAutoContentIsBlack(bitmap: Bitmap): Boolean {
    val top = bitmap.height / 10
    val bottom = bitmap.height * 8 / 10
    val left = bitmap.width / 20
    val right = bitmap.width * 19 / 20
    val stepY = maxOf(1, (bottom - top) / 24)
    val stepX = maxOf(1, (right - left) / 16)
    var y = top
    while (y < bottom) {
        var x = left
        while (x < right) {
            val p = bitmap[x, y]
            if ((p shr 16 and 0xff) > 6 || (p shr 8 and 0xff) > 6 || (p and 0xff) > 6) return false
            x += stepX
        }
        y += stepY
    }
    return true
}

/**
 * Bulk copy of the flexible YUV planes. The session read thread only pays the memcpy here;
 * the per-pixel conversion happens later in [yuvToBitmap], off the read thread, while the
 * decoder buffer is already free. The old inline `ByteBuffer.get` version held back the
 * video ack that paces the server.
 */
internal class YuvFrameCopy(
    val width: Int,
    val height: Int,
    val cropLeft: Int,
    val cropTop: Int,
    val planes: Array<ByteArray>,
    val rowStrides: IntArray,
    val pixelStrides: IntArray,
)

internal fun androidAutoImageCopy(image: Image): YuvFrameCopy {
    val crop = image.cropRect
    val width = crop.width()
    val height = crop.height()
    require(width in 1..4096 && height in 1..4096)
    val planes = image.planes
    require(planes.size == 3)
    val data = Array(3) { i ->
        val buffer = planes[i].buffer.duplicate()
        ByteArray(buffer.remaining()).also { buffer.get(it) }
    }
    return YuvFrameCopy(
        width, height, crop.left, crop.top, data,
        IntArray(3) { planes[it].rowStride },
        IntArray(3) { planes[it].pixelStride },
    )
}

/** Convenience for the read-only secondary screen path (Open Headunit, capped publishing). */
internal fun androidAutoImageToBitmap(image: Image): Bitmap = yuvToBitmap(androidAutoImageCopy(image))

/**
 * Per-pixel YUV→RGB conversion. Runs outside the session read thread ([AutoFramePublisher]),
 * so the read thread never holds a decoder output buffer while converting.
 */
internal fun yuvToBitmap(copy: YuvFrameCopy): Bitmap {
    val width = copy.width
    val height = copy.height
    val yPlane = copy.planes[0]
    val uPlane = copy.planes[1]
    val vPlane = copy.planes[2]
    val yStride = copy.rowStrides[0]
    val uStride = copy.rowStrides[1]
    val vStride = copy.rowStrides[2]
    val uPixel = copy.pixelStrides[1]
    val vPixel = copy.pixelStrides[2]
    val pixels = IntArray(width * height)
    for (row in 0 until height) {
        val y = copy.cropTop + row
        val yRow = y * yStride
        val uRow = (y shr 1) * uStride
        val vRow = (y shr 1) * vStride
        val out = row * width
        for (col in 0 until width) {
            val x = copy.cropLeft + col
            val luma = ((yPlane[yRow + x].toInt() and 0xff) - 16).coerceAtLeast(0)
            val u = (uPlane[uRow + (x shr 1) * uPixel].toInt() and 0xff) - 128
            val v = (vPlane[vRow + (x shr 1) * vPixel].toInt() and 0xff) - 128
            val base = 298 * luma + 128
            val r = ((base + 409 * v) shr 8).coerceIn(0, 255)
            val g = ((base - 100 * u - 208 * v) shr 8).coerceIn(0, 255)
            val b = ((base + 516 * u) shr 8).coerceIn(0, 255)
            pixels[out + col] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
