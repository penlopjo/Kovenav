package es.penlopjo.kovenav.nav

import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.AlternateRoutesStrategy
import com.google.android.libraries.navigation.NavigationApi
import com.google.android.libraries.navigation.Navigator
import com.google.android.libraries.navigation.RoutingOptions
import com.google.android.libraries.navigation.SimulationOptions
import com.google.android.libraries.navigation.Waypoint
import es.penlopjo.kovenav.core.Curviness
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.TbtInfo
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.update

/**
 * **El cálculo de rutas, solo.** Sale de `NavCoordinator.kt` por la regla dura 9 de AGENTS.md: `navigate`,
 * la barrido de variantes (`Calcular`), la sonda de ruta, la previsualización y el vacío de la carta son el
 * motor de rutas, y el coordinador queda para el ciclo de vida del `Navigator` y la guía.
 *
 * **La regla que se conserva (regla dura 7):** las rutas son `DRIVING` siempre, y `Calcular` es la única
 * puerta que pide variantes al SDK; ninguna fila arranca la guía, `Seguir` es la puerta.
 */
internal fun NavCoordinator.navigate(destinations: List<NavDestination>, simulate: Boolean, speedKmh: Float) {
    val nav = navigator
    if (nav == null) {
        // The navigator was released when guidance stopped (the SDK's service goes with
        // it): ask for a new one and run this route when it is ready.
        KoveLog.add("nav", "navigator liberado al parar: se vuelve a pedir para esta ruta")
        onNavigatorReady { navigate(destinations, simulate, speedKmh) }
        return
    }
    val waypoints = waypointsOf(destinations)
    if (waypoints.isEmpty()) {
        KoveLog.add("nav", "No valid waypoints")
        return
    }
    // The trip is remembered so `Calcular` and picking a variant re-compute **this**
    // route, and the list of variants is tied to it: a route edit makes the stats of
    // the previous list meaningless, so the card clears it.
    lastWaypoints = waypoints
    KoveState.routeVariants.value = emptyList()
    KoveState.navRunning.value = true
    KoveState.navStatus.value = "Computing route…"
    applyAudioGuidance(nav)
    // The SDK's two-wheeler travel mode is a US feature: outside the US it answers
    // `NO_ROUTE_FOUND` with no explanation, which is what this app gets in Spain, so the
    // mode is never asked: the route is computed as a vehicle with the avoids of the type
    // chosen in the Ajustes block, and a motorway-free type is the road a Kove wants.
    computeRoute(nav, waypoints, simulate, speedKmh, currentFlags())
}

/**
 * `Calcular` del bloque de rutas de la carta (`🛣`): las alternativas del viaje, como una
 * **tanda de sondas**.
 *
 * The Navigation SDK publishes no list of the routes it found (the public API gives the
 * status of the route it picked and `getCurrentTimeAndDistance` of that one), so an
 * alternative here is the same waypoints re-computed with another [RouteType]. The sweep asks
 * for them one at a time (the SDK answers one `setDestinations` at a time), and each answer
 * is recorded with the km and the minutes the SDK reports. Guidance is **not** started and
 * the TBT state is **not** touched by a probe: the rider's navigation is not interrupted by
 * a list of numbers. Every probe is asked with `SHOW_ALL`, so the probe **draws its route in
 * full** on the map with the alternates of that route in gray: pressing `Calcular` shows the
 * routes on the map, not only the numbers of the list. The probes are asked in
 * [RouteVariants.probeOrder] (the chosen type last), so the map ends on the route the rider
 * has chosen, and the list is shown with the chosen type first ([RouteVariants.displayOrder]).
 *
 * Guidance is not the door of `Calcular`: `Seguir` is the only door that starts it.
 *
 * [destinations] is the **route card as it is now**, not the last trip routed: a rider who
 * has just inserted a stop mid-ride (`＋` on a gas station) gets the alternatives of the route
 * on screen, and the card is where the list is read. The probes are billable route
 * computations of the same session (Nav SDK bills a navigation session, not each route), so
 * the 4 route types cost 4 computations, no sessions.
 */
