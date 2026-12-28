# La línea de progreso de la ruta (la izquierda)

Una carta nueva que cuelga del **lado izquierdo** del mapa: el raíl se rellena del todo a
ningún km, y cada fila pinta la carretera **por delante del rider** (`kmAhead = kmAlong - kmNow`).
Empieza con radar y gasolinera, y los tipos que se pintan se tickan en Ajustes.

El **strip horizontal** de arriba se quita de la app y de la TFT: la línea vertical de la
izquierda es la única superficie de progreso. No queda `GuidanceProgressStrip`, `renderBar`,
`RouteProgress` ni ranura de banda `SLOT_BAR`.

## Dónde vive

- `core/RouteLine.kt` — la regla pura: marcas, relleno, colocación en el raíl, la
  mesa de tipos. La pintan el móvil y la TFT, cada una con su unidad (dp en el móvil, px en la
  pantalla de la Kove).
- `ui/PhoneRouteLine.kt` — la carta del teléfono: raíl + relleno + **flecha** del rider + filas con
  glifo y lo que falta (`RouteLine.tag`), **sin resumen de POIs debajo del raíl**. Publica su borde
  derecho por `onGloballyPositioned` en
  la ranura `line` de `MapLeftBand`. **El raíl corre de abajo hacia arriba** (`RouteLine.slotOf`).
- `ui/PhoneMapRail.kt` (split de `ui/PhoneMapScreen.kt`, regla dura 9) — la coloca debajo de la banda de
  arriba, anclada `TopStart`, con la
  altura del raíl medida entre las dos paredes (la banda de arriba y el borde de arriba de la
  carta de ruta), y sin franja horizontal encima.
- `mirror/TftPanelSkin.kt` — `LineView`: el raíl vertical pintado en el árbol de vistas del panel.
- `mirror/TftPanelOverlay.kt` — la `lineCard` dentro del `radarStack` (top-left), debajo de la
  carta de radar; sus paredes son el borde de capas y el borde de la carta de ruta o el borde superior
  medido de la llegada, según cuál esté más arriba. Antes de medir la llegada usa la banda anterior.
- `mirror/TftPanelRender.kt` — `renderLine`: la misma regla, en px, con la altura medida del
  `lineView`; no hay `renderBar` en el panel. El árbol sin ventana vuelve a medir las etiquetas
  creadas tras el primer layout antes de pintar la capa.
- `core/MapLeftBand.kt` — la banda de la izquierda: el borde de lo que cuelga del lado izquierdo.
- `core/MapCentre.kt` — `leftPaddingPx`, `railHeightPx`, `visibleCenterX`.
- `ui/PhoneUi.kt` + `MainActivity.kt` — la sección `POI en la línea de ruta` de Ajustes y la puerta
  `onLinePoi`.

## Lo que se pinta (`RouteLine.marks`)

- **El relleno** es `kmNow / total`: 0,0 cuando el rider no tiene posición, 1,0 al llegar.
- **La etiqueta es la carretera por delante del rider**, no el km absoluto de la ruta:
  `kmAhead = kmAlong - kmNow`. Con el rider en km 0, una gasolinera en km 11,1 se lee `⛽ 11,1 km`;
  el destino se lee `🏁 35,6 km` cuando faltan 35,6 km, no `🏁 0 m`. Se lee `2,4 km`, y en el radar
  `950 m` (debajo de 1 km la palabra es metros, como la carta de radar de arriba). La etiqueta la da
  `RouteLine.tag` = **glifo + carretera por delante**, y nada más: el **nombre** del POI y el
  **límite** del radar no se pintan en el raíl. El raíl es una escala, no una lista; el nombre vive
  en el pin del mapa y en la fila de chips de paradas (la pill la abre, y la fila sólo se pinta con la carta
  **vacía**, [SearchRules]), y el límite en la carta de radar de la izquierda
  (`LIMIT_CIRCLE`).
- **Delante** (`kmAlong > kmNow`): lo que queda detrás no se pinta, porque el raíl es la carretera
  que queda por delante. La última parada del camino **sí** se pinta: el raíl acaba en la última
  parada, con `●` en su sitio y la flecha del rider en el ratio.
- **La cota del raíl es lo que se ve desde el manillar: ≤ 150 m** (`RouteLine.MAX_OFF_KM`, A32, medido en
  campo el 2026-11-27: `hay POIs que se muestran en la línea de navegación, pero luego no están en la vía
  real`). Con la cota vieja de **1,0 km**, el mark se pintaba en el km **proyectado** sobre el raíl, y el rider
  leía `⛽ 3,2 km` de una gasolinera de una carretera paralela a la que nunca llega desde esta carretera: la
  línea mentía sobre la vía real. La banda es la anchura de la vista desde el sillín a 60 km/h (**100-200 m**),
  y el valor en vigor es **150 m**, fijado por la lectura del rider el 2026-11-28 (`parece que funciona mejor`).
  `RouteLine.cutMeters()` da la palabra en metros (Ajustes la
  escribe), y `RouteLine.cutWords` escribe en el log de **las dos superficies** la cota, cuántos POI tickados
  entran, **la más lejos que entra** y **la más cerca que se queda fuera**: esas dos distancias son las que
  ajustan la banda sobre el manillar (si el rider ve la que entró, la cota está bien; si ve una de las que
  quedaron fuera, es corta; si no ve la que entró, es larga).
- **La medida se escribe en el log de las dos superficies, y las dos palabras de vacío no son la misma
  cosa**: `cutWords` dice `ningún tipo tickado` **sólo** cuando los ticks están vacíos, y
  `el corredor no tiene POI de los tipos tickados (N en el corredor)` cuando los ticks están y el corredor es de
  otro tipo. Medido en el teléfono el 2026-11-28: la línea pintada decía `☕ Café 📷 Radar` y `ningún tipo
  tickado` en la misma línea, y en el corredor estaban los `⛽` de la búsqueda anterior. El campo habría ido a
  mirar los ticks (que estaban bien) cuando lo que falla es el corredor, así que la línea dice la causa.
