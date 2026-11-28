package es.penlopjo.kovenav.core

import kotlin.math.roundToInt

/** Geometry of the phone's full-screen mirror on the Kove TFT. */
object MirrorFrame {
    const val PANEL_W = 600
    const val PANEL_H = 1024
    const val TOP_RESERVED = PANEL_H / 8
    const val BOTTOM_RESERVED = PANEL_H / 4
    const val VISIBLE_H = PANEL_H - TOP_RESERVED - BOTTOM_RESERVED
    const val FIT = "encaja"
    const val STRETCH = "estira"

    val modes = listOf(FIT, STRETCH)

    /** Retired or invalid preferences use the full, undistorted picture. */
    fun modeOf(saved: String?): String = if (saved == STRETCH) STRETCH else FIT

    fun displayOf(phoneW: Int, phoneH: Int): Pair<Int, Int> {
        if (phoneW <= 0 || phoneH <= 0) return PANEL_W to PANEL_H
        return PANEL_W to (PANEL_W.toDouble() * phoneH / phoneW).roundToInt().coerceAtLeast(1)
    }

    fun encajeOf(mode: String, phoneW: Int, phoneH: Int): Encaje {
        val (dw, dh) = displayOf(phoneW, phoneH)
        if (modeOf(mode) == STRETCH) return Encaje(0, BOTTOM_RESERVED, PANEL_W, VISIBLE_H)
        val scale = minOf(PANEL_W.toFloat() / dw, VISIBLE_H.toFloat() / dh)
        val w = (dw * scale).roundToInt().coerceAtLeast(1)
        val h = (dh * scale).roundToInt().coerceAtLeast(1)
        return Encaje((PANEL_W - w) / 2, BOTTOM_RESERVED + (VISIBLE_H - h) / 2, w, h)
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
