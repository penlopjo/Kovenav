# Tracks del mapa (Todo Fase D, D5 — gestor GPX multi-fichero)

El rider quiere ver **varas tracks GPX a la vez** sobre la carta (una ruta de fin de semana, un
track de pista, un track de un cierre) sin que sustituyan la ruta por la que es guiado. DMD2 las
llama capas; KoveNav las llama **tracks del mapa**.

## La regla: las tracks conviven con la carta, no la sustituyen

`KoveState.routeEnvelope` sigue siendo la **carretera activa** (la publican el SDK y la
reconstrucción interna, y la leen más de diez watchers: radar, autonomía, avisos, pintura TFT…).
Las tracks son **capas de visualización** que se dibujan **debajo** de esa carretera (z-index 0.5,
entre la estela y el casing): importar una track no cambia la navegación, ni el encuadre de la
carta, ni lo que el SDK guía. Toda escritura de ruta sigue pasando por `RouteOps` (norma dura 6);
las tracks no la escriben nunca.

## Los ficheros

- `core/MapTracks.kt` — **reglas puras** (JVM, sin Android): `MapTrack(id, name, points,
  visible, inverted, style)`, los tokens de estilo (`TrackColor`, `TrackWidth`, `TrackAlpha` —
  apuntan a mesas existentes, `Color.kt` y `KoveStroke`, norma dura 1), y las operaciones:
  `visible`, `drawnPoints` (aplica la inversión), `bounds`, `withVisible/withInverted/withStyle`,
  los ciclos `cycleColor/cycleWidth/cycleAlpha`, `add` (un nombre repetido **sustituye** puntos y
  estilo y conserva `id`, la regla de nombres de `RouteLibrary.nameKey`), `remove`, `encode`/
  `decode` (leer generoso: token desconocido = defecto, par roto se salta; escribir estricto).
  Las **palabras que lee el rider** (`colorWord`, `widthWord`) viven aquí: la línea de log del
  store y los chips de la fila leen la misma mesa (norma dura 5: un token nunca llega a los ojos
  del rider).
- `core/MapTrackStore.kt` — la **persistencia**: `filesDir/kovenav-tracks.json`, escritura
  **atómica** (temporal + renombre, la reserva directa de `RouteLibraryStore`), un fichero
  corrupto es **lista vacía y una línea de log** (el fichero no se toca: el rider puede
  recuperarlo con un ordenador). El estado se publica en `MapTrackStore.tracks` (`StateFlow`):
  el overlay del móvil, la capa OSM del móvil, la pintura de la TFT y el gestor leen el **mismo
  Flow** (norma dura 3).
  Las puertas (`importText`, `remove`, `setVisible`, `setInverted`, `cycleStyle`) dicen su línea
  de log en el área **`tracks`** (norma dura 5).
- `ui/TrackStyles.kt` — la **mesa compartida** token → `Color`/grosor/transparencia: los cinco
  colores salen de `Color.kt`, los tres grosores son `KoveStroke.TRAIL/ROUTE/ROUTE_CASING` (6/8/
  14), la transparencia es el porcentaje del token (100/70/40 %). La leen las tres superficies: una
  track no puede ser amarilla en una pantalla y cian en la otra (norma dura 3).

## El dibujo, en las tres superficies

- **Móvil** (`mirror/MapRouteOverlay.kt`): `drawTracks` dibuja una polilínea por track visible
  (`MapTracks.drawnPoints` aplica la inversión) con el estilo de `TrackStyles`, en `TRACK_Z = 0.5`
  (debajo del casing de la carretera activa). `clear()` **no** toca las tracks. El colector de
  `MapPreviewCamera.kt` las redibuja cuando el store cambia, y se pintan ya al crear el overlay
  (el store emite al arrancar, antes de que hubiera mapa).
- **TFT** (`mirror/TftRoutePaint.kt`): `drawTracks` pinta un path por track visible dentro de la
  transformación de las teselas (`MapProject.localRoadPath`), debajo del casing y la ruta, con la
  misma mesa `TrackStyles`. `TftFrameSource.routeKeyOf` suma la **firma** de las tracks (recuento
  + puntos + visible + invertida + estilo), así que importar, esconder, invertir o ciclar el
  estilo repinta el cuadro aunque la cámara no se mueva.
