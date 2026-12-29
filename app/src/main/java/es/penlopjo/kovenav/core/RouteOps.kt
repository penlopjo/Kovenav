package es.penlopjo.kovenav.core

import android.content.Context
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.clearPreviewRoute
import es.penlopjo.kovenav.nav.invalidateVariants
import es.penlopjo.kovenav.nav.navigate
import es.penlopjo.kovenav.nav.previewVariant
import es.penlopjo.kovenav.nav.sweepVariants
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin

/**
 * The route actions as **state**, not as UI.
 *
 * These are the presses the rider makes on a result row, a POI row, a waypoint row or the
 * `Seguir` chip. They were written inside [es.penlopjo.kovenav.MapPreviewActivity],
 * because the phone was the only screen that could press. The Kove panel takes the ring when
 * the phone sleeps (see [RemoteUiFocus] and `mirror/TftRemoteUi.kt`), so the same presses
 * have to run with **no activity in front**: the panel window lives in the mirroring service,
 * its `windowContext` is not an Activity, and its actions are these functions.
 *
 * The phone keeps its own copies of the two corridor searches
 * ([es.penlopjo.kovenav.MapPreviewActivity.refreshRoadPois]), because the phone version
 * tracks the coverage of the circles it paid for and re-searches when the rider drives out of
 * them; the panel version runs on the shared position. One rule per action, two doors.
 */
object RouteOps {

    /** The route as ordered `(lat,lng)` pairs. A waypoint whose coordinate is still unknown
     *  cannot take part in the corridor, so it is skipped. */
    fun routePoints(): List<Pair<Double, Double>> =
        KoveRuntime.route.value.mapNotNull { p -> RouteStore.coords.value[p.placeId] }

    /** The card's stops as SDK destinations: Places places go by place id (the SDK resolves
     *  them on the road), a map pin carries its own coordinates. */
    fun destinationsOf(route: List<Prediction>): List<NavDestination> = route.map {
        NavDestination(
            title = it.primary,
            placeId = if (it.isManualPin()) null else it.placeId,
            latLng = it.coordPin(),
        )
    }

    /** Start guidance on the route as it is on the card. `false` when the card is empty: the
     *  log says so, because the rider pressed `Seguir` on a card with no stops. When this
     *  is a **new** start, the route card closes: the rider asked for guidance, not for a card
     *  covering the map. Recomputing a guided route (`＋` in the middle of the ride) keeps the card
     *  open, because `closeCard = false` is the rule of that insert. */
    fun guide(tag: String = "mando", closeCard: Boolean = true): Boolean {
        val route = KoveRuntime.route.value
        if (route.isEmpty()) {
            KoveLog.add("mando", "no hay ruta: elige destinos en la pill antes de guiar")
            return false
        }
        KoveRuntime.nav?.navigate(destinationsOf(route), simulate = false, speedKmh = 60f)
        if (closeCard) {
            KoveState.routeCardOpen.value = false
            KoveState.routesOpen.value = false
            KoveLog.add("ruta", "la carta de ruta se cierra al arrancar la guía")
        }
        KoveLog.add("mando", "guiando ${route.size} waypoint(s) desde $tag")
        return true
    }

    /** `Calcular` de la carta: la tanda de 4 tipos sobre la carta **tal como está**. Es activa
     *  siempre que la carta tenga al menos un stop; con la carta vacía el `Calcular` queda sin
     *  objeto, y el log lo dice. `Calcular` **abre** el bloque de filas de la carta
     *  ([KoveState.openRoutesBlock]), así que las rutas que van contestando se ven en la carta sin
     *  tocar `🛣`, y el mapa queda con las líneas del SDK. `Calcular` no arranca la guía: `Seguir` es
     *  la puerta de la guía, y `🛣` es la puerta que cierra el bloque. */
    fun calcVariants(tag: String = "la carta"): Boolean {
        val route = KoveRuntime.route.value
        if (route.isEmpty()) {
            KoveLog.add("ruta", "la carta está vacía: no hay destino para calcular rutas")
            return false
        }
        val engine = RouteFamily.engineOf(KoveState.legalPathsOnly.value)
        if (engine == RouteFamily.Engine.SDK) {
            KoveRuntime.nav?.sweepVariants(destinationsOf(route))
        } else {
            // OFFROAD: el SDK no se pide, el router es la puerta. El SDK no tiene mando de tipo de
            // vía, y el servidor público ignora las esclusas, así que una tanda del SDK en OFFROAD
            // pintaría una carretera asfaltada que el rider no pidió.
            val pts = osmPoints(route)
            // Con un solo destino en la carta, el origen es donde está el rider: el router necesita
            // dos paradas y la pill de búsqueda deja sólo el destino (campo 2026-12-29: «offroad
            // entre Fuensaldaña y Traspinedo» buscada con la pill, la carta traía un destino y el
            // router pedía dos paradas y no calculaba).
            val here = KoveState.position.value
            val withOrigin = if (pts.size == 1 && here != null) {
                KoveLog.add("ruta", "la carta trae un destino: el origen de la petición es la posición actual")
                listOf(here.latitude to here.longitude) + pts
            } else {
                if (pts.size == 1) {
                    KoveLog.add("ruta", "la carta trae un destino y la posición aún no ha llegado: espera el fix del GPS y vuelve a pulsar Calcular")
                }
                pts
            }
            OsmRouter.request(withOrigin, KoveState.osmRouterHost.value)
        }
        // La tanda abre el bloque: la carta pinta las filas que van llegando (km, minutos, `●`), y
        // el panel `🗺` / la UI de paradas ceden el hueco, que es la misma exclusividad de `🛣`.
        KoveState.openRoutesBlock(tag)
        KoveLog.add("ruta", "Calcular desde $tag: ${route.size} stop(s) · ${RouteFamily.labelOf(KoveState.legalPathsOnly.value)}")
        return true
    }

