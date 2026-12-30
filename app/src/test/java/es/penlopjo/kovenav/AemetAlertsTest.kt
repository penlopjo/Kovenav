package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.AemetAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

/**
 * Los avisos de AEMET (Todo Fase D, D2) en código **puro**: el parseo del FeatureCollection real
 * (un aviso de costeros de Girona, simplificado a 10 vértices pero con sus propiedades tal cual
 * las publica AEMET), el nivel por la palabra (el `Nivel_*` interno no juzga), la ventana activa,
 * la deduplicación por `code` (el mismo aviso repite en los ficheros horarios del `.tar.gz`), el
 * punto dentro del polígono (con huecos) y la línea del rider.
 *
 * El fetch (descubrir el `.tar.gz`, descomprimirlo, repetir por fichero) y el cuándo son cableado
 * de watcher: se ven en campo por sus líneas de log, como el resto de watchers Android.
 */
class AemetAlertsTest {

    /** Aviso real de AEMET (2026-12-28): viento/costeros amarillo en Ampurdán - Costa, Girona.
     *  El anillo está simplificado (10 de sus vértices); propiedades y ventana, intactas. */
    private val fixture = """
        {"type":"FeatureCollection","features":[{"type":"Feature",
         "geometry":{"type":"Polygon","coordinates":[[[3.082,41.825],[3.185,41.888],[3.201,41.995],
         [3.113,42.173],[3.232,42.245],[3.242,42.338],[3.172,42.416],[3.752,42.223],[3.575,41.722],
         [3.082,41.825]]]},
         "properties":{"Expire_COCO":"2026-12-29T13:59:59+01:00",
         "Des_COCO":"Viento del norte y noroeste de 50 a 60 km/h (fuerza 7) y olas de 2 a 3 m.",
         "Provincia":"Girona","Nivel_COCO":3,
         "Code_COCO":"2PR-3AM-10COCO-1798448400-691703C","COD_Z":"691703C",
         "Sev_COCO":"Amarillo","Onset_COCO":"2026-12-28T10:00:00+01:00",
         "Nombre_zona":"Ampurdán - Costa","COCO":"Costeros",
         "Resum_COCO":"Aviso de costeros de nivel amarillo. Costa - Ampurdán"}}]}
    """.trimIndent()

    private fun ms(iso: String) = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private fun parseOne(): AemetAlerts.Aviso {
        val list = AemetAlerts.parse(fixture)
        assertEquals("un aviso en el fixture", 1, list.size)
        return list[0]
    }

    @Test
    fun parseLeeElAvisoReal() {
        val a = parseOne()
        assertEquals("COCO", a.phenomenon)
        assertEquals(1, a.severity)
        assertEquals("Amarillo", a.severityLabel)
        assertEquals("Girona", a.province)
        assertEquals("Ampurdán - Costa", a.zone)
        assertEquals("2PR-3AM-10COCO-1798448400-691703C", a.code)
        assertEquals(ms("2026-12-28T10:00:00+01:00"), a.onsetMs)
        assertEquals(ms("2026-12-29T13:59:59+01:00"), a.expireMs)
        assertEquals(1, a.polys.size)
        assertEquals(10, a.polys[0].rings[0].size)
        assertTrue("la descripción viaja", a.description.contains("50 a 60 km/h"))
        assertTrue("el resumen viaja", a.summary.startsWith("Aviso de costeros"))
    }

    @Test
    fun elNivelSeJuzgaPorLaPalabra() {
        assertEquals(3, AemetAlerts.severityOf("Rojo"))
        assertEquals(2, AemetAlerts.severityOf("Naranja"))
        assertEquals(1, AemetAlerts.severityOf("Amarillo"))
        assertEquals(1, AemetAlerts.severityOf(" amarillo "))
        assertEquals(0, AemetAlerts.severityOf("Verde"))
        assertEquals(0, AemetAlerts.severityOf(null))
        assertEquals(0, AemetAlerts.severityOf(""))
    }

    @Test
    fun laPalabraDelFenomeno() {
        assertEquals("costeros", AemetAlerts.phenomenonWord("coco"))
        assertEquals("costeros", AemetAlerts.phenomenonWord("COCO"))
        assertEquals("viento", AemetAlerts.phenomenonWord("VIENTO"))
        assertEquals("zzz", AemetAlerts.phenomenonWord("zzz"))
    }

    @Test
    fun soloLoActivoEnLaVentana() {
        val now = ms("2026-12-28T12:00:00+01:00")
        val a = parseOne() // 10:00 → 13:59 del día siguiente
        assertTrue(AemetAlerts.active(listOf(a), now).size == 1)
        val expirado = a.copy(onsetMs = now - 72 * 3600_000, expireMs = now - 3600_000)
        assertTrue(AemetAlerts.active(listOf(expirado), now).isEmpty())
        val manana = a.copy(
            onsetMs = now + 30 * 3600_000,
            expireMs = now + 36 * 3600_000,
        )
        assertTrue("fuera de 24 h no se pinta", AemetAlerts.active(listOf(manana), now).isEmpty())
        val borde = a.copy(onsetMs = now + AemetAlerts.HORIZON_MS, expireMs = now + AemetAlerts.HORIZON_MS + 3600_000)
        assertTrue("el borde exacto entra", AemetAlerts.active(listOf(borde), now).size == 1)
    }

    @Test
    fun unaVezPorCode() {
        val a = parseOne()
        val dup = listOf(a, a, a.copy(severity = 2))
        val out = AemetAlerts.dedupe(dup)
        assertEquals(1, out.size)
        assertEquals(1, out[0].severity) // se queda la primera aparición
    }

