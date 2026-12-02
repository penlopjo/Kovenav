package es.penlopjo.kovenav.mirror

import android.net.Network
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapLayers
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import org.json.JSONObject

/**
 * **Prototipo.** La API oficial de Google 2D Tiles (`tile.googleapis.com`) para las teselas de
 * carreteras: día y noche (estilo dark que se mide en `tmp/bench/2026-12-02-night-tiles/`).
 *
 * Por qué: el camino pintado usa las teselas de `mt1.google.com` (endpoint informal, sin estética de
 * noche). La API oficial sirve el roadmap día y noche, y también lo verifica el test de campo.
 * Satélite, híbrido y relieve NO se sirven por esta API (EEA: 403, y `hybrid` ni existe); esos siguen
 * con `mt1`.
 *
 * **Prototipo, no migración**: una conexión por petición (sin keep-alive), una sesión por modo cacheada
 * en memoria, sin persistencia en disco. Está detrás de [enabled]: ponerlo a `false` vuelve la vía al
 * `mt1` de siempre, sin tocar el código.
 */
internal object Tft2DTiles {
    internal const val HOST = "tile.googleapis.com"
    internal const val DAY_KEY = "m-2d"
    /** Cache key for night tiles. ``m-2d-n2`` (not ``m-2d-n``) because the first ``m-2d-n`` tiles
     *  on disk were cached with a broken style (day look); bumping the key forces a fresh fetch. */
    internal const val NIGHT_KEY = "m-2d-n2"

    /** Prototype switch: `true` = roads go to the official API, `false` = roads back to mt1. */
    @Volatile internal var enabled = true

    /**
     * The dark style, measured at z16/31904/24400 (avg RGB ~42,53,69): base #242f3e, roads #38414e,
     * water #17263c, road labels soft grey on navy with a dark stroke, POI off.
     *
     * Only these elementTypes are accepted by the API. Verified on device (tile probes):
     * `elementType=highway` (any featureType), `elementType=road`, `elementType=stroke`,
     * `labels.icon.fill`/`labels.icon.stroke` and `poi.fill` each make the whole session render the
     * day style, and `highways` (plural) does too. POI markers are also not rendered by this style —
     * the poi `visibility:off` styler is accepted but silently ignored (byte-identical tile).
     * The warm-tan highway of the old exploratory session (#746855) is therefore not achievable
     * here; the roads stay grey (#38414e).
     */
    private const val NIGHT_STYLES =
        """[{"elementType":"geometry","stylers":[{"color":"#242f3e"}]},{"featureType":"road","elementType":"geometry","stylers":[{"color":"#38414e"}]},{"featureType":"water","elementType":"geometry","stylers":[{"color":"#17263c"}]},{"elementType":"labels.text.fill","stylers":[{"color":"#94a0b6"}]},{"elementType":"labels.text.stroke","stylers":[{"color":"#3a4557"}]},{"featureType":"poi","elementType":"geometry","stylers":[{"visibility":"off"}]}]"""

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    internal class Session(val token: String, val expiresAtMs: Long)

    private val sessionLock = Any()
    private var daySession: Session? = null
    private var nightSession: Session? = null

    /** The tile key this layer uses: the night mode changes the tile content, so the key has to.
     *  Satélite/híbrido/relieve keep their mt1 key unchanged. */
    fun layerCode(mapType: Int, night: Boolean): String {
        val t = MapLayers.tileLyrs(mapType)
        if (t != "m") return t
        return if (night) NIGHT_KEY else DAY_KEY
    }

    /** Whether this layer goes through the official API (roads only: satellite/hybrid/terrain do not
     *  exist or are not served there). */
    fun isRoadmapLayer(t: String): Boolean = t == DAY_KEY || t == NIGHT_KEY


    /** A live session for the requested mode, re-created when it nears its expiry or has errored.
     *  The caller is on a worker thread; creation may block a few hundred ms. Never prints the token. */
    fun session(night: Boolean, net: Network?): String? {
        synchronized(sessionLock) {
            val cur = if (night) nightSession else daySession
            if (cur != null && System.currentTimeMillis() < cur.expiresAtMs - 60_000) return cur.token
            val sess = createSession(night, net) ?: return null
            if (night) nightSession = sess else daySession = sess
            KoveLog.add("mapa", "sesión 2D Tiles lista (${if (night) "noche" else "día"}) · vence en " +
                "${(sess.expiresAtMs - System.currentTimeMillis()) / 60_000} min")
            return sess.token
        }
    }

