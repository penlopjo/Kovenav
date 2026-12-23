package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng

/**
 * One maneuver of an OSM router reply, with the road it is on and the metres the rider
 * drives before reaching it.
 *
 * OSRM (`routing.openstreetmap.de/routed-bike`, `routed-car`) answers `steps=true` as a list
 * of steps per leg, each with `distance` (metres), `duration` (seconds), `name` (the road the
 * step runs on), `ref` (the number on the sign), `destinations` (the places the sign points
 * to), a `maneuver` (`type` + `modifier`) and its own `geometry` polyline. **The maneuver is
 * at the START of the step**: the rider drives the step *after* making the turn, so the turn
 * at the end of step *n* is the maneuver of step *n+1*. Reading the maneuver of the step the
 * rider is inside gives a card that tells the turn the rider has already taken, which is the
 * bug the guide tests close.
 *
 * Valhalla answers the same keys (`type`, `modifier`, `name`, `distance`, `duration`) with a
 * few extra names (`continue`, `exit_number`), so the tables below accept both.
 */
data class OsmStep(
    val type: String,
    /** `left`, `right`, `slight left`, `sharp right`, `straight`, `uturn`, `fork left`,
     *  `merge right`, `on ramp`, … (Valhalla writes `slight_left`, so the table normalizes). */
    val modifier: String,
    val name: String,
    val ref: String,
    val dest: String,
    /** Roundabout exit number (0 = the router did not say). */
    val exit: Int,
    val meters: Int,
    val seconds: Int,
    /** Kilometres of route where the step starts (the maneuver) and where it ends. */
    val kmStart: Double,
    val kmEnd: Double,
    /** The step's own geometry, `(lat, lng)`, the road the rider drives on this step. */
    val pts: List<Pair<Double, Double>>,
    /** Valhalla writes the instruction in the rider's language (`language` at top level of the
     *  request), so the step carries it. OSRM's `instruction` is English, so the OSRM decoder
     *  leaves this empty and [OsmSteps.instr] builds the Spanish from type + modifier + name. */
    val text: String = "",
)

/** The whole route the router answered: the steps in order, the full polyline, the totals. */
data class OsmPlan(
    val steps: List<OsmStep>,
    /** The full road: the step geometries glued end to end, `(lat, lng)`. It is the envelope
     *  the phone and the TFT paint, the corridor the radars are searched on, and the line the
     *  rider's position is projected onto. */
    val pts: List<Pair<Double, Double>>,
    val totalMeters: Int,
    val totalSeconds: Int,
    /** Cumulative km of [pts] (`RoadPois.cumulative`), computed once at decode. */
    val cum: List<Double>,
    /** Kilometres of the route on an **unpaved** road (`rough` in a Valhalla maneuver). It is the
     *  road fact the public server publishes: `road_class` is not in its maneuvers, and
     *  `leg.summary` gives `has_highway` / `has_toll` / `has_ferry`, so `rough` is what a legal
     *  path sweep can be measured against (`tmp/probes/2026-11-21-osm-offroad`: Potes→Espama
     *  bicycle 14.4 km of rough of 23.5 total, pedestrian 27.8 of 29.7, auto 12.9 of 85.8). */
    val roughKm: Float = 0f,
    /** Puntuación de curvidad de [pts] (Todo T3.3, [Curviness], grados/km): la fila de la carta
     *  la lee. Se calcula al decodificar (un solo cálculo, estable de por vida del plan). */
    val curviness: Double? = null,
    /** Los alternativos que el router contestó (Todo T3.3): puntuados y listos para un servidor
     *  que conteste más de uno. El público **no** contesta ninguno (medido 2026-12-23), así que
     *  la carta pinta una fila; la guía cabalga el camino principal. */
    val alternates: List<OsmAlternateRoute> = emptyList(),
)

