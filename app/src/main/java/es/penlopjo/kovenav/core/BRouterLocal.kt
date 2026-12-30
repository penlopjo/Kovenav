package es.penlopjo.kovenav.core

import btools.router.OsmNodeNamed
import btools.router.OsmPathElement
import btools.router.RoutingContext
import btools.router.RoutingEngine
import btools.router.RoutingParamCollector
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The OFFROAD router that lives in the phone: **BRouter** (`brouter-core`, MIT) over the `rd5`
 * segments of the zone, with no server at all.
 *
 * **Why a local engine and not Valhalla** (Todo T4.4, L3): the public Valhalla answers `costing`
 * and ignores the excludes and `use_tracks` (measured 2026-12-29), so OFFROAD «va por carreteras»
 * even when the rider asks for paths; BRouter computes the road on the device from the OSM extract
 * of the zone, with a profile whose weights are per road class. Measured in the Redmi
 * (`tmp/sweeps/2026-12-29-router-en-dispositivo/`): cold route 4.4 s, heap 7 MB, 32.3 MB of
 * `rd5` for Castilla y León **with SRTM elevation** (the profile uses `ele` 29 times).
 *
 * **The data is the rider's, pushed by bench**: `files/brouter/` holds the `rd5` tiles of the zone,
 * one profile `.brf` and its `lookups.dat` (BRouter reads the lookups from the profile directory).
 * [ready] is the door that says whether the zone is there; without data this object never runs and
 * [OsmRouter] falls back to the public server, so a phone without `rd5` behaves as before.
 *
 * **The line has no maneuvers**: the core answers a track, not steps, so the steps the card and
 * the voice read are **synthesised from the geometry**: [maneuverIndices] finds the points where
 * the bearing turns more than [MIN_TURN_DEG] keeping [MIN_GAP_M] between them, and [planOf] cuts
 * the line at those indices into [OsmStep]s (road names empty: the `rd5` track carries none, and
 * a card that names a road it does not have would be a lie). The totals are the line's, the time
 * an estimate at [EST_KMH] because the profile's cost is not seconds. One limitation written here
 * so nobody re-discovers it in the field: **the voice says «gira a la izquierda», not «en la calle
 * X»**, until a profile or a server that names the roads is in place.
 *
 * **One door, one log line**: [OsmRouter.request] asks here first when the zone is ready and logs
 * which engine answered (hard rule 5).
 */
object BRouterLocal {

    /** Cold route time of the profile in the Redmi (2026-12-29): the log line reads it. */
    const val MIN_TURN_DEG = 35.0

    /** Two turns closer than this are one turn: the line of the `rd5` is dense (≈34 m) and noise
     *  would fill the card with maneuvers the rider never makes. */
    const val MIN_GAP_M = 60.0

    /** The line of an off-road route is not a carriageway: the card's time is an estimate at this
     *  speed, because the profile's cost is not seconds and the rider reads a number, not a cost. */
    const val EST_KMH = 28.0

    /** The error of the last [route], in the words the log reads; `null` when the last run was ok. */
    @Volatile
    var lastError: String? = null
        private set

    /** The directory that holds the zone: `files/brouter` under the app's external dir. */
    fun brouterDir(base: File?): File? = base?.let { File(it, "brouter") }

    /** The profile of the zone: the only `.brf` in the dir (BRouter reads `lookups.dat` from the
     *  profile directory, so both travel together). */
    fun profileIn(dir: File?): File? =
        dir?.listFiles()?.firstOrNull { it.name.endsWith(".brf") }

    /** The zone is ready when there are `rd5` tiles, a profile and its lookups. */
    fun ready(dir: File?): Boolean {
        if (dir == null || !dir.isDirectory) return false
        val files = dir.listFiles()?.toList() ?: return false
        return files.any { it.name.endsWith(".rd5") } &&
            files.any { it.name.endsWith(".brf") } &&
            files.any { it.name == "lookups.dat" }
    }

    /** The waypoints as BRouter reads them: `lon,lat;lon,lat` ([RoutingParamCollector]). Pure, so
     *  the order and the swap are asserted in JVM. */
    fun waypointString(pts: List<Pair<Double, Double>>): String =
        pts.joinToString(";") { "${it.second},${it.first}" }

    /** BRouter keeps E6 with offset: `ilat=(lat+90)*1e6`, `ilon=(lon+180)*1e6`
     *  (`RoutingParamCollector.readPosition`). Dividing by 1e7 puts the track in Chad and lies to
     *  the field log (measured 2026-12-29, `BrouterProbeActivity`). */
    fun e6ToDeg(ilat: Int, ilon: Int): Pair<Double, Double> =
        (ilat / 1e6 - 90.0) to (ilon / 1e6 - 180.0)

