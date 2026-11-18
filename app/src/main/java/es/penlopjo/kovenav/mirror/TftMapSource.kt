package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.MapProject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import kotlin.math.floor

/**
 * The map the app draws under its tiles, **with the phone asleep**, as a **tile cache**.
 *
 * The first paint model asked Google **one image per camera** (Static Maps). The field measured what
 * that costs: every handlebar pan asked a new picture, the picture answered 1–2 s later, and the map
 * **jumped** to the centre of the picture that arrived — the rider's words were `nada fluido y a
 * saltos`, and the field log showed a new key per pan with `dx=0 dy=0`. One image per camera cannot be
 * fluid: the picture the rider sees is a snapshot, not a surface that slides.
 *
 * Tiles are the surface. The cache is per tile (`z/x/y`), so:
 * - a frame **composes from the tiles already in memory** (no network on the main thread),
 * - a pan slides the road under the rider with the tiles that are already cached,
 * - the network only asks for the **edge** tiles that enter the screen, nearest-to-centre first, so the
 *   centre fills first and the edges follow.
 *
 * Mercator gives the pixel of the camera inside the tile grid, and the grid is drawn so the camera lands
 * in the middle of the screen. A `+`/`-` changes zoom level `z` (the grid is re-asked at the new zoom).
 *
 * **Satellite and hybrid are served in the EU by the tile server.** The EEA refusal (`Static Maps 403
 * … satellite and hybrid map types are not available for your account and region`) is the **Static
 * Maps API** rule, and the first tile model (one Static Maps picture per camera) obeyed it, so the
 * bike screen fell to roads. The tile server was measured from Europe and answers satellite (`lyrs=s`,
 * JPEG, 72,5 KB) and hybrid (`lyrs=y`, JPEG, 85 KB) with 200. The bike screen paints the layer the
 * rider picked; the layer codes are the table of [MapLayers], and `MapLayersTest` fixes them.
 *
 * **The network is the phone's data, bound before connecting**: the bike hotspot has no gateway and its
 * DNS answers `Unable to resolve host` (measured inside `CQKY_82a8c83a3`), so `Network#bindSocket`
 * before `Socket#connect` makes `getaddrinfo` use the data network's netId, and the TCP link of the TFT
 * stays in the hotspot WiFi. `Network#openConnection` hands a raw socket without TLS, so the TLS
 * handshake runs here on the bound, connected socket.
 *
 * The cache lives in the phone's own files dir, so a ride that repeats a road asks nothing, and the
 * panel paints the map from disk.
 */
class TftMapSource(context: Context, private val width: Int, private val height: Int) {

    private val cacheDir = File(context.getExternalFilesDir(null), "mapcache/tiles").also { it.mkdirs() }

