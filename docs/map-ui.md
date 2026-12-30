# La columna de búsqueda del mapa y los huecos del techo (`PhoneMapScreen`)

El mapa tiene **un hueco arriba a la derecha** (tejas `🗺`/`🛣`), **una columna de búsqueda**
(pill + chips + resultados), **una columna de tejas a la derecha**, y **una carta de guiado arriba a
la izquierda**. La regla de qué llena el hueco vive en `KoveState`, nunca en un layout de Compose:
el teléfono y el panel pintado de la Kove pintan las mismas Flows, y una regla escrita en Compose
dejaría dos paneles en un solo hueco en la pantalla de la moto (`PanelSlotTest`).

## La columna de búsqueda (pill + chips + resultados)

- **La pill es la puerta de la fila de chips de paradas, y la superficie sólo existe con la carta
  vacía.** El toque de dedo en la barra abre la fila, `●` en la pill anillada del móvil la abre, y
  `●` en la pill `P` de la columna pintada de la Kove la abre: **una superficie, una llave** (regla 2).
  La teja `📍` salió de la columna de tejas: una teja que abría una fila colgada de la pill era la
  **segunda** llave de un solo estado, y la fila sólo se abre mirando la barra. La puerta **abre**
  (tocar con la fila abierta no la cierra: el toque que enfoca el teclado es el toque que el rider
  hace para corregir lo que dictó), y la puerta que cierra es la `✕` del final de la fila
  (`CHIPS_CLOSE`) y `● doble` de la escala de escapes.
- **El gate es la regla del rider (2026-11-23): *con la ruta cargada la búsqueda no debe aparecer,
  aparece cuando no hay ruta cargada*.** Vive en `core/SearchRules.kt` (`visible(routeSize, navRunning)`
  = carta vacía y sin guía), y la escriben las dos superficies: el móvil **no compone** la pill, los
  chips y los resultados, y el panel pintado pone `GONE` los tres contenedores a la misma vez, así que
  la llave `P` sale del anillo (un ancestro `GONE` no está en la TFT, `PanelRing.visibleInOverlay`) y
  `▲▼` nunca cae en una llave sin nada detrás. Guiando la carta está cargada por definición, así que la
  búsqueda **no** se pinta guiando: `＋`/`🏁` a mitad de ruta salen con la superficie, y el camino del
  rider es `■` (parar) → `Vaciar` (la carta queda vacía) → la búsqueda vuelve. `RouteOps` cierra la
  superficie al escribir un stop (regla 6), porque una lista sin puerta es la lista fantasma que el
  rider no puede leer ni pulsar, y `togglePois` **rechaza** la pulsación con la carta cargada y lo dice
  en el log: `la carta tiene N paradas: la búsqueda no se abre desde la pill del móvil (Vaciar la carta
  es la puerta)`.
- `SearchPill` publica la puerta dos veces: el `Box` de la pill es `clickable` (el toque en la
  barra) y el `BasicTextField` publica `onFocusEvent` (el toque que enfoca el teclado), y las dos
  van a la misma puerta, `openChips`, que **sólo abre** (`KoveState.togglePois` es el estado
  compartido con la Kove, y el log nombra la superficie: `la pill del móvil` / `la TFT`).
- La superficie entera cuelga de la ranura `MapTopBand.SLOT_SEARCH_PLANNING`, medida y no
  presupuestada: al escondela, `DisposableEffect` **limpia** la ranura, la banda del cámara devuelve
  la pantalla y la ruta se encuadra en el área que el rider ve, no debajo de una lista que no se pinta.
  La carta de radar sigue avisando (la vigilancia de 1 Hz, la voz, la vibración y el HUD de la Kove no
  son UI), y `● doble` de la escala de escapes **no** cierra una superficie que no está en la pantalla
  (`PanelSlotTest`).
- La pill, las tejas rápidas y las cartas de resultados comparten **un solo hueco** con el panel de
  capas (`KoveState toggleLayers` / `searchTakesPanelSlot`), y viven en **un solo
  `BoxWithConstraints`** debajo de la pill, así que `maxWidth` es la anchura que realmente tienen
  (la pill sola nunca la reporta: su texto es fijo).
- La columna derecha de tejas manda el borde derecho, así que la columna de búsqueda reserva el
  **rail** (`12 dp + teja + 8 dp`, del mismo `tile` que calculan las tejas) **una sola vez**, en
  ese contenedor — nunca otra vez por fila o por chip. Aplicado dos veces, las cartas pagaban dos
  rails y la columna de letras se quedaba en ~49 dp y se plegaba en una tira vertical de letras.
