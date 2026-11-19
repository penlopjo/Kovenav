package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The prefetch ring: the tiles the rider is about to need, queued behind the visible ones.
 *
 * The visible screen is filled by the workers; this plan answers the **next beat** of the same
 * gesture — the neighbour the pan reveals, the `z-1` tile a zoom-out needs, the corridor of the
 * route the rider is following. Keys go to the **tail** of the queue (center-first is untouched)
 * and cached keys are skipped, so a prefetch never delays the visible screen.
 *
 * The bearing is not a separate rule: `MapProject.tileBox` projects the screen corners through the
 * heading, so growing the screen grows the box **in the direction of travel** — the forward
 * neighbour is inside the ring.
 */
object MapPrefetch {


    /** Tiles the TFT screen will ask for next: `"z_x_y_layer"` (the cache
     *  key of `TftMapSource`). `cached` holds the keys already answered, `budget` caps the plan so
     *  a long corridor cannot starve a new visible screen. */
    fun plan(
        lat: Double,
        lng: Double,
        z: Int,
        layer: String,
        bearing: Float,
        w: Int,
        h: Int,
        env: List<LatLng> = emptyList(),
        tilePx: Int = MapProject.TILE_PX,
        budget: Int = 40,
        cached: Set<String> = emptySet(),
    ): List<String> {
        if (z <= 2 || budget <= 0) return emptyList()
        val n = 1 shl z
        val out = ArrayList<String>()
        val inner = MapProject.tileBox(lat, lng, z, w, h, bearing, tilePx)
        val outer = MapProject.tileBox(lat, lng, z, w * 3, h * 3, bearing, tilePx)
        for (tx in outer[0]..outer[2]) {
            for (ty in outer[1]..outer[3]) {
                if (out.size >= budget) break
                if (tx in inner[0]..inner[2] && ty in inner[1]..inner[3]) continue
                if (ty < 0 || ty >= n) continue
                val x = ((tx % n) + n) % n
                val key = "${z}_${x}_${ty}_$layer"
                if (!cached.contains(key)) out.add(key)
            }
        }
        if (z > 3 && out.size < budget) {
            val n1 = 1 shl (z - 1)
            val box1 = MapProject.tileBox(lat, lng, z - 1, w, h, bearing, tilePx)
            for (tx in box1[0]..box1[2]) {
                for (ty in box1[1]..box1[3]) {
                    if (out.size >= budget) break
                    if (ty < 0 || ty >= n1) continue
                    val x = ((tx % n1) + n1) % n1
                    val key = "${z - 1}_${x}_${ty}_$layer"
                    if (!cached.contains(key)) out.add(key)
                }
            }
        }
        if (env.isNotEmpty() && out.size < budget) {
            val room = max(1, budget - out.size)
            val step = max(1, env.size / room)
            var i = 0
            while (i < env.size && out.size < budget) {
                val p = env[i]
                val px = MapProject.globalPxOf(p.latitude, p.longitude, z, tilePx)
                val x = ((floor(px[0] / tilePx).toInt() % n) + n) % n
                val y = min(((floor(px[1] / tilePx).toInt() % n) + n) % n, n - 1)
                val key = "${z}_${x}_${y}_$layer"
                if (!cached.contains(key)) out.add(key)
                i += step
            }
        }
        return out
    }
}