- **Carta OSM del móvil** (`ui/PhoneOsmTrackLayer.kt`): la capa mapsforge que pinta las tracks
  visibles sobre la tesela raster, **debajo** de la ruta planificada (`PhoneOsmRouteLayer`) y del
  icono del rider. El contrato de proyección es el de las otras capas OSM (el `LayerManager` rota el
  lienzo: `píxel-de-mundo − topLeftPoint`), el par de puntos es `(lat, lng)` y la X es la longitud —
  el campo 2026-12-28 pasó una versión con los argumentos cruzados y la track caía fuera del cuadro
  en silencio. La capa vive en `PhoneMapOsm.kt` (se añade tras las teselas y antes de la ruta) y
  recolecta el mismo `MapTrackStore.tracks` que las otras dos superficies (norma dura 3): el hueco
  que cerró esta capa es que D5 sólo estaba cableado en Google y TFT.

## El gestor (la puerta del rider)

La sección «Tracks del mapa» de «Rutas y tracks» (`ui/PhoneUiRoutesTracks.kt`, norma dura 9: una
sección = su fichero):

- **Importar GPX**: el selector de ficheros del teléfono (`ActivityResultContracts.OpenDocument`);
  la puerta (`MainActivityTrackDoors.kt`) lee el fichero en `Dispatchers.Default` (un GPX grande
  no congela la pantalla) y llama a `MapTrackStore.importText` (parsea + simplifica con la malla
  de la importación de ruta + encuadra como cualquier importación).
- **Fila por track**: nombre, «N punto(s) · en el mapa/escondida · invertida», y dos filas de
  botones: acciones (`Esconder`/`Mostrar`, `⇅`, `✕` con confirmación) y estilo (tres chips que
  **tocar** cicla la mesa — color, grosor, transparencia — sin picker, la misma decisión que el
  ciclo `🌙`).
- Las claves de anillo son `trk/…` (`RemoteUiKeys.kt`): **sólo de teléfono** (el menú nunca se
  espeja; la TFT no pinta el gestor), y `rowsOfTracks` describe la fila como está pintada (la
  confirmación del `✕` cambia sus botones), así el anillo nunca pisa un botón que no está ahí
  (norma dura 2).

## Lo que no hace, a propósito

- **No reordena ni repara** las tracks: la reparación de importaciones es `RouteRepair` (D4,
  `docs/route-repair.md`); las tracks se importan tal cual las grabs.
- **No sustituye la carta**: importar una track no la vuelve la ruta activa (para eso está el
  selector de ficheros + `ShareImportActivity`, que escribe la carta por `RouteOps`).
- **No pinta las tracks en el menú espejado** ni registra claves de TFT: el gestor es sólo de
  teléfono; la TFT pinta las tracks (capa de mapa) pero no las gestiona.
- **No tiene preview de la track antes de importar**: la confirmación es la carta (igual que D4).

## El encuadre de la track (campo 2026-12-28, build 17)

Importar una track pide encuadrarla: `MapTrackStore` levanta
`KoveState.requestRoutesFrame("track <nombre>")` y el contador de `routesFrame` **viaja con su
razón** (`0 to ""`), porque la puerta caía al encuadre de la ruta y no había nada que encuadrar.
La cadena completa, verificada en el móvil con el track de banco:

- **El pedido sobrevive al mapa cerrado.** `MapPreviewActivity.applyFrame` sólo consume el
  contador cuando hay overlay (`appliedFrame`); si la track se importó desde «Rutas y tracks» con
  el mapa cerrado, el pedido queda pendiente y se aplica al nacer el overlay (`configureMap`).
- **Prioridad de cámara.** `MapCentre.holdsTrackFrame` (pura, `MapCentreTest`): mientras la última
  petición fue una track y la carta la lleva visible sin envolvente de carretera, las puertas
  automáticas **ceden**: el dibujo de paradas (`MapRouteOverlay.draw` ya no encuadra solo), las
  bandas medidas (`overviewAuto`), el seguidor de la SDK y el primer fix. La puerta explícita
  («Ver ruta») y el rider que esconde la track o calcula ruta no pasan por ahí.
- **El aparcado silencioso.** El `NavigationView` de la SDK centrea al rider en su «ready» sin
  línea de log y ganaba la carrera al encuadre (campo: la track encuadrada desaparecía bajo el
  primer plano del rider). El reposo de la cámara **no sirve de oído**: el NavigationView pisa
  `setOnCameraIdleListener` al nacer y ni un reposo llegó, ni del encuadre propio. El repostado es
  un buzón de seis segundos (`reassertTracksFrame`, Handler 500 ms × 12) que reencuadra una vez
  con línea de log cuando `MapCentre.cameraParkedOnRider` (pura) ve el zoom de aparcado sobre la
  envolvente; el reencuadre propio baja del zoom de aparcado y no hay bucle.
