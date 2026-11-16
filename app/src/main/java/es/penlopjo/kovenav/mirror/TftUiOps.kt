package es.penlopjo.kovenav.mirror

import android.content.Context
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.ui.Prediction

/**
 * The presses of the ring on the Kove panel.
 *
 * When the phone sleeps, the panel is the screen the ring walks and `●` fires (see
 * [es.penlopjo.kovenav.core.RemoteUiFocus] and [TftRemoteUi]), so these actions must run
 * **with no activity in front**: the panel window is a `TYPE_APPLICATION_OVERLAY` on the
 * virtual display, its context is the window context of the mirroring service, and the
 * phone's activity is stopped in the background.
 *
 * Every action is a **state write** on the shared Flows, with the same `prefs` keys the
 * phone writes, so a chip pressed on the bike screen is the same setting the phone shows when
 * it wakes, and the two screens cannot drift. The route presses go through
 * [RouteOps] (the same functions the phone screen calls), and the camera presses through
 * [TftWindow], because with the phone asleep the panel owns its own camera.
 *
 * The two presses that need an Activity are **not** on the panel, and are not drawn on it:
 * `🎤` (the voice input launcher) and `★` (the `FetchPlace` place card, whose map lives in
 * the phone screen's state). The rider makes those two on the phone.
 */
class TftUiOps(private val ctx: Context) {

    private fun prefs() = RouteOps.prefs(ctx)

    /** The quick chip row (`📍`): the same switch the phone's row has, and the search it
     *  triggers. On the phone, the typed text runs the debounced search of the composition;
     *  with the phone asleep that composition is **not running**, so the panel runs the
     *  `SearchNearby` of the chip itself. With the phone awake the panel only writes the query:
     *  two `SearchNearby` for one press are two bills for one chip. */
    fun chip(label: String, q: String) {
        val wasOn = KoveState.searchChipQuery.value == q
        KoveState.searchChipQuery.value = if (wasOn) "" else q
        KoveState.searchQuery.value = if (wasOn) "" else label
        if (wasOn) {
            KoveRuntime.searchResults.value = emptyList()
            KoveLog.add("pois", "chip '${label}' apagado")
            return
        }
        if (KoveState.phoneAwake.value) {
            KoveLog.add("pois", "chip '${label}' escrito: el móvil lo busca (la pill del móvil está viva)")
            return
        }
        val search = KoveRuntime.search
        if (search == null) {
            KoveLog.add("places", "cliente Places ausente: el chip '$label' no se buscó")
            return
        }
        search.chipSearch(q, KoveState.position.value) { list ->
            KoveRuntime.searchResults.value = list
            KoveLog.add("pois", "chip '${label}' · ${list.size} resultado(s) en 10 km (el móvil dormido)")
        }
    }

    /** The `✕` of the chip row / `📍`: closes the POI UI on both screens. */
    fun closePois() {
        KoveState.poisOpen.value = false
        KoveState.searchChipQuery.value = ""
        KoveState.searchQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
        KoveLog.add("pois", "la lista de paradas se cierra desde la TFT")
    }

    /** `✕` in the pill: the query and the results go back to empty. */
    fun clearQuery() {
        KoveState.searchQuery.value = ""
        KoveState.searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
        KoveLog.add("pois", "la pill se borra desde la TFT")
    }

    /** The pill is a **door**, not a keyboard: pressing the ringed pill opens the chip row. */
    fun openChips() {
        KoveState.poisOpen.value = true
        KoveLog.add("pois", "la pill abre los chips desde la TFT")
    }

    /** A result row pressed: `＋` (the stop in the km of the route) is the row's press, the
     *  same rule the phone row runs. */
    fun addStop(p: Prediction) = RouteOps.insertStopInRoute(ctx, p)

    /** `🏁`: the place becomes the destination. */
    fun setDestination(p: Prediction) = RouteOps.setDestination(ctx, p)

    /** `＋` on a corridor POI row. */
    fun addPoi(poi: RoadPoi) = RouteOps.insertPoiInRoute(ctx, poi)

    /** `▲`/`▼` on a waypoint row. */
    fun moveWaypoint(p: Prediction, delta: Int) = RouteOps.moveWp(ctx, p, delta)

    /** `✕` on a waypoint row. */
    fun removeWaypoint(p: Prediction) = RouteOps.removeWp(ctx, p)

    /** `Vaciar`. */
    fun clearRoute() = RouteOps.clearRoute(ctx)

    /** `Seguir ruta`, and the `●` long of the remote: one rule, one log. */
    fun guide() {
        RouteOps.guide("la TFT")
    }

