package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Radar
import es.penlopjo.kovenav.core.RadarStore
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * The corridor search against the **real census** bundled in the APK
 * (`app/src/main/assets/radars-es.tsv`, OSM's `highway=speed_camera` for Spain).
 *
 * This is the check that proves the local-DB strategy works as designed: the dataset is
 * in the app, the route polyline selects the cameras that sit on it, they come back in
 * route order, at the km they fall at, with the `off` filter applied, and the facing flag
 * computed from OSM's `direction` tag. No network, no Overpass, no emulator.
 *
 * The polyline is built **through** real cameras, so every chosen camera must appear in
 * the corridor with `offKm` ≈ 0: a camera on the line is on the road.
 */
class RadarCorridorTest {

    /** The census as it ships in the APK (the file Gradle packs into the asset bundle). */
    private fun census(): List<Radar> {
        val f = File("src/main/assets/radars-es.tsv")
        assertTrue("el censo no está en app/src/main/assets", f.exists())
        return RadarStore.parseTsv(f.readText())
    }

    @Test
    fun censusShipsInTheApk() {
        val c = census()
        // 3.154 in the OSM dump of 2026-11-14. The point is not the exact number, it is
        // that the dataset is there, with limits, so the alerts have a speed to announce.
        assertTrue("el censo está vacío", c.size > 2500)
        assertTrue("ningún radar tiene límite", c.count { it.limitKmh != null } > 1500)
        // The bbox of Spain: the census has to cover the country the rider rides in.
        assertTrue(c.minOf { it.lat } < 36.5)
        assertTrue(c.maxOf { it.lat } > 43.0)
        assertTrue(c.minOf { it.lng } < -8.0)
        assertTrue(c.maxOf { it.lng } > 2.0)
    }

    @Test
    fun camerasOnTheLineAreFoundInRouteOrder() {
        val c = census()
        // Real cameras, drawn along a line the rider would ride: the polyline goes through them.
        val chosen = c.filter { it.limitKmh == 50 }.sortedBy { it.lat }.take(5)
        val pts = chosen.map { it.lat to it.lng }
        val placed = RadarStore.place(pts, c)
        val ids = placed.map { it.radar.id }
        chosen.forEach { r ->
            assertTrue("${r.id} (${r.lat},${r.lng}) no está en el corredor", ids.contains(r.id))
        }
        // Ordered by the km they fall at: the list the route card shows, and the order the
        // radar watch uses to know what is ahead.
        assertEquals(placed.sortedBy { it.kmAlong }, placed)
        // Every row is on the road: the corridor filter is 1.5 km, and these cameras are on the line.
        placed.forEach { r ->
            assertTrue("radar ${r.radar.id} a ${r.offKm} km de la línea", r.offKm <= 1.5)
        }
    }

    @Test
    fun kmAlongGrowsAlongTheRoute() {
        val c = census()
        val chosen = c.filter { it.limitKmh == 50 }.sortedBy { it.lat }.take(5)
        val pts = chosen.map { it.lat to it.lng }
        val placed = RadarStore.place(pts, c).filter { it.radar.id in chosen.map { r -> r.id } }
        // The km of the radars must follow the order of the cameras on the line: the first
        // camera is at ~0 km, the last at ~the length of the line.
        val km = placed.map { it.kmAlong }
        assertEquals(placed.sortedBy { it.kmAlong }, placed)
        assertTrue("el primer radar no está al principio (${km})", km.first() < 1.0)
        assertTrue("el último radar no está al final (${km})", km.last() > km.first() + 1.0)
    }

    @Test
    fun facingIsKnownForTheCamerasThatTagDirection() {
        val c = census()
        val withBearing = c.filter { it.bearing != null }
        assertTrue("el censo no trae ningún rumbo", withBearing.isNotEmpty())
        // The facing flag is the one thing the rider cannot check on the road, so it is
        // checked here: a camera tagged due east on an east-going line faces us.
        val east = withBearing.filter { it.bearing == 90 }
        if (east.isNotEmpty()) {
            val pts = east.take(2).map { it.lat to it.lng }
            val placed = RadarStore.place(pts, c).filter { it.radar.id == east[0].id }
            assertTrue(placed.first().facing)
        }
    }

    /** El locale del móvil del rider es español, y el de la máquina que corre los tests también
     *  (`es-ES`), así que `"%.5f"` escribiría comas: Overpass no lee la polilínea, el censo de
     *  radares no se refresca nunca, y el log del móvil dice `chunk sin respuesta de Overpass
     *  (cola / rate limit)`, que suena a cola del servidor y no a un formato roto (P0 de
     *  `TODO-mando-ui.md`). La polilínea es una cadena de protocolo, no la palabra que el rider lee,
     *  así que el test pone el locale del móvil en `es` y exige puntos. */
    @Test
    fun theOverpassPolylineUsesDotsNotTheLocaleOfThePhone() {
        val prev = Locale.getDefault()
        // `Locale("es")` está deprecado en Java 19; `forLanguageTag` es la forma viva.
        Locale.setDefault(Locale.forLanguageTag("es"))
        try {
            val g = RadarStore.geom(listOf(40.0 to -3.0, 40.123456 to -2.9))
            assertEquals("40.00000,-3.00000,40.12346,-2.90000", g)
            // El `around:400` de la consulta de `fetchChunks` toma el radio y luego pares `lat,lng`:
            // número **impar** de argumentos, que es la forma que Overpass acepta.
            assertEquals(1, "400,$g".split(",").size % 2)
        } finally {
            Locale.setDefault(prev)
        }
    }
}
