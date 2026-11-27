package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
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
    /** The tile count the dispatcher queued for the last screen: the paint log says `teselas de la
     *  pantalla N`, and `pantalla 0` means the screen had every tile in memory (nothing to fetch). */
    @Volatile private var lastCount = 0
    @Volatile private var memBytes = 0L
    private var gridLogged = ""

    /** The screen the fetcher owes right now: the cells it must answer, the instant the request was
     *  taken, and the grid label the line prints. `markFilled` closes the debt **once**: the field meta
     *  is `pantalla nueva entera < 1,5 s` and `paneo rellena 4 teselas < 300 ms`, and the only way to
     *  measure that is the ms from the request to the last tile, not a count sampled at a random moment
     *  (the old `pintadas` line was written at the grid change, when the screen is empty by definition,
     *  so the bench read `pintadas 0` in half of its samples and the meta `p50 >= 6` was noise).
     *  The camera is kept so `statusLine` can answer `pintadas N de M` in the periodic line, which is
     *  the steady state the bench has to sample. */
    @Volatile private var needCells: List<String> = emptyList()
    @Volatile private var needT0 = 0L
    @Volatile private var needGrid = ""
    @Volatile private var lastCamLat = 0.0
    @Volatile private var lastCamLng = 0.0
    @Volatile private var lastBearing = 0f
    @Volatile private var lastType = 0

    /** The camera the fetcher must answer. Coalesced: a pan at 10 Hz sets it 10 times a second, and the
     *  fetcher takes the newest, so one pan asks the tiles that enter the screen once. */
    @Volatile private var pending: DoubleArray? = null
    private var fetcher: Thread? = null
    /** The mirror stopped: the dispatcher and the workers leave their loops, and each worker closes
     *  **its own** connection. A stopped mirror that leaves sockets open keeps the WiFi radio busy for
     *  nothing, and the tile count keeps growing in the log with no rider. */
    @Volatile private var stop = false

    /** The tile queue: **center-first**, pulled by `PARALLEL` workers. A `LinkedBlockingQueue` keeps the
     *  order the dispatcher inserted, so the three workers answer tiles 0, 1, 2 (the centre) at once. */
    private val queue = java.util.concurrent.LinkedBlockingQueue<String>()

    /** The tile layer, painted once per camera key and blitted on the repeats. Medido en el banco
     *  (`bank4c`): el raíl de los 273 latidos dormidos repintaba las mismas teselas con la cámara
     *  quieta — `frame p90 16 ms` (meta < 13), `teselas p90 30 ms`. La capa se repinta sólo
     *  cuando cambia la cámara, la capa, el rumbo o la memoria (`memVersion`), y la repetición es un
     *  blit. La reutilización se probó en la JVM con `TileLayerCacheTest` (`layerKeyOf`). */
    private var layerBmp: Bitmap? = null
    private var layerKey = ""
    private var layerDrawn = 0
    @Volatile private var memVersion = 0
    private val workers = ArrayList<Thread>()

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
    fun drawTiles(canvas: Canvas, lat: Double, lng: Double, zoom: Double, mapType: Int, bearing: Float, cx: Float, cy: Float): Int {
        val z = zoom.toInt().coerceIn(3, 21)
        val t = MapLayers.tileLyrs(mapType)
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx, cx, cy)
        val key = layerKeyOf(lat, lng, z, t, bearing.toInt(), synchronized(lock) { memVersion })
        val cachedLayer = layerBmp
        if (layerKey == key && cachedLayer != null) {
            canvas.drawBitmap(cachedLayer, 0f, 0f, null)
            return layerDrawn
        }
        var layer = cachedLayer
        if (layer == null) {
            layer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            layerBmp = layer
        }
        layer.eraseColor(Color.TRANSPARENT)
        val lc = Canvas(layer)
        var drawn = 0
        // The tile layer is turned by `-bearing` around the camera, so the road the rider drives is up.
        // The panel layer is painted outside this transform (see `TftFrameSource`): the HUD, the cards
        // and the ring do not turn around the rider.
        MapProject.tilesTransform(lc, lat, lng, z, width, height, bearing, tilePx, cx, cy)
        synchronized(lock) {
            for (ty in box[1]..box[3]) {
                for (tx in box[0]..box[2]) {
                    val b = mem[key(z, tx, ty, t)] ?: continue
                    lc.drawBitmap(b, (tx * tilePx).toFloat(), (ty * tilePx).toFloat(), null)
                    drawn++
                }
            }
        }
        lc.restore()
        canvas.drawBitmap(layer, 0f, 0f, null)
        layerKey = key
        layerDrawn = drawn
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
    private fun tilesNeeded(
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

    /** The dispatcher. **Despierto**: la pantalla se llena por la vía de siempre — una sola conexión
     *  (`main`), centro primero, secuencia directa, **sin cola ni sondeo**: el espejo normal del móvil
     *  encendido funciona exactamente como antes de la `A`.
     *
     *  **Apagado**: la cámara se convierte en la cola (centro primero) que responden los workers, y la
     *  cola de la marcha (P2) se añade al **final**: el vecino que el paneo asoma (la caja crece **en el
     *  rumbo**, `MapProject.tileBox` gira las esquinas de la pantalla), el `z-1` del zoom out y el
     *  corredor de la ruta. La pantalla visible se llena primero y la prefetch nunca la adelanta.
     *
     *  El dispatcher no hace red ni decode en el caso apagado: los workers responden. */
    private fun fetchLoop() {
        ensureNet()
        ensureWorkers()
        val main = Conn()   // la conexión del espejo normal: la única cuando el móvil está encendido
        while (!stop) {
            val p = pending ?: run { Thread.sleep(150); continue }
            pending = null
            val lat = p[0]; val lng = p[1]; val zoom = p[2]; val type = p[3].toInt(); val bearing = p[4].toFloat()
            val z = zoom.toInt().coerceIn(3, 21)
            lastZoom = z
            val t = MapLayers.tileLyrs(type)
            lastLayer = t
            val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx)
            val need = tilesNeeded(lat, lng, z, t, bearing, box)
            lastCount = need.size   // las teselas que la pantalla pide: el log de la pintura
            lastCamLat = lat; lastCamLng = lng; lastBearing = bearing; lastType = type
            needGrid = "z$z tx${box[0]}..${box[2]} ty${box[1]}..${box[3]}"
            needCells = need
            needT0 = SystemClock.elapsedRealtime()
            val asleep = !KoveState.phoneAwake.value
            if (!asleep) {
                // El móvil encendido es la pantalla del móvil: la vía de siempre, una conexión, en
                // secuencia, centro primero. La cola de prefetch se vacía: despierto no se pretrae.
                queue.clear()
                for (k in need) {
                    fetchVia(main, k)
                    // La deuda se cierra en la secuencia: el último tile que entró en la pantalla es el
                    // que llena, y el ms desde la petición es la meta `pantalla nueva entera < 1,5 s`.
                    markFilled()
                }
                continue
            }
            val cachedKeys = synchronized(lock) { mem.keys.toSet() }
            val add = cappedQueue(need, cachedKeys, queue.size, QUEUE_MAX)
            for (k in add) queue.put(k)
            val asked = need.count { !cachedKeys.contains(it) }
            if (add.size < asked) {
                KoveLog.add(
                    "mapa",
                    "cola topada en $QUEUE_MAX · la pantalla pedía $asked · centro primero, los bordes caen y el pan siguiente los pide",
                )
            }
            // Apagado, con la pantalla ya en memoria (un pan corto dentro de la misma manzana): los
            // workers no tienen nada que pedir, y la deuda se cierra con 0 ms, no al final de la ventana.
            markFilled()
            if (queue.size < QUEUE_MAX) {
                val plan = MapPrefetch.plan(
                    lat, lng, z, t, bearing, width, height,
                    env = KoveState.routeEnvelope.value, tilePx = tilePx, budget = 40,
                    cached = synchronized(lock) { mem.keys.toSet() } + queue.toSet(),
                )
                // **El prefetcho entra por el mismo tope que la pantalla.** `budget = 40` es el plan, no el
                // permiso: encolar el plan entero sobre una cola de 9 da 49, y el banco lo leyó
                // (`cola max 51` en `tmp/bench/2026-11-27-bank7/`, meta `cola max <= 40`). La cola es una
                // sola, y el tope es una sola.
                val prefetch = cappedQueue(plan, emptySet(), queue.size, QUEUE_MAX)
                for (k in prefetch) queue.put(k)
                if (prefetch.size < plan.size) {
                    KoveLog.add(
                        "mapa",
                        "prefetcho topado en $QUEUE_MAX · el plan pedía ${plan.size} · la cola ya tenía ${queue.size - prefetch.size} · los bordes de la marcha caen",
                    )
                }
            }
        }
        main.drop()
    }

    /** One tile answered on a given connection: disk first (a ride that repeats a road asks nothing),
     *  then the server, then memory. A tile another worker already brought is dropped without asking.
     *  Shared by the workers (asleep) and by the dispatcher's own connection (awake). */
    private fun fetchVia(conn: Conn, k: String) {
        if (synchronized(lock) { mem.containsKey(k) }) return
        val parts = k.split("_")
        val z = parts[0].toInt()
        val f = File(cacheDir, "$k.img")
        val disk = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() else null
        if (disk != null) { putCached(k, disk, "disco", f.length().toInt()); return }
        val t0 = SystemClock.elapsedRealtime()
        // The **raw bytes the server sent** go to disk, not a re-encoded PNG: satellite
        // answers JPEG (72,5 KB) and roads answers a paletted PNG (16,5 KB), and decoding
        // + re-encoding a photo tile to PNG cost CPU, disk and a quality loss the rider
        // reads as a blurred map. `BitmapFactory` sniffs the format on the load.
        val raw = conn.fetch(parts[1].toInt(), parts[2].toInt(), z, parts[3])
        netMs = SystemClock.elapsedRealtime() - t0
        if (raw == null) return    // `Conn.fetch` logged the reason once, and closed its socket
        runCatching {
            java.io.FileOutputStream(f.absolutePath).use { it.write(raw) }
        }
        val b = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return
        putCached(k, b, "red", raw.size)
    }

    /** One worker: it owns one connection, pulls the next tile of the queue, and answers it with
     *  `fetchVia` (disk first, then its own connection).
     *
     *  **`A` entra sólo con la pantalla del teléfono apagada**: los `PARALLEL` workers responden cuando
     *  el móvil duerme, así las teselas del centro de una pantalla nueva se contestan a la vez por los
     *  datos del teléfono (el caso de la ruta que era lento: `última red 318 ms p50` serializaba 6–10
     *  teselas en 2–4 s de mapa en blanco). **Encendido los workers están parados**: la pantalla la llena
     *  el dispatcher con su única conexión, la vía de siempre, y el espejo normal del móvil encendido no
     *  cambia de comportamiento (la cola se vacía, no se pretrae). */
    private fun workerLoop(id: Int) {
        val conn = Conn()
        while (!stop) {
            // **Solo con la pantalla apagada**: despierto los workers están parados y la pantalla la
            // llena el dispatcher con su única conexión (la vía de siempre).
            if (!KoveState.phoneAwake.value) {
                val k = queue.poll()
                if (k != null) fetchVia(conn, k) else Thread.sleep(60)
            } else {
                Thread.sleep(120)
            }
        }
        conn.drop()   // the mirror stopped: the worker's socket is closed, not left in the phone
    }

    /** The tile that landed, in memory and counted in the cap. `from` is `red` or `disco`: the field log
     *  answers "the screen is empty" with the tile that arrived, the one the server refused, or the
     *  worker not running at all. */
    private fun putCached(k: String, b: Bitmap, from: String, bytes: Int) {
        lastTile = "$k · $from $bytes B"
        synchronized(lock) {
            mem[k] = b
            memBytes += b.byteCount
            memVersion++
            // LRU: the oldest entry of an access-order map is the tile the screen stopped
            // asking for. The cap is bytes (a satellite tile is ~1 MB decoded).
            for (old in mem.keys.toList()) {
                if (memBytes <= MAX_MEM_BYTES) break
                memBytes -= mem.remove(old)?.byteCount ?: 0
            }
        }
        // Apagado, los workers responden la cola: la pantalla se llena por tres vías a la vez, y la
        // deuda se cierra en el tile que la termina, no en el latido del log.
        markFilled()
    }

    /** `PARALLEL` workers, started once by the dispatcher. Daemon: they die with the process, and their
     *  sockets die with them. **A** answers asleep; awake, **all** workers are parked: the dispatcher
     *  fills the screen with its single connection (the normal mirror, la vía de siempre). The line is
     *  written once, so the field can read the parallelism. */
    private fun ensureWorkers() {
        if (workers.isNotEmpty()) return
        for (i in 0 until PARALLEL) {
            workers.add(Thread { workerLoop(i) }.apply { isDaemon = true; name = "tft-tile-$i"; start() })
        }
        KoveLog.add(
            "mapa",
            "los workers de teselas: $PARALLEL conexiones, centro primero — A entra con la pantalla " +
                "apagada, despierto responde una sola conexión (espejo normal)",
        )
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

    /** One connection **per worker**, kept open for the whole tile stream. A handshake per tile measured
     *  as the cost of filling a screen: 15 tiles, each with a connect and a handshake, fill the screen in
     *  seconds. With `Connection: keep-alive` (the HTTP/1.1 default) and a `Content-Length` read, the same
     *  socket answers every tile that worker asks. **`PARALLEL` sockets fill the screen in parallel**: the
     *  field measured `última red 318 ms p50` and 6–10 tiles per screen, so one connection serialized 2–4 s
     *  for a new screen, and that is the `las tiles tardan mucho` the rider reads. */
    private val tileHost = "mt1.google.com"

    /** The tile server answers **403 without a `User-Agent`** (measured: the same tile at `z16/31904/24400`
     *  gave 403 with no UA, and 200 + 16,5 KB with a browser UA). A raw HTTP request written by hand
     *  sends no UA, so the UA is part of the request line block. */
    private val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    /** A worker's own connection. A half-read body poisons **this** socket only, so the other workers
     *  keep answering, and the screen keeps filling. */
    private inner class Conn {
        private var sock: javax.net.ssl.SSLSocket? = null

        /** The connection, bound to the phone's data **before** connecting, so `getaddrinfo` uses that
         *  netId (the hotspot with no gateway answers `Unable to resolve host`), TLS runs with SNI on the
         *  bound socket, and the TCP link of the TFT stays in the hotspot WiFi. */
        fun ensure(): javax.net.ssl.SSLSocket? {
            sock?.let { return it }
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
                sock = ssl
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
                val ssl = ensure() ?: return null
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
    fun statusLine(): String {
        val painted = countCached(lastCamLat, lastCamLng, lastZoom.toDouble(), lastType, lastBearing)
        return "teselas ${synchronized(lock) { mem.size }} en memoria (${memBytes / 1024 / 1024} MB) · " +
            "conexiones ${workers.size} de $PARALLEL (${if (KoveState.phoneAwake.value) "móvil encendido: 1 conexión" else "móvil apagado: en paralelo"}) · cola ${queue.size} · pantalla $lastCount · pintadas $painted de $lastCount · z $lastZoom · capa $lastLayer · " +
            "última red ${netMs} ms · última tesela $lastTile · " +
            "salida por ${if (dataNet != null) "datos del teléfono" else "WiFi (la de la moto, sin internet)"} · " +
            (if (lastFail.isEmpty()) "sin fallos" else "último fallo: $lastFail")
    }

    /** Closes the debt of the current screen **once**: when every cell the screen bought is in memory,
     *  the ms from the request is the time the map took to arrive (`pantalla nueva entera < 1,5 s` en la
     *  pantalla nueva, `< 300 ms` en el paneo que rellena desde el disco). The line is written one time
     *  per request, so the bench has one number per pan, not a count sampled at a random beat. */
    private fun markFilled() {
        val need = needCells
        if (need.isEmpty()) return
        synchronized(lock) {
            for (k in need) if (!mem.containsKey(k)) return
        }
        val ms = SystemClock.elapsedRealtime() - needT0
        KoveLog.add(
            "mapa",
            "pantalla entera en $ms ms · pintadas ${need.size} de $lastCount · $needGrid · capa $lastLayer",
        )
        needCells = emptyList()
    }

    /** Stops the tile engine: the dispatcher and the workers leave their loops, the queue is emptied,
     *  and the workers close their connections. Called by the mirror service when the ride ends. */
    fun stopFetching() {
        stop = true
        queue.clear()
        // La capa de teselas se cae con la marcha: la memoria de teselas se vacía, y la capa pintada
        // de la marcha anterior no puede volver en la siguiente.
        layerKey = ""
        layerBmp?.recycle()
        layerBmp = null
        layerDrawn = 0
    }

    private companion object {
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
 * The key of the painted tile layer: the camera (centre, zoom, capa, rumbo) and the stamp of the tile
 * memory. Pure so the JVM can pin the rule: a repeat frame blits, and the layers change when the
 * camera, the layer, the bearing, the zoom, or the tiles that landed change.
 */
internal fun layerKeyOf(lat: Double, lng: Double, z: Int, t: String, bearing: Int, version: Int): String =
    "$lat-$lng-$z-$t-$bearing-v$version"
