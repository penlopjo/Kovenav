package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.wifi.WifiNetwork

/**
 * The **one source** of the keys of the QXS-001 focus ring (see [RemoteUiFocus]).
 *
 * The ring is a key, not a pixel position, and a key is shared by two screens: the phone
 * paints its border on the chip with this key (`ui/RemoteUiCompose.kt`) and the Kove panel
 * paints its border on its own chip of the **same** key (`mirror/TftPanelOverlay.kt`), so the
 * ring the rider sees on the phone is the ring the rider sees on the bike screen. That makes
 * the key a **contract between two files that never compile against each other**: when the
 * panel registered `Seguir` with its label, the phone's `card-start` was the ringed key,
 * and the ring never appeared on the bike screen for the most important button on the card
 * (measured in the field, and the reason this object exists).
 *
 * So every key is written **here**, and the two screens call it:
 *
 * - `const val` for a control that always exists (`card-start`, `pill`, `🗺`);
 * - a `fun` for a control whose key carries an id (`res::<placeId>`, `card/alt::<n>`),
 *   so the prefix cannot drift either — the builder is the same code on both screens;
 * - a `prefix` for a section drawn twice on the **same** screen (the route card and the layers
 *   panel both draw `Calcular` and the route rows, and `●` must press the one the rider is
 *   looking at, so the two copies are two keys).
 *
 * The labels are **not** here: a label is the word the log line prints
 * (`modo UI: foco en Gasolinera`) and the word the chip shows, and it is written once in the
 * layout. The key is the identity, the label is the name, and the two are separate on purpose
 * (`Radar (lista)` is the label of the key `CHIP_RADAR_LIST`, and the panel keeps the short
 * `Radar` word on the same key).
 *
 * Two families of keys are **not** listed here, and are equal by construction:
 *
 * - the quick chips of the paradas row (the pill opens it) and the POI categories: the two screens iterate the same data
 *   ([es.penlopjo.kovenav.ui.PlacesSearch.QUICK_CHIPS] /
 *   [es.penlopjo.kovenav.core.RoadPois.CATS]) and use the label as the key, so one list,
 *   one key. The `Radar` category is the exception: the phone's label is `Radar (lista)`, the
 *   panel's is `Radar` (the panel rows drop the chips that do not fit, so a longer word can
 *   make a category vanish), so its key is [CHIP_RADAR_LIST];
 * - the tiles of the button column: the glyph **is** the key (`🗺`, `🛣`, `+`), listed below as
 *   `TILE_*` so the panel's `tile(glyph, key, …)` cannot invent a second key for one glyph.
 *
 * `tools/ring-keys.ps1` reads the two source files, extracts every key they reference, and
 * fails when a registration site uses a literal, or when the panel references a key the phone
 * does not (the panel must be a **subset** of the phone: a key the phone does not draw has no
 * ring to paint on the phone, so the ring the rider reads on the bike is a lie).
 */
object RemoteUiKeys {

    // --------------------------------------------------------------- the pill row
    /**
     * The pill is a **door**, not a keyboard: `●` on it opens the quick chips, and **the finger tap
     * on the text bar opens them too** (the phone has touch). The pill is the **only** door of the
     * POI chips row: the `📍` tile went out of the button column, so one surface has one door
     * (`docs/map-ui.md`), and the door is the bar the rider is looking at.
     *
     * The door **opens**, it does not toggle: closing is the `✕` at the end of the chips row
     * ([CHIPS_CLOSE]) and `● doble` ([RemoteUiFocus] escape ladder), and a door that both opened and
     * closed made the tap that focused the keyboard close the row the rider was reading.
     *
     * The door exists **only with an empty card** ([SearchRules], the rider's rule of 2026-11-23): with
     * a route loaded the phone does not compose the pill, the panel puts it `GONE`, and its key is out of
     * the ring (`PanelRing.visibleInOverlay`), so the rider never presses a pill that is not on the screen.
     */
    const val PILL = "pill"
    const val PILL_CLEAR = "pill-clear"
    /** The voice launcher: its door is an Activity, so the panel cannot run it and does not
     *  draw a ring on it. A known **phone-only** key (see `tools/ring-keys.ps1`). */
    const val PILL_VOICE = "pill-voice"
    /** El campo de texto de la pill: **puerta de teclado** del móvil (enfoca y abre el teclado),
     *  la misma familia que `pill-voice`: la pill se pinta en la TFT, y el teclado de la
     *  pantalla de la moto no existe, así que la puerta la puede abrir `●` en el móvil y el
     *  panel la dibuja sin anillo. */
    const val PILL_FIELD = "pill-field"
    /** The `✕` at the end of the quick chips row: the door that closes the whole POI UI. */
    const val CHIPS_CLOSE = "✕"