internal fun NavCoordinator.sweepVariants(destinations: List<NavDestination>) {
    val nav = navigator ?: run {
        KoveLog.add("ruta", "navigator liberado al parar: se vuelve a pedir para la tanda")
        onNavigatorReady { sweepVariants(destinations) }
        return
    }
    val wps = waypointsOf(destinations)
    if (wps.isEmpty()) {
        KoveLog.add("ruta", "la ruta no tiene waypoints: no hay alternativas que comparar")
        return
    }
    if (KoveState.variantsBusy.value) {
        KoveLog.add("ruta", "la tanda de rutas ya está en curso")
        return
    }
    // The waypoints of the card become the trip the list belongs to, so `Seguir` runs
    // exactly these stops.
    lastWaypoints = wps
    // The 4 route types of the Ajustes block: every one is a combination the SDK answers in
    // Europe. The probes are asked with the chosen type **last**, because the probe draws its
    // route on the map and the map has to end on the route the rider has.
    val cands = RouteVariants.probeOrder(KoveState.routeType.value)
    KoveState.variantsBusy.value = true
    KoveState.routeVariants.value = emptyList()
    KoveLog.add("ruta", "se piden ${cands.size} rutas al mismo destino, todas pintadas")
    sweepStep(nav, wps, cands, 0, mutableListOf())
}

/** One probe of the sweep, chained on the SDK answer. */
internal fun NavCoordinator.sweepStep(
    nav: Navigator,
    wps: List<Waypoint>,
    cands: List<RouteType>,
    i: Int,
    acc: MutableList<RouteVariant>,
) {
    if (i >= cands.size) {
        // The list is shown with the chosen type first (the probes were asked with it last, so
        // the map shows it), and the rider picks from that list with `Seguir`.
        val shown = RouteVariants.displayOrder(KoveState.routeType.value, acc)
        KoveState.routeVariants.value = shown
        KoveState.variantsBusy.value = false
        val ok = acc.count { it.ok }
        KoveLog.add(
            "ruta",
            "${acc.size} rutas pedidas, $ok con ruta: " + shown.joinToString(" | ") { RouteVariants.summary(it) },
        )
        // The last probe **is** the route of the chosen type, so the map shows it. The map
        // must keep guiding the route it was guiding, and the probes never start guidance:
        // `Seguir` (`navigate`) is the door that starts it. The guided route is asked
        // again, so the probe that was drawn does not stay as the route being followed.
        if (KoveState.navRunning.value) {
            computeRoute(nav, wps, simulate = false, speedKmh = 60f, flags = currentFlags())
        } else {
            // Planning: the SDK has drawn the last probe (the chosen type), and the rider has
            // to read that route **whole** in the visible part of the map. The sweep itself
            // does not frame: framing on every probe would yank the camera 4 times.
            KoveState.requestRoutesFrame("fin de la tanda")
        }
        return
    }
    routeProbe(nav, wps, cands[i]) { v ->
        acc.add(v)
        KoveLog.add("ruta", "sonda ${i + 1}/${cands.size}: ${RouteVariants.summary(v)}")
        sweepStep(nav, wps, cands, i + 1, acc)
    }
}

/**
 * One `setDestinations` used as a **probe**: it answers with the stats of that route
 * and nothing else. Guidance is not started, `navRunning`/`tbt` are not written, so a
 * sweep does not announce turns, does not move the ETA card and does not mute the
 * rider's guidance. Every SDK call is guarded: the SDK throws from its own state
 * machine (no route, no location), and a probe that is refused is recorded as such.
 *
 * `showAll` is the SDK's own `AlternateRoutesStrategy`: with `SHOW_ALL` the SDK draws the
 * route it computed **in full** on the map, plus every alternate it found in gray. The sweep
 * asks for it, so `Calcular` is the door that paints the routes; the guided route asks the
 * `Alternativas` switch of the Ajustes block (see [computeRoute]).
 */
/**
 * Velocidad media con la que se estiman los minutos de una fila cuando las estadísticas del SDK
 * no cuadran con la geometría que pintó (parte del rider 2026-12-26: una ida y vuelta de ~300 km
 * leía «0 km · 2 min»). 80 km/h es la media que el propio SDK da en autovía (168 km · 119 min).
 */
private const val PROBE_AVG_KMH = 80.0