- **El `if/else` de la palabra del raíl del teléfono va entre paréntesis** (`ui/PhoneMapRail.kt`): sin él,
  `if (c) "pintada" else "no pintada" + " · cota"` se parsea como `else ("no pintada" + " · cota")`, y la medida
  de la cota salía **sólo cuando la línea no se pintaba** — el caso que el rider no usa. Medido en el teléfono el
  2026-11-28 (`⛽` tickado, ruta Manresa 633,1 km): `línea de ruta: 7 marca(s), … -> pintada`, sin cota, con el
  corredor lleno. Con el paréntesis la misma puerta escribe `… -> pintada · cota 150 m · 2/17 dentro (la más lejos
  121 m) · 15 fuera (la más cerca 369 m)`, y la Kove pinta la misma medida: `línea TFT: 2 fila(s) en 182px de rail
  · 4 caída(s) · ⛽ Gasolinera 📷 Radar · cota 150 m · 0/9 dentro (ninguna dentro) · 9 fuera (la más cerca 224 m)`.
  La lectura de la mesa **no es la lectura de la carretera**: el raíl de la mesa pintó 2 filas de 5 y la cota se
  midió en las dos superficies. La banda de lo que se ve a 60 km/h quedó fijada por la lectura del rider el
  2026-11-28 (`parece que funciona mejor`), y A32 se cerró con la cota de 150 m en vigor.
- **El corredor de `RoadPois` admite ≤ 1,0 km, y NO es la cota del raíl**: la fila de la pill y de los chips
  es la **parada que el rider puede insertar** (una gasolinera a 800 m por un camino lateral es una parada
  válida), y el raíl es lo que el rider ve desde el sillín. Las dos tijeras **no se igualan**: con la cota del
  raíl en el corredor, la fila de chips pierde la parada que el rider sí puede elegir. `PoiSamplingTest` fija
  la cobertura de los círculos y el filtro de la lista; `RouteLineTest` fija la cota del raíl.
- **El radar es ≤ 50 m de la carretera** (`RouteLine.RADAR_MAX_OFF_KM`): `RadarStore` filtra el censo
  con `0,05 km`, y `RouteLine` pinta el `📷` solo si su proyección está dentro de 50 m. Un radar en
  una carretera paralela no entra en la línea, aunque esté a 1 km. El radar solo se pinta si la
  fila está on, la cámara mira a la carretera (`facing`) y cae dentro de los 50 m.
- **La carta de la línea no pinta resumen de POIs debajo del raíl** (el rider lo sacó el 2026-11-23): la
  carta tiene el título (`N km de total`), el raíl y las filas de las marcas, y **ningún pie**. Las tijeras
  (`MAX_OFF_KM` **150 m** — lo que se ve desde el manillar, A32 —, `RADAR_MAX_OFF_KM` 50 m, y el filtro del
  corredor de paradas 1,0 km) siguen siendo la regla, y se leen en el log y en Ajustes, no pintadas en la carta.
- **La marca del rider es una flecha, no un disco** (la petición del rider del 2026-11-29): el chevron de
  `core/PositionArrow.kt` se pinta con la **punta en la cabeza del relleno** y el cuerpo colgando hacia abajo,
  así que sube por el raíl con la ruta y dice *hacia dónde* la línea avanza (el raíl corre de abajo hacia arriba).
  El cuadrado es `KoveSize.ARROW` = `MARK_R` dos veces (18 dp): la flecha ocupa la columna del raíl y no entra en
  las etiquetas. El canvas de Compose del teléfono y el `Path` de `android.graphics` del panel escalan **la misma
  mesa**, y `PositionArrowTest` la fija. Las marcas (`🏁`, `●`, `📷`) siguen con su disco de `MARK_R`.
- **La carta cuelga pegada al borde y a la banda de arriba** (la petición del rider del 2026-11-29, *menos
  margen con respecto a su marco y al borde de la pantalla*): el margen de la pantalla es
  `KoveSpace.LINE_EDGE` (4 dp) y el hueco bajo la banda de arriba es `KoveSpace.XS` (4 dp), y el padding
  interno de la carta es `KoveSpace.LINE_PAD` (4 dp) en los dos lados. La carta sigue siendo una carta
  (`koveCard`, `KoveShape.CARD`, `KoveStroke.ACCENT`), y la **columna de la TFT** cuelga a 4 dp del borde
  del panel. La cámara paga el **borde medido** (`MapLeftBand`), así que el encuadre se corre a la derecha
  con la carta pegada: en el móvil del campo el borde es 324 px, el padding 348 px y el centro 636 px.
- **El raíl corre de abajo hacia arriba** (la petición del rider del 2026-11-23): el km 0 y la flecha del
  rider arrancan en la **fila de abajo** (`y = railH - rowH`), la `🏁` en la **fila de arriba** (`y = 0`), y el
  relleno que crece **desde el borde de abajo** (`PhoneRouteLine` pinta `h * (1 - fill)`, `LineView` de la
  TFT igual). El raíl de arriba hacia abajo ponía la carretera que queda **por debajo** del pulgar del
  rider y se leía al revés.
- **Tope de marcas**: hasta 7 en el móvil y la TFT (`MAX_MARKS`). La altura del
  raíl es el hueco medido entre las paredes; `lay` pone cada marca en la fila de **su propio km**
  (`y = railH - rowH - kmAlong / total * (railH - rowH)`, `RouteLine.slotOf`). En la TFT, el raíl usa la
  altura medida de `lineView`; sus hijos ocupan la altura real de la fila y el `lay` se recalcula cuando
  cambia. La carta ocupa todo el espacio disponible entre capas y ruta, sin solaparlas. El filtro
  adicional de cinco de la TFT se eliminó: cortaba la llegada cuando había muchas marcas.
- **Las dos puntas no se cortan** (medido en campo el 2026-11-27: `no se ve la llegada`). El `take(MAX_MARKS)`
  puro cortaba por km, y la `🏁` (`km = totalKm`, la más lejana) era la **primera en caer**. El tope se queda
  con la llegada y con los `MAX_MARKS - 1` más cercanos al rider. `RouteLineTest` lo mide con 10 gasolineras.
