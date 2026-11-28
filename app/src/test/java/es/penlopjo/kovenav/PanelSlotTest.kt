package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.SearchRules
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.core.searchTakesPanelSlot
import es.penlopjo.kovenav.core.closeSearchForRoute
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.toggleLayers
import es.penlopjo.kovenav.core.togglePois
import es.penlopjo.kovenav.core.toggleRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The one-slot rule of the three doors of the phone screen (`🗺` layers, `🛣` routes, the **pill**
 * of the paradas chips row), measured in the shared state, not in one layout.
 *
 * The rule lives in [KoveState] (`toggleLayers`, `toggleRoutes`, `togglePois`,
 * `searchTakesPanelSlot`, `escapePanels`) because the phone and the bike screen draw the same
 * Flows: a rule written in the phone layout would let the panel press a door that puts two
 * panels in one slot. The field bug the tests guard: the layers panel and the search UI shared
 * the top-right slot, and the rider read a list of paradas painted under an opaque panel — the
 * ring pressed chips that were not on screen.
 *
 * The **tenant** of the third door is `poisOpen` (the chips row + the results), and the **door**
 * is the pill bar: the `📍` tile is out of the button column, so one surface has one key
 * (`docs/map-ui.md`, rule 2).
 *
 * `🛣` is the door of the routes **block inside the route card** (the routes panel is gone: one
 * card, one prefix `card`), and it is openable **while guiding**, so `Calcular` and the rows can
 * be reached once the trip has started. The slot keeps three doors, and the mutual exclusion has
 * to hold for each pair.
 *
 * The **search gate** of the rider's rule (2026-11-23) is asserted here too, in the same shared
 * state: *con la ruta cargada la búsqueda no debe aparecer, aparece cuando no hay ruta cargada*
 * ([SearchRules]). The gate is not a Compose layout: the phone screen does not compose the pill,
 * the chips row and the results, the painted Kove panel puts the same three containers `GONE`, and
 * the ring refuses the pill key with nothing behind it (`docs/map-ui.md`).
 */
class PanelSlotTest {
    private fun reset() {
        KoveState.layersOpen.value = false
        KoveState.routesOpen.value = false
        KoveState.poisOpen.value = false
        KoveState.searchQuery.value = ""
        KoveState.searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
        KoveRuntime.route.value = emptyList()
        KoveState.navRunning.value = false
    }

    /** `🛣` opening takes the slot: the layers panel and the **whole** search UI go with it
     *  (typed text included — the pill would keep writing a debounced search whose list the
     *  panel paints over). */
    @Test
    fun openingRoutesTakesTheSlot() {
        reset()
        KoveState.layersOpen.value = true
        KoveState.poisOpen.value = true
        KoveState.searchQuery.value = "Gasolinera"
        KoveState.searchChipQuery.value = "Gasolinera"
        KoveState.toggleRoutes("el test")
        assertEquals(true, KoveState.routesOpen.value)
        assertEquals(false, KoveState.layersOpen.value)
        assertEquals(false, KoveState.poisOpen.value)
        assertEquals("", KoveState.searchChipQuery.value)
        assertEquals("", KoveState.searchQuery.value)
        assertEquals(emptyList<Any>(), KoveRuntime.searchResults.value)
    }

    /** `🗺` opening takes the same slot the routes panel had. */
    @Test
    fun openingLayersClosesRoutes() {
        reset()
        KoveState.routesOpen.value = true
        KoveState.toggleLayers("el test")
        assertEquals(true, KoveState.layersOpen.value)
        assertEquals(false, KoveState.routesOpen.value)
    }

    /** The pill door (the chips row, `poisOpen`) takes the slot too, in both directions (`🛣` is
     *  openable while guiding, so the chips door and the routes door can be pressed in the same
     *  ride). The door is the bar: the phone tap, `●` on the pill, `●` on the panel pill. */
    @Test
    fun openingPoisClosesLayersAndRoutes() {
        reset()
        KoveState.layersOpen.value = true
        KoveState.routesOpen.value = true
        KoveState.togglePois("el test")
        assertEquals(true, KoveState.poisOpen.value)
        assertEquals(false, KoveState.layersOpen.value)
        assertEquals(false, KoveState.routesOpen.value)
    }

    /** Closing a panel is a **plain** close: it closes its own panel and touches nothing else.
     *  A typed search is not a panel, so `🛣` closing does not clear what the rider typed. */
    @Test
    fun closingRoutesKeepsTheTypedSearch() {
        reset()
        KoveState.routesOpen.value = true
        KoveState.searchQuery.value = "gasolinera"
        KoveState.toggleRoutes("el test")
        assertEquals(false, KoveState.routesOpen.value)
        assertEquals("gasolinera", KoveState.searchQuery.value)
    }