internal fun NavCoordinator.routeProbe(
    nav: Navigator,
    wps: List<Waypoint>,
    type: RouteType,
    showAll: Boolean = true,
    then: (RouteVariant) -> Unit,
) {
    val future = runCatching { nav.setDestinations(wps, routingOptions(type.flags, showAll)) }
        .onFailure { e -> KoveLog.add("ruta", "sonda rechazada por el SDK: ${e.message}") }
        .getOrNull()
    if (future == null) {
        then(RouteVariant(type, 0, 0, "rechazado por el SDK"))
        return
    }
    future.setOnResultListener { status ->
        val t = runCatching { nav.getCurrentTimeAndDistance() }
            .onFailure { e -> KoveLog.add("ruta", "tiempo y distancia de la sonda rechazados: ${e.message}") }
            .getOrNull()
        // The road Google drew for this probe: the envelope the framing is built on, so the
        // route is framed by its real geometry, not by the rectangle of the stops.
        if (status == Navigator.RouteStatus.OK) publishEnvelope(nav, "sonda ${type.label}")
        // Todo T3.3: la misma geometría de la sonda puntúa la fila — el SDK guarda la ruta de la
        // sonda hasta la siguiente, así que leerla aquí lee la carretera de esta sonda. Una sonda
        // que falló no tiene geometría y su puntuación queda `null` (la fila se pinta sin ella).
        val road = if (status == Navigator.RouteStatus.OK) {
            routeEnvelopeOf(nav).map { it.latitude to it.longitude }
        } else {
            emptyList()
        }
        // Los km de la fila son los km de la carretera que el mapa dibuja, no los de
        // `getCurrentTimeAndDistance()` (en una ida y vuelta el SDK leía 0 km sobre una
        // carretera de ~300 km, parte del rider 2026-12-26). Las estadísticas del SDK se usan
        // cuando cuadran con la geometría (±30%); si no, los minutos se estiman a [PROBE_AVG_KMH].
        val geoKm = Curviness.kmOf(road)
        val meters = if (geoKm > 0.0) (geoKm * 1000).toInt() else (t?.meters?.toInt() ?: 0)
        val agrees = t != null && geoKm > 0.0 &&
            kotlin.math.abs(t.meters - geoKm * 1000) <= 0.3 * geoKm * 1000
        val seconds = when {
            agrees -> t!!.seconds.toInt()
            geoKm > 0.0 -> (geoKm / PROBE_AVG_KMH * 3600).toInt()
            else -> t?.seconds?.toInt() ?: 0
        }
        then(
            RouteVariant(
                type,
                meters,
                seconds,
                "$status",
                curviness = Curviness.scoreOf(road),
            )
        )
    }
}

/**
 * A route of the list is picked: the Ajustes block moves to the type that route was computed
 * with, and **that route is drawn in full on the map** (the probe of the type, asked with
 * `SHOW_ALL`). Pressing a row does **not** start guidance: `Seguir` is the only door that
 * starts it, and it runs the route the row left selected (see [RouteType],
 * [KoveState.routeType]).
 *
 * While guiding, the block is already the door of the guided route: `MapPreviewActivity`
 * collects [KoveState.routeType] and re-computes the route being followed, so the mid-ride swap
 * needs no second computation here (a probe that also re-routed would bill two routes for one
 * press, and would change the route the rider is following without the rider asking it).
 */
internal fun NavCoordinator.previewVariant(v: RouteVariant) {
    val nav = navigator ?: run {
        KoveLog.add("ruta", "navigator liberado al parar: se vuelve a pedir para la variante")
        onNavigatorReady { previewVariant(v) }
        return
    }
    val wps = lastWaypoints
    if (wps.isEmpty()) {
        KoveLog.add("ruta", "sin ruta calculada: la alternativa no se puede elegir")
        return
    }
    KoveState.setRouteType(v.type)
    KoveLog.add("ruta", "elegida: ${RouteVariants.summary(v)} (la guía no arranca: `Seguir` es la puerta)")
    // Planning: the probe draws the chosen route in full on the map, guidance stays off, and
    // when the SDK answers the framing is asked, so the route appears **whole** in the visible
    // part of the map (see [KoveState.routesFrame]). While guiding, the collector of the
    // activity re-computes the guided route with the type, and the follow camera owns the frame.
    if (!KoveState.navRunning.value) {
        routeProbe(nav, wps, v.type, showAll = true) { KoveState.requestRoutesFrame("ruta elegida") }
    }
}

/** The route card changed: the stats of the list belong to the old waypoints. */
internal fun NavCoordinator.invalidateVariants() {
    if (KoveState.routeVariants.value.isNotEmpty()) {
        KoveLog.add("ruta", "la ruta cambió: se descarta la lista de alternativas")
    }
    KoveState.routeVariants.value = emptyList()
    // The road the SDK drew belongs to the old stops: framing on it would frame a route that
    // no longer exists.
    KoveState.routeEnvelope.value = emptyList()
}

