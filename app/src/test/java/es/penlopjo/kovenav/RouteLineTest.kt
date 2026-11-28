package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.LineMark
import es.penlopjo.kovenav.core.LinePlaced
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Radar
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The **route line** of the left rail ([RouteLine]): the marks ahead, the fill, the lay, the labels.
 * The line is the surface the rider asked for: a rail that **fills** with the ride, with each POI
 * labelled by the km **ahead** of the rider. Everything asserted here is the pure rule the phone
 * canvas and the painted Kove panel draw, in the unit each of them measures: dp on the phone, px on
 * the panel.
 *
 * The road is a straight line of 2 stops: `A` at (40,0), `B` at (40.4,0), ~44,4 km. The marks sit
 * beside it, at the km the projection gives them.
 */
class RouteLineTest {

    private val a = Prediction("a", "Salida", "a")
    private val b = Prediction("b", "Meta", "b")
    private val c = Prediction("c", "Parada", "c")
    private val coords = mapOf(
        "a" to (40.0 to 0.0),
        "b" to (40.4 to 0.0),
        "c" to (40.2 to 0.0),
    )
    private val route2 = listOf(a, b)
    private val route3 = listOf(a, c, b)
    private val total2 = RouteRoad.lengthKm(route2.mapNotNull { coords[it.placeId] })
    private val total3 = RouteRoad.lengthKm(route3.mapNotNull { coords[it.placeId] })

    private fun gas(name: String, lat: Double, lng: Double) =
        RoadPoi(name, name, lat, lng, "gas", "⛽", 0.0, 100)

    /**
     * Un POI a `m` metros **de la carretera**: la carretera del test corre de norte a sur por el
     * meridiano 0, así que la distancia **perpendicular** a la poligonal es la **longitud**, y un grado de
     * longitud en latitud 40 mide `111,19 km · cos(40º)` = 85,2 km. Poner el offset en la latitud dejaría al
     * POI **encima** de la poligonal (`off = 0`), y la cota de A32 no se podría medir: el `off` que corta la
     * línea es la perpendicular de `RoadPois.project`.
     */
    private fun offRoad(lat: Double, meters: Double): Pair<Double, Double> =
        lat to meters / (111190.0 * Math.cos(Math.toRadians(40.0)))

    private fun gasAt(name: String, lat: Double, meters: Double): RoadPoi {
        val p = offRoad(lat, meters)
        return gas(name, p.first, p.second)
    }

    /** Un POI de otro tipo, a `m` metros de la carretera. */
    private fun poiAt(name: String, kind: String, icon: String, lat: Double, meters: Double): RoadPoi {
        val p = offRoad(lat, meters)
        return RoadPoi(name, name, p.first, p.second, kind, icon, 0.0, 100)
    }