    /** Initial bearing a→b in degrees (0 = north, clockwise). */
    fun bearing(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val la1 = Math.toRadians(a.first)
        val la2 = Math.toRadians(b.first)
        val dl = Math.toRadians(b.second - a.second)
        val y = sin(dl) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** The indices of the line where the rider turns: the bearing between [a, i] and [i, b]
     *  changes more than [minTurnDeg], with at least [minGapM] since the last turn. Pure, so the
     *  cut is asserted in JVM against a synthetic line with known corners. */
    fun maneuverIndices(
        pts: List<Pair<Double, Double>>,
        minTurnDeg: Double = MIN_TURN_DEG,
        minGapM: Double = MIN_GAP_M,
    ): List<Int> {
        val out = ArrayList<Int>()
        if (pts.size < 3) return out
        var anchor = 0
        var i = 1
        while (i < pts.size - 1) {
            val dIn = bearing(pts[anchor], pts[i])
            val dOut = bearing(pts[i], pts[i + 1])
            var delta = dOut - dIn
            if (delta > 180.0) delta -= 360.0
            if (delta < -180.0) delta += 360.0
            val gap = Geo.meters(pts[anchor].first, pts[anchor].second, pts[i].first, pts[i].second)
            if (abs(delta) > minTurnDeg && gap >= minGapM) {
                out.add(i)
                anchor = i
            }
            i++
        }
        return out
    }

    /** The modifier of a maneuver index, in the words [OsmSteps.dirOf] reads. */
    fun modifierAt(
        pts: List<Pair<Double, Double>>,
        idx: Int,
        minTurnDeg: Double = MIN_TURN_DEG,
    ): String {
        val a = pts[maxOf(0, idx - 1)]
        val b = pts[idx]
        val c = pts[minOf(pts.size - 1, idx + 1)]
        var delta = bearing(b, c) - bearing(a, b)
        if (delta > 180.0) delta -= 360.0
        if (delta < -180.0) delta += 360.0
        return if (delta > minTurnDeg) "right" else if (delta < -minTurnDeg) "left" else "straight"
    }

    /** The local road: the track of the engine as `(lat, lng)`, `null` when the zone answered no
     *  road (then [lastError] says why, in the words the log reads). Runs on the caller's thread
     *  (the executor of [OsmRouter]): the engine is blocking and the UI is not blocked by it. */
    fun route(
        pts: List<Pair<Double, Double>>,
        dir: File?,
        profile: File?,
        timeoutMs: Int = 60_000,
    ): List<Pair<Double, Double>>? {
        lastError = null
        if (pts.size < 2 || dir == null || profile == null) {
            lastError = "sin zona o sin paradas"
            return null
        }
        return try {
            val rc = RoutingContext()
            rc.localFunction = profile.absolutePath
            val wps: List<OsmNodeNamed> =
                RoutingParamCollector().getWayPointList(waypointString(pts))
            val engine = RoutingEngine(
                null, null, dir, wps, rc, RoutingEngine.BROUTER_ENGINEMODE_ROUTING,
            )
            engine.quite = true
            engine.doRun(timeoutMs.toLong())
            val track = engine.foundTrack
            if (track == null || track.nodes.isEmpty()) {
                lastError = engine.errorMessage ?: "el motor no encontró camino"
                null
            } else {
                track.nodes.map { e6ToDeg(it.getILat(), it.getILon()) }
            }
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            null
        }
    }

    /** The local road as the plan the app publishes: steps synthesised from the geometry (see the
     *  class doc), totals of the line, cumulative km and curviness of [Curviness], exactly the
     *  fields the card, the voice and the TFT read of a Valhalla plan. */
    fun planOf(line: List<Pair<Double, Double>>): OsmPlan? {
        if (line.size < 2) return null
        val turns = maneuverIndices(line)
        val cum = RoadPois.cumulative(line)
        val totalM = (cum.lastOrNull() ?: 0.0) * 1000.0
        val totalS = ((totalM / 1000.0) / EST_KMH * 3600.0).toInt()
        val bounds = intArrayOf(-1) + turns.toIntArray() + intArrayOf(line.size - 1)
        val steps = ArrayList<OsmStep>()
        // bounds = [-1, giro1, giro2, …, último]: cada tramo es de bounds[s]+1 a bounds[s+1] y
        // la maniobra de un tramo es el giro que lo ABRE (bounds[s]), como en la respuesta de
        // OSRM/Valhalla: el rider gira y después cabalga el tramo.
        for (s in 0 until bounds.size - 1) {
            val from = bounds[s] + 1
            val to = bounds[s + 1]
            if (to <= from) continue
            val type = when {
                s == 0 -> "depart"
                s == bounds.size - 2 -> "arrive"
                else -> "turn"
            }
            val meters = ((cum[to] - cum[from]) * 1000.0).toInt()
            steps.add(
                OsmStep(
                    type = type,
                    modifier = if (type == "turn") modifierAt(line, turns[s - 1]) else "straight",
                    name = "",
                    ref = "",
                    dest = "",
                    exit = 0,
                    meters = meters,
                    seconds = (meters / 1000.0 / EST_KMH * 3600.0).toInt(),
                    kmStart = cum[from],
                    kmEnd = cum[to],
                    pts = line.subList(from, to + 1),
                ),
            )
        }
        if (steps.isEmpty()) return null
        return OsmPlan(
            steps = steps,
            pts = line,
            totalMeters = totalM.toInt(),
            totalSeconds = totalS,
            cum = cum,
            roughKm = 0f,
            curviness = Curviness.scoreOf(line),
        )
    }
}