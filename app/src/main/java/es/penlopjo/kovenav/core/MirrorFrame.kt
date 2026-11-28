package es.penlopjo.kovenav.core

import kotlin.math.roundToInt

/** Geometry of the phone's full-screen mirror on the Kove TFT. */
object MirrorFrame {
    const val PANEL_W = 600
    const val PANEL_H = 1024
    const val TOP_RESERVED = PANEL_H / 8
    const val BOTTOM_RESERVED = PANEL_H / 4
    const val VISIBLE_H = PANEL_H - TOP_RESERVED - BOTTOM_RESERVED
    const val MARGIN_MAX = 384
    const val MARGIN_STEP = 16
    const val FIT = "encaja"
    const val STRETCH = "estira"

    val modes = listOf(FIT, STRETCH)

    /** Retired or invalid preferences use the full, undistorted picture. */
    fun modeOf(saved: String?): String = if (saved == STRETCH) STRETCH else FIT

    fun displayOf(phoneW: Int, phoneH: Int): Pair<Int, Int> {
        if (phoneW <= 0 || phoneH <= 0) return PANEL_W to PANEL_H
        return PANEL_W to (PANEL_W.toDouble() * phoneH / phoneW).roundToInt().coerceAtLeast(1)
    }

    data class Margins(val top: Int = TOP_RESERVED, val bottom: Int = BOTTOM_RESERVED) {
        fun normalized() = Margins(marginOf(top), marginOf(bottom))
    }

    fun marginOf(value: Int): Int =
        ((value.coerceIn(0, MARGIN_MAX) + MARGIN_STEP / 2) / MARGIN_STEP * MARGIN_STEP)
            .coerceAtMost(MARGIN_MAX)

    fun nextMargin(value: Int): Int =
        if (marginOf(value) >= MARGIN_MAX) 0 else marginOf(value) + MARGIN_STEP

    fun needsRedraw(newFrame: Boolean, hasFrame: Boolean, changed: Boolean): Boolean =
        newFrame || (hasFrame && changed)

    fun encajeOf(mode: String, phoneW: Int, phoneH: Int, margins: Margins = Margins()): Encaje {
        val (top, bottom) = margins.normalized()
        val visibleHeight = PANEL_H - top - bottom
        val (dw, dh) = displayOf(phoneW, phoneH)
        if (modeOf(mode) == STRETCH) return Encaje(0, bottom, PANEL_W, visibleHeight)
        val scale = minOf(PANEL_W.toFloat() / dw, visibleHeight.toFloat() / dh)
        val w = (dw * scale).roundToInt().coerceAtLeast(1)
        val h = (dh * scale).roundToInt().coerceAtLeast(1)
        return Encaje((PANEL_W - w) / 2, bottom + (visibleHeight - h) / 2, w, h)
    }

    data class Encaje(val x: Int, val y: Int, val w: Int, val h: Int) {
        val u0 = 0f
        val v0 = 0f
        val u1 = 1f
        val v1 = 1f

        fun line(mode: String, dw: Int, dh: Int): String =
            "encaje $mode · display ${dw}x$dh · viewport GL $x,$y ${w}x$h · textura completa · " +
                "bandas horizontales ${PANEL_W - w} px · bandas verticales ${PANEL_H - h} px"
    }

    fun labelOf(mode: String): String = when (mode) {
        FIT -> "Encaja (pantalla entera en la franja visible)"
        STRETCH -> "Estira (franja visible, deformada)"
        else -> mode
    }
}
