package es.penlopjo.kovenav.ui

import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.core.TrackColor
import es.penlopjo.kovenav.core.TrackStyle
import es.penlopjo.kovenav.core.TrackWidth
import es.penlopjo.kovenav.ui.theme.CartBrown
import es.penlopjo.kovenav.ui.theme.CartCyan
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.DangerRed
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.RouteYellow

/**
 * Todo Fase D, D5 — la mesa compartida de los estilos de track: **token → color, grosor y
 * transparencia**. El overlay del móvil (`MapRouteOverlay`) y la pintura de la TFT
 * (`TftRoutePaint`) leen esta misma mesa, así una track no puede ser amarilla en una pantalla y
 * cian en la otra (norma dura 3), y ninguna superficie inventa literales (norma dura 1: los
 * colores salen de `Color.kt`, los grosores de `KoveStroke`).
 *
 * Kotlin puro (`Color` de Compose es una value class): el mapeo se comprueba una vez en el test
 * JVM, como el resto de la mesa de diseño.
 */
object TrackStyles {

    /** El token como ARGB **sin** transparencia (el byte alfa lo aplica [argb]). */
    fun argbNoAlpha(color: TrackColor): Int = when (color) {
        /** El amarillo de la carretera: la track se lee como carretera. */
        TrackColor.ROAD -> RouteYellow.toArgb()
        /** El cian de acento: la track destaca sobre la carta. */
        TrackColor.ACCENT -> CartCyan.toArgb()
        /** El rojo de peligro: la track es una alerta. */
        TrackColor.ALERT -> DangerRed.toArgb()
        /** La tinta clara: legible sobre los dos estilos de carta CartoDroid (la línea de ruta
         *  no cambia con el modo, así que la track tampoco). */
        TrackColor.INK -> CartWhite.toArgb()
        /** La tierra: la track en el color de la carta. */
        TrackColor.EARTH -> CartBrown.toArgb()
    }

    /** Patrón discontinuo de la track: `[trazo, hueco]` proporcionales al grosor del trazo, para
     *  que una track nunca se lea como ruta (campo 2026-12-29: una track amarilla gruesa quedó
     *  confundida con la ruta tras «Vaciar»). Los mismos números las llevan las tres vías de
     *  pintado (TFT `DashPathEffect`, Google `PolylineOptions.pattern` y mapsforge
     *  `setDashPathEffect`), escalados al grosor de cada superficie. */
    fun dash(widthPx: Float): FloatArray = floatArrayOf(3f * widthPx, 2f * widthPx)

    /** El estilo como ARGB con la transparencia aplicada (el porcentaje del token, 0..255). */
    fun argb(style: TrackStyle): Int {
        val rgb = argbNoAlpha(style.color) and 0xFFFFFF
        val a = (style.alpha.percent * 255) / 100
        return (a shl 24) or rgb
    }

    /** El token de grosor como el número que paga la línea de ruta: los tres pasos son la mesa
     *  (`TRAIL` 6, `ROUTE` 8, `ROUTE_CASING` 14), nunca un número local. */
    fun widthDp(width: TrackWidth): Float = when (width) {
        TrackWidth.THIN -> KoveStroke.TRAIL
        TrackWidth.ROAD -> KoveStroke.ROUTE
        TrackWidth.BOLD -> KoveStroke.ROUTE_CASING
    }
}