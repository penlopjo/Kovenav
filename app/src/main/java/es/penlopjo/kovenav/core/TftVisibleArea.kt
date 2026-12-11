package es.penlopjo.kovenav.core

/**
 * **El área que de verdad ve el rider en la TFT** (regla dura 3: la regla vive en core, y regla
 * dura 4: lo que cuelga de un borde se mide o se declara, nunca se presupuesta a ojo).
 *
 * El lienzo del panel propio es de 600x1024, pero la TFT no muestra el lienzo entero: el firmware
 * dibuja su barra de chrome encima del principio y el final del vídeo y recorta los costados
 * (overscan). Evidencia de campo del 2026-12-10 (`C:\Borrar\PantallaNoche.jpg`, rodadura nocturna
 * a las 19:22): la cabecera de giro de 88 px solo asomaba una franja de ~40 px bajo la barra
 * superior, el pie de llegada de 48 px desaparecía bajo la barra inferior y la carta del raíl y la
 * botonera se cortaban ~30 px por costado. Los 48 px de entonces salieron de leer esa foto a ojo y
 * fueron demasiado pocos: la foto de las 20:37 (`tmp/field/2026-12-10-tft-encendida2/2036.jpg`,
 * guiando de noche con el build 20:27) muestra la barra superior tapando el primer botón de la
 * columna derecha y la inferior tapando la burbuja de velocidad y la píldora de la calle: medida
 * sobre esa foto, la barra superior ocupa ~8,8 % del panel (90 px de lienzo) y la inferior ~9,9 %
 * (101 px). La foto manda: un recorte que no se puede medir desde la app se declara aquí, con las
 * palabras de la foto en el KDoc, y todo lo que pinta la TFT cuelga de estos insets y no de cero.
 */
object TftVisibleArea {
    /** Chrome superior del firmware: píxeles de lienzo que el rider no ve. */
    const val TOP_PX = 90

    /** Chrome inferior del firmware: píxeles de lienzo que el rider no ve. */
    const val BOTTOM_PX = 101

    /** Overscan lateral del firmware: píxeles de lienzo recortados por costado. */
    const val SIDE_PX = 32

    const val MAX_INSET_PX = 250
    const val INSET_STEP_PX = 10

    data class Insets(val top: Int = TOP_PX, val bottom: Int = BOTTOM_PX) {
        fun normalized() = Insets(top.coerceIn(0, MAX_INSET_PX), bottom.coerceIn(0, MAX_INSET_PX))
    }

    fun nextInset(value: Int): Int = if (value >= MAX_INSET_PX) 0 else (value + INSET_STEP_PX).coerceAtMost(MAX_INSET_PX)

    /** El inset de borde de una pieza legible: el borde de diseño más el recorte del firmware. */
    fun edgeInset(baseDp: Int): Int = baseDp + SIDE_PX

    /** El borde superior de una pieza que cuelga del techo del lienzo. */
    fun topInset(baseDp: Int): Int = baseDp + TOP_PX

    /** El borde inferior de una pieza que cuelga del suelo del lienzo. */
    fun bottomInset(baseDp: Int): Int = baseDp + BOTTOM_PX

    /** ¿Cae la pieza dentro del área recortada? `true` = el rider no la leería entera. */
    fun clipped(top: Int, height: Int, canvasHeight: Int): Boolean =
        top < TOP_PX || top + height > canvasHeight - BOTTOM_PX
}