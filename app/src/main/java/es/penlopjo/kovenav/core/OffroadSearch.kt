package es.penlopjo.kovenav.core

/**
 * Búsqueda de pistas offroad sobre la carta mapsforge (rider 2026-12-30: «una forma de hacer
 * búsquedas de rutas offroad»). Mismo patrón que [PoiSearch]: la capa de montaje cablea
 * `MapDataStore.readPoiData(Tile)` — que devuelve `ways` con geometría y tags — y here este
 * objeto con [RawWay]; aquí no hay Android ni Mapsforge, así que la regla se testea en JVM.
 *
 * Receta D (la de los POI): sin reintentos y sin inventar datos; un fallo es un estado con
 * línea de error y una línea de log, y la superficie degrada («no hay zona offline en esta
 * área»), nunca revienta.
 */
object OffroadSearch {

    /** Una way cruda del `.map`: puntos `[lat, lng]` en orden y sus tags OSM. */
    data class RawWay(val pts: List<DoubleArray>, val tags: List<Pair<String, String>>) {
        fun tag(key: String): String? = tags.firstOrNull { it.first == key }?.second
    }

    /** Una pista cosida: geometría, longitud en metros y los tags de la way que la abrió. */
    data class Track(val pts: List<DoubleArray>, val meters: Double, val tags: List<Pair<String, String>>)

    /** Un candidato pintable: la pista y la línea que lee el rider. */
    data class Found(val track: Track, val label: String)

    /** Superficies sin asfaltar que convierten un `path` en pista offroad. */
    private val UNPAVED = setOf(
        "dirt", "gravel", "fine_gravel", "unpaved", "ground", "sand", "compacted", "grass",
        "pebblestone", "grass_paver", "mud",
    )

    /** Es pista offroad: `highway=track` (cualquier `tracktype`) o un `path`/`bridleway` sin
     *  asfaltar. Las calles y los senderos asfaltados no son pista: se quedan fuera. */
    fun isOffroad(tags: List<Pair<String, String>>): Boolean {
        val r = RawWay(emptyList(), tags)
        return when (r.tag("highway")) {
            "track" -> true
            "path", "bridleway" -> r.tag("surface") != null && r.tag("surface") in UNPAVED
            else -> false
        }
    }

    /** La palabra que el rider lee en la fila: la superficie, o el `tracktype` si no hay
     *  superficie escrita. `null` si el `.map` no la dice: la fila no la inventa. */
    fun surfaceWord(tags: List<Pair<String, String>>): String? {
        val r = RawWay(emptyList(), tags)
        return when (r.tag("surface") ?: r.tag("tracktype")) {
            "dirt", "grade3" -> "tierra"
            "gravel", "fine_gravel", "pebblestone", "grade2" -> "grava"
            "ground", "mud" -> "suelo"
            "sand", "grade4" -> "arena"
            "grass", "grass_paver", "grade5" -> "hierba"
            "compacted" -> "compactado"
            "grade1" -> "firme"
            else -> null
        }
    }

    /** Longitud de la polyline en metros (haversine por tramos, [Geo.meters]). */
    fun lengthM(pts: List<DoubleArray>): Double {
        var m = 0.0
        for (i in 1 until pts.size) m += Geo.meters(pts[i - 1][0], pts[i - 1][1], pts[i][0], pts[i][1])
        return m
    }

    /** Dos extremos son el mismo nodo del `.map` si caen a menos de ~0,5 m: las ways de una
     *  pista se comparten nodo exacto, y el margen cubre el redondeo del tile. */
    private const val EPS = 5e-6

    private fun same(a: DoubleArray, b: DoubleArray) =
        Math.abs(a[0] - b[0]) < EPS && Math.abs(a[1] - b[1]) < EPS

    /**
     * Cose las ways sueltas en pistas: mientras dos cadenas compartan un extremo, se unen
     * (girando la segunda si hace falta). Lo que no cose queda como pista propia: una way
     * aislada también se conduce.
     */
    fun stitch(ways: List<RawWay>): List<Track> {
        class Chain(val pts: MutableList<DoubleArray>, val tags: List<Pair<String, String>>)
        val chains: MutableList<Chain?> = ways.filter { it.pts.size >= 2 }
            .map { Chain(it.pts.toMutableList(), it.tags) }
            .toMutableList()
        var changed = true
        while (changed) {
            changed = false
            for (i in chains.indices) {
                val a = chains[i] ?: continue
                for (j in i + 1 until chains.size) {
                    val b = chains[j] ?: continue
                    val merged = when {
                        same(a.pts.last(), b.pts.first()) ->
                            Chain(a.pts.apply { addAll(b.pts.drop(1)) }, a.tags)
                        same(a.pts.last(), b.pts.last()) ->
                            Chain(a.pts.apply { addAll(b.pts.asReversed().drop(1)) }, a.tags)
                        same(a.pts.first(), b.pts.first()) ->
                            Chain(b.pts.apply { addAll(0, a.pts.drop(1)) }, b.tags)
                        same(a.pts.first(), b.pts.last()) ->
                            Chain(b.pts.apply { addAll(a.pts.asReversed().drop(1)) }, b.tags)
                        else -> null
                    } ?: continue
                    chains[i] = merged
                    chains[j] = null
                    changed = true
                    break
                }
            }
        }
        return chains.filterNotNull().map { Track(it.pts, lengthM(it.pts), it.tags) }
    }

    /** La línea que lee el rider en la fila: «Pista · 3,2 km · grava». Sin superficie escrita
     *  la línea se queda sin ella: no se inventa. */
    fun lineFor(t: Track): String {
        val km = t.meters / 1000.0
        // Locale.ROOT: la línea se pinta en las dos superficies y no puede salir «3,2 km» en
        // unas y «3.2 km» en otras según el locale de la JVM que pinte.
        val len = if (km >= 10) "%.0f km".format(java.util.Locale.ROOT, km) else "%.1f km".format(java.util.Locale.ROOT, km)
        val surf = surfaceWord(t.tags)
        return if (surf == null) "Pista · $len" else "Pista · $len · $surf"
    }

    /** Los candidatos cerca del centro: pistas cuyo punto más cercano al centro esté a
     *  [radiusM] o menos, ordenadas de la más cercana a la más lejana. */
    fun nearby(centerLat: Double, centerLng: Double, radiusM: Double, tracks: List<Track>): List<Found> =
        tracks.mapNotNull { t ->
            val d = t.pts.minOf { Geo.meters(centerLat, centerLng, it[0], it[1]) }
            if (d > radiusM) null else Found(t, lineFor(t)) to d
        }.sortedBy { it.second }.map { it.first }
}