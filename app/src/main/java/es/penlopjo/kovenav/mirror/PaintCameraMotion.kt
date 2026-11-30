package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.CamSnap
import kotlin.math.abs

internal object PaintCameraMotion {
    const val DURATION_MS = 250L

    fun interpolate(from: CamSnap, to: CamSnap, fraction: Float): CamSnap {
        val t = fraction.coerceIn(0f, 1f)
        val longitude = ((to.lng - from.lng + 540.0) % 360.0) - 180.0
        val angle = ((to.bearing - from.bearing + 540f) % 360f) - 180f
        return to.copy(
            lat = from.lat + (to.lat - from.lat) * t,
            lng = ((from.lng + longitude * t + 540.0) % 360.0) - 180.0,
            bearing = (from.bearing + angle * t + 360f) % 360f,
        )
    }

    fun shouldAnimate(from: CamSnap, to: CamSnap): Boolean {
        val longitude = ((to.lng - from.lng + 540.0) % 360.0) - 180.0
        return abs(to.lat - from.lat) + abs(longitude) < 0.002 &&
            (from.lat != to.lat || from.lng != to.lng || from.bearing != to.bearing)
    }
}
