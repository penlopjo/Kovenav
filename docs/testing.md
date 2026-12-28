# Banco de pruebas de KoveNav (`tmp/`)

Los ficheros que producen las pruebas, las sondas, los benchmarks y las sesiones de campo
van **todos** a `tmp/`. La raíz del repo es el repo: código, docs y Gradle. El directorio
está en `.gitignore`, no lo lee Gradle, no lo lee el app, y no se commitea nunca.

El motivo no es estético: la raíz llegó a tener 70 logs, PNG y volcados de uiautomator,
48 de ellos **commiteados** (63 MB de `keys-*.log` dentro de git), y un `git clean -fd` o
un `gradlew clean` se lleva por delante la evidencia de la sesión que se estaba midiendo.
`tmp/` está ignorado, así que `git clean -fd` **no** lo borra (haría falta `git clean -fdx`).

## Las reglas

1. **La raíz no guarda artefactos.** Un `.log`, `.txt`, `.png`, `.xml` o `.json` en la raíz es
   una fuga. `tools/root-sweep.ps1` lo comprueba: sale 1 si encuentra fugas y las mueve a
   `tmp/device/` (la bandeja de entrada). Es el último paso de una cadena de cierre. La lista de
   permitidos es la del repo de verdad (`.git`, `.gradle`, `build`, `.idea`, `app`, `tools`, `docs`,
   `gradle`, `.tmp` y **`.pi`**, la carpeta del agente, que está en `.gitignore`): un directorio nuevo
   en la raíz **es** una fuga hasta que la lista lo nombre.
2. **Una sesión = una carpeta** `tmp/<área>/AAAA-MM-DD-slug/` (slug en minúsculas, sin
   acentos, 15-30 letras). La carpeta lleva `notes.txt`: qué se midió, con qué build, en qué
   hardware, el orden de la prueba y el resultado.
3. **Lo capturado no se edita**: es evidencia. El análisis escribe al lado, en `notes.txt` o
   `stats.txt`; `tools/bench.ps1 -From` escribe `stats.txt` y deja `notes.txt` intacto.
4. **La evidencia de un commit son las líneas del log pegadas en el mensaje**, no el fichero.
   `tmp/` es scratch; lo que sobrevive es el commit y la línea de campo que citó
   `TODO-mando-ui.md`.
5. **La TFT y el manillar se miden en la Kove real** (la regla `[hardware]` de
   `TODO-mando-ui.md`): el JVM prueba la geometría, el encuadre, las claves y el estado, no la
   pantalla de 600x1024 a 320 dpi. Un test JVM verde no cierra una tarea `[hardware]`.
6. **Un benchmark = un cambio.** Se mide antes y después del cambio, con la misma sesión, y se
   escriben los números, no la impresión de "se ve más fluido".

Para investigar parpadeos, anotar la hora del teléfono y grabar la TFT física durante el bloqueo,
desbloqueo y la guía. Comparar esa grabación con las líneas `TFT: transición`, `TFT: medida` y
`el códec se reconfigura` del mismo intervalo. Sin cliente de vídeo, los cuadros se descartan: el
banco puede medir composición y reconexión, pero no el aspecto que ve el receptor de la moto.
Un contador GL bajo tampoco implica por sí solo un fallo: con el mapa quieto se omiten cuadros.

## Areas y scripts

| script | qué hace | dónde escribe |
| --- | --- | --- |
| `tools/tmp-setup.ps1` | crea el árbol, escribe `tmp/README.md` (`-Force` lo reescribe), vacía `device/` | `tmp/` |
| `tools/tmp-setup.ps1 -SweepRoot` | lo mismo, y barre las fugas de la raíz | `tmp/device/` |
| `tools/tmp-setup.ps1 -CleanDays 21` | borra sesiones de más de N días | — |
| `tools/root-sweep.ps1` | guarda la raíz: lista/mueve artefactos, exit 1 = fuga | `tmp/device/` |
| `tools/test-jvm.ps1` | `gradlew test`, copia el informe, da los totales | `tmp/jvm/<fecha>-<slug>/` |
| `tools/sweeps.ps1` | ring-keys (comprobación) y, con `-Apply`, los dos token sweeps | `tmp/sweeps/<fecha>-<slug>/` |
| `tools/capture.ps1` | saca del teléfono log, captura, volcado de vista y lo que el app escribió | `tmp/field/<fecha>-<slug>/` |
| `tools/bench.ps1` | benchmark de campo: logcat de un paseo y los números del frame | `tmp/bench/<fecha>-<slug>/` |
| `tools/bench.ps1 -From <log>` | releer una captura guardada, sin teléfono | `stats.txt` junto al log |
| `tools/fps.ps1 -Log <log>` | los fps que computa el teléfono y los **KB/s entregados** a la TFT (`bytes=` del latido `svc:`); exit 1 si no llegó nada | `fps.txt` junto al log |
| `tools/tft-bank.ps1` | banco de la TFT **sin la moto**: arranca `MirrorService` por `DEBUG_TFT` **con componente explícito** (`am broadcast -n es.penlopjo.kovenav/.debug.TftDebugReceiver -a …`; con `targetSdk` 26+ un receiver del manifest **no** recibe broadcasts implícitos, así que el `am broadcast -a` solo llegaba con `result=0` y el receiver no corría), calienta la pantalla de teselas, abre la puerta apagada con el **timeout de pantalla** (`stay_on_while_plugged_in 0` + `screen_off_timeout 15000`, y espera sin tocar el teléfono: `KEYCODE_POWER` duerme 1,7 s y MIUI lo despierta, y con el USB puesto `mStayOn` fuerza Awake — las dos sesiones del 2026-11-23 quedaron Awake y la letra `A` no se midió). **La puerta se lee como `Dozing` o `Asleep`**: en Android 15 de este Xiaomi `dumpsys power` informa `Asleep` en el reposo, y `Dozing` sólo en la transición. **El USB se cae con la pantalla** (`adb.exe: device offline` toda la ventana), así que **los pans se arman dentro de la app** (`ACTION_PAN_ARM` con `--ei delay_s/pans/step_s`, `banco: pan N de M (▼▼) con la pantalla dormida`) y el banco **no toca el teléfono durante la ventana**; al despertar `adb` vuelve y la ventana la certifica el propio Android (`mLastSleepReason`, `mLastSleepTime`→`mLastWakeTime`, meta `dormido >= 5 s`). La cuenta de la cache se lee con `2>/dev/null` **dentro del shell del teléfono** (el `adb` manda el stderr a stdout y PowerShell lo convierte en `ErrorRecord`). Da `p50`/`p90` de `calentado`, `red` (**partida por la palabra de la puerta de la propia línea**, `móvil apagado` / `móvil encendido`, no por el tipo de línea), `frame`, `pintadas` (`pintadas N de M` del latido) y `pantalla entera` (ms desde la petición: `pantalla nueva <= 1,5 s`, `paneo <= 300 ms` con cache). Los dos ajustes se devuelven al final. `-NoRoute` manda `DEBUG_TFT_PAINT_CLEAN`: la hoja **sin carretera, sin guía y sin vigilancia de radares**, para medir qué amarillo es pintura del panel | `tmp/bench/<fecha>-<slug>/` |
| `tools/tft-client.ps1` | «cliente de la TFT» en el PC: trae por adb el `tft_service.png` que la app vuelca cada 30 s (solo build debug) y lo abre, con la **hora real del pintado** (mtime leído en el teléfono, porque `adb pull` no lo conserva) para descartar PNGs viejos de otro build. `-Loop` vigila y abre cada frame nuevo; `-Seconds N` el ritmo; `-Adb <ruta>` si adb no está en el PATH. ASCII. | `tmp/tft/` |
| `tools/tft-stream-client.py` | **cliente en vivo del frame de la TFT en el PC y su anillo de banco** (Python/tkinter, sin dependencias: Tk 8.6 decodifica PNG nativo). La build de debug pinza **el cuadro real que entra al encoder**: el gancho `debugFrameTap` de `MirrorPaintLoop` se lo pasa en el latido del pintado (solo debug, `null` en release), así el PC ve exactamente lo que recibe la moto — no una réplica —; `debug/TftFrameStream` lo manda por TCP en PNG con una longitud entera de 4 bytes (big-endian) y lleva una sonda de desconexión para que el bucle vuelva al `accept` cuando el cliente se va. El cliente lo pinta en una ventana 600×1024 con fps y reconecta si se cae. **Y manda**: la fila de botones ▲▼●◀▶ inyecta la tecla por `DEBUG_TFT_RINGKEY` (`--es key … --es mode map-zoom --es focus tft`), la puerta del mando de banco: sin manillar en el escritorio es la única forma de pulsar el anillo de la TFT, y con el foco `tft` y el modo mapa(zoom) la tecla mueve la cámara del panel, no el menú del móvil (con el menú en frente los modos de mapa no viven y ▲▼ caminarían el foco). Por USB: `adb forward tcp:9010 tcp:9010`; el stream se arranca con `am broadcast -n es.penlopjo.kovenav/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_STREAM --ei port 9010` (**componente explícito**: los implícitos no lo llegan) y se para con `…DEBUG_TFT_STREAM_STOP`. El servidor se liga a **127.0.0.1**: solo se le llega por adb forward, no queda expuesto en el WiFi. Para ver el pintado (P5 Mapsforge) sin la pantalla de la moto | pantalla (en vivo) |
| `tools/tft-emu.ps1` | actualiza la app y levanta el **emulador de la TFT en el PC**: `forward tcp:9010`, para un stream previo, banco del espejo (`DEBUG_TFT`), stream (`DEBUG_TFT_STREAM --ei port 9010`) y ventana de `tft-stream-client.py`. En este orden y con `-n` en los broadcasts: fuera de orden el cliente conecta pero no recibe cuadro y la ventana se queda vacía. Despierta y fija `stayon` antes que nada (MIUI cae el USB con la pantalla) y arranca `MainActivity` **antes** de los broadcasts (MIUI no despierta un proceso muerto con un broadcast en segundo plano); el stream se confirma leyendo `/proc/net/tcp` **y** `/proc/net/tcp6` (`:2332`, estado `0A`; el `ServerSocket` se liga a 127.0.0.1 pero Android lo publica como IPv6 mapeada, y mirar solo el primero daba falso negativo con el socket vivo) reintentando hasta tres veces. `-Nav` pide además la guía; `-Device` elige móvil cuando hay dos | el log de campo del móvil (la ventana no se puede sondear) |
| `tools/emu-bench.ps1` | banco del mapa del móvil en el **emulador**: compila, instala, una sola instancia del AVD con ventana (mata las previas por el lock), siembra la carta OSM y una ruta de dos puntos, y arranca `MainActivity` con `am start -W` tras conceder permisos con `pm grant`: sin permisos el `onCreate` abre el diálogo del sistema y la ruta sembrada no se restaura, y `monkey` reutiliza la tarea vieja sin desplegar nada | `tmp/device/<fecha>-emu-bench/` |
| `tools/tft-telemetry-probe.ps1` | **A35, la caza de la telemetría de la cabecera**: abre el puerto de control `17818` de la moto (`-Ip` del hotspot), escribe los paquetes del handshake que la app ya conoce (`HEARTBEAT_PACKET`, `pingPacket`, `-Send` hex opcional), y vuelca la respuesta en hex crudo **sin decodificar** durante `-Seconds`. La lectura (qué campo es autonomía/litros/batería) se escribe en `notes.txt`, no sobre la evidencia. Salida ASCII (PowerShell 5.1 lee el `.ps1` en la página ANSI). Si sale una trama `EE FD` + JSON, el parser entra en `core/KoveProtocol.kt` + `KoveState.bikeRangeKm` / `KoveState.bikeFuelL`, y la fila `Aut`/`Comb` deja de pintarse `sin dato` | `tmp/device/<fecha>-telemetry/probe.log` |
| `tools/kove-shape.ps1 -Png <png> -Color FFFF00` | la **forma** de un color, no su cuenta: clasifica cada fila y cada columna muestreada en `vacia`, `fina`, `rellena`. `filas: … rellenas 14` es un polígono; `filas: finas 16, rellenas 0` es una línea. Usa `GetPixel` (en PowerShell 5.1 no hay sobrecarga de 4 argumentos para `Marshal.Copy`, y `LockBits` se cae) | stdout |

Los scripts escriben ASCII: Windows PowerShell 5.1 lee el `.ps1` en la página de código del
sistema, así que los acentos del código llegan como mojibake. Los acentos viven en los docs.

**`adb pull` saca lo que hay en la sdcard, no lo que el build de hoy pintó**: si el servicio de pintado
no arranca (la mesa detrás de `Dibujar patrón` no puede poner la app en primer plano, y la guardia lo
registra con `ForegroundServiceStartNotAllowedException`), `pulls/tft_service.png` es el archivo **viejo**
del build anterior. Antes de leer un PNG de la TFT se lee la hora de la línea `pintado: frame compuesto
volcado` (o `debug: frame compuesto volcado`): si la hora no está en la sesión, el PNG no es de la sesión.

**El teléfono de mesa duerme detrás de `Dibujar patrón`**: `input keyevent 224` lo despierta y
`input swipe` abre el lock, pero el patrón es del rider, así que **los taps de UI no se pueden
scriptar en la mesa** (el dump tras el swipe solo muestra `Dibujar patrón`). La puerta de mesa es
`am start -n es.penlopjo.kovenav/.MainActivity` + el log: `dumpsys activity services` contesta el
estado del servicio en primer plano (`isForeground=true foregroundId=1001 types=0x00000018`),
`logcat -b crash` las muertes y el log de la app las líneas del servicio. Una puerta que necesita
dedo (la ventana de capturar pantalla, `Iniciar mirroring`, el anillo de la Kove) se prueba **en la
moto**, no en la mesa.

## El teléfono (medido con el Xiaomi conectado)

`local.properties` da el SDK con el escape de Java properties (`sdk.dir=C\:\\Users\...`), así que
`capture.ps1` y `bench.ps1` lo desescapan antes de llamar a `adb`.

```
$ adb devices -l
pbf6aeyp5p4dxss4  device  model:24117RN76E      # Android 16, Xiaomi
$ adb get-state
device
```

`get-state` es una orden de `adb`, **no** de `adb shell` (esta última responde
`inaccessible or not found`). El estado se pregunta antes de capturar: un teléfono offline no da
error en `exec-out`, da un fichero de 0 bytes. El USB de este teléfono se cae al bloquear la
pantalla: `adb devices` quedó vacío a media extracción, así que la pantalla va encendida y
desbloqueada durante la captura.

Los ficheros del app salen de su caja `Android/data/es.penlopjo.kovenav/files` con `adb pull` (log
1.7 MB, `tft_frame.png` 1.5 MB, `tft_service.png` 128 KB, `tft_paint_debug.png` 140 KB, teselas
`mapcache/11_*_roadmap.png` de 100-143 KB). `run-as` responde `Permission denied`: el build
instalado no es debuggable, así que la caja es la puerta directa, y `run-as` queda como respaldo
para un build de debug.

Desde PowerShell `/storage/...` llega intacto. Desde un shell MSYS (git-bash) `/storage` se
convierte en `C:/Program Files/Git/storage`, y hay que escribir `//storage/...`.

