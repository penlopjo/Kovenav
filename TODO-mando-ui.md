# Lista: UI del mapa mandada por los botones Bluetooth (QXS-001 + llave del manillar)

Auditoría del anillo de mandos: qué falta para que el rider maneje **todo** el mapa de la
moto con los 5 botones Bluetooth, con guantes, y con el móvil dormido en el bolsillo.

## Protocolo de gestión (cómo se usa esta lista)

- Cada tarea tiene: estado `[ ]` pendiente / `[~]` en curso / `[x]` hecha / `[!]` bloqueada.
- Al terminar una tarea: marcar `[x]`, escribir la línea `commit:` con el **mensaje** del commit
  (el hash se lee con `git log --oneline`), y dejar la evidencia de campo si se midió en la bici
  (líneas `mando:` / `TFT:` del log, pegadas en el commit).
- Una tarea por commit, mensaje claro en español (convención del repo).
- `.\gradlew.bat test`, `powershell -File tools/sweeps.ps1` y `powershell -File tools/root-sweep.ps1`
  tienen que pasar antes de marcar `[x]` (la salida se guarda en `tmp/jvm/` y `tmp/sweeps/`, y la
  raíz del repo no guarda artefactos).
- La evidencia de la sesión va a `tmp/field/<AAAA-MM-DD-slug>/` con su `notes.txt`, y los números
  del frame de la TFT a `tmp/bench/<AAAA-MM-DD-slug>/`: `docs/testing.md` es el banco
  (`tools/capture.ps1` saca del teléfono, `tools/bench.ps1` cronometra el paseo).
- Las tareas que tocan TFT/BLE/cámara marcan `[hardware]`: **no se consideran hechas**
  hasta medirlas en la Kove real (pantalla TFT + manillar), no en el emulador.

## Pruebas pendientes (la ronda del usuario)

La mesa está verde el 2026-11-26: `\.\gradlew.bat test` **45 clases, 331 tests**, 0 fallos
(`tmp/jvm/2026-11-26-test/`), `tools/ring-keys.ps1` verde con **móvil 43 / TFT 38**, y `tools/sweeps.ps1` +
`tools/root-sweep.ps1` sin fugas (`tmp/sweeps/2026-11-26-sweeps/`). La última sesión **con la moto** es
`tmp/field/2026-11-22-tft-frozen2/`: todo lo que se escribió después (pill, superficie de búsqueda,
escala y dirección del raíl, token del espejo, WiFi guardada, bandas del pintado, aviso de `● largo`)
**no se ha medido en la Kove**. Ninguna tarea `[hardware]` se cierra con JVM.

### A. La ronda en la moto (hotspot `CQKY_…`, manillar QXS-001, `tools/capture.ps1 -Slug <slug> -All`)

- [ ] **A1 · `Conectar moto`: la app selecciona la WiFi de la moto guardada y conecta, con una sola
  pulsación.** Con el teléfono fuera del hotspot y la red guardada: una pulsación en la raíz (o `Conectar`
  en la fila de la red, que es la misma puerta) tiene que **cambiar al WiFi de la moto desde la propia
  app**, sin abrir Ajustes WiFi, y arrancar el mirroring. Log, en este orden: `la app selecciona la WiFi
  de la moto CQKY_…: sugerencia sin preguntar, red actual soltada (true), y Android asocia a la moto`,
  `conectar: conexión armada a CQKY_…`, `wifi: Sugerencia de unirse a CQKY_… enviada sin preguntar`,
  `wifi: Entraste en el hotspot CQKY_…: el móvil pide aceptar el espejo`. Tres puertas que la app **no**
  cruza: la red guardada **no está al alcance** → `la WiFi guardada CQKY_… no está al alcance: la app no
  suelta la red actual`, y el teléfono **no** se queda offline en medio de la ruta; la SSID **no es la
  guardada** (la Kove del vecino, `CQKY_000000000`) → `CQKY_000000000 no es la WiFi guardada de la moto
  (CQKY_82a8c83a3): la app no cambia de red`; y la red **olvidada** en Ajustes WiFi → `el móvil no tiene
  la WiFi de la moto guardada: la app no puede elegir red`, y `Sigues fuera de CQKY_…` a los 25 s. El
  teléfono tiene que **aprobar las sugerencias de la app una sola vez**: si no lo ha hecho, el log dice
  `Android no permite sugerir redes desde esta app: Ajustes WiFi → Sugerencias de redes de apps → permitir
  KoveNav`, y sin esa aceptación `la app suelta la red actual` deja el móvil sin nada. Y la **lista vacía**
  (`El sistema no deja escanear desde la app`, la respuesta normal de este Xiaomi con Android 16) **no** es "la
  moto fuera de rango": tiene que escribir `el sistema no deja escanear desde la app: la app pide la red
  guardada CQKY_… sin verla, y Android asocia si la moto está encendida` y **entrar** en la moto. `la WiFi
  guardada CQKY_… no está al alcance` sólo puede salir cuando la lista **tiene** datos y la moto **no** está en
  ella (la TBox apagada): cerrar la puerta sobre la lista vacía es la regresión que dejó al rider fuera con la
  moto encendida. Comprobar además que Android **no** mantiene la red de la moto si el
  teléfono se queda en una red con internet (`Conectado a X · la red de la moto está guardada`).
- [ ] **A2 · El espejo encendido, y si la Kove estira el cuadro.** `Iniciar mirroring` + aceptar la
  ventana: `modo espejo: display N` con la pantalla del teléfono volcada. Medir si la Kove estira
  (teléfono 1080x2400 → display 600x1024) o mete bandas.
- [ ] **A3 · Dormir y despertar el móvil dentro del hotspot.** `modo pintado` con la línea
  `el token de la captura está gastado`, **ningún** `CRASH en main`, la TFT pintando con teselas; y al
  volver a `Iniciar mirroring` y aceptar la ventana, `modo espejo: display N` con la pantalla del móvil.
- [ ] **A4 · El pintado con la pantalla apagada (la vía del bolsillo).** La TFT pinta tejas, anillo,
  paneles y carretera; `encoder alimentado por la app, sin display` en el arranque, `frames GL` subiendo
  con `mWakefulness=Dozing`, `salida por datos del teléfono`, `pintadas N` con `frame X ms`, y `▲▼◀▶`
  mueven el mapa **sin saltos** (la carretera se desliza bajo el rider).
- [ ] **A5 · `pantalla TFT ON` sostenido, y la tecla de potencia.** Con la pantalla del teléfono
  encendida, `pantalla TFT ON` se sostiene y `frames` sube. Apagar la pantalla con `KEY_POWER` (mantener
  ◀/▶) y comprobar que el mando llega (`mando: … capturada=sí`) **sin imagen**; medir el consumo del
  teléfono en la ruta real (`dumpsys input` marca el QXS-001 como `IsWaking: false`).
- [ ] **A6 · El retardo del espejo.** Con `svc: … publicación→red X ms · escritura TCP Y ms` en el log:
  mover el mapa con `▲▼◀▶` y mirar cuánto tarda la TFT (<1 s); después cerrar el teléfono y seguir
  moviendo: `la cámara la manda la TFT` se mantiene, y no hay `duerme`/`adopta` cada pocos segundos.
- [ ] **A7 · La puerta del pintado con el chip `espejo de cámara` apagado.** Con el móvil despierto y el
  chip apagado: `el panel pinta su propia cámara en el rider (zoom 16,0)`,
  `mapa: teselas en pantalla: z16 … pintadas ≥ 6`, `bytes` subiendo, y la TFT pintada **sin parpadeo**.
- [ ] **A8 · Heading-up.** Conduciendo con rumbo 90° (este): la carretera queda arriba y el norte a la
  izquierda, el panel, la carta, el HUD y el anillo **rectos**, y `▲▼◀▶` deslizan la carretera sin
  acumular la tesela de error. El rumbo llega del manillar (`manillar: rumbo`).
- [ ] **A9 · Capas y bits.** `Foto` y `Híbrida` con el manillar, con el teléfono dormido: la foto y la
  foto con las calles escritas. `el encoder se reinicia con 3 bits/píxel (capa s) · bitrate N`, la foto
  deja de verse en bloques, y `tools/fps.ps1` no baja de `KB/s p50 ≥ 60`. Al volver a `Carretera`, la
  misma línea con 2 bits, y el pintado sigue pintando.
- [ ] **A10 · La carretera pintada.** Guiar una ruta real: línea azul sobre la carretera, rastro gris
  detrás, pines `A`/`Z`/numerados y el chevrón con rumbo; `Ver ruta` encuadra la ruta en la TFT, y el
  log dice `ruta X ms`.
- [ ] **A11 · Las tarjetas pagan la banda.** `🗺` abre la carta de capas **arriba** y las tejas bajan;
  `🛣` abre el bloque **dentro** de la carta de ruta, abajo, sin tapar la carta de radar; guiando, la
  carta de línea tiene la altura del raíl y la carta de ruta queda visible debajo;
  `tools/png-probe.py` con `🗺` y `🛣` abiertos **no** ve cartas montadas.
- [ ] **A12 · El raíl a escala y hacia arriba.** Dos marcas pegadas: la de mayor prioridad en la fila de
  su km, y la otra no aparece; el log `línea TFT: N fila(s) en Npx de rail · 1 caída(s)`. Separarlas
  (10 km y 20 km) → `0 caída(s)` y las dos pintan en su sitio. La carta **no** tiene pie de cuenta (sólo
  título, raíl y filas). La **dirección**: arrancar la guía en el km 0 pone el disco del rider en la fila
  de **abajo** y la `🏁` en la fila de **arriba**; al avanzar 2 km el disco está más arriba que antes, con
  el relleno cubriendo la fila del `⛽` que ha quedado por debajo. En el móvil se ve lo mismo.
- [ ] **A13 · Transparencia en la Kove.** Slider al 80 %: la carretera se ve por detrás de la carta de
  ruta, la píldora y los chips, las letras siguen opacas, y el anillo de `●` marca la fila entera. Al
  volver al 0 %, la carta pintada se repinta **sin tocar el manillar**. Medir `panel X ms` con el slider
  movido, y ver el `Dozing` del móvil.
- [ ] **A14 · La letra y el rojo.** Carta de ruta y píldora legibles al sol con guantes; la teja `■` en
  **rojo** (no cian) y el `＋` de parada en rojo con `🏁` yellow, distinguibles a 60 km/h; el anillo cae
  sobre el cuadrado, no sobre la letra suelta. La forma Ajustes de noche (en el móvil) se lee con la tinta
  clara de la paleta.
- [ ] **A15 · Ronda final del anillo.** `▲▼` por **todas** las secciones (chips, resultados, waypoints,
  POIs, radares, alternativas, capas, tejas), `●` acciona, con el móvil despierto y dormido; `● doble`
  recorre la escala (bloque → carta → capas → paradas); la última teja de guiando queda por encima de la
  tira de datos; con `UI en TFT` apagado `▲▼` recorre `◎ + − 🗺 🛣` (+ `■`) y **no** encuentra `📍`.
  `tools/ring-keys.ps1` sigue verde (móvil 43 / TFT 38).
- [ ] **A16 · La pill es la única puerta de la fila de paradas.** Con la carta **vacía**: la pill pintada
  por encima de la tira de datos, `▲▼` para en la pill `P`, `●` abre la fila; `✕` (última teja de la fila)
  cierra, y `● doble` da la carta de giros de la app. Con la carta **cargada**: la pill no se pinta y
  `▲▼` no para en `P`, y el camino del rider es `🛣` → `Vaciar`. La columna de tejas es **6 planeando /
  7 guiando** (`N ◎ + − 🗺 🛣` + `■`), sin `📍`.
- [ ] **A17 · La superficie de búsqueda sólo existe con la carta vacía.** Con la carta cargada, `togglePois`
  **rechaza** la pill y lo escribe en el log (`Vaciar` es la puerta); escribir una parada
  (`RouteOps.appendWp`, `insertStopInRoute`) **cierra** la superficie y lo escribe; `● doble` **no** baja el
  peldaño de la búsqueda si la superficie no está en pantalla. Guiando la búsqueda no se pinta, y la pila de
  giros de la app sube a la cabecera (`KoveSize.SDK_TOP`).
- [ ] **A18 · La carta de ruta en la Kove.** Guiando: `🛣` pinta la carta en la esquina abajo-izquierda de
  600x1024, `▲▼` recorre `card/alt::<n>` y `●` pone la fila, `Calcular` barre las variantes en la misma
  carta, `Seguir` arranca y la carta deja de pintarse, `Vaciar` vacía; `●` sobre `Seguir` **no** arranca sin
  ruta; `● doble` cierra bloque → carta → capas → paradas. Con la carta **vacía**, la TFT pinta la carta con
  la cabecera del motivo (`la carta está vacía: un destino en la pill`) y `Vaciar` (`la TFT` en el log)
  escribe `no hay paradas que vaciar`.
- [ ] **A19 · Ningún radar en la carta pintada.** En la carta pintada **no** hay fila, teja ni línea de
  radar; `Radares avisos` de la carta `🗺` pintada es la **única** puerta de la vigilancia, y `▲▼◀▶` con `●`
  no encuentran `card/avisos` ni ninguna clave de radar.
- [ ] **A20 · El aviso de `● largo` en la Kove.** `● largo` con la TFT mirando el mapa: en la Kove se leen
  las tres palabras del modo (`Modo UI: …`, `Modo mapa(paneo): …`, `Modo mapa(zoom): …`) en los tres modos,
  y el anillo aparece **sólo** en modo UI. Con el móvil en el bolsillo la línea se sostiene; con el teléfono
  encendido, el Toast y la línea de la TFT dicen lo mismo.
- [ ] **A21 · El mando con la pantalla apagada.** Permisos de accesibilidad (el log tiene que decir
  `servicio de accesibilidad conectado`), la fila `Mando QXS-001` de Ajustes con `KoveState.qxsKeys`, y
  `▲▼◀▶` llegan por la media sesión (`mando: sesión: código 87 … capturada=sí`); si el log no tiene ninguna
  línea `mando:`, el teléfono estaba dormido y la fila lo dice (`sin teclas: el mando sólo suena con el móvil
  encendido`).
- [ ] **A22 · Guía OSM (P6) en la Kove.** Con `Rutas solo por caminos legales` = on y el teléfono **asleep**:
  la carta pinta `card/alt::0` con `Seguir`, `▲▼` recorre la fila y `●` la pone, y la línea pintada es la
  carretera del router (los `track` y los caminos legales). La cámara `osmCam` **sigue al rider** (el centro
  es el rider, heading-up con el `bearing` de la carretera proyectada, y el SDK no tiene ruta que guiar);
  TTS + vibración en las bandas 400/120/150, `Estás fuera de la ruta` **una** vez por salida, y el recálculo
  tras **8 s sostenidos** (no repite en 120 s); `KB/s entregados` medidos con `tools/fps.ps1`. La respuesta
  200 del router y el arranque de `Seguir` siguen sin medirse (la sesión de 2026-11-20 quedó bloqueada por
  el keyguard).
- [ ] **A23 · Recálculo interno guiando.** Guiando, salirse de la ruta: la carta de ruta desaparece, la
  línea se renueva sobre la nueva carretera, y el disco no se queda en la meta vieja.
- [ ] **A24 · La línea de OSM y su encuadre (P5).** La línea de OSM pintada en la TFT con el mirroring en
  marcha, y el encuadre de una curva que rodea la ciudad.
- [ ] **A25 · P1: las tres conexiones en paralelo, sólo con la pantalla apagada.** Con la moto encendida y
  el móvil apagado: `tools/bench.ps1 -Slug kove-tile-A -Clear -Grow -Seconds 30`,
  `tools/capture.ps1 -Slug kove-tile-A -All` y `tools/fps.ps1 -Log …`. Leer
  `conexiones 3 de 3 (móvil apagado: en paralelo) · cola N · pantalla N` y `última red`. Metas: tesela del
  centro **< 300 ms**, pantalla nueva entera **< 1,5 s**, paneo rellena 4 teselas **< 300 ms**, teselas
  pintadas p50 **≥ 6**, `frame ms` p90 **< 13**, KB/s entregados p50 **≥ 60**.
- [ ] **A26 · P2: la cola de la marcha pretraída.** Con la pantalla apagada, panear: `pantalla nueva
  < 1 s` y paneo **sin tocar la red** (la anilla en el rumbo, la `z-1` del zoom out y el corredor de la ruta
  salen de la cola), con `MAX_MEM_BYTES` mandando y `cola ≤ 40`.
- [ ] **A27 · Preview del frame del pintado en el teléfono (con la Kove en marcha).** Ajustes → abrir
  `Ver en el teléfono el frame del pintado`, `Iniciar mirroring`, apagar la pantalla del móvil: la caja
  (300x512, ratio 600x1024) pinta teselas y paneles, **no** un cuadrado negro, y la línea dice
  `conexiones 3 de 3 (móvil apagado: en paralelo) · cola N · pantalla N`. Con la preview cerrada, el latido
  no compone copia.

### B. El teléfono, sin la bici

- [ ] **B1 · La carta de ruta es la única interfaz de rutas.** `Calcular` visible en la cabecera con una
  sola parada, **sin** abrir `🛣`; la tanda **abre** la lista de rutas en la carta y la segunda tanda **no** la
  cierra; `Seguir` activo sólo con ruta elegida; `📍` **no** añade chips, filas, textos, filas de radares,
  censo ni teja de radar dentro de la carta; la línea amarilla y el pie del SDK (168 dp) quedan fuera; `Vaciar`
  quita carta, overlay amarillo, coordenadas del envelope y gráfico del SDK; y con la carta vacía `🛣` pinta
  la carta con la cabecera del motivo y cada puerta escribe su motivo (`no hay ruta`, `no hay destino para
  calcular rutas`, `no hay paradas que vaciar`). `capture.ps1 -Slug carta-unica -Dump -Screen`.
  **Medida la primera mitad el 2026-11-27** (`tmp/field/2026-11-27-carta-unica/`,
  `tmp/field/2026-11-27-b1-calc-tandas/notes.txt`): la carta vacía pinta la cabecera del motivo,
  `Vaciar` escribe `ruta: la carta: la carta está vacía: no hay paradas que vaciar`, `Calcular`
  escribe `ruta: la carta está vacía: no hay destino para calcular rutas`, `Calcular` es visible en la
  cabecera con 1 parada sin abrir `🛣`, y la 1a tanda abre el bloque. **La 2a tanda no cierra el
  bloque: eso no pasa.** La segunda tanda cae en `la tanda de rutas ya está en curso`, y el SDK
  arranca guidance con `setDestinations`, así que la carta se cierra por la regla de `Seguir` y
  `Calcular` sale del árbol (`Panel de rutas off`). B1 queda abierta hasta que la tanda del SDK
  no arranque guidance y la 2a tanda deje de cerrar la carta.
- [x] **B2 · La carta de guiado y `■`** — **medido el 2026-11-27 en el teléfono**
  (`tmp/field/2026-11-27-b2-guiando/`, `tmp/field/2026-11-27-b2-guiando-fijo/notes.txt`, teléfono
  1080x2400, 1 parada, guía en marcha): `■` está en la columna y su caja es roja
  (124,110,105), el log dice `guía: la guía arranca: navRunning es true, así que ■ está en la
  columna`, y `banco del anillo` lee `N ◎ + − 🗺 🛣 ■`. **Se encontró y se arregló una falla**:
  el `Route status: ROUTE_CANCELED` del re-ruteo del SDK dejaba `navRunning` false con la guía
  corriendo, la columna perdía `■`, y el panel pintaba `ruta: planificando` (la medida y el
  arreglo, en `docs/nav-sdk.md`). La carta de giro de la app **no** se pinta en el banco quieto
  (`GuidanceCard.visible` exige un paso real del SDK, y el teléfono no se movía); la carta amarilla
  del SDK sí se midió (215,207,50). **`■` en la TFT y la carta pintada de la Kove son
  [hardware]** (A11, A15, A26).
- [ ] **B3 · El radar sale de la carta.** Con una ruta en la carta, la carta **no** tiene lista
  `Radares del camino`, línea del censo, filas de radares, teja `Avisos` ni línea 1 km / 500 m / 200 m;
  `Calcular`, `Seguir`, `Vaciar`, los waypoints y las filas `🛣` siguen pintados. La teja `📷` del panel `🗺`
  enciende y apaga voz y vibración, `Radar (lista)` de la fila de chips saca el censo, y la tarjeta de radar
  de arriba a la izquierda sale al pasar el radar guiando. `capture.ps1 -Slug radar-fuera-de-la-carta -Dump -Screen`.
- [ ] **B4 · Transparencia en el teléfono.** `Transparencia de las cartas` al 0 %: píldora, carta de ruta y
  chips **opacos** (el mapa no se ve a través), medido por `tools/palette-audit.ps1` en la zona de la carta;
  al 56 % de día la carta es la `#70` de CartoDroid; `●` da pasos de 10, y al techo (80) vuelve a 0.
  `capture.ps1 -Slug panel-alpha -Screen`. **Medido el 2026-11-27 en el móvil**
  (`tmp/field/2026-11-27-panel-alpha-0`, `tmp/field/2026-11-27-panel-alpha-80-map`): al 0 % la zona de la
  carta es `#000000` al 60,2 % y el mapa no se ve a través; el slider del móvil cae en pasos de 10 exactos
  (10…70, techo 80), cada cambio escribe la línea de la puerta (`carta: la transparencia de las cartas
  queda en N % (0 es la carta opaca; 80 deja la carretera casi entera detrás)`); al 80 % el dominante es
  `#C4C0B7` = `#F5F0E5` · 0,8 = el alfa 51 de `panelFill(CardLight, 80)`, y el acento `#00BEF3` no
  desvanece. La mesa fija el paso de `●` (`KovePanelAlpha.stepUp`: 0→10, 70→80, 80→0) y el 56 % = `#70`.
  **Queda**: la zona de la píldora y los chips al 0 % (el móvil se durmió y el adb cayó), y el paso de `●`
  con el manillar real `[hardware]`.