- `rowSearchPhoto(maxWidth)` decide el cuadrado de foto de la fila por la anchura en la que se pinta,
  con un **suelo de 150 dp para las palabras** (lo único que no se paga encogiendo una letra): 52 dp
  sólo en filas anchas, 40 dp en tamaño medio, **0 dp** en un teléfono de 360 dp. **Las tejas `＋ 🏁` de
  la fila salieron con la superficie**: el `＋`/`🏁` era la puerta de una ruta cargada, y la búsqueda no
  existe con la carta cargada ([SearchRules]), así que la fila sólo lleva el título y el texto. La carta
  del lugar **no** es una teja: **el título es un enlace** (azul, subrayado) que trae y expande la carta
  en la fila; la teja `★` está fuera. Las cartas conservan anchura fija (`fillMaxWidth` + `weight(1f)`
  en el texto) para que los taps caigan en una columna; los nombres largos usan `maxLines = 1` +
  `Ellipsis` (una información = una línea), y el enlace del título abre la carta entera.
- ids de anillo de la fila: `resRow` / `resCard` (el enlace del título lleva `resCard`; `●` añade el
  sitio a la carta, que es lo que la fila hace con la carta vacía). `resAddStop` y `resFlag` **se van**
  con la superficie de búsqueda, y `tools/ring-keys.ps1` bajó a móvil **43** / TFT **38**.

## El hueco de arriba a la derecha: dos puertas, exclusividad en `KoveState`

- El hueco guarda **dos tejas** (`🗺` capas, `🛣` rutas) y el **inquilino** de la fila de chips
  (`poisOpen`), cuya puerta es la pill; la exclusividad mutua está en
  `KoveState` (`toggleLayers` / `togglePois` / `searchTakesPanelSlot` / `escapePanels`). El inquilino
  sólo está en la casa cuando la carta está **vacía** ([SearchRules]), así que `searchTakesPanelSlot`
  devuelve sin cerrar nada cuando la superficie no está en la pantalla.
- `toggleRoutes` sigue tomando el hueco en el mismo estado: abrir `🛣` cierra `🗺`, la fila de chips y
  la búsqueda escrita (las filas de la carta y el panel de capas no pueden cubrir el mapa a la vez), y
  cerrar `🛣` es un cierre simple que conserva el texto escrito.
- La fila de chips **no** es una acción de la carta de ruta: abrirla cierra el bloque de rutas, y `🛣`
  no abre capas, filas POI, chips de categoría POI, textos de ayuda, filas de radares, censo de
  radares, vigilancia de radares ni ninguna otra UI de POI. La carta de ruta tiene sólo acciones de
  ruta: `Calcular`, `Seguir`, `Vaciar`, filas de paradas, y las filas de rutas cuando el bloque está
  abierto. La superficie de POI es la UI de búsqueda/paradas, no la carta.
- La escala de escapes (`● doble`) empieza en el bloque de rutas de la carta, sigue en la carta de
  ruta, sigue en `🗺`, y acaba en la UI de paradas entera — **sólo si la superficie está en la pantalla**
  ([SearchRules]): cerrar una lista que el rider no ve no es cerrar nada, y el peldaño se salta.
- **El botón atrás de Android es la misma llave que `● doble`**: `RemoteUiScreen` (de
  `ui/RemoteUiCompose.kt`) pone un `BackHandler` que corre `RemoteUiFocus.escape`, la escalera de la
  superficie que está en front. El mapa cierra sus paneles antes de volver al menú, el menú cierra el
  log expandido y la subpantalla antes de la raíz, y en la raíz del menú la app **se minimiza con la
  actividad viva** (`moveTaskToBack` en `MainActivity.onBack`): el espejo, la navegación y el log
  siguen vivos, y el rider recupera la misma forma desde Recientes.

## La columna de tejas de la derecha

