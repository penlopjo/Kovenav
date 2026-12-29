package es.penlopjo.kovenav.core

/**
 * The panel of the Kove is painted in **sections**, and a frame pays only the sections that changed.
 *
 * The bank measured why (`tmp/bench/2026-11-27-bank5/`): the panel layer cost `panel 46 ms` on the
 * worst frame and 13–32 ms on most frames of the asleep window, because the render pass had **one
 * signature for the whole tree** — 20 state values joined into a string. A GPS beat (the bar draws the
 * km the rider has run), a radar that arrives, the route envelope that the SDK refreshes: any of them
 * rebuilt **every** card, every chip row, the tile column, and the whole 600x1024 tree was measured,
 * laid out and drawn again.
 *
 * The rule is the signature **per section**, with the state each section draws named in `core`, not in
 * the paint layout (hard rule 3: state rules live in `KoveState`/core, because the phone and the
 * painted Kove panel draw the same Flows):
 *
 * - `dirtySections(prev, now)` answers which sections must be rebuilt, and the answer is a **set of
 *   names in a fixed order** so the frame log prints them.
 * - The bar (`barra`) is the only section the GPS beat dirties: rounding the km is the panel's own
 *   reading, so a jitter of 10 m must not repaint the cards.
 * - `needsLayout` is the geometry gate: the rail rebuilds label views, so it also needs layout
 *   before the detached tree can paint those labels.
 * - The two global switches (`UI en TFT`, night) take the whole tree: mirroring flips which containers
 *   are drawn and which keys are in the ring, and the palette of every card changes with night.
 *
 * The names are the words the rider reads in the log line, so the field reads `panel 6 ms (cartas ·
 * pill)` and knows what got paid, not a millisecond number with no door behind it.
 */
object PanelLayers {

    const val PILL = "pill"
    const val CHIPS = "chips"
    const val RESULTS = "resultados"
    const val CARD = "carta"
    const val RADAR = "radar"
    const val LAYERS = "capas"
    const val TILES = "tejas"
    const val BAR = "barra"
    /** **La carta de telemetría** (A35, la petición del rider del 2026-11-27): las filas que Ajustes
     *  conmuta (`Bat`, `Aut`, `Comb`, `Parcial A/B`, `Odo`) más la fila de presión cuando la cabecera
     *  reporta > 0 (Todo T2.4). Es superficie de **solo lectura**, así que no registra clave de anillo
     *  (norma dura 2), y su altura medida es la banda de abajo de la Kove. */
    const val TELEMETRY = "telemetría"
    /** **La tira del roadbook OpenRally** (Todo T4.2, lote 2d): la superficie de solo lectura de la
     *  tira en la Kove. Pinta sólo con roadbook cargado; no registra clave de anillo (norma dura 2). */
    const val ROADBOOK = "roadbook"
    /** **El banner del aviso de autonomía y repostaje** (Todo T1.3, receta C): pinta el texto que
     *  [RangeWarning.bannerText] escribe en `core` — la misma mesa que lee el banner del teléfono.
     *  Superficie de **solo lectura**: no registra clave de anillo (norma dura 2; el precedente es la
     *  línea de progreso y la carta de telemetría), y cuelga del stack de arriba a la izquierda. */
    const val RANGE = "autonomía"
    /** **El aviso del tiempo en ruta** (Todo T1.4, receta C): pinta el texto que [WeatherPlan.threatLine]
     *  escribe en `core` — la misma mesa que lee la línea de aviso de la carta del teléfono. Superficie de
     *  **solo lectura**: no registra clave de anillo (norma dura 2), y cuelga del stack de arriba a la
     *  izquierda, junto al banner de autonomía. */
    const val WEATHER = "tiempo"
    /** **El aviso AEMET en ruta** (Todo Fase D, D2): pinta el texto que [AemetAlerts.cardLine] escribe
     *  en `core` — la misma mesa que lee la línea de aviso de la carta del teléfono. Superficie de
     *  **solo lectura**: no registra clave de anillo (norma dura 2), y cuelga del stack de arriba a la
     *  izquierda, junto al aviso del tiempo. */
    const val AEMET = "avisos"
    /** **El rumbo a la siguiente parada** (Todo T2.1, receta C): pinta `CAP 235° · 4,2 km` con la
     *  flecha relativa — la misma mesa que lee el lectura del teléfono (`WaypointBearing.label`).
     *  Superficie de **solo lectura**: no registra clave de anillo (norma dura 2), y cuelga del stack
     *  de arriba a la izquierda, junto al banner de autonomía y al aviso del tiempo. */
    const val WAYPOINT = "rumbo"

