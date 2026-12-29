package es.penlopjo.kovenav.ui
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.wifi.WifiProbe
import kotlinx.coroutines.delay
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * The phone panel, organised as screens so the rider gets things done with the
 * bike gloves on:
 *
 * - **Main**: connect / disconnect the bike, then the daily tiles in order —
 *   map, routes & tracks, bike connection, Android Auto, maintenance, settings.
 *   The next-turn strip stays here, where the rider glances at the phone.
 * - **Rutas y tracks**: la carta (lista de paradas, invertir, navegar / parar,
 *   simular, GPX), altitud y tiempo en ruta, búsqueda con voz, rutas guardadas
 *   y favoritos — una sola pantalla para todo lo de rutas y tracks.
 * - **Conexión con la moto**: WiFi hotspot, BLE bonding, MAC/SSID, mirroring
 *   start/stop, night/auto switches, bike telemetry.
 * - **Ajustes**: organised as the info panel, with the same card sections as every
 *   other screen, in three blocks read top to bottom: the **state** (the link status card first —
 *   BLE, control, video, heartbeat, mirror, service, IP, TFT window —, then the bike telemetry, the
 *   radar census and its refresh, the dataset belonging to the menu and not to the layers panel of
 *   the map, whose switchboard is the map itself, and every permission with its grant button), then
 *   the **rules** (route type, legal paths, the telemetry card, the POI of the left line, panel
 *   transparency and the mirror fit), and **at the end** the log tools and the
 *   attributions, which are read to diagnose a ride, not to guide it. Every card writes the line of
 *   its state and nothing else: the rider reads rows with gloves, so the explanations of a door live
 *   in the code and in `docs/`, not on the card.
 *
 * Every screen uses the same primitives: `TopBar` with the back button, `Section`
 * (the card with the title and the rows inside) and `Tile` for the entries, so the
 * panels read the same with the gloves on.
 *
 * Everything is state-driven (StateFlow) so the UI always shows the real link
 * state while the service mirrors to the TFT.
 *
 * The screen is **not one file** (AGENTS.md, hard rule 9): each level above is written in its own
 * file (`PhoneUiMain.kt`, `PhoneUiSearch.kt`, `PhoneUiTracks.kt`, `PhoneUiConnection.kt`,
 * `PhoneUiSettings.kt` + `PhoneUiSettingsRoutes.kt`), the shared shapes live in
 * `PhoneUiWidgets.kt`, the form and the doors in `PhoneUiForm.kt`, and **this** file only owns the
 * form, the debounced search, the auto-fill, the escape door and the pick of the file to draw — so
 * a rider rule is in one file, and the 1900-line file where six rules shared one page is gone.
 */

