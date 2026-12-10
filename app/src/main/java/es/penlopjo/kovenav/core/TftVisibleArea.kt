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
 * botonera se cortaban ~30 px por costado. La foto manda: un recorte que no se puede medir desde
 * la app se declara aquí, con las palabras de la foto en el KDoc, y todo lo que pinta la TFT cuelga
 * de estos insets y no de cero.
 */
object TftVisibleArea {
    /** Chrome superior del firmware: píxeles de lienzo que el rider no ve. */
    const val TOP_PX = 48

    /** Chrome inferior del firmware: píxeles de lienzo que el rider no ve. */
    const val BOTTOM_PX = 48

    /** Overscan lateral del firmware: píxeles de lienzo recortados por costado. */
    const val SIDE_PX = 32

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