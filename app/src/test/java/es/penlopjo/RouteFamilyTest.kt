package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.core.KoveLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The route family is the rule the two surfaces read, so it is asserted as a rule, not as a
 * layout.
 *
 * The measured facts behind it (`tmp/probes/2026-11-21-osm-offroad`): the public routers ignore
 * `excludes`, `melexclude` and `exclude_unclassified` (Valladolid→Zamora 104.2 km in every
 * variant), and the only knob that moves the route is `costing`. So the Ajustes switch is the
 * **engine** door, the 4 route types are SDK knobs that must be painted disabled in OFFROAD, and
 * the road table is the legend the rider reads, not a request the public server obeys.
 *
 * The row model is one for the phone and the painted Kove card: the label is the type name in
 * ONROAD, the road of the router in OFFROAD, `●` is the row the rider touched, and the key is the
 * **position** of the row (`card/alt::<n>`) because two alternatives of the same type share the
 * label.
 */
class RouteFamilyTest {

    private fun variants() = listOf(
        RouteVariant(RouteType.Fastest, 34200, 2460, "OK"),
        RouteVariant(RouteType.NoTollMotorways, 36100, 2380, "OK"),
        RouteVariant(RouteType.NoMotorways, 39800, 2890, "OK"),
        RouteVariant(RouteType.SecondaryRoads, 41200, 3100, "OK"),
    )

    private fun plan(roughKm: Float = 0f) = OsmPlan(
        steps = listOf(),
        pts = listOf(40.0 to -3.0, 40.012 to -2.995),
        totalMeters = 23500,
        totalSeconds = 12407,
        cum = listOf(0.0, 1.0, 23.5),
        roughKm = roughKm,
    )

    @Test
    fun `off is the SDK and on is the router`() {
        assertEquals(RouteFamily.Engine.SDK, RouteFamily.engineOf(false))
        assertEquals(RouteFamily.Engine.OSM, RouteFamily.engineOf(true))
        // The label says the family, so the log line the rider reads is the family, not a flag.
        assertTrue(RouteFamily.labelOf(false).startsWith("ONROAD"))
        assertTrue(RouteFamily.labelOf(true).startsWith("OFFROAD"))
    }

    @Test
    fun `the 4 route types are SDK knobs and are disabled in the router family`() {
        assertTrue(RouteFamily.typesEnabled(false))
        assertFalse(RouteFamily.typesEnabled(true))
        // A knob the server ignores is a lie: the reason is written, so a disabled row can be
        // read in the log without opening the app.
        assertTrue(RouteFamily.reasonDisabled(true).contains("exclusas"))
        assertTrue(RouteFamily.reasonDisabled(true).contains("perfil de coste"))
    }

    @Test
    fun `the ONROAD rows are the alternatives, in the order the rider reads`() {
        val rows = RouteFamily.rowsOf(false, variants(), null, 1)
        assertEquals(4, rows.size)
        assertEquals(listOf(0, 1, 2, 3), rows.map { it.index })
        assertEquals(RouteType.Fastest.label, rows[0].label)
        assertEquals(true, rows[1].active)           // `●` is the row the rider touched
        assertEquals(false, rows[0].active)
        assertEquals(listOf(34, 36, 39, 41), rows.map { it.km })   // km, the unit the row prints
        assertEquals(listOf(41, 39, 48, 51), rows.map { it.min })
    }

    @Test
    fun `the OFFROAD row is the road of the router, with its rough km`() {
        val rows = RouteFamily.rowsOf(true, variants(), plan(14.4f), 0)
        assertEquals(1, rows.size)
        assertEquals("camino del router (14.4 km de camino)", rows[0].label)
        assertEquals("camino del router", RouteFamily.rowsOf(true, emptyList(), plan(), 0)[0].label)
        // The SDK sweep does not enter the OFFROAD rows: the row is the router road, and a row
        // of the SDK type in the OFFROAD card would press a route that was never computed.
        assertEquals(listOf(RouteFamily.Engine.OSM), listOf(RouteFamily.engineOf(true)))
    }

