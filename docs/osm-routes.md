# Rutas de OSM: el decodificador, la familia de rutas, y la guía del router sin SDK

Tres puertas que viven juntas: la **fila de puntos** que entra en el pintor actual
(`core/OsmRoute.kt`), la **familia de rutas** que decide el motor (`core/RouteFamily.kt`), y la
**guía del router** con su recálculo (`core/OsmRecalc.kt`).

## `OsmRoute` es la puerta de entrada del router al pintor actual

- `decode(text, name)` escoge el formato por el texto: `"type"` + `"coordinates"` es GeoJSON,
  parseado con `JsonParser`; un `<` inicial va a `GpxKml`, el dueño de KML/GPX; lo demás es polyline
  codificada. `polyline(s, precision)` escala por 10^dígitos, con `polyline6` en el nombre como
  pista.
- `publish(pts, tag)` escribe `KoveState.routeEnvelope` y levanta `KoveState.routesFrame` (la Flow del
  encuadre), así que el teléfono (`MapRouteOverlay` + `MapPreviewActivity`) y la moto
  (`TftRoutePaint` + `renderRouteCard`) la pintan como cualquier ruta del SDK, **sin licencia nueva**:
  la envelope guarda puntos `LatLng` crudos.
- **El decodificador es una sola función (`deltasOf`)**: `polyline` escala los deltas, y el test
  escribe los mismos deltas que lee la app. **El `LatLng` del SDK topa la latitud a ±90**, así que el
  síntoma de campo de una precisión equivocada es una ruta aparcada en el polo (una carretera de 6 km
  leída como 60 km). El test fija la escala sobre los deltas, no sobre el `LatLng` topado.
- **GeoJSON es `[lon, lat]`** (el estándar), y GPX/KML son atributos `lat`/`lon`: cada formato lee su
  orden con su decodificador, y la altitud se ignora (`[lon,lat,alt]` es legal). `points(pts)` da
  `lat to lng`, el tipo que consumen `MapCentre.frameOf` y `MapRouteOverlay`.
- **El fichero se lee y la carta se escribe por puertas separadas** (Todo T1.1): `GpxKml.importStops`
  lee el fichero (nombre con `OpenableColumns.DISPLAY_NAME`, tope 5 MB, fuera del hilo principal) y
  `GpxKml.stopsOfText` parsea, simplifica, registra las `coord:` y publica la envelope **sin escribir
  la carta**; la escritura pasa por `RouteOps.appendStops` (añadir) o `RouteOps.replaceRoute`
  (sustituir), así que el log nombra quién escribió. Dos puertas la usan: el selector de la app y la
  actividad exportada `ShareImportActivity` (compartir desde WhatsApp/Drive/Maps y abrir un GPX:
  confirma **Añadir / Sustituir / Cancelar** antes de tocar la carta, y una rotación no reimporta).
  El texto no-XML se manda a `OsmRoute`, así que la importación acepta `.geojson` / `.polyline` /
  `.txt` junto a `.gpx` / `.kml` (el parser también lee `rtept`, no sólo `wpt`/`trkpt`), y las
  carreteras importadas siguen viviendo en `RouteStore` (`rememberCoord`) y bajo *Limpiar rutas*.
  Un fichero inválido se pinta como «no se pudo abrir» sin lanzar (`GpxKmlTest`).
- **La ida y vuelta del GPX es código puro** (Todo T0.1, `GpxKmlTest`): `RouteStore.exportGpx` escribe
  con `GpxKml.buildGpx` (`creator="KoveNav"`, los puntos como `wpt` **y** como `trkpt`, porque hay apps
  que sólo leen tracks), y reimportar ese export pasa por `parseKoveNavGpx`, que lee **sólo los `wpt`**:
  las mismas paradas, no dobladas. Los nombres con `& < > "` sobreviven al escape, y la prueba JVM
