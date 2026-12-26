# La carta de ruta es la única superficie de rutas (`🛣` abre el bloque de filas **dentro** de la carta)

**Hay una sola superficie de rutas**: la carta de ruta, anclada **abajo a la izquierda**, pintada
planeando **y** guiando. `🛣` sólo abre/cierra el bloque de filas de rutas **dentro** de la carta
(`Calcular` + las filas de alternativas); no es un panel del hueco de arriba a la derecha, y no
cambia el comportamiento de la carta.

## La carta la abre el rider, no la cuenta de paradas

- `RouteCardRules.visible(routeCardOpen, routesOpen)` es la puerta del rider, así que `🛣` (o
  `routeCardOpen`) pinta la carta **incluso con 0 paradas**. El bug de campo era la regla
  `routeSize > 0 && (...)`: `🛣` registraba el bloque como abierto sin ninguna superficie de carta,
  y el rider que tocaba `🛣` guiando no veía nada.
- La carta vacía pinta `la carta está vacía: un destino en la pill`, y `Calcular`, `Seguir`,
  `Vaciar`, las filas de paradas y las filas de rutas están mandadas por la cuenta de paradas
  **dentro de la carta pintada** (`calcEnabled`, `startEnabled`, `clearEnabled`), pintadas apagadas
  cuando no hay parada. **La puerta vacía es tappable**: `calcEnabled` y `clearEnabled` son `true` y la
  letra sale suave, porque la pulsación tiene que escribir el motivo (`RouteOps.calcVariants` dice
  `no hay destino para calcular rutas`, `RouteOps.clearRoute` dice `no hay paradas que vaciar`). Medido el
  2026-11-26 en el teléfono: con `clearEnabled = routeSize > 0` la puerta desactivada se tragaba el motivo y
  el log del teléfono entero no tenía ni una línea `no hay paradas que vaciar`. `Seguir` **sí** exige parada
  (`startEnabled`): la regla del producto es `Seguir` activo sólo con ruta elegida.
  `RouteCardRulesTest` fija la visibilidad con 0 paradas (`the empty card keeps the three doors of the
  head`, `empty card leaves the letters soft, and the doors answer`), y
  `CalcVariantsActiveTest` fija la carta vacía pintada y `Calcular` dejando el bloque cerrado.
  Medido el 2026-11-27 en `pbf6aeyp5p4dxss4` (`tmp/field/2026-11-27-carta-unica/`,
  `tmp/field/2026-11-27-b1-calc-tandas/notes.txt`): `Vaciar` con la carta vacía escribe
  `ruta: la carta: la carta está vacía: no hay paradas que vaciar`, `Calcular` con la carta vacía
  escribe `ruta: la carta está vacía: no hay destino para calcular rutas`, y con una parada
  `Calcular` pinta la línea de ruta (`map: línea de ruta: 7 marca(s), … -> pintada`) y `Seguir`
  arranca la guía.
- `ui/PhoneRoutesPanel.kt` está **borrado**, y `RemoteUiKeys.PREFIX_ROUTES` / `SECTION_ROUTES` se
  han ido: con dos superficies, el mismo `Calcular` y las mismas 4 filas tenían dos claves cada una
  (`card/calc` vs `routes/calc`), dos anillos, dos cartas pintadas, y `●` pulsaba la copia que el
  rider no estaba mirando.
- **La carta cargada esconde la superficie de búsqueda entera** (pill, fila de chips, resultados), que
  es la regla del rider de 2026-11-23: *con la ruta cargada la búsqueda no debe aparecer, aparece cuando
  no hay ruta cargada*. `core/SearchRules.kt` es la **única** puerta de esa superficie, y la escriben las
  dos pantallas a la misma vez (`docs/map-ui.md`): el móvil no compone la pill ni las listas, el panel de la
  Kove pone `GONE` los tres contenedores, y la llave `P` de la pill sale del anillo (un ancestro `GONE` no
  está en la TFT, `PanelRing.visibleInOverlay`). `RouteOps` cierra la superficie al escribir un stop, y
  `togglePois` rechaza la pulsación de la pill con paradas en la carta, diciendo `Vaciar la carta es la
  puerta` en el log (`PanelSlotTest` fija la regla en el estado compartido).
