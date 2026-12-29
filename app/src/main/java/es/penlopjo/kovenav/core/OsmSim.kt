package es.penlopjo.kovenav.core

/**
 * La carrera simulada por la carretera del router (banco OFFROAD sin moto, campo 2026-12-29).
 *
 * El simulador del SDK no mueve la posición y con `Rutas solo por caminos legales` mandan
 * Valhalla y [OsmNav], así que la prueba «sin mover la moto» de la guía OFFROAD necesita su
 * propia carrera: un punto que avanza a lo largo de [OsmPlan.pts] a la velocidad que eligió el
 * rider. Es **pura**: no toca mesas ni coroutines; el vigía ([OsmSimWatcher]) le pide el punto
 * de cada latido y escribe la posición.
 *
 * [OsmPlan.cum] está en kilómetros (lo publica [RoadPois.cumulative] al decodificar), así que
 * [at] trabaja en metros y divide por 1000: una unidad mal llamada aquí es una carrera que
 * arranca a 3,6 km/h o que salta la ruta entera en un latido.
 */
object OsmSim {

    /**
     * El punto a `distM` metros a lo largo de la polilínea: interpolación lineal entre los dos
     * puntos que cierran la distancia. Fuera de la ruta se recorta a los extremos (al llegar, el
     * punto se queda en el destino y no sigue caminando hacia el vacío).
     */
    fun at(pts: List<Pair<Double, Double>>, cumKm: List<Double>, distM: Double): Pair<Double, Double>? {
        if (pts.size < 2 || cumKm.size != pts.size || distM.isNaN()) return null
        val d = (distM / 1000.0).coerceIn(0.0, cumKm.last())
        var i = 1
        while (i < cumKm.size && cumKm[i] < d) i++
        val a = pts[i - 1]
        val b = pts[i]
        val seg = cumKm[i] - cumKm[i - 1]
        if (seg <= 0.0) return a
        val t = (d - cumKm[i - 1]) / seg
        return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
    }

    /** La distancia del latido siguiente: metros ganados = km/h ÷ 3,6 × segundos (60 km/h son
     *  16,67 m/s; multiplicar por 3,6 sería una carrera a 216 km/h). */
    fun advance(distM: Double, speedKmh: Float, dtSec: Float): Double = distM + speedKmh.toDouble() / 3.6 * dtSec
}