camina el mismo código que la app (`XmlPullParser` necesita Android, la lectura KoveNav no).
- **Las paradas importadas llegan al SDK como coordenadas** (Todo T0.2, `RouteImportTest`): los ids
  `import:fichero:i` de antes **no son** place ids de Places — el builder del SDK acepta cualquier
  cadena no vacía, pero el backend del routing no las resuelve y la guía perdía las paradas
  importadas. Ahora `GpxKml.routeOf` da a cada punto la clave `coord:lat,lng` de un pin del mapa
  (`GpxKml.coordId`, escrita con `Locale.US`: en un móvil español `"%.5f"` partiría la clave en
  cuatro trozos y `coordPin()` daría null), con el nombre del punto en `primary`; `destinationsOf`
  manda así `placeId = null` + el `LatLng`. Una vuelta cerrada (inicio = fin) **no lleva claves
  duplicadas**: el punto que repite coordenadas de uno previo se cae en la importación (la anilla y
  el `✕` clavean por place id), sin sufijos en la clave — `coordPin()` exige exactamente `lat,lng`.
  La carretera pintada (la envelope) conserva **todos** los puntos simplificados, incluido el de
  cierre. Las entradas `import:` guardadas antes del arreglo se migran a `coord:` al cargar
  (`RouteStore.migratedId`). El SDK no publica cuántas paradas admite (javadoc 8.1.0), así que un
  track largo simplificado dispara una **línea de aviso** al rider al importar (`manyStopsLine`,
  umbral conservador 25), no un fallo silencioso.
- **Guiar una carretera OSM necesita sus propios pasos (próxima fase)**: el `Navigator` del SDK no
  puede guiar una carretera que Google no calculó, así que esa guía corre con el turn-by-turn del
  router (OSRM/Valhalla `maneuver`/`distance`/`instruction`) por `StepsDataService`/`TtsQueue`, con la
  cámara heading-up de `CameraMirror`. **Prueba física requerida**. Y la capa de teselas de Google no
  dibuja la cycleway por la que corre la carretera: la capa visible para esas carreteras es la
  decisión de capa licenciada de `docs/tft-tiles.md`.

## Familia de rutas: ONROAD es el SDK, OFFROAD es el router

- **La fila de Ajustes `Rutas solo por caminos legales` es la puerta del motor, no un filtro de
  carreteras.** Off = `ONROAD` (el Navigation SDK enruta y guía el asfalto que la app siempre ha
  usado). On = `OFFROAD` (`costing=motorcycle` en Valhalla, el único motor que pone un `track` y un
  camino legal en la carretera). Sustituye el viejo interruptor **Guía OSM (router)**
  (`KEY_OSM_GUIDE` / `KoveState.osmGuiding`: borrado; una pref vieja no hace que una ruta del SDK
  pregunte al router), persiste como `KEY_LEGAL_PATHS`, y
  `KoveState.setLegalPathsOnly(on, from)` escribe **una** línea por cambio, así que el log dice el
  motor en las palabras que el rider lee, no un flag.
- **Los knobs del servidor público se midieron, y los knobs no están ahí**
  (`tmp/probes/2026-11-21-osm-offroad`): OSRM público responde `400 InvalidQuery` a cada knob de
  exclusa (`exclude_av`, `exclude_features`, `exclude_preset`, `access`, `surface_type`), Valhalla
  público **ignora** `excludes`, `melexclude` y `exclude_unclassified` (Valladolid→Zamora responde los
  mismos 104,2 km / 4157 s con todos), y `max_alternates=3` / `alternatives=3` responden **una** ruta.
  El único knob que el servidor contesta es `costing` (Potes→Espama: auto 85,8 km, motorcycle 88,3,
  bicycle 23,5, pedestrian 29,7), así que `OFFROAD` es un interruptor de **perfil** y la tabla de
  carreteras es la leyenda.
- **Segundo mando medido el 2026-12-29** (`tmp/sweeps/2026-12-29-offroad-autovia`): el rider leyó la
  ruta OFFROAD de campo («va toda por autovía») porque para una moto la autovía es legal y el
  perfil `motorcycle` la usaba. El servidor público **sí** contesta `costing_options`:
  `motorcycle.use_highways=false` cambia la misma fixture Valladolid→Medina del Campo de
  58,5 km / `has_highway=true` a 35,1 km / `has_highway=false`. `OsmValhalla.bodyOf` lo manda con el
  perfil motorcycle; el caso de campo (origen actual → Traspinedo) pasó de 41,6 km · 44 min por A-6
  a 52 km · 92 min por carretera convencional (la TFT del banco lo pintó con 50,7 km · 85 min).
