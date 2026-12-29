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
     * TFT panel shows the same icon Google Maps draws, not the guessed Kove id.
     */
    val maneuverIcon: Bitmap? = null,
)

/** A new SDK step replaces the old one; missing destination totals retain the last known values. */
internal fun TbtInfo.withKnownTotals(previous: TbtInfo): TbtInfo = copy(
    totalMeters = previous.totalMeters,
    remainingMeters = remainingMeters.takeIf { it >= 0 } ?: previous.remainingMeters,
    remainingSeconds = remainingSeconds.takeIf { it >= 0 } ?: previous.remainingSeconds,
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
    /** Todo T1.3: la hora (epoch millis) de la última lectura de `endurance` (el `item` 3 de la
     *  cabecera). 0 = nunca llegó una lectura. [RangeWarning] descarta las lecturas más viejas que
     *  [RangeWarning.MAX_READING_AGE_MS]: la moto apagada horas no predice el repostaje. */
    val enduranceAt: Long = 0,
    val version: String = "",
    val wifiFeature: Int = -1,
)

/**
 * Live status of the app, grouped by surface — the same split the files follow: enlace y
 * servicio, navegación del SDK, guía del router, mapa y búsqueda, espejo y panel pintado de la
 * TFT, Android Auto, radares, manillar y mando, telemetría, permisos. Un Flow por estado; una
 * regla que el teléfono y el panel pintado comparten vive aquí, nunca en un layout (norma dura 3).
 */
object KoveState {

    // ─── Enlace y servicio (BLE · TCP · espejo) ───────────────────────────────────

    val bleConnected = MutableStateFlow(false)
    val controlConnected = MutableStateFlow(false)
    val videoConnected = MutableStateFlow(false)
    /** El vídeo de la TFT ha estado abierto al menos una vez en esta sesión de mirroring. La carta
     *  de Ajustes lo lee para decir «se cayó» (estuvo abierto y ahora no) o «nunca abrió» (no ha
     *  abierto). Lo resetea `MirrorService` cuando arranca una sesión nueva (ACTION_START con el
     *  servicio parado). */
    val videoEverConnected = MutableStateFlow(false)
    val heartbeatConnected = MutableStateFlow(false)
    val mirroring = MutableStateFlow(false)
    val serviceRunning = MutableStateFlow(false)
    val wifiIp = MutableStateFlow("0.0.0.0")
    val gateway = MutableStateFlow("0.0.0.0")
    val ssid = MutableStateFlow("?")
    val bleMac = MutableStateFlow("")
    /** "Display over other apps": the TFT panel is an overlay window on its display. */
    val overlayGranted = MutableStateFlow(false)
    val bytesSent = MutableStateFlow(0L)
    val frames = MutableStateFlow(0L)
    /** Mirroring starts by itself when the phone joins the bike hotspot. */
    val autoMirror = MutableStateFlow(false)
    /** Auto-connect when the bike's BLE is detected: joins saved WiFi and starts TFT mirroring. */
    val autoConnect = MutableStateFlow(false)

    // ─── Navegación del SDK ───────────────────────────────────────────────────────

    val navRunning = MutableStateFlow(false)
    /** Bloqueo manual del norte del raíl (◎ lo suelta); detalle en docs/map-ui.md, norma dura 3. */
    val northLock = MutableStateFlow(false)
    /** Navigation SDK route status messages surfaced to the UI. */
    val navStatus = MutableStateFlow("idle")

