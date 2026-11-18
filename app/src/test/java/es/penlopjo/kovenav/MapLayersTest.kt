package es.penlopjo.kovenav

import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.MapLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tile layer codes, measured on the tile server from Europe, fixed on the JVM so they cannot
 * drift back to the code that produced the field complaint `la TFT no pinta satélite`:
 *
 * - hybrid is `y` (satellite + road labels). The old table asked `h`, and the server answers `h` with
 *   a **roads** PNG (measured), so pressing `Foto` on the bike panel painted the same road map.
 * - satellite is `s`, served as JPEG from the EU. The EEA refusal is the **Static Maps** rule
 *   (`Static Maps 403`), not the tile server rule, so no layer is normalized to roads.
 * - roads is `m`, terrain is `p` (the real terrain tile, 27 KB), and `t` (labels only, 3,3 KB, almost
 *   empty canvas) is not a layer the rider can be shown.
 * - satellite/hybrid are the layers the encoder must feed with more bits, and the bike screen keeps
 *   the phone's `KoveState.mapType` as its own source, so the same layer drives both surfaces.
 */
class MapLayersTest {

    @Test
    fun `hybrid asks the hybrid tile, not the roads tile`() {
        assertEquals("y", MapLayers.tileLyrs(GoogleMap.MAP_TYPE_HYBRID))
        assertEquals("s", MapLayers.tileLyrs(GoogleMap.MAP_TYPE_SATELLITE))
        assertEquals("m", MapLayers.tileLyrs(GoogleMap.MAP_TYPE_NORMAL))
        assertEquals("p", MapLayers.tileLyrs(GoogleMap.MAP_TYPE_TERRAIN))
        // The code that produced the field complaint must not come back.
        assertFalse("h answers roads, not hybrid", MapLayers.tileLyrs(GoogleMap.MAP_TYPE_HYBRID) == "h")
    }

    @Test
    fun `satellite and hybrid are satellite for the encoder`() {
        assertTrue(MapLayers.isSatellite(GoogleMap.MAP_TYPE_SATELLITE))
        assertTrue(MapLayers.isSatellite(GoogleMap.MAP_TYPE_HYBRID))
        assertFalse(MapLayers.isSatellite(GoogleMap.MAP_TYPE_NORMAL))
        assertFalse(MapLayers.isSatellite(GoogleMap.MAP_TYPE_TERRAIN))
    }

    @Test
    fun `every layer has its own tile cache key`() {
        // One cache key per layer: a satellite ride and a roads ride must not share tiles.
        val layers = listOf(GoogleMap.MAP_TYPE_NORMAL, GoogleMap.MAP_TYPE_SATELLITE,
            GoogleMap.MAP_TYPE_HYBRID, GoogleMap.MAP_TYPE_TERRAIN)
        assertEquals(4, layers.map { MapLayers.tileLyrs(it) }.distinct().size)
    }
}
