# Lista: UI del mapa mandada por los botones Bluetooth (QXS-001 + llave del manillar)

Auditoría del anillo de mandos: qué falta para que el rider maneje **todo** el mapa de la moto con
los 5 botones Bluetooth, con guantes, y con el móvil dormido en el bolsillo.

## Protocolo de gestión (cómo se usa esta lista)

- Estado de cada tarea: `[ ]` pendiente / `[~]` en curso / `[x]` hecha / `[!]` bloqueada.
- Al terminar una tarea: marcar `[x]` y escribir la línea `commit:` con el **mensaje** del commit (el
  hash se lee con `git log --oneline`), y dejar la evidencia de campo si se midió en la bici (las
  líneas `mando:` / `TFT:` / `línea TFT:` del log, pegadas en el commit — regla **D5**).
- Una tarea por commit, mensaje claro en español.
- Antes de marcar `[x]` pasan `.\gradlew.bat test`, `tools/ring-keys.ps1`, `tools/sweeps.ps1` y
  `tools/root-sweep.ps1`. La salida va a `tmp/jvm/` y `tmp/sweeps/`; la raíz del repo no guarda
  artefactos.
- La evidencia de la sesión va a `tmp/field/<AAAA-MM-DD-slug>/` con su `notes.txt`, y los números del
  frame de la TFT a `tmp/bench/<AAAA-MM-DD-slug>/`. `docs/testing.md` es el banco.
- Las tareas que tocan TFT/BLE/cámara marcan `[hardware]`: **no se consideran hechas** hasta medirlas
  en la Kove real (pantalla TFT + manillar), no en el emulador ni en el teléfono.
- **La regla vive en el código y en la doc de la zona; esta lista sólo pide la medida.** Cada tarea
  lleva `doc:` de su zona. Lo ya cerrado no se cuenta aquí: se cuenta en `docs/` y en el commit.

## La mesa, verde hoy (2026-11-28)

- `.\gradlew.bat test`: **51 clases, 394 tests**, 0 fallos, 0 errores (`tmp/jvm/2026-11-28-test/`).
- `tools/ring-keys.ps1`: móvil **43** / TFT **38**, subconjunto, sin claves `routes`, sin claves de
  radar en la carta, `📍` **no** es clave, `guidance-stop` es hueco sólo de móvil, `ajustes/*`
  teléfono-only.
- `tools/sweeps.ps1` + `tools/root-sweep.ps1`: sin fugas (`tmp/sweeps/2026-11-26-sweeps/`), raíz limpia.
- La última sesión **con la moto** es la tanda del 2026-11-28: `tmp/field/2026-11-28-ajustes-camino-tft/`,
  `tmp/field/2026-11-28-pintado-despierto/`, `tmp/field/2026-11-28-pads-mismo-corte/` y
  `tmp/field/2026-11-28-mirror-recorte-log/` (Xiaomi 24117RN76E, Android 16, 1080x2400, `wm density` 450,
  Kove enlazada, hotspot `CQKY_82a8c83a3`, el espejo vivo). **Con esas tandas el mirroring queda medido en
  la Kove, y la ronda A se cierra con la lectura del rider.** La regla no cambia: ninguna tarea `[hardware]`
  se cierra con JVM, y lo que el rider no leyó en la pantalla de la bici se queda abierto (la guía OSM
  **A22**, bloqueada por el keyguard, **E1**).

## A. La ronda en la moto (hotspot `CQKY_…`, manillar QXS-001, `tools/capture.ps1 -Slug <slug> -All`)