- La columna conserva **6 tejas planeando / 7 guiando** (`N ◎ + − 🗺 🛣`, más `■` guiando), y
  `btnBlock = 44.dp * tiles + 8.dp * (tiles - 1) + 120.dp + 96.dp` se calcula con las tejas que la
  columna tiene realmente en el modo. `🛣` se pinta en los dos modos: cambiar de ruta a mitad de la
  ruta es el sentido de la puerta. **`📍` no es una teja**: su llave es la pill, y la columna pintada
  de la Kove pinta la misma (`renderTiles` y la pill `P` de la columna), así que `tools/ring-keys.ps1`
  sigue viendo una llave por superficie (`MapCentreTest` fija que `📍` no está en la columna). La pill
  pintada se paga el gate de [SearchRules]: con la carta cargada está `GONE`, y su llave `P` no entra
  en el anillo.
- La regla de color es **semántica**, no decorativa: `▲` es acción cian, `N` / `◎` son
  atención amarilla, y `■` es `pal.danger` (rojo CartoDroid) en el teléfono y `KovePalInt.danger`
  en el panel pintado. Un botón de parar no es una acción cian.
- `●` largo cicla `UI` → `MAP_ZOOM` → `MAP_PAN` → `UI`; en `MAP_PAN` las `▲▼◀▶` panean y `●` no
  hace nada. Los largos de `◀` / `▶` arrancan y paran la guía, así que `■` se queda en la columna de
  tejas como puerta visible de parada, no en el footer del SDK.

## La banda de arriba se mide, no se presupuesta

`MapTopBand` (core) es el borde de abajo, en px, de lo más alto que el teléfono cuelga del techo.
Cada contenedor de arriba de `PhoneMapScreen` publica su `boundsInRoot().bottom` por
`onGloballyPositioned`, con la ranura `panel` / `search-planning` / `search-guiding` / `guidance` /
`radar` / `sdk` / `line`; la ranura se borra con `DisposableEffect` al salir el contenedor de la
composición, y la banda es el **max** de las ranuras. `heightIn` coloca el panel (mide menos que su
presupuesto cuando hay pocas filas), y la lista de resultados crece con las filas que llegan.

**Las rutas no son una banda de arriba**: `🛣` abre el bloque dentro de la carta, que cuelga del
fondo (`docs/route-card.md`).

## La carta de giros la pinta el SDK, no la app

La app **no** dibuja su propia carta de giro en el teléfono: el panel de navegación del SDK
(cabecera de giros y carta de ETA) es el panel de guía del teléfono, y la app no lo copia ni
lo sustituye. La TFT tiene su propio panel de guiado (`TftGuidance`, que lee `KoveState.tbt`),
que no depende de este stack. Lo que queda arriba a la izquierda del teléfono es la **carta de
radar** de `PhoneGuidanceCards.RadarCard`:

- `RadarCard` cuelga de la ranura `guidance` de la banda medidora (`MapTopBand`), debajo de la sala
  `KoveSize.SDK_TOP` (64 dp) que la app deja a la carta del SDK.
- La carta de giros del SDK es una pared medida (`wireSdkBandWatcher`), ver `docs/nav-sdk.md`.
- `startGuidance()` pone `KoveState.navRunning` en true **de inmediato**, así que la columna
  derecha pinta `■` (`TILE_STOP`, la puerta compartida) desde el primer segundo.

## El hueco `map`: Google o la carta OSM (P4b + P5a)

El conmutador de Ajustes (`MapSource`, P4b) decide qué pinta el hueco `map` de la carta del móvil:
la `NavigationView` del SDK mientras diga Google, y la carta descargada cuando diga OSM. La regla
vive en los stores (`MapSourceStore.source` + `OfflineMapsStore.library`), no en el layout: el
`AndroidView`/`PhoneOsmMap` sólo lee los Flows (norma dura 3). Con OSM, `ui/PhoneMapOsm.kt` aloja un
`MapView` de Mapsforge con el mismo `.map` y el mismo tema (OSMARENDER) que la TFT, siguiendo
`KoveState.position` — el punto pegado a la carretera, el mismo que mide el radar — a z15:
**la carta gira con el rumbo del GPS crudo, con guía o sin ella** (decisión del rider 2026-12-26,
que canceló la 5a «norte arriba fuera de guía»: sin destino, con seguimiento, la carta no giraba):
el rumbo manda el GPS cuando trae rumbo válido (a paso de andar o más); parado, o con un proveedor
que no manda rumbo, con guía gira el rumbo de la ruta sobre el punto proyectado (`onRouteCourse`,
sólo con el rider pegado a la ruta) y sin guía se conserva el último rumbo válido; la vista gira a
−rumbo porque el lienzo de Mapsforge gira horario con `rotation.degrees`, y el espejo lleva el
rumbo, no la rotación cruda. El icono del rider (`ui/PhoneOsmRiderLayer.kt`) lleva **flecha**
cuando el GPS trae dirección — el mismo chevron de la tabla (`PositionArrow.SHAPE`), girado al
rumbo en el espacio de mundo — y queda en punto sin ella. Sin zona
descargada la sala muestra la palabra suave y una sola línea de log (`mapa:`),
porque el aviso contextual ya lo dio Ajustes al conmutar.

