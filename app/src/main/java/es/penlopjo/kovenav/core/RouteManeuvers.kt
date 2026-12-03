package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.kove.KoveProtocol

/** One maneuver of a route: the icon the HUD knows and the kilometres of the route where it is. */
data class RouteManeuver(
    val kmAlong: Double,
    val icon: Int,
    val label: String,
)

/**
 * The glyphs the SDK superimposes on the navigation line: the turn arrows at the junctions, the
 * diversions and the roundabouts of the road. The awake phone shows them because the Google SDK
 * owns the line; the TFT while the phone sleeps draws its own line (`TftRoutePaint`), and this
 * module is the rule it shares: the junctions of the route, ahead of the rider, inside the cut.
 *
 * Pure (no Android, no network, no JSON), so `RouteManeuversTest` proves it on the JVM — the
 * same way `RouteLine` and `RideZoom` are proved.
 */
object RouteManeuvers {

    /** The cut of the line in kilometres ahead of the rider: the width of what the rider sees
     *  from the handlebar at 60 km/h (the same width the left rail applies with its own cut). */
    const val MAX_AHEAD_KM = 3.0

    /** The junctions of an OSM plan, in route order. The router times a maneuver at the START
     *  of its step: the rider drives the step *after* making the turn, so the turn at km X is
     *  the maneuver of the step whose `kmStart` is X. Depart/continue/name steps are the road
     *  itself, not a junction, and their icon is 0 (nothing to draw), so they are skipped. */
    fun ofOsmPlan(plan: OsmPlan): List<RouteManeuver> = plan.steps.mapNotNull { s ->
        if (s.type in setOf("depart", "continue", "new name", "notification")) return@mapNotNull null
        val icon = OsmSteps.icon(s)
        if (icon == 0) return@mapNotNull null
        RouteManeuver(s.kmStart, icon, OsmSteps.instr(s))
    }

    /** The one maneuver of a guided SDK step: the SDK publishes only the step being approached
     *  (`NavInfo.currentStep`; `setNumNextStepsToPreview(3)` renders images but publishes no
     *  positions), so the line paints ONE glyph — the one the rider is driving toward. The
     *  icon is the same table the phone card reads. `kmNow` is the projection of the rider on
     *  the road; without it there is nothing to place. */
    fun ofSdkStep(maneuver: Int, distanceToStepMeters: Int, kmNow: Double?, totalKm: Double): RouteManeuver? {
        if (maneuver < 0 || distanceToStepMeters < 0 || kmNow == null || totalKm <= 0.0) return null
        val icon = KoveProtocol.koveIcon(maneuver)
        if (icon == 0) return null
        val kmAlong = (kmNow + distanceToStepMeters / 1000.0).coerceIn(kmNow, totalKm)
        if (kmAlong <= kmNow + 0.01) return null   // the rider is ON it: the header says it
        return RouteManeuver(kmAlong, icon, "")
    }

    /** The maneuvers the line paints: ahead of the rider, inside the cut, in route order. */
    fun ahead(maneuvers: List<RouteManeuver>, kmNow: Double?, totalKm: Double,
              maxKm: Double = MAX_AHEAD_KM): List<RouteManeuver> =
        maneuvers.filter { m ->
            val ahead = m.kmAlong - (kmNow ?: 0.0)
            ahead > 0.01 && ahead <= maxKm && m.kmAlong <= totalKm
        }.sortedBy { it.kmAlong }

    /** The glyph the HUD knows for an icon (the same table the phone card reads). */
    fun glyphOf(icon: Int): String = GuidanceArrow.glyphOf(icon)
}
