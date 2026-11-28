package es.penlopjo.kovenav.core

import kotlin.math.abs

/** Experimental full-buffer sampling while retaining the SurfaceTexture orientation. */
object MirrorTextureTransform {
    fun expand(source: FloatArray, target: FloatArray): Boolean {
        require(source.size == 16 && target.size == 16 && source !== target)
        val x0 = source[0]
        val x1 = source[4]
        val y0 = source[1]
        val y1 = source[5]
        val width = abs(x0) + abs(x1)
        val height = abs(y0) + abs(y1)
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f ||
            !source[12].isFinite() || !source[13].isFinite()
        ) return false
        source.copyInto(target)
        target[0] = x0 / width
        target[4] = x1 / width
        target[12] = -(minOf(0f, x0) + minOf(0f, x1)) / width
        target[1] = y0 / height
        target[5] = y1 / height
        target[13] = -(minOf(0f, y0) + minOf(0f, y1)) / height
        return true
    }
}
