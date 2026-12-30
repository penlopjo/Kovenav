package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * La vista dentro del motor OSM (rider 2026-12-30, lote 2): carta mapsforge u **ortofoto PNOA**.
 * No es un motor más — router, POI y guía siguen siendo los del motor elegido — así que su
 * estado vive aquí y no en [KoveState]: misma forma que [MapSourceStore] (Flow compartido,
 * persistencia y una línea de log por puerta, norma dura 3 y 5), y [KoveState] se queda en sus
 * 600 líneas.
 */
object OsmViewStore {
    private const val KEY = "osm_view"

    /** La vista OSM en vigor: la carta o la foto aérea. */
    val view = MutableStateFlow(MapViewKind.OSM)

    /** Arranque: la preferencia guardada manda; sin preferencia, la carta. */
    fun load(context: Context) {
        val saved = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(KEY, MapViewKind.OSM.name)
        view.value = runCatching { MapViewKind.valueOf(saved ?: MapViewKind.OSM.name) }
            .getOrDefault(MapViewKind.OSM)
    }

    /** La puerta del rider: persiste, actualiza el Flow compartido y escribe la línea del log.
     *  Sólo tiene sentido con motor OSM; con Google la tarjeta no pinta estas claves. */
    fun set(context: Context, v: MapViewKind) {
        val target = if (v == MapViewKind.ORTO) MapViewKind.ORTO else MapViewKind.OSM
        if (target == view.value) return
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY, target.name) }
        view.value = target
        KoveLog.add("mapa", "vista OSM = ${if (target == MapViewKind.ORTO) "ortofoto" else "carta"}")
    }
}