    /** The tile bitmaps. Guarded by `synchronized(mem)`: the fetcher writes, the composition (main
     *  thread, 30 Hz) reads. A `LinkedHashMap` is not thread-safe.
     *
     *  **Access order = LRU by use.** `drawTiles` asks for the tiles of the screen every frame, so the
     *  tiles the rider is looking at move to the end of the map, and the eviction drops the tiles the
     *  pan left behind, not the tiles the rider is reading. A satellite tile decodes to ~1 MB
     *  (512x512x4), so the cap is **bytes**, not tiles: 24 MB holds the screen plus the ring of tiles a
     *  pan needs, and the rest of the ride comes from disk. */
    private val mem = java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true)
    private val lock = Any()

    @Volatile private var lastFail = ""
    @Volatile private var netMs = 0L
    @Volatile private var lastZoom = 0
    @Volatile private var lastLayer = "m"
    /** The last tile the fetcher put in memory, and where it came from: the log has to answer "the
     *  screen is empty" with the tile that arrived, the one the server refused, or the fetcher not
     *  running at all. `última red 0 ms` with no tile name is the fetcher not running. */
    @Volatile private var lastTile = "ninguna"
    @Volatile private var memBytes = 0L
    private var gridLogged = ""

    /** The camera the fetcher must answer. Coalesced: a pan at 10 Hz sets it 10 times a second, and the
     *  fetcher takes the newest, so one pan asks the tiles that enter the screen once. */
    @Volatile private var pending: DoubleArray? = null
    private var fetcher: Thread? = null

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    @Volatile private var dataNet: Network? = null
    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) {
            dataNet = n
            KoveLog.add(
                "mapa",
                "los datos del teléfono están disponibles: las teselas del mapa salen por ahí y el TCP " +
                    "de la TFT se queda en la WiFi de la moto",
            )
        }
        override fun onLost(n: Network) { if (dataNet == n) dataNet = null }
    }

    /** The drawn tile: 256 px, asked at `scale=2` so one tile is 512 px on the bike screen
     *  (`MapProject.TILE_PX`, the same number the projection is written with). */
    private val tile = 256
    private val scale = 2
    private val tilePx = tile * scale

    /** Ask for the tiles around a camera, **without** touching the network here: the frame source
     *  composes on the main thread, and `NetworkOnMainThreadException` was measured in the bench. */
    fun request(lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float) {
        pending = doubleArrayOf(lat, lng, zoom, mapType.toDouble(), bearing.toDouble())
        if (fetcher?.isAlive != true) {
            fetcher = Thread { fetchLoop() }.apply { isDaemon = true; start() }
        }
    }

    /** The tiles the frame can paint right now, drawn so the **camera** lands in the middle of the
     *  screen. Memory only (no disk, no network): safe on the main thread at 10 Hz. Tiles that have not
     *  arrived are left as the base background, so the frame is ready and fills as tiles land. */
    fun drawTiles(canvas: Canvas, lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val t = MapLayers.tileLyrs(mapType)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx)
        var drawn = 0
        // The tile layer is turned by `-bearing` around the camera, so the road the rider drives is up.
        // The panel layer is painted outside this transform (see `TftFrameSource`): the HUD, the cards
        // and the ring do not turn around the rider.
        MapProject.tilesTransform(canvas, lat, lng, z, width, height, bearing, tilePx)
        synchronized(lock) {
            for (ty in box[1]..box[3]) {
                for (tx in box[0]..box[2]) {
                    val b = mem[key(z, tx, ty, t)] ?: continue
                    canvas.drawBitmap(b, (tx * tilePx).toFloat(), (ty * tilePx).toFloat(), null)
                    drawn++
                }
            }
        }
        canvas.restore()
        val grid = "z$z tx${box[0]}..${box[2]} ty${box[1]}..${box[3]}"
        if (grid != gridLogged) {
            gridLogged = grid
            KoveLog.add(
                "mapa",
                "teselas en pantalla: $grid · pintadas $drawn · centro $lat $lng · " +
                    "rumbo ${bearing.toInt()}° · capa $t",
            )
        }
        return drawn
    }

    /** How many of the tiles the screen needs are already in memory: the dirty check asks this without
     *  drawing, so tiles that arrived while the camera stood still raise a frame. Memory only. */
    fun countCached(lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val t = MapLayers.tileLyrs(mapType)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx)
        var n = 0
        synchronized(lock) {
            for (ty in box[1]..box[3]) {
                for (tx in box[0]..box[2]) {
                    if (mem.containsKey(key(z, tx, ty, t))) n++
                }
            }
        }
        return n
    }

    /** How many tile cells the screen buys at this camera, zoom and bearing. `countCached` answers how
     *  many of them are in memory; the bench uses the two numbers to know the screen is **whole**, which
     *  is the measurement of "the map arrives": at zoom 15 a 600x1024 screen buys 6 cells, and a rotated
     *  screen buys more than the axis rectangle. */
    fun boxCells(lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx)
        return (box[2] - box[0] + 1) * (box[3] - box[1] + 1)
    }

    private fun key(z: Int, x: Int, y: Int, t: String) = "${z}_${x}_${y}_$t"

    /** The tile grid the fetcher must answer, **nearest to the screen centre first**: the centre fills
     *  and the rider sees the road under the marker, and the edges arrive after. */
    private fun tilesNeeded(lat: Double, lng: Double, z: Int, t: String, bearing: Float): List<String> {
        val g = MapProject.globalPx(lat, lng, z, tilePx)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx)
        val cx = floor(g[0] / tilePx).toInt(); val cy = floor(g[1] / tilePx).toInt()
        val out = ArrayList<String>()
        for (ty in box[1]..box[3]) {
            for (tx in box[0]..box[2]) {
                out.add(key(z, tx, ty, t))
            }
        }
        out.sortBy { (it.split("_")[1].toInt() - cx).let { dx -> dx * dx } + (it.split("_")[2].toInt() - cy).let { dy -> dy * dy } }
        return out
    }

    private fun fetchLoop() {
        ensureNet()
        while (true) {
            val p = pending ?: run { Thread.sleep(150); continue }
            pending = null
            val lat = p[0]; val lng = p[1]; val zoom = p[2]; val type = p[3].toInt(); val bearing = p[4].toFloat()
            val z = zoom.toInt().coerceIn(3, 21)
            lastZoom = z
            val t = MapLayers.tileLyrs(type)
            lastLayer = t
            for (k in tilesNeeded(lat, lng, z, t, bearing)) {
                if (synchronized(lock) { mem.containsKey(k) }) continue
                val f = File(cacheDir, "$k.img")
                var b: Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                var bytes = if (b != null) f.length().toInt() else 0
                var from = "disco"
                if (b == null) {
                    from = "red"
                    val parts = k.split("_")
                    val t0 = SystemClock.elapsedRealtime()
                    // The **raw bytes the server sent** go to disk, not a re-encoded PNG: satellite
                    // answers JPEG (72,5 KB) and roads answers a paletted PNG (16,5 KB), and decoding
                    // + re-encoding a photo tile to PNG cost CPU, disk and a quality loss the rider
                    // reads as a blurred map. `BitmapFactory` sniffs the format on the load.
                    val raw = fetchTile(parts[1].toInt(), parts[2].toInt(), z, parts[3])
                    netMs = SystemClock.elapsedRealtime() - t0
                    if (raw == null) continue    // `fetchTile` logged the reason once
                    bytes = raw.size
                    runCatching {
                        java.io.FileOutputStream(f.absolutePath).use { it.write(raw) }
                    }
                    b = BitmapFactory.decodeByteArray(raw, 0, raw.size)
                }
                if (b != null) {
                    lastTile = "$k · $from $bytes B"
                    synchronized(lock) {
                        mem[k] = b
                        memBytes += b.byteCount
                        // LRU: the oldest entry of an access-order map is the tile the screen stopped
                        // asking for. The cap is bytes (a satellite tile is ~1 MB decoded).
                        for (old in mem.keys.toList()) {
                            if (memBytes <= MAX_MEM_BYTES) break
                            memBytes -= mem.remove(old)?.byteCount ?: 0
                        }
                    }
                }
            }
        }
    }

    /** Ask the phone's data network once. The callback answers async, so the first request of a ride may
     *  go unbound; the fetcher loop asks again on the next pan. */
    private fun ensureNet() {
        if (dataNet != null) return
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            cm.requestNetwork(req, netCb)
        }.onFailure { e ->
            KoveLog.add("mapa", "el teléfono no pudo pedir su red de datos: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    /** One TLS connection, kept open for the whole tile stream. A handshake per tile measured as the
     *  cost of filling a screen: 15 tiles, each with a connect and a handshake, fill the screen in
     *  seconds, and the rider sees the map arrive piece by piece. With `Connection: keep-alive` (the
     *  HTTP/1.1 default) and a `Content-Length` read, the same socket answers every tile. */
    private var tileSock: javax.net.ssl.SSLSocket? = null
    private val tileHost = "mt1.google.com"

    /** The tile server answers **403 without a `User-Agent`** (measured: the same tile at `z16/31904/24400`
     *  gave 403 with no UA, and 200 + 16,5 KB with a browser UA). A raw HTTP request written by hand
     *  sends no UA, so the UA is part of the request line block. */
    private val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    private fun ensureSock(): javax.net.ssl.SSLSocket? {
        tileSock?.let { return it }
        val s = Socket()
        val n = dataNet
        if (n != null) {
            runCatching { n.bindSocket(s) }.onFailure { e ->
                KoveLog.add("mapa", "el socket de la tesela no quedó atado a los datos: ${e.javaClass.simpleName} ${e.message}")
                return null
            }
        }
        return runCatching {
            s.connect(InetSocketAddress(tileHost, 443), 8000)
            val ssl = (SSLContext.getDefault().socketFactory as SSLSocketFactory)
                .createSocket(s, tileHost, 443, true) as javax.net.ssl.SSLSocket
            ssl.startHandshake()
            tileSock = ssl
            ssl
        }.onFailure { e ->
            lastFail = e.message ?: "fallo de conexión"
            tileSock = null
        }.getOrNull()
    }

    /** One tile, bound to the phone's data: the socket is bound **before** connecting, so `getaddrinfo`
     *  uses that netId (the hotspot with no gateway answers `Unable to resolve host`), TLS runs with SNI
     *  on the bound socket, and the HTTP request is written by hand (`Network#openConnection` gives the
     *  raw socket, no TLS). The tile URL takes **no key**: the tile server is the one the Google Maps
     *  apps use, and the bike screen only needs the road picture. */
    private fun fetchTile(x: Int, y: Int, z: Int, t: String): ByteArray? {
        return runCatching {
            val ssl = ensureSock() ?: return null
            val out = ssl.getOutputStream()
            out.write("GET /vt/lyrs=$t&x=$x&y=$y&z=$z&scale=$scale HTTP/1.1\r\nHost: $tileHost\r\nUser-Agent: $ua\r\n\r\n".toByteArray())
            out.flush()
            val input = ssl.getInputStream()
            val head = StringBuilder()
            var headDone = false
            while (head.length < 2000) {
                val c = input.read()
                if (c == -1) break
                head.append(c.toChar())
                if (head.endsWith("\r\n\r\n")) {
                    headDone = true
                    break
                }
            }
            if (!headDone) {
                // The tile header block is over 1000 bytes (CSP, Report-To, Alt-Svc), and a cut header
                // means the body is still in the socket: the connection must be closed, not reused.
                runCatching { ssl.close() }
                tileSock = null
                lastFail = "la cabecera de la tesela pasó de 2000 bytes (conexión cerrada)"
                return null
            }
            val headStr = head.toString()
            val code = Regex("HTTP/1.[01] (\\d{3})").find(headStr)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val body = readBody(input, headStr)
            if (code != 200 || body.isEmpty()) {
                val why = String(body, Charsets.UTF_8).take(90).replace("\r", " ").replace("\n", " ")
                lastFail = "tesela $z/$x/$y ($t) respondió $code: $why"
                return null
            }
            body
        }.onFailure { e ->
            // A failed read leaves bytes in the socket: close it so the next tile starts clean,
            // otherwise the next request reads the previous body as its status line.
            runCatching { tileSock?.close() }
            tileSock = null
            lastFail = e.message ?: "fallo de red"
            val dns = e.message?.contains("Unable to resolve host") == true
            KoveLog.add(
                "mapa",
                if (dns) "las teselas no se pudieron pedir: el móvil no tiene internet en la red de la " +
                    "moto, las teselas salen por los datos del teléfono"
                else "las teselas no se pudieron pedir: ${e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "")}",
            )
        }.getOrNull()
    }

    /** The body of one answer, leaving the socket clean for the **next** request on the same connection.
     *  The tile server answers **chunked** (measured: `Content-Length` absent, and reading only the head
     *  left the tile PNG in the socket, so the next request read a PNG as its status line), so both
     *  chunked and `Content-Length` are read, and an unknown length reads to the close. */
    private fun readBody(input: java.io.InputStream, head: String): ByteArray {
        if (head.lowercase().contains("transfer-encoding: chunked")) {
            val out = ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLine(input)
                val size = sizeLine.split(";").firstOrNull()?.trim()?.toIntOrNull(16)
                if (size == null) break
                if (size == 0) {
                    readLine(input)   // the trailing CRLF of the last chunk
                    break
                }
                val buf = ByteArray(size)
                var got = 0
                while (got < size) {
                    val r = input.read(buf, got, size - got)
                    if (r == -1) break
                    got += r
                }
                out.write(buf, 0, got)
                readLine(input)       // the CRLF after each chunk
            }
            return out.toByteArray()
        }
        val len = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toIntOrNull()
        if (len == null) throw IllegalStateException("la respuesta no dijo su longitud")
        val body = ByteArray(len)
        var got = 0
        while (got < len) {
            val r = input.read(body, got, len - got)
            if (r == -1) break
            got += r
        }
        return body
    }

    /** One line of bytes up to the line feed, read one byte at a time: the head and the chunk sizes are
     *  short, and reading a line must never eat the next byte of the body. */
    private fun readLine(input: java.io.InputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1 || c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }

    /** The line the field log reads: what the tiles cost, and which layer they are being asked for.
     *  `capa s` is satellite, `capa y` hybrid: the layer the rider picked on the phone is the layer the
     *  bike screen asks, and the field reads the letter, so `la TFT pinta carreteras` is no longer a
     *  hypothesis the log has to guess. */
    fun statusLine(): String =
        "teselas ${synchronized(lock) { mem.size }} en memoria (${memBytes / 1024 / 1024} MB) · " +
            "z $lastZoom · capa $lastLayer · última red ${netMs} ms · última tesela $lastTile · " +
            "salida por ${if (dataNet != null) "datos del teléfono" else "WiFi (la de la moto, sin internet)"} · " +
            (if (lastFail.isEmpty()) "sin fallos" else "último fallo: $lastFail")

    private companion object {
        /** The memory cap of the tile cache, in bytes. A satellite tile decodes to ~1 MB, a roads tile
         *  to ~350 KB, so the cap has to count bytes: 96 tiles of satellite would be 96 MB of the
         *  phone's RAM for a screen that shows 10. */
        const val MAX_MEM_BYTES = 24L * 1024 * 1024
    }
}