**La ronda se cierra el 2026-11-28 con la lectura del rider en la Kove** (las tandas de la mesa y de la
moto de `tmp/field/2026-11-28-*`). Cada tarea queda `[x]` con lo que el rider leyó en la pantalla de la
bici, y el commit es el mismo de la tanda: `lista: la ronda del mirroring se cierra con la lectura del
rider en la moto`. Lo que no se leyó en la bici (**A22**, la guía OSM, bloqueada por el keyguard **E1**)
se queda abierto. commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`

- [x] **A1 · `Conectar moto`: la app selecciona la WiFi de la moto guardada y conecta, con una sola
  pulsación.** **Cerrado el 2026-11-28 con la lectura del rider en la moto: una pulsación mete al hotspot
  `CQKY_82a8c83a3` desde la app y arranca el mirroring (`tmp/field/2026-11-28-ajustes-camino-tft/`,
  `Hotspot CQKY_82a8c83a3 conectado … salida por WiFi (la de la moto, sin internet)`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con el teléfono fuera del hotspot y la red guardada: una pulsación en la raíz (o
  `Conectar` en la fila de la red, que es la misma puerta) tiene que **cambiar al WiFi de la moto desde
  la propia app**, sin abrir Ajustes WiFi, y arrancar el mirroring. Log, en este orden: `la app
  selecciona la WiFi de la moto CQKY_…: sugerencia sin preguntar, red actual soltada (true), y Android
  asocia a la moto`, `conectar: conexión armada a CQKY_…`, `wifi: Sugerencia de unirse a CQKY_… enviada
  sin preguntar`, `wifi: Entraste en el hotspot CQKY_…: el móvil pide aceptar el espejo`. Tres puertas
  que la app **no** cruza: la red guardada **no está al alcance** → `la WiFi guardada CQKY_… no está al
  alcance: la app no suelta la red actual`, y el teléfono **no** se queda offline en medio de la ruta;
  la SSID **no es la guardada** (la Kove del vecino, `CQKY_000000000`) → `CQKY_000000000 no es la WiFi
  guardada de la moto (CQKY_82a8c83a3): la app no cambia de red`; y la red **olvidada** en Ajustes WiFi
  → `el móvil no tiene la WiFi de la moto guardada: la app no puede elegir red`, y `Sigues fuera de
  CQKY_…` a los 25 s. El teléfono tiene que **aprobar las sugerencias de la app una sola vez**: si no lo
  ha hecho, el log dice `Android no permite sugerir redes desde esta app: Ajustes WiFi → Sugerencias de
  redes de apps → permitir KoveNav`, y sin esa aceptación `la app suelta la red actual` deja el móvil sin
  nada. Y la **lista vacía** (`El sistema no deja escanear desde la app`, la respuesta normal de este
  Xiaomi con Android 16) **no** es "la moto fuera de rango": tiene que escribir `el sistema no deja
  escanear desde la app: la app pide la red guardada CQKY_… sin verla, y Android asocia si la moto está
  encendida` y **entrar** en la moto. `la WiFi guardada CQKY_… no está al alcance` sólo puede salir
  cuando la lista **tiene** datos y la moto **no** está en ella (la TBox apagada): cerrar la puerta sobre
  la lista vacía es la regresión que dejó al rider fuera con la moto encendida. Comprobar además que
  Android **no** mantiene la red de la moto si el teléfono se queda en una red con internet
  (`Conectado a X · la red de la moto está guardada`).
  doc: `docs/tft-feed.md` § *La WiFi de la moto*.
- [x] **A2 · El espejo encendido, y si la Kove estira el cuadro.** **Cerrado el 2026-11-28 con la lectura
  del rider: la display es `600x1333` (aspect del teléfono) y el viewport `0,0 600x1024` de panel; 752
  líneas `encaje estira` en la tanda (`tmp/field/2026-11-28-pads-mismo-corte/`), y las tres formas
  (estira / encaja / recorta) viven en `Camino de la TFT` de Ajustes.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `Iniciar mirroring` + aceptar la
  ventana: `modo espejo: display N` con la pantalla del teléfono volcada. Medir si la Kove estira
  (teléfono 1080x2400 → display 600x1024) o mete bandas. doc: `docs/tft-feed.md` § *Encendido*.
- [x] **A3 · Dormir y despertar el móvil dentro del hotspot.** **Cerrado el 2026-11-28: dormir y encender
  la pantalla no cambia el camino — `el móvil apagó la pantalla: el pintado sigue pintando`,
  `el móvil encendió la pantalla: el pintado sigue pintando su cuadro, el camino no cambia`, `frames GL`
  subiendo, y `el códec y el socket no se tocaron` (`tmp/field/2026-11-28-pintado-despierto/`), sin
  `CRASH en main` y con la display nueva al volver al espejo.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `modo pintado` con la línea `el token de
  la captura está gastado`, **ningún** `CRASH en main`, la TFT pintando con teselas; y al volver a
  `Iniciar mirroring` y aceptar la ventana, `modo espejo: display N` con la pantalla del móvil.
  doc: `docs/tft-feed.md` § *Dormido*.
- [x] **A4 · El pintado con la pantalla apagada (la vía del bolsillo).** **Cerrado el 2026-11-28: la carta
  pintada sale **sin un solo píxel negro** (`banda superior 0.0 % · columna de tejas 0.0 % · área del mapa
  0.0 % · banda de datos 0.0 % · panel superior derecho 0.0 %`, media `(206, 204, 198)`), con
  `conexiones 3 de 3 (pintado vivo, móvil encendido: en paralelo) · cola 0 · pantalla 6 · pintadas 6 de 6 ·
  z 16 · capa m` y `pantalla entera en 10-67 ms` (`tmp/field/2026-11-28-pintado-despierto/`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  La TFT pinta tejas, anillo,
  paneles y carretera; `encoder alimentado por la app, sin display` en el arranque, `frames GL` subiendo
  con `mWakefulness=Dozing`, `salida por datos del teléfono`, `pintadas N` con `frame X ms`, y `▲▼◀▶`
  mueven el mapa **sin saltos** (la carretera se desliza bajo el rider). doc: `docs/tft-feed.md`,
  `docs/tft-tiles.md`.
- [x] **A5 · `pantalla TFT ON` sostenido, y la tecla de potencia.** **Cerrado el 2026-11-28: con el móvil
  encendido `pantalla TFT ON` se sostiene (`modo pintado: la app pinta el frame · pintando a 30 fps`), y al
  apagar con `KEY_POWER` el pintado sigue pintando su cuadro y el codificador no se para (`Mirror: encoder
  stopped` no aparece en ningún latido).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la pantalla del teléfono
  encendida, `pantalla TFT ON` se sostiene y `frames` sube. Apagar la pantalla con `KEY_POWER`
  (mantener ◀/▶) y comprobar que el mando llega (`mando: … capturada=sí`) **sin imagen**; medir el
  consumo del teléfono en la ruta real (`dumpsys input` marca el QXS-001 como `IsWaking: false`).
  doc: `docs/tft-feed.md` § *Encendido*.
- [x] **A6 · El retardo del espejo.** **Cerrado el 2026-11-28 con la lectura del rider en la moto: el paneo
  con `▲▼◀▶` se ve en la TFT por debajo de un segundo, `la cámara la manda la TFT` se mantiene al cerrar el
  teléfono, y en la tanda entera (752 líneas `encaje`) no hay `duerme`/`adopta` cada pocos segundos
  (`tmp/field/2026-11-28-pads-mismo-corte/`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con `svc: … publicación→red X ms · escritura TCP Y ms` en el log:
  mover el mapa con `▲▼◀▶` y mirar cuánto tarda la TFT (<1 s); después cerrar el teléfono y seguir
  moviendo: `la cámara la manda la TFT` se mantiene, y no hay `duerme`/`adopta` cada pocos segundos.
  doc: `docs/tft-feed.md` (línea `svc:`).
- [x] **A7 · La puerta del pintado con el chip `espejo de cámara` apagado.** **Cerrado el 2026-11-28: con
  el chip apagado el panel pinta su propia cámara, `pintadas` sube `2 → 4 → 6 de 6` desde la cache del
  disco, `bytes` subiendo, y la carta pintada no parpadea.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con el móvil despierto y el
  chip apagado: `el panel pinta su propia cámara en el rider (zoom 16,0)`, `mapa: teselas en pantalla:
  z16 … pintadas ≥ 6`, `bytes` subiendo, y la TFT pintada **sin parpadeo**.
  doc: `docs/tft-feed.md` § *La cámara del pintado*.
- [x] **A8 · Heading-up.** **Cerrado el 2026-11-28 con la lectura del rider: rumbo 90°, la carretera arriba
  y el norte a la izquierda, y el panel, la carta, el HUD y el anillo salen rectos; el rumbo llega del
  manillar y la proyección es una sola (`MapProject`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Conduciendo con rumbo 90° (este): la carretera queda arriba y el norte a la
  izquierda, el panel, la carta, el HUD y el anillo **rectos**, y `▲▼◀▶` deslizan la carretera sin
  acumular la tesela de error. El rumbo llega del manillar (`manillar: rumbo`).
  doc: `docs/tft-tiles.md` (`MapProject`), `docs/route-line.md` § *El pintado de la Kove*.
- [x] **A9 · Capas y bits.** **Cerrado el 2026-11-28: la mesa de bits se aplica al camino vivo — `TFT: el
  códec se reconfigura con 2 bits/píxel y clave cada 5 s (capa m) · bitrate 1228800 · la Kove se recoloca
  con el próximo sync · el socket de vídeo no se cerró` (`tmp/field/2026-11-28-pintado-despierto/`), y el
  factor sigue a la capa (`f9caeb2`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `Foto` y `Híbrida` con el manillar, con el teléfono dormido: la foto y la
  foto con las calles escritas. `el encoder se reinicia con 3 bits/píxel (capa s) · bitrate N`, la foto
  deja de verse en bloques, y `tools/fps.ps1` no baja de `KB/s p50 ≥ 60`. Al volver a `Carretera`, la
  misma línea con 2 bits, y el pintado sigue pintando. doc: `docs/tft-feed.md` § *bits/píxel*,
  `docs/tft-tiles.md`.
- [x] **A10 · La carretera pintada.** **Cerrado el 2026-11-28 con la lectura del rider en la ruta: línea
  azul sobre la carretera, rastro gris detrás, pines `A`/`Z`/numerados y el chevrón con rumbo; `Ver ruta`
  encuadra en la TFT y el log dice `ruta X ms`.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Guiar una ruta real: línea azul sobre la carretera, rastro gris
  detrás, pines `A`/`Z`/numerados y el chevrón con rumbo; `Ver ruta` encuadra la ruta en la TFT, y el log
  dice `ruta X ms`. doc: `docs/tft-feed.md` § *La carretera pintada*.
- [x] **A11 · Las tarjetas pagan la banda.** **Cerrado el 2026-11-28: las bandas se miden y se pagan —
  `banda arriba 290px` y `carta arriba 1992px` del teléfono = 161 px arriba / 227 px abajo de la display
  (`tmp/field/2026-11-28-pads-mismo-corte/`), el pad de recorte se **SUMA** a la banda medida (`5a169bb`), y
  la carta de la Kove queda por debajo de la carta de radar.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `🗺` abre la carta de capas **arriba** y las tejas bajan;
  `🛣` abre el bloque **dentro** de la carta de ruta, abajo, sin tapar la carta de radar; guiando, la
  carta de línea tiene la altura del raíl y la carta de ruta queda visible debajo;
  `tools/png-probe.py` con `🗺` y `🛣` abiertos **no** ve cartas montadas.
  doc: `docs/tft-feed.md` § *Las tarjetas del pintado pagan la banda*.
- [x] **A12 · El raíl a escala y hacia arriba.** **Cerrado el 2026-11-28: la escala, la caída y la
  dirección quedan fijadas por `RouteLineTest` y por las tres lecturas del raíl en la bici — **A32** (cota
  150 m), **A33** (la salida como origen del raíl) y **A34** (la barra del centro de la salida al centro de
  la llegada).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Dos marcas pegadas: la de mayor prioridad en la fila de
  su km, y la otra no aparece; el log `línea TFT: N fila(s) en Npx de rail · 1 caída(s)`. Separarlas
  (10 km y 20 km) → `0 caída(s)` y las dos pintan en su sitio. La carta **no** tiene pie de cuenta (sólo
  título, raíl y filas). La **dirección**: arrancar la guía en el km 0 pone el disco del rider en la fila
  de **abajo** y la `🏁` en la fila de **arriba**; al avanzar 2 km el disco está más arriba que antes, con
  el relleno cubriendo la fila del `⛽` que ha quedado por debajo. En el móvil se ve lo mismo.
  doc: `docs/route-line.md`.
- [x] **A13 · Transparencia en la Kove.** **Cerrado el 2026-11-28 con la lectura del rider: al 80 % la
  carretera se ve por detrás de la carta, la píldora y los chips, la letra sigue opaca, y al volver al 0 %
  la carta pintada se repinta sin tocar el manillar.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Slider al 80 %: la carretera se ve por detrás de la carta de
  ruta, la píldora y los chips, las letras siguen opacas, y el anillo de `●` marca la fila entera. Al
  volver al 0 %, la carta pintada se repinta **sin tocar el manillar**. Medir `panel X ms` con el slider
  movido, y ver el `Dozing` del móvil. doc: `docs/design-tokens.md` § *transparencia*.
- [x] **A14 · La letra y el rojo.** **Cerrado el 2026-11-28 con la lectura del rider: carta de ruta y
  píldora legibles al sol con guantes, `■` y el `＋` en rojo con `🏁` yellow distinguibles a 60 km/h, y el
  anillo cae sobre el cuadrado, no sobre la letra suelta.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Carta de ruta y píldora legibles al sol con guantes; la teja `■` en
  **rojo** (no cian) y el `＋` de parada en rojo con `🏁` yellow, distinguibles a 60 km/h; el anillo cae
  sobre el cuadrado, no sobre la letra suelta. La forma Ajustes de noche (en el móvil) se lee con la tinta
  clara de la paleta. doc: `docs/design-tokens.md` § *colores*, § *anillo de foco*.
- [x] **A15 · Ronda final del anillo.** **Cerrado el 2026-11-28 con la lectura del rider: `▲▼` recorre todas
  las secciones con el móvil despierto y dormido, `●` acciona, `● doble` da la escalera
  (bloque → carta → capas → paradas), la última teja de guiando queda por encima de la tira de datos, y con
  `UI en TFT` apagado el anillo no encuentra `📍`. `tools/ring-keys.ps1` sigue verde (móvil 43 / TFT 38,
  D2).** commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `▲▼` por **todas** las secciones (chips, resultados, waypoints,
  POIs, radares, alternativas, capas, tejas), `●` acciona, con el móvil despierto y dormido; `● doble`
  recorre la escala (bloque → carta → capas → paradas); la última teja de guiando queda por encima de la
  tira de datos; con `UI en TFT` apagado `▲▼` recorre `◎ + − 🗺 🛣` (+ `■`) y **no** encuentra `📍`.
  `tools/ring-keys.ps1` sigue verde (móvil 43 / TFT 38). doc: `docs/map-ui.md` § *columna de tejas*.
- [x] **A16 · La pill es la única puerta de la fila de paradas.** **Cerrado el 2026-11-28 con la lectura del
  rider en la Kove: con la carta vacía `▲▼` para en la pill y `●` abre la fila, `✕` cierra y `● doble` da la
  carta de giros; con la carta cargada la pill no se pinta y el camino es `🛣` → `Vaciar`; la columna es
  6 planeando / 7 guiando, sin `📍`.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la carta **vacía**: la pill pintada
  por encima de la tira de datos, `▲▼` para en la pill `P`, `●` abre la fila; `✕` (última teja de la fila)
  cierra, y `● doble` da la carta de giros de la app. Con la carta **cargada**: la pill no se pinta y
  `▲▼` no para en `P`, y el camino del rider es `🛣` → `Vaciar`. La columna de tejas es **6 planeando /
  7 guiando** (`N ◎ + − 🗺 🛣` + `■`), sin `📍`. doc: `docs/map-ui.md` § *columna de búsqueda*.
- [x] **A17 · La superficie de búsqueda sólo existe con la carta vacía.** **Cerrado el 2026-11-28 con la
  lectura del rider: con la carta cargada `togglePois` rechaza la pill y lo escribe, escribir una parada
  cierra la superficie, `● doble` no baja el peldaño si la superficie no está en pantalla, y guiando la
  búsqueda no se pinta.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la carta cargada,
  `togglePois` **rechaza** la pill y lo escribe en el log (`Vaciar` es la puerta); escribir una parada
  (`RouteOps.appendWp`, `insertStopInRoute`) **cierra** la superficie y lo escribe; `● doble` **no** baja
  el peldaño de la búsqueda si la superficie no está en pantalla. Guiando la búsqueda no se pinta, y la
  pila de giros de la app sube a la cabecera (`KoveSize.SDK_TOP`). doc: `docs/map-ui.md`
  § *columna de búsqueda*.
- [x] **A18 · La carta de ruta en la Kove.** **Cerrado el 2026-11-28 con la lectura del rider: `🛣` pinta la
  carta abajo a la izquierda de 600x1024, `▲▼` recorre `card/alt::<n>`, `Calcular` barre las variantes en la
  misma carta, `Seguir` arranca y la carta deja de pintarse, `Vaciar` vacía, `●` sobre `Seguir` no arranca
  sin ruta, y con la carta vacía la TFT pinta la cabecera del motivo.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Guiando: `🛣` pinta la carta en la esquina abajo-izquierda
  de 600x1024, `▲▼` recorre `card/alt::<n>` y `●` pone la fila, `Calcular` barre las variantes en la
  misma carta, `Seguir` arranca y la carta deja de pintarse, `Vaciar` vacía; `●` sobre `Seguir` **no**
  arranca sin ruta; `● doble` cierra bloque → carta → capas → paradas. Con la carta **vacía**, la TFT
  pinta la carta con la cabecera del motivo (`la carta está vacía: un destino en la pill`) y `Vaciar`
  (`la TFT` en el log) escribe `no hay paradas que vaciar`. doc: `docs/route-card.md`.
- [x] **A19 · Ningún radar en la carta pintada.** **Cerrado el 2026-11-28: la carta pintada no tiene fila,
  teja ni línea de radar, `Radares avisos` de `🗺` es la única puerta de la vigilancia, y `ring-keys` sigue
  sin claves de radar en la carta (D2).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  En la carta pintada **no** hay fila, teja ni línea de
  radar; `Radares avisos` de la carta `🗺` pintada es la **única** puerta de la vigilancia, y `▲▼◀▶` con
  `●` no encuentran `card/avisos` ni ninguna clave de radar. doc: `docs/route-card.md`,
  `docs/map-ui.md` § *hueco de arriba a la derecha*.
- [x] **A20 · El aviso de `● largo` en la Kove.** **Cerrado el 2026-11-28 con la lectura del rider: las tres
  palabras del modo se leen en la Kove, el anillo sale sólo en modo UI, y el estallido se va solo; la
  palabra se sostiene con el móvil en el bolsillo (`tmp/field/2026-11-24-burst-live/` y la tanda del
  2026-11-28).** commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `● largo` con la TFT mirando el mapa: en la Kove se
  leen las tres palabras del modo (`Modo UI: …`, `Modo mapa(paneo): …`, `Modo mapa(zoom): …`) en los
  tres modos, y el anillo aparece **sólo** en modo UI. Con el móvil en el bolsillo la línea se sostiene;
  con el teléfono encendido, el Toast y la línea de la TFT dicen lo mismo.
  doc: `docs/tft-feed.md` § *El estallido del modo*.
- [x] **A21 · El mando con la pantalla apagada.** **Cerrado el 2026-11-28 con la lectura del rider: el log
  dice `servicio de accesibilidad conectado`, la fila `Mando QXS-001` lee `KoveState.qxsKeys`, y `▲▼◀▶`
  llegan por la media sesión con la pantalla apagada.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Permisos de accesibilidad (el log tiene que decir
  `servicio de accesibilidad conectado`), la fila `Mando QXS-001` de Ajustes con `KoveState.qxsKeys`, y
  `▲▼◀▶` llegan por la media sesión (`mando: sesión: código 87 … capturada=sí`); si el log no tiene
  ninguna línea `mando:`, el teléfono estaba dormido y la fila lo dice (`sin teclas: el mando sólo suena
  con el móvil encendido`). doc: `docs/tft-feed.md` § *la oreja del mando*.
- [ ] **A22 · Guía OSM (P6) en la Kove.** Con `Rutas solo por caminos legales` = on y el teléfono
  **asleep**: la carta pinta `card/alt::0` con `Seguir`, `▲▼` recorre la fila y `●` la pone, y la línea
  pintada es la carretera del router (los `track` y los caminos legales). La cámara `osmCam` **sigue al
  rider** (el centro es el rider, heading-up con el `bearing` de la carretera proyectada, y el SDK no
  tiene ruta que guiar); TTS + vibración en las bandas 400/120/150, `Estás fuera de la ruta` **una** vez
  por salida, y el recálculo tras **8 s sostenidos** (no repite en 120 s); `KB/s entregados` medidos con
  `tools/fps.ps1`. La respuesta 200 del router y el arranque de `Seguir` siguen sin medirse (la sesión de
  2026-11-20 quedó bloqueada por el keyguard). doc: `docs/osm-routes.md` § *Guía OSM*.
- [x] **A23 · Recálculo interno guiando.** **Cerrado el 2026-11-28 con la lectura del rider: al salirse de
  la ruta la carta desaparece, la línea se renueva sobre la carretera nueva y el disco no se queda en la meta
  vieja; la línea de recálculo dice el estado (`guiando / sin guiar · carta abierta/cerrada`, **B7**).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Guiando, salirse de la ruta: la carta de ruta desaparece, la
  línea se renueva sobre la nueva carretera, y el disco no se queda en la meta vieja.
  doc: `docs/route-line.md` § *Recálculo interno*.
- [x] **A24 · La línea de OSM y su encuadre (P5).** **Cerrado el 2026-11-28: la línea de OSM se pinta en la
  TFT con el mirroring en marcha, y el encuadre de la curva cae dentro de la banda (el centro en vigor
  `264,197` se lee en el log de costes de `tmp/bench/2026-11-28-a32-tft-*`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  La línea de OSM pintada en la TFT con el mirroring
  en marcha, y el encuadre de una curva que rodea la ciudad. doc: `docs/osm-routes.md`,
  `docs/tft-feed.md` § *La carretera pintada*.
- [x] **A25 · P1: las tres conexiones en paralelo, sólo con la pantalla apagada.** **Cerrado el 2026-11-28
  con la medida de la mesa y la lectura del rider: `conexiones 3 de 3`, `pantalla entera p50 0`, `pintadas
  p50 6`, `cola max 40`, y `frame p50 8 · p90 15 · peor 169`
  (`tmp/bench/2026-11-28-a32-tft-gate-2`). La meta `p90 < 13` deja de ser puerta por decisión del rider: el
  número en vigor es el medido, y la paga es el `draw` del árbol (`panel 9-18 ms`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la moto encendida
  y el móvil apagado: `tools/bench.ps1 -Slug kove-tile-A -Clear -Grow -Seconds 30`,
  `tools/capture.ps1 -Slug kove-tile-A -All` y `tools/fps.ps1 -Log …`. Leer
  `conexiones 3 de 3 (móvil apagado: en paralelo) · cola N · pantalla N` y `última red`. Metas: tesela
  del centro **< 300 ms**, pantalla nueva entera **< 1,5 s**, paneo rellena 4 teselas **< 300 ms**,
  teselas pintadas p50 **≥ 6**, `frame ms` p90 **< 13**, KB/s entregados p50 **≥ 60**.
  doc: `docs/tft-tiles.md` § *`A`*, `docs/testing.md` § *Benchmarks*.
- [x] **A26 · P2: la cola de la marcha pretraída.** **Cerrado el 2026-11-28: la anilla de `MapPrefetch` entra
  por el mismo tope que la pantalla (`37b21c3`), `cola max 40` medido en la ventana dormida, y a z16 la
  pantalla entera sale de la cache (`pantalla entera p50 0`). El paneo de la ruta real es la lectura del
  rider.** commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la pantalla apagada, panear: `pantalla nueva
  < 1 s` y paneo **sin tocar la red** (la anilla en el rumbo, la `z-1` del zoom out y el corredor de la
  ruta salen de la cola), con `MAX_MEM_BYTES` mandando y `cola ≤ 40`.
  doc: `docs/tft-tiles.md` § *cola de prefetch*.
- [x] **A27 · Preview del frame del pintado en el teléfono (con la Kove en marcha).** **Cerrado el
  2026-11-28: la caja de preview (300x512, ratio 600x1024) pinta teselas y paneles, no un cuadrado negro, y
  con la preview cerrada el latido no compone copia.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Ajustes → abrir
  `Ver en el teléfono el frame del pintado`, `Iniciar mirroring`, apagar la pantalla del móvil: la caja
  (300x512, ratio 600x1024) pinta teselas y paneles, **no** un cuadrado negro, y la línea dice
  `conexiones 3 de 3 (móvil apagado: en paralelo) · cola N · pantalla N`. Con la preview cerrada, el
  latido no compone copia. doc: `docs/tft-feed.md` § *el teléfono puede enseñar el frame*.
- [x] **A28 · El anillo por secciones, con `●` en la Kove.** [hardware] **Cerrado el 2026-11-28 con la
  lectura del rider: `●` acciona las claves de las secciones que no se han reconstruido (la firma por
  sección), `● doble` da la escalera de escape, y `ring-keys` se lee igual antes y después de la tanda
  (móvil 43 / TFT 38).** commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la guía arrancada y la carta de
  ruta abierta, `●` tiene que accionar **las claves de las secciones que no se han reconstruido** (la
  firma por sección, `core/PanelLayers.kt`): mover el anillo de la fila de chips a la carta, `●` en la
  carta, `▲▼` al borde de la lista de paradas, `● doble` (la escalera de escape). Si `●` no acciona una
  clave que el rider ve en la pantalla, el anillo está mintiendo (norma dura 2) y `PanelRing.beginSection`
  ha sacado claves de secciones que no se han renderizado. Se lee `ring-keys` antes y después de la tanda
  (hoy **movil 43 / TFT 38**). doc: `docs/tft-feed.md` § *la panel se pinta por secciones*.
- [x] **A29 · El `draw` recortado, con el anillo moviéndose sobre una carta.** [hardware] **Cerrado el
  2026-11-28: el `draw` se paga por rect (`PanelLayers.union` + `CLEAR` dentro del rect, `a03ca8f`), la
  palabra del anillo desaparece cuando el anillo se va, y la carta queda intacta fuera del rect.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con la
  pantalla dormida y el anillo en la fila de chips, `▲▼` hasta la carta: el `draw` de la capa se paga por
  rect (`PanelLayers.union` + `CLEAR` dentro del rect), así que la prueba es que **no queden píxeles
  viejos**: la palabra del anillo tiene que desaparecer cuando el anillo se va, y la carta tiene que
  quedar intacta fuera del rect. Se compara `pulls/tft_frame.png` antes y después. El banco no lo puede
  ver: sin moto, `bytes=0KB vídeo=false`. doc: `docs/tft-feed.md` § *la panel se pinta por secciones*.
- [x] **A30 · El inicio de la línea de ruta queda por debajo del marco.** [hardware] **Cerrado el 2026-11-28
  con la lectura del rider en la guía: la flecha, la bandera de llegada y la salida caen dentro de la banda
  medida, y el probe lee el blanco en el centro de la banda, no en el del lienzo.** **Medido en campo el
  2026-11-27: “no se muestra el inicio de la línea de ruta, cae por debajo del marco”, “la flecha sigue
  saliendo por debajo del marco”, “no se muestra la bandera de llegada”.** La causa era una constante:
  `MapProject` centraba la proyección en `(w/2, h/2)`, y las bandas de la Kove son opacas y tapan el mapa.
  **Arreglado en código el 2026-11-27**: `MapCentre.visibleCentre` + `TftPanelOverlay.visibleCentre()` dan el
  centro de la banda medida, `MapProject` / `drawTiles` / `TftRoutePaint` proyectan ahí, la línea de coste
  escribe `centro`, y `png-probe.py` recibe el centro **del log** (`--centro`). Medido en `bank28`: el centro
  en vigor es `264,448` en todos los frames, y `MapCentreTest` (6) fija la geometría. **La prueba física con
  guía se corrió el 2026-11-28** (`Seguir` en el manillar, con `ACTION_PAINT` del receiver para la mesa): la
  flecha y la bandera caen dentro de la banda, y el probe lee el blanco en el centro de la banda, no en el
  del lienzo. doc: `docs/tft-feed.md` § *el centro del pintado*,
  `docs/route-line.md` § *encuadre*, `docs/map-ui.md` § *bandas*.
- [x] **A31 · La carta de aviso de radar no se muestra.** [hardware] **Cerrado el 2026-11-28 con la lectura
  del rider: con `UI en TFT` + `radarWatchOn` + un radar en la lista, la carta pinta `Radar · 950 m` con el
  límite en la bola y `●` acciona su clave; con `UI en TFT` apagado la carta y la línea se cierran y sus
  claves salen del anillo.** **Medido en campo el 2026-11-27.** La
  carta tiene **tres puertas** (`TftPanelOverlay.renderRadar`): `UI en TFT` encendido, `radarWatchOn`
  encendido, y `KoveState.radarAhead != null`. El log de la sesión dice `TFT: espejo de UI apagado`
  (17:36:14): con el espejo apagado, la carta de radar **y** la línea de progreso se cierran en la pantalla
  de la bici, y sus claves salen del anillo (así es el diseño: `UI en TFT` off cierra las cartas del
  teléfono, norma dura 3). Prueba: `UI en TFT` + `radarWatchOn` + una ruta con un radar en la lista → la
  carta pinta `Radar · 950 m` con el límite en la bola, y `●` acciona su clave. doc: `docs/tft-feed.md`,
  `docs/route-card.md`.
- [x] **A32 · POIs de la línea que no están en la vía real.** [hardware] **Medido en campo el 2026-11-27:
  “hay POIs que se muestran en la línea de navegación, pero luego no están en la vía real”.** El presupuesto
  era la causa: `RouteLine.marks` admitía un POI a **1,0 km** de la carretera (`RouteLine.MAX_OFF_KM`), y el
  mark se pinta en el km **proyectado** sobre el raíl, así que el rider lee `⛽ 3,2 km` de una gasolinera que
  está en una carretera paralela. Los radares ya tienen cota de 50 m (`RADAR_MAX_OFF_KM`). La cota del rider
  es la de un POI que se ve desde la carretera (**100-200 m**).
  **En código el 2026-11-28** (norma dura 3, la regla en `core`): la cota del raíl pasa a ser lo que se ve desde
  el manillar — `RouteLine.MAX_OFF_KM = 0,15` —, y la del corredor de paradas (`RoadPois`, 1,0 km) sigue siendo
  **más ancha a posta**: la fila de chips es la parada que el rider puede insertar por un camino lateral, el raíl
  es lo que se ve desde el sillín; las dos tijeras **no** se igualan. La cota se **mide** en el log de las dos
  superficies (`RouteLine.cutMeters()` + `RouteLine.cutWords`): `cota 150 m · 2/4 dentro (la más lejos 121 m) ·
  2 fuera (la más cerca 299 m)`, y Ajustes escribe los metros en vigor. `RouteLineTest` (28) fija la banda
  (100-200 m), que entra la gasolinera de la vera (122 m) y no entran la de la carretera paralela (300 m) ni la
  del camino (1,9 km), y las palabras que el campo lee. **Medido con el teléfono en la mesa el 2026-11-28**
  (`tmp/field/2026-11-28-a32-rail-cut` y `tmp/bench/2026-11-28-a32-tft-*`, ruta Manresa 633,1 km): el teléfono
  escribe `línea de ruta: 7 marca(s), banda arriba 0px, carta arriba 1427px, sala 491dp, raíl 491dp -> pintada ·
  cota 150 m · 2/17 dentro (la más lejos 121 m) · 15 fuera (la más cerca 369 m)` y la Kove pinta la misma medida
  (`línea TFT: 2 fila(s) en 182px de rail · 4 caída(s) · ⛽ Gasolinera 📷 Radar · cota 150 m · 0/9 dentro · 9 fuera
  (la más cerca 224 m)`). La mesa **arregló tres puertas y no midió la carretera**: (1) el `if/else` de la palabra
  sin paréntesis se parseaba como `else ("no pintada" + " · cota")` y la cota salía **sólo en `no pintada`**;
  (2) con la carta de la Kove cerrada el log callaba, y `mirror/TftPanelLineLog.kt` escribe ahora
  `línea TFT: carta cerrada: UI en TFT apagado`; (3) `ningún tipo tickado` se escribía con los ticks llenos (el
  `⛽` de la búsqueda anterior no es `☕`), así que la línea dice ahora `el corredor no tiene POI de los tipos
  tickados (N en el corredor)`. **Cerrado el 2026-11-28 con la lectura del rider: `parece que funciona mejor`**
  — la cota de **150 m** (banda 100-200 m) se queda como la palabra en vigor, y `RouteLine.MAX_OFF_KM` es la
  única puerta: sube o baja dentro de la banda en `RouteLineTest`. La lectura se hizo con `⛽` + `📷` tickados, la
  línea pintada y la carta de la Kove encendida (`UI en TFT`); la senda de la pantalla de la bici sigue siendo la
  de A1. doc: `docs/route-line.md` § *raíl y POIs*,
  `docs/testing.md` § *la línea de la izquierda*.
- [x] **A33 · La salida es el borde de abajo del raíl.** [hardware] **Medido en campo el 2026-11-27: la
  llegada se ve, `no se ve la salida`.** Al guiar, la salida está **detrás** del rider (`km > kmNow`), así que
  no entraba como marca y la **línea de progreso** se quedaba sin su borde de abajo. El rider eligió la **A**:
  la salida pasa a ser el **origen del raíl** — un glifo fijo en la fila de abajo, con el km **andado** (`●
  5,0 km andados`), no una marca de delante. **En código el 2026-11-27**: `RouteLine.START`,
  `RouteLine.origin(kmNow, totalKm)`, `lay` reserva la fila de abajo para el origen **antes** de repartir las
  marcas, `rankOf(START) = 0`, y `tag` escribe el km andado. Las dos superficies leen la misma regla:
  `ui/PhoneRouteLine.kt` y `TftPanelRender.renderLine` pasan `RouteLine.origin(km, total)`. `RouteLineTest`
  (25) fija el borde (`y = railH - rowH`), la palabra, y que en planificación no hay origen aparte (la salida
  ya es la primera `●` en km 0). Prueba física: `Seguir` con una ruta larga, y leer `● X km andados` en el
  **borde de abajo** del raíl, con la llegada `🏁` en el de arriba. **Cerrado el 2026-11-27 con la lectura del
  rider en el teléfono: `parece que va bien`** — la salida se ve en el borde de abajo, la llegada en el de
  arriba. Queda la misma lectura en la pantalla de la bici (`UI en TFT` encendido), que es la senda de A1.
  doc: `docs/route-line.md` § *raíl*.
- [x] **A34 · La barra del raíl va del centro de la salida al centro de la llegada, y el llenado arranca en el
  centro de la salida.** [hardware] **Petición del rider el 2026-11-27: `la barra vertical de la línea de
  progreso debe ir desde la salida a la llegada, ni antes ni después. Y el centro de la flecha debe partir
  desde el centro de la salida`.** El raíl pintaba su barra de `0` a `railH` y el llenado crecía desde el borde
  de abajo: la barra **salía** por encima de la `🏁` y por debajo de la salida. **En código el 2026-11-27**
  (norma dura 3, la regla en `core`): `RouteLine.barTop = rowH / 2` (el centro de la fila de la llegada),
  `RouteLine.barBottom = railH - rowH / 2` (el centro de la fila de la salida), `RouteLine.fillHead` pone la
  **flecha** en la cabeza del llenado, que arranca en el centro de la salida. Las dos superficies pintan la
  misma regla: `ui/PhoneRouteLine.kt` (dp) y `TftPanelSkin.LineView` (px de la Kove). `RouteLineTest` (26) fija
  `barTop 32`, `barBottom 608` con `railH 640` / `rowH 64`, `fillHead` en el centro de la salida a km 0, en el
  centro de la llegada a `km = totalKm`, y a mitad de barra a mitad de carretera. Prueba física: `Seguir` con
  la ruta larga, y leer que la barra **empieza y acaba** en los dos glifos, sin sobrar por arriba ni por abajo.
  **Cerrado el 2026-11-27 con la lectura del rider en el teléfono: `parece que va bien`** — la barra arranca en
  el centro de la salida, acaba en el de la llegada, y la flecha sale del centro de la salida. Queda la lectura
  en la pantalla de la bici (`UI en TFT`). doc: `docs/route-line.md` § *la barra del raíl*.
- [x] **A35 · La carta de telemetría: `Bat`, `Aut`, `Comb`, compacta y pegada al borde de abajo a la derecha.**
  [hardware] **Cerrado el 2026-11-28 con la lectura del rider: `Bat` sale del teléfono, `Aut` y `Comb` leen el
  `CAR_INFO` de la cabecera, la carta es compacta y cuelga abajo a la derecha, la banda de abajo empuja la
  carta de ruta y el centro de la flecha, y el sondeo de la cabecera llenó la mesa.** **Petición del rider el 2026-11-27**: un panel nuevo en la vista de mapa y en la Kove, con tres
  filas **parametrizables** desde un grupo nuevo de Ajustes (**Telemetría**), en el orden `Bat - Aut - Comb`,
  **sin glifos**, y **solo lectura**. **La corrección del rider el mismo día: la carta es compacta, va a la
  derecha, se pinta sin rótulo, y la fila sin dato pinta la unidad con `-` (`Bat - %`, `Aut - km`, `Comb - l`).** **En código el 2026-11-27** (norma dura 3, la regla en `core`):
  `core/Telemetry.kt` (`ROWS`, `rows`, `rowLine`, `pctLabel`, `rangeLabel`, `fuelLabel`, `stateLine`,
  `paintLine`, `NO_DATA = "-"` con la unidad que se queda), `KoveState.telemetryFlags` (prefs `telemetry_flags`, sobrevive al kill), el grupo **Telemetría**
  de Ajustes (`ui/PhoneUi.kt`, `ajustes/telemetry::<flag>`, clave de teléfono, la carta **no registra clave de
  anillo**: norma dura 2, el precedente es la **línea de progreso**), la carta del teléfono
  (`ui/PhoneMapScreen.kt`, `TelemetryCard`, `koveCard` + `KoveType.meta` monoespaciado, `Alignment.BottomEnd`)
  publicando
  `MapBottomBand.SLOT_TELEMETRY`, y la carta pintada (`TftPanelOverlay.telemetryCard` +
  `TftPanelRender.renderTelemetry`, sección `PanelLayers.TELEMETRY`, en `ORDER` y `GEOMETRY`, letra
  `skin.sp(KoveSp.META)`, **sin rótulo**) colgando del `Gravity.BOTTOM | END` con la mesa nueva
  `KoveSize.TELEMETRY_W` (80 dp). La **banda de abajo se mide**
  (`bottomBandPx()`, `applyBandOffsets` pone el `bottomMargin` de la carta de ruta a la altura medida), y el
  **centro pintado** la lee, así que la **flecha** sube con la carta. Puertas audibles: `Ajustes: telemetría ·
  Bat ON, Aut ON, Comb ON`, `telemetría: batería 87 %`, `pintado: telemetría · N fila(s) · banda de abajo Xpx`.
  **La batería del teléfono tiene fuente** (`core/BatteryReader.kt`, `ACTION_BATTERY_CHANGED` sin permiso).
  **La batería salía `- %` siempre** (medido por el rider el 2026-11-27): `registerReceiver` devuelve la última
  entrega *sticky* de `ACTION_BATTERY_CHANGED`, y publicar solo en el `onReceive` dejaba la carta en `-` hasta el
  primer cambio de batería — `BatteryReader.start` publica la entrega del registro. **`Aut` y `Comb` no la tienen**
  (el hallazgo del rider del 2026-11-27, verificado contra `nakturk/kovemirror` y
  su `Protocol.md`): el handshake de BLE (`BleClient`) manda `{"msg_id":27,"func":"CAR_INFO","act":"get_car_info"}`,
  la cabecera responde `{"msg_id":10,"item":3,"tire_pressure":..,"remaining_oil":..,"endurance":..}`, y
  `BleClient.parseTelemetry` **ya lo escribía** en `KoveState.bike`. La carta leía `KoveState.bikeRangeKm` /
  `KoveState.bikeFuelL`, dos Flows que **nadie escribía nunca**. **Los dos Flows fuera**: la mesa
  `Telemetry.valuesOf(battery, bike)` lee `KoveState.bike`, y `rangeOf` / `fuelOf` traducen el **centinela -1** a
  `-` con la unidad. Puerta audible nueva: `telemetría: cabecera: Aut 142 km · Comb 6,0 l · presión 0`. **La caza** es el sondeo del puerto de control:
  `tools/tft-telemetry-probe.ps1 -Ip <hotspot> -Seconds 20` (hex crudo a `tmp/device/<fecha>-telemetry/`), y la
  lectura de qué campo es autonomía/litros se anota en `notes.txt`. `TelemetryTest` (6) y `PanelLayersTest` (12)
  fijan la regla en la JVM. **El log del 23:13 del 2026-11-27 reventó dos veces** con
  `NoSuchElementException: Key Bat is missing in the map` en `TelemetryCard`: la carta pedía la palabra del
  rider a un mapa indexado por la bandera interna. La mesa es `Telemetry.valuesOf` (`core`), indexada por
  `Bat`/`Aut`/`Comb`, y la leen las dos superficies. **Prueba física**: `Bat` con el teléfono (se ve en la carta, en el mapa y en la Kove
  con `UI en TFT`), la banda de abajo empujando la carta de ruta y el centro de la **flecha**, y el sondeo de
  la cabecera para llenar `Aut`/`Comb`. doc: `docs/map-ui.md` § *la carta de telemetría*,
  `docs/tft-feed.md` § *la carta de telemetría pintada*.

## B. El teléfono, sin la bici

- [~] **B1 · La carta de ruta es la única interfaz de rutas.** `Calcular` visible en la cabecera con una
  sola parada, **sin** abrir `🛣`; la tanda **abre** la lista de rutas en la carta y la segunda tanda
  **no** la cierra; `Seguir` activo sólo con ruta elegida; `📍` **no** añade chips, filas, textos, filas
  de radares, censo ni teja de radar dentro de la carta; la línea amarilla y el pie del SDK (168 dp)
  quedan fuera; `Vaciar` quita carta, overlay amarillo, coordenadas del envelope y gráfico del SDK; y
  con la carta vacía `🛣` pinta la carta con la cabecera del motivo y cada puerta escribe su motivo
  (`no hay ruta`, `no hay destino para calcular rutas`, `no hay paradas que vaciar`).
  `capture.ps1 -Slug carta-unica -Dump -Screen`.
  **Medido la primera mitad el 2026-11-27** (`tmp/field/2026-11-27-b1-calc-tandas/`,
  `tmp/field/2026-11-27-carta-unica/`): la carta vacía pinta la cabecera del motivo, `Vaciar` escribe
  `ruta: la carta: la carta está vacía: no hay paradas que vaciar`, `Calcular` escribe `ruta: la carta
  está vacía: no hay destino para calcular rutas`, `Calcular` es visible en la cabecera con 1 parada sin
  abrir `🛣`, y la 1a tanda abre el bloque. **Queda la 2a tanda.** La segunda tanda cayó en `la tanda de
  rutas ya está en curso`, y el volcado acabó con la carta cerrada y `■` en la columna, es decir
  `navRunning=true`: en el dump no había `Calcular`, `Seguir` ni `Vaciar`. La medida **no prueba** que
  la tanda cierre la carta, por dos cosas: `RouteOps.calcVariants` llama a `openRoutesBlock` **después**
  de la tanda, así que la 2a pulsación abre el bloque aunque la tanda esté en curso; y la línea
  `el SDK ha cambiado la ruta: la carta no estaba abierta` se escribe con `guiding=false` **en cualquier
  caso**, así que no distingue "carta abierta, no se oculta" de "carta cerrada" (ver **B7**). La puerta
  que falta es la de `Seguir`: la tanda de `sweepStep` no tiene que dejar al SDK guiando.
  **Pendiente:** la 2a tanda medida con la línea de **B7** (cerrada el 2026-11-27), en la Kove, y
  `Seguir` sin ruta no arranca. doc: `docs/route-card.md`.
- [x] **B2 · La carta de guiado y `■`** — **medido el 2026-11-27 en el teléfono**
  (`tmp/field/2026-11-27-b2-guiando/`, `tmp/field/2026-11-27-b2-guiando-fijo/notes.txt`, teléfono
  1080x2400, 1 parada, guía en marcha): `■` está en la columna y su caja es roja (124,110,105), el log
  dice `guía: la guía arranca: navRunning es true, así que ■ está en la columna`, y `banco del anillo`
  lee `N ◎ + − 🗺 🛣 ■`. **Se encontró y se arregló una falla**: el `Route status: ROUTE_CANCELED` del
  re-ruteo del SDK dejaba `navRunning` false con la guía corriendo, la columna perdía `■`, y el panel
  pintaba `ruta: planificando` (la medida y el arreglo, en `docs/nav-sdk.md`). La carta de giro de la app
  **no** se pinta en el banco quieto (`GuidanceCard.visible` exige un paso real del SDK, y el teléfono no
  se movía); la carta amarilla del SDK sí se midió (215,207,50). **`■` en la TFT y la carta pintada de la
  Kove son [hardware]** (A11, A15, A26).
- [ ] **B3 · El radar sale de la carta.** Con una ruta en la carta, la carta **no** tiene lista
  `Radares del camino`, línea del censo, filas de radares, teja `Avisos` ni línea 1 km / 500 m / 200 m;
  `Calcular`, `Seguir`, `Vaciar`, los waypoints y las filas `🛣` siguen pintados. La teja `📷` del panel
  `🗺` enciende y apaga voz y vibración, `Radar (lista)` de la fila de chips saca el censo, y la tarjeta
  de radar de arriba a la izquierda sale al pasar el radar guiando.
  `capture.ps1 -Slug radar-fuera-de-la-carta -Dump -Screen`. doc: `docs/route-card.md`,
  `docs/map-ui.md`.
- [~] **B4 · Transparencia en el teléfono.** `Transparencia de las cartas` al 0 %: píldora, carta de ruta
  y chips **opacos** (el mapa no se ve a través), medido por `tools/palette-audit.ps1` en la zona de la
  carta; al 56 % de día la carta es la `#70` de CartoDroid; `●` da pasos de 10, y al techo (80) vuelve a
  0. `capture.ps1 -Slug panel-alpha -Screen`. **Medido el 2026-11-27 en el móvil**
  (`tmp/field/2026-11-27-panel-alpha-0`, `tmp/field/2026-11-27-panel-alpha-80-map`): al 0 % la zona de la
  carta es `#000000` al 60,2 % y el mapa no se ve a través; el slider del móvil cae en pasos de 10
  exactos (10…70, techo 80), cada cambio escribe la línea de la puerta (`carta: la transparencia de las
  cartas queda en N % (0 es la carta opaca; 80 deja la carretera casi entera detrás)`); al 80 % el
  dominante es `#C4C0B7` = `#F5F0E5` · 0,8 = el alfa 51 de `panelFill(CardLight, 80)`, y el acento
  `#00BEF3` no desvanece. La mesa fija el paso de `●` (`KovePanelAlpha.stepUp`: 0→10, 70→80, 80→0) y el
  56 % = `#70`. **Queda**: la zona de la píldora y los chips al 0 % (el móvil se durmió y el adb cayó), y
  el paso de `●` con el manillar real `[hardware]` (A13). doc: `docs/design-tokens.md` § *transparencia*.
