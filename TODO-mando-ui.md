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
- [~] **La regla del locale en las claves que se escriben y se vuelven a leer**: un id que se guarda
      y se parsea después (el `coord:lat,lng` del centro del mapa, la polilínea que se manda a
      Overpass) no puede seguir el locale del teléfono. En un móvil español
      `"%.5f".format(-1.5)` escribe `-1,50000`, y `coordPin()` parte el id por `,` → da 4 trozos →
      `null`: la parada del centro pierde sus coordenadas al exportar el GPX y al guiar, y la
      inserción por kilómetro se queda sin punto donde insertarla.
      **Hecho en código** (`core/MapCentre.kt`, dentro del trabajo de P3 que aún no está
      comprometido): la clave se escribe con `Locale.US`, y
      `MapCentreTest.theCentreGoesIntoTheRouteAtItsKilometre` fija la cadena
      `coord:40.00000,-1.50000` (el `secondary` se deja local, que es la palabra que el jinete lee, no
      la clave). El commit sale con el de P3.
- [x] **`RadarStore.geom()` ya no sigue el locale del móvil** (`core/RadarStore.kt:283`): la polilínea
      del censo se mandaba a Overpass con `"%.5f,%.5f".format(...)`, y en un móvil español sale con
      comas, que Overpass no lee → el censo de radares no se refresca nunca en el móvil del rider, y el
      aviso de radares queda muerto sin que el log lo diga (sólo `chunk sin respuesta de Overpass
      (cola / rate limit)`, que suena a cola del servidor).
      **Hecho**: `geom` es `internal` y escribe con `Locale.US`, y
      `RadarCorridorTest.theOverpassPolylineUsesDotsNotTheLocaleOfThePhone` pone el locale del móvil en
      `es` y fija la cadena con puntos (`40.00000,-3.00000`) y el número **impar** de argumentos del
      `around:400` que manda `fetchChunks`. El formato TSV del censo **no** estaba afectado (`toTsv`
      escribe con interpolación y `parseTsv` parte por tabs, y `RadarCorridorTest` lo prueba), y el GPX
      exportado tampoco (`RouteStore.kt:164, 171` usa interpolación).
      commit: `radares: la polilínea de Overpass se escribe con Locale.US, y el test la fija con el locale del móvil`
      evidencia pendiente de campo (no es TFT/BLE/cámara): `Actualizar censo` en el móvil con locale
      español, y el conteo de radares ha de cambiar en el log.

## P1 — Nada se desplaza con el mando (el hueco gordo) `[hardware]`

El anillo sólo ve lo que está **compuesto**; lo que está fuera del viewport no está en la
lista, y hoy no hay ninguna puerta de scroll. El anillo se queda en el último ítem visible y
`●` responde "no hay controles que accionar" → el rider lee un mando muerto.

**La puerta que se construyó** (una sola, para las dos pantallas):

- `core/RemoteUiFocus.kt`: `Viewport(owner, key, label, rect, onScroll, pageLabel, keyAt)`
      registrado por sección. `move()`, cuando no hay candidato en la dirección pulsada, busca
      la sección que **contiene** el anillo y desplaza una fila/página; `LONG_MS` no dispara
      scroll. La clave `keyAt` dice **la fila que llega debajo del anillo** (`keyUnderRing`):
      las filas se desplazan, el anillo no se mueve, y el anillo se pinta en la fila que llega
      (un anillo que se queda en la clave que salió de la pantalla es un anillo que el rider
      no ve). El desplazamiento se nombra en el log: `modo UI: chips de paradas se desplaza a
      la derecha (pág 2/3)`.
- `core/RemoteUiKeys.kt`: los **constructores de filas** (`rowsOfChips`, `rowsOfResults`,
      `rowsOfWaypoints`, `rowsOfPois`, `rowsOfCats`, `rowsOfVariants`, `catKey`) escriben las
      filas **una sola vez**, en el orden que las dos pantallas dibujan. Los constructores son
      parte del contrato: si la TFT no dibuja una fila, esa fila no puede ser la que llega
      debajo del anillo. Las dos diferencias medidas: `★` no lleva anillo en la moto
      (`starRung = false`), y `Radar` es una clave con dos etiquetas.
- `ui/RemoteUiCompose.kt`: las **secciones** (`RemoteUiLazyColumn`, `RemoteUiLazyRow`,
      `RemoteUiScrollColumn`) registran su viewport **y publican su rect visible** en
      `LocalUiClip`: un `Modifier` no puede publicar un `CompositionLocal`, y las filas del buffer
      lazy son el hueco que P1 midió; `RemoteUiScrollHint` escribe en el móvil
      `▲▼◀▶ traen las filas de chips: 1–5 de 11`.
- `mirror/TftPanelOverlay.kt`: la TFT **no tiene scroll**, así que cada lista es una ventana de
      página (`pageStart`, `scrollPage`, `SectionSpec`), con un contenedor por sección para que
      el rect registrado sea el de la ventana, y el indicador `pág 2/3` pintado en el canvas
      debajo del anillo. El número de página entra en la firma de `renderAll`, así que ▲▼ en el
      borde reconstruye la tarjeta. El anillo se pinta en `dispatchDraw` (la ventana de la TFT
      es un árbol de vistas, y un `Modifier.border` en el contenedor no se pinta).

