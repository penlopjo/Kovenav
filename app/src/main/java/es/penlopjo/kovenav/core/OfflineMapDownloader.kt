package es.penlopjo.kovenav.core

import android.content.Context
import es.penlopjo.kovenav.core.OfflineMapLibrary.DownloadedZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Todo T4.1 (P3b): la descarga del `.map` de una zona — HTTP (receta D), espacio libre,
 * verificación md5, extracción y registro. Corre en [Dispatchers.IO]; quien lo llama (el FGS,
 * P3b2) pinta el progreso por [onProgress] y dice la línea de la puerta (hard rule 5).
 *
 * **El espacio libre se comprueba antes de streaming**: el zip y el `.map` extraído deben caber
 * (medido: el `.map` pesa ~1,3× el zip, o sea ~2,3× los dos; [SPACE_FACTOR] deja margen). Si no
 * hay, se para con una línea de log — no se deja una zona a medias. La descarga es **una vez por
 * petición** (BBBike vive de donaciones): sin reintentos ni scraping.
 *
 * Es pegamento Android/red, como [WeatherClient]: no se testea en JVM. Lo puro (la biblioteca,
 * el reconcile, el catálogo) ya está cubierto en [OfflineMapLibrary] y [OfflineZones].
 */
object OfflineMapDownloader {

    private const val TAG = "mapas offline"
    private const val UA = "KoveNav/1.0 (rider app; contact: penlopjo.es)"

    /** Margen sobre la ratio medida (~2,3× el zip) para reservar zip + `.map` + aire. */
    private const val SPACE_FACTOR = 3

    private const val CHUNK = 64 * 1024

    /**
     * Descarga la zona [slug] y la registra cuando llega. [onProgress] recibe `(hecho, total)` en
     * bytes para la notificación. Devuelve true si el `.map` ya está en disco; cada fallo dice su
     * línea y no deja una zona a medias.
     */
    suspend fun download(
        context: Context,
        slug: String,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Boolean = withContext(Dispatchers.IO) {
        val zone = OfflineZones.bySlug(slug)
        if (zone == null) {
            KoveLog.add(TAG, "descarga: la zona '$slug' no está en el catálogo")
            return@withContext false
        }
        val tmp = File(context.cacheDir, "$slug.zip")
        val map = OfflineMapsStore.mapFile(context, slug)
        try {
            if (!downloadZip(OfflineZones.zipUrl(slug), tmp, onProgress, context)) {
                KoveLog.add(TAG, "'${zone.name}' no respondió la descarga")
                return@withContext false
            }
            val expected = fetchMd5(slug)
            val actual = md5Of(tmp)
            if (expected == null) {
                KoveLog.add(TAG, "'${zone.name}' no trajo .md5: se instala sin comprobar (avísalo)")
            } else if (actual == null || !expected.equals(actual, ignoreCase = true)) {
                KoveLog.add(TAG, "'${zone.name}' no pasó el md5: fichero dañado, no se instala")
                tmp.delete()
                return@withContext false
            }
            map.parentFile?.mkdirs()
            if (!unzipMap(tmp, map)) {
                KoveLog.add(TAG, "'${zone.name}' no trae un .map dentro del zip")
                tmp.delete()
                return@withContext false
            }
            tmp.delete()
            OfflineMapsStore.markDownloaded(
                context, DownloadedZone(slug, map.length(), System.currentTimeMillis()),
            )
            true
        } catch (e: Exception) {
            KoveLog.add(TAG, "descarga de '${zone.name}' falló: ${e.message}")
            tmp.delete()
            false
        }
    }

    /** Baja el zip con progreso; antes del streaming comprueba que quepa (zip + `.map`). */
    private fun downloadZip(
        url: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        context: Context,
    ): Boolean {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
        }
        val code = c.responseCode
        if (code != 200) {
            KoveLog.add(TAG, "el servidor respondió $code al zip")
            c.disconnect()
            return false
        }
        val total = c.contentLengthLong
        if (total > 0) {
            val needed = total * SPACE_FACTOR
            val usable = context.filesDir.usableSpace
            if (usable < needed) {
                KoveLog.add(
                    TAG,
                    "espacio insuficiente: hacen ~${needed / 1_048_576} MB y quedan ${usable / 1_048_576} MB",
                )
                c.disconnect()
                return false
            }
        }
        c.inputStream.use { input ->
            dest.outputStream().use { out ->
                val buf = ByteArray(CHUNK)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    onProgress(done, total)
                }
            }
        }
        c.disconnect()
        return true
    }

    /** El `.md5` que acompaña al zip: primer token (algunos traen «hash  nombre»). */
    private fun fetchMd5(slug: String): String? {
        val text = fetchText(OfflineZones.md5Url(slug)) ?: return null
        return text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    private fun fetchText(url: String): String? = try {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", UA)
        }
        if (c.responseCode != 200) {
            c.disconnect()
            null
        } else {
            c.inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: Exception) {
        null
    }

    /** md5 del fichero leído en trozos (no se carga entero en memoria). */
    private fun md5Of(file: File): String? = try {
        val md = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(CHUNK)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) {
        null
    }

    /** Saca el primer `.map` del zip a [dest]; false si no trae ninguno. */
    private fun unzipMap(zip: File, dest: File): Boolean {
        ZipInputStream(zip.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".map")) {
                    dest.outputStream().use { out -> zis.copyTo(out) }
                    return true
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return false
    }
}