package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction

/**
 * One mark on the progress bar: what sits on the route, at [km] from the start.
 * `kind` is one of [RouteProgress.WP], [RouteProgress.DEST], [RouteProgress.GAS],
 * [RouteProgress.RADAR] (the icons the bar draws).
 */
data class ProgressMark(val kind: String, val km: Double, val label: String)

/**
 * The ride as a **progress bar the app draws**: the SDK's own trip progress bar is
 * painted and updated inside the `NavigationView` (its content is not readable, and its
 * marks are not yours to place), so the marks of a Kove ride — the waypoints, the gas
 * stations and the radars of the corridor — go on a bar the app lays out, on the same
 * geometry the radar watch already uses (the route polyline, the projection on it, the
 * road-snapped position).
 *
 * Everything here is pure (points, km, marks), so it runs on the JVM in
 * `RouteProgressTest`: the bar the rider reads is the same code that is checked there.
 */
object RouteProgress {

    const val WP = "wp"
    const val DEST = "dest"
    const val GAS = "gas"
    const val RADAR = "radar"

    /**
     * The marks, in route order:
     *
     * - the **waypoints** at their own km, the last one as [DEST] (the destination is the
     *   end of the bar, not one more stop);
     * - the **gas stations** of the corridor (`kind == "gas"`), at the km of the point of
     *   the line they are closest to;
     * - the **radars** that **face** the rider: a camera looking the other way is not a
     *   risk on this ride, and marking it trains the rider to ignore the marks.
     *
     * A waypoint whose coordinate Places has not resolved is skipped, and the km index
     * follows the **resolved** points, not the route list, so a route that is only half
     * resolved after a process kill does not put every mark at the start.
     */
    fun marks(
        route: List<Prediction>,
        coords: Map<String, Pair<Double, Double>>,
        pois: List<RoadPoi>,
        radars: List<RadarOnRoute>,
    ): List<ProgressMark> {
        val pts = route.mapNotNull { p -> coords[p.placeId] }
        if (pts.size < 2) return emptyList()
        val cum = RoadPois.cumulative(pts)
        val out = mutableListOf<ProgressMark>()
        var i = 0
        for (p in route) {
            if (!coords.containsKey(p.placeId)) continue
            if (i >= cum.size) break
            out.add(ProgressMark(if (p === route.last()) DEST else WP, cum[i], p.primary))
            i++
        }
        pois.filter { it.kind == "gas" }.forEach { out.add(ProgressMark(GAS, it.kmAlong, it.name)) }
        radars.filter { it.facing }.forEach {
            out.add(ProgressMark(RADAR, it.kmAlong, it.radar.limitKmh?.toString() ?: "📷"))
        }
        return out.sortedBy { it.km }
    }

    /** Total route length in km (0.0 with fewer than 2 resolved points). */
    fun totalKm(coords: Map<String, Pair<Double, Double>>, route: List<Prediction>): Double {
        val cum = RoadPois.cumulative(route.mapNotNull { p -> coords[p.placeId] })
        return if (cum.size < 2) 0.0 else cum.last()
    }

    /** The km the rider is at: the road-snapped position projected on the route. */
    fun kmAt(points: List<Pair<Double, Double>>, lat: Double, lng: Double): Double? =
        if (points.size < 2) null else RoadPois.project(points, lat, lng).first
}
