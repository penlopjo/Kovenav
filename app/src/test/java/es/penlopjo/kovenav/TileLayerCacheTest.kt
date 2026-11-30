package es.penlopjo.kovenav

import es.penlopjo.kovenav.mirror.layerKeyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TileLayerCacheTest {
    private val box = intArrayOf(31902, 24400, 31904, 24402)

    @Test
    fun `the same grid and memory reuse the stitched layer`() {
        assertEquals(layerKeyOf(16, "m", box, 12), layerKeyOf(16, "m", box.copyOf(), 12))
    }

    @Test
    fun `tile changes and viewport changes rebuild the stitched layer`() {
        val key = layerKeyOf(16, "m", box, 12)
        assertNotEquals(key, layerKeyOf(16, "m", box, 13))
        assertNotEquals(key, layerKeyOf(17, "m", box, 12))
        assertNotEquals(key, layerKeyOf(16, "s", box, 12))
        assertNotEquals(key, layerKeyOf(16, "m", intArrayOf(31903, 24400, 31905, 24402), 12))
    }
}