    // ------------------------------------------------------ the tile column (glyph = key)
    // There is **no** tile for paneo and none for adding: the map door with gloves is the mode
    // cycle `● long` (`RemoteControlManager.Mode`), and **in modo mapa(paneo)** `●` no longer
    // drops the centre as a stop (adding a point is no longer a key of the remote), so the column
    // has no ✥ of its own — the ✥ tile was measured as one more button in a column that already
    // had eight.
    const val TILE_NORTH = "N"
    const val SECTION_TFT_TILES = "tft-tiles"
    const val TILE_CENTER = "◎"
    const val TILE_ZOOM_IN = "+"
    const val TILE_ZOOM_OUT = "−"
    const val TILE_LAYERS = "🗺"
    /**
     * `🛣`: the door of the **routes block inside the route card** (`Calcular` + the 4 rows of the route
     * types). It is not a tenant of the top-right slot: the card hangs **bottom-left**, so `🛣` opening
     * takes the card's room, not the panel slot (`🗺` layers is the only door of that slot; the POI chips
     * row is opened by the pill, not by a tile, and their mutual exclusion lives in [KoveState]
     * `toggleLayers` / `togglePois`).
     *
     * The tile is drawn in **both** modes (planning and guiding): swapping a route mid-ride is the
     * point of the door, and the card is drawn in both, so the block has the same home in both.
     *
     * The phone column has six tiles while planning and seven while guiding, so the tile budget of the
     * column is computed with the tiles the column has in each mode (see the note at the column in
     * `PhoneMapScreen`).
     */
    const val TILE_ROUTES = "🛣"
    const val TILE_STOP = "■"

    // ------------------------------------------- the layers switches (glyph = key, word = label)
    // The phone paints these four as 44 dp glyph tiles, the panel paints them as word chips
    // (the bike screen is read at a distance and has no touch), so the key is the glyph and the
    // label is the word.
    const val LAYERS_TRAFFIC = "🚗"
    const val LAYERS_VOICE = "🔊"
    const val LAYERS_NIGHT = "🌙"
    /** The **only** door of the 1 Hz radar watch ([RadarWatch]): `Radares avisos` in the layers
     *  panel (phone) and the layers card (Kove). The route card does **not** carry a second copy of
     *  this switch: the census rows in the card are read-only, and a second chip was a second key
     *  (`card/avisos`), a second ring and a second painted chip answering the same switch. */
    const val LAYERS_RADAR_WATCH = "📷"

    // --------------------------------------------------------- word chips (label = key)
    const val CHIP_MAP = "Mapa"
    const val CHIP_TERRAIN = "Relieve"
    const val CHIP_SATELLITE = "Foto"
    /** `Híbrida` is the satellite tile with the road labels on it (`lyrs=y`), which is the layer a
     *  rider guides by: the photo of the ground **and** the names of the streets. It is a separate key
     *  from `Foto` because the ring must be able to select the labelled photo without selecting the
     *  bare one. */
    const val CHIP_HYBRID = "Híbrida"
    const val CHIP_MIRROR = "Espejo"
    const val CHIP_UI_IN_TFT = "UI en TFT"
    /** `Ver ruta` frames the route on the camera that owns it. */
    const val CHIP_OVERVIEW = "Ver ruta"
    /** The census category chip. The phone shows the long word, the panel shows `Radar`: the
     *  key is one, the label is not. */
    const val CHIP_RADAR_LIST = "Radar (lista)"

    // ---------------------------------------------------------------- the route card
    const val CARD_START = "card-start"
    const val CARD_CLEAR = "card-clear"

    // ---------------------------------------------------------------- the prefix
    // The **route card** is the only surface that draws the routes section, behind `🛣`, in planning
    // **and** guiding, so there is **one** prefix: one `Calcular` key, one set of row keys, one
    // painted card on the Kove. The routes panel that repeated the section with a second prefix is
    // gone (a card and a panel with the same list were two rings answering the same rider).
    const val PREFIX_CARD = "card"

    /** `Calcular` in the card's routes section (the probe sweep of the route with the other types). */
    fun calc(prefix: String) = "$prefix/calc"

    /** One **route row** of the card: the route the engine answered, `n` = the row number of
     *  [RouteFamily.RouteRow]. The number is the key, so the phone draws row `n` and the painted
     *  Kove card presses row `n`.
     *  It is **not** `card/var::<type>`: the rows are the routes, not the 4 route types the rider
     *  can choose, and the 4 types live in Ajustes ([settingsRouteType]). The old rows by type
     *  painted one route per type, so the rider could not read several routes of the type he had
     *  selected, which is what the rider asked (the 2026-11-21 session). */
    fun altRow(prefix: String, n: Int) = "$prefix/alt::$n"

    // ------------------------------------------------------ el menú del móvil (owner `main`)
    // `main` es el menú, y el panel nunca lo dibuja, así que estas claves no tienen paridad
    // que mantener (`tools/ring-keys.ps1` no comprueba `ui/PhoneUi.kt`). Viven aquí por la
    // misma razón que el resto: una clave escrita en el layout es una clave que nadie puede
    // buscar, y la pantalla de búsqueda del menú ya anilla controles.
    /** `← Main`: la flecha atrás de las sub-pantallas del menú. Es el control que el rider
     *  ve; `● doble` es la puerta de escape, y las dos hacen el mismo nivel. */
    const val MAIN_BACK = "main-back"
    /** El campo de búsqueda («Rutas y tracks»): una **puerta de teclado**. `●` lo enfoca y el teclado
     *  del teléfono aparece, porque escribir con guantes no existe, y sin foco el campo no
     *  admite la corrección de la palabra que llegó del dictado. */
    const val SEARCH_FIELD = "search-field"
    /** `Invertir orden` de la lista de paradas del menú. */
    const val MAIN_INVERT = "main-invert"

