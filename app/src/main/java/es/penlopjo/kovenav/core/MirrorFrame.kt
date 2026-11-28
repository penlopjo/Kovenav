package es.penlopjo.kovenav.core

import java.util.Locale
import kotlin.math.roundToInt

/**
 * La mesa de la **vía espejo**: el tamaño de la display virtual, los tres modos de encajar la pantalla
 * del teléfono en la TFT, y la franja que se recorta por las **bandas medidas** del teléfono.
 *
 * Lo que midió la tanda del 2026-11-24 (`2026-11-24-primera-moto`): `pantalla TFT OFF`, y con la pantalla
 * del teléfono encendida el espejo se veía **estirado**. La causa está en la mesa, no en el encoder: la
 * display que la app crea hoy es la **panel** (600x1024, aspect 0,586), y el Xiaomi del bolsillo es
 * 1080x2400, aspect 0,450. `AUTO_MIRROR` reproduce la pantalla del teléfono en una display de aspect
 * de panel: la imagen llega **desproporcionada** y el shader la estira contra la superficie.
 * kovemirror (github.com/nakturk/kovemirror, `ProjectionEncoder.createVirtualDisplay`) crea la display
 * con el **aspect del teléfono** (`600 x round(600 · H/W)` = 600x1333 en el Xiaomi), y esa display sí
 * muestra el teléfono sin deformar; el encoder recibe el cuadro sin deformar, y la proporción de la
 * pantalla del teléfono se conserva.
 *
 * La display es 600x1333 y la panel es 600x1024: la pantalla del teléfono **es más alta** que la
 * TFT, así que encajarla tiene tres formas, y el rider elige una:
 *
 * - `encaja` (FIT): la pantalla entera dentro de la TFT, con bandas de negro a izquierda y derecha.
 *   Ninguna letra se corta; se pierden 140 px de ancho de pantalla (el 23 % del panel).
 * - `estira` (STRETCH): la pantalla entera llena la TFT, la proporción se pierde — es lo que el
 *   campo midió estirado, y lo que kovemirror hace por defecto.
 * - `recorta` (CROP, la recomendada): la pantalla entera de ancho, y la franja que queda **entre las
 *   bandas medidas** del teléfono llena la TFT. Las cartas del teléfono (el panel de capas, la píldora,
 *   la carta de giros del SDK, la carta de ruta, el footer del SDK, la línea de la izquierda) dejan de
 *   recortarse en la TFT. Se pierden 18 px de alto (el 1,4 %), y la proporción se conserva: la imagen
 *   es el teléfono, recortada, y una línea de la ruta en el teléfono de 1,8 mm sigue midiendo 1,8 mm
 *   en la TFT.
 *
 * **Las bandas son medidas, no presupuestadas** (norma dura 4): `MapTopBand.bandPx` es el borde de abajo
 * del panel de capas / la píldora / la carta de giros, `MapBottomBand.topPx` es el borde de arriba de la
 * carta de ruta, la carta de telemetría y el footer del SDK, `MapLeftBand.edgePx` es el borde de la
 * línea de la izquierda. La franja se corta con esos bordes, en px de la raíz del teléfono, y la mesa
 * los pasa a px de la display.
 *
 * **El pad es el hueco extra que el rider pide** en mm, y su suelo es la letra: la carta de ruta mide
 * alto de carta y hueco de fila en mm (`KoveSp` / `KoveSpace` de la mesa de diseño, `TftPanelSkin`
 * los pasa a px), así que el corte no puede dejar la franja por debajo de la letra, y lo dice el log.
 * El pad en px de la display es `round(mm · dpi/25.4)`: la display se crea a la dpi de la panel
 * (`MirrorService.TFT_DPI`), y una display de 600 px de ancho mide 47,6 mm, así que el mm es la
 * **proporción de la pantalla del teléfono**; al comprimir la franja contra la panel el pad crece,
 * nunca se acorta, así que el suelo de la letra se respeta siempre.
 *
 * La mesa es JVM: se prueba en `MirrorFrameTest` (la display, los tres modos, la franja dentro de la
 * pantalla, el suelo del pad, el recorte con las bandas y el recorte con las bandas a cero).
 */
object MirrorFrame {

    /** La panel de la Kove, en px, la superficie del encoder. */
    const val PANEL_W = 600
    const val PANEL_H = 1024

    /** La pantalla entera dentro de la TFT, con bandas de negro a los lados. */
    const val FIT = "encaja"

    /** La pantalla entera llena la TFT, la proporción se pierde (lo que el campo midió estirado). */
    const val STRETCH = "estira"

    /** La franja entre las bandas medidas llena la TFT: la proporción se conserva, las cartas no se cortan. */
    const val CROP = "recorta"

    /** The modes the Ajustes chip list shows, in the order the rider reads them. */
    val modes = listOf(CROP, FIT, STRETCH)

    /** La display virtual siempre hace 600 px de ancho: el ancho de la panel, para que la superficie
     *  del encoder no cambie al pasar de una display a la otra (un códec, una superficie, 600x1024). */
    fun displayOf(phoneW: Int, phoneH: Int): Pair<Int, Int> {
        if (phoneW <= 0 || phoneH <= 0) return PANEL_W to PANEL_H
        return PANEL_W to (PANEL_W.toDouble() * phoneH / phoneW).roundToInt()
    }

    /** px de la display por mm, con la dpi de la panel. `dpi` es la que `MirrorService` da a la display. */
    fun mmToDisplayPx(mm: Float, dpi: Int): Int =
        if (dpi <= 0) 0 else (mm * dpi / 25.4f).roundToInt()

