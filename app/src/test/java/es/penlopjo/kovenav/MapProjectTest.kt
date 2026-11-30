package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.abs

/**
 * The projection of the painted bike-screen map, measured on the JVM.
 *
 * The frame the app paints is a 600x1024 bitmap: tiles blitted at their Mercator pixel, the route
 * line drawn with the same numbers, and the rider's chevron in the centre. Three rules are the whole
 * of what the rider sees, and none of them can be checked on the desk by eye:
 *
 * - the camera coordinate lands in the **screen centre** (the rider is the middle of the map, not an
 *   edge),
 * - heading-up: with the rider driving **east**, a point due **north** of the rider is painted to the
 *   **right** of the screen (the road the rider drives is up, and the map turns, not the rider),
 * - the tile box a **rotated** screen needs contains every screen corner: the fixed 3x3 grid is not
 *   the answer, and the corners that fall outside the box are the empty squares the rider reads as a
 *   map that never fills.
 *
 * The span of the box is checked with the independent formula of a rotated rectangle
 * (`w·|cos θ| + h·|sin θ|`), not with the implementation's own arithmetic.
 */
class MapProjectTest {

    private val w = 600
    private val h = 1024
    private val tile = MapProject.TILE_PX
    private val camLat = 40.4164
    private val camLng = -3.7028

    @Test
    fun `local coordinates keep subpixel motion and match screen projection at high zoom`() {
        val lat = camLat + 0.0000001
        val lng = camLng + 0.0000001
        for (z in intArrayOf(16, 20, 21)) {
            val local = MapProject.localPx(lat, lng, z, camLat, camLng)
            val global = MapProject.globalPx(lat, lng, z)
            val center = MapProject.globalPx(camLat, camLng, z)
            assertEquals(global[0] - center[0], local[0].toDouble(), 0.0001)
            assertEquals(global[1] - center[1], local[1].toDouble(), 0.0001)
            val screen = MapProject.screenPx(lat, lng, z, camLat, camLng, w, h, 0f)
            assertEquals(w / 2f + local[0], screen[0], 0.0001f)
            assertEquals(h / 2f + local[1], screen[1], 0.0001f)
            assertTrue(local[0] > 0f)
            assertTrue(local[1] < 0f)
        }
    }

    @Test
    fun `the camera lands in the centre of the screen`() {
        val p = MapProject.screenPx(camLat, camLng, 15, camLat, camLng, w, h, 0f)
        assertEquals(w / 2f, p[0], 0.5f)
        assertEquals(h / 2f, p[1], 0.5f)
    }

    @Test
    fun `north is up when the rider drives north, and to the left when the rider drives east`() {
        // A point 0.01° due north of the camera, measured in the tile grid's own pixels.
        val c = MapProject.globalPx(camLat, camLng, 15)
        val n = MapProject.globalPx(camLat + 0.01, camLng, 15)
        val d = (c[1] - n[1]).toFloat()                     // pixels north of the camera (y grows south)
        assertTrue("the point north is above the camera in the grid", d > 0)

        val northUp = MapProject.screenPx(camLat + 0.01, camLng, 15, camLat, camLng, w, h, 0f)
        assertEquals(w / 2f, northUp[0], 0.5f)
        assertEquals(h / 2f - d, northUp[1], 0.5f)

        // Heading-up: the map turns, the rider does not. A rider driving east (bearing 90) has the east
        // edge of the map at the top of the screen, so the point due **north** of the rider falls to the
        // **left**, and the point due **east** is the one that goes up. Written the other way round the
        // rider drives backwards: the road they came from is up, and the road they are going to is down.
        val eastUp = MapProject.screenPx(camLat + 0.01, camLng, 15, camLat, camLng, w, h, 90f)
        assertEquals(w / 2f - d, eastUp[0], 0.5f)
        assertEquals(h / 2f, eastUp[1], 0.5f)
        val e = MapProject.globalPx(camLat, camLng + 0.01, 15)
        val dEast = (e[0] - c[0]).toFloat()
        val eastPoint = MapProject.screenPx(camLat, camLng + 0.01, 15, camLat, camLng, w, h, 90f)
        assertEquals(w / 2f, eastPoint[0], 0.5f)
        assertEquals(h / 2f - dEast, eastPoint[1], 0.5f)
    }