@Composable
fun PhoneUi(
    savedMac: String,
    savedSsid: String,
    onLocateWifi: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
    /** La pulsación «Conectar» armada aterrizó dentro del hotspot y arranca el servicio TFT. */
    onJoinLanded: (String) -> Unit,
    onConnectBike: (String, String) -> Unit,
    onScanBle: () -> Unit,
    onUseBondedMac: (String) -> Unit,
    onRequestOverlay: () -> Unit,
    onShareLog: () -> Unit,
    onClearLog: () -> Unit,
    onSearch: (String, (List<Prediction>) -> Unit) -> Unit,
    onAddToRoute: (Prediction) -> Unit,
    onRemoveFromRoute: (Prediction) -> Unit,
    onMoveWp: (Prediction, Int) -> Unit,
    onAddGpsStop: () -> Unit,
    onCloseLoop: () -> Unit,
    onClearRoute: () -> Unit,
    onInvertRoute: () -> Unit,
    onStartNav: (Boolean, Float) -> Unit,
    /** El `Calcular ruta` del final de «La ruta»: la misma tanda de rutas que el `Calcular` de la
     *  carta del mapa (`RouteOps.calcVariants`). No abre el mapa: las filas llegan a «Rutas
     *  calculadas» y se eligen ahí (`onPickRoute`). */
    onCalcRoute: () -> Unit,
    /** Tocar una fila de «Rutas calculadas»: la misma puerta que la carta (`RouteOps.pickRow`). */
    onPickRoute: (Int) -> Unit,
    onStopNav: () -> Unit,
    onAcceptTerms: () -> Unit,
    onStartMirror: (String, String) -> Unit,
    onCapturePhone: (String, String) -> Unit,
    onUseAppPanel: () -> Unit,
    onStopMirror: () -> Unit,
    onToggleNight: () -> Unit,
    onToggleAuto: () -> Unit,
    onToggleAutoConnect: () -> Unit,
    onExportGpx: () -> Unit,
    onImportRoute: () -> Unit,
    /** **Añadir gasolinera en ruta** (Todo T1.3): la puerta de «Rutas y tracks», divorciada de
     *  `MainActivity` (norma dura 9): vive en `MainActivityRouteDoors.kt`. */
    onAddFuelStop: () -> Unit,
    // Puertas de la biblioteca de rutas y favoritos (Todo T1.2, su pantalla PhoneUiLibrary):
    // guardar la carta, cargar una entrada, borrarla, renombrarla, exportar su GPX y el ★ de
    // los resultados. Sólo de teléfono: el menú nunca se espeja.
    onSaveRoute: (String) -> Boolean,
    onLoadRoute: (String) -> Unit,
    onDeleteRoute: (String) -> Unit,
    onRenameRoute: (String, String) -> Unit,
    onExportEntryGpx: (String) -> Unit,
    onToggleFavorite: (Prediction) -> Unit,
    onUseFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    // Puertas de las tracks del mapa (Todo Fase D, D5, su pantalla PhoneUiRoutesTracks): importar
    // un GPX como track, esconderla, invertirla, ciclar su estilo y borrarla. Sólo de teléfono.
    onImportTrackUri: (Uri) -> Unit,
    onImportRoadbookUri: (Uri) -> Unit,
    onClearRoadbook: () -> Unit,
    onShiftRoadbookRow: (Int) -> Unit,
    onPdfShift: (Int) -> Unit,
    onGenerateRoadbook: () -> Unit,
    onToggleTrackVisible: (String, Boolean) -> Unit,
    onToggleTrackInverted: (String, Boolean) -> Unit,
    onCycleTrackStyle: (String, MapTrackStore.StyleAxis) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onFollowTrack: (String) -> Unit,
    onSimulate: (Boolean, Float) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onShowMap: () -> Unit,
    onVoiceSearch: () -> Unit,
    /** `Actualizar censo` of the Ajustes form: the Overpass refresh of the radar census,
     *  forced. The census ships in the APK and refreshes itself once a day on launch, so
     *  the door is for the rider who wants today's answer now (it runs in background, and
     *  the line under the button says what the dataset holds). */
    onUpdateCensus: () -> Unit,
    /** El bloque **Tipo de ruta** de la forma Ajustes: la opción elegida (excluyente), aplicada a
     *  las `RoutingOptions` del SDK (see [RouteType]). El mapa recolecta el Flow y recompute la
     *  ruta guiada, así que la elección se aplica en el primer segundo de la ruta siguiente. */
    onRouteType: (RouteType) -> Unit,
    /** El interruptor `Alternativas` del SDK (`SHOW_ALL`), que sale de los paneles y de la carta de
     *  ruta y vive en el mismo bloque: pinta las líneas grises del mapa, así que no es una de las
     *  cuatro opciones excluyentes. */
    onShowAlt: (Boolean) -> Unit,
    /** El interruptor **Rutas solo por caminos legales** de Ajustes: es la familia de rutas
     *  ([RouteFamily]), no una guía aparte. Off = el SDK de Google (la red asfaltada), on = el router
     *  OSM, el único motor que mete un `track` y un camino legal en la carretera. Con la fila on, las
     *  4 opciones de `Tipo de ruta` están desactivadas: son mandos del SDK, y el servidor público
     *  ignora las esclusas, así que `onRouteType` lo dice en el log y no escribe la preferencia. */
    onLegalPaths: (Boolean) -> Unit,
    /** Las filas **POI en la línea de ruta** de Ajustes: el tick de una categoría
     *  ([RoadPois.CATS]) escribe `KoveRuntime.roadPoiCats`, el único Flow que manda la búsqueda del
     *  corredor y lo que la línea de la izquierda pinta ([RouteLine]). La clave es de teléfono
     *  (`ajustes/line-poi::<key>`): la forma Ajustes no se espeja, y `tools/ring-keys.ps1` no escanea
     *  `ui/PhoneUi.kt`, como `ajustes/route-type::…`. */
    onLinePoi: (String, Boolean) -> Unit,
    /** **El grupo Telemetría de Ajustes** (A35): una bandera por fila de la carta (`Bat`, `Aut`, `Comb`), y el
     *  único Flow `KoveState.telemetryFlags` que pintan las dos superficies. */
    onTelemetry: (String, Boolean) -> Unit,
    /** El slider **Transparencia de las cartas** de Ajustes: el alfa del panel que la mesa de
     *  diseño escribe en `KoveState.panelTransparency`, leído por el móvil (`kovePal`) y por la
     *  pantalla pintada de la moto (`kovePalInt`). */
    onPanelAlpha: (Int) -> Unit,
    /** **El encaje del espejo** (A36): las filas del modo de Ajustes. Viajan como
     *  viajan las puertas de la forma, y la mesa vive en `core/MirrorFrame.kt`. El **camino** (pintado /
     *  espejo) no es puerta de la forma: lo da la puerta de entrar en el mirroring. */
    onMirrorMode: (String) -> Unit,
    onMirrorMargins: (es.penlopjo.kovenav.core.MirrorFrame.Margins) -> Unit,
    onAndroidAutoMargins: (es.penlopjo.kovenav.core.MirrorFrame.Margins) -> Unit,
    onAndroidAutoStretch: (Boolean) -> Unit,
    onAndroidAutoDpi: (Int) -> Unit,
    /** **Android Auto** (Ajustes): la opción de la TFT. Off por defecto y sin prueba fisica en moto
     *  todavia (ver docs/android-auto.md). La forma Ajustes no se espeja, así que es solo de teléfono. */
    onAndroidAuto: (Boolean) -> Unit,
    onAndroidAutoStandalone: (Boolean) -> Unit,
    onInstallAutoIdentity: () -> Unit,
    onSelectAutoIdentity: () -> Unit,
    onPerms: (List<String>) -> Unit,
    onRequestBattery: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onToggleSos: () -> Unit,
    onToggleMessageSender: () -> Unit,
    onToggleCurveAlert: () -> Unit,
    onToggleSpeedAlert: () -> Unit,
    onToggleTrackGuard: () -> Unit,
    onToggleAemetAlerts: () -> Unit,
    onPickSosContact: () -> Unit,
    onTestSos: () -> Unit,
    /** The arrow atrás at the root of the menu, after the ladder has closed every level: the menu
     *  minimises to the launcher with the activity alive (see `MainActivity.onBack`), so the app is
     *  not turned off and the mirror keeps painting (see the escape door registered below). */
    onBack: () -> Unit,
) {
    // The doors of the menu, in one object: the five screens of the menu take the doors they
    // draw, not a 40-parameter signature each (see [PhoneUiActions]).
    val act = PhoneUiActions(
        onLocateWifi = onLocateWifi,
        onOpenWifiSettings = onOpenWifiSettings,
        onUseNetwork = onUseNetwork,
        onJoinNetwork = onJoinNetwork,
        onJoinLanded = onJoinLanded,
        onConnectBike = onConnectBike,
        onScanBle = onScanBle,
        onUseBondedMac = onUseBondedMac,
        onRequestOverlay = onRequestOverlay,
        onShareLog = onShareLog,
        onClearLog = onClearLog,
        onSearch = onSearch,
        onAddToRoute = onAddToRoute,
        onRemoveFromRoute = onRemoveFromRoute,
        onMoveWp = onMoveWp,
        onAddGpsStop = onAddGpsStop,
        onCloseLoop = onCloseLoop,
        onClearRoute = onClearRoute,
        onInvertRoute = onInvertRoute,
        onStartNav = onStartNav,
        onCalcRoute = onCalcRoute,
        onPickRoute = onPickRoute,
        onStopNav = onStopNav,
        onAcceptTerms = onAcceptTerms,
        onStartMirror = onStartMirror,
        onCapturePhone = onCapturePhone,
        onUseAppPanel = onUseAppPanel,
        onStopMirror = onStopMirror,
        onToggleNight = onToggleNight,
        onToggleAuto = onToggleAuto,
        onToggleAutoConnect = onToggleAutoConnect,
        onToggleSos = onToggleSos,
        onToggleMessageSender = onToggleMessageSender,
        onToggleCurveAlert = onToggleCurveAlert,
        onToggleSpeedAlert = onToggleSpeedAlert,
        onToggleTrackGuard = onToggleTrackGuard,
        onToggleAemetAlerts = onToggleAemetAlerts,
        onPickSosContact = onPickSosContact,
        onTestSos = onTestSos,
        onExportGpx = onExportGpx,
        onImportRoute = onImportRoute,
        onAddFuelStop = onAddFuelStop,
        onSaveRoute = onSaveRoute,
        onLoadRoute = onLoadRoute,
        onDeleteRoute = onDeleteRoute,
        onRenameRoute = onRenameRoute,
        onExportEntryGpx = onExportEntryGpx,
        onToggleFavorite = onToggleFavorite,
        onUseFavorite = onUseFavorite,
        onRemoveFavorite = onRemoveFavorite,
        onImportTrackUri = onImportTrackUri,
        onImportRoadbookUri = onImportRoadbookUri,
        onClearRoadbook = onClearRoadbook,
        onShiftRoadbookRow = onShiftRoadbookRow,
        onPdfShift = onPdfShift,
        onGenerateRoadbook = onGenerateRoadbook,
        onToggleTrackVisible = onToggleTrackVisible,
        onToggleTrackInverted = onToggleTrackInverted,
        onCycleTrackStyle = onCycleTrackStyle,
        onRemoveTrack = onRemoveTrack,
        onFollowTrack = onFollowTrack,
        onSimulate = onSimulate,
        onOpenAccessibility = onOpenAccessibility,
        onOpenNotificationAccess = onOpenNotificationAccess,
        onShowMap = onShowMap,
        onVoiceSearch = onVoiceSearch,
        onUpdateCensus = onUpdateCensus,
        onRouteType = onRouteType,
        onShowAlt = onShowAlt,
        onLegalPaths = onLegalPaths,
        onLinePoi = onLinePoi,
        onTelemetry = onTelemetry,
        onPanelAlpha = onPanelAlpha,
        onMirrorMode = onMirrorMode,
        onMirrorMargins = onMirrorMargins,
        onAndroidAutoMargins = onAndroidAutoMargins,
        onAndroidAutoStretch = onAndroidAutoStretch,
        onAndroidAutoDpi = onAndroidAutoDpi,
        onAndroidAuto = onAndroidAuto,
        onAndroidAutoStandalone = onAndroidAutoStandalone,
        onInstallAutoIdentity = onInstallAutoIdentity,
        onSelectAutoIdentity = onSelectAutoIdentity,
        onPerms = onPerms,
        onRequestBattery = onRequestBattery,
        onOpenAppSettings = onOpenAppSettings,
        onBack = onBack,
    )
    // The form is owned **here**, so the word typed, the predictions, the MAC/SSID written, the
    // simulation and the expanded log survive a screen change: leaving any screen
    // and coming back keeps the form on screen.
    val form = remember(savedMac, savedSsid) { PhoneUiForm(savedMac, savedSsid) }
    var screen by form.screen
    var mac by form.mac
    var ssid by form.ssid
    var query by form.query
    var predictions by form.predictions
    var showAll by form.showAll


    /**
     * The ladder of the menu, **one door, two keys**: `● doble` on the remote and the Android arrow
     * atrás (see the `BackHandler` of `RemoteUiScreen`, which runs the same ladder through
     * [RemoteUiFocus.escape]). The menu owns its own levels, so it registers the door with them: the
     * expanded log closes, a sub-screen goes back to `Main`, and at the root the door is the arrow of
     * the system, so the menu goes to the launcher. Going back is **not** stopping the ride, and it is
     * **not** turning the app off: at the root the menu minimises with the activity alive, the
     * mirroring service keeps running with the phone in the pocket, and the panel takes the ring when
     * the screen sleeps (see `mirror/TftRemoteUi.kt`).
     */
    val menuEscape: () -> Boolean = {
        when {
            showAll -> {
                showAll = false
                KoveLog.add("mando", "escape: el log pasa de Ver todo a Ver menos")
                true
            }
            screen != PhoneUiScreen.Main -> {
                val from = screen
                screen = PhoneUiScreen.Main
                KoveLog.add("mando", "escape: la pantalla '$from' vuelve a la raíz del menú")
                true
            }
            else -> {
                KoveLog.add("mando", "escape: el menú se va al launcher (el espejo sigue vivo, la app no se apaga)")
                onBack()
                true
            }
        }
    }
    DisposableEffect(Unit) {
        RemoteUiFocus.registerEscape("main", menuEscape)
        onDispose { RemoteUiFocus.unregisterEscape("main") }
    }

    val ble by KoveState.bleConnected.collectAsState()
    val control by KoveState.controlConnected.collectAsState()
    val video by KoveState.videoConnected.collectAsState()
    val videoEverConnected by KoveState.videoEverConnected.collectAsState()
    val heartbeat by KoveState.heartbeatConnected.collectAsState()
    val mirroring by KoveState.mirroring.collectAsState()
    val running by KoveState.serviceRunning.collectAsState()
    val navRunning by KoveState.navRunning.collectAsState()
    val ip by KoveState.wifiIp.collectAsState()
    val gateway by KoveState.gateway.collectAsState()
    val bytes by KoveState.bytesSent.collectAsState()
    val frames by KoveState.frames.collectAsState()
    val tftWindow by KoveState.tftWindow.collectAsState()
    val tftDisplay by KoveState.tftDisplayId.collectAsState()
    val night by KoveState.nightMode.collectAsState()
    val auto by KoveState.autoMirror.collectAsState()
    val autoConnect by KoveState.autoConnect.collectAsState()
    val bike by KoveState.bike.collectAsState()
    val handlebar by KoveState.handlebarKey.collectAsState()
    val acc by KoveState.accessibilityGranted.collectAsState()
    val qxs by KoveState.qxsKeys.collectAsState()
    val nacc by KoveState.notificationAccessGranted.collectAsState()
    val media by KoveState.mediaTitle.collectAsState()
    val call by KoveState.incomingCall.collectAsState()
    val androidAutoStandalone by KoveState.androidAutoStandalone.collectAsState()
    val tbt by KoveState.tbt.collectAsState()
    val stepsKeys by KoveState.stepsKeys.collectAsState()
    val navStatus by KoveState.navStatus.collectAsState()
    val route by KoveRuntime.route.collectAsState()
    val log by KoveLog.lines.collectAsState()
    val wifiNetworks by WifiProbe.networks.collectAsState()
    val wifiStatus by WifiProbe.status.collectAsState()
    val wifiScanning by WifiProbe.scanning.collectAsState()
    val wifiOn by WifiProbe.wifiOn.collectAsState()
    /** La red de la moto **guardada en el móvil**: la SSID que el teléfono tiene registrada, y la
     *  que, por tanto, no necesita la pantalla de elegir red. Se lee de la Flow de `WifiProbe`, no
     *  de un `remember`, para que la respuesta sea la misma tras matar el proceso. */
    val savedWifi by WifiProbe.savedSsid.collectAsState()
    val bleDevices by BleBonds.bonded.collectAsState()
    val bleStatus by BleBonds.status.collectAsState()
    val overlayGranted by KoveState.overlayGranted.collectAsState()
    val permsLoc by KoveState.permsLoc.collectAsState()
    val permsBgLoc by KoveState.permsBgLoc.collectAsState()
    val permsBle by KoveState.permsBle.collectAsState()
    val permsNotif by KoveState.permsNotif.collectAsState()
    val batteryUnrestricted by KoveState.batteryUnrestricted.collectAsState()
    // The radar dataset: the count and the age of the census, read by the Ajustes form.
    val census by RadarStore.census.collectAsState()

    // Debounced autocomplete.
    LaunchedEffect(query) {
        if (query.isBlank()) {
            predictions = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        onSearch(query) { predictions = it }
    }

    // Auto-fill: once the phone is on the bike's hotspot, or the Kove TBox is
    // paired, the fields write themselves — no typing MACs or SSIDs by hand.
    LaunchedEffect(wifiNetworks) {
        val bike = wifiNetworks.firstOrNull { it.bikeHotspot }
        if (bike != null && bike.connected && ssid != bike.ssid) {
            ssid = bike.ssid
            onUseNetwork(bike.ssid)
        }
    }
    // **La pulsación armada aterrizó dentro del hotspot**: el rider pulsó una sola vez
    // «Conectar moto» con la red guardada, y el mirroring tiene que arrancar sin una segunda
    // pulsación. La ventana de capturar pantalla solo la puede lanzar la activity, así que el
    // aterrizaje (`WifiProbe.joinLanded`) se contesta aquí, en la puerta de la activity.
    val joinLanded by WifiProbe.joinLanded.collectAsState()
    LaunchedEffect(joinLanded) {
        val s = joinLanded
        if (s != null) onJoinLanded(s)
    }
    LaunchedEffect(bleDevices) {
        val kove = bleDevices.firstOrNull { it.isKove }
        if (kove != null && mac.isEmpty()) {
            mac = kove.mac
            onUseBondedMac(kove.mac)
        }
    }

    // «Conectar moto» in the main card uses what the app already knows, in this
    // order: the pair saved in prefs (`ble_mac` / `hotspot_ssid`), the Kove TBox in
    // the BLE bonds, the bike hotspot the phone is joined to. The rider presses one
    // button; no typing, no trip to the Conexión screen.
    val koveBond = bleDevices.firstOrNull { it.isKove }
    val joinedBike = wifiNetworks.firstOrNull { it.connected && it.bikeHotspot }
    val connectMac = mac.ifEmpty { koveBond?.mac.orEmpty() }
    val connectSsid = ssid.ifEmpty { joinedBike?.ssid.orEmpty() }

    // Dictated phrase from the voice launcher: it lands in the search box and the
    // screen jumps to it (one-shot Flow, cleared here so it does not re-fire).
    val voice by KoveState.voiceSearch.collectAsState()
    LaunchedEffect(voice) {
        val v = voice
        if (v != null) {
            query = v
            KoveState.voiceSearch.value = null
            // La búsqueda es una sección de «Rutas y tracks» (decisión del rider
            // 2026-12-26): la frase dictada aterriza en su campo y la pantalla salta ahí.
            screen = PhoneUiScreen.Routes
        }
    }

    // Edge-to-edge is forced with `targetSdk 37`: the panel is drawn full-screen,
    // behind the status bar (the notifications zone) and behind the system buttons.
    // The insets padding goes **before** the scroll, so the viewport itself sits in
    // the safe area and the rows scroll under neither bar; the 16 dp margin is the
    // rider's margin, not the clearance of the bars.
    //
    // The root is a **scroll section** (`menu`), not a bare `verticalScroll`: a
    // `verticalScroll` composes **every** child of the screen, so the six tiles of the main
    // screen, the buttons of Conexión and the log lines below the fold had bounds, and the
    // bounds below the fold were registered: `●` pressed a tile the rider could not see, and ▲▼
    // measured a jump to a point off the screen (P2 de `TODO-mando-ui.md`, la misma regla que la
    // tarjeta de capas: la sección publica su rect visible, y un control cortado por él no entra
    // en el anillo). ▲▼ en el borde de la pantalla desplazan el menú una fila.
    val menuScroll = rememberScrollState()
    // The menu is **one** screen of the same app: the sections, the chips and the tiles take the
    // palette of the map's night flag through this provider, so Ajustes and the map do not drift
    // into two different palettes on the same phone.
    CompositionLocalProvider(LocalKoveNight provides night) {
        RemoteUiScrollColumn(
        RemoteUiKeys.SECTION_MENU,
        "menú del móvil",
        menuScroll,
        // One row of the rider's buttons: the step ▲▼ lands per press, the same step the layers
        // panel uses, so the rhythm is the same on the two sections of the phone.
        with(LocalDensity.current) { 44.dp.toPx().toInt() },
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(KoveSpace.PAD.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        when (screen) {
            // One file per screen (AGENTS.md, hard rule 9). The screen files draw the doors, the
            // ring keys and the rule comments exactly as `PhoneUi` drew them; this file only
            // picks the file, owns the form and the escape door.
            PhoneUiScreen.Main -> PhoneUiMainScreen(
                form, act,
                running = running, savedWifi = savedWifi, joinedBike = joinedBike,
                connectMac = connectMac, connectSsid = connectSsid,
                route = route, navRunning = navRunning, navStatus = navStatus, tbt = tbt,
            )
            PhoneUiScreen.Routes -> PhoneUiRoutesScreen(
                form, act,
                route = route, navRunning = navRunning, navStatus = navStatus, tbt = tbt,
                stepsKeys = stepsKeys, night = night,
            )
            PhoneUiScreen.Maintenance -> PhoneUiMaintenanceScreen(form)
            PhoneUiScreen.Connection -> PhoneUiConnectionScreen(
                form, act,
                wifiNetworks = wifiNetworks, wifiStatus = wifiStatus, wifiScanning = wifiScanning,
                wifiOn = wifiOn, savedWifi = savedWifi,
                bleDevices = bleDevices, bleStatus = bleStatus,
                running = running, night = night, auto = auto, autoConnect = autoConnect,
            )
            PhoneUiScreen.AndroidAuto -> PhoneUiAndroidAutoScreen(
                form, act,
                androidAutoStandalone = androidAutoStandalone,
            )
            PhoneUiScreen.Log -> PhoneUiLogScreen(form, act, log = log)
            PhoneUiScreen.Settings -> {
                // Las mitades de la forma, en el orden en que el rider la lee: el estado
                // (enlace, moto, radares, permisos), las reglas (tipo de ruta, caminos legales,
                // telemetría, POI de la línea, transparencia, encaje), los **mapas
                // offline** (qué zona descargar para ver el mapa sin cobertura), y **el final**
                // (atribuciones), que se abre para leer la licencia, no para guiar.
                PhoneUiSettingsScreen(
                    form, act,
                    night = night,
                    ble = ble, control = control, video = video, heartbeat = heartbeat,
                    videoEverConnected = videoEverConnected,
                    mirroring = mirroring, running = running, ip = ip, gateway = gateway,
                    bytes = bytes, frames = frames, tftWindow = tftWindow, tftDisplay = tftDisplay,
                    bike = bike, media = media, call = call, handlebar = handlebar,
                    acc = acc, qxs = qxs, nacc = nacc,
                    permsLoc = permsLoc, permsBgLoc = permsBgLoc, permsBle = permsBle, permsNotif = permsNotif,
                    overlayGranted = overlayGranted, batteryUnrestricted = batteryUnrestricted, census = census,
                )
                PhoneUiSettingsRoutesScreen(form, act, night = night)
                PhoneUiSettingsOfflineMapsSection()
                PhoneUiSettingsTail(form, act)
            }
        }
    }
    }
}