    /** «Mi posición»: la posición GPS actual entra en la ruta como última parada (pedida del
     *  rider 2026-12-26). */
    const val MAIN_GPS_STOP = "main-gps-stop"

    /** «Cerrar ruta»: el destino vuelve al inicio, punto inicial y final coinciden (pedida del
     *  rider 2026-12-26). */
    const val ROUTE_CLOSE_LOOP = "route-close-loop"
    /** `Exportar GPX` del track. */
    const val MAIN_EXPORT_GPX = "main-export-gpx"
    /** `Importar GPX/KML`: el track se reemplaza con el fichero elegido. */
    const val MAIN_IMPORT_GPX = "main-import-gpx"
    /** `Añadir gasolinera en ruta` (Todo T1.3): busca con `PlacesSearch.nearby` alrededor del km
     *  `actual + 0,6 × autonomía`, filtra por distancia a la ruta (`RoadPois.projectFull`) e inserta
     *  con `RouteOps.insertStopInRoute`. Sólo de teléfono (el menú no se espeja). */
    const val MAIN_FUEL_STOP = "main-fuel-stop"
    /** El interruptor `Simular` (guía sin mover la moto). */
    const val MAIN_SIMULATE = "main-simulate"
    /** La velocidad de la simulación. Un `Slider` no se arrastra con el mando, así que
     *  `●` es un **paso**: sube 10 km/h y volta a empezar en el techo. */
    const val MAIN_SPEED = "main-speed"
    /** `Aceptar términos Navigation SDK`: la pantalla del SDK que la app no puede aceptar
     *  sola (el rider tiene que leerla y pulsar). */
    const val MAIN_ACCEPT_TERMS = "main-accept-terms"
    /** `Localizar WiFi`: el escaneo de redes (Android ya no deja escanear desde la app, la
     *  puerta abre Ajustes WiFi, así que el botón sólo refresca lo que el sistema conoce). */
    const val MAIN_WIFI_SCAN = "main-wifi-scan"
    /** `Ajustes WiFi`: la puerta del sistema, la única forma de unirse al hotspot `CQKY_…`. */
    const val MAIN_WIFI_SETTINGS = "main-wifi-settings"
    /** `Detectar moto BLE`: el barrido de enlaces de Bluetooth. */
    const val MAIN_BLE_SCAN = "main-ble-scan"
    /** Los dos campos del par, puertas de teclado (la misma regla que `search-field`: sin
     *  foco no se corrige lo que escribió el auto-relleno). */
    const val MAIN_MAC_FIELD = "main-mac-field"
    const val MAIN_SSID_FIELD = "main-ssid-field"
    /** `Conectar moto` del tile de la raíz: une al hotspot `CQKY_…` y arranca el mirroring en
     *  el orden que Android permite. */
    const val MAIN_CONNECT = "main-connect"
    /** `Iniciar mirroring` / `Parar` de la ventana TFT. Son controles distintos de `■` (la
     *  guía), así que cada uno lleva su clave. */
    const val MAIN_MIRROR_START = "main-mirror-start"
    const val MAIN_MIRROR_STOP = "main-mirror-stop"
    const val MAIN_CAPTURE_PHONE = "main-capture-phone"
    const val MAIN_APP_PANEL = "main-app-panel"
    /** El interruptor de arrancar el mirroring solo al unirse al hotspot de la moto. */
    const val MAIN_AUTO_MIRROR = "main-auto-mirror"
    /** El interruptor de conexión automática (WiFi + TFT) al detectar el BLE de la moto. */
    const val MAIN_AUTO_CONNECT = "main-auto-connect"
    /** Las tres puertas del registro: `Compartir log`, `Ver todo`/`Ver menos`, `Vaciar pantalla`. */
    const val MAIN_SHARE_LOG = "main-share-log"
    const val MAIN_LOG_EXPAND = "main-log-expand"
    const val MAIN_LOG_CLEAR = "main-log-clear"
    /** `Actualizar censo` de la forma Ajustes: la puera de la refresca de Overpass en el
     *  censo de radares (`RadarStore.refreshDaily` con `force`). It left the panel de capas:
     *  the panel is the switchboard of the map, and the censo is a dataset the rider never
     *  sees painted on the map, so it lives where the diagnostics of the ride live. The
     *  layers card of the TFT no longer draws it (the key of a control the mv no longer
     *  rings would be an anillo mentira en la pantalla de la moto), and the menu never
     *  gets espeja, asi que there is no parity to maintain here. */
    const val MAIN_CENSUS = "main-census"
    const val MAIN_APP_SETTINGS = "main-app-settings"