    private fun createSession(night: Boolean, net: Network?): Session? {
        val body = if (night) {
            """{"mapType":"roadmap","language":"es-ES","region":"ES","styles":$NIGHT_STYLES}"""
        } else {
            """{"mapType":"roadmap","language":"es-ES","region":"ES"}"""
        }
        val key = es.penlopjo.kovenav.BuildConfig.MAPS_API_KEY
        val raw = request(net, "POST", "/v1/createSession?key=$key", body) ?: return null
        return runCatching {
            // `request` already stripped the head: the body is a small ASCII JSON.
            val json = JSONObject(String(raw, Charsets.UTF_8))
            val expiry = json.getLong("expiry")
            Session(json.getString("session"), expiry * 1000L)
        }.onFailure { e ->
            KoveLog.add("mapa", "la sesión 2D Tiles no se pudo leer: ${e.javaClass.simpleName}")
        }.getOrNull()
    }

    /** One tile, one connection, one GET. Raw bytes or null (the failure is logged by `request`). */
    fun fetchTile(net: Network?, z: Int, x: Int, y: Int, night: Boolean): ByteArray? {
        val key = es.penlopjo.kovenav.BuildConfig.MAPS_API_KEY
        val token = session(night, net) ?: return null
        val bytes = request(net, "GET", "/v1/2dtiles/$z/$x/$y?session=$token&key=$key", null) ?: return null
        // The response is the PNG itself; `request` already returns only the body.
        if (bytes.size < 100) {
            KoveLog.add("mapa", "la tesela 2D Tiles vino vacía o truncada (${bytes.size} B)")
            return null
        }
        return bytes
    }

    // The wire: a fresh, bound socket per call. Calling is infrequent, so reading to the close is
    // simpler than parsing chunked/length here. The connection is closed after every call.
    private fun request(net: Network?, method: String, pathAndQuery: String, body: String?): ByteArray? {
        val socket = Socket()
        try {
            net?.let {
                runCatching { it.bindSocket(socket) }.onFailure { e ->
                    KoveLog.add("mapa", "la conexión 2D Tiles no quedó atada a los datos: ${e.javaClass.simpleName}")
                }
            }
            socket.connect(InetSocketAddress(HOST, 443), 8000)
            val ssl = (SSLContext.getDefault().socketFactory as SSLSocketFactory)
                .createSocket(socket, HOST, 443, true) as javax.net.ssl.SSLSocket
            ssl.startHandshake()
            ssl.setSoTimeout(30_000)
            val out = ssl.getOutputStream()
            val head = StringBuilder()
            head.append("$method ")
            head.append(pathAndQuery.substringBefore('?'))
            val query = pathAndQuery.substringAfter('?', "")
            if (query.isNotEmpty()) head.append("?$query")
            head.append(" HTTP/1.1\r\n")
            head.append("Host: $HOST\r\nUser-Agent: $UA\r\nConnection: close\r\n")
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                head.append("Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\n")
                head.append("\r\n")
                out.write(head.toString().toByteArray(Charsets.UTF_8))
                out.write(bytes)
            } else {
                head.append("\r\n")
                out.write(head.toString().toByteArray(Charsets.UTF_8))
            }
            out.flush()
            val input = ssl.getInputStream()
            val all = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                all.write(buf, 0, r)
            }
            ssl.close()
            return extractBody(all.toByteArray())
        } catch (e: Exception) {
            runCatching { socket.close() }
            KoveLog.add("mapa", "la conexión 2D Tiles falló: ${e.javaClass.simpleName}: ${e.message}")
            return null
        }
    }

    /** Drop the HTTP head and return the body as raw bytes. Anything that does not parse is the failure. */
    private fun extractBody(raw: ByteArray): ByteArray? {
        val text = String(raw, Charsets.ISO_8859_1)
        val sep = text.indexOf("\r\n\r\n")
        if (sep == -1) return null
        val head = text.substring(0, sep)
        val code = Regex("HTTP/1\\.[01] (\\d{3})").find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (code != 200 && code != 201) {
            KoveLog.add("mapa", "la API 2D Tiles respondió $code (${head.lines().firstOrNull() ?: ""})")
            return null
        }
        return raw.copyOfRange(sep + 4, raw.size)
    }
}
