# Cache de teselas, dos motores, la puerta `A` y la cola de prefetch (`TftMapSource`, `MapPrefetch`)

La vía de teselas es la vía del **camino pintado**: el motor vive en `startPintado`, y `A` entra con el
pintado vivo **con el móvil encendido o dormido** (`KoveState.tftPath`). Con el camino espejo el motor está
parado: la TFT espeja la pantalla del teléfono, la app no compone cuadro, y la cola se vacía con la línea
`el motor de teselas espera`. La regla cambió el 2026-11-28: `A` entraba sólo con la pantalla dormida, y el
pintado con el móvil encendido se quedó en `teselas 0 en memoria · z 0 · conexiones 0` (la carta de la moto
negra). La rama encendida del dispatcher (una sola conexión `main`, secuencial, cola vaciada) estaba escrita
para llenar la pantalla encendida con una conexión; **sale del código** con la puerta nueva: el pintado llena
la pantalla por los 3 workers, y la meta de velocidad no se cambia.

La ventana visible tiene prioridad sobre el prefetcho: se protege su rejilla en memoria y cada nueva
petición sustituye la cola pendiente por las teselas visibles primero. El límite de 24 MB se mantiene;
si la propia pantalla lo supera, se expulsan también teselas visibles por orden LRU. La rejilla solicitada
usa el centro medido de la pintura, no el centro geométrico. Una tesela aún no descargada puede seguir
dejando un hueco hasta que llegue.

Las teselas visibles se unen primero en una imagen sin rotación y la rejilla se desplaza y gira
como una sola pieza. La posición de la rejilla y la ruta se calcula respecto a la cámara antes de
convertirla a `Float`, conservando precisión subpíxel; el giro aplica filtrado bilineal. El mosaico se reutiliza mientras no cambien
la rejilla, la capa o las teselas visibles; ocupa memoria adicional a la caché de 24 MB.
La ausencia de costuras y la fluidez siguen pendientes de comprobar en la TFT física.

## El proveedor de teselas está decidido: las teselas de Google se quedan

- El rider quiere el mapa de Google (el teléfono enseña Google, la Kove tiene que enseñar el mismo
  aspecto), así que `TftMapSource` sigue pidiendo teselas a `mt1.google.com`.
- La consecuencia está escrita: **no hay cache compartida** — la cache del SDK del teléfono y la cache
  de la TFT son dos almacenes, y una tesela vista en el teléfono no está en la cache de la TFT. La vía
  de velocidad es `A` (paralelo, puerta del camino pintado) + `P2` (la cola de prefetch), no un solo
  servidor.
- **Dos caches existen porque dos motores existen**: el mapa del teléfono es el `GoogleMap` del
  Navigation SDK (`MapPreviewActivity`, cache privada del SDK, sin ficheros `z/x/y`), y la TFT pinta
  desde `mapcache/tiles` (`TftMapSource`). Encendido, la TFT enseña la ventana del SDK (espejada), no
  la cache de teselas. Compartir la cache exige que las dos superficies pidan las mismas teselas
  `z/x/y` a un servidor licenciado.
- **El riesgo de licencia del servidor de teselas es conocido y aceptado**: la clave de Maps no cubre
  `mt1.google.com/vt` (la Console no tiene producto de tile-scraping), así que la vía de teselas está
  fuera de la superficie licenciada. La mitigación que la app conserva: teselas de escala 2, cache de
  disco, `MAX_MEM_BYTES`, la puerta del camino pintado, y ninguna redistribución. Un proveedor
  licenciado (OSM/MapTiler/Mapbox/HERE/ESRI) es la puerta que haría legal una sola cache; queda abierta
  como decisión de producto (`TODO-mando-ui.md` P4/P7), **no** como la vía actual.

## `A` (fetch paralelo) entra con el camino pintado vivo, duerma el móvil o esté encendido

- `PARALLEL = 3` workers, cada uno con su `Conn` (socket atado a los datos del teléfono **antes** del
  `connect`, TLS con SNI, `keep-alive`, `Content-Length`), y la cola es una `LinkedBlockingQueue`
  llenada **centro primero**.