- [ ] **B5 · Familia de rutas.** Con la fila **off**, `Calcular` barre las variantes del SDK y `Seguir` guía
  con el SDK; con la fila **on**, `Calcular` pregunta a Valhalla y la carta pinta
  `camino del router (N km de camino)`. La línea de familia (`ruta: Ajustes pone Rutas solo por caminos legales
  = … · ONROAD/OFFROAD`) sale **una** vez por cambio; las 4 filas de `Tipo de ruta` están **desactivadas y
  pintadas suaves**, con la razón en el log, y tocar una desactivada **no** escribe preferencia.
  `capture.ps1 -Slug familia-rutas -Dump -Screen`.
- [x] **B6 · La línea y la carta en las bandas del teléfono** — **medido el 2026-11-22**
  (`tmp/field/2026-11-22-sdk-bands-8`, `tmp/field/2026-11-22-plan-framing-check`, teléfono 1080x2400, guía en
  marcha): `la carta de ruta ocupa 1690px de abajo: la ruta se encuadra fuera de la carta`,
  `la línea de ruta ocupa 304px de la izquierda: la ruta se encuadra a su derecha`, y
  `línea de ruta: 7 marca(s), banda arriba 290px, carta arriba 710px, sala 133dp, raíl 133dp -> pintada`.
  La misma prueba en la Kove es **A11** y **A12**.

### C. El banco de mesa, sin la moto (falla hoy, y el banco no sustituye la Kove)

- [x] **C1 · Conseguir `Dozing` en `tools/tft-bank.ps1`.** Las dos sesiones del 2026-11-23
  (`tmp/bench/2026-11-23-bank2`, `bank3`) acabaron `VEREDICTO: falla` con `frame p90 14 ms` (meta < 13) y
  `pintadas p50 0` (meta ≥ 6), y `wakefulness: arranco Awake · tras POWER Awake · tras WAKEUP Awake`: el
  teléfono **nunca durmió** (`mLastSleepReason=power_button` + `mWakefulness=Awake`; MIUI lo despierta, y con el
  USB puesto `mStayOn=true` — `stay_on_while_plugged_in=15` — fuerza Awake), así que el gate de apagado no se
  abrió (`conexiones apagado: 0`, `cola max 208`). Arreglado el 2026-11-26, en la herramienta y en el app:
  - `tools/tft-bank.ps1 -Asleep` pone `stay_on_while_plugged_in 0` y `screen_off_timeout 15000` (guarda los dos
    valores y los devuelve al final) y **espera a `mWakefulness=Dozing` sin tocar el teléfono**: un `input` es
    actividad de usuario y re-arranca el timer de pantalla, así que la espera sólo lee `dumpsys power`; los pans
    salen por `am broadcast`, después de la puerta. La salida lleva
    `wakefulness: arranco Awake · tras el timeout Dozing (espera N s, timeout puesto 15000 ms) · tras WAKEUP Awake`.
  - Con `Dozing` llega el `ACTION_SCREEN_OFF` al receiver del servicio, `phoneAwake=false`, y `startPintado()`
    abre la puerta de derecho (`seedCamera` `z16,0`, los 3 workers, la cola, el prefijo): el banco mide la
    puerta real, no el receiver de banco.
  - La meta `pantalla entera en N ms` **no existía**: el motor escribía `pintadas N` en el cambio de rejilla, que
    es el instante en que la pantalla está vacía, así que el banco muestreaba `pintadas 0` en la mitad de las
    lecturas y el veredicto `pintadas p50 < 6` era la herramienta, no la moto. `TftMapSource` guarda la deuda
    (las teselas compradas, el instante, la rejilla) y escribe **una vez** por petición
    `mapa: pantalla entera en N ms · pintadas 10 de 10 · z16 tx208..211 ty133..136 · capa m`; el latido añade
    `pintadas N de M` (el estado estable, lo que el banco tiene que muestrear). La herramienta saca
    `pantalla entera p50/p90`, falla con `p90 > 1500` (pantalla nueva), con `p90 > 300` con cache en el disco, y
    con `cola max > 40`.
  - **Las sesiones del 2026-11-26 (`bank4`, `bank4b`, `bank4c` en `tmp/bench/`) cerraron la puerta:**
    `wakefulness: arranco Awake · puerta Asleep (espera 3,2 s, timeout puesto 15000 ms, pans armados dentro de
    la app) · dormido timeout 47,1 s · tras WAKEUP Awake (adb volvió en 0 s)`. La puerta se lee como `Asleep`
    (Android 15 de este Xiaomi informa el reposo así; `Dozing` sólo aparece en la transición, y `bank4b` se
    quedó esperando con `espera -1 s` porque el banco sólo aceptaba `Dozing`).
    **El USB se cae con la pantalla** (`adb.exe: device offline` toda la ventana), así que **los pans se arman
    dentro de la app** (`ACTION_PAN_ARM` con `delay_s`/`pans`/`step_s`, y el log
    `banco: pan 1 de 3 (▼▼) con la pantalla dormida`): el banco no toca el teléfono durante la ventana.
    Números de `bank4c` (cache en disco, `red` partida por la palabra de la puerta de la propia línea, no por
    el tipo de línea — el partido por `pintado:` dejaba una lectura en el lado apagado y copiaba la p50 del
    encendido): `gate encendido 34 · gate apagado 273 · conexiones 3 de 3 · cola max 50`, `calentado 301 ms` y
    `teselas 6 de 6` desde el disco, `red APAGADO min 3 | p50 199 | p90 590 | max 615 (n 273)`,
    `pantalla entera min 0 | p50 40 | p90 79 | max 3592`, `pintadas min 0 | p50 6 | p90 12`.
    Con la cache vacía (`bank4`): `calentado 3606 ms` (la primera pantalla, todo por red, meta 1500) y
    `pantalla entera p90 53`.
  - **Quedan tres fallas de la app, no de la herramienta**: la cola llegó a **50** con el móvil
    dormido — **arreglada en código el 2026-11-27**: `cappedQueue(need, cached, queue.size, QUEUE_MAX = 40)`
    encola centro primero y topa en 40, la caída escribe `mapa: cola topada en 40 · la pantalla pedía N ·
    centro primero, los bordes caen y el pan siguiente los pide`, y `QueueCapTest` (4 pruebas) fija el
    presupuesto en la JVM. Falta la tanda de banco que lo mida (`cola max < 40`).
    `frame p90 16 ms` (meta < 13), con el pintado calentando desde el disco — **arreglado en código el
    2026-11-27**: la capa de teselas se repinta una vez por clave `layerKeyOf(cámara, capa, rumbo,
    memVersion)` y la repetición es un blit (`TileLayerCacheTest`, 3 pruebas; la capa cae con la
    marcha). Falta la tanda de banco que mida `frame p90 < 13`. **Queda una falla abierta**: el lado
    **encendido** — el que usa el rider en marcha, con una sola conexión — **no baja de 318 ms p50**
    (meta 300, la tesela del centro). El `paso→frame` del banco da `0 ms` porque la guía no publica
    pasos en la mesa.
- [x] **C2 · El mapa del banco sale oscuro.** `tools/png-probe.py` de `tft_frame.png` (2026-11-23) dice
  **20,7 % de píxeles negros** en el área del mapa, 10,2 % en la columna de tejas y 11,1 % en el panel
  superior derecho, con `ruta pintada 0,63 %` y `chevrón 4,67 %`; `tft_service.png` sale 0,0 %. La meta es la
  misma que en la moto: **0 % de negro en las cinco bandas**.
  **Medido dónde está el negro** el 2026-11-26, con la rejilla 16x16 (`tmp/dark-map-crop.py`, librería sobre
  `tools/png-probe.py`, en `tmp/bench/2026-11-26-dark-crop/`): el bloque negro ocupa `x 110..410, y 560..700`
  (15,6 % del área, 66-100 % de dark por celda); la rail de la línea de ruta (`x 290..320`, de `y 140` a `y 490`)
  y la columna de tejas / panel derecho (`x 500..590`) son oscuros **por diseño**. El lienzo pintado se rellena
  con `Color.rgb(20, 27, 34)` y una tesela que falta es ese fondo, **nunca negro**, así que el PNG de `bank2` y
  `bank3` es **la pantalla del teléfono espejada**, no la vía pintada: la puerta `pintado` nunca abrió. **Cerrado
  el 2026-11-26 sobre el frame pintado de `bank4c`** (`grid-bank4c.txt` en `tmp/bench/2026-11-26-dark-crop/`):
  el área del mapa tiene **1,6 % de negros, y los 118 píxeles están todos en una columna de la rejilla
  (columna 6 = `x 290..320`, de `y 140` a `y 455`, 40 % de dark por celda)**, que es la rail de la línea de ruta,
  oscura por diseño como la columna de tejas y el panel derecho. Columna de tejas 0 %, banda de datos 0 %,
  banda superior 0 %, panel superior derecho 2,4 %, media de la pantalla `(207, 206, 202)`: el lienzo
  `Color.rgb(20, 27, 34)` rellena, y la tesela que falta es ese fondo, nunca negro. El bloque negro
  `x 110..410, y 560..700` de `bank2` **no está en el frame pintado**. La Kove sigue siendo la prueba que
  falta: lo que el banco mide es el lienzo del teléfono, no lo que se ve en la pantalla de la moto.
- [ ] **C3 · La bomba con la carretera y la guía puestas.** `tools/kove-shape.ps1 -Png … -Color FFFF00`
  sobre el cuadro pintado, con ruta de dos paradas en híbrida y en satélite con rumbo 90°, y `tools/bench.ps1
  -From <log>` para los números de la meta sobre la captura guardada.

### D. Los checks que se corren en cada commit

- [x] **D1** `\.\gradlew.bat test` en verde, y `powershell -File tools/test-jvm.ps1` para que el informe
  quede en `tmp/jvm/`. Hoy: **45 clases, 331 tests**, 0 fallos, 0 errores (`tmp/jvm/2026-11-26-test/`). El
  número subió con las clases del router OSM; `AGENTS.md` y `docs/testing.md` ya lo llevaban.
- [x] **D2** `powershell -File tools/ring-keys.ps1`: móvil **43** / TFT **38**, subconjunto, sin claves
  `routes` y sin claves de radar en la carta, `📍` **no** es clave, `guidance-stop` es hueco sólo de móvil, y
  `ajustes/*` teléfono-only. Verde el 2026-11-26, en `tmp/sweeps/2026-11-26-sweeps`.
- [x] **D3** `powershell -File tools/sweeps.ps1` y `powershell -File tools/root-sweep.ps1` (exit 1 = fuga
  en la raíz). Verde el 2026-11-26, `tmp/sweeps/2026-11-26-sweeps`; la raíz está limpia.
- [x] **D4** Los números de `AGENTS.md` y `docs/testing.md` son los de la mesa: **45 clases, 331 tests**
  (2026-11-26, `tmp/jvm/2026-11-26-test/`). La línea se actualiza en cada cierre, no se presupone. Los dos
  ficheros ya decían 45/331; **la TODO era la que iba vieja** (42/313, 42/312) y se corrige aquí.
- [ ] **D5** Pegar en el commit las líneas del log (`mando:`, `TFT:`, `línea TFT:`, `conectar:`, `wifi:`):
  la evidencia de un commit son **las líneas**, no el fichero (`tmp/` es scratch).

### E. Bloqueados y decisiones de producto

- [ ] **E1 · La voz, la vibración y el arranque de `Seguir` de la guía OSM están bloqueados por el
  keyguard, no por el código** (`isKeyguardShowing=true` el 2026-11-20, `tmp/device/2026-11-20-osm/notes.txt`):
  hacen falta los dedos del rider, y la respuesta 200 del router sigue sin medirse.
- [ ] **E2 · P4 · cache compartida:** sólo existe si las dos superficies piden la misma tesela `z/x/y` a un
  proveedor **con licencia** (OSM/MapTiler/Mapbox/HERE/ESRI); la clave de Maps no cubre `mt1.google.com/vt`.
  Decisión de producto y licencia, escrita en `docs/tft-tiles.md`.
- [ ] **E3 · P7 · un solo motor de mapa:** con proveedor licenciado es legal; con Google, mover el teléfono a
  osmdroid deja el Navigation SDK fuera de la pantalla. Decisión: el motor único no se hace mientras el SDK
  manda en la pantalla del teléfono.
- [ ] **E4 · Ver la pantalla TFT en el teléfono:** la puerta de banco es elegir una de tres (surface del
  encoder en un `SurfaceView`/`TextureView`, `VirtualDisplay` en el display del teléfono, o `TftPanel` sobre un
  canvas del teléfono). La primera conserva la fuente única de `TftFrameSource`, la segunda cambia la
  arquitectura, la tercera duplica la pintura. No hay `TftActivity` en el manifiesto, y la prueba sin moto se
  cierra con `tft_paint_debug.png`.
- [ ] **E5 · `Bici`:** aplazado por el rider (2026-11-21). La fila `Moto`/`Bici`, los umbrales y
  `costing=bicycle` **no** están; las dos familias ruedan como moto (`docs/route-card.md`).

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

- [~] **2026-11-23 · [hardware] La pill es la única puerta de la fila de chips de paradas, y la teja
  `📍` sale de la columna de tejas** en las dos superficies (la columna del móvil y la columna pintada
  de la Kove): **una superficie, una llave** (regla 2), y una llave que abría una fila colgada de la
  pill era la segunda llave de un solo estado. La barra abre la fila: el toque de dedo en la pill
  (`clickable`), el toque que enfoca el teclado (`onFocusEvent` del `BasicTextField`), `●` en la pill
  anillada del móvil y `●` en la pill `P` de la columna pintada. La puerta **abre** (es idempotente:
  el toque que trae el teclado no cierra la fila que el rider está leyendo), y la puerta que cierra es
  la `✕` del final de la fila y `● doble` de la escala de escapes. La columna de tejas queda en
  **6 planeando / 7 guiando** (`N ◎ + − 🗺 🛣` + `■`), y
  `PanelSlotTest` (la fila no es una clave `📍`), `MapCentreTest` (la columna no lleva `📍`) y
  `PanelBandTest` (6/7 tejas caben la banda de 640 px) lo fijan en JVM. La llave `P` de la pill vive en
  la columna pintada, y `tools/ring-keys.ps1` sale verde con móvil **43** y TFT **38**: la puerta de la
  carta vacía (`SearchRules`) se llevó también las tejas `＋`/`🏁` de la fila de resultados, que eran la
  segunda puerta de una ruta cargada.
  **Medir en la Kove** (no en el emulador): con la carta **vacía**, la pill pintada tiene que quedar por
  encima de la tira de datos, `▲▼` tiene que parar en la pill `P` y `●` tiene que abrir la fila; con la
  fila abierta, `✕` (última teja de la fila) cierra y `● doble` da la carta de giros de la app; con la
  carta **cargada**, la pill no se pinta, `▲▼` no para en `P`, y el camino del rider es `🛣` → `Vaciar`.
  commit: `7ecd118` `pill: la unica puerta de los chips de paradas`
  **Sustituye** la columna `N ◎ + − 🗺 📍 🛣 ■` y el recuento de tejas **7/8** de las notas de 2026-08-13 y
  2026-11-23: la columna es **6/7**, la pill `P` es la puerta de la fila **sólo con la carta vacía** (el
  espejo encendido o apagado), y las líneas de campo pegadas en esas notas no se editan.
  **Pendiente: A16.**
- [~] **2026-11-23 · [hardware] La superficie de búsqueda (pill, fila de chips, resultados) sólo existe con
  la carta vacía** — la regla del rider: *con la ruta cargada la búsqueda no aparece; aparece cuando no hay
  ruta cargada*. La regla vive en `core/SearchRules.kt` (`visible(routeSize, navRunning) = routeSize == 0 &&
  !navRunning`), y la leen las dos superficies: el móvil no compone pill, fila ni lista cuando la carta tiene
  paradas (`PhoneMapScreen`), y el panel pintado pone los tres contenedores `GONE` (`renderPill`, `renderChips`,
  `renderResults` de `TftPanelRender.kt`), con lo que la llave `P` sale del anillo de la TFT (una superficie
  oculta no deja llave). Guiando la carta está cargada por definición, así que **la búsqueda no se pinta
  guiando**: la pill `P` guiando y la ranura `MapTopBand.SLOT_SEARCH_GUIDING` se van, la pila de giros de la
  app sube a la cabecera (`KoveSize.SDK_TOP`), y las tejas `＋`/`🏁` de la fila de resultados salen con la
  superficie (la fila de un resultado, con la carta vacía, añade la parada, y `RouteOps` cierra la búsqueda).
  Tres puertas nuevas: `togglePois` **rechaza** la pill con la carta cargada y lo dice en el log (`Vaciar` es la
  puerta), `RouteOps` (`appendWp`, `insertStopInRoute`) **cierra** la superficie al caer la parada, y `● doble`
  **no** baja el peldaño de la búsqueda si la superficie no está en pantalla. `PanelSlotTest` lo fija en JVM
  (la puerta, el rechazo, el cierre y la escala de escapes con la carta cargada). El censo de llaves queda en
  móvil **43** y TFT **38**.
  **Medir en la Kove**: con la carta cargada, la pill `P` no está en el anillo y `▲▼` no para en ella; con la
  carta vacía (`Vaciar`), la pill vuelve, `▲▼` para y `●` abre la fila; el log tiene que escribir la línea de
  rechazo y la línea de cierre. commit: `78d964f` `busqueda: la superficie de pill, chips y resultados solo existe con la carta vacia`
  **Pendiente: A17.**
- [~] **2026-11-23 · [hardware] El token de la captura de pantalla es de una sola display: el espejo no
  se reconstruye al despertar el móvil** — el log del campo del 2026-11-22 (`tmp/field/2026-11-22-tft-frozen2/`,
  línea 6810) escribió `CRASH en main` con `java.lang.SecurityException: Don't re-use the resultData` en
  `PresentationEncoder.startScreenMirror` (creación de la display), llamado desde `startEspejo` por el
  `ACTION_SCREEN_ON` del receptor de pantalla. La causa: `MediaProjection.createVirtualDisplay` se llama
  **una vez por proyección**, y el paso a `pintado` (`stopEspejoPath` → `releaseProjection`) mata la
  proyección, así que el token guardado queda **gastado**. El arreglo vive en `mirror/MirrorService.kt`: la
  marca `projSpent` se pone al soltar la proyección, `startEspejo` toma la rama sin token (el pintado sigue
  con teselas y la puerta queda escrita en el log: `Iniciar mirroring` con la ventana de capturar pantalla),
  la display se crea **dentro de `runCatching`** para que el `SecurityException` no reviente el servicio, y
  el token nuevo (con `EXTRA_PROJECTION_CODE` / `EXTRA_PROJECTION_DATA`) despeja la marca. La regla está en
  docs/tft-feed.md. **Medir en la Kove**: dormir el móvil dentro del hotspot y despertarlo — el log tiene que
  escribir `modo pintado` con la línea `el token de la captura está gastado`, **ningún** `CRASH en main`, la
  TFT pintando con teselas, y al volver a `Iniciar mirroring` y aceptar la ventana, `modo espejo: display N`
  con la pantalla del móvil volcada. commit: `670d617` `espejo: el token de la captura es de una sola display y la display se crea dentro de runCatching`
  **Pendiente: A3.**
