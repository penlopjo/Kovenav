package es.penlopjo.kovenav.core

import android.content.Context
import android.content.Intent
import android.net.Network
import es.penlopjo.kovenav.kove.BleClient
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.mirror.PresentationEncoder
import es.penlopjo.kovenav.nav.NavCoordinator
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import android.graphics.Bitmap
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Snapshot of the next turn instructions coming from the Navigation SDK. */
data class TbtInfo(
    val maneuver: Int = -1,
    val road: String = "",
    val distanceToStepMeters: Int = -1,
    val remainingMeters: Int = -1,
    val remainingSeconds: Int = -1,
    val totalMeters: Int = -1,
    val guidanceText: String = "",
    /**
     * The real Google Maps turn arrow for this step, sent by the Navigation SDK as a
     * bitmap (`GeneratedStepImagesType.BITMAP` + `StepInfo.getManeuverBitmap`), so the
     * phone turn card shows the same icon Google Maps draws, not the guessed Kove id.
     */
    val maneuverIcon: Bitmap? = null,
)

/** Bike data the Kove dashboard reports over BLE (`msg_id` 10 items). */
data class BikeInfo(
    val tripCurrent: Int = -1,
    val tripMax: Int = -1,
    val tripAvg: Int = -1,
    val odometer: Int = -1,
    val trip: Int = -1,
    val tirePressure: Int = -1,
    val remainingOil: Int = -1,
    val endurance: Int = -1,
    val version: String = "",
    val wifiFeature: Int = -1,
)

/** Live status of the app: BLE, TCP ports, mirroring, navigation. */
object KoveState {
    val bleConnected = MutableStateFlow(false)
    val controlConnected = MutableStateFlow(false)
    val videoConnected = MutableStateFlow(false)
    val heartbeatConnected = MutableStateFlow(false)
    val mirroring = MutableStateFlow(false)
    val serviceRunning = MutableStateFlow(false)
    val navRunning = MutableStateFlow(false)

    val wifiIp = MutableStateFlow("0.0.0.0")
    val gateway = MutableStateFlow("0.0.0.0")
    val ssid = MutableStateFlow("?")
    val bleMac = MutableStateFlow("")

    /** "Display over other apps": the TFT panel is an overlay window on its display. */
    val overlayGranted = MutableStateFlow(false)

    val bytesSent = MutableStateFlow(0L)
    val frames = MutableStateFlow(0L)
    val tbt = MutableStateFlow(TbtInfo())

    /** Panel state, shown in the phone UI so the rider can diagnose in the field:
     *  which virtual display exists, and whether the map window is on it. */
    val tftDisplayId = MutableStateFlow(-1)
    val tftWindow = MutableStateFlow("sin ventana")

    /** Preview de la TFT en el teléfono (Ajustes). Con el móvil encendido la Kove espeja la pantalla del
     *  teléfono, así que la pantalla del teléfono **ya es** el preview de esa vía; lo que el bolsillo no
     *  puede ver es el **pintado**, el frame que entra al encoder con el móvil apagado. La bandera manda
     *  la publicación: con la preview cerrada, la vía de pintado no paga una copia de frame en el bolsillo
     *  (`TftPreview.publish` es la regla, y la regla es el coste). La línea de estado es la misma cadena
     *  que lee el log de campo, no un segundo texto. */
    val tftPreviewOn = MutableStateFlow(false)
    val tftPreview = MutableStateFlow<Bitmap?>(null)
    val tftStatusLine = MutableStateFlow("")

    /** Extra keys seen in the first Navigation SDK steps-data broadcast. Useful
     *  to tune the maneuver mapping on the bike. */
    val stepsKeys = MutableStateFlow<List<String>>(emptyList())

    /** Navigation SDK route status messages surfaced to the UI. */
    val navStatus = MutableStateFlow("idle")

    /** Bike telemetry reported by the TFT dashboard over BLE. */
    val bike = MutableStateFlow(BikeInfo())

    /** Night map style on the TFT panel: the Kove screen faces the sun, so the rider
     *  picks it, not the app. */
    val nightMode = MutableStateFlow(false)

