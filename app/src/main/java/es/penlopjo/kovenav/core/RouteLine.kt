package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction

/**
 * One mark beside the road: what kind it is, the glyph the line draws, the words under it,
 * where it falls along the route, **how many km are ahead of the rider**, and how far it is from the
 * asphalt.
 */
data class LineMark(
    val kind: String,
    val icon: String,
    val label: String,
    /** Route km of the point of the line this mark is closest to. */
    val kmAlong: Double,
    /** Kilometres **from the rider to the mark** (`kmAlong - kmNow`). The rider asked for the road
     *  that is **ahead**, not for `total - kmAlong`: at the start, the destination must read the whole
     *  ride (`35,6 km`), not `0 m` behind the last mark. */
    val kmAhead: Double,
    /** Straight-line km from the road (the projection on the polyline). */
    val offKm: Double,
)

/** One mark with the row (in the rail's own unit, measured from the top edge) its label got, after the
 *  lay. The rail runs **bottom-to-top**, so a small `y` is a far km and `y = railH - rowH` is the row of
 *  the rider. */
data class LinePlaced(val mark: LineMark, val y: Int)

/**
 * The **route line**: the vertical rail the app hangs on the **left** of the map, which fills as
 * the rider advances, and paints the POIs that lie beside the road with the km that are **ahead**
 * of the rider. **The rail runs bottom-to-top** (`RouteLine.slotOf`): the start and the rider disc at
 * the bottom, the `🏁` at the top, and the ride climbs upward, because the rider asked for the line to
 * run that way (2026-11-23) — a top-to-bottom rail put the road ahead under the rider's thumb and made
 * the progress read upside-down.
 *
 * Why a line on the left: the rider asked for a line that **fills** with the ride, with each POI
 * labelled by the road **ahead** of the rider. The top strip is removed: a horizontal bar and a
 * vertical rail in the same top-left stack buy duplication and take map. The line is the single
 * progress surface, with its own measured band (`MapLeftBand`), and the same pure math: the road
 * `km`/`kmAhead`, the `RoadPois` corridor, the `RadarStore` census.
 *
 * What is painted is **the ticked POI kinds** (`KoveRuntime.roadPoiCats`, the same ticks the chips row
 * uses
 * and the Ajustes rows write) plus the waypoints and the destination, which are the route itself.
 *
 * Everything here is pure (points, km, marks, slots), so it runs on the JVM in `RouteLineTest`:
 * the line the rider reads is the same code checked there, including the lay (the marks that want the
 * same row: one keeps its true slot, the other is dropped, see [lay]).
 */
object RouteLine {

    /** The kinds the line paints, with the `RoadPois.CATS` keys, plus the route's own two. */
    const val WP = "wp"
    const val DEST = "dest"
    /** **La salida del raíl** (decidida por el rider el 2026-11-27, A33): al guiar, la salida está **detrás**
     *  del rider, así que no entra como marca de delante (`km > kmNow`), y el raíl se quedaba sin su borde de
     *  abajo (``en la línea de progreso no se ve la salida``). La salida pasa a ser el **origen del raíl**: un
     *  glifo fijo en la fila de abajo, con el km **andado**, no una marca de delante. */
    const val START = "start"

    /**
     * A POI of the corridor is painted on the rail only if it lies within this many km of the asphalt.
     *
     * **La cota es lo que el rider ve desde el manillar** (A32, medido en campo el 2026-11-27:
     * `hay POIs que se muestran en la línea de navegación, pero luego no están en la vía real`). Con la
     * cota vieja de **1,0 km**, una gasolinera de una carretera paralela entraba como marca pintada en el
     * km **proyectado** sobre el raíl, y el rider leía `⛽ 3,2 km` de una gasolinera a la que nunca llega
     * desde esta carretera: la línea mentía sobre la vía real. La cota del rider es la anchura de lo que se
     * ve desde el manillar a 60 km/h, **100-200 m**, y el valor en vigor lo fija la lectura de campo
     * ([cutWords] es la línea que lo mide en el log).
     *
     * Es **más estrecha** que los 1,0 km del corredor de `RoadPois`, y a posta: el corredor es la **lista de
     * paradas que el rider puede insertar** (una gasolinera a 800 m por un camino lateral es una parada
     * válida), el raíl es **lo que el rider ve desde el sillín**. Dos filtros, dos significados, y ninguna de
     * las dos superficies pinta lo que la otra filtra.
     */
    const val MAX_OFF_KM = 0.15

