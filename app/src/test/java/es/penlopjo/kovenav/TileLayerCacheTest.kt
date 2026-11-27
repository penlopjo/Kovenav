package es.penlopjo.kovenav

import es.penlopjo.kovenav.mirror.layerKeyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The tile layer cache, pinned in the JVM. The bank (`tmp/bench/2026-11-26-bank4c`) measured
 * `frame p90 16 ms` (meta `< 13`) with `teselas p90 30 ms`: in the sleeping window the camera
 * stands still between pans, and every latido re-blitted the same tiles. The layer is painted
 * once per key, and a repeat frame blits the cached layer. The key is the camera (centre, zoom,
 * layer, bearing) plus the stamp of the tile memory — a tile that lands changes the stamp, so the
 * layer that arrived on the screen is repainted.
 */
class TileLayerCacheTest {
    private val cam = 41.6267 to -4.7431

    @Test
    fun `the same camera, layer and memory blits the cached layer`() {
        val a = layerKeyOf(cam.first, cam.second, 17, "vt", 90, 12)
        val b = layerKeyOf(cam.first, cam.second, 17, "vt", 90, 12)
        assertEquals(a, b)
    }

    @Test
    fun `a tile that lands changes the key`() {
        val a = layerKeyOf(cam.first, cam.second, 17, "vt", 90, 12)
        val b = layerKeyOf(cam.first, cam.second, 17, "vt", 90, 13)
        assertNotEquals(a, b)
    }

    @Test
    fun `the pan, the zoom, the layer and the bearing change the key`() {
        val a = layerKeyOf(cam.first, cam.second, 17, "vt", 90, 12)
        assertNotEquals(a, layerKeyOf(cam.first + 0.002, cam.second, 17, "vt", 90, 12))
        assertNotEquals(a, layerKeyOf(cam.first, cam.second, 18, "vt", 90, 12))
        assertNotEquals(a, layerKeyOf(cam.first, cam.second, 17, "sat", 90, 12))
        assertNotEquals(a, layerKeyOf(cam.first, cam.second, 17, "vt", 120, 12))
    }
}