    /** The transparency of the panels, in percent, from Ajustes (`0` = the panel the design table
     *  has, `80` = the road almost whole under the cards). One Flow for the **two surfaces**: the
     *  phone cards read it in `kovePal(night)` (the fill of `koveSurface`, the chip, the pill, the
     *  tile), and the painted bike screen reads it in `kovePalInt(night)`, which is the same table
     *  converted for the view tree — the alpha that moves the phone card is the alpha the Kove panel
     *  card gets, so one slider cannot make the two screens drift. The ink, the hairline, the ring
     *  and the accents never move with it. */
    val panelTransparency = MutableStateFlow(KovePanelAlpha.DEFAULT)

    /** Map type picked on the phone preview (normal/terrain/satellite/hybrid);
     *  the TFT panel follows it so both screens show the same kind of map. */
    val mapType = MutableStateFlow(GoogleMap.MAP_TYPE_NORMAL)

    /** The Google Maps traffic layer: what a motorcyclist checks before a ride
     *  (works, closures). The phone shows it; the TFT panel follows the same Flow. */
    val trafficEnabled = MutableStateFlow(false)

    /** The camera mirror switch (see [CameraMirror]): the phone map and the TFT panel
     *  share one camera. Persisted, because a rider who turns the mirror off on a ride
     *  expects the two maps to stay independent when the app is restarted mid-ride. */
    val mirrorOn = MutableStateFlow(true)

    /** The planning UI is painted on the Kove panel window too (see [TftMirrorScreen]):
     *  the pill, the results, the route card and the radar card read the same Flows, so
     *  the rider sees on the bike screen what they are doing on the phone. Persisted.
     */
    val tftUiMirror = MutableStateFlow(true)

    /**
     * The search pill state, shared by the phone screen and the TFT mirror: the typed
     * text, the quick chip active, and the results of the debounced autocomplete. On the
     * phone they were local `remember` state, so the panel window had nothing to show
     * (the TFT saw the map moving with no list, no card and no pill).
     */
    val searchQuery = MutableStateFlow("")
    val searchChipQuery = MutableStateFlow("")

    /** The `🗺` layers panel and the chips row of paradas (the pill opens it), open on both screens. They share **one slot** at the
     *  top-right of the phone screen (and the same slot on the TFT card stack), so at most one is
     *  open: see the one-slot rule at [toggleLayers]. `🛣` is **not** in that slot: its block lives in
     *  the route card, anchored bottom-left, so `🛣` can be open while the layers panel is open, and
     *  the two never paint over each other. */
    val layersOpen = MutableStateFlow(false)
    val poisOpen = MutableStateFlow(false)

    /**
     * The gate of the **search surface** (pill + chips row + results), as a number: see
     * [SearchRules]. The rider's rule (2026-11-23, field): *con la ruta cargada la búsqueda no
     * debe aparecer; aparece cuando no hay ruta cargada*. A loaded card is the ride, and a column
     * of POI types over the map covers the road the rider reads. `Vaciar` gives the search back.
     *
     * The gate is read by **both** screens: the phone does not compose the pill/chips/results, and
     * the painted Kove panel puts them `GONE`, so the ring refuses the pill key (an ancestor is
     * `GONE`, see [RemoteUiFocus]) and the phone and the bike screen hide the same surface at the
     * same time.
     */
    fun searchSurfaceAllowed(): Boolean =
        SearchRules.visible(KoveRuntime.route.value.size, navRunning.value)
    /** `🛣`: the routes **block inside the route card** — the 4 rows of the route types. `Calcular`
     *  lives in the card head, so `🛣` opens/closes the list without changing `Calcular`, `Seguir`
     *  or `Vaciar`. One surface, one prefix (`card`): the routes panel that repeated the same rows
     *  with a second prefix is gone, and the card is painted in planning **and** guiding. */
    val routesOpen = MutableStateFlow(false)

    /** The visibility of the route card itself. It starts open so the rider sees the card with the
     *  first stop. `Seguir` closes it once guidance starts: the route is the map, not a card
     *  sitting on the map. `🛣` opens the routes block; the card is drawn when `routeCardOpen` is true
     *  or `routesOpen` is true (see [RouteCardRules]). */
    val routeCardOpen = MutableStateFlow(true)

