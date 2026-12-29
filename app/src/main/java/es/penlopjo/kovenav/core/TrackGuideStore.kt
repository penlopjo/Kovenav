package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Mesa de «Seguir track» (Todo §3.2, lote G2): qué track sigue el rider y el paso de guía que
 * toca ahora. Una sola mesa para el móvil y la TFT (norma dura 3); [TrackGuideWatcher] la alimenta
 * de GPS y las puertas escriben aquí, nunca un layout.
 */
object TrackGuideStore {
    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId

    private val _step = MutableStateFlow<TrackGuide.Step?>(null)
    val step: StateFlow<TrackGuide.Step?> = _step

    private var points: List<Pair<Double, Double>> = emptyList()

    /** Empieza a seguir la track [id] con sus puntos; con menos de 3 no hay guía que dar. */
    fun start(id: String, pts: List<Pair<Double, Double>>) {
        if (pts.size < 3) return
        points = pts
        _activeId.value = id
        _step.value = null
    }

    fun stop() {
        _activeId.value = null
        _step.value = null
        points = emptyList()
    }

    /** Lat/lon del GPS: publica el paso sólo mientras hay una track activa. */
    fun feedPosition(lat: Double, lon: Double) {
        if (_activeId.value == null) return
        _step.value = TrackGuide.step(points, lat, lon)
    }
}