- [~] **2026-11-23 · [hardware] La línea de ruta pinta a escala y corre de abajo hacia arriba: cada marca
  en la fila de su km, y si dos se solapan no se pintan las dos** — el rider lo midió: una gasolinera a
  10 km y un radar a 11 km salían
  empujadas, y la letra del km 11 quedaba en el sitio del km 12, así que la escala dejaba de ser la
  carretera. El `lay` de `core/RouteLine.kt` ya **no empuja**: la fila es el slot
  `railH - rowH - kmAlong / total * (railH - rowH)` (`RouteLine.slotOf`),
  y la marca cuya fila está ocupada **se cae** (sigue viva en el pin del mapa y en la fila de chips). Quién
  se queda la fila es la prioridad `RouteLine.rankOf`: `🏁`, después las paradas `●` del camino, después el
  radar `📷`, después los POIs del corredor; dentro de la misma prioridad, la marca más cercana al rider coge
  la fila. **La carta de la línea no pinta resumen de POIs debajo del raíl** (el rider lo sacó el mismo
  día): la carta tiene el título, el raíl y las filas de las marcas, y ningún pie de cuenta. Lo que la
  escala se come se dice en el log de pintado (`N caída(s)`), que es donde el campo se comprueba, y en
  Ajustes `RouteLine.kindsLabel` dice los tipos tickados. `RouteLine.layLabel`, `RouteLine.counts` y
  `RouteLine.cutLabel` se van con el pie (no quedan puertas sin pantalla), y la carta de la TFT paga **una**
  fila `KoveSp.META` (el título), no dos, así que el raíl gana la sala que el pie ocupaba.
  **Y el raíl corre de abajo hacia arriba** (el rider lo
  pidió el mismo día: la línea tenía que correr hacia arriba, no al revés): el km 0 y el disco del rider en la
  fila de abajo (`y = railH - rowH`), la `🏁` en la fila de arriba (`y = 0`), y el relleno crece **desde el
  borde de abajo** (`PhoneRouteLine` pinta `h * (1 - fill)`, `LineView` de la TFT igual), así que la carretera
  que queda está **por encima** del pulgar y el disco sube con la ruta.
  `RouteLineTest` (23) fija la regla: dos gasolineras a
  200 m (la cercana coge su fila, la otra se cae), el caso del rider (⛽ 10 km + 📷 11 km: el raíl de 182 dp
  pinta el radar en su km, y la gasolinera queda fuera del raíl), la `🏁` que **abre** el raíl por arriba con
  5 ⛽ pegadas (las 5 se caen), el raíl estrecho donde cada fila comprobada está en el slot de su km y ninguna
  se solapa, y **la dirección** (`the_rail_runs_bottom_to_top`: km 0 abajo, `🏁` arriba, la mitad de la carretera
  es la mitad del raíl).
  **Medir en la Kove**: con dos marcas pegadas, el raíl pinta la de mayor prioridad en la fila de su km y la
  otra no aparece; el log `línea TFT: N fila(s) en Npx de rail · 1
  caída(s)` lo dice, y la carta **no tiene pie de cuenta** (sólo título, raíl y filas); al separar las dos
  marcas (10 km y 20 km) pintan las dos en su sitio y el log dice `0 caída(s)`. **Y la dirección**: arrancar
  la guía en el km 0 pone el disco del rider en la **fila de abajo** del raíl de la TFT, la `🏁` está en la
  **fila de arriba**, y al avanzar 2 km el disco tiene que estar **más arriba** que antes con el relleno
  cubriendo la fila del `⛽` que ha quedado por debajo. En el móvil se ve lo mismo. commit: `452e7a2` `linea: el rail corre de abajo hacia arriba` + `335e3b1` `linea: la carta deja de pintar el resumen de POIs debajo del rail`
  **Pendiente: A12** (el banco de C1 y C2 quedó cerrado el 2026-11-26).


## Pendientes y bugs que el código ya puede cerrar

- **Recálculo interno**: `RouteRecalcUiTest` fija que SDK/router interno oculta la carta de ruta y
  deja pintar la línea. Comprobación física: guiando, salirse de la ruta; la carta desaparece, la línea
  se renueva sobre la nueva carretera, y el disco no se queda en la meta vieja. **Pendiente: A23.**

- **2026-11-27 · `Calcular` en tandas cierra la carta (B1 no cerrado).** Medido en el teléfono
  (`tmp/field/2026-11-27-b1-calc-tandas/notes.txt`): la 1a tanda abre el bloque (`openRoutesBlock`),
  y la 2a cae en `la tanda de rutas ya está en curso`; con la 1a tanda, `setDestinations` del SDK
  arranca guidance, la carta se cierra por la regla de `Seguir`, y `Calcular` sale del árbol
  (`Panel de rutas off`). La regla de B1 es que la tanda abra la lista y la segunda **no** la cierre.
  La puerta que lo arregla es la de `Seguir`: la tanda de `sweepStep` no tiene que dejar al SDK
  guiando, y `variantsBusy` tiene que permitir la 2a tanda cuando la primera terminó
  (`4 rutas pedidas, 4 con ruta` a las 01:27:58, y el bloque cerrado a las 01:27:59).
  **Pendiente: B1**, y la JVM fija `RouteCardRules` / `CalcVariantsActiveTest`, no el SDK guiando.

- **2026-11-23 · [hardware] «Conectar moto» con la WiFi de la moto guardada: una sola pulsación, sin
  pantalla de elegir red.** La regla está escrita una sola vez (`WifiProbe.connectStepOf`, 6 pruebas JVM en
  `WifiConnectRuleTest`): la SSID que está en `hotspot_ssid` se **conecta** (se pide unirse a Android sin
  interacción, porque el teléfono tiene la contraseña), **no** se abre Ajustes WiFi, y la pulsación queda
  **armada** (`WifiProbe.armBikeConnect`), de forma que entrar en el hotspot arranca el mirroring sin una
  segunda pulsación; con el móvil encendido, el aterrizaje lanza la ventana de capturar
  (`WifiProbe.joinLanded` → `onJoinLanded`), que es la única barrera del rider. El arm vence a los 25 s y la
  línea lo dice. **Medir en la Kove** (la JVM no prueba Android uniendo redes): con el teléfono fuera del
  hotspot y la red guardada, una pulsación en la raíz tiene que unir el teléfono y arrancar el mirroring; en
  el log se lee `conectar: conexión armada a CQKY_…`, `wifi: Sugerencia de unirse a CQKY_… enviada sin
  preguntar`, `wifi: Entraste en el hotspot CQKY_…: el móvil pide aceptar el espejo`; y la prueba de la
  primera vez (red **olvidada** en Ajustes WiFi) tiene que decir `Sigues fuera de CQKY_…` y dejar la puerta
  de Ajustes WiFi. Comprobar también que Android **no** mantiene la red de la moto si el teléfono se queda
  en una red con internet (la línea `Conectado a X · la red de la moto está guardada` lo dice).
  commit: `b2550b8` + `0f3f493` `wifi: la app selecciona la WiFi de la moto guardada y conecta, sin abrir
  Ajustes WiFi` (`WifiProbe.connectStepOf` con la red visible, `selectGateOf` y `selectSavedBike`: la app
  elige la **guardada** y sólo si la ve; `addNetworkSuggestions` sin preguntar + `disconnect()`, que es la
  puerta que Android da; la fila `Conectar` de la lista usa la misma puerta; 3 pruebas nuevas
  `WifiConnectRuleTest`, 312 verdes).
  commit: `12b00cd` `wifi: la linea de la sugerencia dice donde se acepta permitir que la app sugiera redes`.
  commit: `45cf335` `wifi: la lista vacia de El sistema no deja escanear no es la moto fuera de rango` (la
  regresión: `savedVisible` sobre una lista vacía escribía `no está al alcance` con la moto encendida, y el móvil
  nunca entraba; `ScanState` SEEN / NOT_SEEN / UNKNOWN y `scanStateOf` en core, 10 pruebas, 313 verdes).
  **Pendiente: A1.**

2026-11-21 · [hardware] La línea de progreso de la ruta, en la pantalla de la Kove

La línea se pinta en el teléfono y en el pintado de la TFT, y la JVM fija la regla (36 pruebas, 280 verdes,
39 clases), pero la carta cuelga de la izquierda de la pantalla de 600x1024 a 320 dpi, **debajo** de la banda
supery de guiado, con el raíl todo lo alto que permite la sala, y el encuadre lo manda la cámara del SDK:
hay que medirlo en la Kove con la moto encendida. No queda strip horizontal en la app ni en la TFT.

El diagnóstico del teléfono (2026-11-21, sesión `tmp/field/2026-11-21-line-diag`, móvil Xiaomi, 1080x2400,
density 3, **sin bici**, con el teléfono encendido y la carta con una sola parada): la línea no se pintaba, y el
log lo dijo — `línea de ruta: 0 marca(s), banda arriba 290px, carta arriba 1832px, sala 532dp, raíl 182dp ->
no pintada`. La sala y el raíl estaban bien; lo que faltaba era la **carretera**: la poligonal de paradas necesita
2 paradas, y el `totalKm` de la recta era 0. La regla ahora es la pareja `RouteLine.progress`: el road km del SDK
(`totalMeters` / `remainingMeters`) manda en la guía, y la **carta de una sola parada** pinta la `🏁` al final del
raíl con el relleno del SDK. Cuatro síntomas del rider (2026-11-21, sesión `tmp/field/2026-11-21-line-check`,
teléfono, sin bici, ruta a Traspinedo) cerraron con la regla, y **todos se miden en la Kove**:

- **Solaparse con la carta de instrucciones**: la carta de giros la repinta el SDK (`step_cue_header_primary_card`
  en su layout, `StylingOptions` no tiene campo para la carta), así que la app la **mide** y la mete en la banda de
  arriba (`MapTopBand.SLOT_SDK`); su propia carta de giros, la carta de radar y la línea se pintan debajo del borde
  medido, y con la guía parada la ranura se vacía. Comprobar: la carta de la app y la del SDK no se tocan, y el log
  escribe `la carta de giros del SDK ocupa Npx de arriba: la línea y la carta de la app se pintan debajo`.
- **Anchura**: la carta medía 120 dp con el nombre de los POI, y la cámara paga su borde, así que el mapa quedaba
  estrecho; la letra no entraba en 96 dp. La etiqueta pasa a `RouteLine.tag` = **glifo + lo que falta**, sin nombre
  y sin límite (el nombre vive en el pin y en la fila de chips, el límite en la carta de radar), y el token `KoveSize.LINE_W`
  baja a **104 dp** (27 de raíl + 24 de padding + 53 de `📷 950 m` a 12 sp). Comprobar: `Ver ruta` centra la ruta a
  la derecha de la línea (centro 648 px de 1080), y entre la línea y la columna de tejas quedan >150 dp de carretera.
- **Nada de gas y radares en la ruta a Traspinedo**: la carretera es la del SDK (`RouteRoad.of`), el corredor de
  `RoadPois` y el censo de `RadarStore` pagan sus círculos sobre la poligonal que publican las sondas de `Calcular`
  y la ruta guiada, y `MapPreviewActivity` escucha `KoveState.routeEnvelope` y refresca. Con **una sola parada** la
  recta de paradas es un punto: antes no caía ningún círculo y la línea pintaba `0 marca(s)`. Comprobar: `Calcular`
  → `carretera del SDK: N punto(s)`, y la línea pinta `⛽` y `📷` con la carretera por delante (`⛽ 11,1 km`, `950 m` el radar), con `⛽` y `📷`
  tickados en Ajustes; tickar `Café` con el teléfono dormido añade la fila sin clave nueva.
- **El disco del rider en la meta en el km 0**: el `Tbt` es viejo cuando la guía está parada (`totalMeters 35600`,
  `remainingMeters 0` de la guía anterior → `kmNow = 35,6`, raíl lleno). El road km del SDK **sólo manda con la guía
  puesta** (`guiding = KoveState.navRunning`), y en planificación manda la carretera. Comprobar: arrancar la guía en
  el km 0 pinta el disco al principio del raíl, y el título de la carta dice `0,0 km de 35,6`.

El hueco de la línea es **medido**: el fondo de la columna de guía (`MapTopBand`, incl. la carta SDK y radar)
y el borde de arriba de la carta de ruta (`MapBottomBand`) menos el hueco; el raíl toma **toda** la sala, y
el teléfono la cuelga debajo de la banda. El suelo es el token propio de la línea, `KoveScroll.LINE`
(2 filas = 52 dp), **no** el suelo de páginas `KoveScroll.MIN` (120 dp): en la sala que la guía deja en el
teléfono (fondo de la columna 1224 px, carta 1500 px, density 3 → 76 dp) el suelo de las páginas no pintaba
la línea **nunca**, y ese era el síntoma que el rider reportó. La primera comprobación es del teléfono, sin
bici: con la guía en marcha, la carta de la guía y la carta de ruta en su sitio, la línea **tiene que aparecer**
en la izquierda y el log tiene que escribir `la línea de ruta ocupa Npx de la izquierda`. Con **una sola parada**
en la guía, la línea pinta la `🏁` al final y el relleno del SDK; con **dos paradas** pinta las filas, y con una
parada en planificación no pinta nada (`0 marca(s) -> no pintada`, la banda no se publica).

La prueba: `Calcular` con dos paradas, `🛣` abierto, `Ver ruta` — la línea amarilla **no** pasa por detrás de
la carta de la izquierda, y el log escribe `la línea de ruta ocupa Npx de la izquierda: la ruta se encuadra a
su derecha` (la ranura `line` de `MapLeftBand` es el borde derecho publicado por la carta). La carta debe
cuelgar **debajo** de la columna de instrucciones y tan larga como la sala; no hay strip horizontal. Guiando
con el teléfono dormido: el raíl se rellena, el disco del rider va en el ratio, y las filas `⛽ 11,1 km` /
`📷 950 m` se leen a la distancia, sin pisar los discos. Tickar `Café` en Ajustes con el teléfono dormido mete la fila en
la carta de la TFT en el segundo, y `tools/ring-keys.ps1` sigue verde.

Los números que se comparan con la sesión anterior: `pantalla 80 %`, `p50`/`p90` de `calentado`, `ultima red`
y `frame` (`tools/tft-bank.ps1`), y `bytes=` KB/s entregados (`tools/fps.ps1`, meta p50 ≥ 60). La línea de
diagnóstico del pintado es `línea TFT: N fila(s) en Npx de rail · ⛽ Gasolinera 📷 Radar`.
**Pendiente: A8, A10, A12, A25, A26.**


2026-11-19 · [hardware] Ver la pantalla TFT en el teléfono, sin moto

La app no entra en un modo de pantalla TFT en el teléfono. No hay `TftActivity` en el manifiesto, el panel
se pinta offscreen, y el log de la sesión lo firma: `15600 frames descartados: la TFT no tiene abierto el
puerto de vídeo`, `video=false`, `bytes=0`, `display=-1`, `sin ventana`, `el móvil se ha ido del hotspot:
está en MOVISTAR_7E60 (la moto es MOVISTAR_PLUS_7E60)`. El banco de escritorio es una fuente, no una pantalla.

La puerta física es `Iniciar mirroring` desde la app, con el **BLE MAC `CQKY_…`** y el **SSID de la moto**,
en el hotspot de la moto. La puerta de banco es elegir una de tres: mostrar el surface del encoder en un
`SurfaceView`/`TextureView` del teléfono, montar el `VirtualDisplay` en el display del teléfono, o pintar el
`TftPanel` sobre un canvas del teléfono. La primera conserva la fuente única de `TftFrameSource`; la segunda
cambia la arquitectura; la tercera duplica la pintura. La prueba sin moto se cierra con el PNG
`tft_paint_debug.png` (616 volcados en la sesión), no con la pantalla del teléfono.
**Pendiente: E4 y A27.**

2026-08-13 · [hardware] P0 TFT: la TFT mostraba solo el mapa, sin tejas, sin caja de búsqueda, sin paneles
`TftPanelOverlay.renderAll` ponía la ventana entera `GONE` con `UI en TFT` apagado. La regla queda escrita: `UI en TFT` apaga las tarjetas del móvil que se espejan (píldora, chips rápidos, resultados, tarjeta de ruta, tarjeta de radar, barra de guía), **no** la columna de tejas `N ◎ + − 🗺 📍 🛣 ■` ni los paneles del slot de arriba. `🗺` es la puerta del propio chip `UI en TFT`, así que con la columna apagada el interruptor no tiene vuelta y el manillar se queda sin ninguna puerta. La columna se pinta siempre (`renderTiles` fuerza `tilesBox` visible), `renderAll` mantiene la ventana `VISIBLE`, y `PanelRing.visibleInOverlay` mira los **ancestros**: una fila de una tarjeta `GONE` no está en la TFT, así que sus tejas no entran en el anillo (`●` no puede pulsar lo que el rider no ve). `RemoteUiFocus.activeOwner` deja de pedir `UI en TFT` para que la TFT mande, y `TftRemoteUi.renderRemoteUi` pinta la ventana.

Y el factor de escala, la otra mitad del mismo síntoma: con 0.5 una letra de tarjeta es 15 px = 1,2 mm y una teja 44 px = 3,5 mm, la mitad del tamaño físico que el mismo control tiene en el móvil (2,4 mm, 7 mm), y por debajo de 1,5 mm el reading del manillar no lee. 0.7: letra de tarjeta 21 px = 1,67 mm, teja 61 px = 4,8 mm, y las 8 tejas de guiando siguen cabiendo (8·61 + 7·11 = 565 px, de y 152 a 717, encima de la tira de datos que empieza en 768; a 0.75 la teja es 66 px y `■` cae bajo la tira, fuera de la pantalla, y el anillo la rechaza). El log lo comprueba: `columna de tejas: N tejas de y 152 a ... · la última teja queda X px por encima`, y el log del espejo dice `espejo de UI apagado · los tiles siguen en la TFT`.

Prueba de campo: `▲▼` sobre las tejas de guiando (la última debe quedar por encima de la tira de datos), palabras legibles al sol en la tarjeta de ruta y en la píldora, y con `UI en TFT` **apagado** `▲▼` recorre `◎ + − 🗺 🛣` (más `■` guiando): **`📍` sale de la columna con el espejo apagado**, porque las tejas que abren tarjetas espejadas no se dibujan — una puerta sin nada detrás es el botón muerto de P2, y el anillo debe rechazarla. `🗺` sigue siendo la puerta del chip `UI en TFT`. Con `UI en TFT` **encendido**, la píldora, los chips, los resultados, la tarjeta de ruta, la tarjeta de radar y la barra vuelven, `📍` vuelve a la columna, y `▲▼` entra en sus filas.
**Pendiente: A15 y A16** (la columna es **6/7** y `📍` sólo existe con la carta vacía).

2026-11-17 · [hardware] P0 lag: la TFT copia el mapa del móvil con retardo, y el log no medía el retardo
El log de la sesión de las 22:41 (hotspot CQKY, escala 0.7) dice que la **maquinaria de frames va bien**: ventana a 28,6–30,4 fps constantes, 120–240 KB/s, `vídeo=true` del minuto 22:41:42 a 22:43:44. Los contadores `frames=`/`bytes=` no explican el retardo, porque dicen cuántos frames salen, no **cuándo** llega un frame después de que el móvil mueva la cámara. Así que la app ahora lo mide en los dos números que le pertenecen al móvil: `publicación→red` (ms desde publicar una cámara en el mapa del móvil al primer frame escrito después de ella, o sea render + encode + primera escritura) y `escritura TCP` (ms que la escritura está bloqueada, con cuántas pasan de 30 ms). La línea `svc:` de cada 5 s los lleva. Prueba: mover el mapa en el móvil, mirar el log y ver los ms; si la escritura aparece bloqueada, el cuello está en la red/TFT y el encode se atraganta (el `Broken pipe` del log muere bajo esas escrituras).

