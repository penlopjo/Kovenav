package es.penlopjo.kovenav.mirror

/**
 * La mesa de medidas de la pantalla pintada de la Kove: el factor de escala que calibra el campo y las
 * filas por página de cada sección paginada. Salen del `companion object` de `TftPanelOverlay.kt` por la
 * regla dura 9 de AGENTS.md: la escala es la lectura de campo que el banco escribe, y vive sola, para que
 * `PanelBand`, el `PanelSkin` y el render la lean de un único sitio.
 */
internal object TftPanelScale {
    /**
     * The panel size scale, the knob the field calibration turns.
     *
     * The phone is ≈1080 px wide at density 2.75 (440 dpi); the panel canvas is 600 px
     * wide at density 2.0. A 15 sp card letter is 41 px on the phone (3.8 % of its
     * canvas) and 30 px on the panel (5 % of its canvas), and the Kove head unit screen
     * is physically smaller than the phone screen, so on the bike every card, chip and
     * button came out **twice the size** of the same dialog on the phone, and the strip
     * of 640 px the rider can see only held a pill and two rows.
     *
     * One factor multiplies every dp/sp of the overlay (widths, paddings, corner radii,
     * strokes, chips, text), so the panel keeps the phone shapes at the relative size the
     * rider reads as the same app. The Kove HUD strips (turn arrow, bike data) are window
     * geometry, so they are **not** scaled. Calibrate by eye on the real screen: the log
     * prints the factor in force, and the rider says if it is big or small.
     *
     * 0.5 bought rows and **cost readability**: at 320 dpi a 15 sp letter is 15 px = 1.2 mm and
     * a 44 dp tile is 44 px = 3.5 mm, **half the physical size the same control has on the phone
     * at 440 dpi** (2.4 mm, 7 mm). A rider at arm's length over a moving bike reads letters above
     * 1.5 mm, so the panel became a map with invisible words on it — the exact thing the rider
     * reported ("no veo ningún control"), with the tiles painted and the words under the reading
     * limit. The earlier 0.7 calibration kept the controls readable. 0.65 makes the overlay
     * approximately 7% smaller while keeping a 12 sp META letter at 15.6 px = 1.56 mm and a
     * 44 dp tile at 57.2 px. The 1.5 mm floor is a geometric check, not a substitute for reading
     * the letters and operating the ring on the physical screen.
     */
    const val PANEL_SCALE = 0.65f

    /**
     * Rows per page of each paginated section. They are the truncation the panel already
     * measured on the real screen (`results.take(4)`, `route.take(6)`, `roadPois.take(4)`,
     * `variants.take(4)`, two rows of chips): the page window draws the same rows the rider
     * was reading, and the rows that were dropped are the rows ▲▼ bring in, so no page is
     * taller than the 320 dp strip the Kove HUD leaves free. The radar rows are not
     * paginated: they draw no key, so the ring is never inside that section.
     */
    const val CHIPS_PAGE = 6
    const val RESULTS_PAGE = 4
    const val WAY_PAGE = 6
    const val POIS_PAGE = 4
    const val VARIANTS_PAGE = 4
    const val CATS_PAGE = 6
}

/**
 * **La escala del frame pintado** (teselas, ruta, pins, flecha del rider): la superficie que
 * `TftFrameSource` pinta alrededor del panel. Es una superficie aparte — el panel ya tiene su
 * factor ([TftPanelScale.PANEL_SCALE]) — y se calibra con el mismo patrón: el banco escribe el
 * factor y el campo lo ajusta.
 *
 * Hoy la pantalla del móvil muestra ~930 m de ancho a zoom 16 (≈1080 px a 440 dpi, 1.53 teselas); la pantalla
 * de la Kove (600 px, 320 dpi) muestra la misma información a zoom 16 con teselas de 512 px:
 * ~714 m de ancho (1.17 teselas), y la ruta, los pins y la flecha salen ~30 % **más grandes** que en el
 * móvil. La fórmula que trae el TFT a la misma tierra del móvil es `704 · 600 / 1080 = 392`
 * (1.53 teselas de 600 px, la misma fracción del móvil).
 *
 * **La fuente de la tesela no cambia** (sigue siendo 256 px a `scale=2`, 512 px de bitmap): aquí
 * solo cambia el tamaño **pintado**, una reducción que agudiza en vez de borrar. Los pins y la
 * flecha usan [ELEMENT_SCALE]: el chevron de 44 dp es 121 px en el móvil (11,2 % de la pantalla)
 * y 88 px hoy en la Kove (14,7 %); 0,75 lo deja en ~66 px (11,0 %), la misma proporción.
 *
 * El Kove HUD (flecha de giro, datos de la bici) no se escala: es geometría de ventana.
 * Calibrar a ojo en el campo: el banco imprime el factor en `TftFrameSource.costLine`.
 */
internal object TftFrameScale {
    /** Los px pintados por tesela en la pantalla de la Kove. */
    const val TILE_PX = 392
    /** El multiplicador de la ruta, los pins y la flecha del rider. */
    const val ELEMENT_SCALE = 0.75f
}