    /** El SDK ya pidió los términos alguna vez de esta sesión (el navigator solo llega listo con
     *  los términos aceptados): la puerta «Aceptar términos» deja de pintarse (pedida del rider
     *  2026-12-26). */
    val sdkReady = MutableStateFlow(false)
    val tbt = MutableStateFlow(TbtInfo())
    /**
     * The position the Navigation SDK reports **on the road** (the blue dot), shared by
     * the phone map, the radar watch and the recenter button: one point, not one copy per
     * screen. It is what keeps the radar distances measured on the road the rider runs.
     */
    val position = MutableStateFlow<LatLng?>(null)
    /** Extra keys seen in the first Navigation SDK steps-data broadcast. Useful
     *  to tune the maneuver mapping on the bike. */
    val stepsKeys = MutableStateFlow<List<String>>(emptyList())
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
    val routesFrame = MutableStateFlow(0 to "")
    /** One framing asked, **with** its reason (`track …` frames the tracks, the rest the route). */
    fun requestRoutesFrame(reason: String) {
        routesFrame.value = (routesFrame.value.first + 1) to reason
        KoveLog.add("ruta", "se pide encuadrar la ruta: $reason")
    }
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
     * lever the app has is `costing` (`bicycle` in the OFFROAD family: el perfil que lee como
     * camino para el rider, campo 2026-12-29). A self-hosted Valhalla is
     * the same door and the only server that obeys the excludes and answers several alternatives.
     */
    val osmRouterHost = MutableStateFlow("https://valhalla1.openstreetmap.de")

    // ─── Mapa y búsqueda (teléfono y TFT comparten) ───────────────────────────────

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
    /** The phone screen is awake with the map in front: while this is true the phone
     *  owns the camera and the panel copies it (see [CameraMirror]).
     *
     *  It starts **awake**: the app is in front with the screen on when the rider uses it, and
     *  the flag is written by `onPhoneResume`/`onPhonePause` (the activity lifecycle) and by
     *  the screen on/off receiver of `TftRemoteUi`. A flag that started `false` would let the
     *  panel take the ring at the start of a mirroring session with the phone in the rider's
     *  hand, and ▲▼◀▶ would walk the bike screen while the rider was on the phone map. */
    val phoneAwake = MutableStateFlow(true)
    /** A dictated phrase set by MainActivity's voice launcher: the search box picks
     *  it up and clears it (one-shot channel, no binding). */
    val voiceSearch = MutableStateFlow<String?>(null)

    // ─── Espejo y panel pintado de la TFT ─────────────────────────────────────────

