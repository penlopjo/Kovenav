package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveLog

/**
 * The Valhalla reply, read as an [OsmPlan].
 *
 * **The app asks Valhalla, not OSRM, for the offroad family.** Measured in
 * `tmp/probes/2026-11-21-osm-offroad`:
 *
 * - The public OSRM server (`routing.openstreetmap.de/routed-bike`, `routed-car`) answers
 *   `400 InvalidQuery` for every exclude knob tested (`exclude_av`, `exclude_features`,
 *   `exclude_preset`, `access`, `surface_type`), so it cannot be asked for legal paths.
 * - The public Valhalla server **ignores** `excludes`, `melexclude` and `exclude_unclassified`
 *   (Valladolid→Zamora answers the same 104.2 km / 4157 s with all of them), so the road table in
 *   [RouteFamily] is the **legend and the log line**, not a request that the public server obeys.
 *   The only knob that moves the route is `costing` (Potes→Espama: auto 85.8 km, motorcycle 88.3,
 *   bicycle 23.5, pedestrian 29.7), which is why `OFFROAD` asks `costing=bicycle`: the profile is
 *   the lever the server answers, and bicycle is the one that reads as **camino** for the rider
 *   (campo 2026-12-29: la ruta de moto «va por carreteras»; sondeo Fuensaldaña→Traspinedo:
 *   moto+no autovía 50,8 km con 24 % de su forma sobre el track del rider, bicycle 35,2 km con
 *   43 %). A second lever measured on 2026-12-29 (sondeo `tmp/sweeps/2026-12-29-offroad-autovia`):
 *   `costing_options.motorcycle.use_highways=false` IS answered — Valladolid→Medina drops 58.5 km /
 *   `has_highway=true` to 35.1 km / `has_highway=false` — so the explicit motorcycle profile keeps
 *   it; `use_tracks` is answered with the same route (ignored), motorcycle or bicycle alike.
 * - `max_alternates=3` and `alternatives=3` answer **one** route (104.233 km), so offroad paints
 *   one row today, in the phone and in the Kove.
 *
 * **The reply is not the OSRM shape `OsmSteps.decode` reads.** Valhalla answers:
 *
 * - `trip.status` = 0, `trip.summary.length`/`time` = the totals;
 * - `shape` is per **leg**, not top level, and `begin_shape_index` / `end_shape_index` of a
 *   maneuver are **indices into that leg's shape** (measured: 0..20, 20..35, 35..45);
 * - `length` is **km** and `time` is **seconds** (OSRM answers meters);
 * - the Spanish instruction needs `language` at **top level** (OSRM gives the Spanish in the
 *   `destination` strings only, the `instruction` stays English);
 * - `type` is an **int** (`OsmSteps` reads string names), `street_names` (not `name`) is the road,
 *   `exit_number` in a roundabout, `travel_type` is the mode (`driving`, `pedestrian`),
 *   `rough` is the flag for an unpaved road, and `leg.summary` carries
 *   `has_highway` / `has_toll` / `has_ferry` — the road facts the public server publishes, with no
 *   `road_class` in the maneuvers.
 *
 * The **int types are mapped from the strings measured in the replies** (see [TYPES]): 1 depart,
 * 3 straight, 4 arrive, 5/6 destination, 8 continue, 9 bear right, 10 turn right, 11 sharp right,
 * 15 turn left, 16 bear left, 18 off ramp, 20 exit, 22 straight, 23 merge right, 24 merge left,
 * 26 roundabout, 27 exit roundabout, 40 stairs. An int not measured stays `generic`: the Spanish
 * string the router wrote is the instruction, and the Kove arrow is 0 (straight), which is the
 * safe glyph for a maneuver the app has not seen.
 */