    /**
     * Press of one route row (`card/alt::<n>`), in the phone and on the painted Kove card.
     *
     * **ONROAD**: the row is a route the SDK answered, so the row moves the Ajustes block to the
     * type of that route and draws it (`previewVariant` writes the persisted type). It does **not**
     * start guidance: `Seguir` is the only door that starts it.
     *
     * **OFFROAD**: the road is the one the router answered (the public server answers one route, so
     * the row is row 0), and the press marks it: the road is already on the map and on the paint.
     *
     * A row pressed that does not exist is logged, not guessed: the card paints rows from
     * [RouteFamily.rowsOf], so a row number the app does not have is a card that has changed under
     * the press.
     */
    fun pickRow(n: Int, tag: String = "la carta"): Boolean {
        val engine = RouteFamily.engineOf(KoveState.legalPathsOnly.value)
        val rows = RouteFamily.rowsOf(
            KoveState.legalPathsOnly.value,
            KoveState.routeVariants.value,
            KoveState.osmPlan.value,
            KoveState.selectedRow.value,
        )
        // `n` es el IDENTIFICADOR de la fila (`r.index`, la misma clave que lleva el anillo), no
        // su posición: con sondas sin carretera fuera (`RouteFamily.rowsOf`), posición e
        // identidad se separan y la fila que se pinta no es la que se elige.
        val row = rows.firstOrNull { it.index == n }
        if (row == null) {
            KoveLog.add("ruta", "$tag toca la fila $n y la carta no la tiene (${rows.size} fila(s)): no hay nada que elegir")
            return false
        }
        KoveState.setSelectedRow(row.index, tag)
        if (engine == RouteFamily.Engine.SDK) {
            val v = KoveState.routeVariants.value.getOrNull(row.index) ?: return false
            KoveRuntime.nav?.previewVariant(v)
            KoveLog.add("ruta", "$tag pone la ruta ${row.index} (${v.type.label}) desde la carta")
        } else {
            KoveLog.add("ruta", "$tag marca el camino del router (fila ${row.index}): Seguir es la puerta que arranca")
        }
        return true
    }

    /** The stops as (lat, lng) for the router ask. A stop whose coordinates are not known
     *  (`FetchPlace` pending) is skipped, so the corridor routes between neighbours. */
    fun osmPoints(route: List<Prediction>): List<Pair<Double, Double>> {
        val out = route.mapNotNull { p ->
            p.coordPin()?.let { it.latitude to it.longitude } ?: RouteStore.coords.value[p.placeId]
        }
        if (out.size < route.size) {
            KoveLog.add("guia-osm", "${route.size - out.size} parada(s) sin coordenadas no entran en la petición al router")
        }
        return out
    }

    /** A place picked from the results: appended as the last stop (the destination), with the
     *  duplicate of the last stop refused. Returns true when the route changed. */
    fun appendWp(ctx: Context, p: Prediction): Boolean {
        val next = RouteStore.appendUnique(KoveRuntime.route.value, p)
        if (next === KoveRuntime.route.value) {
            KoveLog.add("ruta", "'${p.primary}' ya es el último stop: no se añade")
            return false
        }
        commit(ctx, next, "stop añadido al final: ${p.primary}")
        return true
    }