- **Una sola clave, el prefijo `card`**: `card/calc`, `card/variants` (la sección),
  `card/alt::<n>` (las filas, por **posición**: dos alternativas del mismo tipo comparten etiqueta,
  así que la clave es la fila que el rider tocó, no el tipo), `card-start`, `card-clear`. El
  teléfono las registra, la carta de la Kove pinta las mismas claves, y `tools/ring-keys.ps1` ya no
  tiene un árbol `routes` que eximir (el hueco teléfono-único está cerrado). `card/avisos` se fue
  con la teja `Avisos` de la carta, y `card/var::<tipo>` se fue con las filas por tipo.

## `Calcular` es acción de cabecera, y la tanda abre las filas

- `Calcular` es acción de cabecera de la carta: visible y activa con **una** parada, y la tanda abre
  el bloque de filas. `RouteCardRules` es la regla compartida: `visible`, `calcEnabled(route.size)`,
  `startEnabled(route.size)`, y `toggleRoutesOpen(routesOpen) = !routesOpen`.
- **El móvil (pedida del rider 2026-12-26)**: el «Calcular ruta» del final de «Rutas y tracks»
  (`RouteOps.calcVariants("Rutas y tracks")`) **no abre el mapa**: las filas llegan a la sección
  «Rutas calculadas» de la misma pantalla y tocar una fila la elige con la misma puerta y la misma
  clave que la carta (`card/alt::<n>`, `RouteOps.pickRow`). El tiempo en ruta se vuelve a pedir
  cuando la carretera cambia (`WeatherWatcher.load(force = true)`), así que la previsión describe la
  ruta elegida, no la anterior.
- `RouteOps.calcVariants("la carta")` es la puerta del teléfono, y `TftUiOps.calcVariants("la TFT")`
  es la misma puerta en el anillo de la Kove. La carta se dibuja cuando `RouteCardRules.visible(...)`
  es true, así que `Calcular` sale en la cabecera sin `🛣` siempre que hay una parada; sólo `busy`
  desactiva la fila de `Calcular` mientras corre la tanda del SDK, y la carta vacía registra
  `la carta está vacía`. `Calcular` llama a `KoveState.openRoutesBlock`, así que las 4 filas (km,
  minutos, `✓`) se pintan según contestan: `🛣` es la puerta de visibilidad que **cierra** el
  bloque, no la tanda, y la tanda nunca cierra lo que ha abierto. La apertura del bloque conserva la
  exclusividad de `🛣` (`🗺` y la UI de paradas entera ceden el hueco).
- **La fila lleva su puntuación de curvas** (Todo T3.3): detrás de los números, ` · N°/km`
  (`RouteFamily.curvinessSuffix`, grados de cambio de rumbo por km, `core/Curviness.kt`; los giros
  de cruce no cuentan). La puntuación se calcula **una sola vez** al capturar la geometría — la
  sonda del SDK (`routeProbe` → `RouteVariant.curviness`) o el decodificador de Valhalla
  (`OsmPlan.curviness`)—, y las **dos superficies pintan la misma palabra** en la fila y en la
  etiqueta del anillo (`card/alt::<n>`, sin claves nuevas). Una geometría no medible deja la fila
  sin puntuación: nunca un número inventado. No hay opción «ruta con curvas» en el SDK: sólo se
  puntúa y se elige. El servidor público de Valhalla contesta **un solo camino** (medido
  2026-12-23, `tmp/probes/2026-12-23-valhalla-alternates`), así que la fila OFFROAD de hoy no
  compara con nada; los `alternates` ya se decodifican y puntúan (`OsmAlternateRoute`) para una
  instancia que conteste más de uno.
- `Seguir` (la etiqueta corta, no `Seguir ruta`) arranca la guía desde la carta, y **cierra** la
  carta: `RouteOps.guide(..., closeCard = true)` pone `KoveState.routeCardOpen` y `routesOpen` a
  false. La parada que `●` escribe en una fila de resultados (`RouteOps.insertStopInRoute`, la puerta con la
  carta **vacía**, `SearchRules`) recalcula la guía con `closeCard = false`, así que una parada insertada a
  mitad de ruta no cierra la carta que el rider está editando. `Seguir` sólo está activo
  con una ruta seleccionada (`route.isNotEmpty()`), y `RouteOps.guide` registra `no hay ruta` cuando
  la puerta se pulsa sin paradas. `routeCardOpen` es compartida (`PhoneMapScreen`,
  `TftPanelOverlay`).
