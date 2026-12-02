package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RouteDraw
import es.penlopjo.kovenav.core.RouteDrawAction
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction

/** Waypoints with known coordinates, in order, as line + markers. */
internal fun drawPanelRoute(overlay: MapRouteOverlay?, route: List<Prediction> = KoveRuntime.route.value) {
    val o = overlay ?: return
    val plan = RouteDraw.plan(route, RouteStore.coords.value)
    if (plan.action == RouteDrawAction.CLEAR) {
        o.clear()
        KoveLog.add("route", "la ruta de la TFT no tiene coordenadas (${route.size} waypoint(s)): el gráfico se limpia")
        return
    }
    o.draw(plan.points, plan.names)
}
