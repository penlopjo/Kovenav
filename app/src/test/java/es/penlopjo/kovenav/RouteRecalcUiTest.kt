package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteRecalcUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteRecalcUiTest {

    @Test
    fun `an internal SDK recalculation hides the card and keeps the line visible`() {
        val dec = RouteRecalcUi.decide(
            "recalculo SDK",
            guiding = true,
            cardOpen = true,
            routesOpen = false,
        )
        assertTrue(dec.hideCard)
        assertTrue(dec.lineVisible)
        assertTrue(dec.publishEnvelope)
        assertEquals(
            "recalculo SDK: la carta de ruta se oculta, la línea de ruta se renueva con la nueva carretera",
            dec.log,
        )
    }

    @Test
    fun `an off route recalculation closes the route block and publishes the new road`() {
        val dec = RouteRecalcUi.decide(
            "recalculo SDK",
            guiding = true,
            cardOpen = false,
            routesOpen = true,
        )
        assertTrue(dec.hideCard)
        assertTrue(dec.lineVisible)
        assertTrue(dec.publishEnvelope)
    }

    @Test
    fun `a recalculation that arrives with the card closed leaves the card state alone`() {
        val dec = RouteRecalcUi.decide(
            "recalculo SDK",
            guiding = true,
            cardOpen = false,
            routesOpen = false,
        )
        assertFalse(dec.hideCard)
        assertTrue(dec.lineVisible)
        assertTrue(dec.publishEnvelope)
        assertEquals(
            "recalculo SDK: la carta no estaba abierta; la línea sigue pintando la carretera",
            dec.log,
        )
    }

    @Test
    fun `a planning route probe is not a route card door`() {
        val dec = RouteRecalcUi.decide(
            "sonda del rider",
            guiding = false,
            cardOpen = true,
            routesOpen = true,
        )
        assertFalse(dec.hideCard)
        assertTrue(dec.lineVisible)
        assertFalse(dec.publishEnvelope)
    }

    @Test
    fun `the router recalculation follows the same rule as the SDK`() {
        val dec = RouteRecalcUi.decide(
            "recalculo del router",
            guiding = true,
            cardOpen = true,
            routesOpen = true,
        )
        assertTrue(dec.hideCard)
        assertTrue(dec.lineVisible)
        assertTrue(dec.publishEnvelope)
    }
}