Las dos palancas que el mismo log sugiere, y que se cambian: `KEY_I_FRAME_INTERVAL` era **1** → el stream era sólo keyframes, 5.0 KB por frame medidos (18,5 MB en 3671 frames), y el decodificador de la TFT reconstruye la imagen 30 veces por segundo. Con P-frames (intervalo 5) la misma imagen cuesta ~2 KB, y el ticker sigue pidiendo un sync frame cada segundo, así que la cabeza de la moto se engancha en 1 s. El bitrate baja a 2·w·h. Y Nagle apagado (`TCP_NODELAY`), con 256 KB de send buffer: el socket de vídeo escribe **un write por frame** (~5 KB), y Nagle guardaría la cola de cada frame hasta el ACK de la TFT, así que cada frame pagaría una vuelta por el AP de la moto — eso es lo que el rider llama "copia tarde". El buffer grande absorbe una ristra de keyframes sin bloquear la bomba.

El log también muestra una palanca de la propiedad de la cámara: **7 ciclos `el móvil duerme` → `el móvil adopta`** en 2 minutos (el timeout de pantalla en el bolsillo). `onPhoneResume` animaba la cámara, y la animación publica su cámara a 10 Hz, así que la TFT copiaba cada paso del vuelo de 1 segundo: el mapa se movía solo y llegaba tarde. Al despertar la cámara se **pone** (`moveCamera`), no se vuela: despertar es un cambio de estado, no un espectáculo. La adopción utilizable y el re-armado del seguidor quedan igual.

Dos ruidos del log que eran falsos positivos: `el socket TFT no se pudo ligar a la red del hotspot: Socket is connected` (3 veces) — `Network#bindSocket` rechaza un socket ya conectado, y un socket aceptado está conectado: la ruta la decide la interfaz donde escucha el listen socket, que ya está ligada a la IP del hotspot. Se quita el bind de los aceptados y la línea sale del log. Y las 7 líneas `Unable to resolve host places.googleapis.com` con `0 más cercanos`: dentro de la red de la moto no hay internet, y el rider leyó la píldora como rota. La primera vez que pasa, el log dice que buscar necesita datos del teléfono, y que la red de la moto sólo mueve el mapa.

Prueba de campo (necesaria, el retardo no se ve en el emulador): con `svc: … publicación→red X ms · escritura TCP Y ms` en el log, mover el mapa con `▲▼◀▶` en el manillar y mirar cuánto tarda la TFT en copiar; después **cerrar el teléfono** (pantalla off, en el bolsillo) y seguir moviendo el mapa con el manillar: la línea `la cámara la manda la TFT` debe mantenerse y la TFT debe seguir su propia cámara, sin `duerme/adopta` cada pocos segundos. El log de 22:43:44–22:44:06 muestra la moto apagándose (`Broken pipe`, `BLE GATT status=8`, `el móvil se ha ido del hotspot`), así que esa parte de la sesión no es prueba de nada.
**Pendiente: A6.**

2026-11-17 · [hardware] P0 pantalla negra: con la pantalla del móvil apagada la TFT se ve negro, y el enlace sigue vivo
El rider lo describe y el log lo firma: **`vídeo=true` y `frames` congelado** (23:25:25–23:25:35: `frames=1556` tres líneas seguidas, `publicación→red sin publicación`, `escritura TCP sin escrituras`). El enlace TCP con la TFT está vivo, la ventana del panel está visible en display 12, y la superficie del encoder no recibe nada, así que la pantalla de la moto se queda en el último frame (negro).

La causa medida es el **estado de la display**: Android pone OFF cualquier display (también la virtual) cuando el dispositivo entra en idle, y la bombilla del encoder sólo produce bytes cuando la display pinta. Las banderas públicas con las que se creaba la display (`PRESENTATION | OWN_CONTENT_ONLY | PUBLIC`) no contienen la que mantiene una virtual encendida cuando el móvil está idle, `SHOULD_DEFAULT_TO_ON_WHEN_IDLE` (`1 << 6`, Android 13, no está en la stub pública del SDK). Se añade su valor y se deja la lectura refleja como comprobación, y el arranque lo registra. Ahora `svc` lleva `pantalla TFT ON (pinta) / OFF (el móvil la durmió)` cada 5 s: **OFF con `vídeo=true` es la pantalla negra explicada**, y deja de ser una hipotesis.

Dos textos que el log obliga a corregir: `onPhonePause` decía «el mapa deja de publicar frames (la actividad está pausada)», y es falso: el mapa de la TFT es la ventana del servicio ([TftWindow]), que el servicio mantiene `resumed`, no la actividad pausada. Y `Navigator must be initialized` al despertar no era un fallo de adopción: es el `followMyLocation` de la SDK sin navigator. El encuadre se pone aparte del seguidor, y la línea nombra al seguidor.

La build con la bandera se probó a las 08:25 y **la bandera no sostiene la display**: el log dice `pantalla TFT ON (pinta)` los 2 s siguientes a dormir el móvil, `frames` sube 771→853, y en la siguiente línea `frames` queda congelado con `pantalla TFT OFF`. HyperOS duerme la display virtual en cuanto el teléfono entra en reposo, y la bombilla del encoder sólo produce bytes cuando la display pinta, así que la TFT se queda con el último frame que recibió y el enlace sigue vivo.

**La pantalla del móvil es la palanca, y es la que la app puede gobernar.** La display virtual sigue el estado de la pantalla del teléfono, así que mientras el espejo está encendido la ventana del mapa lleva `FLAG_KEEP_SCREEN_ON`: `applyKeepScreenOn(mirroring)` en `MapPreviewActivity`, re-ponida en `onResume` (la pone el window, no el proceso) y retirada cuando el espejo se apaga. La pantalla del teléfono queda encendida mientras la TFT espeja, que es lo que el rider pide del bolsillo: el manillar manda, el mapa pinta, y el log debe leer `pantalla TFT ON` sostenido con `frames` subiendo.

Queda fuera de la app, y es la pregunta del log: **la pantalla del móvil se apaga con la tecla de potencia**. La app puede mantenerla encendida, y el rider la apaga; `dumpsys input` marca el QXS-001 como `IsWaking: false`, así que sus teclas no lo despiertan y sólo `KEY_POWER` (mantener ◀/▶) lo enciende. Si en campo el log dice `pantalla TFT ON` y `frames` sube con la pantalla del teléfono encendida, el mapa de la TFT está vivo; si el rider apaga la pantalla, la TFT se negro y el mando llega (`mando: … capturada=sí`, `manillar: paneo este`) sin imagen, que es el caso que el rider describe. En el bolsillo con pantalla encendida: el consumo del teléfono es el precio, y se mide en la ruta real.

Prueba en la moto (obligatoria, es la que el rider pide): entrar en el hotspot, dejar que la TFT pinte el mapa, apagar la pantalla del móvil y meterlo en el bolsillo. En el log: `pantalla TFT ON` debe sostenerse, `frames` debe seguir subiendo, y `▲▼◀▶` deben mover el mapa de la TFT. Los mandos llegan con la pantalla apagada por la media sesión (medido: `mando: sesión: código 87 … capturada=sí`, `manillar: paneo este (the step of the live camera of la TFT)`, `map: paneo del panel …`), y el `dumpsys input` del teléfono marca el QXS-001 como `IsWaking: false`, así que sus teclas no despiertan el teléfono y sólo `KEY_POWER` (mantener ◀/▶) lo enciende.
**Pendiente: A5.**

2026-11-18 · [hardware] P0 arquitectura: la display virtual no es la fuente del cuadro, y la app tiene que pintarlo (`GlFrameWriter` + `TftFrameSource`)
El rider tiene razón: **MudNav mantiene el mapa en la pantalla de la moto con el teléfono dormido**, y eso no se puede hacer pidiéndole el cuadro a la pantalla. El banco lo midió tres veces, y las tres contestan lo mismo:

- `screencap -d <sf-id>` de la display `KoveNavTft`: con la pantalla del teléfono encendida, el mapa y las tejas están pintando; **12 s después de `KEYCODE_POWER`, la misma display es 100 % de píxeles negros** en las 5 bandas, y el log sigue diciendo `pantalla TFT ON (pinta)` con `frames` congelado. La display virtual la compone el sistema, y sólo la compone con la pantalla del teléfono encendida. Un servicio no puede obligarla.
- `lockCanvas` sobre la superficie que `MediaCodec.createInputSurface()` da: **`null`**. La superficie es del compositor, y la app no puede escribir un frame en ella.
- `ImageReader` + `lockCanvas`: la app pinta y postea, y `acquireNextImage` no entrega imagen en 2 s. La superficie de software no es el camino.

La salida es la de los apps que sí hacen esto: **la app dibuja el frame y se lo da al encoder**. `GlFrameWriter` abre EGL/GLES2 sobre la superficie del encoder y sube el `Bitmap` que la app compone; `TftFrameSource` compone ese `Bitmap` (mapa + tejas + paneles + anillo + banda de datos) con el árbol de vistas de `TftPanelOverlay`. Medido en el banco, sin la moto: la config tiene que ser **opaca y `EGLExt.EGL_RECORDABLE_ANDROID`** (con `ALPHA_SIZE 8` `eglCreateWindowSurface` rechaza la superficie del encoder), y la superficie se crea **sin** los atributos `WIDTH`/`HEIGHT` (con ellos también rechaza). Con eso: `frames GL 12` pintados por la app, `frames=24` en el encoder, `último pintado 6 ms`, y el teléfono en `mWakefulness=Dozing` — **la app pintó con el teléfono dormido**. El cuadro pintado se volcó a PNG y `tools/png-probe.py` midió el contenido: columna de tejas `(44,51,57)`, panel superior derecho `(114,119,123)`, banda de la moto `(28,35,41)`, media de la pantalla `(54,60,66)`; la display negra media `(0,0,0)` en las cinco bandas.

La **imagen del mapa** es lo que el área del mapa no puede sacar de los datos de la app, y la fuente es la **Google Static Maps API** (`TftMapSource`): la imagen de 600x1024 en la posición, el zoom y la capa que `CameraMirror.panelCam` manda, con caché en los archivos del app. Medido en el banco, con el teléfono en WiFi de sobremesa: la petición de `15_331091_-30333_roadmap` trajo la imagen **600x1024**, `última red 891 ms`, `sin fallos`, y el `Bitmap` volcado y medido con `tools/png-probe.py` es el mapa de Google con las tejas y los paneles encima (media de la pantalla `(233,231,230)`, mapa `(237,232,231)`, tejas `(235,230,227)`, banda de la moto `(229,231,231)`). Las dos palancas que la API obligó a escribir: el `size` máximo de la petición es 640x640, así que el cuadro de la moto se pide `size=300x512&scale=2` (pedir `600x1024` es un 400, no una imagen), y la petición es red, así que **no va en el hilo principal** (el banco midió `NetworkOnMainThreadException` en el receiver): en el servicio la bomba de frames es un hilo, y el banco tiene que ser un hilo. El hotspot de la moto no tiene internet, el proceso del servicio **no está atado** al hotspot, y la imagen sale por los datos del teléfono. La caché va cuantizada por zoom (a zoom 16 el paso es ~0,6 km): un paneo dentro de la misma manzana repite la imagen del disco, y un paneo real pide una vez.

Prueba en la moto (obligatoria, el cuadro pintado no se ve en el banco sin la moto): con el teléfono en el bolsillo y la pantalla apagada, la TFT debe pintar las tejas, el anillo, los paneles y el mapa que la app compuso, y `▲▼◀▶` deben moverlo. El log: `encoder alimentado por la app, sin display` en el arranque, y `frames GL` subiendo con `mWakefulness=Dozing`.
**Pendiente: A4.**

2026-11-18 · [hardware] P0 montaje: la bomba de frames vive en `MirrorService`, y el panel es un árbol de vistas sin ventana (`TftPaintPanel` + la bomba a 10 Hz)

La fuente pintada ya estaba, pero el servicio seguía pidiéndole el cuadro a la display. Ahora `startMirror` crea el encoder con `startAppPaint()`, crea `TftPaintPanel` (el árbol de `TftPanelOverlay` + `RemoteUiScreen(OWNER_TFT)` + la cámara), y lanza la bomba: `paintLoop` compone y pinta cada 100 ms (10 fps) en el **hilo principal**, porque el árbol de vistas se toca en un solo hilo (los renders del panel publican en el principal) y la red de la imagen vive en el hilo de `TftMapSource`. Se eligió 10 fps, no 30: el field log midió 120–240 KB/s a 30 fps, y el auto-repeat del manillar es ~6 pulsos/s, así que un cuadro cada 100 ms contesta cada pulso a un tercio del coste.

La cámara sin NavView es `TftPaintPanel`: `applyMirror` adopta la del móvil, `followTo` pinta el seguimiento heading-up, `zoomIn/Out`, `panBy` (`MapCentre.panTarget`), `centerOnUser`, `northUp` y `frameNow` (los bounds de `MapCentre.frameOf` y el zoom `log2(360/span)` que los mete en la pantalla, porque el `overview()` de la SDK necesita navigator y actividad vivos). Todo se publica por `CameraMirror.publishPanel`, así que la regla de quién manda la cámara sigue escrita una sola vez. `TftPanelControl` es la interfaz compartida por la ventana y el pintado, y `KoveRuntime.panel` es de ese tipo, así que `HandlebarKeyManager`, `TftUiOps` y `MapPreviewActivity` no cambiaron: `▲▼◀▶●` mueven la cámara en los dos modos.

La imagen en caché se partió en dos: `request()` (el hilo de `TftMapSource`, la red) y `paintImage()` (el compositor, memoria sola). La imagen se pinta **desplazada**, no centrada: la caché está cuantizada (~0,6 km a zoom 16, media pantalla), así que `offsetPx` da el píxel Mercator de la cámara dentro de la imagen y la imagen se dibuja para que **la cámara** caiga en el centro; el paneo desliza la carretera bajo el rider mientras llega la siguiente imagen.

El GPS del modo pintado lo pide el servicio (`startGpsFeed`, 1 s, `Priority.PRIORITY_HIGH_ACCURACY`) porque el listener de la actividad está pausado con la actividad en el bolsillo; por eso el manifest añade `ACCESS_BACKGROUND_LOCATION` (API 29+: un feed de posición en segundo plano necesita el permiso, y el servicio ya es `foregroundServiceType=location`).

Medidas pendientes (el teléfono no estaba conectado esta sesión): en el banco, con `mWakefulness=Dozing`, `frames` debe subir y `pintado:` debe decir la imagen cacheada; en la moto, la pantalla con las tejas y el mapa, y `▲▼◀▶` moviéndolo. Ninguna de las dos sustituye la Kove real.
**Pendiente: A4** (la puerta apagada del banco quedó cerrada el 2026-11-26).
2026-11-18 · [hardware] Banco en verde: la app pinta con el teléfono dormido, y el cuadro pintado se mide

Medido en el teléfono, sin la moto, con `mWakefulness=Dozing` después de `KEYCODE_POWER`: `frames GL` subiendo `299 → 342 → 429 → 516 → 603 → 690 → 733`, `frames` del encoder `598 → 683 → 1205 → 1466`, `último pintado 5–6 ms`, `gl ok`, `mapa 600x1024`, `imagen cacheada … · última red 0 ms · sin fallos`, `la cámara la manda la TFT`. El log dice `frame pintado volcado (debug) en tft_paint_debug.png · frames=602 · pantalla del móvil APAGADA`, y `tools/png-probe.py` midió ese PNG con la pantalla negra: banda superior `(242,240,229)`, columna de tejas `(240,239,230)`, área del mapa `(237,238,234)`, banda de la moto `(238,235,227)`, panel superior derecho `(239,240,238)`, media de la pantalla `(239,238,231)` — **0 % de píxeles negros en las cinco bandas**, con la pantalla del teléfono apagada y sin display ni compositor en la cadena.

El feed de GPS del servicio quedó confirmado por la posición, no por la línea del log: la clave de la caché pasó de `16_683251_-77767` a `16_683252_-77768` (lat 41,678, lng -4,748: la posición real del rider, no la cámara de banco de Madrid), así que el feed de 1 s llegó con el móvil dormido, `ACCESS_BACKGROUND_LOCATION` fue aceptado, y la imagen se pidió y cacheó desde el hilo de `TftMapSource`. La bomba pinta ~8,6 fps reales en el banco, y `600 frames descartados: la TFT no tiene abierto el puerto de vídeo` es lo que se paga sin la moto.

Prueba en la Kove real (obligatoria, el banco no la sustituye): con el teléfono en el bolsillo y la pantalla apagada, la TFT debe pintar tejas, anillo, paneles y mapa, y `▲▼◀▶` deben moverlo. El log debe decir `encoder alimentado por la app, sin display` en el arranque y `frames GL` subiendo con la moto conectada.
**Pendiente: A4 y A25.**

2026-11-18 · [hardware] El mapa negro de la TFT: dos causas medidas, y la prueba en la moto

El rider contó que la TFT pinta tejas, paneles y anillo (la bomba de frames de la app llega), pero el **mapa sale negro**. El log de campo dijo las dos causas:

1. **Satélite prohibido en la UE**: `Static Maps 403 · dice: satellite and hybrid map types are not available for your account and region (developers.google.com/maps/comms/eea/maps-static)`. La capa del rider es satélite, y la Static Maps no la sirve en la UE. `legalType` normaliza satélite/híbrido a `roadmap` (el satélite sí se pinta en el móvil con el Maps SDK), y el log lo dice una vez.
2. **El hotspot de la moto no tiene internet**: `la imagen del mapa no se pudo pedir: el móvil no tiene internet en la red de la moto` — DNS `Unable to resolve host maps.googleapis.com` dentro de `CQKY_82a8c83a3`, aunque el teléfono tenga datos. La petición queda **atada a la red de datos del teléfono** con `Network#bindSocket` **antes** de conectar: `getaddrinfo` usa el netId de ese socket, TLS corre con SNI sobre el socket atado, y el HTTP se escribe a mano (`Network#openConnection` da el socket crudo, sin TLS). El TCP de la TFT se queda en la WiFi de la moto.

Medido en el banco con el teléfono en WiFi de escritorio: `los datos del teléfono están disponibles: la imagen del mapa sale por ahí y el TCP de la TFT se queda en la WiFi de la moto`, `imagen pintada: clave 16_683252_-77767_roadmap centro 41.7023 -4.7465 zoom 16 · desplazamiento dx=0 dy=0`, `salida por datos del teléfono · sin fallos`, y `tools/png-probe.py` sobre el cuadro pintado: mapa `(237,238,234)`, tejas `(240,239,230)`, banda moto `(238,235,227)`, panel `(239,240,237)`, media `(238,237,231)` — **0 % negro en las cinco bandas**.

Prueba en la Kove real (obligatoria, el banco no la sustituye): con el teléfono en el bolsillo y la moto en su hotspot sin internet, la TFT debe pintar el mapa de carreteras, tejas, anillo y paneles; `▲▼◀▶` deben moverlo, y el log debe decir `salida por datos del teléfono` con `imagen pintada: clave … roadmap`. La capa satélite queda sólo en el móvil.
**Pendiente: A4 y A9.**

2026-11-19 · [hardware] Banco en verde: la TFT pinta con la pantalla del móvil apagada, y el mapa
ya es caché de teselas

La bomba de frames vive en `MirrorService.paintLoop` (10 fps), la fuente es `TftFrameSource` (mapa +
capa de panel), y el cuadro se vuelca a PNG en el directorio externo de la app. El banco midió: `frames
GL` subiendo con `pantalla del móvil APAGADA`, `frame 2–13 ms`, `subida GL 1–3 ms`, `swap 1–4 ms`, y
`tools/png-probe.py` sobre `tft_service.png` (600x1024): **`pixeles negros 0.0 %` en las cinco bandas**,
media del área del mapa `(237, 237, 232)`. El panel es capa cacheada (`panelDirty`): `renderAll +
measure + layout + draw` sólo cuando el árbol invalidó, y el frame se compone cuando la cámara, el
panel, las teselas que llegaron o el estado de la ruta cambiaron.

La imagen del mapa **no** es una imagen por cámara: `TftMapSource` cachea teselas `z/x/y/lyrs` en
memoria y en disco, pide primero las más cercanas al centro, reutiliza la conexión TLS entre teselas,
va atada a los datos del teléfono, exige `User-Agent` (sin él el servidor contestó 403), lee las
respuestas `chunked` enteras y pide `scale=2` (teselas de 512 px). El pan no salta: la carretera se
desliza bajo el rider.

