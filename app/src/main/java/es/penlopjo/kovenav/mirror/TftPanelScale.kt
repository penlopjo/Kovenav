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
     * limit. 0.7 is the factor that keeps both jobs:
     *
     * - a card letter is 21 px = 1.67 mm (70 % of the phone's), a tile 61 px = 4.8 mm;
     * - **the 8 tiles of guiding fit the visible strip**: 8·61 + 7·11 px of gaps = 565 px, from
     *   y 152 to 717, above the bike-data strip that starts at 768. At 0.75 the tile is 66 px →
     *   640 px, so `■` lands **under** the strip, off the screen, and the ring refuses it (a tile
     *   the rider cannot see is not a tile).
     */
    const val PANEL_SCALE = 0.7f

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
