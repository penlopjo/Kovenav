package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.AemetAlertClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * El descubrimiento del `.tar.gz` de AEMET (Todo Fase D, D2): la página de avisos es el único
 * índice (el nombre del fichero lleva la marca de tiempo de la emisión), así que [discoverUrl]
 * es la puerta **pura** que se prueba en JVM. El fetch entero (descarga, descompresión, parseo)
 * es cableado de red y se ve en campo por sus líneas de log `avisos:`.
 */
class AemetAlertClientTest {

    @Test
    fun encuentraElTarEnLaPagina() {
        // El href real medido el 2026-12-28 en https://www.aemet.es/es/eltiempo/prediccion/avisos
        val html = """<a href="/es/geojson/download/avisos/geojson_1798466400.tar.gz">descargar</a>"""
        assertEquals(
            "https://www.aemet.es/es/geojson/download/avisos/geojson_1798466400.tar.gz",
            AemetAlertClient.discoverUrl(html),
        )
    }

    @Test
    fun sinEnlaceNoInventaUrl() {
        assertNull(AemetAlertClient.discoverUrl("<html><body>mantenimiento</body></html>"))
        assertNull(AemetAlertClient.discoverUrl(""))
        // Un enlace a otro fichero (un .geojson suelto, por ejemplo) no es el tar.
        assertNull(AemetAlertClient.discoverUrl("""<a href="/es/geojson/avisos/otro.json">x</a>"""))
    }
}