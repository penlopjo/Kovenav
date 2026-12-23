package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Conmutador persistido de cartografía de fondo (Todo T4.1, P4b): posee el Flow compartido
 * [source] — el teléfono y el panel pintado de la TFT leen el mismo (norma dura 3), con la misma
 * división que [OfflineMapsStore.library] — y lee/escribe la preferencia `map_source`. La puerta
 * del rider escribe una línea de log en sus palabras (norma dura 5). Mismo patrón de
 * persistencia que [TftInsetsStore] y [TftSdkScaleStore].
 */
object MapSourceStore {
    private const val KEY = "map_source"

    /** Cartografía de fondo del rider: Google (en línea, el defecto) u OSM (Mapsforge). */
    val source = MutableStateFlow(MapSource.Google)

    /** Arranque: la preferencia guardada manda; sin preferencia, Google (el defecto). */
    fun load(context: Context) {
        val saved = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(KEY, MapSource.Google.key)
        source.value = MapSource.fromKey(saved ?: MapSource.Google.key)
    }

    /** La puerta del rider: persiste, actualiza el Flow compartido y escribe la línea del log. */
    fun set(context: Context, source: MapSource) {
        if (source == this.source.value) return
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY, source.key) }
        this.source.value = source
        KoveLog.add("mapa", "cartografía de fondo = ${source.label}")
    }
}