object OsmValhalla {

    
    /** The int -> (type, modifier) table, annotated with the Spanish string measured for each.
     *  The OSRM string names are reused, so `OsmSteps.instr`, `OsmSteps.icon` and the TBT card
     *  read a Valhalla step the same way they read an OSRM step. */
    val TYPES: Map<Int, Pair<String, String>> = mapOf(
        1 to ("depart" to "straight"),          // "Empiece la ruta en Calle de la Catedral"
        3 to ("generic" to "straight"),         // "Conduzca hacia el norte por Calle de la Catedral"
        4 to ("arrive" to "finish"),            // "Ha llegado a su destino"
        5 to ("destination" to "right"),        // "Su destino está a la derecha"
        6 to ("destination" to "left"),         // "Su destino está a la izquierda"
        8 to ("continue" to "straight"),        // "Continúe en AP-6"
        9 to ("bear" to "right"),               // "Manténgase a la derecha para permanecer en Calle"
        10 to ("turn" to "right"),              // "Gire a la derecha hacia Calle de la Salud"
        11 to ("turn" to "sharp right"),        // "Gire completamente a la derecha"
        15 to ("turn" to "left"),               // "Gire a la izquierda"
        16 to ("bear" to "left"),              // "Siga por la izquierda"
        18 to ("off ramp" to "right"),          // "Tome la vía de salida"
        20 to ("fork" to "right"),              // "Tome la salida 68B (Autovía de Castilla)"
        22 to ("generic" to "straight"),         // "Manténgase a la recto"
        23 to ("merge" to "right"),             // "Manténgase a la derecha para tomar Calle del Mercado"
        24 to ("merge" to "left"),              // "Manténgase a la izquierda para tomar A-42"
        26 to ("roundabout" to "straight"),      // "Haga la rotonda y tome la salida 1.º"
        27 to ("exit roundabout" to "straight"), // "Salga de la rotonda"
        40 to ("stairs" to "straight"),          // "Tome las escaleras"
    )

    /** The request body the app sends: `language` at top level, locations in Valhalla's `lat/lon`
     *  object form, `units=km`, the profile of the family, `max_alternates` asked (the public
     *  server answers one, so the row model is ready and the reply is measured as it comes). */
    fun bodyOf(waypoints: List<Pair<Double, Double>>, costing: String = "bicycle"): String {
        val locs = waypoints.joinToString(",") { """{"lat":${it.first},"lon":${it.second}}""" }
        // OFFROAD significa «por caminos»: la promesa de la fila «Rutas solo por caminos legales»
        // es camino, no carretera. El perfil `motorcycle` (aunque mande `use_highways=false`, que
        // sí contesta el servidor) sigue leyendo como carretera para el rider: campo 2026-12-29
        // «va por carreteras». Sondeo 2026-12-29 (Fuensaldaña→Traspinedo, valhalla1): moto+no
        // autovía 50,8 km · 86 min y sólo el 24 % de su forma a <300 m del track del rider; moto
        // base 45,5 km · 42 min (100 % del track: es su track de carretera); bicycle 35,2 km ·
        // 133 min (43 %), el perfil más quieto que contesta el servidor. OFFROAD pide `bicycle`;
        // `motorcycle` queda como perfil explícito con su `use_highways=false`.
        val opts =
            if (costing == "motorcycle") ""","costing_options":{"$costing":{"use_highways":false}}""" else ""
        return """{"locations":[$locs],"costing":"$costing"$opts,"language":"es","units":"km","max_alternates":3}"""
    }

    /** The public Valhalla instance rejects more locations than this (field 2026-12-28: `Calcular`
     *  with a 97-stop card answered `400 Exceeded max locations: 10`). The cap is a rule, so it is
     *  pure and asserted in JVM: first and last stop always travel, the middle ones travel evenly
     *  spread along the card. The router sees a corridor, not the census; the card keeps all its
     *  stops and the rider's log says how many the router was asked for. */
    const val MAX_LOCATIONS = 10

    fun capLocations(
        waypoints: List<Pair<Double, Double>>,
        max: Int = MAX_LOCATIONS,
    ): List<Pair<Double, Double>> {
        if (waypoints.size <= max) return waypoints
        if (max <= 2) return listOf(waypoints.first(), waypoints.last())
        val span = waypoints.size - 1.0
        val out = ArrayList<Pair<Double, Double>>(max)
        out += waypoints.first()
        for (i in 1 until max - 1) {
            val idx = Math.round(span * i / (max - 1)).toInt()
            out += waypoints[idx.coerceIn(1, waypoints.size - 2)]
        }
        out += waypoints.last()
        return out
    }

