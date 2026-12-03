package es.penlopjo.kovenav.core

import android.os.SystemClock

/**
 * El paso del zoom adaptativo de la cámara que posee la app (teléfono dormido): la puerta
 * única que combina el régimen ([RideZoom]), la distancia al giro y el hold manual. Los dos
 * caminos de la TFT (`TftPaintPanel` y `TftWindow`) lo usan — un solo lugar para la regla,
 * una línea de log por régimen en las palabras del rider (no una por segundo).
 */
internal object AdaptiveZoom {

    private var lastRegime: String? = null

    /** La distancia al giro solo vale con una guía en marcha; la tanda de planificación no la
     *  pone (el `tbt` de antes quedaba pegado y acercaba el zoom sin motivo). */
    fun distanceToManeuverM(): Int =
        if (KoveState.navRunning.value || KoveState.osmGuidance.value != null) {
            KoveState.tbt.value.distanceToStepMeters
        } else {
            -1
        }

    fun manualHoldActive(): Boolean = RideZoom.holdActive(SystemClock.elapsedRealtime())

    /** El zoom del follow de este tick: el hold manual manda, si no el régimen. Registra una
     *  línea por cambio de régimen ("frente al giro", "rápido", "normal", "manual"). */
    fun zoom(current: Float, speedMps: Float): Float {
        val input = RideZoom.Input(speedMps, distanceToManeuverM())
        val manual = manualHoldActive()
        val zoom = RideZoom.targetZoom(current, input, manual)
        logRegime(zoom, input, manual)
        return zoom
    }

    /** El zoom con el que `◎` centra: la misma regla sin el hold (ENTER limpia el hold). */
    fun zoomForCenter(current: Float): Float {
        val input = RideZoom.Input(0f, distanceToManeuverM())
        return RideZoom.targetZoom(current, input, manualHoldActive = false)
    }

    private fun logRegime(zoom: Float, input: RideZoom.Input, manual: Boolean) {
        val regime = RideZoom.regime(input, manual)
        if (regime == lastRegime) return
        lastRegime = regime
        KoveLog.add("map", "cámara de la TFT: zoom ${"%.1f".format(zoom)} ($regime)")
    }
}