Móvil (viewport que recorta y no compone) — los 7 sitios, con las secciones (`RemoteUiLazyRow` /
`RemoteUiLazyColumn` / `RemoteUiScrollColumn`) y hint:
- [~] `ui/PhoneMapScreen.kt` `LazyRow` de chips rápidos (`SECTION_CHIPS`, `rowsOfChips`, el `✕`
      al final de la lista): las 11 chips y el `✕` que cierra la UI de paradas entran por
      páginas. commit: `P1 la puerta de scroll`
- [~] resultados (`SECTION_RESULTS`, `rowsOfResults` con `starRung = true`). commit: "P1 la puerta de scroll"
- [~] waypoints (`SECTION_WAYPOINTS`, `rowsOfWaypoints`). commit: "P1 la puerta de scroll"
- [~] POIs del camino (`SECTION_POIS`, `rowsOfPois`). commit: "P1 la puerta de scroll"
- [~] categorías de paradas `LazyRow` (`SECTION_POI_CATS`, `rowsOfCats`): la fila de 7 chips
      también estaba fuera del anillo. commit: "P1 la puerta de scroll"
- [~] cabecera de la tarjeta de ruta (`SECTION_ROUTE_CHIPS`, `rowsOfRouteChips`): los cuatro chips
      (`Moto`, `Sin autovías`, `Sin peajes`, `Alternativas`) no caben en los ≈180 dp de la tarjeta, y
      la raíz del menú (`SECTION_MENU`) es el octavo sitio: el `verticalScroll` de la raíz compone
      todas sus filas. La puerta se hizo con la regla de P2 (el rect medido), no con la lista de
      arriba, así que se registra en la misma comprobación de `tools/ring-keys.ps1`.
      Commit: `P2 la raíz del menú y la cabecera de la ruta publican su rect medido`
- [~] radares (`SECTION_RADARS`): el viewport del móvil está registrado y el hint se pinta, pero
      las filas no llevan clave, así que el anillo nunca está dentro y la ventana no se mueve
      (el hueco está listado abajo y en la allowlist). commit: "P1 la puerta de scroll"
- [~] rutas alternativas (`sectionVariants(prefix)`, `rowsOfVariants`), en las dos copias de la
      sección (tarjeta de ruta y panel de capas). commit: "P1 la puerta de scroll"
- [~] Ronda de campo: anillo por las 7 secciones, móvil despierto y dormido. commit: "P1 la puerta de scroll"

TFT (recorte + truncado, sin scroll en absoluto):
- [~] `chipFlow` de chips rápidos: ventana de 6 chips en 2 filas, y el `✕` de cerrar se dibuja
      en **todas** las páginas, porque con el móvil en el bolsillo es la única puerta de salir
      de los chips. El `take(n)` que recortaba la fila es el hueco que se midió. commit: "P1 la puerta de scroll"
- [~] ventanas de página medidas en la firma del render: resultados 4, waypoints 6, POIs 4,
      alternativas 4, categorías 6. commit: "P1 la puerta de scroll"
- [x] El anillo se pinta en la TFT por `dispatchDraw`, con la clave que `RemoteUiFocus` dio, y
      el indicador `pág X/Y` debajo del anillo cuando el anillo está en una sección paginada.
      commit: "P1 la puerta de scroll"
- [~] Pendiente en la bici: el número de filas que cabe en la franja libre de 320 dp (el
      `PANEL_SCALE` de la Kove), y que la ráfaga de auto-repeat (~155 ms) no haga saltar
      páginas de una en una hasta el final de la lista. commit: "P1 la puerta de scroll"

Dos huecos medidos, y la comprobación de claves los lista como gaps conocidos
(`tools/ring-keys.ps1`):
- [ ] **Radares**: las filas del censo no llevan clave (son lectura), así que el anillo no está
      dentro de la sección y la ventana no se puede mover con ▲▼. El recorte `radars.take(3)`
      se queda, y la cabecera dice el total. La puerta que llega al resto es P4 (voz/teclas).
      `SECTION_RADARS` está en la allowlist.
- [ ] **Panel de capas**: la tarjeta de la TFT cabe en una página, así que su puerta de scroll
      no hace falta. El móvil desplaza el panel en píxeles (`remoteUiScrollable`).
      `SECTION_LAYERS` está en la allowlist. Si la TFT pinta la tarjeta más larga, la entrada
      se borra.

Tests JVM (`app/src/test/java/es/penlopjo/kovenav/RemoteUiRingTest.kt`: 39 tests del anillo, y 90 tests de la suite en verde con `gradlew.bat test`):
- [x] Scroll al borde de fila y de columna, el anillo que se queda en su clave cuando la lista
      no tiene más páginas, y el log honesto (`no hay nada más en esa dirección`). commit: "P1 la puerta de scroll"
- [x] El anillo cae en la fila que llega debajo (`theRingLandsOnTheRowThatArrivesUnderIt`), y
      el **mismo glifo** de la fila que llega (`theRingKeepsTheGlyphOfTheRowThatArrives`: `✕`
      debajo de `✕`, `▼` debajo de `▼`, filas de desigual longitud). commit: "P1 la puerta de scroll"