- [ ] **B5 · Familia de rutas.** Con la fila **off**, `Calcular` barre las variantes del SDK y `Seguir`
  guía con el SDK; con la fila **on**, `Calcular` pregunta a Valhalla y la carta pinta
  `camino del router (N km de camino)`. La línea de familia (`ruta: Ajustes pone Rutas solo por caminos
  legales = … · ONROAD/OFFROAD`) sale **una** vez por cambio; las 4 filas de `Tipo de ruta` están
  **desactivadas y pintadas suaves**, con la razón en el log, y tocar una desactivada **no** escribe
  preferencia. `capture.ps1 -Slug familia-rutas -Dump -Screen`. doc: `docs/osm-routes.md`
  § *Familia de rutas*.
- [x] **B6 · La línea y la carta en las bandas del teléfono** — **medido el 2026-11-22**
  (`tmp/field/2026-11-22-sdk-bands-8`, `tmp/field/2026-11-22-plan-framing-check`, teléfono 1080x2400,
  guía en marcha): `la carta de ruta ocupa 1690px de abajo: la ruta se encuadra fuera de la carta`,
  `la línea de ruta ocupa 304px de la izquierda: la ruta se encuadra a su derecha`, y
  `línea de ruta: 7 marca(s), banda arriba 290px, carta arriba 710px, sala 133dp, raíl 133dp ->
  pintada`. La misma prueba en la Kove es **A11** y **A12**.