    /** Decode the reply: the steps in order, the road as points, the totals, the km of `rough`.
     *  Null on a non-route answer, with the reason in the log (the server's own `status_message`). */
    fun decode(text: String): OsmPlan? {
        val root = JsonSmall.parse(text) as? Json.Obj ?: run {
            KoveLog.add("router", "el router no ha contestado JSON: no es una ruta")
            return null
        }
        val trip = root.o("trip") as? Json.Obj ?: run {
            KoveLog.add("router", "el router no ha dado trip: no es una ruta")
            return null
        }
        if (trip.i("status") != 0) {
            KoveLog.add("router", "el router no ha encontrado ruta: ${trip.s("status_message")}")
            return null
        }
        val legs = trip.a("legs")
        if (legs.isEmpty()) return null
        val steps = ArrayList<OsmStep>()
        val full = ArrayList<Pair<Double, Double>>()
        var roughKm = 0f
        var kmStart = 0.0
        for (legJ in legs) {
            val leg = legJ as? Json.Obj ?: continue
            val shapeStr = leg.s("shape")
            if (shapeStr.isEmpty()) continue
            // Valhalla's shape is **per leg**, and the maneuver indices point into it. The road of
            // the route is the leg shapes **joined**: the leg after a waypoint starts at the point
            // the leg before ends at, and that repeated point is dropped — the progress bar and
            // the painted envelope count metres, and a repeated point is a 0 m step a bar reads as
            // a stall, so `cum` of the joined road is the rule the rider rides.
            val all = OsmRoute.polyline(shapeStr, 6)
            if (all.isEmpty()) continue
            val dropFirst = full.isNotEmpty() &&
                all.first().latitude == full.last().first && all.first().longitude == full.last().second
            full.addAll(all.drop(if (dropFirst) 1 else 0).map { it.latitude to it.longitude })
            val base = full.size - all.size            // index of leg point 0 in the joined road
            for (mJ in leg.a("maneuvers")) {
                val m = mJ as? Json.Obj ?: continue
                val b = m.i("begin_shape_index")
                val e = m.i("end_shape_index")
                // `end_shape_index` is the last shape point of the maneuver (inclusive), and the
                // indices are per leg: a slice that runs off the leg is not a step.
                if (b < 0 || e < b || e >= all.size) continue
                val stepPts = full.slice((base + b)..(base + e))
                val km = m.d("length")          // Valhalla answers km, OSRM answers meters
                val meters = (km * 1000).toInt()
                val seconds = m.d("time").toInt()
                if ((m.o("rough") as? Json.Bool)?.v == true) roughKm += km.toFloat()
                val t = TYPES[m.i("type")]      // an int not in the table is `generic`, not a guess
                steps.add(
                    OsmStep(
                        type = t?.first ?: "generic",
                        modifier = t?.second ?: "straight",
                        name = namesOf(m),
                        ref = "",
                        dest = "",
                        exit = m.i("exit_number"),
                        meters = meters,
                        seconds = seconds,
                        kmStart = kmStart,
                        kmEnd = kmStart + km,
                        pts = stepPts,
                        text = m.s("instruction"),
                    )
                )
                kmStart += km
            }
        }
        if (steps.isEmpty()) {
            KoveLog.add("router", "el router ha contestado ruta sin pasos: no se puede guiar")
            return null
        }
        val sum = trip.o("summary") as? Json.Obj
        val totalMeters = ((sum?.d("length") ?: 0.0) * 1000).toInt()
        val totalSeconds = (sum?.d("time") ?: 0.0).toInt()
        return OsmPlan(
            steps = steps,
            pts = full,
            totalMeters = if (totalMeters > 0) totalMeters else steps.sumOf { it.meters },
            totalSeconds = if (totalSeconds > 0) totalSeconds else steps.sumOf { it.seconds },
            cum = RoadPois.cumulative(full),
            roughKm = roughKm,
            // Todo T3.3: la puntuación de curvidad del camino principal y los alternativos que
            // el servidor conteste (el público ninguno, medido; el decodificador está listo).
            curviness = Curviness.scoreOf(full),
            alternates = decodeAlternates(root),
        )
    }