Los PNG salen validos y con el lienzo que se espera: `tft_frame.png`, `tft_service.png` y
`tft_paint_debug.png` son **600x1024** (el lienzo de la Kove), `phone.png` es **1080x2400**, y las
teselas `roadmap` de `mapcache` **600x1024**. `tmp/dark-map-crop.py` (herramienta de sesión, usa
`tools/png-probe.py` como librería) saca la **rejilla** de `dark` del área del mapa (16x16 celdas) y el
histograma de los colores dark, para saber **dónde** está el negro y no sólo cuánto: la primera rejilla
(`tmp/bench/2026-11-26-dark-crop/`) puso el bloque negro del `bank2` en `x 110..410, y 560..700` (15,6 % del
área) y dijo que el fondo pintado es `Color.rgb(20, 27, 34)` y nunca negro, así que el PNG medido era **el
espejo del teléfono** (la puerta `pintado` nunca abrió). C2 sigue abierto hasta rejilla sobre un frame pintado.
`capture.ps1` comprueba la firma PNG y saca la
dimension en la lista: un fichero de 119 bytes que se llama `.png` es el texto del error de `run-as`,
y el script lo borra. (Medido: la primera versión de `Pull-Cmd` escribió **199** de esos stubs; se
borraron de la sesión.)

## Pruebas JVM

La ventana virtual propia y su transición a pintado necesitan además una prueba en el teléfono y en
la TFT física: apertura con permiso de overlay, mapa y mando, apagado/encendido y reconexión de vídeo.
Las pruebas JVM de `MirrorPathGateTest` cubren la selección de camino, no la composición de Android.
`DEBUG_TFT` fuerza el pintado anterior para preservar las mediciones de `tools/tft-bank.ps1`; no valida
la ventana virtual.

`gradlew test` (desde Windows, `.\gradlew.bat test`) son **110 clases y 775 tests** (2026-12-26, todos verdes). La fuente de verdad es el propio run (`tools/test-jvm.ps1` copia el XML a `tmp/jvm/`); los números de este doc se sincronizan con él. Dependencia de test nueva (Todo T0.3): `org.json:json` — el android.jar "mockable" deja los métodos de `org.json` sin mockear (`RouteStore.save` los usa), y el artefacto real los sombrea en el classpath de test. Referencia histórica (2026-11-28, 51 clases y 394 tests): con `QueueCapTest` (5),
`TileLayerCacheTest` (3), las 3 pruebas nuevas de `RouteRecalcUiTest` (el estado literal en la línea), las 3
nuevas de `RouteLineTest` (**las dos puntas del raíl**, **la salida como borde de abajo**, y **la barra del
raíl entre los centros de la salida y la llegada**), las 2
nuevas de `RouteLineTest` de **la cota de lo que se ve desde el manillar** (A32: la banda 100-200 m en `core`, y
las palabras del log que la miden en campo), la
prueba nueva de `TelemetryTest` (7) (**Bat, Aut, Comb** en el orden del rider, la fila `-` con la unidad,
la línea de la puerta, la mesa de lecturas indexada por la palabra del rider (el crash `Key Bat is missing in
the map` del 2026-11-27), y **la unidad del odómetro en una sola puerta** (Todo T0.6: `bikeKm`/`odoLabel`,
factor inferido 0,1 de los logs de `tmp/`; el rider lo confirma en campo)) y la
prueba nueva de `MapCentreTest` (**el centro del área que el rider ve**, con las bandas medidas, y la cámara
pintada allí).
El informe vive en
`app/build/reports/tests/testDebugUnitTest/index.html`, que el próximo `clean` borra; por eso
`tools/test-jvm.ps1` copia el XML y el HTML a `tmp/jvm/`.

### Sonda directa de Map Tiles en Android

`MapTilesAccessTest` contiene pruebas instrumentadas **optativas**, no una integración del mapa
en la TFT. `roadmapSessionAndTile` crea una sesión `roadmap` y descarga una tesela mundial de la API
oficial desde el móvil. `composeRoadmapViewport` solicita la atribución y compone en memoria las
teselas de un cuadro de 600×1024, centrado en Madrid y sin rotación. Comprueba que las teselas se
decodifican y que la atribución no está vacía, pero no verifica visualmente el cuadro ni muestra
la atribución o el mapa en una pantalla salvo que se active también `mapTilesShow=true`. Con ese
argumento abre durante 60 segundos una vista exclusiva del build de depuración, con el mapa fijo y la
atribución recibida; no es una salida de TFT, ni incorpora GPS, ruta o mando.
`movingRoadmapViewport` compone tres posiciones simuladas de Madrid, con orientaciones de 0°, 45° y
90°; solicita la atribución para cada área y comprueba que los cuadros cambian y sus esquinas están
opacas. Con `mapTilesShow=true` muestra cada cuadro 10 segundos. No prueba movimiento real ni mide
la continuidad con la pantalla apagada, y descarga de nuevo las teselas de cada cuadro sin cache.
`animateRoadmapViewport`, también con `mapTilesShow=true`, muestra primero el área completa y después
anima durante 15 segundos un zoom y desplazamiento dentro de ella. No pide teselas nuevas durante la
animación. Comprueba el progreso y cuenta llamadas de dibujo; el percentil de intervalos de dibujo no
es una medición de fotogramas presentados ni de la TFT. No simula GPS ni prueba desplazamiento fuera
del área inicial, actualización de teselas o continuidad con la pantalla apagada.
`liveRoadmapViewport`, con `mapTilesShow=true`, desplaza durante 20 segundos la cámara simulada y
solicita periódicamente las teselas y la atribución del área visible en el momento de la petición.
Entrega cada imagen junto a su atribución; mientras llega la siguiente pueden quedar bordes vacíos.
Repite descargas sin cache y puede generar más cargos que las otras sondas. Comprueba la llegada de
coordenadas de tesela nuevas, no la fluidez percibida ni los fotogramas entregados a la TFT. No
prueba GPS real, cortes de red ni funcionamiento con el móvil apagado.
`tiledRoadmapViewport` repite esa trayectoria conservando temporalmente los píxeles completos de las
teselas solicitadas para el área visible, sin precargar otras teselas. Al cambiar la rejilla descarga
un conjunto nuevo completo y su atribución para toda el área de las teselas; no utiliza cache de
producción. Mide los dibujos con cobertura geométrica incompleta y exige menos de un 25 % en esta
prueba concreta. Pueden aparecer huecos durante la descarga. No verifica validez HTTP de cache,
conectividad limitada, presentación real de fotogramas, GPS ni TFT.
`screenOffRoadmapViewport` requiere además `mapTilesSleep=true`: presenta primero un mapa y abre un
servicio de depuración con notificación y wake lock parcial limitado; espera a que el teléfono deje
de estar interactivo y compone tres cuadros nuevos, comprobando ese estado antes y después de cada
petición. La prueba usa el hilo de instrumentación, no el motor productivo, y no demuestra salida
de vídeo, GPS, mando, continuidad prolongada ni funcionamiento en la TFT. El dispositivo debe
apagarse por inactividad: con este Xiaomi hay que desactivar temporalmente «mantener encendido al
cargar» y ajustar el timeout; anotar y restaurar ambos ajustes. ADB puede desconectarse hasta despertar
el teléfono. No se debe cambiar esos ajustes sin permiso.
`encodeRoadmapViewport`, con `mapTilesEncode=true`, compone un cuadro con la atribución completa en
un pie y lo entrega al escritor GL usado por el pintado y a un codificador H.264 aislado; cuenta
cuadros codificados y cuadros clave sin guardar imágenes ni vídeo. No usa `PresentationEncoder`,
su bomba ni el socket de la moto: sin `mapTilesDecode` no prueba la descodificación, y no demuestra
atribución legible en la TFT ni funcionamiento con la pantalla apagada. No conecta con la moto.
Con `mapTilesDecode=true` también descodifica un cuadro H.264 en memoria y compara su luminancia con
el mapa original y los píxeles claros del pie. Detecta diferencias grandes en esas regiones, pero no
demuestra legibilidad de la atribución ni verifica los colores, la TFT o su descodificador.
Con `mapTilesPump=true` en lugar de la sonda de códec aislado usa la configuración y bomba de
`PresentationEncoder` y recibe los bytes por TCP de loopback en el móvil. Comprueba el primer paquete
con SPS, PPS e IDR y lo descodifica en memoria; conecta un `GlFrameWriter` directamente a la superficie
para evitar que `paintFrame` guarde el PNG de depuración. No prueba `paintFrame`, `MirrorService`,
el socket de la moto, la TFT ni la pantalla apagada. La bomba actualiza el contador global de cuadros:
ejecutar solo con el servicio de TFT parado.
Añadir además `mapTilesPumpSleep=true` abre la actividad y el servicio de depuración, espera la
inactividad y pinta durante al menos cinco segundos con el móvil no interactivo. Comprueba el estado
antes y después de cada pintado y en cada envío al receptor local. Usa un bitmap fijo descargado antes
del apagado; no comprueba peticiones, GPS, mando, transiciones ni continuidad prolongada. La prueba
corre en instrumentación, no en `MirrorService`, y requiere restaurar los ajustes temporales de
pantalla, con autorización previa. ADB puede desconectarse hasta despertar el móvil.
Con `mapTilesPumpRefresh=true` además solicita otra posición simulada tras apagarse, comprueba que el
mapa ha cambiado y envía ese cuadro y su nueva atribución por la bomba local. La descarga precede a la
apertura del codificador: no prueba actualización de cuadros durante un flujo de vídeo ya abierto.
Añadir también `mapTilesPumpLive=true` mantiene abierto el mismo codificador y receptor TCP local:
exige paquetes mientras descarga la posición nueva, cambia el bitmap con su atribución y comprueba
cuadros clave descodificados de ambas posiciones. Durante la descarga el códec repite el último cuadro;
no verifica fluidez percibida, GPS, mando, TFT, desconexiones ni uso prolongado.
Con `mapTilesKoveTcp=true`, `encodeRoadmapViewport` usa además `KoveTcpServer` real ligado solo a
`127.0.0.1`. Un cliente local comprueba la cabecera de vídeo y el primer cuadro enviado por el
codificador, y lo descodifica en memoria. Abre los tres puertos de la Kove únicamente en loopback:
hay que parar `MirrorService` antes. No valida el handshake de control, reconexiones, hotspot,
la TFT física ni pantalla apagada. No conecta con la moto.
`mapTilesPhysical=true` prepara una sonda **instrumentada y optativa**, no un modo de la app:
exige también `mapTilesPhysicalConsent=true`, `mapTilesPhysicalSsid` con la SSID exacta `CQKY_…`,
`mapTilesProbe=true` y `mapTilesEncode=true`. Solo abre los puertos en la IP de esa Wi-Fi, con
`MirrorService` parado y una red por defecto validada para internet; vigila que no cambie la red.
Enseña durante 60 s un mapa fijo simulado de Madrid con atribución y para después; no hay ruta,
GPS ni mando. La prueba cuenta bytes y pintados no interactivos, pero no certifica que la TFT los
muestre o que el texto sea legible. La prueba física exige autorización específica, condiciones de
uso verificadas, moto detenida y observación del usuario; la clave actual solo se autorizó para
pruebas locales. Solo se han comprobado las guardias de consentimiento y selección de SSID, no el
arranque, la limpieza, el límite de tiempo ni la conexión de esta sonda física. No ejecutarla hasta
resolver esos requisitos y comprobarla con hardware.

Ninguna prueba guarda la imagen ni escribe la clave o el token. Usan `MAPS_API_KEY` del build y envían
el paquete y el SHA-1 del certificado Android. Ejecutarlas puede consumir cuota y generar cargos; sin
el argumento explícito se omiten. La instalación puede detener la sesión actual de la app:

```powershell
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=es.penlopjo.kovenav.MapTilesAccessTest" "-Pandroid.testInstrumentationRunnerArguments.mapTilesProbe=true"
```

Para ver el cuadro, ejecutar solo `MapTilesAccessTest#composeRoadmapViewport` y añadir
`"-Pandroid.testInstrumentationRunnerArguments.mapTilesShow=true"` a esos argumentos. El móvil debe
estar desbloqueado y en primer plano; la prueba cierra la vista al terminar y no guarda la imagen.
Para las otras sondas sustituir el nombre del método por `movingRoadmapViewport` o
`animateRoadmapViewport`, `liveRoadmapViewport` o `tiledRoadmapViewport`.
Para la prueba de vídeo usar `MapTilesAccessTest#encodeRoadmapViewport`, `mapTilesEncode=true` y,
para comparar también el cuadro descodificado, `mapTilesDecode=true`; para probar la bomba real con
TCP local, usar `mapTilesPump=true` en su lugar. Para la prueba combinada de pantalla apagada añadir
`mapTilesPumpSleep=true` y `mapTilesPumpRefresh=true`; para la actualización con el flujo abierto
añadir `mapTilesPumpLive=true`.
Para probar el servidor Kove en loopback, usar `mapTilesKoveTcp=true` con `mapTilesEncode=true`,
sin activar las otras sondas de bomba.

Un resultado correcto con una clave sin restricciones **no demuestra** que la API rechace un paquete
o certificado incorrectos. Para producción se necesita una clave independiente, restricciones
adecuadas y una comprobación negativa; las peticiones directas dejan un riesgo residual de abuso.

```
powershell -File tools/test-jvm.ps1                                    # las 110 clases
powershell -File tools/test-jvm.ps1 -Slug route-frame -Filter es.penlopjo.kovenav.RouteFrameTest
```

El filtro va a la variante de debug: `test` es una tarea de ciclo de vida y no acepta
`--tests` (medido: `Unknown command-line option '--tests'`), y un filtro sobre todas las
variantes falla porque la variante release no tiene tests.

Qué cubre cada clase (la lista corta, para elegir el filtro):

- `MapCentreTest` — el centro y el encuadre del mapa (`MapCentre.frameOf`, `topPaddingPx`), y ahora el
  **rail de la izquierda**: `leftPaddingPx` (la banda + el hueco, y el sysBar que manda si la banda está vacía),
  `railHeightPx` (la distancia entre la pared de arriba y el borde de arriba de la carta), y `visibleCenterX`
  (el centro que cae **a la derecha** de la línea).
- `MapLeftBandTest` — la banda de la izquierda (6): el **borde derecho** de la carta de la línea, publicado en la
  ranura `line`; el padding que la cámara paga; el centro que se va a la derecha; el raíl entre las dos paredes
  (la hoja `🛣` de la carta sube la pared de abajo, y el raíl crece; la carta de giros del SDK es la ranura `sdk`); las tres bandas dejando un rectángulo
  visible; y la **sala de la línea en guía**, con las medidas del teléfono: fondo de la columna de guía 1224 px,
  borde de arriba de la carta 1500 px → sala 228 px = **76 dp**, que pasa el suelo de la línea (`KoveScroll.LINE`,
  2 filas de `BAR_ROW` = 52 dp) y **no** pasa el suelo de páginas `KoveScroll.MIN` (120 dp): con el suelo viejo la
  línea no se pintaba nunca. El raíl **no se capa**: toma toda la sala entre las paredes, y `lay` reparte las marcas por todo el raíl. Con la carta de ruta cerrada (`top -1`), la pared de abajo es el fondo de la pantalla: la sala que deja la banda de guía es la sala de la línea, y ocultar la carta no deja la línea sin pared. En el móvil del campo (1080x2400, density 3,0): carta de
  104 dp a 4 dp de la esquina — la carta **pegada** al borde (`KoveSpace.LINE_EDGE`, la petición del rider de
  2026-11-29) = borde 324 px, padding 348 px, centro 636 px (540 px sin banda, en la pantalla del campo), raíl
  228 px, y rectángulo visible de 576x328 px entre las tres bandas.
