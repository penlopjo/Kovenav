package es.penlopjo.kovenav.core

import android.content.Context
import es.penlopjo.kovenav.core.OfflineMapLibrary.DownloadedZone
import es.penlopjo.kovenav.core.OfflineMapLibrary.OfflineLibrary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Todo T4.1 (P3a): la **persistencia** y el estado de las zonas offline descargadas. Misma
 * división que [RouteLibraryStore]: las reglas puras viven en [OfflineMapLibrary] (testeables en
 * JVM) y aquí está el `StateFlow` que leen las dos superficies (hard rule 3), el JSON atómico en
 * `filesDir` y la comprobación del `.map` en disco.
 *
 * **El disco manda**: al arrancar se olvidan las zonas cuyo `.map` ya no existe
 * ([OfflineMapLibrary.reconcile]) — el rider borró el fichero, o la descarga no terminó. Un JSON
 * corrupto es una biblioteca vacía **y una línea de log**, nunca un crash y nunca un borrón (la
 * regla de [RouteLibraryStore]): el fichero no se toca.
 *
 * Cada puerta dice su línea (hard rule 5). La descarga en sí (HTTP, unzip, md5, aviso de espacio)
 * es **P3b**; este store sólo sabe dónde vive el `.map` y qué ha llegado.
 */
object OfflineMapsStore {

    private const val LIB_FILE = "kovenav-offline-maps.json"
    private const val MAP_DIR = "offline-maps"
    private const val TAG = "mapas offline"

    private val _library = MutableStateFlow(OfflineLibrary())

    /** La biblioteca de zonas descargadas: el selector (P4) y las dos superficies leen el mismo
     *  Flow, así la TFT y el móvil pintan la misma palabra. */
    val library: StateFlow<OfflineLibrary> = _library

    /** Dónde vive el `.map` de [slug] (la descarga P3b escribe aquí; la comprobación en disco lee
     *  aquí). Almacenamiento interno privado: los mapas deben estar siempre disponibles. */
    fun mapFile(context: Context, slug: String): File =
        File(File(context.filesDir, MAP_DIR), "$slug.map")

    /** Carga la biblioteca al arrancar la app y la **reconcilia con el disco**: las zonas sin su
     *  `.map` se olvidan con su línea. Un fichero que no se puede leer deja la biblioteca vacía y
     *  lo dice el log (el rider sabe que no hay mapas, no que la app los olvidó en silencio). */
    fun init(context: Context) {
        val file = File(context.filesDir, LIB_FILE)
        if (!file.exists()) return // primer arranque: nada que cargar, sin línea
        val text = runCatching { file.readText() }.getOrNull()
        if (text == null) {
            KoveLog.add(TAG, "no se pudo leer $LIB_FILE: la biblioteca arranca vacía (el fichero no se toca)")
            return
        }
        val loaded = OfflineMapLibrary.decode(text)
        val kept = OfflineMapLibrary.reconcile(loaded) { mapFile(context, it).exists() }
        _library.value = kept
        val dropped = loaded.zones.size - kept.zones.size
        KoveLog.add(
            TAG,
            if (dropped > 0) {
                "mapas offline leídos: ${kept.zones.size} zona(s) con .map, $dropped olvidada(s) (sin su .map)"
            } else {
                "mapas offline leídos: ${kept.zones.size} zona(s) con .map"
            },
        )
    }

    /** Registra que [zone] ha llegado (lo llama la descarga P3b al terminar): upsert por slug,
     *  escritura atómica y su línea en las palabras que lee el rider (el nombre, no el slug). */
    fun markDownloaded(context: Context, zone: DownloadedZone) {
        persist(context, OfflineMapLibrary.markDownloaded(_library.value, zone))
        val name = OfflineZones.bySlug(zone.slug)?.name ?: zone.slug
        KoveLog.add(TAG, "'$name' descargada (${zone.bytes / 1_048_576} MB)")
    }

    /** Olvida una zona y **borra su `.map`** (el rider liberó espacio). El fichero va primero: si
     *  no se puede borrar, la zona **no** se olvida (seguiría «descargada» sin mapa, y el log lo
     *  dice); si se borra, se quita el registro y se dice la línea. */
    fun remove(context: Context, slug: String) {
        val file = mapFile(context, slug)
        val fileGone = !file.exists() || runCatching { file.delete() }.getOrDefault(false)
        if (!fileGone) {
            KoveLog.add(TAG, "no se pudo borrar el .map de '$slug': la zona sigue descargada")
            return
        }
        persist(context, OfflineMapLibrary.remove(_library.value, slug))
        val name = OfflineZones.bySlug(slug)?.name ?: slug
        KoveLog.add(TAG, "'$name' borrada: espacio liberado")
    }

    /** Escribe el temporal y renombra: un proceso muerto a mitad deja la biblioteca de antes (la
     *  misma escritura atómica que [RouteLibraryStore]). Si todo falla, el log lo dice y el estado
     *  en memoria queda actualizado (el rider ve su biblioteca en esta sesión). */
    private fun persist(context: Context, lib: OfflineLibrary) {
        _library.value = lib
        val dir = context.filesDir
        val file = File(dir, LIB_FILE)
        val tmp = File(dir, "$LIB_FILE.tmp")
        val text = OfflineMapLibrary.encode(lib)
        val ok = runCatching {
            tmp.writeText(text)
            if (tmp.renameTo(file)) true else file.writeText(text).let { tmp.delete(); true }
        }.onFailure { e ->
            KoveLog.add(TAG, "no se pudo guardar la biblioteca offline: ${e.message}")
        }.isSuccess
        if (!ok) tmp.delete()
    }
}