- **La puerta de `A` es `KoveState.tftPath == pintado`** (`TftMapFetch.workerLoop`), y no la pantalla: el
  pintado compone su cuadro con el móvil encendido, y ese cuadro necesita teselas. El dispatcher escribe la
  línea del camino una sola vez por camino (`el motor de teselas espera` / `el pintado está vivo: el motor
  pide con el móvil encendido`), y con el espejo vacía la cola.
- Una lectura fallida cierra **esa** conexión, no las otras; `stopFetching()` las cierra al parar el
  mirroring o al cambiar de camino, y la línea del log lleva
  `conexiones N de N (pintado vivo, móvil encendido: en paralelo / pintado vivo, móvil apagado: en paralelo /
  espejo: el motor espera) · cola N · pantalla N · pintadas N de N · última red N ms` para
  `tools/bench.ps1` / `tools/fps.ps1` / `tools/tft-bank.ps1` (la herramienta clasifica por la palabra
  `encendido`/`apagado` de la propia línea, y el espejo no entra en ninguna de las dos columnas).
- **La deuda de la pantalla se cierra una vez** (2026-11-26, C2): el motor guarda las teselas que la
  pantalla compró, el instante de la petición y la rejilla, y cuando la última entra en memoria escribe
  `mapa: pantalla entera en N ms · pintadas 10 de 10 · z16 tx208..211 ty133..136 · capa m`. Es el número
  que desarrolla `pantalla nueva entera < 1,5 s` y `paneo rellena 4 teselas < 300 ms`. Se cierra en la
  secuencia del encendido (tile a tile) y en cada worker del apagado, así que la vía medida es la que se
  usa en la campo. El `pintadas` de la línea de cambio de rejilla se escribía cuando la pantalla era nueva
  (vacía por definición), así que muestrearlo daba `pintadas 0` en la mitad de las lecturas y la meta
  `p50 >= 6` era ruido: se lee del latido (`pintadas N de M`), que es el estado estable.
- El coste de campo medido que la motivó: `última red 318 ms p50`, 482 ms p90, 2133 ms máximo,
  6–10 teselas por pantalla con **una sola conexión** → 2–4 s de mapa vacío al panear. Las metas
  (centro < 300 ms, pantalla nueva < 1,5 s, paneo rellena < 300 ms, teselas pintadas p50 ≥ 6,
  `frame ms` p90 < 13, KB/s entregados p50 ≥ 60) y los comandos de medida están en `docs/testing.md`.
- **Prueba física requerida**: los números se cierran en la Kove con la moto encendida y
  `Iniciar mirroring`, no en el banco.

## La puerta apagada se abre con el timeout de pantalla, no con `KEYCODE POWER`

- En este Xiaomi `24117RN76E`, `KEYCODE POWER` duerme la pantalla 1,7 s y MIUI la despierta: `dumpsys power`
  queda `mLastSleepReason=power_button` con `mWakefulness=Awake`. Y con el teléfono en el USB,
  `mStayOn=true` (`settings global stay_on_while_plugged_in = 15`) **fuerza Awake**. Las dos sesiones del
  2026-11-23 (`bank2`, `bank3`) terminaron Awake, así que `A=paralelo` y `cola > 0` nunca se midieron: la
  letra `A` no estaba cerrada, y el veredicto `pintadas p50 < 6` de la herramienta era la puerta, no la moto.
- `tools/tft-bank.ps1 -Asleep` pone `stay_on_while_plugged_in 0` y `screen_off_timeout 15000`, y **espera sin
  tocar el teléfono**: un `input` es actividad de usuario y re-arranca el timer de pantalla, así que la espera
  solo lee `dumpsys power`. **La puerta se lee como `Dozing` o `Asleep`**: en Android 15 de este Xiaomi el
  reposo se informa `Asleep`, y `Dozing` sólo aparece en la transición (`bank4` la vio a los 48,8 s, y
  `bank4b` se quedó esperando con `espera -1 s` porque el banco sólo aceptaba `Dozing`).