- `PositionArrowTest` — la **flecha** del rider en la línea de la izquierda (4): el chevron apunta **arriba** (el
  raíl corre de abajo hacia arriba, así que arriba es la dirección que la ruta sube), las alas caen **por debajo**
  de la muesca (es un chevron, no un triángulo) y la forma es **simétrica** alrededor del eje de la columna; los
  cuatro puntos caben en el cuadrado unitario; `scaled` pone la **punta en la cabeza del relleno** (el tip en el
  `y` del canvas, el cuerpo cuelga hacia abajo) y las alas llegan a los dos bordes del cuadrado, así que la flecha
  ocupa la columna del raíl y no entra en las etiquetas; y el cuadrado es `KoveSize.ARROW` = `MARK_R` dos veces,
  más ancho que la barra (`BAR_H`) y dentro de la fila (`BAR_ROW`).
- `MapBottomBandTest` — la banda de abajo: el **borde de arriba** de la carta de ruta (la carta cuelga
  del fondo, en la esquina izquierda, y se pinta planeando **y** guiando), el hueco que la carta deja
  libre, el bloque de rutas de `🛣` abierto **dentro** de la carta (el bloque sube la banda, y el
  encuadre cae entre el panel `🗺` y las filas del bloque), el **techo de media pantalla** (un padding
  que se traga la pantalla hace que `newLatLngBounds` responda un zoom degenerado), y el centro del
  encuadre que cae **entre** el panel `🗺` abierto y la carta.
- `MapLayersTest` — los códigos de teselas medidos en el servidor de teselas desde Europa
  (`lyrs=s` sin etiquetas en la UE, `lyrs=y` híbrida con etiquetas).
- `MapPrefetchTest` — la cola de la vecina: el rect crecido, la capa `z-1`, el corredor de la ruta, la
  clave `z_x_y_layer` de la cache, y el `z <= 2` que no pide nada.
- `MapProjectTest` — la proyección única lat/lng → px, y el mapa que gira con el rumbo.
- `RouteRecalcUiTest` (8): la regla del recálculo interno — el SDK y el router ocultan la carta de ruta
  **sólo guiando**, y mantienen la línea visible; las sondas de planificación del rider no cierran la
  carta; `publishEnvelope` renueva la carretera sólo guiando; y **la línea lleva el estado literal de
  las dos superficies** (`guiando / sin guiar · carta abierta/cerrada · bloque abierto/cerrado`), porque
  la frase vieja (`la carta no estaba abierta`) era la misma en los tres casos que no ocultan, y B1 no se
  puede cerrar sobre ella. Prueba de campo: guiar, salirse de la ruta, la carta desaparece y la línea
  sigue pintando la carretera nueva (**A23**).
- `MapTopBandTest` — la banda de arriba: el borde inferior de lo que el teléfono cuelga del
  techo, que la cámara paga como padding, incluida la columna de guiado (`SLOT_GUIDANCE`) con la
  carta de radar y la barra, y la **carta de giros del SDK** (`SLOT_SDK`, la ranura más alta,
  medida en la vista `trip_pager_container` del SDK, el contenedor de la carta de giro **y** la
  siguiente maniobra, no la carta suelta); retirar la carta del SDK (guía parada) devuelve la banda a la app.
- `GuidanceArrowTest` — el glifo de la instrucción OSRM que lee la TFT (`TftGuidance`) y la carta
  de radar del teléfono: izquierda, derecha, rotonda, cambio de sentido, llegada.
- `OsmRealReplyTest` — la respuesta **real** de `routing.openstreetmap.de` (fixture de Valladolid→Madrid):
  `geometries=polyline` es de **5 dígitos**, el odómetro de cada paso cierra sobre su `distance`, y la
  rotonda responde sin `exit_count`.
- `OsmStepsTest` / `OsmGuideTest` / `OsmVoiceTest` / `OsmRouterTest` / `OsmRouteTest` / `OsmRecalcTest` —
  la guía del router: pasos de OSRM con iconos Kove, guía de 1 Hz con el maniobra del paso siguiente, las
  bandas de voz 400/120/150 con memoria por paso, la URL `lon,lat`, la línea polyline/GeoJSON/GPX, y el
  **recálculo fuera de la ruta** (`OsmRecalcTest`: 8 s sostenidos, no repite en 120 s, el rider entra
  primero, las paradas de detrás caen, el destino se mantiene, la firma del plan abre memoria nueva).
- `GpxKmlTest` (9) — la ida y vuelta del GPX en código puro: `buildGpx` escribe (`wpt` + `trkpt`),
  `parseKoveNavGpx` lee **sólo los `wpt`** (reimportar un export no duplica paradas), el reconocimiento
  por `creator="KoveNav"`, los nombres con `& < > "` sobreviven al escape, el orden de los atributos no
  importa, un fichero sin `wpt` lee vacío, una vuelta cerrada (inicio = fin) entra con sus dos
  paradas gemelas, y **un fichero inválido lee vacío sin lanzar** (Todo T1.1: XML roto, texto que no
  es fichero alguno y fichero vacío — la puerta de compartido los pinta como «no se pudo abrir»):
  el parser acepta también `rtept` (además de `wpt`/`trkpt`), y **el `<ele>` sobrevive la ida y la
  vuelta** (Todo T3.1: entera sin decimales espurios, decimal con punto y `Locale.US`; un punto sin
  altitud vuelve con `null`).
- `RouteImportTest` (7) — las paradas de un fichero importado llegan al SDK como **coordenadas**
  (Todo T0.2): `routeOf` da a cada punto la clave `coord:lat,lng` con el nombre en `primary` (los
  ids `import:fichero:i` viejos los rechaza el backend del routing y la guía perdía las paradas);
  una vuelta cerrada **no lleva claves duplicadas** (el punto de cierre se cae, sin sufijos: la
  anilla y el `✕` clavean por place id); la clave se escribe con `Locale.US` (en un móvil español
  `"%.5f"` partiría la clave en cuatro trozos); `destinationsOf` manda `placeId = null` + el
  `LatLng`; `migratedId` convierte las entradas `import:` guardadas con coordenadas; y la línea de
  aviso de muchas paradas sale sobre el umbral conservador y no por debajo.
- `RouteReplaceTest` (3) — la puerta `RouteOps.replaceRoute` (Todo T0.3) con un contexto de
  preferencias en memoria: **con guía en marcha no sustituye** (devuelve `false`, la carta no se
toca, y el log dice `hay una guía en marcha`); sustituye escribiendo la carta, registrando las
coordenadas de los stops `coord:` y guardando el JSON; y la lista vacía vacía la carta por la misma
puerta. Es el primer test que cruza `RouteStore.save`, de ahí la dependencia `org.json:json`.
- `RideLocationSourceTest` (6) — las reglas puras de la fuente común de posición (Todo T0.4):
  `RideUsers` (el GPS corre mientras haya usuarios; el mismo owner dos veces es uno; soltar un
  owner que no está no cambia nada; soltar el último para el GPS) y `carriedBearing` (el rumbo
  vale solo con velocidad > 1,5 m/s; **parado conserva el último**; fix sin rumbo conserva el
  último; sin último, -1). `acquire`/`release` necesitan Android y se ven en campo por sus
  líneas de log (`posición: alta/baja de …`).
- `RideAlerterTest` (4) — las reglas puras del avisador común de voz y vibración (Todo T0.5,
  extraído de `RadarWatch` sin cambiar su comportamiento): `shouldAlert` — con el interruptor de
  voz apagado no se habla; un episodio nuevo se dice; **el episodio ya dicho no se repite**; y la
  memoria de episodios cae con `resetEpisodes` (el mismo radar en otra ruta es un episodio nuevo).
  El buecer no mira el interruptor (el radar lo avisa por las dos vías).
- `SharedLinkTest` (10) — la regla **pura** de lo que resuelve un enlace compartido (Todo T1.1):
  `geo:lat,lng`, las URLs de Maps con `@lat,lng`, con `!3d..!4d..`, con `q=`/`query=`/`destination=`
  (el nombre sale del label `/place/`), los enlaces cortos (`maps.app.goo.gl`, `goo.gl`) como
  `Target.Short` para seguir fuera del hilo principal, el texto suelto con coordenadas al inicio como
  punto, un enlace pegado a mano manda la regla del enlace y un URL que no es de Maps es búsqueda.
  Valida rangos de lat/lng (95, 0 no es un punto). La actividad `ShareImportActivity` y sus
  lecturas de fichero/enlaces necesitan Android y se ven en campo por su línea de log (`share:`).
- `RouteLibraryTest` (8) — la biblioteca de rutas y favoritos (Todo T1.2) en código puro: la ida y
  vuelta del JSON (coordenadas sí, sin coordenadas `null`), guardar un nombre ya usado **sustituye**
  paradas y fecha y se queda la id y el nombre originales, renombrar a un nombre usado no hace nada,
  borrar dos veces no borra otra cosa, el **fichero corrupto** es una biblioteca vacía sin lanzar
  (y lo que falte dentro de una entrada se lee como vacío), los favoritos clavean por nombre y el
  `★` sabe si un resultado ya es favorito. La persistencia (`RouteLibraryStore`, filesDir, escritura
  atómica) y las puertas de la carta necesitan Android y se ven en campo por su línea de log
  (`biblioteca:`).
- `RangeWarningTest` (6) — la regla **pura** del aviso de autonomía y repostaje (Todo T1.3):
  sin ruta el aviso es el tanque en la reserva (`autonomía <= reserva`), con ruta es `km restantes >
  autonomía - reserva`; la **histéresis** mantiene el aviso encendido hasta recuperar 5 km de margen
  (el banner no parpadea en el borde); las lecturas **viejas** (> 10 min, la moto apagada) o ausentes
  son `NO_DATA` y caen el aviso encendido; la reserva es ajustable; y el banner y la frase de voz sólo
  se pintan/dicen con aviso. El muestreo (`RangeWatcher`: posición, ruta, voz, líneas de log) necesita
  Android y se ve en campo por su línea de log (`autonomía:`).
- `SunTimesTest` (8) — el cálculo solar **puro** del modo noche (Todo T1.5): al mediodía del ecuador
  es de día y a medianoche de noche; el sol de medianoche (verano norte) y la noche polar (invierno)
  salen solos, **ningún caso polares lanza** y la elevación se queda en [-90, 90]; `effectiveNight`
  fija la paleta en `DÍA`/`NOCHE` y `AUTO` sigue al sol; el `🌙` cicla `Día → Noche → Auto` y vuelve;
  y la etiqueta del modo (`nightPreferenceLabel`) es la palabra de las dos superficies. El watcher
  (`NightWatcher`: posición, latido de 60 s, líneas de log) necesita Android y se ve en campo por su
  línea (`noche:`).
- `WeatherPlanTest` (14) — el muestreo, la hora de paso y la clasificación **puros** del tiempo en
  ruta (Todo T1.4): muestrear cada ~30 km con tope de 10 puntos y **sólo lo que queda por delante**;
  clasificar (lluvia ≥ 50 %, rachas ≥ 50 km/h, ≤ 3 °C, tormenta WMO ≥ 95) con **`null` = «sin dato»,
  no amenaza**; la hora de paso (final + 2 h, tope 48 h) y **sin velocidad no se inventa**; la velocidad
  media de `avgSpeedKmh`; y `threatLine` — la amenaza **más próxima** en forma `"lluvia en km 40 ·
  14:30"` (o `null`), el texto que pintan la carta y la TFT. El cliente (`WeatherClient`) y el watcher
  (`WeatherWatcher`) necesitan Android/red y se ven en campo por su línea de log (`tiempo:`).
- `WeatherClientTest` (6) — la **red** del tiempo en ruta (Todo T1.4): `urlFor` (coordenadas a 2
  decimales, forecast horaria de 2 días), `parseHourly`/`parseBlock` sobre un JSON de Open-Meteo
  (temperatura/rachas con `d()`, probabilidad/código con `i()`), y un fallo de red es `null` **sin
  bucle de reintentos**. La petición real (`HttpURLConnection`) necesita Android y se ve en campo.
- `TelemetryTest` (10) — la mesa de la carta de telemetría: las filas en el orden del rider, la fila sin
  dato con la unidad (`Bat - %`), las lecturas indexadas por la palabra del rider (el crash del 2026-11-27),
  la lectura de la cabecera (`Aut`/`Comb`/`Odo`) con el centinela -1 como `-`, las puertas de log
  (`stateLine`/`paintLine`), **la unidad del odómetro en una sola puerta** (Todo T0.6: `bikeKm`/`odoLabel`,
  factor 0,1 inferido de los logs de `tmp/`), los parciales A/B apagados por defecto (Todo T2.1), **la fila
  `Odo` apagada por defecto con su lectura de cabecera** y **la fila de presión solo si la cabecera reporta
  > 0** (Todo T2.4: medido en campo, `tire_pressure` llega a 0; sin unidad y sin alertas hasta conocerla).
- `TripMeterTest` (8) — los parciales A/B **puros** (Todo T2.1): la fuente `bike.trip` manda y el GPS
  es respaldo; **nunca se mezclan fuentes**; se ignoran `-1`/`0` y los saltos hacia atrás; `resetA`/
  `resetB`/`resetAll` y `restore` descartan la base. Las filas de la carta y el reinicio desde Ajustes
  necesitan Android y se ven en campo.
- `WaypointBearingTest` (5) — el rumbo a la siguiente parada **puro** (Todo T2.1): el objetivo es la
  primera parada **en orden de ruta** que queda por delante (semiplano delantero `|flecha| <= 90°`) y aún
  no alcanzada (`<= 30 m`), no la más cercana; la flecha relativa se pliega sin costuras en 0/360; sin
  parada objetivo devuelve `null` antes que mentir. El pegamento Android (`WaypointWatcher`) y el pintado
  (carta del móvil y TFT) se ven en campo.
- `FallDetectorTest` (11) — la máquina de estados **pura** de la caída (Todo T2.2): un bache en
  marcha no dispara (la bici rueda), una frenada sin impacto fuerte tampoco, y el móvil caído del
  soporte sólo dispara si la bici se para, no se mueve 30 s y la orientación queda encerrada (≥ 45°);
  el movimiento en `SUSPECT` cancela; la sensibilidad divide el umbral de impacto (más sensibilidad,
  umbral más bajo). El servicio (`SosService`: acelerómetro, cuenta atrás, notificación) y el envío
  (`SosSender`: SMS, contactos) necesitan Android y se ven en campo por su línea de log (`sos:`).
- `SosMessageTest` (5) — el mensaje **puro** del SOS (Todo T2.2): el enlace de Maps lleva punto
  decimal (`Locale.US`: una URL con coma la rompe Google Maps) y seis decimales (~0,1 m); el texto
  lleva la hora en la zona horaria del teléfono; el modo prueba se marca «PRUEBA · »; y `maskPhone`
  tapa todo salvo los 3 últimos dígitos (un número de ≤ 3 dígitos queda entero tapado). El envío real
  (`SosSender.sendSms`) necesita Android y se ve en campo.
