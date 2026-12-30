package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OffroadSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffroadSearchTest {

    private fun way(vararg pts: DoubleArray, tags: List<Pair<String, String>> = listOf("highway" to "track")) =
        OffroadSearch.RawWay(pts.toList(), tags)

    @Test
    fun `las ways que comparten nodo se cosen en una pista`() {
        val a = way(doubleArrayOf(41.0, -4.0), doubleArrayOf(41.001, -4.0))
        val b = way(doubleArrayOf(41.001, -4.0), doubleArrayOf(41.002, -4.0))
        val tracks = OffroadSearch.stitch(listOf(a, b))
        assertEquals(1, tracks.size)
        assertEquals(3, tracks[0].pts.size)
    }

    @Test
    fun `una way aislada sigue siendo pista`() {
        val tracks = OffroadSearch.stitch(listOf(way(doubleArrayOf(41.0, -4.0), doubleArrayOf(41.001, -4.0))))
        assertEquals(1, tracks.size)
    }

    @Test
    fun `lo que no es pista se queda fuera`() {
        val track = listOf("highway" to "track")
        val calle = listOf("highway" to "residential")
        val senderoTierra = listOf("highway" to "path", "surface" to "dirt")
        val senderoAsfalto = listOf("highway" to "path", "surface" to "asphalt")
        assertTrue(OffroadSearch.isOffroad(track))
        assertTrue(OffroadSearch.isOffroad(senderoTierra))
        assertFalse(OffroadSearch.isOffroad(calle))
        assertFalse(OffroadSearch.isOffroad(senderoAsfalto))
    }

    @Test
    fun `la longitud mide los tramos en metros`() {
        val t = OffroadSearch.Track(
            listOf(doubleArrayOf(41.0, -4.0), doubleArrayOf(41.001, -4.0)),
            0.0,
            emptyList(),
        )
        val m = OffroadSearch.lengthM(t.pts)
        assertTrue(m in 100.0..120.0) // un centésimo de grado de latitud ≈ 111 m
    }

    @Test
    fun `la linea nombra la superficie y no la inventa`() {
        val conGrava = OffroadSearch.Track(
            listOf(doubleArrayOf(41.0, -4.0), doubleArrayOf(41.001, -4.0)),
            3200.0,
            listOf("surface" to "gravel"),
        )
        val sinDecir = OffroadSearch.Track(
            listOf(doubleArrayOf(41.0, -4.0), doubleArrayOf(41.001, -4.0)),
            3200.0,
            emptyList(),
        )
        assertEquals("Pista · 3.2 km · grava", OffroadSearch.lineFor(conGrava))
        assertEquals("Pista · 3.2 km", OffroadSearch.lineFor(sinDecir))
    }

    @Test
    fun `nearby corta por radio y ordena por cercania`() {
        val cerca = OffroadSearch.Track(
            listOf(doubleArrayOf(41.0001, -4.0), doubleArrayOf(41.0002, -4.0)),
            100.0,
            emptyList(),
        )
        val lejos = OffroadSearch.Track(
            listOf(doubleArrayOf(41.05, -4.05), doubleArrayOf(41.051, -4.05)),
            100.0,
            emptyList(),
        )
        val encontrados = OffroadSearch.nearby(41.0, -4.0, 500.0, listOf(lejos, cerca))
        assertEquals(1, encontrados.size)
        assertEquals(cerca, encontrados[0].track)
    }
}