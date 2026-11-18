package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * The map image the app draws under its tiles, **with the phone asleep**.
 *
 * The app paints the frame (see [GlFrameWriter], [TftFrameSource]), and the map area is the one
 * thing the app cannot make out of its own data. Google Static Maps answers exactly that: the
 * 600x1024 picture of the map in the position, the zoom and the layer the [CameraMirror] camera
 * carries, and the app draws it under the tiles, the ring and the panels.
 *
 * Two facts of the field decide the shape:
 * - **The request must fit the API.** The `size` of a Static Maps call is capped at 640x640, and
 *   `scale=2` doubles the pixels, so the picture the app asks for is `size=300x512&scale=2` →
 *   exactly the 600x1024 of the bike screen. Asking `600x1024` is an HTTP 400, not a picture.
 * - **The bike hotspot has no internet.** The field log measured
 *   `Unable to resolve host places.googleapis.com` inside `CQKY_…`. The service process is **not**
 *   bound to the hotspot (the app binds only the TFT listen sockets), so the request leaves through
 *   the phone's mobile data, which is the route the rider's phone has. The cache is the lever of
 *   the battery and of the lag: a pane of the handlebar asks for one image, and a cached pane costs
 *   nothing.
 *
 * The cache is the phone's own files dir, so a ride that repeats a road (the rider's commute, the
 * same route again) asks nothing, and the panel paints the map from the disk.
 */
class TftMapSource(context: android.content.Context, private val width: Int, private val height: Int) {

    private val cacheDir = File(context.getExternalFilesDir(null), "mapcache").also { it.mkdirs() }
    private val mem = linkedMapOf<String, Bitmap>()
    @Volatile private var lastKey = ""
    @Volatile private var lastFail = ""
    @Volatile private var netMs = 0L

    /** The picture for one camera, from the cache, from the disk, or from the network. `null` when
     *  nothing is available: the frame source paints the tiles, the panels and the ring on the base
     *  background, so the head unit is never a black screen with the phone asleep. */
    fun image(lat: Double, lng: Double, zoom: Double, mapType: Int): Bitmap? {
        val key = keyOf(lat, lng, zoom, mapType)
        if (key == lastKey) return mem[key]
        mem[key]?.let { return it }
        val f = File(cacheDir, "$key.png")
        if (f.exists()) {
            val b = BitmapFactory.decodeFile(f.absolutePath)
            if (b != null) { mem[key] = b; lastKey = key; return b }
        }
        val t0 = SystemClock.elapsedRealtime()
        val b = fetch(lat, lng, zoom, mapType)
        netMs = SystemClock.elapsedRealtime() - t0
        if (b == null) return mem[lastKey]
        runCatching {
            java.io.FileOutputStream(f.absolutePath).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        mem[key] = b
        lastKey = key
        if (mem.size > 24) mem.keys.take(mem.size - 24).toList().forEach { mem.remove(it) }
        return b
    }

    private fun keyOf(lat: Double, lng: Double, zoom: Double, mapType: Int): String {
        // Quantized by zoom: at zoom 16 the step is ~0.6 km, so a handlebar pan inside a city block
        // is the same cached picture, and a real pan asks once.
        val f = (1 shl zoom.toInt()) / 4
        return "${zoom.toInt()}_${(lat * f).roundToInt()}_${(lng * f).roundToInt()}" +
            "_${typeName(mapType)}"
    }

    private fun typeName(mapType: Int): String = when (mapType) {
        GoogleMap.MAP_TYPE_TERRAIN -> "terrain"
        GoogleMap.MAP_TYPE_SATELLITE -> "satellite"
        GoogleMap.MAP_TYPE_HYBRID -> "hybrid"
        else -> "roadmap"
    }

    /** The Static Maps call. `size=300x512` + `scale=2` is the 600x1024 of the bike screen. */
    private fun fetch(lat: Double, lng: Double, zoom: Double, mapType: Int): Bitmap? {
        val url = "https://maps.googleapis.com/maps/api/staticmap?center=${lat},${lng}" +
            "&zoom=${zoom.toInt().coerceIn(3, 21)}&size=${width / 2}x${height / 2}&scale=2" +
            "&maptype=${typeName(mapType)}&key=${BuildConfig.MAPS_API_KEY}"
        return runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 8000
            val code = c.responseCode
            if (code != 200) {
                lastFail = "Static Maps respondió $code"
                KoveLog.add("mapa", "la imagen del mapa no llegó: Static Maps $code · zoom ${zoom.toInt()}")
                return null
            }
            c.inputStream.use { BitmapFactory.decodeStream(it) }
        }.onFailure { e ->
            lastFail = e.message ?: "fallo de red"
            // The same DNS rule as the search: inside the bike hotspot there is no internet, and the
            // map image needs the phone's data. The rider must read that, not a broken panel.
            val dns = e.message?.contains("Unable to resolve host") == true
            KoveLog.add(
                "mapa",
                if (dns) "la imagen del mapa no se pudo pedir: el móvil no tiene internet en la red de " +
                    "la moto, la Static Maps sale por los datos del teléfono"
                else "la imagen del mapa no se pudo pedir: ${e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "")}",
            )
        }.getOrNull()
    }

    /** The line the field log reads: what the map image costs. */
    fun statusLine(): String =
        "imagen ${if (lastKey.isEmpty()) "sin pedir" else "cacheada $lastKey"} · última red ${netMs} ms · " +
            (if (lastFail.isEmpty()) "sin fallos" else "último fallo: $lastFail")
}
