package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import es.penlopjo.kovenav.core.RouteType

/**
 * The levels of the phone menu. Each level is **one file** (see AGENTS.md, hard rule 9): `PhoneUiMain`,
 * `PhoneUiSearch`, `PhoneUiTracks`, `PhoneUiConnection`, `PhoneUiSettings`, and `PhoneUi` only picks the
 * file to draw, so a rider rule is readable in one file and greppable by its screen.
 */
internal enum class PhoneUiScreen { Main, Search, Tracks, Connection, Settings }

/**
 * The local form of the menu: the text being typed, the predictions the debounced autocomplete
 * answered, the MAC/SSID the rider wrote, the simulate switch and its speed, the expanded log, and
 * the level of the screen. They are `MutableState` (not `remember { mutableStateOf() }` in the
 * composable that reads them) so the form **survives a screen change**: leaving `Buscar destino`
 * to open `Gestión de tracks` and coming back keeps the word typed and the results on screen, and
 * `PhoneUi` owns the only copy, so the two surfaces of the phone never keep two forms.
 */
internal class PhoneUiForm(savedMac: String, savedSsid: String) {
    val screen = mutableStateOf(PhoneUiScreen.Main)
    val mac = mutableStateOf(savedMac)
    val ssid = mutableStateOf(savedSsid)
    val query = mutableStateOf("")
    val predictions = mutableStateOf<List<Prediction>>(emptyList())
    val simulate = mutableStateOf(false)
    val speed = mutableStateOf(60f)
    val showAll = mutableStateOf(false)
}

/**
 * The doors of the menu: every rider action the phone performs, given by the Activity (only an
 * Activity can open a permission, the WiFi settings, the voice recognizer, the share sheet, the map
 * preview) or by the services (search, route, navigation, mirroring). It is **one** object so the
 * five screens of the menu do not each carry a 40-parameter signature, and a screen takes the doors
 * it draws, nothing more.
 *
 * Every door keeps the words the rider reads (the label of `remoteUiTarget`) and the log line of the
 * door; the split moves the code **with** its comment, so the rule that chose the key travels.
 */
internal data class PhoneUiActions(
    val onLocateWifi: () -> Unit,
    val onOpenWifiSettings: () -> Unit,
    val onUseNetwork: (String) -> Unit,
    val onJoinNetwork: (String) -> Unit,
    val onJoinLanded: (String) -> Unit,
    val onConnectBike: (String, String) -> Unit,
    val onScanBle: () -> Unit,
    val onUseBondedMac: (String) -> Unit,
    val onRequestOverlay: () -> Unit,
    val onShareLog: () -> Unit,
    val onClearLog: () -> Unit,
    val onSearch: (String, (List<Prediction>) -> Unit) -> Unit,
    val onAddToRoute: (Prediction) -> Unit,
    val onRemoveFromRoute: (Prediction) -> Unit,
    val onClearRoute: () -> Unit,
    val onMoveUp: (Prediction) -> Unit,
    val onMoveDown: (Prediction) -> Unit,
    val onInvertRoute: () -> Unit,
    val onStartNav: (Boolean, Float) -> Unit,
    val onStopNav: () -> Unit,
    val onAcceptTerms: () -> Unit,
    val onStartMirror: (String, String) -> Unit,
    val onStopMirror: () -> Unit,
    val onToggleNight: () -> Unit,
    val onToggleAuto: () -> Unit,
    val onExportGpx: () -> Unit,
    val onImportRoute: () -> Unit,
    val onOpenAccessibility: () -> Unit,
    val onOpenNotificationAccess: () -> Unit,
    val onShowMap: () -> Unit,
    val onVoiceSearch: () -> Unit,
    val onUpdateCensus: () -> Unit,
    val onRouteType: (RouteType) -> Unit,
    val onShowAlt: (Boolean) -> Unit,
    val onLegalPaths: (Boolean) -> Unit,
    val onLinePoi: (String, Boolean) -> Unit,
    val onTelemetry: (String, Boolean) -> Unit,
    val onTftPreview: (Boolean) -> Unit,
    val onPanelAlpha: (Int) -> Unit,
    /** **El camino de la TFT** (A36, la petición del rider del 2026-11-28): la fila `Pintado` / `Espejo` de
     *  Ajustes escribe `KoveState.tftPath` y su clave de prefs. El servicio lee el Flow y cambia el
     *  **productor** de la superficie del encoder; el códec no se para, porque stop() + configure() cierra el
     *  socket de vídeo de la Kove (la lluvia de parpadeos del bolsillo, `frames=0`). */
    val onTftPath: (String) -> Unit,
    /** El modo de encajar el teléfono en la TFT (`recorta` / `encaja` / `estira`, [MirrorFrame]). */
    val onMirrorMode: (String) -> Unit,
    /** Los dos sliders del pad de recorte, en mm de la pantalla del teléfono: `top` = la banda de arriba. */
    val onMirrorPad: (top: Boolean, mm: Float) -> Unit,
    val onPerms: (List<String>) -> Unit,
    val onBack: () -> Unit,
)