    /** El bloque **Tipo de ruta** de la forma Ajustes: las cuatro opciones excluyentes de
     *  [es.penlopjo.kovenav.core.RouteType], cada una con su propia clave (el `key` del tipo).
     *  Sustituyen a los tres chips `Moto`, `Sin autovías` y `Sin peajes` de la cabecera de la
     *  carta de ruta, que se jubilan: `Moto` porque el modo `TWO_WHEELER` del SDK responde
     *  `NO_ROUTE_FOUND` fuera de EE. UU. (esta app rueda en España), y los dos avoids porque
     *  las cuatro combinaciones de los dos boleanos **son** las cuatro opciones del bloque.
     *  El menú del móvil nunca se espeja, así que estas claves no tienen paridad que mantener
     *  (`tools/ring-keys.ps1` no comprueba `ui/PhoneUi.kt`). */
    fun settingsRouteType(t: es.penlopjo.kovenav.core.RouteType) = "ajustes/route-type::${t.key}"

    /** El interruptor `Alternativas` del SDK (`SHOW_ALL`), que sale de los paneles y vive en el
     *  mismo bloque de Ajustes: pinta las líneas grises del mapa, no es un tipo de ruta, así que
     *  es una fila aparte dentro del bloque. */
    const val SETTINGS_ALT_ROUTES = "ajustes/alt-routes"

    /** El slider **Transparencia de paneles** de Ajustes: la tarjeta, la píldora, el tile y el chip
     *  del mapa se vuelven translúcidos con la TFT, y el alfa lo escribe la mesa de diseño
     *  (`KovePanelAlpha` + `KoveState.panelTransparency`), así que la pantalla del móvil y la
     *  pintada de la moto llevan el mismo. La forma Ajustes **no** se espeja, y `tools/ring-keys.ps1`
     *  no escanea `ui/PhoneUi.kt`, así que esta clave es teléfono. */
    const val SETTINGS_PANEL_ALPHA = "ajustes/panel-alpha"
    const val SETTINGS_TFT_TOP = "ajustes/tft-top"
    const val SETTINGS_TFT_BOTTOM = "ajustes/tft-bottom"
    const val SETTINGS_TFT_RESET = "ajustes/tft-reset"
    const val SETTINGS_TFT_SDK_REDUCTION = "ajustes/tft-sdk-reduction"
    const val SETTINGS_MIRROR_TOP = "ajustes/mirror-top"
    const val SETTINGS_MIRROR_BOTTOM = "ajustes/mirror-bottom"

    /** Todo T4.1 (P4): la sección «Mapas offline». La lista de zonas es una `RemoteUiLazyColumn`
     *  (18 filas, más que una pantalla): cada fila pinta **un** botón — `Descargar` si la zona no
     *  está bajada, `Borrar` si lo está —, así que [rowsOfOfflineZones] sólo conoce la fila dibujada
     *  y el anillo no miente (hard rule 2). Claves de teléfono: Ajustes no se espeja y
     *  `tools/ring-keys.ps1` no escanea `ui/PhoneUi*.kt`. */
    const val SECTION_OFFLINE_MAPS = "offline-maps"

    /** `Descargar` de una zona: arranca el FGS `dataSync`. La clave es el slug, no el label (el
     *  label es la frase que el rider lee, y cambia con el estado). */
    fun offlineDownload(slug: String) = "ajustes/offline-download::$slug"

    /** `Borrar` de una zona: quita el `.map` y olvida el registro (`OfflineMapsStore.remove` lo
     *  registra; si el fichero no se puede borrar, la zona sigue «descargada» y no hay fantasmas). */
    fun offlineRemove(slug: String) = "ajustes/offline-remove::$slug"

    /** Las filas de la lista «Mapas offline»: cada zona pinta un botón según esté descargada
     *  (`Borrar`) o no (`Descargar`), así la puerta de scroll conoce exactamente la fila dibujada. */
    fun rowsOfOfflineZones(zones: List<es.penlopjo.kovenav.core.OfflineZones.Zone>, downloaded: Set<String>) =
        zones.map { z ->
            if (z.slug in downloaded) listOf(offlineRemove(z.slug)) else listOf(offlineDownload(z.slug))
        }

    /** Todo T4.1 (P4b): el conmutador de cartografía dentro de «Mapas offline»: Google (en
     *  línea, el defecto) u OSM descargado con Mapsforge. Mismo patrón que el bloque de tipo de
     *  ruta: `RemoteUiLazyColumn` con sus filas dibujadas (hard rule 2), claves de teléfono. */
    const val SECTION_MAP_SOURCE = "map-source"

    /** Una fila del conmutador: la clave es el `key` de [MapSource], no su label (el label es la
     *  frase que el rider lee, y una clave de frase se pierde cuando se escribe la frase). */
    fun mapSource(source: MapSource) = "ajustes/map-source::${source.key}"

    /** Las filas del conmutador: una fila por opción, la puerta de scroll conoce la dibujada. */
    fun rowsOfMapSources() = MapSource.entries.map { listOf(mapSource(it)) }