    @Test
    fun `no road answers no row`() {
        // A row that presses nothing is not a control: `Calcular` has not answered yet.
        assertEquals(0, RouteFamily.rowsOf(true, emptyList(), null, -1).size)
        assertEquals(0, RouteFamily.rowsOf(false, emptyList(), null, -1).size)
    }

    @Test
    fun `the road legend marks what is not legal for a motorbike`() {
        // The list is what the rider reads in Ajustes: `track` and `unclassified` are legal,
        // `cycleway` / `footway` / `steps` / `bridleway` and the private access are not, so the
        // public `motorcycle` profile is the door that gets them.
        val legend = RouteFamily.pathSetLabels.joinToString(" · ")
        // The second set is the legend with the legality spelled out: the sendero enters only with
        // access, and the senda, the escalera, the camino de caballería and the private track do not.
        assertTrue("steps banned: $legend", legend.contains("steps (escaleras: NO legal para moto)"))
        assertTrue("footway banned", legend.contains("footway (senda: NO legal para moto)"))
        assertTrue("bridleway banned", legend.contains("bridleway (camino de caballería: NO legal para moto)"))
        assertTrue("private access banned", legend.contains("access=private/no (camino privado: NO legal)"))
        // The first set is the set of always: the paved network and the legal track / cycleway.
        val first = RouteFamily.ROAD_SET.joinToString(" · ")
        assertTrue("track legal in the first set", first.contains("track (legal"))
        assertTrue("cycleway legal in the first set", first.contains("cycleway (legal"))
    }

    @Test
    fun `a row press marks the row the rider touched and runs the engine of the family`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = listOf(Prediction("p1", "Gas", "x"), Prediction("p2", "Fin", "y"))
        KoveState.legalPathsOnly.value = false
        KoveState.routeVariants.value = variants()
        KoveState.selectedRow.value = -1
        assertTrue(RouteOps.pickRow(2, "la carta"))
        assertEquals(2, KoveState.selectedRow.value)
        // The core says which row, in the words the rider sees; the engine line is the wiring
        // (MapPreviewActivity), so the core log is checked here, not the SDK call.
        // The touch is logged by the state (`toca la fila de ruta`), and the engine writes the
        // route it put, so a rider reading the log sees the row and the route, not one word.
        assertTrue("la carta toca la fila 2", KoveLog.dump().contains("la carta toca la fila de ruta 2"))
        assertTrue("la fila 2 es la de sin autovías", KoveLog.dump().contains("la carta pone la ruta 2 (${RouteType.NoMotorways.label}) desde la carta"))
        assertEquals(RouteType.NoMotorways.label, RouteFamily.rowLabel(false, 2, variants(), null))
        assertEquals("camino del router (14.4 km de camino)", RouteFamily.rowLabel(true, 0, listOf(), plan(14.4f)))
        // The engine the same press uses: OFF takes the router, OFF takes the SDK sweep.
        assertEquals(RouteFamily.Engine.SDK, RouteFamily.engineOf(KoveState.legalPathsOnly.value))
    }

    @Test
    fun `a row press with no rows says so and marks nothing`() {
        KoveRuntime.nav = null
        KoveRuntime.route.value = listOf()
        KoveState.routeVariants.value = listOf()
        KoveState.osmPlan.value = null
        KoveState.legalPathsOnly.value = true
        KoveState.selectedRow.value = 5
        assertFalse(RouteOps.pickRow(0, "la carta"))
        assertEquals(5, KoveState.selectedRow.value)
        assertTrue("una fila que no existe se dice, no se calla",
            KoveLog.dump().contains("la carta toca la fila 0 y la carta no la tiene (0 fila(s)): no hay nada que elegir"))
    }

    @Test
    fun `the family switch says the family in the log`() {
        KoveState.legalPathsOnly.value = false
        KoveState.setLegalPathsOnly(true, "Ajustes")
        assertTrue("la familia OFFROAD en el log", KoveLog.dump().contains("Ajustes pone Rutas solo por caminos legales = true · OFFROAD"))
        KoveState.setLegalPathsOnly(true, "la carta")     // repeated: no second line
        val lines = KoveLog.dump().split("\n").count { it.contains("pone Rutas solo por caminos legales") }
        assertEquals(1, lines)
        KoveState.setLegalPathsOnly(false, "Ajustes")
    }
}