- **La barra del raíl va del centro de la salida al centro de la llegada, ni antes ni después** (la petición
  del rider del 2026-11-27): `RouteLine.barTop = rowH / 2` (el centro de la fila de la `🏁`) y
  `RouteLine.barBottom = railH - rowH / 2` (el centro de la fila de la salida). Pintar la barra de `0` a `railH`
  la hacía **salir** por encima de la llegada y por debajo de la salida. El llenado arranca en el centro de la
  salida (`RouteLine.fillHead`), y la **flecha** del rider vive en la cabeza del llenado: a km 0 la flecha está
  en el centro de la salida, y a `km = totalKm` en el centro de la llegada. Las dos superficies pintan la misma
  regla: `ui/PhoneRouteLine.kt` (dp) y `TftPanelSkin.LineView` (px de la Kove).
- **La salida es el borde de abajo del raíl** (A33, la **A** que el rider eligió el 2026-11-27: al guiar la
  salida está detrás, `km > kmNow` la filtra, y la **línea de progreso** se quedaba sin su borde de abajo).
  `RouteLine.START` + `RouteLine.origin(kmNow, totalKm)` ponen el **origen del raíl**: `lay` **reserva la fila
  de abajo antes de repartir las marcas**, `rankOf(START) = 0`, y `tag` escribe el km **andado** (`● 5,0 km
  andados`), no el km de delante. En planificación (`kmNow == null`) no hay origen aparte: la salida ya es la
  primera `●` en km 0. Las dos superficies leen la misma regla: `ui/PhoneRouteLine.kt` y
  `TftPanelRender.renderLine` pasan `RouteLine.origin(km, total)`. doc: `docs/design-tokens.md` § *la línea de
  progreso*.
- **El `lay` es la escala, y no empuja nada** (la regla que el rider pidió el 2026-11-23: una
  gasolinera a 10 km y un radar a 11 km deben estar donde les toca, y si varios elementos se solapan
  **no se ponen todos**). El fix viejo empujaba la segunda marca una fila hacia abajo: la letra del km
  11 quedaba pintada en el sitio del km 12, y la pila se salía del raíl, así que la escala dejaba de
  ser la carretera. Ahora: la fila es el slot del km de la marca **medido desde abajo**, y la marca cuya
  fila está ocupada se **cae**, nunca se mueve. Quién se queda la fila es la prioridad `RouteLine.rankOf`: `🏁`, luego las
  paradas `●` del camino, luego el radar `📷`, luego los POIs del corredor; dentro de una prioridad, la
  marca **más cercana al rider** coge la fila, porque el rider lee lo que viene primero. Lo que se cae
  sigue vivo en el pin del mapa y en la fila de chips.
- Lo que el raíl esconde **no se escribe en la carta**: no hay pie de cuenta. Se dice en el log de pintado
  (`N caída(s)`), que es donde el campo se comprueba, y en Ajustes la mesa de tipos tickados
  (`RouteLine.kindsLabel`). Un raíl que esconde marcas no es un raíl que mienta: lo que no cabe en la
  escala está en el pin del mapa y en la fila de chips.
- Las filas se ordenan por `y`, que en este raíl es la carretera **de arriba hacia abajo** (`y = 0` es la
  `🏁`, `y = railH - rowH` es el km 0), y la fila compartida la gana la prioridad `rankOf`: `🏁` abre por
  arriba, después las paradas `●`, después el radar, después el
  corredor. El orden de las **marcas** (el censo antes del `lay`) sigue siendo `kmAlong` creciente.

## La carretera es la del SDK (`core/RouteRoad.kt`)

El corredor, la proyección del radar y las marcas de la línea se proyectan en la **carretera que el
SDK dibujó** (`KoveState.routeEnvelope`, la poligonal de `Navigator.routeSegments` que publican las
sondas de `Calcular` y la ruta guiada); la recta de las paradas es el fallback (planificación sin
sonda, y el pintado sin ruta):

- Con **una sola parada** en la carta la recta es **un punto**: no hay corredor, no hay proyección, y
  la línea pintaba `0 marca(s)` en la ruta a Traspinedo. `RouteRoad.of(paradas, envelope)` da la
  poligonal del SDK, y sobre ella caen el `⛽`, el `📷` y la `🏁`.
- La puerta del corredor (`MapPreviewRoute.refreshRoadPois`, `RouteOps.refreshCorridor`,
  `RadarWatch.ensureCorridor`) usa la misma carretera, y `MapPreviewActivity` escucha
  `KoveState.routeEnvelope`: cuando una sonda publica la poligonal, los círculos de los
  `POI en la línea de ruta` se pagan sobre la carretera real, y el log escribe
  `carretera del SDK: N punto(s): el corredor se paga sobre ella`.

## Recálculo interno: la carta se oculta, la línea se renueva (`core/RouteRecalcUi.kt`)

Cuando la ruta cambia **sin que el rider lo pida** (rerouting del SDK, recargo del router tras
8 s fuera de la línea), la carta de ruta puede seguir pintando instrucciones viejas. La regla es
clara: la **carta de ruta se oculta**, la **línea de ruta se mantiene visible** y se renueva con
la nueva carretera. `RouteRecalcUi.decide` es la regla pura: solo guiando oculta la carta, solo
guiando publica la nueva carretera en `KoveState.routeEnvelope`, y la línea queda visible.

Las puertas internas:

- `NavCoordinator.addReroutingListener` oculta la carta cuando la guía está andando; el SDK
  recalcula por su cuenta y el rider no ha tocado la carta.
- `NavCoordinator.addRouteChangedListener` oculta la carta cuando la guía está andando y
  `publishEnvelope` renueva la carretera para la línea, el corredor, los radares y la cámara.
- `OsmNav.tick` pide el recargo con `internalRecalc = true`; `OsmRouter` publica `osmPlan` y la
  carretera, y solo entonces aplica la regla de la carta.
- Una sonda de planificación pedida por el rider no es un recálculo interno: no cierra la carta.

