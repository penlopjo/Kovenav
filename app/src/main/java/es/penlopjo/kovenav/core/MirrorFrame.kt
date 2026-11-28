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
 * El pad se pide en **mm de la pantalla del teléfono**, y la densidad del teléfono es la medida (`wm
 * density` = 450 en el Xiaomi del bolsillo), no la dpi de la panel: la mesa pasó 40 mm a 504 px con la
 * dpi de la panel (320), y eso es un pad **1,4 veces mayor** que el que el rider pidió. Lo correcto:
 * `mm · dpiDelTeléfono/25,4` da px del teléfono, y la escala a la display es `dh/phoneH` (600/1080 =
 * 0,5556). El suelo de la letra sí se mira en mm de la **panel** (la Kove, `MirrorService.TFT_DPI` =
 * 320): una franja por debajo de 22 mm de panel es una carta que el rider no lee a 60 km/h.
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

    /** px del teléfono por mm, con la densidad **medida** del teléfono (`wm density`, 450 en el Xiaomi del
     *  bolsillo). El pad lo pide el rider en mm de la pantalla del teléfono, así que el mm vive en el teléfono. */
    fun mmToPhonePx(mm: Float, phoneDpi: Int): Int =
        if (phoneDpi <= 0) 0 else (mm * phoneDpi / 25.4f).roundToInt()

    /** px de la display por mm de la **panel** de la Kove, con la dpi que `MirrorService` da a la display
     *  (`TFT_DPI` = 320). Se usa para el suelo de la letra, que se mide en mm de la panel. */
    fun mmToDisplayPx(mm: Float, dpi: Int): Int =
        if (dpi <= 0) 0 else (mm * dpi / 25.4f).roundToInt()

    /** px de la display = px del teléfono escalados a la display (`dh/phoneH` = 600/1080 = 0,5556 en el Xiaomi). */
    fun phonePxToDisplayPx(px: Int, phoneH: Int, dh: Int): Int =
        if (phoneH <= 0) 0 else (px.toDouble() * dh / phoneH).roundToInt()

    /** La densidad del teléfono guardada en la mesa, medida con `wm density` (450 en el Xiaomi 24117RN76E).
     *  La forma Ajustes la lee del `displayMetrics` del teléfono, y el servicio la lee de sus recursos; la mesa
     *  la da para el log y para los tests, y la medida del campo (450, `2026-11-28-ajustes-camino-tft`) es la
     *  que fija el número. */
    const val PHONE_DPI = 450

    /** Los dos pads sólo cortan en `recorta`: `estira` y `encaja` pintan la pantalla **entera**, y un pad no
     *  puede recortar lo que se pinta entero. La tanda entera de la tarde del 2026-11-28 se hizo en `estira`,
     *  y el rider arrastró los dos pads sin que la franja se moviese. La palabra es de la mesa, y la carta de
     *  Ajustes la lee igual que el log. */
    fun padApplies(mode: String) = mode == CROP

    /** La línea que la carta de Ajustes pone encima de los dos sliders del pad: dice el modo, si el pad corta,
     *  y cómo se compone el corte, con las mismas palabras que `stateLine` escribe en el log. */
    fun padHint(mode: String): String =
        if (padApplies(mode))
            "el corte = banda medida + pad pedido · la franja se detiene en el suelo de la letra"
        else
            "los pads solo cortan en `recorta` · el modo es $mode (la pantalla entera no se recorta)"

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
     *  en px de la raíz del teléfono. El corte es la banda medida **más** el pad del rider: la banda dice lo
     *  que las cartas ocupan, y el pad es el **hueco extra** que el rider pide encima de las cartas.
     *  **Con `max` el pad era invisible** (la palabra del rider del 2026-11-28, tarde:
     *  `siguen cortando la pantalla en el mismo sitio como que no tuviese en cuenta ese parámetro`): con la
     *  banda medida de 161 px arriba y 226 px abajo, los pads de 0..13 mm (0..128 px de display) quedaban
     *  por debajo de la banda, `max` devolvía la banda y el viewport no cambiaba. La franja no puede quedar
     *  debajo de la letra, y nunca corta más de lo que hay: si la pantalla entera es la franja, el corte es 0.
     *  `phoneDpi` es la densidad medida del teléfono (el pad se pide en mm de SU pantalla) y `tftDpi` la dpi
     *  de la panel, la que fija el suelo de la letra. */
    fun cropOf(
        mode: String,
        phoneW: Int,
        phoneH: Int,
        phoneDpi: Int,
        tftDpi: Int,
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
        // El pad del rider: mm de la pantalla del teléfono -> px del teléfono -> px de la display, **sumado**
        // a la banda medida. El pad no compite con la banda: si compite, un pad por debajo de la banda no se
        // ve nunca en la TFT, y el rider arrastra una fila que no hace nada.
        val top = bandTop + phonePxToDisplayPx(mmToPhonePx(padTopMm, phoneDpi), phoneH, dh)
        val bottom = bandBottom + phonePxToDisplayPx(mmToPhonePx(padBottomMm, phoneDpi), phoneH, dh)
        // La franja no puede quedar por debajo del suelo de la letra, y el corte no puede pasar de la
        // pantalla: el hueco de corte es la display entera menos la franja mínima.
        val room = dh - stripFloorPx(tftDpi)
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

    /** El **encaje** que el productor de textura del espejo pinta: el rectángulo de la panel donde entra el
     *  cuadro de la display, y la franja de la textura que se muestrea.
     *  `x, y, w, h` son px de la panel, con `y` **desde abajo** (el `glViewport` de GL). `u0..u1` y `v0..v1`
     *  son las coordenadas de textura de la display que entran en ese rectángulo: en `recorta` la franja
     *  recortada deja de estar en la textura, y en los otros dos modos la textura entra entera.
     *  **La escala es la mínima en `recorta` y `encaja`, y exacta en `estira`**: una escala vertical mayor
     *  que la horizontal es la letra estirada que el rider lee en la moto, así que `recorta` no estira, y
     *  la franja recortada entra a su tamaño natural, con bandas de negro arriba y abajo. */
    fun encajeOf(mode: String, phoneW: Int, phoneH: Int, cut: Cut): Encaje {
        val (dw, dh) = displayOf(phoneW, phoneH)
        if (dw <= 0 || dh <= 0) return Encaje(0, 0, PANEL_W, PANEL_H, 0f, 0f, 1f, 1f)
        if (mode == STRETCH) return Encaje(0, 0, PANEL_W, PANEL_H, 0f, 0f, 1f, 1f)
        if (mode == FIT) {
            val s = minOf(PANEL_W.toFloat() / dw, PANEL_H.toFloat() / dh)
            val w = (dw * s).roundToInt()
            val h = (dh * s).roundToInt()
            return Encaje((PANEL_W - w) / 2, (PANEL_H - h) / 2, w, h, 0f, 0f, 1f, 1f)
        }
        // `recorta`: la franja de la display que queda entre las dos bandas, a su escala natural.
        val stripH = cut.stripH(dh)
        if (stripH <= 0) return Encaje(0, 0, PANEL_W, PANEL_H, 0f, 0f, 1f, 1f)
        val s = minOf(PANEL_W.toFloat() / dw, PANEL_H.toFloat() / stripH)
        val w = (dw * s).roundToInt()
        val h = (stripH * s).roundToInt()
        return Encaje(
            (PANEL_W - w) / 2,
            (PANEL_H - h) / 2,
            w,
            h,
            0f,
            cut.topPx.toFloat() / dh,
            1f,
            (dh - cut.bottomPx).toFloat() / dh,
        )
    }

    /** El encaje del cuadro de la display en la panel. `x, y, w, h` en px de la panel (`y` desde abajo, el
     *  `glViewport`), `u0..v1` las coordenadas de textura que entran en él. */
    data class Encaje(val x: Int, val y: Int, val w: Int, val h: Int, val u0: Float, val v0: Float, val u1: Float, val v1: Float) {
        /** La línea del encaje, la que el log de campo lee para comprobar la mesa desde la TFT. */
        fun line(mode: String, dw: Int, dh: Int): String =
            "encaje $mode · display $dw" + "x$dh · viewport $x,$y ${w}x$h de panel · textura v $v0..$v1 · " +
                "bandas de negro ${(PANEL_H - h) / 2} px arriba y abajo"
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

    /** La línea de estado de la mesa, en las palabras del rider: el log la lee y la carta la pinta. El pad se
     *  dice en mm de la pantalla del teléfono (lo que el rider pidió) y el corte en px de la display. */
    fun stateLine(
        mode: String,
        phoneW: Int,
        phoneH: Int,
        phoneDpi: Int,
        tftDpi: Int,
        cut: Cut,
        padTopMm: Float,
        padBottomMm: Float,
    ): String {
        val (dw, dh) = displayOf(phoneW, phoneH)
        return "espejo: display $dw" + "x$dh · aspecto teléfono " +
            // El aspecto se formatea con Locale.US: con el idioma del teléfono en español el separador es
            // coma, y la línea de estado es la cadena que lee el log de campo y la carta, siempre igual.
            "%.3f".format(Locale.US, phoneW.toFloat() / phoneH) + " · modo $mode · franja recortada " +
            "${cut.topPx}+${cut.bottomPx} px · ${cut.stripH(dh)} px de pantalla · pad pedido " +
            "$padTopMm mm arriba y $padBottomMm mm abajo (densidad del teléfono $phoneDpi) · suelo de la " +
            "letra ${mmToDisplayPx(LETTER_FLOOR_MM, tftDpi)} px de display · " +
            encajeOf(mode, phoneW, phoneH, cut).line(mode, dw, dh)
    }
}
