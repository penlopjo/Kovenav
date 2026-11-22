# Dos vías de alimentación: `espejo` con el teléfono encendido, `pintado` con el teléfono dormido (`MirrorService`)

La pantalla de la Kove sale de dos vías, y la cambia el estado de la pantalla del móvil **en
caliente** (el servicio escucha `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF` con
`registerScreenReceiver`, `RECEIVER_NOT_EXPORTED` en API 33+: un teléfono en el bolsillo no tiene
ninguna activity viva que lo oiga). `mode` es una sola cadena, `"espejo"` / `"pintado"`, escrita una
vez por cambio, y la comprobación de campo escribe
`modo espejo: display N · pantalla TFT ON (pinta)` o `pintado: <línea del frame>`.
- **La pantalla del teléfono dice el modo**: `Pantalla TFT: display N · espejo de la pantalla del
  móvil` encendido, y sin el consentimiento de captura el aviso lee
  `La TFT está pintando teselas, no espejando el móvil` (la vieja palabra de *permiso de overlay* se
  ha ido: encendido, el espejo es la proyección, no hay ventana de overlay).

En el diseño actual **no hay pantalla TFT en el teléfono**: no hay `TftActivity` en el manifiesto.

## Encendido → `startEspejo`

- `MediaProjection` + `createVirtualDisplay` con `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, y la superficie
  de la display virtual **es** la superficie del encoder. La display lleva **el contenido de la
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
- La pantalla del teléfono **es** la preview de la vía encendida, porque la Kove espeja el teléfono.

## Dormido → `startPintado`

- La proyección se suelta (no hace falta la captura del sistema, y sí la batería del teléfono),
  `GlFrameWriter` manda la superficie del encoder, y el árbol de vistas `TftPaintPanel` + las teselas
  de `TftMapSource` + el anillo componen el frame.
- **El motivo medido está fijado**: `screencap` de la display virtual da 100 % de píxeles negros desde
  el momento en que la pantalla del teléfono se apaga, y `lockCanvas` sobre la superficie del encoder
  responde `null`, así que el pintado no puede sobrevivir al sueño.
- `startEspejo` cierra la vía de pintado (bucle de pintado, feed de GPS, workers de teselas, panel);
  `startPintado` suelta la proyección, para la display y el codec, y configura el escritor GL.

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

## Los bits/píxel del encoder siguen la capa del mapa, y el reinicio vive en el pintado

- `core/TftBitFactor.kt` es la mesa: las capas de foto `Foto`/`Híbrida` pagan 3 bits/píxel,
  `Carretera`/`Relieve` 2 (una fotografía necesita más bits que los colores planos).
  `PresentationEncoder.restartForBitFactor` pregunta `TftBitFactor.needsRestart`, y `paintLoop` lo
  comprueba **en su propio hilo, antes de pintar** (nunca en el binder: el rider cambia la capa en el
  teléfono, encendido o dormido, en cualquier segundo). Encendido el factor es **fijo** en
  `Iniciar mirroring`, porque la superficie es la de la display y la escribe el sistema.
- `restartForBitFactor` **nunca** se une a `encodeThread` (`start()` bloquearía el binder durante el
  timeout del drenaje de EOS); el bucle de pintado lee `streaming`, y el log escribe
  `el encoder se reinicia con N bits/píxel (capa s)`. 4 pruebas (`TftBitFactorTest`).
- **Prueba física requerida**: `Foto` con el teléfono dormido, los `KB/s entregados` de
  `tools/fps.ps1` no tienen que caer, y el cambio tiene que escribir la línea de reinicio.

## El teléfono puede enseñar el frame del pintado, y sólo el frame del pintado

- `core/TftPreview.kt` publica el `Bitmap` compuesto del bucle de pintado en `KoveState.tftPreview`
  (fila de Ajustes **Ver en el teléfono el frame del pintado**, `ajustes/tft-preview`, teléfono-único
  por regla): **un** `compose()` por latido, publicado **después** de que el encoder lo tome, a media
  resolución, cada `BEATS = 10` frames (~330 ms del bucle de 30 fps), y **sólo cuando el rider abrió
  la preview** (cerrada, la vía del bolsillo no paga copia).
- La caja se dibuja con el ratio del lienzo de la Kove (`TftPreview.ASPECT` 600/1024, vertical), y la
  línea de abajo es la cadena `statusLine()` de las teselas que lee el log de campo, no un segundo
  texto. 4 pruebas (`TftPreviewTest`).
- **Prueba de teléfono requerida**: abrir la preview, `Iniciar mirroring`, apagar el teléfono: la caja
  tiene que enseñar teselas y paneles, **no** un cuadrado negro (el bitmap del encoder es la picture
  que la Kove recibe). La comprobación de mesa está en `docs/testing.md`.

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

## Prueba física requerida

Encendido, la TFT enseña la pantalla del teléfono (`modo espejo`, `display N`, `pantalla TFT ON`);
dormido, enseña teselas rellenando (`modo pintado`, `cola N`). En las dos vías `vídeo=true` y los
`KB/s entregados` medidos con `tools/fps.ps1`. El tamaño del encoder es el panel de la Kove
(600x1024) y el teléfono es 1080x2400, y el log escribe los dos ratios: **si la Kove estira el frame
espejado o lo encaja en una letra es una medida de campo**, no un hecho de código.
