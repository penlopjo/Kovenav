package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.OrtoSource
import es.penlopjo.kovenav.core.MapPrefetch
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
 * **The fetcher is `PARALLEL` connections, not one.** One connection serialized the round trips: a
 *  screen buys 6–10 tiles, `última red 318 ms p50` medido contra la Kove, así que la pantalla nueva
 *  tardaba 2–4 s, y eso es lo que el rider llama `las tiles tardan mucho`. The queue is center-first,
 *  `PARALLEL` workers pull it in parallel, and each worker owns **its own** socket: a half-read body
 *  poisons one connection, not the whole tile stream. The parallelism does not change the order — the
 *  centre tiles go first, and the edges follow, because the queue is the sorted list.
 *
 *  **La `A` entra sólo con el móvil apagado**: encendido, los workers están parados y el dispatcher llena
 *  la pantalla por su única conexión, en secuencia, centro primero — el espejo del móvil encendido hace
 *  exactamente lo que hacía antes. La cola de prefetch (P2) tampoco corre despierto: se vacía.
 *
 * The cache lives in the phone's own files dir, so a ride that repeats a road asks nothing, and the
 * panel paints the map from disk.
 */
/** The tile layer code for the current camera: roads go to the official 2D Tiles API when the
 *  prototype is on (day `m`, night `m-n`, so the stitched grid is not confused across night toggles),
 *  satélite/híbrido/relieve keep the mt1 code unchanged. */
internal fun tileLayer(mapType: Int): String {
    // La ortofoto PNOA no es un `lyrs` de Google: su capa es el WMTS del IGN (`orto`).
    if (mapType == MapLayers.ORTO_MAP_TYPE) return "orto"
    val night = KoveState.nightMode.value
    return if (Tft2DTiles.enabled) Tft2DTiles.layerCode(mapType, night) else MapLayers.tileLyrs(mapType)
}

class TftMapSource(context: Context, val width: Int, val height: Int) {

    internal val cacheDir = File(context.getExternalFilesDir(null), "mapcache/tiles").also { it.mkdirs() }