- `MessageRuleTest` (6) — el remitente de mensajes en la TFT (Todo T2.5) en código **puro**: sólo categoría
  mensaje, sin resúmenes de grupo ni permanentes, sólo las apps permitidas (WhatsApp y Telegram; la app de
  SMS por defecto la suma el listener), y el mismo remitente como máximo una vez por ventana de 60 s (el
  borde exacto pasa; un reloj hacia atrás no bloquea para siempre). `Candidate` no tiene campo para el
  texto del mensaje: la regla no puede filtrar lo que no recibe. El cableado
  (`KoveNotificationListener`, la app de SMS por defecto, el `sendJson`) se ve en campo.
- `CurveAheadTest` (7) — las curvas peligrosas (Todo T2.6) en código **puro**: la recta no tiene
  curvas, el remuestreo deja muestras a ~20 m, un giro a 90° es una curva en su km, el hairpin es
  una curva (los puntos consecutivos se agrupan), la escuina son dos curvas, la antelación nunca
  baja de 150 m y crece con la velocidad, y la ventana incluye la curva en la que el rider está
  (margen de pocos metros por detrás). Los umbrales (30°, 150 m) se ajustan en campo.
- `SpeedAlertTest` (3) — el aviso de velocidad (Todo T2.6) en código **puro**: `NONE` nunca avisa,
  sólo se avisa en escalada (la misma severidad no se repite, sin vuelta atrás) y las palabras del
  log y la voz son las del rider. Los umbrales del SDK (15 %/30 %/20 s) se ven en campo.
- `TrackGuardTest` (10) — el guarda de la ruta sin guía (Todo Fase D, D1) en código **puro**: a más
  de 1 km de la línea es fuera de ruta (el mismo 1 km que `OsmGuide`), a 84 m dentro; la dirección
  contraria sólo se juzga en movimiento (≥ 1.5 m/s) y con rumbo válido (parado o `-1` no se juzga);
  180° contra rumbo 0 es en contra, 90° (curva en L) no; 119° no avisa y 121° sí; la diferencia
  angular que cruza el norte no tiene costura (350↔10 son 20); sin dos puntos no hay línea que
  guardar. El watcher (episodio una vez por salida, histéresis de ~3 s, voz + buecer + log) es
  cableado y su puerta se ve en campo por sus líneas de log.
- `AemetAlertsTest` (11) — los avisos AEMET (Todo Fase D, D2) en código **puro**: parsea un
  FeatureCollection real (costeros amarillo de Girona, propiedades intactas, anillo simplificado
  a 10 vértices), nivel por la palabra (el `Nivel_*` es interno de AEMET), palabra del fenómeno,
  ventana de 24 h (el borde exacto entra), dedupe por `code`, punto dentro del polígono (con
  hueco), ruta que lo pisa, rojo primero y el que antes empieza, línea del rider y línea de la
  carta (`cardLine`: el peor primero + «· y N más»); texto malformed no inventa avisos.
- `TarGzTest` (5) — el lector del `.tar.gz` de AEMET (D2): gzip de ida y vuelta, ficheros
  regulares sí y directorios no, prefijo ustar, cuerpos que no son múltiplo de 512 y basura que
  no inventa ficheros ni bucla.
- `PoiSearchTest` (7) — la búsqueda de POI offline (Todo Fase D, D3) en código **puro**: las
  categorías desde las etiquetas OSM (`amenity=fuel`, restaurantes/cafés, alojamientos), el radio
  de 5 km con dedupe y orden por distancia, el mapa deslizante con tope de tejas y la línea del
  rider (`lineFor`) con la distancia de `RoadPois.distLabel`.
- `RouteRepairTest` (11) — la reparación de rutas GPX (Todo Fase D, D4) en código **puro**: los
  segmentos por hueco >2 km, el segmento de camino más largo, los duplicados <5 m, el zigzag
  enderezado por la cadena codiciosa, el bucle cerrado que no es zigzag, el tope de reordenación
  y la línea del log. Los puntos se construyen sobre un meridiano con el radio de `Geo`.
- `MapTracksTest` (13) — las reglas puras de las tracks del mapa (Todo Fase D, D5): los defectos
  por defecto, la visibilidad, la inversión, los tres ciclos de estilo, el nombre repetido que
  sustituye y conserva id, las envolventes, la ida y vuelta del JSON, el fichero corrupto que es
  lista vacía, la lectura generosa y las **palabras que lee el rider** (`colorWord`/`widthWord`,
  la mesa que comparten el log y los chips).
- `TrackStylesTest` (3) — la mesa compartida de estilos (D5): los cinco colores de `Color.kt`, la
  transparencia como porcentaje del token (100/70/40 %) y los tres grosores de `KoveStroke`
  (6/8/14). Corre en JVM porque `Color` de Compose es una value class.
- `AemetAlertClientTest` (2) — el descubrimiento del `.tar.gz` (D2): el href real del 2026-12-28
  y la ausencia de enlace. El resto (descarga, descompresión, parseo) es cableado de red y se ve
  en campo por sus líneas de log `avisos:`.
- `MaintenanceTest` (12) — el mantenimiento (Todo T2.7) en código **puro**: los elementos por
  defecto nacen **sin intervalos inventados** (intervalo 0 = «sin ajustar», el progreso es `null`),
  el progreso y el estado siguen al odómetro (el borde exacto del 80 % ya es «pronto»),
  «hecho hoy» registra km y día, `setInterval` no admite negativos, `addItem` ignora duplicados, la
  reconciliación del BLE **no cuenta doble** los km del hueco GPS, el odómetro efectivo manda la
  lectura en vivo con BLE y base + GPS sin él, el paso GPS descarta saltos (>500 m), velocidades
  espurias (>55 m/s) y precisión mala (>50 m), y el JSON hace ida y vuelta con fallback a los
  defectos si el fichero falta o está corrupto. Los umbrales (80 %, filtros del paso GPS) se
  ajustan en campo.
- `ElevationProfileTest` (8) — el perfil de altitud (Todo T3.1) en código **puro**: los km acumulados
  son la geometría de la app (`RoadPois.km`), la gráfica se reduce a ≤200 puntos **conservando
  siempre el primero y el último**, las series cortas se dejan solas, el desnivel cuenta cambios de
  10 m o más y la ondulación de ±5 m no acumula desnivel espurio (método del ancla), `of` no
  inventa datos (menos de dos puntos, sin alturas o cuentas que no casan → `null`) y en una
  escalera larga el umbral de 10 m cuenta 490 de 500 m. El umbral (10 m) se ajusta en campo.
- `CurvinessTest` (9) — la puntuación de curvas de las alternativas (Todo T3.3) en código **puro**:
  la recta puntúa ~0, la escuina de un cruce **no cuenta** (giro de 90° partido por la rejilla =
  dos deltas, y la racha con recta antes y después es un cruce), dos quincones en la misma recta
  tampoco, una flexión real de 90°/km sí puntúa, el mismo giro al doble de camino vale la mitad,
  la horquilla con radio >1000 m no acumula espurio, `scoreOf` devuelve `null` sin geometría y la
  puntuación no depende de la densidad de la poligonal (la rejilla de ~20 m de `CurveAhead` la
  fija). Los umbrales (`ACTIVE_DEG = 25`, `CROSS_DEG = 60`, `STRAIGHT_DEG = 15`) se ajustan en
campo. (3 tests más en `OsmValhallaTest`: los `alternates` decodifican totales/carretera/
  curvidad, la respuesta sin alternativos lleva la curvidad del plan, un alternativo malformado
  se salta.)
- `OfflineZonesTest` (7) — el catálogo de zonas de cartografía offline (Todo T4.1) en código
  **puro**: las 18 zonas medidas el 2026-12-23 contra `data.bbbike.org` (16 comunidades + Ceuta +
  Melilla), **sin Canarias** (BBBike no la pre-genera, y su slug no se inventa), slugs únicos, y el
  patrón de URL del zip `.map` y de su `.md5`. Los tamaños no se prueban: cambian con la
  regeneración semanal y se piden con HEAD al descargar.
- `OfflineMapLibraryTest` (9) — la biblioteca pura de zonas offline (Todo T4.1 P2/P3a): un fichero
  **corrupto es una biblioteca vacía** (nunca un crash), leer es generoso (una zona sin slug se
  descarta, el resto se queda), `markDownloaded` sustituye por slug, `remove` olvida la zona y
  `reconcile` deja sólo las que conservan su `.map` en disco (el disco manda). El progreso y el
  error de la descarga son transitorios (P3b) y no se persisten.
- `MapSourceTest` (9) — la regla pura del conmutador de cartografía (Todo T4.1 P4b) y la oferta
  contextual OFFROAD→OSM (P7): `MapSource` es la elección del rider entre Google (en línea, el
  defecto) y OSM (Mapsforge); la clave de prefs ida y vuelta, el defecto Google ante una clave
  desconocida, el aviso contextual que sólo salta con OSM elegido y cero zonas descargadas, y la
  oferta que sólo salta con ruta OFFROAD, carta Google y sin descartar (la elección se respeta:
  la app nunca cambia sola).
- `PanelSlotTest` — la regla de un solo slot (`🗺` capas, `🛣` rutas, la fila de chips de paradas, cuya
  puerta es la pill) y de la puerta `🛣` del bloque de
  rutas **dentro de la carta**, en el estado compartido, no en un layout: la TFT pulsa las mismas puertas,
  `🛣` solo abre/cierra filas, la fila de chips cierra el bloque de rutas, y una sola clave `card` para `Calcular` y
  las filas (el `routes` de la segunda copia no vuelve). El test fija, además, que `📍` **no** es una clave
  de `RemoteUiKeys`: la fila tiene una llave, la pill. Y fija el **gate de la superficie de búsqueda**
  (`core/SearchRules.kt`): la píldora, los chips y los resultados sólo existen con la carta **vacía** y sin
  guía; la pill **no abre** la fila cuando hay paradas; un stop escrito en la carta **cierra** la superficie
  entera (texto escrito incluido); y `● doble` no cierra una superficie que no está en la pantalla.
- `PanelLayersTest` (19) — la panel pintada se pinta **por secciones**, y el frame paga sólo la sección
  que cambió (`core/PanelLayers.kt`, causa del `panel 46 ms` de `tmp/bench/2026-11-27-bank5/`): el primer
  frame paga todo; nada cambió no paga nada; un latido de GPS ensucia sólo `barra` y **no** paga layout;
  abrir la carta de capas es geometría; los dos interruptores globales (`UI en TFT`, noche) toman el árbol
  entero; la guía no ensucia el radar; la puerta de búsqueda cierra `pill`, `chips` y `resultados` juntos;
  la línea del frame nombra las secciones en el orden fijo; el orden es el conjunto completo de
  secciones; y **el banner de autonomía paga su propia sección** (`autonomía`, Todo T1.3): la firma es el
  texto pintado (`rangeBanner`), así que un aviso que se enciende, se apaga o cambia sus km repinta sólo
  el banner, y el latido de la GPS ni la lectura de autonomía de la carta de telemetría lo tocan; **el aviso
  del tiempo en ruta paga su propia sección** (`tiempo`, Todo T1.4) con la firma del texto de
  `WeatherPlan.threatLine`, **el aviso AEMET en ruta paga su propia sección** (`avisos`, Todo Fase
  D, D2) con la firma del texto de `AemetAlerts.cardLine` (la misma mesa que pinta la carta del
  móvil), y **los parciales A/B pagan la carta de telemetría** (Todo T2.1) con la firma de
  la etiqueta pintada (`partialA`/`partialB`, vacía si la fila está apagada), de modo que acumulan y
  repintan sólo la carta y el latido de la GPS no los toca; **el rumbo a la siguiente parada paga su
  propia sección** (`rumbo`, Todo T2.1) con la firma del texto de `WaypointBearing.label` (vacía si no hay
  parada), de modo que un rumbo que llega, se apaga o cambia sus km repinta sólo `rumbo`; **el odómetro y la
  presión pagan la carta de telemetría** (Todo T2.4) con las firmas `odo`/`tire` (vacías si no se pintan: fila
  apagada, o presión que la cabecera no reporta), de modo que una lectura nueva repinta sólo la carta y un
  dato que no se pinta no ensucia nada. La tanda que lo mide en el teléfono es **C5**.
- `PoiSamplingTest` — el muestreo de POIs del corredor, función pura de la polilínea: el rider es el
  primer círculo, los círculos caminan de 1,5 en 1,5 km, el radio de Search es 1,5 km, y el filtro de
  la carretera tira un POI a 2,0 km y deja uno a 0,8 km. La radio de re-busca sigue siendo la cobertura
  de los círculos, no el km recorrido. **El filtro de la lista (1,0 km) es la parada que el rider puede insertar,
  y no es la cota del raíl**: la prueba fija que un POI a 0,8 km está en el corredor y **no** se pinta en la
  línea (`RouteLine.MAX_OFF_KM`, 150 m, A32).
- `CalcVariantsActiveTest` — `Calcular` de la carta: la carta con un stop es activa, la carta vacía
  dice que no hay destino, y la petición al router usa la coordenada del pin y salta la parada sin
  coordenadas; la carta vacía **no abre** el bloque de filas. La tanda de `Calcular` **abre** el bloque de
  rutas de la carta (el panel `🗺` y la UI de paradas ceden el hueco, y la segunda tanda no cierra la lista).
  `Seguir` cierra la carta al arrancar, `●` en una fila de resultados (la puerta `RouteOps.insertStopInRoute`,
  que sólo responde con la carta **vacía**, `SearchRules`) no la cierra, y `🛣` abre solo el bloque de filas sin cambiar la carta.
- `RouteCardRulesTest` — la regla compartida de la carta: la carta se pinta solo cuando hay ruta,
  `🛣` abre el bloque de filas, `Calcular` y `Seguir` están activos con una parada, y la carta
  vacía desactiva las dos puertas.
