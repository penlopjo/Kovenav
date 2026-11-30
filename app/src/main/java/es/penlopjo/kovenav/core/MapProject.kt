package es.penlopjo.kovenav.core

import android.graphics.Canvas
import com.google.android.gms.maps.model.LatLng
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

/**
 * **One projection for the painted map, its tiles and its route.**
 *
 * The bike screen paints the map with its own hands ([es.penlopjo.kovenav.mirror.TftFrameSource]):
 * tiles blitted on a bitmap, the route line over them, and the rider's chevron on top. Three things
 * have to agree exactly, and they are three pieces of math that a `Canvas` call alone cannot keep in
 * step:
 *
 * - the **Mercator pixel** of a coordinate at zoom `z` (the tile grid the fetcher asks for),
 * - the **tile box** the screen covers, which is not a rectangle when the map is heading-up: a screen
 *   rotated by `bearing` needs the tiles of the square it sweeps, not the tiles of the axis-aligned
 *   rectangle (600x1024 rotated 45° reaches 608 px from the centre, and the corner tiles of that
 *   sweep are the tiles the rider sees empty),
 * - the **screen pixel** of a coordinate, so the route line, the pins and the chevron land on the road
 *   the tiles painted, not beside it.
 *
 * The rotation is **the tile layer's**, never the panel's: the rider's bearing puts the road they are
 * riding up, and the HUD, the cards and the ring do not turn around the rider. The painted tiles
 * and road use [localTransform] and camera-relative coordinates, so they stay aligned.
 *
 * The JVM tests ([es.penlopjo.kovenav.MapProjectTest]) pin the three numbers: the camera lands in the
 * screen centre, east heading puts north to the right, and the tile box of a rotated screen contains
 * every screen corner.
 */
object MapProject {

    /** The tile as the bike screen draws it: 256 asked at `scale=2` (see
     *  [es.penlopjo.kovenav.mirror.TftMapSource]): 512 px is the tile a rider reads under gloves and
     *  sun on the 320 dpi Kove screen. */
    const val TILE_PX = 512

    /** Mercator pixel of a coordinate inside the tile grid, in drawn pixels. Latitude is clamped to the
     *  Mercator limit: at the poles `tan φ + sec φ` diverges and the pixel is a NaN the canvas eats. */
    fun globalPx(lat: Double, lng: Double, z: Int, tilePx: Int = TILE_PX): DoubleArray {
        val n = 1 shl z
        val gx = (lng + 180.0) / 360.0 * n * tilePx
        val phi = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val gy = (1.0 - ln(tan(phi) + 1.0 / cos(phi)) / PI) / 2.0 * n * tilePx
        return doubleArrayOf(gx, gy)
    }

    /** The tile box the screen covers: `minTx, minTy, maxTx, maxTy` (inclusive).
     *
     * The four corners of the screen are taken **back** through the rotation (the inverse of
     * [tilesTransform]) and grown to the bounding box of their global pixels. With `bearing = 0` the
     * box is the axis-aligned rectangle the unrotated screen needs; with a heading, the corners reach
     * the semidiagonal, and the tiles of the swept square are asked. A fixed 3x3 box was not the
     * answer: at z 17 the screen is 1.17 tiles wide, and the rotated sweep is 2.4 tiles, so the box
     * has to come from the geometry, not from a constant. */
    fun tileBox(
        lat: Double,
        lng: Double,
        z: Int,
        w: Int,
        h: Int,
        bearing: Float,
        tilePx: Int = TILE_PX,
        cx: Float = w / 2f,
        cy: Float = h / 2f,
    ): IntArray {
        val c = globalPx(lat, lng, z, tilePx)
        val rad = Math.toRadians(bearing.toDouble())
        val cos = cos(rad)
        val sin = sin(rad)
        var minTx = Int.MAX_VALUE
        var maxTx = Int.MIN_VALUE
        var minTy = Int.MAX_VALUE
        var maxTy = Int.MIN_VALUE
        for (sx in intArrayOf(0, w)) {
            for (sy in intArrayOf(0, h)) {
                val dx = sx - cx
                val dy = sy - cy
                val gx = c[0] + dx * cos - dy * sin
                val gy = c[1] + dx * sin + dy * cos
                val tx = floor(gx / tilePx).toInt()
                val ty = floor(gy / tilePx).toInt()
                if (tx < minTx) minTx = tx
                if (tx > maxTx) maxTx = tx
                if (ty < minTy) minTy = ty
                if (ty > maxTy) maxTy = ty
            }
        }
        return intArrayOf(minTx, minTy, maxTx, maxTy)
    }

