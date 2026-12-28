package es.penlopjo.kovenav.core

/**
 * Cartografía de fondo que el rider escoge para **las dos** superficies (móvil y TFT): el motor de
 * ruteo no cambia (Google `DRIVING`/ONROAD + Valhalla/OSM OFFROAD), sólo cambia el mapa de detrás.
 * La regla vive aquí, no en un layout (norma dura 3): el teléfono y el panel pintado leen el mismo
 * [KoveState.mapSource].
 *
 * - **Google** (online) — el defecto: Nav SDK en el móvil y teselas Google en la TFT. Requiere
 *   cobertura. Es «siempre hay red y quiero el aspecto de siempre».
 * - **OSM (Mapsforge)** — cartografía vectorial descargada (opción A del spike de Valladolid): se
 *   pinta sin cobertura en las dos superficies. Si el rider la escoge sin tener ninguna zona
 *   descargada, la sección «Mapas offline» avisa (la decisión última es suya: el conmutador es
 *   manual y la app nunca cambia sola).
 *
 * El raster OSM quedó fuera: BBBike no pre-genera raster gratis y generarlo exige tilemaker/mapnik
 * en un PC (ver `docs/offline-maps.md`).
 */
enum class MapSource(
    /** La palabra que lee el rider en Ajustes y en el log. */
    val label: String,
    /** El id corto que viaja en las prefs (y en una futura clave de anillo). */
    val key: String,
) {
    Google("Google", "google"),
    Osm("OSM (Mapsforge)", "osm"),
    ;

    companion object {
        /** La opción a la que responde una clave guardada; por defecto Google (el defecto). */
        fun fromKey(saved: String): MapSource = entries.firstOrNull { it.key == saved } ?: Google

        /**
         * Aviso contextual: cierto cuando la cartografía elegida es OSM y el teléfono **no** tiene
         * ninguna zona descargada — el mapa saldría vacío. Es sólo un aviso: la elección se respeta
         * (el rider manda), la app no cambia sola la cartografía.
         */
        fun warnsNoZone(source: MapSource, downloadedZones: Int): Boolean =
            source == Osm && downloadedZones == 0

        /**
         * Oferta contextual (T4.1, punto 5 del diseño): cuando la ruta va por caminos OSM
         * (`KoveState.legalPathsOnly` on = `OFFROAD`, el router de Valhalla) y la cartografía
         * escogida es Google, la app **ofrece** la carta OSM. Sólo es una oferta: el rider la
         * confirma o la descarta y la app nunca cambia sola (la decisión última es suya).
         * [dismissed] es la memoria de sesión de la superficie del móvil: la oferta vuelve a
         * preguntarse cuando cambia la familia de caminos, no en cada recomposición.
         */
        fun offerVisible(legalPathsOnly: Boolean, source: MapSource, dismissed: Boolean): Boolean =
            legalPathsOnly && source == Google && !dismissed
    }
}