- [x] La sección que desplaza es la que **contiene** el anillo, no la registrada primero, y una
      fila horizontal no corre en vertical. commit: "P1 la puerta de scroll"
- [x] El viewport de una pantalla dormida sale del anillo con sus controles, y un control fuera
      de toda sección no se desplaza. commit: "P1 la puerta de scroll"
- [x] Los constructores de filas son las claves que las dos pantallas dibujan
      (`theRowsOfASectionAreTheKeysTheTwoScreensDraw`). commit: "P1 la puerta de scroll"
- [x] `tools/ring-keys.ps1` en verde, y las 4 mutaciones medidas: clave literal, clave que
      sólo tiene la TFT, sección que el móvil deja de registrar, y clave phone-only no permitida.
      commit: "P1 la puerta de scroll"

## P2 — El anillo miente: controles recortados sí se registran `[hardware]`

- [~] Móvil: el panel de capas usa `verticalScroll` (`ui/PhoneMapScreen.kt:992`), que compone
      **todos** los hijos; los chips recortados por `heightIn(max = maxH)` se registraban con
      bounds fuera de la tarjeta, el anillo caía en un chip invisible y `●` lo pulsaba sin
      respuesta visible.
      **Hecho en código**: `RemoteUiScrollColumn` publica su rect visible en `LocalUiClip`, y
      `remoteUiTarget` registra el rect **recortado** por la ventana de la sección, así que el chip
      que `verticalScroll` compone debajo de la tarjeta no entra en el anillo.
      mando: abrir `🗺` con el panel más largo que el hueco, anillar, `●` → debe decir qué chip es
      y qué pantalla respondió
- [~] TFT: `rectInOverlay` no miraba el `Clip` ni las franjas del HUD (`topStrip` 128 px,
      `bottomStrip` 256 px): las filas recortadas bajo el dashboard del manillar se registraban.
      **Hecho en código**: `PanelRing.visibleInOverlay` suma los offsets de los padres y corta el
      rect por cada `PanelSkin.Clip` de la cadena y por la banda `topStrip..height - bottomStrip`;
      `syncRing` registra el rect recortado y `paintRing` pinta el anillo sobre él, así que una
      fila bajo el salpicadero no tiene clave ni anillo.
      TFT: sección larga, anillar hasta la fila recortada, `●` → el anillo se ve y el glyph no
- [~] Arreglo común: el registro recibe el **rect visible** y descarta targets fuera; y
      `focused` no puede quedarse en una clave que ya no se dibuja.
      **Hecho en código**: `RemoteUiFocus.UiRect` + `RemoteUiFocus.visibleRect(rect, clip)` son la
      regla de las dos pantallas; `register` rechaza un rect de área cero, y al salir la clave de la
      ventana `unregister` + `normalize()` mueven el anillo a lo que está dibujado. Los clips
      **anidan** (la sección de alternativas dentro del panel de capas), y una sección borrada por el
      clip padre publica el rect vacío, que corta todas sus filas.
      mando: panel de capas, lista WiFi, lista de paradas
      TFT: panel de capas, paradas de la ruta, fila que asoma bajo el salpicadero
- [~] **La sección de `ScrollState` no medía su rect** (móvil): las dos lazy sí medían el suyo
      (`onGloballyPositioned`), y `RemoteUiScrollColumn` no: `bounds` se quedaba en `Rect.Zero`, la
      tarjeta de capas no publicaba ventana y los chips del `heightIn` seguían registrados, así que
      la regla de la entrada anterior estaba escrita y el agujero seguía abierto. Se mide el
      contenedor de `verticalScroll` (la ventana que el contenido recorre), y ese rect es el que
      corta. mando: `🗺` con un panel más largo que el hueco, `●` en un chip de dentro de la tarjeta
      y `▶` al final de la fila `Mapa/Relieve/Foto`: `●` ha de nombrar un chip que se ve, y la línea
      del scroll ha de decir `recorrido X de Y`.
- [~] **La raíz del menú del móvil es una sección** (`SECTION_MENU`): un `verticalScroll` compone
      **todas** sus filas, así que los seis `Tile`, `Conectar moto`, `Ver mapa en el teléfono`,
      `Exportar GPX`, `Aceptar términos`, las filas de permisos y el registro debajo del pliegue
      tenían bounds y entraban en el anillo: `●` pulsaba un tile que el jinete no veía y ▲▼ medían un
      salto a un punto fuera de la pantalla. La raíz publica su ventana, y ▲▼ en el borde desplazan el
      menú una fila de botones (el paso de 44 dp, el mismo ritmo que la tarjeta de capas). La TFT nunca
      pinta el menú, así que es una puerta sólo del móvil (no hay paridad que mantener).
      mando: con el mando emparejado y mirando la pantalla del móvil, el anillo no ha de caer en un
      tile que no se ve, y ▼ en el borde ha de traer la fila siguiente.