    /** Panel state, shown in the phone UI so the rider can diagnose in the field:
     *  which virtual display exists, and whether the map window is on it. */
    val tftDisplayId = MutableStateFlow(-1)
    val tftWindow = MutableStateFlow("sin ventana")
    /** **El camino de la TFT, lo que la Kove está recibiendo** (A36). Dos caminos, un solo códec:
     *  `pintado` = la app compone su propio cuadro Kove (teselas + cartas + anillo + ruta) y lo mete en la
     *  superficie del encoder, que **es** la TFT virtual; `espejo` = la pantalla del teléfono tal cual, con la
     *  app que el rider abre (DMD2, OsmAnd, Google Maps). El camino **no es una fila de Ajustes**: lo da la
     *  puerta de entrar ([MirrorPathGate.pathOfScreen]), y lo escribe el servicio. El códec no se para al
     *  cambiar: cambia el productor de la superficie. doc: `docs/tft-feed.md`. */
    val tftPath = MutableStateFlow(MirrorPathGate.PINTADO)
    /** El espejo muestra la pantalla entera, con bandas o estirada. Persistido. */
    val mirrorMode = MutableStateFlow(MirrorFrame.FIT)
    val mirrorMargins = MutableStateFlow(MirrorFrame.Margins())
    val tftVisibleInsets = MutableStateFlow(TftVisibleArea.Insets())
    val tftSdkReduction = MutableStateFlow(MirrorFrame.TFT_SDK_REDUCTION_DEFAULT)
    /** Night map style on the TFT panel: the Kove screen faces the sun, so the rider
     *  picks it, not the app. This is the **effective** value the map and the painted panel read;
     *  the only writer is [NightWatcher] (Todo T1.5), which derives it from [nightPreference] and
     *  the sun. `DÍA`/`NOCHE` fix it; `AUTO` follows [SunTimes.isDay] (and without position it
     *  does not change). */
    val nightMode = MutableStateFlow(false)
    /** The palette **mode** the rider chose (Todo T1.5): `DÍA`/`NOCHE` fix the palette, `AUTO`
     *  follows the sun. Persisted (`MainActivity.KEY_NIGHT_MODE`); [nightMode] stays the effective
     *  value the two surfaces paint (norma dura 3: one table, two surfaces). */
    val nightPreference = MutableStateFlow(NightPreference.DIA)
    /** La caída y el SOS (Todo T2.2): **apagado por defecto**; el interruptor de Ajustes lo
     *  escribe y lo persiste (`MainActivity.KEY_SOS_ENABLED`). No es el estado del detector (ese
     *  es `SosService.sosState`: IDLE/SUSPECT/ALARM), sino si la vigilancia está encendida o no. */
    val sosEnabled = MutableStateFlow(false)
    /** El remitente de mensajes en la TFT (Todo T2.5): **apagado por defecto**; el interruptor de
     *  Ajustes lo escribe y lo persiste (`MainActivity.KEY_MESSAGE_SENDER`). El listener de
     *  notificaciones lo lee: encendido, los mensajes de las apps permitidas muestran el remitente
     *  en la TFT (sólo el remitente, nunca el texto del mensaje — decisión del rider D4). */
    val messageSenderEnabled = MutableStateFlow(false)
    /** El aviso de curvas peligrosas (Todo T2.6): **apagado por defecto**; el interruptor de
     *  Ajustes lo escribe y lo persiste (`MainActivity.KEY_CURVE_ALERT`). Lo lee `CurveWatcher`:
     *  encendido, avisa de las curvas cerradas de la carretera con voz y buecer (`RideAlerter`).
     *  La regla pura vive en `CurveAhead`; los umbrales se ajustan en campo ([campo]). */
    val curveAlertEnabled = MutableStateFlow(false)
    /** El aviso de velocidad (Todo T2.6): **apagado por defecto**; el interruptor de Ajustes lo
     *  escribe y lo persiste (`MainActivity.KEY_SPEED_ALERT`). Lo lee `NavCoordinator`: encendido
     *  pone los umbrales del SDK (`SpeedAlert.options`) y su `SpeedingListener` avisa en
     *  escalada (voz + buecer por `RideAlerter`). Sólo con guía del SDK: con caminos legales el
     *  ajuste lo dice. Los umbrales se ajustan en campo ([campo]). */
    val speedAlertEnabled = MutableStateFlow(false)
    /** El guarda de la ruta sin guía (Todo Fase D, D1): **apagado por defecto**; el interruptor de
     *  Ajustes lo escribe y lo persiste (`MainActivity.KEY_TRACK_GUARD`). Lo lee `TrackWatcher`:
     *  encendido, avisa con voz y buecer cuando el rider se sale de la línea (más de 1 km) o va
     *  en dirección contraria (más de 120°) rodando sobre una ruta **sin guía** del SDK ni del
     *  router OSM. La regla pura vive en `TrackGuard` (`TrackGuardTest`); con guía, los avisos
     *  son los de siempre (el SDK recalcula solo y `OsmGuide` dice «fuera de la ruta»). */
    val trackGuardEnabled = MutableStateFlow(false)
    /** Los avisos AEMET en ruta (Todo Fase D, D2): **apagado por defecto**; el interruptor de
     *  Ajustes lo persiste (`KEY_AEMET_ALERTS`). Lo lee `AemetAlertWatcher`: carta + voz por los
     *  avisos que pisan la ruta. Regla pura: `AemetAlerts` (`AemetAlertsTest`). */
    val aemetAlertsEnabled = MutableStateFlow(false)
    /** The transparency of the panels, in percent, from Ajustes (`0` = the panel the design table
     *  has, `80` = the road almost whole under the cards). One Flow for the **two surfaces**: the
     *  phone cards read it in `kovePal(night)` (the fill of `koveSurface`, the chip, the pill, the
     *  tile), and the painted bike screen reads it in `kovePalInt(night)`, which is the same table
     *  converted for the view tree — the alpha that moves the phone card is the alpha the Kove panel
     *  card gets, so one slider cannot make the two screens drift. The ink, the hairline, the ring
     *  and the accents never move with it. */
    val panelTransparency = MutableStateFlow(KovePanelAlpha.DEFAULT)

