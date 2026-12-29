package es.penlopjo.kovenav.core

/**
 * **Guía turn-by-turn desde un track sin convertir** (Todo §3.2 de `docs/dmd2-gap.md`, lote G1):
 * DMD2 lee la línea del track y extrae instrucciones; nosotros ya tenemos la geometría de los
 * giros ([RoadbookGen.turns], `arrow`, `label`) y la distancia ([Geo.meters]), así que la guía
 * se saca del propio track, **sin** convertirlo en ruta del SDK y sin servidor. Pura y testeable
 * en JVM (norma dura 3): el watcher y las dos superficies leen de aquí.
 *
 * Las distancias son **a lo largo del track** (suma de metros entre puntos consecutivos), no en
 * línea recta: un giro de la track está «a 400 m» cuando hay 400 m de track por delante. Se miden
 * del **punto más cercano del track** al giro: con un track denso (los GPX reales, punto cada
 * decena de metros) el error es un tramo; con puntos espaciados, el tramo entero (test explícito).
 */
object TrackGuide {

    /** Un paso de la guía: el giro que viene y lo que hay que decir de él. */
    data class Step(
        val turnIndex: Int,
        val meters: Double,
        val arrow: String,
        val label: String,
        /** Puntos del track ya recorridos hasta el punto más cercano del rider. */
        val passed: Int,
    )

    /** Puntos cumulativos en metros: `prefix[i]` son los metros del punto 0 al i-ésimo. */
    fun prefix(pts: List<Pair<Double, Double>>): DoubleArray {
        val out = DoubleArray(pts.size)
        for (i in 1 until pts.size) {
            out[i] = out[i - 1] + Geo.meters(pts[i - 1].first, pts[i - 1].second, pts[i].first, pts[i].second)
        }
        return out
    }

    /** Índice del punto del track más cercano al rider y los metros hasta él. */
    fun nearest(pts: List<Pair<Double, Double>>, lat: Double, lon: Double): Pair<Int, Double> {
        var best = 0
        var bestM = Double.MAX_VALUE
        for (i in pts.indices) {
            val m = Geo.meters(lat, lon, pts[i].first, pts[i].second)
            if (m < bestM) {
                bestM = m
                best = i
            }
        }
        return best to bestM
    }

    /**
     * El giro que viene a partir del punto `from`: índice del giro dentro del track y metros de
     * track que lo separan de `from`; `null` si el track no trae más giros.
     */
    fun nextTurn(pts: List<Pair<Double, Double>>, from: Int): Pair<Int, Double>? {
        if (pts.size < 3 || from < 0) return null
        val prefix = prefix(pts)
        val turns = RoadbookGen.turns(pts, RoadbookGen.MIN_TURN_DEG)
        val next = turns.firstOrNull { it > from } ?: return null
        return next to (prefix[next] - prefix[from])
    }

    /** Un paso de la guía desde la posición del rider; `null` si no hay track o no viene giro. */
    fun step(pts: List<Pair<Double, Double>>, lat: Double, lon: Double): Step? {
        if (pts.size < 3) return null
        val (from, _) = nearest(pts, lat, lon)
        val next = nextTurn(pts, from) ?: return null
        val (turnIndex, meters) = next
        val delta = RoadbookGen.turnDelta(pts, turnIndex) ?: return null
        return Step(turnIndex, meters, RoadbookGen.arrow(delta), RoadbookGen.label(delta), from)
    }
}