/** Un camino alternativo que contestó el router (Todo T3.3): totales, carretera y puntuación de
 *  curvidad. El servidor público contesta **ninguno** (medido 2026-12-23 en
 *  `tmp/probes/2026-12-23-valhalla-alternates`: `max_alternates` y `alternates` contestan una
 *  ruta), así que este es el modelo listo para un servidor que conteste más de uno; la guía
 *  cabalga el camino principal, así que los alternativos se puntúan, no se cabalga. */
data class OsmAlternateRoute(
    val meters: Int,
    val seconds: Int,
    /** La carretera del alternativo: las formas de sus piernas pegadas extremos a extremos,
     *  `(lat, lng)`. */
    val pts: List<Pair<Double, Double>>,
    /** Puntuación de curvidad (Todo T3.3, [Curviness], grados/km), o `null` si no es medible. */
    val curviness: Double?,
)

/**
 * The OSM router reply turned into steps the app can guide on.
 *
 * **Why the app has to build the Spanish text**: the router's own `instruction` is English
 * (`"Turn right onto A-2"`), and the Kove rider reads Spanish on the phone card and on the
 * bike screen. The text is built from `type` + `modifier` + `name` + `destinations`, the same
 * fields Google's Spanish voice uses, so the card and the voice say the same thing.
 *
 * **Why the icon is the Kove id, not the Google maneuver int**: the Kove HUD has 9 icon slots
 * (see [es.penlopjo.kovenav.kove.KoveProtocol.koveIcon]) and the Navigation SDK maneuver ints
 * are Google's. An OSM route has no SDK maneuver, so the mapping is written here and the test
 * asserts the ids the dashboard understands: 1 hard left, 2 hard right, 3 slight left,
 * 4 slight right, 7 u-turn, 8 roundabout, 11 destination, 0 nothing.
 *
 * The decoder is pure (no Android, no network, no `org.json`), so `OsmStepsTest` proves it on
 * the JVM against a router reply written by hand, which is the only way a reply can be proved
 * without the bike.
 */
object OsmSteps {

    /** Decode a router reply. `null` when it is not a route: malformed JSON, `code` other than
     *  `Ok` (OSRM answers `NoRoute` / `NotFound` / `TooBigRoutingPoints`), no legs, no steps.
     *  Each case is logged, because in the field "la guía OSM no arranca" has to read as the
     *  reason, not as a crash. */
    fun decode(text: String, precision: Int = 5): OsmPlan? {
        val root = JsonSmall.parse(text) as? Json.Obj
        if (root == null) {
            KoveLog.add("osm", "la respuesta del router no era JSON: no hay ruta que guiar")
            return null
        }
        val code = root.s("code")
        if (code.isNotEmpty() && code != "Ok") {
            KoveLog.add("osm", "el router dijo $code (${root.s("message")}): no hay ruta")
            return null
        }
        val route = (root.a("routes").firstOrNull() as? Json.Obj)
        if (route == null) {
            KoveLog.add("osm", "el router respondió sin routes")
            return null
        }
        val legs = route.a("legs")
        if (legs.isEmpty()) {
            KoveLog.add("osm", "el router respondió sin legs: no hay pasos")
            return null
        }
        // All the legs of one route in order: a multi-stop route is one list of steps, so the
        // km odometer is the route's, not each leg's.
        val raw = legs.flatMap { (it as? Json.Obj)?.a("steps") ?: emptyList() }
        if (raw.isEmpty()) {
            KoveLog.add("osm", "el router respondió con legs vacías")
            return null
        }
        val steps = ArrayList<OsmStep>()
        val pts = ArrayList<Pair<Double, Double>>()
        var km = 0.0
        for (sj in raw) {
            val o = sj as? Json.Obj ?: continue
            val m = o.o("maneuver") as? Json.Obj
            val stepPts = OsmRoute.polyline(o.s("geometry"), precision).map { it.latitude to it.longitude }
            if (pts.isEmpty()) {
                pts.addAll(stepPts)
            } else if (stepPts.isNotEmpty()) {
                // OSRM closes a step on the same point the next step opens on: gluing them
                // without dropping the duplicate puts the same coordinate twice in the line,
                // and a zero-length segment is a bearing of 0 (the heading-up camera points
                // north on every turn).
                val dup = stepPts.first().first == pts.last().first && stepPts.first().second == pts.last().second
                pts.addAll(if (dup) stepPts.drop(1) else stepPts)
            }
            val meters = o.i("distance")
            val kmStart = km
            km += meters / 1000.0
            steps.add(
                OsmStep(
                    type = m?.s("type") ?: o.s("type"),
                    modifier = m?.s("modifier") ?: o.s("modifier"),
                    name = o.s("name"),
                    ref = o.s("ref"),
                    dest = o.s("destinations").ifEmpty { m?.s("exit_to") ?: "" },
                    exit = (m?.i("exit_count") ?: 0).takeIf { it > 0 } ?: (m?.i("exitNumber") ?: 0).takeIf { it > 0 } ?: (m?.i("exit_number") ?: 0),
                    meters = meters,
                    seconds = o.i("duration"),
                    kmStart = kmStart,
                    kmEnd = km,
                    pts = stepPts,
                ),
            )
        }
        if (steps.isEmpty()) return null
        // The route totals: the route's own numbers, not the sum of the steps (the router can
        // round a step, and the rider reads the total Google-style from the route).
        val total = route.i("distance").takeIf { it > 0 } ?: steps.sumOf { it.meters }
        val time = route.i("duration").takeIf { it > 0 } ?: steps.sumOf { it.seconds }
        val cum = RoadPois.cumulative(pts)
        KoveLog.add(
            "osm",
            "ruta del router: ${steps.size} pasos · ${(total / 1000.0)} km · ${cum.size} punto(s) de la línea",
        )
        return OsmPlan(steps, pts, total, time, cum)
    }