- **El radar no vive en la carta de ruta**, en el teléfono ni en la carta pintada de la Kove. La carta
  es la superficie de rutas, y un radar de velocidad no es una acción de ruta. Se han ido de las dos
  cartas: la lista `Radares del camino (N)`, la línea del censo, las filas de radares, la teja
  `Avisos`, y el pie `avisos 1 km / 500 m / 200 m · ON/OFF`, y con ellos las claves `card/avisos`,
  `CHIP_AVISOS`, `SECTION_RADARS`, `SECTION_POIS` y `poi::<id>` (el teléfono y el panel registraban
  la **misma** teja dos veces: dos anillos, dos chips pintados y dos claves que contestaban a un solo
  rider). El radar conserva sus puertas, una cada una: la teja `📷` del panel `🗺`
  (`RemoteUiKeys.LAYERS_RADAR_WATCH`, la palabra `Radares avisos`) es la **única** puerta de la
  vigilancia de 1 Hz (`RadarWatch`: `●` dispara voz + buezer, 300 ms, con la misma regla que un botón
  de la Kove, y la voz es `Voz` ON), la categoría `Radar` de la fila de chips (la pill la abre, y la fila
  **sólo existe con la carta vacía** ([SearchRules]), así que en la guía el censo se contesta por
  `Radares avisos`) contesta las filas del censo, la
  carta de radar arriba a la izquierda guiando, las marcas `📷` de la línea de ruta y los pines de
  radar del overlay pintan las cámaras, y `RadarStore.load` es la fila de refresco del censo de la
  forma Ajustes. Una puerta, una clave, un anillo.
- **`Vaciar` tiene que vaciar también el gráfico del mapa**, no sólo la carta.
  `RouteOps.clearRoute()` escribe `emptyList()` + `RouteStore.save`, llama a `invalidateVariants()`
  (los km/minutos y la envelope viejos se van), llama a `NavCoordinator.clearPreviewRoute("la carta")`
  (guardado) porque una `Calcular` de planificación es una sonda `setDestinations` pedida con
  `SHOW_ALL`, y la línea de ruta del **SDK** se queda en el mapa si no se llama a
  `clearDestinations`; y luego registra. El overlay sigue la Flow de ruta por `RouteDraw.plan`: `DRAW`
  pinta las paradas conocidas, `CLEAR` limpia línea y pines cuando la carta está vacía (o cada parada
  sin coordenada). Un `drawRoute` que sale con puntos vacíos era el bug: `Vaciar` dejaba la línea
  amarilla vieja en el mapa. `RouteDrawTest` fija `CLEAR`, no un pintado silencioso.

## `Tipo de ruta` en Ajustes — y por qué no hay `Moto`

- **No existe enrutamiento de dos ruedas en Europa.** El modo `TWO_WHEELER` del Navigation SDK
  responde `NO_ROUTE_FOUND` fuera de EE. UU. (medido en España/Andorra), así que la app enruta
  **siempre** como `DRIVING` (`routingOptions` en `NavCoordinator.kt`), y la teja `Moto` está
  retirada: un knob que sólo puede fallar en este país no es un control del rider. Una clave
  guardada en las prefs (`"moto"`) cae a `RouteType.fromKey(...) → Fastest`.
- La elección de ruta es **una opción exclusiva** en `core/RouteType.kt`: `Más rápida (cualquier
  vía)`, `Sin Autopistas de peaje`, `Sin Autopistas/Autovías`, `Carreteras secundarias`. Las cuatro
  opciones **son** los 4 combos de los dos knobs que el SDK expone (`avoidHighways`,
  `avoidTolls`), así que ninguna pide una vía que el SDK no puede contestar, y `Calcular` barre los
  4 tipos sobre las mismas paradas con el tipo elegido primero
  (`RouteVariants.candidates`).
- El bloque vive en la forma **Ajustes** (`ui/PhoneUi.kt`, `RemoteUiKeys.SECTION_ROUTE_TYPE`,
  `settingsRouteType(t)`, `SETTINGS_ALT_ROUTES`), persistido como `MainActivity.KEY_ROUTE_TYPE` (la
  clave del tipo, no dos booleanos). `Alternativas` (las líneas grises `SHOW_ALL` del SDK) sigue
  siendo un interruptor en el mismo bloque, no un tipo de ruta.