    /**
     * The escape ladder of the shared surfaces (`● doble` on the remote, see the escape door of
     * [RemoteUiFocus]): the routes block of the card closes first, then the route card itself, then the
     * layers panel, then the **whole** POI UI (the row of groups, the lists, the chip query and the results), because closing
     * only `poisOpen` left a list of paradas on screen with no group row to explain it (see
     * `ui/PhoneMapScreen.kt`).
     *
     * One door for the phone and the panel: the two screens draw these surfaces from the same
     * Flows, so `●●` on the bike screen closes what the rider is looking at. Returns true when a
     * level was closed, false at the root, so the screen answers in the log.
     */
    fun escapePanels(from: String): Boolean {
        if (routesOpen.value) {
            routesOpen.value = false
            KoveLog.add("mando", "escape: el bloque de rutas de la carta se cierra desde $from")
            return true
        }
        if (routeCardOpen.value) {
            routeCardOpen.value = false
            KoveLog.add("mando", "escape: la carta de ruta se cierra desde $from")
            return true
        }
        if (layersOpen.value) {
            layersOpen.value = false
            KoveLog.add("mando", "escape: el panel de capas se cierra desde $from")
            return true
        }
        val poiUi = poisOpen.value || searchChipQuery.value.isNotEmpty() ||
            (searchQuery.value.isNotEmpty() && KoveRuntime.searchResults.value.isNotEmpty())
        if (!poiUi) return false
        if (!searchSurfaceAllowed()) return false
        poisOpen.value = false
        // A query that came from a quick chip goes with the chip: leaving `Gasolinera` in the pill
        // re-fired the debounced search as free text (see `PhoneMapScreen.closePois`). Typed text
        // is not a chip, so it stays: escape is not a cleared search the rider typed.
        if (searchChipQuery.value.isNotEmpty()) searchQuery.value = ""
        searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
        KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from")
        return true
    }

