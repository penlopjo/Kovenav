package es.penlopjo.kovenav.core

/**
 * The two avoids the Navigation SDK exposes for the **same** waypoints (`avoidHighways`,
 * `avoidTolls`). They are the only levers the SDK has: it publishes no API that returns the
 * alternates of a computed route, so an alternative is a route computed with a different
 * [RouteType], and this app probes them.
 *
 * There is no travel-mode knob here: `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside the US
 * (see [RouteType]), so the app always routes as a vehicle and the road choice is the two flags.
 */
data class RoutingFlags(
    val avoidHighways: Boolean,
    val avoidTolls: Boolean,
) {
    /** Stable id, so the picked variant can be matched to the flags it was computed with. */
    val key: String get() = "$avoidHighways/$avoidTolls"
}

/**
 * One route the SDK computed for the same waypoints, with the stats the SDK reports for it
 * (`getCurrentTimeAndDistance` right after the route status). [status] is the SDK status verbatim,
 * so a variant that failed (`NO_ROUTE_FOUND`, rejected by the SDK) is listed as such and not as a
 * 0 km route.
 */
data class RouteVariant(
    val type: RouteType,
    val meters: Int,
    val seconds: Int,
    val status: String,
    /** Puntuación de curvidad de la geometría de esta sonda (Todo T3.3, [Curviness], grados/km):
     *  la captura `routeProbe` al responder la sonda. `null` si la sonda falló o la geometría no
     *  es medible: la fila se pinta sin puntuación, nunca con una inventada. */
    val curviness: Double? = null,
) {
    val ok: Boolean get() = status == "OK"

    /** The ring id of this row, and the id the active route is matched with. */
    val key: String get() = type.key
}

/**
 * The four route types, in the order the rider reads them, the labels, and the number formats of
 * the rows. `Calcular` asks for 4 route computations on the same waypoints, one per type, and the
 * current type comes first so the list starts with the route the rider is already on.
 */
object RouteVariants {

    /**
     * The candidates asked to the SDK: the 4 route types, [current] first. Four types = 4 route
     * computations, which is the cap the sweep has always had, and every type is a combination the
     * SDK can answer in Europe (the two-wheeler probe is gone, and it was the only candidate that
     * could never answer here).
     */
    fun candidates(current: RouteType): List<RouteType> {
        val out = LinkedHashSet<RouteType>()
        out.add(current)
        RouteType.values().forEach { out.add(it) }
        return out.toList()
    }

    /**
     * The order the probes are asked to the SDK: [current] **last**. `setDestinations` draws the
     * route it computes on the map, so the last probe is the route the map keeps showing, and the
     * map must end on the route the rider has chosen, not on the last type asked. The list the
     * rider reads is [candidates] (current first), so the probe order and the display order are
     * two orders of the same 4 types, and [displayOrder] puts the answer of the current type first
     * when the sweep finishes.
     */
    fun probeOrder(current: RouteType): List<RouteType> {
        val rest = candidates(current).filter { it != current }
        return rest + current
    }

    /** The list the rider reads: the same answers of the sweep, with the chosen type first. */
    fun displayOrder(current: RouteType, answered: List<RouteVariant>): List<RouteVariant> =
        answered.sortedBy { it.type != current }

    /** The words the rider uses: the label of the type. */
    fun label(t: RouteType): String = t.label

    fun kmOf(meters: Int): String =
        if (meters <= 0) "—" else "%.1f km".format(meters / 1000.0)

    fun minOf(seconds: Int): String =
        if (seconds <= 0) "—" else "${(seconds / 60.0).toInt().coerceAtLeast(1)} min"

    /** One line, the shape the card row and the log use. */
    fun summary(v: RouteVariant): String =
        if (v.ok) "${label(v.type)} · ${kmOf(v.meters)} · ${minOf(v.seconds)}"
        else "${label(v.type)} · ${v.status}"
}
