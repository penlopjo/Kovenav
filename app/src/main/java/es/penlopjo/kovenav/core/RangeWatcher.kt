package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Todo T1.3: el **muestreo** del aviso de autonomía (la regla pura vive en [RangeWarning]).
 *
 * El watcher no vive en el latido de 1 Hz de la navegación: el aviso **también vale sin ruta**
 * (tanque en la reserva, la moto parada en un parking), así que muestrea los Flows del estado
 * compartido — la cabecera (`KoveState.bike`), la posición, la carta, la carretera del SDK, el
 * Tbt y si hay guía — y recalcula cuando algo de eso cambia. Los km restantes salen de
 * [RouteLine.progress] sobre [RouteRoad] (la misma carretera que pinta la línea del teléfono y la
 * TFT), con la guía del SDK cuando la hay y la proyección de la posición cuando no.
 *
 * El estado se publica en [status] (`StateFlow`): el banner de móvil (`PhoneMapBands`) y el de la
 * TFT (`TftPanelRender*`) pintan **el mismo** Flow (norma dura 3), y la firma de la TFT lo firma
 * (`TftPanelSig`) para repintar sólo cuando cambió.
 *
 * La voz sale por [RideAlerter] (detrás de la voz de giro del SDK, sólo con el interruptor de voz
 * encendido) **una vez por encendido del aviso**: el episodio lleva el contador de encendidos
 * (`range:warn#2`), así que un aviso que cae y vuelve dentro de la misma ruta se vuelve a decir —
 * `resetEpisodes` (la memoria del avisador) se limpia al cambiar de ruta, pero el contador del
 * watcher sigue y ningún episodio repetido se queda callado.
 *
 * Cada cambio de estado escribe **una línea de log** (norma dura 5: una puerta sin línea no se
 * puede comprobar en campo), con el texto que lee el rider.
 */
object RangeWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Cuántas veces se ha encendido el aviso en esta sesión: el episodio de voz lo lleva, para
     *  que un aviso que cae y vuelve se vuelva a decir (ver el KDoc). */
    private var warnEpisodes = 0

    private val _status = MutableStateFlow(RangeWarning.Status(RangeWarning.State.NO_DATA, null, null))

    /** El estado que pintan el banner de móvil y el de la TFT (norma dura 3: una mesa, dos
     *  superficies; la firma de la TFT lo firma para repintar sólo cuando cambió). */
    val status: StateFlow<RangeWarning.Status> = _status

    /** Se llama al arrancar la app (después de [RideAlerter.init], que es la voz del aviso).
     *  Idempotente: llamarlo dos veces no arranca dos watchers. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            // `merge` de los Flows que entran en la regla: emite cuando algo cambia, y el cálculo
            // lee los valores corrientes (todos son StateFlow). El primer emit llega al suscribirse
            // (StateFlow siempre emite su valor actual), así que el estado nace calculado, no vacío.
            merge(
                KoveState.bike.map { },
                KoveState.position.map { },
                KoveRuntime.route.map { },
                KoveState.routeEnvelope.map { },
                KoveState.tbt.map { },
                KoveState.navRunning.map { },
            ).collect { publish(compute()) }
        }
    }

    /** La lectura: autonomía de la cabecera (con su hora), km restantes de la ruta y el estado con
     *  histéresis. Pura de Android salvo los Flows que lee; la regla vive en [RangeWarning]. */
    private fun compute(): RangeWarning.Status {
        val bike = KoveState.bike.value
        val range = Telemetry.rangeOf(bike)
        val age = if (bike.enduranceAt == 0L) Long.MAX_VALUE
        else System.currentTimeMillis() - bike.enduranceAt
        // Los km restantes de la ruta: la carretera del SDK cuando la hay, si no la de los stops
        // (la misma mesa que la línea del teléfono), y el progreso de [RouteLine.progress] — con
        // la guía del SDK cuando la hay, con la proyección de la posición cuando no.
        var remaining: Double? = null
        val route: List<Prediction> = KoveRuntime.route.value
        if (route.isNotEmpty()) {
            val road = RouteRoad.of(RouteOps.routePoints(), KoveState.routeEnvelope.value)
            val tbt = KoveState.tbt.value
            val pos = KoveState.position.value
            val (kmNow, total) = RouteLine.progress(
                road, KoveState.navRunning.value, tbt.totalMeters, tbt.remainingMeters,
                pos?.latitude, pos?.longitude,
            )
            if (total > 0.0 && kmNow != null) remaining = (total - kmNow).coerceAtLeast(0.0)
        }
        val was = _status.value.state == RangeWarning.State.WARN
        val state = RangeWarning.evaluate(range, age, remaining, RangeWarning.DEFAULT_RESERVE_KM, was)
        return RangeWarning.Status(state, range, remaining)
    }

    /** Publica el estado y dice su línea: una por **cambio** de estado (norma dura 5), en las
     *  palabras del banner (lo que el rider ve es lo que el log nombra). */
    private fun publish(status: RangeWarning.Status) {
        val prev = _status.value
        if (status.state != prev.state) {
            when (status.state) {
                RangeWarning.State.WARN -> {
                    warnEpisodes++
                    val banner = RangeWarning.bannerText(status)
                    KoveLog.add("autonomía", "aviso encendido: $banner")
                    RangeWarning.voiceText(status)?.let { RideAlerter.speak(it, "range:warn#$warnEpisodes") }
                }
                RangeWarning.State.OK ->
                    KoveLog.add("autonomía", "aviso caído: la autonomía vuelve al margen")
                RangeWarning.State.NO_DATA ->
                    KoveLog.add("autonomía", "sin lectura vigente de autonomía: el aviso se cae")
            }
        }
        _status.value = status
    }
}