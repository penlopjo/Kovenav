package es.penlopjo.kovenav.core

/**
 * Todo Fase D (D1): la regla pura del **guarda de la ruta sin guía**. DMD2 avisa cuando el rider
 * se sale de la línea que lleva o cuando la va en dirección contraria; KoveNav sólo lo decía en la
 * guía OSM ([OsmGuide.offRoute], el mismo 1 km) y la dirección contraria no existía en ningún
 * sitio. Este guarda cubre el caso que queda: la ruta cargada (un GPX importado, puntos en orden)
 * **sin guía del SDK ni de OSM** — el rider con la carta delante y la línea por delante.
 *
 * Dos reglas, ambas sobre **una sola proyección** ([RoadPois.projectFull], la misma del radar, la
 * barra de progreso y la guía OSM: dos proyecciones pondrían el aviso y la carta en metros
 * distintos):
 *
 * - **Fuera de ruta**: a más de [OFF_ROUTE_KM] km de la línea. El mismo 1 km de [OsmGuide] y de
 *   [RadarWatch]: una regla de fuera de ruta para toda la app, no una por avisador.
 * - **Dirección contraria**: con velocidad y rumbo válidos, el rumbo del rider y el rumbo del
 *   segmento en el que proyecta difieren más de [WRONG_WAY_DEG]°. Parado ([MIN_SPEED_MPS]) o sin
 *   rumbo (`bearingDeg < 0`, el rumbo que deja [carriedBearing] sin dato) **no** hay dirección que
 *   juzgar: sólo se mira lo lejos que está.
 *
 * La regla es **instantánea**: el episodio (decirlo una vez por salida, como el `OFF` de
 * [OsmVoice]), la histéresis de los segundos y el log viven en el watcher ([TrackWatcher], el
 * muestreo de [CurveWatcher]), no aquí. Pura para que la prueba JVM la camine sin Android.
 */
object TrackGuard {

    /** Más lejos que esto de la línea, el rider no está en la ruta: el mismo 1 km de [OsmGuide]
     *  y del radar, para que «fuera de ruta» sea el mismo número en toda la app. */
    const val OFF_ROUTE_KM = 1.0

    /** Diferencia de rumbo por encima de esto entre el rider y la línea: dirección contraria.
     *  120° deja pasar una curva cerrada y un cruce; sólo un giro de más de un tercio del círculo
     *  es ir a propósito en contra. */
    const val WRONG_WAY_DEG = 120.0

    /** Por debajo de esta velocidad (m/s) no hay dirección que juzgar: la bici parada en un
     *  cruce no va «en dirección contraria». El umbral del rumbo de [carriedBearing]. */
    const val MIN_SPEED_MPS = 1.5f

    /** La voz del aviso de dirección contraria, en las palabras que lee el rider. El de fuera de
     *  ruta reutiliza [OsmVoice.OFF_TEXT] («Estás fuera de la ruta»): el mismo número y las
     *  mismas palabras en toda la app, guide OSM o guarda sin guía. */
    const val WRONG_WAY_TEXT = "Vas en dirección contraria a la ruta"

    /** Lo que el watcher consume: los dos avisos y lo lejos que está (para la línea de log). */
    data class State(
        val offRoute: Boolean,
        val wrongWay: Boolean,
        val offKm: Double,
    )

    /**
     * El estado instantáneo del rider sobre [road] (la línea, `(lat, lng)` en orden). Sin dos
     * puntos no hay línea que guardar: todo falso. La dirección sólo se juzga con velocidad por
     * encima de [MIN_SPEED_MPS] y rumbo válido ([RideFix.bearingDeg] deja `-1` cuando no lo hay).
     */
    fun stateOf(
        road: List<Pair<Double, Double>>,
        lat: Double,
        lng: Double,
        speedMps: Float,
        bearingDeg: Float,
    ): State {
        if (road.size < 2) return State(offRoute = false, wrongWay = false, offKm = 0.0)
        // El orden del Triple de `projectFull` es (km por la línea, km fuera de ella, rumbo del
        // segmento): lo lejos que está es el segundo, no el primero.
        val (_, offKm, segBearing) = RoadPois.projectFull(road, lat, lng)
        val offRoute = offKm > OFF_ROUTE_KM
        val moving = speedMps >= MIN_SPEED_MPS
        val hasBearing = bearingDeg >= 0f
        val wrongWay = moving && hasBearing && angleBetween(bearingDeg.toDouble(), segBearing) > WRONG_WAY_DEG
        return State(offRoute = offRoute, wrongWay = wrongWay, offKm = offKm)
    }

    /** La diferencia angular más corta entre dos rumbos en grados: 0…180. `angleBetween(350, 10)`
     *  es 20, no 340: el círculo no tiene costura que muerda. */
    fun angleBetween(aDeg: Double, bDeg: Double): Double {
        val d = Math.abs(((aDeg - bDeg) % 360.0 + 360.0) % 360.0)
        return if (d > 180.0) 360.0 - d else d
    }
}