    /** The tile bitmaps. Guarded by `synchronized(mem)`: the fetcher writes, the composition (main
     *  thread, 30 Hz) reads. A `LinkedHashMap` is not thread-safe.
     *
     *  **Access order = LRU by use.** `drawTiles` asks for the tiles of the screen every frame, so the
     *  tiles the rider is looking at move to the end of the map, and the eviction drops the tiles the
     *  pan left behind, not the tiles the rider is reading. A satellite tile decodes to ~1 MB
     *  (512x512x4), so the cap is **bytes**, not tiles: 24 MB holds the screen plus the ring of tiles a
     *  pan needs, and the rest of the ride comes from disk. */
    internal val mem = java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true)
    internal val lock = Any()
    internal var visibleTiles: Set<String> = emptySet()

    @Volatile internal var lastFail = ""
    @Volatile internal var netMs = 0L
    @Volatile internal var lastZoom = 0
    @Volatile internal var lastLayer = "m"
    /** The last tile the fetcher put in memory, and where it came from: the log has to answer "the
     *  screen is empty" with the tile that arrived, the one the server refused, or the fetcher not
     *  running at all. `última red 0 ms` with no tile name is the fetcher not running. */
    @Volatile internal var lastTile = "ninguna"
    /** The tile count the dispatcher queued for the last screen: the paint log says `teselas de la
     *  pantalla N`, and `pantalla 0` means the screen had every tile in memory (nothing to fetch). */
    @Volatile internal var lastCount = 0
    @Volatile internal var memBytes = 0L
    internal var gridLogged = ""

    /** The screen the fetcher owes right now: the cells it must answer, the instant the request was
     *  taken, and the grid label the line prints. `markFilled` closes the debt **once**: the field meta
     *  is `pantalla nueva entera < 1,5 s` and `paneo rellena 4 teselas < 300 ms`, and the only way to
     *  measure that is the ms from the request to the last tile, not a count sampled at a random moment
     *  (the old `pintadas` line was written at the grid change, when the screen is empty by definition,
     *  so the bench read `pintadas 0` in half of its samples and the meta `p50 >= 6` was noise).
     *  The camera is kept so `statusLine` can answer `pintadas N de M` in the periodic line, which is
     *  the steady state the bench has to sample. */
    @Volatile internal var needCells: List<String> = emptyList()
    @Volatile internal var needT0 = 0L
    @Volatile internal var needGrid = ""
    @Volatile internal var lastCamLat = 0.0
    @Volatile internal var lastCamLng = 0.0
    @Volatile internal var lastBearing = 0f
    @Volatile internal var lastType = 0
    @Volatile internal var lastCentreX = width / 2f
    @Volatile internal var lastCentreY = height / 2f
    private var lastRequestAt = 0L

    /** The camera the fetcher must answer. Coalesced: a pan at 10 Hz sets it 10 times a second, and the
     *  fetcher takes the newest, so one pan asks the tiles that enter the screen once. */
    internal val pending = java.util.concurrent.atomic.AtomicReference<DoubleArray?>(null)
    internal var fetcher: Thread? = null
    /** The mirror stopped: the dispatcher and the workers leave their loops, and each worker closes
     *  **its own** connection. A stopped mirror that leaves sockets open keeps the WiFi radio busy for
     *  nothing, and the tile count keeps growing in the log with no rider. */
    @Volatile internal var stop = false

    /** The tile queue: **center-first**, pulled by `PARALLEL` workers. A `LinkedBlockingQueue` keeps the
     *  order the dispatcher inserted, so the three workers answer tiles 0, 1, 2 (the centre) at once. */
    internal val queue = java.util.concurrent.LinkedBlockingQueue<String>()

    /** The visible grid is stitched without rotation, then moved as one bitmap on each frame. */
    internal var layerBmp: Bitmap? = null
    internal var layerKey = ""
    internal var layerDrawn = 0
    private val mapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    internal var visibleVersion = 0
    internal val workers = ArrayList<Thread>()

    internal val cm = context.getSystemService(ConnectivityManager::class.java)
    @Volatile internal var dataNet: Network? = null
    internal val netCb = object : ConnectivityManager.NetworkCallback() {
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

    /** The fetched tile: 256 px, asked at `scale=2` so the source bitmap is 512 px. The drawn size
     *  is [TftFrameScale.TILE_PX]: the frame shows the same ground span as the phone, not a tile
     *  per 512 px of bike screen. */
    internal val tile = 256
    internal val scale = 2
    internal val tilePx = TftFrameScale.TILE_PX

    /** Ask for the tiles around a camera, **without** touching the network here: the frame source
     *  composes on the main thread, and `NetworkOnMainThreadException` was measured in the bench. */
    fun request(lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float, cx: Float, cy: Float) {
        val z = zoom.toInt().coerceIn(3, 21)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx, cx, cy)
        val visible = tilesNeeded(lat, lng, z, tileLayer(mapType), bearing, box).toSet()
        val now = SystemClock.elapsedRealtime()
        val request = synchronized(lock) {
            val changed = visible != visibleTiles
            visibleTiles = visible
            changed || (now - lastRequestAt >= 1000 && visible.any { !mem.containsKey(it) })
        }
        if (!request) return
        lastRequestAt = now
        pending.set(doubleArrayOf(lat, lng, zoom, mapType.toDouble(), bearing.toDouble(), cx.toDouble(), cy.toDouble()))
        if (fetcher?.isAlive != true) {
            fetcher = Thread { fetchLoop() }.apply { isDaemon = true; start() }
        }
    }

    /** The tiles the frame can paint right now, drawn so the **camera** lands in the middle of the
     *  screen. Memory only (no disk, no network): safe on the main thread at 10 Hz. Tiles that have not
     *  arrived are left as the base background, so the frame is ready and fills as tiles land. */
    fun drawTiles(canvas: Canvas, lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float, cx: Float, cy: Float): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val t = tileLayer(mapType)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx, cx, cy)
        val layerWidth = (box[2] - box[0] + 1) * tilePx
        val layerHeight = (box[3] - box[1] + 1) * tilePx
        synchronized(lock) {
            val key = layerKeyOf(z, t, box, visibleVersion)
            if (layerKey != key || layerBmp == null) {
                tftTrace("KoveNav TFT mosaic rebuild") {
                    var layer = layerBmp
                    if (layer == null || layer.width != layerWidth || layer.height != layerHeight) {
                        layer?.recycle()
                        layer = createBitmap(layerWidth, layerHeight, Bitmap.Config.ARGB_8888)
                        layerBmp = layer
                    }
                    layer.eraseColor(Color.TRANSPARENT)
                    val lc = Canvas(layer)
                    var drawn = 0
                    for (ty in box[1]..box[3]) {
                        for (tx in box[0]..box[2]) {
                            val b = mem[key(z, tx, ty, t)] ?: continue
                            // The source bitmap is the fetched 512 px (256 @ scale=2); the drawn size is
                            // [TftFrameScale.TILE_PX], so the layer stitches tiles at the size the
                            // frame wants, and the downscale keeps the text sharp.
                            val dstX = (tx - box[0]) * tilePx
                            val dstY = (ty - box[1]) * tilePx
                            lc.drawBitmap(b, android.graphics.Rect(0, 0, b.width, b.height), android.graphics.Rect(dstX, dstY, dstX + tilePx, dstY + tilePx), null)
                            drawn++
                        }
                    }
                    layerKey = key
                    layerDrawn = drawn
                }
            }
        }
        val center = MapProject.globalPx(lat, lng, z, tilePx)
        MapProject.localTransform(canvas, bearing, cx, cy)
        tftTrace("KoveNav TFT mosaic blit") {
            canvas.drawBitmap(
                checkNotNull(layerBmp),
                (box[0].toDouble() * tilePx - center[0]).toFloat(),
                (box[1].toDouble() * tilePx - center[1]).toFloat(),
                mapPaint,
            )
        }
        canvas.restore()
        val grid = "z$z tx${box[0]}..${box[2]} ty${box[1]}..${box[3]}"
        if (grid != gridLogged) {
            gridLogged = grid
            KoveLog.add(
                "mapa",
                "teselas en pantalla: $grid · pintadas $layerDrawn · centro $lat $lng · " +
                    "rumbo ${bearing.toInt()}° · capa $t",
            )
        }
        return layerDrawn
    }

    /** How many of the tiles the screen needs are already in memory: the dirty check asks this without
     *  drawing, so tiles that arrived while the camera stood still raise a frame. Memory only. */
    fun countCached(lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float,
                    cx: Float = width / 2f, cy: Float = height / 2f): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val t = tileLayer(mapType)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx, cx, cy)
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

    internal fun key(z: Int, x: Int, y: Int, t: String) = "${z}_${x}_${y}_$t"

    /** The tile grid the fetcher must answer, **nearest to the screen centre first**: the centre fills
     *  and the rider sees the road under the marker, and the edges arrive after. */
    internal fun tilesNeeded(
        lat: Double,
        lng: Double,
        z: Int,
        t: String,
        bearing: Float,
        box: IntArray,
    ): List<String> {
        val g = MapProject.globalPx(lat, lng, z, tilePx)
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


    /** One connection **per worker**, kept open for the whole tile stream. A handshake per tile measured
     *  as the cost of filling a screen: 15 tiles, each with a connect and a handshake, fill the screen in
     *  seconds. With `Connection: keep-alive` (the HTTP/1.1 default) and a `Content-Length` read, the same
     *  socket answers every tile that worker asks. **`PARALLEL` sockets fill the screen in parallel**: the
     *  field measured `última red 318 ms p50` and 6–10 tiles per screen, so one connection serialized 2–4 s
     *  for a new screen, and that is the `las tiles tardan mucho` the rider reads. */
    internal val tileHost = "mt1.google.com"

    /** The tile server answers **403 without a `User-Agent`** (measured: the same tile at `z16/31904/24400`
     *  gave 403 with no UA, and 200 + 16,5 KB with a browser UA). A raw HTTP request written by hand
     *  sends no UA, so the UA is part of the request line block. */
    internal val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    /** A worker's own connection. A half-read body poisons **this** socket only, so the other workers
     *  keep answering, and the screen keeps filling. */
    internal inner class Conn {
        internal var sock: javax.net.ssl.SSLSocket? = null
        internal var sockHost: String? = null

        /** The connection, bound to the phone's data **before** connecting, so `getaddrinfo` uses that
         *  netId (the hotspot with no gateway answers `Unable to resolve host`), TLS runs with SNI on the
         *  bound socket, and the TCP link of the TFT stays in the hotspot WiFi. */
        fun ensure(host: String = tileHost): javax.net.ssl.SSLSocket? {
            sock?.let { return if (sockHost == host) it else null }
            val s = Socket()
            val n = dataNet
            if (n != null) {
                runCatching { n.bindSocket(s) }.onFailure { e ->
                    KoveLog.add("mapa", "el socket de la tesela no quedó atado a los datos: ${e.javaClass.simpleName} ${e.message}")
                    return null
                }
            }
            return runCatching {
                s.connect(InetSocketAddress(host, 443), 8000)
                val ssl = (SSLContext.getDefault().socketFactory as SSLSocketFactory)
                    .createSocket(s, host, 443, true) as javax.net.ssl.SSLSocket
                ssl.startHandshake()
                sock = ssl
                sockHost = host
                ssl
            }.onFailure { e ->
                lastFail = e.message ?: "fallo de conexión"
                sock = null
            }.getOrNull()
        }

        /** A failed read leaves bytes in **this** socket: close it so the next tile this worker asks starts
         *  clean, otherwise it reads the previous body as its status line. */
        fun drop() {
            runCatching { sock?.close() }
            sock = null
        }

        /** One tile on this connection. The tile URL takes **no key**: the tile server is the one the Google
         *  Maps apps use, and the bike screen only needs the road picture. */
        fun fetch(x: Int, y: Int, z: Int, t: String): ByteArray? {
            return runCatching {
                // La ortofoto es WMTS del IGN; el resto de capas, el servidor de teselas de Google.
                val orto = t == "orto"
                val ssl = ensure(if (orto) OrtoSource.HOST else tileHost) ?: return null
                val out = ssl.getOutputStream()
                val req = if (orto) {
                    "GET ${OrtoSource.tilePath(z, x, y)} HTTP/1.1\r\nHost: ${OrtoSource.HOST}\r\nUser-Agent: $ua\r\n\r\n"
                } else {
                    "GET /vt/lyrs=$t&x=$x&y=$y&z=$z&scale=$scale HTTP/1.1\r\nHost: $tileHost\r\nUser-Agent: $ua\r\n\r\n"
                }
                out.write(req.toByteArray())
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
                    // means the body is still in **this** socket: the connection is closed, not reused.
                    drop()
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
                drop()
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
    }


    /** The line the field log reads: what the tiles cost, and which layer they are being asked for.
     *  `capa s` is satellite, `capa y` hybrid: the layer the rider picked on the phone is the layer the
     *  bike screen asks, and the field reads the letter, so `la TFT pinta carreteras` is no longer a
     *  hypothesis the log has to guess. */
    fun statusLine(): String {
        val painted = countCached(lastCamLat, lastCamLng, lastZoom.toDouble(), lastType, lastBearing, lastCentreX, lastCentreY)
        return "teselas ${synchronized(lock) { mem.size }} en memoria (${memBytes / 1024 / 1024} MB) · " +
            "conexiones ${workers.size} de $PARALLEL (${if (KoveState.tftPath.value == MirrorPathGate.PINTADO) "pintado vivo, móvil ${if (KoveState.phoneAwake.value) "encendido" else "apagado"}: en paralelo" else "espejo: el motor espera"}) · cola ${queue.size} · pantalla $lastCount · pintadas $painted de $lastCount · z $lastZoom · capa $lastLayer · " +
            "última red ${netMs} ms · última tesela $lastTile · " +
            "salida por ${if (dataNet != null) "datos del teléfono" else "WiFi (la de la moto, sin internet)"} · " +
            (if (lastFail.isEmpty()) "sin fallos" else "último fallo: $lastFail")
    }


    internal companion object {
        /** The memory cap of the tile cache, in bytes. A satellite tile decodes to ~1 MB, a roads tile
         *  to ~350 KB, so the cap has to count bytes: 96 tiles of satellite would be 96 MB of the
         *  phone's RAM for a screen that shows 10. */
        const val MAX_MEM_BYTES = 24L * 1024 * 1024
        /** The tile connections in parallel. Medido: una sola conexión serializa 6–10 teselas de
         *  pantalla a 318 ms p50, así que la pantalla nueva tarda 2–4 s. Tres conexiones al mismo
         *  servidor (el que usan las apps de Maps, y los navegadores abren 6) llenan la pantalla en
         *  una tanda, centro primero. */
        const val PARALLEL = 3
        /** The queue budget. Medido en el banco (`bank4c`): una pantalla entera a z alto pide 50
         *  teselas, y la cola llegó a 50 — por encima del presupuesto que la app prometía (`cola < 40`).
         *  La cola topa en 40, **centro primero**: las teselas que caen son los bordes lejanos, y los
         *  panes siguientes los piden de nuevo. La deuda `pintadas N de M` sólo se cierra cuando la
         *  pantalla entera está en memoria, así que la medida no se marea con la cola topada. */
        const val QUEUE_MAX = 40
    }
}

/**
 * The queue cap, center-first: of the tiles the screen asks for, take the ones not cached and not
 * already queued, at most `max - existing`. Pure (no Android) so the JVM can pin the budget — the
 * bank measured `cola max 50` against a promise of `< 40`.
 */
internal fun cappedQueue(need: List<String>, cached: Set<String>, existing: Int, max: Int): List<String> {
    val room = (max - existing).coerceAtLeast(0)
    return need.filter { !cached.contains(it) }.take(room)
}

/**
 * The stitched grid's key: zoom, layer, tile box and visible-memory version. Camera and bearing
 * move the stitched layer without rebuilding it.
 */
internal fun layerKeyOf(z: Int, t: String, box: IntArray, version: Int): String =
    "$z-$t-${box.joinToString("-")}-v$version"
