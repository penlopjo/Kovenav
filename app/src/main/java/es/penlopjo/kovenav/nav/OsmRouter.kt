package es.penlopjo.kovenav.nav

import es.penlopjo.kovenav.core.BRouterLocal
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.OsmValhalla
import es.penlopjo.kovenav.core.RouteRecalcUi
import es.penlopjo.kovenav.core.KoveLog
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The OFFROAD router: the OSM road, asked to **Valhalla**, decoded as [OsmPlan], published as
 * the road the phone and the Kove paint.
 *
 * **One ask, one road, one row.** [RouteFamily] decides who routes: off = the Google SDK (ONROAD),
 * on = this file (OFFROAD). The rider's rule is the road type: the road of carriageways goes to
 * Google, the road with paths goes to the router, because the SDK has no knob for a road type.
 *
 * **Why Valhalla and not OSRM (measured 2026-11-21, `tmp/probes/2026-11-21-osm-offroad`):**
 *
 * - The public OSRM server answers `400 InvalidQuery` to every exclude knob the app tested
 *   (`exclude_av`, `exclude_features`, `exclude_preset`, `access`, `surface_type`), so it cannot be
 *   asked for legal paths.
 * - The public Valhalla server **accepts** the request and ignores the excludes
 *   (`excludes`, `melexclude`, `exclude_unclassified` leave Valladolid→Zamora at the same 104.2 km
 *   / 4157 s). The only knob that moves the route is `costing`: Potes→Espama answers auto 85.8 km,
 *   motorcycle 88.3, bicycle 23.5, pedestrian 29.7. OFFROAD asks `bicycle` (campo 2026-12-29: la
 *   ruta de moto «va por carreteras»; el perfil que lee como camino es bicycle, sondeo
 *   Fuensaldaña→Traspinedo 2026-12-29), and the road table of [RouteFamily] is the legend the
 *   rider reads, not a request the server obeys.
 * - The public Valhalla answers **one** route when `max_alternates=3` is asked, so offroad paints
 *   one row today, in the phone and in the Kove.
 *
 * **The road is published as the envelope** (`OsmSteps.publish`): the phone overlay and the TFT
 * paint it as an imported GPX road, `RadarOnRoute` searches the census on it, `OsmRecalc` projects
 * the rider on it, and `MapCentre.frameOf` frames it. No new license: raw `LatLng` points.
 *
 * **The host is a row in Ajustes** (`KoveState.osmRouterHost`), so the rider can point at his own
 * Valhalla (self-hosted is the only server that obeys the excludes, and the only one that answers
 * several alternatives). The public instance asks the client to name itself: the header is sent,
 * and a request without it answers 403 (measured in the 2026-10 field session, and the same rule
 * holds for Valhalla).
 *
 * **The switch is the door of this file**: [RouteFamily.engineOf] is the rule, and `Calcular` asks
 * this router only in the OFFROAD family. The answer is asked on a daemon thread; the UI is not
 * blocked, and `KoveState.variantsBusy` is the card's busy flag while the road is on the wire.
 */
object OsmRouter {

    private const val TAG = "OsmRouter"