    /** The compass direction a modifier means, in Spanish letters (`izquierda` / `derecha` /
     *  `recto` / `cambio de sentido`). The two routers write the same families with two
     *  spellings, so `slight_left` and `slight left` are read as one family. */
    internal fun dirOf(modifier: String): String {
        val m = modifier.replace('_', ' ').trim().lowercase()
        return when {
            m == "uturn" || m == "u-turn" -> "cambio de sentido"
            m.endsWith("left") -> "izquierda"
            m.endsWith("right") -> "derecha"
            m == "straight mod" || m == "straight" || m == "none" || m.isEmpty() -> "recto"
            else -> "recto"
        }
    }

    /** How sharply the direction is worded: a `slight`/`sharp` qualifier is what tells a
     *  motorway exit from a street corner, and the rider decides the line with it.
     *  The verbs are written lowercase: they are the middle of a sentence (`Al final de la
     *  calle, gira a la izquierda`), and [instr] capitalizes them when they open one. */
    private fun turnVerb(modifier: String): String {
        val m = modifier.replace('_', ' ').trim().lowercase()
        val d = dirOf(m)
        val how = when {
            m.startsWith("sharp") -> "bruscamente"
            m.startsWith("slight") -> "levemente"
            m.startsWith("bear") -> "suavemente"
            else -> ""
        }
        return when (d) {
            "cambio de sentido" -> "haz un cambio de sentido"
            "recto" -> "sigue recto"
            "izquierda" -> if (how.isEmpty()) "gira a la izquierda" else "gira $how a la izquierda"
            "derecha" -> if (how.isEmpty()) "gira a la derecha" else "gira $how a la derecha"
            else -> "sigue recto"
        }
    }

    /** A letter that opens a sentence is capital in Spanish, and the verbs of [turnVerb] are
     *  written lowercase because they also sit after a comma. */
    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    /** ` en Calle de X`, ` hacia A-2 · Madrid`: the road the maneuver leads onto, and the
     *  places the sign names. The card has one line, so `ref`/`dest` only enter when the
     *  name is not there: a sign without a street name is the motorway case, and a street
     *  name is what the rider matches against the street in front. */
    private fun onto(s: OsmStep): String {
        if (s.name.isNotEmpty()) return " en ${s.name}"
        if (s.dest.isNotEmpty()) return " hacia ${s.dest}"
        if (s.ref.isNotEmpty()) return " en ${s.ref}"
        return ""
    }