commit: `mapa: el mapa de la TFT es caché de teselas que se desplaza con el mando, en vez de una imagen
por cámara` · `espejo: el panel es capa cacheada, el frame se pinta solo cuando algo cambió, y el paso
del mando se cronometra` · `espejo: el frame que pinta el servicio se vuelca al directorio externo de la
app, y el probador de píxeles lee PNG de paleta` · `banco: la puerta de pan simulado mide el paso→frame
del mando, sin manillar`

**Prueba en la Kove real (obligatoria, el banco no la sustituye):** con el teléfono en el bolsillo y la
pantalla apagada, la TFT debe pintar las teselas, el anillo, los paneles y la carretera; `▲▼◀▶` deben
mover el mapa sin saltos, y el log debe decir `pintadas N` teselas con `frame X ms`.
**Pendiente: A4 y A25.**

2026-11-19 · [hardware] Capas de la TFT: la mesa es `MapLayers` (`y` híbrida, `s` foto, `p` relieve,
`m` carreteras), la chip `Híbrida` existe, y la foto paga 3 bits por píxel

El servidor de teselas **sí** responde satélite e híbrida desde Europa (medido en el banco): `lyrs=m`
carreteras PNG, `lyrs=s` foto JPEG, `lyrs=y` foto con etiquetas de carreteras JPEG, `lyrs=p` relieve
JPEG, `lyrs=t` etiquetas de relieve. `lyrs=h` **no** es híbrida: el servidor lo responde con la capa de
carreteras, y por eso la TFT pintaba carretera cuando el rider pedía híbrida. La negativa de la UE
(`Static Maps 403 · satellite and hybrid map types are not available for your account and region`) es de
la **Static Maps API**, que era la fuente vieja; la mesa de teselas no la sufre. La mesa queda como una
tabla sola (`MapLayers`) y `MapLayersTest` la clava en la JVM: si híbrida vuelve a `h`, el test lo
prohíbe.

La chip `Híbrida` (`RemoteUiKeys.CHIP_HYBRID`) se dibuja en la carta de capas del móvil y de la TFT, y
el anillo la selecciona por su clave. La benchmark del banco lanza la híbrida y la foto por action
propio, y el codificador paga `3·w·h` bits con capa de foto (`bitFactor`), `2·w·h` con carretera: la
mesa clavada en 2 hacía la foto por cuadrados (medido: frame de 136 KB, 3200 Kbps). El codificador no
se reinicia al cambiar de capa a mitad de ruta, así que el factor queda del arranque.

commit: `mapa: la capa híbrida de la TFT es lyrs=y, que sí trae las etiquetas de carreteras sobre la
foto, y la foto es lyrs=s` · `mapa: la pantalla de la moto tiene la chip Híbrida, que es la foto con las
etiquetas de carreteras` · `espejo: la capa de foto paga 3 bits por píxel, la carretera sigue pagando 2`

**Prueba en la Kove real (obligatoria):** tocar `Foto` y `Híbrida` con el manillar y ver la foto y la
foto con las calles escritas en la pantalla de la moto, con el teléfono dormido; medir si la foto
sigue siendo legible con el bitrate de 3 bits, y si al cambiar de capa hay que reiniciar el codificador.
**Pendiente: A9.**

2026-11-19 · [hardware] Proyección única y heading-up: la mesa gira con el rumbo, la interfaz no

El paneo centraba el mapa por cuenta de teselas (`latC = lat + dy·256/(2^z·512)`), que acumula una
tesela de error, y el mapa nunca giraba: el manillar escribía `KoveState.bearing` y nadie lo pintaba.
`MapProject` es la proyección única (píxel global, caja de teselas de la pantalla **girada**, transform
del lienzo, píxel de pantalla de un punto), y `TftMapSource` la usa para pintar, para contar las teselas
que faltan y para pedir las que necesita. La caja sale de las cuatro esquinas de la pantalla rotadas
-90° alrededor de la cámara; un fijo 3×3 deja esquinas sin teselas en una pantalla girada. La capa de
teselas gira; el panel, la carta, el HUD y el anillo se pintan **fuera** del transform.

`MapProjectTest` clava la norma en la JVM: la cámara cae en el centro exacto, el norte queda arriba
conduciendo al norte y **a la izquierda** conduciendo al este, la caja de una pantalla girada tapa las
cuatro esquinas, y el zoom del manillar (10, 15, 18, 16) sigue comprando pocas teselas con la tesela de
la cámara dentro.

commit: `mapa: la proyección es una sola, y el mapa de la moto gira con el rumbo del rider`

**Prueba en la Kove real (obligatoria):** conduciendo con rumbo 90° (este), la carretera debe quedar
arriba y el norte a la izquierda, el panel y el anillo rectos, y el paneo/zoom con `▲▼◀▶` debe deslizar
la carretera sin acumular la tesela de error. El rumbo llega del manillar (`manillar: rumbo`), no de la
bench de banco.
**Pendiente: A8 y A10.**

2026-11-19 · [hardware] La ruta pintada en el frame: línea azul, funda, rastro gris, pines y chevrón

En modo pintado no hay `GoogleMap`, así que la carretera que el SDK publicó la pinta `TftRoutePaint`
con la misma proyección de las teselas: la línea azul `0xFF4285F4` sobre su funda (`KoveStroke.ROUTE` /
`ROUTE_CASING`), el rastro gris ya recorrido (`KoveStroke.TRAIL`), los pines (verde el origen `A`, rojo
el fin `Z`, numeradas las intermedias, azul la parada seleccionada) y el chevrón del rider cuando
el chevrón del rider cuando `navRunning`. Los pines, el chevrón y las letras se pintan **fuera** del
transform, para que no den vueltas alrededor del rider.

El ancho de las tres líneas es la tabla de diseño, que el `GoogleMap` del móvil (`MapRouteOverlay`) y el
frame de la moto pagan igual: una carretera no puede ser más fina en una pantalla que en la otra. El
probador de píxeles (`tools/png-probe.py`) cuenta el azul de Google en la zona del mapa, y la bench del
banco pinta una ruta de dos paradas en híbrida y en satélite con rumbo 90°.

commit: `espejo: la ruta, el rastro, los pines y el chevrón del rider se pintan en el frame de la moto`

**Prueba en la Kove real (obligatoria):** guiar una ruta real y ver la línea azul sobre la carretera, el
rastro gris detrás, los pines de las paradas y el chevrón con rumbo; `Ver ruta` debe encuadrar la ruta
en la pantalla de la moto, y el log del frame debe decir `ruta X ms`.
**Pendiente: A10.**

2026-11-19 · [hardware] El cuadrado `＋` de añadir parada es rojo, en las dos pantallas

El `＋` que cae una parada en la ruta (a los km que proyecta) era el cyan de la acción, el mismo
color que cualquier otro tile: con guantes a 60 km/h, el rider no distingue la parada de un
control. La mesa añade el slot `danger` (`DangerRed` `#C0362C`) con su tinta `onDanger`
(`CartWhite`, 5,6:1), y el tile `＋` del móvil (`RowActionChip` con `fill`) y la letra de la carta
pintada de la TFT (`TftPanelRender`, square de `KoveSize.ACTION` con `KoveShape.ACTION`, sin
hairline) lo pagan de la misma mesa: el `🏁` de destino sigue con el yellow de CartoDroid, que es
la atención de la guía (`FLASH_COLOR`), así que las dos puertas no se leen como una.

commit: `mando: el cuadrado ＋ de añadir parada es rojo, en la fila del móvil y en la carta pintada de la TFT`

commit: `banco: la mesa fija el rojo de parada y el alfa del slider, que solo mueve la carta`

En el banco (JVM, sin teléfono conectado): `PanelAlphaTest` fija que el cuadrado es
red-dominante con tinta blanca en los dos modos, y que la pantalla pintada de la moto recibe el mismo
slot (`kovePalInt`), y fija la multiplicación del alfa (0 % = la carta de la mesa, 50 % = la mitad, el
techo es 80, y el slider no pasa de ahí) y que la tinta, la hairline, el anillo, el cyan, el yellow y el rojo no se mueven
con el slider.
**Pendiente: A13 y B4.**

**Prueba en la Kove real (obligatoria):** con una ruta guiada, la fila de un resultado de la carta
pintada de la moto tiene que mostrar el cuadrado **rojo** con el `＋` blanco, y el anillo del mando
(`▲▼` llega a la fila, `●` la acciona) tiene que quedar sobre el cuadrado, no sobre la letra suelta.
El `🏁` sigue yellow. Con guantes y sol, el rojo y el yellow se distinguen.
**Pendiente: A14.**

2026-11-19 · [hardware] Transparencia de las cartas: el slider de Ajustes mueve el alfa de la mesa,
y la TFT repinta con él · **2026-11-20: el slider entra en Ajustes, y 0 % es la carta opaca**

El alfa de las cartas es un ajuste del rider, escrito por la mesa de diseño: `KovePanelAlpha`
(`MAX = 80`, `STEP = 10`, `DEFAULT = 0`, `CRTDRD_DAY = 56`, `CRTDRD_NIGHT = 20`) y
`KoveState.panelTransparency` son la mesa, y `panelFill(...)` escribe el alfa del fill. Como
`kovePal` / `kovePalInt` son la **misma** mesa, la carta del móvil y la carta pintada de la moto
llevan el mismo alfa. El percent es el **cuerpo que se quita**: 0 % es la carta **opaca**, y las dos
cartas de CartoDroid (el HUD `#7000` de día = byte 112, el panel `#222222` de noche = byte 204) son
**posiciones del slider** (56 % y 20 %), no el estado 0. El antiguo `base.alpha * (1 - t/100)` dejaba
carta translúcida con el slider a 0, y el rider lo midió en el teléfono («siempre hay transparencia,
aunque esté al 0 %»): la mesa se corrigió, y la prueba compara **bytes de alfa** (255 opaco, 230 al
10 %, 51 al techo, 112 y 204 en las posiciones de CartoDroid), no `Float`, que es la medida con la que
el canvas y Compose pintan.

El slider vive en **Ajustes** (`Transparencia de las cartas`, clave `ajustes/panel-alpha`, la forma no
se espeja), se persiste con `KEY_PANEL_ALPHA`, y la capa pintada de la TFT se repinta al moverlo
(`TftPanelOverlay` recolecta el Flow). Antes estaba en **Conexión con la moto**, sección *Mirroring en
la TFT*, y el rider no lo encontraba al buscarlo en Ajustes: se **movió**, no se duplicó, así que la
clave sigue viviendo en una sola pantalla. Solo el **fill** se mueve: las letras, la hairline, el
anillo y los acentos (cyan, yellow, rojo) no se vuelven translúcidos. El techo es 80, no 100: una carta
sin carta no es un panel (el anillo, la hairline y la fila que el pulgar pulsa necesitan cuerpo).

commit: `ajustes: la transparencia de las cartas entra en Ajustes, y 0 % es la carta opaca`

El banco fija la mesa: `PanelAlphaTest` (6 pruebas: byte 255 al 0 % en los dos modos, el pigmento no
se mueve, paso de 25 bytes al 10 %, byte 51 al techo y al clamp, bytes 112/204 en las posiciones de
CartoDroid, y las letras, la hairline, el anillo y los acentos opacos; la carta pintada de la Kove
recibe la misma regla, opaca al 0 %).

**Prueba en el teléfono (obligatoria, sin bici):** `Transparencia de las cartas` al 0 % y `capture.ps1
-Slug panel-alpha -Screen`: la píldora, la carta de ruta y los chips tienen que ser **opacos** (el mapa
no se ve a través), y `tools/palette-audit.ps1` lo mide en la zona de la carta; al 56 % de día la carta
tiene que ser la `#70` de CartoDroid, y el mando llega con `●` (un paso de 10, y al techo vuelve a 0).

**Prueba en la Kove real (obligatoria):** poner el slider al 80 % y leer la carta de ruta / la
píldora / los chips en la TFT: la carretera tiene que verse por detrás, las letras tienen que
seguir opacas, y el anillo del `●` tiene que marcar la fila entera. Al volver al 0 %, la carta
pintada tiene que repintarse sin tocar el manillar. Medir el frame del panel (`panel X ms`) con
el slider movido, y ver el `Dozing` del móvil.
**Pendiente: A13.**

2026-11-19 · La letra por defecto de los formularios era negro sobre negro

`MaterialTheme` no provee `LocalContentColor`, y su valor por defecto es `Color.Black`. Esta app no
tiene `Scaffold` ni `Surface` (sus cartas son `koveCard` pintado con `pal.fill`), así que todo
`Text` de las formas Ajustes / Conexión / Tracks que no escribía color caía en negro, y de noche la
carta es `#CC222222` y la página `#101010`: letras negras sobre panel negro. `KoveNavTheme` provee
una sola vez `LocalContentColor` con la tinta de la paleta, que es la mesa de las dos superficies.

commit: `tema: la letra por defecto de los formularios es la tinta de la paleta, no negro`

**Prueba en la Kove real (obligatoria):** leer la forma Ajustes con modo noche puesto (la forma no
se espeja, se lee en el móvil) y comprobar que la letra de las filas, los sliders y los interruptores
es la tinta clara de la paleta. En la TFT, `TftPanelRender` ya escribe `p.ink` en cada letra, así que
la carta pintada no cae en negro: leerlo en la pantalla de la moto.
**Pendiente: A14 y A15.**

- [x] **La carta de ruta entra en el padding de abajo** — **en código** (`core/MapBottomBand.kt`,
  `MapCentre.bottomPaddingPx`, `MapPreviewCamera`, `bottomBandSlot` en `PhoneMapScreen`). La banda de
  arriba (`MapTopBand`) pagaba el panel `🛣`, la pastilla, la tarjeta de radar y la barra; abajo se
  pagaba el pie del SDK (168 dp) más la barra de navegación. La carta de ruta (planning, a la
  izquierda, hasta un tercio de la pantalla cuando abre la lista de paradas del corredor) no estaba en
  ese lado: `Ver ruta` encuadraba la carretera y la línea amarilla quedaba **detrás** de la carta, que
  es lo que el rider lee en marcha. La banda de abajo es la regla de `MapTopBand` en el lado contrario:
  cada contenedor publica su borde por `onGloballyPositioned`, el slot se borra al salir de la
  composición, y la banda es el **min** de los slots. Se publica el **borde de arriba** de la carta (la
  carta cuelga del fondo, así que su borde de abajo mide el hueco de 16 dp que hay bajo ella, que no es
  el hueco que la ruta tiene que dejar libre). El hueco que se paga es `altura de pantalla - borde`, con
  8 dp de gap, y está **topado a media pantalla**: un padding que se traga la pantalla hace que
  `newLatLngBounds` responda un zoom degenerado (la carretera entera en una franja de píxeles). El
  encuadre solo se rehace en planificación, con la carta en pantalla; con guía en marcha la cámara de
  seguimiento es la dueña del encuadre. 6 pruebas JVM (`MapBottomBandTest`, 201 en total), medidas en el
  móvil del campo (1080x2400, density 3,0): banda vacía = pie (564 px), carta con borde a 1500 px paga
  924 px, una carta que llega a 1000 px queda topada a 1200 px y deja área visible, el centro del
  encuadre sube 180 px al abrir la carta, y con el panel `🛣` abierto (1308 px arriba) y la carta (924
  px abajo) el centro cae entre las dos paredes.
  commit: `1854f82` **Medido en el móvil el 2026-11-22** (`tmp/field/2026-11-22-sdk-bands-8` y
  `tmp/field/2026-11-22-plan-framing-check`): `la carta de ruta ocupa 1690px de abajo: la ruta se encuadra
  fuera de la carta` y `la línea de ruta ocupa 304px de la izquierda: la ruta se encuadra a su derecha`.
  **La Kove: A11 y A12.**
  **Prueba en el móvil (obligatoria, ya pasada):** `Calcular` + `Ver ruta` con la carta de ruta abierta (lista de
  paradas del corredor abierta), la línea amarilla no pasa detrás de la carta, y el log dice
  `la carta de ruta ocupa Npx de abajo`. La carta está a la izquierda, así que la pared izquierda también
  cuenta: si la línea queda detrás de la carta, el **borde de abajo** de la carta entra en el padding de
  la izquierda, y la banda se publica desde el Box de la carta, que ya sabe su ancho (78 % de pantalla).

- [~] **La carta de ruta es la única interfaz de rutas** — **en código** (`ui/PhoneRouteCard.kt`,
  `ui/PhoneMapScreen.kt`, `ui/PhoneRoutesPanel.kt` **borrado**, `core/RemoteUiKeys.kt`,
  `core/RouteOps.kt`, `core/RouteDraw.kt`, `MapPreviewRoute.kt`, `mirror/TftWindow.kt`,
  `core/KoveState.kt`, `mirror/TftPanelRender.kt`, `mirror/TftPanelOverlay.kt`,
  `tools/ring-keys.ps1`). Había **dos** superficies de rutas: la carta de ruta (planning, prefijo
  `card`) y el panel `🛣` (planning **y** guiando, prefijo `routes`), y el mismo `VariantsSection` se
  dibujaba dos veces, así que `Calcular` tenía dos claves (`card/calc` y `routes/calc`), las 4 filas de
  tipos dos juegos de claves, y la TFT pintaba dos tarjetas. `●` pulsaba la copia que el rider no está
  mirando. La regla nueva: **una superficie** (la carta, anclada **abajo-izquierda**, pintada planeando
  **y** guiando), **una puerta** (`🛣` abre/cierra el bloque de las 4 filas **dentro** de la carta), **un
  prefijo** (`card`): `card/calc`, `card/variants`, `card/var::<tipo>`, `card-start`, `card-clear`
  (la teja `Avisos`, su clave `card/avisos` y **todo** el radar de la carta **salen**, ver la tarea de abajo).
  **`Calcular` está en la cabecera de la carta, visible y activo si hay al menos un stop**:
  `RouteCardRules.visible`, `RouteCardRules.calcEnabled` y `RouteOps.calcVariants("la carta")` son la puerta,
  `TftUiOps` usa la misma puerta, y la fila `Calcular` de la carta queda deshabilitada solo con la tanda en
  curso. **`Calcular` abre el bloque de filas de la carta** (`KoveState.openRoutesBlock`): la tanda pinta las
  4 rutas en el mapa y las filas que van llegando (km, minutos, `✓`) se ven en la carta sin tocar `🛣`; sin esta
  puerta la carta calculaba y no mostraba nada, y la lista quedaba detrás de `🛣` (que es una puerta de
  visibilidad, no una tanda). La apertura toma el hueco igual que `🛣` (el panel `🗺` y la UI de paradas ceden), y
  la tanda **no** cierra la lista que el rider está leyendo. **`Seguir` (la etiqueta corta, no `Seguir ruta`) solo
  está activo si hay una ruta seleccionada**, y `RouteOps.guide` arranca la guía; la clave `card-start` no cambia
  con la etiqueta.
  **`🛣` solo abre y cierra el bloque de filas** (`RouteCardRules.toggleRoutesOpen`), no abre capas, paradas,
  chips POI, filas POI, textos de ayuda, filas de radares, censo, teja de radar, `Avisos` ni la lista `📍` dentro
  de la carta. `📍` abre la
  interfaz de paradas y cierra el bloque de rutas. **`Vaciar` quita el gráfico**: la carta vacía llama a `clearPreviewRoute`,
  porque un `Calcular` de planning deja la línea del SDK en el mapa, y `RouteDraw.plan` responde `CLEAR`
  cuando la carta no tiene puntos, que limpia el overlay. `PREFIX_ROUTES` y `SECTION_ROUTES` salen de la tabla, y
  `tools/ring-keys.ps1` ya no exime `SECTION_ROUTES` (el hueco del anillo queda cerrado): móvil **46**
  claves, TFT **41**, subconjunto, sin `routes` y sin claves de radar en la carta (la teja `Avisos` y todo el
  radar de la carta salen, ver la tarea de abajo). El slot de arriba conserva dos puertas (`🗺` capas, `📍`
  paradas) y la exclusión mutua sigue en `KoveState` (`toggleRoutes` sigue tomando el hueco: abrir `🛣`
  cierra `🗺`, `📍` y la búsqueda escrita, porque las filas de la carta y el panel de capas no pueden
  tapar el mapa a la vez). 7 pruebas JVM (`MapBottomBandTest` añade el bloque `🛣` dentro de la carta:
  pagar 1044 px y dejar el encuadre entre las dos paredes), `RouteDrawTest` (plan DRAW/CLEAR para vaciar),
  `CalcVariantsActiveTest` (una parada activa `Calcular`, la carta vacía dice que no hay destino y no abre
  el bloque, la tanda abre el bloque de filas con `🗺` y paradas cediendo, y la segunda tanda no lo cierra),
  `RouteCardRulesTest` (carta visible solo con ruta, `🛣` abre filas, `Calcular` y `Seguir` activos con
  una parada, carta vacía desactiva las dos puertas), `PanelSlotTest` y `RemoteUiRingTest` afirman
  que no queda ninguna clave `routes`. 250 en total.
  **Prueba en el móvil (obligatoria):** con `Seguir` en marcha, `🛣` abre las filas de rutas (`card/alt::<n>`, los 4 tipos del barrido) dentro
  de la carta abajo-izquierda; `Calcular` está visible en la cabecera de la carta con una sola parada, sin abrir
  `🛣`, y **la tanda de `Calcular` deja la lista de rutas visible en la carta sin tocar `🛣`** (el bloque se abre
  con la tanda, y `🛣` lo cierra); `Seguir` solo está activo si hay ruta seleccionada; `📍` no añade chips, filas, textos, filas de
  radares, censo ni teja de radar dentro de la carta; la línea amarilla y el pie del SDK (168 dp) quedan fuera de la carta, `Vaciar` quita
  la carta, el overlay amarillo, las coordenadas del envelope y el gráfico del SDK, y `tools/ring-keys.ps1` sale
  verde con la carta pintada.
  **Prueba en la Kove real (obligatoria):** guiando, `🛣` pinta la carta de ruta en la esquina
  abajo-izquierda de la pantalla de la moto, `▲▼` recorre las filas de rutas (`card/alt::<n>`) y `●` pone la fila,
  `Calcular` barre las variantes en la misma carta, `Seguir` arranca y `Vaciar` vacía la ruta.
  La carta cuelga del ancla de la carta de ruta (600x1024 a 320 dpi), y las filas se ajustan dentro de
  su ancho: las tejas de la carta y sus filas se miran en la pantalla de la moto.
  **Pendiente: B1 y A18.**

