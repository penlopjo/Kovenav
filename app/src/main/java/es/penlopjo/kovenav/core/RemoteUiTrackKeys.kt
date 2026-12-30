package es.penlopjo.kovenav.core

/**
 * Claves de anillo de las **tracks del mapa** (Todo Fase D, D5 y §3.2), separadas de
 * [RemoteUiKeys] por la norma dura 9: el fichero de todas las claves pasó de 600 líneas al
 * nacer la puerta «Seguir» de la guía turn-by-turn. El menú **nunca se espeja**, así que son
 * claves sólo de teléfono, como las de `lib/…` y las de mantenimiento.
 */
object RemoteUiTrackKeys {
    // -------------------------------------------------- tracks del mapa (Todo Fase D, D5)
    /** Las **tracks del mapa** (`PhoneUiRoutesTracks.kt`): capas GPX que el rider pinta sobre la
     *  carta, conviviendo con la ruta activa. El menú **nunca se espeja**, así que son claves sólo
     *  de teléfono, como las de `lib/…`. */
    const val SECTION_TRACKS = "tracks"

    /** La puerta de búsqueda de pistas offroad y sus filas (rider 2026-12-30): sólo
     *  teléfono, como el resto de estas claves (el menú nunca se espeja). */
    const val TRK_OFFROAD_SEARCH = "tracks/offroad-search"

    /** Una fila de candidato: la clave lleva el índice, no la etiqueta (la frase se escribe
     *  en la fila, la clave es la que camina el anillo). */
    fun trkOffroadAdd(i: Int) = "tracks/offroad::$i"

    /** `Importar GPX`: abre el selector de ficheros del teléfono e importa el fichero elegido como
     *  track (un nombre repetido sustituye puntos y estilo; el store dice su línea de log). */
    const val TRK_IMPORT = "trk/import"

    /** La fila de una track: `👁` (esconde/muestra), `⇅` (invierte el sentido), `✕` (borra, con
     *  confirmación) y los tres chips de estilo (color, grosor, transparencia), que tocan y
     *  ciclan la mesa sin picker. */
    fun trkEye(id: String) = "trk/eye::$id"
    fun trkInv(id: String) = "trk/inv::$id"

    /** `Seguir`/`Dejar` en la fila de una track: guía turn-by-turn desde el track sin convertir
     *  (Todo §3.2). La misma clave pinta las dos acciones; la fila dice cuál toca (norma dura 2:
     *  un control, una clave). */
    fun trkFollow(id: String) = "trk/follow::$id"
    fun trkDel(id: String) = "trk/del::$id"
    fun trkColor(id: String) = "trk/color::$id"
    fun trkWidth(id: String) = "trk/width::$id"
    fun trkAlpha(id: String) = "trk/alpha::$id"

    /** La confirmación del `✕`: el primer `✕` pregunta, `Sí` borra y `No` vuelve. Mientras la
     *  pregunta está abierta, la fila es `No` + `Sí` (los otros botones salen hasta que el rider
     *  contesta: un anillo sobre un botón que ya no está pintado pulsaría nada). */
    fun trkDelNo(id: String) = "trk/del-no::$id"
    fun trkDelYes(id: String) = "trk/del-yes::$id"

    /** Las filas pintadas de la sección: cada fila sus botones, con la confirmación del `✕` en
     *  su sitio mientras la pregunta está abierta. */
    fun rowsOfTracks(tracks: List<MapTrack>, confirming: String?) =
        tracks.map { t ->
            when {
                t.id == confirming -> listOf(trkDelNo(t.id), trkDelYes(t.id))
                else -> listOf(
                    trkEye(t.id), trkFollow(t.id), trkInv(t.id), trkDel(t.id),
                    trkColor(t.id), trkWidth(t.id), trkAlpha(t.id),
                )
            }
        }
}