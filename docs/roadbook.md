# Roadbook (T4.2)

**Estado:** lote 1 hecho (parser puro + test JVM contra el ejemplo oficial). Lote 2 (panel de
solo lectura en móvil y TFT) y lote 3 (generar desde ruta/track) pendientes. El roadbook PDF del
rider (`rodibook-roadbook-2021-pro.pdf`, 2026-12-29) es **referencia visual y sólo-lectura**:
es una imagen raster 468×29998 px sin capa de texto, como el PDF escaneado de DMD2 (que se muestra
y se desplaza a mano; la navegación por filas es sólo de OpenRally).

## Qué es un roadbook OpenRally

Un GPX 1.1 con extensiones en el namespace `http://www.openrally.org/xmlschemas/GpxExtensions/v1.0.3`
(XSD oficial v1.0.3). Cada `<wpt>` lleva `<openrally:distance>` (obligatorio) y marcas: zonas de
velocidad (`dz` con contenido o `speed` suelto, `fz` cierra), peligros (`danger`, `wps` con `open`/
`clear` en metros según FIM), paradas (`stop` en segundos, `neutralization`), controles (`cap`,
`timecontrol` con `allowed` en minutos al siguiente, `checkpoint`), repostaje (`fuel`, `endfuel`,
`fn`/`ft`), servicios (`toilets`, `medical`, `fuel`…), dibujos (`tulip` y `notes` como texto,
PNG base64 o SVG, v1.0.0) y `show_coordinates`. Metadatos: `units` (metric/statute) y `distance`
total.

**Especificación y ejemplo**: OpenRally.org, **CC BY 4.0**, `github.com/openrally/openrally`
(`cross-country/openrally.xsd` y `cross-country/example.gpx`). Capturados el 2026-12-29 en
`tmp/sweeps/2026-12-29-roadbook/`; el ejemplo vive byte a byte en
`app/src/test/resources/openrally-example.gpx` (fixture del test JVM). **No inventar formato**:
la regla del `Todo.md` exigía especificación oficial y ejemplos con licencia antes de programar.

## Reglas del parser (`core/OpenRally.kt`)

- **El orden del fichero manda**: la tira se lee en orden, no por distancia. El ejemplo oficial
  repite distancias (0,5 antes que 0,51; 0,35 después de 0,6) y hay parciales negativos; `partials`
  es la diferencia entre filas consecutivas **en orden de fichero**.
- **DOM puro** (`javax.xml.parsers`), no `XmlPullParser`: el lector de `GpxKml` necesita Android y
  el test JVM no lo tiene; `javax.xml` existe en las dos partes y no añade dependencia. Entidades
  expandidas fuera y `disallow-doctype-decl` cuando el parser lo conozca.
- Un GPX sin ninguna fila con `openrally:distance` se **rechaza** (`IllegalArgumentException`):
  un track normal de GPX no es un roadbook.
- `drawingKind` clasifica tulip/notas en `TEXT` / `PNG` (base64 crudo o data URI, con magia
  `89 50 4E 47`) / `SVG`.

## Lotes siguientes

- **Lote 2**: panel de solo lectura (móvil + TFT) con el tema oscuro del PDF del rider como
  referencia; avance por posición + corrección manual; una línea de log por puerta (norma dura 5);
  superficie de lectura **sin clave de anillo** (norma dura 2).
- **Lote 3** (opcional): generar el roadbook desde la ruta/track cargada, como DMD2 (rumbo por
  bearing puro entre puntos; rotondas con la salida a su ángulo real).

## Comprobaciones

`OpenRallyTest` (6 tests): lectura completa del ejemplo oficial (21 filas, unidades y total),
marcas con atributos y valores, clasificación de tulips/notas, parciales con negativos, y rechazo
de un GPX sin filas openrally. Suite completa, `size-check`, `ring-keys`, lint baseline y
`root-sweep` verdes en el commit del lote 1.

## Lote 2a — reglas puras (`core/RoadbookStrip.kt`)

La fila actual es la **última cuya distancia quedó detrás del recorrido** andado; `gapToNext` es lo
que falta para la siguiente; `hasCoords` separa los roadbooks con coordenadas (los de verdad) de los
que mandan a mano; `advanceByGps` avanza sólo dentro de un radio de llegada de 150 m; `effectiveIndex`
suma la corrección manual del rider y la recorta a la tira; `resetOffsetWhenReached` borra la
corrección cuando el GPS alcanza la fila elegida. Test: `RoadbookStripTest` (7 casos).

## Lote 2b — carga y puerta