    // ─── Android Auto ─────────────────────────────────────────────────────────────

    /** Secondary map/instructions from Open Headunit; off by default, not tested on the bike. */
    val androidAuto = MutableStateFlow(false)
    /** The standalone Android Auto session (head-unit server on 5277); experimental, off by
     *  default, not tested on the bike. The two Android Auto options paint the same TFT, so the
     *  doors keep exactly one of them on (see `androidAutoStandaloneDoor`). */
    val androidAutoStandalone = MutableStateFlow(false)
    /** Android Auto encaja por su cuenta: su vídeo (720x1280 vertical) tiene un encaje
     *  distinto del del espejo del teléfono, y ajustar uno no debe mover el otro. Persistido
     *  aparte (`KEY_AUTO_TOP`/`KEY_AUTO_BOTTOM`); mismo tipo y rango que los del espejo. */
    val androidAutoMargins = MutableStateFlow(MirrorFrame.Margins())
    /** Android Auto estira el vídeo a lo ancho de la franja (sin franjas laterales) o lo
     *  encaja proporcional (con franjas). Persistido (`KEY_AUTO_STRETCH`). El espejo del
     *  teléfono tiene su propio modo (`mirrorMode`); éste es sólo de Android Auto. */
    val androidAutoStretch = MutableStateFlow(true)
    /** La densidad que Android Auto anuncia a la unidad principal (campo 5 de la
     *  configuración de vídeo). Persistido (`KEY_AUTO_DPI`); surte efecto **al conectar**:
     *  las capacidades se anuncian al dialar, así que cambiar el chip no re-anuncia la
     *  sesión en marcha. El defecto es el dpi real del panel ([MirrorService.TFT_DPI]):
     *  anunciado 160, AA dimensiona la UI para un cristal de ~9" y en el panel de 3.7"
     *  se lee pequeña. */
    val androidAutoDpi = MutableStateFlow(MirrorService.TFT_DPI)
    /** Las densidades que ofrece el chip de la carta y por las que cicla la clave de anillo
     *  `aa/dpi`; un valor fuera de la lista reinicia el ciclo en la primera. */
    val androidAutoDpiChoices = listOf(160, 240, 320, 480)
    fun nextAndroidAutoDpi(current: Int): Int {
        val i = androidAutoDpiChoices.indexOf(current)
        return androidAutoDpiChoices[(if (i < 0) 0 else i + 1) % androidAutoDpiChoices.size]
    }

    // ─── Radares ──────────────────────────────────────────────────────────────────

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

    // ─── Manillar, mando y accesibilidad ──────────────────────────────────────────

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
    /** Music title the dash is showing, and the last incoming caller. */
    val mediaTitle = MutableStateFlow("")
    val incomingCall = MutableStateFlow("")

    // ─── Telemetría de la moto ────────────────────────────────────────────────────

    /** Bike telemetry reported by the TFT dashboard over BLE. */
    val bike = MutableStateFlow(BikeInfo())
    /** **Telemetría** (la petición del rider del 2026-11-27): los tres interruptores del grupo nuevo de
     *  Ajustes, uno por fila de la carta (`Bat`, `Aut`, `Comb`). Un solo Flow de banderas para **las dos
     *  superficies**: la carta del teléfono y la **panel pintado** pintan las mismas filas, así que la regla de
     *  qué se pinta no puede vivir en un layout (norma dura 3). La carta es **superficie de solo lectura**: no
     *  registra clave de anillo (norma dura 2). doc: `docs/design-tokens.md`, `docs/map-ui.md`. */
    val telemetryFlags = MutableStateFlow(setOf(Telemetry.BATTERY, Telemetry.RANGE, Telemetry.FUEL))
    /** La batería del teléfono (0..100), leída por `BatteryReader` sin permiso. `null` = sin lectura. */
    val batteryPct = MutableStateFlow<Int?>(null)
    // **La autonomía y los litros de la moto no tienen Flow propio**: la fuente es `KoveState.bike`, que escribe
    // el parser de la cabecera (`BleClient.parseTelemetry`, `msg_id` 10 `item` 3 → `endurance` km y
    // `remaining_oil` litros), y la carta los lee por `Telemetry.valuesOf` (norma dura 3, una fuente y una mesa).