- Las líneas que el rider lee: `route: encuadre de track: envolvente …`,
  `route: la cámara encuadra 2 punto(s) con margen 8%`,
  `route: la carta lleva la track y la última petición fue encuadrarla: la puerta automática no
  roba la cámara` / `… el seguidor no roba la cámara` / `… el primer fix no roba la cámara` y
  `route: algo volvió a centrar el rider sobre la carta: se reencuadra la track`.

## Tests

- `MapTracksTest` (13): defectos por defecto, visibilidad, inversión, los tres ciclos, nombre
  repetido sustituye y conserva id, quitar por id, envolventes, ida y vuelta del JSON, corrupto =
  vacío, lectura generosa y **las palabras que lee el rider cubren la mesa entera**.
- `TrackStylesTest` (3): los cinco colores de `Color.kt`, la transparencia como porcentaje del
  token y los tres grosores de `KoveStroke` (corre en JVM: `Color` de Compose es una value class).

## Pendiente [hardware]

- Las tracks en la **Kove física**: el repaint por firma de `routeKeyOf` (cambiar un estilo con la
  cámara parada debe repintar) y el z-order bajo la carretera activa.
- El **selector de ficheros** con un GPX real (un track de varios MB no debe congelar la
  pantalla; la lectura ya va en `Dispatchers.Default`).
- El giro **sin destino** y las tracks juntas en la moto (la carta con dos superficies a la vez).
## Discontinuo de la track (2026-12-29)

Campo 2026-12-29: tras «Vaciar» una track amarilla gruesa (estilo `ROAD`, el amarillo de
carretera por decisión del D5) quedó sobre la carta OSM y el rider la leyó como la ruta que ya
no estaba. Las tracks ahora se pintan **discontinuas** en las tres vías (`TrackStyles.dash`,
`[3w, 2w]` proporcional al grosor): la TFT (`DashPathEffect` en `TftRoutePaint.drawTracks`, el
paint se limpia después), Google (`PolylineOptions.pattern` en `MapRouteOverlay`) y la carta OSM
del móvil (`setDashPathEffect` en `PhoneOsmTrackLayer.paintFor`, que mapsforge 0.25 sí expone).
El color `ROAD` sigue existiendo por decisión del D5 («la track se lee como carretera»); el
discontinuo es lo que la separa de la ruta, que va llena. Test: `TrackStylesTest`.
**[campo]** ver las tres superficies con una track sembrada.

## Guía turn-by-turn desde track (2026-12-29, Todo §3.2)

La fila de cada track lleva ahora `Seguir`/`Dejar` (clave `trk/follow::$id`,
`RemoteUiTrackKeys`): al seguir, `TrackGuideStore` publica la track y `TrackGuideWatcher` la
alimenta de GPS; la carta del móvil cuelga del stack de guía (`TrackGuideCard`, receta C) el
giro que viene con su distancia a lo largo del track. La geometría vive en `TrackGuide` (pura:
giros de `RoadbookGen`, metros de `Geo.meters`, distancia **del punto más cercano del track** al
giro: con tracks densas el error es un tramo) y en `TrackGuideStore` (mesa única, norma dura 3);
las puertas dicen sus líneas en el área `tracks` (norma dura 5). **Decisión**: la guía sale del
propio track, no de Valhalla como sugería `docs/dmd2-gap.md` §3.2 — es lo que hace DMD2, funciona
sin servidor y no depende de red; el riesgo de Valhalla (dependencia online) desaparece. La TFT no
pinta esta carta todavía (lote siguiente). Tests: `TrackGuideTest`, `TrackGuideStoreTest`.
**[campo]** seguir una track sembrada y leer el giro en el stack.

**G3 (TFT)**: la cabecera de la TFT (`TftGuidance.render`) pinta el giro desde track mientras
`TrackGuideStore` tiene track activa y el SDK no guíe: glyph de `RoadbookGen.arrow`, «giro en
X» y la `label` de la fila; la banda de llegada queda cerrada (no hay ETA que anunciar) y el
cambio de fuente se dice en el log con el área `TFT` (norma dura 5). `TftPanelWire` colecta
`activeId` y `step` para repintar cabecera y bandas (norma dura 3: la misma mesa que el móvil).
**[hardware]** overscan de la cabecera en la Kove física.
