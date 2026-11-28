package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.toggleRoutes
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalcVariantsActiveTest {

    private fun resetPanelSlotState() {
        KoveState.layersOpen.value = false
        KoveState.routesOpen.value = false
        KoveState.poisOpen.value = false
        KoveState.routeCardOpen.value = false
        KoveState.searchQuery.value = ""
        KoveState.searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
    }

    @Test
    fun `a card with one stop makes Calcular active`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        assertTrue(RouteOps.calcVariants("prueba"))
    }

    @Test
    fun `an empty card says there is no destination to calculate`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = emptyList()
        assertFalse(RouteOps.calcVariants("prueba"))
        assertEquals(false, KoveState.routesOpen.value)
    }

    /** **La carta vacía se pinta, y `🛣` la abre.** Medido en campo 2026-11-21 (`carta-no-abre`): el
     *  rider vació las paradas, `🛣` contó cuatro aperturas en el log, y la pantalla no pintaba nada:
     *  la regla vieja (`routeSize > 0`) escondía la carta, así que la teja abría una superficie que no
     *  existía y `Calcular` tenía el motivo en el log sin pantalla donde leerlo. La carta vacía pinta el
     *  motivo, y `Calcular` **no** abre el bloque de filas cuando no hay parada que pedir. */
    @Test
    fun `an empty card is painted when the rider opens it and Calcular keeps the block closed`() {
        resetPanelSlotState()
        KoveRuntime.nav = null
        KoveRuntime.route.value = emptyList()
        KoveState.routeCardOpen.value = true
        // La carta se pinta con la carta abierta y 0 paradas: la puerta del rider manda.
        assertEquals(true, RouteCardRules.visible(0, routeCardOpen = true, routesOpen = false))
        // `🛣` abre el bloque, y la carta sigue pintada (con la carta vacía, el bloque no tiene filas).
        KoveState.routesOpen.value = true
        assertEquals(true, RouteCardRules.visible(0, routeCardOpen = false, routesOpen = true))
        // `Calcular` con la carta vacía no abre el bloque ni escribe en la carta.
        KoveState.routesOpen.value = false
        assertFalse(RouteOps.calcVariants("la carta vacía de la map screen"))
        assertEquals(false, KoveState.routesOpen.value)
        assertEquals(true, KoveLog.dump().contains("la carta está vacía: no hay destino para calcular rutas"))
    }

    /** `Calcular` abre el bloque de filas de la carta: antes la carta calculaba y no pintaba nada,
     *  y la lista de rutas quedaba detrás de `🛣`, que es una puerta de visibilidad y no una tanda.
     *  Al abrir, el panel `🗺` y la UI de paradas ceden el hueco (la misma exclusividad de `🛣`), y
     *  la segunda tanda **no** cierra la lista que el rider está leyendo. */
    @Test
    fun `Calcular opens the routes block of the card`() {
        resetPanelSlotState()
        KoveRuntime.nav = null
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        KoveState.layersOpen.value = true
        KoveState.poisOpen.value = true
        KoveState.searchQuery.value = "gas"
        KoveState.searchChipQuery.value = "Gasolinera"
        KoveRuntime.searchResults.value = listOf(Prediction("r1", "Gas", ""))

        assertTrue(RouteOps.calcVariants("la carta"))
        assertEquals(true, KoveState.routesOpen.value)
        assertEquals(false, KoveState.layersOpen.value)
        assertEquals(false, KoveState.poisOpen.value)
        assertEquals("", KoveState.searchQuery.value)
        assertEquals(true, RouteCardRules.visible(1, false, KoveState.routesOpen.value))

        assertTrue(RouteOps.calcVariants("la carta"))
        assertEquals(true, KoveState.routesOpen.value)
    }

    @Test
    fun `an empty card says there is no route to follow, and leaves the card open`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = emptyList()
        KoveState.routeCardOpen.value = true
        KoveState.routesOpen.value = true
        assertFalse(RouteOps.guide("la carta vacía"))
        assertEquals(true, KoveState.routeCardOpen.value)
        assertEquals(true, KoveState.routesOpen.value)
        assertTrue(KoveLog.dump().contains("no hay ruta"))
    }

    /** `Seguir` is a new guidance start, so the card goes away. The insert-stop recomputation
     *  is the opposite: it asks for the same guidance with `closeCard = false`, and the card must
     *  stay as the surface the rider is editing. */
    @Test
    fun `Seguir closes the route card, and the insert recomputation keeps it`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "km 12"))
        KoveState.routeCardOpen.value = true
        KoveState.routesOpen.value = true
        assertTrue(RouteOps.guide("la carta", closeCard = true))
        assertEquals(false, KoveState.routeCardOpen.value)
        assertEquals(false, KoveState.routesOpen.value)

        assertTrue(RouteOps.guide("＋ en el km", closeCard = false))
        assertEquals(false, KoveState.routeCardOpen.value)
        assertEquals(false, KoveState.routesOpen.value)
    }

    /** `🛣` is the door that returns the card and the routes block: opening routes sets both, and
     *  closing the routes block leaves the card where the rider left it. */
    @Test
    fun `the routes door opens the routes block without changing the card`() {
        resetPanelSlotState()
        KoveState.routeCardOpen.value = false
        KoveState.toggleRoutes("la carta")
        assertEquals(true, KoveState.routesOpen.value)
        assertEquals(false, KoveState.routeCardOpen.value)
        assertEquals(true, RouteCardRules.visible(2, KoveState.routeCardOpen.value, KoveState.routesOpen.value))
        KoveState.toggleRoutes("la carta")
        assertEquals(false, KoveState.routesOpen.value)
        assertEquals(false, KoveState.routeCardOpen.value)
        assertEquals(false, RouteCardRules.visible(2, KoveState.routeCardOpen.value, KoveState.routesOpen.value))
    }

    @Test
    fun `the router ask uses the pin coordinate and skips a place still without coordinates`() {
        KoveRuntime.nav = null
        KoveState.legalPathsOnly.value = false
        val route = listOf(
            Prediction("coord:40.0,-3.0", "Pin", "pin"),
            Prediction("p2", "Gas", "sin coords"),
        )
        val pts = RouteOps.osmPoints(route)
        assertEquals(listOf(40.0 to -3.0), pts)
    }
}