`core/RoadbookStore.kt` persiste el GPX byte a byte en `filesDir` y publica el `Book` en un único
Flow (norma dura 3: la TFT pintará la misma mesa). Se lee al arrancar en `KoveNavApplication`.
Puertas en `MainActivityRoadbookDoors.kt`: `importRoadbookUriDoor` (selector del teléfono; lectura y
parseo en `Dispatchers.Default`; un fichero ilegible o sin filas openrally dice su línea y **no
toca la tira que había**) y `clearRoadbookDoor`. La sección vive en `ui/PhoneUiRoadbook.kt`
(norma dura 9): estado + `Cargar/Sustituir` + `Vaciar` con confirmación en `remember`. Los botones
**no llevan clave de anillo todavía**: cargar o vaciar se hace parado, con el dedo; las claves de
desplazar la tira llegan con 2c/2d, cuando la TFT la pinte. Líneas de log en el área `roadbook`:
`'nombre' cargado: N fila(s) · total X km`, `'nombre' no es un roadbook OpenRally: la tira no se
toca`, `la tira se vacía` (norma dura 5).

## Lote 2c — la tira en el móvil

`RoadbookStore` lleva la **mesa compartida del avance**: `gpsIndex` (la fila que el GPS dejó
detrás), `manualOffset` (la corrección del rider) y la base contra la que el GPS borra la
corrección cuando alcanza la fila elegida. `publish` reinicia la tira; `feedPosition` avanza fila
a fila con las reglas de `RoadbookStrip` y `shiftManual` desplaza. `core/RoadbookWatcher` es el
único vigía que muestrea `KoveState.position` (el punto azul del SDK) y alimenta la mesa: el
avance **no depende de qué superficie esté abierta** (norma dura 3).

La sección pinta la ventana de 5 filas con la actual en negrita, el estado (fila n/mé, distancia,
siguiente) y el aviso cuando la siguiente fila no lleva coordenadas; los botones `▲ anterior`,
`siguiente ▼` y `↺ GPS` pasan por `MainActivityRoadbookDoors.shiftRoadbookRowDoor`, que dice su
línea de log. Sin claves de anillo todavía: se desplaza con el dedo parado; el mando llega con 2d.

## Lote 2d — la tira en la TFT

Sección nueva `PanelLayers.ROADBOOK` (`ORDER` y `GEOMETRY`), y su firma es la **lectura pintada**
(`RoadbookStrip.sigText`: ventana de filas, fila efectiva y corrección; vacía sin roadbook, así un
latido de GPS que no cambia la tira no la repinta). La carta cuelga al centro vertical del lienzo,
del borde izquierdo a la columna de teselas (`TftPanelTree.attachPanelCards`), y pinta desde la
mesa misma del móvil (`mirror/TftPanelRenderRoadbook.kt`: cabecera `ROA n/m · km`, ventana de 5
filas con la actual en `▸`, y la corrección manual si la hay). **Solo lectura**: sin clave de
anillo (norma dura 2) — el mando no tiene nada que mover en esta superficie todavía, y la
corrección manual vive en el móvil. `PanelLayersTest` pasa de 13 a 14 secciones. **Queda
[hardware]**: el ancho, el centro y el solape con raíl y teselas se verán en la Kove física o en
el banco (`tools/tft-bank.ps1`), no en el emulador.

## Lote 3 — generar el roadbook desde la ruta

`core/RoadbookGen.kt` es puro: recibe pares `(lat, lon)` y devuelve un `OpenRally.Book` o el texto
GPX que el parser del lote 1 vuelve a leer (ida y vuelta en `RoadbookGenTest`, 8 casos). El
bearing es la aproximación equirectangular de siempre; el giro de cada punto es la diferencia con
signo entre el rumbo de entrada y el de salida (`turnDelta`). Las filas salen de la geometría:
`Salida`, una fila por giro con tulipán de texto (la flecha del ángulo) y nota con el **ángulo
real** (`giro a la derecha (72°)`, `giro cerrado…`, `media vuelta…`), una fila por **rotonda o
horquilla** (cadena de giros del mismo signo con giro total ≥ 180° y cuerda ≤ 80 m: `↻` y la
palabra, sin contar salidas) y `Meta`. `Generar ruta` en la sección pasa por
`MainActivityRoadbookDoors.generateRoadbookFromRouteDoor`: persiste por `RoadbookStore.load`
(el texto generado vuelve por el parser, así la mesa y el fichero son la misma tira) y dice su
línea; sin ruta cargada lo dice y no toca la tira.