    /** The fixed order the render pass walks, and the order the log prints. */
    val ORDER = listOf(PILL, CHIPS, RESULTS, CARD, RADAR, RANGE, WEATHER, AEMET, WAYPOINT, LAYERS, TILES, BAR, TELEMETRY, ROADBOOK)

    /** The sections that can change a height, a wrap or a margin: the layers card pushes the tile
     *  column and the pill down, a chip row wraps, a card that opens adds rows. `measure` + `layout`
     *  is paid only when one of these is dirty. */
    val GEOMETRY = setOf(CHIPS, RESULTS, CARD, RADAR, RANGE, WEATHER, AEMET, WAYPOINT, LAYERS, TILES, BAR, TELEMETRY, ROADBOOK)

    /** The snapshot of the state the panel draws. The panel takes it from the Flows on the main
     *  thread; the numbers are the **counters** the sections read, not the lists themselves. */
    data class Sig(
        val uiMirrored: Boolean,
        val night: Boolean,
        val nav: Boolean,
        /** The search gate ([SearchRules]): the pill, the chips and the results are drawn only with
         *  an empty card. */
        val searchOpen: Boolean,
        /** The chip query of the pill: the rider typed with the chips, not with the keyboard. */
        val chipQuery: String,
        val searchQuery: String,
        val searchResults: Int,
        val routeCardOpen: Boolean,
        /** `Seguir` / `🛣`: the route card is painted when the rider left it open **or** the routes
         *  block is open ([RouteCardRules]), so the block belongs to the card signature. */
        val routesOpen: Boolean,
        val routeStops: Int,
        val routeType: String,
        val layersOpen: Boolean,
        val traffic: Boolean,
        /** The Google Maps map type constant the panel draws. */
        val mapType: Int,
        val voice: Boolean,
        val poisOpen: Boolean,
        val roadPois: Int,
        val roadCats: Int,
        val radarWatch: Boolean,
        val radarAhead: String?,
        val radars: Int,
        /** The radar census line the panel prints. */
        val census: String,
        val variants: Int,
        val variantsBusy: Boolean,
        /** The page window of every paginated section, as one word. */
        val pages: String,
        /** The bar draws the km the rider has run, rounded to the reading of the bar. */
        val kmNow: Double,
        val totalKm: Double,
        /** Who commands the camera (the panel, the phone, the handlebar): the tile column reads it. */
        val owner: Int,
        /** **Telemetría** (A35): las banderas del grupo de Ajustes, como una palabra ordenada, y las lecturas.
         *  La fila sin dato entra en la firma como `sin dato`, porque la carta pinta `Bat sin dato` y el marco
         *  de la carta cambia de altura. */
        val telemetryFlags: String,
        val battery: String,
        val range: String,
        val fuel: String,
        /** **El banner del aviso de autonomía** (Todo T1.3): el texto que la carta pinta, vacío si no hay
         *  aviso. La firma es la lectura pintada, no el estado crudo (la regla de [TftPanelSig]): un cambio
         *  de autonomía que no cambia el texto no repinta el banner, y un texto nuevo (otro estado, otros
         *  km) sí. */
        val rangeBanner: String,
        /** **El aviso del tiempo en ruta** (Todo T1.4): el texto que [WeatherPlan.threatLine] escribe
         *  para la carta y la TFT, vacío si no hay amenaza. La firma es la lectura pintada, no el estado
         *  crudo: un aviso que se enciende, se apaga o cambia sus km repinta sólo la sección `tiempo`. */
        val weatherWarning: String = "",
        /** **El aviso AEMET en ruta** (Todo Fase D, D2): el texto que [AemetAlerts.cardLine] escribe
         *  para la carta y la TFT, vacío si no hay aviso activo que pise la ruta. La firma es la
         *  lectura pintada, no el estado crudo: un aviso que se enciende, se apaga o cambia repinta
         *  sólo la sección `avisos` (`PanelLayers.AEMET`), el latido de la GPS no lo toca. */
        val aemetWarning: String = "",
        /** **El rumbo a la siguiente parada** (Todo T2.1): el texto que pinta el lectura
         *  (`WaypointBearing.label`), vacío si no hay parada. La firma es la lectura pintada, igual que
         *  `rangeBanner`/`weatherWarning`: un rumbo que cambia de km o de parada repinta sólo `rumbo`. */
        val waypoint: String = "",
        /** **Parciales A/B** (Todo T2.1): las etiquetas que la carta pinta (`12,3 km`), vacías si su
         *  fila está apagada (así una carta sin parciales no repinta cuando el medidor acumula). La
         *  firma es la lectura pintada, igual que `battery`/`range`/`fuel`. */
        val partialA: String = "",
        val partialB: String = "",
        /** **Odómetro y presión** (Todo T2.4): la etiqueta que la carta pinta (`457,0 km`) sólo si su
         *  fila está encendida, y la fila de presión (`Presión 33`) sólo si la cabecera reporta > 0;
         *  vacías si no se pintan, así que un dato que la carta no pinta no repinta nada. La firma es
         *  la lectura pintada, igual que `partialA`/`partialB`. */
        val odo: String = "",
        val tire: String = "",
        /** **La tira del roadbook** (Todo T4.2, lote 2d): la lectura pintada (`RoadbookStrip.sigText`:ventana de filas, fila efectiva y corrección), vacía si no hay roadbook. La firma es la lectura pintada, igual que `rangeBanner`: un latido de GPS que no cambia la tira no la repinta. */
        val roadbook: String = "",
        /** **La tira en PDF** (Todo T4.2, lote 5): tamaño de página y desplazamiento en puntos;
         *  cambia al cargar/vaciar la tira o al desplazarla con `▲`/`▼`. Repinta la sección
         *  `roadbook` (la misma familia: hoja a lienzo completo). */
        val pdf: String = "",
        val lineData: Int = 0,
    )