**La línea dice el estado literal, no sólo el motivo** (`stateOf`): `guiando · carta abierta ·
bloque cerrado`. La razón es la medida de B1 (`tmp/field/2026-11-27-b1-calc-tandas/`): la 2a tanda de
`Calcular` cayó en `la tanda de rutas ya está en curso`, y el log terminaba con `el SDK ha cambiado la
ruta: la carta no estaba abierta`, que el cuaderno leyó como «la tanda cerró la carta y el SDK arrancó
guidance». Con `guiding=false` la frase era **la misma** para la carta abierta, la carta cerrada y la
guía parada, así que la medida no se puede cerrar sobre ella. Hoy la línea dice
`la carta no se oculta: la petición no arranca la guía · sin guiar · carta abierta · bloque abierto`,
y `sin guiar` es la prueba de que la sonda no arrancó la guía.

`TftPanelOverlay` añade los collectores de `routeEnvelope` y `osmPlan`, así que el pintado de la
Kove repinta la línea cuando la carretera interna cambia, no solo cuando el rider se mueve.
La carta pintada de la Kove usa `RouteCardRules.visible(...)`; al ocultarse la carta, `renderLine`
sigue pintando si hay marcas, total y sala. La línea no tiene clave de anillo, y no es una puerta.

`RouteRecalcUiTest` (8) fija la regla sin Android: SDK interno guiando oculta carta y publica
envelope; planning no oculta; router interno igual que SDK; carta ya cerrada no escribe log de
ocultación; y **el estado literal de las dos superficies en la línea** (los tres estados que la frase
vieja mezclaban son tres líneas distintas, y `sin guiar` es la palabra que B1 necesita). **Physical test required**: arrancar la guía, salirse de la carretera, ver que la carta
desaparece y la línea sigue pintando la nueva carretera con la flecha movida sobre la nueva línea.

## El guarda de la ruta sin guía (`core/TrackGuard.kt` + `core/TrackWatcher.kt`)

El recálculo interno y la guía OSM (`OsmGuide.offRoute`) vigilan al rider cuando **hay guía**.
Cuando la ruta está cargada **sin guía** —un GPX importado, puntos en orden, con el rider rodando
sobre la línea que lleva— hasta Todo Fase D (D1) nadie miraba: se salía de la línea o se iba en
dirección contraria sin que la app dijera nada.

`TrackGuard.stateOf` es la regla pura sobre **una sola proyección** (`RoadPois.projectFull`, la
misma del radar, el progreso y la guía OSM: dos proyecciones pondrían el aviso y la carta en
metros distintos): **fuera de ruta** a más de `OFF_ROUTE_KM` = 1 km de la línea (el mismo número
que `OsmGuide` y el radar: una regla para toda la app); **dirección contraria** cuando la
diferencia entre el rumbo del rider y el del segmento supera `WRONG_WAY_DEG` = 120°, sólo en
movimiento (≥ `MIN_SPEED_MPS` = 1.5 m/s, el umbral de `carriedBearing`) y con rumbo válido
(`bearingDeg ≥ 0`; parado o sin dato no hay dirección que juzgar).

`TrackWatcher` muestrea (el patrón de `CurveWatcher`: posición con velocidad, ruta, carta, guía e
interruptor) y da **un aviso por suceso**: fuera de ruta al cruzar la línea (episodio
`fuerruta:<n>`, contador por salida —la siguiente salida vuelve a avisar), dirección contraria
tras **tres comprobaciones seguidas** (~3 s, para que un cruce o una curva en L no la disparen).
Con la guía del SDK (`navRunning`) o la del router OSM (`osmRiding`) el guarda se calla: ellos ya
tienen su fuera de ruta (recálculo del SDK, `OsmGuide` + `OsmRecalc`), una regla por superficie y
ninguna voz que se pise. Parado no hay aviso: el guarda vigila una **marcha**. La voz es
`RideAlerter` («Estás fuera de la ruta» —las mismas palabras que `OsmVoice.OFF_TEXT`— y «Vas en
dirección contraria a la ruta») con buecer aunque la voz esté apagada (regla de T0.5), y cada
aviso escribe **una línea de log** (norma dura 5, área `ruta`).

El interruptor **«Guarda de la ruta»** está en Ajustes → «Avisos en ruta»
(`toggleTrackGuardDoor`, `KEY_TRACK_GUARD`), **apagado por defecto** como el resto de avisos
(T2.6); sólo móvil, sin clave de anillo: el panel nunca pinta Ajustes. Regla pura: `TrackGuardTest`
(10). Los umbrales (1 km, 120°, 3 s) se ajustan en campo ([campo]).

## El par (kmNow, totalKm) es de una sola boca

La línea de la izquierda lee el par (`RouteLine.progress`), y el road km del SDK **sólo manda con
la guía puesta** (`guiding = KoveState.navRunning`):

- El `Tbt` es viejo cuando la guía está parada. El síntoma del campo (ruta a Traspinedo, 30 km por
  delante, la flecha del rider pintada en la meta): `totalMeters = 35600` y `remainingMeters = 0` de
  la guía anterior daban `kmNow = 35,6` → relleno 1,0 en el kilómetro 0. Con `guiding = false` el Tbt
  no entra, y el par sale de la carretera; con la guía puesta mandan `totalMeters` /
  `remainingMeters`. Mezclar el total del SDK con el km recto de las paradas da un relleno que no se
  mueve.

## Un solo Flow, una sola clave

Los tipos de la línea son `KoveRuntime.roadPoiCats`, **la misma mesa** que las categorías de la fila
de chips de paradas del mapa (la pill la abre, y la fila sólo se pinta con la carta **vacía**,
[SearchRules]): la fila de Ajustes y la fila de chips escriben la misma lista, `core/RoadPois.CATS` es la
lista compartida (7 categorías, el radar sin tipo de Places), el default es `{radar, gas}`, y el pref
`KEY_POI_CATS` (`"road_poi_cats"`) es el valor que el app restaura al arrancar. No hay segunda Flow
ni segunda clave, porque dos Flows que contesten el mismo tick del rider serían dos raíles que se
llevan mal.