- **Tercer mando medido el 2026-12-29, el que manda el rider** (`tmp/sweeps/2026-12-29-offroad-autovia`):
  «no veo que la ruta sea por caminos, sino que va por carreteras». Fixture real Fuensaldaña→Traspinedo
  (valhalla1): moto + `use_highways=false` 50,8 km · 86 min, y sólo el 24 % de su forma a <300 m del
  track del rider; moto base 45,5 km · 42 min (100 % del track: es su track de carretera); **bicycle
  35,2 km · 133 min** (43 %), el perfil más quieto que contesta el servidor. `use_tracks` responde con
  la misma ruta (ignorado) en moto y en bicycle. Decisión: **OFFROAD pide `costing=bicycle`** (el
  default de `OsmValhalla.bodyOf`); `motorcycle` queda como perfil explícito con su `use_highways=false`.
  El servidor público no obedece exclusas de clase: la leyenda sigue siendo la tabla de carreteras, y
  para exclusas de verdad haría falta un Valhalla propio (`docs/offline-maps.md`).
- **Los 4 tipos de ruta son knobs del SDK, así que en OFFROAD se pintan apagados con el motivo
  escrito**: `RouteFamily.typesEnabled(legalPathsOnly)` es true sólo para el SDK,
  `reasonDisabled(true)` es
  `el servidor público de rutas ignora las exclusas, sólo cambia el perfil de coste`, y `onRouteType`
  de `MainActivity` **no** persiste una pref para una fila que no puede cumplirse (un knob que sólo
  falla no es un control del rider, y una fila apagada que escribe una pref es una mentira en el
  paseo).
- **La tabla de carreteras es la leyenda de legalidad del rider, escrita con el motor.**
  `RouteFamily.ROAD_SET` es el set que usa la carretera; `PATH_SET` marca lo que **no es legal para
  una moto en España** (`cycleway`, `path` sin access, `pedestrian`, `footway`, `steps`, `bridleway`,
  `access=private/no`). La fila de Ajustes escribe los dos sets y `RouteFamily.labelOf(on)`. La tabla
  no es una petición de exclusa, porque el servidor no la obedece.
- **El modelo de filas es uno para el teléfono y la carta pintada de la Kove**:
  `RouteFamily.rowsOf(...)` responde `RouteRow(index, km, min, label, active)`; una fila ONROAD es un
  tipo de ruta que el SDK contestó (km y minutos), una fila OFFROAD es
  `camino del router (N km de camino)` (`N` = `plan.roughKm`, los km de carreteras `rough` que el
  router publicó), `●` marca la fila que el rider tocó (`KoveState.selectedRow` / `setSelectedRow`,
  registrado por el core), y `RouteFamily.rowLabel` es la etiqueta que imprimen el teléfono y la Kove.
  Hoy OFFROAD pinta **una** fila; las claves, el anillo y la carta están listos para N filas
  (`card/alt::<n>`, `docs/route-card.md`).
- **`core/OsmValhalla.kt` es el decodificador de Valhalla** (`OsmSteps.decode` tiene forma de OSRM y
  no puede leer esta respuesta): `shape` es **por leg**, `begin_shape_index` / `end_shape_index` apuntan
  dentro de ese leg (inclusive), `length` es **km**, `time` es **segundos**, `type` es un **entero**
  (`TYPES` mapea los enteros medidos a los nombres de OSRM para que `OsmSteps.instr` / `OsmSteps.icon`
  lean un paso de Valhalla igual), `street_names` es un **array** (`namesOf` lo une con ` · `:
  `m.s("street_names")` sobre un array es `""`, que fabrica un giro sin carretera), `language` tiene
  que estar **arriba** para la instrucción en español, y `rough` es el flag de pavimento malo que añade
  `roughKm`. La carretera de la ruta son las formas de los legs **unidos** (el leg tras una parada
  empieza en el punto donde acaba el anterior, y ese duplicado se quita: un punto repetido es un paso de
  0 m que la barra de progreso lee como un parada). `OsmRoute.encode` es el codificador del mismo
  formato (el bit de continuación `0x20` tiene que estar en cada carácter no final: escribir sólo los
  5 bits hace que el decodificador pare en el primer carácter y lea cada delta como 0, lo que pinta una
  ruta en (0,0)), y `OsmValhallaTest` construye su forma con `encode`, así que ningún fixture escrito a
  mano se oxida.