    @Test
    fun `stops_and_the_flag_are_painted_with_no_kind_ticked`() {
        val m = RouteLine.marks(route3, coords, emptyList(), emptyList(), emptySet(), null, total3, route3.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "wp", "dest"), m.map { it.kind })
        assertEquals("●", m[0].icon)
        assertEquals("🏁", m[2].icon)
        // with no rider km, the rail labels what is ahead from the start: the destination is the
        // whole road, not `0 m` at the tail
        assertEquals(total3, m[2].kmAhead, 1e-6)
        assertEquals("🏁 ${"%.1f".format(total3)} km Meta", "${m[2].icon} ${RouteLine.aheadLabel(m[2].kmAhead)} ${m[2].label}")
    }

    /** The kinds the rider ticks in Ajustes are the only POIs the rail paints: a `☕` row of the
     *  corridor is not painted while `cafe` is off, and it is painted the second the row is ticked. Las dos
     *  están a ~120 m de la carretera, **dentro** de la cota de la línea (A32), así que lo que se prueba aquí
     *  es el tick, no la cota. */
    @Test
    fun `a_poi_is_painted_only_if_its_kind_is_ticked`() {
        val pois = listOf(gasAt("Reppsa", 40.10, 120.0), poiAt("Café", "cafe", "☕", 40.20, 120.0))
        val off = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "gas", "dest"), off.map { it.kind })
        val on = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas", "cafe"), null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "gas", "cafe", "dest"), on.map { it.kind })
    }

    /** The label the rider reads is **what is ahead**, not `total - kmAlong`: with no rider km, the
     *  gas at km 11,1 of a 44,4 km road is 11,1 km ahead (the label is rounded to one decimal, the unit
     *  the rider reads), and that is what the rail prints. */
    @Test
    fun `the_label_is_what_is_ahead_of_the_rider`() {
        val m = RouteLine.marks(route2, coords, listOf(gas("Reppsa", 40.1, 0.0)), emptyList(), setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        val g = m.first { it.kind == "gas" }
        assertEquals(11.1, g.kmAlong, 0.25)
        assertEquals(g.kmAlong, g.kmAhead, 1e-6)
        assertEquals("11,1 km", RouteLine.aheadLabel(g.kmAhead))
    }

    /** **La cota es lo que se ve desde el manillar** (A32, medido en campo el 2026-11-27: `hay POIs que se
     *  muestran en la línea de navegación, pero luego no están en la vía real`). Con la cota vieja de **1,0 km**,
     *  una gasolinera de la carretera paralela se pintaba en el km **proyectado** sobre el raíl, y el rider leía
     *  `⛽ 3,2 km` de una estación a la que nunca llega desde esta carretera. La banda es la anchura de la vista
     *  desde el sillín (**100-200 m**): una gasolinera a ~122 m entra, una a ~300 m de la carretera paralela no,
     *  y una a ~1,9 km tampoco. El corte es la proyección **fresca** sobre la carretera, nunca el `distRiderM` de
     *  la búsqueda. */
    @Test
    fun `a_poi_off_the_asphalt_is_not_painted`() {
        val road = listOf(40.0 to 0.0, 40.4 to 0.0)
        val near = gasAt("Junto a la carretera", 40.1, 122.0)      // ~122 m: se ve desde el manillar
        val parallel = gasAt("De la carretera paralela", 40.1, 300.0)  // ~300 m: el caso del rider
        val grass = gasAt("De camino de hierba", 40.1, 1900.0)      // ~1,9 km
        val m = RouteLine.marks(route2, coords, listOf(near, parallel, grass), emptyList(), setOf("gas"),
            null, total2, road)
        assertEquals("la gasolinera de la carretera paralela no pinta en el raíl", listOf("wp", "gas", "dest"), m.map { it.kind })
        assertEquals("Junto a la carretera", m[1].label)
        val offNear = RoadPois.project(road, near.lat, near.lng).second
        val offParallel = RoadPois.project(road, parallel.lat, parallel.lng).second
        val offGrass = RoadPois.project(road, grass.lat, grass.lng).second
        assertTrue("la de la vera está a $offNear km: entra", offNear <= RouteLine.MAX_OFF_KM)
        assertTrue("la de la carretera paralela está a $offParallel km: no entra", offParallel > RouteLine.MAX_OFF_KM)
        assertTrue("la del camino está a $offGrass km: no entra", offGrass > RouteLine.MAX_OFF_KM)
    }

    /** **La banda la puso el rider, y vive en `core`** (A32, norma dura 3): la cota de la línea está dentro de
     *  la banda de lo que se ve desde el manillar (100-200 m), y es **más estrecha** que la del corredor de
     *  `RoadPois` (1,0 km), que es la lista de paradas que el rider puede insertar. Los dos cortes no se
     *  igualan: con la cota del raíl en el corredor, la fila de chips pierde la parada que el rider sí elige. */
    @Test
    fun `the_poi_cut_is_the_band_the_rider_set`() {
        val cut = RouteLine.cutMeters()
        assertTrue("la cota tiene que estar en la banda del rider (100-200 m), era $cut m", cut in 100..200)
        assertTrue("la cota de la línea es más estrecha que la del corredor de paradas (1000 m), era $cut m",
            cut < 1000)
        assertEquals(50.0, RouteLine.RADAR_MAX_OFF_KM * 1000, 1.0)
    }

    /** **Las palabras que el campo mide** (A32, norma dura 5: una puerta sin log no se puede comprobar en
     *  campo). El log de la línea de **las dos superficies** escribe la cota, cuántos POI tickados entran,
     *  **la más lejos que entra** y **la más cerca que se queda fuera**: esas dos distancias son las que fijan
     *  la banda sobre el manillar, y el raíl las escribe igual en el teléfono y en la Kove. */
    @Test
    fun `the_cut_words_measure_the_band_in_the_field`() {
        val road = listOf(40.0 to 0.0, 40.4 to 0.0)
        val pois = listOf(
            gasAt("Vera", 40.1, 122.0),                              // ~122 m: entra
            gasAt("Paralela", 40.1, 300.0),                          // ~300 m: fuera
            poiAt("Café de la vera", "cafe", "☕", 40.2, 56.0),
            poiAt("Café del polígono", "cafe", "☕", 40.2, 445.0),
        )
        val words = RouteLine.cutWords(pois, road, setOf("gas", "cafe"))
        assertTrue("el log dice la cota en metros: $words", words.contains("cota 150 m"))
        assertTrue("el log dice cuántas entran: $words", words.contains("2/4 dentro"))
        assertTrue("el log dice cuántas se quedan fuera: $words", words.contains("2 fuera"))
        val farIn = Regex("la más lejos (\\d+) m").find(words)!!.groupValues[1].toInt()
        val nearOut = Regex("la más cerca (\\d+) m").find(words)!!.groupValues[1].toInt()
        assertTrue("la más lejos que entra cae en la banda: $farIn m", farIn in 100..150)
        assertTrue("la más cerca que se queda fuera pasa de la banda: $nearOut m", nearOut > 150)
        // solo cuenta el tipo tickado: con `gas` sola, el café no entra en la medida
        val onlyGas = RouteLine.cutWords(pois, road, setOf("gas"))
        assertTrue("solo el tipo tickado se mide: $onlyGas", onlyGas.contains("1/2 dentro"))
        // sin carretera medida no hay cota que aplicar, y sin tipos tickados tampoco
        assertTrue(RouteLine.cutWords(pois, listOf(40.0 to 0.0), setOf("gas")).contains("sin carretera"))
        assertTrue(RouteLine.cutWords(pois, road, emptySet()).contains("ningún tipo"))
        // **el tipo tickado y el corredor no son la misma cosa** (medido en el teléfono el 2026-11-28: la
        // línea pintada decía `☕ Café 📷 Radar` y `ningún tipo tickado` en la misma línea, con el corredor
        // de `⛽` lleno): la línea tiene que decir la causa, no la conclusión
        val cafeOnly = RouteLine.cutWords(listOf(gasAt("Vera", 40.1, 122.0)), road, setOf("cafe"))
        assertTrue("el log dice que el corredor no tiene el tipo tickado: $cafeOnly",
            cafeOnly.contains("el corredor no tiene POI de los tipos tickados"))
        assertTrue("y dice cuántos POI hay en el corredor: $cafeOnly", cafeOnly.contains("1 en el corredor"))
        // y el raíl pinta exactamente las que la cota dejó dentro
        val marks = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas", "cafe"), null, total2, road)
        assertEquals(listOf("wp", "gas", "cafe", "dest"), marks.map { it.kind })
    }

    /** The rider only reads what is **ahead**: at km 20, the stop at km 11 and the gas at km 4 are
     *  behind, and the rail fills at the ratio the ride is at. */
    @Test
    fun `what_is_behind_the_rider_is_not_painted`() {
        val pois = listOf(gas("Atrás", 40.05, 0.0), gas("Por delante", 40.3, 0.0))
        val m = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas"), 20.0, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("gas", "dest"), m.map { it.kind })
        assertEquals("Por delante", m[0].label)
        assertEquals(0.45f, RouteLine.fillFrac(20.0, total2), 0.01f)
        assertEquals(0f, RouteLine.fillFrac(null, total2), 0.0f)
        assertEquals(1f, RouteLine.fillFrac(total2, total2), 0.0f)
    }

    /** A camera looking the other way is not a risk on this ride, and marking it trains the rider to
     *  ignore the marks. The radar mark is painted only with the `radar` row ticked, and its label is
     *  the speed limit the census has for it. */
    @Test
    fun `only_the_cameras_that_face_the_rider_are_painted`() {
        val facing = RadarOnRoute(Radar(1, 40.3, 0.0, 50, 0, ""), 33.3, 0.05, true)
        val away = RadarOnRoute(Radar(2, 40.31, 0.0, 80, 180, ""), 34.0, 0.05, false)
        val radars = listOf(facing, away)
        val m = RouteLine.marks(route2, coords, emptyList(), radars, setOf("radar"), null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "radar", "dest"), m.map { it.kind })
        assertEquals("50", m[1].label)
        assertEquals("📷", m[1].icon)
        assertEquals(0.05, RouteLine.RADAR_MAX_OFF_KM, 1e-9)
        val noKind = RouteLine.marks(route2, coords, emptyList(), radars, setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "dest"), noKind.map { it.kind })
    }

    /** A speed camera is a roadside object, not a broad POI. A facing camera 50 m off the
     *  asphalt is painted; a facing camera 80 m off belongs to a parallel road and is not a
     *  mark the rider should see beside the route. */
    @Test
    fun `the_radar_mark_is_cut_at_50m`() {
        val near = RadarOnRoute(Radar(1, 40.3, 0.0, 50, 90, ""), 33.3, 0.04, true)
        val far = RadarOnRoute(Radar(2, 40.31, 0.0, 80, 90, ""), 34.0, 0.08, true)
        val onlyFar = RouteLine.marks(route2, coords, emptyList(), listOf(far), setOf("radar"),
            null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "dest"), onlyFar.map { it.kind })
        val nearAndFar = RouteLine.marks(route2, coords, emptyList(), listOf(near, far), setOf("radar"),
            null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(listOf("wp", "radar", "dest"), nearAndFar.map { it.kind })
        assertEquals(50, near.radar.limitKmh)
        assertEquals("50", nearAndFar[1].label)
        assertEquals(0.05, RouteLine.RADAR_MAX_OFF_KM, 1e-9)
        // el corte de 50 m es la regla del censo: la carta de la línea no pinta resumen de POIs, así que
        // lo que se comprueba es que el radar del lado (80 m) no entra en el raíl (`onlyFar`)
    }

    /** A 400 km ride does not paint a rail of dots: the rail takes the **nearest** marks ahead, so
     *  the dots the rider is going to pass are the dots painted. */
    @Test
    fun `the_phone_caps_the_nearest_marks`() {
        val pois = (1..12).map { gas("g$it", 40.01 + it * 0.03, 0.0) }
        val m = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        assertEquals(RouteLine.MAX_MARKS, m.size)
        assertEquals(m.sortedBy { it.kmAlong }.take(RouteLine.MAX_MARKS), m)
        assertEquals(RouteLine.MAX_PANEL_MARKS, RouteLine.MAX_PANEL_MARKS)
        assertTrue("el panel pinta menos filas que el móvil: el panel no tiene scroll",
            RouteLine.MAX_PANEL_MARKS < RouteLine.MAX_MARKS)
    }

    /** The lay is **the scale**: a mark keeps the slot its own km gives it, and two marks that want the
     *  same row are not pushed (the pushed label sat at the km of another mark, which is the scale the
     *  rider measured broken). The nearer mark of the same kind takes the row, the other is **dropped**,
     *  and it keeps living in the map pin. */
    @Test
    fun `the_lay_keeps_the_true_slot_and_drops_the_mark_that_overlaps`() {
        val m = RouteLine.marks(route2, coords, listOf(gas("A", 40.20, 0.0), gas("B", 40.21, 0.0)), emptyList(), setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        val pois = m.filter { it.kind == "gas" }
        assertEquals(2, pois.size)
        val placed = RouteLine.lay(pois, total2, 300, 26)
        assertEquals("una de las dos coge la fila: la más cercana al rider", 1, placed.size)
        assertEquals("A", placed[0].mark.label)
        val want = 300 - 26 - ((placed[0].mark.kmAlong / total2) * (300 - 26)).toInt()
        assertTrue("la fila es el slot de su km, medido desde abajo: y=${placed[0].y} want=$want",
            placed[0].y in want - 1..want + 1)
        val dropped = RouteLine.dropped(pois, placed)
        assertEquals(1, dropped.size)
        assertEquals("B", dropped.first().label)
    }

    /** The rider's case (2026-11-23): a gas station at km 10 and a radar at km 11 want the same row on
     *  the rail. Each sits at the slot its own km gives, and the row goes to the **priority**: `🏁`, the
     *  waypoints, then the radar, then the corridor POIs. The warning beats the comfort, and the gas
     *  station is not painted on the rail; its pin is on the map. */
    @Test
    fun `the_radar_takes_the_row_the_gas_station_at_11_km_wants`() {
        val marks = RouteLine.marks(route2, coords,
            listOf(gas("Gas km 10", 40.09, 0.0)),
            listOf(RadarOnRoute(Radar(1, 40.099, 0.0, 50, 0, ""), 11.0, 0.01, true)),
            setOf("gas", "radar"), null, total2, route2.mapNotNull { coords[it.placeId] })
        val placed = RouteLine.lay(marks, total2, 182, 26)
        // sorted by row: `🏁` arriba (y = 0), el radar en su km, la `●` del km 0 en la fila de abajo
        assertEquals(listOf("dest", "radar", "wp"), placed.map { it.mark.kind })
        // each placed mark is at its own slot: the radar is painted at its km, not pushed
        val radar = placed.first { it.mark.kind == "radar" }
        val want = 182 - 26 - ((radar.mark.kmAlong / total2) * (182 - 26)).toInt()
        assertTrue("el radar pinta en su km: y=${radar.y} want=$want", radar.y in want - 1..want + 1)
        val dropped = RouteLine.dropped(marks, placed)
        assertEquals(1, dropped.size)
        assertEquals("gas", dropped.first().kind)
        // lo que el raíl esconde **no se pinta debajo del raíl** (la carta no tiene resumen de POIs), así
        // que la prueba lo que comprueba es que la marca caída sigue existiendo en el censo
        assertEquals("Gas km 10", dropped.first().label)
    }

    /** The priority order (see [RouteLine.rankOf]): `🏁` first, the waypoints, the radar, the corridor. The
     *  rail **opens** with the destination at the top row (`y = 0`), whatever the corridor wants, because
     *  the rail runs bottom-to-top. */
    @Test
    fun `the_flag_opens_the_rail_at_the_top_and_the_corridor_is_dropped`() {
        // 5 gas stations packed in the last 5 km of the road: all of them want the top row
        val packed = (0 until 5).map { gas("g$it", 40.0 + (40.0 + it) / 111.19, 0.0) }
        val marks = RouteLine.marks(route2, coords, packed, emptyList(), setOf("gas"), null, total2,
            route2.mapNotNull { coords[it.placeId] })
        assertEquals(7, marks.size) // 1 ● + 5 ⛽ + 1 🏁
        val placed = RouteLine.lay(marks, total2, 182, 26)
        assertEquals(RouteLine.DEST, placed.first().mark.kind)
        assertEquals(0, placed.first().y) // la `🏁` abre el raíl por arriba
        assertEquals(5, RouteLine.dropped(marks, placed).size)
    }

    /** **La dirección del raíl** (la petición del rider del 2026-11-23): la línea corre **de abajo hacia
     *  arriba**, no al revés. El km 0 es la fila de abajo (`railH - rowH`), la meta es la fila de arriba
     *  (`y = 0`), y el relleno crece desde el borde de abajo, así que el disco del rider sube con la ruta
     *  y la carretera queda **por encima** del pulgar, no por debajo. */
    @Test
    fun `the_rail_runs_bottom_to_top`() {
        assertEquals("la meta abre el raíl por arriba", 0, RouteLine.slotOf(total2, total2, 182, 26))
        assertEquals("el km 0 es la fila de abajo", 156, RouteLine.slotOf(0.0, total2, 182, 26))
        assertEquals("la mitad de la carretera es la mitad del raíl", 78, RouteLine.slotOf(total2 / 2, total2, 182, 26))
        // la misma fracción de relleno: la pantalla pinta el relleno desde abajo, el disco en la cabeza
        assertEquals(0.5f, RouteLine.fillFrac(total2 / 2, total2), 0.01f)
    }

    /** The rail is not a scroll: a mark whose row does not fit is **dropped**, in the unit each screen
     *  measures. On the Kove panel (the rail is shorter) the tail of the corridor does not reach the
     *  screen, so it is not painted: the rider reads the near marks, and the caption counts the hidden. */
    @Test
    fun `the_labels_that_do_not_fit_the_rail_are_dropped`() {
        val m = RouteLine.marks(route2, coords, (1..9).map { gas("g$it", 40.02 + it * 0.04, 0.0) }, emptyList(), setOf("gas"), null, total2, route2.mapNotNull { coords[it.placeId] })
        val tight = RouteLine.lay(m, total2, 120, 26)
        // Every painted row sits at the slot of its own km **measured from the bottom** (nothing is
        // pushed), and no two rows cross.
        tight.forEach { p ->
            val want = 120 - 26 - ((p.mark.kmAlong / total2) * (120 - 26)).toInt()
            assertEquals("la fila pinta en el km que le toca, medida desde abajo", want, p.y)
        }
        // `tight[0]` es la fila de arriba (la más lejana), `tight.last()` la fila más cerca del rider
        for (i in tight.indices.drop(1)) {
            assertTrue("dos filas no se solapan", tight[i - 1].y + 26 <= tight[i].y)
        }
        assertTrue("ninguna fila sale del rail", tight.last().y + 26 <= 120)
        // The cap of the phone (`MAX_MARKS`) keeps the marks nearest ahead, so the flag is not in this
        // census; the rail drops the corridor that overlaps the rows it kept, and says it.
        assertTrue("la cola del corredor no cabe: se cae y se dice", RouteLine.dropped(m, tight).isNotEmpty())
        // the two surfaces run the same function: the phone row is dp, the panel row is px
        val phone = RouteLine.lay(m, total2, 400, 26)
        assertTrue("el móvil pinta mas filas que el rail estrecho", phone.size > tight.size)
        assertEquals(emptyList<LinePlaced>(), RouteLine.lay(m, total2, 0, 26))
    }

    /** The Ajustes words: the kinds ticked, in the words the rider reads. The line card paints **no POI
     *  summary** under the rail (the rider took it out on 2026-11-23), so the counts are not the line's
     *  words: the rail rows are. */
    @Test
    fun `the_kinds_are_the_words_the_rider_reads`() {
        assertEquals("⛽ Gasolinera 📷 Radar", RouteLine.kindsLabel(setOf("gas", "radar")))
        assertTrue(RouteLine.kindsLabel(emptySet()).contains("ningún tipo"))
        assertEquals(RouteLine.DEFAULT_KINDS, setOf("radar", "gas"))
    }

    /** The line is **read-only**: the marks are the picture, not a key. The mark model carries no key
     *  and the glyph of a kind comes from the shared category table, the same `RoadPois.CATS` the
     *  phone chips and the painted Kove chips use. */
    @Test
    fun `the_glyph_of_a_kind_is_the_shared_category_table`() {
        assertEquals("⛽", RouteLine.iconOf("gas"))
        assertEquals("📷", RouteLine.iconOf("radar"))
        assertEquals("🔧", RouteLine.iconOf("taller"))
        assertEquals("🏁", RouteLine.iconOf(RouteLine.DEST))
        assertEquals("●", RouteLine.iconOf(RouteLine.WP))
        // el radar no tiene tipo de Places: el censo de RadarStore contesta la carretera, no la
        // búsqueda, y la fila de Ajustes se ticka con `type = null`
        assertEquals(null, RoadPois.CATS.first { it.key == "radar" }.type)
    }

    @Test
    fun `no_route_no_line`() {
        assertEquals(emptyList<LineMark>(), RouteLine.marks(emptyList(), coords, emptyList(), emptyList(), setOf("gas"), null, 0.0, route2.mapNotNull { coords[it.placeId] }))
        assertEquals(emptyList<LineMark>(), RouteLine.marks(route2, coords, emptyList(), emptyList(), setOf("gas"), null, 0.0, route2.mapNotNull { coords[it.placeId] }))
    }

    @Test
    fun `the_sdk_wins_the_progress_when_guiding`() {
        val pts = listOf(0.0 to 0.0, 1.0 to 0.0)
        val pair = RouteLine.progress(pts, true, 36000, 12000, 0.0, 0.0)
        assertEquals(36.0, pair.second, 0.001)
        assertEquals(24.0, pair.first!!, 0.001)
        assertEquals(0.6666f, RouteLine.fillFrac(pair.first, pair.second), 0.01f)
    }

    @Test
    fun `planning_progress_is_the_straight_line_of_the_stops`() {
        val pts = listOf(0.0 to 0.0, 1.0 to 0.0)
        val d = RoadPois.cumulative(pts).last()
        val pair = RouteLine.progress(pts, false, -1, -1, 0.0, 0.0)
        assertEquals(d, pair.second, 0.001)
        assertEquals(0.0, pair.first!!, 0.001)
        val none = RouteLine.progress(pts, false, -1, -1, null, null)
        assertEquals(d, none.second, 0.001)
        assertEquals(null, none.first)
    }

    @Test
    fun `one_stop_card_paints_the_flag_at_the_end_of_the_rail`() {
        val r2 = Prediction("b", "Meta", "b")
        val pair = RouteLine.progress(listOf(40.4 to 0.0), true, 12000, 5000, 40.0, 0.0)
        assertEquals(12.0, pair.second, 0.001)
        assertEquals(7.0, pair.first!!, 0.001)
        val marks = RouteLine.marks(listOf(r2), mapOf("b" to (40.4 to 0.0)),
            listOf(RoadPoi("p", "Gas station near me", 40.2, 0.0, "gas", "⛽", 0.0, 100)),
            emptyList(), setOf("gas"), pair.first, pair.second, listOf(40.4 to 0.0))
        // la carta de una parada no tiene poligonal de paradas: el POI no se pinta, sólo la meta
        assertEquals(listOf(RouteLine.DEST), marks.map { it.kind })
        assertEquals(12.0, marks.first().kmAlong, 0.001)
        val placed = RouteLine.lay(marks, pair.second, 130, 26)
        assertEquals(0, placed.first().y) // el raíl corre de abajo hacia arriba: la meta abre por arriba
    }

    @Test
    fun `the_marks_land_at_the_same_fraction_when_the_total_is_the_sdk_road`() {
        val r1 = Prediction("a", "Salida", "a")
        val r2 = Prediction("b", "Meta", "b")
        val pts = listOf(0.0 to 0.0, 1.0 to 0.0)
        val straight = RoadPois.cumulative(pts).last()
        val sdkTotal = straight * 2.0
        val c = mapOf("a" to (0.0 to 0.0), "b" to (1.0 to 0.0))
        val poi = RoadPoi("p", "Gas station near me", 0.5, 0.0, "gas", "⛽", 0.0, 500)
        val marks = RouteLine.marks(listOf(r1, r2), c, listOf(poi), emptyList(),
            setOf("gas"), null, sdkTotal, pts)
        val placed = RouteLine.lay(marks, sdkTotal, 130, 26)
        val gas = placed.first { it.mark.kind == "gas" }
        assertEquals(104 - 52, gas.y) // la mitad de la carretera del SDK, medida desde abajo
        assertEquals(sdkTotal / 2.0, gas.mark.kmAlong, 0.01)
    }

    /** el Tbt del SDK es viejo cuando la guía está parada: poner `Seguir` no puede poner el disco del
     *  rider en la meta. Con `guiding = false`, el Tbt no manda, y el par sale de la carretera. */
    @Test
    fun `the_stale_tbt_does_not_move_the_rider_when_the_guide_is_stopped`() {
        val stops = listOf(40.0 to 0.0, 40.45 to 0.0)
        val pair = RouteLine.progress(stops, guiding = false, 35600, 0, 40.0, 0.0)
        assertEquals(50.0, pair.second, 0.1)
        assertEquals(0.0, pair.first ?: -1.0, 0.1)
        // con la guía puesta, el road km del SDK es el par: 35,6 km de ruta, 24,0 km hechos
        val guiding = RouteLine.progress(stops, guiding = true, 35600, 11600, 40.0, 0.0)
        assertEquals(35.6, guiding.second, 0.1)
        assertEquals(24.0, guiding.first ?: -1.0, 0.1)
    }

    /** la carretera del SDK (`routeEnvelope`) es la que da el corredor con **una sola parada**: el
     *  gas del camino y la meta caen en la poligonal que el SDK dibujó, y la línea pinta. */
    @Test
    fun `the_envelope_road_of_the_sdk_paints_the_marks_of_a_one_stop_card`() {
        val env = listOf(40.0 to 0.0, 40.225 to 0.0, 40.45 to 0.0)
        val dest = Prediction("d", "Traspinedo", "d")
        val coords = mapOf("d" to (40.45 to 0.0))
        val gas = RoadPoi("g", "Gas", 40.225, 0.0, "gas", "⛽", 22.5, 300)
        val marks = RouteLine.marks(listOf(dest), coords, listOf(gas), emptyList(),
            setOf("gas"), 0.0, 35.6, env)
        assertEquals(listOf("gas", "dest"), marks.map { it.kind })
        assertEquals(17.8, marks.first().kmAhead, 0.1)
        val placed = RouteLine.lay(marks, 35.6, 182, 26)
        assertEquals(0, placed.first().y) // la `🏁` abre el raíl por arriba
        assertTrue("el gas cae en la mitad del raíl", placed.last().y in 40..100)
    }

    /** la carretera es la del SDK cuando la poligonal existe, y la recta de las paradas cuando no:
     *  un punto no es carretera. */
    @Test
    fun `the_road_of_the_sdk_wins_the_projection_and_a_point_is_not_a_road`() {
        val env = listOf(com.google.android.gms.maps.model.LatLng(40.0, 0.0),
            com.google.android.gms.maps.model.LatLng(40.3, 0.0))
        val road = RouteRoad.of(listOf(40.0 to 0.0, 40.45 to 0.0), env)
        assertEquals(33.3, RouteRoad.lengthKm(road), 0.1)
        val one = RouteRoad.of(listOf(40.0 to 0.0, 40.45 to 0.0), emptyList())
        assertEquals(50.0, RouteRoad.lengthKm(one), 0.1)
        assertEquals(0.0, RouteRoad.lengthKm(listOf(40.0 to 0.0)), 0.1)
    }

    /** **Las dos puntas del raíl no se cortan** (medido en campo el 2026-11-27: `en la línea de progreso
     *  no se ve ni la salida ni la llegada, parece que se sale de los bordes`). El `take(MAX_MARKS)` puro
     *  cortaba por km, y la llegada (`km = totalKm`) era la primera en caer. Con 10 gasolineras, el raíl
     *  tiene que conservar la salida y la llegada, y `lay` pone la llegada en la fila de arriba y la salida
     *  en la de abajo. */
    @Test
    fun `the cap keeps the two ends of the rail`() {
        val road = route2.mapNotNull { coords[it.placeId] }
        val pois = (1..10).map { gas("G$it", 40.0 + it * 0.036, 0.0) }
        val plan = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas"), null, total2, road)
        assertTrue(plan.size <= RouteLine.MAX_MARKS)
        assertEquals("wp", plan.first().kind)
        assertEquals("dest", plan.last().kind)
        // El raíl coloca la salida en la fila de abajo y la llegada en la de arriba: ninguna sale del borde.
        val placed = RouteLine.lay(plan, total2, 640, 64)
        assertTrue(placed.any { it.mark.kind == "dest" && it.y == 0 })
        assertTrue(placed.any { it.mark.kind == "wp" && it.y == 640 - 64 })
        // Guiando, la salida queda **detrás** del rider (así es), y la llegada sigue en el raíl.
        val guide = RouteLine.marks(route2, coords, pois, emptyList(), setOf("gas"), 5.0, total2, road)
        assertEquals("dest", guide.last().kind)
        assertTrue(guide.none { it.kmAlong <= 5.0 })
    }

    /** **La salida es el borde de abajo del raíl** (A33, la A que el rider eligió el 2026-11-27: al guiar la
     *  salida está detrás, y la línea de progreso se quedaba sin su borde de abajo). La salida no es una marca
     *  de delante: es el origen del raíl, con el km **andado**, y la fila de abajo está reservada para ella. */
    @Test
    fun `the start owns the bottom row while guiding`() {
        val road = route2.mapNotNull { coords[it.placeId] }
        val origin = RouteLine.origin(5.0, total2)!!
        val marks = RouteLine.marks(route2, coords, emptyList(), emptyList(), emptySet(), 5.0, total2, road)
        val placed = RouteLine.lay(marks, total2, 640, 64, origin)
        val o = placed.first { it.mark.kind == RouteLine.START }
        assertEquals(640 - 64, o.y)
        assertEquals("● 5,0 km andados", RouteLine.tag(o.mark))
        // En planificación la salida ya es la primera marca `●` en km 0, y no hay origen aparte.
        assertTrue(RouteLine.origin(null, total2) == null)
        val plan = RouteLine.marks(route2, coords, emptyList(), emptyList(), emptySet(), null, total2, road)
        assertEquals("wp", plan.first().kind)
        assertEquals(0.0, plan.first().kmAlong, 1e-6)
    }

    /** **La barra del raíl va del centro de la salida al centro de la llegada, ni antes ni después** (la
     *  petición del rider del 2026-11-27). El llenado arranca en el centro de la salida: a km 0 la flecha está
     *  en ese centro, y a `km = totalKm` está en el centro de la llegada. Pintar la barra de `0` a `railH` la
     *  hacía salir por encima de la `🏁` y por debajo de la salida. */
    @Test
    fun `the bar runs from the centre of the start to the centre of the arrival`() {
        val railH = 640
        val rowH = 64
        assertEquals(32f, RouteLine.barTop(railH, rowH), 0.5f)
        assertEquals(608f, RouteLine.barBottom(railH, rowH), 0.5f)
        assertEquals(608f, RouteLine.fillHead(0.0, total2, railH, rowH), 0.5f)
        assertEquals(32f, RouteLine.fillHead(total2, total2, railH, rowH), 0.5f)
        // El centro de la fila de la salida (`y = railH - rowH`) y el de la de la llegada (`y = 0`) son los
        // bordes: la barra no toca `0` ni `railH`.
        assertTrue(RouteLine.barTop(railH, rowH) > 0f)
        assertTrue(RouteLine.barBottom(railH, rowH) < railH.toFloat())
        // A mitad de carretera, la cabeza del llenado está a mitad de la barra.
        val mid = total2 / 2.0
        assertEquals((608f + 32f) / 2f, RouteLine.fillHead(mid, total2, railH, rowH), 1f)
    }
}
