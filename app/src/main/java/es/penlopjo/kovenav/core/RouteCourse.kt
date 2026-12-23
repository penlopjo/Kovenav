package es.penlopjo.kovenav.core

/**
 * Hacia dónde mira la carretera en el punto del rider: el rumbo del segmento de la ruta sobre el
 * que proyecta el punto. Medido 2026-12-23 en el banco: en el escritorio el GPS no se mueve
 * (0,1 m/s, rumbo crudo −1 o inestable) y el heading-up por rumbo de GPS no giraba nunca; el
 * rumbo de la ruta deja que la carta gire sin fix de GPS y, en la moto, hace de red cuando el
 * proveedor no manda rumbo. Pura, para que la prueba JVM la camine: null con menos de dos puntos
 * o sin punto.
 */
fun routeCourseBearing(points: List<Pair<Double, Double>>, pos: Pair<Double, Double>?): Float? {
    val p = pos ?: return null
    if (points.size < 2) return null
    var best = Double.MAX_VALUE
    var bestBearing: Float? = null
    for (i in 0 until points.size - 1) {
        val a = points[i]
        val b = points[i + 1]
        val dx = b.first - a.first
        val dy = b.second - a.second
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0.0) 0.0 else {
            (((p.first - a.first) * dx + (p.second - a.second) * dy) / len2).coerceIn(0.0, 1.0)
        }
        val projLat = a.first + t * dx
        val projLng = a.second + t * dy
        val d = (projLat - p.first) * (projLat - p.first) + (projLng - p.second) * (projLng - p.second)
        if (d < best) {
            best = d
            bestBearing = RoadPois.bearing(a, b).toFloat()
        }
    }
    return bestBearing
}