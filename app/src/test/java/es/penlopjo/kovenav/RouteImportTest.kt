package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Todo T0.2: the stops of an imported file reach the SDK as **coordinates**.
 *
 * - The old `import:file:i` ids are not Places place ids: the SDK builder accepts any
 *   non-empty string (its validator only rejects null/empty), but the routing backend
 *   cannot resolve them and the guidance loses the imported stops. The fix gives every
 *   stop the `coord:lat,lng` key of a map pin: `destinationsOf` sends `placeId = null`
 *   and the `LatLng` of `coordPin()`.
 * - **A closed track (start = end) must not carry duplicate keys**: the ring rows and the
 *   `✕` key by place id, and `route - p` removes every equal stop. The import drops the
 *   point that repeats a previous coordinate; no suffix goes into the coord id, because
 *   `coordPin()` requires exactly `lat,lng`.
 * - The coord key is written with `Locale.US`: on a Spanish phone `"%.5f"` would write
 *   `coord:40,00000,-1,50000`, which `coordPin()` cannot split.
 */
class RouteImportTest {

    private fun pt(lat: Double, lon: Double, name: String) = GpxKml.Point(lat, lon, name)

    @Test fun routeOf_makes_coord_pins_with_the_name_in_primary() {
        val stops = GpxKml.routeOf("vuelta.gpx", listOf(pt(41.12345, -5.98765, "Potes"), pt(42.0, -3.0, "")))
        assertEquals(2, stops.size)
        assertEquals(GpxKml.coordId(41.12345, -5.98765), stops[0].placeId)
        assertEquals("Potes", stops[0].primary)
        assertTrue(stops[0].isManualPin())
        // The fallback name counts the kept stops, so the numbering does not skip.
        assertEquals("vuelta.gpx · 2", stops[1].primary)
    }

    @Test fun a_closed_track_has_no_duplicate_keys() {
        // inicio = fin: la parada de cierre repite coordenadas y sale; las claves son únicas.
        val pts = listOf(pt(42.0, -3.0, "Inicio"), pt(42.5, -3.2, "Puerto"), pt(42.0, -3.0, "Inicio"))
        val stops = GpxKml.routeOf("vuelta.gpx", pts)
        assertEquals(2, stops.size)
        assertEquals(2, stops.map { it.placeId }.distinct().size)
        assertEquals("Inicio", stops.first().primary)
        // ... y las dos paradas que quedan siguen siendo paradas de coord: sus coordenadas
        // viajan con el pin, no con una llamada a Places.
        stops.forEach { assertNotNull(it.coordPin()) }
    }

    @Test fun a_repeat_visit_in_the_middle_is_not_a_second_stop() {
        // Una vuelta con un punto repetido en medio (un ramal que vuelve al mismo sitio):
        // la segunda visita no es una parada nueva; la carretera pintada la conserva entera.
        val pts = listOf(pt(42.0, -3.0, "A"), pt(42.1, -3.1, "B"), pt(42.0, -3.0, "A"), pt(42.2, -3.2, "C"))
        val stops = GpxKml.routeOf("ramal.gpx", pts)
        assertEquals(listOf("A", "B", "C"), stops.map { it.primary })
        assertEquals(3, stops.map { it.placeId }.distinct().size)
    }

    @Test fun the_sdk_gets_coordinates_for_imported_stops() {
        // La puerta del SDK: una parada importada sale como `placeId = null` + `LatLng`.
        val stops = GpxKml.routeOf("x.gpx", listOf(pt(41.5, -5.5, "Potes")))
        val d = RouteOps.destinationsOf(stops).single()
        assertNull("el SDK no debe recibir un place id falso", d.placeId)
        assertEquals(41.5, d.latLng!!.latitude, 1e-9)
        assertEquals(-5.5, d.latLng!!.longitude, 1e-9)
        assertEquals("Potes", d.title)
    }

    @Test fun the_coord_key_does_not_break_on_a_spanish_locale() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            val id = GpxKml.coordId(40.0, -1.5)
            // La clave parte en dos trozos: con el locale del teléfono serian cuatro
            // (`40,00000` y `-1,50000`) y `coordPin()` daria null.
            assertEquals(2, id.removePrefix("coord:").split(",").size)
            assertEquals("coord:40.00000,-1.50000", id)
        } finally {
            Locale.setDefault(old)
        }
    }

    @Test fun saved_import_ids_migrate_to_coord_pins() {
        // Las rutas guardadas antes del arreglo llevan `import:fichero:i`; al cargar, la
        // entrada con coordenadas pasa a `coord:lat,lng` y sin coordenadas conserva su id.
        assertEquals("coord:41.50000,-5.50000", RouteStore.migratedId("import:x.gpx:3", 41.5, -5.5))
        assertEquals("import:x.gpx:3", RouteStore.migratedId("import:x.gpx:3", null, null))
        // Los ids de Places y los `coord:` de siempre no se tocan.
        assertEquals("ChIJCdca9ZuVbwARcedc6fEiHbQ", RouteStore.migratedId("ChIJCdca9ZuVbwARcedc6fEiHbQ", 41.0, -5.0))
        val pin = GpxKml.coordId(41.5, -5.5)
        assertEquals(pin, RouteStore.migratedId(pin, 41.5, -5.5))
    }

    @Test fun many_stops_warns_over_the_threshold_and_not_below() {
        assertNull(GpxKml.manyStopsLine(GpxKml.MANY_STOPS))
        assertNull(GpxKml.manyStopsLine(3))
        val line = GpxKml.manyStopsLine(GpxKml.MANY_STOPS + 1)
        assertNotNull(line)
        assertTrue(line!!.contains("${GpxKml.MANY_STOPS + 1} paradas"))
    }
}