    /** The public Valhalla instance. The rider can type his own host in Ajustes. */
    const val DEFAULT_HOST = "https://valhalla1.openstreetmap.de"

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "OsmRouter").apply { isDaemon = true }
    }

    /** Ask the road: `Calcular` calls this with the stops of the card, in order.
     *  `OsmNav.tick` calls it with `internalRecalc = true` when the rider has left the line. */
    fun request(
        waypoints: List<Pair<Double, Double>>,
        host: String = KoveState.osmRouterHost.value,
        internalRecalc: Boolean = false,
    ) {
        if (waypoints.size < 2) {
            KoveLog.add("router", "la carta tiene $waypoints paradas: el router necesita dos")
            KoveState.variantsBusy.value = false
            return
        }
        KoveState.variantsBusy.value = true
        // El router público pide 10 locations como mucho (campo 2026-12-28: 400 con 97 paradas):
        // la carta conserva todas, el router ve un corredor. La línea al log dice cuántas.
        val capped = OsmValhalla.capLocations(waypoints)
        if (capped.size != waypoints.size) {
            KoveLog.add(
                "router",
                "la carta tiene ${waypoints.size} paradas: el router público pide " +
                    "${OsmValhalla.MAX_LOCATIONS} como mucho; se piden las ${capped.size} repartidas (primera, última e intermedias)",
            )
        }
        KoveLog.add("router", "camino pedido al router con ${capped.size} paradas")
        executor.execute {
            // L3b (Todo T4.4): la zona del rider manda. Si el motor local tiene rd5, perfil y
            // lookups, el camino se calcula en el teléfono y el servidor público ni se llama;
            // sin zona (o sin camino) se cae al Valhalla de siempre, con su línea de log.
            val zone = BRouterLocal.brouterDir(KoveLog.baseDir())
            var plan: OsmPlan? = null
            if (BRouterLocal.ready(zone)) {
                val line = BRouterLocal.route(capped, zone, BRouterLocal.profileIn(zone))
                if (line != null) {
                    plan = BRouterLocal.planOf(line)
                    KoveLog.add(
                        "router",
                        "camino del motor local: " + line.size + " puntos · " +
                            ((plan?.totalMeters ?: 0) / 1000) + " km",
                    )
                } else {
                    KoveLog.add(
                        "router",
                        "el motor local no encontró camino (${BRouterLocal.lastError}): " +
                            "se pide al router público",
                    )
                }
            }
            if (plan == null) {
                val text = fetch(capped, host)
                if (text == null) {
                    KoveState.variantsBusy.value = false
                    return@execute
                }
                plan = OsmValhalla.decode(text)
                if (plan == null) {
                    KoveState.variantsBusy.value = false
                    KoveLog.add("router", "el router no ha dado camino")
                    return@execute
                }
                KoveLog.add(
                    "router",
                    "camino: " + plan.totalMeters / 1000 + " km · " + plan.totalSeconds / 60 +
                        " min · " + plan.steps.size + " pasos · " + plan.roughKm +
                        " km de camino sin pavimentar",
                )
            }
            KoveState.variantsBusy.value = false
            KoveState.osmPlan.value = plan
            OsmSteps.publish(plan, "camino del router")
            KoveState.requestRoutesFrame("camino del router")
            if (internalRecalc) {
                val dec = RouteRecalcUi.decide(
                    "recalculo del router",
                    guiding = KoveState.navRunning.value,
                    cardOpen = KoveState.routeCardOpen.value,
                    routesOpen = KoveState.routesOpen.value,
                )
                KoveLog.add("ruta", dec.log)
                if (dec.hideCard) {
                    KoveState.routeCardOpen.value = false
                    KoveState.routesOpen.value = false
                }
            }
        }
    }

    /** The body as Valhalla reads it: `lat`/`lon` objects (not OSRM's `lon,lat` list), `language`
     *  at top level (only then are the instructions Spanish), `units=km`, `costing` = the profile
     *  of the family. A pure function, so the order and the knobs are asserted in JVM. */
    fun bodyOf(waypoints: List<Pair<Double, Double>>, costing: String = "bicycle"): String =
        OsmValhalla.bodyOf(waypoints, costing)

    private fun fetch(waypoints: List<Pair<Double, Double>>, host: String): String? {
        val url = "$host/route"
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 20000
            c.requestMethod = "POST"
            c.doOutput = true
            // The public instance answers **403** to the default Java `User-Agent` (measured in the
            // 2026-10 field session): without this header the rider's `Calcular` never gets a road.
            c.setRequestProperty("User-Agent", "KoveNav/1.0 (rider app; contact: penlopjo.es)")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(bodyOf(waypoints).toByteArray()) }
            val code = c.responseCode
            if (code != 200) {
                KoveLog.add("router", "el router respondió $code")
                null
            } else {
                c.inputStream.bufferedReader().readText()
            }
        } catch (e: Exception) {
            KoveLog.add("router", "el router no respondió: ${e.message}")
            null
        }
    }

    /** Pedir las alturas de la forma (Todo T3.1): el perfil de la ruta cuando la carta no trae
     *  el `<ele>` de un GPX. **Síncrono**: quien llama (el watcher del perfil) lo lanza en
     *  `Dispatchers.IO`; esto no bloquea la UI. Las mismas reglas que [fetch]: UA que se nombra
     *  (la instancia pública contesta 403 sin él), 8 s/20 s, y un `null` con línea de log si el
     *  servidor no contesta o contesta un error. Menos de dos puntos: `null` sin llamar. */
    fun fetchHeight(
        coords: List<Pair<Double, Double>>,
        host: String = KoveState.osmRouterHost.value,
    ): List<Double>? {
        if (coords.size < 2) return null
        val url = "$host/height"
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 20000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("User-Agent", "KoveNav/1.0 (rider app; contact: penlopjo.es)")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(OsmValhalla.heightBodyOf(coords).toByteArray()) }
            val code = c.responseCode
            if (code != 200) {
                KoveLog.add("router", "el servidor de altitud respondió $code")
                null
            } else {
                OsmValhalla.decodeHeights(c.inputStream.bufferedReader().readText())
            }
        } catch (e: Exception) {
            KoveLog.add("router", "el servidor de altitud no respondió: ${e.message}")
            null
        }
    }
}
