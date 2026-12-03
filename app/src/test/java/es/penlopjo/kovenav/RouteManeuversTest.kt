package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.KoveProtocol
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmStep
import es.penlopjo.kovenav.core.RouteManeuvers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The glyphs the SDK superimposes on the navigation line, en la TFT cuando el teléfono está
 * apagado. Pure matemática, así que el JVM prueba el contrato completo:
 *
 * - `ofOsmPlan`: cada paso es una junta, depart/continue/name/notification son la carretera y
 *   no se dibujan, y el km es el `kmStart` (el maneuver está al **principio** del paso).
 * - `ofSdkStep`: solo uno (el del paso actual), solo con maneuver y distancia válidos, solo
 *   fuera de la posición del rider, solo con icono no-nulo (straight no es una junta).
 * - `ahead`: solo los manuevers delante, dentro de la cota, ordenados por km.
 */
class RouteManeuversTest {

    private fun step(type: String, modifier: String, kmStart: Double, kmEnd: Double): OsmStep =
        OsmStep(
            type = type, modifier = modifier, name = "Calle X", ref = "", dest = "",
            exit = 0, meters = ((kmEnd - kmStart) * 1000).toInt(), seconds = 0,
            kmStart = kmStart, kmEnd = kmEnd, pts = emptyList(),
        )

    private fun plan(vararg steps: OsmStep): OsmPlan =
        OsmPlan(steps.toList(), emptyList(), 10000, 100, emptyList())

    @Test
    fun ofOsmPlanDropsTheRoadStepsAndKeepsTheJunctions() {
        val p = plan(
            step("depart", "straight", 0.0, 0.3),
            step("turn", "right", 0.3, 1.0),
            step("continue", "straight", 1.0, 2.0),
            step("roundabout", "right", 2.0, 2.4),
            step("arrive", "finish", 2.4, 2.5),
        )
        val ms = RouteManeuvers.ofOsmPlan(p)
        assertEquals(3, ms.size)
        assertEquals(0.3, ms[0].kmAlong, 0.001)
        assertEquals(2, ms[0].icon)          // turn right → hard right (2)
        assertEquals(2.0, ms[1].kmAlong, 0.001)
        assertEquals(8, ms[1].icon)          // roundabout → 8
        assertEquals(2.4, ms[2].kmAlong, 0.001)
        assertEquals(11, ms[2].icon)         // arrive → 11 (destination)
    }

    @Test
    fun ofOsmPlanSkipsStepsWithNoIcon() {
        // A "new name" step is the road itself: the icon table answers 0 for it.
        val p = plan(step("new name", "straight", 0.0, 1.0))
        assertTrue(RouteManeuvers.ofOsmPlan(p).isEmpty())
    }

    @Test
    fun ofSdkStepPlacesTheOneStepBehindTheMeter() {
        // Google maneuver 7 = hard right → Kove icon 2; 500 m ahead, rider at km 2.5 of 10.
        val m = RouteManeuvers.ofSdkStep(7, 500, 2.5, 10.0)
        assertEquals(KoveProtocol.koveIcon(7), m!!.icon)
        assertEquals(2.5 + 0.5, m.kmAlong, 0.001)
    }

    @Test
    fun ofSdkStepRejectsWhatHasNoPlace() {
        assertNull(RouteManeuvers.ofSdkStep(-1, 500, 2.5, 10.0))     // sin maneuver
        assertNull(RouteManeuvers.ofSdkStep(7, -1, 2.5, 10.0))       // sin distancia
        assertNull(RouteManeuvers.ofSdkStep(7, 500, null, 10.0))     // sin posición
        assertNull(RouteManeuvers.ofSdkStep(7, 500, 2.5, 0.0))       // sin carretera
    }

    @Test
    fun ofSdkStepSkipsStraightsAndTheManeuverAtTheRider() {
        // Straight is not a junction: the icon table answers 0 and nothing is drawn.
        assertNull(RouteManeuvers.ofSdkStep(0, 500, 2.5, 10.0))
        // The rider is ON it (10 cm): the guidance header already says it — nothing to draw.
        assertNull(RouteManeuvers.ofSdkStep(7, 5, 2.5, 10.0))
    }

    @Test
    fun aheadKeepsOnlyTheJunctionsAheadInsideTheCut() {
        val all = listOf(
            es.penlopjo.kovenav.core.RouteManeuver(0.5, 1, ""),   // passed
            es.penlopjo.kovenav.core.RouteManeuver(3.0, 2, ""),
            es.penlopjo.kovenav.core.RouteManeuver(5.5, 8, ""),   // out of the cut (3 km)
            es.penlopjo.kovenav.core.RouteManeuver(8.0, 11, ""),  // out of the cut too
        )
        val visible = RouteManeuvers.ahead(all, 2.0, 10.0, maxKm = 3.0)
        assertEquals(1, visible.size)
        assertEquals(3.0, visible[0].kmAlong, 0.001)
    }

    @Test
    fun glyphOfIsTheTableThePhoneCardReads() {
        assertEquals("←", RouteManeuvers.glyphOf(1))
        assertEquals("→", RouteManeuvers.glyphOf(2))
        assertEquals("◯", RouteManeuvers.glyphOf(8))
        assertEquals("🏁", RouteManeuvers.glyphOf(11))
    }
}
