package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalcVariantsActiveTest {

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
    }

    @Test
    fun `the router ask uses the pin coordinate and skips a place still without coordinates`() {
        KoveRuntime.nav = null
        KoveState.osmGuiding.value = false
        val route = listOf(
            Prediction("coord:40.0,-3.0", "Pin", "pin"),
            Prediction("p2", "Gas", "sin coords"),
        )
        val pts = RouteOps.osmPoints(route)
        assertEquals(listOf(40.0 to -3.0), pts)
    }
}
