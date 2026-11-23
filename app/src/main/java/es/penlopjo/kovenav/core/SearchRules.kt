package es.penlopjo.kovenav.core

/**
 * The gate of the **search surface** (the pill, the quick chips row, the results list), written as
 * **state**, not as a Compose layout (rule 3): the phone and the painted Kove panel draw the same
 * Flows, so a layout-only gate would leave the bike screen painting a pill the phone has hidden,
 * and the ring would press a key with nothing behind it.
 *
 * The rider's rule (2026-11-23, field): *when I have a route loaded, the search must not appear; it
 * appears when there is no route loaded*. A loaded card means the map is the ride: the rider reads
 * the road, the left line and the route card, and a column of POI types on top of it covers the map
 * the ride is made of. The search is the **empty-card** surface: the rider picks the first stop from
 * a search, and `Vaciar` gives the search back.
 *
 * `routeSize` is the number of stops on the card ([KoveRuntime.route]), the same number
 * [RouteCardRules] reads. Guiding (`navRunning`) is a ride in progress, so its card is loaded by
 * definition, and the gate is the **same** in planning and guiding: the surface is drawn only when
 * the card is empty.
 *
 * **One door, one state.** The gate hides the door with the surface, so:
 * - the pill key is not composed when the surface is hidden (the ring refuses what the rider
 *   cannot see, see [RemoteUiFocus]),
 * - the pill door refuses to open with a loaded card and answers in the log, because a door that
 *   silently does nothing is the door the rider presses again,
 * - loading a stop closes the surface through `RouteOps` (rule 6), so no list of paradas stays on
 *   the screen with no key to press.
 */
object SearchRules {
    /** The search surface is drawn **only** with an empty card, in planning, and the same in guiding
     *  (guiding implies a loaded card, so the surface is not drawn while riding). */
    fun visible(routeSize: Int, navRunning: Boolean): Boolean = routeSize == 0 && !navRunning
}
