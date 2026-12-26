package es.penlopjo.kovenav.core

import kotlin.math.abs

/**
 * Puntuación de curvas de una carretera (Todo T3.3): geometría **pura**, sin estado ni red.
 *
 * La puntuación son **grados de cambio de rumbo por km**: la carretera se remuestrea en la
 * misma rejilla de ~20 m que [CurveAhead.resample] (una sola geometría para la app: T2.6 y T3.3
 * leen la misma rejilla), en cada muestra interior se mira el cambio de rumbo entre el tramo de
 * entrada y el de salida ([CurveAhead.headingDelta], sobre [RoadPois.bearing]), y se suman sus
 * valores absolutos partidos entre los km.
 *
 * **Los giros de cruce no se cuentan.** Un giro de cruce es una flexión **concentrada**: una
 * racha corta de muestras (a lo sumo [MAX_RUN], porque la rejilla puede partir un quincón de
 * 90° en dos deltas) cuya suma pasa [CROSS_DEG], con recta antes y después (< [STRAIGHT_DEG]).
 * Una curva es una flexión **sostenida**: rachas largas de deltas activas (una horquilla con
 * radio las conserva todas), o curvas suaves que no activan ninguna racha. Así la regla no
 * depende de si el quincón cae justo en la rejilla: partido como sea, la racha es corta y la
 * suma es el quincón entero.
 *
 * Con menos de 2 puntos o ~0 km la puntuación es `null`: quien llama decide y lo dice en el log
 * (la regla nunca inventa puntuación). Los umbrales se ajustan en campo ([campo]).
 */
object Curviness {

    /** |delta| a partir del cual una muestra activa una racha candidate de giro. */
    const val ACTIVE_DEG = 25.0

    /** Suma de una racha a partir de la cual el giro es de cruce (no una curva ancha). */
    const val CROSS_DEG = 60.0

    /** Una muestra vecina por debajo de esto es recta: la racha está aislada. */
    const val STRAIGHT_DEG = 15.0

    /** Máximo de muestras de una racha de giro de cruce: la rejilla de 20 m puede partir un
     *  quincón de 90° en dos deltas (~36° + ~54°); una racha más larga es una curva. */
    const val MAX_RUN = 2

    /**
     * La longitud de la carretera en km, sumada sobre su geometría: los km que pinta la fila son
     * los km de la carretera que el mapa dibuja, no lo que diga `getCurrentTimeAndDistance()`
     * (parte del rider 2026-12-26: en una ida y vuelta el SDK leía 0 km sobre una carretera de
     * ~300 km). Devuelve 0.0 con menos de dos puntos.
     */
    fun kmOf(road: List<Pair<Double, Double>>): Double {
        if (road.size < 2) return 0.0
        var km = 0.0
        for (i in 1 until road.size) {
            val (aLat, aLng) = road[i - 1]
            val (bLat, bLng) = road[i]
            val dLat = (bLat - aLat) * 111.32
            val dLng = (bLng - aLng) * 111.32 * kotlin.math.cos(Math.toRadians((aLat + bLat) / 2))
            km += Math.sqrt(dLat * dLat + dLng * dLng)
        }
        return km
    }

    /** Puntuación de la carretera (grados/km), o `null` si no se puede medir (menos de 2
     *  puntos o ~0 km). */
    fun scoreOf(road: List<Pair<Double, Double>>): Double? {
        val s = CurveAhead.resample(road)
        if (s.size < 3) return null
        val totalKm = s.last().km
        if (totalKm <= 1e-9) return null
        val n = s.size
        // El cambio de rumbo de cada muestra interior; los bordes no tienen delta.
        val delta = DoubleArray(n)
        for (i in 1 until n - 1) delta[i] = abs(CurveAhead.headingDelta(s[i - 1], s[i], s[i + 1]))
        // Rachas máximas de muestras activas: las cortas y concentrateadas con recta antes y
        // después son giros de cruce y no se cuentan; las largas (curvas) sí.
        val crossTurn = BooleanArray(n)
        var i = 1
        while (i <= n - 2) {
            if (delta[i] < ACTIVE_DEG) {
                i++
                continue
            }
            var j = i
            while (j <= n - 2 && delta[j] >= ACTIVE_DEG) j++
            val runLen = j - i
            val runSum = (i until j).sumOf { delta[it] }
            val before = if (i - 1 >= 1) delta[i - 1] else 0.0
            val after = if (j <= n - 2) delta[j] else 0.0
            if (runLen <= MAX_RUN && runSum >= CROSS_DEG && before < STRAIGHT_DEG && after < STRAIGHT_DEG) {
                for (k in i until j) crossTurn[k] = true
            }
            i = j
        }
        var sum = 0.0
        for (k in 1 until n - 1) if (!crossTurn[k]) sum += delta[k]
        return sum / totalKm
    }
}