    /** Sliders de encaje de la carta Android Auto (su pantalla, no se espeja). Claves de
     *  teléfono, igual que las de Ajustes. */
    const val ANDROID_AUTO_MARGIN_TOP = "aa/margin-top"
    const val ANDROID_AUTO_MARGIN_BOTTOM = "aa/margin-bottom"
    const val ANDROID_AUTO_STRETCH = "aa/stretch"
    const val ANDROID_AUTO_DPI = "aa/dpi"

    /**
     * Las filas de **POI en la línea de ruta** de Ajustes: el tick de una categoría
     * (`RoadPois.CATS`, `gas`, `radar`, `comida`, …) escribe `KoveRuntime.roadPoiCats`, que es el
     * **único** Flow que manda dos cosas: la búsqueda del corredor (`RoadPois.refresh`, un
     * `SearchNearby` por círculo) y lo que la línea de la izquierda pinta
     * ([RouteLine.marks]). No hay un segundo Flow ni una segunda clave de prefs: la línea y el
     * corredor leen la misma mesa, y el tick de `radar` no se busca en Places (lo contesta
     * `RadarStore` en el mismo corredor).
     *
     * La forma Ajustes **no** se espeja, y `tools/ring-keys.ps1` no escanea `ui/PhoneUi.kt`, así que
     * esta clave es teléfono (la misma regla documentada para `ajustes/route-type::…` y
     * `ajustes/panel-alpha`). La línea en sí es **read-only**: no registra clave, y la puerta del
     * aviso de radar sigue siendo `📷` ([LAYERS_RADAR_WATCH]).
     */
    fun settingsLinePoi(kind: String) = "ajustes/line-poi::$kind"

    /** **Telemetría** (A35, la petición del rider del 2026-11-27): la bandera de una fila de la carta (`Bat`,
     *  `Aut`, `Comb`). La carta es **superficie de solo lectura** (norma dura 2: no registra clave de anillo), y
     *  la forma Ajustes **no** se espeja, así que esta clave es de teléfono, como `ajustes/line-poi::…`. */
    fun settingsTelemetry(flag: String) = "ajustes/telemetry::$flag"

    /** El modo de encajar la pantalla entera en la TFT. Clave de teléfono. */
    fun settingsMirrorMode(mode: String) = "ajustes/mirror-mode::$mode"

    // -------------------------------------------------- biblioteca y favoritos (Todo T1.2)
    /** La **biblioteca de rutas** (`PhoneUiLibrary.kt`): rutas guardadas con nombre y lugares
     *  favoritos. El menú **nunca se espeja**, así que son claves sólo de teléfono, como las de
     *  `ajustes/…`; la TFT no las pinta y `tools/ring-keys.ps1` no escanea `ui/PhoneUi*.kt`. */
    const val SECTION_LIBRARY = "library"

    /** La lista de **favoritos** de la búsqueda («Rutas y tracks», con el campo vacío): sus filas son
     *  [favRow] + [favDel], y la puerta de scroll la conoce por [rowsOfFavorites]. */
    const val SECTION_FAVORITES = "favorites"

    /** El campo del nombre de la ruta: `●` lo enfoca y abre el teclado del teléfono (la misma
     *  puerta de teclado que [SEARCH_FIELD]). */
    const val LIB_NAME = "lib/name"

    /** `Guardar la actual`: guarda la carta con el nombre escrito (sin ruta o sin nombre, la
     *  puerta lo dice en el log y no guarda). */
    const val LIB_SAVE = "lib/save"

    /** La fila de una entrada guardada: `Cargar` (sustituye la carta por `RouteOps.replaceRoute`,
     *  la única puerta), `Renombrar` (campo en línea), `GPX` (exporta) y `✕` (borra, con
     *  confirmación). */
    fun libLoad(id: String) = "lib/load::$id"
    fun libRen(id: String) = "lib/ren::$id"
    fun libGpx(id: String) = "lib/gpx::$id"
    fun libDel(id: String) = "lib/del::$id"

    /** La confirmación del `✕`: el primer `✕` pregunta, `Sí` borra y `No` vuelve. Mientras la
     *  pregunta está abierta, la fila es `No` + `Sí` (los otros botones salen hasta que el rider
     *  contesta: un anillo sobre un botón que ya no está pintado pulsaría nada). */
    fun libDelNo(id: String) = "lib/del-no::$id"
    fun libDelYes(id: String) = "lib/del-yes::$id"


    /** El renombrar en línea: el campo (su clave propia, porque la fila guardada y la fila que
     *  se renombra pueden estar pintadas a la vez), `Guardar` y `Cancelar` cierran el campo. */
    fun libRenField(id: String) = "lib/ren-field::$id"
    fun libRenSave(id: String) = "lib/ren-save::$id"
    fun libRenCancel(id: String) = "lib/ren-cancel::$id"

