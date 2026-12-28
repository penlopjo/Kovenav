package es.penlopjo.kovenav.core

/**
 * Todo Fase D, D4 — la reparación de rutas GPX (el «Route Repair» del asistente de DMD2, en
 * reglas puras): los ficheros que vienen de editores de GPX mezclan elementos (`<rte>` + `<trk>`,
 * varios tracks, waypoints sueltos) y [GpxKml.parse] los aplana todos en una sola lista, en el
 * orden del fichero. La línea salta de los puntos de ruta a los del track, o de un track al
 * siguiente: la carta dibuja un zigzag y las paradas son basura.
 *
 * Esto diagnostica el daño y lo repara, sin Android y testeable en JVM (la regla de `GpxKml`:
 * el parseo XML vive en Android, la reparación vive aquí):
 *
 * 1. **cortar** la lista en segmentos donde dos puntos consecutivos distan más de [JUMP_M]
 *    (un track grabado pone puntos a metros; una ruta planificada, a cientos; 2 km es un hueco
 *    entre elementos, no un paso);
 * 2. **quedarse con el mejor segmento**: el de camino más largo (empate: el de más puntos) — el
 *    track denso que el rider grabó, no los puntos de ruta viejos que venían encima;
 * 3. **tirar los duplicados** del segmento elegido (puntos a menos de [DUP_M], ruido del GPS o
 *    rtepts repetidos);
 * 4. **endereza** el segmento que zigzaguea (camino >> recta inicio→fin): los puntos van fuera
 *    de orden y una cadena codiciosa por el vecino más cercano los recompone, sólo si el camino
 *    resultante es estrictamente más corto.
 *
 * El cableado (cuándo reparar, qué se escribe en el log, qué confirma el rider) vive en la
 * importación; aquí sólo hay una mesa pura que las dos superficies y el test juzcan igual.
 */
object RouteRepair {

    /** Dos puntos consecutivos más lejos que esto son un hueco entre elementos o tracks. */
    const val JUMP_M = 2000.0

    /** Dos puntos consecutivos más cerca que esto son duplicados. */
    const val DUP_M = 5.0

    /** Un segmento cuyo camino supera [ZIGZAG_RATIO] veces la recta inicio→fin zigzaguea: los
     *  puntos van fuera de orden. */
    const val ZIGZAG_RATIO = 3.0

    /** La cadena codiciosa es O(n²); por encima de esto no se reordena (un track denso no
     *  zigzaguea, y reordenar miles de puntos grabados no es la reparación). */
    const val MAX_REORDER = 2000

    /** El resultado de reparar: la línea limpia y el informe de lo que cambió. */
    data class Repaired(
        val points: List<GpxKml.Point>,
        /** Segmentos en los que cortó la lista (1 = la lista ya era una línea). */
        val segments: Int,
        /** Puntos fuera del segmento elegido (los de los otros segmentos). */
        val dropped: Int,
        /** Duplicados tirados del segmento elegido. */
        val dups: Int,
        /** Si la cadena codiciosa enderezó un zigzag. */
        val reordered: Boolean,
    ) {
        /** Si la reparación cambia la **forma** de la línea: más de un segmento (rte+trk, varios
         *  tracks) o un zigzag enderezado. Los duplicados dentro de un único segmento no cambian
         *  la forma ([GpxKml.routeOf] ya deduplica las coordenadas exactas), así que no activan
         *  el cableado: una importación sana se queda sana. */
        val structural: Boolean get() = segments > 1 || reordered

        /** La línea del log (norma dura 5, área `route`), en las palabras del rider. */
        fun line(): String = buildString {
            append("ruta reparada: ")
            if (segments > 1) {
                append("elegido el segmento de ${"%.1f".format(pathKm(points))} km ")
                append("(${points.size} punto(s)); descartados $dropped punto(s) de ${segments - 1} segmento(s)")
            } else {
                append("${points.size} punto(s)")
            }
            if (dups > 0) append("; $dups duplicado(s) fuera")
            if (reordered) append("; zigzag enderezado")
        }
    }