    /** A speed camera is not a POI: it is a roadside object. A radar 1 km off the asphalt is a
     *  camera on a parallel service road, not a risk on this ride, so the radar cut is 50 m.
     *  The Places cut stays wider because a gas station can legally sit on a side road. */
    const val RADAR_MAX_OFF_KM = 0.05

    /** The marks the phone paints, nearest ahead. */
    const val MAX_MARKS = 7

    /** The marks the Kove panel paints: the panel has no scroll, and the rail is 600 px wide, so
     *  the labels the rider reads at a distance are capped shorter than on the phone. */
    const val MAX_PANEL_MARKS = 5

    /** The default kinds, the two the rider named: radars and gas stations. */
    val DEFAULT_KINDS = setOf("radar", "gas")

    /** The glyph of a kind: the `RoadPois.CATS` icon for a POI, and the two route glyphs. */
    fun iconOf(kind: String): String =
        RoadPois.CATS.firstOrNull { it.key == kind }?.icon
            ?: when (kind) { DEST -> "🏁"; WP -> "●"; else -> "•" }

    /**
     * The progress pair `(kmNow, totalKm)` of the line, the **same numbers for the phone and the
     * painted panel**.
     *
     * The SDK road (`totalMeters` / `remainingMeters`, set by `publishTbt` while guiding) is the
     * progress the rider rides, so it wins when guiding. Planning, with no guide, the road is the
     * polyline of the stops, and the progress is the projection of the position on it.
     *
     * The pair is always from one source: mixing an SDK `totalKm` with a straight-line `kmNow` is a
     * fill fraction that does not move with the ride.
     */
    /**
     * The progress pair `(kmNow, totalKm)` of the line, the **same numbers for the phone and the
     * painted panel**.
     *
     * `guiding` is the door: the SDK road (`totalMeters` / `remainingMeters`) is the progress the rider
     * rides **while guiding**, and the Tbt of the last guided route is **stale** the rest of the time —
     * a stale `remainingMeters = 0` with a `totalMeters` of 35 km puts the rider disc at the destination
     * at kilometre 0 of a new ride, which is the field symptom the rider reported.
     *
     * With no guide, the road is [road] (the SDK polyline the probe answered, else the stops), the total
     * is its length, and the progress is the projection of the position on it.
     */
    fun progress(
        road: List<Pair<Double, Double>>,
        guiding: Boolean,
        tbtTotalMeters: Int,
        tbtRemainingMeters: Int,
        lat: Double?,
        lng: Double?,
    ): Pair<Double?, Double> {
        val sdkTotal = if (guiding && tbtTotalMeters > 0) tbtTotalMeters / 1000.0 else 0.0
        val sdkNow = if (sdkTotal > 0.0 && tbtRemainingMeters >= 0)
            sdkTotal - tbtRemainingMeters / 1000.0 else null
        val roadTotal = RouteRoad.lengthKm(road)
        val total = if (sdkTotal > 0.0) sdkTotal else roadTotal
        val kmNow = if (sdkNow != null) sdkNow
            else if (lat != null && road.size >= 2) RoadPois.projectFull(road, lat, lng!!).first else null
        return kmNow to total
    }

