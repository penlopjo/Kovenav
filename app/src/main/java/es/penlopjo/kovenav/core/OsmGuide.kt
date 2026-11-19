package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng

/**
 * Where the rider is on an OSM route, in the numbers the cards, the voice and the camera read.
 *
 * The Navigation SDK cannot guide a road Google did not compute (`Navigator` requires
 * `GoogleMap`), so the guide of an OSM route is this: the router's steps, the rider's own GPS
 * fix, and one projection on the line. Nothing here needs Android, the SDK, or the bike —
 * `OsmGuideTest` walks the rider along a 2 km route on the JVM and checks the step, the
 * distance to the maneuver, the remaining km/minutes and the road bearing.
 */
data class OsmGuidance(
    /** The step the rider is driving now (`steps[stepIndex]`), the road under the wheels. */
    val stepIndex: Int,
    /** The step whose maneuver is **ahead**: OSRM puts the maneuver at the start of a step, so
     *  the turn the rider has to take next is the maneuver of the step after the one being
     *  driven. Answering the maneuver of the current step tells the rider the turn they have
     *  already made. */
    val nextIndex: Int,
    /** Kilometres of route at the rider's projection on the line. */
    val kmAlong: Double,
    /** Kilometres off the line (the perpendicular distance, not the distance to the closest point). */
    val offKm: Double,
    /** Metres from the rider to the maneuver ahead (the end of the current step). */
    val metersToManeuver: Int,
    /** The road the rider is on, and the road the maneuver leads onto. */
    val road: String,
    val nextRoad: String,
    /** The Spanish instruction of the maneuver ahead, and its Kove HUD icon id. */
    val instr: String,
    val icon: Int,
    val remainingMeters: Int,
    val remainingSeconds: Int,
    /** Compass bearing of the road the rider projects onto (0 = north): the heading-up camera. */
    val bearing: Double,
    /** The rider is [OFF_ROUTE_KM] or more off the line: the router road is not the road being
     *  ridden, so the card and the voice must say "fuera de la ruta" and not a turn that is
     *  12 km ahead on the old line. */
    val offRoute: Boolean,
    val arrived: Boolean,
)

/**
 * The 1 Hz guide of a router road: position in, step + distance + remaining out.
 *
 * The projection is [RoadPois.projectFull], the same one the radar corridor and the progress
 * bar use, so the km the rider reads in the progress bar, the km a radar is alerting at, and
 * the km the guide announces are **one** number. A second projection would put the radar card
 * and the turn card on two different metres.
 *
 * The odometer of the steps comes from the router's own `distance` fields, so the metres to a
 * maneuver are the metres OSRM measured along the road. The projection is on the polyline, so
 * the rider's km is measured on the geometry. The two agree because the router draws the road
 * it measured, and the test builds its fixture so the geometry length **is** the reported
 * distance — a fixture where they drift is a test that cannot tell a wrong step from a right one.
 */
object OsmGuide {

    /** Farther off the line than this, the rider is not on the router road. The same 1 km the
     *  radar watch uses ([RadarWatch.tick]), so one off-road rule serves both alerts. */
    const val OFF_ROUTE_KM = 1.0

    /** Metres left that mean the destination is reached. A GPS fix is ~10 m accurate, and at
     *  60 km/h 15 m is a second: announcing "Llega a tu destino" 40 m short is a voice that says
     *  it before the rider sees the place, and the card would then sit on the destination with
     *  the rider still moving. */
    const val ARRIVED_M = 15

    fun guide(plan: OsmPlan, lat: Double, lng: Double): OsmGuidance? {
        if (plan.pts.size < 2) return null
        val (kmAlong, offKm, bearingDeg) = RoadPois.projectFull(plan.pts, lat, lng)
        val steps = plan.steps
        if (steps.isEmpty()) return null
        // The step being driven: its `kmStart` is the last maneuver made, so the last step that
        // has started is the one under the wheels.
        var idx = steps.size - 1
        for (i in steps.indices) {
            if (steps[i].kmStart > kmAlong) {
                idx = (i - 1).coerceAtLeast(0)
                break
            }
        }
        val cur = steps[idx]
        val remainingM = (plan.totalMeters - kmAlong * 1000.0).toInt().coerceAtLeast(0)
        // The last step of an OSRM reply is the `arrive` step, whose geometry is the destination
        // point, so "inside the last step" **is** arrived. The `distance` fields are rounded per
        // step, so the rider's km (integrated on geometry) can be a metre short of the arrive
        // step's `kmStart`; the metres left close that gap, and the rule is the one the rider
        // reads: no metres left, arrived.
        val arrived = idx == steps.lastIndex || remainingM <= ARRIVED_M
        val next = if (arrived) null else steps.getOrNull(idx + 1)
        val metersTo = if (arrived) 0 else ((cur.kmEnd - kmAlong) * 1000).toInt().coerceAtLeast(0)
        // The remaining minutes: the part of the current step still to drive, plus every step
        // ahead. Summing whole steps would say 10 minutes at the last metre of a step.
        val span = (cur.kmEnd - cur.kmStart).coerceAtLeast(1e-9)
        val frac = ((kmAlong - cur.kmStart) / span).coerceIn(0.0, 1.0)
        val secs = if (arrived) 0
            else ((1.0 - frac) * cur.seconds).toInt() + steps.drop(idx + 1).sumOf { it.seconds }
        return OsmGuidance(
            stepIndex = idx,
            nextIndex = if (arrived) steps.lastIndex else idx + 1,
            kmAlong = kmAlong,
            offKm = offKm,
            metersToManeuver = metersTo,
            road = cur.name,
            nextRoad = next?.name ?: "",
            instr = next?.let { OsmSteps.instr(it) } ?: "Llega a tu destino",
            icon = next?.let { OsmSteps.icon(it) } ?: 11,
            remainingMeters = remainingM,
            remainingSeconds = secs,
            bearing = ((bearingDeg % 360.0) + 360.0) % 360.0,
            offRoute = offKm > OFF_ROUTE_KM,
            arrived = arrived,
        )
    }

    /** The guidance as the payload the phone cards and the Kove HUD already read: publishing
     *  [KoveState.tbt] from the router guide makes the phone turn card show the OSM step, with
     *  no card code added, because `TbtInfo` is the shape both surfaces take.
     *
     *  `maneuver` stays `-1`: it is the **SDK** maneuver int, and an OSM route has none. The Kove
     *  HUD icon of a router step is [OsmSteps.icon], which is sent straight in the NAVI JSON, not
     *  through `KoveProtocol.koveIcon(-1)` (that maps the Google ints). */
    fun tbtOf(plan: OsmPlan, g: OsmGuidance): TbtInfo = TbtInfo(
        maneuver = -1,
        road = g.road,
        distanceToStepMeters = g.metersToManeuver,
        remainingMeters = g.remainingMeters,
        remainingSeconds = g.remainingSeconds,
        totalMeters = plan.totalMeters,
        guidanceText = g.instr,
        maneuverIcon = null,
    )

    /** The same numbers as the rider reads them, for the log line and the card row. */
    fun line(g: OsmGuidance): String =
        "paso ${g.stepIndex + 1} · ${g.metersToManeuver} m · ${g.instr} · " +
            "quedan ${(g.remainingMeters / 1000.0)} km · " +
            "rumbo ${"%.0f".format(g.bearing)}º · ${"%.2f".format(g.offKm)} km fuera"

    /** The router road as points, for the overlay and the corridor. */
    fun latLngs(plan: OsmPlan): List<LatLng> = OsmSteps.latLngs(plan)
}
