package es.penlopjo.kovenav.core

import java.util.Locale

/**
 * The two route families, and the ONE road table the rider reads.
 *
 * The rider's rule (the 2026-11-21 session): **the route of roads goes to Google Maps, the route
 * with paths goes to OSM**. So there is one Ajustes switch, `Rutas solo por caminos legales`, and
 * it picks the engine, not a flavour of the same engine:
 *
 * - **off (the default)** = `ONROAD` = the Google Maps Navigation SDK. Its roads are the first set
 *   below: the paved, signposted network a motorbike is legal on.
 * - **on** = `OFFROAD` = the OSM router, which is the only one that will put a `track` and a legal
 *   path into the route. The Google SDK has no knob for it: `RoutingOptions` exposes
 *   `avoidHighways` / `avoidTolls` / `avoidFerries` and nothing about a road type, and the measured
 *   public Valhalla server **ignores** `excludes`, `melexclude` and `exclude_unclassified`
 *   (`tmp/probes/2026-11-21-osm-offroad/notes.txt`: Valladolid→Zamora answers the same 104.2 km
 *   with every one of those knobs).
 *
 * **The road table is one, and it is per road type, not per vehicle.** It is the legend the rider
 * reads under the switch, the line `Calcular` prints, and the reason the 4 `Tipo de ruta` options
 * are painted disabled in the offroad family: `avoidHighways` / `avoidTolls` are SDK knobs, the
 * public router does not read them, so a row that paints active and asks nothing is a lie.
 *
 * The legality in the labels is **Spanish law for a motorbike** (RGC): `footway`, `pedestrian`,
 * `steps`, `bridleway` and a private track are not legal for a motorbike, so the second set has
 * those marked as not legal, and they do not enter the route. `track` and `cycleway` are legal for
 * a motorbike only on the specific signs (the cycle-priority street, the pedestrian zone with
 * access, the public track open to traffic). The app does not know the signs of a road; the
 * legality it paints is the **road type**, and the rider carries the law, as the docs say.
 *
 * **JVM-testable**: `engineOf`, `typesEnabled`, `labelOf`, `rowsOf`, `pathSetActive` are pure.
 * `rowsOf` is the row model the phone card and the painted Kove card both draw from, so the rows
 * of the card cannot be two different lists on the two surfaces.
 */
object RouteFamily {

    /** The prefs key of the switch, loaded on app start. */
    const val KEY_LEGAL_PATHS = "legal_paths_only"

    /** The engine that answers the route. */
    enum class Engine { SDK, OSM }

    /** The switch is the whole rule: off = Google, on = the OSM router. */
    fun engineOf(legalPathsOnly: Boolean): Engine = if (legalPathsOnly) Engine.OSM else Engine.SDK

    /** The first set: the roads that are ALWAYS in the route, legal for a motorbike. */
    val ROAD_SET = listOf(
        "motorway" to "autopista",
        "trunk" to "autovía",
        "primary" to "nacional",
        "secondary" to "comarcal",
        "tertiary" to "local",
        "unclassified" to "camino público sin clasificación",
        "residential" to "calle",
        "service" to "servidumbre",
        "living_street" to "zona residencial",
        "track (legal: señal de ciclo/peatonal con acceso, o camino público)",
        "cycleway (legal: ciclocalle o ciclo-peatonal con acceso)",
        "shared lane (calzada compartida)",
    )

    /** The second set, added **only when the switch is on**, and marked with its legality.
     *  The ones marked `NO legal para moto` do not enter the route. */
    val PATH_SET = listOf(
        "path (sendero: legal sólo si es ciclo-peatonal con acceso a moto)",
        "pedestrian (zona peatonal: NO legal para moto)",
        "footway (senda: NO legal para moto)",
        "steps (escaleras: NO legal para moto)",
        "bridleway (camino de caballería: NO legal para moto)",
        "unclassified con access=private/no (camino privado: NO legal)",
    )

    /** The roads the rider is offered in the second set. */
    val pathSetLabels = PATH_SET

    /** The 4 `Tipo de ruta` options are SDK knobs (`avoidHighways`, `avoidTolls`): active in
     *  ONROAD, painted disabled in OFFROAD, where the public router ignores them. */
    fun typesEnabled(legalPathsOnly: Boolean): Boolean = !legalPathsOnly