    // -------------------------------------------------- tracks del mapa (Todo Fase D, D5)
    /** Las **tracks del mapa** (`PhoneUiRoutesTracks.kt`): capas GPX que el rider pinta sobre la
     *  carta, conviviendo con la ruta activa. El menú **nunca se espeja**, así que son claves sólo
     *  de teléfono, como las de `lib/…`. */
    const val SECTION_TRACKS = "tracks"

    /** `Importar GPX`: abre el selector de ficheros del teléfono e importa el fichero elegido como
     *  track (un nombre repetido sustituye puntos y estilo; el store dice su línea de log). */
    const val TRK_IMPORT = "trk/import"

    /** La fila de una track: `👁` (esconde/muestra), `⇅` (invierte el sentido), `✕` (borra, con
     *  confirmación) y los tres chips de estilo (color, grosor, transparencia), que tocan y
     *  ciclan la mesa sin picker. */
    fun trkEye(id: String) = "trk/eye::$id"
    fun trkInv(id: String) = "trk/inv::$id"
    fun trkDel(id: String) = "trk/del::$id"
    fun trkColor(id: String) = "trk/color::$id"
    fun trkWidth(id: String) = "trk/width::$id"
    fun trkAlpha(id: String) = "trk/alpha::$id"

    /** La confirmación del `✕`: el primer `✕` pregunta, `Sí` borra y `No` vuelve. Mientras la
     *  pregunta está abierta, la fila es `No` + `Sí` (los otros botones salen hasta que el rider
     *  contesta: un anillo sobre un botón que ya no está pintado pulsaría nada). */
    fun trkDelNo(id: String) = "trk/del-no::$id"
    fun trkDelYes(id: String) = "trk/del-yes::$id"

    // -------------------------------------------------- mantenimiento (Todo T2.7)
    /** La pantalla de **mantenimiento** (`PhoneUiMaintenance.kt`): elementos con intervalo
     *  editable, «Hecho hoy» y alta de elementos propios. El menú **nunca se espeja**, así que
     *  son claves sólo de teléfono, como las de `lib/…`; la TFT no las pinta y
     *  `tools/ring-keys.ps1` no escanea `ui/PhoneUi*.kt`. */

    /** `Hecho hoy` de un elemento: pasa a-hecho con el odómetro de ahora y el día de hoy (la
     *  regla y el log viven en [Maintenance.markDone] / [MaintenanceStore.markDone]). */
    fun maintDone(name: String) = "maint-done::$name"

    /** `Intervalo` de un elemento: abre el campo en línea para poner los km reales del
     *  fabricante (no se inventan; [Maintenance.DEFAULTS] nace con intervalo 0). */
    fun maintKm(name: String) = "maint-km::$name"

    /** El campo del intervalo (clave propia: la fila normal y la fila que se edita pueden estar
     *  pintadas a la vez), `Guardar` y `Cancelar` cierran el campo. */
    fun maintKmField(name: String) = "maint-km-field::$name"
    fun maintKmSave(name: String) = "maint-km-save::$name"
    fun maintKmCancel(name: String) = "maint-km-cancel::$name"

    /** El campo del elemento nuevo (puerta de teclado, la misma que [LIB_NAME]) y su `Añadir`.
     *  Un nombre vacío o repetido no cambia nada (lo dice [MaintenanceStore.addItem]). */
    const val MAINT_NEW_FIELD = "maint-new-field"
    const val MAINT_NEW_ADD = "maint-new-add"

    /** La fila de un favorito: el nombre (pulsar = añadirlo a la carta, la misma puerta que el
     *  `Añadir` de un resultado) y su `✕` (quitarlo). */
    fun favRow(name: String) = "fav::$name"
    fun favDel(name: String) = "fav-del::$name"

    /** El `★` de la fila de un resultado: lo guarda o lo quita de favoritos. Sólo de teléfono:
     *  el menú no se espeja, y en la superficie del mapa la fila **no lleva `★`** (su puerta de
     *  detalle es el enlace del título, [resCard]). */
    fun resFav(placeId: String) = "res-fav::$placeId"

    // -------------------------------------------------- the rows (id = key of the row family)
    /** The whole autocomplete row: `●` adds the place to the route. The row is drawn **only with an
     *  empty card** ([SearchRules]), so the press is the append of the card the rider is filling, and
     *  the `＋`/`🏁` route actions of a live route are out of the row with the surface. */
    fun resRow(placeId: String) = "res::$placeId"
    /** `★`: the `FetchPlace` place card. Its map lives in the phone's state, so the panel does
     *  not ring it. A known **phone-only** key. */
    fun resCard(placeId: String) = "res-card::$placeId"

    /** `▲`/`▼` on a waypoint row: swap with the neighbour. */
    fun wayUp(placeId: String) = "way-up::$placeId"
    fun wayDown(placeId: String) = "way-down::$placeId"
    fun wayDel(placeId: String) = "way-del::$placeId"

