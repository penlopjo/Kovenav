package es.penlopjo.kovenav.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lote G2 de §3.2: el vigía que alimenta de GPS la guía desde track. Muestrea
 * [KoveState.position] (el mismo punto que leen la carta del móvil y la TFT) y lo pasa a
 * [TrackGuideStore.feedPosition]; la geometría vive en [TrackGuide]. Idempotente, como
 * [RoadbookWatcher]: llamarlo dos veces no arranca dos vigías.
 */
object TrackGuideWatcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Se llama al arrancar la app, junto a [RoadbookWatcher.start]. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            KoveState.position.collect { loc ->
                if (loc != null) TrackGuideStore.feedPosition(loc.latitude, loc.longitude)
            }
        }
    }
}