- `RadarCorridorTest` — la busca de radares contra el censo real del APK (`assets/radars-es.tsv`).
- `RadarMathTest` — la geometría de la gestión de radares (km a lo largo de la ruta, orden, y el corte
  de 50 m: una cámara a 46 m de la carretera entra, una a 11 km sale, y una carretera paralela a 1,5 km
  no es un radar de la línea.
- `RemoteUiRingTest` — las claves del anillo QXS: constructores, unicidad de las constantes.
- `RouteDrawTest` — el plan del overlay de rutas cuando cambia el Flow: puntos con coordenadas en orden,
  un stop sin coordenada no se pinta, y la carta **vacía** o una ruta sin coordenadas pide `CLEAR` (no
  un `draw` vacío), que es lo que quita el gráfico anterior del mapa.
- `RouteFrameTest` — el encuadre de la ruta entera en la parte visible del mapa.
- `RouteOrderTest` — dos paradas iguales pegadas se rechazan, el orden de las paradas.
- `RouteLineTest` — la línea de la izquierda (28): paradas y destino, tipos tickados, la etiqueta es la carretera
  **por delante** (`kmAhead`, redondeada a un decimal), **la cota de lo que se ve desde el manillar** (`the_poi_cut_is_the_band_the_rider_set`: 100-200 m, y más
  estrecha que la del corredor de paradas, 1,0 km; `the_cut_words_measure_the_band_in_the_field`: `cota 150 m`, `2/4 dentro`, `2 fuera`, la más lejos que entra y la más cerca que se queda fuera, y **las dos palabras de vacío no son la misma cosa**: `ningún tipo tickado` (los ticks vacíos) frente a `el corredor no tiene POI de los tipos tickados (N en el corredor)` (los ticks están, el corredor es de otro tipo — medido en el teléfono el 2026-11-28, la línea pintada decía `☕ Café 📷 Radar` y `ningún tipo tickado` en la misma línea); `a_poi_off_the_asphalt_is_not_painted`: entra la de la vera (122 m) y no entran la de la carretera paralela (300 m) ni la del camino (1,9 km)), el corte de 50 m para radar,
  lo de detrás no se pinta, el raíl acaba en la última parada, el radar solo si la fila está on, la cámara mira
  y cae dentro de 50 m, el tope de 7 del móvil, **la dirección del raíl** (`the_rail_runs_bottom_to_top`: el km 0
  es la fila de abajo `railH - rowH`, la `🏁` es la fila de arriba `y = 0`, la mitad de la carretera es la mitad del
  raíl, y la fracción de relleno es la misma que pinta la pantalla), **la escala del `lay`** (cada fila pinta en el
  slot de su km **medido desde abajo**; dos marcas pegadas no se empujan: la prioridad `🏁` > `●` > `📷` > corredor
  se queda la fila y la otra se cae), el raíl estrecho (las filas que no caben caen, y la última no sale del raíl),
  **la carta sin resumen de POIs** (la mesa de tipos es `kindsLabel`, y la carta no pinta pie de cuenta), los glifos
  de la mesa `RoadPois.CATS` (el radar no tiene tipo de Places), y la línea sin carretera.
- `RouteLineTest` — el Tbt viejo y la carretera del SDK (3): con la guía **parada** (`guiding = false`),
  `remainingMeters = 0` de la guía anterior **no** pone el disco en la meta (el par sale de la carretera, `kmNow = 0`
  en el km 0); la poligonal del SDK (`RouteRoad.of(paradas, envelope)`) proyecta `⛽` y `🏁` en la carretera real de
  una carta de **una sola parada**; `RouteRoad.of` gana el envelope con 2+ puntos, un punto no es carretera, y la
  longitud es la de la carretera elegida (33,3 km de envelope frente a 50,0 km de la recta). En guía, un radar a
  40 m se pinta, y uno a 1,0 km se tira antes del raíl.
- `RouteLineTest` — la carretera del SDK (4): `RouteLine.progress` **con guía** es `totalMeters` /
  `remainingMeters` (36 km de ruta, 24 km andados, relleno 2/3); **en planificación** es la poligonal recta de
  las paradas, y sin posición el `kmNow` es `null`; una **carta de una sola parada** pinta la `🏁` al final del
  raíl con el `totalKm` del SDK (el POI no se pinta: no hay poligonal), y las marcas del corredor se **escalan**
  a la fracción (`scale = totalKm / poligonal`: la gasolinera de la mitad de la recta cae a la mitad del raíl
  cuando la carretera del SDK es el doble de larga).
- `LinePoiAjustesTest` — las filas de Ajustes de la línea (5): la clave `ajustes/line-poi::gas` es teléfono-único
  (Ajustes no se espeja, `ui/PhoneUi.kt` no se escanea), la sección `line-poi` no es la sección `poi-cats` de los
  chips de paradas,
  la fila es la mesa `RoadPois.CATS` (7 categorías, una clave por fila, el radar con `type = null`), el tick escribe
  `KoveRuntime.roadPoiCats` (la misma Flow que los chips de paradas, el mismo pref `road_poi_cats`, redondo join/split) y el raíl
  contesta en el segundo, y la línea es read-only (ninguna clave de anillo: la puerta de avisos sigue siendo
  `RemoteUiKeys.LAYERS_RADAR_WATCH` y la del censo `CHIP_RADAR_LIST`).
- `RouteVariantsTest` — las 4 variantes (los 4 combos de `avoidHighways`/`avoidTolls`), el
  orden de la sonda y el orden que se lee.
- `StopInsertionTest` — el slot de `●` sobre un resultado (`RouteOps.insertStopInRoute`): el km en el que
  se inserta la parada.
- `QueueCapTest` (4) — el presupuesto de la cola de teselas (`cappedQueue(need, cached, existing, max)`,
  `QUEUE_MAX = 40`): una pantalla que pide 50 queda en 40; lo que ya está en cache no consume
  presupuesto; una cola llena no toma nada; y el room es `40 - cola`. Como `need` viene ordenado centro
  primero, las teselas que caen son los bordes lejanos, y el pan siguiente los pide de nuevo. La caída
  escribe `mapa: cola topada en 40 · la pantalla pedía N · centro primero, los bordes caen y el pan
  siguiente los pide`. El banco lo tiene que medir (`cola max < 40`, **C4**).
- `TileLayerCacheTest` (3) — la clave de la capa de teselas pintada, `layerKeyOf(lat, lng, z, capa, rumbo,
  memVersion)`: la misma clave es un blit de la capa cacheada; un tile que aterriza sube `memVersion` y la
  capa se repinta; el pan, el zoom, la capa y el rumbo cambian la clave. Es el arreglo de `frame p90 16 ms`
  de `bank4c` (la cámara quieta entre pans repintaba las mismas teselas), y la tanda que lo mide es **C5**.
- `TftBitFactorTest` (7) — la mesa de bits/píxel **por camino**: el espejo paga fotografía fija (3) con cuadro
  clave cada 1, el pintado paga por capa (foto 3, carretera 2) con clave cada 5; la capa que paga lo mismo no
  reinicia, el bitrate de la foto es 1,5× el de la carretera, y la mesa de los caminos se lee con `ofPath` /
  `keyframesOfPath`. La puerta del reinicio la lee el `paintLoop` en su propio hilo.
- `KoveTcpPortsTest` — los puertos TFT (15456 vídeo, 17818 control, 15457 heartbeat) y el rebind que heló la
  TFT el 2026-11-22: el primer servidor liga los 3 puertos y `listeningPorts()` responde 3; el segundo
  servidor sobre los mismos puertos **no liga ninguno** (`openPorts()` = 0) y se queda con 0 listening —
  nunca puede ser el sumidero del encoder; tras `stop()` de A, B liga los 3; y el servidor del pintado no
  liga el puerto de vídeo. Sockets reales en loopback. 4 pruebas.
- `CameraMirrorRuleTest` — la regla de la cámara de las dos pantallas: el panel empuja al teléfono sólo con
  el espejo de cámara encendido y el panel mandando; con el chip apagado el teléfono conserva su mapa
  (válvula de escape) y **la cámara del panel se publica igual**, porque el pintado no tiene otro mapa que
  pintar. 3 pruebas.
- `MirrorPathGateTest` (11) — la puerta de las dos vías del encoder, escrita una sola vez en
  `core/MirrorPathGate.kt`: la cadena `mode` **nunca** bloquea el arranque del pintado (la marca de «el
  pintado está vivo» es el pintado mismo, `frameSource != null`), un pintado vivo no se rearranca en cada
  latido de pantalla, el espejo necesita consentimiento y token no gastado, soltar una proyección que no
  existía **no** gasta el token, la aceptación que llega con el mirroring en marcha abre `startEspejo` desde
  `onStartCommand`, **la pantalla da el camino al entrar y luego escribe su línea sin cambiarlo**
  (`screenLine`: el pintado aguanta con el móvil encendido, el espejo deja de volcar y la display se duerme),
  **la puerta del espejo se abre con el productor del codificador y no con la cadena `mode`**
  (`mirrorDoorOpen`: la medción del banco del 2026-11-28 dejó el pintado sin entrar, `sin escritor GL` y
  `frames=0`, porque el servicio escribió `mode = espejo` antes de llamar a la puerta), y el anillo se pinta
  sólo en el pintado (en el espejo la pantalla es de otra app). Es la puerta que dejó la
  Kove en `Starting full screen nav...` con `frames=0 … sin escritor GL` el 2026-11-24.
- `MirrorFrameTest` (7) — la display virtual sigue el **aspect de la captura**; `encaja` conserva la pantalla
  entera sin deformarla y añade bandas, `estira` asigna sus cuatro esquinas a las de la TFT, y la antigua
  preferencia `recorta` se migra a `encaja`. Las dos filas de Ajustes consumen la mesa y escriben su línea;
  `mirror/MirrorTextureProducer.kt` aplica el viewport. **La prueba en la moto sigue pendiente** (`[hardware]`).
- `WifiConnectRuleTest` (10) — la regla de «Conectar moto», escrita una sola vez en
  `WifiProbe.connectStepOf`, en `WifiProbe.selectGateOf` y en `WifiProbe.scanStateOf`: dentro del hotspot sólo
  queda la ventana de capturar; la SSID **guardada** (`hotspot_ssid`) **y a la vista** la selecciona la **app**
  desde la propia app (`selectSavedBike`: sugerencia sin preguntar + `disconnect()`), no se vuelve a elegir y no
  se abre Ajustes WiFi; la red guardada **fuera de rango** (`NOT_SEEN`, la lista **tiene** datos y la moto **no**
  está en ella) **no** suelta la red con internet, porque sin nada que unir el móvil queda offline en medio de la
  ruta; y **la lista vacía de `El sistema no deja escanear desde la app` (la respuesta normal de este Xiaomi con
  Android 16) NO es "la moto está fuera de rango"**: `UNKNOWN` deja que la app pida la red guardada sin verla, porque
  cerrar la puerta sobre una lista vacía escribió `la WiFi guardada … no está al alcance` con la moto encendida y el
  móvil nunca entró; la SSID que sólo empieza por `CQKY` (la Kove del vecino) **no** es la guardada, así que la app
  **no** cambia de red; la pulsación que no teclea usa lo que la app sabe; una SSID nunca unida es la pantalla de
  elegir red; la SSID se compara recortada y sin mayúsculas (el `connectionInfo` de este teléfono llega
  entrecomillado), y `CQKY_…` / `KOVE…` son la red de la moto en la lista.
- `ModeToastLineTest` — las palabras del aviso de `● largo` y la puerta que las callaba en la Kove: los tres
  modos nombran el modo y lo que hacen ▲▼◀▶ y `●` en él; los dos modos mapa **no son ring-live en la
  pantalla del mapa** (el panel `la TFT` y el `map` del teléfono), que es la razón de que la línea pintada
  se dibuje **antes** de la puerta del anillo, y no dentro; el ciclo de la pulsación recorre
  UI → mapa(zoom) → mapa(paneo) → UI; y **el estallido pintado de la Kove tiene palabras para cada modo
  que caben en una sola fila** (`modeCardLines` sale de la misma puerta que el Toast, y la caja del
  estallido topea en `GUIDE_CARD_W` con el relleno `PAD`, en la escala `TITLE` + `BODY`), la razón de
  2026-11-24 (`no se ven los toast de cambio de modo del mando remoto en la TFT`). El aviso **vive un
  tiempo pequeño** (el `LENGTH_SHORT` del Toast, 2000 ms, acotado entre 1200 y 3000), la banda queda libre
  al acabar, **una pulsación reemplaza** el aviso anterior (el post de caducidad viejo no mata las palabras
  nuevas) y las palabras **no son llave del anillo**. 5 pruebas.
- `PanelBandTest` — las ranuras de la banda del pintado, como matemática pura (densidad 2.0, factor 0.7,
  banda 640 px): la columna de tejas de 6 y 7 cabe en la banda; la carta de la línea paga el raíl
  inicial (`BAR_ROW × INITIAL_RAIL_ROWS`) + una fila `META` + **su propio padding** (`KoveSpace.LINE_PAD` dos veces);
  después ocupa el hueco medido entre capas y ruta. La guía inicial y el 35 % de la carta de ruta
  caben juntas — si la suma cruza la banda, la carta de ruta se pinta debajo de la línea, la tapa que el
  rider reportó; la carta de capas abierta empuja las tejas con su altura **medida** (`bandAfterLayers`),
  y la letra de carta (`KoveSp.META`) se queda sobre el suelo de 1,5 mm del paso de píxel de la cabeza;
  y **el estallido del modo no paga ranura** (`burstBoxPx`: `TITLE` + `GAP` + `BODY` + dos `SM`, 2,8 mm y
  1,96 mm): cuelga del centro de la banda, sus dos bordes están dentro de la banda, y las ranuras se
  comprueban **sin** bloque de modo — la carta fija que el jinete rechazó (2026-11-24) pagaba una ranura y
  empujaba la carta de radar, la hoja de capas, la columna de tejas y la píldora. 6 pruebas.
- `RingMountTest` — quién manda una marca en el anillo (regla 2, una superficie una llave una marca),
  sacado del layout a `core/RingMount.kt` por la lectura de 2026-11-24
  (`tmp/field/2026-11-24-burst-no-ui-ring`, *no se marcan los iconos activos en modo UI* con los cuadros
  llegando a la moto): `TftPaintPanel` es un árbol de vistas **sin ventana**, y las cinco puertas del anillo
  pedían `isAttachedToWindow`, así que `syncRing` vació las llaves de la TFT
  (`mando: modo UI: pantalla de la moto no registra controles en pantalla`) y `paintRing` respondió antes
  de dibujar. La regla: la marca está en el anillo cuando el árbol está montado (ventana **o** árbol del
  pintado, `panel.ring.treeLive`) **y** la vista está dibujada. La ventana manda, el árbol montado manda sin
  ventana, el árbol cerrado no manda, la vista no dibujada no está, y la tabla de verdad de ocho casos es la
  única tabla — ninguna layout escribe el estado. 5 pruebas. La mesa que lo midió: el banco del debug por adb
  (`DEBUG_TFT_RING`) reproduce el paseo (modo UI, móvil despierto, dueño `map`, foco `+`) sin moto y sin
  mando: antes **0** píxeles de color anillo en el frame compuesto, después **1313**, caja
  `x 508..586 · y 258..342`, y las llaves de la TFT registradas
  `N ◎ + − 🗺 🛣 pill card-start card-clear card/calc`.
- `PanelAlphaTest` — la mesa de la transparencia: **0 % es la carta opaca** (byte de alfa 255 en los dos
  modos, y el pigmento no se mueve), el paso quita 25 bytes al 10 %, el byte 51 queda al techo y al clamp,
  y las dos cartas de CartoDroid son **posiciones del slider** (byte 112 en 56 % de día, byte 204 en 20 %
  de noche). La carta pintada de la Kove recibe la misma mesa, y las letras, la hairline, el anillo y los
  acentos no desvaneen. 6 pruebas.

## Comprobaciones estáticas (antes de marcar `[x]`)

```
powershell -File tools/sweeps.ps1          # ring-keys: la paridad de claves teléfono/TFT
powershell -File tools/sweeps.ps1 -Apply   # los dos token sweeps (EDITAN) + la comprobación
```

- `tools/ring-keys.ps1` es una **comprobación**: exit 1 = el anillo de la moto es mentira
  (la TFT anilla una clave que el teléfono no registra, o el teléfono anilla una que la TFT no
  dibuja). Su salida se guarda en `tmp/sweeps/`.
- `tools/token-sweep.py` y `tools/tft-token-sweep.py` son **formateadores**: reescriben los
  literales a mano de `ui/*.kt` y del árbol de vistas del panel hacia las tablas de
  `ui/theme/KoveDesign.kt`. Editan código, así que solo se ejecutan cuando se piden, y la
  revisión es `git diff`. En un árbol limpio son idemponentes (medido: `-Apply` no produce
  diff), así que correrlos antes de un commit es seguro.
- La cadena de cierre de una tarea es `test-jvm.ps1`, `sweeps.ps1`, el lint con baseline
  (`gradlew :app:lintDebug`) y `root-sweep.ps1`. El lint lleva `app/lint-baseline.xml`: los
  hallazgos revisados a mano viven ahí — las llamadas de ubicación del SDK
  (`followMyLocation`, `requestLocationUpdates`) ya envueltas en `runCatching` con su línea de
  log para el rider, y los `StaticFieldLeak` de singletons que guardan el contexto de la
  aplicación (`BleAutoConnect.activeContext`, `KoveRuntime.ble`/`display`, revisados el
  2026-12-22: ninguno es fuga real); un error **nuevo** rompe el build, los de la baseline no.
  Los warnings se reportan pero nunca son fatales. Para regenerar el baseline: borrar el
  fichero y correr `lintDebug` (el primer run falla porque los errores dejan de filtrarse, pero
  reescribe el baseline; el segundo pasa).

## Benchmarks de campo

El app escribe una línea por latido con el tiempo que el rider paga
(`mirror/TftPanelOverlay` y el escritor TCP): `frame X ms (panel P · teselas T · capa C)`,
`escritura TCP X ms (peor P, L lentas)`, `último pintado X ms (subida S · swap W)`.

```
powershell -File tools/bench.ps1 -Slug panel-cache -Clear -Grow -Seconds 300 -Note 'tejas y capa'
powershell -File tools/bench.ps1 -Slug tft-idle              # el buffer de ahora mismo
powershell -File tools/bench.ps1 -From tmp/bench/2026-11-18-tft-frames/bench.log
```

- `-Clear` limpia el anillo y `-Grow` lo pone a 16 M (`adb logcat -G 16M`): la captura de un
  paseo entero no cabe en el buffer pequeño.
- La captura es un **volcado del buffer** al final, no un proceso en segundo plano: en la bici
  el teléfono va en el bolsillo, y la única forma sin manos es pedalear, parar y volcar.
- El volcado es **binario** (los registros que dieron la vuelta no son texto), así que los
  números se leen tras quitar los NUL: medir el `frame` en el fichero crudo da números que
  cuentan el ruido (medido: p50 de la escritura TCP 16 ms en el crudo frente a 0 ms en el
  limpio). `bench.log` se queda crudo como evidencia, `bench.clean.log` es la copia sana.
- El regex del frame es **perezoso**: el número del panel está dentro de `(panel 3 · teselas 1
  · capa 2)`, y un `.* panel` voraz nunca casa (el espacio antes de `panel` es un paréntesis).
- El teléfono offline bloque `exec-out` en `- waiting for device -` y escribe un fichero vacío
  que parece una captura: `get-state` se pregunta antes de capturar.
- La cadena quedó **medida con el teléfono conectado** (`tmp/bench/2026-11-18-kove-bench`, `-Clear
  -Grow -Seconds 15`): `frame min 11 | p50 12.3 | p90 15 | max 15`, `panel p50 4`, `teselas pintadas
  p50 8.7`, `TCP p50 0 (peor 1)`, y `-From` reproduce los mismos números. Con 3 lecturas el p90 es la
  lectura más alta, así que la corrida corta **prueba la cadena** (limpiar, volcar, sanear, contar) y
  no compara: el número contra el que se compara es el del paseo completo.

**Referencia de la primera corrida** (`tmp/bench/2026-11-18-tft-frames/`, panel en capa
cacheada + teselas, 49 lecturas, teléfono Xiaomi + TFT 600x1024). `p50` es **mediana**, no media: la
función `Stat` de `bench.ps1` y `fps.ps1` da la mediana, porque con media una cola larga se disfraza
en el promedio:

| medida | min | p50 | p90 | max |
| --- | --- | --- | --- | --- |
| frame ms | 2 | 6 | 13 | 23 |
| panel ms | 2 | 8 | 21 | 21 |
| teselas pintadas | 0 | 3 | 7 | 22 |
| teselas en memoria | 0 | 6 | 6 | 6 |
| escritura TCP ms | 0 | 0 | 0 | 246 |
| peor escritura | 0 | 1 | 2 | 14518 |

**La meta son 30 fps, y el código ya la pide**: `TFT_FPS = 30` y `PAINT_INTERVAL_MS = 33`
(`mirror/MirrorService`). El teléfono tiene presupuesto para 30: pintar el panel cuesta 10 ms p50
(p90 19), subir la textura 1 ms, swap 3 ms, y la escritura TCP 0-1 ms p50, que son 15 ms de los 33 de
la cadencia. Con frames P el encoder paga ~2 KB por frame, o sea **60 KB/s a 30 fps**
(`mirror/PresentationEncoder`).

**Lo que la corrida de hoy midió es 0 fps entregados** (`tools/fps.ps1`, log de 6 h de
`tmp/field/2026-11-18-kove-check`, 2953 tramos de 5 s):

| medida | min | p50 | p90 | max |
| --- | --- | --- | --- | --- |
| fps **computados** por el teléfono | 0 | 7.8 | 10.6 | 11.6 |
| **ENTREGADOS a la TFT (KB/s)** | 0 | **0** | 0 | 0 |
| tramos sin bytes | — | 2953 de 2953 | — | — |
| frames descartados | — | — | — | 103800 |
| `vídeo=true` / `vídeo=false` | — | 0 / 3261 latidos | — | — |

`bytes=NKB` del latido es `bytesSent` (el cable hacia la pantalla), y en la sesión entera fue 0. La
línea `Mirror: N frames descartados: la TFT no tiene abierto el puerto de vídeo` llegó a 103800. El
contador `frames` dice que el encoder corre, **no** que un frame llegó a la bici: `MirrorService` lo
escribe en el latido, y `fps.ps1` sale con **exit 1** cuando no se entregó nada. Una sesión así no es
un número de benchmark, es la prueba de que la Kove no está recibiendo.

Corrección de la lectura anterior: `última red X ms` / `red X B` del latido es la **descarga de la
tesela desde internet** (`mirror/TftMapSource`), no el cable a la pantalla. Esos 318 ms p50 / 482 p90
limitan cuándo llega una capa al panel, no cuántos fps van a la Kove.

La banda que se defiende en la calle, con el puerto de vídeo abierto: **KB/s entregados p50 ≥ 60**
(30 frames de ~2 KB), con `frame ms p90 < 13` y `vídeo=true` en todos los latidos. Si `bytes` no crece,
la corrida se lee como "la pantalla no recibe", y el enlace se arregla antes de tocar el panel.

El `peor` de la escritura TCP llegó a 14518 ms en la sesión: un corte de la WiFi de la moto,
no un frame. Un benchmark se lee con la línea de campo al lado (el log dice
`publicación→red sin publicación`, `sin fallos`, `salida por datos del teléfono`), y el
`p90` es el número que el rider siente, no el promedio.

### La puerta de la pantalla TFT

La pantalla de la Kove no entra porque el app pinte. Entra cuando la cadena de la moto está completa:

1. el teléfono está en el hotspot de la moto, con la moto encendida;
2. `Iniciar mirroring` desde la app, con el **BLE MAC `CQKY_…`** y el **SSID del hotspot** de la moto;
3. la TFT abre primero el puerto de control (`17818`), la app manda la orden de mirroring;
4. la TFT abre entonces el puerto de vídeo (`15456`), y el `bytes` del latido empieza a crecer.

El log lo dice con nombres: `la TFT no abrió el puerto de control`, `frames descartados: la TFT no tiene
abierto el puerto de vídeo`, `el móvil se ha ido del hotspot: está en MOVISTAR_7E60 (la moto es
MOVISTAR_PLUS_7E60)`. El teléfono puede seguir con internet por datos o WiFi de casa; solo los puertos
TFT van a la red de la moto.

En el diseño actual **no hay pantalla TFT en el teléfono**: no hay `TftActivity` en el manifiesto. El
cuadro sale de dos vías, y **la da la puerta de entrar**: `Iniciar mirroring` con la pantalla encendida
espeja, y el pintado entra cuando la pantalla duerne (`MirrorPathGate.pathOfScreen`). El servicio escucha
`ACTION_SCREEN_ON`/`ACTION_SCREEN_OFF` y escribe la línea del camino con el estado **medido** de la display,
**sin cambiarlo** (`MirrorScreenDoors.screenDoor`):

- **`modo espejo`**: `MediaProjection` + una display virtual con `AUTO_MIRROR` con el **aspect del teléfono**
  (600x1333 en el Xiaomi 1080x2400), y el productor de textura (`MirrorTextureProducer`) encaja la pantalla en
  la panel de la Kove (600x1024) por el viewport de la mesa `MirrorFrame.encajeOf`. La app **no** pide teselas.
  La ventana de aceptación la lanza `Iniciar mirroring` en la activity (sólo una activity puede lanzarla), y el
  resultado viaja al servicio; sin esa aceptación el log lo dice y la TFT sigue pintando teselas. `display N` y
  `pantalla TFT ON (pinta)` en la línea son normales aquí, y `OFF` es la **display virtual** dormida, no el
  móvil (la línea vieja culpaba al móvil con el teléfono despierto, y eso es lo que se corrigió).
- **`modo pintado`**: la proyección se suelta, no hay display, la app compone el frame con sus teselas, con el
  móvil encendido o dormido. `display=-1` y `sin ventana` son normales en esta vía, y el estado de la pantalla
  es el contador del productor (`frames GL`), no `Display#state`.
- **Un códec, dos productores**: al cambiar de camino se suelta el productor (`detachMirror` / `detachPaint`),
  no el códec. El banco de la tanda del 2026-11-24 midió `Mirror: encoder stopped` + `modo pintado` en cada
  notificación que despertaba la pantalla, con la moto en `Starting full screen nav...` y `frames=0`.

En los dos modos lo que prueba que la moto ve algo es `vídeo=true` y `bytes` creciendo, y la línea del modo
(`modo espejo: display N …` / `modo pintado: z … cola N …`). El `receiver` de banco
(`tools/tft-bank.ps1`) arranca la fuente pintada sin la moto, para volcar PNGs en el escritorio; ese camino
no entra en la pantalla de la Kove y entrega 0 bytes. El espejo encendido no se puede sondear sin el móvil:
la proyección la da el sistema, y la pantalla del teléfono tiene que estar encendida.

### La latencia de las teselas (la `A`)

**Con el móvil encendido la Kove espeja la pantalla del teléfono** (`MediaProjection` + `AUTO_MIRROR`),
no la app pintando teselas: así lo pidió el rider y así va el servicio. Las teselas son la vía del móvil
apagado: con la pantalla dormida la proyección se suelta, y la tesela que el teléfono veía en su mapa del
SDK **no** está en la cache de la TFT (la cache del SDK es privada, sin claves `z/x/y`), así que la
pantalla de la moto se llena pidiendo teselas a `mt1.google.com` por los datos del teléfono.

Medido en campo: `última red 318 ms p50`, 482 ms p90, 2133 ms máximo, 6–10 teselas por pantalla con **una
sola conexión** → 2–4 s de mapa vacío al panear (20 s con la cola de 630 ms). La `A` son `PARALLEL = 3`
conexiones, **centro primero**, y vive **sólo en el modo pintado**: encendido el pintado está cerrado (no
hay cola, no hay workers, no hay prefetch). Cada worker tiene su propio socket atado a los datos antes del
`connect`; la lectura fallida cierra ese socket, no los otros. El log lo hace legible: `conexiones N de N
(móvil encendido: 1 conexión / móvil apagado: en paralelo)` y la línea del modo.

La meta, medida en la salida con la moto encendida y `Iniciar mirroring`:

- `tesela del centro < 300 ms`, `pantalla nueva entera < 1,5 s`, `paneo rellena 4 teselas < 300 ms`;
- `teselas pintadas p50 ≥ 6`, `frame ms p90 < 13`, `KB/s entregados p50 ≥ 60`, `vídeo=true`;
- en el log: `conexiones 3 de 3 · cola N · pantalla N` (apagado) y `cola 0` al repetir una carretera
  (todo en cache).
- **cambiar de capa en el pintado reinicia el encoder con el factor de la capa nueva**: `Foto` e `Híbrida`
  pagan 3 bits/píxel, `Carretera` y `Relieve` 2; el log dice `el encoder se reinicia con N bits/píxel
  (capa s) · bitrate N · frames GL N`, y `tools/fps.ps1` mide que la foto no baje de `KB/s p50 ≥ 60` (la foto
  paga 1,5× el alambre de la carretera, y el alambre es el hotspot de la moto). Con el móvil **encendido** el
  factor es fijo: la superficie la escribe el sistema, y el factor se toma al volver a iniciar el mirroring.

Comandos: `tools/bench.ps1 -Slug kove-tile-A -Clear -Grow -Seconds 30` mientras se panea, `tools/capture.ps1
-Slug kove-tile-A -All` al parar, `tools/fps.ps1 -Log tmp/field/<sesión>/logs/kovenav.log`. Si la cola no
llena en la Kove, se lee `última tesela` (la tesela nombró es la que llegó) y `salida por datos del
teléfono`; un `salida por WiFi` significa que las teselas están saliendo por la red de la moto, que no
tiene internet.

**La puerta apagada medida en el banco (2026-11-26, `tmp/bench/2026-11-26-bank4c`)**, con `bank4`
(cache vacía) y `bank4b` (el banco esperaba `Dozing` y el Xiaomi reporta `Asleep`, `espera -1 s`):
`puerta Asleep (espera 3,2 s, timeout 15000 ms) · dormido timeout 47,1 s`, `gate encendido 34 · gate apagado
273 · conexiones 3 de 3 · cola max 50`, `calentado 301 ms` y `teselas 6 de 6` desde el disco, `red APAGADO
min 3 | p50 199 | p90 590 | max 615 (n 273)`, `red DESPIERTO min 0 | p50 318 | p90 482 | max 2133 (n 2214)`,
`pantalla entera min 0 | p50 40 | p90 79 | max 3592`, `pintadas min 0 | p50 6 | p90 12`, `frame p50 9 | p90 16`.
Tres cosas quedaron medidas por primera vez: la `A` del pintado **entra con el móvil dormido**, la tesela del
centro contesta en **199 ms** con esa puerta, y el relleno de la pantalla nueva se mide desde la petición.
Tres cosas quedaron medidas como **falla de la app, no de la herramienta**: la cola llegó a **50** (el
presupuesto del anillo es 40), `frame p90 16` (meta < 13), y el lado **encendido** — el que usa el rider en
marcha, con una sola conexión — no baja de **318 ms** p50.

## Capturas y sondas sin hardware

```
powershell -File tools/capture.ps1 -Slug tft-frames -All -Note 'el frame con tejas'
powershell -File tools/capture.ps1 -Slug ring -Dump -Screen
python tools/png-probe.py tmp/field/2026-11-18-tft-frames/screens/tft_paint.png
node tools/preview/analyze.mjs tmp/field/2026-11-17-phone-ui-dumps/screens/map_screen.png
```

- `capture.ps1` saca el log del app y los PNG que el app escribe en su caja
  `Android/data/es.penlopjo.kovenav/files` con `adb pull`, y la captura de la pantalla con
  `exec-out screencap`. `run-as` es el respaldo para un build de debug: con el build instalado
  (release) responde `Permission denied`. La redirección la hace `cmd`, no PowerShell: PowerShell
  decodea el stdout del programa externo y eso mata un PNG.
- `tools/png-probe.py` (media de color de cada banda del panel) y `tools/preview/analyze.mjs`
  (mapa de luminosidad, bandas, tinta azul/roja) leen un PNG **sin mirarlo**: el asistente no ve
  la imagen, así que la TFT negra se responde con números. Sus entradas viven en `tmp/sim/` y
  `tmp/field/`.
- `tools/qxs-hid.ps1` (feature reports del mando QXS-001) y `tools/qxs-spp.ps1` (el canal SPP)
  son sondas de hardware: su salida es una sesión de `tmp/field/`.
- **El banco del pintado sin moto, sin mando y sin hotspot (puertas del debug, por adb)**: `TftDebugReceiver`
  vive en `app/src/debug` (nunca en un build de release) y responde a
  `adb shell am broadcast -a es.penlopjo.kovenav.DEBUG_TFT_RING -n es.penlopjo.kovenav/.debug.TftDebugReceiver`:
  monta el árbol del panel con `treeLive` (el árbol del pintado, sin ventana), reproduce el estado del paseo
  (modo UI, móvil despierto, dueño `map`, foco `+`), compone un frame y lo vuelca a `tft_ring_frame.png`.
  `DEBUG_TFT_BURST` hace lo mismo con el estallido de `● largo` y `tft_burst_frame.png`, y
  `TftFrameSource.probePanelLayer` vuelca la capa del panel (`tft_panel_layer.png`) mientras el estallido vive
  — **sonda temporal**, se quita cuando la lectura de la moto está en `tmp/field/`. Los PNG se leen sin mirarlos:
  `tmp/tools/ring-rect-probe.py` (píxeles de color anillo y su caja) y `tmp/tools/burst-box2.py` (las clases de la
  caja del estallido). Es la mesa que midió la regla de `RingMount`: 0 píxeles de anillo antes, 1313 después.
- **El banco del espejo sin moto (la puerta del consentimiento y la display virtual, medido 2026-11-28)**:
  la puerta de banco es `DEBUG_TFT_MIRROR` (`am broadcast -a es.penlopjo.kovenav.DEBUG_TFT_MIRROR -n
  es.penlopjo.kovenav/.debug.TftDebugReceiver`), que lanza la ventana de capturar desde la activity en
  primer plano. **`Rango` es un `Spinner`**: tocar el texto no selecciona (el `selected=` del dump sigue en
  `false`); hay que tocar el Spinner (clase `android.widget.Spinner`, bounds `[393,1452][956,1610]`), y en el
  dropdown elegir **`Compartir toda la pantalla`** (674,1531 abre, 702,1800 elige), y aceptar con
  `Compartir pantalla` (762,2083). Tocar `Siguiente` dos veces abre el selector por app (`Elige la
  aplicacion que quieres compartir`), que espeja **una app**, no el teléfono: no es la puerta del espejo.
  La display virtual se captura con el **id largo de SurfaceFlinger**, no con el `displayId` de `dumpsys
  display`: `dumpsys SurfaceFlinger --display-id` da `Display 11529215047675027081 (Virtual display):
  displayName="KoveNavMirror"`, y `screencap -d <id largo> -p /sdcard/mirror-display.png` + **`adb pull`**
  (el `adb shell cat` hacia el PC corrompe el PNG). `tools/png-probe.py` mide la imagen.
  **El log de 200 lineas (`Ver todo`) empujaba `Encaje del espejo en la TFT` fuera del alcance del dedo**
  (medido): cada swipe grande mueve ~15 filas de log, y las filas `modo de encajar` no se llegaban a tocar.
  Desde que el registro tiene pantalla propia (`PhoneUiLogScreen`, puerta `Registro` del menú), la forma de
  Ajustes ya no lleva el log y el encaje se mide sin tocar `Ver menos`.
- **El heading-up con guía se mide con fix de banco (medido 2026-12-23)**: el rumbo vive del GPS crudo (`rideFix`), así que el teléfono del banco, parado y sin rumbo, deja la carta **correctamente** al norte; entonces el giro no se puede ver sin inyectar movimiento. La puerta `DEBUG_TFT_FIX` (`--ef lat … --ef lng … --ef speed … --ef bearing …`; `--ez off true` lo limpia) inyecta un fix sintético en `rideFix` y en `KoveState.position` (el icono y el seguimiento). Con `DEBUG_TFT_NAV` (guía simulada) y `--ef bearing 90.5`, la carta OSM del móvil gira 90° y el cuadro de la TFT lo copia con su flecha de rumbo (`phone_heading90.png` y `tft_heading90.png` en `tmp/tft/2026-12-23-stream-check/`). El `am` del teléfono del banco no manda los `--ef` (`--ei` sí, medido), así que la puerta lee el extra como Number o String. En la moto, con guía real, el giro sale del rumbo del GPS sin ninguna puerta. La causa medida de «seguimiento sí, giro no» (2026-12-23): el FusedLocation del teléfono mandaba fix **sin rumbo** (crudo −1, línea de primera fix en el log del campo), y sin rumbo `carriedBearing` nunca conserva nada; el fallback `fallbackBearing` (core) toma el rumbo del segmento entre fixes cuando el punto se movió más de 3 m, y la línea de primera fix logea el rumbo que de verdad se usa. Segunda causa medida el mismo día: fix real a 1,1 m/s con rumbo crudo 90 que `MOVING_MPS` (1,5) descartaba; `mapHeadingBearing` acepta el rumbo del fix por encima de `WALKING_MPS` (0,5) y parado conserva el último rumbo válido. Tercera causa medida el mismo día: en el escritorio el GPS no se mueve (la «guía que avanza» era deriva indoor) y el rumbo de GPS no giraba nunca; con guía y sin rumbo de GPS válido la carta gira ahora con el rumbo de la ruta sobre el punto proyectado (`onRouteCourse`, sólo con el rider a menos de 100 m de la ruta: la proyección clavada en un extremo giraba la carta a un ángulo que no era el de su carretera), y en la moto manda el GPS. El signo se midió después: Mapsforge gira el lienzo con `rotation.degrees` (Android: positivo = horario), así que la vista gira a −rumbo para que el rumbo quede arriba; con +rumbo la carta giraba pero el rumbo quedaba a doble ángulo. `snap()` del espejo publica el rumbo, no la rotación cruda.
- **La transparencia al 0 % es opaca (comprobación sólo del móvil, sin bici)**: Ajustes →
  **Transparencia de las cartas** al 0 %, `capture.ps1 -Slug panel-alpha -Screen`, y
  `tools/palette-audit.ps1` mide la zona de la carta: la píldora, la carta de ruta y los chips **no**
  dejan ver el mapa a través. Al 56 % de día la carta es la `#70` de CartoDroid, y al 80 % la carretera
  se ve casi entera. La fila está en **Ajustes** (`ajustes/panel-alpha`), el mando llega con `●` (un paso
  de 10, y al techo vuelve a 0), y la carta pintada de la Kove repinta con el mismo valor (eso es
  [hardware]). La regla la fija `PanelAlphaTest` en la JVM, en bytes de alfa.
- **La carta de guiado y `■` están en la pantalla al arrancar la guía (comprobación sólo del móvil, sin bici)**:
  con una ruta en la carta, `Seguir` debe cerrar la carta, poner `navRunning` en true y pintar la columna
  de guiado arriba-izquierda: la **carta de radar** con los metros al radar, el límite pintado y la etiqueta.
  El panel de giro del SDK es la carta de maniobra y la de ETA; la app no dibuja su propia carta de giro. La
  columna de botones de la derecha lleva `■` en rojo. `capture.ps1 -Slug guia-radar -Dump -Screen` saca la
  captura; el log dice
  `la guía arranca: navRunning es true, así que ■ está en la columna`. La app pinta la carta de radar debajo
  de la banda de 64 dp (`KoveSize.SDK_TOP`), y la banda de arriba la paga la columna entera. La columna de
  banda la fija `MapTopBandTest`.
- **La carta de ruta deja libre la línea (comprobación sólo del móvil, sin bici)**: `Calcular` + `Ver ruta`
  con `🛣` abierta en la carta, y `capture.ps1 -Slug route-card -Dump -Screen`. Con **un solo stop** en la
  carta, `Calcular` debe estar activo en la cabecera de la carta, visible sin abrir `🛣`. **Con la carta
  cargada la búsqueda entera (píldora, fila de chips, resultados) no está en la pantalla** en las dos
  superficies, y `▲▼` no encuentra su llave; el camino de la búsqueda a mitad de ruta es `■` → `Vaciar`.
  **Con la carta vacía la
  carta se pinta igualmente**: `🛣` (o `routeCardOpen`) abre la superficie, y la cabecera dice
  `la carta está vacía: un destino en la pill`; `Calcular`, `Seguir` y `Vaciar` se ven **apagados** (la parada manda
  las acciones, no la visibilidad de la carta), y cada puerta registra su motivo: `Calcular`
  `la carta está vacía: no hay destino para calcular rutas`, `Vaciar` `la carta está vacía: no hay paradas que vaciar`,
  `Invertir` `Ajustes: la carta tiene N parada(s): no hay ruta que invertir`. El bug del campo (2026-11-21) era la regla
  `routeSize > 0 && (...)`: `🛣` escribía `bloque de rutas abierta (desde la map screen)` y el volcado no tenía carta,
  porque 0 paradas cerraban la superficie que el rider abrió. **Todas las escrituras de rutas pasan por `RouteOps`**
  (`appendWp`, `removeWp`, `moveWp`, `clearRoute`, `invertWp`), así que el log nombra la superficie: `Ajustes`, `la carta`, `la TFT`.
  **Tras la tanda de `Calcular` la lista de rutas vuelve a verse en la carta**: el bloque de las filas de alternativas
  (`card/alt::<n>`, km, minutos, `●` de la fila elegida) queda **abierto por la propia tanda**, sin tocar `🛣`, con el panel `🗺` y la
  UI de paradas fuera del hueco; `🛣` es la puerta que lo cierra, y la tanda no cierra la lista que el rider lee.
  La etiqueta de la guía es **`Seguir`** (corta), y la clave `card-start` no cambia con la etiqueta.
  `Seguir` debe estar activo solo con una ruta seleccionada, y al pulsarlo debe arrancar la guía. `🛣` solo abre
  y cierra el bloque de filas de rutas, no abre capas, paradas, chips POI, textos de ayuda, filas de radares, censo
  de radares ni la vigilancia dentro de la carta. El log de la banda dice `la carta de ruta ocupa Npx de abajo`, y el volcado de vista da el **borde de arriba**
  de la carta, que es lo que la banda publica. La carta se pinta también **guiando** (es la única superficie de rutas), así
  que la misma comprobación se hace con `Seguir` en marcha y `🛣` abierta: la línea amarilla y el pie
  del SDK (168 dp) quedan fuera de la carta, y la carta **se abre durante la guía** (`routeCardOpen` +
  `RouteCardRules.visible` con 0 o N paradas, y la JVM lo fija: `RouteCardRulesTest`, `CalcVariantsActiveTest`).
  `Vaciar` debe vaciar la carta, el overlay amarillo, la
  envelope y el gráfico del SDK; el log dice `clearPreviewRoute`/`la ruta se vacía` y `la ruta del preview
  no tiene coordenadas ... el gráfico se limpia`. Si la línea sale detrás de la carta, la pared **izquierda**
  entra en el padding (la carta está a la izquierda, y su Box ya sabe su ancho: 78 % de pantalla). La
  aritmética la fija la JVM (`MapBottomBandTest`, 7 pruebas, en el móvil del campo 1080x2400 density 3,0:
  banda vacía = pie 564 px, carta con borde a 1500 px paga 924 px, carta que llega a 1000 px queda topada
  a 1200 px y deja área visible, el centro sube 180 px al abrir la carta, el bloque `🛣` abierto dentro de
  la carta paga 1044 px, y con el panel `🗺` abierto (1308 px arriba) y la carta (924 px abajo) el centro
  cae entre las dos paredes).
- **La línea de la izquierda deja libre la ruta (comprobación sólo del móvil, sin bici)**: con una ruta de dos
  paradas, `Calcular` y `🛣` abierto, la carta de la izquierda (`ui/PhoneRouteLine.kt`, `KoveSize.LINE_W` = 120 dp)
  cuelga debajo de la columna de guiado, y el raíl se rellena del todo al km, con el disco del rider en el ratio, y la carta cuelga debajo de la banda de guiado.
  `Ver ruta` debe encuadrar la ruta **a la derecha de las etiquetas**: el log dice
  `la línea de ruta ocupa Npx de la izquierda: la ruta se encuadra a su derecha`, y
  `capture.ps1 -Slug route-line -Dump -Screen` da el **borde derecho** de la carta (la ranura `line` de `MapLeftBand`)
  y la captura. La altura del raíl es la distancia **medida** entre la pared de arriba (`MapTopBand`, la columna de
  guiado, la carta de radar, la carta de giros del SDK) y el borde de arriba de la carta de ruta
  (`MapBottomBand`), y **toma toda la sala** entre las dos paredes. El suelo es el token de la línea,
  `KoveScroll.LINE` (2 filas):
  en la guía medida (columna de guía 1224 px, carta 1500 px, density 3) la sala es 76 dp, y con el suelo de páginas
  `KoveScroll.MIN` (120 dp) la línea **no se pintaba nunca** — el síntoma que el rider reportó. Si la sala no llega
  a 2 filas, la línea no se pinta, porque no hay columna que pagar. La comprobación del campo: con la guía en marcha
  y la carta de ruta en su sitio, la línea **tiene que aparecer** y el log `la línea de ruta ocupa Npx de la izquierda`
  tiene que salir. Las etiquetas dicen la carretera **por delante** (`⛽ 11,1 km`, `📷 950 m`, `🏁 35,6 km`), y lo que queda detrás no se pinta: el nombre del POI y el límite del radar
  **no** se pintan en el raíl (el nombre vive en el pin y en la fila de chips, el límite en la carta de radar), y la carta
  mide **104 dp** (la letra más larga que el raíl pinta, `📷 950 m` a 12 sp). Tickar `Café` en Ajustes mete la fila en la carta en el segundo, y la línea
  **no registra ninguna clave de anillo**: `tools/ring-keys.ps1` sigue verde, porque la puerta de avisos es `📷` de
  las capas y la del censo es la categoría `Radar` de la fila de chips. La aritmética la fija la JVM (`MapLeftBandTest`).
  La línea lee el par `(kmNow, totalKm)` de `RouteLine.progress`: el Tbt del SDK
  (`totalMeters` / `remainingMeters`) manda **sólo con la guía puesta** (`guiding = KoveState.navRunning`): el Tbt
  es **viejo** con la guía parada, y `remainingMeters = 0` de la guía anterior ponía el disco del rider en la meta
  en el km 0 (ruta a Traspinedo, 30 km por delante). Al arrancar la guía el disco tiene que estar al **principio**
  del raíl y el título `0,0 km de 35,6`. La **carretera es la del SDK** (`RouteRoad.of(paradas,
  KoveState.routeEnvelope)`): el corredor de `RoadPois`, el censo de `RadarStore` y las marcas se proyectan sobre la
  poligonal de las sondas de `Calcular` y de la ruta guiada; `MapPreviewActivity` escucha la Flow y escribe
  `carretera del SDK: N punto(s): el corredor se paga sobre ella`; con **una sola parada** la recta de paradas es un
  punto (antes `0 marca(s)`, y ninguna gasolinera ni radar en la ruta a Traspinedo). Las **dos cartas del SDK son
  paredes**: la de indicaciones llena arriba hasta `MapTopBand.SLOT_SDK` (la vista `trip_pager_container`), y la de
  tiempo/llegada empieza en `MapBottomBand.SLOT_SDK` (`nav_sheet_content`, y con la vista sin id del árbol, la
  etiqueta de accesibilidad `min`). La app **mide** las dos en cada pase de layout del `NavigationView`
  (`wireSdkBandWatcher`); la sonda una sola vez por guía escribe `sonda del panel SDK: panel <clase> h=N vis=N ·
  eta <clase> h=N vis=N`. La app pinta su carta, la de radar y la línea **entre** las dos paredes; el log escribe
  `el panel de indicaciones del SDK ocupa Npx de arriba`, `la carta de tiempo/llegada del SDK empieza en Npx`, y
  `línea de ruta: N marca(s), banda arriba Npx, carta arriba Npx, sala Ndp, raíl Ndp -> pintada · cota 150 m ·
  K/N dentro (la más lejos X m) · M fuera (la más cerca Y m)`. El diagnóstico de la
  puerta es una línea por cambio de estado: las marcas, las paredes, la sala, el raíl, y la **medida de la cota**
  (A32: la banda de lo que se ve desde el manillar se fija con esa lectura en campo), y el `LaunchedEffect` que lo
  escribe **no va dentro del `if` del sig** (el `if` quitaba el nodo de la recomposición y el log no corría: la
  puerta se medía en el dump y no en el log). El sig lleva el tamaño del corredor: una re-busca que no mueve las
  marcas sí mueve la medida de la cota. **El `if/else` de la palabra va entre paréntesis**: sin él
  `if (c) "pintada" else "no pintada" + " · cota"` se parsea como `else ("no pintada" + " · cota")`, y la cota
  salía **sólo cuando la línea no se pintaba** — medido en el teléfono el 2026-11-28 (`línea de ruta: 7 marca(s) ->
  pintada`, sin cota, con `⛽` tickado y el corredor lleno). Medido después del arreglo, ruta Manresa (633,1 km,
  `⛽` + `📷` tickados): `línea de ruta: 7 marca(s), banda arriba 0px, carta arriba 1427px, sala 491dp, raíl 491dp
  -> pintada · cota 150 m · 2/17 dentro (la más lejos 121 m) · 15 fuera (la más cerca 369 m)`.
- **La línea de la izquierda entra en la Kove (comprobación en la bici, `[hardware]`)**: con el teléfono dormido, la
  `lineCard` se pinta en el `radarStack` (top-left), debajo de la carta de radar, con `weight = 1f`, y el raíl
  en px de la pantalla (`skin.dp`), el disco `KoveSize.MARK_R`, el glifo `KoveSp.META`, y las letras colgadas en el
  **mismo `y`** que el disco, así que la columna de letras y la columna de discos no se pisan. El relleno, `⛽`, `📷`,
  `●` y `🏁` salen de la misma regla que el teléfono (`RouteLine`), y el color es la misma mesa (accent para las
  paradas, ink para el `●`, warn para `🏁` y el radar). El log de pintado escribe
  `línea TFT: N fila(s) en Npx de rail · N caída(s) · ⛽ Gasolinera 📷 Radar · cota 150 m · K/N dentro (la más
  lejos X m) · M fuera (la más cerca Y m)` cuando cambia el número de filas, el de caídas **o** el tamaño del
  corredor. La misma medida de la cota que el raíl del teléfono: la banda de lo que se ve desde el manillar (A32)
  se lee en las dos superficies. El dedup y la carta cerrada viven en `mirror/TftPanelLineLog.kt`: la **carta
  cerrada escribe su razón una vez** (`línea TFT: carta cerrada: UI en TFT apagado` / `sin carretera medida` / `el
  raíl no tiene filas`), porque medido en el banco del 2026-11-28 la sesión entera no escribió ni una `línea TFT`
  y la única pista era `espejo de UI apagado` — la carta estaba cerrada y el log no lo decía. Medido en el banco
  (el mismo estado que el teléfono): `línea TFT: 2 fila(s) en 182px de rail · 4 caída(s) · ☕ Café 📷 Radar · cota
  150 m · 0/9 dentro (ninguna dentro) · 9 fuera (la más cerca 224 m)`, y con `UI en TFT` apagado
  `pintado: línea TFT: carta cerrada: UI en TFT apagado`. La carta entra en la
  cuenta de `pantalla 80 %` de `tools/tft-bank.ps1` con la carta de radar, y `p50`/`p90` de `calentado`,
  `ultima red` y `frame` no deben subir respecto a la sesión anterior; `tools/fps.ps1` mide los `bytes=` (KB/s
  entregados) con la carta pintada, y la meta p50 ≥ 60 KB/s se mantiene. El tope de marcas es compartido con el móvil (`MAX_MARKS`); el raíl usa la altura **medida** de `lineView`, y la
  fila que no cabe no se pinta. No queda `BarView`, `renderBar`, ni `strip` horizontal en la app ni en la TFT.
- **El radar no vive en la carta de ruta (comprobación sólo del móvil, y en la Kove)**: la carta de ruta
  **no** pinta la lista `Radares del camino (N)`, ni la línea del censo, ni filas de radares, ni la teja
  `Avisos`, ni la línea `avisos 1 km / 500 m / 200 m · ON/OFF`. Las puertas del radar son sus superficies:
  la teja `📷` (`Radares avisos`) del panel `🗺`, que es la **única** puerta de la vigilancia de 1 Hz (la
  misma teja del mando en la carta pintada), la categoría `Radar` de la fila de chips (la lista del censo, de lectura),
  la tarjeta de radar arriba a la izquierda guiando, las marcas `📷` de la línea de ruta, los pines de radar
  del overlay y la fila de refresco del censo en la forma Ajustes.
  `tools/ring-keys.ps1` sale verde con móvil **43** claves y TFT
  **38** (las claves `card/avisos`, `SECTION_RADARS`, `SECTION_POIS` y `poi::<id>` no existen en ninguna de
  las dos pantallas, y el conjunto de la TFT es subconjunto). La teja `📍` **no** es una clave: la fila de
  chips tiene una llave, la pill, en las dos superficies, así que el recuento bajó de 46/41 a 45/40, y
  **`resAddStop` / `resFlag` (`＋` / `🏁` de la fila de resultados) se van con la superficie de búsqueda**
  (la superficie sólo se dibuja con la carta vacía, [SearchRules]), lo que dejó **43/38**. La llave `P` de la pill **sólo está en el anillo con la carta
  vacía** (el gate de `SearchRules`: la pill pintada está `GONE` con paradas, y un ancestro `GONE` no se
  anilla, `PanelRing.visibleInOverlay`), así que `▲▼` guiando no para en la píldora ni en una fila de chips.
  En la Kove pintada, la carta de ruta tiene
  cabecera, waypoints, `Calcular`, `Seguir`, `Vaciar` y las filas `card/alt::<n>` con `🛣`, y **ninguna fila,
  teja ni línea de radar**; la teja `📷` del panel `🗺` de la moto sigue siendo la única puerta, y `▲▼◀▶`
  al recorrer la carta no encuentra ninguna clave de radar.

## Protocolo de la salida (la prueba física)

1. **Antes de salir**, con el teléfono en el escritorio: `tmp-setup.ps1` y la cadena de cierre
   (`test-jvm.ps1`, `sweeps.ps1`, `root-sweep.ps1`). El build que se prueba en la calle es el build
   que salió verde, y `installDebug` lo pone en el teléfono.
2. **Arranque de la medición**: `bench.ps1 -Slug kove-<prueba> -Clear -Grow -Seconds <minutos>`.
   Limpia el anillo, espera el paseo y vuelca al final. El teléfono va en el bolsillo; el script no
   toca la bici, la TFT ni el BLE. Antes de rodar: el teléfono **en el hotspot de la moto** con la
   moto encendida, y `Iniciar mirroring` **desde la app** (con MAC `CQKY_…` y SSID de la moto), no desde
   `adb` ni desde el receiver de banco.
3. **En la parada**, con el cable y la pantalla desbloqueada:
   `capture.ps1 -Slug kove-<prueba> -All` (log, captura, volcado de vista y los tres PNG de la TFT).
   Los PNG `600x1024` son lo que el app pintó; la imagen en la pantalla de la Kove la ve el ojo, y
   eso es lo que cierra una tarea `[hardware]`.
4. **Rellena `notes.txt`**: hardware (Kove encendida, batería, versión del build), orden de la prueba
   y resultado. Lo capturado no se edita.
5. `tools/fps.ps1 -Log tmp/field/<sesión>/logs/kovenav.log` escribe `fps.txt` junto al log: los fps
   que computa el teléfono y los **KB/s entregados** a la Kove. La meta es p50 ≥ 60 KB/s (30 frames de
   ~2 KB) con `vídeo=true`; si no llegó nada, el script sale 1 y la tarea [hardware] no está cerrada.
6. `bench.ps1 -From tmp/bench/<sesión>/bench.log` reproduce los números sin teléfono. Se comparan con
   la referencia (`frame p50 6 | p90 13`, `KB/s entregados p50 ≥ 60`), y la línea de campo que lo dice
   se cita en `TODO-mando-ui.md`.

## Retención

`tmp/` no se commitea, y su tamaño es el de las capturas: 63 MB de logs de teclas son una
sesión, no el repo. `tools/tmp-setup.ps1 -CleanDays 21` borra las sesiones de más de 21 días;
las sesiones que cerraron una tarea se citan en el commit (las líneas del log), así que se
pueden borrar sin perder la evidencia.

## Sesiones guardadas hoy

| sesión | qué midió |
| --- | --- |
| `tmp/field/2026-11-13-tft-map-captions` | el mapa negro de la TFT (satélite en la UE + hotspot sin internet) |
| `tmp/field/2026-11-14-main-ui-dump` | volcado de la vista del menú (el menú no se espeja: claves phone-only) |
| `tmp/field/2026-11-15-ble-qxs-keys` | qué tecla manda cada botón del mando y qué anillo pinta cada pantalla |
| `tmp/sim/2026-11-16-directions-travel-modes` | qué modos responde la Directions API en España (no hay ruta de moto en la UE) |
| `tmp/field/2026-11-17-phone-ui-dumps` | la columna de búsqueda del mapa del teléfono (el suelo de 150 dp de las palabras) |
| `tmp/field/2026-11-18-tft-frames` + `tmp/bench/2026-11-18-tft-frames` | el frame de la TFT con caché de teselas y panel en capa cacheada |
| `tmp/field/2026-11-18-kove-check` | primera extracción completa: log 1.7 MB, captura, `ui.xml`, los tres PNG del app, `fps.txt` con **0 KB/s entregados** y 103800 frames descartados; diagnóstico de la puerta TFT: teléfono en `MOVISTAR_7E60` (casa), no en `MOVISTAR_PLUS_7E60` (moto), `vídeo=false`, `control=false`, `display=-1`, `sin ventana`, sesión lanzada desde el receiver de banco |
| `tmp/field/2026-11-18-kove-tiles` | teselas `11_*_roadmap.png` sacadas de `mapcache` con `-RemoteDir` |
| `tmp/bench/2026-11-18-kove-bench` | la cadena de `bench.ps1` medida en el teléfono: `frame p50 12.3 \| p90 15` |
| `tmp/field/2026-11-28-a32-rail-cut` + `tmp/bench/2026-11-28-a32-tft-*` | la **medida de la cota de A32 en las dos superficies, con el teléfono en la mesa** (ruta Manresa 633,1 km): el teléfono `línea de ruta: 7 marca(s) -> pintada · cota 150 m · 2/17 dentro (la más lejos 121 m) · 15 fuera (la más cerca 369 m)`, la Kove `línea TFT: 2 fila(s) en 182px de rail · 4 caída(s) · … · cota 150 m · 0/9 dentro · 9 fuera (la más cerca 224 m)` y la carta cerrada `carta cerrada: UI en TFT apagado`. Los tres fallos que midió la tanda: el `if/else` sin paréntesis (la cota sólo salía en `no pintada`), la palabra `ningún tipo tickado` con los ticks llenos (el corredor era de otro tipo), y `tools/size-check.ps1` diciendo **OK** con un fichero de 603 líneas |
| `tmp/jvm/2026-11-28-a32-poi-cut` y `tmp/jvm/2026-11-28-a32-phone-lines` | la cota en `core` y las palabras del log (51 clases, 394 tests verdes, `RouteLineTest` 28) |

## Checklist de cierre de una tarea (`TODO-mando-ui.md`)

1. `powershell -File tools/tmp-setup.ps1` antes de la sesión (árbol + banda de entrada vacía).
2. La medición: `test-jvm.ps1` (JVM), `sweeps.ps1` (anillos y rampa),
   `gradlew :app:lintDebug` (el baseline filtra lo revisado; un error nuevo falla), y en campo
   `capture.ps1` / `bench.ps1` con la bici y el manillar.
3. `powershell -File tools/root-sweep.ps1` al final: la raíz vuelve a ser el repo.
4. Rellenar `notes.txt` de la sesión con el resultado, y pegar la línea de campo en el commit.
5. Marcar `[x]` solo si el log de la sesión está en `tmp/` y la tarea no era `[hardware]` sin
   medida en la Kove real.

## La UI del teléfono: tocar por etiqueta, no por coordenadas (2026-11-27)

`tmp/ui-tap.py` es la sonda de sesión (no vive en `tools/`): `dump` saca el árbol de
`uiautomator` y `tap "<etiqueta>"` toca la caja de ese `text`/`content-desc`. Se lanza la app con
`adb shell monkey -p es.penlopjo.kovenav -c android.intent.category.LAUNCHER 1`, se comprueba el foco con
`adb shell dumpsys window | grep -m1 mCurrentFocus` (`MapPreviewActivity` es la pantalla del mapa), y el
`KEYCODE_BACK` vuelve al launcher. La sonda lee el `SDK` de `local.properties` (con `\:` escapado
en el `.properties` de Java) y `parse_bounds` parte `[x0,y0][x1,y1]` por el corchete. `dump all`
imprime `clickable=true`, que es lo que distingue una teja de un texto.

Para B2, la llave que el anillo registra es la prueba, no la foto:
`adb shell am broadcast -n es.penlopjo.kovenav/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_RING`
escribe `debug: banco del anillo: … claves del dueño en frente: …`. Con la guía en marcha debe leer
`N ◎ + − 🗺 🛣 ■` (la teja `■` está pintada, su `content-desc` es `Parar la guía`, y el píxel de su caja
es rojo: 124,110,105). Con 6 tejas y `■` fuera de la lista, la guía corre con `navRunning` false.

`tools/ring-keys.ps1` es la comprobación de la mesa (conjunto de llaves de la TFT subconjunto del
del móvil, sin literales), y `tmp/ui-tap.py` es la que mide la pantalla de un paseo.
