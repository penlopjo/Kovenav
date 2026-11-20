package es.penlopjo.kovenav.nav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmSteps
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The router ask (P6): one HTTPS GET with `steps=true`, answered on a background thread.
 *
 * The two servers the app can ask are the public OSRM and Valhalla instances. The reply is
 * read by `OsmSteps.decode`, which is strict: a truncated reply or a `500` HTML page is
 * `null`, and a `null` never becomes a road on the map.
 *
 * `overview=full` + `geometries=polyline` are the knobs that make the answer usable: `full`
 * gives the road of the whole route (not only the road of each step, which loses the joins),
 * and `polyline` is the 5-digit form `OsmSteps.polyline` reads.
 *
 * The phone's default network is the phone data: the Kove hotspot has no uplink, so the
 * request goes out on mobile data, as the tiles do.
 */
object OsmRouter {

    /** The public OSRM bike profile. Overridable in Ajustes (a self-hosted router is the same door). */
    const val DEFAULT_HOST = "https://routing.openstreetmap.de/routed-bike"

    private val executor = Executors.newSingleThreadExecutor()

    /**
     * Ask the router for the road through `waypoints` (lat, lng). The answer is published on
     * `KoveState.osmPlan`, and the road is published as the route envelope so the phone, the
     * panel and the framing read it like any SDK route.
     */
    fun request(waypoints: List<Pair<Double, Double>>, host: String = DEFAULT_HOST) {
        if (waypoints.size < 2) {
            KoveLog.add("router", "no hay camino que pedir: menos de 2 puntos")
            return
        }
        KoveLog.add("router", "pidiendo camino a $host (${waypoints.size} puntos)")
        executor.execute {
            val body = fetch(waypoints, host)
            if (body == null) {
                KoveState.osmPlan.value = null
                return@execute
            }
            val plan = OsmSteps.decode(body)
            if (plan == null) {
                KoveLog.add("router", "respuesta no legible (no es JSON de router)")
                KoveState.osmPlan.value = null
            } else {
                KoveLog.add(
                    "router",
                    "camino: ${plan.steps.size} pasos, ${plan.totalMeters} m, ${plan.totalSeconds} s, " +
                        "geometría ${plan.pts.size} puntos",
                )
                KoveState.osmPlan.value = plan
                OsmSteps.publish(plan, "camino del router")
                KoveState.requestRoutesFrame("camino del router")
            }
        }
    }

    /**
     * The ask as a URL: OSRM wants **`lon,lat`** in the coordinate list (the classic OSRM bug
     * is sending `lat,lon`, which answers a road that starts in the Gulf of Guinea), and the
     * two knobs that make the reply usable are `steps=true` (the maneuvers) and
     * `overview=full` + `geometries=polyline` (the whole road in the 5-digit form
     * `OsmSteps.polyline` reads). A pure function, so the order is asserted in JVM.
     */
    fun urlOf(waypoints: List<Pair<Double, Double>>, host: String = DEFAULT_HOST): String {
        val q = waypoints.joinToString(";") { "${it.second},${it.first}" }
        return "$host/route/v1/driving/$q?steps=true&overview=full&geometries=polyline"
    }

    private fun fetch(waypoints: List<Pair<Double, Double>>, host: String): String? {
        val url = urlOf(waypoints, host)
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.requestMethod = "GET"
            // The public OSRM instance answers **403** to a request with the default Java
            // `User-Agent` (the demo server is free and asks the client to name itself). Without
            // this header the rider's `Calcular` never gets a road, and the log says `403`.
            c.setRequestProperty("User-Agent", "KoveNav/1.0 (rider app; contact: penlopjo.es)")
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
}