    /** Escribe la ruta y deja una línea al log en las palabras del rider (normas duras 5 y 6). */
    private fun commit(ctx: Context, next: List<Prediction>, msg: String) {
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        KoveRuntime.nav?.invalidateVariants()
        // The card has stops: the search surface goes out of the screen (see [SearchRules], the
        // rider's rule), so no list of paradas stays painted with no door to close it.
        KoveState.closeSearchForRoute("stop añadido")
        KoveLog.add("ruta", msg)
    }

    /** «Mi posición» (pedida del rider 2026-12-26, corregida el mismo día): la posición GPS actual
     *  entra **al inicio** — el rider está donde sale, así que su posición es el origen, no la
     *  última parada. El pin es `coord:lat,lng` con sus coordenadas recordadas, así el perfil y el
     *  corredor lo ven igual que un pin del mapa. */
    fun addGpsStop(ctx: Context, lat: Double, lng: Double): Boolean {
        val p = Prediction(
            placeId = GpxKml.coordId(lat, lng),
            primary = "Mi posición",
            secondary = "",
        )
        RouteStore.rememberCoord(p.placeId, lat, lng)
        val next = RouteStore.prependUnique(KoveRuntime.route.value, p)
        if (next === KoveRuntime.route.value) {
            KoveLog.add("ruta", "'${p.primary}' ya es el primer stop: no se añade")
            return false
        }
        commit(ctx, next, "stop añadido al inicio: ${p.primary}")
        return true
    }

    /** «Elegir POI» de la lista offline (Todo Fase D, D3, pedido del rider el 2026-12-28): el POI
     *  entra como **última** parada (el destino), con el pin `coord:` de «Mi posición», así el
     *  perfil y el corredor lo ven igual que un pin del mapa. El duplicado del último stop se
     *  rechaza (la misma puerta que [appendWp]). */
    fun addPoiStop(ctx: Context, f: PoiSearch.Found): Boolean {
        val p = Prediction(
            placeId = GpxKml.coordId(f.lat, f.lng),
            primary = f.name,
            secondary = f.cat.label,
        )
        RouteStore.rememberCoord(p.placeId, f.lat, f.lng)
        val next = RouteStore.appendUnique(KoveRuntime.route.value, p)
        if (next === KoveRuntime.route.value) {
            KoveLog.add("ruta", "'${f.name}' ya es el último stop: no se añade")
            return false
        }
        commit(ctx, next, "paradero añadido al final: ${f.name} (${f.cat.label.lowercase()})")
        return true
    }

    /** «Cerrar ruta» (pedida del rider 2026-12-26): el destino vuelve al inicio, así el punto
     *  inicial y el final son el mismo y la ruta es un círculo. La parada de cierre es un pin
     *  `coord:` con seis decimales: id único (el anillo y el ✕ no colisionan con la primera
     *  parada) y mismo punto. Si la ruta ya está cerrada, la puerta lo dice y no escribe. */
    fun closeLoop(ctx: Context, tag: String = "Rutas y tracks"): Boolean {
        val route = KoveRuntime.route.value
        if (route.isEmpty()) {
            KoveLog.add("ruta", "$tag: la ruta está vacía: no hay inicio que cerrar")
            return false
        }
        if (RouteStore.loopClosed(route)) {
            KoveLog.add("ruta", "$tag: la ruta ya está cerrada: el destino ya vuelve al inicio")
            return false
        }
        val c = RouteStore.coordOf(route.first())
        if (c == null) {
            KoveLog.add("ruta", "$tag: sin coordenadas en el inicio: no se puede cerrar la ruta")
            return false
        }
        val p = Prediction(
            placeId = String.format(java.util.Locale.US, "coord:%.6f,%.6f", c.first, c.second),
            primary = "${route.first().primary} (vuelta al inicio)",
            secondary = "",
        )
        RouteStore.rememberCoord(p.placeId, c.first, c.second)
        return appendWp(ctx, p)
    }

    /** `✕` on a waypoint row. */
    fun removeWp(ctx: Context, p: Prediction) {
        val next = KoveRuntime.route.value - p
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        // The km/minutes in the variants list were measured on the old waypoints.
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("ruta", "'${p.primary}' sale de la ruta")
    }

    /** `▲`/`▼` on a waypoint row: swap with the neighbour. The corridor search follows the
     *  new order by itself, because it is driven by the route Flow. */
    fun moveWp(ctx: Context, p: Prediction, delta: Int) {
        val cur = KoveRuntime.route.value
        val next = RouteStore.move(cur, p, delta)
        if (next === cur) return
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("ruta", "'${p.primary}' → posición ${next.indexOf(p) + 1}")
    }

