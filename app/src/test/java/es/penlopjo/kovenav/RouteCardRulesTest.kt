package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The route-card rules, asserted in JVM, not in a Compose layout: the card exists when there is
 * a route, `Calcular` is active when the card has a stop, `Seguir ruta` is active when there is
 * a route, `🛣` toggles the route rows block, and `📍` is not allowed to make the card a POI
 * surface.
 */
class RouteCardRulesTest {

    private fun stop(id: String = "p1", name: String = "Gas") =
        Prediction(id, name, "$name calle")

    @Test
    fun `the card is painted only when there is a route`() {
        assertEquals(false, RouteCardRules.visible(0, routeCardOpen = true, routesOpen = true))
        assertEquals(true, RouteCardRules.visible(1, routeCardOpen = true, routesOpen = false))
    }

    @Test
    fun `the routes tile opens the rows block without opening the card behavior`() {
        assertEquals(true, RouteCardRules.toggleRoutesOpen(false))
        assertEquals(false, RouteCardRules.toggleRoutesOpen(true))
        assertEquals(true, RouteCardRules.visible(1, routeCardOpen = false, routesOpen = true))
        assertEquals(true, RouteCardRules.calcEnabled(1))
        assertEquals(true, RouteCardRules.startEnabled(1))
    }

    @Test
    fun `empty card disables Calcular and Seguir ruta`() {
        KoveRuntime.route.value = emptyList()
        KoveRuntime.nav = null
        KoveState.navRunning.value = false

        assertEquals(false, RouteCardRules.calcEnabled(0))
        assertEquals(false, RouteCardRules.startEnabled(0))
        assertEquals(false, RouteOps.calcVariants("la carta vacía"))
        assertEquals(false, RouteOps.guide("la carta vacía"))
    }

    @Test
    fun `one stop in the card activates Calcular`() {
        KoveRuntime.route.value = listOf(stop())
        KoveRuntime.nav = null
        assertEquals(true, RouteCardRules.calcEnabled(KoveRuntime.route.value.size))
        assertEquals(true, RouteOps.calcVariants("la carta con un stop"))
    }
}