    /** Which sections must be rebuilt. The answer is in [ORDER], so the log is stable. */
    fun dirtySections(prev: Sig?, now: Sig): Set<String> {
        if (prev == null) return ORDER.toSet()
        val d = LinkedHashSet<String>()
        if (prev.uiMirrored != now.uiMirrored) d += ORDER
        if (prev.night != now.night) d += ORDER
        if (prev.nav != now.nav) {
            // Guiding changes which surfaces are drawn: the planning column closes, the route card
            // stays, the bar draws the km, the tile column loses `■`.
            d += CHIPS; d += RESULTS; d += CARD; d += TILES; d += BAR
        }
        if (prev.searchOpen != now.searchOpen) {
            d += PILL; d += CHIPS; d += RESULTS
        }
        if (prev.searchQuery != now.searchQuery) d += PILL
        if (prev.chipQuery != now.chipQuery) { d += CHIPS; d += RESULTS }
        if (prev.searchResults != now.searchResults) d += RESULTS
        if (prev.routeCardOpen != now.routeCardOpen ||
            prev.routesOpen != now.routesOpen ||
            prev.routeStops != now.routeStops ||
            prev.routeType != now.routeType
        ) {
            d += CARD
        }
        if (prev.layersOpen != now.layersOpen ||
            prev.traffic != now.traffic ||
            prev.mapType != now.mapType ||
            prev.voice != now.voice
        ) {
            d += LAYERS
        }
        if (prev.radarWatch != now.radarWatch ||
            prev.radarAhead != now.radarAhead ||
            prev.radars != now.radars ||
            prev.census != now.census
        ) {
            d += RADAR
        }
        if (prev.poisOpen != now.poisOpen ||
            prev.roadPois != now.roadPois ||
            prev.roadCats != now.roadCats ||
            prev.variants != now.variants ||
            prev.variantsBusy != now.variantsBusy
        ) {
            d += RESULTS
        }
        // **La carta de telemetría paga su propia sección** (A35): una bandera de Ajustes, una lectura nueva
        // de la batería, o una fila que pasa a `sin dato` cambian la carta y su altura (la banda de abajo). El
        // temblor de la batería (1 %) no es repintado: la firma es la lectura que la carta imprime.
        if (prev.telemetryFlags != now.telemetryFlags ||
            prev.battery != now.battery ||
            prev.range != now.range ||
            prev.fuel != now.fuel ||
            prev.partialA != now.partialA ||
            prev.partialB != now.partialB ||
            prev.odo != now.odo ||
            prev.tire != now.tire
        ) {
            d += TELEMETRY
        }
        // **El banner de autonomía paga su propia sección** (Todo T1.3): la firma es el texto que la carta
        // pinta (`rangeBanner`), así que un aviso que se enciende, se apaga o cambia sus km repinta sólo
        // el banner, y el latido de la GPS (que cambia `kmNow`) no lo toca.
        if (prev.rangeBanner != now.rangeBanner) d += RANGE
        // **El aviso del tiempo en ruta paga su propia sección** (Todo T1.4): la firma es el texto que
        // pintan la carta y la TFT (`weatherWarning`), así que un aviso que se enciende o cambia repinta
        // sólo `tiempo`, y el latido de la GPS (que cambia `kmNow`) no lo toca.
        if (prev.weatherWarning != now.weatherWarning) d += WEATHER
        // **El aviso AEMET en ruta paga su propia sección** (Todo Fase D, D2): la firma es el texto que
        // pintan la carta y la TFT (`aemetWarning`), así que un aviso que se enciende o cambia repinta
        // sólo `avisos`, y el latido de la GPS (que cambia `kmNow`) no lo toca.
        if (prev.aemetWarning != now.aemetWarning) d += AEMET
        // **El rumbo a la siguiente parada paga su propia sección** (Todo T2.1): la firma es el texto
        // que pinta la carta y la TFT (`waypoint`), así que un rumbo que cambia repinta sólo `rumbo`, y
        // el latido de la GPS (que cambia `kmNow`) no lo toca.
        if (prev.waypoint != now.waypoint) d += WAYPOINT
        if (prev.roadbook != now.roadbook) d += ROADBOOK
        if (prev.pdf != now.pdf) d += ROADBOOK
        // A page window moves rows inside one section, and the section that moves is the section the
        // ring key belongs to: the pages word names them all, so the rebuild is the set of sections.
        if (prev.pages != now.pages) d += ORDER
        if (prev.kmNow != now.kmNow) d += BAR
        if (prev.totalKm != now.totalKm) d += BAR
        if (prev.lineData != now.lineData) d += BAR
        if (prev.roadPois != now.roadPois || prev.roadCats != now.roadCats ||
            prev.radars != now.radars || prev.routeStops != now.routeStops
        ) d += BAR
        if (prev.owner != now.owner) d += TILES
        return ORDER.filter { it in d }.toSet()
    }