/**
 * `Vaciar` (o un cambio de ruta que vacía la carta): el gráfico del SDK desaparece del mapa.
 *
 * Un `Calcular` de planificación deja la **línea del SDK** pintada en el mapa (una sonda es
 * un `setDestinations` pedido con `SHOW_ALL`, y el SDK dibuja la ruta que calculó, no solo el
 * overlay amarillo de la app). Vaciar la carta quita los stops, el overlay y la lista de
 * variantes; sin esta puerta la ruta que el rider acaba de borrar sigue dibujada por el SDK.
 *
 * No es `stopNavigation()`: la guía no está corriendo, el navigator no se libera, el servicio
 * del SDK no se para, y la carta está vacía, así que no se pide ninguna ruta. Con la guía en
 * marcha `■` es la única puerta de [stopNavigation].
 *
 * La llamada está protegida: sin ruta, `clearDestinations` responde desde la máquina de
 * estados del SDK, que es la respuesta legal tras una sonda rechazada; un rechazo no mata el
 * `Vaciar` del rider, y el overlay de la app lo quita el llamante.
 */
internal fun NavCoordinator.clearPreviewRoute(tag: String = "carta") {
    val nav = navigator
    if (nav == null) {
        KoveLog.add("ruta", "no hay navigator: el gráfico se quita con el overlay")
        return
    }
    runCatching { nav.clearDestinations() }
        .onFailure { e -> KoveLog.add("ruta", "clearDestinations rechazado por el SDK ($tag): ${e.message}") }
        .onSuccess { KoveLog.add("ruta", "el gráfico de rutas del SDK se quita del mapa ($tag)") }
}

/** One `setDestinations` (or simulator) attempt, with the avoids of the route type. */
internal fun NavCoordinator.computeRoute(
    nav: Navigator,
    waypoints: List<Waypoint>,
    simulate: Boolean,
    speedKmh: Float,
    flags: RoutingFlags,
) {
    val routingOptions = routingOptions(flags, KoveState.showAltRoutes.value)
    KoveLog.add(
        "nav",
        "routing coche (DRIVING) " +
            "autovías ${if (flags.avoidHighways) "evitadas" else "permitidas"} " +
            "peajes ${if (flags.avoidTolls) "evitados" else "permitidos"} " +
            "alternativas ${if (KoveState.showAltRoutes.value) "pintadas" else "ocultas"}",
    )
    val future = if (simulate) {
        nav.simulator.simulateLocationsAlongNewRoute(
            waypoints,
            routingOptions,
            SimulationOptions().speedMultiplier(speedKmh / 40f),
        )
    } else {
        nav.setDestinations(waypoints, routingOptions)
    }
    // `ListenableResultFuture` is a `java.util.concurrent.Future`, not a GMS `Task`,
    // so the SDK's own refusals (`ApiIllegalStateException`, a place id it cannot
    // read) never reach this callback: only the route status does. The status is
    // logged verbatim, so "the route never appears" is readable in the log.
    future.setOnResultListener { status ->
        KoveLog.add("nav", "Route status: $status")
        if (status == Navigator.RouteStatus.OK) {
            if (!nav.isGuidanceRunning) nav.startGuidance()
            // `navRunning` se re-afirma con el OK. El SDK contesta `ROUTE_CANCELED` en cada
            // re-ruteo suyo (un `Calcular` guiando, un `🛣` que pide variantes), y esa rama pone
            // `navRunning` a false; el `OK` que viene detrás es la ruta guiada de nuevo, y sin esta
            // línea el teléfono se quedó guiando con `navRunning` false: medido el 2026-11-27, la carta
            // del SDK pintada, la carta de giros y `■` **fuera** de la columna, el anillo sin clave `■`
            // (`banco del anillo: claves del dueño en frente: N ◎ + − 🗺 🛣`) y el panel pintado
            // `ruta: planificando` mientras la guía corría. La línea escribe el cambio, que es la
            // puerta que el rider ve volver a aparecer.
            if (!KoveState.navRunning.value) {
                KoveLog.add("guía", "la guía sigue: el SDK dijo OK tras el re-ruteo, así que `navRunning` vuelve a true y `■` está en la columna")
            }
            KoveState.navRunning.value = true
            // The guided route's road is published too, so `Ver ruta` frames the route the rider
            // is on by its geometry, and the corridor of radars can follow it.
            publishEnvelope(nav, "ruta guiada")
            val t = nav.getCurrentTimeAndDistance()
            val meters = t?.meters?.toInt() ?: -1
            KoveState.tbt.update { previous ->
                previous.copy(
                    totalMeters = meters,
                    remainingMeters = meters,
                    remainingSeconds = t?.seconds?.toInt() ?: -1,
                )
            }
            KoveState.navStatus.value = "Guiding · ${waypoints.size} stop(s)"
            startTbtLoop()
        } else {
            KoveState.navStatus.value = "Route failed: $status"
            KoveState.navRunning.value = false
        }
    }
}