    /** The screen pixel of a coordinate: forward through the rotation. The camera lands in the centre,
     *  and the heading is up: with `bearing = 90` (the rider driving east), the point due north of the
     *  camera is painted to the **right** of the screen. */
    fun screenPx(
        lat: Double,
        lng: Double,
        z: Int,
        camLat: Double,
        camLng: Double,
        w: Int,
        h: Int,
        bearing: Float,
        tilePx: Int = TILE_PX,
        /** **El centro del área que el rider ve**, no el centro del lienzo. Las bandas de la Kove (la
         *  flecha de giro arriba, los datos de la bici abajo) son opacas y tapan el mapa, así que pintar la
         *  cámara en `h/2` deja la flecha y la bandera de llegada **por debajo del marco** (medido en campo
         *  el 2026-11-27, A30). La centro sale de las bandas medidas, no de un presupuesto.
         */
        cx: Float = w / 2f,
        cy: Float = h / 2f,
    ): FloatArray {
        val g = globalPx(lat, lng, z, tilePx)
        val c = globalPx(camLat, camLng, z, tilePx)
        val dx = g[0] - c[0]
        val dy = g[1] - c[1]
        val rad = Math.toRadians(-bearing.toDouble())
        val cos = cos(rad)
        val sin = sin(rad)
        return floatArrayOf(
            (cx + dx * cos - dy * sin).toFloat(),
            (cy + dx * sin + dy * cos).toFloat(),
        )
    }

    /** One point, in the tile grid's own pixels (the space [tilesTransform] paints in). */
    fun globalPxOf(lat: Double, lng: Double, z: Int, tilePx: Int = TILE_PX): FloatArray =
        floatArrayOf(globalPx(lat, lng, z, tilePx)[0].toFloat(), globalPx(lat, lng, z, tilePx)[1].toFloat())

    /**
     * The canvas state that rotates **the tile layer only**: the centre of the screen is the camera, and
     * the map is turned by `-bearing` so the road the rider is driving points up. Every tile, the route
     * line and the trail are painted inside this state; the panel layer, the pins, the chevron and the
     * ring are painted outside it, so the HUD never turns.
     */
    fun tilesTransform(canvas: Canvas, camLat: Double, camLng: Double, z: Int, w: Int, h: Int, bearing: Float, tilePx: Int = TILE_PX, cx: Float = w / 2f, cy: Float = h / 2f) {
        val c = globalPx(camLat, camLng, z, tilePx)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-bearing)
        canvas.translate(-c[0].toFloat(), -c[1].toFloat())
    }

    /** Coordinates relative to the camera retain subpixel precision at every supported zoom. */
    fun localPx(lat: Double, lng: Double, z: Int, camLat: Double, camLng: Double, tilePx: Int = TILE_PX): FloatArray {
        val p = globalPx(lat, lng, z, tilePx)
        val c = globalPx(camLat, camLng, z, tilePx)
        return floatArrayOf((p[0] - c[0]).toFloat(), (p[1] - c[1]).toFloat())
    }

    fun localTransform(canvas: Canvas, bearing: Float, cx: Float, cy: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(-bearing)
    }

    fun localRoadPath(points: List<LatLng>, z: Int, camLat: Double, camLng: Double, tilePx: Int = TILE_PX): android.graphics.Path {
        val path = android.graphics.Path()
        val center = globalPx(camLat, camLng, z, tilePx)
        points.forEachIndexed { index, point ->
            val p = globalPx(point.latitude, point.longitude, z, tilePx)
            val x = (p[0] - center[0]).toFloat()
            val y = (p[1] - center[1]).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    /** The points of the road, in one `Path`, painted in the tile grid's pixels. */
    fun roadPath(points: List<LatLng>, z: Int, tilePx: Int = TILE_PX): android.graphics.Path {
        val path = android.graphics.Path()
        if (points.isEmpty()) return path
        val p0 = globalPx(points[0].latitude, points[0].longitude, z, tilePx)
        path.moveTo(p0[0].toFloat(), p0[1].toFloat())
        for (i in 1 until points.size) {
            val p = globalPx(points[i].latitude, points[i].longitude, z, tilePx)
            path.lineTo(p[0].toFloat(), p[1].toFloat())
        }
        return path
    }
}