    /**
     * The layers panel and the search UI share the **same top slot** of the phone screen:
     * the panel is opaque and pinned `TopEnd`, and the quick-chips row and the results
     * cards land exactly under it (see the layout note at the panel in
     * `ui/PhoneMapScreen.kt`). Two panels in one slot are one panel the rider cannot read
     * nor press, and the ring presses controls that are not on screen, so the two are
     * **mutually exclusive** and the rule lives here, in the shared state, not in one
     * layout: the phone and the bike screen answer one same press.
     */
    /** `🗺`: opening takes the slot, so the chips row goes with it -- **typed text included**
     *  (closing the chips row keeps the typed query, but here the pill would keep writing a debounced
     *  search whose list the panel paints over) -- and so does the routes block of the card, because
     *  the layers panel and the card's rows cannot both cover the map. Closing stays a plain close. */
    fun toggleLayers(from: String) {
        if (layersOpen.value) {
            layersOpen.value = false
            KoveLog.add("map", "panel de capas cerrada (desde $from)")
            return
        }
        if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
            KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (el panel de capas takes la slot)")
            clearSearchUi()
        }
        if (routesOpen.value) {
            KoveLog.add("mando", "escape: el bloque de rutas se cierra desde $from (la carta de ruta es su única casa)")
            routesOpen.value = false
        }
        layersOpen.value = true
        KoveLog.add("map", "panel de capas abierta (desde $from)")
    }

    /**
     * `🛣`: the door of the routes block **inside the route card**, and the door that brings the card
     * back when the card has been closed (`Seguir` closes the card after guidance starts).
     * Opening takes the block, so the layers panel and the **whole** search UI go with it (typed text
     * included, same rule as [toggleLayers]: the pill would keep writing a debounced search whose
     * results the card paints over). Closing is a plain close. The tile is a visibility door for the
     * routes rows; it does not modify `Calcular`, `Seguir` or `Vaciar`.
     */
    fun toggleRoutes(from: String) {
        if (routesOpen.value) {
            routesOpen.value = false
            KoveLog.add("map", "bloque de rutas cerrado (desde $from)")
            return
        }
        if (layersOpen.value) {
            KoveLog.add("mando", "escape: el panel de capas se cierra desde $from (la carta toma su hueco)")
            layersOpen.value = false
        }
        if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
            KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (la carta toma su hueco)")
            clearSearchUi()
        }
        routesOpen.value = true
        KoveLog.add("map", "bloque de rutas abierta (desde $from), la carta no cambia de comportamiento")
    }

    /** `Calcular` **abre** el bloque de filas de rutas de la carta: la tanda pinta las 4 rutas en el
     *  mapa, y las filas que van llegando (km, minutos, `✓` del tipo) se leen en la carta. Sin esta
     *  puerta la carta calculaba y no mostraba nada: el rider tocaba `Calcular` y la lista quedaba
     *  detrás de `🛣`, que es una puerta de visibilidad, no una tanda.
     *
     *  La exclusividad al abrir es la misma de [toggleRoutes]: el panel `🗺` y la UI de paradas
     *  entera van con el bloque, porque las filas de la carta no pueden taparse con los dos
     *  paneles. `Calcular` **no** cierra el bloque: una tanda que cierra la lista que el rider está
     *  leyendo no es una tanda, y `🛣` sigue siendo la puerta que lo cierra. */
    fun openRoutesBlock(from: String) {
        if (layersOpen.value) {
            KoveLog.add("mando", "escape: el panel de capas se cierra desde $from (la tanda abre el bloque de rutas de la carta)")
            layersOpen.value = false
        }
        if (poisOpen.value || searchChipQuery.value.isNotEmpty() || searchQuery.value.isNotEmpty()) {
            KoveLog.add("mando", "escape: la UI de paradas se cierra desde $from (la tanda abre el bloque de rutas de la carta)")
            clearSearchUi()
        }
        routesOpen.value = true
    }

    /** The **pill** is the door of the chips row (the finger tap on the bar, `●` on the ringed pill
     *  of the phone, `●` on the `P` of the painted column), and opening it takes the slot: the layers
     *  panel and the routes block go (the phone screen answers it in a `LaunchedEffect`
     *  on the search state, and this door is what the **panel** presses with the phone asleep).
     *  The `📍` tile is out of the button column: one surface, one key. The phone door
     *  **opens** (it never closes); this door is the toggle the ring presses, and the closing door is
     *  the `✕` of the row. Closing keeps the typed text: closing the POI UI is not clearing a search
     *  the rider typed.
     *
     *  **The door is refused with a loaded card** ([searchSurfaceAllowed], the rider's rule): the
     *  surface is not on screen, so opening it would paint a list the rider cannot see and press. The
     *  refusal answers in the log, because a door that silently does nothing is the door the rider
     *  presses again. */
    fun togglePois(from: String) {
        if (poisOpen.value) {
            closePoisUi()
            KoveLog.add("map", "chips de paradas cerrada (desde $from)")
            return
        }
        val size = KoveRuntime.route.value.size
        if (SearchRules.visible(size, navRunning.value).not()) {
            KoveLog.add("map", "la carta tiene $size parada(s): la búsqueda no se abre desde $from (Vaciar la carta es la puerta)")
            return
        }
        if (layersOpen.value) layersOpen.value = false
        if (routesOpen.value) routesOpen.value = false
        poisOpen.value = true
        KoveLog.add("map", "chips de paradas abierta (desde $from)")
    }

    /**
     * A stop lands on the card: the **search surface goes out of the screen** (the rider's rule, see
     * [SearchRules]), and the **whole** surface goes with it — the chips row, the chip query, the typed
     * text and the results. A pill hidden with typed text in it is a debounced `SearchNearby` whose list
     * no screen paints: the list is a billable search the rider cannot see nor close, so text goes with
     * the door. The close is logged **only** when something was on screen: a route write with the search
     * closed must not print a line the rider never caused.
     */
    fun closeSearchForRoute(from: String) {
        val onScreen = poisOpen.value || searchChipQuery.value.isNotEmpty() ||
            KoveRuntime.searchResults.value.isNotEmpty()
        if (!onScreen) return
        clearSearchUi()
        KoveLog.add(
            "map",
            "la carta tiene ${KoveRuntime.route.value.size} parada(s): la búsqueda sale de la pantalla desde $from",
        )
    }

    /**
     * The door of the chips row (`✕`, `CHIPS_CLOSE`) closes the **whole** POI UI (the groups row, the lists, the chip query,
     * the results). Closing only `poisOpen` left a list of paradas with no group row to explain
     * it, and a chip query left in the pill re-fired the debounced search as free text. Typed text
     * is not a chip, so it stays. The ticked categories are **not** unticked here: a tick is a
     * billable `SearchNearby`, and closing a panel must not spend one.
     */
    fun closePoisUi() {
        poisOpen.value = false
        if (searchChipQuery.value.isNotEmpty()) searchQuery.value = ""
        searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
    }

    /** The whole search UI goes: the groups row, the POI lists, the chip query, the typed
     *  text and the results. Only [toggleLayers] and [searchTakesPanelSlot] call it, when
     *  the panel takes the slot; the chips door keeps the typed text (see
     *  `ui/PhoneMapScreen.closePois`). */
    fun clearSearchUi() {
        poisOpen.value = false
        searchChipQuery.value = ""
        searchQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
    }

    /** The other half of the one-slot rule: a search that arrives while the layers panel is open
     *  gives the slot back to the search, and the routes block of the card goes with it (the results
     *  list, the layers panel and the rows of the card cannot share the map at once). It is called
     *  from a `LaunchedEffect` on the map screen, so it catches **every** write of the search state
     *  -- the pill, a typed query, a quick chip, the dictation -- and not only the doors that know about
     *  the panel. The bike screen keeps working: the map activity still composes while the phone
     *  sleeps, and the panel card on the TFT reads the same Flow (see `mirror/TftPanelRender.kt`). */
    fun searchTakesPanelSlot(from: String) {
        if (!searchSurfaceAllowed()) return
        if (!layersOpen.value && !routesOpen.value) return
        if (layersOpen.value) layersOpen.value = false
        if (routesOpen.value) routesOpen.value = false
        KoveLog.add("mando", "escape: el panel de capas y el bloque de rutas se cierran desde $from (la UI de paradas takes la slot)")
    }

    /** The phone screen is awake with the map in front: while this is true the phone
     *  owns the camera and the panel copies it (see [CameraMirror]).
     *
     *  It starts **awake**: the app is in front with the screen on when the rider uses it, and
     *  the flag is written by `onPhoneResume`/`onPhonePause` (the activity lifecycle) and by
     *  the screen on/off receiver of `TftRemoteUi`. A flag that started `false` would let the
     *  panel take the ring at the start of a mirroring session with the phone in the rider's
     *  hand, and ▲▼◀▶ would walk the bike screen while the rider was on the phone map. */
    val phoneAwake = MutableStateFlow(true)

    /** The voice guidance switch of Google Maps (voice + alerts + vibration, to the
     *  Bluetooth the rider listens to). Off means silent: cards and Kove HUD only. */
    val voiceGuidance = MutableStateFlow(true)

    /**
     * The **type of route** the ride is computed with, the one-choice block of the Ajustes form
     * (see [RouteType]): the four options the rider uses in Spain, mapped to the two avoids the
     * SDK exposes. Exclusive by construction (one option = one combination of the two flags), and
     * persisted as `KEY_ROUTE_TYPE`.
     *
     * It replaces the three chips the panels used to have (`Moto`, `Sin autovías`, `Sin peajes`):
     * `Moto` is gone because the SDK two-wheeler mode answers `NO_ROUTE_FOUND` outside the US, and
     * this app rides in Spain, and the two avoid chips are the four options of the block. The
     * `RoutingOptions` of `setDestinations` are built from `routeType.value.flags`.
     */
    val routeType = MutableStateFlow(RouteType.Fastest)

    /** The chosen type, with the avoids it means, so the log can be read after a weird route. */
    fun setRouteType(t: RouteType) {
        if (routeType.value == t) return
        routeType.value = t
        KoveLog.add(
            "mapa",
            "tipo de ruta = ${t.label} " +
                "autovías ${if (t.avoidHighways) "evitadas" else "permitidas"} " +
                "peajes ${if (t.avoidTolls) "evitados" else "permitidos"}",
        )
    }

    /**
     * The routes the SDK computed for the **same** waypoints, in the order they were
     * asked for (the rider's own type first). The SDK has no public API that returns the
     * alternates of a route, so each of these is a route computed with a different
     * [RouteType], and its stats come from `getCurrentTimeAndDistance` right after
     * the SDK answered. Empty until the rider presses `Calcular`.
     */
    val routeVariants = MutableStateFlow<List<RouteVariant>>(emptyList())

    /** The probe sweep is running: 4 route computations on the same waypoints, chained. */
    val variantsBusy = MutableStateFlow(false)

    /**
     * The routes ask for the camera: a counter, collected by `MapPreviewActivity`, which runs its
     * `overview()`. It is raised at the **end** of the `Calcular` sweep and when the probe of a
     * pressed row answers, because those are the two moments the SDK has drawn a route on the map
     * and the rider has to see it **whole** in the visible part of the map (the camera padding is
     * the pill, the tile column and the cards, and the bounds are the stops grown by
     * [MapCentre.frameOf]).
     *
     * A counter, not a boolean: a boolean set once never fires again, and pressing two rows in a
     * row has to frame twice. The first value is 0 and the collector skips it (framing at app
     * start would move the camera away from the rider before they have a route).
     */
    val routesFrame = MutableStateFlow(0)

    /** One framing asked. Logged, so a route that "never appears" can be read in the field log. */
    fun requestRoutesFrame(reason: String) {
        routesFrame.value += 1
        KoveLog.add("ruta", "se pide encuadrar la ruta: $reason")
    }

    // ─── Guía del router (P6) ───────────────────────────────────────────────────────
    //
    // El SDK no guía una carretera que Google no ha calculado, así que la ruta importada
    // (`.gpx` / `.kml` / `.geojson` / polyline) se guía con los pasos del router
    // (`OsmSteps` / `OsmGuide` / `OsmVoice`, que son JVM puro). Estos Flows son la puerta
    // Android: el mapa pinta la línea, la Kove lee la tarjeta, la voz sale de `OsmNav`.

    /** La ruta decodificada del router (`OsmSteps.decode`). `null` = el router no ha contestado. */
    val osmPlan = MutableStateFlow<OsmPlan?>(null)

    /** Lo que el GPS de 1 Hz proyecta sobre esa ruta. Es la tarjeta Kove y la voz. */
    val osmGuidance = MutableStateFlow<OsmGuidance?>(null)

    /**
     * `Rutas solo por caminos legales`, el interruptor del rider en Ajustes, **apagado** por defecto.
     * Es la regla entera de la familia de rutas ([RouteFamily]): off = `ONROAD` = el SDK de Google
     * Maps (la red asfaltada y señalizada), on = `OFFROAD` = el router OSM, el único motor que mete
     * un `track` y un camino legal en la carretera. Un interruptor, una familia: la regla del rider
     * es el tipo de vía, no un sabor del mismo motor, y no es un mando de vehículo.
     *
     * **Las 4 opciones de `Tipo de ruta` se pintan apagadas cuando está on**, con la razón escrita:
     * `avoidHighways`/`avoidTolls` son mandos del SDK, y el servidor público de Valhalla medido
     * ignora las esclusas (`excludes`, `melexclude`, `exclude_unclassified` dejan Valladolid→Zamora
     * en los mismos 104.2 km / 4157 s, `tmp/probes/2026-11-21-osm-offroad`). Una fila que se pinta
     * activa y no pide nada es una mentira, así que se pinta apagada.
     */
    val legalPathsOnly = MutableStateFlow(false)

    /** Pone el interruptor desde la fila de Ajustes, con la línea de la familia en el log. */
    fun setLegalPathsOnly(on: Boolean, from: String = "Ajustes") {
        if (legalPathsOnly.value == on) return
        legalPathsOnly.value = on
        KoveLog.add("ruta", "$from pone Rutas solo por caminos legales = $on · ${RouteFamily.labelOf(on)}")
    }

    /** La fila de rutas de la carta que el rider ha tocado (`card/alt::<n>`), `-1` ninguna. El
     *  móvil y la carta pintada marcan la misma fila, porque el modelo de filas es uno. */
    val selectedRow = MutableStateFlow(-1)

    fun setSelectedRow(n: Int, from: String) {
        if (selectedRow.value == n) return
        selectedRow.value = n
        KoveLog.add("ruta", "$from toca la fila de ruta $n")
    }

    /** The router guide is riding now. `OsmNav.start` raises it, `stop` lowers it; `tick` runs
     * only riding, `Calcular` requests the road when the choice (`legalPathsOnly`) is on. */
    val osmRiding = MutableStateFlow(false)

    /**
     * The router server. The default is the **public Valhalla** instance: the public OSRM answers
     * `400 InvalidQuery` to every exclude knob, and the public Valhalla ignores them too, so the
     * lever the app has is `costing` (`motorcycle` in the OFFROAD family). A self-hosted Valhalla is
     * the same door and the only server that obeys the excludes and answers several alternatives.
     */
    val osmRouterHost = MutableStateFlow("https://valhalla1.openstreetmap.de")

    /**
     * The geometry of the route the SDK has **just computed**, as points: `Navigator.routeSegments`
     * publishes one `RouteSegment` per stop with its `latLngs`, which is the road Google drew — not
     * the straight line between stops. It is the envelope the framing is built on: with real points
     * the margin of the frame is 5 % of the span (the road fits), and with only the stops it has to
     * be 18 % (see [MapCentre.frameOf]).
     *
     * Written by `NavCoordinator` when a probe answers, cleared when the route changes and when
     * guidance stops: an envelope of a route that no longer exists must never frame the camera.
     */
    val routeEnvelope = MutableStateFlow<List<LatLng>>(emptyList())

    /**
     * Ask the SDK to **paint** the alternates on the map (`AlternateRoutesStrategy.SHOW_ALL`
     * on the `RoutingOptions`): Google Maps' gray lines next to the route being followed.
     * Persisted: a rider who turned the extra lines off for the read keeps them off.
     */
    val showAltRoutes = MutableStateFlow(true)

    /**
     * The route the rider has **already driven**, as a list of points, from the SDK's
     * `Navigator.getTraveledRoute()` on the 1 Hz steps feed. Google Maps leaves it as
     * a gray line behind the blue route; without it the map forgets where the rider
     * came from, which is what happens in this app today.
     */
    val traveledRoute = MutableStateFlow<List<LatLng>>(emptyList())

    /**
     * The position the Navigation SDK reports **on the road**, shared by the phone map, the radar
     * watch, the recenter button and the arrow: one point, not one copy per screen. It is what keeps
     * the radar distances measured on the road the rider runs.
     */
    val position = MutableStateFlow<LatLng?>(null)

    /**
     * The heading the rider is carrying (degrees, `[0, 360)`, clockwise from north): the arrow the
     * phone map and the Kove panel map paint. It is state, not a layout: the two surfaces draw the
     * same Flow, so one fix turns one arrow on both screens (see [PositionArrow]).
     */
    val bearing = MutableStateFlow(0f)

    /**
     * The one door a fix goes through: the point and the heading the arrow keeps. The heading is a
     * rule, not the raw number of the fix (a parked phone wanders, see [PositionArrow.bearingOf]).
     */
    fun publishPosition(lat: Double, lng: Double, rawBearing: Float, speedMps: Float) {
        position.value = LatLng(lat, lng)
        bearing.value = PositionArrow.bearingOf(bearing.value, rawBearing, speedMps)
    }

    /** The heading alone: the road-snapped point owns the position while guiding, and the phone's own
     *  heading still turns the arrow, so a fix that cannot move the point can move the arrow. */
    fun publishBearing(rawBearing: Float, speedMps: Float) {
        bearing.value = PositionArrow.bearingOf(bearing.value, rawBearing, speedMps)
    }

    /**
     * The radar watch switch: the 1 Hz loop turns the radars of the corridor into
     * approach alerts (1000 m card, 500 m voice, 200 m voice + buzz). Persisted, because
     * a rider turns it off once and expects it to stay off after a process kill.
     */
    val radarWatchOn = MutableStateFlow(true)

    /** The radar ahead of the rider (the card on the phone map, mirrored to the TFT). */
    val radarAhead = MutableStateFlow<RadarAhead?>(null)

    /** The last radar alert fired, with the band crossed. */
    val radarAlert = MutableStateFlow<RadarAlert?>(null)

    /** Mirroring starts by itself when the phone joins the bike hotspot. */
    val autoMirror = MutableStateFlow(false)

    /** Last handlebar key the TFT reported, shown in the phone UI. */
    val handlebarKey = MutableStateFlow("")

    /** Accessibility service connected: the media-session reader for the Kove dash. */
    val accessibilityGranted = MutableStateFlow(false)

    /**
     * The last QXS-001 key the phone heard, in words the rider can read. Measured in the field
     * (2026-11-22, 21:57-21:59, inside the hotspot with the phone in the pocket): the session of media
     * was alive, `KoveNav reclama los botones`, and the log had **zero** key lines while the rider was
     * pressing. With the screen off, no window has focus and the accessibility `onKeyEvent` ear is dead
     * without the permission, so the remote is a key that only the awake phone can hear. The phone says
     * it: `el mando QXS-001` shows the last key the phone heard, and `sin teclas: el mando sólo suena
     * con el móvil encendido` is the state the rider reads before blaming the battery of the remote.
     */
    val qxsKeys = MutableStateFlow("sin teclas: el mando sólo suena con el móvil encendido")

    /** Notification access granted: the incoming-call reader for the Kove dash. */
    val notificationAccessGranted = MutableStateFlow(false)

    /** Permission states for the settings screen (refreshed by MainActivity). */
    val permsLoc = MutableStateFlow(false)
    val permsBle = MutableStateFlow(false)
    val permsNotif = MutableStateFlow(false)

    /** A dictated phrase set by MainActivity's voice launcher: the search box picks
     *  it up and clears it (one-shot channel, no binding). */
    val voiceSearch = MutableStateFlow<String?>(null)

    /** Music title the dash is showing, and the last incoming caller. */
    val mediaTitle = MutableStateFlow("")
    val incomingCall = MutableStateFlow("")

}

