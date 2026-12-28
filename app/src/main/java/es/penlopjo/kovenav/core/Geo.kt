package es.penlopjo.kovenav.core

/**
 * La geometría esférica compartida: la distancia entre dos puntos de la carta. Existe porque
 * tres mesas la necesitaban (las bandas del panel, la búsqueda de POI offline y la reparación de
 * rutas, Todo Fase D) y cada una con su copia privada: una sola fórmula, un solo radio, y el test
 * la juzga una vez (norma dura 1 en espíritu: las mesas se comparten, no se derivan).
 *
 * Radio medio de la Tierra (6 371 km), el mismo de las copias que sustituye: los centímetros que
 * cambia un radio u otro no alcanzan ni a un carril, y la app trabaja con metros y kilómetros de
 * carta, no con geodesia.
 */
object Geo {

    private const val R_M = 6_371_000.0

    /** La gran círculo entre los dos puntos, en **metros**. */
    fun meters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * R_M * Math.asin(Math.min(1.0, Math.sqrt(a)))
    }

    /** Lo mismo en **kilómetros** (la mesa de las bandas del panel). */
    fun km(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double =
        meters(lat1, lng1, lat2, lng2) / 1000.0
}