    /** Los alternativos de la respuesta (Todo T3.3): cada uno es un `TripPath` con la forma de
     *  `trip` (piernas con `shape`, `summary` arriba). El servidor público contesta **ninguno**
     *  (medido 2026-12-23 en `tmp/probes/2026-12-23-valhalla-alternates`: `max_alternates: 3` y
     *  `alternates: 3` contestan una sola ruta), así que se decodifica a la defensiva: los que no
     *  traen carretera se saltan, y si nada decodifica la lista queda vacía. La guía cabalga el
     *  camino principal, así que los alternativos se puntúan ([Curviness]), no se cabalga. */
    fun decodeAlternates(root: Json.Obj): List<OsmAlternateRoute> {
        val alts = root.a("alternates").mapNotNull { altJ ->
            val alt = altJ as? Json.Obj ?: return@mapNotNull null
            val road = roadOfLegs(alt.a("legs"))
            if (road.size < 2) return@mapNotNull null
            val sum = alt.o("summary") as? Json.Obj
            OsmAlternateRoute(
                meters = ((sum?.d("length") ?: 0.0) * 1000).toInt(),
                seconds = (sum?.d("time") ?: 0.0).toInt(),
                pts = road,
                curviness = Curviness.scoreOf(road),
            )
        }
        if (alts.isNotEmpty()) {
            KoveLog.add(
                "router",
                "el router ha dado ${alts.size} alternativo(s): se puntúan, la guía cabalga el camino principal",
            )
        }
        return alts
    }

    /** La carretera de un `TripPath`: las formas de sus piernas pegadas extremos a extremos,
     *  quitando el punto repetido de la costura (la misma regla que [decode], pero sin pasos —
     *  los alternativos no se cabalga, solo se miden y se puntúan). */
    private fun roadOfLegs(legs: List<Json>): List<Pair<Double, Double>> {
        val full = ArrayList<Pair<Double, Double>>()
        for (legJ in legs) {
            val leg = legJ as? Json.Obj ?: continue
            val shapeStr = leg.s("shape")
            if (shapeStr.isEmpty()) continue
            val all = OsmRoute.polyline(shapeStr, 6)
            if (all.isEmpty()) continue
            val dropFirst = full.isNotEmpty() &&
                all.first().latitude == full.last().first && all.first().longitude == full.last().second
            full.addAll(all.drop(if (dropFirst) 1 else 0).map { it.latitude to it.longitude })
        }
        return full
    }

    /** Valhalla answers `street_names` as an **array** of names (the road has two names on the
     *  sign), so the row joins them: `Calle de X · VA-900`. `JsonSmall` has no string accessor for
     *  an array, and a decoder that reads `m.s("street_names")` on an array gets `""` — the card
     *  would say "turn" with no road, which is a road name invented out of nothing. */
    fun namesOf(m: Json.Obj): String =
        m.a("street_names").mapNotNull { (it as? Json.Str)?.v }.joinToString(" · ")

    /** The instruction the rider hears: the Spanish the router wrote. Valhalla answers it in the
     *  `instruction` of each maneuver, so the app does not have to build it from the type. */
    fun instrOf(step: OsmStep): String = step.text.ifEmpty { OsmSteps.instr(step) }

    /** El cuerpo de `/height` como lo lee Valhalla (Todo T3.1, **medido** 2026-12-23 en el
     *  servidor público): `shape` es una lista de objetos `lat`/`lon` — la misma forma que las
     *  locations de [bodyOf]. La petición **plana** (sin `range`) contesta el array `height`
     *  limpio (una altitud por punto, en metros); con `range: true` contesta `range_height` con
     *  pares `[distancia acumulada, altitud]`. La app usa la forma plana y acumula los km con su
     *  propia geometría ([ElevationProfile.cumulativeKms]): una sola geometría, no dos. */
    fun heightBodyOf(coords: List<Pair<Double, Double>>): String {
        val pts = coords.joinToString(",") { """{"lat":${it.first},"lon":${it.second}}""" }
        return """{"shape":[$pts]}"""
    }

    /** Decodifica la respuesta de `/height`: el array `height` (metros, una por punto de la
     *  forma). `null` en un error, en un JSON que no lo es o en un array que no viene: el `error`
     *  del servidor va al log, así el rider sabe por qué no hay perfil en vez de un silencio. */
    fun decodeHeights(text: String): List<Double>? {
        val root = JsonSmall.parse(text) as? Json.Obj ?: run {
            KoveLog.add("router", "el servidor de altitud no ha contestado JSON")
            return null
        }
        val error = root.s("error")
        if (error.isNotEmpty()) {
            KoveLog.add("router", "el servidor de altitud dijo: $error")
            return null
        }
        val heights = root.a("height").mapNotNull { (it as? Json.Num)?.v }
        if (heights.isEmpty()) {
            KoveLog.add("router", "el servidor de altitud no ha dado alturas")
            return null
        }
        return heights
    }
}