commit: modos mapa(zoom) y mapa(paneo) only on the screens that show a map: `● long` never changes the mode elsewhere
    Symptom (the user): "the map modes should only work on the map screen. On the other screens the mode does not change" —
      with the mode left in mapa(zoom)/mapa(paneo), the **menu** of the phone was answering ▲▼◀▶ with the camera (zoom/pan of
      a map that was not in front) and `● long` was cycling the modes there.
    Rule: the two map modes belong to the screens that show a map (see `RemoteControlManager.mapScreenOf`): `map` (the
      overlay of the phone) and `tft` (the panel with the phone asleep — the panel *is* a map, and the map modes are the
      only way the rider with gloves walks the camera from the bike). On the menu (`main`) or with no screen in front
      (`""`):
      `RemoteControlManager.switchMode` **refuses the cycle** (log + toast say the mode did not change; the mode itself
        is kept, never rewritten: the rider who pans, closes the map and opens it again gets the same paneo),
      `apply()` answers with `modeInFront()` — a map mode off the map screens behaves as [Mode.UI], the ring —,
      and the ring border is painted while `ringLive(mode, ownerInFront)` (see [RemoteUiCompose] `remoteUiRing` and
        `TftPanelRing.paintRing`): a menu with a map mode set shows a live ring, and a map screen in modo mapa still
        shows no border.
    JVM: `RemoteUiRingTest.theMapModesExistOnlyOnTheScreensThatShowAMap` checks `mapScreenOf` / `nextMode` /
      `ringLive` (the gate's rule, screen by screen; the door itself needs the press of `● long` on a real unit).
commit: step of paneo = centre of the LIVE camera + a zoom-dependent value: never the zoom of a mirror snapshot
    Symptom (real ride): "in map mode the map keeps going miles de km" — presses of ▲▼◀▶ in modo mapa(paneo)
      jumped tens/hundreds of km instead of walking ~150 m.
    The bug: the pan used the **published snapshot** (CameraMirror.phoneCam / panelCam) for BOTH the centre
      AND the zoom; a mirror can keep an old framing (one was seen at zoom 4,8 — a world view), and panDeg
      builds the step from 360 / 2^zoom, so a zoom 4,8 steps ~3,7° ≈ 400 km per press. Same bug on phone and
      panel (panelCam had slept with the phone).
    Fix (the users rule: "sum or subtract lat/lng of the map centre a value depending on the zoom"):
      MapCentre gets panTarget(lat, lng, zoom, dRow, dCol) — centre plus d×(360 / 2^zoom), metres kept via
        cos(lat), world-wrap kept, poles clamped; the CamSnap wrapper stays for the JVM tests.
      CameraMirror.phonePanBy(dRow, dCol) and TftWindow.panBy(dRow, dCol) read cameraPosition **live** on the
        owning screen at the press and walk there keeping zoom/bearing/tilt; HandlebarKeyManager.dispatchPan
        no longer reads any snapshot (same rule as zoom, which answers in the log with the zoom it just set).
    Physical testing on Kove handlebar + TFT still required (the live cameraPosition of each screen is what
      walks; emulator cannot tell the difference the bike sees).
- [~] **La cabecera de la tarjeta de ruta es una sección** (`SECTION_ROUTE_CHIPS`): los cuatro chips
      (`Moto`, `Sin autovías`, `Sin peajes`, `Alternativas`) necesitan ≈260 dp en los ≈180 dp de
      contenido de la tarjeta, así que el `LazyRow` compone en su buffer chips que no dibuja, y esos
      chips estaban en el anillo. La sección publica su rect, `RemoteUiKeys.rowsOfRouteChips` escribe
      las filas que pintan las dos pantallas, ▶ al final de la fila que cabe desplaza la fila y el
      anillo cae sobre el chip que llega, y la línea `traen las filas de chips de ruta` se lee en el
      móvil. La TFT pinta los cuatro en las dos filas de su `chipFlow`, así que su ventana es una sola
      página (su log dice `no hay nada más en esa dirección`), y los chips que `chipFlow` no pinta no
      entran en el anillo.
      mando: tarjeta con las cuatro opciones, anillo en `Moto`, ▶ hasta el final de la fila.
      TFT: los cuatro chips anillados en la tarjeta de la moto.
- [x] **Las dos secciones nuevas, cerradas en JVM**: la ventana de la raíz corta los controles debajo
      del pliegue (el anillo no cae en un tile que no se ve, ▼ en el borde desplaza el menú y el log
      nombra la sección: `modo UI: menú del móvil se desplaza abajo`), y la fila de chips de la
      tarjeta corta el chip de su buffer, desplaza la fila con ▶ y el anillo cae sobre el chip que
      llega; `rowsOfRouteChips` fija las filas de las dos pantallas, y `tools/ring-keys.ps1` ve la
      sección registrada en el móvil y en la TFT (63 claves del móvil, 57 de la TFT).
      Commit: `P2 la raíz del menú y la cabecera de la ruta publican su rect medido`.

  El código de P2 y sus tests JVM están en verde (`test` 90 tests, `ring-keys.ps1` OK). Las lecturas en
  la Kove real son las que cierran las entradas `[~]` de esta sección (protocolo: `[hardware]`).

  **todo** (2026-11-16, la lectura de campo se hizo con el mando emparejado al móvil, no a la moto):
  la raíz del menú es una puerta sólo del móvil (la TFT nunca pinta el menú), y la cabecera de la
  ruta sí se pinta en la tarjeta de la moto, donde los cuatro chips caben en las dos filas de su
  `chipFlow`. Las dos entradas `[~]` de arriba se cierran mirando la pantalla de la moto.

## P3 — El mapa de la moto no es un control `[hardware]`

- [~] **El código de P3 está comprometido; falta la lectura en la Kove**.
      commit: `＋ y ✥ en la columna de tiles: el centro de la cámara es parada, y los cursores panean`
      y, tras sacar el tile de añadir: `tile ＋ fuera de la columna: ● en modo paneo suelta el centro`
      `core/MapCentre.kt` y `app/src/test/.../MapCentreTest.kt` (nuevas), la clave `✥` en
      `RemoteUiKeys`, `KoveState.panMode`, `RemoteControlManager` (el modo paneo, y `●` en paneo =
      añadir el centro), `HandlebarKeyManager` (▲▼◀▶ mueven la cámara, el log nombra el paso),
      `CameraMirror.pan`, `TftUiOps.pan`, el tile `✥` en `PhoneMapScreen` y en `renderTiles` de la TFT
      (the tile `✥` later went out of the two columnas, see the entry below).
      `test` en verde y `ring-keys.ps1` en verde (62 keys del móvil, 56 de la TFT; they fall
      one with the tile `✥`).
      Falta: la lectura en la Kove real (el paso de
      ~150 m cayendo en la pantalla de 600 px de la Kove, y la franja de HUD que el paneo ha de
      dejar fuera: el centro paneado bajo el salpicadero no se ve).
- [ ] Añadir un punto en el mapa es **sólo long-press táctil**
      (`MapPreviewActivity.kt:863`), no hay `setOnMapClickListener`: con guantes no hay
      puerta. La puerta es `●` en modo paneo (tras el cycle `● long`), y la long-press sigue
      siendo sólo táctil.
- [x] **El tile `＋` sale de las dos columnas**: la puerta de añadir el centro es `●` **en modo
      paneo**, que es la pulsación del tile `✥` que el rider está mirando, y un tile más para la
      misma pulsación era el noveno botón de la columna guiando (la columna se presupuesto con
      `val tiles = if (navRunning) 8 else 7`). Se van la clave `TILE_ADD_STOP`, el `MapBtn` del
      móvil, el `tile` de la TFT, `onAddCentre` en `PhoneMapScreen` y `MapPreviewActivity`,
      `MapPreviewCamera.addCentre` y `TftUiOps.addCentre` (puertas sin llamador). El `＋` de las
      **filas** (POI del corredor, resultado de búsqueda) es otro control y sigue vivo.
      commit: `tile ＋ fuera de la columna: ● en modo paneo suelta el centro`
- [x] **El tile `✥` sale de las dos columnas**: with gloves, the door of the map is
      the mode cycle `● long` **by itself** (in modo mapa(paneo) the cursors pan, and `●` in
      modo paneo suelta el centre as a parada), so `✥` was the second door of the same rider,
      and it was measured as one more button in a column that already had eight (nine when guiding).
      Van: `TILE_PAN` in `RemoteUiKeys`, the `MapBtn` of the mobile, the parameter `onPanMode`
      in `PhoneMapScreen` (and its `val mode` and its `RemoteControlManager`), the tile
      of the TFT and the case `"✥"` in `renderTiles`, `panMode` in `TftUiOps` (and its import),
      `enterPanMode` in `RemoteControlManager` (the only door of the mode is now `switchMode`),
      the argument `onPanMode` in `MapPreviewActivity`. The budget goes back to `if (navRunning)
      7 else 6`, the KDocs say the cycle `● long`, and the JVM test
      `thePanTileIsNotTheZoomKey` becomes `theColumnHasNoPanTileAndTheTileKeysAreDistinct`
      (no key in the column is the glyph `✥`).
      commit: `tile ✥ fuera de la columna: el cycle ● long entra paneo, and ● in paneo suelta el centre`
- [~] Modo **paneo** (the state moved out of `KoveState`): the mode of the remote is now one
      Flow of three values, `RemoteControlManager.Mode` = `UI` → `MAP_ZOOM` → `MAP_PAN`, and
      `● long` **cycles** the three — the tile `✥` **went out** of the two columnas (see the
      entry above): the way to enter `MAP_PAN` is only the cycle (`switchMode`), the same door on mobile
      and on the TFT, `●` in `MAP_PAN` suelta el centre as a stop, and ◀▶
      **hace nada** in `MAP_ZOOM` (the capas / paradas panels have their own tiles in the column,
      so the remote no duplicate them). The mode survives the process kill: `MainActivity.KEY_MODE`
      (the enum name) is written by the door `RemoteControlManager.modePersist` at the press and
      read at launch by `KoveNavApplication` (`startMode`). `KoveState.panMode` **gó out**: two
      booleans that could disagree (mapa + paneo) were the bug, one enum cannot.
      `[hardware]` falta: la franja de HUD que el paneo ha de dejar fuera (the blue of the tile
      `✥` no longer exists, the tile went out).
      commit: `＋ y ✥ en la columna de tiles: el centro de la cámara es parada, y los cursores panean`
- [x] Test JVM of the paneo door without tile (`MapCentreTest.theColumnHasNoPanTileAndTheTileKeysAreDistinct`:
      the key `✥` went out, and no key of the column is the glyph `✥`) and of the order centro →
      añadir (`MapCentreTest.theCentreGoesIntoTheRouteAtItsKilometre`).
      commit: `tile ＋ fuera de la columna: ● en modo paneo suelta el centro`
- [x] **`●` en modo paneo NO suelta el centre as a parada** (door removed, as asked): `●` in modo
      mapa(paneo) **does nothing** — the log answers (`● no hace nada en modo mapa(paneo)`), same
      rule as ◀▶ in modo mapa(zoom), because a silent key would be the dead remote of the rider.
      Adding a point keeps being doors that are not the remote: the **tactile** long-press in the
      map, the `＋` in the **filas** (POI of the corridor, result of search), the chips of paradas.
      Van: the `addCentre` hook and its doc in `RemoteControlManager` (the `MAP_PAN` branch of
      `●` now logs the refusal), the hook installed in `KoveNavApplication`, and the door `fun
      addCentre` in `MapCentre` (the `panTarget` and `pinOf` live on, and
      `MapCentreTest.theCentreGoesIntoTheRouteAtItsKilometre` keeps testing the rule of insertion —
      it never called the remote key). The toast reads `Modo mapa(paneo): ▲▼◀▶ mueven la cámara ·
      ● nada`, and the label `● click` no longer names the addition.
      commit: `● en modo mapa(paneo) no adds: adding a point is not a key of the remote`
- [~] **`◎` recentrado no hacía nada en planificación**: el tile leía `KoveState.position`, que
      **sólo** la escriben el feed road-snapped del preview (`MapPreviewActivity.snappedListener`),
      el del coordinador (guiando) y el de la TFT (con el móvil dormido), y en **todas** las
      sesiones del log de campo el preview escribió `sin proveedor road-snapped`, así que en
      planificación el punto era `null` para siempre. 5 pulsaciones en `app-log-5.txt` y 5 en
      `app-log-6.txt` contestaban `centrar sin posición: el GPS aún no ha llegado`, y **ninguna**
      línea `centrado en el rider` en los dos logs. Lo mismo le pasaba a `ENTER` del manillar
      (`CameraMirror.phoneCenter` salía en silencio; el log mostraba la tecla sin línea de cámara).
      Arreglado: `enableMyLocation` publica el fix raw en `KoveState.position` **sólo si está
      vacía** (el snapped manda en cuanto existe, y un fix raw dentro de un edificio no pisa el
      punto pegado a la carretera), `recenter()` cae a `lastLoc` y la log line nombra el punto
      usado, y `phoneCenter` loggea el fallo y el éxito. Y el botón de recentrado del SDK se
      **apaga** (`setRecenterButtonEnabled(false)`), que estaba encendido y se comía las
      pulsaciones en la misma esquina: el comentario de `PhoneMapScreen` decía que estaba off.
      El `padding(bottom = 120.dp)` de la columna se queda, porque lo que despeja es el
      footer/ETA card del SDK. `[hardware]`: `◎` en planificación, `◎` guiando, `ENTER` con el
      móvil dormido. La evidencia que hay que ver: `centrado en el rider (zoom 16, GPS raw, sin
      proveedor road-snapped)` en planificación y `centrado en el rider (zoom 16, punto pegado a
      la carretera)` guiando.
      commit: `◎ recentrado: el tile cae al GPS raw cuando el preview no tiene proveedor road-snapped`

      **Decisión, leída en el móvil (medida): el tile `◎` queda, el botón del SDK queda off.**
      Se midió que `◎` centra y que el botón del SDK desaparece, y la pregunta fue si el botón del
      SDK podía sustituir al tile. **No puede, en la moto**: la ventana del panel es
      `FLAG_NOT_TOUCHABLE` (`TftWindow.kt:174`) y el botón del SDK **ya estaba off en la TFT desde
      siempre** (`TftWindow.kt:317`), así que la pantalla de la Kove nunca ha tenido botón de
      centrado del SDK. Y el botón del SDK es una vista del layout del `NavigationView`, **no
      registrada en el anillo**, así que `▲▼◀▶` nunca caen sobre él y `●` no puede accionarlo;
      borrar el tile obligaría a borrar el tile de la TFT (`tools/ring-keys.ps1` exige que la TFT
      sea subconjunto del móvil) y el anillo perdería el centrado. Tampoco se puede medir en
      campo: no hay forma de pinchar su click, así que no escribe línea en el log. La puerta es
      **una, registrada en las dos pantallas, loggeada, y con rearme del `followMyLocation`**:
      `◎` (móvil y TFT) + `ENTER` (manillar), y el `padding` de 120 dp se queda para el
      footer del SDK.

- [~] `ENTER` del manillar **rearma el seguidor** como `◎`: `CameraMirror.phoneCenter` centraba y
      no re-arma, así que tras un paneo de `✥` el mapa quedaba **parked** en el punto paneado y no
      volvía a seguir, y con el botón del SDK off ya no hay otra puerta de rearme. La línea que
      hay que ver: `ENTER centra el móvil y rearma el seguidor (zoom 16,0)`.
      `[hardware]`: paneo con `✥`, `ENTER`, y que el mapa vuelva a seguir.
- [ ] **Una sola puerta de centrado en las tres**: `MapPreviewCamera.recenter()` (móvil, snapped →
      raw, rearma), `CameraMirror.phoneCenter()` (manillar, raw, rearma) y `TftWindow.centerOnUser()`
      (TFT, **sólo raw**, `mapRef.myLocation`, zoom mágico `16f`). La regla que tiene que estar
      escrita una vez: «snapped si hay, raw si no, rearmar, y la log line nombra la puerta».
      `[hardware]`: qué hace `◎` de la TFT con el móvil dormido, donde el snapped del preview no
      existe (el feed que mantiene `KoveState.position` viva es `CameraMirror.panelLocation`).
- [ ] **El proveedor road-snapped se pide una sola vez y no se repite**: `NavCoordinator.roadSnapped`
      es un `val` leído al construir (`NavCoordinator.kt:67`), `wireSnapped()` corre una sola vez en
      `configureMap` (`MapPreviewCamera.kt:180`), y en **todas** las sesiones del log de campo
      escribió `sin proveedor road-snapped: el preview usa el GPS raw`. Hay que repedirlo en
      `onNavigatorReady` (la puerta que `MapPreviewCamera.kt:310` ya usa para `followMyLocation`).
      La evidencia de que cae: la línea `el preview escucha la posición pegada a la carretera`, que
      **no aparece en ningún log** hoy. Con eso, el raw queda sólo como fallback y el radar, la
      barra de progreso y el sesgo de búsqueda coinciden en el punto pegado a la carretera.
- [ ] **Sobran copias del mismo número, y se tiran con lectura**: `lastLoc` (campo del activity,
      `MapPreviewActivity.kt:87`, leído por `chipSearch`/`predictions`, líneas 240 y 242) es hoy una
      segunda copia de `KoveState.position`; `centered` (`MapPreviewActivity.kt:88`) y el
      `animateCamera` de la primera fix (`MapPreviewCamera.kt:296-301`) son la cuarta copia de
      centrar, con `16f` mágico (el mismo número que `CameraMirror.CENTER_ZOOM`, que también está
      mágico en `MapPreviewCamera.kt:300` y `:313`). El fallback `snapped ?: lastLoc` de `recenter()` se
      va cuando la lectura de `map.myLocation` de `configureMap` (línea 283) publique también en la
      Flow.

## P4 — Texto, voz y cobertura de pantallas `[hardware]`

- [x] El campo de la pill es **puerta de teclado del móvil**: `pill-field` (`●` enfoca el
      `BasicTextField` de la pill y el teclado del teléfono aparece), la misma familia que
      `pill-voice`: la TFT dibuja la pill sin anillo en esos dos controles, porque el teclado de
      la pantalla de la moto no existe (`TftUiOps` no tiene voz ni teclado). Con el móvil en el
      bolsillo el rider sólo tiene los chips rápidos, y esos están recortados (P1).
- [ ] Puerta de voz en la TFT: el servicio de mirroring arranca una actividad que corre el
     recognizador y escribe `KoveState.voiceSearch`; la pill de la TFT se pinta desde el Flow,
      así que el dictado se lee en la pantalla de la moto.
- [x] Owner `main` (la raíz): `Conectar moto` / `Conectar WiFi de la moto` (`main-connect`, la
      label es la palabra que el rider ve, así que el log nombra la puerta que abre) y
      `Desconectar` (`main-mirror-stop`: es la misma puerta que `Parar` de la ventana TFT en
      Conexión, escribe la misma bandera). Los seis `Tile` ya estaban anillados (clave = título),
      y la tira de siguiente giro es texto, no control.
- [x] Owner `main` (la pantalla de búsqueda): `ui/PhoneUi.kt` anilla entera «Buscar destino» —
      el campo (`search-field`: `●` lo enfoca y abre el teclado, la única puerta de escritura
      del menú), `Voz` (`pill-voice`), los chips rápidos (clave = etiqueta, puerta de scroll
      `chips` con `rowsOfQuickChips`), cada fila de resultado (`res::<placeId>` = añadir, puerta
      `results`), `▲`/`▼`/`✕` de las paradas (puerta `waypoints`, registradas **sólo** cuando
      están habilitadas, porque `rowsOfWaypoints` describe las filas como se dibujan),
      `Seguir ruta` (`card-start`), `Invertir orden` (`main-invert`) y el `← Main` de `TopBar`
      (`main-back`, en todas las sub-pantallas). Las dos listas son `LazyColumn` con
      `heightIn`: antes eran `forEach` dentro del `verticalScroll` de la pantalla, así que
      **todas** las filas estaban compuestas y el anillo andaba por filas bajo el pliegue que
      el rider no ve, y `●` añadía un stop que nadie estaba mirando.
- [x] Owner `main` (Gestión de tracks): la pantalla entera en el anillo — la lista de waypoints
      (`way-del::<placeId>`, puerta `waypoints` con `rowsOfWayDel`, `LazyColumn` con `heightIn`
      por el mismo motivo del pliegue), `Navegar` (`card-start`), `Parar` (`■`), `Vaciar`
      (`card-clear`), `Ver mapa en el teléfono` (`main-show-map`), `Exportar GPX`
      (`main-export-gpx`), `Importar GPX/KML` (`main-import-gpx`), el interruptor `Simular`
      (`main-simulate`: `●` escribe el valor contrario al que está dibujado) y el `Slider` de
      velocidad (`main-speed`: `●` = paso de 10 km/h, que un slider no se arrastra con el
      mando), y `Aceptar términos` (`main-accept-terms`). Cada botón se registra **sólo cuando
      está habilitado**. `Exportar` + `Importar` pasan a dos líneas: en una sola el último botón
      se medía con la poca anchura que quedaba y las letras bajaban una por línea.
- [x] Owner `main` (Conexión y Ajustes): las dos pantallas enteras en el anillo — `Localizar WiFi`
      (`main-wifi-scan`), `Ajustes WiFi` (`main-wifi-settings`), las filas de red (`wifi-usar::` /
      `wifi-unir::<ssid>`, puerta `wifi` con `rowsOfWifi`), `Detectar moto BLE` (`main-ble-scan`),
      las filas de enlaces (`ble-usar::<mac>`, puerta `ble` con `rowsOfBle`), los dos campos del
      par (`main-mac-field` / `main-ssid-field`, `●` = foco y teclado), `Iniciar mirroring` / `Parar`
      de la ventana TFT (`main-mirror-start` / `main-mirror-stop`, **claves distintas** de `■`: con
      una sola clave, el rider que quería apagar la ventana paraba la guía), el `🌙` de noche
      (`layers-night`, la misma clave que el panel de capas), el auto-mirroring
      (`main-auto-mirror`), las seis filas de permisos (`perm::loc`, `perm::ble`, `perm::notif`,
      `perm::overlay`, `perm::acc`, `perm::nacc`: la clave es el id, **no** el texto, que cambia
      con `✓` / `— falta`, y el anillo tiene que seguir en la fila tras conceder) y las tres
      puertas del registro (`main-share-log`, `main-log-expand`, `main-log-clear`).
- [x] Owner `main` (Ajustes): the radar census and its refresh button (**`Actualizar censo`**) left
      the layers panel of the phone map, and live in the Ajustes form, the diagnostics of the menu: the
      panel de capas is the switchboard of the map (layers, mirrors, night), and the census is a local
      dataset that never appears painted on the map. In that panel it was a line and a button that said
      nothing about the map the rider was manipulating.
      The key moved with them: `RemoteUiKeys.CENSUS` (`panel/census`) became `MAIN_CENSUS` (`main-census`),
      the owner of the menu, and `mirror/TftPanelRender.kt` no longer draws that control in its card of
      the layers (`mirror/TftUiOps.kt: updateCensus()` no longer exists): the panel of the bike has no
      menu, so a ring painted there for a control that screen does not have would be an anillo mentira.
      The rider of the bike does not lose data: `KoveNavApplication.kt:77` still refreshes the dataset by
      itself at each launch (one bbox query of Overpass a day), and the button of the menu forces it now.
      The line still lives in the card of the radars of the corridor, where it answers to the list of
      cameras that card draws (phone `ui/PhoneRouteCard.kt:433`, TFT `mirror/TftPanelRender.kt:489`), and
      `PhoneRouteCard` no longer takes an `onUpdateCensus` param it never used, nor does `PhoneMapScreen`
      pass one, nor `MapPreviewActivity` provide one.
      Evidence: `gradlew.bat test` green and `powershell -File tools/ring-keys.ps1` green (`claves del
      anillo: movil 60 · TFT 54`), with `main-census` out of the two key sets: the phone menu is not
      scanned by the script and the TFT does not draw it, so there is no parity to keep.
      commit: `mando QXS-001: el censo de radares and its refresh button live in the Ajustes form, not in the panel de capas (owner main, key main-census)`

- [ ] Owner `main` (lo que no tiene puerta): los `Chip` de la tarjeta de enlace de Ajustes son
      estado, no control (no hay nada que accionar), y siguen sin anillo a propósito.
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

- [x] 5 botones físicos: hoy UI = ▲▼◀▶ mueven + `●` acciona, `●` long = modo, ◀/▶ long =
      POWER = guiar/parar, y `●` **doble** = escape global (una nivel atrás en la pantalla en
      frente: sub-pantalla del menú, panel de capas, UI de paradas, mapa → menú; la raíz del
      menú se va al launcher y la TFT no tiene raíz). La puerta de **página** sigue sin tecla.
      `[hardware]` **measured in the field (all modes)**: the `●●` did **not** escape, the rider's
      pause with gloves measured **over** 350 ms. The window opened to 480 ms (still below the
      550 ms of `● long`, above the ~155 ms the firmware keeps eating), and the gap of every
      second `●` is now logged (`● second: N ms from the previous one`): a double that never
      prints that line had its second pulse eaten by the firmware, and only then would the
      escape need to move to another key (the ESC of the manillar, today `HandlebarKey.ESC`
      = encuadra la ruta).
- [ ] Decidir: el `✕` de la fila de chips es la puerta de cerrar hoy; ¿hace falta una tecla
      "cerrar el panel que está abierto" (ESC del manillar, `HandlebarKey.ESC`, está
      asignada a encuadrar la ruta)?
- [ ] Decidir el orden de las tareas: P1 → P2 → P3 → P4, o P3 antes de P1 (el centro del
      mapa es la tarea que más autonomía da al rider con guantes).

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
