package es.penlopjo.kovenav.core

import kotlin.math.abs

/**
 * Curvas peligrosas por delante (Todo T2.6): la geometría **pura** sobre la carretera.
 *
 * La carretera que llega aquí es la de [RouteRoad.of] (la del SDK cuando hay, los stops si
 * no) — esa garantía la lleva el watcher; la regla nunca calcula sobre la geometría en línea
 * recta de los stops cuando existe carretera del SDK («nunca con geometría de líneas rectas»,
 * Todo T2.6).
 *
 * Cómo se detecta una curva: la carretera se remuestrea en una rejilla uniforme de ~20 m
 * ([RESAMPLE_M]), para que el ángulo no dependa de la densidad de puntos del SDK, y en cada
 * punto interior se mira el cambio de rumbo entre el tramo de entrada y el de salida
 * ([RoadPois.bearing]). Si el cambio es [CURVE_ANGLE_DEG] o más, el punto es curva; los
 * puntos de curva consecutivos se agrupan en **una** curva (un hairpin no da tres avisos).
 *
 * La distancia de aviso crece con la velocidad ([lookaheadM]) pero nunca baja de
 * [MIN_LOOKAHEAD_M]. «Un aviso por curva» no lo es esto: el watcher da a cada curva un
 * episodio (`curva:<índice>`) y [RideAlerter] lo dice una sola vez. Los umbrales se ajustan
 * en campo ([campo]).
 */
object CurveAhead {

    /** Paso del remuestreo (m): el ángulo se calcula sobre una rejilla uniforme. */
    const val RESAMPLE_M = 20.0

    /** Cambio de rumbo (grados) entre tramos consecutivos que hace que un punto sea curva. */
    const val CURVE_ANGLE_DEG = 30.0

    /** El aviso nunca se acerca más que esto, ni a baja velocidad. */
    const val MIN_LOOKAHEAD_M = 150.0

    /** Un punto de la carretera remuestreada: km acumulados desde el inicio y posición. */
    data class Sample(val km: Double, val lat: Double, val lng: Double)

    /** Remuestrea la carretera a ~[RESAMPLE_M]. Con menos de 2 puntos, lista vacía. */
    fun resample(road: List<Pair<Double, Double>>): List<Sample> {
        if (road.size < 2) return emptyList()
        val out = mutableListOf(Sample(0.0, road[0].first, road[0].second))
        var carryM = 0.0
        for (i in 0 until road.size - 1) {
            val a = road[i]
            val b = road[i + 1]
            val segM = RoadPois.km(a, b) * 1000.0
            if (segM <= 1e-9) continue
            var t = 0.0
            while (t < 1.0) {
                val segRemainM = segM * (1.0 - t)
                val needM = RESAMPLE_M - carryM
                if (needM <= segRemainM) {
                    t += needM / segM
                    carryM = 0.0
                    val lat = a.first + t * (b.first - a.first)
                    val lng = a.second + t * (b.second - a.second)
                    out += Sample(out.last().km + RESAMPLE_M / 1000.0, lat, lng)
                } else {
                    carryM += segRemainM
                    t = 1.0
                }
            }
        }
        return out
    }

    /** Los km donde empieza cada curva: los puntos de curva consecutivos son una sola. */
    fun curveStartKms(road: List<Pair<Double, Double>>): List<Double> {
        val s = resample(road)
        if (s.size < 3) return emptyList()
        val starts = mutableListOf<Double>()
        var inCurve = false
        for (i in 1 until s.size - 1) {
            val isCurve = abs(headingDelta(s[i - 1], s[i], s[i + 1])) >= CURVE_ANGLE_DEG
            if (isCurve && !inCurve) starts += s[i].km
            inCurve = isCurve
        }
        return starts
    }

    /** Distancia de aviso (m) para [speedKmh]: ~3 m por km/h (≈10 s de marcha) con suelo de
     *  [MIN_LOOKAHEAD_M]. El rider los ajusta en campo. */
    fun lookaheadM(speedKmh: Float): Double = maxOf(MIN_LOOKAHEAD_M, speedKmh.toDouble() * 3.0)

    /** Índices de las curvas que el rider tiene por delante: entre él (con un margen de
     *  pocos metros por detrás, para la curva en la que ya está) y la distancia de aviso.
     *  [RideAlerter] dice cada una una sola vez (episodio `curva:<índice>`). */
    fun inWindow(curveKms: List<Double>, riderKm: Double, lookM: Double): List<Int> {
        val lookKm = lookM / 1000.0
        val out = mutableListOf<Int>()
        for (idx in curveKms.indices) {
            val km = curveKms[idx]
            if (km >= riderKm - 0.005 && km <= riderKm + lookKm) out += idx
        }
        return out
    }

    /** Cambio de rumbo (grados, -180..180) en la muestra [b] entre los tramos a→b y b→c.
     *  `internal` para que [Curviness] use **la misma** regla de rumbo (una sola geometría
     *  para la app, Todo T3.3). */
    internal fun headingDelta(a: Sample, b: Sample, c: Sample): Double {
        val din = RoadPois.bearing(a.lat to a.lng, b.lat to b.lng)
        val dout = RoadPois.bearing(b.lat to b.lng, c.lat to c.lng)
        var delta = dout - din
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return delta
    }
}