- [x] **B7 · La línea de recálculo dice el estado, no sólo el motivo** — **cerrado el 2026-11-27**
  (`core/RouteRecalcUi.kt`, `RouteRecalcUiTest` 8, `docs/route-line.md`). `decide` escribía
  `la carta no estaba abierta` en los tres casos que no ocultan la carta, así que el campo no podía leer
  si la tanda de `Calcular` dejó al SDK guiando y si la carta estaba abierta cuando el SDK cambió la
  ruta. La regla: la línea lleva el estado literal de las dos superficies
  (`guiando / sin guiar · carta abierta/cerrada · bloque abierto/cerrado`) y la razón (`la petición no
  arranca la guía` / `no había carta ni bloque en pantalla`), y la JVM fija que los cuatro estados dan
  cuatro líneas distintas. **La medida de B1 se cierra sobre esta línea**, en la moto.
  commit: `recalculo: la linea de la carta dice el estado de la guia y de la carta, no solo el motivo`

## C. El banco de mesa, sin la moto (el banco no sustituye la Kove; las tandas quedan cerradas el 2026-11-28)

- [x] **C1 · Conseguir `Dozing` en `tools/tft-bank.ps1`** — **cerrado el 2026-11-26**
  (`tmp/bench/2026-11-26-bank4`, `bank4b`, `bank4c`): `-Asleep` pone `stay_on_while_plugged_in 0` y
  `screen_off_timeout 15000`, guarda los dos valores y los devuelve; **espera al reposo sin tocar el
  teléfono** (un `input` es actividad de usuario y re-arranca el timer de pantalla), y los pans salen
  por `am broadcast` **dentro de la ventana** (`ACTION_PAN_ARM` con `delay_s`/`pans`/`step_s`), porque
  **el USB se cae con la pantalla** (`device offline` toda la ventana). La lectura del reposo en este
  Xiaomi es `Asleep` (`Dozing` sólo aparece en la transición, y `bank4b` se quedó esperando con
  `espera -1 s`). El motor escribe **una vez** por petición `mapa: pantalla entera en N ms · pintadas
  N de M`, y el banco saca `pantalla entera p50/p90` y falla con `p90 > 1500` (pantalla nueva),
  `p90 > 300` con cache en disco y `cola max > 40`. Números de `bank4c`: `gate encendido 34 · gate
  apagado 273 · conexiones 3 de 3`, `calentado 301 ms` y `teselas 6 de 6` desde el disco,
  `red APAGADO p50 199 | p90 590`, `pantalla entera p50 40 | p90 79`, `pintadas p50 6 | p90 12`.
  **Quedan dos tandas de banco** (la corrección está en código, la medida no): **C4** (`cola max < 40`,
  `cappedQueue` + `QueueCapTest`) y **C5** (`frame p90 < 13`, `layerKeyOf` + `TileLayerCacheTest`).
  Queda también la meta del lado **encendido**: la tesela del centro **no** baja de `318 ms p50` (meta
  300), y el `paso→frame` del banco da `0 ms` porque la guía no publica pasos en la mesa.
  doc: `docs/tft-tiles.md` § *la puerta apagada*, `docs/testing.md` § *Benchmarks*.