- La puerta del teléfono es `onLinePoi` (Ajustes), la de la TFT es `TftUiOps.poiCat`: la misma
  escritura (`+ key` / `- key`), la misma línea de log, y la misma llamada a refrescar el corredor.
- Las claves de la sección son `ajustes/line-poi::<clave>`, la sección es `line-poi`. Ajustes **no
  se espeja** (`ui/PhoneUi.kt` no la escanea `tools/ring-keys.ps1`), así que son claves
  teléfono-único, como `ajustes/route-type::…`.

## La línea es read-only

Las marcas son la **lectura**, no un control: la línea no registra clave y no tiene anillo. La
puerta del aviso sigue siendo `📷` de las capas (`RemoteUiKeys.LAYERS_RADAR_WATCH`, la única puerta
de la vigilancia de 1 Hz), y la puerta del censo sigue siendo la categoría `Radar` de la fila de chips
(`RemoteUiKeys.CHIP_RADAR_LIST`). Un glifo 📷 en la línea es el signo de un tipo ON, no una segunda
puerta: una puerta, una clave, un anillo.

## El hueco que la cámara paga

La línea cuelga del lado izquierdo, y el mapa tiene que quedar a su derecha:

- La altura del raíl es la **pared de arriba** (`MapTopBand`) y la **pared de abajo**
  (`MapBottomBand`, la carta de ruta) menos el hueco, medidas, no presupuestadas
  (`MapCentre.railHeightPx`). Con la carta de ruta cerrada, la pared de abajo es el **fondo de la pantalla**,
  no `0`: ocultar la carta devuelve la sala de abajo, y la línea puede ser alta. **No se capa al techo de filas**:
  el raíl entra lo más largo que la sala permite, y `lay` reparte las marcas por él. El **suelo** es el token de la línea, `KoveScroll.LINE`
  (2 filas = 52 dp: la flecha del rider y una marca), **no** el suelo de páginas `KoveScroll.MIN`
  (120 dp): en las medidas del teléfono (densidad 3, guiando, fondo de la columna de guía 1224 px,
  borde de arriba de la carta 1500 px) la sala es 228 px = **76 dp**, y con el suelo de las páginas
  la línea **no se pintaba nunca** — el síntoma del campo («la línea de la izquierda no se pinta»).
  Si el raíl no llega al suelo, la línea no se pinta y no publica banda.
- La línea se cuelga **debajo** de la banda de arriba (`padding top = banda + hueco`), no en la
  esquina superior: la carta de indicaciones del SDK y la carta de radar de la app mandan arriba.
  Cuando la banda de arriba cambia, la línea vuelve a medirse y a colocarse debajo.
- `MapLeftBand` publica el **borde derecho** de la carta (incluida la distancia a la esquina), y
  `applyMapPadding` paga `borde + hueco` por la izquierda (`MapCentre.leftPaddingPx`), así que
  `newLatLngBounds` centra el encuadre en el área que el rider ve, no debajo de las etiquetas.
- `MapPreviewCamera` escucha `MapLeftBand.edgePx`: la primera emisión (banda 0, nada en la
  izquierda) no es un cambio de banda, y **solo en planeando** vuelve a encuadrar. Guiando, la
  cámara de seguimiento manda el encuadre, como con la banda de arriba y la de abajo.
- La banda se borra con `DisposableEffect` al salir la carta de la composición, y el log escribe
  `la línea de ruta ocupa Npx de la izquierda: la ruta se encuadra a su derecha`.
- **Las dos cartas del SDK son paredes medidas, no presupuestos** (`MapTopBand.SLOT_SDK` arriba,
  `MapBottomBand.SLOT_SDK` abajo). La app no las dibuja ni puede moverlas (`StylingOptions` no tiene
  campo para la carta, el footer ni la carta de ETA), así que la única puerta es **medirlas**:
  - la pared de arriba es `NavR.id.trip_pager_container` (el contenedor de la carta de giro **y** la
    siguiente maniobra); el `step_cue_header_primary_card` es sólo la carta de giro, y su altura cambia
    con la maniobra, así que la pared es el contenedor, no la carta;
  - la pared de abajo es `NavR.id.nav_sheet_content` (la carta de tiempo/llegada), y **el SDK no le
    pone id a la vista en el árbol** (el dump de uiautomator la da con `resource-id` vacío), así que la
    app la busca también por la etiqueta de accesibilidad (`findViewByContent` con la palabra `min` de
    `41 min`). El `nav_sheet_content` del AAR **no está en el árbol** al arrancar la guía, y el
    `trip_pager_container` está inflado con `h=0` y `vis=8` (GONE): la primera sonda no mide nada.
- **La puerta de la medida es el layout, no un timer**: `wireSdkBandWatcher()` pone un
  `ViewTreeObserver.OnGlobalLayoutListener` en el `NavigationView` y mide las dos vistas en cada pase
  de layout con la guía en marcha (el SDK infla y repinta sus cartas dentro de su propio layout, y el
  `onGloballyPositioned` de la app no ve vistas que la app no dibuja). El listener se quita en
  `onDestroy` (`unwireSdkBandWatcher`), y el slot se vacía al parar la guía. El `setSlot` sólo escribe
  cuando la medida cambia, así que el padding del mapa no se re-pide en cada pase.
- **La sonda una sola vez por guía**: la primera medida escribe
  `sonda del panel SDK: panel <clase> h=N vis=N · eta <clase> h=N vis=N`, y es la línea que dice si el
  SDK da sus ids o si la app tiene que leer la etiqueta de accesibilidad. Sin esa línea, el campo no
  puede decir por qué la pared no entra en la banda.
- **Lo que midió el teléfono (1080x2400, densidad 2,8125, guiando, sesión
  `tmp/field/2026-11-22-sdk-bands-8`)**: el panel de indicaciones llena de 132 px a **515 px** de arriba,
  la carta de tiempo/llegada empieza en **2064 px**, y el raíl que queda entre las dos paredes es de
  **535 dp** (1501 px), colgado en 515 + hueco. El log lo escribe:
  `el panel de indicaciones del SDK ocupa Npx de arriba: la línea y la carta de la app se pintan
  debajo`, `la carta de tiempo/llegada del SDK empieza en Npx: la línea y el encuadre se pintan por
  encima`, y `línea de ruta: N marca(s), banda arriba 515px, carta arriba 2064px, sala 535dp, raíl
  535dp -> pintada`. Con la guía parada, las dos ranuras se vacían: la banda vuelve a ser la app sola.