    /**
     * The marks ahead, in route order:
     *
     * - the **waypoints** and the destination, always (they are the route, not a POI kind);
     * - the corridor POIs whose `kind` is ticked, with a **fresh** projection: `kmAlong` is stale
     *   when the route is recomputed, and `distRiderM` is the distance to the rider at search time,
     *   never the distance to the road, so the side-road cut is only the fresh `offKm`;
     * - the radars that **face** the rider (`facing`): a camera looking the other way is not a risk
     *   on this ride, and marking it trains the rider to ignore the marks;
     * - **ahead of the rider** (`kmAlong > kmNow`; with no fix, the whole road is ahead);
     * - **beside the road** (`offKm <= MAX_OFF_KM`);
     * - capped to the nearest [MAX_MARKS], so a 400 km ride does not paint a rail of dots.
     *
     * A **one-stop** card has no stop-polyline, so the road is the SDK road [road]: the destination,
     * the corridor POIs and the radars all land on the polyline the SDK drew, and the line paints with
     * one stop. With no road (no probe answered), there is no corridor and no rail marks.
     *
     * `scale` puts the road km on the same fraction as `totalKm` (`totalKm / road length`), so a gas
     * station at half the polyline lands at half the rail when the total is the road the SDK published.
     *
     * `kmAhead` is the label the rail prints: the mark's road km minus the rider's km. With no fix,
     * the rider is at the start, so the mark's own `kmAlong` is the road ahead.
     */
    fun marks(
        route: List<Prediction>,
        coords: Map<String, Pair<Double, Double>>,
        pois: List<RoadPoi>,
        radars: List<RadarOnRoute>,
        kinds: Set<String>,
        kmNow: Double?,
        totalKm: Double,
        road: List<Pair<Double, Double>>,
    ): List<LineMark> {
        val pts = route.mapNotNull { p -> coords[p.placeId] }
        if (pts.isEmpty() || totalKm <= 0.0) return emptyList()
        val cum = RoadPois.cumulative(pts)
        val roadTotal = RouteRoad.lengthKm(road)
        val hasRoad = roadTotal > 0.0
        val scale = if (hasRoad) totalKm / roadTotal
            else if (cum.last() > 0.0) totalKm / cum.last() else 1.0
        val out = mutableListOf<LineMark>()
        var i = 0
        for (p in route) {
            if (!coords.containsKey(p.placeId)) continue
            if (i >= cum.size) break
            val pt = coords[p.placeId]!!
            val km = when {
                p === route.last() -> totalKm
                hasRoad -> RoadPois.project(road, pt.first, pt.second).first * scale
                else -> cum[i] * scale
            }
            if (kmNow == null || km > kmNow) {
                val last = p === route.last()
                out.add(LineMark(if (last) DEST else WP, iconOf(if (last) DEST else WP),
                    p.primary, km, km - (kmNow ?: 0.0), 0.0))
            }
            i++
        }
        if (hasRoad) {
            pois.filter { kinds.contains(it.kind) }.forEach { p ->
                val (kmA, off) = RoadPois.project(road, p.lat, p.lng)
                val km = kmA * scale
                if (off <= MAX_OFF_KM && km <= totalKm && (kmNow == null || km > kmNow)) {
                    out.add(LineMark(p.kind, iconOf(p.kind), p.name, km, km - (kmNow ?: 0.0), off))
                }
            }
            if (kinds.contains("radar")) {
                radars.filter { it.facing }.forEach { r ->
                    val km = r.kmAlong * scale
                    if (r.offKm <= RADAR_MAX_OFF_KM && km <= totalKm && (kmNow == null || km > kmNow)) {
                        out.add(LineMark("radar", iconOf("radar"),
                            r.radar.limitKmh?.toString() ?: "📷", km, km - (kmNow ?: 0.0), r.offKm))
                    }
                }
            }
        }
        val sorted = out.sortedBy { it.kmAlong }
        if (sorted.size <= MAX_MARKS) return sorted
        // **Las dos puntas no son negociables** (medido en campo el 2026-11-27: `en la linea de progreso no
        // se ve ni la salida ni la llegada, parece que se sale de los bordes`). El `take` puro cortaba por
        // km, y la llegada (`km = totalKm`, la más lejana) era la primera en caer. El tope se queda con la
        // llegada y con los más cercanos al rider; `lay` ya pone la llegada en la fila de arriba
        // (`rankOf(DEST) = 0`) y la salida en la de abajo, así que el raíl se queda con sus dos bordes.
        return (sorted.take(MAX_MARKS - 1) + sorted.last()).distinct().sortedBy { it.kmAlong }
    }

    /**
     * The label the rail prints: the glyph and **what is ahead of the rider** (`🏁 35,6 km`,
     * `⛽ 2,4 km`, `📷 950 m`). The POI **name** and the radar **limit** are not printed on the rail:
     * the rail is a scale, not a list, the name lives in the map pin and the chips row, and the limit
     * lives in the radar card of the top-left (`LIMIT_CIRCLE`). A wider label buys letters and takes
     * map, and the map is what the rider rides by.
     */
    fun tag(mark: LineMark): String =
        if (mark.kind == START) "● ${aheadLabel(-mark.kmAhead)} andados"
        else "${mark.icon} ${aheadLabel(mark.kmAhead)}"

    /** **La marca de la salida** (A33, la A del rider): al guiar va en el **borde de abajo** del raíl, y su
     *  palabra es el km **andado**, no el km de delante. En planificación (`kmNow == null`) no hace falta: la
     *  salida ya es la primera marca `●` del raíl en km 0. */
    fun origin(kmNow: Double?, totalKm: Double): LineMark? {
        if (kmNow == null || totalKm <= 0.0) return null
        return LineMark(START, "●", "Salida", 0.0, -kmNow, 0.0)
    }

    /** The fill of the rail: 0 at the start, 1 at the destination. No fix, no fill. The rail runs
     *  **bottom-to-top**, so the fill **grows from the bottom**: the painted fraction is `fill` of the
     *  rail measured from the bottom edge, and the rider disc sits at the top of that fill. */
    fun fillFrac(kmNow: Double?, totalKm: Double): Float =
        if (kmNow == null || totalKm <= 0.0) 0f else (kmNow / totalKm).toFloat().coerceIn(0f, 1f)