- **El USB se cae con la pantalla**: durante toda la ventana dormida `adb` responde `device offline`, y
  vuelve al despertar (`adb volvió en 0 s`). Por eso **los pans se arman dentro de la app**
  (`ACTION_PAN_ARM` con `delay_s`, `pans`, `step_s`): el receiver suelta cada pan en el handler del proceso
  sobre `KoveRuntime.panel` (el panel del servicio en modo pintura), y el banco **no toca el teléfono durante
  la ventana**. La ventana la certifica el propio Android (`mLastSleepReason=timeout`,
  `mLastSleepTime`→`mLastWakeTime`, meta `dormido >= 5 s`). Los dos ajustes se devuelven al final.
- Con la pantalla dormida, el `ACTION_SCREEN_OFF` llega al receiver del servicio, `KoveState.phoneAwake` se
  pone a `false`, y la puerta de la pantalla **escribe su línea sin cambiar el camino**
  (`MirrorScreenDoors.screenDoor`). El pintado entra por la puerta de entrar (el móvil dormido al arrancar el
  mirroring), y trae `seedCamera()` (la última posición, `z16,0`), los 3 workers, la cola y el prefijo. El banco
  mide la puerta real, no el receiver de banco.
- **La puerta `A` del pintado quedó medida el 2026-11-26** (`tmp/bench/2026-11-26-bank4c`):
  `gate apagado 273 latidos · conexiones 3 de 3 (móvil apagado: en paralelo)`, `red APAGADO p50 199 ms`,
  `pantalla entera p50 40 ms` con la cache del banco anterior en el disco, `pintadas` que pasan de `0 de 6`
  (justo tras el pan) a `6 de 6`. Y quedó una falla de la app: la cola llegó a **50** cuando
  `TftMapSource.fetchLoop` sólo encola con `queue.size < 40` — el prefijo no respeta el presupuesto.
- **La cola topa en 40, centro primero (2026-11-27, `QueueCapTest`)**: la pantalla entera a z alto pide
  50 teselas, y el dispatcher encola `cappedQueue(need, cached, queue.size, QUEUE_MAX = 40)` — las
  teselas que caen son los **bordes lejanos** (la lista `need` ya viene ordenada centro primero), y el
  pan siguiente los pide de nuevo. La caída escribe la línea: `mapa: cola topada en 40 · la pantalla
  pedía N · centro primero, los bordes caen y el pan siguiente los pide`. La deuda `pintadas N de M`
  (`markFilled`) sólo se cierra con la pantalla entera en memoria, así que la topada no marea la medida
  `pantalla nueva entera < 1,5 s`. El presupuesto queda fijado en la JVM (50→40, cached no consume
  presupuesto, cola llena no toma nada, room = 40 − cola).
  **Medido el 2026-11-27, el tope no se ejercita a z16** (`tmp/bench/2026-11-27-bank5/`): la pantalla
  pidió siempre 6 teselas (`p50 6 · max 6`), la cola nunca pasó de 9, y `mapa: cola topada en 40` no
  aparece en el log. El tope se ejerce cuando la pantalla pide 40+: el **encuadre de una ruta larga**
  (`Calcular` / `Enmarcar`, que cae a z bajo) y el anillo de `MapPrefetch` con `z = zoomInt+3` (hasta
  27 en la vecina, la fuente del `cola max 50` de `bank4c`). La tanda se lee sin moto y sin TFT, con
  Play Services, y es la que cierra **C4**.
