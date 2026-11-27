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
            "recalculo SDK: la carta de ruta se oculta, la línea de ruta se renueva con la nueva carretera " +
                "· guiando · carta abierta · bloque cerrado",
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
            "recalculo SDK: la carta no se oculta: no había carta ni bloque en pantalla " +
                "· guiando · carta cerrada · bloque cerrado",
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

    /** **B1 necesita esta línea.** Medido el 2026-11-27 (`tmp/field/2026-11-27-b1-calc-tandas/`): la
     *  2a tanda de `Calcular` cayó en `la tanda de rutas ya está en curso`, y el log de la tanda
     *  terminada decía `el SDK ha cambiado la ruta: la carta no estaba abierta`, que el cuaderno de
     *  campo leyó como «la tanda cerró la carta y el SDK arrancó guidance». La línea no lo decía:
     *  con `guiding=false` era la misma frase para **la carta abierta, la carta cerrada y la guía
     *  parada**, así que la medida no se puede cerrar sobre ella. La línea escribe el estado literal,
     *  y la palabra `sin guiar` es la prueba de que la sonda de `Calcular` no arrancó la guía. */
    @Test
    fun `a planning sweep says the guide is not running and the card is still on screen`() {
        val dec = RouteRecalcUi.decide(
            "el SDK ha cambiado la ruta",
            guiding = false,
            cardOpen = true,
            routesOpen = true,
        )
        assertFalse(dec.hideCard)
        assertTrue(dec.log.contains("sin guiar"))
        assertTrue(dec.log.contains("carta abierta"))
        assertTrue(dec.log.contains("bloque abierto"))
        assertEquals(
            "el SDK ha cambiado la ruta: la carta no se oculta: la petición no arranca la guía " +
                "· sin guiar · carta abierta · bloque abierto",
            dec.log,
        )
    }

    /** The three states the old line mixed are now three different lines, so the field can tell
     *  them apart: a ride with the card open, a ride with the block open, and a ride with nothing
     *  on screen. */
    @Test
    fun `the state words are one per state, and never repeat between states`() {
        val openCard = RouteRecalcUi.stateOf(guiding = true, cardOpen = true, routesOpen = false)
        val openBlock = RouteRecalcUi.stateOf(guiding = true, cardOpen = false, routesOpen = true)
        val nothing = RouteRecalcUi.stateOf(guiding = true, cardOpen = false, routesOpen = false)
        val planning = RouteRecalcUi.stateOf(guiding = false, cardOpen = true, routesOpen = true)
        assertEquals("guiando · carta abierta · bloque cerrado", openCard)
        assertEquals("guiando · carta cerrada · bloque abierto", openBlock)
        assertEquals("guiando · carta cerrada · bloque cerrado", nothing)
        assertEquals("sin guiar · carta abierta · bloque abierto", planning)
        assertEquals(4, listOf(openCard, openBlock, nothing, planning).toSet().size)
    }

    /** A guiding recalculation that hides the card names **which** surface was in screen, because
     *  the field reads the log line and has to see the card, not infer it. */
    @Test
    fun `the hidden card line carries the state that caused the hiding`() {
        val dec = RouteRecalcUi.decide(
            "el SDK recalcula sin que el rider lo pida",
            guiding = true,
            cardOpen = false,
            routesOpen = true,
        )
        assertTrue(dec.hideCard)
        assertTrue(dec.log.contains("guiando · carta cerrada · bloque abierto"))
    }
}
