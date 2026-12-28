package es.penlopjo.kovenav.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * El fetch de AEMET (Todo Fase D, D2). La página de avisos enlaza un `.tar.gz` cuyo nombre lleva
 * una marca de tiempo que AEMET renueva en cada emisión, así que el flujo es: leer la página →
 * sacar el enlace ([discoverUrl], **puro**, probado en JVM) → descargar → descomprimir
 * ([TarGz]) → parsear cada `.geojson` ([AemetAlerts.parse]) → deduplicar.
 *
 * [fetch] es lo único que toca la red (receta D, la misma de [WeatherClient]): timeouts 8 s / 20 s,
 * caché **solo en memoria de 1 h** (los avisos no cambian cada 30 min como la previsión), **sin
 * bucle de reintentos** y `runCatching` → lista vacía con una línea de log `avisos:`. La
 * superficie pinta «sin avisos», nunca un crash.
 */
object AemetAlertClient {

    private const val PAGE = "https://www.aemet.es/es/eltiempo/prediccion/avisos"
    private const val BASE = "https://www.aemet.es"
    private const val UA = "KoveNav/1.0 (rider app; contact: penlopjo.es)"
    private val TAR_LINK = Regex("""(/es/geojson/download/avisos/geojson_\d+\.tar\.gz)""")

    /** Caché en memoria: 1 h (receta D). Al reabrir la app se vuelve a pedir. */
    const val CACHE_TTL_MS = 60 * 60 * 1000L

    /** HTML de la página → URL absoluta del `.tar.gz`. La página es el único índice: si el enlace
     *  no está (la página cambió, o volvió una página de error), `null` y no se inventa nada. */
    fun discoverUrl(pageHtml: String): String? =
        TAR_LINK.find(pageHtml)?.groupValues?.get(1)?.let { BASE + it }

    private var cache: Pair<List<AemetAlerts.Aviso>, Long>? = null

    /**
     * Los avisos vigentes. `force = true` salta la caché (la carta y la sección lo piden al
     * mostrarse, como el tiempo). Lista vacía si no hay red o algo falla (logueado como
     * `avisos:`); la superficie pinta «sin avisos», nunca un crash.
     */
    suspend fun fetch(force: Boolean = false): List<AemetAlerts.Aviso> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!force) {
                cache?.let { (al, at) -> if (now - at < CACHE_TTL_MS) return@withContext al }
            }
            val alerts = runCatching { downloadAndParse() }.getOrNull().orEmpty()
            cache = alerts to now
            KoveLog.add(
                "avisos",
                if (alerts.isEmpty()) "AEMET no respondió" else "${alerts.size} avisos AEMET",
            )
            alerts
        }

    private fun downloadAndParse(): List<AemetAlerts.Aviso>? {
        val page = requestText(PAGE) ?: return null
        val url = discoverUrl(page) ?: return null
        val tar = requestBytes(url) ?: return null
        val files = TarGz.files(TarGz.gunzip(tar))
        val all = ArrayList<AemetAlerts.Aviso>()
        for ((name, bytes) in files) {
            if (!name.endsWith(".geojson")) continue
            all.addAll(AemetAlerts.parse(bytes.toString(Charsets.UTF_8)))
        }
        return AemetAlerts.dedupe(all)
    }

    private fun requestText(url: String): String? = try {
        val c = open(url)
        val code = c.responseCode
        if (code != 200) {
            KoveLog.add("avisos", "AEMET respondió $code")
            null
        } else {
            c.inputStream.bufferedReader().readText()
        }
    } catch (e: Exception) {
        KoveLog.add("avisos", "AEMET no respondió: ${e.message}")
        null
    }

    private fun requestBytes(url: String): ByteArray? = try {
        val c = open(url)
        val code = c.responseCode
        if (code != 200) {
            KoveLog.add("avisos", "el tar de AEMET respondió $code")
            null
        } else {
            c.inputStream.use { it.readBytes() }
        }
    } catch (e: Exception) {
        KoveLog.add("avisos", "el tar de AEMET no respondió: ${e.message}")
        null
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 20000
        c.requestMethod = "GET"
        // Los servidores públicos dan 403 al User-Agent de Java por defecto (receta D).
        c.setRequestProperty("User-Agent", UA)
        return c
    }
}