**Hoja a lienzo completo (2026-12-29, builds 23–25, a petición del rider)**: un roadbook se lee
como roadbook — **cada viñeta en la TFT, no el mapa**. Con roadbook cargado, `attachRoadbookSheet`
cuelga la hoja (`mirror/TftPanelTree.kt`) como **último hijo** del árbol: opaca y a lienzo
completo, sobre todas las cartas incluida la columna de teselas; su pigmento es el `screen` de la
mesa (`KovePal.screen`, opaco), no el `fill` de carta (el corredor de transparencia lo vuelve
translúcido y por detrás se verían el mapa y las cartas). Pinta cabecera (`KoveSp.SECTION` en
negrita) y hasta veintiuna viñetas (`RoadbookStrip.sheetWindow`: una antes de la actual, veinte
después) en `KoveSp.CARD`, con la actual en negrita y el acento. Sin roadbook la hoja queda
`GONE` y el panel vuelve al mapa. La hoja sigue de solo lectura: sin clave de anillo (norma dura
2); las claves del anillo para desplazar la tira son el siguiente lote.

**Notas con markup no son etiquetas**: el GPX de ejemplo oficial mete el `<svg>` del tulipán
dentro de `openrally:notes`; `RoadbookStrip.labelOf` ignora toda nota que empiece por `<`, porque
pintarla como palabra es la ficha «0.6 km · `<svg><img href=…`. Los tulipán PNG/SVG del ejemplo no
se rasterizan todavía: las viñetas de un roadbook generado (`RoadbookGen`) llevan tulipán de
texto (flecha del ángulo) y nota, que sí pintan.

**Lote 4 — el tulipán gráfico en la hoja (2026-12-29)**: el export Rally Navigator 2 / TerraPirata
(el que lee `woutervddn/rally-roadbook-reader`) lleva el tulipán como `data:image/png;base64,…`
en `openrally:tulip` y lo mismo en `openrally:notes`. `OpenRally.pngBytes` lo decodifica y valida
por la magia PNG (pura, test JVM); `OpenRally.tulipPng` cae a las notas si el tulipán no es PNG.
La hoja pinta cada viñeta como fila horizontal (`KoveSize.TULIP`, cuadrado de 32 dp) con el PNG en
un `ImageView` sobre el **papel** de la mesa (`KovePal.paper`, `TulipPaper`, un solo valor para los
dos modos: el papel no cambia con el sol, y los tulipanes de rally son trazo negro sobre blanco que
en la hoja oscura se perderían), y la etiqueta (`km · nota`) en `KoveSp.CARD`, en negrita y acento
en la fila actual, con lavado `accentSoft` detrás. Los tulipanes se decodifican una vez por
roadbook (caché de 64); un SVG no se rasteriza sin WebView y esa viñeta cae a su etiqueta.
`labelOf` ignora las notas que empiezan por `data:` como las que empiezan por `<`.

**Fix de campo 2026-12-29 (banco, build 21)**: la carta de la TFT no salía por tres fallos a la
vez — el texto nunca colgaba de la carta, el color del `TextView` quedaba en 0 (la receta de las
cartas de sólo lectura es `setTextColor(p.ink)` en el renderer, como `renderAemet`) y faltaba
`ring.beginSection(PanelLayers.ROADBOOK)`, sin la cual el rect de la carta no entra en el clip del
repintado de la capa (`TftFrameSource.compose`). Con los tres, `frame4.png` de
`tmp/device/2026-12-29-roadbook-tft/` la muestra centrada entre raíl y teselas.

**Limitación escrita**: sin cartografía vectorial no se distinguen rotondas de circunvalaciones ni
se cuenta la salida («toma la 2ª»); DMD2 cuenta salidas porque lee el cruce de OSM, nosotros no y
no se inventa. Generar **desde track** (puntos densos, sin convertir) sigue pendiente.
## Claves del manillar en la hoja (2026-12-29)

Con la hoja pintada en la TFT (`KoveState.tftUiMirror` y alguna tira cargada —PDF o GPX—),
`UP`/`DOWN` del manillar **mueven la hoja en vez de hacer zoom**: una carta tapada no necesita
zoom y el rider lee el roadbook con el pulgar del manillar. La regla pura es
`RoadbookStrip.sheetOwnsKeys(uiMirrored, hasPdf, hasBook)` (test en `RoadbookStripTest`); el
cableado está en `HandlebarKeyManager.shiftSheet`: la tira en PDF se desplaza 256 pt por pulso
(`SHEET_PDF_STEP_PT`), la OpenRally avanza o retrocede una fila (`RoadbookStore.shiftManual`).
`ENTER` y `ESC` conservan sus acciones de siempre (centrarse y encuadrar la ruta). Cada pulso
escribe su línea en el log con el área `manillar`: una tecla que no escribe es un mando muerto
que el rider no puede leer (norma dura 5). Sin hoja pintada, `UP`/`DOWN` siguen siendo zoom.
**[hardware]** probar con el manillar real: los pasos y la sensación del pulso largo.
