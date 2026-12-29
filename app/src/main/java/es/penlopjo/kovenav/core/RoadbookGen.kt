package es.penlopjo.kovenav.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos

/**
 * T4.2 lote 3: **generar el roadbook OpenRally desde una ruta o un track**.
 *
 * El roadbook de rally se lee en order de fichero, fila a fila: distancia, tulipán y nota. Aquí
 * las filas no las escribe el rider: las sale de la geometría. Cada giro de la ruta deja una fila
 * en su punto de unión con el tulipán que manda el giro y una nota con el **ángulo real** medido
 * entre el rumbo de entrada y el de salida ([turnDelta]); una cadena de giros del mismo signo que
 * gira al menos 180° dentro de una cuerda corta es una **rotonda o horquilla** y deja una sola
 * fila (las giros sueltos de dentro se tragan).
 *
 * Es puro: recibe pares `(lat, lon)` y devuelve un [OpenRally.Book] o el texto GPX que el parser
 * del lote 1 vuelve a leer (ida y vuelta en [RoadbookGenTest]). El bearing es la aproximación
 * equirectangular de siempre (latitud media para el paso de longitud): para un ángulo de giro
 * sobra, y no lleva dependencias de Android ni del SDK.
 *
 * **Limitación escrita**: sin cartografía vectorial no se distinguen rotondas de vueltas de
 * circunvalación ni se cuenta la salida («toma la 2ª»); la nota dice el ángulo y la palabra
 * «rotonda o horquilla» cuando la geometría es clara. DMD2 cuenta salidas porque lee el cruce de
 * OSM; nosotros no, y no se inventa.
 */