/**
 * Singletons shared by the service, the activities and the UI. Keeping them in one
 * object lets the phone UI talk to the running service without binding.
 */
object KoveRuntime {
    var ble: BleClient? = null
    var tcp: KoveTcpServer? = null
    var display: PresentationEncoder? = null
    var nav: NavCoordinator? = null
    var search: PlacesSearch? = null
    var wifiNetwork: Network? = null

    /** The virtual display the Kove TFT shows, shared so the mirroring service can put
     *  the map window on it (see `MirrorService.openPanel`). */
    var tftDisplay: android.view.Display? = null

    /** The live map panel, so the handlebar keys can act on the camera. */
    var panel: es.penlopjo.kovenav.mirror.TftPanelControl? = null

    /** Redraw + frame the planned route on the panel (handlebar ESC). */
    var frameRoute: (() -> Unit)? = null

    /** Destinations picked from the autocomplete, in order (last = final). */
    val route = MutableStateFlow<List<Prediction>>(emptyList())

    /** The autocomplete answers, shared by the phone pill and the TFT mirror. */
    val searchResults = MutableStateFlow<List<Prediction>>(emptyList())

    /** POIs found inside the corridor of the route, ordered by `kmAlong`. */
    val roadPois = MutableStateFlow<List<RoadPoi>>(emptyList())

