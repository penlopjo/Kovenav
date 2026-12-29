package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * El vigía de la carrera simulada (banco OFFROAD sin moto): mientras [OsmSimState.running],
 * un latido por segundo avanza [OsmSimState.distM] con [OsmSim.advance] y escribe
 * [KoveState.position] con [OsmSim.at] sobre la carretera del router. El latido de 1 Hz de
 * [NavCoordinator] lee esa posición y alimenta `OsmNav.tick`, la carta del móvil, la TFT y la
 * voz: la carrera simulada recorre el mismo camino que un GPS real, así que la prueba no
 * necesita moto ni móvil en la calle.
 *
 * Idempotente, como [TrackGuideWatcher]. Sólo pinta con plan y navegación arrancados: `Simular`
 * antes de `Seguir` queda armado y arranca solo cuando la guía existe.
 */
object OsmSimWatcher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false
    private var firstPoint = false

    /** Se llama al arrancar la app, junto a [TrackGuideWatcher.start]. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            while (true) {
                delay(1000)
                if (!OsmSimState.running.value) {
                    firstPoint = false
                    continue
                }
                val plan = KoveState.osmPlan.value ?: continue
                if (!KoveState.navRunning.value) continue
                val dist = OsmSim.advance(OsmSimState.distM.value, OsmSimState.speedKmh.value, 1f)
                OsmSimState.distM.value = dist
                val ll = OsmSim.at(plan.pts, plan.cum, dist) ?: continue
                KoveState.position.value = LatLng(ll.first, ll.second)
                if (!firstPoint) {
                    firstPoint = true
                    KoveLog.add("guia-osm", "la simulación pinta su primer punto sobre la carretera del router")
                }
                if (dist >= plan.totalMeters) {
                    OsmSimState.stop()
                    KoveLog.add(
                        "guia-osm",
                        "la simulación llegó al destino: ${plan.totalMeters} m a ${OsmSimState.speedKmh.value.toInt()} km/h",
                    )
                }
            }
        }
    }
}