    /** `Vaciar`: la carta se vacía, el gráfico del SDK se quita, y la guía deja de recomputarse
     *  sobre la carta vacía. Con 0 paradas la puerta **no escribe**: el motivo va al log, porque una
     *  puerta que no se ve es la puerta que el rider vuelve a pulsar (2026-11-21, `carta-no-abre`). */
    fun clearRoute(ctx: Context, tag: String = "la carta") {
        if (KoveRuntime.route.value.isEmpty()) {
            KoveLog.add("ruta", "$tag: la carta está vacía: no hay paradas que vaciar")
            return
        }
        KoveRuntime.route.value = emptyList()
        RouteStore.save(ctx, emptyList())
        KoveRuntime.nav?.invalidateVariants()
        // `Calcular` deja la línea del SDK en el mapa, y `Vaciar` sin esta puerta la deja pintada
        // para un viaje que ya no está en la carta.
        KoveRuntime.nav?.clearPreviewRoute(tag)
        // Y el sobre de la ruta, que es lo que pinta la carretera de la TFT (`TftRoutePaint`): sin
        // esta puerta el `Vaciar` dejaba la línea amarilla pintada sobre un viaje que ya no está
        // (campo 2026-12-29: «he dado a vaciar la ruta, sigue mostrándose una línea amarilla»).
        KoveState.routeEnvelope.value = emptyList()
        KoveLog.add("ruta", "la ruta se vacía")
    }

