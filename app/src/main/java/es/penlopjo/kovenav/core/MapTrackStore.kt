package es.penlopjo.kovenav.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.UUID

/**
 * Todo Fase D, D5: la **persistencia** de las capas de carta (las reglas puras viven en
 * [MapTracks]). El JSON vive en `filesDir/kovenav-tracks.json` — privado del teléfono, como la
 * biblioteca de [RouteLibraryStore] — y se escribe **de forma atómica**: primero el temporal,
 * después el renombre, así un proceso muerto a mitad de escritura deja las tracks de antes, no
 * la mitad.
 *
 * **Un fichero corrupto es una lista vacía y una línea de log**, nunca un crash y nunca un borrón:
 * el fichero **no se toca**, el rider puede recuperarlo con un ordenador (la misma regla que
 * [RouteLibraryStore.init] con la biblioteca).
 *
 * Cada puerta dice su línea de log (norma dura 5) con el área **`tracks`**: una puerta sin línea
 * no se puede comprobar en campo. Las tracks **no tocan la carta** (norma dura 6: toda escritura
 * de ruta pasa por `RouteOps`); son capas de visualización que leen el mismo Flow las dos
 * superficies (norma dura 3).
 */
object MapTrackStore {

    private const val FILE = "kovenav-tracks.json"

    private val _tracks = MutableStateFlow<List<MapTrack>>(emptyList())

    /** Las tracks guardadas: las leen el overlay del móvil, la pintura de la TFT y el gestor
     *  (las tres superficies, el mismo Flow — norma dura 3). */
    val tracks: StateFlow<List<MapTrack>> = _tracks

    /** Carga las tracks del disco al arrancar la app (como [RouteLibraryStore.init]). Un fichero
     *  que no se puede leer deja la lista vacía **y lo dice el log**: el rider sabe que sus
     *  tracks no están, no que la app las olvidó en silencio. */
    fun init(context: Context) {
        val file = File(context.filesDir, FILE)
        if (!file.exists()) return
        val text = runCatching { file.readText() }.getOrNull()
        if (text == null) {
            KoveLog.add("tracks", "no se pudo leer $FILE: las tracks arrancan vacías (el fichero no se toca)")
            return
        }
        val loaded = MapTracks.decode(text)
        _tracks.value = loaded
        KoveLog.add("tracks", "tracks leídas: ${loaded.size} track(s) en el mapa")
    }

    /** El eje de estilo que cicla la puerta de estilo (el chip que el rider toca en la fila). */
    enum class StyleAxis { COLOR, WIDTH, ALPHA }

    /** Importa el texto de un fichero GPX como track con nombre [name]: parsea, simplifica (la
     *  misma malla que la importación de ruta, [GpxKml.simplify]) y guarda. Un nombre repetido
     *  **sustituye** puntos y estilo y se queda su id ([MapTracks.add]). Devuelve si quedó
     *  algún punto que pintar; el log lo dice en las dos palabras. */
    fun importText(context: Context, name: String, text: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) {
            KoveLog.add("tracks", "importar: ponle un nombre a la track antes de guardarla")
            return false
        }
        val pts = runCatching { GpxKml.simplify(GpxKml.parse(text, clean)) }.getOrNull()
        if (pts == null || pts.isEmpty()) {
            KoveLog.add("tracks", "'$clean' no trajeron puntos que pintar (¿GPX vacío o dañado?)")
            return false
        }
        val existed = _tracks.value.any { RouteLibrary.nameKey(it.name) == RouteLibrary.nameKey(clean) }
        val track = MapTrack(UUID.randomUUID().toString(), clean, pts.map { it.lat to it.lon })
        persist(context, MapTracks.add(_tracks.value, track))
        KoveLog.add(
            "tracks",
            if (existed) "'$clean' sustituida: ${pts.size} punto(s) pintados"
            else "'$clean' importada: ${pts.size} punto(s) pintados",
        )
        // La track nueva es la carretera que el rider quiere ver: se encuadra como cualquier
        // importación (el margen del 5 % de `MapCentre.frameOf`).
        KoveState.requestRoutesFrame("track $clean")
        return true
    }

    /** Quita la track [id] del mapa. La carta no se toca (las tracks no la escriben). */
    fun remove(context: Context, id: String) {
        val track = _tracks.value.firstOrNull { it.id == id } ?: return
        persist(context, MapTracks.remove(_tracks.value, id))
        KoveLog.add("tracks", "'${track.name}' quitada del mapa")
    }

    /** El interruptor 👁 de la fila: la track [id] visible o no. */
    fun setVisible(context: Context, id: String, visible: Boolean) {
        val track = _tracks.value.firstOrNull { it.id == id } ?: return
        if (track.visible == visible) return
        persist(context, _tracks.value.map { if (it.id == id) MapTracks.withVisible(it, visible) else it })
        KoveLog.add("tracks", "'${track.name}' ${if (visible) "vuelve al mapa" else "se esconde del mapa"}")
    }

    /** El interruptor ⇅ de la fila: la track [id] en un sentido o en los dos. */
    fun setInverted(context: Context, id: String, inverted: Boolean) {
        val track = _tracks.value.firstOrNull { it.id == id } ?: return
        if (track.inverted == inverted) return
        persist(context, _tracks.value.map { if (it.id == id) MapTracks.withInverted(it, inverted) else it })
        KoveLog.add(
            "tracks",
            "'${track.name}' ${if (inverted) "invertida: el final pasa a ser el principio" else "en su sentido original"}",
        )
    }

    /** El ciclo de estilo de la fila: tocar el chip de [axis] recorre la mesa (color → grosor →
     *  transparencia), sin picker. */
    fun cycleStyle(context: Context, id: String, axis: StyleAxis) {
        val track = _tracks.value.firstOrNull { it.id == id } ?: return
        val next = when (axis) {
            StyleAxis.COLOR -> MapTracks.cycleColor(track)
            StyleAxis.WIDTH -> MapTracks.cycleWidth(track)
            StyleAxis.ALPHA -> MapTracks.cycleAlpha(track)
        }
        persist(context, _tracks.value.map { if (it.id == id) next else it })
        val words = when (axis) {
            StyleAxis.COLOR -> "color ${colorWord(next.style.color)}"
            StyleAxis.WIDTH -> "grosor ${widthWord(next.style.width)}"
            StyleAxis.ALPHA -> "transparencia ${next.style.alpha.percent} %"
        }
        KoveLog.add("tracks", "'${track.name}': $words")
    }

    // ------------------------------------------------------------------ escritura atómica

    /** Escribe el temporal y renombra: un proceso muerto a mitad deja las tracks de antes. Si el
     *  renombre fallara (sistemas de ficheros raros), la escritura directa de reserva; si todo
     *  falla, el log lo dice y el estado en memoria queda igual (el rider ve sus tracks en esta
     *  sesión). La misma receta que [RouteLibraryStore]. */
    private fun persist(context: Context, data: List<MapTrack>) {
        _tracks.value = data
        val dir = context.filesDir
        val file = File(dir, FILE)
        val tmp = File(dir, "$FILE.tmp")
        val text = MapTracks.encode(data)
        val ok = runCatching {
            tmp.writeText(text)
            if (tmp.renameTo(file)) true else file.writeText(text).let { tmp.delete(); true }
        }.onFailure { e ->
            KoveLog.add("tracks", "no se pudieron guardar las tracks: ${e.message}")
        }.isSuccess
        if (!ok) tmp.delete()
    }
}