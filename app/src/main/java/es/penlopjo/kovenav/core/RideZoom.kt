package es.penlopjo.kovenav.core

import kotlin.math.abs

/**
 * El zoom variable de la cámara que posee la app (el teléfono dormido): la misma regla mental
 * que el SDK — más cerca cuando el giro está delante, más lejos cuando se va rápido — con los
 * umbrales y la histéresis en las palabras del rider. Puro, sin Android: el panel lo lee una vez
 * por segundo en el follow, y los tests lo cubren con números fijos.
 *
 * Lo que NO hace: el encuadre de la ruta (`frameNow`, zoom `zoomForSpan`) ni el zoom manual
 * durante el hold (las teclas `▲▼` mueven el zoom 1 Hz y mandan mientras el rider lo mantenga).
 */
internal object RideZoom {
    /** Techo y piso del zoom variable: por debajo de 14 el rider pierde la ruta, por encima
     *  de 19 la bici no se lee en el asiento. */
    const val MIN_ZOOM = 14f
    const val MAX_ZOOM = 19f
    /** El zoom normal del rider (el mismo [CameraMirror.CENTER_ZOOM]). */
    const val NORMAL_ZOOM = 16f
    /** Frente al giro: la cámara se acerca (el rider lee el giro y su sitio). */
    const val NEAR_MANEUVER_ZOOM = 17.5f
    /** Rápido: la cámara se aleja (más campo de visión delante). */
    const val FAST_ZOOM = 15.5f
    /** A esta distancia del giro el zoom sube. */
    const val NEAR_MANEUVER_METERS = 250
    /** Sobre esto se considera "rápido" (≈ 18 km/h de bici eléctrica). */
    const val FAST_SPEED_MPS = 5f
    /** Milisegundos que el zoom manual manda antes de ceder al adaptativo. */
    const val MANUAL_HOLD_MS = 8_000L
    /** Histéresis: el paso al objetivo solo se mueve si el objetivo difiere del actual en al
     *  menos esto, para que la lectura ruidosa del GPS no mueva la cámara cada segundo. */
    const val HYSTERESIS = 0.5f

    data class Input(
        /** Velocidad del rider en m/s (la misma que el heading-up ya usa). */
        val speedMps: Float,
        /** Distancia al giro; -1 = desconocido (sin guía en marcha). */
        val distanceToManeuverM: Int,
    )

    /** El zoom objetivo del régimen: cerca del giro → más cerca; rápido → más lejos; si no → normal. */
    fun baseZoom(input: Input): Float = when {
        input.distanceToManeuverM in 0 until NEAR_MANEUVER_METERS -> NEAR_MANEUVER_ZOOM
        input.speedMps > FAST_SPEED_MPS -> FAST_ZOOM
        else -> NORMAL_ZOOM
    }

    /**
     * El zoom que aplica el panel en este tick. El hold manual manda tal cual; si no, el objetivo
     * [baseZoom] con histéresis: por debajo de [HYSTERESIS] de diferencia se queda quieto, así el
     * panel no se mueve con una lectura de velocidad que alterna entre dos números vecinos.
     */
    fun targetZoom(current: Float, input: Input, manualHoldActive: Boolean): Float {
        val clamped = current.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (manualHoldActive) return clamped
        val base = baseZoom(input)
        return if (abs(base - clamped) >= HYSTERESIS) base else clamped
    }

    /** La razón de la ventana actual, en las palabras del rider ("cerca del giro", "rápido",
     *  "normal" o "manual"): el log la dice una vez por régimen, no cada segundo. */
    fun regime(input: Input, manualHoldActive: Boolean): String = when {
        manualHoldActive -> "manual"
        input.distanceToManeuverM in 0 until NEAR_MANEUVER_METERS -> "frente al giro"
        input.speedMps > FAST_SPEED_MPS -> "rápido"
        else -> "normal"
    }

    // --- hold del zoom manual ───────────────────────────────────────────────────────
    @Volatile
    private var manualAt = 0L

    fun markManual(nowMs: Long) {
        manualAt = nowMs
    }

    fun holdActive(nowMs: Long): Boolean = manualAt > 0L && nowMs - manualAt in 0L until MANUAL_HOLD_MS

    fun clearManual() {
        manualAt = 0L
    }
}
