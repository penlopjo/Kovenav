package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng

/**
 * The road the app projects on.
 *
 * The **SDK road** (`KoveState.routeEnvelope`, the `latLngs` of `Navigator.routeSegments`, published
 * on every probe answer and on the guided route) is the road the rider is on, so it is the road the
 * corridor is searched on, the road the radar `kmAlong` is measured on, and the road the line's marks
 * are projected on. The straight-line polyline of the stops is the fallback: planning before `Calcular`
 * (no probe answered), and the Kove panel with no route.
 *
 * The one-stop card is the case the stop-polyline cannot answer: one point is not a road, so with a
 * destination and no envelope there is no corridor, no radar projection, and no rail marks. With the
 * envelope published by the probe, the destination, the gas stations and the radars all land on the
 * road the SDK drew, and the line paints.
 */
object RouteRoad {

    /** The envelope points as the `(lat, lng)` pairs `RoadPois` and `RouteLine` consume. */
    fun pairsOf(envelope: List<LatLng>): List<Pair<Double, Double>> =
        envelope.map { it.latitude to it.longitude }

    /** The road: the SDK polyline when it is a road (2+ points), else the stops. */
    fun of(pts: List<Pair<Double, Double>>, envelope: List<LatLng>): List<Pair<Double, Double>> {
        val env = pairsOf(envelope)
        return if (env.size >= 2) env else pts
    }

    /** The length of the road in km (0 for a road of less than 2 points). */
    fun lengthKm(road: List<Pair<Double, Double>>): Double =
        if (road.size >= 2) RoadPois.cumulative(road).last() else 0.0
}