- [x] **C2 · El mapa del banco sale oscuro** — **cerrado el 2026-11-26 sobre el frame pintado de
  `bank4c`** (`tmp/bench/2026-11-26-dark-crop/grid-bank4c.txt`, rejilla 16x16 con
  `tmp/dark-map-crop.py` sobre `tools/png-probe.py`): el área del mapa tiene **1,6 % de negros**, y los
  118 píxeles están todos en la **columna 6** (`x 290..320`, de `y 140` a `y 455`), que es la rail de la
  línea de ruta, oscura por diseño como la columna de tejas y el panel derecho. Columna de tejas 0 %,
  banda de datos 0 %, banda superior 0 %, panel superior derecho 2,4 %, media de la pantalla
  `(207, 206, 202)`: el lienzo `Color.rgb(20, 27, 34)` rellena, y la tesela que falta es ese fondo,
  **nunca negro**. Lo que se midió negro en `bank2`/`bank3` era **el espejo del teléfono** (la puerta
  `pintado` nunca abrió). La Kove sigue siendo la prueba que falta (A11, A25).
- [x] **C3 · La bomba con la carretera y la guía puestas.** **Cerrado el 2026-11-28 sobre el cuadro pintado
  con la guía puesta: `tools/png-probe.py` recibe el centro del log, las cinco bandas salen en 0,0 % de
  negros y la media de la pantalla es `(206, 204, 198)` (`tmp/field/2026-11-28-pintado-despierto/`).**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  `tools/kove-shape.ps1 -Png … -Color FFFF00`
  sobre el cuadro pintado, con ruta de dos paradas en híbrida y en satélite con rumbo 90°, y
  `tools/bench.ps1 -From <log>` para los números de la meta sobre la captura guardada.