    // --------------------------------------------------------- the scrollable sections
    // The ids of the scrollable sections (see `RemoteUiFocus.Viewport`). They are **not** ring
    // keys: the ring lands on a row inside a section, never on the section itself, so a section
    // id can never collide with a control key. The id is shared by the phone's lazy list and the
    // panel's page window, so the section that scrolls on the phone is the section that
    // paginates on the bike screen (see `TODO-mando-ui.md` P1).
    const val SECTION_CHIPS = "chips"
    const val SECTION_RESULTS = "results"
    const val SECTION_WAYPOINTS = "waypoints"
    const val SECTION_LAYERS = "layers"
    /** The alternatives section of the **route card** (`🛣` opens it): one section, one prefix, so
     *  the section id is the prefix the rows carry. */
    fun sectionVariants(prefix: String) = "$prefix/variants"
    const val SECTION_POI_CATS = "poi-cats"
    /** La sección de las filas de **POI en la línea de ruta** (Ajustes, solo móvil). */
    const val SECTION_LINE_POI = "line-poi"
    /** Las dos listas de la pantalla de conexión (redes WiFi, enlaces Bluetooth): la TFT no
     *  las dibuja (el menú nunca se espeja), así que son puertas sólo del móvil. */
    const val SECTION_WIFI = "wifi"
    const val SECTION_BLE = "ble"
    /** Los identificadores de las secciones de la forma Ajustes: el bloque de tipo de ruta y la
     *  lista de rutas, que son las dos listas de la forma que el anillo puede recorrer. El menú
     *  nunca se espeja, así que son puertas sólo del móvil. */
    const val SECTION_ROUTE_TYPE = "route-type"
    /** Las dos filas de encaje del espejo, puertas sólo del móvil. */
    const val SECTION_MIRROR_MODE = "mirror-mode"
    /** El interruptor **Rutas solo por caminos legales** de la forma Ajustes: la TFT nunca dibuja el
     *  menú, así que es una puerta sólo del móvil, como el bloque de tipo de ruta. El rider de la bici
     *  guía con la fila que el teléfono dejó. */
    const val SETTINGS_LEGAL_PATHS = "ajustes/legal-paths"
    /** La raíz del menú del móvil: un `verticalScroll` compone **todas** las filas de la pantalla
     *  (los seis `Tile`, los botones, las filas de permisos, el registro), así que la sección
     *  publica el rect de la ventana y lo que está debajo del pliegue no entra en el anillo, igual
     *  que el panel de capas. La TFT nunca dibuja el menú, así que es una puerta sólo del móvil. */
    const val SECTION_MENU = "menu"

    // ------------------------------------------------------- the rows of a scrollable section
    //
    // A section scrolls by rows, and the row that arrives **under the ring** is the row the rider
    // wants to read (see `RemoteUiFocus.keyUnderRing`). So the rows of a section have to be
    // written **once**, in the order the two screens draw them, or the ring lands on a glyph the
    // rider is not looking at. Every entry is the list of keys one row draws, in layout order.
    //
    // The panel draws the same rows, so it calls the same builders, with the two differences the
    // panels have: `★` is not rung on the bike screen (its door is an Activity), and the `Radar`
    // label of the category chips is the short word on the same key.

    /** The quick chips of the paradas row, with the `✕` that closes the POI UI at the end. */
    fun rowsOfChips(labels: List<String>) = labels.map { listOf(it) } + listOf(listOf(CHIPS_CLOSE))

    /** Los chips rápidos de la búsqueda («Rutas y tracks»): la misma lista compartida, y **sin**
     *  el `✕` de cerrar, que el menú no dibuja (su puerta de cerrar es `← Main`). */
    fun rowsOfQuickChips(labels: List<String>) = labels.map { listOf(it) }

    /** The key of a POI category chip: the phone shows `Radar (lista)`, the panel `Radar` (the
     *  rows drop the chips that do not fit), and both words carry one key. */
    fun catKey(label: String) = if (label == "Radar") CHIP_RADAR_LIST else label

    /** The category chips of the chips row. */
    fun rowsOfCats(labels: List<String>) = labels.map { listOf(catKey(it)) }

    /** An autocomplete row: the row itself, then `★` (only on the phone, the panel draws it un-rung).
     *  The row exists **only with an empty card** ([SearchRules]), so the route actions `＋`/`🏁` are not
     *  in the walk. [starRung] adds the place-card door (the title link of the map surface);
     *  [favRung] adds the favorites star of the menu rows (Todo T1.2), which the panel and the map
     *  surface do not draw. */
    fun rowsOfResults(results: List<Prediction>, starRung: Boolean, favRung: Boolean = false) =
        results.map { p ->
            buildList {
                add(resRow(p.placeId))
                if (starRung) add(resCard(p.placeId))
                if (favRung) add(resFav(p.placeId))
            }
        }

    /** A waypoint row: `▲` (not on the first), `▼` (not on the last), `✕`. [withMove] = false is
     *  the «Rutas y tracks» screen, whose row draws only the `✕` (the rider asked the arrows out
     *  there); the route card `🛣` and the TFT keep `▲`/`▼` with the default. */
    fun rowsOfWaypoints(route: List<Prediction>, withMove: Boolean = true) =
        route.mapIndexed { i, p ->
            buildList {
                if (withMove) {
                    if (i > 0) add(wayUp(p.placeId))
                    if (i < route.lastIndex) add(wayDown(p.placeId))
                }
                add(wayDel(p.placeId))
            }
        }