    /** The geometry gate: the layout pass is paid only when a section that can push the band changed. */
    fun needsLayout(dirty: Set<String>): Boolean = dirty.any { it in GEOMETRY }

    /** The frame cost line names what got paid. */
    fun logOf(dirty: Set<String>): String =
        if (dirty.isEmpty()) "ninguna" else ORDER.filter { it in dirty }.joinToString("·")

    /** The frame log line: `panel 6 ms (cartas · pill)`. One line, the layers in the fixed order. */
    fun frameLog(panelMs: Long, dirty: Set<String>): String =
        "panel $panelMs ms (${logOf(dirty)})"

    /** **The union of the dirty rects of one frame**, in canvas px, as `[l, t, r, b]`.
     *
     *  The bank of 2026-11-27 (`tmp/bench/2026-11-27-bank6/`) showed the second half of the cost:
     *  `panel 17 ms ninguna` — the section pass had nothing to rebuild (no state changed), and the panel
     *  layer was repainted **whole** anyway because a view invalidated itself (the bar's `lineView`, the
     *  ring ripple, a chip focus). A whole-tree draw of 600x1024 is 13–17 ms; the bar that moves at 1 Hz
     *  is a rect of a few hundred px, and the frame must pay the rect, not the screen.
     *
     *  The union is the clip, and an empty list is nothing to draw: `null` means the frame does not pay a
     *  panel draw at all. A rect that touches the whole canvas keeps the union, so the honest number is
     *  the union, not a budget. */
    fun union(rects: List<IntArray>): IntArray? {
        if (rects.isEmpty()) return null
        var l = Int.MAX_VALUE
        var t = Int.MAX_VALUE
        var r = Int.MIN_VALUE
        var b = Int.MIN_VALUE
        for (x in rects) {
            if (x[2] <= x[0] || x[3] <= x[1]) continue
            l = minOf(l, x[0]); t = minOf(t, x[1]); r = maxOf(r, x[2]); b = maxOf(b, x[3])
        }
        if (r <= l || b <= t) return null
        return intArrayOf(l, t, r, b)
    }

    /** The clip is named in the cost line, so the field reads the area paid, not just the time. */
    fun clipLog(clip: IntArray?): String =
        if (clip == null) "sin capa" else "clip ${clip[2] - clip[0]}x${clip[3] - clip[1]}"

    /** The km the bar can show: a jitter of 10 m is not a repaint. The reading of the bar is 0.1 km. */
    fun kmReading(lat: Double, lng: Double, refLat: Double, refLng: Double): Double =
        Math.round(Geo.km(lat, lng, refLat, refLng) * 10.0) / 10.0

}