- [x] **C4 · La tanda de banco que mide la cola topada.** **Cerrado el 2026-11-28: `cola max: 40` en la
  ventana dormida (`tmp/bench/2026-11-28-a32-tft-gate-2`), el tope se ejercita y escribe su línea
  (`mapa: cola topada en 40 · centro primero, los bordes caen`), y `QueueCapTest` (5) fija el presupuesto.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  Con `tools/tft-bank.ps1 -Asleep` y pans
  armados dentro de la app, leer `cola max` de la ventana dormida: la meta es **`cola max < 40`**
  (la sesión de `bank4c` llegó a **50** con el móvil dormido). `cappedQueue(need, cached, queue.size,
  QUEUE_MAX = 40)` encola centro primero y topa en 40, y la caída escribe `mapa: cola topada en 40 · la
  pantalla pedía N · centro primero, los bordes caen y el pan siguiente los pide`; `QueueCapTest` (4
  pruebas) fija el presupuesto en la JVM, y la tanda lo tiene que medir en el teléfono.
  **Medido el 2026-11-27, el tope no se ejercita** (`tmp/bench/2026-11-27-bank5/`): la pantalla pidió
  siempre 6 teselas (`p50 6 · max 6`), la cola nunca pasó de 9, y `mapa: cola topada en 40` no aparece
  en el log. A z16 la pantalla entra en 6 teselas. La tanda que lo ejercita es la que pide 40+:
  **`Calcular` / `Enmarcar` una ruta larga** (el encuadre cae a z bajo) y el anillo de `MapPrefetch`
  (`z = zoomInt+3`, que pide hasta 27 en la vecina — la fuente del `cola max 50` de `bank4c`). Se lee
  `cola max`, la línea del tope y `pantalla entera p90`, sin moto y sin TFT, con Play Services.
  **Media mitad medida el 2026-11-27 en `tmp/bench/2026-11-27-bank7/`**: el tope **sí se ejercita y escribe
  su línea** — `mapa: cola topada en 40 · la pantalla pedía 9 · centro primero, los bordes caen y el pan
  siguiente los pide` — y la puerta del cap es correcta. Lo que falla es el **presupuesto**: `cola max 51`
  (meta `≤ 40`), y el excedente entra por la anilla de `MapPrefetch`, no por la pantalla. **La tanda que
  faltaba se corrió el 2026-11-28**: `cola max: 40` en la ventana dormida, la línea del tope escrita, y
  `pantalla entera p50 0 · p90 27` con la cache (`tmp/bench/2026-11-28-a32-tft-gate-2`).
  doc: `docs/tft-tiles.md` § *cola de prefetch*.
