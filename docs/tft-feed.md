# Alimentación de la TFT (`MirrorService`)

## Barras reservadas de la Kove 800X Pro

En el lienzo de vídeo de **600 × 1024 px**, `core/TftVisibleArea.kt` reserva por defecto **90 px
arriba** y **101 px abajo**, además de 32 px por lateral. Son estimaciones sobre la foto de campo
del 10-12-2026 a las 20:37: aproximadamente el 8,8 % y el 9,9 % de la altura del lienzo. No son
medidas oficiales ni deben confundirse con dp; necesitan confirmación en la TFT física. Las reservas
anteriores de 48 px arriba y abajo resultaron insuficientes.

[KoveMirror identifica 600 × 1024 como preset para Kove 800X](https://github.com/nakturk/kovemirror/blob/7c01f8ddec4315479d2075673dc9ffff41a1f77a/app/src/main/res/values/strings.xml)
y permite configurar por separado los [márgenes superior e inferior](https://github.com/nakturk/kovemirror/blob/7c01f8ddec4315479d2075673dc9ffff41a1f77a/app/src/main/java/com/kove/mirror/MainActivity.kt);
sus valores predeterminados son cero. Eso no es una medición de las barras del firmware ni confirma
los insets estimados de KoveNav. En **Ajustes → Franjas del mapa propio de la TFT** se ajustan las
reservas superior e inferior entre 0 y 250 px del lienzo; el cambio se aplica durante la sesión y se
guarda. **Restablecer franjas** vuelve a 90 y 101 px. Las reservas afectan a las bandas del panel y
al encuadre del mapa propio, tanto en ventana SDK como en pintado; no cambian el encaje del mirroring
ni de Android Auto. Los valores elegidos requieren contrastarse en la moto.

La conexión normal usa el mapa propio de KoveNav. Con el móvil encendido, una display virtual
`PRESENTATION | OWN_CONTENT_ONLY | PUBLIC` escribe directamente en la superficie H.264, como en
KoveMirror. `TftWindow` monta el mapa y los controles en una ventana del servicio y requiere el
permiso **Mostrar sobre otras apps**. Si falta el permiso o falla la ventana, se intenta el pintado
por bitmap y GL, y el log indica la causa.

Al apagar el móvil se cierra la ventana y entra el pintado por teselas, porque en este teléfono se
midió la display virtual negra al dormir. Al encenderlo se vuelve a intentar la ventana. El socket
de vídeo se conserva; el códec se reconfigura cuando cambian bitrate o intervalo de cuadros clave.
Los colectores de cada panel se cancelan al cerrarlo. El mapa y el anillo son los de KoveNav, no
una copia visual del mapa de KoveMirror.

El panel propio mantiene al entrar en la ventana los parámetros con los que se creó el códec:
en carretera, 2 bits por píxel y clave cada 5 s, tanto en ventana como en pintado. Cambiar de capa
o recuperar una superficie GL fallida puede seguir reiniciando el códec; el log lo identifica.
La ventana SDK no usa la captura del teléfono: pide al SDK sus tarjetas de giro y llegada, y reserva
las franjas configuradas en su `NavigationView`. Las demás piezas del panel respetan los bordes
medidos de esas tarjetas cuando el SDK las presenta. Con la pantalla apagada se usan las tarjetas
propias. Una medición anterior del SDK en la ventana del servicio mostró la cabecera con tamaño 0×0;
la disponibilidad real y los cambios de pantalla siguen pendientes de comprobar en la moto.
El mapa SDK ocupa todo el ancho del lienzo: el padding lateral de `NavigationView` dejaba dos franjas
negras de 32 px. Las piezas propias y el anillo siguen respetando el recorte lateral de la moto, pero
las tarjetas y controles del SDK pueden quedar parcialmente recortados: requiere comprobación física.
En Ajustes, **Tamaño del mapa SDK en la TFT** permite reducir de 0 a 40 % la densidad equivalente
al móvil, en pasos de 5 % (20 % por defecto), con un mínimo de 120 dpi que puede limitar la reducción
efectiva. Al soltar el deslizador se recrea la ventana SDK activa sin cerrar el códec ni el socket;
puede producirse un parpadeo. El valor se guarda entre arranques. Puede afectar también a textos,
teselas y otros elementos del SDK, no solo a las tarjetas. El teléfono, el panel pintado, Android Auto
y el mirroring conservan su escala. La densidad se aplica después de crear el contexto de ventana:
en Android 16 la creación de la ventana reconstruía sus recursos sin la configuración anterior.
El log distingue la densidad solicitada y la de la vista, y registra la de las tarjetas cuando aparecen;
la legibilidad y el tamaño real de cada elemento requieren comprobación en la TFT física.
Cada cinco latidos, `TFT: medida` separa los cuadros GL nuevos de las salidas del códec (que pueden
repetirse) y los bytes escritos al socket. No mide la recepción ni la imagen en la TFT. Las líneas
de transición registran la pantalla del móvil, el camino, el códec y el vídeo; la pausa de la
actividad del mapa no demuestra que la pantalla esté apagada.

Durante la guía del SDK, la cámara del panel sigue la posición ajustada a la carretera del navegador,
también en simulación; el GPS directo no compite con ella. Fuera de esa guía, en la guía del router o
si no se pudo registrar el proveedor del SDK, sigue el GPS. El log identifica la fuente al cambiar.
El proveedor se solicita cuando el navegador está listo, no durante la creación de la aplicación.
En el mapa pintado, los cambios próximos de posición y rumbo se interpolan durante 800 ms; los saltos
grandes se aplican directamente y los controles manuales cancelan la interpolación.
Las posiciones repetidas no reinician una interpolación en curso. Cada cinco segundos el log
`movimiento TFT` cuenta posiciones, pasos, saltos y destinos repetidos, y el mayor intervalo entre
pasos; la cadencia efectiva y la suavidad en la moto aún requieren prueba física.

Para investigar pausas sin conectar la moto y el PC a la vez, la app incluye secciones de Android
Trace con el prefijo `KoveNav TFT`: paso de movimiento, latido, comprobación y composición del
cuadro, panel (render, layout y dibujo), petición y dibujo de teselas, ruta, copia de capa,
entrega al codificador, subida y swap GL. También se marcan el reinicio del códec, las copias de
diagnóstico, y, en el hilo del códec, la espera de salida, la escritura de vídeo y la
liberación del buffer. Dentro del dibujo de teselas, `mosaic rebuild` separa la reconstrucción
del mosaico de `mosaic blit`, que lo gira y lo pinta. Son marcas de duración, no logs ni una
medición de lo que recibe la TFT.

Instalar la versión **debug** antes de la prueba. En las opciones de desarrollador, abrir
**Seguimiento del sistema**, activar la captura de aplicaciones depurables y seleccionar categorías
que incluyan actividad de aplicaciones y planificación de CPU; los nombres pueden variar por versión
de Android. Iniciar la grabación en el teléfono, conectar la moto, apagar la pantalla y reproducir
los tirones; después detenerla y guardarla, desconectar la moto y conectar el teléfono al PC para
extraer el archivo. Anotar la hora y, si es posible, grabar la TFT. En Perfetto, buscar
`KoveNav TFT` en el proceso de la app y correlacionar con los estados del hilo principal y del
hilo del códec. Si no aparecen las marcas o los estados de CPU, revisar las opciones de captura:
la disponibilidad depende del teléfono. La traza puede contener datos de otras apps; conservarla
solo como evidencia local bajo `tmp/field/` y no subirla ni commitearla.

Durante la guía, el punto de cámara se sitúa a siete octavos de la altura libre. En el pintado, la
telemetría y la carta de ruta solo elevan la flecha si sus límites medidos cruzan su anchura, con
un margen de seguridad; las bandas de la moto siguen reservadas. Fuera de guía el encuadre conserva
su centro. En guía, el límite inferior es el borde medido de la carta de llegada; antes de medirla se
conserva la banda anterior. La ventana SDK usa el mismo anclaje y reserva para sus controles el borde
de la carta, no la altura de la telemetría lateral. La perspectiva y el mapa del SDK no son
idénticos al mapa propio de teselas. El indicador pintado comparte la forma de flecha de la línea
de ruta y el mosaico se filtra al girar. Los PNG periódicos de diagnóstico se comprimen fuera del
hilo de pintura, con una copia del cuadro y sin repetir el volcado del mismo contador. Todo ello
está pendiente de comprobar en la TFT física.

El panel pintado vuelve a medir y colocar su árbol fuera de pantalla cuando el layout modifica las
bandas: así la telemetría queda por encima del pie de llegada medido, con el hueco de diseño, también
al iniciar y detener la guía. El banco del móvil lo comprobó con guía simulada; sigue pendiente de
verificación en la TFT física.

En **Conexión con la moto**, `Reflejar pantalla del móvil` es una opción independiente y pide el
consentimiento de Android; `Usar mapa KoveNav` vuelve al panel propio.

**Pendiente de prueba física:** comprobar ventana, mapa, guía, teclas y transiciones encendido/apagado
en la TFT real. No se ha medido que la ventana virtual funcione en este dispositivo con esta versión.
No hay `TftActivity` en el manifiesto.

La flecha de la cabecera amarilla propia de la TFT se tiñe de negro, tanto si procede del bitmap
del SDK como si se usa el glifo alternativo. Su legibilidad en la moto queda pendiente de comprobar.

## Registro histórico: comportamiento anterior al panel virtual

Las secciones siguientes documentan mediciones y decisiones anteriores; las afirmaciones sobre la
selección automática del espejo y la ausencia de ventana no describen el comportamiento actual.

## El encaje del espejo es ajuste del teléfono; el camino no lo es (A36, la tanda del 2026-11-28)

- La tanda del 2026-11-28 con la pantalla **encendida** (`tmp/field/2026-11-28-ajustes-camino-tft`, Xiaomi
  24117RN76E, 1080x2400, `wm density` 450, WiFi de casa, TFT de la moto apagada): el rider **ve la
  proyección bien** sin tocar ninguna fila, y lo que ve lo describe como «siempre es una pantalla
  recortada». Las dos filas `Pintado` / `Espejo` se **eliminan**: el camino lo da la puerta de entrar,
  `Conexión con la moto` → `Iniciar mirroring` con la pantalla encendida espeja, y el pintado entra cuando
  la pantalla duerne (`MirrorPathGate.pathOfScreen`). `KoveState.tftPath` sigue siendo el único Flow y lo
  escribe el servicio; `KEY_TFT_PATH` sale de las prefs y `tftPathDoor` de `MainActivityTft.kt`.
- **El encaje** ofrece solo `Encaja` y `Estira`, ambos con la pantalla completa y sin recorte, dentro de
  la franja reservada para la imagen. `Encaja`
  conserva las proporciones y deja bandas negras a los lados en un teléfono más estrecho que la TFT (o
  arriba y abajo si es más ancho). `Estira` llena la franja central deformando los gráficos.
  Los controles de recorte se han retirado. Las preferencias de `encaja` y `estira` se conservan;
  la antigua preferencia `recorta` se migra a `encaja`, que también es el valor inicial.
- **No hay spec publicada de las bandas físicas del firmware**: el KoveMirror de GitHub (APK
  `KF-Mirror-1.11.4` descargado a `Downloads`) usa padding configurable arriba/abajo y no establece su
  tamaño físico, así que de ahí no sale la medida (AGENTS.md regla dura 10, commit `91bec83`). Lo que
  manda en el pintado son los insets de campo de `core/TftVisibleArea.kt` (TOP 90 / BOTTOM 101 px sobre
  el lienzo de 1024, foto de las 20:37 del 2026-12-10), y en el espejo las reservas de los sliders
  **Margen Cabecera / Margen Pie** (iniciales 128/256 px), que el rider ajusta en Ajustes.
- En Ajustes, los sliders **Margen Cabecera** y **Margen Pie** reservan independientemente entre 0 y
  384 px, en pasos de 16 px, dentro del lienzo TFT de 1024 px. Sus valores iniciales son 128 y 256 px;
  se guardan y cambian el mirroring en marcha, también con la imagen quieta. `●` avanza un paso y vuelve
  a cero al llegar al máximo. Menos margen amplía el espacio disponible, pero las bandas físicas de la
  moto pueden ocultar los extremos; en `Encaja` aún pueden quedar bandas negras por la proporción del
  teléfono. Estos controles no cambian las reservas del mapa pintado ni de la ventana TFT.
- `core/MirrorFrame.kt` calcula el viewport y `mirror/MirrorTextureProducer.kt` lo aplica a la textura OES
  completa. La display virtual conserva el **aspect del teléfono** (600x1333 para 1080x2400); el encoder
  recibe 600x1024. El fondo se limpia a negro y el productor escribe una línea cuando cambia el encaje.
  `MirrorFrameTest` fija la geometría, los dos modos y la migración. **Pendiente prueba física** con la
  moto: comprobar las cuatro esquinas y las bandas de ambos modos en la TFT real. La reserva inicial de
  128 px arriba y 256 px abajo es una hipótesis de diseño, no una medición de la moto; el encaje en esa zona
  reduce la imagen para intentar evitar la superposición física.
- **Prueba del tamaño comunicado por Android**: `MediaProjection.Callback.onCapturedContentResize`
  redimensiona la display existente y la textura al aspecto del contenido capturado, sin reutilizar el
  consentimiento ni reiniciar el códec. El encaje usa ese tamaño actualizado. El log escribe la medida
  comunicada y la display solicitada. El rider comprobó que esta prueba no eliminó el recorte.
- **Matriz de la textura**: como KoveMirror, el productor aplica sin modificar la matriz que Android entrega
  con cada `SurfaceTexture`. La prueba anterior ampliaba el muestreo fuera del área válida y podía mostrar
  bordes inválidos. El log escribe la matriz; queda pendiente comprobar el resultado en la TFT física.
- La captura, la textura OES, H.264 y el flujo TCP siguen el mismo esquema que KoveMirror; se conservan
  los modos de encaje de KoveNav y la cadencia limitada que evitó congelaciones en la mesa. El códec del
  espejo usa 3 bits/píxel y un intervalo de cuadro clave de 1 segundo, también cuando el pintado anterior
  ya usaba 3 bits pero un intervalo distinto. Si no abre el códec, la textura o la display, se registra el
  error y se intenta volver al pintado en vez de anunciar un espejo sin productor.

## Un códec, dos productores: la superficie la escribe el productor, el códec no se para

- `PresentationEncoder` monta el códec, el bucle de bombeo y el sumidero del socket de vídeo **una sola vez**
  (`ensureCodec`), y lo que cambia al mudar de camino es el **productor** de la superficie:
  `MirrorTextureProducer` (espejo) o `GlFrameWriter` (pintado). `detachMirror()` y `detachPaint()` sueltan el
  productor **sin tocar el códec**, y la superficie del códec queda viva para el productor siguiente.
- **Lo que se prohibió y por qué**: `encoder?.stop()` estaba en `stopEspejoPath()` y en `stopPintadoPath()`,
  y `ACTION_SCREEN_ON` lo llamaba en cada despertar del bolsillo: el campo lo leyó como `Mirror: encoder stopped` +
  `modo pintado` en cada notificación y `frames=0 bytes=0KB`, con la moto en `Starting full screen nav...`. El
  stream se cerraba y el decoder de la Kove perdía la sincronía; con el códec vivo el socket de vídeo **nunca**
  se cierra, y la cabeza se recoloca en el próximo keyframe (la SPS/PPS viaja con cada cuadro clave).
- El códec sólo se reconfigura cuando cambia el **bitfactor** (`reconfigureCodec`): en el pintado, al mudar de
  capa, y en la puerta del espejo, si el códec quedó con el factor del pintado. El bucle de bombeo se detiene y
  arranca unido al códec nuevo (el hilo viejo queda unido al códec viejo), y el sumidero no se toca.
- `PresentationEncoderProbes.kt` guarda los dos sondeos de la superficie (`appPaintProbe`, `appSurfaceProbe`):
  la superficie del códec la escribe el compositor de la display, y `lockCanvas` responde `null`, que es la
  medción que fundó el camino pintado. Viven separados porque la firma describe la pregunta, no el codificador.
- **La puerta de la pantalla no cambia el camino** (`MirrorScreenDoors.screenDoor`,
  `MirrorPathGate.screenLine`): con el camino espejo y la pantalla apagada, el sistema deja de volcar contenido,
  la display virtual queda en OFF y el espejo se apaga — el camino sigue espejo y el códec no se para; con el
  camino pintado, la pantalla encendida o apagada deja el pintado pintando. La línea lleva el estado **medido**
  de la display (`displayStateLine`, con el id y el tamaño), porque el campo del 2026-11-28 leyó la línea vieja
  culpando al móvil (`pantalla TFT OFF (el móvil la durmió)`) con el teléfono **despierto** y `ENCENDIDA`.

- **La marca de «un camino está vivo» es el productor del codificador, no la cadena `mode`**
  (`PresentationEncoder.mirrorPathAlive` / `paintPathAlive`, `MirrorPathGate.mirrorDoorOpen` /
  `paintStartAllowed`): el servicio escribe `mode` al arrancar (la pantalla da el camino), y si la puerta sale
  por la cadena el otro camino no entra. Medido el 2026-11-28: `mode = espejo` sin consentimiento hizo salir
  `startEspejo`, y el latido se quedó en `sin productor de textura · sin escritor GL` con `frames=0` durante
  8 minutos.
- **El reinicio de bits se mira contra las dos columnas de la mesa** (`restartForBitFactor`): bits y clave.
  Con el codificador montado por la mesa del espejo (3 bits, clave cada 1), el pintado trajo los bits y dejó la
  clave (`el códec se reconfigura con 2 bits/píxel y clave cada 1 s`), porque `paintTick` llamaba con la clave
  por defecto. La línea medada y cerrada: `el códec se reconfigura con 2 bits/píxel y clave cada 5 s (capa m) ·
  bitrate 1228800 · la Kove se recoloca con el próximo sync · el socket de vídeo no se cerró`.

## El pintado con el móvil encendido está medido en la mesa (2026-11-28), y el espejo no

- La mesa del banco (`tmp/field/2026-11-28-pintado-despierto`, Xiaomi 24117RN76E, WiFi de casa, moto
  apagada, `am broadcast DEBUG_TFT` con la app en primer plano): el pintado entra con la pantalla
  **encendida** (`modo pintado: la app pinta el frame · pintando a 30 fps`), la puerta `A` entra con el camino
  (`conexiones 3 de 3 (pintado vivo, móvil encendido: en paralelo)`), la pantalla entera se llena en
  `10-67 ms` con la cache del disco, `pintadas` sube `2 → 4 → 6 de 6`, `frame ms p50 4-5 ms`, y el PNG de
  600x1024 que vuelca el servicio (`tft_service.png`) tiene **0,0 % de píxeles negros** en las cinco bandas
  (`tools/png-probe.py`): la carta se pinta con el teléfono despierto, y es la primera vez que se mide
  (el campo había leído `teselas 0 en memoria · z 0 · conexiones 0`, la carta negra).
- **La pantalla escribió su línea sin tocar el camino**: apagar `el móvil apagó la pantalla: el pintado sigue
  pintando (la app nunca necesitó la pantalla) · camino pintado`, encender `el pintado sigue pintando su
  cuadro, el camino no cambia`, y **ningún latido lleva `Mirror: encoder stopped`**.
- **El servicio no arranca desde atrás**: `am broadcast` sin la app en primer plano da
  `ForegroundServiceStartNotAllowedException`, y la app lo dice con la puerta: `Iniciar mirroring con la
  pantalla del móvil encendida`. El banco pone la app en primer plano antes del broadcast.
- **El espejo con la aceptación del rider no se pudo medir en la mesa**: la sección `Mirroring en la TFT` (la
  fila `Iniciar mirroring`) queda **por debajo del pliegue** de la página de `Conexión con la moto`, y la
  página no es desplazable: las teclas ▲▼◀▶ que traen las filas son del anillo, no del teléfono
  (`RemoteUiCompose`, y en el teléfono no hay teclado de paginación). La display del aspect del teléfono,
  el `glViewport` de `encajeOf` y las dos filas de encaje **sólo se miden en la moto**, y `tools/fps.ps1`
  tampoco tiene número sin la moto (el puerto de vídeo no tiene cliente: `frames descartados`).

## La puerta de entrar da el camino: `startEspejo` con el móvil encendido

- `MediaProjection` + `createVirtualDisplay` con `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`: la display vuelca
  en una textura OES que escribe la superficie del encoder. La display lleva **el contenido de la
  pantalla del teléfono**, no una ventana de la app: mover el mapa del teléfono mueve la TFT, y la
  app **no** pide teselas. Esto es lo que pidió el rider (`funcione en modo mirror`); la vía encendida
  anterior (un panel `TftWindow` en una display `PRESENTATION`) era un segundo mapa que no seguía al
  teléfono, y está retirada. `TftWindow.kt` sigue en el repo (las claves de anillo se escanean de él),
  pero el espejo encendido ya no abre ventana.
- **El espejo necesita la aceptación del rider**: sólo una activity puede lanzar
  `MediaProjectionManager.createScreenCaptureIntent()`, así que `Iniciar mirroring` pasa primero por
  `projectionLauncher` en `MainActivity`, y el resultado (code + data) viaja al servicio como
  `EXTRA_PROJECTION_CODE` / `EXTRA_PROJECTION_DATA`. El servicio construye la proyección **después**
  de ser primer plano, así que el manifiesto lleva `mediaProjection` en `foregroundServiceType` y el
  permiso `FOREGROUND_SERVICE_MEDIA_PROJECTION`. Negarse en el diálogo es legal: el log dice que la
  TFT sigue pintando teselas, y la vía encendida queda la vía de teselas.
- **Sin consentimiento el pintado arranca de verdad, y la puerta la manda `MirrorPathGate`**: medido dos
  veces el 2026-11-24 (`2026-11-24-wifi-app-join`, `2026-11-24-tft-starting-nav`), la rama de no
  consentimiento de `startEspejo` escribía `mode = "pintado"` **como marca de «esta línea ya está
  escrita»** y salía, y `startPintado` abre con `if (mode == "pintado") return`. La marca cerró la puerta
  que la propia línea prometía: el latido entero quedó en `frames=0 bytes=0KB … sin escritor GL` y
  `estado:sin ventana display=-1`, el puerto de vídeo TFT abierto, y la moto en `Starting full screen
  nav...` esperando cuadro. La regla: `mode` nombra el cuadro que ve la Kove, y **la marca de «el pintado
  está vivo» es el pintado mismo** (`frameSource != null`); una cadena de modo nunca bloquea un arranque
  (`MirrorPathGate.paintStartAllowed`, `MirrorPathGateTest` 5). La rama sin consentimiento escribe la
  línea una vez, y **llama a `startPintado`**.
- **El token de la captura es de una sola display**: `MediaProjection.createVirtualDisplay` se puede llamar
  **una vez por proyección**, y `releaseProjection()` (el paso a `pintado` al dormir el móvil) mata la
  proyección. El campo lo midió el 2026-11-22: al despertar el móvil, `ACTION_SCREEN_ON` llamaba a
  `startEspejo` con el token guardado, `createVirtualDisplay` tiraba `SecurityException` y el servicio
  reventaba en el hilo main (`CRASH en main`, `Don't re-use the resultData`). La regla es ahora: el token
  se marca **gastado** al soltar la proyección, `startEspejo` toma la rama de consentimiento sin token, el
  pintado sigue con teselas, la display se crea **dentro de `runCatching`**, y el log dice la puerta que el
  rider tiene que abrir: `Iniciar mirroring` con la ventana de capturar pantalla. El token nuevo llega con
  `EXTRA_PROJECTION_CODE` / `EXTRA_PROJECTION_DATA` y despeja la marca.
- La pantalla del teléfono **es** la preview de la vía encendida, porque la Kove espeja el teléfono.
- **El espejo paga su mesa** (`TftBitFactor.MIRROR` = 3 bits/píxel, cuadro clave cada 1) y la paga en la puerta
  del espejo: si el códec quedó con el factor del pintado, `startScreenMirror` lo reconfigura **una vez**, y el
  productor se monta sobre la superficie nueva. El keyframe cada segundo es la mesa de kovemirror: una app ajena
  repinta su interfaz entera, y el decoder tiene poder resincronarse en un cuadro.

## El pintado `startPintado`: el cuadro lo compone la app, con el móvil encendido o dormido

- La proyección se suelta (no hace falta la captura del sistema, y sí la batería del teléfono),
  `GlFrameWriter` manda la superficie del encoder, y el árbol de vistas `TftPaintPanel` + las teselas
  de `TftMapSource` + el anillo componen el frame.
- **El motivo medido está fijado**: `screencap` de la display virtual da 100 % de píxeles negros desde
  el momento en que la pantalla del teléfono se apaga, y `lockCanvas` sobre la superficie del encoder
  responde `null`, así que el pintado no puede sobrevivir al sueño.
- `startEspejo` cierra la vía de pintado (bucle de pintado, feed de GPS, workers de teselas, panel) y suelta el
  productor de pintado; `startPintado` suelta la proyección, suelta el productor de textura y monta el escritor
  GL sobre la **misma** superficie del códec. Ninguna de las dos puertas para el códec.
- **Soltar una proyección que no existía no gasta el token**: `stopEspejoPath()` corre al pasar al
  pintado, y el pintado es la vía que toma el servicio cuando el rider nunca contestó el diálogo. Marcar
  el token gastado ahí cerraba `Iniciar mirroring` para toda la sesión, así que la aceptación tardía no
  podía construir la display (`MirrorPathGate.tokenSpentOnRelease`). La aceptación que llega con el
  mirroring ya en marcha abre `startEspejo` desde `onStartCommand` (`MirrorPathGate.openMirrorOnConsent`),
  porque `startMirror` responde en su propia puerta al tener los sockets abiertos.

## La cámara del pintado existe con el espejo de cámara apagado

- El chip `espejo de cámara` (`KoveState.mirrorOn`, `KEY_MIRROR` en las preferencias) es la válvula de
  escape de **dos mapas independientes**: con él apagado la cámara del teléfono no llega al panel y la
  del panel no llega al teléfono. No es una regla sobre la pantalla de la moto teniendo mapa.
- Medido en la calle (2026-11-22, 21:58, hotspot `CQKY_82a8c83a3`): el chip quedó apagado a las 20:12
  (`espejo: espejo de cámara apagado`) y la preferencia lo arrastró a la sesión siguiente. El latido
  decía `vídeo=true` y `bytes` subiendo (0 → 334 KB), es decir el enlace de TFT estaba vivo y el
  encoder entregaba; y el pintado escribía `pantalla 0 · z 0 · conexiones 0 de 3 · última tesela
  ninguna`. El pintado mandaba el panel sobre un mapa negro, que el rider lee como `pantalla negra`.
- La regla, escrita una sola vez en `CameraMirror` (regla de estado, nunca en un layout):
  `publishPanel` publica `panelCam` **siempre**, porque `TftFrameSource` pinta la cámara del panel y
  `TftMapSource` necesita esa cámara para saber qué teselas pedir; sólo el empuje al teléfono está
  gateado, en `panelPushesPhone(mirrorOn, owner)`. `panelLocation` Follows al rider cuando el panel
  manda **o** el espejo está apagado.
- `TftPaintPanel.seedCamera()` pone la primera cámara en el rider (`CENTER_ZOOM` 16) al arrancar el
  pintado, y la línea `el panel pinta su propia cámara en el rider (zoom 16,0)` queda en el log para el
  comprovador de campo. Sin cámara no hay request de teselas, no hay `mapa: teselas en pantalla`.
- `CameraMirrorRuleTest` (3) fija la tabla del empuje. **Prueba física**: con el chip de cámara apagado
  el teléfono despierto, el latido tiene que escribir `pantalla N > 0`, `z 16`, `pintadas ≥ 6` y `bytes`
  subiendo; con el chip encendido, un paneo del teléfono mueve la TFT en <1 s.

## La carta OSM del móvil también paga por el espejo (2026-12-23)

- Antes de esta fecha el espejo sólo tenía puerta para la `GoogleMap` (`CameraMirror.attachPhone(map)`
  desde `MapPreviewCamera`): con el conmutador en «OSM» la carta del teléfono nunca se unió al
  mirror, el owner se quedaba en la TFT y **los botones del móvil (+/◎, los dedos, el seguimiento)
  no llegaban a la pantalla de la moto** — la queja del rider, medida: el teléfono a z18 y la TFT
  seguida a z15.
- La puerta del móvil ahora es una interfaz, `CameraMirror.PhoneMirror` (`snap`, `move`, `zoom`,
  `recenter`, `adoptFraming`, `armFollow`): la regla (owner, eco, publish, paneo) sigue viva en
  `CameraMirror` y cada carta paga con su vista — `GooglePhoneMirror` en `MapPreviewCamera` y
  `OsmPhoneMirror` en `ui/PhoneMapOsm.kt`.
- El sondeo de la carta OSM publica a 10 Hz **sólo cuando la cámara ha cambiado**: los listeners de
  Mapsforge (`InputListener`) avisan al *principio* del gesto y no garantizan fin, así que ningún
  listener cubre los tres orígenes (dedos, raíl, seguimiento); el sondeo sí, y la puerta de
  `publishPhone` ya throttlea y el eco se apaga con el sello `from`.
- La copia deja línea de campo (norma dura 5): `espejo: la TFT copia la cámara del móvil (zoom X)`.
  Verificado en el banco del 2026-12-23: tres toques en `+` del móvil → `zoom más (carta OSM)` ×3,
  copias 16→18 y el cuadro volcado cambia de escala.

## El zoom variable de la cámara que posee la app (2026-11-29, la mesa)

La cámara de la TFT es de la app cuando el teléfono duerme (o el espejo de cámara está apagado), y
hasta ahora el follow mantenía el zoom que le llegó (`prev?.zoom ?: CENTER_ZOOM`): 16 fijo, igual
para un giro a 250 m que para 20 km/h. La regla que manda el SDK — más cerca con el giro delante,
más lejos rápido — ahora vive en `core/RideZoom.kt`, puro y con tests (`RideZoomTest`):

- `NORMAL_ZOOM` 16 (el mismo `CameraMirror.CENTER_ZOOM`), `NEAR_MANEUVER_ZOOM` 17.5 a menos de
  250 m del giro (`TbtInfo.distanceToStepMeters`), `FAST_ZOOM` 15.5 sobre 5 m/s (≈ 18 km/h).
- El giro gana sobre la velocidad. La distancia al giro solo vale con una guía en marcha
  (`navRunning` o `osmGuidance`); la tanda de planificación no la usa (el `tbt` de antes quedaba
  pegado y acercaba el zoom sin motivo).
- Histéresis de 0.5: el paso al objetivo solo se mueve si el objetivo difiere del actual en al
  menos 0.5, así la lectura ruidosa del GPS no mueve la cámara cada segundo. Techo/piso 14–19.
- El hold manual: las teclas `▲▼` (modo `mapa(zoom)`) marcan el zoom 8 s y el adaptativo espera;
  `◎` (ENTER) limpia el hold y centra en el rider con el zoom adaptativo vigente. Las teclas
  siguen siendo una puerta real del zoom (`+1.0` pintado, el SDK de la ventana), no se abolen.
- El log escribe una línea por régimen, en las palabras del rider: `cámara de la TFT: zoom 17.5
  (frente al giro)` / `(rápido)` / `(normal)` / `(manual)` — no una por segundo.
- Se aplica en el follow de los dos caminos (`TftPaintPanel.followTo` y `TftWindow.followTo`). **No**
  se aplica al encuadre de ruta (`frameNow`, `zoomForSpan`) ni a la cámara del teléfono (con el
  teléfono despierto la cámara la manda el SDK; la TFT sigue copiándola por el espejo).
- **Prueba física pendiente**: la TFT con el teléfono apagado — cerca del giro sube el zoom,
  rápido baja, las teclas `▲▼` mandan 8 s y ceden al adaptativo.

## El tipo de primer plano es el consentimiento, no la lista del manifiesto

- `startForeground` con `connectedDevice|location|mediaProjection` del manifiesto **mató la app en la
  calle** (17:48, hotspot de la moto, `el mirroring arranca solo`): Android 14+ responde
  `SecurityException: Starting FGS with type mediaProjection … requires permissions` cuando el servicio
  entra en primer plano **sin el consentimiento de captura**, que es exactamente la vía del bolsillo,
  el arranque automático del hotspot y el banco de pruebas.
- `MirrorService.fgsType(withConsent)` pide `connectedDevice + location` (la vía de pintado, la vía del
  bolsillo, medida `types=0x00000018` en `dumpsys activity services`) y añade `mediaProjection` **sólo
  cuando los extras del diálogo aceptado viajan con el arranque**. `runCatching` alrededor de
  `startForeground` registra `el servicio no pudo entrar en primer plano con tipo N: …` y
  `stopSelf()` en vez de matar el proceso, y el log del teléfono escribe
  `servicio en primer plano con tipo connectedDevice+location`.
- `KoveState.startMirror` también ciega `startForegroundService`: arrancar un FGS **desde detrás**
  responde `ForegroundServiceStartNotAllowedException` (mató el receiver de banco:
  `Unable to start receiver TftDebugReceiver`), y la guardia escribe la puerta en las palabras del
  rider.

## Los bits/píxel del encoder siguen el camino y la capa, y el reinicio es el bitfactor

- `core/TftBitFactor.kt` es la mesa: el **espejo** paga fotografía fija (3 bits/píxel) con cuadro clave cada 1;
  el **pintado** paga por capa (`Foto`/`Híbrida` 3, `Carretera`/`Relieve` 2) con clave cada 5. Los caminos se
  miran con `ofPath` y `keyframesOfPath`, y el servicio toma la mesa al arrancar
  (`MirrorPathGate.pathOfScreen` decide el camino, la mesa decide los bits).
- `PresentationEncoder.restartForBitFactor` pregunta `TftBitFactor.needsRestart`, y `paintLoop` lo
  comprueba **en su propio hilo, antes de pintar** (nunca en el binder: el rider cambia la capa en el
  teléfono, encendido o dormido, en cualquier segundo). El reinicio es de bits, no de camino, y la puerta
  compartida es `reconfigureCodec`: el socket de vídeo no se cierra y la Kove se recoloca con el próximo sync.
- `restartForBitFactor` **nunca** se une a `encodeThread` (`start()` bloquearía el binder durante el
  timeout del drenaje de EOS); el bucle de pintado lee `streaming`, y el log escribe
  `el códec se reconfigura con N bits/píxel y clave cada K s (capa s)`. 5 pruebas (`TftBitFactorTest`).
- **Prueba física requerida**: `Foto` con el teléfono dormido, los `KB/s entregados` de
  `tools/fps.ps1` no tienen que caer, y el cambio tiene que escribir la línea de reinicio.

## La carretera pintada entra como trazo, y su caja se mide (`TftRoutePaint`)

Las reglas del pintado de la carretera, la caja medida en el log del pintor, la clasificación de la
forma, la hoja del banco sin ruta y la regla del `adb pull` están en
**`docs/route-line.md`** (sección *El pintado de la Kove*). El resumen:

- `line.style = STROKE` se escribe en cada latido (el estilo no se heredaba), y el anillo del pin tiene
  su propio `pinRing`: el pintor de rutas no cambia de estilo nunca. El bug medido era un **polígono
  amarillo** en la Kove, no una línea.
- El pintor escribe su caja una vez por carretera (`measureLine`), no por frame, porque el pintado corre
  a 30 fps: si la caja cae fuera de la pantalla, la puerta es el transform de las teselas; si está
  dentro y no hay amarillo en el PNG, la puerta es el estilo del pintor.

## Las grafías de giro en la línea pintada (2026-11-29, la mesa)

El SDK superpone las grafías de giro sobre la línea de navegación del mapa (cruces, desvios, rotondas).
Con el teléfono encendido eso ya ocurre: la TFT espeja esa pantalla. Con el teléfono **apagado** la app dibuja
la línea ella misma (`TftRoutePaint`), y hasta ahora esa línea no tenía grafías. Ahora pintan:

- **`core/RouteManeuvers.kt`** (puro, `RouteManeuversTest`): las juntas de la ruta — el `ofOsmPlan`
  (todos los pasos que no son carretera — depart/continue/new name/notification — con su `kmStart`,
  icono por `OsmSteps.icon` y palabra por `OsmSteps.instr`) y `ofSdkStep` (el único paso que publica el
  SDK — `NavInfo.currentStep` —, en `kmNow + distanceToStepMeters/1000`); el filtro `ahead` (solo
  las que avanzan del rider, dentro de la cota de 3 km, ordenadas por km).
- **Fuentes**: el plan OSM se lee solo cuando el motor es OSM (la misma puerta que la carta del teléfono:
  `RouteFamily.engineOf`), así un plan viejo de una ruta ONROAD no pinta grafías sobre la carretera nueva;
  el paso SDK solo con `navRunning`. La salida es la misma para planificación y guía (el plan OSM es el
  road; el paso SDK es el único que existe).
- **Dibujo** (`TftRoutePaint.drawManeuvers`): círculo oscuro + anillo blanco + glifo de `GuidanceArrow`
  (`← → ↖ ↗ ↩ ◯ 🏁`), fuera del `localTransform` (la letra no rota), a la proyección de la carretera
  (`RoadPois.pointAtKm` + `MapProject.screenPx`); fuera de pantalla no se pinta. Una línea de log por cambio
  del conjunto de grafías, en las palabras del rider: `ruta: N giro(s) en la línea · ← a 850 m · ◯ a 1,2 km`.
- **Prueba física pendiente**: la Kove con el teléfono apagado — las grafías a lo largo de la línea,
  las que están detrás no se pintan, y el recuadro de guiado (cabecera) sigue siendo el único aviso.

## Los puertos de la TFT: un servidor a la vez, y el sumidero sólo escribe en un servidor que escucha

Los tres puertos (17818 control, 15456 vídeo, 15457 heartbeat) se ligan a la **IP del hotspot de la
moto**, y `tcp` es **el servidor que la app usa para escribir**: el sumidero del encoder es
`server()?.writeVideo(bytes) ?: false` (`MirrorService.kt`), así que si `tcp` señala un servidor que no
ligó ningún puerto, el pump descarta fotogramas (`N frames descartados: la TFT no tiene abierto el
puerto de vídeo`) y `bytes` no crece, con `vídeo=true` en el latido. El log de campo de 2026-11-22
(19:42:56 → 19:43:08) midió la congelación exacta: el poll de arranque de IP y el rebind del cambio de
IP llamaron a `openServersNow` con 1,2 s de diferencia, el primer servidor ligó los tres puertos, el
segundo falló con `EADDRINUSE` ×3, `tcp` quedó en el segundo, y durante 27 minutos
`bytes=0KB · frames=5980` con los sockets de la TFT aceptados por el primero.

- `KoveTcpServer.openPorts()` liga los puertos **de forma sincrónica** y devuelve cuántos quedaron
  listening; `startAccept()` arranca los bucles de accept **después**. `listeningPorts()` es el número.
- `MirrorService.openServersNow` **para el servidor anterior antes de ligar**, y `bindServerResult`
  **no** asigna `tcp` a un servidor con `bound == 0`: escribe
  `ningún puerto TFT escucha en IP: la TFT no tiene a quién llamar, los puertos se reabren en 1 s` y
  reintenta. El bind corre fuera del main thread (`openServerAsync`), porque `bindWithRetry` duerme
  1,5 s por intento.
- `openServersWhenIp` no abre dos veces sobre la misma IP (`tcpHost == ip && listeningPorts() > 0`), y
  `ensureServers` (cada 5 ticks) reabre si el servidor actual tiene 0 puertos listening.
- La línea de latido que el rider/comprobador lee: `N puertos TFT listening en IP` al abrir, luego
  `TFT opened the video port`, y `bytes` tiene que empezar a crecer. `vídeo=true` con `bytes=0` es el
  sumidero señalando a un servidor sin puertos: la TFT se queda con el último fotograma que recibió.
- **Prueba física requerida**: hotspot de la moto, `Iniciar mirroring`, `manillar` panea; el latido
  tiene que escribir `3 puertos TFT listening en 192.168.10.x`, `TFT opened the video port`, `bytes`
  subiendo y `publicación→red N ms`. Si aparece `EADDRINUSE` o `N frames descartados`, la puerta está
  en el servidor, no en el encoder.

## Las tarjetas del pintado pagan la banda: la línea mide su raíl, la carta de capas vive arriba, la carta de ruta tiene el 35 %

El rider lo lee el 2026-11-23: **el formato de la TFT difiere mucho de la pantalla del móvil; los
paneles se ven grandes y se tapan entre ellos**. Las tres tapas eran números de layout, no el factor de
escala:

- la carta de la línea de progreso vivía con `weight = 1` en el `radarStack`, así que **estiraba la
  banda entera** (640 px) y pintaba **encima** de la carta de ruta, abajo a la izquierda;
- la carta de capas estaba anclada `Gravity.BOTTOM | END` con `PANEL_W - PANEL_INSET` de ancho, y la
  carta de ruta, abajo a la izquierda, paga el **mismo ancho**: en una banda de 600 px de ancho las dos
  cartas se montaban (386 + 386 px);
- la carta de ruta no tenía tope: el teléfono la limita con `heightIn(max = cardH)`, `cardH =
  maxHeight * 0.35`, y la Kove la dejaba crecer hasta tapar las cartas de guía de arriba.

**Corrección a partir de las fotos del 2026-11-28:** la carta de ruta vacía seguía dibujándose encima
de los resultados y el raíl aparecía como un rectángulo vacío. La columna del raíl daba altura cero a
sus dos hijos; ahora ocupan la altura de la fila y el `lay` se recalcula al medirla. La carta de ruta
envuelve su contenido con el tope del 35 % y la ventana de búsqueda termina antes de su borde medido;
las páginas de resultados usan las filas completas que caben. La guía queda entre el borde medido de
capas y el de la carta de ruta. Capas queda junto a las tejas, sin empujarlas bajo la banda. La
telemetría cuelga dentro de la banda visible, a la derecha de la carta.

El anillo recorta las claves por todos los contenedores que recortan sus hijos y retira las que quedan
fuera. Los cambios de geometría fuerzan una nueva medida y repintado tanto en la ventana virtual como
en el pintado. La línea `bandas: búsqueda … · guía … · raíl … · resultados … por página` deja las
medidas en el log. **Falta verificar con la TFT física**, tanto las dos rutas de vídeo como la
legibilidad y el acceso a las páginas con el mando.

**Comparación móvil/TFT de las 23:27:** el raíl TFT seguía limitado a cinco filas de altura y recortaba
la llegada antes de distribuir las marcas. Ahora ocupa el hueco medido completo, sin superar las paredes
de capas y ruta, y usa las mismas marcas del móvil; los puntos del raíl usan los mismos colores y tamaño
relativo. La telemetría se ajusta al ancho real de sus filas, con letra monoespaciada y padding `XS`
como el móvil, para que se lean `Aut 393 km` y `Comb 0,0 l`. En esa ronda se usaban tarjetas propias
también en la ventana SDK; esta decisión se ha sustituido por la descrita arriba. En el pintado, la
cabecera y el pie propios usan `TbtInfo` y marcan los datos ausentes con `–`. Las tejas usan las filas
completas que caben entre las bandas medidas y el mando pagina sin crear nuevas claves. El mirroring
sigue capturando el móvil, no añade estas cartas. **Pendiente prueba física** de las reservas de la
moto, la legibilidad y el mando.

**Ajuste tras las pruebas en la moto (tercera ronda):** la cabecera y el pie de llegada siguen
**flush** (márgenes a `0` para que no quede mapa antes de la cabecera ni después del pie), pero sin
`minimumHeight` de `256 px`: la cabecera usa `paddingTop = topStrip` (`128 px`) para que su contenido
empiece por debajo de lo que reserva la moto arriba, y el pie usa `paddingBottom = bottomStrip / 2`
(`128 px`) envolviendo su texto por encima de la barra inferior de la moto sin ocupar un cuarto de
pantalla. Las panelas cuelgan del borde medido de la cabecera y el pie (`bandTop`/`bandBottom`), y la
telemetría cuelga justo encima del pie. **Pendiente prueba física** en la moto.

El arreglo es la regla del teléfono, escrita en la banda de la Kove, y vive en `mirror/PanelBand.kt`:
`lineCardPx` inicial = el raíl (`BAR_ROW × INITIAL_RAIL_ROWS`) + **una** fila `KoveSp.META` (el título: la carta no
pinta resumen de POIs debajo del raíl, el rider lo sacó el 2026-11-23) + dos `KoveSpace.SM`;
`routeCardPx` = `band × 0.35`; `guidancePx` = la carta de radar + `SM` + la carta de línea; la suma de
la guía y la carta de ruta **cabe en la banda** (341,6 + 224 = 565,6 ≤ 640). La carta de capas entra en
la banda de **arriba** (`Gravity.TOP | END`, `KoveSpace.SM` de margen, el ancho de la banda menos los
márgenes, como el teléfono), y el **columna de tejas y la píldora pagan la carta medida**:
`TftPanelOverlay.applyMeasuredPanelBounds()` lee los bordes medidos de las cartas: la píldora y la
guía quedan debajo de capas, la búsqueda por encima de la carta de ruta, y la columna de tejas se
mantiene a la derecha de capas.

La escala compartida del panel se reduce de `0.7` a `0.65`: las formas, los espacios, las letras y las
tejas conservan las proporciones del móvil y ocupan aproximadamente un 7 % menos. A 320 dpi la letra
`META` de 12 sp mide 15,6 px = 1,56 mm, por encima del suelo geométrico de 1,5 mm; la teja de 44 dp
mide 57,2 px. `PanelBandTest` comprueba la escala real y las bandas. **La legibilidad y el anillo con
guantes requieren prueba física**: este cálculo no sustituye la lectura en la moto.
Los chips también usan `KoveSp.BODY`, `KoveShape.CHIP` y los colores del chip del móvil: antes su
letra de 13 sp no aplicaba la escala de la TFT y se mostraba desproporcionada.
Con `🗺` abierto las tejas ya no se desplazan debajo de la carta de capas.

`PanelBandTest` (5 pruebas, 302 verdes, `docs/testing.md`): la columna de tejas (6 y 7) cabe en la
banda, la carta de línea paga el raíl y no la banda, la guía + la carta de ruta caben juntas, la carta
abierta empuja las tejas con la altura medida, y la letra de carta se queda sobre el suelo de 1,5 mm.

**La píldora es la puerta de la fila de chips de paradas, y sólo se pinta con la carta vacía**
(`renderPill`, el gate de `SearchRules`, igual que el móvil): la teja `📍` sale de la columna, así que
la píldora es la única llave (`P`) de la fila (`openChips` de `TftUiOps`, que abre y nunca cierra: `●` en
la píldora, el toque de dedo en la barra del móvil, y el `onFocusEvent` del campo cuando el teclado
llega). Con la carta cargada (y guiando, donde la carta está cargada por definición) los tres
contenedores —píldora, fila de chips y resultados— están `Gone`, y la llave `P` **no** entra en el anillo
(`PanelRing.visibleInOverlay`): un botón que no se ve es la teja muerta que el anillo debe rechazar. El
camino del rider a mitad de ruta es `■` (parar) → `Vaciar` (la carta queda vacía) → la búsqueda y la
píldora vuelven. `togglePois` rechaza la pulsación con paradas y lo dice en el log.

**Prueba física requerida**: con la TFT mirando y la carta **vacía**, `▲▼` tiene que parar en la píldora
`P` y `●` tiene que abrir la fila (`la pill de la TFT abre la fila de paradas` en el log), y `✕` (última
teja de la fila) la cierra; la píldora pintada tiene que quedar **por encima** de la tira de datos de la
moto. Con la carta **cargada**, `▲▼` no tiene que parar en ninguna píldora ni en ninguna fila de chips
(no hay llave `P` en el anillo), y `● doble` no cierra una lista que no se ve. `🗺` abre la carta de capas
**arriba** y las tejas bajan; `🛣` abre el bloque de rutas dentro de la carta de ruta, abajo, sin tapar la
carta de radar; con la guía en marcha, la carta de línea tiene la altura del raíl y la carta de ruta queda
visible debajo, con `■` por encima de la tira de datos. El `tools/png-probe.py` de `tft_frame.png` con `🗺`
y `🛣` abiertos no debe ver la banda del mapa tapada por cartas montadas, y con la carta cargada no debe
ver píldora ni fila de chips en la pantalla.

## La panel se pinta por secciones, y el frame paga sólo la sección que cambió (`core/PanelLayers.kt`)

El banco lo midió (`tmp/bench/2026-11-27-bank5/`): el peor latido de la ventana dormida era
`frame 53 ms (panel 46 · teselas 3 · ruta 1 · capa 2)`, y el `panel 46` era el `renderAll` + `measure` +
`layout` + `draw` **del árbol entero** de 600x1024. La causa era la firma: el paso de pintado tenía **una
sola firma** (`lastLists`) con 20 valores del estado, así que un latido de GPS (la barra pinta los km
corridos), un radar que llega o el envelope que renueva el SDK reconstruían **todas** las cartas, todas
las filas de chips y la columna de tejas, y pagaban el layout y el draw completos. La firma era la
puerta, y la puerta estaba mal: la barra se paga sola.

La regla vive en `core/PanelLayers` (no en el layout de la panel, porque la panel pintada y el teléfono
leen los mismos Flows):

- **Ocho secciones**: `pill`, `chips`, `resultados`, `carta`, `radar`, `capas`, `tejas`, `barra`.
  `dirtySections(prev, now)` responde el conjunto de secciones que cambiaron, en orden fijo.
- **La firma de la barra es la lectura de la barra** (`kmNow`, `totalKm` redondeados a 0,1 km, del mismo
  `RouteRoad`/`RouteLine` de la línea del teléfono). Un temblor de GPS de 10 m no repinta la barra, y
  la barra no repinta las cartas.
- **`needsLayout` es la puerta de la geometría**: `measure` + `layout` del árbol se paga sólo cuando
  cambió una sección que puede empujar la banda (`chips`, `resultados`, `carta`, `radar`, `capas`,
  `tejas`). Un cambio de texto (`pill`, `barra`) no paga el layout.
- **Las dos interruptores globales son las únicas que toman todo el árbol**: `UI en TFT` cambia qué
  contenedores se pintan y qué claves entran en el anillo, y el modo noche cambia la paleta de todas
  las cartas.

**El anillo se registra por sección** (`PanelRing.beginSection`), y eso es la norma dura 2: la
pasada vieja llamaba a `ring.clearDynamic()` al principio de cada render, así que un render que
reconstruía una sección sacaba del anillo las claves de las secciones que no reconstruyó. El anillo que
el rider camina con `●` mentiría. `beginSection(sección)` saca **las claves y las ventanas de página de
esa sección**, y la reconstrucción las vuelve a registrar con el rect medido. `PanelRing.sectionOf(clave)`
dice a qué sección pertenece una clave.

**El log nombra lo que se pagó, quién lo trajo y la puerta que lo trajo**: la línea de costes del pintado
es `frame N ms (panel M ms (cartas·pill) clip 320x220 quien barra full gate · teselas T · ruta R · capa C)`. El
rect sucio se guarda **marcado con su quien** (la root se marca `raiz`; un hijo se identifica por el rect
subido al lienzo, `PanelRing.sectionAt` del centro, porque `invalidateChild` es final en `ViewGroup`), y la
frame toma rects y quien **en un solo tiro**: por separado el `quien` se perdía (381 de 440 frames sin
nombre, `tmp/bench/2026-11-27-bank15/`). Las puertas se **oyen y se cuentan**: `pintado: puerta X · la capa
paga el lienzo entero`, y `pintado: gate · full=… · N disparos en el último segundo`. Contadas en
`tmp/bench/2026-11-27-bank26/`: la gate corre **1–3 veces por segundo**. Las puertas de invalidación entera
son `UI en TFT` y el modo noche; el resto paga su rect: **el anillo que gana/pierde una clave paga el rect
de su sección** (el censo de claves por sección), y **el foco paga el rect del anillo** (`focus-anillo`).

**El área pagada es el rect de las secciones que cambió la firma, no los rects que sube el sistema de
vistas.** `ViewRootImpl` invalida la raíz tras cada trazado, y eso no es cambio de contenido: los 1322
frames de `tmp/bench/2026-11-27-bank25/` pagaron `clip 600x1024 quien raiz` a 1 Hz sin que el rider viera
nada nuevo. `PanelRing.sectionRect(sección)` da la unión de las vistas de la sección, y la frame recorta el
`draw` a esa unión; la `eraseColor` de la bitmap entera salió del camino (vaciaba la capa fuera del rect y
el árbol tenía que repintarse entero). Un `invalidate()` sin puerta no marca rect.

**El `draw` de la capa se paga por rect, no por pantalla**: la capa se borra **dentro del rect**
(`CLEAR`). Sin secciones y sin puerta no hay pintado de capa (`sin capa`). `panel 17 ms ninguna` en
`tmp/bench/2026-11-27-bank6/` es la firma de la causa antigua.

**La meta del frame se mide sobre todos los frames de la ventana, no sobre la muestra del latido.** El
servicio acumula los ms de cada frame y el latido escribe `frame ms en N frames · p50 A · p90 B · max C`;
`tools/tft-bank.ps1` agrega las ventanas y la meta va sobre el **peor p90** de la ventana. El banco medía la
muestra del latido (el último frame del segundo, que es el de la puerta): `frame p50 16 · p90 22 · max 82`
**idéntico en cinco builds** (`bank17..bank21`). Medido honesto el 2026-11-27: `p50 10-11 ms`, `p90 18 ms`,
`peor frame 149 ms` (el primer frame pintado al apagar la pantalla). El regex del banco va en **ASCII**: el
`·` en el regex llegaba como mojibake y no matcheaba (medido en `bank22`).

`PanelLayersTest` (12) fija la regla en la JVM: la unión de los rects es el clip, una lista vacía no paga
pintado, un rect vacío no ensucia la capa, y el clip se nombra en la línea (`clip 320x220`). **Physical test required**: la tanda de banco (C5) con la cache en
disco, mirando `panel` y las secciones del frame, y la tanda con `●` en la Kove para ver que el anillo
sigue registrando las claves de las secciones que no se han reconstruido.

**Las puertas de invalidación pintan su rect**: `syncRing` invalida el rect del anillo (el anillo + su
palabra + su página, unido con el rect del anillo anterior), el estallido invalida su caja al entrar y al
salir, y la `gate` de `TftRemoteUi` — que acaba con `overlay.invalidate()` en `tmp/bench/2026-11-27-bank16/`
— pinta el **rect del anillo** cuando lo que cambia es el dueño de la cámara, y la panel entera cuando lo
que cambia es `UI en TFT` (ahí sí se van contenedores de la pantalla de la bici). La raíz se paga entera
cuando el anillo gana o pierde claves: eso es geometría.

## El centro del pintado es el centro de la banda, no el centro del lienzo
La lectura de campo del 2026-11-27 (`A30`): **`la flecha sigue saliendo por debajo del marco`** y **`no se
muestra la bandera de llegada`**. La causa es una constante: `MapProject` centraba la proyección en
`(w/2, h/2)`, y las bandas de la Kove son **opacas y tapan el mapa** — la flecha de giro arriba (128 px),
los datos de la bici abajo (256 px), la columna de tejas a la derecha. Pintar la cámara en el centro del
lienzo deja al rider la flecha **bajo** la banda de datos y la bandera fuera del marco.

La regla es norma dura 4 (**bands are measured, never budgeted**): `MapCentre.visibleCentre(topPx,
bottomPx, leftPx, rightPx, w, h)` da el centro del área que el rider ve, `TftPanelOverlay.visibleCentre()`
lo lee de sus bandas medidas (`bandTop`, `bottomStrip`, el ancho medido de `tilesBox`), y `MapProject`,
`TftMapSource.drawTiles` y `TftRoutePaint` proyectan **en ese centro**: la cámara, la flecha del rider y las
banderas de salida y llegada. El raíl de la línea de ruta vive **dentro** de la banda, así que no quita
sitio. En la Kove de 600x1024 con la columna de tejas de 72 px el centro medido es `264,448` (el centro del
lienzo, 300,512, cae 64 px por debajo de la banda).

La línea de coste lo dice: `capa 3 · centro 264,448`. El banco lo mide: `tools/png-probe.py` recibe
`--centro` **del log de la app** (no de una constante del banco), y printa
`chevron del rider (blanco en el centro de la banda cx,cy, 60x60)` y
`blanco en el centro del lienzo ... (la flecha no debe estar aquí)`. `MapCentreTest` (6) fija la geometría:
el centro de la banda es `270,448` con la columna de 60 px, y la cámara se pinta exactamente ahí.

**Falta la prueba física con guía**: el chevron solo se pinta `guiando`, y el banco no guía. La senda es
`ACTION_PAINT` del receiver de banco (que pone `navRunning` y una ruta) o `Seguir` en el manillar, y luego
el probe con el centro del log. doc: `docs/route-line.md` § *encuadre*, `A30`.

## El estallido del modo: `● largo` pinta sus palabras **encima** de la banda, y se van solos
Los tres avisos del campo son del mismo mando:

- 2026-11-23: **los avisos de cambio de modo del mando no se muestran en la TFT**. La línea del modo
  vivía **después** del gate `ringLive`, que es `false` en la pantalla del mapa para los dos modos mapa,
  así que la pulsación que entra en modo mapa(zoom)/mapa(paneo) dejaba la Kove callada.
- 2026-11-24, `tmp/field/2026-11-24-toast-tft`, con los cuadros ya llegando a la moto
  (`frames=681 · bytes=8909 KB · escritura TCP 0 ms`): **no se ven los toast de cambio de modo del mando
  remoto en la TFT**. Medido en `pulls/tft_service.png` con `tmp/tools/ring-line-probe.py`: las letras
  amarillas del anillo caían en `y 133..144` y `x 18..450`, a `KoveSp.META` (12 sp × 2,0 × 0,7 =
  **16,8 px = 1,68 mm** en el paso de píxel de la cabeza), 4 px por debajo de la tira de la flecha y
  **encima de la columna de tejas**. El pintado componía el cuadro y la TFT lo recibía: la letra era tan
  pequeña y estaba tan mal colocada que el rider no leía nada, y el Toast es una superficie del móvil, que
  está en el bolsillo.
- El mismo día, probada la primera respuesta (una **carta que la banda pagaba**, `TITLE` + `BODY`, arriba
  a la izquierda, con la carta de radar, la hoja de capas, la columna de tejas y la píldora empujadas):\
  **lo que veo en la TFT es un panel fijo, no un toast; necesito que ese aviso se superponga al resto de
  los elementos y sea de un tiempo pequeño**. La carta fija es un control que el jinete tiene que cerrar, y
  `● largo` no tiene llave de cerrar (regla 2).

La regla: el aviso es un **estallido** (`core/ModeBurst.kt`), y la Kove lo pinta encima de todo:

- las palabras salen de la puerta del núcleo, `RemoteControlManager.modeCardLines` (la misma puerta que el
  Toast lee, regla 3), y la pulsación las publica con `postBurst` al cambiar el modo (una sola puerta, la
  de `switchMode`);
- **se superpone**: lo pinta `PanelRing.paintModeBurst` en el canvas que el overlay dibuja **después** de
  sus hijos (la capa de arriba de la pantalla), en el **centro de la banda visible**, con relleno `PAD`,
  contorno accent `KoveStroke.ACCENT` (`p.accent`), forma `KoveShape.CARD`, ancho topeado en
  `KoveSize.GUIDE_CARD_W`, y **ninguna carta paga ranura**: `applyBandOffsets()` vuelve a la hoja de capas
  medida sola, y la carta de radar, la columna de tejas, la píldora y la hoja de capas no se mueven;
- **vive un tiempo pequeño**: `ModeBurstRules.LIFE_MS` = 2000 ms, el `LENGTH_SHORT` del Toast del móvil,\n  acotado entre 1200 y 3000 ms. El panel hace `postDelayed` del final de la vida y `expireBurst` borra el
  estado: la banda queda libre sola, sin que el jinete la cierre;
- **un estallido a la vez**: la pulsación siguiente reemplaza las palabras, y el post de caducidad de la
  pulsación vieja no mata las palabras nuevas (`expireBurst` sólo borra un estallido que ya caducó);
- **el estallido no registra llave** (regla 2, una superficie una llave): el modo no es un control que `●`
  acciona, y `RemoteUiKeys` no contiene las palabras del modo;
- las dos filas son la escala de letras: `KoveSp.TITLE` (28 px = **2,8 mm**) y `KoveSp.BODY` (19,6 px =
  **1,96 mm**), por encima del suelo de 1,5 mm. La línea vieja (1,68 mm) es la letra que el jinete no leyó.

La puerta escribe su línea, y el guard **vive dentro** del pintado (regla 5: el pintado corre en cada
cuadro, la línea se escribe sólo cuando cambian las palabras): `pintado: el aviso del modo pintado
**encima** de la banda: "Modo mapa(zoom)" · "▲▼ zoom · ● centrar+voz" · letra 28 px y 19 px · caja WxH px
· centro de la banda, de y A a B · vive 2000 ms · ninguna carta paga ranura`, y al acabar
`pintado: el aviso del modo se borra: "Modo mapa(zoom)" vivió 2000 ms · la banda queda libre`. El latido
de tejas añade `el aviso del modo es un estallido pintado encima de la banda: N px de caja, de y A a B`.

`PanelBandTest` (6) y `ModeToastLineTest` (5): el estallido cuelga del centro de la banda y sus dos bordes
están dentro, sus dos filas están sobre el suelo de letras, las ranuras se comprueban **sin** bloque de
modo, cada modo tiene palabras que caben en una sola fila, la vida está acotada, y la caducidad vieja no
mata la palabra nueva. Mesa: 44 clases, 327 pruebas, todas verdes.

**Prueba física requerida**: `● largo` en la pantalla del mapa, y el rider tiene que leer en la TFT
`Modo mapa(zoom)` y `▲▼ zoom · ● centrar+voz` **encima** de la columna de tejas y de las cartas, en el
centro de la banda, y ver cómo **desaparece solo** en 2 s, sin que el mando cierre nada. El log tiene que
escribir las dos líneas (`pintado: el aviso del modo pintado encima de la banda` y
`el aviso del modo se borra`) en cada pulsación, y el latido `frames=N` tiene que subir. El centro de la
banda (`y 128..768`) es un presupuesto de la app: la tira real que la cabeza pinta encima del vídeo la lee
el jinete, y si el estallido queda tapado por la tarjeta de la flecha, la banda se mueve con la lectura.
`tools/fps.ps1` mide los KB/s entregados.

## El anillo necesita el árbol montado: sin ventana, la adjunción no manda

El segundo aviso del mismo paseo (`tmp/field/2026-11-24-burst-no-ui-ring`, con el estallido pintado y los
mandos respondiendo): **no se marcan los iconos activos en modo UI**. El log escribía el anillo moviéndose
(`mando: modo UI: anillo en Seguir`, `mando: modo UI: foco en + (mapa del móvil)`) y, con el dueño en la Kove,
`mando: modo UI: pantalla de la moto no registra controles en pantalla` (línea 789).

La puerta era una puerta de layout: `TftPaintPanel` es **un árbol de vistas sin ventana** (commit `c256363`),
y las cinco puertas del anillo — `syncRing` (registro y desregistro), `paintRing` y las ventanas de secciones
— pedían `isAttachedToWindow`. Con el panel montado, la adjunción es `false` para todas las vistas, así que
`syncRing` vació la lista de llaves de la TFT y `paintRing` respondió antes de dibujar la marca. El estallido
no pide adjunción, y por eso sí se pintaba (medido en `tmp/field/2026-11-24-burst-bench/pulls/tft_panel_layer.png`:
la caja cyan en `y 407..487`, 112 píxeles muestreados).

La regla sale del layout al core, `core/RingMount.kt` (regla 3): una marca está en el anillo cuando su árbol
está montado — ventana **o** árbol del pintado — **y** la vista está dibujada. La puerta que escribe el estado
es `TftPaintPanel`: `panel.ring.treeLive = true` al montar, `false` al cerrar. Ninguna layout escribe el
estado, y `paintRing` responde con `RingMount.mounted`.

Las líneas de la puerta (regla 5): al montar
`TFT: árbol del pintado montado sin ventana: las llaves de la TFT entran en el anillo por la puerta del árbol,
no por la adjunción de una ventana`, y `RemoteUiScreen("tft")` sigue escribiendo
`RemoteUiScreen("tft"): los controles de la TFT entran en el anillo`.

Medido sin moto y sin mando, por adb, con el banco del debug (`TftDebugReceiver`, `DEBUG_TFT_RING`, que
reproduce el estado del paseo: modo UI, móvil despierto, dueño `map`, foco `+`), contado con
`tmp/tools/ring-rect-probe.py`:

- antes de la regla: `ringAll` tenía `+`, `ringLive=true`, y el frame compuesto tenía **0** píxeles de color
  anillo;
- después: **1313** píxeles de color anillo, caja `x 508..586 · y 258..342` dentro de la banda, y las llaves de
  la TFT registradas `N ◎ + − 🗺 🛣 pill card-start card-clear card/calc`.

`RingMountTest` (5): la ventana manda, el árbol montado manda sin ventana, el árbol cerrado no manda, la vista
no dibujada no está en el anillo, y la tabla de verdad de los ocho casos es la única tabla. Mesa: 44 clases,
327 pruebas, todas verdes.

**Prueba física requerida**: en la moto, `● largo` a modo UI con el teléfono despierto y `UI en TFT` encendido:
el jinete tiene que ver la marca amarilla en la teja/píldora/fila del foco (`+`, `−`, `🗺`, `🛣`, las filas de las
cartas) y `●` tiene que accionar esa llave. Con el teléfono en el bolsillo, el dueño pasa a la Kove
(`pantalla apagada: el anillo anda por la TFT y ● acciona en la TFT`) y la marca se ve sólo en la TFT. Si el
jinete no ve la marca, la lectura va a `tmp/field/` con el log y el PNG, y la banda se mueve con esa lectura, no
con un número nuevo de la app.

## La WiFi de la moto: red guardada = una sola pulsación, sin pantalla de elegir red

- **La regla está escrita una sola vez**, en `WifiProbe.connectStepOf` (core, no en un layout de
  Compose): la pantalla del teléfono y el pintado leen la misma respuesta.
  `MIRROR` (dentro del hotspot) → `JOIN_SAVED` (la SSID es la guardada) → `PICK_NETWORK` (nunca
  unida: hay que escribir la contraseña).
- **`guardada` = `hotspot_ssid` en prefs**, y la única fuente de conocimiento que tiene la app: el
  sistema **no** deja leer las redes configuradas (API de device-owner). La pref se llena la primera
  vez que el teléfono entra en `CQKY_…` (`WifiProbe.saveBikeSsid`, la única puerta que escribe la
  SSID: prefs + Flow + línea de log), y ese es exactamente el momento en que el sistema queda con la
  contraseña, así que Android se une solo al estar en rango. No hace falta volver a elegir red, y
  abrir Ajustes WiFi es la puerta que **no** se abre en este paso: el rider ya unió esa red y le estaríamos
  pidiendo una contraseña que el móvil tiene.
- **La pulsación se arma** (`WifiProbe.armBikeConnect`): «Conectar moto» con la red guardada pide unirse
  sin interacción (`IsAppInteractionRequired(false)`) y deja armado el mirroring, de forma que **entrar
  en el hotspot arranca el servicio**. Sin el arm el rider pulsa dos veces (una para pedir unirse, otra
  dentro para arrancar), y la segunda es la que nadie hace con guantes y el móvil en el bolsillo.
  El arm vence a los 25 s: si el teléfono no entró, la contraseña no está en el móvil (el rider olvidó la
  red en Ajustes WiFi), y la línea dice la puerta que queda, que es elegir la red.
- **La ventana de capturar pantalla es la única barrera del rider**: sólo una activity puede lanzarla, así
  que el aterrizaje se publica en `WifiProbe.joinLanded` y lo contesta `PhoneUi` con `onJoinLanded` →
  `projectionLauncher` en `MainActivity`. Con el móvil en el bolsillo no hay ventana, y el arm arranca la
  vía pintada desde detrás (`RemoteUiFocus.activeOwner` dice si el menú está delante).
- Las líneas del log de esta puerta: `conectar: $s está guardada en el teléfono: no se abre Ajustes WiFi, se
  pide unirse sin preguntar, y el mirroring arranca al entrar (una sola pulsación)`,
  `conectar: conexión armada a $s: el mirroring arranca al entrar en el hotspot`,
  `wifi: Sugerencia de unirse a $s enviada sin preguntar (red guardada: Android la conecta al estar en rango)`,
  `wifi: Entraste en el hotspot CQKY_…: el móvil pide aceptar el espejo`,
  `conectar: conexión armada cerrada: dentro del hotspot CQKY_…`,
  `wifi: Sigues fuera de CQKY_…: el teléfono no se unió a la red guardada, así que la contraseña no está en el móvil`,
  `conectar: no hay WiFi guardado para $s: se manda la sugerencia y se abre Ajustes WiFi (elige la red y escribe la contraseña)`.
- La fila de la lista de redes dice la misma regla con la palabra del botón: **`Conectar`** (guardada, se
  pide sin preguntar) y **`Unirse`** (hay que escribir la contraseña), y la fila apunta
  `· guardada en el móvil`. La de la raíz es `Conectar WiFi guardado`.
- `resuggestBike` (la red de la moto perdida, medida con `CMD_UNWANTED_NETWORK` por la hotspot sin
  internet) pide unirse **sin interacción**: es la red guardada, y Android la reconecta solo.
- Comprobación JVM: `WifiConnectRuleTest` (6) — dentro del hotspot manda la captura; guardada = conectar,
  no elegir; la pulsación que no teclea usa lo que la app sabe; una SSID nunca unida es la pantalla de
  Ajustes WiFi; la SSID se compara recortada (el `connectionInfo` de este teléfono llega entrecomillado).

## Prueba física requerida

Encendido, la TFT enseña la pantalla del teléfono (`modo espejo`, `display N`, `pantalla TFT ON`);
dormido, enseña teselas rellenando (`modo pintado`, `cola N`). En las dos vías `vídeo=true` y los
`KB/s entregados` medidos con `tools/fps.ps1`. El tamaño del encoder es el panel de la Kove
(600x1024) y el teléfono es 1080x2400, y el log escribe los dos ratios: **si la Kove estira el frame
espejado o lo encaja en una letra es una medida de campo**, no un hecho de código.

**Con la WiFi de la moto guardada** (la prueba que el rider pide, `[hardware]`): con el teléfono fuera del
hotspot y `hotspot_ssid` lleno, una sola pulsación de `Conectar WiFi guardado` en la raíz tiene que
**no** abrir Ajustes WiFi, unir el teléfono a `CQKY_…` solo, y arrancar el mirroring al entrar. En el log
se lee `conectar: conexión armada a CQKY_…`, `wifi: Sugerencia de unirse a CQKY_… enviada sin preguntar`,
y `wifi: Entraste en el hotspot CQKY_…: el móvil pide aceptar el espejo` (encendido) o
`el mirroring arranca solo (conexión armada)` (en el bolsillo). Si a los 25 s el teléfono no entró, la
línea `Sigues fuera de CQKY_…` es la que se lee, y la puerta que queda es Ajustes WiFi.

## La carta de telemetría pintada, y la caza de los datos de la moto (A35)

La carta nueva del rider (2026-11-27) se pinta **compacta y pegada al borde de abajo a la derecha** de la Kove
(ancho ajustado al texto, letra `skin.sp(KoveSp.META)`, **sin rótulo**, `Gravity.BOTTOM | Gravity.END`), y la carta de ruta cuelga abajo a la izquierda: `Bat`, `Aut`, `Comb` y las filas que el rider enciende en Ajustes (`Parcial A/B`, Todo T2.1, y `Odo`, Todo T2.4), más la fila de presión cuando la cabecera reporta > 0, sin glifos. La regla de las filas vive en
`core/Telemetry.kt` (norma dura 3: la pintan el teléfono y la panel con los mismos Flows), y el pintado es la
sección `PanelLayers.TELEMETRY`, en `ORDER` y en `GEOMETRY` (la altura medida de la carta es la banda de abajo).

- `TftPanelOverlay.telemetryCard` cuelga del borde (`Gravity.BOTTOM | START`), y `applyBandOffsets` pone el
  `bottomMargin` de la carta de ruta a la altura **medida** de la telemetría más el PAD. La franja la publica
  `bottomBandPx()`, y `visibleCentre()` la lee, así que la **flecha** y la **bandera de llegada** suben con la
  carta (la banda se mide, nunca se presupuesta: `bottomStrip` solo es el fallback antes de medir).
- `TftPanelRender.renderTelemetry` reconstruye las filas de la sección, `ring.beginSection(TELEMETRY)` limpia
  su viewport, y **no registra ninguna clave**: superficie de solo lectura (norma dura 2, el precedente es la
  **línea de progreso**). La línea audible es `pintado: telemetría · N fila(s) · banda de abajo Xpx`.
- `PanelLayersTest` (18) fija que una lectura nueva de batería, una bandera de Ajustes, o una fila que pasa a
  `-` **solo** ensucian `telemetría`, y que la sección paga `measure` + `layout`; desde Todo T2.4, también
  que el odómetro y la presión pagan su propia lectura (`odo`/`tire` en la firma).
- **La telemetría de la moto está en el BLE, y la app ya la pide** (el hallazgo del rider del 2026-11-27,
  verificado contra `nakturk/kovemirror` y su `Protocol.md`): el handshake de BLE (`BleClient`) manda
  `{"msg_id":27,"func":"CAR_INFO","act":"get_car_info"}`, y la cabecera responde
  `{"msg_id":10,"item":3,"tire_pressure":..,"remaining_oil":..,"endurance":..}`. `BleClient.parseTelemetry`
  **ya parsea** `msg_id` 10: `item` 1 trip, `item` 2 odómetro, `item` 3 presión/litros/autonomía, `item` 6
  firmware, `item` 11 capacidades. La mesa de la carta es `KoveState.bike`, y el **centinela es -1** (el campo no
  ha llegado): `Telemetry.rangeOf` / `Telemetry.fuelOf` lo traducen a `-` con la unidad.
  **El bug de las dos fuentes** (la causa de `Aut`/`Comb` siempre `-`): la carta leía `KoveState.bikeRangeKm` y
  `KoveState.bikeFuelL`, dos Flows que **nadie escribía**, mientras el parser escribía `KoveState.bike`. Los dos
  Flows fuera, y la carta lee la mesa (norma dura 3). La puerta audible es
  `telemetría: cabecera: Aut 142 km · Comb 6,0 l · presión 0`, en `BleClient.parseTelemetry`.
- **La caza se hizo, y esto es lo que llegó (Todo T2.4)**: en **412 muestras** de cabecera,
  `tire_pressure` y `remaining_oil` llegan **a 0** — la moto no reporta presión real ni litros hoy —, mientras
  el odómetro (`total`) sí avanza (medido en T0.6: 4300 → 4310; la unidad son décimas de km). Consecuencias en
  la carta: `Comb` pinta lo que llega, la fila **`Odo`** pinta el odómetro con la puerta de unidad de T0.6
  (`odoLabel`: `457,0 km`, **apagada por defecto**), y la fila de **presión solo existe si llega > 0**
  (`Telemetry.tireLine`): como hoy llega 0, la carta no se ensucia con `-` ni con un valor inventado, y **sin
  alertas** hasta conocer la unidad (psi, bar o décimas de bar). El sondeo que cazó los datos sigue siendo
  `tools/tft-telemetry-probe.ps1 -Ip <IP del hotspot> -Seconds 20` (puerto de control `17818`, volcado hex a
  `tmp/device/<fecha>-telemetry/probe.log`).
- **La batería salía `- %` siempre** (medido por el rider el 2026-11-27): `registerReceiver` devuelve la última
  entrega *sticky* de `ACTION_BATTERY_CHANGED`, y publicar solo en el `onReceive` dejaba `KoveState.batteryPct`
  en `null` hasta el primer cambio de batería. `core/BatteryReader.kt` publica la entrega del registro.

## El productor del espejo paga una cadencia, y el congelador se escribe en la línea (2026-11-28, la mesa)

La mesa midió el congelador: con el `OnFrameAvailableListener` pintando, la cola de entrada del códec se
llenó, `eglSwapBuffers` se bloqueó dentro del looper del hilo GL, y el productor se quedó quieto
(`cuadros 1527` sin moverse durante 40 s mientras la pantalla cambiaba). Un listener que pinta es un looper
que puede cerrarse.

La regla es ahora **el listener sólo manda la bandera, y el bucle de cadencia pinta**: `MirrorTextureProducer`
lleva `pending` (la bandera), `cadenceMs = 1000/30` (la cadencia del códec, `TFT_FPS`), y un `Runnable` que
sólo entra en GL cuando hay cuadro pendiente. Medido después del arreglo: `cuadros 11 de 11 mandados`,
`6 de 6 mandados`, el contador sube al unísono con la pantalla, y el coste del último cuadro es 2-13 ms.

**Los dos contadores son la puerta** (norma dura 5): `framesAvailable` (lo que la display del sistema puso en
la superficie) y `framesMirrored` (lo que el productor pintó), y la línea del latido los escribe juntos,
`cuadros N de M mandados`. La diferencia manda: si la display manda y el productor no pinta, el bucle está
bloqueado, y el latido escribe `la display manda cuadros y el productor no pinta · mandados A · pintados B`.
Si la pantalla está quieta, los dos contadores están quietos y la línea no se escribe: **el reposo no es
fallo, y la línea no lo finge**.

El bombeo del códec también escribe su muerte: `Mirror: el bombeo del códec murió:
IllegalStateException: Pending dequeue output buffer request cancelled` (el `stop()` de la reconfiguración
cancela el `dequeueOutputBuffer` pendiente). Medido: la línea sale, el codificador se reconfigura con
`2 bits/píxel y clave cada 5 s`, y el pintado sigue pintando.

## La carta OSM se pinta headless en el cuadro de la TFT (P5b, 2026-12-23, la mesa)

Cuando el rider escoge «OSM (Mapsforge)» en Ajustes, `TftFrameSource.compose()` pinta el `.map`
descargado en lugar de las teselas de Google: `mirror/TftOsmMap.kt` es un `TileRendererLayer`
**headless** — sin `MapView`, sin `LayerManager` y sin ventana: el servicio no tiene ventana y el
latido manda. La capa se arranca y se para por cuadro con `kick()`/`stop()` (`onAdd`/`onRemove` son
protected y `Layers` es package-private, así que la subclase `KickLayer` es la única puerta).

**El contrato del pintado, medido en las fuentes 0.25.0.** El `TileLayer.draw` de Mapsforge pinta
cada tesela en `píxel-de-mundo − topLeftPoint` sobre un lienzo que **no** se lleva al espacio de
mundo. Por eso el lienzo sólo gira alrededor del pivote visible (`rotate(-bearing, cx, cy)`, el
mismo giro visual que `MapProject.tilesTransform`) y `topLeftPoint` es el píxel de mundo de la
cámara menos el pivote. El primer intento transformó el lienzo al espacio de mundo y pasó
`topLeft = (0,0)`: las teselas cayeron en píxeles de mundo de millones, fuera del lienzo, y el
cuadro sólo mostró el fondo del tema.

La rejilla pintada es la de `TftFrameScale.TILE_PX` (392 px, `DisplayModel.setFixedTileSize`),
la misma con la que `TftRoutePaint` proyecta la ruta (`MapProject.screenPx(..., 392, ...)`):
estuvo en 512 (`MapProject.TILE_PX`) hasta el 2026-12-29 y la línea caía 23 % recogida hacia el
pivote de la cámara («la línea de guiado no encaja con la cartografía», banco del rider; el móvil
encaja porque sus dos capas comparten proyección). Con 392 el mundo de teselas y el de la ruta son
el mismo (`392 · 2^z`) y el trazo vuelve a la carretera. La dirección de los datos no depende del
tamaño de tesela, así que un `.map` generado con 256 sirve igual. El repaint se gobierna como el
camino de Google: `TftOsmMap` es `Observer` del cache (`arrivals()`) y `TftFrameSource` compara con
`lastOsmArrivals`, igual que `countCached`/`lastDrawn`. **El mapa sigue siendo teselas en memoria**:
P5 no reintroduce el fallo de campo del 2026-12-10 (una imagen por cámara). Un `.map` que no carga
no se reintenta cada latido: una sola línea de log (`osmFailedZone`) y la carta sigue con Google
hasta el reinicio u otra zona.

**El cuadro plano del primer banco no era el camino headless.** El latido pinta con la cámara del
GPS del teléfono (Valladolid) y el `.map` instalado era Madrid: la caja de las teselas caía fuera
del bbox del archivo y el worker rellenaba teselas en blanco (`#ffdedfde` en centro y cuarto,
medido con una sonda temporal que ya no está). Con `castilla-y-leon.map` y el z15 del rider: red de
carreteras, manzanas y topónimos rotando heading-up bajo el panel
(`tmp/device/2026-12-23-p5b-osm/osm_cyl_z15.png`, 214.712 B). Los `.map` miden zoom 0..21 (jshell
sobre los jars de Gradle), así que el zoom del rider se respeta sin recortes.

La lavada nocturna (`night_mode`) también cae encima de la carta OSM (tema de día): legible pero
pesada; afinarla es decisión abierta, no bloquea P5b. Queda `[hardware]`: la TFT física con el
rider; el cliente PC es el sustituto temporal.

## Cerrar la aplicación termina la navegación (rider 2026-12-30)

Regla del rider: **la navegación sigue con la pantalla apagada** — los latidos de la guía viven en
los servicios foreground (`nav/StepsDataService` manda el tbt a 1 Hz, `MirrorService` pinta la TFT),
no en la actividad — **pero si el rider cierra la aplicación (deslizar la tarea fuera de recientes)
la navegación termina y la app sale de memoria**. La puerta vive en **los dos** servicios del
proceso porque ninguno de los dos está siempre corriendo: `MirrorService.onTaskRemoved` para el
pintado (`stopMirror()` + `stopSelf()`) y `nav/StepsDataService.onTaskRemoved` para la guía
(`KoveRuntime.nav?.stopNavigation()` + `stopSelf()`); los dos escriben su línea de log. El banco
2026-12-30 lo justificó: `MirrorService` ya estaba parado cuando el rider deslizó la tarjeta y la
guía siguió viva en `StepsDataService` sin que ninguna puerta la parara. Y el banco volvió a
medirlo: `StepsDataService` está **ligado al SDK** (`registerServiceForNavUpdates`) y a los
servicios ligados Android no les entrega `onTaskRemoved`; la puerta que sí ve la tarea desaparecer
vive en `KoveNavApplication`: callback de ciclo de vida que, con la actividad principal o del mapa
destruida y `isFinishing`, para la guía y el pintado (home y pantalla apagada sólo producen
`onStop`, y un cambio de configuración deja `isFinishing` en false). El mismo callback suelta el
navegador de medios (`QxsMediaBrowserService`, si no el proceso queda ligado a él) y llama a
`RideLocationSource.releaseAll`: el banco midió que el proceso en caché seguía con sus peticiones
de GPS y los watchers anunciaban curvas y ruta con la app cerrada («sigo escuchando avisos», rider
2026-12-30). Un `force-stop` mata el
proceso entero y no llama a estas puertas, así que también termina la navegación. Sin ellas,
deslizar la tarea dejaba la nave viva guiando con la app fuera de la pantalla (lo observó el
rider al matar la app con la guía en marcha).

Complemento del mismo día: con el teléfono quieto y la pantalla apagada el latido no compone frame
(nada cambia) y el stream se mudaba; `core/TftKeepAlive.kt` reenvía el mismo cuadro cada 4 s para
que la imagen de la moto no dependa de que algo cambie en el teléfono.

## Anomalía 2026-12-29: la línea de guiado ausente en la TFT (abierta, instrumentada)

Con `Simular` a 60 km/h la guía y la voz eran correctas pero la línea azul de guiado no se
pintaba. `TftRoutePaint.draw` solo traza la carretera cuando `splitAtRider` devuelve
`aheadRoad ≥ 2`; en la sesión del 29 el log del móvil muestra `envelope de ruta guiada: 0
punto(s)` a las 20:51:01 (el router no había contestado y la puerta `Seguir`/`Navegar` arrancó
la guía con `navRunning = true` y el *envelope* vacío) y el *envelope* con puntos solo a las
20:52:29. La sonda de b41 (`pintado: ruta TFT: road N · ahead N · trail N · modo … · pos … ·
z …`, una línea por cambio de reparto) quedó puesta para leer en banco/campo qué divide la
línea en el momento de la observación. Banco 2026-12-30 11:53: con la guía OFFROAD arrancada
por adb la sonda leyó `road 969 · ahead 969 · trail 2 · modo guiando` y el cuadro volcado lleva
la línea azul de guiado (3 810 px azules en `tft-guia-0.png`): **con *envelope* con puntos la
línea se pinta**. La anomalía del 29 corresponde a la ventana de *envelope* 0 entre el arranque
de la guía tras el fallo del router y la publicación posterior; la sonda queda puesta por si
vuelve a verse.
