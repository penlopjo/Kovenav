package es.penlopjo.kovenav.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * T4.2 lote 2c: el único vigía que alimenta de GPS la tira del roadbook.
 *
 * Muestrea [KoveState.position] (el punto azul que reporta el SDK, el mismo que leen la carta
 * del móvil y la TFT) y pasa cada punto a [RoadbookStore.feedPosition]: las reglas viven en
 * [RoadbookStrip] y la mesa en [RoadbookStore], así que el avance **no depende de qué superficie
 * esté abierta** (norma dura 3: el panel del móvil y la tira pintan el mismo índice). Idempotente,
 * como [RangeWatcher]: llamarlo dos veces no arranca dos vigías.
 */
object RoadbookWatcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Se llama al arrancar la app, después de [RoadbookStore.init]. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            KoveState.position.collect { loc ->
                if (loc != null) RoadbookStore.feedPosition(loc.latitude, loc.longitude)
            }
        }
    }
}