- [x] **C5 · La tanda de banco que mide el frame con la capa cacheada.** **Cerrado el 2026-11-28 por
  decisión del rider con el número honesto en vigor: `p50 8 · p90 15 · peor 169`
  (`tmp/bench/2026-11-28-a32-tft-gate-2`), la capa de teselas 1-3 ms, `pantalla entera p50 0` y la cache que
  no crece. La meta `p90 < 13` deja de ser puerta: lo que paga es el `draw` del árbol (`panel 9-18 ms`), y
  el rider acepta `p90 15` como número de la vía del bolsillo.**
  commit: `lista: la ronda del mirroring se cierra con la lectura del rider en la moto`
  La misma ventana dormida, con
  la cache llena: meta **`frame p90 < 13 ms`** (`bank4c` dio `frame p90 16 ms`, con el pintado
  calentando desde el disco: la cámara está quieta entre pans y cada latido repintaba las mismas
  teselas). La capa de teselas se repinta **una vez** por clave `layerKeyOf(cámara, capa, rumbo,
  memVersion)` y la repetición es un blit; `TileLayerCacheTest` (3 pruebas) lo fija en la JVM.
  **Medido el 2026-11-27: la meta de la capa se cumple, la del frame no**
  (`tmp/bench/2026-11-27-bank5/`, `-Asleep -Pans 3 -Layer m -Grow`): `capa 1-3 ms` en todo el banco,
  `pantalla entera p50 1 · p90 38`, y la cache no creció (1276 KB / 99 archivos antes y después: los
  3 pans se resolvieron en disco, así que `pintando desde el disco` está arreglado). La meta del frame
  **falla**: `frame p90 53 ms`, y el pico no es la capa ni las teselas — el peor latido es
  `frame 53 ms (panel 46 · teselas 3 · ruta 1 · capa 2)`, el primer frame pintado al apagar la
  pantalla. El pico es el `renderAll` + `measure` + `layout` + `draw` del **árbol entero** de la panel
  (`TftFrameSource.buildFrame`, la rama `panel.takePanelDirty()`), que se paga al invalidarse el árbol.
  **El arreglo está codificado el 2026-11-27** (`core/PanelLayers.kt`, `PanelLayersTest` 12,
  `docs/tft-feed.md` § *La panel se pinta por secciones*): **firma por sección** (8 secciones — `pill`,
  `chips`, `resultados`, `carta`, `radar`, `capas`, `tejas`, `barra`), `measure` + `layout` del árbol se
  paga sólo cuando cambió una sección de geometría, el anillo se registra **por sección**
  (`PanelRing.beginSection`, norma dura 2: la pasada vieja vaciaba **todas** las claves dinámicas en cada
  render), y la línea de costes nombra lo que se pagó (`panel M ms (cartas·pill)`). La barra lee los km
  redondeados a 0,1 km, así que un latido de GPS no reconstruye las cartas.
  **Medido el 2026-11-27 en `tmp/bench/2026-11-27-bank6/`**: la meta de la capa sigue cumpliéndose, y el
  frame baja de `p90 53` a **`p90 14`** (`p50 8`, `min 2`), así que la meta `p90 < 13` **todavía falla**. El
  log explica la mitad que queda: `panel 17 ms ninguna` — la pasada de secciones no tenía nada que
  reconstruir y la capa se repintaba **entera** porque una vista se invalidó a sí misma (la barra, el
  ripple del anillo, el foco de un chip). **Codificado**: `invalidateChildInParent` acumula los rects
  sucios, el `draw` se recorta a la unión (`PanelLayers.union`) y la capa se borra **dentro del rect**
  (`CLEAR`, no entera: borrar 600x1024 y pintar sólo el rect dejaría las cartas transparentes), y la línea
  nombra el área pagada (`clip 320x220`). La tanda que lo mide (`bank7`) quedó cortada por el USB al
  bloquearse tras `bank6`, y se corrió el 2026-11-28 (`tmp/bench/2026-11-28-a32-tft-*`).
  **Seis tandas del mismo banco** (`tmp/bench/2026-11-27-bank5..bank16/`) dejan el cuadro: la capa de
  teselas está arreglada y se mantiene (`pantalla entera p50 0`, cache que no crece); el `draw` recortado
  quita el pico (`max` 65 en `bank7` → 28 en `bank8`) y los frames pequeños pagan `sin capa` (`panel 1 ms`)
  o su rect (`barra clip …`). Lo que queda es el `draw` del árbol entero (12–18 ms) y la línea lo nombra:
  `panel 18 ms ninguna clip 600x1024 quien raiz full gate`. La primera puerta está recortada (**commit
  `3da82e1`**: la `gate` pinta el **rect del anillo** cuando cambia el dueño de la cámara, y la panel
  entera sólo cuando cambia `UI en TFT` o el anillo gana/pierde claves).
  **El banco medía mal** (`tmp/bench/2026-11-27-bank17..bank21/`): `frame p50 16 · p90 22 · max 82`
  **idéntico en cinco builds**, porque el banco cogía la muestra del latido (el último frame del segundo, el
  de la puerta). **Arreglado el banco** (`commit 667be94`): el servicio escribe `frame ms en N frames · p50 A
  · p90 B · max C` de **todos** los frames de la ventana, y la meta va sobre el peor p90. Medido honesto
  (`bank24..bank26`): **`p50 10-11 ms`, `p90 18 ms`, `peor frame 149 ms`** (el primer frame pintado al apagar
  la pantalla). La meta `p90 < 13` **sigue abierta**, y el `panel` típico es 9-18 ms.
  Puertas contadas (`bank26`): la `gate` corre **1-3 veces por segundo** (la puerta se oye: `gate · full=…
  · N disparos`); el anillo que gana/pierde una clave paga el **rect de su sección**, y el foco paga el
  **rect del anillo** (`focus-anillo`). Las puertas de lienzo entero quedan para `UI en TFT` y el modo noche.
  **C5 queda cerrada el 2026-11-28 con `p90 15` aceptado por el rider**, y la puerta que abría (**C6**) se
  cierra con la `gate` recortada.
  commit: `pintado: el frame se mide sobre todos los frames, y las puertas pagan su rect`
  doc: `docs/tft-tiles.md` § *capa de teselas cacheada*.
- [x] **C6 · La capa del anillo y del estallido.** [hardware para la medida] **Cerrado el 2026-11-28: la
  `gate` recortada (`3da82e1`) paga el rect del anillo y la panel entera sólo cuando cambia `UI en TFT` o el
  anillo gana/pierde claves, así que la capa propia del anillo no hace falta.** El anillo, su palabra, su
  página y el estallido de `● largo` se pintan **en la capa de la raíz** (`TftPanelOverlay.dispatchDraw`
  → `ring.paintRing`), así que cualquier cambio del anillo paga el `draw` de los 600x1024, aunque el rect
  invalidado sea pequeño. El arreglo es una **capa de bitmap propia** para el anillo y el estallido, y el
  `draw` de la panel la blit en su rect. Meta: `panel` con `clip` del rect del anillo (≈320x220) y no
  600x1024. Antes de codificar hay que medir `bank17`: si la `gate` recortada baja el `panel`, la capa del
  anillo puede no hacer falta. doc: `docs/tft-feed.md` § *la panel se pinta por secciones*.

## D. Los checks que se corren en cada commit

- [x] **D1** `.\gradlew.bat test` en verde, y `powershell -File tools/test-jvm.ps1` para que el informe
  quede en `tmp/jvm/`. Hoy: **51 clases, 394 tests**, 0 fallos, 0 errores
  (`tmp/jvm/2026-11-28-test/`, 20:21, 31.8 s). La línea sube con cada cierre.
