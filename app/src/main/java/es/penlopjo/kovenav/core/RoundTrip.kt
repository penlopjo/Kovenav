package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Todo T3.2 «Rutas circulares»: la geometría **pura** de la vuelta al origen, testeable en JVM.
 *
 * La idea: un círculo que **pasa por el origen** y sobre el que se colocan [POINTS] puntos
 * (el origen y dos más, 120° apartados); la ruta es origen → punto 1 → punto 2 → vuelta al
 * origen. La circunferencia del círculo es `km / ROAD_FACTOR` porque el camino real gira
 * alrededor de la geometría; [fit] mide lo que el router contesta de verdad y ajusta el radio
 * si se pasa del ±15 % (máximo [MAX_TRIES] peticiones: sin abusar del servidor público).
 *
 * El pegamento (pedir el camino, bucle de radio, publicar la vista previa) vive en
 * [RoundTripPlanner]; esto no toca ni el estado ni la red.
 */
object RoundTrip {

    /** El camino dura aproximadamente 1,3 veces la geometría circular que lo guía (gira alrededor
     *  de cerros, ríos y pueblos), así que la circunferencia del círculo es `km / 1.3`. */
    const val ROAD_FACTOR = 1.3

    /** Puntos sobre el círculo: el origen y dos más, 120° apartados. */
    const val POINTS = 3

    /** Máximo de peticiones al servidor público por vuelta (la primera medida más hasta 3 ajustes
     *  de radio): sin abusar de la instancia gratuita. */
    const val MAX_TRIES = 4

    /** La vuelta medida se acepta si queda dentro del ±15 % de los km pedidos. */
    const val TOLERANCE = 0.15

    /** Radio del círculo cuya circunferencia es `km / ROAD_FACTOR`. */
    fun radiusKm(km: Double): Double = km / ROAD_FACTOR / (2.0 * PI)

    /** El punto a `bearingDeg` grados (sentido horario desde el norte) y `km` de `a`: la inversa
     *  de [RoadPois.bearing] + [RoadPois.km] con la **misma** aproximación equirectangular que
     *  `km`, para que el círculo que aquí se construya se mida con la misma regla con la que el
     *  resto de la app mide. */
    fun pointAt(a: Pair<Double, Double>, bearingDeg: Double, km: Double): Pair<Double, Double> {
        val brg = Math.toRadians(bearingDeg)
        val dLat = (km * cos(brg)) / 6371.0
        val dLng = (km * sin(brg)) / (6371.0 * cos(Math.toRadians(a.first)))
        return Pair(a.first + Math.toDegrees(dLat), a.second + Math.toDegrees(dLng))
    }

    /** Los [POINTS] puntos del círculo de radio `radiusKm` (o el derivado de `km`) que pasa por
     *  `origin`, 120° apartados en el sentido elegido. El primero es el **origen mismo** (el
     *  círculo pasa por él); los otros dos forman con el origen un triángulo equilátero de lado
     *  `radiusKm · √3`.
     *
     *  `bearingDeg` es el rumbo de salida (por defecto, el norte): el centro del círculo queda
     *  perpendicular a él — 90° a la derecha para una vuelta en sentido horario, 90° a la
     *  izquierda para la antihoraria. */
    fun points(
        origin: Pair<Double, Double>,
        km: Double,
        clockwise: Boolean,
        bearingDeg: Double = 0.0,
        radiusKm: Double? = null,
    ): List<Pair<Double, Double>> {
        val r = radiusKm ?: radiusKm(km)
        val gamma = if (clockwise) bearingDeg + 90.0 else bearingDeg - 90.0
        val center = pointAt(origin, gamma, r)
        val phi0 = gamma + 180.0
        val step = if (clockwise) 120.0 else -120.0
        return List(POINTS) { k ->
            if (k == 0) origin else pointAt(center, phi0 + k * step, r)
        }
    }

    /** Las paradas de la carta para la vuelta: `coord:lat,lng` (las coordenadas viajan en la
     *  clave, como en una importación — [RouteOps.replaceRoute] las registra), la primera y la
     *  última llamadas «Salida» (la vuelta cierra en el origen) y las intermedias «Punto n». */
    fun pinsOf(waypoints: List<Pair<Double, Double>>): List<Prediction> =
        waypoints.mapIndexed { i, p ->
            val isEnd = i == 0 || (i == waypoints.lastIndex && waypoints.size > 1)
            Prediction(
                placeId = GpxKml.coordId(p.first, p.second),
                primary = if (isEnd) "Salida" else "Punto $i",
                secondary = "%.5f, %.5f".format(p.first, p.second),
            )
        }

    /** La vista previa que pinta la pantalla: las paradas que «Usar» pone en la carta, los km y
     *  el tiempo **medidos** (lo que contestó el router, no lo que se pidió) y los intentos que
     *  costó. */
    data class Preview(
        val pins: List<Prediction>,
        val km: Double,
        val seconds: Int,
        val tries: Int,
    )

    /** El veredicto tras medir un candidato (Todo T3.2: «ajustar el radio hasta quedar en
     *  ±15 %, máximo 4 intentos»). */
    sealed class Fit {
        /** La medida queda dentro del ±15 %: el candidato vale. */
        data object Ok : Fit()

        /** Se pasa del ±15 %: volver a intentar con este radio (el radio actual escalado por la
         * ratio medida — la distancia es proporcional al radio). */
        data class Retry(val radiusKm: Double) : Fit()

        /** Sin intentos (o km inválidos): no se toca más el servidor público. */
        data object GiveUp : Fit()
    }

    /** `tries` es el número de medidas ya hechas (1 tras la primera). [currentRadiusKm] es el
     *  radio que produjo la medida: [Fit.Retry] lo divide por la ratio `actual/pedidos`, así la
     *  circunferencia nueva queda cerca de los km pedidos. */
    fun fit(actualKm: Double, wantedKm: Double, tries: Int, currentRadiusKm: Double): Fit {
        if (wantedKm <= 0.0 || currentRadiusKm <= 0.0 || actualKm <= 0.0) return Fit.GiveUp
        val ratio = actualKm / wantedKm
        if (abs(ratio - 1.0) <= TOLERANCE) return Fit.Ok
        if (tries >= MAX_TRIES) return Fit.GiveUp
        return Fit.Retry(currentRadiusKm / ratio)
    }
}