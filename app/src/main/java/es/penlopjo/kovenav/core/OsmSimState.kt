package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * La mesa de la carrera simulada (norma dura 3: el interruptor `Simular` y su velocidad viven
 * aquí, no en el layout; la carta del móvil y la TFT leen el mismo estado).
 *
 * [running] lo escribe la puerta (`Simular`), [distM] lo escribe el vigía ([OsmSimWatcher]) a
 * cada latido y [speedKmh] la sube el anillo de la carta (`●` sube 10 km/h y volta a empezar).
 */
object OsmSimState {
    val running = MutableStateFlow(false)
    val speedKmh = MutableStateFlow(60f)
    val distM = MutableStateFlow(0.0)

    /** Arranca la carrera desde el principio de la ruta con la velocidad elegida. */
    fun start(speedKmh: Float) {
        distM.value = 0.0
        this.speedKmh.value = speedKmh
        running.value = true
    }

    /** Para la carrera; la distancia se queda donde está hasta el próximo `start`. */
    fun stop() {
        running.value = false
    }
}