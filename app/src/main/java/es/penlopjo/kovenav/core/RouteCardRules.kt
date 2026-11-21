package es.penlopjo.kovenav.core

/**
 * The route-card door rules.
 *
 * The route card is the only route surface. The rules live here, not in a Compose layout, so
 * the phone card and the painted Kove card can read the same rule and a JVM test can assert it:
 *
 * - the card exists only when there is a route;
 * - `Calcular` is active whenever there is a stop to sweep;
 * - `Seguir ruta` is active whenever there is a route to guide;
 * - `🛣` toggles the routes block visibility, not the behavior of `Calcular`, `Seguir ruta`
 *   or `Vaciar`;
 * - `📍` is the POI/search UI door, not a tenant of the route card.
 *
 * The Kove paint path cannot measure a Compose Box, so this function is the shared rule the
 * view tree follows.
 */
object RouteCardRules {
    /** The card is painted when there is a route, and the rider left the card open or `🛣`
     *  opened the routes block inside it. */
    fun visible(routeSize: Int, routeCardOpen: Boolean, routesOpen: Boolean): Boolean =
        routeSize > 0 && (routeCardOpen || routesOpen)

    /** `Calcular` is tappable when the card has at least one stop; `busy` only pauses the row
     *  while the SDK sweep is running. */
    fun calcEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `Seguir ruta` is tappable when the card has a route. It is the door that starts guidance. */
    fun startEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `🛣` opens/closes the routes block inside the card. It is a visibility rule, not a route
     *  action, so the next state of the block is simply its inverse. */
    fun toggleRoutesOpen(routesOpen: Boolean): Boolean = !routesOpen
}