- **La puerta del log de la línea estaba mal escrita**: el `if (lineSig != lineLog)` envolvía el
  `LaunchedEffect`, y la escritura de `lineLog` en composición invalidaba el lambda; la recomposición
  siguiente veía el `if` **falso** y **quitaba** el nodo del efecto, así que el cuerpo no corría nunca.
  El raíl se colgaba de la pared del SDK (el dump lo mostraba) y el log no decía la medida: **una puerta
  sin log es una puerta que no se puede comprobar en el campo**. El `LaunchedEffect` va ahora sin
  condición, con la guardia del sig dentro del cuerpo.

## El pintado de la Kove (600x1024, 320 dpi)

- La carta entra en el `radarStack` (top-left), debajo de la carta de radar; la barra horizontal de
  progreso se quita, y la carta se pinta **solo si hay línea** (ruta con longitud, marcas, y el UI
  espejado), con la misma regla de visibilidad que la carta de radar.
- El raíl se coloca en **px de la pantalla** (`skin.dp`), la flecha, el disco y el glifo leen la mesa de
  tokens (`KoveSize.ARROW`, `KoveSize.BAR_H`, `KoveSize.MARK_R`, `KoveShape.BAR`, `KoveSp.META`), y las letras de las
  filas se cuelgan en el mismo `y` que el disco, así que la columna de letras y la columna de
  discos no se pisan.
- El color es la misma mesa semántica que el teléfono: `⛽` y las demás paradas `pal.accent`, `●`
  del camino `pal.ink`, `🏁` y el radar `pal.warn`. Las dos superficies pintan la misma mesa
  (`ui/theme/KoveDesign.kt`), y ningún literal entra en la carta.
- La línea de diagnóstico: `línea TFT: N fila(s) en Npx de rail · N caída(s) · ⛽ Gasolinera 📷 Radar · cota 150 m ·
  K/N dentro (la más lejos X m) · M fuera (la más cerca Y m)`, escrita cuando cambia el número de filas **o** el
  número de marcas que el raíl se ha comido (las solapadas, `RouteLine.dropped`) **o** el tamaño del corredor. El
  dedup y la carta cerrada viven en `mirror/TftPanelLineLog.kt`: **la carta cerrada escribe su razón una vez**
  (`línea TFT: carta cerrada: UI en TFT apagado` / `sin carretera medida` / `el raíl no tiene filas`), porque
  medido en el banco del 2026-11-28 la sesión entera no escribió ni una `línea TFT` y la única pista era `espejo
  de UI apagado`: la carta estaba cerrada y el log no lo decía.
- **La carretera pintada entra siempre como trazo** (`mirror/TftRoutePaint.kt`). El bug medido en el banco:
  el bucle de pins viraba el `line` compartido a `FILL` y no lo devolvía, así que el siguiente beat pintaba
  **rellenos** el trail, la caja negra y la carretera amarilla · `drawPath(roadPath, paint)` con `FILL`
  cierra la carretera por la recta del último punto al primero, y el rider leía un **polígono amarillo**
  en la Kove, no una línea. Hoy: `line.style = STROKE` se escribe en cada beat (el estilo no se heredaba),
  y el anillo de un pin tiene su propio `pinRing` · el pintor de la ruta no cambia de estilo nunca.
- **La caja de la ruta se mide en el log del pintor** (`measureLine`, una vez por carretera, no por frame,
  porque el pintado corre a 30 fps): `ruta: guiando · N punto(s) de carretera · M punto(s) de trail · caja
  [x0,y0][x1,y1] · amarillo 8 dp = 16 px · caja 14 dp = 28 px · z N · dpPx 2.0`. Si la caja cae fuera de la
  pantalla, la puerta es el transform de las teselas; si la caja está dentro y el amarillo no está en el
  PNG, la puerta es el estilo del pintor. Medido en el banco del fix: caja `[-166,-100][300,512]`, trazo
  amarillo de **16 px** · la carretera entra por el centro (la cámara es el primer punto) y sale por la
  esquina superior izquierda.
- **La forma, no la cuenta, decide polígono o línea**: `tools/kove-shape.ps1 -Png <png> -Color FFFF00
  -Rows 32 -Cols 32` clasifica cada fila y cada columna en `vacia`, `fina`, `rellena`. Antes del fix, la
  carta amarilla medía `filas: vacias 16, finas 2, rellenas 14` y `columnas: rellenas 19` (triángulo
  x 338..600, y 565..765 con hipotenusa, y la pantalla entera rellena por debajo). Después del fix:
  `filas: vacias 16, finas 16, rellenas 0` y `columnas: rellenas 0` · trazo fino.
- **El banco tiene una hoja sin ruta** (`tools/tft-bank.ps1 -NoRoute`, `ACTION_PAINT_CLEAN`): la carretera,
  la guía y la vigilancia de radares se vacían, así que el frame que el receiver vuelca es **solo panel +
  teselas + anillo**. El amarillo que sobrevive sin ruta es pintura del panel; el que desaparece era la
  carretera. Medido: sin ruta quedan 7582 px de franja de datos, sin triángulo ni lavada oliva.
- **Regla del archivo volcado**: `adb pull` saca lo que hay en la sdcard. Si el servicio de pintado no
  arranca (el escritorio detrás de `Dibujar patrón` no puede poner la app en primer plano ·
  `ForegroundServiceStartNotAllowedException` guardado), `pulls/tft_service.png` es **el archivo viejo del
  build anterior**, y hay que leer la hora de la línea `pintado: frame compuesto volcado` antes de leer el
  PNG. `pulls/tft_frame.png` lo escribe el receiver, siempre del build instalado.

## Pruebas

