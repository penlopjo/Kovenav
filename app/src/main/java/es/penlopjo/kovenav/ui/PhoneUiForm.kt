package es.penlopjo.kovenav.ui
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.RouteType

/**
 * The levels of the phone menu. Each level is **one file** (see AGENTS.md, hard rule 9): `PhoneUiMain`,
 * `PhoneUiRoutes` (with `PhoneUiRoutesSearch` and `PhoneUiRoutesLibrary`),
 * `PhoneUiConnection`, `PhoneUiAndroidAuto`, `PhoneUiLog`, `PhoneUiSettings`, and `PhoneUi`
 * only picks the file to draw, so a rider rule is readable in one file and greppable by its screen.
 */
internal enum class PhoneUiScreen { Main, Routes, Maintenance, Connection, AndroidAuto, Log, Settings }

/**
 * The local form of the menu: the text being typed, the predictions the debounced autocomplete
 * answered, the MAC/SSID the rider wrote, the simulate switch and its speed, the expanded log, and
 * the level of the screen. They are `MutableState` (not `remember { mutableStateOf() }` in the
 * composable that reads them) so the form **survives a screen change**: leaving a screen and
 * coming back keeps the word typed and the results on screen, and `PhoneUi` owns the only copy, so
 * no screen can drift into a state the ring does not know; the two surfaces of the phone never
 * keep two forms.
 */
