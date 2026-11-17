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