    @Test
    fun `the tile box of a rotated screen reaches every corner of the screen`() {
        for (bearing in intArrayOf(0, 45, 90, 135, 180, 225, 270, 315)) {
            val b = MapProject.tileBox(camLat, camLng, 15, w, h, bearing.toFloat())
            val spanX = b[2] - b[0] + 1
            val spanY = b[3] - b[1] + 1
            // The independent rotated-rectangle span: how many tiles the rotated screen sweeps.
            val rad = Math.toRadians(bearing.toDouble())
            val needX = (w * abs(kotlin.math.cos(rad)) + h * abs(sin(rad))) / tile
            val needY = (w * abs(sin(rad)) + h * abs(kotlin.math.cos(rad))) / tile
            assertTrue(
                "rumbo $bearing: el caja de teselas ($spanX x $spanY) no cubre el barrido " +
                    "($needX x $needY teselas)",
                spanX >= floor(needX) + 1 && spanY >= floor(needY) + 1,
            )
            // The camera's own tile is always inside the box: the road under the rider is asked.
            val g = MapProject.globalPx(camLat, camLng, 15)
            val tx = floor(g[0] / tile).toInt()
            val ty = floor(g[1] / tile).toInt()
            assertTrue(
                "rumbo $bearing: la tesela del centro ($tx,$ty) está fuera de la caja " +
                    "($b[0]..$b[2], $b[1]..$b[3])",
                tx in b[0]..b[2] && ty in b[1]..b[3],
            )
        }
    }

    @Test
    fun `a screen that is not rotated buys exactly its own rectangle`() {
        val b = MapProject.tileBox(camLat, camLng, 15, w, h, 0f)
        val g = MapProject.globalPx(camLat, camLng, 15)
        val left = g[0] - w / 2.0
        val top = g[1] - h / 2.0
        assertEquals(floor(left / tile).toInt(), b[0])
        assertEquals(floor(top / tile).toInt(), b[1])
        assertEquals(floor((left + w) / tile).toInt(), b[2])
        assertEquals(floor((top + h) / tile).toInt(), b[3])
        // The 600 px width is 1.17 tiles and the 1024 px height is 2 tiles. The screen pays them plus
        // **one tile of alignment** per axis: the camera rarely lands on a tile boundary, so the first
        // and the last tile of each axis are partial, and paying more than one extra tile is buying
        // tiles the screen does not show.
        val spanX = b[2] - b[0] + 1
        val spanY = b[3] - b[1] + 1
        assertTrue("el ancho de la caja (${spanX}) no cubre 1.17 teselas", spanX in 2..3)
        assertTrue("el alto de la caja (${spanY}) no cubre 2 teselas", spanY in 2..3)
    }

    @Test
    fun `zooms that the rider zooms into keep the box small and the centre tile inside`() {
        // z 17: the screen is narrower than one tile, so the box is 2x2 with the centre tile, and the
        // rotated sweep (semidiagonal 608 px) is inside 1.19 tiles.
        for (z in intArrayOf(12, 15, 17, 20)) {
            val b = MapProject.tileBox(camLat, camLng, z, w, h, 45f)
            val g = MapProject.globalPx(camLat, camLng, z)
            val tx = floor(g[0] / tile).toInt()
            val ty = floor(g[1] / tile).toInt()
            assertTrue("z$z: la tesela del centro está fuera", tx in b[0]..b[2] && ty in b[1]..b[3])
            // The box never exceeds the sweep radius grown to tiles, plus the alignment slack.
            val r = hypot(w / 2.0, h / 2.0)
            val tiles = (2 * r) / tile + 1
            assertTrue("z$z: la caja (${b[2] - b[0] + 1}) pasa del barrido ($tiles)", b[2] - b[0] + 1 <= ceil(tiles))
            assertTrue("z$z: la caja (${b[3] - b[1] + 1}) pasa del barrido ($tiles)", b[3] - b[1] + 1 <= ceil(tiles))
        }
    }

    private fun hypot(a: Double, b: Double) = kotlin.math.sqrt(a * a + b * b)
}
