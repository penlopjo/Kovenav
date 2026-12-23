package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GpxKml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * The GPX round trip: [GpxKml.buildGpx] writes, [GpxKml.parseKoveNavGpx] reads, both
 * pure so the JVM test walks the same code the app does (`XmlPullParser` needs Android).
 *
 * - **A KoveNav export carries the same points twice** (`wpt` + `trkpt`, because some
 *   apps only read tracks): re-importing the file with the generic reader doubles every
 *   stop. The KoveNav reader takes only the `wpt`, so importing an export returns the
 *   route exactly as it was saved (Todo T0.1).
 * - **Names survive escaping**: a stop named `Bar & Co <sur>` must come back word for
 *   word, or the route card shows `Bar &amp; Co`.
 */
class GpxKmlTest {

    private val date = GregorianCalendar(2026, Calendar.DECEMBER, 22, 10, 30, 0).time

    private fun point(lat: Double, lon: Double, name: String) = GpxKml.Point(lat, lon, name)

    private fun nearly(a: Double, b: Double, eps: Double = 1e-9) = kotlin.math.abs(a - b) < eps

    private fun assertSameStops(want: List<GpxKml.Point>, got: List<GpxKml.Point>) {
        assertEquals(want.size, got.size)
        want.forEachIndexed { i, w ->
            val g = got[i]
            assertTrue("punto $i lat: ${g.lat} != ${w.lat}", nearly(g.lat, w.lat))
            assertTrue("punto $i lon: ${g.lon} != ${w.lon}", nearly(g.lon, w.lon))
            assertEquals("punto $i nombre", w.name, g.name)
            assertEquals("punto $i altitud", w.ele, g.ele)
        }
    }

    @Test fun build_then_parse_returns_the_same_stops_once() {
        val pts = listOf(
            point(41.12345, -5.98765, "Potes"),
            point(42.54321, -3.12345, "Espama"),
            point(43.0, -2.0, ""),
        )
        val text = GpxKml.buildGpx(pts, date)
        // The export keeps the track for apps that only read it: the same points as trkpt.
        assertTrue(text.contains("<trkpt"))
        // ... and the KoveNav reader ignores them: three stops in, three stops out.
        assertSameStops(pts, GpxKml.parseKoveNavGpx(text, "kovenav-test.gpx"))
    }

    @Test fun kove_nav_gpx_is_recognised_by_its_creator() {
        val text = GpxKml.buildGpx(listOf(point(41.0, -5.0, "A")), date)
        assertTrue(GpxKml.isKoveNavGpx(text))
        val generic = text.replace("creator=\"KoveNav\"", "creator=\"OtherApp\"")
        assertFalse(GpxKml.isKoveNavGpx(generic))
        assertFalse(GpxKml.isKoveNavGpx("<kml><Placemark/></kml>"))
    }

    @Test fun names_with_xml_characters_survive_the_round_trip() {
        val pts = listOf(point(41.0, -5.0, "Bar & Co <sur> \"puente\" 'arco'"))
        assertSameStops(pts, GpxKml.parseKoveNavGpx(GpxKml.buildGpx(pts, date), "x.gpx"))
    }

    @Test fun attribute_order_does_not_matter() {
        val text =
            """<gpx version="1.1" creator="KoveNav"><wpt lon="-5.0" lat="41.0"><name>Potes</name></wpt></gpx>"""
        assertSameStops(listOf(point(41.0, -5.0, "Potes")), GpxKml.parseKoveNavGpx(text, "orden.gpx"))
    }

    @Test fun a_file_without_wpt_reads_empty() {
        val text =
            """<?xml version="1.0"?><gpx version="1.1" creator="KoveNav"><trk><trkseg><trkpt lat="41.0" lon="-5.0"/></trkseg></trk></gpx>"""
        assertTrue(GpxKml.parseKoveNavGpx(text, "vacio.gpx").isEmpty())
    }

    /** Todo T1.1: la puerta de compartido (`ShareImportActivity`) pinta «no se pudo abrir»
     *  cuando el fichero no tiene puntos; el parser lo responde vacío y logueado, nunca
     *  lanza: XML roto, texto que no es fichero alguno y fichero vacío. */
    @Test fun invalid_file_content_reads_empty_instead_of_throwing() {
        assertTrue(GpxKml.parse("<gpx><wpt lat='41", "roto.gpx").isEmpty())
        assertTrue(GpxKml.parse("hola que tal, esto no es un fichero", "basura.gpx").isEmpty())
        assertTrue(GpxKml.parse("   ", "vacio.gpx").isEmpty())
    }

    /** Todo T3.1: el `<ele>` del GPX se conserva en la ida y la vuelta (el perfil de altitud lo
     *  lee de la carta sin llamar a Valhalla `/height`); un punto sin altitud vuelve con `null`. */
    @Test fun elevation_survives_the_round_trip() {
        val pts = listOf(
            GpxKml.Point(41.0, -5.0, "Potes", 920.0),
            GpxKml.Point(42.0, -3.0, "Puerto", 1432.5),
            GpxKml.Point(43.0, -2.0, "Sin altitud"),
        )
        val text = GpxKml.buildGpx(pts, date)
        // Entera sin decimales espurios y decimal con punto (Locale.US, no coma).
        assertTrue(text.contains("<ele>920</ele>"))
        assertTrue(text.contains("<ele>1432.5</ele>"))
        assertSameStops(pts, GpxKml.parseKoveNavGpx(text, "altitud.gpx"))
    }

    @Test fun a_gpx_without_ele_reads_null_elevation() {
        val text =
            """<gpx version="1.1" creator="KoveNav"><wpt lat="41.0" lon="-5.0"><name>A</name></wpt></gpx>"""
        val pts = GpxKml.parseKoveNavGpx(text, "sin-ele.gpx")
        assertEquals(1, pts.size)
        assertEquals(null, pts[0].ele)
    }

    @Test fun a_closed_track_imports_its_stops_without_dropping_any() {
        // inicio = fin (una vuelta al pueblo): el lector no compara coordenadas, así que
        // las dos paradas gemelas entran las dos (las claves duplicadas las evita T0.2).
        val pts = listOf(point(42.0, -3.0, "Inicio"), point(42.5, -3.2, "Puerto"), point(42.0, -3.0, "Inicio"))
        assertSameStops(pts, GpxKml.parseKoveNavGpx(GpxKml.buildGpx(pts, date), "vuelta.gpx"))
    }
}