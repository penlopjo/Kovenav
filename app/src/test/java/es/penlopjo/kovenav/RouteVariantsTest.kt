package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The route types and the sweep of alternatives, checked on the JVM:
 *
 * - **4 types, and they are the 2 flags of the SDK**: the SDK publishes no API that returns the
 *   alternates of a route, so an alternate is a route computed with a different [RouteType], and
 *   the only knobs the SDK exposes are `avoidHighways` and `avoidTolls`. 4 exclusive options = the
 *   4 combinations of the 2 flags, so the sweep has the cap it always had (4 route computations)
 *   and no option asks for a road the SDK cannot answer.
 * - **no two-wheeler probe, ever**: `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside the US, so the
 *   travel mode is not in this model. A sweep that asked it would spend billable computations on a
 *   route this app's country can never get, and the rider would read `0,0 km` rows (a `0` on a bike
 *   screen reads as a route that exists).
 * - the **chosen type comes first** in the sweep, so the panel list starts with the route the
 *   rider is on;
 * - a route the SDK refused is **named by its status**, not as a 0 km route.
 *
 * The number formats are checked without the locale: `%.1f` prints `34,2` in Spanish and `34.2`
 * in English, so the assertions test the digits and the unit, not the separator.
 */
class RouteVariantsTest {

    @Test
    fun theFourTypesAreTheFourCombinationsOfTheTwoFlagsOfTheSdk() {
        val pairs = RouteType.values().map { it.flags }
        assertEquals(4, RouteType.values().size)
        // Each type is a distinct pair: two types answering the same pair would be the same road,
        // i.e. one option of the form that does nothing.
        assertEquals(4, pairs.distinct().size)
        assertEquals(RoutingFlagsUsed(false, false), RouteType.Fastest.flags)
        assertEquals(RoutingFlagsUsed(false, true), RouteType.NoTollMotorways.flags)
        assertEquals(RoutingFlagsUsed(true, false), RouteType.NoMotorways.flags)
        assertEquals(RoutingFlagsUsed(true, true), RouteType.SecondaryRoads.flags)
    }

    @Test
    fun theChosenTypeIsAskedFirstSoTheListStartsWithTheRouteTheRiderIsOn() {
        val cands = RouteVariants.candidates(RouteType.NoMotorways)
        assertEquals(RouteType.NoMotorways, cands[0])
        // The sweep keeps its cap: 4 route computations for the session, no duplicates.
        assertEquals(4, cands.size)
        assertEquals(cands.toSet().size, cands.size)
        assertTrue(cands.contains(RouteType.Fastest))
        assertTrue(cands.contains(RouteType.NoTollMotorways))
        assertTrue(cands.contains(RouteType.SecondaryRoads))
    }

    @Test
    fun theSweepHasNoTwoWheelerModeToAskFor() {
        // The model has no travel-mode knob at all: the word `moto` is not a route type, and a key
        // left over from the old chip falls to the option that does route in Spain.
        assertTrue(RouteType.values().none { it.label.contains("moto") })
        assertEquals(RouteType.Fastest, RouteType.fromKey("moto"))
        assertEquals(RouteType.Fastest, RouteType.fromKey("nada"))
    }

    @Test
    fun theLabelsAreTheWordsTheRiderReadsInAjustes() {
        assertEquals("Más rápida (cualquier vía)", RouteType.Fastest.label)
        assertEquals("Sin Autopistas de peaje", RouteType.NoTollMotorways.label)
        assertEquals("Sin Autopistas/Autovías", RouteType.NoMotorways.label)
        assertEquals("Carreteras secundarias", RouteType.SecondaryRoads.label)
    }

    @Test
    fun theNumbersSayKmAndMinutes() {
        assertTrue(RouteVariants.kmOf(34200).startsWith("34"))
        assertTrue(RouteVariants.kmOf(34200).endsWith("km"))
        assertEquals("41 min", RouteVariants.minOf(2460))
        // A route under a minute never prints `0 min` (a 0 on a bike screen reads as a bug).
        assertEquals("1 min", RouteVariants.minOf(50))
        assertEquals("—", RouteVariants.kmOf(0))
        assertEquals("—", RouteVariants.minOf(0))
    }

    /** Una sonda que no dio carretera no es una fila: la fila pintaba «0 km» y el rider lo leía
     *  como medida (parte del rider 2026-12-26: «en algunos casos pone 0 km»). El hueco conserva la
     *  identidad de la sonda, así que las claves del anillo y las cartas conservan su número. */
    @Test
    fun rowsOfSkipsProbesWithoutRoadAndKeepsIdentity() {
        val variants = listOf(
            RouteVariant(RouteType.Fastest, 0, 0, "NO_ROUTE_FOUND"),
            RouteVariant(RouteType.NoTollMotorways, 34200, 2460, "OK"),
            RouteVariant(RouteType.SecondaryRoads, 41200, 3100, "OK"),
        )
        val rows = RouteFamily.rowsOf(false, variants, null, -1)
        assertEquals(listOf(1, 2), rows.map { it.index })
        assertEquals(34, rows[0].km)
    }

    @Test
    fun aRefusedRouteIsNamedByItsStatus() {
        val v = RouteVariant(RouteType.SecondaryRoads, 0, 0, "NO_ROUTE_FOUND")
        assertTrue(!v.ok)
        assertEquals("Carreteras secundarias · NO_ROUTE_FOUND", RouteVariants.summary(v))
        val ok = RouteVariant(RouteType.NoTollMotorways, 34200, 2460, "OK")
        assertTrue(ok.ok)
        val s = RouteVariants.summary(ok)
        assertTrue(s.startsWith("Sin Autopistas de peaje · 34"))
        assertTrue(s.endsWith("41 min"))
    }

    @Test
    fun theProbesAreAskedWithTheChosenTypeLastSoTheMapEndsOnIt() {
        // `setDestinations` paints the route it computes, so the last probe of the sweep is the
        // route the map keeps showing, and `Calcular` must leave the map on the route the rider has
        // chosen (with its alternates in gray), not on the last type asked.
        val order = RouteVariants.probeOrder(RouteType.NoMotorways)
        assertEquals(4, order.size)
        assertEquals(RouteType.NoMotorways, order.last())
        assertEquals(order.toSet().size, order.size)
        assertTrue(order.contains(RouteType.Fastest))
    }

    @Test
    fun theListTheRiderReadsStartsWithTheChosenType() {
        val answered = listOf(
            RouteVariant(RouteType.Fastest, 34200, 2460, "OK"),
            RouteVariant(RouteType.SecondaryRoads, 41200, 3100, "OK"),
            RouteVariant(RouteType.NoTollMotorways, 36100, 2380, "OK"),
            RouteVariant(RouteType.NoMotorways, 39800, 2890, "OK"),
        )
        val shown = RouteVariants.displayOrder(RouteType.NoMotorways, answered)
        assertEquals(RouteType.NoMotorways, shown.first().type)
        // The sweep answers in probe order; the list re-orders, it does not drop routes.
        assertEquals(answered.toSet().size, shown.size)
        assertTrue(shown.containsAll(answered))
    }

    @Test
    fun pressingARowSelectsAndNeverStartsGuidance() {
        // The state rule behind the rows: pressing a row moves the route type (the Ajustes block),
        // and `navRunning` is **not** written: `Seguir` is the door that starts guidance.
        KoveState.navRunning.value = false
        KoveState.setRouteType(RouteType.SecondaryRoads)
        assertEquals(RouteType.SecondaryRoads, KoveState.routeType.value)
        assertFalse(KoveState.navRunning.value)
        KoveState.routeVariants.value = listOf(RouteVariant(RouteType.SecondaryRoads, 1000, 60, "OK"))
        assertEquals("secondary", KoveState.routeVariants.value.first().key)
    }

    @Test
    fun theRowKeyIsTheTypeKeySoTheCardRowIsTheOnlyRing() {
        val v = RouteVariant(RouteType.NoMotorways, 1000, 60, "OK")
        assertEquals(RouteType.NoMotorways.key, v.key)
        // One prefix: the card is the only surface that draws the rows, planning and guiding, phone
        // and Kove, so the key the phone row writes is the key the Kove row rings. The key carries
        // the **position of the row**, not the type: two alternatives of the same type share the
        // label, so `card/alt::2` is the third row the rider touches on the phone and on the
        // painted card, and a key by type cannot separate two alternatives.
        assertEquals(
            "card/alt::2",
            RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 2),
        )
        // The same key the phone row writes is the key the active route is matched with: pressing
        // a row sets the type, and the `✓` is the type the state carries.
        KoveState.setRouteType(RouteType.NoMotorways)
        assertEquals(RouteType.NoMotorways.key, KoveState.routeType.value.key)
    }

    /** The two avoids of the SDK, spelled out so the assertion says which road each type asks for. */
    private fun RoutingFlagsUsed(avoidHighways: Boolean, avoidTolls: Boolean) =
        es.penlopjo.kovenav.core.RoutingFlags(avoidHighways, avoidTolls)
}
