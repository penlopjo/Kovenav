package es.penlopjo.kovenav.core

import kotlin.math.roundToInt

/**
 * **La regla del mapa como protagonista** (decisión del rider 2026-12-10): todo elemento que se
 * monta sobre el mapa cuelga de los bordes de su superficie con el borde mínimo (el token `EDGE` de
 * `KoveSpace`, pasado como parámetro para que [core] no lea de `ui/theme`), y la franja inferior
 * reparte el ancho entre la carta de ruta y la telemetría **sin solape**: la carta toma lo que
 * queda después de los dos bordes, del hueco y de la telemetría **medida** (norma dura 4: las bandas
 * se miden, nunca se presupuestan -- aquí el ancho de la telemetría entra medido).
 *
 * Evidencia de campo 2026-12-10 (`C:\Borrar\MapaTelefono.jpg`): con la carta fijada a `0.78` y la
 * telemetría colgada a la derecha, el texto de la carta desaparecía bajo la tarjeta de telemetría;
 * y el padding aplicado dos veces (llamada + `BottomCards`) dejaba 24 dp por lado, «casi no queda
 * mapa entre ellas».
 */
object MapOverlayLayout {

    /** El borde mínimo en píxeles de la superficie: el token en dp escalado por la densidad. */
    fun edgePx(density: Float, edgeDp: Float): Int =
        if (density <= 0f || edgeDp <= 0f) 0 else (edgeDp * density).roundToInt()

    /**
     * El ancho que queda para la carta de ruta en la franja inferior: superficie menos los dos
     * bordes y, si hay telemetría visible, menos el hueco y su ancho medido. Sin telemetría la
     * carta paga sólo los dos bordes; si la telemetría medida se come todo, la carta queda en cero
     * y nunca en negativo.
     */
    fun routeWidthPx(surfaceWidthPx: Int, telemetryWidthPx: Int, edgePx: Int, gapPx: Int): Int {
        if (surfaceWidthPx <= 0) return 0
        val free = surfaceWidthPx - 2 * edgePx
        if (telemetryWidthPx <= 0) return free
        return maxOf(0, free - gapPx - telemetryWidthPx)
    }

    /** El borde izquierdo de la telemetría: la superficie menos su borde derecho y su ancho medido. */
    fun telemetryLeftPx(surfaceWidthPx: Int, telemetryWidthPx: Int, edgePx: Int): Int =
        if (surfaceWidthPx <= 0) 0 else surfaceWidthPx - edgePx - telemetryWidthPx

    /**
     * El borde superior de la banda pintada: cuelga del **área visible**, no del lienzo en bruto.
     * Con la cabecera de guidance visible ocupa desde el inset del chrome hasta su altura
     * **medida**; sin ella, la píldora y las cartas cuelgan del inset inferior. Campo 2026-12-10
     * 18:06 (ImagenTFTEncendido.jpg): el chrome del firmware (18:06 / GEAR / RPM) vive **fuera**
     * de la ventana de vídeo. Campo 2026-12-10 19:22 (PantallaNoche.jpg): el firmware además
     * recorta bordes del vídeo (overscan), así que la regla viva es [TftVisibleArea]: la banda
     * empieza donde el rider ve, ni un píxel antes.
     */
    fun bandTopPx(canvasH: Int, headerVisible: Boolean, headerHPx: Int, edgePx: Int, topInsetPx: Int): Int {
        if (canvasH <= 0) return 0
        val top = maxOf(edgePx, topInsetPx)
        return if (headerVisible) top + headerHPx else top
    }

    /** El borde inferior de la banda pintada: el pie, si es visible, acaba a su altura medida
     *  desde el inset inferior del área visible; sin él, las cartas cuelgan de ese inset. */
    fun bandBottomPx(canvasH: Int, footerVisible: Boolean, footerHPx: Int, edgePx: Int, bottomInsetPx: Int): Int {
        if (canvasH <= 0) return 0
        val bottom = canvasH - maxOf(edgePx, bottomInsetPx)
        return bottom - if (footerVisible) footerHPx else 0
    }
}