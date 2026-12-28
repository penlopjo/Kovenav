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
 * Todo Fase D (D1): el **muestreo** del guarda de la ruta sin guía (la regla pura vive en
 * [TrackGuard], y se prueba en `TrackGuardTest`). Cubre el caso que ningún avisador tenía: la
 * ruta cargada —un GPX importado, puntos en orden— **sin guía del SDK ni del router OSM**, con
 * el rider rodando sobre la línea que lleva.
 *
 * Como [CurveWatcher], no vive en el latido de 1 Hz: muestrea los Flows del estado compartido
 * (la posición con velocidad, la ruta, la carta, si hay guía y el interruptor) y recalcula cuando
 * algo de eso cambia. La carretera es la de [RouteRoad.of] (la del SDK cuando hay; nunca la
 * geometría en línea recta de los stops cuando no la hay — la misma mesa que las curvas y el
 * radar).
 *
 * **La guía manda cuando hay guía**: con la guía del SDK corriendo (`navRunning`) el SDK
 * recalcula solo, y con la del router OSM (`osmRiding`) [OsmGuide] ya dice «Estás fuera de la
 * ruta» y [OsmRecalc] pide la carretera de nuevo. El guarda se queda dormido en los dos casos:
 * una regla de fuera de ruta por superficie, no dos que se pisen la voz.
 *
 * Dos avisos, cada uno **una vez por suceso** (el patrón de episodios de [RideAlerter], pero con
 * contador propio porque «una vez por salida» tiene que repetirse en la siguiente salida de la
 * misma ruta):
 * - **Fuera de ruta**: al cruzar [TrackGuard.OFF_ROUTE_KM] km desde la línea, con la moto en
 *   movimiento. El contador de salidas (`fuerruta:<n>`) sube al salir y el aviso se dice una vez;
 *   volver a menos de la línea baja la bandera, así que la siguiente salida vuelve a avisar.
 * - **Dirección contraria**: [TrackGuard.angleBetween] entre el rumbo del rider y el de la línea
 *   por más de [TrackGuard.WRONG_WAY_DEG]°, **tres comprobaciones seguidas** (~3 s al ritmo del
 *   GPS): un cruce o una curva en L no la disparan; ir a propósito en contra sí. Pararse pone la
 *   racha a cero.
 *
 * Parado no hay aviso que dar: el guarda vigila una **marcha**, no una parada (una bici aparcada
 * a 1,2 km de la línea no se «sale» de ella). El buecer suena con el aviso aunque el interruptor
 * de voz esté apagado (la regla del radar y T0.5: voz para el oído, buecer para los guantes), y
 * cada aviso escribe **una línea de log** (norma dura 5), en las palabras que lee el rider.
 *
 * El interruptor ([KoveState.trackGuardEnabled]) está **apagado por defecto**; su puerta de
 * Ajustes la escribe `toggleTrackGuardDoor` y lo persiste `MainActivity.KEY_TRACK_GUARD`. No hay
 * tests JVM aquí: es cableado (la regla pura se prueba en `TrackGuardTest`), como los watchers de
 * curvas y de autonomía.
 */
object TrackWatcher {

    private const val OWNER = "guardarruta"

    /** Comprobaciones seguidas de dirección contraria antes de avisar: ~3 s al ritmo del GPS,
     *  para que un cruce o una curva en L no Disparen el aviso. */
    private const val WRONG_STREAK_CHECKS = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Firma de la carretera: al cambiar la ruta, los contadores de episodio empiezan de cero. */
    private var roadSig: String? = null

    /** Bandera de «fuera de ruta»: el aviso se da al cruzar la línea, no cada comprobación. */
    private var offRouteActive = false

    /** Salidas de ruta y avisos de dirección ya dados: la clave del episodio lleva el contador,
     *  así la siguiente salida de la misma ruta vuelve a avisar (RideAlerter sólo repite lo que
     *  ya dijo con la **misma** clave). */
    private var exitCount = 0
    private var wrongCount = 0

    /** Comprobaciones seguidas de dirección contraria (la histéresis de [WRONG_STREAK_CHECKS]). */
    private var wrongStreak = 0

    /** Se llama al arrancar la app (después de [RideAlerter.init], que es la voz del aviso).
     *  Idempotente: llamarlo dos veces no arranca dos watchers. El GPS se pide con su dueño
     *  (`RideLocationSource` lleva el recuento por dueño, como el de `CurveWatcher`). */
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
                KoveState.navRunning.map { },
                KoveState.osmRiding.map { },
                KoveState.trackGuardEnabled.map { },
            ).collect { check() }
        }
    }

    /** La comprobación: interruptor, guía, ruta, posición y los dos avisos con sus episodios. */
    private fun check() {
        if (!KoveState.trackGuardEnabled.value) return
        // La guía manda cuando hay guía: el SDK recalcula solo y la guía OSM ya tiene su
        // «fuera de ruta» (OsmGuide + OsmRecalc). El guarda sólo vigila el caso sin guía.
        if (KoveState.navRunning.value || KoveState.osmRiding.value) return
        if (KoveRuntime.route.value.isEmpty()) return
        val fix = rideFix.value ?: return
        val road = RouteRoad.of(RouteOps.routePoints(), KoveState.routeEnvelope.value)
        if (road.size < 2) return
        val sig = road.joinToString(",") { "${it.first},${it.second}" }
        if (sig != roadSig) {
            roadSig = sig
            offRouteActive = false
            exitCount = 0
            wrongCount = 0
            wrongStreak = 0
        }
        val s = TrackGuard.stateOf(road, fix.lat, fix.lng, fix.speedMps, fix.bearingDeg)
        // Parado no hay marcha que guardar: la bandera de salida y la racha caen, y el próximo
        // arranque sobre la línea (o fuera de ella) cuenta como suceso nuevo.
        if (fix.speedMps < MOVING_MPS) {
            offRouteActive = false
            wrongStreak = 0
            return
        }
        // Fuera de ruta: una vez por salida, al cruzar la línea.
        if (s.offRoute) {
            if (!offRouteActive) {
                offRouteActive = true
                exitCount++
                val metres = (s.offKm * 1000.0).toInt()
                RideAlerter.speak(OsmVoice.OFF_TEXT, "fuerruta:$exitCount")
                RideAlerter.buzz()
                KoveLog.add("ruta", "te has salido de la ruta: a ${RoadPois.distLabel(metres)} de la línea")
            }
        } else {
            offRouteActive = false
        }
        // Dirección contraria: una vez por racha de [WRONG_STREAK_CHECKS] comprobaciones.
        if (s.wrongWay) {
            wrongStreak++
            if (wrongStreak == WRONG_STREAK_CHECKS) {
                wrongCount++
                RideAlerter.speak(TrackGuard.WRONG_WAY_TEXT, "direccion:$wrongCount")
                RideAlerter.buzz()
                KoveLog.add("ruta", "vas en dirección contraria a la ruta")
            }
        } else {
            wrongStreak = 0
        }
    }
}