- El teléfono **y** la moto pulsan las filas de rutas **por identidad** (`card/alt::<n>`, con `n` el
  `index` de la fila — la sonda que la contestó —, construida por `RemoteUiKeys.altRow`, pintada por
  `RemoteUiKeys.rowsOfAlts`): en la pantalla de la moto la fila **es** el control de ruta (el panel de
  la moto no pinta forma de Ajustes), y no hay anillo de moto para las tejas retiradas (`TftUiOps` no
  tiene `moto`/`noHighways`/`noTolls`/`showAlt`, y el `chipFlow` de la cabecera de la carta se ha
  ido). `RouteOps.pickRow(n)` recibe esa identidad, no la posición pintada: con sondas sin carretera
  fuera de la carta, posición e identidad se separan.
- `MapPreviewActivity` escucha `KoveState.routeType` y `KoveState.showAltRoutes` y recalcula la ruta
  guiada **sólo guiando**, así que una elección tomada en Ajustes se aplica al paseo en el primer
  segundo, y una elección tomada planeando se queda como preview en el mapa.

## `Calcular` pinta las rutas en el mapa, y una fila nunca arranca la guía

- Cada sonda de la tanda se pide con `AlternateRoutesStrategy.SHOW_ALL`, así que el SDK dibuja la
  ruta que calculó entera más sus alternativas en gris. Las sondas se piden con el tipo elegido **al
  final** (`RouteVariants.probeOrder`), así que el mapa acaba en la ruta elegida, y la lista que el
  rider lee empieza por ella (`RouteVariants.displayOrder`).
- Pulsar una fila selecciona el tipo (`previewVariant`) y dibuja esa ruta; `Seguir` (`card-start`)
  es la **única** puerta que arranca la guía, y corre la ruta seleccionada. El collector de
  `KoveState.routeType` en `MapPreviewActivity` es el cambio a mitad de ruta, así que un pulse de
  fila guiando cobra **una** recalculación, no dos.
- **Los km de la fila son los km de la carretera que el mapa dibuja**, no los de
  `getCurrentTimeAndDistance()`: parte del rider 2026-12-26, una ida y vuelta Valladolid→La Robla
  (~330 km) leía «0 km · 2 min» (y antes, filas de 160 km que eran la ida). `routeProbe` suma la
  geometría de la sonda (`Curviness.kmOf`) y usa las estadísticas del SDK sólo cuando cuadran con
  ella (±30 %); si no, los minutos se estiman a 80 km/h (`PROBE_AVG_KMH`, la media que el propio SDK
  da en autovía). Una sonda que no dio carretera **no es una fila** (`RouteFamily.rowsOf` esconde
  `meters <= 0`); si la tanda entera no da fila, la carta dice «El servidor no dio ruta con estas
  paradas…» en vez de pintarse en blanco. Medido en el Redmi el 2026-12-26: la vuelta entera lee
  335/334/326/326 km.

## La ruta se ve entera, dentro de la parte visible del mapa

- El encuadre se pide por una Flow (`KoveState.routesFrame`, un contador: dos pulsos encuadran dos
  veces, y el valor 0 del arranque no es un pulso), escuchada por `MapPreviewActivity`, que corre su
  `overview()`: las bounds del overlay cuando planea, `showRouteOverview()` del SDK cuando guía. La
  petición se levanta al **final** de la tanda de `Calcular` y cuando contesta la sonda de la fila
  pulsada, nunca en cada sonda (encuadrar cuatro veces sacudiría la cámara).
- Las bounds son las paradas crecidas por `MapCentre.frameOf` (18 % del span mayor, suelo ≈2 km): el
  payload TBT **no** publica polilínea, sólo km/minutos, así que la app crece el rectángulo de las
  paradas, y el crecimiento conserva la carretera que se curva alrededor de una ciudad.
- **La envelope es la carretera que el SDK publicó**: `Navigator.routeSegments` (public en el AAR
  8.1.0, medido con `javap`) es `List<RouteSegment>`, y cada segmento lleva sus propios `latLngs`
  (la curva que Google dibujó, punto por punto). `NavCoordinator.routeEnvelopeOf(nav)` la lee
  guardado (`ApiIllegalStateException` sin ruta, y los segmentos pueden llegar un latido tarde tras
  la respuesta de `RouteStatus`, así que una lista vacía es una respuesta legal);
  `publishEnvelope` escribe `KoveState.routeEnvelope` en cada respuesta de sonda y en la ruta guiada,
  y `invalidateVariants` / `stopNavigation` la borran — un encuadre hecho sobre la carretera de las
  paradas viejas encuadraría una ruta que ya no existe.