- [~] **Familia de rutas: `ONROAD` es el SDK, `OFFROAD` es el router, y la fila de Ajustes es la puerta** —
  **en código** (`core/RouteFamily.kt`, `core/OsmValhalla.kt`, `core/OsmRoute.kt`, `core/OsmRouter.kt`,
  `core/KoveState.kt`, `core/RouteOps.kt`, `core/RemoteUiKeys.kt`, `MainActivity.kt`,
  `KoveNavApplication.kt`, `MapPreviewRoute.kt`, `ui/PhoneUi.kt`, `ui/PhoneRouteCard.kt`,
  `ui/PhoneMapScreen.kt`, `mirror/TftPanelRender.kt`, `mirror/TftUiOps.kt`). La fila **Rutas solo por
  caminos legales** (`ajustes/legal-paths`, `KEY_LEGAL_PATHS`, default off) es la puerta del **motor**:
  off = `ONROAD` (Navigation SDK, el set de siempre), on = `OFFROAD` (Valhalla `costing=motorcycle`, el
  único motor que mete un `track` y un camino legal). **`Bici` va fuera (lo aplazó el rider)**: la fila
  `Moto`/`Bici`, los umbrales de bici y `costing=bicycle` no están; hoy las dos familias ruedan como moto.
  Medido en `tmp/probes/2026-11-21-osm-offroad`: el OSRM público responde `400 InvalidQuery` a todas las
  esclusas, el Valhalla público **ignora** `excludes`/`melexclude`/`exclude_unclassified` (Valladolid→Zamora
  104.2 km / 4157 s con todas), y `max_alternates=3` / `alternatives=3` responden **una** ruta, así que la
  única palanca que mueve la ruta es `costing` (Potes→Espama: auto 85.8, moto 88.3, bici 23.5, a pie 29.7),
  y la tabla de vías (`ROAD_SET` / `PATH_SET`) es **leyenda y línea de log**, no esclusa: lo NO legal para
  moto (`cycleway`, `path` sin acceso, `pedestrian`, `footway`, `steps`, `bridleway`, `access=private/no`) se
  escribe en Ajustes con la familia, y `onRouteType` **no** guarda una preferencia de una fila desactivada
  (`RouteFamily.typesEnabled` / `reasonDisabled`: `el servidor público de rutas ignora las exclusas, sólo
  cambia el perfil de coste`). El **interruptor viejo `Guía OSM (router)` (`KEY_OSM_GUIDE`,
  `KoveState.osmGuiding`) sale**: una preferencia vieja no hace que una ruta del SDK pregunte al router.
  Las filas de rutas son **posiciones** (`RemoteUiKeys.altRow` → `card/alt::<n>`, `rowsOfAlts`), no tipos:
  dos alternativas del mismo tipo comparten etiqueta, y el modelo de filas es uno (`RouteFamily.rowsOf` →
  `RouteRow(index, km, min, label, active)`) para el móvil y la carta pintada; `ONROAD` = tipo del SDK, km y
  minutos, `OFFROAD` = `camino del router (N km de camino)` (`N` = `plan.roughKm`). Hoy `OFFROAD` pinta **una**
  fila, y la clave, el anillo y la carta están preparados para N.
  `OsmValhalla` es el decoder de la respuesta (OSRM-shaped `OsmSteps` no la lee): `shape` es **por leg**,
  `begin_shape_index`/`end_shape_index` miran dentro de ese leg (inclusive), `length` es **km**, `time` es
  **segundos**, `type` es **int** (`TYPES` mapea los int medidos a los nombres OSRM para que `OsmSteps.instr`
  y `OsmSteps.icon` lean un paso Valhalla igual), `street_names` es **array** (`namesOf` lo une con ` · `; leer
  `m.s("street_names")` en un array da `""` y fabrica un giro sin carretera), `language` va **arriba** para la
  instrucción en español, `rough` da `roughKm`, y la carretera es los shapes de los legs **unidos** (el leg de
  después de un waypoint empieza en el punto donde acaba el anterior, y ese punto repetido se quita: un punto
  repetido es un paso de 0 m que la barra de progreso lee como un alto). `OsmRoute.encode` es el encoder del
  mismo formato, y el bit de continuación `0x20` tiene que ir puesto en todo char que no es el último (escribir
  sólo los 5 bits hace que el decoder pare en el primer char y lea cada delta como 0, que pinta la ruta en
  (0,0)); `OsmValhallaTest` construye su `shape` con `encode` para que ningún fixture escrito a mano se pudra.
  16 pruebas JVM (`RouteFamilyTest` 9 + `OsmValhallaTest` 7): motor y etiquetas, los 4 tipos como palancas del
  SDK y su razón desactivada, las filas `ONROAD` en el orden que lee el rider (los minutos son enteros
  `seconds / 60`: 2890 s = 48 min), la fila `OFFROAD` y su km de `rough`, la pulsación de fila (tocar + motor),
  la carta vacía, la línea de familia del log (una por cambio), el slice del leg (2 + 3 − 1 = 4 puntos, sin
  hueco), el español que escribió el servidor, el `bodyOf` (`motorcycle` / `es` / `km` / `max_alternates`) y la
  forma de 6 dígitos que ida y vuelta. El anillo: móvil **46** claves, TFT **41**, subconjunto, `card/alt::<n>`
  escaneado, `ajustes/legal-paths` es teléfono-only. **250 en total.**
  **Prueba en el móvil (obligatoria):** con la fila **off**, `Calcular` barre las variantes del SDK y `Seguir`
  guía con el SDK; con la fila **on**, `Calcular` pregunta a Valhalla, la carta pinta la fila
  `camino del router (N km de camino)` y `Seguir` arranca la guía del router. La línea de familia
  (`ruta: Ajustes pone Rutas solo por caminos legales = … · ONROAD/OFFROAD`) sale **una** vez por cambio, y las
  4 filas de `Tipo de ruta` están **desactivadas y pintadas suaves** en `OFFROAD`, con la razón en el log, y tocar
  una desactivada **no** escribe preferencia. `capture.ps1 -Slug familia-rutas -Dump -Screen`.
  **Prueba en la Kove real (obligatoria):** `[hardware]` con la fila on y el teléfono **asleep**, la carta pintada
  muestra `card/alt::0` con `Seguir`, `▲▼` recorre la fila y `●` la pone, la línea pintada es la carretera del
  router (los `track` y los caminos legales están en la línea), y `KB/s entregados` se mide con `tools/fps.ps1`.
  **Pendiente: B5 y A22.**

- [~] **El radar sale de la carta de ruta (móvil y Kove pintada), y la vigilancia tiene una sola puerta** —
  **en código** (`ui/PhoneRouteCard.kt`, `ui/PhoneMapScreen.kt`, `ui/PhoneLayersPanel.kt`,
  `core/RemoteUiKeys.kt`, `mirror/TftPanelRender.kt`, `tools/ring-keys.ps1`). La carta llevaba **dos** cosas
  del radar: la lista `Radares del camino (N)` con la línea del censo y sus filas, y la teja `Avisos`
  (clave `card/avisos`) con la línea `avisos 1 km / 500 m / 200 m · ON/OFF`. La TFT pintaba la **misma**
  teja con la misma clave, así que la vigilancia de 1 Hz tenía dos puertas, dos anillos y dos tejas
  pintadas para un solo estado (`KoveState.radarWatchOn`), y la lista de filas no lo era: flipar la
  vigilancia no añadía ni quitaba ninguna fila, así que la carta no tenía nada que decir del interruptor.
  La carta de ruta es la **superficie de la ruta**: waypoints, `Calcular`, `Seguir`, `Vaciar` y las
  filas de rutas (`card/alt::<n>`). **Nada de radar dentro**, en el móvil y en la carta pintada.
  Las puertas del radar quedan en sus superficies, **una cada una**: la teja `📷` (`Radares avisos`) del
  panel `🗺` (la única de la vigilancia, pintada por las dos pantallas), la categoría `Radar` de la fila de
  chips (la
  lista del censo, de lectura, clave `Radar (lista)`), la tarjeta de radar arriba a la izquierda guiando,
  las marcas `📷` de la barra de guía, los pines de radar del overlay y la fila de refresco del censo en la
  forma Ajustes. Salen de la tabla `CHIP_AVISOS`, `CARD_AVISOS`, `SECTION_POIS`, `SECTION_RADARS`,
  `poiRow` (`poi::<id>`) y `rowsOfPois` (la lista `＋` de la carta, sin dueño), y `tools/ring-keys.ps1` ya no
  exime `SECTION_RADARS` (el hueco del anillo desaparece con la sección). El anillo queda en móvil **46**
  claves y TFT **41**, subconjunto, y ninguna clave de radar vive en la carta. 250 pruebas JVM en total
  (`RemoteUiRingTest` pierde las aserciones `poi::` y `rowsOfPois`, `test-jvm.ps1` en verde).
  **Prueba en el móvil (obligatoria):** con una ruta en la carta, la carta **no** tiene lista de radares,
  línea del censo, filas de radares, teja `Avisos` ni línea de 1 km / 500 m / 200 m; `Calcular`, `Seguir`, `Vaciar`, los waypoints y las filas `🛣` siguen pintados. La teja `📷` del panel `🗺` enciende y
  apaga la voz y la vibración, la categoría `Radar` de la fila de chips saca la lista del censo, y la tarjeta de radar
  de arriba a la izquierda sale al pasar el radar guiando. `capture.ps1 -Slug radar-fuera-de-la-carta -Dump -Screen`.
  **Prueba en la Kove real (obligatoria):** `[hardware]` en la carta pintada de la moto **no** hay ninguna
  fila, teja ni línea de radar; `Radares avisos` de la carta `🗺` pintada es la única puerta, y `▲▼◀▶` al
  recorrer la carta con `●` no encuentra `card/avisos` ni ninguna clave de radar.
  **Pendiente: B3 y A19.**

- [~] **La carta se cierra al seguir ruta, y `■` es rojo** — **en código** (`core/KoveState.kt`,
  `ui/PhoneMapScreen.kt`, `ui/PhoneRouteCard.kt`, `core/RouteOps.kt`, `core/RouteCardRules.kt`,
  `MapPreviewRoute.kt`, `mirror/TftPanelRender.kt`, `mirror/TftPanelOverlay.kt`). Tres defectos: `Seguir`
  dejaba la carta tapando el mapa guiando; `■` era azul/cian de acción, no rojo de parada; `Seguir` se podía
  pulsar sin ruta elegida. La nueva regla: `Seguir` es la puerta de una guía nueva, así que `RouteOps.guide(...,
  closeCard = true)` cierra `routeCardOpen` y `routesOpen`; la recomputación de `＋` en una guía en curso
  usa `closeCard = false` para no cerrar la carta que el rider está editando. `routeCardOpen` es Flow
  compartida: `RouteCardRules.visible(routeCardOpen, routesOpen)` abre la carta **si el rider la abrió**, con paradas o sin ellas (el número de paradas manda las acciones de dentro, nunca la visibilidad de la superficie);
  `🛣` solo abre/cierra el bloque de filas, no el comportamiento de la carta, y la escalera de escape
  (`● doble`) cierra bloque → carta → capas → paradas. `■` pinta `pal.danger` en el teléfono y la TFT
  (`KovePalInt.danger`, `CartRed`), `▲` es `accent`/cyan y `N`/`◎` `warn`/amarillo. La fila `Seguir`
  está deshabilitada con la carta vacía, y `RouteOps.guide` lo logra. 4 pruebas JVM: carta vacía no guía,
  carta con una stop cierra la carta al arrancar, `＋` con `closeCard=false` no la cierra, y `🛣` abre
  250 en total.
  **Prueba en el móvil (obligatoria):** con una ruta elegida, `Seguir` arranca y la carta desaparece
  del mapa; `🛣` trae el bloque de filas de nuevo, y `Calcular` está visible en la cabecera de la carta con una
  sola parada, sin abrir `🛣`; `Seguir` solo está activo si hay ruta seleccionada; `📍` no añade chips, filas,
  textos, filas de radares, censo ni teja de radar dentro de la carta; `■` es rojo, no cian. **Con la carta vacía
  `🛣` pinta la carta** (la cabecera dice `la carta está vacía: un destino en la pill`), `Seguir`/`Calcular`/`Vaciar`
  están apagados, y cada puerta escribe su motivo (`no hay ruta`, `no hay destino para calcular rutas`,
  `no hay paradas que vaciar`). **La carta se abre guiando**, con la línea de guía pintada y con 0 paradas: el
  volcado de la sesión 2026-11-21 no tenía carta cuando `🛣` decía `bloque de rutas abierta`, porque la regla vieja
  (`routeSize > 0 && (...)`) cerraba la superficie que el rider abrió. **Todas las escrituras de rutas pasan por
  `RouteOps`** (`appendWp`, `removeWp`, `moveWp`, `clearRoute`, `invertWp`), así que el log nombra la superficie
  (`Ajustes`, `la carta`, `la TFT`), y `Invertir` con 1 parada dice `Ajustes: la carta tiene 1 parada(s): no hay ruta que invertir`.
  **Prueba en la Kove real (obligatoria):** en la TFT pintada, `Seguir` pinta y luego la carta deja de
  pintarse, `🛣` trae el bloque de filas, `Calcular` se pinta en la cabecera de la carta cuando hay una parada,
  `● doble` cierra bloque/carta/capas/paradas, `■` está en rojo, y `●` sobre `Seguir` no arranca si no hay
  ruta; con la carta vacía, la TFT pinta la carta con la cabecera del motivo y `Vaciar` (`la TFT` en el log)
  escribe `no hay paradas que vaciar`. La teja `■` y la carta se miran en 600x1024 a 320 dpi.
  **Pendiente: B1 y A18** (la línea `no hay paradas que vaciar` **no** está en ningún log de campo).

- [~] **La carta de guiado y `■` pintan al arrancar la guía** — **en código** (`core/GuidanceCard.kt`,
  `core/GuidanceArrow.kt`, `core/MapTopBand.kt`, `ui/PhoneGuidanceCards.kt`, `ui/PhoneMapScreen.kt`,
  `MapPreviewRoute.kt`, `ui/theme/KoveDesign.kt`). Tres defectos: al guiar no se veían las indicaciones en
  el teléfono; `■` de parar no aparecía en la pantalla porque `navRunning` se dejaba al callback del SDK; y
  la carta de ruta ya se cierra al arrancar, así que el mapa guiado necesita una superficie de giro. La
  nueva regla: `GuidanceTurnCard` pinta arriba-izquierda la carta de giro con el glifo/bitmap de la
  maniobra, `GuidanceArrow` lee la instrucción de OSRM, `KoveProtocol.koveIcon` lee el int del SDK, los
  metros y los km que quedan. La carta tiene su propio `■` rojo (`RemoteUiKeys.GUIDANCE_STOP`,
  `pal.danger/onDanger`), la columna derecha conserva `TILE_STOP`, y `startGuidance()` pone
  `KoveState.navRunning = true` sin esperar al SDK. La carta sólo se pinta si `GuidanceCard.visible` es
  true, no si el payload TBT está vacío, y la top band usa un solo slot `guidance` para carta, radar y
  barra. `tools/ring-keys.ps1` acepta `guidance-stop` como hueco solo de móvil. 6 pruebas JVM de
  `GuidanceCardTest` + 1 de `MapTopBandTest`. **Prueba en el móvil (obligatoria):** tras `Seguir` se ve
  la carta, `■` está rojo, `capture.ps1 -Slug guia-turn-card -Dump -Screen` y el log dice `la guía arranca:
  navRunning es true, así que ■ está en la columna`. **Pendiente: B2.**

- [~] **Preview del frame del pintado en el teléfono** — **en código** (`core/TftPreview.kt`,
  `KoveState.tftPreview`/`tftPreviewOn`/`tftStatusLine`, el latido de `MirrorService.paintLoop`, la fila de
  Ajustes **Ver en el teléfono el frame del pintado**, `ajustes/tft-preview`). Con el móvil encendido la Kove
  espeja la pantalla del teléfono, así que la pantalla del teléfono **ya es** el preview de esa vía, y lo que
  el bolsillo no puede ver es el frame que entra al encoder con el móvil apagado. La caja pinta la **misma**
  fuente del encoder: **un solo** `compose()` por latido, publicado **después** de que el encoder lo tome, a
  media resolución (300x512), cada `BEATS = 10` frames (30 fps → ~330 ms), y **solo si el rider abrió la
  preview** (cerrada, el pintado no paga copia en el bolsillo). La línea de abajo es la `statusLine()` de las
  teselas, la cadena que leen `tools/bench.ps1` / `tools/fps.ps1`, no un texto segundo. El ratio de la caja es
  el lienzo de la Kove (600x1024, vertical), no un supuesto de layout. 4 pruebas JVM (`TftPreviewTest`, 205
  en total).
  **Prueba en el teléfono (obligatoria, con la Kove en marcha)**: Ajustes → abrir la preview, `Iniciar
  mirroring`, apagar la pantalla del móvil: la caja tiene que pintar teselas y paneles, no un cuadrado negro,
  y la línea tiene que decir `conexiones 3 de 3 (móvil apagado: en paralelo) · cola N · pantalla N`. Con la
  preview cerrada, el latido no compone copia. **Pendiente: A27.**

- [~] **El factor de bits del encoder sigue a la capa de mapa, y el pintado reinicia el codec.**
  `core/TftBitFactor.kt` es la tabla: `Foto` e `Híbrida` pagan 3 bits/píxel (una fotografía necesita más bits
  que los colores planos), `Carretera` y `Relieve` 2. El `paintLoop` lo comprueba **en su propio hilo, antes de
  pintar**: el pintado es la pantalla del bolsillo, y el rider cambia la capa a cualquier hora, despierto o dormido.
  `PresentationEncoder.restartForBitFactor` reconfigura codec, superficie y writer **sin joins del hilo de
  codificación** (el binder no espera el `EOS drain`), y si el reinicio falla el pintado se detiene y se loguea, no
  revienta la app. Con el móvil **encendido** el factor es **fijo**: la superficie es la de la display, la escribe el
  sistema, y el factor se toma al volver a `Iniciar mirroring` (el log de arranque lo dice y lo mantiene en la
  pantalla). `TftBitFactorTest` lo fija en la JVM (4 pruebas: foto 3 / carretera 2, la capa que paga lo mismo no
  reinita, el bitrate de la foto es 1,5× el de la carretera). Pendiente:
  - [hardware] `Foto` con el móvil **apagado**: el log debe decir `el encoder se reinicia con 3 bits/píxel
    (capa s) · bitrate N`, la fotografía debe dejar de verse en bloques, y `tools/fps.ps1` no debe bajar de
    `KB/s p50 ≥ 60` (la foto paga 1,5× el alambre de la carretera, que es el hotspot de la moto). Al volver a
    `Carretera`, la misma línea con 2 bits, y el pintado debe seguir pintando (el writer nuevo toma la fuente).
    **Pendiente: A9.**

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
- [x] **Las líneas `commit:` de P0 y de P1 llevaban hashes que no estaban en el historial**
      (`6345808`, `c17395b`, `13168d0`): la lista ya no lleva ninguno. El protocolo dice que la línea
      `commit:` escribe el **mensaje** y que el hash se lee con `git log --oneline`; la única línea que
      quedaba con hash (`4774ee7`, la del rail) sí está en el historial. commit: `docs: la lista del mando
      queda sin hashes inventados`