    /** `■`: stop guidance. */
    fun stopNav() {
        KoveRuntime.nav?.stopNavigation()
        KoveLog.add("mando", "navegación parada desde la TFT")
    }

    /** `Calcular`: the probe sweep on the stops of the card as it is. */
    fun calcVariants() {
        KoveRuntime.nav?.sweepVariants(RouteOps.destinationsOf(KoveRuntime.route.value))
    }

    /** A variant row pressed: the knobs move to that route, and the guided route is
     *  recomputed with them. */
    fun pickVariant(v: RouteVariant) {
        prefs().edit()
            .putBoolean(MainActivity.KEY_MOTO, v.flags.twoWheeler)
            .putBoolean(MainActivity.KEY_NO_HIGHWAYS, v.flags.avoidHighways)
            .putBoolean(MainActivity.KEY_NO_TOLL, v.flags.avoidTolls)
            .apply()
        KoveRuntime.nav?.applyVariant(v)
    }

    /** `Actualizar censo`: the Overpass refresh, on the same daily cache the phone uses. */
    fun updateCensus() {
        RadarStore.refreshDaily(ctx, force = true)
        KoveLog.add("radar", "pedido de censo desde la TFT: Overpass en background")
    }

    /** Ticking a POI category: one billable `SearchNearby` per circle of the corridor. */
    fun poiCat(key: String) {
        val next = if (key in KoveRuntime.roadPoiCats.value) {
            KoveRuntime.roadPoiCats.value - key
        } else {
            KoveRuntime.roadPoiCats.value + key
        }
        KoveRuntime.roadPoiCats.value = next
        prefs().edit().putString(MainActivity.KEY_POI_CATS, next.joinToString(",")).apply()
        KoveLog.add("pois", "categoría ${if (next.contains(key)) "activada" else "apagada"}: $key (desde la TFT)")
        RouteOps.refreshCorridor(ctx)
    }

    // -------------------------------------------------------------- the layers
    // Every switch is the same state write the phone's chip does, with the same prefs key,
    // so the phone shows the chip ticked when it wakes.

    fun mapType(t: Int, word: String) {
        KoveState.mapType.value = t
        prefs().edit().putInt(MainActivity.KEY_MAP_TYPE, t).apply()
        KoveLog.add("map", "capa del mapa: $word (desde la TFT)")
    }

    fun traffic(on: Boolean) {
        KoveState.trafficEnabled.value = on
        prefs().edit().putBoolean(MainActivity.KEY_TRAFFIC, on).apply()
        KoveLog.add("map", "capa de tráfico ${if (on) "activada" else "apagada"} (desde la TFT)")
    }

    fun voice(on: Boolean) {
        KoveState.voiceGuidance.value = on
        prefs().edit().putBoolean(MainActivity.KEY_VOICE, on).apply()
        KoveRuntime.nav?.applyAudioGuidance()
        KoveLog.add("map", "voz de guía ${if (on) "encendida" else "apagada"} (desde la TFT)")
    }

    fun night(on: Boolean) {
        KoveState.nightMode.value = on
        prefs().edit().putBoolean(MainActivity.KEY_NIGHT, on).apply()
        KoveLog.add("map", "paleta ${if (on) "noche" else "día"} (desde la TFT)")
    }

    fun radarWatch(on: Boolean) {
        KoveState.radarWatchOn.value = on
        prefs().edit().putBoolean(MainActivity.KEY_RADAR_WATCH, on).apply()
        KoveLog.add("radar", "vigilancia ${if (on) "on" else "off"} (desde la TFT)")
    }

    fun mirrorCam(on: Boolean) {
        KoveState.mirrorOn.value = on
        prefs().edit().putBoolean(MainActivity.KEY_MIRROR, on).apply()
        KoveLog.add("espejo", "espejo de cámara ${if (on) "activado" else "apagado"} (desde la TFT)")
    }

    /** `UI en TFT`: the planning UI of the panel. Off takes the panel's controls out of the
     *  ring, because there is nothing on the bike screen to ring. The log says so. */
    fun tftUi(on: Boolean) {
        KoveState.tftUiMirror.value = on
        prefs().edit().putBoolean(MainActivity.KEY_TFT_UI, on).apply()
        KoveLog.add("TFT", "espejo de UI ${if (on) "activado" else "apagado"} (desde la TFT)")
    }