    /**
     * The OSM radars of the route corridor, in route order. A separate list, not merged
     * into [roadPois]: a radar is not a stop the rider can add, it is an alert, and
     * mixing them in one list would let `＋` insert a speed camera as a waypoint.
     */
    val radars = MutableStateFlow<List<RadarOnRoute>>(emptyList())

    /** Which POI categories the rider ticked in the route card (persisted in prefs). */
    val roadPoiCats = MutableStateFlow<Set<String>>(emptySet())

    /** Sent to the mirror service when a TBT update must be pushed to the TFT. */
    var tbtSender: (() -> Unit)? = null

    fun startMirror(
        context: Context,
        bleMac: String,
        ssid: String,
        projCode: Int = 0,
        projData: Intent? = null,
    ) {
        // Android 14 no deja arrancar un servicio en primer plano **desde atrás**: con la app en el bolsillo
        // (el auto-mirroring del hotspot, el broadcast de banco) `startForegroundService` contesta
        // `ForegroundServiceStartNotAllowedException`, y sin la guardia el receiver de banco crashes la
        // app (el field log: `Unable to start receiver TftDebugReceiver: ... mAllowStartForeground false`).
        // La puerta lo dice en las palabras del rider: el espejo se pide con el dedo en la pantalla.
        runCatching {
            context.startForegroundService(
                Intent(context, MirrorService::class.java).apply {
                    action = MirrorService.ACTION_START
                    putExtra(MirrorService.EXTRA_BLE_MAC, bleMac)
                    putExtra(MirrorService.EXTRA_SSID, ssid)
                    // The accepted capture travels to the service: Android 14 only lets the projection be
                    // built by a service that is already foreground with the `mediaProjection` type.
                    if (projData != null) {
                        putExtra(MirrorService.EXTRA_PROJECTION_CODE, projCode)
                        putExtra(MirrorService.EXTRA_PROJECTION_DATA, projData)
                    }
                },
            )
        }.onFailure { e ->
            KoveLog.add(
                "svc",
                "el servicio de la TFT no pudo arrancar desde atrás: ${e.javaClass.simpleName} · la vía " +
                    "pintada necesita que la app esté en primer plano (Iniciar mirroring con la pantalla " +
                    "del móvil encendida)",
            )
        }
    }

    fun stopMirror(context: Context) {
        context.startService(
            Intent(context, MirrorService::class.java).apply { action = MirrorService.ACTION_STOP },
        )
    }

    fun requestSyncFrame() {
        display?.requestSyncFrame()
    }
}