- [ ] Las dos, convertidas en **D5** (las líneas del log en el commit) y **A15** (la ronda del anillo por
      todas las secciones, con el móvil despierto y dormido).

2026-11-19 · [banco en el teléfono] Capas, teselas, proyección girada, ruta pintada y chevrón,
medidos en el Redmi Note 14 (Android 16, `pbf6aeyp5p4dxss4`) **sin la moto**

El banco se midió con los datos del teléfono, posición real (Zamora/Valladolid), `mWakefulness=Dozing`
(la pantalla del móvil apagada) y el servicio `MirrorService` corriendo:

- **Capas**: `capa s` de campo real responde `última tesela 15_16047_12356_s · disco 102922 B`,
  `screena de teselas: 6 de 6 · calentado 301 ms`, `pintadas 6`, y el PNG dice
  `área del mapa (141, 126, 119)` con `pixeles negros 0,6 %` (foto de campo, no negro). La capa `m`
  también: `screena 6 de 6 · calentado 0 ms`, `pintadas 6`, `última tesela 16_31902_24401_m ·
  red 2252 B` y `área del mapa (248, 246, 243)` con `negros 0,0 %`.
- **Teselas por pantalla**: la caja de teselas con rumbo 90° compra `6` celdas en `z 15`, `z 16`
  compró `8` en el servicio; `pintadas` sube con las que llegan, y el log nombra la última (`red` o
  `disco`), que es la prueba de que la bomba de fetch funcionó, y no el `sin fallos` de antes.
- **Proyección girada**: `MapProjectTest` fija que con rumbo 90° el punto este va arriba, el norte a la
  izquierda, el centro queda en el centro y la caja llega a las cuatro esquinas; el banco pintó `6 de 6`
  con `rumbo 90°` en las dos capas de foto. **En la moto**: la carretera mirando al rider al driving este,
  y el anillo/letras rectos.
- **Ruta pintada**: `tools/png-probe.py` sobre el PNG del banco, con `routeEnvelope` de Madrid en `z 15`:
  `azul de Google en el área del mapa 2,36 %` (híbrida) y `2,14 %` (foto), y
  `chevrón del rider (blanco en el centro 60x60) 14,33 %` / `12,89 %` — la línea de Google y el rider
  existen en el frame pintado, con `pintada` y `ruta 1 ms` en el log.
- **Frame, subida y swap con el móvil dormido**: `frame 10 ms (panel 3 · teselas 8 · ruta 1 · capa 1)`,
  `último pintado 6 ms (subida 2 · swap 4)`, `frames GL 27` subiendo, `paso→frame 0 ms` tras el pan
  simulado del mando, `salida por datos del teléfono`, `sin fallos`, `600x1024`, y cache creciendo
  de 6 MB a 14 MB en `mapcache/tiles`.

**Prueba en la moto obligada (el banco no la sustituye)**: hotspot `CQKY_…` con la moto encendida y el
teléfono conectado, el `17818` de control y el `15456` de vídeo abiertas, `vídeo=true` y
`la cámara la manda la TFT` en el log, que es lo que el manillar debe mandar.
**Pendiente: A4 y A25.**

## Teselas: la pantalla que tarda en llenarse (plan en fases)

2026-11-19 · [medido en campo] `última red 318 ms p50` · 482 ms p90 · 2133 ms máximo ·
6–10 teselas por pantalla · 1 conexión. El campo lo describió el rider:
`las tiles tardan mucho en cargarse en la tft cuando ya están en el mapa de teléfono`
(`tmp/field/2026-11-18-kove-check/logs/kovenav.log`).

Por qué tardan: `TftMapSource` tiene **una sola conexión** para todas las teselas, y la cache del
`GoogleMap` de `MapPreviewActivity` es **privada del SDK** (no tiene claves `z/x/y` en disco), así que
la tesela vista en el teléfono **no** está en la cache de la TFT. Dos caches = dos motores. La
condición que no se mueve: **el mapa debe verse en la TFT con la pantalla del teléfono apagada**, y
eso sólo lo da la app pintando sus propias teselas.
**Pendiente: A25 y A26** (la puerta apagada del banco quedó cerrada el 2026-11-26).

- [ ] **P1 — `A`: teselas en paralelo, `A` entra sólo con la pantalla apagada** `[hardware]` —
  `TftMapSource`.
  - En código: `PARALLEL = 3` workers, cada uno con su `Conn` (socket atado a los datos **antes** del
    `connect`, TLS SNI, `keep-alive`, `Content-Length`), cola `LinkedBlockingQueue` **centro primero**.
    **Encendido: los workers están parados y el dispatcher llena la pantalla con su única conexión, en
    secuencia, centro primero, sin cola y sin prefetch (el espejo del móvil encendido hace lo de siempre).
    Apagado: los workers toman la cola.** Disco primero, lectura fallida cierra **esa** conexión,
    `stopFetching()` cierra las conexiones al parar el mirroring, `cola`/`pantalla`/`conexiones` con el
    estado del móvil en el log.
  - Meta: `tesela del centro < 300 ms`, `pantalla nueva entera < 1,5 s`, `paneo rellena 4 teselas <
    300 ms`, `teselas pintadas p50 ≥ 6`, `frame ms p90 < 13`, `KB/s entregados p50 ≥ 60`.
  - **Prueba física obligatoria** (moto encendida, `Iniciar mirroring` con SSID + MAC, móvil apagado):
    `tools/bench.ps1 -Slug kove-tile-A -Clear -Grow -Seconds 30`, `tools/capture.ps1 -Slug kove-tile-A
    -All`, `tools/fps.ps1 -Log ...`. Leer `conexiones 3 de 3 · cola N · pantalla N` y `última red`.
    Tres conexiones al mismo servidor es lo que hacen los navegadores (6), pero hay que comprobarlo en
    la Kove.
  - Con el cambio de la vía espejo, **la `A` vive sólo en el modo pintado**: encendido el pintado está
    cerrado (no hay cola, no hay workers, no hay teselas), así que la prueba física se hace con la
    pantalla **apagada** y el log de la línea `modo pintado`.
  **Pendiente: A25** (la puerta apagada del banco quedó cerrada el 2026-11-26).
- [ ] **P2 — pretraer la cola de la marcha** — **en código** (`core/MapPrefetch.kt`, 5 pruebas JVM `MapPrefetchTest`, cola al final de la `queue`, `budget 40`, `queue.size < 40`, **sólo con el móvil
  apagado** — despierto el dispatcher llena la pantalla en secuencia con una sola conexión y vacía la cola);
  `[hardware]` pendiente — `TftMapSource`. Pretraer el anillo de 8
  vecinos en la dirección del `bearing` (la caja `MapProject.tileBox` ya lo recibe), los `z±1` de las
  teselas visibles y el corredor de la ruta (`KoveState.routeEnvelope` → `tileBox`), con prioridad baja
  y `MAX_MEM_BYTES` mandando. Meta: `pantalla nueva < 1 s` y paneo sin tocar la red.