    @Test
    fun elPuntoDentroDelPoligono() {
        val a = parseOne()
        assertTrue(AemetAlerts.pointInPolys(3.2, 42.0, a.polys))
        assertFalse("Madrid no pisa Ampurdán", AemetAlerts.pointInPolys(-3.7, 40.4, a.polys))
        // Un polígono con hueco: el centro del hueco queda fuera, el resto dentro.
        val conHueco = AemetAlerts.Poly(
            listOf(
                listOf(
                    doubleArrayOf(0.0, 0.0), doubleArrayOf(10.0, 0.0),
                    doubleArrayOf(10.0, 10.0), doubleArrayOf(0.0, 10.0),
                ),
                listOf(
                    doubleArrayOf(4.0, 4.0), doubleArrayOf(6.0, 4.0),
                    doubleArrayOf(6.0, 6.0), doubleArrayOf(4.0, 6.0),
                ),
            ),
        )
        assertTrue(AemetAlerts.pointInPolys(5.0, 5.0, listOf(conHueco)).not())
        assertTrue(AemetAlerts.pointInPolys(2.0, 2.0, listOf(conHueco)))
        assertTrue(AemetAlerts.pointInPolys(20.0, 20.0, listOf(conHueco)).not())
    }

    @Test
    fun losAvisosQuePisanLaRuta() {
        val a = parseOne()
        val dentro = listOf(doubleArrayOf(3.2, 42.0))
        val fuera = listOf(doubleArrayOf(-3.7, 40.4), doubleArrayOf(2.0, 41.0))
        assertEquals(1, AemetAlerts.alertsForRoute(listOf(a), dentro).size)
        assertTrue(AemetAlerts.alertsForRoute(listOf(a), fuera).isEmpty())
        assertTrue(AemetAlerts.alertsForRoute(listOf(a), emptyList()).isEmpty())
    }

    @Test
    fun rojoPrimeroYElQueAntesEmpieza() {
        val now = ms("2026-12-28T12:00:00+01:00")
        val a = parseOne()
        val rojo = a.copy(code = "rojo", severity = 3, onsetMs = now + 3600_000)
        val amarilloPrisa = a.copy(code = "prisa", severity = 1, onsetMs = now)
        val orden = AemetAlerts.worstFirst(listOf(amarilloPrisa, rojo))
        assertEquals("rojo", orden[0].code)
        val amarilloTarde = a.copy(code = "tarde", severity = 1, onsetMs = now + 7200_000)
        assertEquals("prisa", AemetAlerts.worstFirst(listOf(amarilloTarde, amarilloPrisa))[0].code)
    }

    @Test
    fun laLineaDelRider() {
        val a = parseOne()
        val line = AemetAlerts.lineFor(a)
        assertTrue(line.startsWith("Aviso de costeros de nivel amarillo"))
        assertTrue("lleva la hora de expiración", line.contains("· hasta "))
        val sinResumen = a.copy(summary = "", phenomenon = "VIENTO", province = "Girona", severityLabel = "amarillo")
        assertTrue(AemetAlerts.lineFor(sinResumen).startsWith("Aviso amarillo por viento en Girona"))
    }

    @Test
    fun laLineaDeLaCarta() {
        val a = parseOne()
        val solo = AemetAlerts.cardLine(listOf(a))
        assertTrue("con un aviso no hay recuento", solo != null && !solo.contains("· y "))
        // El segundo es peor (naranja > amarillo) y sin resumen: la línea construida gana.
        val otro = a.copy(code = "otro", summary = "", phenomenon = "VIENTO", province = "Girona",
            severityLabel = "naranja", severity = 2)
        val dos = AemetAlerts.cardLine(listOf(a, otro))
        assertTrue("el peor primero", dos != null && dos.startsWith("Aviso naranja por viento en Girona"))
        assertTrue("cuenta el resto", dos != null && dos.endsWith("· y 1 más"))
        assertEquals("sin avisos, sin línea", null, AemetAlerts.cardLine(emptyList()))
    }

    @Test
    fun textoMalformadoNoInventaAvisos() {
        assertTrue(AemetAlerts.parse("").isEmpty())
        assertTrue(AemetAlerts.parse("<html>error 500</html>").isEmpty())
        assertTrue(AemetAlerts.parse("""{"type":"FeatureCollection","features":[]}""").isEmpty())
        assertTrue("sin geometría no hay aviso", AemetAlerts.parse(
            """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":null,"properties":{"Sev_COCO":"Amarillo","Onset_COCO":"2026-12-28T10:00:00+01:00"}}]}"""
        ).isEmpty())
        assertTrue("sin onset no hay aviso", AemetAlerts.parse(
            """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Polygon","coordinates":[[[0.0,0.0],[1.0,0.0],[1.0,1.0],[0.0,0.0]]]},"properties":{"Sev_COCO":"Amarillo"}}}"""
        ).isEmpty())
    }

    @Test
    fun `el cierre desde recientes mutea los avisos y una tarea nueva los reabre`() {
        // Rider 2026-12-30: parar la guía cambia la ruta y ese cambio disparaba el refresh de
        // Aemet: el aviso de nieblas se oía justo al cerrar con la app fuera de la pantalla.
        AemetAlertWatcher.muteForTaskRemoval()
        assertTrue(AemetAlertWatcher.muted)
        assertTrue(AemetAlertWatcher.alerts.value.isEmpty())
        AemetAlertWatcher.reopenForNewTask()
        assertFalse(AemetAlertWatcher.muted)
    }
}