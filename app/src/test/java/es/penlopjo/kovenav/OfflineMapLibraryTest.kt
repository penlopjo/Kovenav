package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OfflineMapLibrary
import es.penlopjo.kovenav.core.OfflineMapLibrary.DownloadedZone
import es.penlopjo.kovenav.core.OfflineMapLibrary.OfflineLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T4.1 (P2): la biblioteca pura de zonas offline. Fija la regla de [RouteLibrary]: un fichero
 *  **corrupto es una biblioteca vacía**, nunca un crash; leer es generoso (una zona sin slug se
 *  descarta, el resto se queda) y escribir estricto. El progreso y el error de la descarga son
 *  transitorios (P3) y no se persisten, así que no aparecen aquí. */
class OfflineMapLibraryTest {

    private val cyL = DownloadedZone("castilla-y-leon", 145_788_501L, 1_703_000_000_000L)
    private val gal = DownloadedZone("galicia", 58_000_000L, 1_703_100_000_000L)

    @Test
    fun `a fresh library is empty`() {
        assertFalse(OfflineMapLibrary.isDownloaded(OfflineLibrary(), "castilla-y-leon"))
        assertEquals(0, OfflineLibrary().zones.size)
    }

    @Test
    fun `encode then decode keeps the zones`() {
        val lib = OfflineLibrary(listOf(cyL, gal))
        val back = OfflineMapLibrary.decode(OfflineMapLibrary.encode(lib))
        assertEquals(lib, back)
    }

    @Test
    fun `a corrupt file decodes to an empty library`() {
        // Mitad de escritura, basura: biblioteca vacía, sin crash (el fichero no se toca).
        assertEquals(OfflineLibrary(), OfflineMapLibrary.decode("{\"zones\": [truncado"))
        assertEquals(OfflineLibrary(), OfflineMapLibrary.decode("no es json"))
    }

    @Test
    fun `blank text decodes to an empty library`() {
        assertEquals(OfflineLibrary(), OfflineMapLibrary.decode(""))
        assertEquals(OfflineLibrary(), OfflineMapLibrary.decode("   "))
    }

    @Test
    fun `isDownloaded and bySlug reflect the library`() {
        val lib = OfflineLibrary(listOf(cyL))
        assertTrue(OfflineMapLibrary.isDownloaded(lib, "castilla-y-leon"))
        assertFalse(OfflineMapLibrary.isDownloaded(lib, "galicia"))
        assertEquals(cyL, OfflineMapLibrary.bySlug(lib, "castilla-y-leon"))
        assertNull(OfflineMapLibrary.bySlug(lib, "galicia"))
    }

    @Test
    fun `markDownloaded replaces the previous record of the same slug`() {
        val again = DownloadedZone("castilla-y-leon", 999L, 2L)
        val lib = OfflineMapLibrary.markDownloaded(OfflineLibrary(listOf(cyL)), again)
        assertEquals(1, lib.zones.size)
        assertEquals(again, OfflineMapLibrary.bySlug(lib, "castilla-y-leon"))
    }

    @Test
    fun `remove forgets the slug and keeps the rest`() {
        val lib = OfflineMapLibrary.remove(OfflineLibrary(listOf(cyL, gal)), "castilla-y-leon")
        assertFalse(OfflineMapLibrary.isDownloaded(lib, "castilla-y-leon"))
        assertTrue(OfflineMapLibrary.isDownloaded(lib, "galicia"))
    }

    @Test
    fun `reconcile drops the zones whose map is gone`() {
        // El disco manda: sólo sobrevive la zona cuyo `.map` sigue existiendo.
        val kept = OfflineMapLibrary.reconcile(OfflineLibrary(listOf(cyL, gal))) { it == "galicia" }
        assertEquals(listOf(gal), kept.zones)
    }

    @Test
    fun `a zone without slug is dropped and the rest is kept`() {
        val text = """{"zones":[{"bytes":5,"downloadedAt":1},{"slug":"galicia","bytes":58,"downloadedAt":2}]}"""
        val lib = OfflineMapLibrary.decode(text)
        assertEquals(1, lib.zones.size)
        assertEquals("galicia", lib.zones[0].slug)
    }
}