- **`Bici` está aplazado por el rider, no implementado.** La fila del vehículo (`Moto` / `Bici`), los
  umbrales de bici (radar 500/250/100 m, fuera de ruta 300 m, `speedKmh = 20`, sólo voz) y
  `costing=bicycle` **no** están en la app: hoy los dos motores ruedan como `Moto`. El SDK no puede
  guiar una bici (`TWO_WHEELER` responde `NO_ROUTE_FOUND` fuera de EE. UU., medido en
  España/Andorra), así que una bici necesita guía, carta, voz y cámara propias de la app, y
  `Rutas solo por caminos legales` tendría que quedar off en `Bici` (una bici no es legal en un camino
  legal para una moto).
- 9 pruebas (`RouteFamilyTest`) + 7 (`OsmValhallaTest`): el motor y las etiquetas, los 4 tipos como
  knobs del SDK y su motivo de apagado, las filas ONROAD en el orden que el rider lee (los minutos son
  enteros `seconds / 60`: 2890 s = 48 min), la fila OFFROAD y sus km `rough`, el pulse de la fila
  (tacto + motor), la carta vacía, la línea de log del motor (una por cambio), el corte del leg
  (2 + 3 − 1 = 4 puntos, sin hueco), el español que escribió el servidor, la petición `bodyOf`
  (`motorcycle` / `es` / `km` / `max_alternates`), y la forma de 6 dígitos que va y vuelve.
- **Prueba física requerida**: OFF off → el SDK enruta y guía; ON on → `Calcular` pide Valhalla, la
  carta pinta `camino del router`, `Seguir` arranca la guía del router con el teléfono dormido, la Kove
  pinta `card/alt::0`, y `KB/s entregados` se mide con `tools/fps.ps1`.

## Guía OSM (router propio, sin SDK): el interruptor, la guía en marcha y el recálculo

- **`legalPathsOnly` es el interruptor de Ajustes, `osmRiding` es la guía en marcha.** Un solo flag no
  era lo mismo: con el interruptor on, el rider pulsa `■` y `Calcular`. El interruptor se queda on (es
  un ajuste, `Calcular` sigue preguntando al router), pero el latido de 1 Hz, el collector `osmCam` de
  `MapPreviewActivity` y el icono del manillar leen `osmRiding`, que `OsmNav.start` levanta y
  `OsmNav.stop` baja. Con el flag único, `■` dejaba la guía parada **y el flag on**: la cámara seguía
  mirando la carretera de una guía parada, y `Calcular` pedía al router una ruta que el rider no guiaba.
  `startOsmRide` se llama **antes** de `OsmNav.start`, así que no existe estado transitorio (`stop`
  baja `osmRiding`).
- **Detectar no es recalcular.** `OsmGuide.offRoute` (los mismos 1 km que `RadarWatch`) avisaba, y la
  guía seguía hablando las palabras de una carretera que el rider ya no sigue, con la TFT pintando la
  línea vieja. `core/OsmRecalc.kt` es la regla, `OsmNav.tick` la ejecuta: **8 s sostenido** fuera de la
  línea antes de pedir (`OFF_S = 8`), y **ninguna re-petición en 120 s** (`REASK_S = 120`), porque el
  hotspot del manillar es la batería de la bici, que es la batería de la app.
- **La recálculo empieza en el rider.** Primer waypoint es la posición, después las paradas **por
  delante** en el orden de la ruta (proyectadas sobre la línea; las de detrás caen, y la parada bajo el
  rider cae porque su primer leg es 0 m), y **el destino se conserva** incluso cuando su proyección cae
  fuera de la ventana corta de 0,3 km: la ventana corta es lo que se recalcula, no lo que se pide.
  `OsmRecalc.stopsOf` proyecta sobre `plan.pts` con los mismos km de `RoadPois.projectFull` que la
  barra de progreso.
- **La memoria son latidos de la guía, no el reloj del sistema.** `tickSecs` cuenta el latido de 1 Hz,
  `start(plan)` borra la memoria, y la **firma del plan** (`steps:metres:first:last`) abre una memoria
  nueva. Los metros y los pasos solos no separan dos carreteras paralelas: una copia del fixture 2,5 km
  al este tiene los mismos pasos, los mismos metros y los mismos giros, y es un plan nuevo. Los
  extremos están en la firma porque los extremos son lo que cambia cuando la carretera se mueve.