    /** The Spanish instruction of a step: the card line and the voice text, one builder for
     *  both, so the rider never hears a text the card does not show. Valhalla answers a
     *  localized instruction (`language = es` in the request), so the Spanish the server wrote
     *  is read as-is: [OsmValhalla] fills `text`, and the table below is the OSRM path, the
     *  router that answers no text. */
    fun instr(s: OsmStep): String = s.text.ifEmpty { when (s.type) {
        "depart" -> if (s.name.isEmpty()) "Empieza la ruta" else "Sigue por ${s.name}"
        "arrive" -> "Llega a tu destino"
        "turn" -> cap(turnVerb(s.modifier)) + onto(s)
        "end of road" -> "Al final de la calle, " + turnVerb(s.modifier) + onto(s)
        "uturn", "u-turn" -> cap(turnVerb(s.modifier)) + onto(s)
        "merge" -> "Incorpórate a la ${dirOf(s.modifier)}${onto(s)}"
        "on ramp", "off ramp" -> "Coge la salida a la ${dirOf(s.modifier)}" +
            (if (s.dest.isNotEmpty()) " hacia ${s.dest}" else onto(s))
        "fork" -> "Mantente a la ${dirOf(s.modifier)}${onto(s)}"
        "roundabout", "roundabout turn" ->
            if (s.exit > 0) "En la rotonda, toma la salida ${s.exit}${onto(s)}"
            else "En la rotonda, " + turnVerb(s.modifier) + onto(s)
        // OSRM-bike (the profile the app asks) answers the exit of a roundabout as its own step,
        // and the Spanish roundabouts have no `exit_count`: what the rider needs is the road he
        // leaves the circle on, which lives in `ref`/`name` of this step. Measured in the
        // Valladolid reply: `ref` = `VA-900`, `name` empty, `exit_count` absent.
        "exit roundabout" -> "Sal de la rotonda" + onto(s)
        "continue" -> if (s.name.isEmpty()) "Continúa" else "Continúa por ${s.name}"
        "new name" -> if (s.name.isEmpty()) "Continúa" else "Continúa por ${s.name}"
        "notification" -> if (s.name.isEmpty()) "Continúa" else "Continúa por ${s.name}"
        else -> if (s.name.isEmpty()) "Continúa" else "Continúa por ${s.name}"
    } }

    /** The Kove HUD icon id of a step (the `icon` of the NAVI JSON, port 17818). */
    fun icon(s: OsmStep): Int = when (s.type) {
        "arrive" -> 11
        "roundabout", "roundabout turn", "exit roundabout" -> 8
        "uturn", "u-turn" -> 7
        "depart", "new name", "notification", "continue" -> 0
        else -> when (dirOf(s.modifier)) {
            "cambio de sentido" -> 7
            "recto" -> 0
            "izquierda" -> if (s.modifier.replace('_', ' ').lowercase().startsWith("slight")) 3 else 1
            "derecha" -> if (s.modifier.replace('_', ' ').lowercase().startsWith("slight")) 4 else 2
            else -> 0
        }
    }

    /** The router road as points the phone overlay and the TFT paint (`LatLng`, the type the
     *  envelope Flow holds). */
    fun latLngs(plan: OsmPlan): List<LatLng> = plan.pts.map { LatLng(it.first, it.second) }

    /** Publish the router road as the road to paint, and ask the framing: it is the same
     *  [OsmRoute.publish] an imported GPX uses, so an OSM route guided by the app and an OSM
     *  route imported from a touring app land on the map the same way. */
    fun publish(plan: OsmPlan, reason: String) {
        OsmRoute.publish(latLngs(plan), reason)
    }

    /** The text the rider reads for the step ahead, in the card: `Gira a la derecha en X`
     *  plus, when the router said it, the sign places. One line, no second line. */
    fun cardLine(s: OsmStep): String = instr(s)
}