- `RouteLineTest` — 28: paradas y destino, tipos tickados, lo que falta, **la cota de lo que se ve desde el
  manillar** (`the_poi_cut_is_the_band_the_rider_set`: la cota está en la banda del rider, 100-200 m, y es más
  estrecha que la del corredor de paradas, 1,0 km; `the_cut_words_measure_the_band_in_the_field`: el log escribe
  `cota 150 m`, `2/4 dentro`, `2 fuera`, **la más lejos que entra** (121 m) y **la más cerca que se queda fuera**
  (299 m), y solo cuenta el tipo tickado; **las dos palabras de vacío**: `ningún tipo tickado` con los ticks
  vacíos y `el corredor no tiene POI de los tipos tickados (1 en el corredor)` con los ticks llenos y el corredor
  de otro tipo; `a_poi_off_the_asphalt_is_not_painted`: una gasolinera a ~122 m entra,
  una de la carretera paralela a ~300 m no, y una a ~1,9 km tampoco — la perpendicular de `RoadPois.project`,
  nunca el `distRiderM` de la búsqueda: el offset del test es en **longitud**, porque la carretera del test corre
  por el meridiano 0 y un offset en latitud deja el POI encima de la poligonal, `off = 0`), lo de
  detrás no se pinta, el radar solo si mira, **el corte del radar a 50 m** (`the_radar_mark_is_cut_at_50m`:
  un radar a 200 m no entra en el raíl, uno a 40 m sí), el tope del móvil, la **escala del `lay`**
  (`the_lay_keeps_the_true_slot_and_drops_the_mark_that_overlaps`: dos gasolineras a 200 m, la cercana
  coge su fila y la otra se cae; `the_radar_takes_the_row_the_gas_station_at_11_km_wants`: el caso del
  rider, ⛽ a 10 km y 📷 a 11 km — el raíl de 182 dp pinta el radar en su km, y la gasolinera se cae del censo
  del raíl; `the_flag_opens_the_rail_at_the_top_and_the_corridor_is_dropped`: 5 ⛽ en los últimos 5 km, la `🏁`
  abre la fila de arriba y las 5 se caen), las filas que no caben caen y ninguna se solapa
  (`the_labels_that_do_not_fit_the_rail_are_dropped`, con el slot de cada fila comprobado), la **dirección del
  raíl** (`the_rail_runs_bottom_to_top`), la mesa de tipos de Ajustes (`kindsLabel`, sin cuenta de pie), los
  glifos compartidos, y la línea sin carretera. **La carretera del SDK (4)**:
  `progress` con guía es `totalMeters` / `remainingMeters`, planificación es la recta de paradas, la
  carta de una parada pinta la `🏁` al final del raíl, y las marcas caen en la fracción de la
  carretera del SDK. **El Tbt viejo (1)**: con la guía parada el Tbt no pone la flecha del rider en la
  meta. **El corredor de una parada (1)**: la poligonal del SDK pinta `⛽` y `🏁` en la misma escala.
  **La carretera (1)**: `RouteRoad.of` gana el envelope, un punto no es carretera, y la longitud es la
  de la carretera elegida.
- `MapTopBandTest` — 5: la banda es la ranura más alta, cerrar una ranura devuelve la pantalla, y
  **la carta del SDK es una ranura** que la app pinta debajo: la banda es la más alta de las dos, no
  la suma, y retirar la carta del SDK deja la banda de la app.
- `MapBottomBandTest` — 8: la banda es la ranura más alta, la sala es la carta (no el hueco de abajo),
  la carta mueve el encuadre fuera de sí, una carta de más de media pantalla deja área visible, la ruta
  entra entre el panel y la carta, **el bloque de rutas de `🛣` levanta la banda**, **la carta de
  tiempo/llegada del SDK es la pared de abajo donde la línea para**, y sin carta el pie de 168 dp es el padding.
- `MapLeftBandTest` — 6: el borde medido de la carta (104 dp + **4 dp** de margen = **324 px**), el
  padding que la cámara paga (**348 px**), el centro que se mueve a la derecha (**636 px** de 1080), el raíl
  entre las dos paredes, la sala de la guía (76 dp: pasa el suelo de la línea, no el suelo de páginas,
  y el raíl toma la sala entera), y las tres bandas dejando un rectángulo visible.
- `LinePoiAjustesTest` — 5: la clave `ajustes/line-poi::gas` es teléfono-único, la sección no es la
  de los chips de paradas, la fila de Ajustes es la mesa `RoadPois.CATS` con el radar sin tipo de Places, el tick
  escribe la Flow y el raíl contesta, el pref redondo, y la línea read-only (ninguna clave de anillo,
  la puerta de `📷` sigue siendo la de las capas).

```
powershell -File tools/test-jvm.ps1
powershell -File tools/test-jvm.ps1 -Slug route-line -Filter es.penlopjo.kovenav.RouteLineTest
powershell -File tools/test-jvm.ps1 -Slug route-recalc -Filter es.penlopjo.kovenav.RouteRecalcUiTest
powershell -File tools/sweeps.ps1            # ring-keys + los dos sweeps (comprobación)
```

## Prueba de campo (requerida, no cerrada por el JVM)

La línea entra en la pantalla de la Kove, y el encuadre lo manda la cámara del SDK:

1. `Calcular` con dos paradas, `🛣` abierto, `Ver ruta`: la línea amarilla **no** pasa por detrás de
   la carta de la izquierda, y el log escribe `la línea de ruta ocupa Npx de la izquierda` y
   `la carta de ruta ocupa Npx de abajo`.
2. Guía con el teléfono (sin moto): con la carta de guía y la carta de ruta en su sitio, la línea
   de la izquierda **aparece debajo de la carta de indicaciones**, en la sala entre la banda de arriba
   y la carta de ruta, y el log escribe `la línea de ruta ocupa Npx de la izquierda`. La línea debe ser
   lo más larga que esa sala permite.
   La carta de giros **del SDK** y la carta de giros **de la app** no se solapan, y el log escribe
   `la carta de giros del SDK ocupa Npx de arriba`; la línea y las cartas de la app empiezan debajo.