- **`updatePosition` del SDK no corre en la guía OSM, así que la posición del rider tiene que ser el
  centro de la cámara.** `osmCam` pone la cámara heading-up con el `bearing` proyectado; el SDK no tiene
  ruta que guiar, así que nada mueve la cámara con el rider. **Prueba física requerida** (guía en
  marcha, teléfono dormido, pantalla de la Kove): la cámara tiene que seguir al rider, no a la carretera.
- **La puerta la bloquea el keyguard, no el código.** La sesión del 2026-11-20 tenía el teléfono
  bloqueado a mitad de la corrida (`isKeyguardShowing=true`) y los taps caían sobre el keyguard: el
  **200** del HTTP del router y el arranque de `Seguir` siguen sin medirse. Hacen falta los dedos del
  rider (el 403 del `User-Agent` de Java se arregló en `5e7def5`, y la petición lleva el
  `User-Agent` de la app).
- 9 pruebas (`OsmRecalcTest`, 201 en total): el latido no pide hasta el sostenido, no repite en 200 s,
  el rider es el primero, las paradas de detrás caen, el destino se conserva, la firma cambia con una
  carretera paralela, una guía nueva borra la memoria, y el primer latido no se salta. La lista de qué
  fija cada clase está en `docs/testing.md`.

## L3: el router en el teléfono (BRouter in-process, T4.4)

OFFROAD dejó de depender del servidor público el 2026-12-30 (b43). `core/BRouterLocal.kt` corre
**BRouter** (`brouter-core` v1.7.11, MIT; los jars suman 320 KB y ahora son `implementation` en
`main`, no `debugImplementation`) **in-process**, sobre los `rd5` de la zona: no hay servidor, la
carta se calcula en el Redmi y la línea de log dice cuál motor contestó.

**La puerta.** `OsmRouter.request` pregunta primero al motor local cuando `BRouterLocal.ready(dir)`
— el directorio `files/brouter/` con los `rd5` de la zona, un perfil `.brf` y su `lookups.dat` —;
si la zona no está (o el motor no encuentra camino) se cae al Valhalla público de siempre, con su
línea de log. Una línea por puerta (norma dura 5): `router: camino del motor local: N puntos ·
K km` o `el motor local no encontró camino (…): se pide al router público`.

**Los datos los empuja el banco, no la app.** Castilla y León = `W5_N40.rd5` + `W10_N40.rd5`
(32,3 MB **con elevación SRTM**), generados con el `brouter-map-creator` oficial desde el
extracto geofabrik; la receta exacta y las medidas viven en
`tmp/sweeps/2026-12-29-router-en-dispositivo/notes.txt`. El perfil viaja con sus `lookups.dat`
porque BRouter los lee del directorio del perfil.

**Las maniobras se sintetizan de la geometría.** El core contesta una pista, no pasos:
`BRouterLocal.maneuverIndices` corta la línea donde el rumbo gira más de 35° dejando 60 m entre
vueltas, y `planOf` parte la línea en `OsmStep` (depart / turn / arrive) con el nombre de vía
**vacío**: la carta y la voz leen el mismo plan que leerían de Valhalla. La limitación queda
escrita a propósito: la voz dice «gira a la izquierda», no «en la calle X», hasta que un perfil o
un servidor nombre las vías.

**Medido.** Redmi, ruta en frío 4,4 s con heap 7 MB (rd5 propios con SRTM frente a 7,8 s / 12 MB
de los comunitarios de 88 MB); integración en campo de banco 2026-12-30: `Calcular` OFFROAD →
`router: camino del motor local: 969 puntos · 36 km` (b43). La guía corre por `OsmGuide` como
cualquier plan: el core no cambia la guía, cambia quién contesta.

**La TFT ya pinta la carretera del core** (L3c, banco 2026-12-30): el pintor lee
`routeEnvelope`/`osmPlan` sin distinguir motor, así que la pista del core entra sola; la sonda
`pintado: ruta TFT: road 969 · ahead 969` y el frame de `tmp/field/2026-12-30-l3c-tft/` lo prueban.
Queda [campo] OFFROAD con moto y TFT física.
