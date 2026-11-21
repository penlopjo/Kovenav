package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.Radar
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The **Ajustes rows of the route line** (`POI en la línea de ruta`): the door that ticks which POI
 * kinds the left rail paints.
 *
 * One Flow, one key, one door: the tick writes `KoveRuntime.roadPoiCats` (the same Flow `📍` uses, the
 * same Flow the phone line and the painted Kove line read), and the same `KEY_POI_CATS` pref string
 * `MainActivity` restores. There is **no second Flow** and no second pref key for the line, because
 * two Flows answering one rider's tick would be two painted rails disagreeing.
 *
 * The keys are **phone-only** by rule: the Ajustes form is never mirrored, and `tools/ring-keys.ps1`
 * does not scan `ui/PhoneUi.kt`, so `ajustes/line-poi::<key>` lives where `ajustes/route-type::…`
 * lives. The rail itself is **read-only**: it registers no key, and the radar door stays `📷` of the
 * layers panel, so the `📷` glyph of the line is the sign of a kind that is ON, not a second door.
 */
class LinePoiAjustesTest {

    private val a = Prediction("a", "Salida", "a")
    private val b = Prediction("b", "Meta", "b")
    private val coords = mapOf("a" to (40.0 to 0.0), "b" to (40.4 to 0.0))
    private val route = listOf(a, b)
    private val total = RouteProgress.totalKm(coords, route)
    private val gas = RoadPoi("g1", "Reppsa", 40.1, 0.0, "gas", "⛽", 11.1, 100)
    private val cafe = RoadPoi("c1", "Café", 40.25, 0.0, "cafe", "☕", 27.7, 100)
    private val radar = RadarOnRoute(Radar(1, 40.3, 0.0, 50, 0, ""), 33.3, 0.1, true)

    @Test
    fun `the_keys_are_the_phone_only_ajustes_door`() {
        assertEquals("ajustes/line-poi::gas", RemoteUiKeys.settingsLinePoi("gas"))
        // Ajustes is never mirrored: the key carries the `ajustes/` prefix, as the route type rows do
        RoadPois.CATS.forEach {
            assertTrue(RemoteUiKeys.settingsLinePoi(it.key).startsWith("ajustes/"))
        }
        // the section is the Ajustes section of the line, not the map POI UI: one door, one section
        assertEquals("line-poi", RemoteUiKeys.SECTION_LINE_POI)
        assertTrue("la sección de la línea no es la sección de paradas del mapa",
            RemoteUiKeys.SECTION_LINE_POI != RemoteUiKeys.SECTION_POI_CATS)
    }

    /** The rows are the shared category table, in the table's order, one key per row: the phone lazy
     *  column and the ring walk the same list, and the label the rider reads is not the key. */
    @Test
    fun `the_rows_are_the_shared_category_table`() {
        val rows = RemoteUiKeys.rowsOfLinePoi()
        assertEquals(RoadPois.CATS.size, rows.size)
        assertEquals(RoadPois.CATS.map { RemoteUiKeys.settingsLinePoi(it.key) }, rows.flatten())
        rows.forEach { assertEquals("una fila, una clave", 1, it.size) }
        assertEquals(rows.flatten().toSet().size, rows.size)
        // the radar row is in the table, with no Places type: the census answers the corridor
        assertEquals(null, RoadPois.CATS.first { it.key == "radar" }.type)
        assertEquals(7, RoadPois.CATS.size)
    }

    /** The tick is the Flow write the phone door does (`+ key` / `- key`), and the rail answers with
     *  the marks of that kind the second the Flow moves. Removing a kind takes its marks out; the
     *  route (the stops and the flag) never goes out, because the route is not a POI kind. */
    @Test
    fun `the_tick_writes_the_flow_and_the_rail_answers`() {
        KoveRuntime.roadPoiCats.value = RouteLine.DEFAULT_KINDS
        val kinds = KoveRuntime.roadPoiCats.value
        val m = RouteLine.marks(route, coords, listOf(gas, cafe), listOf(radar), kinds, null, total, route.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "gas", "radar", "dest"), m.map { it.kind })

        // the Ajustes door ticks `cafe`: the phone writes `roadPoiCats + key`, one line of log
        val on = kinds + "cafe"
        KoveRuntime.roadPoiCats.value = on
        assertEquals(listOf("wp", "gas", "cafe", "radar", "dest"),
            RouteLine.marks(route, coords, listOf(gas, cafe), listOf(radar), on, null, total, route.mapNotNull { coords[it.placeId] }).map { it.kind })

        // the door unticks `gas`: the gas mark goes out, the rail keeps the route and the radar
        val off = on - "gas"
        KoveRuntime.roadPoiCats.value = off
        assertEquals(listOf("wp", "cafe", "radar", "dest"),
            RouteLine.marks(route, coords, listOf(gas, cafe), listOf(radar), off, null, total, route.mapNotNull { coords[it.placeId] }).map { it.kind })

        // nothing ticked: the rail paints the route only, and Ajustes says so in the rider's words
        KoveRuntime.roadPoiCats.value = emptySet()
        assertEquals(listOf("wp", "dest"),
            RouteLine.marks(route, coords, listOf(gas, cafe), listOf(radar), emptySet(), null, total, route.mapNotNull { coords[it.placeId] }).map { it.kind })
        assertTrue(RouteLine.kindsLabel(emptySet()).contains("ningún tipo"))
        assertEquals("⛽ Gasolinera 📷 Radar", RouteLine.kindsLabel(RouteLine.DEFAULT_KINDS))
        KoveRuntime.roadPoiCats.value = RouteLine.DEFAULT_KINDS
    }

    /** The pref string is the one `MainActivity` restores, and the door writes the joined set: the
     *  phone's tick and the painted Kove tick (`TftUiOps.poiCat`) land on the same key, so waking the
     *  phone shows the same rows ticked. */
    @Test
    fun `the_pref_key_is_the_one_the_app_restores`() {
        // `KEY_POI_CATS` is `"road_poi_cats"` in `MainActivity`; the value is the joined set, and the
        // app restores it as a set, so the round trip (join → split) is what has to be the same table.
        val next = RouteLine.DEFAULT_KINDS + "cafe"
        assertEquals(3, next.size)
        assertEquals(setOf("gas", "cafe", "radar"), next.joinToString(",").split(",").toSet())
        assertTrue("el valor guarda la fila tickada", next.joinToString(",").contains("cafe"))
        assertEquals(emptySet<String>(), (next - "cafe").joinToString(",").split(",").toSet() - setOf("radar", "gas"))
    }

    /** The line is **read-only**: the marks carry no key, and the phone-only Ajustes keys are the only
     *  keys the surface produces. The radar watch door stays `📷` of the layers panel ([CHIP_RADAR_LIST]
     *  is the census row of `📍`), one key, one ring. */
    @Test
    fun `the_rail_registers_no_key`() {
        val m = RouteLine.marks(route, coords, listOf(gas), listOf(radar), RouteLine.DEFAULT_KINDS, null, total, route.mapNotNull { coords[it.placeId] })
        m.forEach { mk ->
            assertTrue("la marca no es una clave: ${mk.icon}", mk.icon.none { it == '/' })
        }
        // la puerta del aviso de 1 Hz sigue siendo la teja `📷` de las capas: una clave, un anillo
        assertEquals("📷", RemoteUiKeys.LAYERS_RADAR_WATCH)
        assertEquals("Radar (lista)", RemoteUiKeys.CHIP_RADAR_LIST)
        assertEquals(RemoteUiKeys.CHIP_RADAR_LIST, RemoteUiKeys.catKey("Radar"))
    }
}
