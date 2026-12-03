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

    /** Splits [road] at the rider's closest projection `(lat, lng)` into `(traveled, ahead)`. */
    fun splitAtRider(road: List<LatLng>, lat: Double, lng: Double): Pair<List<LatLng>, List<LatLng>> {
        if (road.size < 2) return emptyList<LatLng>() to road
        var bestSeg = 0
        var bestT = 0.0
        var bestOff = Double.MAX_VALUE
        for (i in 0 until road.size - 1) {
            val a = road[i]
            val b = road[i + 1]
            val dLat = b.latitude - a.latitude
            val dLng = b.longitude - a.longitude
            val len = dLat * dLat + dLng * dLng
            val t = if (len > 1e-12) {
                (((lat - a.latitude) * dLat + (lng - a.longitude) * dLng) / len).coerceIn(0.0, 1.0)
            } else 0.0
            val pLat = a.latitude + t * dLat
            val pLng = a.longitude + t * dLng
            val off = RoadPois.km(pLat to pLng, lat to lng)
            if (off < bestOff) {
                bestOff = off
                bestSeg = i
                bestT = t
            }
        }
        val a = road[bestSeg]
        val b = road[bestSeg + 1]
        val mid = LatLng(
            a.latitude + bestT * (b.latitude - a.latitude),
            a.longitude + bestT * (b.longitude - a.longitude),
        )
        val traveled = road.subList(0, bestSeg + 1) + mid
        val ahead = listOf(mid) + road.subList(bestSeg + 1, road.size)
        return traveled to ahead
    }
}