    /** Las filas de la biblioteca (Todo T1.2), escritas **una vez** en el orden en que la
     *  pantalla las dibuja: `Cargar`, `Renombrar`, `GPX`, `✕`. Mientras la confirmación del `✕`
     *  está abierta, la fila es `No` + `Sí`; mientras se renombra, es el campo + `Guardar` +
     *  `Cancelar` (los otros botones no están pintados y el anillo no puede caminar sobre ellos). */
    fun rowsOfLibrary(entries: List<LibraryEntry>, confirming: String?, renaming: String?) =
        entries.map { e ->
            when {
                e.id == confirming -> listOf(libDelNo(e.id), libDelYes(e.id))
                e.id == renaming -> listOf(libRenField(e.id), libRenSave(e.id), libRenCancel(e.id))
                else -> listOf(libLoad(e.id), libRen(e.id), libGpx(e.id), libDel(e.id))
            }
        }

    /** Las filas de favoritos: el nombre (pulsar = añadir a la carta) y su `✕`. */
    fun rowsOfFavorites(favorites: List<Favorite>) = favorites.map { listOf(favRow(it.name), favDel(it.name)) }

    /** Las filas de las tracks del mapa (Todo Fase D, D5), escritas **una vez** en el orden en que
     *  la pantalla las dibuja: acciones (`👁`, `⇅`, `✕`) y estilo (color, grosor, transparencia).
     *  Mientras la confirmación del `✕` está abierta, la fila es `No` + `Sí` (los otros botones no
     *  están pintados y el anillo no puede caminar sobre ellos). */
    fun rowsOfTracks(tracks: List<MapTrack>, confirming: String?) =
        tracks.map { t ->
            when {
                t.id == confirming -> listOf(trkDelNo(t.id), trkDelYes(t.id))
                else -> listOf(
                    trkEye(t.id), trkInv(t.id), trkDel(t.id),
                    trkColor(t.id), trkWidth(t.id), trkAlpha(t.id),
                )
            }
        }

    /** `Usar` en una fila WiFi: el SSID se guarda como el par de la conexión. */
    fun wifiUsar(ssid: String) = "wifi-usar::$ssid"
    /** `Unirse` en una fila WiFi: Android manda la sugerencia y pide el pacto en Ajustes. */
    fun wifiJoin(ssid: String) = "wifi-unir::$ssid"
    /** `Usar` en una fila de la lista de enlaces de Bluetooth: el MAC se guarda como el par. */
    fun bleUse(mac: String) = "ble-usar::$mac"
    /** `Conceder` / `Revisar` de una fila de permisos. La clave es el id corto (`loc`, `ble`,
     *  `notif`, `overlay`, `acc`, `nacc`), **no** el texto, que cambia con el estado
     *  (`✓ …` / `… — falta`), y el anillo tiene que sobrevivir a conceder el permiso. */
    fun perm(id: String) = "perm::$id"

    /** Las filas de la lista WiFi: cada fila dibuja **un** botón (`Usar` si está conectada,
     *  `Unirse` si no), así que la puerta de scroll conoce exactamente la fila dibujada. */
    fun rowsOfWifi(networks: List<WifiNetwork>) =
        networks.map { listOf(if (it.connected) wifiUsar(it.ssid) else wifiJoin(it.ssid)) }

    /** Las filas de la lista de enlaces Bluetooth: el `Usar` de cada dispositivo. */
    fun rowsOfBle(devices: List<BleBonds.BondedDevice>) = devices.map { listOf(bleUse(it.mac)) }

    /** Las filas del bloque **Tipo de ruta** de la forma Ajustes, en el orden de [es.penlopjo.kovenav.core.RouteType]. */
    fun rowsOfRouteTypes() = es.penlopjo.kovenav.core.RouteType.values().map { listOf(settingsRouteType(it)) }
    /** Las filas de la sección, en el orden de la mesa de categorías: una fila por categoría, con la
     *  clave de Ajustes. El `label` (la palabra que el rider lee) no es la clave. */
    fun rowsOfLinePoi() = es.penlopjo.kovenav.core.RoadPois.CATS.map { listOf(settingsLinePoi(it.key)) }

    /** Las filas del modo de encajar el teléfono, en el orden de [MirrorFrame.modes]. */
    fun rowsOfMirrorMode() = MirrorFrame.modes.map { listOf(settingsMirrorMode(it)) }

    /** The rows of the card as key + label + selected, from the ONE row model
     *  ([RouteFamily.rowsOf]): the phone lazy column and the painted Kove card draw this same list,
     *  so the rows cannot be two different lists on the two surfaces. */
    fun rowsOfAlts(prefix: String, rows: List<es.penlopjo.kovenav.core.RouteFamily.RouteRow>) =
        rows.map { listOf(altRow(prefix, it.index)) }
}