internal class PhoneUiForm(savedMac: String, savedSsid: String) {
    val screen = mutableStateOf(PhoneUiScreen.Main)
    val mac = mutableStateOf(savedMac)
    val ssid = mutableStateOf(savedSsid)
    val query = mutableStateOf("")
    /** La teja «Favoritos» de la fila de chips abierta: la lista de lugares guardados se pinta
     *  en la búsqueda (pedida del rider 2026-12-26, «al igual que gasolineras»). */
    val favsOpen = mutableStateOf(false)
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
    val onMoveWp: (Prediction, Int) -> Unit,
    val onAddGpsStop: () -> Unit,
    val onCloseLoop: () -> Unit,
    val onClearRoute: () -> Unit,
    val onInvertRoute: () -> Unit,
    val onStartNav: (Boolean, Float) -> Unit,
    /** El `Calcular ruta` del final de «La ruta»: la tanda de rutas de la carta del mapa. */
    val onCalcRoute: () -> Unit,
    /** Tocar una fila de «Rutas calculadas»: la misma puerta que la carta (`RouteOps.pickRow`). */
    val onPickRoute: (Int) -> Unit,
    val onStopNav: () -> Unit,
    val onAcceptTerms: () -> Unit,
    val onStartMirror: (String, String) -> Unit,
    val onCapturePhone: (String, String) -> Unit,
    val onUseAppPanel: () -> Unit,
    val onStopMirror: () -> Unit,
    val onToggleNight: () -> Unit,
    val onToggleAuto: () -> Unit,
    val onToggleAutoConnect: () -> Unit,
    val onToggleSos: () -> Unit,
    val onToggleMessageSender: () -> Unit,
    val onToggleCurveAlert: () -> Unit,
    val onToggleSpeedAlert: () -> Unit,
    val onToggleTrackGuard: () -> Unit,
    val onToggleAemetAlerts: () -> Unit,
    val onPickSosContact: () -> Unit,
    val onTestSos: () -> Unit,
    val onExportGpx: () -> Unit,
    val onImportRoute: () -> Unit,
    /** **Añadir gasolinera en ruta** (Todo T1.3): busca con `PlacesSearch.nearby` alrededor del km
     *  `actual + 0,6 × autonomía`, filtra por distancia a la ruta e inserta con
     *  `RouteOps.insertStopInRoute`. Las llamadas a Places se facturan: la puerta cachea por celda
     *  y no repite sola. Sólo de teléfono (el menú no se espeja). */
    val onAddFuelStop: () -> Unit,
    /** **Biblioteca de rutas** (Todo T1.2, su pantalla `PhoneUiLibrary`): guardar la carta con
     *  un nombre, cargar una entrada guardada (sustituye la carta por `RouteOps.replaceRoute`),
     *  borrar una entrada, renombrarla y exportar su GPX. El menú nunca se espeja, así que son
     *  puertas sólo de teléfono. */
    val onSaveRoute: (String) -> Boolean,
    val onLoadRoute: (String) -> Unit,
    val onDeleteRoute: (String) -> Unit,
    val onRenameRoute: (String, String) -> Unit,
    val onExportEntryGpx: (String) -> Unit,
    /** El `★` de la fila de un resultado: lo guarda o lo quita de favoritos (la fila pinta el
     *  `★` encendido o apagado leyendo [RouteLibraryStore.data], no el valor de esta puerta). */
    val onToggleFavorite: (Prediction) -> Unit,
    /** La fila de un favorito: pulsar el nombre lo añade a la carta (la misma puerta que el
     *  `Añadir` de un resultado, con sus coordenadas registradas), y su `✕` lo quita. */
    val onUseFavorite: (String) -> Unit,
    val onRemoveFavorite: (String) -> Unit,
    /** **Tracks del mapa** (Todo Fase D, D5, su pantalla `PhoneUiRoutesTracks`): importar un
     *  fichero GPX como track, esconderla/mostrarla, invertirla, ciclar su estilo y borrarla. El
     *  menú nunca se espeja, así que son puertas sólo de teléfono. La track no escribe la carta
     *  (norma dura 6: las rutas se escriben por `RouteOps`). */
    val onImportTrackUri: (Uri) -> Unit,
    /** **Roadbook (rally)** (Todo T4.2, su pantalla `PhoneUiRoadbook`): cargar y vaciar la tira
     *  OpenRally. Puertas sólo de teléfono: la TFT pinta la tira pero no la gestiona. */
    val onImportRoadbookUri: (Uri) -> Unit,
    val onClearRoadbook: () -> Unit,
    /** Los `▲`/`▼` de la tira: corrección manual de la fila leída respecto al GPS. */
    val onShiftRoadbookRow: (Int) -> Unit,
    /** Los `▲`/`▼` de la tira en PDF (Todo T4.2, lote 5): desplaza la ventana en puntos de
     *  página; la puerta dice su línea de log. */
    val onPdfShift: (Int) -> Unit,
    /** `Generar ruta` (Todo T4.2, lote 3): el roadbook sale de la geometría de la ruta activa. */
    val onGenerateRoadbook: () -> Unit,
    val onToggleTrackVisible: (String, Boolean) -> Unit,
    val onToggleTrackInverted: (String, Boolean) -> Unit,
    val onCycleTrackStyle: (String, MapTrackStore.StyleAxis) -> Unit,
    val onRemoveTrack: (String) -> Unit,
    val onFollowTrack: (String) -> Unit,
    val onSimulate: (Boolean, Float) -> Unit,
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
    val onPanelAlpha: (Int) -> Unit,
    /** **El encaje del espejo** (A36): el modo de meter la pantalla del teléfono en la TFT
     *  (`encaja` / `estira`, [MirrorFrame]). La mesa la consume el productor de textura del espejo.
     *  El **camino** (pintado / espejo) no es una fila de Ajustes: el camino lo da la puerta de entrar
     *  (`Iniciar mirroring` con la pantalla encendida, y el pintado cuando la pantalla duerne). */
    val onMirrorMode: (String) -> Unit,
    /** **Android Auto** (su carta, `PhoneUiAndroidAuto`): toggle de la opción que pinta Android Auto en
     *  la TFT. Es solo de teléfono (esta carta no se espeja); el anillo nunca lo ve. */
    val onAndroidAuto: (Boolean) -> Unit,
    /** **La opción autónoma** (su carta): la sesión propia de KoveNav al servidor de unidad
     *  principal (5277). Solo de teléfono (esta carta no se espeja); el anillo nunca lo ve. */
    val onAndroidAutoStandalone: (Boolean) -> Unit,
    val onInstallAutoIdentity: () -> Unit,
    val onSelectAutoIdentity: () -> Unit,
    val onMirrorMargins: (es.penlopjo.kovenav.core.MirrorFrame.Margins) -> Unit,
    /** Sliders de encaje de la carta Android Auto: sus márgenes en la TFT, independientes
     *  de los del espejo del teléfono. */
    val onAndroidAutoMargins: (es.penlopjo.kovenav.core.MirrorFrame.Margins) -> Unit,
    /** Interruptor «Estirar en horizontal» de la carta Android Auto: estira el vídeo a lo
     *  ancho de la franja (sin franjas laterales) o lo encaja proporcional. Sólo de teléfono. */
    val onAndroidAutoStretch: (Boolean) -> Unit,
    /** Chips de **densidad de Android Auto** (160/240/320/480 dpi): la densidad que se anuncia
     *  a la unidad principal, que surte efecto **al conectar** (las capacidades se anuncian al
     *  dialar). Sólo de teléfono. */
    val onAndroidAutoDpi: (Int) -> Unit,
    val onPerms: (List<String>) -> Unit,
    val onRequestBattery: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onBack: () -> Unit,
)
