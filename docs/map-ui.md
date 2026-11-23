# La columna de búsqueda del mapa y los huecos del techo (`PhoneMapScreen`)

El mapa tiene **un hueco arriba a la derecha** (tejas `🗺`/`🛣`), **una columna de búsqueda**
(pill + chips + resultados), **una columna de tejas a la derecha**, y **una carta de guiado arriba a
la izquierda**. La regla de qué llena el hueco vive en `KoveState`, nunca en un layout de Compose:
el teléfono y el panel pintado de la Kove pintan las mismas Flows, y una regla escrita en Compose
dejaría dos paneles en un solo hueco en la pantalla de la moto (`PanelSlotTest`).

## La columna de búsqueda (pill + chips + resultados)

- **La pill es la puerta de la fila de chips de paradas.** El toque de dedo en la barra abre la
  fila, `●` en la pill anillada del móvil la abre, y `●` en la pill `P` de la columna pintada de la
  Kove la abre: **una superficie, una llave** (regla 2). La teja `📍` salió de la columna de tejas:
  una teja que abría una fila colgada de la pill era la **segunda** llave de un solo estado, y la
  fila sólo se abre mirando la barra. La puerta **abre** (tocar con la fila abierta no la cierra:
  el toque que enfoca el teclado es el toque que el rider hace para corregir lo que dictó), y la
  puerta que cierra es la `✕` del final de la fila (`CHIPS_CLOSE`) y `● doble` de la escala de
  escapes. La fila se abre en los **dos** modos: añadir una parada a mitad de ruta usa la misma
  pill, las mismas tejas rápidas y las mismas cartas. La pill se pinta **siempre** guiando: una
  puerta que sólo existe cuando la fila ya está abierta es una puerta que el rider no puede
  pulsar, y la teja que la abría ya no está.
- `SearchPill` publica la puerta dos veces: el `Box` de la pill es `clickable` (el toque en la
  barra) y el `BasicTextField` publica `onFocusEvent` (el toque que enfoca el teclado), y las dos
  van a la misma puerta, `openChips`, que **sólo abre** (`KoveState.togglePois` es el estado
  compartido con la Kove, y el log nombra la superficie: `la pill del móvil` / `la pill del móvil,
  guiando` / `la TFT`).
- Guiando, la fila de pill cuelga **debajo** de la carta de giros del SDK (`guidingPillTop`, los px
  que la carta midió, ranura `MapTopBand.SLOT_SDK`), y la pila de guiado de la app cuelga **debajo**
  de la pill (`guidanceTop`), así que abrir la búsqueda nunca pinta sobre la instrucción que el
  rider está leyendo. La carta de radar sigue avisando (la vigilancia de 1 Hz, la voz, la vibración
  y el HUD de la Kove no son UI).
- La pill, las tejas rápidas y las cartas de resultados comparten **un solo hueco** con el panel de
  capas (`KoveState toggleLayers` / `searchTakesPanelSlot`), y viven en **un solo
  `BoxWithConstraints`** debajo de la pill, así que `maxWidth` es la anchura que realmente tienen
  (la pill sola nunca la reporta: su texto es fijo).
- La columna derecha de tejas manda el borde derecho, así que la columna de búsqueda reserva el
  **rail** (`12 dp + teja + 8 dp`, del mismo `tile` que calculan las tejas) **una sola vez**, en
  ese contenedor — nunca otra vez por fila o por chip. Aplicado dos veces, las cartas pagaban dos
  rails y la columna de letras se quedaba en ~49 dp y se plegaba en una tira vertical de letras.
- `rowSearchTiles(maxWidth)` decide la fila por la anchura en la que se pinta, con un **suelo de
  150 dp para las palabras** (lo único que no se paga encogiendo una letra): cuadrado de foto 52 dp
  sólo en filas anchas, 40 dp en tamaño medio, **0 dp** en un teléfono de 360 dp; `＋ 🏁` son tejas
  `RowActionChip` topeadas a 20-36 dp. La carta del lugar **no** es una teja: **el título es un
  enlace** (azul, subrayado) que trae y expande la carta en la fila; la teja `★` está fuera. Las
  cartas conservan anchura fija (`fillMaxWidth` + `weight(1f)` en el texto) para que los taps caigan
  en una columna; los nombres largos usan `maxLines = 1` + `Ellipsis` (una información = una línea),
  y el enlace del título abre la carta entera.
