package es.penlopjo.kovenav.core

/**
 * The **type of route** the rider chooses for the ride, in the Ajustes form: one of four
 * mutually exclusive options, each of them a combination of the two avoids the Navigation SDK
 * exposes (`avoidHighways`, `avoidTolls`). The SDK has no "prefer secondary roads" call and no
 * route-type call, so the four Spanish words of the rider are mapped to the two booleans:
 *
 * - **Más rápida (cualquier vía)** → `avoidHighways=false, avoidTolls=false` (the SDK takes the
 *   fast road and pays the toll when that is the short way).
 * - **Sin Autopistas de peaje** → `avoidTolls=true, avoidHighways=false` (the free autovías are
 *   allowed, the AP toll roads are not).
 * - **Sin Autopistas/Autovías** → `avoidHighways=true, avoidTolls=false` (no motorway, no
 *   expressway; the tolls that exist off the motorway network are not avoided, because avoiding
 *   them would not change the road: a normal road has no toll).
 * - **Carreteras secundarias** → `avoidHighways=true, avoidTolls=true` (no motorway and no toll).
 *
 * The four options **cover the 4 combinations of the two booleans exactly**, so a route type is
 * a lossless replacement of the two chips the panels used to have, and `fromFlags` is total.
 * The options are exclusive: pressing one sets the other three off, and the rule lives here, not
 * in the layout (the phone form and the bike form draw from the same Flow).
 *
 * **Two-wheeler routing is not an option.** The SDK `TWO_WHEELER` travel mode answers
 * `NO_ROUTE_FOUND` outside the US, and this app rides in Spain/Andorra: the field log of the
 * rides shows three `Moto` presses = three `NO_ROUTE_FOUND` of ≈1 s and three recomputes as a
 * car. The `Moto` chip is retired, the travel mode is always `DRIVING`, and the SDK routes the
 * Kove as a vehicle — a motorway-free route is the road type a two-wheeler needs, and that is
 * exactly what the two avoid flags give.
 */
enum class RouteType(
    /** The label the rider reads in the form and in the rows of routes. */
    val label: String,
    /** The short id carried in the ring keys and in the prefs. */
    val key: String,
    /** The SDK `avoidTolls` of this option. */
    val avoidTolls: Boolean,
    /** The SDK `avoidHighways` of this option. */
    val avoidHighways: Boolean,
) {
    Fastest("Más rápida (cualquier vía)", "fastest", avoidTolls = false, avoidHighways = false),
    NoTollMotorways("Sin Autopistas de peaje", "no_toll", avoidTolls = true, avoidHighways = false),
    NoMotorways("Sin Autopistas/Autovías", "no_motorways", avoidTolls = false, avoidHighways = true),
    SecondaryRoads("Carreteras secundarias", "secondary", avoidTolls = true, avoidHighways = true),
    ;

    /** The flags the SDK `RoutingOptions` is built with. */
    val flags: RoutingFlags get() = RoutingFlags(avoidHighways = avoidHighways, avoidTolls = avoidTolls)

    companion object {
        /** The option the two avoid flags answer to (the 4 combinations are the 4 options). */
        fun fromFlags(avoidHighways: Boolean, avoidTolls: Boolean): RouteType =
            entries.first { it.avoidHighways == avoidHighways && it.avoidTolls == avoidTolls }

        /** The option a stored key answers to, defaulting to the fastest route. */
        fun fromKey(saved: String): RouteType = entries.firstOrNull { it.key == saved } ?: Fastest
    }
}