El botón «norte» del raíl es un **bloqueo** (`KoveState.northLock`, 2026-12-23): mientras está
activo la carta se queda con el norte arriba aunque el GPS siga mandando rumbo —medido antes:
el efecto del rumbo pisaba el norte en el siguiente fix y el botón «no se quedaba»—. El botón
de centrar (◎) suelta el bloqueo y devuelve la carta al rumbo del GPS. Las dos puertas escriben
su línea de log (`mapa:`) y el bloqueo vive en `KoveState`, no en el layout (norma dura 3).

Con la carta OSM el `NavigationView` del SDK no entra en la composición, así que su carta de
giros no existe: el **panel de guía del móvil es la `TurnCard`** de `ui/PhoneGuidanceCards.kt`,
colgada del stack de guía **antes** que el aviso de autonomía y la carta de radar (queja del
rider 2026-12-23: «no se muestran los paneles de guiado»). Mismas palabras que la cabecera de
la TFT (`TftGuidance`): `GuidanceArrow.glyphOf` y `RoadPois.distLabel`, y el icono por la misma
mano (`osmRiding` → icono de `osmGuidance`, si no `KoveProtocol.koveIcon`). Con Google la carta
del SDK manda y la `TurnCard` no sale: una sola puerta, sin duplicar. La puerta abre y cierra
con su línea de log (`guía:`). El banco inyecta el tbt con `DEBUG_TFT_TBT` (solo debug).

Lo que **sí** cambia con la decisión del rider de 2026-12-23 (3a y 4b): el raíl
(`onNorth`, `onCenter`, `onZoomIn/Out`) paga por `PhoneOsmControls` mientras la carta OSM está en
pantalla — norte, centrar y zoom ± sobre el `MapView`, con su línea de log («carta OSM») — y la
ruta planificada se pinta sobre la carta con `ui/PhoneOsmRouteLayer.kt`, la misma amarilla de
CartoDroid sobre caja negra y los anchos de `KoveStroke` que `MapRouteOverlay` lleva sobre la
`GoogleMap`. Las coordenadas llegan por la **misma puerta que la TFT**: `KoveState.routeEnvelope`,
la carretera que escriben `NavCoordinator` y `OsmRoute` y que pinta `TftRoutePaint` en la TFT —
`RouteStore.pointsOf` sólo tiene coords si el FetchPlace de Places las llenó, y una ruta
restaurada o sembrada sin ese fetch dejaba la carta del móvil sin línea mientras la TFT sí la
tenía (la queja del campo, 2026-12-23). El icono del rider es `ui/PhoneOsmRiderLayer.kt`: el punto
azul con anillo blanco y halo de precisión (`RiderHalo`, la tabla) que `TftRoutePaint` pinta en la
TFT al planificar.

Sin punto pegado a la carretera (el planificado no lo tiene) la carta abre encuadrada sobre los
waypoints de la ruta: el `MapView` de Mapsforge no sabe dónde está el rider y sin encuadre abriría
sobre (0,0). Cuando el punto llega, el seguimiento manda.

Lo que **no** cambia: la guía, la carta de giros, los POIs y el radar los siguen mandando el SDK y
sus Flows; el motor no cambia, cambia la cartografía de fondo. Y el bearing: **la carta gira con
el rumbo del GPS crudo con guía o sin ella** (decisión del rider 2026-12-26, que canceló la 5a
«norte arriba fuera de guía»; antes, `core/RideFix.kt: mapHeadingBearing`, la misma regla de la
flecha y del follow del panel), y el bearing que esta carta publica al espejo es su rotación viva,
así la TFT copia el giro por la puerta de siempre. El botón norte del raíl la deja a 0 hasta el
siguiente fix, igual que en la TFT.

## El pan del dedo pausa al seguidor de la carta OSM (campo 2026-12-29)

