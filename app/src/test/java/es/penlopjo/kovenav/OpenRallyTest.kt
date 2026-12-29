package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OpenRally
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lote 1 de T4.2: el parser OpenRally contra el ejemplo oficial.
 *
 * Fixture: `app/src/test/resources/openrally-example.gpx`, el ejemplo de la propia
 * especificación (OpenRally.org, CC BY 4.0, github.com/openrally/openrally,
 * `cross-country/example.gpx`), capturado el 2026-12-29 en
 * `tmp/sweeps/2026-12-29-roadbook/` y copiado byte a byte.
 */
class OpenRallyTest {
    private val text: String by lazy {
        val res = checkNotNull(javaClass.classLoader.getResource("openrally-example.gpx"))
        res.readText()
    }

    @Test
    fun `el ejemplo oficial se lee entero y en su orden de fichero`() {
        val book = OpenRally.parse(text)
        assertEquals("metric", book.units)
        assertEquals(33.86, book.total!!, 0.0001)
        assertEquals(21, book.rows.size)
        assertEquals(0.0, book.rows.first().distance, 0.0001)
        // el orden del fichero manda: 0,35 es la última fila, no la más corta
        assertEquals(0.35, book.rows.last().distance, 0.0001)
    }

    @Test
    fun `las filas traen sus marcas con atributos y valores`() {
        val book = OpenRally.parse(text)
        assertTrue(book.rows.any { r -> r.markers.any { m -> m.tag == "dz" && m.value == 40.0 } })
        assertTrue(book.rows.any { r -> r.markers.any { m -> m.tag == "speed" && m.value == 65.0 } })
        assertTrue(book.rows.any { r -> r.markers.any { m -> m.tag == "stop" && m.value == 3.0 } })
        val fuelNeutral = book.rows.first { r ->
            r.markers.any { m -> m.tag == "fuel" && m.value == null } &&
                r.markers.any { m -> m.tag == "neutralization" && m.value == 900.0 }
        }
        assertNotNull(fuelNeutral)
        val danger = book.rows.first { r ->
            r.markers.any { m -> m.tag == "wps" && m.open == 800 && m.clear == 90 }
        }
        assertNotNull(danger)
        val full = book.rows.first { r ->
            r.markers.any { m -> m.tag == "cap" && m.value == 360.0 } &&
                r.markers.any { m -> m.tag == "timecontrol" && m.allowed == 60 }
        }
        assertNotNull(full)
        assertTrue(full.showCoordinates)
    }

    @Test
    fun `los tulips y las notas del ejemplo se clasifican`() {
        val book = OpenRally.parse(text)
        val png = book.rows.first { r -> r.tulip != null && r.tulip.startsWith("data:image/png") }
        assertEquals(OpenRally.Drawing.PNG, OpenRally.drawingKind(png.tulip))
        val svg = book.rows.first { r -> r.tulip != null && r.tulip.contains("<svg") }
        assertEquals(OpenRally.Drawing.SVG, OpenRally.drawingKind(svg.tulip))
        assertTrue(book.rows.any { r -> r.notes != null && r.notes.contains("<svg") })
    }

    @Test
    fun `drawingKind clasifica texto png svg y nulo`() {
        assertNull(OpenRally.drawingKind(null))
        assertEquals(OpenRally.Drawing.TEXT, OpenRally.drawingKind("Cuidado con el polvo"))
        assertEquals(OpenRally.Drawing.SVG, OpenRally.drawingKind("<svg>..</svg>"))
        assertEquals(OpenRally.Drawing.PNG, OpenRally.drawingKind("data:image/png;base64,iVBORw0KGgo="))
        assertEquals(OpenRally.Drawing.PNG, OpenRally.drawingKind("iVBORw0KGgo="))
        assertEquals(OpenRally.Drawing.TEXT, OpenRally.drawingKind("no-es-base64!!"))
    }

    @Test
    fun `los parciales son la diferencia en orden de fichero`() {
        val book = OpenRally.parse(text)
        val parts = OpenRally.partials(book.rows)
        assertEquals(book.rows.size - 1, parts.size)
        assertEquals(0.1, parts.first(), 0.0001)
        // el ejemplo repite 0,51 -> 0,5: hay parciales negativos y la tira los necesita
        assertTrue(parts.any { it < 0.0 })
    }

    @Test
    fun `un GPX sin filas openrally se rechaza`() {
        val plain =
            "<?xml version=\"1.0\"?><gpx xmlns=\"http://www.topografix.com/GPX/1/1\" version=\"1.1\">" +
                "<wpt lat=\"1\" lon=\"2\"><name>x</name></wpt></gpx>"
        try {
            OpenRally.parse(plain)
            throw AssertionError("debia rechazar un GPX sin openrally:distance")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("openrally"))
        }
    }

    @Test
    fun `el tulipan png se decodifica y se valida por su magia`() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val uri = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png)
        assertArrayEquals(png, OpenRally.pngBytes(uri))
        // Sin magia PNG o fuera del esquema data-URI no hay dibujo: la hoja cae a la etiqueta.
        assertNull(OpenRally.pngBytes("data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))))
        assertNull(OpenRally.pngBytes("data:image/svg+xml;base64,PHN2Zy8+"))
        assertNull(OpenRally.pngBytes("cruza la rotonda"))
        assertNull(OpenRally.pngBytes(null))
        val row = OpenRally.Row(
            distance = 1.0,
            lat = 0.0,
            lon = 0.0,
            name = null,
            markers = emptyList(),
            tulip = uri,
            notes = null,
            showCoordinates = false,
        )
        assertArrayEquals(png, OpenRally.tulipPng(row))
        val notesOnly = row.copy(tulip = null, notes = uri)
        assertArrayEquals(png, OpenRally.tulipPng(notesOnly))
        assertNull(OpenRally.tulipPng(row.copy(tulip = null, notes = "texto")))
    }
}