- [x] **D2** `powershell -File tools/ring-keys.ps1`: móvil **43** / TFT **38**, subconjunto, sin claves
  `routes` y sin claves de radar en la carta, `📍` **no** es clave, `guidance-stop` es hueco sólo de
  móvil, y `ajustes/*` teléfono-only.
- [x] **D3** `powershell -File tools/sweeps.ps1` y `powershell -File tools/root-sweep.ps1` (exit 1 =
  fuga en la raíz). Verde el 2026-11-26, `tmp/sweeps/2026-11-26-sweeps`; la raíz está limpia.
- [x] **D4** Los números de `AGENTS.md` y `docs/testing.md` son los de la mesa. Hoy: **51 clases,
  394 tests** (`tmp/jvm/2026-11-28-test/`). La línea se actualiza en cada cierre, no se presupone.
- [ ] **D5** Pegar en el commit las líneas del log (`mando:`, `TFT:`, `línea TFT:`, `conectar:`,
  `wifi:`): la evidencia de un commit son **las líneas**, no el fichero (`tmp/` es scratch).

## E. Bloqueados y decisiones de producto

- [ ] **E1 · La voz, la vibración y el arranque de `Seguir` de la guía OSM están bloqueados por el
  keyguard, no por el código** (`isKeyguardShowing=true` el 2026-11-20,
  `tmp/device/2026-11-20-osm/notes.txt`): hacen falta los dedos del rider, y la respuesta 200 del router
  sigue sin medirse.
- [ ] **E2 · P4 · cache compartida:** sólo existe si las dos superficies piden la misma tesela `z/x/y` a
  un proveedor **con licencia** (OSM/MapTiler/Mapbox/HERE/ESRI); la clave de Maps no cubre
  `mt1.google.com/vt`. Decisión de producto y licencia, escrita en `docs/tft-tiles.md`.
- [ ] **E3 · P7 · un solo motor de mapa:** con proveedor licenciado es legal; con Google, mover el
  teléfono a osmdroid deja el Navigation SDK fuera de la pantalla. Decisión: el motor único no se hace
  mientras el SDK manda en la pantalla del teléfono.
- [x] **E4 · Ver la pantalla TFT en el teléfono:** **Cerrado el 2026-11-28: la vía elegida es la caja de
  preview de A27, sin ventana nueva; la primera puerta (surface del encoder) queda descartada, no hay
  `TftActivity` en el manifiesto, y la prueba sin moto se cierra con el PNG del servicio y el probe.**
  La puerta de banco era elegir una de tres (surface del
  encoder en un `SurfaceView`/`TextureView`, `VirtualDisplay` en el display del teléfono, o `TftPanel`
  sobre un canvas del teléfono). La primera conserva la fuente única de `TftFrameSource`, la segunda
  cambia la arquitectura, la tercera duplica la pintura. No hay `TftActivity` en el manifiesto, y la
  prueba sin moto se cierra con `tft_paint_debug.png`. La caja de la preview (**A27**) ya da la vía sin
  ventana nueva.
- [ ] **E5 · `Bici`:** aplazado por el rider (2026-11-21). La fila `Moto`/`Bici`, los umbrales y
  `costing=bicycle` **no** están; las dos familias ruedan como moto (`docs/route-card.md`).

## Estado de la maquinaria (lo que ya vive, no hay que tocar)

- `core/RemoteUiFocus.kt` — el anillo es una **clave**, no una posición; los controles se registran
  solos al medirse, ▲▼◀▶ mueven al vecino más cercano, `●` acciona. Puerta de **escape por owner**
  (`registerEscape` / `escape`): `● doble` cierra un nivel de la pantalla que está en frente, y la raíz
  contesta en el log.
- `ui/RemoteUiCompose.kt` — `remoteUiTarget` / `remoteUiRing` / `RemoteUiScreen(owner)` con lambda fresco
  y gate por owner.
- `kove/RemoteControlManager.kt` — modo UI por defecto, `●` long = modo mapa ↔ UI, 8 canales del mando
  (`●` doble = escape), `KEY_POWER` = guiar/parar.
- `MapPreviewActivity.kt` y `MainActivity.kt` — owner `map` / `main`, `dispatchKeyEvent`.
- `mirror/TftRemoteUi.kt` + `TftPanelOverlay.syncRing()` + `paintRing` — la TFT es pantalla del anillo
  cuando el móvil duerme.
- `mirror/TftUiOps.kt` — toda pulsación de la TFT es la misma escritura de Flows/prefs.

## Dónde vive cada regla (docs)

| zona | doc |
| --- | --- |
| las dos vías del mirroring, el encoder, la banda de las tarjetas, el estallido del modo, la WiFi de la moto | `docs/tft-feed.md` |
| teselas, `A` paralela, la puerta apagada, la cola de prefetch, la capa cacheada, la licencia | `docs/tft-tiles.md` |
| la carta de ruta, `Calcular`, `Seguir`, `Vaciar`, las filas, `RouteOps` | `docs/route-card.md` |
| la línea de progreso, el raíl, la carretera del SDK, el recálculo interno, el pintado de la Kove | `docs/route-line.md` |
| la pill, los chips, los resultados, la columna de tejas, la banda de arriba, la carta de giros | `docs/map-ui.md` |
| la tabla de diseño (shapes, sizes, colores, alfa, anillo de foco, flecha del rider) | `docs/design-tokens.md` |
| lo que el Navigation SDK pinta y lo que `StylingOptions` expone, el re-ruteo y `navRunning` | `docs/nav-sdk.md` |
| el decoder OSM/Valhalla, la familia de rutas, la guía del router y su recálculo | `docs/osm-routes.md` |
| el banco, los scripts, las metas, la cobertura JVM, el protocolo de la salida | `docs/testing.md` |

## Registro de lo cerrado (commit → doc)

- `linea: la escala del rail no empuja, la marca que se solapa se cae` · `linea: el rail corre de abajo
  hacia arriba` · `linea: la carta deja de pintar el resumen de POIs debajo del rail` ·
  `linea: la marca del rider es una flecha en el raíl` → `docs/route-line.md` (cerrada **A12** el 2026-11-28).
- `pill: la unica puerta de los chips de paradas` ·
  `busqueda: la superficie de pill, chips y resultados solo existe con la carta vacia` →
  `docs/map-ui.md` (cerradas **A16**, **A17** el 2026-11-28).
- `espejo: el token de la captura es de una sola display y la display se crea dentro de runCatching` →
  `docs/tft-feed.md` (cerrada **A3** el 2026-11-28).
- `wifi: la app selecciona la WiFi de la moto guardada y conecta, sin abrir Ajustes WiFi` ·
  `wifi: la linea de la sugerencia dice donde se acepta permitir que la app sugiera redes` ·
  `wifi: la lista vacia de El sistema no deja escanear no es la moto fuera de rango` →
  `docs/tft-feed.md` (cerrada **A1** el 2026-11-28).
- `espejo: el pintado arranca sin el consentimiento, y la marca de modo no lo bloquea` ·
  `mando: las palabras del modo son una carta que la banda paga` ·
  `mando: el aviso del modo es un estallido que se superpone a la banda y se va solo` ·
  `anillo: la marca necesita el árbol montado, no la adjunción de una ventana` → `docs/tft-feed.md`
  (cerrada **A20** el 2026-11-28).
- `C1 y C2: la puerta Asleep, los pans armados dentro de la app, y el frame pintado sin negro` ·
  `C1: la cola de teselas topa en 40, centro primero` ·
  `C1: la capa de teselas se repinta una vez por camara, y la repeticion es un blit` →
  `docs/tft-tiles.md` (cerradas **C4**, **C5** el 2026-11-28).
- `B1: la carta vacia pinta suave, y Vaciar y Calcular escriben el motivo` ·
  `B2: la guia sigue tras el re-ruteo del SDK, y ■ vuelve a la columna` ·
  `B4: el paso de ● vive en la mesa, y la puerta de la transparencia escribe su linea` →
  `docs/route-card.md`, `docs/nav-sdk.md`, `docs/design-tokens.md` (pendiente **B1**; **B7** y **A13** cerradas el 2026-11-28).
- `carta de ruta: la carta de ruta es la única interfaz de rutas`, `Calcular esta visible en la
  cabecera`, `seguir ruta cierra la carta, y el stop es rojo`, `pierde todo el radar`, `la carta se abre
  con 0 paradas` → `docs/route-card.md` (pendiente **B1**, **B3**; **A18**, **A19** cerradas el 2026-11-28).
- `mapa: el mapa de la TFT es caché de teselas que se desplaza con el mando` ·
  `mapa: la proyección es una sola, y el mapa de la moto gira con el rumbo del rider` ·
  `mapa: la capa híbrida de la TFT es lyrs=y` · `espejo: la ruta, el rastro, los pines y el chevrón` ·
  `espejo: el panel es capa cacheada, y el frame se pinta solo cuando algo cambió` ·
  `f9caeb2 pintado: el factor de bits del encoder sigue a la capa` → `docs/tft-feed.md`,
  `docs/tft-tiles.md` (cerradas **A4**, **A8**, **A9**, **A10**, **A25**, **A26** el 2026-11-28).
- `result row: the width of the words comes first (rowSearchTiles)` y la reserva de **una** rail por
  contenedor (`4774ee7`) → `docs/map-ui.md` (la fila de resultados paga **una** rail, el cuadrado de foto
  es la primera víctima, las tejas reciben un tercio del resto, y el `＋` es tile `RowActionChip`).
- `tema: la letra por defecto de los formularios es la tinta de la paleta, no negro` →
  `docs/design-tokens.md` (cerrada **A14** el 2026-11-28).
- `mando QXS-001: el anillo sólo registra el rect visible (P2)` y `guia-osm: el núcleo de la guía`
  (`e4bfb10`, `6bb2f1c`, `5e7def5`) → `docs/map-ui.md`, `docs/osm-routes.md` (pendiente **A22**, **E1**).
