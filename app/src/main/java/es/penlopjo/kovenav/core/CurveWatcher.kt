package es.penlopjo.kovenav.core

import android.content.Context
import es.penlopjo.kovenav.nav.RideLocationSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Todo T2.6: el **muestreo** de las curvas peligrosas (la regla pura vive en [CurveAhead]).
 *
 * Como [RangeWatcher], no vive en el latido de 1 Hz: muestrea los Flows del estado compartido —
 * la posición (`rideFix`, T0.4, que lleva la velocidad), la carta, la carretera del SDK, el Tbt,
 * si hay guía y el interruptor — y recalcula cuando algo de eso cambia. La carretera es la de
 * [RouteRoad.of] (la del SDK cuando hay; nunca la geometría en línea recta de los stops, Todo
 * T2.6), y las curvas quedan **cacheadas por firma de la carretera** (el patrón de
 * [RadarWatch.ensureCorridor]): la polilínea del SDK sólo se reescanea cuando cambia la ruta.
 *
 * Los km del rider salen de [RouteLine.progress] (la guía del SDK cuando corre, la proyección de
 * la posición cuando no — la misma mesa que el banner de autonomía). La distancia de aviso crece
 * con la velocidad ([CurveAhead.lookaheadM], suelo de 150 m).
 *
 * «Un aviso por curva»: cada curva lleva un episodio (`curva:<índice>`) y [RideAlerter] lo dice
 * una sola vez; [RideAlerter.resetEpisodes] limpia la memoria cuando la ruta cambia. El buecer
 * suena con la voz (el interruptor de voz manda sobre la voz; el buecer es independiente, la
 * misma regla que el radar y T0.5).
 *
 * Cada aviso escribe **una línea de log** (norma dura 5), en las palabras que lee el rider. El
 * interruptor ([KoveState.curveAlertEnabled]) está **apagado por defecto**; su puerta de Ajustes
 * llega en el paso 4 de Todo T2.6. No hay tests JVM aquí: es cableado (la regla pura se prueba
 * en `CurveAheadTest`), como los watchers de autonomía y de waypooints.
 */
object CurveWatcher {

    private const val OWNER = "curvas"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Las curvas de la carretera actual, cacheadas por firma: la polilínea sólo se reescanea
     *  cuando cambia la ruta (el patrón de [RadarWatch.ensureCorridor]). */
    private var curveSig: String? = null
    private var curveKms: List<Double> = emptyList()

    /** Se llama al arrancar la app (después de [RideAlerter.init], que es la voz del aviso).
     *  Idempotente: llamarlo dos veces no arranca dos watchers. El GPS se pide con su dueño
     *  (`RideLocationSource` lleva el recuento por dueño, como el de `WaypointWatcher`). */
    fun start(context: Context) {
        if (started) return
        started = true
        RideLocationSource.acquire(context, OWNER)
        scope.launch {
            // `merge` de los Flows que entran en la comprobación: emite cuando algo cambia, y el
            // cálculo lee los valores corrientes (todos son StateFlow). El primer emit llega al
            // suscribirse, así que el watcher nace listo, no vacío.
            merge(
                rideFix.map { },
                KoveRuntime.route.map { },
                KoveState.routeEnvelope.map { },
                KoveState.tbt.map { },
                KoveState.navRunning.map { },
                KoveState.curveAlertEnabled.map { },
            ).collect { check() }
        }
    }

    /** La comprobación: interruptor, ruta, posición, curvas cacheadas y ventana de aviso. */
    private fun check() {
        if (!KoveState.curveAlertEnabled.value) return
        if (KoveRuntime.route.value.isEmpty()) return
        val fix = rideFix.value ?: return
        val road = RouteRoad.of(RouteOps.routePoints(), KoveState.routeEnvelope.value)
        if (road.size < 2) return
        val sig = road.joinToString(",") { "${it.first},${it.second}" }
        if (sig != curveSig) {
            curveSig = sig
            curveKms = CurveAhead.curveStartKms(road)
        }
        if (curveKms.isEmpty()) return
        val (kmNow, _) = RouteLine.progress(
            road, KoveState.navRunning.value,
            KoveState.tbt.value.totalMeters, KoveState.tbt.value.remainingMeters,
            fix.lat, fix.lng,
        )
        val riderKm = kmNow ?: return
        val lookM = CurveAhead.lookaheadM(fix.speedMps * 3.6f)
        CurveAhead.inWindow(curveKms, riderKm, lookM).forEach { idx ->
            val metres = ((curveKms[idx] - riderKm) * 1000.0).coerceAtLeast(0.0).toInt()
            // «Un aviso por curva»: el episodio lo dice una sola vez; si ya se dijo, ni voz ni
            // buecer ni log (no hay spam con la posición a 1 Hz).
            if (RideAlerter.speak("Curva cerrada por delante", "curva:$idx")) {
                RideAlerter.buzz()
                KoveLog.add("curva", "curva cerrada por delante a ${RoadPois.distLabel(metres)}")
            }
        }
    }
}