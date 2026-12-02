package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.MapPrefetch
import es.penlopjo.kovenav.core.MapProject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

/**
 * **El motor de teselas, solo.** Sale de `TftMapSource.kt` por la regla dura 9 de AGENTS.md: el dispatcher,
 * los workers, la lectura del socket (chunked y `Content-Length`), la cola de la pantalla y la salida por
 * datos/WiFi son la red de la pantalla de la moto, y `TftMapSource` queda para la geometría y el dibujo.
 *
 * **La regla que se conserva:** la pantalla visible se llena primero y la prefetch nunca la adelanta; el
 * hueco se llena por disco, y la línea de campo de la pantalla nueva sigue escribiendo un solo número por
 * paneo.
 */
/** The dispatcher. **El pintado pide teselas, el espejo no**: el motor vive sólo cuando el camino pintado está
 *  vivo (`KoveState.tftPath`), con el móvil encendido o apagado. La regla del 2026-11-28 cambió la puerta: `A`
 *  entraba sólo con la pantalla dormida, y el pintado con el móvil encendido se quedó en
 *  `teselas 0 en memoria · z 0 · conexiones 0` (la carta de la moto negra): el pintado compone su cuadro, y ese
 *  cuadro necesita teselas con la pantalla encendida.
 *
 *  **La cola es la pantalla**: la cámara se convierte en la cola (centro primero) que responden los workers, y
 *  la cola de la marcha (P2) se añade al **final**: el vecino que el paneo asoma (la caja crece **en el rumbo**,
 *  `MapProject.tileBox` gira las esquinas de la pantalla), el `z-1` del zoom out y el corredor de la ruta. La
 *  pantalla visible se llena primero y la prefetch nunca la adelanta.
 *
 *  El dispatcher no hace red ni decode: los workers responden. */
internal fun TftMapSource.fetchLoop() {
    ensureNet()
    ensureWorkers()
    var lastPath = KoveState.tftPath.value // la puerta del camino, para escribir la línea una sola vez
    while (!stop) {
        val p = pending.getAndSet(null) ?: run { Thread.sleep(50); continue }
        val lat = p[0]; val lng = p[1]; val zoom = p[2]; val type = p[3].toInt(); val bearing = p[4].toFloat()
        val z = zoom.toInt().coerceIn(3, 21)
        lastZoom = z
        val t = tileLayer(type)
        lastLayer = t
        val box = MapProject.tileBox(lat, lng, z, width, height, bearing, tilePx, p[5].toFloat(), p[6].toFloat())
        val need = tilesNeeded(lat, lng, z, t, bearing, box)
        lastCount = need.size   // las teselas que la pantalla pide: el log de la pintura
        lastCamLat = lat; lastCamLng = lng; lastBearing = bearing; lastType = type
        lastCentreX = p[5].toFloat(); lastCentreY = p[6].toFloat()
        needGrid = "z$z tx${box[0]}..${box[2]} ty${box[1]}..${box[3]}"
        needCells = need
        needT0 = SystemClock.elapsedRealtime()
        val path = KoveState.tftPath.value
        if (path != MirrorPathGate.PINTADO) {
            // **El espejo no pide teselas**: la pantalla de la moto es la pantalla del teléfono, y el motor no
            // tiene cuadro que llenar. La cola se vacía, y la línea se escribe una sola vez por camino.
            queue.clear()
            if (path != lastPath) {
                lastPath = path
                KoveLog.add(
                    "mapa",
                    "el motor de teselas espera: el camino $path no compone cuadro (la TFT espeja la pantalla " +
                        "del móvil), la cola se vacía y los workers no piden",
                )
            }
            Thread.sleep(200)
            continue
        }
        if (lastPath != path) {
            lastPath = path
            KoveLog.add(
                "mapa",
                "el pintado está vivo: el motor de teselas pide con el móvil " +
                    (if (KoveState.phoneAwake.value) "encendido" else "apagado") +
                    " · ${TftMapSource.PARALLEL} conexiones, centro primero",
            )
        }
        // A new viewport replaces queued prefetch; old work must not delay the visible screen.
        queue.clear()
        val cachedKeys = synchronized(lock) { mem.keys.toSet() }
        val add = cappedQueue(need, cachedKeys, queue.size, TftMapSource.QUEUE_MAX)
        for (k in add) queue.put(k)
        val asked = need.count { !cachedKeys.contains(it) }
        if (add.size < asked) {
            KoveLog.add(
                "mapa",
                "cola topada en ${TftMapSource.QUEUE_MAX} · la pantalla pedía $asked · centro primero, los bordes caen y el pan siguiente los pide",
            )
        }
        // Apagado, con la pantalla ya en memoria (un pan corto dentro de la misma manzana): los
        // workers no tienen nada que pedir, y la deuda se cierra con 0 ms, no al final de la ventana.
        markFilled()
        if (queue.size < TftMapSource.QUEUE_MAX) {
            val plan = MapPrefetch.plan(
                lat, lng, z, t, bearing, width, height,
                env = KoveState.routeEnvelope.value, tilePx = tilePx, budget = 40,
                cached = synchronized(lock) { mem.keys.toSet() } + queue.toSet(),
            )
            // **El prefetcho entra por el mismo tope que la pantalla.** `budget = 40` es el plan, no el
            // permiso: encolar el plan entero sobre una cola de 9 da 49, y el banco lo leyó
            // (`cola max 51` en `tmp/bench/2026-11-27-bank7/`, meta `cola max <= 40`). La cola es una
            // sola, y el tope es una sola.
            val prefetch = cappedQueue(plan, emptySet(), queue.size, TftMapSource.QUEUE_MAX)
            for (k in prefetch) queue.put(k)
            if (prefetch.size < plan.size) {
                KoveLog.add(
                    "mapa",
                    "prefetcho topado en ${TftMapSource.QUEUE_MAX} · el plan pedía ${plan.size} · la cola ya tenía ${queue.size - prefetch.size} · los bordes de la marcha caen",
                )
            }
        }
    }
}