- ids de anillo sin cambios: `resRow` / `resAddStop` / `resFlag` / `resCard` (el enlace del título
  lleva `resCard`; `●` ejecuta la acción de la fila).

## El hueco de arriba a la derecha: dos puertas, exclusividad en `KoveState`

- El hueco guarda **dos tejas** (`🗺` capas, `🛣` rutas) y el **inquilino** de la fila de chips
  (`poisOpen`), cuya puerta es la pill; la exclusividad mutua está en
  `KoveState` (`toggleLayers` / `togglePois` / `searchTakesPanelSlot` / `escapePanels`).
- `toggleRoutes` sigue tomando el hueco en el mismo estado: abrir `🛣` cierra `🗺`, la fila de chips y
  la búsqueda escrita (las filas de la carta y el panel de capas no pueden cubrir el mapa a la vez), y
  cerrar `🛣` es un cierre simple que conserva el texto escrito.
- La fila de chips **no** es una acción de la carta de ruta: abrirla cierra el bloque de rutas, y `🛣`
  no abre capas, filas POI, chips de categoría POI, textos de ayuda, filas de radares, censo de
  radares, vigilancia de radares ni ninguna otra UI de POI. La carta de ruta tiene sólo acciones de
  ruta: `Calcular`, `Seguir`, `Vaciar`, filas de paradas, y las filas de rutas cuando el bloque está
  abierto. La superficie de POI es la UI de búsqueda/paradas, no la carta.
- La escala de escapes (`● doble`) empieza en el bloque de rutas de la carta, sigue en la carta de
  ruta, sigue en `🗺`, y acaba en la UI de paradas entera.

## La columna de tejas de la derecha

- La columna conserva **6 tejas planeando / 7 guiando** (`N ◎ + − 🗺 🛣`, más `■` guiando), y
  `btnBlock = 44.dp * tiles + 8.dp * (tiles - 1) + 120.dp + 96.dp` se calcula con las tejas que la
  columna tiene realmente en el modo. `🛣` se pinta en los dos modos: cambiar de ruta a mitad de la
  ruta es el sentido de la puerta. **`📍` no es una teja**: su llave es la pill, y la columna pintada
  de la Kove pinta la misma (`renderTiles` y la pill `P` de la columna), así que `tools/ring-keys.ps1`
  sigue viendo una llave por superficie (`MapCentreTest` fija que `📍` no está en la columna).
- La regla de color es **semántica**, no decorativa: `▲` / `＋` son acción cian, `N` / `◎` son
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

## La carta de giros la pinta la app, no el SDK

`PhoneGuidanceCards.GuidanceTurnCard` es la carta de giro arriba a la izquierda de la guía:

- `GuidanceCard.visible` la abre solo cuando `navRunning` tiene payload TBT (`maneuver` del SDK,
  `guidanceText` del router, o metros al paso).
- `GuidanceArrow` saca el glifo de la instrucción del router cuando no hay bitmap del SDK, y
  `KoveProtocol.koveIcon` mapea el entero de maniobra del SDK.
- `KoveSize.SDK_TOP` (64 dp) es la sala de arriba que la app deja a la carta del SDK.
- La carta lleva su `■` rojo propio (`RemoteUiKeys.GUIDANCE_STOP`, `RowActionChip` con
  `pal.danger` / `pal.onDanger`), y la columna derecha conserva la teja compartida `TILE_STOP`.
  `startGuidance()` pone `KoveState.navRunning` en true **de inmediato**, así que `■` se pinta desde
  el primer segundo, no tras el callback de `RouteStatus`.
- La regla la fija `GuidanceCardTest` y la banda la fija `MapTopBandTest`; la carta del SDK y sus
  paredes están en `docs/nav-sdk.md`.

## Comprobaciones

Tras tocar teja, bloque o filas: `powershell -File tools/ring-keys.ps1` (la carta registra
`TILE_ROUTES`, `card/calc`, `card/variants` y las filas; la carta de guiados `PhoneGuidanceCards.kt`
se escanea, y su cuadrado `guidance-stop` es un hueco teléfono-único documentado en el script,
porque el panel de la moto para la guía desde la teja compartida `TILE_STOP`).

**Prueba física requerida**: la carta de ruta cuelga abajo a la izquierda en la Kove (600x1024 a
320 dpi), sus filas se plegan dentro, y la línea amarilla no tiene que pasar por detrás. Las
comprobaciones de mesa (`capture.ps1`, volcado de vista) están en `docs/testing.md`.