    /** The reason painted under the disabled rows, and printed in the log. */
    fun reasonDisabled(legalPathsOnly: Boolean): String =
        "el servidor público de rutas ignora las exclusas, sólo cambia el perfil de coste"

    /** The family line `Calcular` prints: the engine, the sets that enter, and the ones that do not. */
    /** The label of the row **the rider touched** (`card/alt::<n>`): an ONROAD row is the route
     *  type the SDK answered, an OFFROAD row is the road of the router. The phone writes it and
     *  the painted Kove card writes it, so the words are one function. */
    fun rowLabel(legalPathsOnly: Boolean, n: Int, variants: List<RouteVariant>, plan: OsmPlan?): String {
        if (legalPathsOnly) {
            val km = plan?.let { String.format(Locale.ROOT, "%.1f", it.roughKm) } ?: "0.0"
            return "camino del router ($km km de camino)"
        }
        return variants.getOrNull(n)?.type?.label ?: "ruta $n"
    }

    fun labelOf(legalPathsOnly: Boolean): String =
        if (!legalPathsOnly) "ONROAD: Google, set de siempre (asfalto señalizado)"
        else "OFFROAD: OSM, set de siempre + caminos legales; los NO legales para moto no entran"

    /** One route row of the card. `index` is the row number, the same number in the key.
     *  [curviness] is the Todo T3.3 score of the row's road (degrees/km, [Curviness]), `null`
     *  when the geometry was not measurable: the row paints the score or none, never an invented
     *  one. */
    data class RouteRow(
        val index: Int,
        val km: Int,
        val min: Int,
        val label: String,
        val active: Boolean,
        val curviness: Double? = null,
    )

    /** La puntuación como la fila la añade a sus números (Todo T3.3): " · 320°/km", o nada
     *  cuando la geometría no fue medible — la fila pinta la puntuación o ninguna, nunca una
     *  inventada. El teléfono y la carta pintada leen esta misma palabra. */
    fun curvinessSuffix(c: Double?): String {
        val label = c?.let { "${it.toInt()}°/km" } ?: return ""
        return " · $label"
    }

    /**
     * The rows the card paints, in one function the two surfaces read.
     *
     * - ONROAD: one row per route the SDK answered, labelled with its `Tipo de ruta`, the selected
     *   type marked `●` (`RouteVariants.displayOrder` puts the selected type first).
     * - OFFROAD: the road the router answered is one row, labelled `camino`, marked `●` when the
     *   rider has touched it. The public server answers **one** route (measured: `max_alternates=3`
     *   and `alternatives=3` both give 1 route, 104.233 km), so offroad is one row today; the row
     *   model and the keys are ready for more, and the phone is one row today as well, so the
     *   rider reads the same shape in the two families.
     * - Nothing computed: no rows, and the card head keeps `Calcular` active with one stop.
     */
    fun rowsOf(legalPathsOnly: Boolean, variants: List<RouteVariant>, plan: OsmPlan?, selectedRow: Int): List<RouteRow> =
        if (engineOf(legalPathsOnly) == Engine.SDK) {
            // Una sonda que no dio carretera no es una fila: la fila pintaba «0 km» y el rider lo
            // leía como medida (parte del rider 2026-12-26: «en algunos casos pone 0 km»). `index`
            // sigue siendo el identificador de la sonda, así que `pickRow` y las cartas conservan
            // su clave aunque queden huecos.
            variants.mapIndexedNotNull { i, v ->
                if (v.meters <= 0) null
                else RouteRow(i, v.meters / 1000, v.seconds / 60, v.type.label, selectedRow == i, v.curviness)
            }
        } else {
            if (plan == null) emptyList()
            else listOf(
                RouteRow(
                    index = 0,
                    km = plan.totalMeters / 1000,
                    min = plan.totalSeconds / 60,
                    label = "camino del router" + (if (plan.roughKm > 0f) " (${plan.roughKm} km de camino)" else ""),
                    active = selectedRow == 0,
                    curviness = plan.curviness,
                )
            )
        }

}