    /** Repara [points]: segmentos, mejor, duplicados y zigzag. Una lista vacía o de un punto
     *  vuelve igual (no hay forma que reparar). */
    fun repair(points: List<GpxKml.Point>): Repaired {
        if (points.isEmpty()) return Repaired(emptyList(), 0, 0, 0, false)
        val segs = segments(points)
        val best = segs.maxWith(compareBy({ pathLengthM(it) }, { it.size }))
        val deduped = ArrayList<GpxKml.Point>(best.size)
        var dups = 0
        for (p in best) {
            val prev = deduped.lastOrNull()
            if (prev != null && Geo.meters(prev.lat, prev.lon, p.lat, p.lon) < DUP_M) dups++ else deduped.add(p)
        }
        var out: List<GpxKml.Point> = deduped
        var reordered = false
        if (deduped.size in 4..MAX_REORDER && isZigzag(deduped)) {
            val chained = chainNearest(deduped)
            if (pathLengthM(chained) < pathLengthM(deduped) - 1.0) {
                out = chained
                reordered = true
            }
        }
        return Repaired(out, segs.size, points.size - best.size, dups, reordered)
    }

    /** La lista cortada en segmentos donde el hueco supera [JUMP_M]. Un segmento de un punto
     *  sobrevive: es una parada, no un hueco. */
    fun segments(points: List<GpxKml.Point>): List<List<GpxKml.Point>> {
        val out = ArrayList<List<GpxKml.Point>>()
        var current = ArrayList<GpxKml.Point>()
        points.forEachIndexed { i, p ->
            if (i > 0) {
                val prev = points[i - 1]
                if (Geo.meters(prev.lat, prev.lon, p.lat, p.lon) > JUMP_M) {
                    out.add(current)
                    current = ArrayList()
                }
            }
            current.add(p)
        }
        out.add(current)
        return out
    }

    /** El camino del segmento, en metros (la suma de los tramos consecutivos). */
    fun pathLengthM(segment: List<GpxKml.Point>): Double {
        var total = 0.0
        for (i in 1 until segment.size) {
            val a = segment[i - 1]
            val b = segment[i]
            total += Geo.meters(a.lat, a.lon, b.lat, b.lon)
        }
        return total
    }

    private fun pathKm(points: List<GpxKml.Point>): Double = pathLengthM(points) / 1000.0

    /** Zigzag: el camino supera [ZIGZAG_RATIO] veces la recta inicio→fin. Un **bucle cerrado**
     *  (inicio = fin) no es zigzag aunque su camino sea largo: reordenar un lazo lo rompe. */
    private fun isZigzag(segment: List<GpxKml.Point>): Boolean {
        val first = segment.first()
        val last = segment.last()
        val straight = Geo.meters(first.lat, first.lon, last.lat, last.lon)
        if (straight < DUP_M) return false
        return pathLengthM(segment) > ZIGZAG_RATIO * straight
    }

    /** La cadena codiciosa: empieza por el primer punto del segmento y salta siempre al punto
     *  sin visitar más cercano. Determinista (mismo fichero, misma reparación) y O(n²), de ahí
     *  [MAX_REORDER]. */
    private fun chainNearest(segment: List<GpxKml.Point>): List<GpxKml.Point> {
        val remaining = segment.toMutableList()
        val out = ArrayList<GpxKml.Point>(remaining.size)
        var cur = remaining.removeAt(0)
        out.add(cur)
        while (remaining.isNotEmpty()) {
            var bi = 0
            var bd = Double.MAX_VALUE
            remaining.forEachIndexed { i, p ->
                val d = Geo.meters(cur.lat, cur.lon, p.lat, p.lon)
                if (d < bd) {
                    bd = d
                    bi = i
                }
            }
            cur = remaining.removeAt(bi)
            out.add(cur)
        }
        return out
    }
}