    /** `Invertir` de la carta Ajustes: la ruta se da la vuelta (el destino pasa a ser el primer stop).
     *  Es la puerta de `RouteOps`, no una escritura del panel: los escritores silenciosos de Ajustes
     *  (`route.value - p`, `move`, `reversed`) no dejaban rastro en el log, y el log de campo 2026-11-21
     *  midió la carta que se vaciaba sin que ninguna línea escribiera quién la vació. */
    fun invertWp(ctx: Context, tag: String = "Ajustes") {
        val cur = KoveRuntime.route.value
        val next = RouteStore.invert(cur)
        if (next === cur) {
            KoveLog.add("ruta", "$tag: la carta tiene ${cur.size} parada(s): no hay ruta que invertir")
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("ruta", "$tag invierte la ruta: el destino pasa a ser el primer stop")
    }

    /** Todo T0.3: la puerta de **sustituir la carta entera** (GPX compartido, biblioteca
     *  guardada, ruta circular): escribe la lista, registra las coordenadas de los stops
     *  `coord:` (las trae la propia clave), guarda y avisa al SDK de que sus variantes ya no
     *  valen. **Con guía en marcha no sustituye**: devuelve `false` y lo dice en el log — un
     *  fichero no reescribe un viaje que el rider está haciendo. El `tag` nombra la superficie
     *  en la línea del log (hard rule 6: toda escritura de ruta pasa por `RouteOps`, y el log
     *  dice quién la escribió). */
    fun replaceRoute(ctx: Context, list: List<Prediction>, tag: String): Boolean {
        if (KoveState.navRunning.value) {
            KoveLog.add("ruta", "$tag: hay una guía en marcha: la carta no se sustituye, para la guía primero")
            return false
        }
        list.forEach { p ->
            // Los stops `coord:` traen sus coordenadas en la clave (importaciones, rutas
            // circulares); los de Places las trae `FetchPlace` y ya están registradas.
            OsmRecalc.manualCoord(p.placeId)?.let { RouteStore.rememberCoord(p.placeId, it.first, it.second) }
        }
        KoveRuntime.route.value = list
        RouteStore.save(ctx, list)
        KoveRuntime.nav?.invalidateVariants()
        if (list.isEmpty()) {
            // La línea del SDK pintada es de la carta anterior: `Vaciar` la borra y esta puerta
            // también, porque la carta queda vacía y la línea pintada ya no es de este viaje.
            KoveRuntime.nav?.clearPreviewRoute(tag)
        }
        KoveLog.add("ruta", "$tag: la carta pasa a ${list.size} parada(s)")
        return true
    }

    /** Todo T1.1: la puerta de **añadir paradas a partes** (un GPX compartido, una ruta
     *  guardada): añade las paradas que aún no están en la carta (deduplicadas por place id,
     *  la misma regla de [appendWp], a partes), registra las coordenadas `coord:` y avisa al SDK
     *  de que sus variantes ya no valen. **Con guía en marcha no añade**: devuelve `false` y lo
     *  dice en el log — un fichero no reescribe un viaje que el rider está haciendo. El `tag`
     *  nombra la superficie en la línea del log (hard rule 6: toda escritura de ruta pasa por
     *  `RouteOps`, y el log dice quién la escribió). */
    fun appendStops(ctx: Context, stops: List<Prediction>, tag: String): Boolean {
        if (KoveState.navRunning.value) {
            KoveLog.add("ruta", "$tag: hay una guía en marcha: la carta no se añade, para la guía primero")
            return false
        }
        val current = KoveRuntime.route.value
        val fresh = stops.filterNot { s -> current.any { it.placeId == s.placeId } }
        if (fresh.isEmpty()) {
            KoveLog.add("ruta", "$tag: las ${stops.size} parada(s) ya están en la carta: no se añaden")
            return false
        }
        fresh.forEach { p ->
            OsmRecalc.manualCoord(p.placeId)?.let { RouteStore.rememberCoord(p.placeId, it.first, it.second) }
        }
        val next = current + fresh
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("ruta", "$tag: ${fresh.size} parada(s) añadidas a la carta")
        return true
    }

    /**
     * `●` on a **search result row** (the phone row and the painted Kove row, the same door): the stop
     * goes **into** the route at the km it projects on the corridor. The door answers **with an empty
     * card** ([SearchRules], the rider's rule), so the insert is the first stop of the ride; with a card
     * loaded the search surface is not on the screen in the two surfaces, and a row press cannot reach
     * this door. A Places autocomplete result has **no coordinates** until `FetchPlace` answers, so it is
     * appended at the end and its coordinate is fetched. When guidance is running, the route is
     * recomputed: a stop in the middle of a ride only exists for the SDK once `setDestinations` sees it.
     */
    fun insertStopInRoute(ctx: Context, p: Prediction) {
        val r = KoveRuntime.route.value
        val pts = routePoints()
        val coord = RouteStore.coords.value[p.placeId]
        if (coord == null || pts.size < 2) {
            if (!appendWp(ctx, p)) return
            KoveLog.add("ruta", "'${p.primary}' no tiene coordenadas: se añade al final de la ruta")
            // The guided route must see the new stop. `＋` during guidance is a recomputation, not
            // the `Seguir` door, so the card stays where the rider can keep reading it.
            if (KoveState.navRunning.value) guide("＋ sin coords", closeCard = false)
            return
        }
        val (kmAlong, offKm) = RoadPois.project(pts, coord.first, coord.second)
        val cum = RoadPois.cumulative(pts)
        val idx = cum.indexOfFirst { it > kmAlong }.takeIf { it >= 0 } ?: r.size
        val next = RouteStore.insertUnique(r, p, idx)
        if (next === r) {
            KoveLog.add("ruta", "'${p.primary}' ya está en el km ${"%.1f".format(kmAlong)}, no se añade")
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(ctx, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveState.closeSearchForRoute("parada en la carta")
        KoveLog.add(
            "ruta",
            "parada en el km ${"%.1f".format(kmAlong)} (${RoadPois.distLabel((offKm * 1000).toInt())} de la carretera) → posición ${idx + 1}: ${p.primary}",
        )
        if (KoveState.navRunning.value) guide("＋ en el km", closeCard = false)
    }

    /**
     * The corridor search of the ring on the panel: the ticked categories are searched in the
     * circles of the route, and the `radar` tick is answered by the OSM census on the same
     * corridor. [es.penlopjo.kovenav.MapPreviewActivity] keeps its own version, which adds the
     * re-search when the rider drives out of the circles that were paid for.
     */
    fun refreshCorridor(ctx: Context) {
        val cats = KoveRuntime.roadPoiCats.value
        // la carretera de la que se pagan los círculos es la del SDK, no la poligonal recta de las
        // paradas: con una sola parada en la carta no hay poligonal, y los círculos se pagan alrededor
        // de una línea recta que no es la carretera que el rider ve en el mapa (la amarilla del SDK)
        val pts = RouteRoad.of(routePoints(), KoveState.routeEnvelope.value)
        if (cats.contains("radar")) {
            RadarStore.refresh(ctx, pts) { list ->
                KoveRuntime.radars.value = list
                RadarWatch.setRoute(pts, list)
            }
        } else {
            KoveRuntime.radars.value = emptyList()
            RadarWatch.setRoute(pts, emptyList())
        }
        val search: PlacesSearch? = KoveRuntime.search
        if (cats.filter { it != "radar" }.isEmpty() || search == null) {
            KoveRuntime.roadPois.value = emptyList()
            return
        }
        val me = KoveState.position.value?.let { it.latitude to it.longitude }
        RoadPois.refresh(pts, cats, me, search) { list -> KoveRuntime.roadPois.value = list }
    }

    /** The rider's knobs, persisted with the same keys the phone writes, so a chip pressed on
     *  the bike screen is the same setting the phone shows on waking. */
    fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx)
}