/** One tile answered on a given connection: disk first (a ride that repeats a road asks nothing),
 *  then the server, then memory. A tile another worker already brought is dropped without asking.
 *  Lo usan los workers del pintado (la cola, con el móvil encendido o dormido). */
internal fun TftMapSource.fetchVia(conn: TftMapSource.Conn, k: String) {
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
    val t = parts[3]
    val raw = if (Tft2DTiles.enabled && Tft2DTiles.isRoadmapLayer(t)) {
        Tft2DTiles.fetchTile(dataNet, z, parts[1].toInt(), parts[2].toInt(), KoveState.nightMode.value)
    } else {
        conn.fetch(parts[1].toInt(), parts[2].toInt(), z, t)
    }
    netMs = SystemClock.elapsedRealtime() - t0
    if (raw == null) return    // the reason is logged by the fetch that failed
    runCatching {
        java.io.FileOutputStream(f.absolutePath).use { it.write(raw) }
    }
    val b = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return
    putCached(k, b, "red", raw.size)
}

/** One worker: it owns one connection, pulls the next tile of the queue, and answers it with
 *  `fetchVia` (disk first, then its own connection).
 *
 *  **`A` entra con el camino pintado vivo**, no con la pantalla dormida (la regla del 2026-11-28): los
 *  `TftMapSource.PARALLEL` workers responden la cola del pintado, duerma el móvil o esté encendido, así las
 *  teselas del centro de una pantalla nueva se contestan a la vez por los datos del teléfono (el caso de la ruta
 *  que era lento: `última red 318 ms p50` serializaba 6–10 teselas en 2–4 s de mapa en blanco). Con el camino
 *  espejo los workers están parados: la app no compone cuadro. */
internal fun TftMapSource.workerLoop(id: Int) {
    val conn = Conn()
    while (!stop) {
        // **El worker entra con el pintado vivo**: con el espejo no hay cuadro que llenar, y con el pintado hay
        // tres conexiones respondiendo la cola, con la pantalla encendida o dormida.
        if (KoveState.tftPath.value == MirrorPathGate.PINTADO) {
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
internal fun TftMapSource.putCached(k: String, b: Bitmap, from: String, bytes: Int) {
    lastTile = "$k · $from $bytes B"
    synchronized(lock) {
        if (mem.containsKey(k)) return
        mem[k] = b
        memBytes += b.byteCount.toLong()
        val evictions = tileEvictions(mem.entries.map { it.key to it.value.byteCount }, visibleTiles, TftMapSource.MAX_MEM_BYTES)
        if (k in visibleTiles || evictions.any { it in visibleTiles }) visibleVersion++
        for (old in evictions) {
            memBytes -= mem.remove(old)?.byteCount ?: 0
        }
    }
    // El pintado vive y los workers responden la cola: la pantalla se llena por tres vías a la vez, y la
    // deuda se cierra en el tile que la termina, no en el latido del log.
    markFilled()
}

/** `TftMapSource.PARALLEL` workers, started once by the dispatcher. Daemon: they die with the process, and their
 *  sockets die with them. **A** answers while the paint path is live (the phone awake or asleep); in the mirror
 *  path all workers are parked, because the app composes no frame. The line is written once, so the field can
 *  read the parallelism. */
internal fun TftMapSource.ensureWorkers() {
    if (workers.isNotEmpty()) return
    for (i in 0 until TftMapSource.PARALLEL) {
        workers.add(Thread { workerLoop(i) }.apply { isDaemon = true; name = "tft-tile-$i"; start() })
    }
    KoveLog.add(
        "mapa",
        "los workers de teselas: ${TftMapSource.PARALLEL} conexiones, centro primero — A entra con el camino " +
            "pintado vivo (el móvil encendido o dormido), y con el espejo los workers no piden",
    )
}

/** Ask the phone's data network once. The callback answers async, so the first request of a ride may
 *  go unbound; the fetcher loop asks again on the next pan. */
internal fun TftMapSource.ensureNet() {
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
/** The body of one answer, leaving the socket clean for the **next** request on the same connection.
 *  The tile server answers **chunked** (measured: `Content-Length` absent, and reading only the head
 *  left the tile PNG in the socket, so the next request read a PNG as its status line), so both
 *  chunked and `Content-Length` are read, and an unknown length reads to the close. */
internal fun TftMapSource.readBody(input: java.io.InputStream, head: String): ByteArray {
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
internal fun TftMapSource.readLine(input: java.io.InputStream): String {
    val sb = StringBuilder()
    while (true) {
        val c = input.read()
        if (c == -1 || c == '\n'.code) break
        if (c != '\r'.code) sb.append(c.toChar())
    }
    return sb.toString()
}
/** Closes the debt of the current screen **once**: when every cell the screen bought is in memory,
 *  the ms from the request is the time the map took to arrive (`pantalla nueva entera < 1,5 s` en la
 *  pantalla nueva, `< 300 ms` en el paneo que rellena desde el disco). The line is written one time
 *  per request, so the bench has one number per pan, not a count sampled at a random beat. */
internal fun TftMapSource.markFilled() {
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
internal fun TftMapSource.stopFetching() {
    stop = true
    queue.clear()
    // La capa de teselas se cae con la marcha: la memoria de teselas se vacía, y la capa pintada
    // de la marcha anterior no puede volver en la siguiente.
    layerKey = ""
    layerBmp?.recycle()
    layerBmp = null
    layerDrawn = 0
}
