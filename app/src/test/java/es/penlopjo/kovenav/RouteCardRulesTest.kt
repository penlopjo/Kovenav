package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The route-card rules, asserted in JVM, not in a Compose layout: the card is painted when **the rider
 * opened it** (with stops or without), `Calcular`/`Seguir`/`Vaciar` are active only when the card has a
 * route, `🛣` toggles the route rows block, and the chips row (the pill opens it) is not allowed to make
 * the card a POI surface.
 *
 * **The stop count never closes the card.** Measured in the field (2026-11-21, `carta-no-abre`): the
 * rider emptied the waypoints, `🛣` logged `bloque de rutas abierta` four times, and the screen painted
 * nothing. The old rule `routeSize > 0` hid the surface that has the reason, so `🛣` was a tile that
 * opened a card that did not exist. The empty card is the door that names the reason, in the phone **and**
 * in the painted Kove card.
 */
class RouteCardRulesTest {

    private fun stop(id: String = "p1", name: String = "Gas") =
        Prediction(id, name, "$name calle")

    @Test
    fun `the card is painted when the rider opened it, with stops or without`() {
        // El rider abre la carta: se pinta, y la carta vacía pinta el motivo.
        assertEquals(true, RouteCardRules.visible(0, routeCardOpen = true, routesOpen = false))
        assertEquals(true, RouteCardRules.visible(0, routeCardOpen = false, routesOpen = true))
        assertEquals(true, RouteCardRules.visible(1, routeCardOpen = true, routesOpen = false))
        assertEquals(true, RouteCardRules.visible(1, routeCardOpen = false, routesOpen = true))
        // Cerrada y vacía: no hay superficie, y `Calcular` tampoco tiene parada que pedir.
        assertEquals(false, RouteCardRules.visible(0, routeCardOpen = false, routesOpen = false))
    }

    @Test
    fun `the empty card keeps the three doors of the head`() {
        KoveRuntime.route.value = emptyList()
        KoveRuntime.nav = null
        KoveState.navRunning.value = false
        // La carta vacía pinta la letra suave, y **las puertas son tappables**: `Calcular` y `Vaciar`
        // responden con el motivo en el log (`RouteOps.calcVariants` / `RouteOps.clearRoute`), y `Seguir`
        // sigue desactivado porque la regla de `Seguir` es "ruta elegida". Medido el 2026-11-26 en el
        // teléfono: `Vaciar` desactivado se tragaba el motivo (`no hay paradas que vaciar` no existía en
        // el log del teléfono entero), así que la regla de la puerta vacía es tappable + letra suave.
        assertEquals(true, RouteCardRules.calcEnabled(0))
        assertEquals(false, RouteCardRules.startEnabled(0))
        assertEquals(true, RouteCardRules.clearEnabled(0))
        assertEquals(false, RouteOps.calcVariants("la carta vacía"))
        assertEquals(false, RouteOps.guide("la carta vacía"))
        assertEquals(true, KoveLog.dump().contains("la carta está vacía: no hay destino para calcular rutas"))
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
    fun `empty card leaves the letters soft, and the doors answer`() {
        KoveRuntime.route.value = emptyList()
        KoveRuntime.nav = null
        KoveState.navRunning.value = false

        // la carta vacía: `Calcular` y `Vaciar` se pintan suaves y son tappables, `Seguir` no
        assertEquals(true, RouteCardRules.calcEnabled(0))
        assertEquals(false, RouteCardRules.startEnabled(0))
        assertEquals(true, RouteCardRules.clearEnabled(0))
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


