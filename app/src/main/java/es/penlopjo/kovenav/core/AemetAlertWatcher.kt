package es.penlopjo.kovenav.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Todo Fase D (D2): el **cuándo** y el estado de los avisos AEMET en ruta (la regla pura vive en
 * [AemetAlerts] y se prueba en `AemetAlertsTest`; el fetch en [AemetAlertClient]).
 *
 * El patrón es el de [WeatherWatcher] pero **solo** (no hay sección que lo pida a demanda: el
 * rider no quiere ir a mirar si hay un temporal): muestrea el interruptor, la ruta y la carta, y
 * cuando el interruptor está encendido y hay ruta, pide los avisos (la caché de 1 h de
 * [AemetAlertClient] evita el gasto), los queda por los que **pisan la carretera** (muestreo cada
 * 15 km, más el final: una zona de aviso mide decenas de kilómetros, 15 km no se la pierde) y
 * publica [alerts] — **una sola mesa que pintan las dos superficies** (norma dura 3): la carta del
 * móvil pinta la peor; la TFT pinta la misma (pendiente, requiere [hardware]).
 *
 * La voz sigue el patrón de episodios de [RideAlerter]/[TrackWatcher]: **una vez por código de
 * aviso** mientras esté activo (`aemet:<code>`), con buecer aunque la voz esté apagada (regla de
 * T0.5) y **una línea de log por aviso** (norma dura 5, área `avisos`). Los códigos que dejan de
 * estar activos vuelven al pool, así que una renovación futura vuelve a avisar; cambiar de
 * carretera vacía el pool (ruta nueva, avisos nuevos).
 *
 * Sin ruta, con el interruptor apagado o sin red: [alerts] queda vacía y la superficie pinta
 * «sin avisos», nunca un crash (receta D: el fetch loguea y devuelve lista vacía).
 */
object AemetAlertWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    private val _alerts = MutableStateFlow<List<AemetAlerts.Aviso>>(emptyList())

    /** Los avisos activos que pisan la ruta actual, rojo primero: los pinta la carta del móvil
     *  (y la TFT cuando su línea entre, norma dura 3). */
    val alerts: StateFlow<List<AemetAlerts.Aviso>> = _alerts

    /** Episodios de voz: códigos ya dichos. Se vacían al cambiar la carretera y cuando un aviso
     *  deja de estar activo (una renovación vuelve a avisar). */
    private val spoken = HashSet<String>()
    private var roadSig = ""
    private var loading = false

    /** Cerrar la aplicación muta los avisos (rider 2026-12-30): parar la guía cambia la ruta y
     *  ese cambio dispara [refresh], que decía el aviso de nieblas justo al cerrar; con la app
     *  fuera de la pantalla el aviso no tiene sentido. */
    var muted: Boolean = false
        private set

    /** Idempotente: lo llama [es.penlopjo.kovenav.KoveNavApplication] al arrancar. Muestrea el
     *  interruptor, la ruta y la carta (no el latido de la GPS: los avisos no dependen de dónde
     *  esté el rider, sino de qué ruta lleva). */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            merge(
                KoveState.aemetAlertsEnabled.map { it },
                KoveRuntime.route.map { it.size },
                KoveState.routeEnvelope.map { it.size },
            ).collect { refresh() }
        }
    }

    /** La puerta de cierre desde recientes llama aquí: mutea, vacía los episodios y deja la
     *  carta sin avisos. */
    fun muteForTaskRemoval() {
        muted = true
        spoken.clear()
        _alerts.value = emptyList()
    }

    /** La siguiente tarea que arranca vuelve a abrir los avisos: el proceso en caché se
     *  reutiliza y [start] no vuelve a llamarse. */
    fun reopenForNewTask() {
        muted = false
    }

    private suspend fun refresh() {
        if (loading) return
        if (muted) {
            _alerts.value = emptyList()
            return
        }
        if (!KoveState.aemetAlertsEnabled.value) {
            _alerts.value = emptyList()
            return
        }
        val route = KoveRuntime.route.value
        if (route.isEmpty()) {
            _alerts.value = emptyList()
            spoken.clear()
            roadSig = ""
            return
        }
        val road = RouteRoad.of(RouteOps.routePoints(), KoveState.routeEnvelope.value)
        val sig = "${road.size}:${KoveState.routeEnvelope.value.size}"
        if (sig != roadSig) {
            roadSig = sig
            spoken.clear() // carretera nueva: avisos nuevos, episodios nuevos
        }
        if (road.size < 2) {
            _alerts.value = emptyList()
            return
        }
        loading = true
        try {
            val alerts = AemetAlertClient.fetch()
            val active = AemetAlerts.active(alerts, System.currentTimeMillis())
            val mine = AemetAlerts.worstFirst(AemetAlerts.alertsForRoute(active, samplesOf(road)))
            _alerts.value = mine
            // Episodios: una vez por código mientras esté activo; los que se van, vuelven al pool.
            spoken.retainAll(mine.map { it.code }.toSet())
            for (a in mine) {
                if (a.severity >= 1 && a.code !in spoken) {
                    spoken.add(a.code)
                    val line = AemetAlerts.lineFor(a)
                    RideAlerter.speak(line, "aemet:${a.code}")
                    RideAlerter.buzz()
                    KoveLog.add("avisos", line)
                }
            }
        } finally {
            loading = false
        }
    }

    /** Puntos de la carretera para cruzar con los polígonos de los avisos: cada 15 km más el
     *  final, o todos si la carretera es corta. En orden **GeoJSON** `[lng, lat]`: la carretera
     *  vive en `(lat, lng)` (la mesa de [RouteRoad.of]) y los polígonos de AEMET en `[lng, lat]`. */
    private fun samplesOf(road: List<Pair<Double, Double>>): List<DoubleArray> {
        if (road.size <= 30) return road.map { doubleArrayOf(it.second, it.first) }
        val cum = RoadPois.cumulative(road)
        val total = cum.last()
        val out = ArrayList<DoubleArray>()
        var km = 0.0
        while (km < total) {
            val p = RoadPois.pointAtKm(road, cum, km)
            out.add(doubleArrayOf(p.second, p.first))
            km += 15.0
        }
        val last = road.last()
        out.add(doubleArrayOf(last.second, last.first))
        return out
    }
}