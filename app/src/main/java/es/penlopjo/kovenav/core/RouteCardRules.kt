package es.penlopjo.kovenav.core

/**
 * The route-card door rules.
 *
 * The route card is the only route surface. The rules live here, not in a Compose layout, so
 * the phone card and the painted Kove card can read the same rule and a JVM test can assert it:
 *
 * - the card is painted when **the rider opened it** (`routeCardOpen` / `🛣`), with stops or without;
 * - an empty card paints the reason (`la carta está vacía: un destino en la pill`), not nothing;
 * - `Calcular` is active whenever there is a stop to sweep;
 * - `Seguir` is active whenever there is a route to guide;
 * - `Vaciar` is active whenever there is a route to empty;
 * - `🛣` toggles the routes block visibility, not the behavior of `Calcular`, `Seguir`
 *   or `Vaciar`;
 * - the chips row (the pill opens it) is the POI/search surface, not a tenant of the route card.
 *
 * **The size never closes the door.** Measured in the field (2026-11-21, `carta-no-abre`): the rider
 * emptied the waypoints, `🛣` logged `bloque de rutas abierta` four times, and the screen answered
 * nothing — the old rule painted the card only with stops, so the tile rang, the block opened, and the
 * card the rider pressed did not exist. `Calcular` (`la carta está vacía`) had the reason in the log, and
 * the rider had no screen to read it on. The rider's intent opens the card; the stop count gates the
 * three actions **inside** it.
 *
 * The Kove paint path cannot measure a Compose Box, so this function is the shared rule the
 * view tree follows.
 */
object RouteCardRules {
    /** The card is painted when the rider left it open or `🛣` opened the routes block inside it,
     *  **with or without stops**: the empty card is the surface that names the reason, and hiding it
     *  leaves `🛣` as a tile that opens nothing. */
    fun visible(routeSize: Int, routeCardOpen: Boolean, routesOpen: Boolean): Boolean =
        routeCardOpen || routesOpen

    /** `Calcular` is tappable when the card has at least one stop; `busy` only pauses the row
     *  while the SDK sweep is running. A press with 0 stops is legal: `RouteOps.calcVariants`
     *  writes the reason in the log, which is the diagnosis the rider cannot read on a hidden card. */
    fun calcEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `Seguir` is tappable when the card has a route. It is the door that starts guidance. */
    fun startEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `Vaciar` is tappable when the card has stops. With 0 stops the press is a no-op and
     *  `RouteOps.clearRoute` logs `la carta está vacía`, so a `Vaciar` that cannot be seen is not a door. */
    fun clearEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `🛣` opens/closes the routes block inside the card. It is a visibility rule, not a route
     *  action, so the next state of the block is simply its inverse. */
    fun toggleRoutesOpen(routesOpen: Boolean): Boolean = !routesOpen
}
