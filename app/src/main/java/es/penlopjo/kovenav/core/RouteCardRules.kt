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

    /** `Calcular` es siempre tappable: con la carta vacía se pinta suave y la pulsación escribe el
     *  motivo (`RouteOps.calcVariants`), que es la respuesta que el rider no puede leer en dos letras.
     *  La letra suave dice "no hay nada que calcular", y la línea de log dice por qué. */
    fun calcEnabled(routeSize: Int): Boolean = true

    /** `Seguir` is tappable when the card has a route. It is the door that starts guidance. */
    fun startEnabled(routeSize: Int): Boolean = routeSize > 0

    /** `Vaciar` es siempre tappable: con la carta vacía se pinta suave, y la pulsación escribe
     *  `la carta está vacía: no hay paradas que vaciar` (`RouteOps.clearRoute`). Medido el 2026-11-26
     *  con el teléfono en la mesa: la puerta desactivada (`routeSize > 0`) se tragaba el motivo, y el log
     *  del teléfono entero no tenía ni una línea `no hay paradas que vaciar`. Una puerta sin línea de log
     *  no se puede comprobar en el campo, así que la regla es tappable y el color suave. */
    fun clearEnabled(routeSize: Int): Boolean = true

    /** `🛣` opens/closes the routes block inside the card. It is a visibility rule, not a route
     *  action, so the next state of the block is simply its inverse. */
    fun toggleRoutesOpen(routesOpen: Boolean): Boolean = !routesOpen
}
