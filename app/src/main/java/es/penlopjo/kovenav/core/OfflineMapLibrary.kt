package es.penlopjo.kovenav.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Todo T4.1 (P2): la biblioteca **pura** de zonas offline ya descargadas. La persistencia
 * (el `StateFlow` que leen las dos superficies y el JSON atómico en `filesDir`) es tarea de
 * `OfflineMapsStore`, con la misma división que [RouteLibrary] / [RouteLibraryStore].
 *
 * **Un fichero corrupto es una biblioteca vacía**, nunca un crash (la regla de [RouteLibrary.decode]):
 * lo que falte se lee con su default. Leer es generoso, escribir estricto.
 *
 * Aquí sólo vive lo **persistente**: qué zonas tienen ya su `.map` en disco. El progreso y el
 * error de una descarga son estados transitorios que gestiona el flujo de descarga (P3); no se
 * guardan en disco.
 */
object OfflineMapLibrary {

    /** Una zona ya descargada: su slug de BBBike, el tamaño del `.map` y cuándo se bajó. */
    data class DownloadedZone(val slug: String, val bytes: Long, val downloadedAt: Long)

    /** La biblioteca: las zonas descargadas. Vacía = nada disponible sin red. */
    data class OfflineLibrary(val zones: List<DownloadedZone> = emptyList())

    /** ¿La zona [slug] tiene ya su `.map`? Es la puerta que mira el selector (P4). */
    fun isDownloaded(lib: OfflineLibrary, slug: String): Boolean =
        lib.zones.any { it.slug == slug }

    /** El registro de una zona descargada, o null si no lo hay. */
    fun bySlug(lib: OfflineLibrary, slug: String): DownloadedZone? =
        lib.zones.firstOrNull { it.slug == slug }

    /** Marca una zona como descargada (**upsert por slug**: volver a bajarla sustituye al
     *  registro anterior y la pasa al final, como la biblioteca sustituye una ruta por nombre). */
    fun markDownloaded(lib: OfflineLibrary, zone: DownloadedZone): OfflineLibrary {
        val rest = lib.zones.filterNot { it.slug == zone.slug }
        return OfflineLibrary(rest + zone)
    }

    /** Olvida una zona (el rider borró su `.map`, o la descarga se canceló). */
    fun remove(lib: OfflineLibrary, slug: String): OfflineLibrary =
        OfflineLibrary(lib.zones.filterNot { it.slug == slug })

    /** **El disco manda**: una zona cuyo `.map` ya no existe deja de estar descargada (el rider
     *  la borró, o la descarga no terminó). Pura —`hasMap` se inyecta— para que la regla sea
     *  testeable en JVM; el store le pasa `{ mapFile(it).exists() }` al arrancar. */
    fun reconcile(lib: OfflineLibrary, hasMap: (String) -> Boolean): OfflineLibrary =
        OfflineLibrary(lib.zones.filter { hasMap(it.slug) })

    fun encode(lib: OfflineLibrary): String {
        val arr = JSONArray()
        lib.zones.forEach { z ->
            arr.put(
                JSONObject()
                    .put("slug", z.slug)
                    .put("bytes", z.bytes)
                    .put("downloadedAt", z.downloadedAt),
            )
        }
        return JSONObject().put("zones", arr).toString()
    }

    /** Lee la biblioteca. **Un fichero corrupto es una biblioteca vacía**, no un crash (el log
     *  lo dice la capa que llama, y el fichero **no se borra**). Una zona sin slug se descarta;
     *  el resto se queda: leer es generoso. */
    fun decode(text: String): OfflineLibrary {
        if (text.isBlank()) return OfflineLibrary()
        return try {
            val root = JSONObject(text)
            val arr = root.optJSONArray("zones") ?: JSONArray()
            val zones = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val slug = o.optString("slug")
                if (slug.isEmpty()) return@mapNotNull null
                DownloadedZone(slug, o.optLong("bytes"), o.optLong("downloadedAt"))
            }
            OfflineLibrary(zones)
        } catch (_: Exception) {
            OfflineLibrary()
        }
    }
}