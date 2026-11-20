package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction

/**
 * The plan the phone/Kove map overlay follows when the route Flow changes.
 *
 * It is a pure function because the bug it prevents is visual: `Vaciar` empties the route,
 * `RouteStore` keeps coordinates, and a route line drawn by the previous trip can survive on
 * the map if the overlay is only asked to draw known points. The overlay needs the explicit
 * CLEAR decision, not "pts empty -> return".
 *
 * `DRAW` has the ordered points/names the overlay draws. `CLEAR` means the route Flow does not
 * have drawable points: the card is empty, all stops are Places without coordinates, or a manual
 * pin is malformed. The previous line/pins must go.
 */
enum class RouteDrawAction { DRAW, CLEAR }

data class RouteDrawPlan(
    val action: RouteDrawAction,
    val points: List<Pair<Double, Double>> = emptyList(),
    val names: List<String> = emptyList(),
)

object RouteDraw {

    /**
     * Waypoints with known coordinates, in route order. A waypoint whose coordinate is still
     * unknown cannot take part in the line, so it is skipped; a route with no known coordinate
     * asks for `CLEAR`.
     */
    fun plan(route: List<Prediction>, coords: Map<String, Pair<Double, Double>>): RouteDrawPlan {
        val labelled = route.mapNotNull { p -> coords[p.placeId]?.let { p to it } }
        if (labelled.isEmpty()) return RouteDrawPlan(RouteDrawAction.CLEAR)
        return RouteDrawPlan(
            RouteDrawAction.DRAW,
            labelled.map { it.second },
            labelled.map { it.first.primary },
        )
    }
}