- **La fracción de margen depende de qué puntos se tengan**: `MapRouteOverlay.frameNow` encuadra los
  pines de las paradas **más** la envelope, 5 % del span con la carretera conocida (suelo ≈450 m) y
  18 % sólo con las paradas (suelo ≈2 km). El log de campo escribe la cuenta de puntos
  (`envelope de sonda X: N punto(s)`) y el margen usado, así que "la ruta nunca se encuadra" se lee
  como 0 puntos (el SDK no había dado segmentos). El encuadre de la carretera es mediblemente más
  estrecho que el de las paradas (`RouteFrameTest`).
- `applyMapPadding` añade el lado derecho (44 dp de teja + 8 dp de padding final) para que el
  encuadre se centre en el área que el rider ve, no debajo de `N ◎ + − 🗺 🛣` (la fila de chips tiene
  su puerta en la pill, no en una teja, y la superficie entera sólo existe con la carta **vacía**, así que
  la ranura de búsqueda se **limpia** al esconderla y el encuadre no paga una lista que no se pinta).
  Encuadrar a mitad de
  la guía sigue siendo el `Ver ruta` explícito del rider: la cámara de seguimiento manda el encuadre
  a 60 km/h.

## Las dos paredes que el encuadre tiene que encajar entre

- **La banda de arriba** (`MapTopBand`) es el borde de abajo, en px, de lo más alto que cuelga del
  techo, medida, no presupuestada (ranuras `panel` / `search-planning` / `search-guiding` /
  `guidance` / `radar` / `sdk` / `line`, el max de las ranuras, cada ranura se borra con
  `DisposableEffect`). `MapCentre.topPaddingPx(band, base, sysBar, gap)` es el padding de arriba, y
  `applyMapPadding` lo aplica: `setPadding` define el área visible, `newLatLngBounds` centra las
  bounds en el área visible, así que el padding de la banda pone la ruta **debajo** del panel (en el
  teléfono de campo, el borde de abajo del panel a 1224 px pone el centro a 1572 px de 2400 — el
  tercio inferior; cerrado, el centro vuelve a 1044 px). `MapPreviewCamera` escucha
  `MapTopBand.bandPx`, re-aplica el padding y vuelve a encuadrar **sólo planeando con ruta en el
  mapa**: abrir el panel empuja la ruta abajo, cerrar devuelve el mapa entero, y la primera emisión
  (banda 0 al arrancar) no es un cambio de banda. Guiando manda la cámara de seguimiento.
  La banda entera está en `docs/map-ui.md`.
- **La banda de abajo** (`core/MapBottomBand.kt`, el `MapTopBand` del lado de abajo): la carta de ruta
  (abajo a la izquierda, planeando **y** guiando, `heightIn(max = cardH)`, más alta cuando `🛣` abre
  el bloque dentro) publica su **borde de arriba** por `onGloballyPositioned` (la carta cuelga del
  fondo, así que su borde de abajo mide el hueco de 12 dp bajo ella, que no es la sala que la ruta
  debe dejar libre), la ranura se borra con `DisposableEffect`, y la banda es el **min** de las
  ranuras. `MapCentre.bottomPaddingPx` es el **max** del footer del SDK (168 dp) y la sala de la
  carta + 8 dp de hueco, **topado a media pantalla**: un padding que se traga la pantalla hace que
  `newLatLngBounds` responda un zoom degenerado. Las dos bandas son las paredes que el encuadre tiene
  que encajar entre, y `MapPreviewCamera` escucha `MapBottomBand.topPx` y vuelve a encuadrar **sólo
  planeando**. La comprobación de campo: `Calcular` + `Ver ruta` con `🛣` abierta, la línea amarilla no
  pasa por detrás de la carta, y el log escribe `la carta de ruta ocupa Npx de abajo`. La carta está a
  la **izquierda**, así que si el campo muestra la línea detrás, el borde de **abajo** de la carta
  también entra en el padding izquierdo (el `Box` de la carta ya sabe su ancho: 78 % de pantalla).
- **Las rutas no son una banda de arriba**: `🛣` abre el bloque dentro de la carta, que cuelga del
  fondo.

## Ninguna frase de ayuda ni frase de página bajo las rutas