- **La capa de teselas se repinta una vez por cámara, y la repetición es un blit (2026-11-27,
  `TileLayerCacheTest`)**: el banco midió `frame p90 16 ms` (meta < 13) con `teselas p90 30 ms` — en la
  ventana dormida la cámara está quieta entre pans, y cada latido repintaba las mismas teselas
  en el lienzo de software. `drawTiles` pinta la capa en un bitmap aparte, con la clave
  `layerKeyOf(lat, lng, z, capa, rumbo, memVersion)`: la misma clave es un blit; un tile que aterriza
  sube `memVersion` (dentro del `lock` de `putCached`) y la capa se repinta. La capa cae con la marcha
  (`stopFetching` la vacía y la recicla). La JVM fija la regla de la clave (repetición, tile que
  aterriza, pan, zoom, capa, rumbo).
  **Medido el 2026-11-27, la capa está arreglada** (`tmp/bench/2026-11-27-bank5/`, `-Asleep -Pans 3
  -Layer m -Grow`): `capa 1-3 ms` en todo el banco, `pantalla entera p50 1 · p90 38` (antes `p90 16`
  de frame con la cámara quieta), y la cache de disco no creció (1276 KB / 99 archivos antes y
  después: los 3 pans se resolvieron en disco, así que el pintado ya no calienta desde el disco).
  La meta **`frame p90 < 13` sigue abierta**, y el pico no es la capa ni las teselas: el peor latido es
  `frame 53 ms (panel 46 · teselas 3 · ruta 1 · capa 2)`, el primer frame pintado al apagar la pantalla.
  Ese `panel 46` es el `renderAll` + `measure` + `layout` + `draw` del **árbol entero** de la panel
  (`TftFrameSource.buildFrame`, la rama `panel.takePanelDirty()`). El arreglo es partir la panel en
  subcapas (tejas, anillo, cartas) y pagar sólo la subcapa que cambió; la medida es el mismo banco
  (**C5**).
  **El arreglo está codificado el 2026-11-27** (`core/PanelLayers.kt`, `PanelLayersTest` 12,
  `docs/tft-feed.md` § *La panel se pinta por secciones*): el paso de pintado tiene **firma por
  sección**, `measure` + `layout` se paga sólo cuando cambió una sección de geometría, el anillo se
  registra **por sección** (`PanelRing.beginSection`) y la línea de costes nombra las secciones pagadas.
  La medida que falta es la tanda del banco con la cache en disco (`panel` y las secciones del frame),
  y la tanda con `●` para ver que el anillo conserva las claves de las secciones que no se reconstruyen.

## La cola de prefetch (`core/MapPrefetch.kt`), en la cola detrás de la pantalla visible

- `MapPrefetch.plan` contesta el **siguiente latido** del mismo gesto: la vecina que el paneo revela
  (`MapProject.tileBox` crecido a `w*3`/`h*3` px — las esquinas giran con el `bearing`, así que la
  vecina de delante está dentro de la anilla), la capa `z-1` que un zoom out necesita, y el corredor
  de `KoveState.routeEnvelope` (la carretera que el rider sigue, muestreada por `budget`).
- Las claves son `"z_x_y_layer"` — **la clave de cache de `TftMapSource`** — así que `cached` y el
  contenido de la cola saltan lo que ya está contestado, y el plan va a la **cola** de la cola: centro
  primero intacto, un prefetch nunca retrasa la pantalla visible.
- `tilePx` se pasa, no se presupone: las teselas de la Kove son `tile * scale` (512 px a escala 2), y
  los índices de tesela de `MapProject` van en esa unidad.
- `TftMapSource.fetchLoop` mete el plan **por el mismo tope que la pantalla**: `queue.size < 40` abre la
  puerta, y el plan entra por `cappedQueue(plan, emptySet(), queue.size, QUEUE_MAX)`. El `budget = 40` de
  `MapPrefetch.plan` es **el plan, no el permiso**: encolar el plan entero sobre una cola de 9 da 49, y el
  banco lo leyó (`cola max: 51` en `tmp/bench/2026-11-27-bank7/`, meta `cola max <= 40`). La caída escribe
  `prefetcho topado en 40 · el plan pedía N · la cola ya tenía M · los bordes de la marcha caen`.
  Una cola, un tope. El plan corre **sólo con el teléfono dormido**: encendido, `fetchLoop` lee en
  secuencia en su conexión única y vacía la cola, así que el espejo encendido ni encola ni prefetcha.
- 5 pruebas (`QueueCapTest`): el tope se aplica a la pantalla centro primero, las teselas en cache no
  consumen presupuesto, una cola llena no toma nada, el hueco es el presupuesto menos lo encolado, y **el
  plan de prefetcho entra por el mismo tope** (plan de 40 sobre cola de 9 → 31, y la línea nombra lo que
  cae).
- 5 pruebas (`MapPrefetchTest`): la anilla excluye la caja visible, la capa `z-1` rellena la anilla
  corta (el plan mezcla capas — fijado, no presupuestado), las claves en cache no se encolan dos veces,
  el corredor del router está en el plan, y `z <= 2` no pide nada.