Queja del rider: «cuando estoy en el mapa de OSM y hago pan con el dedo, el seguidor se para
hasta que le vuelvo a dar al botón de seguimiento». La regla vive en `core/MapCentre.kt`
(`osmFollowStep`, pura y con test JVM): el pan **pausa** al seguidor cuando el centro de la carta
se aleja más de 40 m del rider (un pan de verdad, no el temblor del GPS); parado, la carta no se
vuelve bajo el dedo. La pausa **no se suelta sola**: el pan que se reanudaba solo era el bug de
b38; solo `◎` (recenter) rearma, y la puerta manda sobre la pausa.

La pausa vive en `core/FollowPause.kt`, no en un `remember` de la carta, porque la leen **dos**
cámaras (rider 2026-12-30: «si muevo el mapa la flecha se mantiene en el mismo sitio»): la carta
OSM y la cámara *heading-up* de la guía del router (`MapPreviewActivity`, que re-centra en cada
tick de `osmGuidance`). Con la pausa en un estado local de Compose la cámara de la guía la
ignoraba y el mapa volvía solo bajo el dedo con la flecha clavada en el centro; ahora el tick de
la guía se salta el re-centro mientras la pausa vale y el botón de centrado (las dos cartas) rearma.
Las tres puertas escriben línea de log (`carta OSM: pan del rider…`, `el boton de centrado: el
seguidor se rearma tras el pan`), norma dura 5. El cerco viejo se conserva: con ruta cargada y fuera de guía el cuadro es de la ruta, el
seguidor OSM no manda. **Verificado por el rider en el móvil (build 18, 2026-12-29)**: «FUNCIONA
ok»; la pausa hasta `◎` y la cámara de la guía pendiente, build 44 (2026-12-30).

## Comprobaciones

Tras tocar teja, bloque o filas: `powershell -File tools/ring-keys.ps1` (la carta registra
`TILE_ROUTES`, `card/calc`, `card/variants` y las filas; `PhoneGuidanceCards.kt`
se escanea por la carta de radar, que no lleva teclas propias).

**Prueba física requerida**: la carta de ruta cuelga abajo a la izquierda en la Kove (600x1024 a
320 dpi), sus filas se plegan dentro, y la línea amarilla no tiene que pasar por detrás. Las
comprobaciones de mesa (`capture.ps1`, volcado de vista) están en `docs/testing.md`.

## La carta de telemetría: `Bat`, `Aut`, `Comb`, compacta y pegada al borde de abajo a la derecha

**La petición del rider del 2026-11-27 (A35)**: una carta nueva en la vista de mapa y en la Kove, con tres
filas **parametrizables** desde un grupo nuevo de Ajustes (**Telemetría**): `Bat` (batería del teléfono), `Aut`
(autonomía de la moto), `Comb` (litros de combustible), **sin glifos** y en ese orden. La corrección del mismo
día: la carta es **compacta** (ajustada al texto, letra `KoveSp.META` monoespaciada), **sin
rótulo** (`TELEMETRÍA` no se pinta, la carta son las tres filas) y cuelga del **borde de abajo a la derecha**; la
**carta de ruta** sigue abajo a la izquierda.

- **La regla vive en `core/Telemetry.kt`** (norma dura 3): `Telemetry.ROWS` es el orden del rider,
  `Telemetry.rows(flags)` responde las filas, `Telemetry.valuesOf` indexa las lecturas por la palabra del rider, `Telemetry.rowLine` escribe `Bat 87 %`, `Telemetry.pctLabel`,
  `Telemetry.rangeLabel` (`142 km`, `8,5 km`), `Telemetry.fuelLabel` (`2,3 l`), `Telemetry.stateLine` es la
  línea de la puerta de Ajustes, y `Telemetry.paintLine` la del pintado. La carta del teléfono
  (`ui/PhoneMapBands.kt`, `TelemetryCard`, `koveCard` + `KoveType.meta`) y la **panel pintado** (sin rótulo)
  (`TftPanelRender.renderTelemetry`, `skin.sp(KoveSp.META)`) pintan la misma regla: no hay un segundo Flow.
- **Banda de abajo, medida** (norma dura 4): la carta publica su top en `MapBottomBand.SLOT_TELEMETRY` desde el
  `Alignment.BottomEnd`, y la carta de ruta publica `SLOT_ROUTE_CARD` desde el `Alignment.BottomStart`. La banda es el **min** de los dos, y la cámara paga la franja entera
  (`applyMapPadding`, `MapCentre.*PaddingPx`). En la Kove la franja la mide `TftPanelOverlay.bottomBandPx()`
  (`telemetryHpx` + PAD, o el top medido de la carta de ruta), y el **centro pintado** lo lee
  (`visibleCentre`), así que la **flecha** sube cuando la carta crece. El `bottomStrip` de 256 px es el
  fallback de la primera pasada, antes de medir.