    /** The escape ladder (`● doble`): the open routes block closes first, then the route card,
     *  then the layers panel, then the POI UI. Routes is the first rung because the block lives
     *  inside the route card, and the card is the route surface the rider is looking at. */
    @Test
    fun escapeClosesRoutesThenLayersThenThePoiUi() {
        reset()
        KoveState.routesOpen.value = true
        KoveState.poisOpen.value = true
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.routesOpen.value)
        assertEquals(true, KoveState.poisOpen.value)
        // The layers panel closes on the next press, and the POI UI on the one after.
        KoveState.layersOpen.value = true
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.layersOpen.value)
        assertEquals(true, KoveState.poisOpen.value)
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.poisOpen.value)
        assertEquals(false, KoveState.escapePanels("el test"))
    }

    /** A route card left on screen with no routes block is a shared surface, so `● doble` closes
     *  it before the layers panel. */
    @Test
    fun escapeClosesTheRouteCardBeforeTheLayersPanel() {
        reset()
        KoveState.routeCardOpen.value = true
        KoveState.layersOpen.value = true
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.routeCardOpen.value)
        assertEquals(true, KoveState.layersOpen.value)
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.layersOpen.value)
    }

    /** A search that arrives while a panel holds the slot takes the slot back: the phone's
     *  `LaunchedEffect` on the search state calls this door for the pill, a typed query, a quick
     *  chip and the dictation, and the door has to close **both** panels (the phone can be in
     *  routes, and the typed text lands with no panel to close it). */
    @Test
    fun searchTakesTheSlotFromBothPanels() {
        reset()
        KoveState.layersOpen.value = true
        KoveState.searchTakesPanelSlot("el test")
        assertEquals(false, KoveState.layersOpen.value)
        reset()
        KoveState.routesOpen.value = true
        KoveState.searchTakesPanelSlot("el test")
        assertEquals(false, KoveState.routesOpen.value)
    }

    /** The key of the routes tile is the glyph the phone tile rings by, so the ring on the phone
     *  tile and the ring on the panel tile are one ring (see `tools/ring-keys.ps1`). It must not
     *  collide with the layers tile. And the routes block lives **in the card**: the
     *  keys it draws carry the `card` prefix, the only prefix of the section (the routes panel
     *  that repeated it is gone, so `Calcular` and the rows have one key each).
     */
    @Test
    fun theRoutesTileIsItsOwnKeyAndTheRoutesBlockCarriesTheCardPrefix() {
        assertEquals("🛣", RemoteUiKeys.TILE_ROUTES)
        assertEquals("card", RemoteUiKeys.PREFIX_CARD)
        assertEquals("card/variants", RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD))
        assertEquals("card/calc", RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD))
        assertNotEquals(RemoteUiKeys.TILE_ROUTES, RemoteUiKeys.TILE_LAYERS)
        // The second prefix of the routes panel must not come back: a table field equal to
        // `routes` is the two-copies bug the rider asked to close.
        val fields = RemoteUiKeys::class.java.fields
            .filter { it.type == String::class.java && !it.isSynthetic }
            .map { it.get(RemoteUiKeys) as String }
        assertEquals(false, fields.contains("routes"))
        assertEquals(false, fields.contains("routes-panel"))
        // The POI tile key is out: the chips row has one key, the pill, so `📍` is not a key of
        // `RemoteUiKeys` (the glyph lives in the result rows as the photo mark, not as a door).
        assertEquals(false, fields.contains("📍"))
    }

    /** The rider's rule (2026-11-23), as **one number**: the search surface (pill + chips row +
     *  results) is drawn **only with an empty card**, in planning, and the same gate in guiding
     *  (guiding is a ride whose card is loaded by definition). `Vaciar` empties the card and gives
     *  the search back. */
    @Test
    fun theSearchSurfaceIsDrawnOnlyWithAnEmptyCard() {
        assertEquals(true, SearchRules.visible(0, false))
        assertEquals(false, SearchRules.visible(1, false))
        assertEquals(false, SearchRules.visible(4, false))
        assertEquals(false, SearchRules.visible(0, true))
        assertEquals(false, SearchRules.visible(2, true))
    }

    /** The pill door **answers in the log** when the card has stops, because a door that silently
     *  does nothing is the door the rider presses again. */
    @Test
    fun thePillDoorIsRefusedWhenTheRouteIsLoaded() {
        reset()
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        KoveState.togglePois("el test")
        assertEquals(false, KoveState.poisOpen.value)
        reset()
        KoveState.togglePois("el test")
        assertEquals(true, KoveState.poisOpen.value)
    }

    /** Loading a stop **closes the surface** (`RouteOps` calls the door, rule 6): the chips row, the
     *  chip query, the typed text and the results go with the pill, because a list with no door is the
     *  ghost list the rider can neither read nor press. */
    @Test
    fun loadingAStopClosesTheSearchSurface() {
        reset()
        KoveState.poisOpen.value = true
        KoveState.searchQuery.value = "gasolinera"
        KoveRuntime.searchResults.value = listOf(Prediction("r1", "Gas", ""))
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        KoveState.closeSearchForRoute("stop añadido")
        assertEquals(false, KoveState.poisOpen.value)
        assertEquals("", KoveState.searchQuery.value)
        assertEquals("", KoveState.searchChipQuery.value)
        assertEquals(emptyList<Any>(), KoveRuntime.searchResults.value)
    }

    /** `● doble` does not close a surface that is not on screen: with the card loaded, the POI level
     *  of the ladder is **not** a rung, so the escape answers the layers panel (the surface the rider
     *  can see) and not a hidden list. */
    @Test
    fun escapeDoesNotCloseTheSearchWhenTheRouteIsLoaded() {
        reset()
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        KoveState.poisOpen.value = true
        KoveState.layersOpen.value = true
        // The route card is the first rung of the ladder when it is open (`escapeClosesTheRouteCardBeforeTheLayersPanel`),
        // so the card is closed here and the ladder answers the layers panel, the surface the rider sees.
        KoveState.routeCardOpen.value = false
        assertEquals(true, KoveState.escapePanels("el test"))
        assertEquals(false, KoveState.layersOpen.value)
        assertEquals(true, KoveState.poisOpen.value)
        assertEquals(false, KoveState.escapePanels("el test"))
    }
}
