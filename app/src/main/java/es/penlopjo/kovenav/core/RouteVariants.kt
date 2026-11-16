package es.penlopjo.kovenav.core

/**
 * The knobs of `RoutingOptions` that change the road the Navigation SDK picks for the
 * **same** waypoints: travel mode (two-wheeler / car), autovías, peajes. They are the
 * three Google Maps route options a motorcyclist plays with before a ride, and the only
 * levers the SDK exposes: the SDK has no public API that returns the alternates of a
 * computed route, so an alternative is a route computed with a different set of knobs.
 */
data class RoutingFlags(
    val twoWheeler: Boolean,
    val avoidHighways: Boolean,
    val avoidTolls: Boolean,
) {
    /** Stable id, so the picked variant can be matched to the flags it was computed with. */
    val key: String get() = "$twoWheeler/$avoidHighways/$avoidTolls"
}

/**
 * One route the SDK computed for the same waypoints, with the stats the SDK reports for
 * it (`getCurrentTimeAndDistance` right after the route status). [status] is the SDK
 * status verbatim, so a variant that failed (`NO_ROUTE_FOUND`, rejected by the SDK) is
 * listed as such and not as a 0 km route.
 */
data class RouteVariant(
    val flags: RoutingFlags,
    val meters: Int,
    val seconds: Int,
    val status: String,
) {
    val ok: Boolean get() = status == "OK"
}

/**
 * The set of flags worth asking for, in Spanish labels, and the number formats of the
 * card. The rider's own knobs come first, so the list starts with the route they are
 * already riding; the rest are the variations a bike ride actually cares about.
 */
object RouteVariants {

    /**
     * The candidates asked to the SDK, deduped, capped: 4 routes = 4 route computations.
     *
     * [allowTwoWheeler] is the SDK's own answer of the session: outside the US
     * `TWO_WHEELER` answers `NO_ROUTE_FOUND` (this app runs in Spain), so once that answer
     * has been read the two-wheeler knob is not asked again — a candidate that can never
     * answer is a billable route computation that paints a `NO_ROUTE_FOUND` row the rider
     * cannot ride. With the mode allowed, the rider's own knobs come first.
     */
    fun candidates(base: RoutingFlags, allowTwoWheeler: Boolean = true): List<RoutingFlags> {
        val out = LinkedHashSet<RoutingFlags>()
        out.add(base)
        // The car route first: `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside the US
        // (this app runs in Spain), so the plain car route is the alternate that most
        // often exists here, and the SDK falls back to it on its own.
        out.add(base.copy(twoWheeler = false))
        // Google Maps' two route options for a ride: the fast road (autovía allowed) and
        // the cheap one (peajes allowed). A rider who avoids both reads the two lines.
        out.add(base.copy(avoidHighways = false))
        out.add(base.copy(avoidTolls = false))
        out.add(base.copy(avoidHighways = true, avoidTolls = true))
        if (allowTwoWheeler) return out.take(4).toList()
        // The zone has no two-wheeler routing, so the sweep is asked in car mode with the
        // same avoid knobs: the fast road, the cheap road, the rider's own. Filtering the
        // list alone would leave 1 candidate (the copies of a moto base are moto routes),
        // and a rider who presses `Calcular` in Spain expects the lines of the ride.
        val car = base.copy(twoWheeler = false)
        val outCar = LinkedHashSet<RoutingFlags>()
        outCar.add(car)
        outCar.add(car.copy(avoidHighways = false))
        outCar.add(car.copy(avoidTolls = false))
        outCar.add(car.copy(avoidHighways = true, avoidTolls = true))
        return outCar.take(4).toList()
    }

    /** The knobs in Spanish, the words the rider uses on the chips. */
    fun label(f: RoutingFlags): String =
        (if (f.twoWheeler) "moto" else "coche") + " · " +
            (if (f.avoidHighways) "sin autovías" else "autovía") + " · " +
            (if (f.avoidTolls) "sin peajes" else "peajes")

    fun kmOf(meters: Int): String =
        if (meters <= 0) "—" else "%.1f km".format(meters / 1000.0)

    fun minOf(seconds: Int): String =
        if (seconds <= 0) "—" else "${(seconds / 60.0).toInt().coerceAtLeast(1)} min"

    /** One line, the shape the card row and the log use. */
    fun summary(v: RouteVariant): String =
        if (v.ok) "${label(v.flags)} · ${kmOf(v.meters)} · ${minOf(v.seconds)}"
        else "${label(v.flags)} · ${v.status}"
}