    // ─── Permisos (Ajustes) ───────────────────────────────────────────────────────

    /** Permission states for the settings screen (refreshed by MainActivity). */
    val permsLoc = MutableStateFlow(false)
    val permsBgLoc = MutableStateFlow(false)
    val permsBle = MutableStateFlow(false)
    val permsNotif = MutableStateFlow(false)
    val batteryUnrestricted = MutableStateFlow(false)

}

/**
 * Singletons shared by the service, the activities and the UI. Keeping them in one
 * object lets the phone UI talk to the running service without binding.
 */
object KoveRuntime {
    // ─── Singletons del servicio y las actividades ───────────────────────────────

    var ble: BleClient? = null
    var tcp: KoveTcpServer? = null
    var display: PresentationEncoder? = null

    /** **Sólo una actividad puede lanzar el diálogo de capturar del espejo**, así que la puerta de banco
     *  (`DEBUG_TFT_MIRROR`) necesita la actividad viva: la puerta del rider (`Iniciar mirroring`) pasa antes
     *  por `connectBike`, y sin el hotspot de la moto en la mesa la aceptación nunca llega. */
    var activity: es.penlopjo.kovenav.MainActivity? = null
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

    // ─── Datos compartidos (ruta, búsqueda y POIs) ───────────────────────────────

    /** Destinations picked from the autocomplete, in order (last = final). */
    val route = MutableStateFlow<List<Prediction>>(emptyList())

    /** El perfil de altitud de la ruta de la carta (Todo T3.1): lo calcula [ElevationWatcher]
     *  cuando la ruta cambia, desde el `<ele>` del GPX o, si falta, de Valhalla `/height`.
     *  `null` mientras no hay nada o mientras el servidor calcula; `busy` avisa a la pantalla de
     *  que hay un cálculo en marcha. Superficie de solo lectura: sin clave de anillo. */
    val elevationProfile = MutableStateFlow<ElevationProfile.Profile?>(null)
    val elevationBusy = MutableStateFlow(false)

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

    // ─── Puertas ────────────────────────────────────────────────────────────────

    /** Sent to the mirror service when a TBT update must be pushed to the TFT. */
    var tbtSender: (() -> Unit)? = null

    fun startMirror(
        context: Context,
        bleMac: String,
        ssid: String,
        projCode: Int = 0,
        projData: Intent? = null,
        benchPaint: Boolean = false,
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
                    if (benchPaint) putExtra(MirrorService.EXTRA_BENCH_PAINT, true)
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

    fun useAppPanel(context: Context) {
        context.startService(Intent(context, MirrorService::class.java).apply {
            action = MirrorService.ACTION_APP_PANEL
        })
    }

    /** El rider mudó la densidad de AA con la sesión en marcha: las capabilities se anuncian al
     *  dialar, así que se pide a [MirrorService] soltar el enlace y dialar ya con la nueva densidad
     *  (campo 2026-12-08: antes el selector sólo se aplicaba al reconectar). */
    fun requestAutoRedial(context: Context) {
        context.startService(Intent(context, MirrorService::class.java).apply {
            action = MirrorService.ACTION_AA_REDIAL
        })
    }

    fun requestSyncFrame() {
        display?.requestSyncFrame()
    }
}