    /** `Alternativas`: the SDK's own `SHOW_ALL` switch. It lives in the `RoutingOptions`, so
     *  a route that is being guided is recomputed for the switch to take effect. */
    fun showAlt(on: Boolean) {
        KoveState.showAltRoutes.value = on
        prefs().edit().putBoolean(MainActivity.KEY_SHOW_ALT, on).apply()
        KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"} (desde la TFT)")
        if (KoveState.navRunning.value) guide()
    }

    /** The three routing knobs: the chips of the route card. */
    fun moto() {
        val on = !KoveState.motoRouting.value
        KoveState.motoRouting.value = on
        prefs().edit().putBoolean(MainActivity.KEY_MOTO, on).apply()
        KoveLog.add("map", "routing ${if (on) "moto (TWO_WHEELER)" else "coche (DRIVING)"} (desde la TFT)")
        if (KoveState.navRunning.value) guide()
    }

    fun noHighways() {
        val on = !KoveState.avoidHighways.value
        KoveState.avoidHighways.value = on
        prefs().edit().putBoolean(MainActivity.KEY_NO_HIGHWAYS, on).apply()
        KoveLog.add("map", "autovías ${if (on) "evitadas" else "permitidas"} (desde la TFT)")
        if (KoveState.navRunning.value) guide()
    }

    fun noTolls() {
        val on = !KoveState.avoidTolls.value
        KoveState.avoidTolls.value = on
        prefs().edit().putBoolean(MainActivity.KEY_NO_TOLL, on).apply()
        KoveLog.add("map", "peajes ${if (on) "evitados" else "permitidos"} (desde la TFT)")
        if (KoveState.navRunning.value) guide()
    }

    // --------------------------------------------------------- the tile column
    // The phone's right column (north, centre, zoom, `🗺`, `📍`, `■`) is drawn on the panel
    // too, so the ring can reach the camera with the phone asleep: the panel owns its own
    // camera when the phone sleeps (see [CameraMirror]), so these presses move the panel map
    // and the phone adopts the framing when it wakes.

    fun north() {
        val p = KoveRuntime.panel ?: return
        p.northUp()
        KoveLog.add("map", "la cámara de la TFT vuelve al norte")
    }

    fun center() {
        val p = KoveRuntime.panel ?: return
        p.centerOnUser()
        KoveLog.add("map", "la TFT centra en el rider")
    }

    fun zoomIn() {
        KoveRuntime.panel?.zoomIn()
        KoveLog.add("map", "zoom +1 en la TFT")
    }

    fun zoomOut() {
        KoveRuntime.panel?.zoomOut()
        KoveLog.add("map", "zoom -1 en la TFT")
    }

    /** `🗺` opens/closes the layers panel on **both** screens: one state, as `📍` is. */
    fun layers() {
        val on = !KoveState.layersOpen.value
        KoveState.layersOpen.value = on
        KoveLog.add("map", "panel de capas ${if (on) "abierta" else "cerrada"} (desde la TFT)")
    }

    /**
     * `✥`: the **paneo** switch of modo mapa (see [MapCentre] and [KoveState.panMode]). With the
     * phone asleep in the pocket, ▲▼◀▶ move the panel camera a quarter of the visible screen
     * instead of zooming and opening panels, which is the only way a rider with gloves can put the
     * centre of the map on a point and add it.
     */
    fun panMode(on: Boolean) {
        KoveState.panMode.value = on
        prefs().edit().putBoolean(MainActivity.KEY_PAN, on).apply()
        KoveLog.add(
            "map",
            "paneo ${if (on) "activado: ▲▼◀▶ mueven la cámara, ● añade el centro" else "apagado: ▲▼◀▶ son zoom y capas"} (desde la TFT)",
        )
    }

    /** `＋`: the centre of the **panel** camera becomes a stop, with the same rule as `＋` on a
     *  corridor POI row (`RouteOps.insertStopInRoute`, into the route at its km, not at the end).
     *  With the phone asleep the panel camera is the camera the rider is looking at, so this is
     *  the point they panned to. */
    fun addCentre() {
        MapCentre.addCentre(ctx, CameraMirror.panelCam.value, "la TFT")
    }

    fun pois() {
        val on = !KoveState.poisOpen.value
        KoveState.poisOpen.value = on
        KoveLog.add("map", "chips de paradas ${if (on) "abierta" else "cerrada"} (desde la TFT)")
    }

    /** The layers panel opened from the bike screen: `Ver ruta` frames the route on the panel
     *  map (the phone's `overview()` frames the phone map), and the phone adopts the framing
     *  when it wakes. */
    fun overview() {
        val p = KoveRuntime.panel ?: return
        p.frameNow()
        KoveLog.add("route", "la TFT encuadra la ruta")
    }
}
