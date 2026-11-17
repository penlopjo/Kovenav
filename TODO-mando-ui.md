# Lista: UI del mapa mandada por los botones Bluetooth (QXS-001 + llave del manillar)

Auditoría del anillo de mandos: qué falta para que el rider maneje **todo** el mapa de la
moto con los 5 botones Bluetooth, con guantes, y con el móvil dormido en el bolsillo.

## Protocolo de gestión (cómo se usa esta lista)

- Cada tarea tiene: estado `[ ]` pendiente / `[~]` en curso / `[x]` hecha / `[!]` bloqueada.
- Al terminar una tarea: marcar `[x]`, escribir la línea `commit:` con el **mensaje** del commit
  (el hash se lee con `git log --oneline`), y dejar la evidencia de campo si se midió en la bici
  (líneas `mando:` / `TFT:` del log, pegadas en el commit).
- Una tarea por commit, mensaje claro en español (convención del repo).
- ``.\gradlew.bat test` y `powershell -File tools/ring-keys.ps1` tienen que pasar antes de marcar
  `[x]`.
- Las tareas que tocan TFT/BLE/cámara marcan `[hardware]`: **no se consideran hechas**
  hasta medirlas en la Kove real (pantalla TFT + manillar), no en el emulador.

## Estado de la maquinaria (lo que ya vive, no hay que tocar)

- `core/RemoteUiFocus.kt` — el anillo es una **clave**, no una posición; los controles se
  registran solos al medirse, ▲▼◀▶ mueven al vecino más cercano, `●` acciona. Puerta de
  **escape por owner** (`registerEscape` / `escape`): `● doble` cierra un nivel de la pantalla
  que está en frente, y la raíz contesta en el log.
- `ui/RemoteUiCompose.kt` — `remoteUiTarget` / `remoteUiRing` / `RemoteUiScreen(owner)` con
  lambda fresco y gate por owner.
- `kove/RemoteControlManager.kt` — modo UI por defecto, `●` long = modo mapa ↔ UI, toast al
  pulsar, 8 canales del mando (`●` doble = escape), `KEY_POWER` = guiar/parar.
- `MapPreviewActivity.kt` (212, 960, 988) y `MainActivity.kt` (154, 330, 356) — owner
  `map` / `main`, `dispatchKeyEvent`.
- `mirror/TftRemoteUi.kt` + `TftPanelOverlay.syncRing()` (289-339) + `paintRing` — la TFT es
  pantalla del anillo cuando el móvil duerme.
- `mirror/TftUiOps.kt` — toda pulsación de la TFT es la misma escritura de Flows/prefs.

## Fixed (geometry of the result row)

- [x] **The result row and the chips row reserve the tile rail** (`4774ee7`) and they do it **only
  once**, in the container that carries pill + chips + results (a `BoxWithConstraints` with
  `padding(end = rail)`); before, each block repeated the inset, so the cards paid **two** rails
  (search column ~195 dp in a 375 dp portrait, text column ~49 dp).
- [x] The **size of the row comes from the width**: `rowSearchTiles(maxWidth)` returns
  `(photo square, action tile)` keeping a floor of **150 dp for the words** — that was the real bug:
  with a fixed photo of 52 and fixed tiles of 34, on a 360 dp phone the names only had ~113 dp and
  every word broke one under the next (a vertical strip of letters). The square is the first casualty
  (52 → 40 → 0 dp), the tiles get a third of the rest (20..36 dp); the actions stay tiles
  `RowActionChip` (light fill + thin border, never bare glyphs), the card keeps a **fixed width**
  (`fillMaxWidth` + `weight(1f)` on the text) so the taps line up in one column, and the lines that
  must not wrap take `maxLines = 1` + `Ellipsis` (the full address goes to `★`, which opens the card).
  commit: `result row: the width of the words comes first (rowSearchTiles)`


## Pendientes y bugs que el código ya puede cerrar

2026-08-13 · [hardware] P0 TFT: la TFT mostraba solo el mapa, sin tejas, sin caja de búsqueda, sin paneles
`TftPanelOverlay.renderAll` ponía la ventana entera `GONE` con `UI en TFT` apagado. La regla queda escrita: `UI en TFT` apaga las tarjetas del móvil que se espejan (píldora, chips rápidos, resultados, tarjeta de ruta, tarjeta de radar, barra de guía), **no** la columna de tejas `N ◎ + − 🗺 📍 🛣 ■` ni los paneles del slot de arriba. `🗺` es la puerta del propio chip `UI en TFT`, así que con la columna apagada el interruptor no tiene vuelta y el manillar se queda sin ninguna puerta. La columna se pinta siempre (`renderTiles` fuerza `tilesBox` visible), `renderAll` mantiene la ventana `VISIBLE`, y `PanelRing.visibleInOverlay` mira los **ancestros**: una fila de una tarjeta `GONE` no está en la TFT, así que sus tejas no entran en el anillo (`●` no puede pulsar lo que el rider no ve). `RemoteUiFocus.activeOwner` deja de pedir `UI en TFT` para que la TFT mande, y `TftRemoteUi.renderRemoteUi` pinta la ventana.

Y el factor de escala, la otra mitad del mismo síntoma: con 0.5 una letra de tarjeta es 15 px = 1,2 mm y una teja 44 px = 3,5 mm, la mitad del tamaño físico que el mismo control tiene en el móvil (2,4 mm, 7 mm), y por debajo de 1,5 mm el reading del manillar no lee. 0.7: letra de tarjeta 21 px = 1,67 mm, teja 61 px = 4,8 mm, y las 8 tejas de guiando siguen cabiendo (8·61 + 7·11 = 565 px, de y 152 a 717, encima de la tira de datos que empieza en 768; a 0.75 la teja es 66 px y `■` cae bajo la tira, fuera de la pantalla, y el anillo la rechaza). El log lo comprueba: `columna de tejas: N tejas de y 152 a ... · la última teja queda X px por encima`, y el log del espejo dice `espejo de UI apagado · los tiles siguen en la TFT`.

Prueba de campo: `▲▼` sobre las tejas de guiando (la última debe quedar por encima de la tira de datos), palabras legibles al sol en la tarjeta de ruta y en la píldora, y con `UI en TFT` **apagado** `▲▼` recorre `◎ + − 🗺 🛣` (más `■` guiando): **`📍` sale de la columna con el espejo apagado**, porque las tejas que abren tarjetas espejadas no se dibujan — una puerta sin nada detrás es el botón muerto de P2, y el anillo debe rechazarla. `🗺` sigue siendo la puerta del chip `UI en TFT`. Con `UI en TFT` **encendido**, la píldora, los chips, los resultados, la tarjeta de ruta, la tarjeta de radar y la barra vuelven, `📍` vuelve a la columna, y `▲▼` entra en sus filas.

## Pruebas

- [ ] `.\gradlew.bat test` en verde en cada commit.
- [x] La **paridad del rect visible** (la regla de P2) se comprueba en la JVM, no en
      `tools/ring-keys.ps1`: los clips son la ventana de la sección y las franjas del HUD, y
      ninguna de las dos se lee en el código fuente. `RemoteUiRingTest` fija la regla de
      `RemoteUiFocus.visibleRect` (dentro, medio recortado, fuera, área cero), el chip de la
      tarjeta de capas recortado por `heightIn`, la clave de área cero que no se registra, el
      anillo que no se queda en la clave que salió de la ventana, la fila de la TFT bajo el
      salpicadero (`topStrip`/`bottomStrip`) y los clips anidados de una sección dentro de otra.
      commit: `mando QXS-001: el anillo sólo registra el rect visible (P2)`
- [ ] **Las líneas `commit:` de P0 y de P1 llevan hashes que no están en el historial**
      (`6345808`, `c17395b`, `13168d0`): el protocolo de arriba dice que la línea `commit:` lleva el
      **mensaje** y que el hash se lee con `git log --oneline`, así que los hashes escritos en la lista
      son un error de sesiones anteriores. Las entradas de P0 y P1 se limpian dejando el mensaje.
- [ ] `.\gradlew.bat installDebug` + sesión de campo: pegar en el commit las líneas
      `mando:` (modo UI, foco, accionada) y `TFT:` del log, porque el anillo se lee en la
      pantalla de la moto, no en el emulador.
- [ ] Ronda de campo final: anillo por todas las secciones (chips, resultados, waypoints,
      POIs, radares, alternativas, capas, tiles), con el móvil despierto y dormido.