    /** **La barra del raíl va del centro de la salida al centro de la llegada, ni antes ni después** (la
     *  petición del rider del 2026-11-27). Pintar la barra de `0` a `railH` la hacía salir de las dos puntas:
     *  por arriba de la `🏁` y por abajo de la salida. El borde de arriba es el **centro** de la fila de la
     *  llegada (`y = 0`), el de abajo es el **centro** de la fila de la salida (`y = railH - rowH`). */
    fun barTop(railH: Int, rowH: Int): Float = rowH / 2f

    /** El borde de abajo de la barra: el centro de la fila de la salida. El llenado **arranca ahí**. */
    fun barBottom(railH: Int, rowH: Int): Float = railH - rowH / 2f

    /** La cabeza del llenado (la y donde vive la **flecha** del rider): arranca en el centro de la salida
     *  (km 0) y sube hacia el centro de la llegada (`km = totalKm`). En el mismo unit del raíl (dp del móvil,
     *  px de la TFT). */
    fun fillHead(kmNow: Double?, totalKm: Double, railH: Int, rowH: Int): Float {
        val f = fillFrac(kmNow, totalKm)
        val top = barTop(railH, rowH)
        val bottom = barBottom(railH, rowH)
        return bottom - f * (bottom - top)
    }

    /**
     * The labels, laid out **on the scale**, and the rail runs **bottom-to-top**: the start at the bottom
     * row, the destination at the top row, the road climbing away from the rider (the rider asked for the
     * line to run upwards, 2026-11-23, not the other way round). Each mark keeps its own slot
     * `y = railH - rowH - kmAlong / total * (railH - rowH)`, and **nothing is pushed**. A gas station at
     * km 10 and a radar at km 11 on a rail of 182 dp want the same row: pushing the second one down made
     * the rail a pile of letters that no longer matched the road (the label of km 11 sat at the km-12
     * place, and the pile ran off the bottom), which is what the rider measured. So the rail paints
     * **the marks that matter at their true slot**:
     * - the slot is the mark's own fraction of the road, measured **from the bottom**, clamped to the row
     *   that fits;
     * - a mark whose row is already taken is **dropped**, never moved (see [dropped]);
     * - who keeps the row is the priority of [rankOf]: `🏁`, then the waypoints `●`, then the radar `📷`,
     *   then the corridor POIs; inside one priority, the mark **nearest to the rider** takes it, because
     *   the rider reads what comes first;
     * - the accepted rows are returned sorted by `y`, so the rail reads **bottom-to-top as the road**
     *   (`y = 0` is the destination row, `y = railH - rowH` is the row of the rider).
     *
     * The unit is the rail's own (dp on the phone, px on the panel): the function is the same on both
     * screens, so the same two marks 200 m apart drop on the phone and drop on the bike. What the rail
     * hides is **not painted under the rail** (the rider asked the POI summary out of the line, 2026-11-23):
     * the count of the drops goes to the field log (`N caída(s)`), and the mark itself keeps living in the
     * map pin and in the chips row. See [dropped].
     */
    fun lay(marks: List<LineMark>, totalKm: Double, railH: Int, rowH: Int, origin: LineMark? = null): List<LinePlaced> {
        if (totalKm <= 0.0 || railH <= 0 || rowH <= 0) return emptyList()
        val taken = mutableListOf<IntRange>()
        val accepted = mutableListOf<LinePlaced>()
        // **El borde de abajo es de la salida** (A33): la fila de abajo se reserva antes de repartir las
        // marcas, así que una marca en km 0 no puede quedarse con el borde cuando el raíl ya dice la salida.
        if (origin != null) {
            val y0 = railH - rowH
            taken.add(y0 until y0 + rowH)
            accepted.add(LinePlaced(origin, y0))
        }
        for (m in marks.sortedWith(compareBy({ rankOf(it.kind) }, { it.kmAlong }))) {
            val y = slotOf(m.kmAlong, totalKm, railH, rowH)
            // Two labels overlap when their **rows** cross, not only when one slot is inside the other:
            // a row of `rowH` px blocks the row that starts within it.
            if (taken.any { y < it.last + 1 && it.first < y + rowH }) continue
            taken.add(y until y + rowH)
            accepted.add(LinePlaced(m, y))
        }
        return accepted.sortedBy { it.y }
    }