- **Superficie de solo lectura** (norma dura 2): la carta **no registra clave de anillo**, como la **línea de
  progreso**. Las tres banderas viven en la forma Ajustes, que no se espeja, así que `ajustes/telemetry::<flag>`
  es clave de teléfono, y `tools/ring-keys.ps1` sigue verde (movil 43, TFT 38, sin clave nueva en la Kove).
- **Puertas audibles** (norma dura 5): `Ajustes: telemetría · Bat ON, Aut ON, Comb ON` por cambio de bandera,
  `telemetría: batería 87 %` por lectura, y `pintado: telemetría · N fila(s) · banda de abajo Xpx` por pintado.
- **La fuente de `Aut` y `Comb` es el BLE de la cabecera** (el hallazgo del rider del 2026-11-27, verificado
  contra `nakturk/kovemirror`): `BleClient` manda `CAR_INFO` en el handshake, la cabecera responde
  `msg_id` 10 `item` 3 con `remaining_oil` (litros) y `endurance` (km), y `BleClient.parseTelemetry` la escribe
  en `KoveState.bike`. **La carta lee la mesa, no un Flow suyo** (el bug de las dos fuentes está en
  `docs/tft-feed.md` § *la carta de telemetría pintada*). La carta **no se oculta**: con la moto apagada el rider
  ve `Aut - km` / `Comb - l` y el interruptor ON. La caza es **A35**, con `tools/tft-telemetry-probe.ps1 -Ip <hotspot>`
  (`docs/tft-feed.md` § *La carta de telemetría pintada*).
- **La batería salía `- %` siempre** (medido por el rider el 2026-11-27): `registerReceiver` devuelve la
  última entrega *sticky*, y publicar solo en el `onReceive` dejaba la carta en `-` hasta el primer cambio de
  batería. `core/BatteryReader.kt` publica **la entrega del registro** y mantiene el `onReceive` vivo.
- **El crash del 23:13 del 2026-11-27** (dos veces en la misma sesión, leído en
  `tmp/device/2026-11-27-log-telem/kovenav.log`): `java.util.NoSuchElementException: Key Bat is missing in the
  map` en `TelemetryCard`. La carta pedía `values["Bat"]` a un mapa indexado por la **bandera interna**
  `battery`. La mesa de lecturas es `Telemetry.valuesOf(battery, range, fuel)` (`core`, norma dura 3),
  **indexada por la palabra que el rider lee**, y la leen las dos superficies (`PhoneMapScreen`,
  `TftPanelRender.renderTelemetry`). `TelemetryTest` (5) fija que cada fila que la carta pinta tiene su valor en
  la mesa, y que la fila entera sale sin pedir la bandera.

## La tarjeta de vistas es la puerta del motor (2026-12-30)

El rider pidió que con carta OSM los iconos «Mapa/Foto/Híbrida/Relieve» dejaran de tener
sentido. La tarjeta de vistas (`ui/PhoneLayersPanel.kt` y el `layersCard` de
`mirror/TftPanelRender.kt`) pinta ahora dos filas nacidas de una regla pura,
`MapViews.viewsOf` (`core/MapViews.kt`, test JVM):

- **Motor**: dos claves `Google` / `OSM` con la clave de anillo `RemoteUiKeys.mapSource(..)`
  (la misma en las dos superficies, norma dura 2) y la puerta `MapSourceStore.set`, que
  escribe su línea de log. La fila de Ajustes «Cartografía de fondo» **ha desaparecido**:
  una superficie, una puerta (la descarga de zonas se queda en Ajustes → Mapas offline).
- **Vistas**: con motor Google nacen las cuatro de siempre (`Mapa/Foto/Híbrida/Relieve`,
  sus claves `CHIP_*` de siempre); con motor OSM nace **una** vista quieta («Carta OSM»),
  sin clave de anillo, porque mapsforge no pinta satélite ni relieve. La vista de Google
  se recuerda sola al cambiar de motor y volver (`KoveState.mapType`).
- La ortofoto en OSM (lote 2 del rider) entrará como `MapViewKind.ORTO`, no como motor:
  router, POI y guía siguen siendo los del motor elegido.
