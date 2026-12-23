package es.penlopjo.kovenav.core

/**
 * Todo T2.1: **el rumbo a la siguiente parada** (la parte pura, testeable en JVM). El pegamento
 * Android (de dónde salen las paradas, la posición y el rumbo) vive en el cableado; aquí sólo está
 * la regla.
 *
 * El rider pasa las paradas de la ruta **en orden**: el objetivo no es la más cercana (en una ruta
 * que va y viene, la cercana puede ser la que tocará más tarde), sino **la primera en orden de
 * ruta que queda por delante** (semiplano delantero). Las paradas de detrás (superadas) o dentro de
 * [REACHED_KM] (alcanzadas) no son el objetivo. Si ninguna queda por delante —todas superadas, o la
 * ruta va y viene y nada en frente— no hay objetivo: `null` antes que mentir.
 *
 * La distancia es a línea recta ([RoadPois.km], "a pájaro"): basta para un "cuánto falta" de la
 * siguiente parada; la proyección por carretera puede llegar después sin cambiar esta regla. El
 * rumbo ([course], 0 = norte) es el bearing GPS de `RideFix.bearingDeg`; quien llama sólo llama
 * cuando el fix trae rumbo válido (parado conserva el último válido).
 */
object WaypointBearing {

    /** Una parada se considera **alcanzada** (ya no es el objetivo) dentro de esta distancia a
     *  línea recta. */
    const val REACHED_KM = 0.03 // 30 m

    /** La siguiente parada no superada: su índice en la ruta, el rumbo absoluto (0 = norte,
     *  `[0, 360)`), la distancia a línea recta (km) y la **flecha relativa** (`bearingDeg -
     *  rumbo`, con signo en `[-180, 180)`: negativo a la izquierda, positivo a la derecha — la
     *  flecha que dibujan la carta y la TFT). */
    data class Next(
        val index: Int,
        val bearingDeg: Double,
        val distanceKm: Double,
        val arrowDeg: Double,
    )

    /** La primera parada en orden de ruta que queda **por delante** (`|flecha| <= 90°`) y aún no
     *  alcanzada (`> [REACHED_KM]`); `null` si no hay. [course] es el rumbo del rider (acepta
     *  cualquier valor: se normaliza a `[0, 360)`). */
    fun next(
        stops: List<Pair<Double, Double>>,
        pos: Pair<Double, Double>,
        course: Double,
    ): Next? {
        val c = ((course % 360.0) + 360.0) % 360.0
        for (i in stops.indices) {
            val stop = stops[i]
            val km = RoadPois.km(pos, stop)
            if (km <= REACHED_KM) continue // alcanzada: el objetivo es la siguiente
            val bearing = RoadPois.bearing(pos, stop)
            val arrow = signed(bearing - c)
            if (Math.abs(arrow) <= 90.0) return Next(i, bearing, km, arrow)
        }
        return null
    }

    /** El texto que pinta el lectura: `CAP 235° · 4,2 km`. **Una mesa, dos superficies**: la carta
     *  del teléfono y la TFT pintan esta misma cadena (norma dura 3); la flecha relativa se pinta
     *  aparte en cada superficie con [Next.arrowDeg] (girada en el móvil, glifo en la TFT). */
    fun label(next: Next): String =
        "CAP ${next.bearingDeg.toInt()}° · ${"%.1f".format(next.distanceKm)} km"

    /** La flecha relativa como **glifo de ocho direcciones** (para la TFT, que no gira glifos): en el
     *  teléfono la flecha gira (más suave), aquí ocho direcciones bastan. `arrowDeg` es la flecha
     *  relativa con signo en `[-180, 180)`; 0 = en frente, 90 = a la derecha, 180 = detrás. */
    fun arrowGlyph(arrowDeg: Double): String {
        val a = ((arrowDeg % 360.0) + 360.0) % 360.0 // [0, 360), en sentido del reloj desde arriba
        return when {
            a < 22.5 || a >= 337.5 -> "↑" // en frente
            a < 67.5 -> "↗"
            a < 112.5 -> "→"
            a < 157.5 -> "↘"
            a < 202.5 -> "↓" // detrás
            a < 247.5 -> "↙"
            a < 292.5 -> "←"
            a < 337.5 -> "↖"
            else -> "↑"
        }
    }

    /** Normaliza un ángulo a `[-180, 180)`: la flecha relativa con signo (el pliegue 0/360 sin
     *  costuras). */
    private fun signed(deg: Double): Double {
        var d = deg % 360.0
        if (d >= 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }
}