- [~] **P3 — el espejo del móvil encendido: `MediaProjection` + `AUTO_MIRROR`, ni la snapshot ni la
  ventana de la app** — **en código** (`startEspejo` en `MirrorService`,
  `PresentationEncoder.startScreenMirror`, `projectionLauncher` en `MainActivity`). Lo que pidió el rider era
  literal: **con el móvil encendido, la TFT espeja la pantalla**. La primera intentada fue la ventana del SDK
  (`TftWindow`) sobre una display `PRESENTATION`, y la calle la rechazó: **no se actualiza la pantalla del TFT
  si se modifica la del móvil** — la display llevaba una ventana de la app, no el contenido del teléfono, y la
  cámara awake la manda el teléfono, así que la ventana no seguía. La display del espejo se crea ahora con
  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR` desde la `MediaProjection` y con la superficie del encoder, y el cuadro
  que llega es el del teléfono. La aceptación la lanza `Iniciar mirroring` (`createScreenCaptureIntent`), el
  resultado viaja al servicio (`EXTRA_PROJECTION_CODE`/`EXTRA_PROJECTION_DATA`), y el servicio construye la
  proyección después de ser foreground (`mediaProjection` en el manifiesto +
  `FOREGROUND_SERVICE_MEDIA_PROJECTION`); al dormir la pantalla la proyección se suelta y entra el pintado.
  `getMapSnapshotAsync` queda descartado. `[hardware]` pendiente: ver en la Kove que encendido se espeja el
  teléfono y apagado se rellena con teselas, las líneas `modo espejo` / `modo pintado`, y si la Kove estira el
  cuadro (teléfono 1080x2400, display 600x1024) o mete bandas.
**Pendiente: A2, A3 y A6.**
  commit: espejo `4b93cdc` (la display lleva el contenido del teléfono, no una ventana de la app; la
  aceptación la lanza `Iniciar mirroring`, y el servicio suelta la proyección al dormir la pantalla)
- [!] **P4 — decideada: las teselas de Google se quedan** — el rider quiere el mapa de Google en
  las dos pantallas, así que `TftMapSource` sigue pidiendo a `mt1.google.com`. Consecuencia escrita:
  **no hay cache compartida** (dos almacenes, dos motores), y la velocidad viene de `A` + `P2`, no de
  un servidor único. El riesgo de licencia de `mt1.google.com/vt` (la clave no lo cubre) se acepta con
  las mitigaciones que ya viven en la app: teselas `scale=2`, cache en disco, `MAX_MEM_BYTES`, la gate
  de pantalla apagada, y cero redistribución. Un proveedor con licencia (OSM/MapTiler/Mapbox/HERE/
  ESRI) **reabre** esta tarea: sería la puerta legal de la cache compartida y de la capa de caminos
  OSM. **P7 queda abierto** con esta decisión: el motor único no se hace mientras el mapa de Google
  manda en la pantalla del teléfono (el SDK exige `GoogleMap` en pantalla).
- [ ] ~~**P4 — cache compartida con proveedor de teselas con licencia**~~ `[hardware]` — `TftMapSource` y
  la pantalla del teléfono. La cache compartida sólo existe si los dos pedimos la misma tesela a un
  servidor con licencia (`z/x/y` en `mapcache/tiles`, una descarga, dos pantallas — KoveMirror lo hace
  con osmdroid + `MapStateHolder`). La clave de Maps **no** cubre `mt1.google.com/vt` (no hay producto
  en Console para scrape de teselas) y usar la clave ahí es riesgo para la clave del proyecto.
  Proveedor: OSM (libre, con uso razonable + atribución), MapTiler, Mapbox, HERE, ESRI (satélite).
  Decisión de producto y licencia, documentada en `docs/tft-tiles.md`.
**Pendiente: E2.**
- [ ] **P5 — rutas de OSM pintadas con el sistema actual** — **la parte de pintado está en código** (`core/OsmRoute.kt`, 11 pruebas JVM); `[hardware]` pendiente
  `KoveState.routeEnvelope` + `TftRoutePaint` + `MapRouteOverlay`. Un router OSM (OSRM/Valhalla, con
  bicis) responde `GeoJSON`/`polyline`/`GPX` de caminos que Google no gestiona; decodificar a
  `List<LatLng>` y pintar la línea azul, el `sleeve`, el `trail`, el `▲` y el encuadre
  (`MapCentre.frameOf` + `KoveState.routesFrame`) ya existe, y `GpxKml` (GPX/KML) también. La pintada
  no necesita licencia nueva. **La guía no la da el SDK**: `Navigator` exige renderizar en `GoogleMap`.
  - **Hecho**: `OsmRoute.decode(text, name)` elige el formato por el texto (`type`+`coordinates` →
  GeoJSON con `[lon,lat]`; `<` → `GpxKml` (KML/GPX); demás → polyline con `precision` 5/6, y
  `polyline6` en el nombre manda la precisión de 6 dígitos). `polyline` decodifica con `deltasOf`
  (un solo decodificador, el que la prueba imprime) y `publish` escribe `KoveState.routeEnvelope` y
  levanta `KoveState.routesFrame` con margen corto. `GpxKml.importFrom` enruta el texto no-XML a
  `OsmRoute`, y `MainActivity` acepta `application/geo+json` y `application/json`, así que
  *Importar ruta* lee `.geojson` / `.polyline` / `.txt` junto a `.gpx` / `.kml`, y la fila vive en
  `RouteStore` (`rememberCoord`) bajo *Limpiar rutas*. Hallado en la prueba: **el `LatLng` del SDK
  recorta la latitud a ±90**, así que una precisión mal elegida se ve como una ruta en el polo.
  - **Pendiente `[hardware]`**: ver la línea de OSM pintada en la TFT con el mirroring en marcha, y
    el encuadre de una curva que rodea la ciudad.
  **Pendiente: A24.**
- [~] **P6 — guía OSM con pasos propios** `[hardware]` — **el núcleo de la guía está en código y
  probado en JVM, y la puerta Android está escrita** (`core/JsonSmall.kt`, `core/OsmSteps.kt`,
  `core/OsmGuide.kt`, `core/OsmVoice.kt`, `nav/OsmRouter.kt`, `nav/OsmNav.kt`, `core/OsmRecalc.kt`;
  56 pruebas en 7 clases, 201 en total); el `[hardware]` queda pendiente, y la puerta física es la única
  forma de cerrar la tarea.
  `StepsDataService` + `TtsQueue` + `CameraMirror`. Router OSM con `steps` (OSRM `steps=true` /
  Valhalla) → maniobra, distancia, tiempo en tarjetas del panel y TTS, cámara `heading-up`,
  recálculo con `RouteStore`. Navegación propia sin SDK, con la ruta pintada por la app y visible
  con la pantalla apagada.
  - **Hecho (JVM, sin Android ni red)**:
    - `JsonSmall` — lector JSON estricto (el `org.json` es de Android y no se puede probar en JVM).
      Cadena sin terminar, carácter de control dentro de la cadena, texto pegado al final del
      documento, anidado de más de 40 niveles, número malo → `null`: **una respuesta cortada de la
      red no se publica como carretera**, y el log dice la razón, no un crash.
    - `OsmSteps.decode` — `code`/`routes`/`legs`/`steps` de OSRM, con `maneuver` (`type`/`modifier`/
      `exit_count`) y `name`/`ref`/`destinations` al nivel del paso; Valhalla (`slight_left`,
      `continue`) se lee con la misma tabla. La línea completa es la unión de las geometrías de los
      pasos **sin el punto que comparten dos pasos**: un segmento de 0 m es un rumbo 0, y la cámara
      heading-up mira al norte en cada giro. `code` que no es `Ok` (`NoRoute`, `NotFound`), `legs`
      vacías, `steps` vacías y HTML de un 502 → `null`.
    - **La respuesta real de OSRM está en la prueba** (`app/src/test/resources/osrm-valladolid-trim.json`, Valladolid → Madrid, `routed-bike`, HTTP 200, `code: Ok`, 416 pasos, 207.892 m,
      recortada a 13 pasos + llegada, 4.785 m declarados): el decoder lee **14 pasos** y el
      odómetro de cada paso cierra sobre la distancia que el router publicó
      (`4.785` = suma de las geometrías, medido, no supuesto), la geometría de cada paso
      empieza en su propio `maneuver.location` (paso 12: 41,702230,-4,759210 vs location
      41,702232,-4,759208) y su longitud es el `distance` del paso (3.478 km vs 3478 m), así que
      **`geometries=polyline` es de 5 dígitos** y `OsmRouter` decodea con 5 (2026-11-20).
      Con 6 la línea queda a 1/10 (0,55 km para los 4,8 km del fixture) y el rider real
      (41,70,-4,75) está a >100 km de la línea: la guía no sale del paso 1, y la pantalla pintada
      no muestra carretera. El decoder **no adivina escalas**: un servidor que responda
      `polyline6` se pide con `polyline6`, y el host es un pref.
    - **El perfil de bici de `routing.openstreetmap.de` responde las rotondas sin `exit_count`**
      (medido en España), y la salida de la rotonda es su propio paso `exit roundabout`: el texto
      es `Sal de la rotonda en <ref|nombre>` (el paso real dice `Sal de la rotonda en Avenida
      Pernalta`; con `ref` `VA-900` y nombre vacío, `Sal de la rotonda en VA-900`), el icono es el
      de rotonda (**8**), no la derecha brusca que da un `turn` genérico. La rotonda sin número
      dice `En la rotonda, ...` y el `onto` prefiere el nombre a la `ref` (así lo mide la réplica).
    - **La trampa de los escapes `` está probada**: leer el texto crudo del fixture con regex
      deja al decoder dos caracteres por escape, y la línea de 62 m se convierte en 5.377 km. La
      prueba lee la geometría con `JsonSmall`, que es la puerta del router, y la longitud medida
      vuelve a 62 m. Ninguna lectura de la respuesta es sobre el texto sin desescapar.
    - Iconos Kove (el `icon` del NAVI JSON, puerto 17818): **1** izquierda brusca, **2** derecha
      brusca, **3** izquierda leve, **4** derecha leve, **7** cambio de sentido, **8** rotonda,
      **11** destino, **0** nada. No son los enteros del SDK: un paso OSM no tiene maniobra Google.
    - Palabras en español, **una sola función para la tarjeta y la voz** (el rider nunca oye un
      texto que la tarjeta no muestra): `Gira a la derecha en Calle de Beta`, `Al final de la calle,
      gira a la izquierda`, `Gira levemente a la derecha`, `Haz un cambio de sentido`, `En la rotonda,
      toma la salida 2 en Aparcamientos de Gamma`, `Coge la salida a la derecha hacia Barcelona`,
      `Mantente a la izquierda`, `Continúa por C-310`. La calle es la única palabra de carretera; `ref`
      y `destinations` entran cuando no hay nombre (el caso de la autovía).
    - `OsmGuide.guide(plan, lat, lng)` — la guía de 1 Hz: proyección con `RoadPois.projectFull` (el
      **mismo** km de la barra de progreso y de los radares, no una segunda proyección), paso que se
      conduce, y **el maniobra del paso siguiente** (OSRM pone el maniobra al START del paso: decir el
      del paso actual es decirle al rider el giro que ya hizo), metros al maniobra, km y minutos que
      quedan (la fracción del paso actual + los pasos de delante), rumbo de la línea, `offRoute` con
      el **mismo 1 km** de `RadarWatch`, y `ARRIVED_M = 15` para no decir "llega" 40 m antes del sitio.
    - `OsmVoice` bandas, y su memoria: **400 m** `En 300 metros, gira...` (redondeado a centenas: el
      rider no puede usar `En 337 metros`), **120 m** la maniobra + **vibración** (7 s a 60 km/h, con
      guantes y el móvil en el bolsillo), **150 m** `Llega a tu destino`, y `Estás fuera de la ruta`
      **una vez por salida**. Cada banda de cada paso se dice **una vez por ruta** (la memoria es por
      índice de paso, así dos giros de la misma ruta tienen sus dos llamadas cada uno), y `reset()` al
      cambiar de plan. La banda más cercana gana: a 110 m el rider no oye `En 100 metros` después de
      oír el giro.
    - `OsmFixtures` construye las respuestas del router **desde puntos**, con las distancias medidas
      por `RoadPois.km`, y el codificador de referencia de polyline 5/6 (la cadena que
      `OsmRouteTest` ya fija), así que el odómetro de `distance` y el de geometría son el mismo número
      por construcción: una prueba que no puede distinguir un paso malo de uno bueno no es una prueba.
    - `OsmGuide.tbtOf` publica el payload que las tarjetas **ya** leen (`TbtInfo`, `maneuver = -1`
      porque una ruta OSM no tiene maniobra del SDK; el icono Kove va directo en el NAVI JSON, no por
      `koveIcon(-1)`).
  - **Hecho (puerta Android, 2026-11-20, código y pruebas JVM verdes; la pantalla Kove pendiente)**:
    - `nav/OsmRouter.kt` — la petición al router es una sola URL: **`lon,lat`** en la lista de
      paradas (el bug clásico de OSRM es mandar `lat,lon`, que contesta una carretera que empieza
      en el agua), con `steps=true`, `overview=full` y `geometries=polyline` (la línea completa en
      el forma de 5 dígitos que `OsmSteps.polyline` lee). `urlOf` es función pura, así que el orden
      está fijado en JVM (`OsmRouterTest`, 5 pruebas). El servidor es un pref
      (`MainActivity.KEY_OSM_HOST`), así que un router propio es la misma puerta que el público.
      La respuesta que no es `200`, la que no es JSON legible y la que no tiene pasos escriben
      `KoveState.osmPlan = null`: **un 502 de HTML no se publica como carretera**.
    - `nav/OsmNav.kt` — el latido de 1 Hz: `OsmGuide.guide` con la posición road-snapped, la
      tarjeta en `KoveState.tbt` (`OsmGuide.tbtOf`), la proyección en `KoveState.osmGuidance` (el
      `bearing` de la cámara), y las bandas de `OsmVoice` con la memoria por paso. La voz es su
      propia `TextToSpeech` con `QUEUE_ADD`: **la frase del SDK en el aire no se corta**, y la
      vibración es la misma puerta del radar (300 ms). La voz de guía off (`KoveState.voiceGuidance`)
      calla la frase y la escribe en el log, así que el rider ve lo que se dijo y cuándo.
    - `NavCoordinator.sendTbtNow` — el mismo latido que el radar y la Kove: `OsmNav.tick` entra en
      `sendTbtNow`, y el icono del NAVI JSON es `OsmGuide.icon` con la guía del router encendida
      (`maneuver` es -1: una carretera que Google no calculó no tiene maniobra del SDK).
      `startOsmRide` levanta el latido sin SDK (el SDK no tiene ruta que guiar), y `stopNavigation`
      para la guía del router con `■`.
    - `MapPreviewRoute.startGuidance` — `Seguir` es la puerta: con la guía del router encendida
      arranca `OsmNav.start(plan)` + `startOsmRide()`, y sin plan pedido se pide el camino y la
      puerta se toca otra vez (una guía sin pasos no tiene maniobra que decir).
      `waypointsOfRoute` salta la parada sin coordenadas y lo escribe en el log.
    - `MapPreviewActivity` — `Calcular` pide también el camino al router con las paradas actuales
      **solo** con la guía encendida, y el lazo de cámara `osmCam` pone la cámara
      **heading-up** con el `bearing` de la carretera proyectada, manteniendo el zoom del rider.
      `OsmSteps.publish` publica la línea como `KoveState.routeEnvelope`, así que el pintor
      (`MapRouteOverlay`), el pintor de la TFT (`TftRoutePaint`), el encuadre (`MapCentre.frameOf`) y
      `KoveState.routesFrame` leen la misma carretera, sin licencia nueva.
    - `KoveState` tres Flows nuevos (`osmPlan`, `osmGuidance`, `osmGuiding`) y `osmRouterHost`; el
      interruptor **Guía OSM (router)** vive en la forma Ajustes (`ajustes/osm-guide`, puerta sólo
      del móvil: la TFT nunca dibuja el menú, y `ring-keys.ps1` no escanea `ui/PhoneUi.kt`), con la
      línea del servidor y la elección persistida (`MainActivity.KEY_OSM_GUIDE`).
  - **Hecho (2026-11-20, separar el interruptor de la guía en marcha)**: `KoveState.osmGuiding` es el
    interruptor de Ajustes y `KoveState.osmRiding` es la guía en marcha. Con `osmGuiding` encendida el
    rider toca `■` y `Calcular`: el ajuste queda encendido (`Calcular` sigue pidiendo el camino), pero el
    latido, el lazo de cámara de `MapPreviewActivity` y el icono del manillar leen `osmRiding`, que
    `OsmNav.start` levanta y `OsmNav.stop` baja. Con la bandera única, `■` dejaba la guía parada y la
    bandera encendida: la cámara seguía mirando la carretera de una guía parada, y `Calcular` pedía al
    router una ruta que el rider no estaba guiando. `startOsmRide` se llama antes de `OsmNav.start`
    para no crear un estado transitorio (`stop` baja `osmRiding`).
    commit: `e4bfb10`
  - **Hecho (2026-11-20, el recálculo fuera de la ruta)**: `core/OsmRecalc.kt` es la regla y
    `OsmNav.tick` es el latido que la ejecuta. Detectar no es recalcular: `OsmGuide.offRoute` (el mismo
    1 km de `RadarWatch`) avisaba, y la guía seguía dando las palabras de una carretera que el rider ya
    no sigue, con la TFT pintando la línea vieja. La regla: **8 s sostenidos** fuera de la línea antes de
    pedir (`OFF_S = 8`), y **no se repite en 120 s** (`REASK_S = 120`) porque el hotspot del manillar es
    la batería de la moto, que es la batería de la app. La nueva petición **empieza en el rider**: primer
    waypoint la posición, luego las paradas **por delante** en el orden de la ruta (proyectadas sobre la
    línea; las de detrás caen, y la parada bajo el rider cae porque su primera pierna es 0 m), y **el
    destino se mantiene** aunque su proyección caiga fuera de la ventana corta de 0,3 km (la ventana
    corta es lo que se recalcula, no lo que se pide). Un 120 s sin recalcular es la regla de que la
    posición de un stop **no** es el centro de la cámara en la guía OSM. La memoria es por **ticks de la
    guía**, no por reloj del sistema: `tickSecs` cuenta el latido de 1 Hz, `start(plan)` borra la memoria,
    y la **firma del plan** (`steps:metros:first:last`) abre memoria nueva, así una carretera paralela a
    2,5 km al este (mismos pasos, mismos metros, mismos giros, extremos distintos) es un plan nuevo y no
    se le aplica el throttle del plan viejo. 9 pruebas JVM (`OsmRecalcTest`): el latido no pide hasta
    sostener, no repite en 200 s, el rider entra primero, las paradas de detrás caen, el destino se
    mantiene, la firma cambia, la guía nueva borra la memoria y no se salta el primer latido.
    commit: `6bb2f1c`
  - **Pendiente `[hardware]` de la cámara: la posición del rider es el centro** — con la guía del router
    en marcha, `MapPreviewActivity` `osmCam` pone la cámara heading-up con el `bearing` de la carretera
    proyectada, y `updatePosition` del SDK no se ejecuta (el SDK no tiene ruta que guiar): **la cámara no
    sigue al rider solo con la carretera en pantalla**. Hay que medirlo en la Kove, con la guía en marcha
    y la pantalla apagada.
  - **Pendiente `[hardware]` de la voz, la vibración y el recálculo: la puerta está bloqueada por el
    keyguard, no por el código.** El móvil quedó bloqueado con clave a mitad de la sesión de 2026-11-20
    (`isKeyguardShowing=true`), los taps siguientes cayeron en el keyguard, y la respuesta 200 del router y
    el arranque de `Seguir` siguen sin medirse. Hacen falta los dedos del rider.
  - **Medido en el móvil, sin la bici (2026-11-20, `tmp/device/2026-11-20-osm/notes.txt`)**: la
    tarjeta de Ajustes está en pantalla y persiste (`GUÍA OSM (ROUTER)`, `router: …`), el TTS de la
    guía se crea al arrancar (`guia-osm: TTS lista (es-ES)`), y `Calcular` con la guía encendida pide
    el router **a la vez** que barre las 4 sondas del SDK. El servidor público respondió **403** al
    `User-Agent` de Java (`router: el router respondió 403`), así que la petición se manda con
    `User-Agent` de la app (`5e7def5`). Hubo respuesta HTTP: la petición **llega** al servidor, y la
    puerta de red (los datos del móvil, con el hotspot de la Kove sin internet) sirve para el router.
    El móvil quedó **bloqueado con clave** a mitad de sesión (`isKeyguardShowing=true`) y los taps
    siguientes cayeron en el keyguard: la respuesta 200 y el arranque de `Seguir` siguen sin
    medirse.
  - **Pendiente `[hardware]`**: la guía de una carretera que Google no calcula en la pantalla Kove
    con la pantalla apagada (modo pintado), TTS + vibración, el recálculo después de 8 s sostenidos
    fuera de la línea, y la línea OSM visible bajo el mirroring.
  **Pendiente: A22 y E1.**
  commit: guía OSM: el núcleo de la guía en JVM (lector JSON estricto, pasos de OSRM con iconos
  Kove y palabras en español, guía de 1 Hz con el maniobra del paso siguiente, bandas de voz
  400/120/150 con memoria por paso); 43 pruebas nuevas, 176 verdes
- [ ] **P7 — un solo motor de mapa (la misma pantalla en los dos sitios)** `[hardware]` — decisión.
  Motor único: teléfono y TFT pintan la misma fuente con la misma cámara (`CameraMirror`), cache una,
  ruta encima. Con proveedor con licencia es legal. Con Google: mover el teléfono a osmdroid + tiles
  deja el SDK de Navegación fuera de la pantalla (licencia/riesgo de clave); hay que decidir si el SDK
  se queda sólo para guiar.
**Pendiente: E3.**

2026-11-22 · [hardware] P0 pintado con el móvil apagado: la cámara del panel y la oreja del QXS-001

El rider lee dos síntomas con la pantalla del móvil apagada: **la TFT parpadea (sale el gráfico y se va
a negro)** y **el mando no manda**. La sesión de 21:57:47 dentro del hotspot `CQKY_82a8c83a3`
(`tmp/field/2026-11-22-tft-frozen2/notes.txt`) los firma:

- El enlace está vivo: `svc: 3 puertos TFT listening en 192.168.10.2` (bind de una sola vez, sin
  `EADDRINUSE`), `TCP: TFT control connected`, `control handshake done`, `TCP: TFT video connected`,
  `svc: TFT opened the video port`, y el latido `vídeo=true` con `bytes` subiendo
  52 KB → 121 → 175 → 237 → 300 → 334 KB, `frames` 38 → 121, `frames GL` 5 → 19, `último pintado 2-6 ms`,
  `gl ok`.
- El pintado no tiene cámara: `svc: modo pintado: ... · zoom 0,0 · espejo=false` y
  `pintado: ... teselas 0 en memoria (0 MB) · conexiones 0 de 3 · cola 0 · pantalla 0 · z 0 ·
  última tesela ninguna · sin fallos`. El motor de teselas nunca arrancó, porque
  `TftFrameSource.needsPaint()` mira `CameraMirror.panelCam` (`cam == null` → no request, no teselas, no
  panel dirty), así que el encoder recibió ~2,4 frames/s en vez de los 10 del bucle. **El parpadeo es la
  bombilla a tirones**: el gráfico llega, la siguiente frame no existe, el descodificador se queda sin
  stream, y la pantalla de la moto vuelve a negro.
- La causa es el chip `espejo de cámara` (`KoveState.mirrorOn`, `KEY_MIRROR`), apagado a las 20:12 y
  arrastrado por la preferencia a la sesión de las 21:57: `publishPanel` salía por el gate, `panelCam`
  se quedó `null`, y `panelLocation` exigía `owner == OWNER_PANEL` con el teléfono despierto. El
  `tools/png-probe.py` de `tft_service.png` lo midió: banda superior `(20,27,34)`, columna de tejas
  `(26,36,43)`, **área del mapa `(26,33,39)`**, ruta 0,05 %, chevron 0,0 % — panel pintado, mapa vacío.
  El arreglo: `publishPanel` publica la cámara del panel **siempre** (es la cámara que pinta el pintado),
  el empuje al teléfono va en `panelPushesPhone(mirrorOn, owner)`, y `TftPaintPanel.seedCamera()` pone el
  rider con zoom 16 al arrancar el pintado, con la línea `el panel pinta su propia cámara en el rider
  (zoom 16,0)` para el comprovador.
- La oreja del mando: **el servicio de accesibilidad no está conectado** (el log entero no tiene ni una
  línea `servicio de accesibilidad conectado`, `KoveState.accessibilityGranted` en `false`), así que la
  escucha `onKeyEvent` de unidades re-mapeadas a DPAD/ENTER está muerta. Y en los 86 segundos de sesión
  no hay **ni una** línea `mando:` de teclas, con la sesión de media viva
  (`sesión de media creada desde el servicio: a la escucha del QXS-001`,
  `servicio de sesión de media vivo: KoveNav reclama los botones` a las 21:57:48). Con la pantalla
  apagada no hay ventana con foco, y el teléfono no despierta con las teclas del QXS-001
  (`dumpsys input` lo marca `IsWaking: false`); las teclas sólo llegan al teléfono **despierto**. La
  pregunta del rider (¿permisos de accesibilidad?) es sí para la escucha de teclas re-mapeadas, y el
  teléfono lo dice en la pantalla: `KoveState.qxsKeys` + la fila `Mando QXS-001` en Ajustes, con el
  estado `sin teclas: el mando sólo suena con el móvil encendido` y `última tecla ... por la sesión de
  media` / `por la ventana (el móvil estaba encendido)`.
- Guardias escritas: `startEspejo` mira `projData` **antes** de `stopPintadoPath()`, para que cada
  `ACTION_SCREEN_ON` sin aceptación no pare la bomba de frames (`encoder.stop()` +
  `startAppPaint()` reconfiguran el encoder, el socket de vídeo de la TFT se cae, y el parpadeo entra);
  la línea `el espejo necesita la aceptación del móvil ...` queda escrita una sola vez.

Prueba en la moto (obligatoria, `[hardware]`): dentro del hotspot, `Iniciar mirroring`, y leer en el log
`3 puertos TFT listening en 192.168.10.2` + `TFT opened the video port`. Con el chip de cámara **apagado**
y el teléfono despierto: `el panel pinta su propia cámara en el rider (zoom 16,0)`,
`mapa: teselas en pantalla: z16 ... pintadas ≥ 6`, `bytes` subiendo, la TFT pintada sin parpadeo. Con el
chip encendido: `▲▼◀▶` mueven el mapa de la TFT en <1 s con `publicación→red N ms · escritura TCP N ms`.
Con el teléfono en el bolsillo y la pantalla apagada: `▲▼◀▶` llegan por la media sesión
(`mando: sesión: código 87 ... capturada=sí`) y la TFT se mueve; si el log no tiene ninguna línea
`mando:`, el teléfono estaba dormido y la fila `Mando QXS-001` lo dice.

commit: la cámara del pintado existe con el espejo de cámara apagado (publishPanel, panelPushesPhone,
seedCamera, el panel sigue al rider); la oreja del mando se lee en Ajustes (KoveState.qxsKeys + la fila
Mando QXS-001); startEspejo no desmonta el pintado sin la aceptación de captura.
**Pendiente: A4, A5, A6, A7, A21.**

2026-11-23 · [hardware] El aviso de `● largo` se pinta en la Kove, no sólo en el Toast del teléfono

El rider lo lee: **los avisos de cambio de modo del mando no se muestran en la TFT, no se muestra el
toast**. La puerta `RemoteControlManager.switchMode` escribe `modo UI (foco en los controles)` /
`modo mapa(zoom)` / `modo mapa(paneo)` en el log y manda las palabras al `toast` (`KoveNavApplication`
instala el `Toast` del teléfono). Con el móvil en el bolsillo no hay teléfono, y la línea que la TFT
pinta vivía **dentro** de la puerta del anillo: `TftPanelRing.paintRing` salía por
`ringLive(mode, activeOwner)`, y `ringLive` es `false` en la pantalla del mapa para los dos modos mapa
(`mapScreenOf("map")` y `mapScreenOf(OWNER_TFT)` son verdaderas, `mapa(zoom)`/`mapa(paneo)` no pintan
anillo). La pulsación que entra en modo mapa(zoom)/mapa(paneo) dejaba la Kove muda: el anillo se apaga
(es correcto), y el aviso se apagaba con él.

El arreglo queda escrito en `TftPanelRing.paintRing`: la línea del modo se dibuja **antes** de la puerta
del anillo, con las **mismas palabras del Toast** (`RemoteControlManager.modeToast()`, ahora `internal`,
una sola fuente para el teléfono y la Kove: `Modo UI: ▲▼◀▶ mueven el anillo · ● acciona`,
`Modo mapa(paneo): ▲▼◀▶ mueven la cámara · ● nada`, `Modo mapa(zoom): ▲▼ zoom · ◀▶ nada · ● centrar y
voz`), y en modo UI añade el dueño de `●` (`· ● en la TFT` / `· ● en el móvil`), que es lo que la línea
de la Kove ya decía. El anillo, la palabra de la teja y la página de la sección siguen debajo de la
puerta. El panel se invalida solo al cambiar el modo: `TftPanelOverlay` y `TftRemoteUi` tienen
`RemoteControlManager.mode.collect { invalidate() }`, así que la pulsación ensucia el panel,
`needsPaint()` responde y el frame sale al encoder.

`ModeToastLineTest` (3 pruebas, 291 verdes, `docs/testing.md`): las tres palabras existen, los dos modos
mapa no son ring-live en la pantalla del mapa, y el ciclo de `● largo` recorre los tres modos.

Prueba en la moto (obligatoria, `[hardware]`): `● largo` en el manillar, con la TFT mirando el mapa. En
la Kove debe leerse la línea de las tres palabras del modo, en los tres modos, y el anillo debe aparecer
sólo en modo UI. Con el móvil en el bolsillo, la línea se sostiene; con el teléfono encendido, el Toast
del teléfono y la línea de la TFT dicen lo mismo.

commit: el aviso de ● largo se pinta en la Kove antes de la puerta del anillo, con las palabras del Toast
de una sola fuente; ModeToastLineTest, 3 pruebas. **Pendiente: A20.**

2026-11-23 · [hardware] Las tarjetas del pintado pagan la banda de la Kove: la línea mide su raíl, las
capas viven arriba, la carta de ruta tiene el 35 %

El rider lo lee: **el formato de la TFT difiere mucho de la pantalla del móvil; los paneles se ven
grandes y se tapan entre ellos**. Las tres tapas eran números de layout, no la escala de las letras:

- la carta de la línea de progreso llevaba `weight = 1` y estiraba la banda entera de 640 px, pintando
  encima de la carta de ruta;
- la carta de capas estaba anclada abajo a la derecha con `PANEL_W - PANEL_INSET` de ancho, y la carta de
  ruta, abajo a la izquierda, paga el mismo ancho: en 600 px de banda las dos se montaban;
- la carta de ruta no tenía tope, el teléfono la limita con `heightIn(max = cardH)`, `cardH =
  maxHeight * 0.35`.

El arreglo vive en `mirror/PanelBand.kt` y `TftPanelOverlay`: la carta de línea paga el raíl medido del
teléfono (`BAR_ROW × MAX_PANEL_MARKS` + dos filas `KoveSp.META` + dos `SM`), la carta de capas entra en
la banda de arriba (`Gravity.TOP | END`, el ancho de la banda menos los márgenes del teléfono), la carta
de ruta paga el 35 % de la banda, y la columna de tejas y la píldora pagan la **altura medida** de la
carta de capas (`applyBandOffsets`), la misma regla del teléfono con `MapTopBand.SLOT_PANEL` medido.
`PANEL_SCALE = 0.7` no se toca: el suelo de las letras (1,5 mm) es la lectura del campo.

`PanelBandTest` (5 pruebas, 296 verdes, `docs/testing.md`) clava la columna de tejas, la carta de línea,
la guía + la carta de ruta, el empuje medido y el suelo de la letra.

Prueba en la moto (obligatoria, `[hardware]`): `🗺` abre la carta de capas arriba y las tejas bajan; `🛣`
abre el bloque dentro de la carta de ruta, abajo, sin tapar la carta de radar; en guía, la carta de línea
tiene la altura del raíl y la carta de ruta queda visible debajo; el `tools/png-probe.py` con `🗺` y `🛣`
abiertos no debe ver cartas montadas.

commit: las tarjetas del pintado pagan la banda, la línea mide su raíl, capas arriba, ruta el 35 %, tejas
y píldora pagan la carta medida; PanelBandTest, 5 pruebas. **Pendiente: A11.**