    /** Un corte nunca deja una franja por debajo de la letra: la franja mínima es la altura de la
     *  carta de letras (`KoveSp` + `KoveSpace` de la mesa, medida en mm, aquí en px de la display). */
    fun stripFloorPx(dpi: Int): Int = mmToDisplayPx(LETTER_FLOOR_MM, dpi)

    /** La franja mínima que el corte puede dejar: dos cartas de letras, la carta de giros y la de ruta. */
    const val LETTER_FLOOR_MM = 22f

    /** El recorrido del pad del rider, en mm, y el paso del mando: `●` sube 1 mm y, al techo, vuelve a 0
     *  (la misma regla del slider de transparencia). El pad se pide en mm de la pantalla del teléfono. */
    const val PAD_MIN_MM = 0f
    const val PAD_MAX_MM = 30f
    const val PAD_STEP_MM = 1f

    fun stepUpMm(mm: Float): Float =
        if (mm >= PAD_MAX_MM) PAD_MIN_MM else (mm + PAD_STEP_MM).coerceAtMost(PAD_MAX_MM)

    /** El corte de la franja, en px de la display, desde el borde de arriba y el de abajo.
     *  `topBandPx` es `MapTopBand.bandPx`, `bottomTopPx` es `MapBottomBand.topPx` (-1 = nada colgado),
     *  en px de la raíz del teléfono. El corte es el **max** de la banda medida y del pad del rider: la
     *  banda dice lo que las cartas ocupan, el pad lo que el rider pide, y la franja no puede quedar
     *  debajo de la letra. La franja nunca se corta por debajo del suelo, y nunca corta más de lo que
     *  hay: si la pantalla entera es la franja, el corte es 0. */
    fun cropOf(
        mode: String,
        phoneW: Int,
        phoneH: Int,
        dpi: Int,
        topBandPx: Int,
        bottomTopPx: Int,
        padTopMm: Float,
        padBottomMm: Float,
    ): Cut {
        val (dw, dh) = displayOf(phoneW, phoneH)
        if (mode == STRETCH || mode == FIT) return Cut(0, 0)
        if (dw <= 0 || dh <= 0 || phoneH <= 0) return Cut(0, 0)
        val bandTop = (topBandPx.coerceAtLeast(0) * dh.toDouble() / phoneH).roundToInt()
        // `-1` es la banda vacía: nada cuelga del borde de abajo, así que el hueco es 0, no la pantalla.
        val bandBottom =
            if (bottomTopPx < 0) 0
            else ((phoneH - bottomTopPx).coerceAtLeast(0) * dh.toDouble() / phoneH).roundToInt()
        val top = maxOf(bandTop, mmToDisplayPx(padTopMm, dpi))
        val bottom = maxOf(bandBottom, mmToDisplayPx(padBottomMm, dpi))
        // La franja no puede quedar por debajo del suelo de la letra, y el corte no puede pasar de la
        // pantalla: el hueco de corte es la display entera menos la franja mínima.
        val room = dh - stripFloorPx(dpi)
        val cutTop = top.coerceAtMost(room)
        val cutBottom = bottom.coerceAtMost(room - cutTop)
        return Cut(cutTop, cutBottom)
    }

    /** El ancho de la banda de negro a cada lado en `encaja`, en px de la panel: la pantalla entera
     *  encaja en la panel, y la proporción manda. `0` en los otros dos modos. */
    fun letterboxPx(mode: String, phoneW: Int, phoneH: Int): Int {
        if (mode != FIT) return 0
        val (dw, dh) = displayOf(phoneW, phoneH)
        if (dw <= 0 || dh <= 0) return 0
        val s = minOf(PANEL_W.toFloat() / dw, PANEL_H.toFloat() / dh)
        return ((PANEL_W - dw * s) / 2f).roundToInt()
    }

    /** El corte de la franja, en px de la display, medido desde los bordes de la pantalla. */
    data class Cut(val topPx: Int, val bottomPx: Int) {
        /** La franja que queda, en px de la display. */
        fun stripH(dh: Int) = (dh - topPx - bottomPx).coerceAtLeast(0)
    }

    /** La palabra de la fila del modo, la que el rider lee en Ajustes. La mesa owns las palabras: la carta
     *  del teléfono y el log leen la misma cadena, y un texto inventado en el layout es una regla que nadie
     *  puede comprobar (norma dura 3). */
    fun labelOf(mode: String): String = when (mode) {
        CROP -> "Recorta (la franja entre las cartas)"
        FIT -> "Encaja (pantalla entera, con bandas)"
        STRETCH -> "Estira (pantalla entera, deformada)"
        else -> mode
    }

    /** La línea de estado de la mesa, en las palabras del rider: el log la lee y la carta la pinta. */
    fun stateLine(mode: String, phoneW: Int, phoneH: Int, dpi: Int, cut: Cut): String {
        val (dw, dh) = displayOf(phoneW, phoneH)
        return "espejo: display $dw" + "x$dh · aspecto teléfono " +
            // El aspecto se formatea con Locale.US: con el idioma del teléfono en español el separador es
            // coma, y la línea de estado es la cadena que lee el log de campo y la carta, siempre igual.
            "%.3f".format(Locale.US, phoneW.toFloat() / phoneH) + " · modo $mode · franja recortada " +
            "${cut.topPx}+${cut.bottomPx} px · ${cut.stripH(dh)} px de pantalla · pad de " +
            "${padMm(cut, dh)} mm arriba y ${padMmBottom(cut, dh)} mm abajo"
    }

    fun padMm(cut: Cut, dh: Int): Float = if (dh <= 0) 0f else cut.topPx * 25.4f / dh
    fun padMmBottom(cut: Cut, dh: Int): Float = if (dh <= 0) 0f else cut.bottomPx * 25.4f / dh
}