2a. **Ocultar y mostrar la ruta**: al cerrar la carta/panel y volver a abrirla, la línea **no vuelve a la
   esquina superior izquierda**. Toca `🛣`, `🗺`, la barra de búsqueda (la pill, que abre la fila de
   chips, y **sólo existe con la carta vacía**: cargada, ni la pill ni la fila están en la pantalla ni en el
   anillo) y `Calcular`; el log debe escribir la banda de arriba
   real (SDK, carta de la app, radar/panel/search) antes de la línea, y el rect `line` debe empezar por
   debajo de esa banda. Con la carta de ruta cerrada, la pared de abajo es el fondo de la pantalla: la línea
   se estira hasta el fondo, y al abrir la carta vuelve a pararse en el borde de arriba de la carta.
2b. Arrancar la guía en el **kilómetro 0**: el disco del rider está en la **fila de abajo** del raíl, no en
   la `🏁` de arriba, y el título de la carta dice `0,0 km de 35,6` (el Tbt de la guía anterior no manda).
2c. Ruta a Traspinedo con `⛽` y `📷` tickados en Ajustes, **una parada** en la carta: `Calcular`
   publica la poligonal, el log escribe `carretera del SDK: N punto(s)`, y la línea pinta las filas
   `⛽` y `📷` con la carretera por delante (`950 m` el radar). Con `Café` tickado, la fila entra sin
   clave nueva.
2d. La carta de la izquierda no come el mapa: `Ver ruta` encuadra la ruta **a la derecha** de la
   línea, y entre la línea y la columna de tejas quedan más de 150 dp de carretera visible.
   Con **una sola parada** en la guía, la línea pinta la `🏁` en la fila de arriba y el relleno del SDK.
3. Guiando con el teléfono dormido: el raíl se rellena **de abajo hacia arriba**, las filas muestran
   `⛽ 2,4 km` y
   `📷 950 m`, el disco del rider va en el ratio **subiendo**, y las filas no se pisan con los discos.
   Al avanzar 2 km, el disco tiene que estar **más arriba** que antes y el relleno tiene que cubrir la
   fila del `⛽` que ha quedado por debajo del disco.
3a. **La escala con dos marcas pegadas**: una gasolinera a 10 km y un radar a 11 km en un raíl corto.
   El raíl pinta **el radar en la fila de su km** (la prioridad, `RouteLine.rankOf`) y **no** pinta la
   gasolinera; el log de pintado escribe `1 caída(s)`, y ninguna letra está empujada fuera de su km. **La
   carta no pinta pie de cuenta**: sólo el título, el raíl y las filas. Al alejar las dos marcas (10 km y
   20 km), las dos filas pintan en su sitio, y el log dice `0 caída(s)`. En el móvil, la misma prueba con la
   carta de la izquierda cerrada: las filas coinciden con las de la TFT, y la carta no tiene resumen.
4. `pantalla 80 %` de `tools/tft-bank.ps1`: con la carta de radar y la línea alta en el top-left,
   la pantalla sigue legible, y `p50`/`p90` de `calentado`, `ultima red` y `frame` no suben respecto
   a la sesión anterior.
5. `tools/fps.ps1`: los `bytes=` (KB/s entregados) no caen con la carta pintada.
6. Tickar `Café` en Ajustes con el teléfono dormido: la fila de la TFT aparece sin anillo nuevo
   (`tools/ring-keys.ps1` sigue verde), y el log escribe la línea de la fila.
7. **Recálculo interno**: guiando, salirse de la carretera y dejar 8 s fuera (router) o forzar el
   rerouting del SDK. La carta de ruta desaparece, la línea queda visible, el disco no se queda en la
   meta vieja, y el log escribe `la carta de ruta se oculta, la línea de ruta se renueva con la nueva
   carretera`.
8. **Radar de 50 m**: un `📷` de una carretera paralela a 1 km **no** se pinta en la línea; un radar a
   la vera de la carretera, mirando a la ruta, sí aparece. `tools/ring-keys.ps1` no gana clave con
   `Café` ni con el radar.
9. **La cota de lo que se ve desde el manillar** (A32, la causa de que el raíl pinte una gasolinera que no está
   en la vía real): ruta larga con `⛽` y `☕` tickados, `Calcular`, y leer la línea **en la carretera**. La gasolinera
   de la vera tiene que pintarse; la de la carretera paralela **no**, aunque esté en la fila de chips y en el pin
   del mapa. El log de la línea (la del raíl del teléfono y la `línea TFT:` del pintado) escribe la medida: `cota
   150 m · 2/4 dentro (la más lejos 121 m) · 2 fuera (la más cerca 299 m)`. Esa lectura fija la banda: si el rider
   **ve** una de las que quedaron fuera, la cota es corta (subir dentro de 100-200 m); si el rider **no ve** la que
   entró, es larga (bajar). La cota se cambia en `RouteLine.MAX_OFF_KM` y se fija en `RouteLineTest`;
   `tools/ring-keys.ps1`
   no gana clave, y la fila de Ajustes escribe los metros en vigor. En la mesa (telón sin bici) se midió la
   **puerta**, no la carretera: `línea de ruta: 7 marca(s), banda arriba 0px, carta arriba 1427px, sala 491dp,
   raíl 491dp -> pintada · cota 150 m · 2/17 dentro (la más lejos 121 m) · 15 fuera (la más cerca 369 m)` y
   `línea TFT: 2 fila(s) en 182px de rail · 4 caída(s) · ⛽ Gasolinera 📷 Radar · cota 150 m · 0/9 dentro (ninguna
   dentro) · 9 fuera (la más cerca 224 m)`. Las dos puertas que la mesa arregló: el `if/else` sin paréntesis
   (la cota salía sólo en `no pintada`) y la `línea TFT: carta cerrada: UI en TFT apagado` (con la carta cerrada
   el log callaba). En la mesa la cota de 150 m pintó **2 filas** de las 5 que caben, y la banda de 100-200 m
   quedó fijada por la lectura del rider el 2026-11-28 (`parece que funciona mejor`): A32 cerrada con 150 m en
   vigor. El item queda como **comprobación de regresión** en la carretera: la gasolinera de la vera se pinta y la
   de la carretera paralela no.
