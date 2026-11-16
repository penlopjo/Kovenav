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
  registran solos al medirse, ▲▼◀▶ mueven al vecino más cercano, `●` acciona.
- `ui/RemoteUiCompose.kt` — `remoteUiTarget` / `remoteUiRing` / `RemoteUiScreen(owner)` con
  lambda fresco y gate por owner.
- `kove/RemoteControlManager.kt` — modo UI por defecto, `●` long = modo mapa ↔ UI, toast,
  7 canales del mando, `KEY_POWER` = guiar/parar.
- `MapPreviewActivity.kt` (212, 960, 988) y `MainActivity.kt` (154, 330, 356) — owner
  `map` / `main`, `dispatchKeyEvent`.
- `mirror/TftRemoteUi.kt` + `TftPanelOverlay.syncRing()` (289-339) + `paintRing` — la TFT es
  pantalla del anillo cuando el móvil duerme.
- `mirror/TftUiOps.kt` — toda pulsación de la TFT es la misma escritura de Flows/prefs.

---

## P0 — Claves desalineadas (bugs, sin hardware)

- [x] `card-start` en la TFT: la TFT registraba `Seguir ruta` con la clave `label`
      (`mirror/TftPanelOverlay.kt:967`) y el móvil usaba `card-start`
      (`ui/PhoneMapScreen.kt:1473`). El anillo no se pintaba en la tarjeta de la moto en el
      botón más importante, y el `normalize()` perdía el foco al dormir el móvil.
      commit: `mando QXS-001: Seguir ruta se anilla con la clave card-start en la TFT`
- [x] `core/RemoteUiKeys.kt`: **una sola fuente de claves** del anillo, usada por
      `PhoneMapScreen`, `PhoneUi` y `TftPanelOverlay`. Hoy son literales duplicados en dos
      ficheros, así que la deriva es el modo normal de trabajo (la de arriba es la que se
      cazó). 44 claves del móvil, 41 de la TFT, todas desde RemoteUiKeys.
      commit: `mando QXS-001: las claves del anillo viven en RemoteUiKeys, no en literales`
- [x] Comprobación de paridad, dos mecanismos:
      - `tools/ring-keys.ps1`: lee los dos ficheros, saca las claves que cada registro usa, y
        falla si un registro escribe su propia literal, si la TFT anilla una clave que el móvil
        no registra, o si el móvil anilla una clave que la TFT no dibuja (fuera de la
        allowlist explícita: `PILL_VOICE`, `resCard`, `PREFIX_PANEL`).
        Simulado y visto en verde: cambiar `key = RemoteUiKeys.CARD_START` por
        `key = "Seguir ruta"` en una copia → `DRIFT` (literal + `CARD_START` no dibujada).
      - `app/src/test/.../RemoteUiRingTest.kt`: dos nombres no comparten clave, los
        constructores (`resRow`, `resAddStop`, `wayUp`, `variant`, `calc`, `alt`) producen las
        cadenas medidas, las dos copias de la sección de alternativas son dos claves, y
        `Seguir ruta` **no** es una clave.
      commit: `test: la paridad de claves del anillo móvil ↔ TFT se comprueba en la JVM y en ring-keys.ps1`

## P1 — Nada se desplaza con el mando (el hueco gordo) `[hardware]`

El anillo sólo ve lo que está **compuesto**; lo que está fuera del viewport no está en la
lista, y hoy no hay ninguna puerta de scroll. El anillo se queda en el último ítem visible y
`●` responde "no hay controles que accionar" → el rider lee un mando muerto.

Móvil (viewport que recorta y no compone):
- [ ] `ui/PhoneMapScreen.kt:761` `LazyRow` de chips rápidos: 10 chips + `✕` → sólo ~5
      compuestos. `Farmacia`, `Parking` y el `✕` que cierra la UI de paradas **nunca entran
      en el anillo**.
- [ ] `ui/PhoneMapScreen.kt:815` resultados `LazyColumn` 260 dp / 200 dp (guiando).
- [ ] `ui/PhoneMapScreen.kt:1494` waypoints `LazyColumn` 150 dp.
- [ ] `ui/PhoneMapScreen.kt:1600` POIs del camino `LazyColumn` 120 dp.
- [ ] `ui/PhoneMapScreen.kt:1672` radares del camino `LazyColumn` 110 dp.
- [ ] `ui/PhoneMapScreen.kt:1180` rutas alternativas `LazyColumn` 120 dp.

TFT (recorte + truncado, sin scroll en absoluto):
- [ ] `mirror/TftPanelOverlay.kt:424` `chipFlow(… maxRows = 2)`: 11 chips rápidos necesitan
      3 filas, así que el `✕` de cerrar **no se dibuja nunca en la moto** (el comentario lo
      admite: "the tick is done on the phone").
- [ ] `mirror/TftPanelOverlay.kt:843` `results.take(4)`, `982` `route.take(6)`,
      `1101` `roadPois.take(4)`, `1137` `radars.take(3)`, `1038` `variants.take(4)`.

Diseño que hay que construir:
- [ ] `core/RemoteUiFocus.kt`: registrar **viewport** por owner
      (`registerViewport(owner, bounds, onScroll)`) y, cuando `move()` no encuentra candidato
      en la dirección pulsada, desplazar una fila/página en esa dirección. La ráfaga de
      auto-repeat de ▲▼ (~155 ms) es el scroll natural; `LONG_MS` no dispara scroll.
- [ ] `ui/RemoteUiCompose.kt`: `Modifier.remoteUiScroll` sobre `LazyListState` /
      `ScrollState`, aplicado en los 6 sitios del móvil de arriba.