    /** The row (in the rail's own unit, measured **from the top**, as Compose and the Android view tree
     *  measure it) of a road km: the rail runs **bottom-to-top**, so km 0 is the bottom row
     *  (`railH - rowH`) and the destination is the top row (`0`). See [lay]. */
    fun slotOf(kmAlong: Double, totalKm: Double, railH: Int, rowH: Int): Int {
        if (railH <= rowH) return 0
        val slotFromBottom = ((kmAlong / totalKm) * (railH - rowH)).toInt().coerceIn(0, railH - rowH)
        return railH - rowH - slotFromBottom
    }

    /** The priority of a mark when two want the same row (see [lay]): the route first, then the
     *  warning, then the corridor. A camera is a risk of fine; a gas station is a comfort. */
    fun rankOf(kind: String): Int = when (kind) {
        DEST -> 0
        START -> 0
        WP -> 1
        "radar" -> 2
        else -> 3
    }

    /** The marks the rail **dropped** (see [lay]): they are on the road and the map pin shows them, the
     *  rail has no room for them without breaking the scale. */
    fun dropped(marks: List<LineMark>, placed: List<LinePlaced>): List<LineMark> {
        val kept = placed.map { it.mark }.toSet()
        return marks.filter { it !in kept }
    }

    /** The words under a mark: the road **ahead** of the rider (`850 m`, `2,4 km`). */
    fun aheadLabel(kmAhead: Double): String = RoadPois.distLabel((kmAhead * 1000).toInt())

    /** La cota de la línea, en metros: la palabra que Ajustes y el log escriben (150 m, dentro de la banda
     *  de 100-200 m del rider, A32). */
    fun cutMeters(): Int = (MAX_OFF_KM * 1000).toInt()

    /**
     * Las palabras de la cota, **para que el campo la pueda medir** (A32, norma dura 5: una puerta sin log
     * no se puede comprobar).
     *
     * La cota no se puede ajustar desde el escritorio: lo que se necesita en campo es saber cuántos POI
     * tickados caen dentro, cuántos caen fuera, **la más lejos que entra** y **la más cerca que se queda
     * fuera**. Esas dos distancias son la banda: si el rider ve la marca más lejos que entra, la cota está
     * bien; si el rider ve una de las que quedaron fuera, la cota es corta, y si el rider no ve la que entró,
     * es larga. La línea se escribe con el log de la línea de las dos superficies (el raíl del teléfono y el
     * raíl pintado de la Kove), así que la misma lectura vale para las dos.
     *
     * Pure: `RoadPois.project` sobre la carretera, y `MAX_OFF_KM`. El corte de los radares (`RADAR_MAX_OFF_KM`,
     * 50 m) es otro filtro y se dice en su propia línea, no aquí.
     *
     * **Las dos palabras de vacío no son la misma cosa** (medido en el teléfono el 2026-11-28): el log pintaba
     * `☕ Café 📷 Radar` y, en la misma línea, `ningún tipo tickado`. Los tipos **sí** estaban tickados, y el
     * corredor tenía POIs, ninguno del tipo tickado: el `⛽` de la búsqueda anterior no es `☕`. Decirlo con
     * `ningún tipo tickado` manda al campo a mirar los ticks cuando lo que falla es el corredor, así que
     * la línea dice la causa, no la conclusión.
     */
    fun cutWords(pois: List<RoadPoi>, road: List<Pair<Double, Double>>, kinds: Set<String>): String {
        val cut = cutMeters()
        val ticked = pois.filter { kinds.contains(it.kind) }
        if (ticked.isEmpty()) {
            if (kinds.isEmpty()) return "cota $cut m · ningún tipo tickado"
            return "cota $cut m · el corredor no tiene POI de los tipos tickados (${pois.size} en el corredor)"
        }
        if (road.size < 2) return "cota $cut m · sin carretera medida: la cota no se aplica"
        val offs = ticked.map { (RoadPois.project(road, it.lat, it.lng).second * 1000).toInt() }.sorted()
        val inside = offs.filter { it <= cut }
        val outside = offs.filter { it > cut }
        val inW = if (inside.isEmpty()) "ninguna dentro" else "la más lejos ${inside.last()} m"
        val outW = if (outside.isEmpty()) "ninguna fuera" else "la más cerca ${outside.first()} m"
        return "cota $cut m · ${inside.size}/${ticked.size} dentro ($inW) · ${outside.size} fuera ($outW)"
    }

    /** The words Ajustes prints under the ticks: which kinds are on, and the cut the rail applies. */
    fun kindsLabel(kinds: Set<String>): String {
        if (kinds.isEmpty()) return "ningún tipo: la línea sólo pinta la ruta"
        return RoadPois.CATS.filter { kinds.contains(it.key) }.joinToString(" ") { "${it.icon} ${it.label}" }
    }
}