object RoadbookGen {
    /** Rumio (0-360°, norte 0, este 90) del primer punto al segundo: equirectangular. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val mid = Math.toRadians((lat1 + lat2) / 2.0)
        val dx = (lon2 - lon1) * cos(mid)
        val dy = lat2 - lat1
        return (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
    }

    /** El giro **con signo** en el punto [i] (derecha positiva), en grados; null en los extremos. */
    fun turnDelta(pts: List<Pair<Double, Double>>, i: Int): Double? {
        if (i <= 0 || i >= pts.size - 1) return null
        val enter = bearing(pts[i - 1].first, pts[i - 1].second, pts[i].first, pts[i].second)
        val leave = bearing(pts[i].first, pts[i].second, pts[i + 1].first, pts[i + 1].second)
        var d = leave - enter
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    /** Los índices de giro con magnitud al menos [minDeg] (35°: por debajo es desvío de cuneta). */
    fun turns(pts: List<Pair<Double, Double>>, minDeg: Double = 35.0): List<Int> =
        pts.indices.mapNotNull { i ->
            turnDelta(pts, i)?.let { d -> if (abs(d) >= minDeg) i else null }
        }

    /** Cadenas de giros contiguos del mismo signo: `[primero, último]` índice. */
    fun turnChains(pts: List<Pair<Double, Double>>): List<Pair<Int, Int>> {
        val ts = turns(pts)
        if (ts.isEmpty()) return emptyList()
        val chains = mutableListOf<Pair<Int, Int>>()
        var start = ts[0]
        var prev = ts[0]
        var sign = Math.signum(turnDelta(pts, ts[0]) ?: 0.0)
        for (i in 1 until ts.size) {
            val d = turnDelta(pts, ts[i]) ?: 0.0
            val s = Math.signum(d)
            if (ts[i] == prev + 1 && s == sign && s != 0.0) {
                prev = ts[i]
            } else {
                chains += start to prev
                start = ts[i]
                prev = ts[i]
                sign = s
            }
        }
        chains += start to prev
        return chains
    }

    /** Cuerda del primer al último punto de la cadena, en metros. */
    fun chordM(pts: List<Pair<Double, Double>>, a: Int, b: Int): Double =
        Geo.meters(pts[a].first, pts[a].second, pts[b].first, pts[b].second)

    /** Rotondas u horquillas: cadenas con giro total de al menos 180° y cuerda corta —un bucle
     *  que cierra sobre sí mismo, no una vuelta de circunvalación—: `[entrada, salida, giro]`. */
    fun roundabouts(pts: List<Pair<Double, Double>>): List<Triple<Int, Int, Double>> =
        turnChains(pts).mapNotNull { (a, b) ->
            val sum = (a..b).sumOf { turnDelta(pts, it) ?: 0.0 }
            if (abs(sum) >= 180.0 && chordM(pts, a, b) <= ROUNDABOUT_CHORD_M) Triple(a, b, sum) else null
        }

    /** El tulipán de texto que manda el giro: la flecha del ángulo. */
    fun arrow(delta: Double): String = when {
        delta <= -150.0 -> "↩"
        delta <= -100.0 -> "↰"
        delta <= -40.0 -> "←"
        delta <= -15.0 -> "↖"
        delta < 15.0 -> "↑"
        delta < 40.0 -> "↗"
        delta < 100.0 -> "→"
        delta < 150.0 -> "↱"
        else -> "↩"
    }

    /** La nota de la fila: el giro con su ángulo real, en las palabras que lee el rider. */
    fun label(delta: Double): String {
        val side = if (delta > 0) "derecha" else "izquierda"
        val deg = abs(delta).let { Math.round(it) }
        return when {
            abs(delta) >= 150.0 -> "media vuelta a la $side ($deg°)"
            abs(delta) >= 100.0 -> "giro cerrado a la $side ($deg°)"
            abs(delta) >= 40.0 -> "giro a la $side ($deg°)"
            else -> "giro suave a la $side ($deg°)"
        }
    }

    /** El roadbook de la ruta: fila de salida, una fila por giro con su tulipán y su ángulo real,
     *  una fila por rotonda o horquilla (los giros de dentro se tragan) y fila de meta. Las filas
     *  van en orden de índice, que es el orden de lectura de la tira. */
    fun book(pts: List<Pair<Double, Double>>): OpenRally.Book {
        require(pts.size >= 2) { "roadbook: hacen falta al menos dos puntos" }
        val cum = DoubleArray(pts.size)
        for (i in 1 until pts.size) {
            cum[i] = cum[i - 1] + Geo.meters(pts[i - 1].first, pts[i - 1].second, pts[i].first, pts[i].second)
        }
        val round = roundabouts(pts)
        val inside = mutableSetOf<Int>()
        round.forEach { (a, b, _) -> for (i in a..b) inside += i }
        val events = mutableListOf<Pair<Int, OpenRally.Row>>()
        turns(pts, MIN_TURN_DEG).forEach { i ->
            if (i in inside) return@forEach
            val d = turnDelta(pts, i) ?: return@forEach
            events += i to OpenRally.Row(
                distance = cum[i] / 1000.0,
                lat = pts[i].first,
                lon = pts[i].second,
                tulip = arrow(d),
                notes = label(d),
            )
        }
        round.forEach { (a, _, sum) ->
            events += a to OpenRally.Row(
                distance = cum[a] / 1000.0,
                lat = pts[a].first,
                lon = pts[a].second,
                tulip = "↻",
                notes = "rotonda o horquilla: ${Math.round(abs(sum))}°",
            )
        }
        events.sortBy { it.first }
        val rows = mutableListOf(
            OpenRally.Row(0.0, pts[0].first, pts[0].second, name = "Salida"),
        )
        rows += events.map { it.second }
        rows += OpenRally.Row(cum.last() / 1000.0, pts.last().first, pts.last().second, name = "Meta")
        return OpenRally.Book(units = "metric", total = cum.last() / 1000.0, rows = rows)
    }

    /** El texto GPX del roadbook, en la forma que el parser del lote 1 vuelve a leer:
     *  `wpt` con `extensions > openrally:distance/tulip/notes` y `metadata > extensions >
     *  openrally:units/distance`. El nombre de fila viaja en el `name` del wpt. */
    fun gpxText(book: OpenRally.Book): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"KoveNav\"")
        sb.append(" xmlns=\"http://www.topografix.com/GPX/1/1\"")
        sb.append(" xmlns:openrally=\"").append(OpenRally.NS).append("\">\n")
        sb.append("  <metadata><extensions>")
        sb.append("<openrally:units>").append(book.units ?: "metric").append("</openrally:units>")
        sb.append("<openrally:distance>").append(book.total ?: 0.0).append("</openrally:distance>")
        sb.append("</extensions></metadata>\n")
        book.rows.forEach { r ->
            sb.append("  <wpt lat=\"").append(r.lat).append("\" lon=\"").append(r.lon).append("\">\n")
            if (!r.name.isNullOrBlank()) sb.append("    <name>").append(escape(r.name)).append("</name>\n")
            sb.append("    <extensions>\n")
            sb.append("      <openrally:distance>").append(r.distance).append("</openrally:distance>\n")
            if (!r.tulip.isNullOrBlank()) sb.append("      <openrally:tulip>").append(escape(r.tulip)).append("</openrally:tulip>\n")
            if (!r.notes.isNullOrBlank()) sb.append("      <openrally:notes>").append(escape(r.notes)).append("</openrally:notes>\n")
            sb.append("    </extensions>\n  </wpt>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    /** Giro mínimo para dejar fila (35°: por debajo es desvío de cuneta, no giro de roadbook). */
    const val MIN_TURN_DEG = 35.0

    /** Cuerda máxima de una rotonda o horquilla: 80 m entre entrada y salida de la cadena. */
    const val ROUNDABOUT_CHORD_M = 80.0
}