Se han ido: `tocar una ruta la pone y arranca la guía` (panel del teléfono, carta del teléfono,
carta de la moto), la frase de página `▲▼◀▶ traen las filas de rutas por tipo: 1–4 de 4`
(`RemoteUiScrollHint` del panel de rutas), y el pie de carta `Toca un lugar en el mapa para
añadirlo · Ver ruta encuadra la ruta`. El rider lee las rutas **en el mapa**, la página de una
sección se conoce por las filas que llegan, y la línea de página vive en `KoveScrollLog` como
diagnóstico. En el panel de la moto la etiqueta de página sigue **debajo del anillo** (se pinta
sólo cuando el anillo está dentro de la sección, y esta pantalla no tiene scroll).

## Todas las escrituras de ruta pasan por `RouteOps`

`RouteOps.appendWp`, `RouteOps.removeWp`, `RouteOps.moveWp`, `RouteOps.clearRoute(ctx, tag)`,
`RouteOps.invertWp(ctx, tag)` y `RouteOps.replaceRoute(ctx, list, tag)` (Todo T0.3: sustituye la
**carta entera** — GPX compartido, biblioteca guardada, ruta circular; registra las coordenadas de
los stops `coord:` y guarda). **Con guía en marcha `replaceRoute` no sustituye**: devuelve `false`
y registra `hay una guía en marcha: la carta no se sustituye` — un fichero no reescribe un viaje
que el rider está haciendo (`RouteReplaceTest`). Ajustes, la carta del mapa, la carta de la Kove
(`TftUiOps.clearRoute()` → tag `la TFT`) y la carta del teléfono escriben por estas puertas, así que
**`KoveLog` nombra la superficie** en cada escritura; los
escritores silenciosos `KoveRuntime.route.value = ...` + `RouteStore.save` de
`MainActivity`/`MapPreviewActivity`/`MapPreviewRoute`/`TftUiOps` se han ido. Así el log nombra la
superficie. `Vaciar` en carta vacía registra `la carta está vacía: no hay paradas que vaciar` y
**no** escribe ruta; `Invertir` con < 2 paradas registra `Ajustes: la carta tiene N parada(s): no
hay ruta que invertir`. `RouteStore.invert` es la regla pura (la misma lista de vuelta cuando no hay
ruta que invertir), fijada en `RouteOrderTest`.

**Puertas del rider 2026-12-26** (en «Rutas y tracks», bajo las paradas): `Mi posición` añade la
posición GPS actual **al inicio** de la ruta — el rider está donde sale, así que su posición es el
origen (el rider lo corrigió el mismo día: «¡desde donde estás!») — el pin es `coord:lat,lng` con
`Locale.US` (`GpxKml.coordId`) y `RouteOps.addGpsStop` recuerda sus coordenadas, así el perfil y el
corredor lo ven igual que un pin del mapa; sin fix la puerta registra `sin posición` y no escribe.
`Cerrar ruta` hace que el destino vuelva al inicio (punto inicial y final coinciden): la parada de
cierre es un pin `coord:` con seis decimales (id único, mismo punto) y `RouteStore.loopClosed`
(±50 m) deshabilita la puerta cuando la última parada ya volvió al inicio; fijada en
`RouteStoreLoopTest` (`prependUnique` también).

## Claves, pruebas y prueba física

- `tools/ring-keys.ps1` no escanea `ui/PhoneUi.kt` (el menú nunca se espeja), así que las claves
  `route-type` y `ajustes/legal-paths` son teléfono-único por regla; la clave compartida del bloque
  de rutas (`card/variants` y sus filas `card/alt::<n>`) **sí** se escanea. `PhoneGuidanceCards.kt`
  se escanea por la carta de radar, que no lleva teclas propias.
- Pruebas JVM: `RouteCardRulesTest`, `CalcVariantsActiveTest`, `RouteVariantsTest`,
  `RouteDrawTest`, `RouteFrameTest`, `RouteOrderTest`, `PanelSlotTest`, `MapBottomBandTest`,
  `RouteReplaceTest`, `RouteStoreLoopTest`. La
  lista de qué fija cada clase está en `docs/testing.md`.
- **Prueba física requerida**: la carta cuelga abajo a la izquierda en la Kove (600x1024 a 320 dpi),
  sus filas se plegan dentro, y la línea amarilla no pasa por detrás. Las filas `card/alt::<n>` de la
  moto se pulsan por posición, y `KB/s entregados` (`tools/fps.ps1`) no cae con la carta pintada.