- [ ] `mirror/TftPanelOverlay.kt`: paginación por sección (lista completa, ventana de N
      filas, estado `page`), y **indicador `pág. 2/4`** en las dos pantallas, para que el
      rider sepa que hay más filas.
- [ ] Test JVM: scroll al borde de fila y de columna, y el anillo que se queda en la clave
      cuando la lista no tiene más páginas.

## P2 — El anillo miente: controles recortados sí se registran `[hardware]`

- [ ] Móvil: el panel de capas usa `verticalScroll` (`ui/PhoneMapScreen.kt:992`), que compone
      **todos** los hijos; los chips recortados por `heightIn(max = maxH)` se registran con
      bounds fuera de la tarjeta, el anillo cae en un chip invisible y `●` lo pulsa sin
      respuesta visible.
- [ ] TFT: `rectInOverlay` (`mirror/TftPanelOverlay.kt:288`) no mira el `Clip` ni las franjas
      del HUD (`topStrip` 128 px, `bottomStrip` 256 px): las filas recortadas bajo el
      dashboard del manillar se registran.
- [ ] Arreglo común: el registro recibe el **rect visible** y descarta targets fuera; y
      `focused` no puede quedarse en una clave que ya no se dibuja.

## P3 — El mapa de la moto no es un control `[hardware]`

- [ ] Añadir un punto en el mapa es **sólo long-press táctil**
      (`MapPreviewActivity.kt:863`), no hay `setOnMapClickListener`: con guantes no hay
      puerta.
- [ ] Tile `＋` **"añadir el centro del mapa como parada"** en las dos columnas
      (`ui/PhoneMapScreen.kt` ~646, `mirror/TftPanelOverlay.kt` renderTiles 639-645). Clave
      distinta de `+` (zoom), para que el anillo no pulse el zoom.
- [ ] `mirror/TftUiOps.kt`: `addCentre()` (snap de `CameraMirror` + `RouteOps`) y la puerta
      del móvil equivalente en `MapPreviewActivity`.
- [ ] Modo **paneo**: en modo mapa ▲▼ = zoom, `◎` = centrar, ESC = encuadrar; hoy no se puede
      mover la cámara a un punto para añadirlo. Tile `✥` (paneo) que convierte ▲▼◀▶ en
      desplazamiento de cámara por una fracción de pantalla, y `●` = añadir el centro.
- [ ] Test JVM de la clave `＋` (que no sea la de zoom) y del orden centro → añadir.

## P4 — Texto, voz y cobertura de pantallas `[hardware]`

- [ ] Escribir es imposible, y la voz es sólo del móvil: `pill-voice` se registra en el móvil
      y la TFT dibuja `🎤` sin anillo a propósito (`mirror/TftPanelOverlay.kt`), y
      `TftUiOps` no tiene voz ni teclado. Con el móvil en el bolsillo el rider sólo tiene los
      chips rápidos, y esos están recortados (P1).
- [ ] Puerta de voz en la TFT: el servicio de mirroring arranca una actividad que corre el
     recognizador y escribe `KoveState.voiceSearch`; la pill de la TFT se pinta desde el Flow,
      así que el dictado se lee en la pantalla de la moto.
- [ ] Owner `main`: `ui/PhoneUi.kt:756` registra sólo `Tile`. Los `OutlinedButton`
      (`PhoneUi.kt:481, 590, 598, …`), `Switch`, `PermRow`, el `← Main` de `TopBar` y los
      botones de la pantalla de búsqueda no están en el anillo → el anillo anda por 5 tiles.
- [ ] Mientras guía: la tarjeta de ruta (`Seguir ruta`, `Vaciar`, ▲▼✕ de waypoints) está
      oculta en las dos pantallas, así que no se pueden editar paradas a mitad de viaje.
      Decidir: abrir la tarjeta guiando, o una sección "lista de paradas" en el anillo.
- [ ] Las alternativas del panel de capas son sólo del móvil: `panel/alt`, `panel/calc`,
      `panel/var::…` (`ui/PhoneMapScreen.kt:1158, 1165, 1189`) no se dibujan en la TFT
      (`renderLayers` no pinta la sección). El panel de capas es el único panel que se abre
      **mientras guía**, así que elegir ruta a mitad de viaje no tiene anillo en la moto.
      Hoy está en la **allowlist explícita** de `tools/ring-keys.ps1` como gap conocido
      (`PREFIX_PANEL`): cuando la TFT pinte la sección, la entrada se borra y la comprobación
      vuelve a ser estricta.

## P5 — Presupuesto de teclas y ergonomia (decisiones, no código)

- [ ] 5 botones físicos: hoy UI = ▲▼◀▶ mueven + `●` acciona, `●` long = modo, ◀/▶ long =
      POWER = guiar/parar. Falta una puerta de **volver/cerrar** global y una de **página**.
- [ ] Decidir: el `✕` de la fila de chips es la puerta de cerrar hoy; ¿hace falta una tecla
      "cerrar el panel que está abierto" (ESC del manillar, `HandlebarKey.ESC`, está
      asignada a encuadrar la ruta)?
- [ ] Decidir el orden de las tareas: P1 → P2 → P3 → P4, o P3 antes de P1 (el centro del
      mapa es la tarea que más autonomía da al rider con guantes).

## Pruebas

- [ ] `.\gradlew.bat test` en verde en cada commit.
- [ ] `.\gradlew.bat installDebug` + sesión de campo: pegar en el commit las líneas
      `mando:` (modo UI, foco, accionada) y `TFT:` del log, porque el anillo se lee en la
      pantalla de la moto, no en el emulador.
- [ ] Ronda de campo final: anillo por todas las secciones (chips, resultados, waypoints,
      POIs, radares, alternativas, capas, tiles), con el móvil despierto y dormido.
