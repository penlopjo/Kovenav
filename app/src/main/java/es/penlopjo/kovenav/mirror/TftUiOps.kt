package es.penlopjo.kovenav.mirror

import android.content.Context
import androidx.core.content.edit
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.cycleNightMode
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.MapViewKind
import es.penlopjo.kovenav.core.OsmViewStore
import es.penlopjo.kovenav.core.toggleLayers
import es.penlopjo.kovenav.core.togglePois
import es.penlopjo.kovenav.core.toggleRoutes
import es.penlopjo.kovenav.core.RouteOps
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

    /** The quick chip row: the same switch the phone's row has, and the search it
     *  triggers. Its **door** is the pill (`P`), as on the phone: the `📍` tile is out of the
     *  column, so one surface has one key. On the phone, the typed text runs the debounced
     *  search of the composition; with the phone asleep that composition is **not running**, so
     *  the panel runs the `SearchNearby` of the chip itself. With the phone awake the panel only
     *  writes the query: two `SearchNearby` for one press are two bills for one chip. */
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

    /** The `✕` of the chip row: closes the POI UI on both screens. */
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

    /** The pill is a **door**, not a keyboard: pressing the ringed pill opens the chip row. It
     *  goes through [KoveState.togglePois] so the **one slot** rule is the same rule the phone
     *  obeys (opening the paradas closes `🗺` and `🛣`), and it answers the same **gate** the phone
     *  answers: with the card loaded the door is refused and the log says why (`Vaciar` is the path),
     *  so a press on the bike screen cannot open a search that no surface paints. */
    fun openChips() {
        KoveState.togglePois("la TFT")
        KoveLog.add("pois", "la pill abre los chips desde la TFT")
    }

    /** A result row pressed: **with an empty card** ([SearchRules]), the row's press adds the place
     *  to the route at the km it projects to, the same rule the phone row runs. */
    fun addStop(p: Prediction) = RouteOps.insertStopInRoute(ctx, p)

    /** `▲`/`▼` on a waypoint row. */
    fun moveWaypoint(p: Prediction, delta: Int) = RouteOps.moveWp(ctx, p, delta)

    /** `✕` on a waypoint row. */
    fun removeWaypoint(p: Prediction) = RouteOps.removeWp(ctx, p)

    /** `Vaciar`: la misma puerta de `RouteOps`, con la casa nombrada en el log (la carta de la Kove
     *  vacía escribe `la TFT: la carta está vacía`, y el log de campo dice qué pantalla la pulsó). */
    fun clearRoute() = RouteOps.clearRoute(ctx, "la TFT")

    /** `Seguir`, and the `●` long of the remote: one rule, one log. */
    fun guide() {
        RouteOps.guide("la TFT")
    }

    /** `■`: stop guidance. */
    fun stopNav() {
        KoveRuntime.nav?.stopNavigation()
        KoveLog.add("mando", "navegación parada desde la TFT")
    }

    /** `Calcular`: la tanda sobre los stops de la carta tal como está. */
    fun calcVariants() {
        RouteOps.calcVariants("la TFT")
    }

    /** Press of one route row (`card/alt::<n>`): la **misma** puerta que el toque del teléfono
     *  (`RouteOps.pickRow`), así que el anillo de la Kove y el dedo del móvil hacen una sola regla.
     *  ONROAD pone la ruta de ese tipo y la dibuja; OFFROAD marca el camino del router. La fila
     *  **nunca** arranca la guía: `Seguir` es la puerta que arranca. */
    fun pickRow(n: Int) = RouteOps.pickRow(n, "la TFT")

    /** Ticking a POI category: one billable `SearchNearby` per circle of the corridor. */
    fun poiCat(key: String) {
        val next = if (key in KoveRuntime.roadPoiCats.value) {
            KoveRuntime.roadPoiCats.value - key
        } else {
            KoveRuntime.roadPoiCats.value + key
        }
        KoveRuntime.roadPoiCats.value = next
        prefs().edit { putString(MainActivity.KEY_POI_CATS, next.joinToString(",")) }
        KoveLog.add("pois", "categoría ${if (next.contains(key)) "activada" else "apagada"}: $key (desde la TFT)")
        RouteOps.refreshCorridor(ctx)
    }

    // -------------------------------------------------------------- the layers
    // Every switch is the same state write the phone's chip does, with the same prefs key,
    // so the phone shows the chip ticked when it wakes.

    fun mapType(t: Int, word: String) {
        KoveState.mapType.value = t
        prefs().edit { putInt(MainActivity.KEY_MAP_TYPE, t) }
        KoveLog.add("map", "capa del mapa: $word (desde la TFT)")
    }

    /** El motor de cartografía (rider 2026-12-30): la misma puerta que la tarjeta del móvil
     *  (`MapSourceStore.set`, con su línea de log), pulsada desde el panel de la TFT. */
    fun mapSource(s: MapSource) {
        MapSourceStore.set(ctx, s)
    }

    /** La vista dentro del motor OSM: carta o ortofoto PNOA ([OsmViewStore], con su log). */
    fun osmView(v: MapViewKind) {
        OsmViewStore.set(ctx, v)
    }

    fun traffic(on: Boolean) {
        KoveState.trafficEnabled.value = on
        prefs().edit { putBoolean(MainActivity.KEY_TRAFFIC, on) }
        KoveLog.add("map", "capa de tráfico ${if (on) "activada" else "apagada"} (desde la TFT)")
    }

    fun voice(on: Boolean) {
        KoveState.voiceGuidance.value = on
        prefs().edit { putBoolean(MainActivity.KEY_VOICE, on) }
        KoveRuntime.nav?.applyAudioGuidance()
        KoveLog.add("map", "voz de guía ${if (on) "encendida" else "apagada"} (desde la TFT)")
    }

    fun night(on: Boolean) {
        // **La puerta única** del modo noche (Todo T1.5): la misma que el teléfono y Ajustes.
        // Cicla Día → Noche → Auto y lo persiste; el valor efectivo lo deriva `NightWatcher`.
        // El parámetro `on` ya no se usa (el control cicla, no conmuta), pero la firma queda.
        cycleNightMode(ctx)
    }

    fun radarWatch(on: Boolean) {
        KoveState.radarWatchOn.value = on
        prefs().edit { putBoolean(MainActivity.KEY_RADAR_WATCH, on) }
        KoveLog.add("radar", "vigilancia ${if (on) "on" else "off"} (desde la TFT)")
    }

    fun mirrorCam(on: Boolean) {
        KoveState.mirrorOn.value = on
        prefs().edit { putBoolean(MainActivity.KEY_MIRROR, on) }
        KoveLog.add("espejo", "espejo de cámara ${if (on) "activado" else "apagado"} (desde la TFT)")
    }

    /** `UI en TFT`: the planning cards of the phone on the panel (pill, chips, results, route
     *  card, radar, progress strip). Off takes **those cards** out of the screen and out of the
     *  ring; the tile column and the panels of the top slot stay, because `🗺` is the door that
     *  reaches this chip with the phone asleep, and the ring needs a tile to walk. The log says so. */
    fun tftUi(on: Boolean) {
        KoveState.tftUiMirror.value = on
        prefs().edit { putBoolean(MainActivity.KEY_TFT_UI, on) }
        KoveLog.add("TFT", "espejo de UI ${if (on) "activado" else "apagado"} (desde la TFT)")
    }

    // The routing knobs of the old card are **gone from the bike screen** (`Moto`, `Sin
    // autovías`, `Sin peajes`, `Alternativas`), and not moved to this ops:
    // - `Moto` asked the SDK for `TWO_WHEELER`, a mode only available in the US: in Spain and
    //   Andorra it answered `NO_ROUTE_FOUND`, so the tile on the bike was a knob that did not
    //   exist in this country.
    // - The route **type** is one exclusive choice, and its form is the Ajustes of the phone
    //   (`PhoneUi`), which the panel does not draw: the rider of the bike changes the type by
    //   pressing a route row (`pickVariant`), which is the same key the phone row writes.
    // A ring here for a control the panel does not have would be a key with no row.

    // --------------------------------------------------------- the tile column
    // The phone's right column (north, centre, zoom, `🗺`, `🛣`, `■`) is drawn on the panel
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

    /** `🗺` opens/closes the layers panel on **both** screens: one state. Opening it also closes
     *  the chips row (typed text included): on the phone the panel and the search share one top
     *  slot, so the rule lives in the shared state
     *  (`KoveState.toggleLayers`) and both screens answer one same press. */
    fun layers() = KoveState.toggleLayers("la TFT")

    /** `🛣` opens/closes the routes block **inside the route card** on **both** screens: the same
     *  rule as `🗺` lives in the shared state (`KoveState.toggleRoutes`), so a press on the
     *  bike screen closes the layers panel and the chips row exactly as a press on the phone does,
     *  and the block that opens is the same card with the same `card` keys. */
    fun routes() = KoveState.toggleRoutes("la TFT")

    /** The layers panel opened from the bike screen: `Ver ruta` frames the route on the panel
     *  map (the phone's `overview()` frames the phone map), and the phone adopts the framing
     *  when it wakes. */
    fun overview() {
        val p = KoveRuntime.panel ?: return
        p.frameNow()
        KoveLog.add("route", "la TFT encuadra la ruta")
    }
}
