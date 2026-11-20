package es.penlopjo.kovenav.core

/**
 * A stop of the route, as the recalc ask sees it: its coordinates and the **km of the road the
 * rider is being guided on** where it projects. Built by `OsmNav` from `Prediction` +
 * `RouteStore.coords`, because a `Prediction` in a JVM test would drag the Android Places client
 * and `coordPin()` returns the SDK `LatLng`.
 *
 * The `km` is asked for the plan, not for the straight line: a stop the rider has already driven
 * is behind on the road, even when it is north of the rider on the map.
 */
data class OsmStop(val placeId: String, val lat: Double, val lng: Double, val km: Double)

/**
 * Leaving the router road means asking the router again (P6, the part `OsmGuide.offRoute` only
 * speaks about today).
 *
 * `OsmGuide` says the rider is [OsmGuide.OFF_ROUTE_KM] off the line, the voice says
 * `Estás fuera de la ruta` once per exit, and nothing else: the rider rides a road the app no
 * longer knows, the card keeps counting metres to a turn 12 km ahead on the old line, and the
 * camera keeps the bearing of a road that is not under the wheels. The only door that fixes the
 * card is a new road, so the guide asks for one.
 *
 * The three rules the field forces:
 *
 * - **Sustained, not one tick** ([OFF_S]). The off-rule is 1 km, a GPS fix is ~10 m, and in a
 *   roundabout the projection jumps; asking at the first tick would bill a network request every
 *   time the phone wobbles. At 60 km/h 8 ticks are ~130 m of driving, which is a rider who left.
 * - **Not every second on the same plan** ([REASK_S]). Measured 2026-11-20 in the phone: the
 *   public router answered `403` (the `User-Agent` was fixed after that, and the 200 answer is
 *   still unmeasured). A plan that never arrives must be asked again, so the ask is throttled,
 *   not refused forever; a plan that **does** arrive changes the signature and resets the memory.
 * - **The rider is the start of the new road, the destination never disappears.** The first
 *   waypoint is the position, then the stops **ahead on the road** in route order, and the last
 *   stop is kept even when its projected km is short. A stop the rider is standing on is dropped:
 *   a 0 m first leg routes the rider back to it, which is the same bug `RouteStore.appendUnique`
 *   closes for two identical stops.
 *
 * The ask is 1 Hz, so the state counts ticks; no system clock, so the throttle is a number the
 * test can walk.
 */
object OsmRecalc {

    /** Ticks (1 Hz) off the line before the router is asked. */
    const val OFF_S = 8

    /** Seconds between two asks on the **same** plan: a router that does not answer must be asked
     *  again, but not every second (the phone has data only outside the Kove hotspot). */
    const val REASK_S = 120

    /** A stop this close to the rider is the stop the rider is at: it is not a waypoint of a new
     *  road, it is the point the ask already starts from. */
    const val NEAR_KM = 0.05

    /** A stop this far behind the rider has already been driven: it is not on the new road. */
    const val AHEAD_KM = 0.3

    /** The per-ride memory. `OsmNav.start` makes a fresh one, so a new ride can leave the route
     *  and ask from the first off stretch. */
    class State {
        var offSecs = 0
        var planSig = ""
        var askedSig: String? = null
        var askedAtSec = -1
    }

    /** A plan that can be told from the next one: the step count, the odometry and the two ends
 *  of the line are the numbers a recalc moves, so a new road cannot leave the memory of the old
 *  one. A parallel road has the same steps and metres with the line 2.5 km east: reading only
 *  those, the rider would ride off it with the throttle of the road he left. */
    fun sigOf(plan: OsmPlan): String =
        "${plan.steps.size}:${plan.totalMeters}:${plan.pts.size}:${plan.pts.first()}:${plan.pts.last()}"

    /** The coordinates of a map-dropped pin (`coord:lat,lng`). The same key `Prediction.isManualPin`
     *  reads, parsed in the core so the ask does not need the SDK `LatLng`. */
    fun manualCoord(placeId: String): Pair<Double, Double>? {
        if (!placeId.startsWith("coord:")) return null
        val parts = placeId.removePrefix("coord:").split(",")
        if (parts.size != 2) return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lng = parts[1].toDoubleOrNull() ?: return null
        return lat to lng
    }

    /** The ask: the rider's position, then the stops ahead on the road, in route order, with the
     *  destination kept. `null` when there is no road to ask (the stops are not ahead, or the
     *  coordinates of a Places stop have not arrived, which is the log's "no tiene coordenadas"). */
    fun waypointsOf(g: OsmGuidance, lat: Double, lng: Double, stops: List<OsmStop>):
        List<Pair<Double, Double>>? {
        if (stops.isEmpty()) return null
        val here = lat to lng
        val out = ArrayList<Pair<Double, Double>>()
        out += here
        for (s in stops) {
            if (s.km <= g.kmAlong + AHEAD_KM) continue
            if (RoadPois.km(here, s.lat to s.lng) < NEAR_KM) continue
            out += s.lat to s.lng
        }
        // The destination is the point the rider is riding to: it stays even when the projection
        // puts it short of the rider (a road that arcs around a city projects the finish behind).
        val last = stops.last()
        val lastKept = out.last() == (last.lat to last.lng)
        if (!lastKept && RoadPois.km(here, last.lat to last.lng) >= NEAR_KM) out += last.lat to last.lng
        return if (out.size < 2) null else out
    }

    /**
     * One tick of the decision. It returns the waypoints to ask, or `null` when the rider is not
     * off, has not been off long enough, or this plan was asked a moment ago. It **writes** the
     * memory, so the caller must pass the state it keeps for the ride. `lat`/`lng` are the tick's
     * position, the first waypoint of the new road ([OsmGuidance] carries the projection, not the
     * fix: the rider's position is what the router has to start from).
     */
    fun decide(state: State, plan: OsmPlan, g: OsmGuidance, lat: Double, lng: Double,
              stops: List<OsmStop>, secNow: Int): List<Pair<Double, Double>>? {
        val sig = sigOf(plan)
        if (sig != state.planSig) {
            // A new road: the memory of the old one is not the rider's state.
            state.planSig = sig
            state.offSecs = 0
            state.askedSig = null
            state.askedAtSec = -1
        }
        if (g.arrived) {
            state.offSecs = 0
            return null
        }
        if (!g.offRoute) {
            // Back on the line closes the exit: the next time out is a new exit, and it asks.
            state.offSecs = 0
            return null
        }
        state.offSecs += 1
        if (state.offSecs < OFF_S) return null
        if (state.askedSig == sig && state.askedAtSec >= 0 && secNow - state.askedAtSec < REASK_S)
            return null
        val wps = waypointsOf(g, lat, lng, stops)
        if (wps == null) return null
        state.askedSig = sig
        state.askedAtSec = secNow
        return wps
    }
}
