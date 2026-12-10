# Android Auto en la TFT

## Latencia del lazo de respuesta (2026-12-07)

El rider informó que la sesión autónoma va lenta en la TFT. El lazo de respuesta es
mando → tecla al socket → gearhead codifica → vídeo → decodificar → pintar, y el
cuello de botella estaba en la entrega de frames: la conversión YUV→RGB (~45 ms en
720x1280) se hacía **en el hilo lector del socket**, con el buffer de salida del
decoder retenido durante toda la conversión, lo que retrasaba los frames siguientes y
el ack de vídeo que pacea el servidor. Cambios (`mirror/AutoFramePublisher.kt`,
`AndroidAutoImage.kt`, `AndroidAutoStandaloneLink.kt`):

- el hilo lector sólo paga la **copia en bloque** de los planos y libera el buffer del
  decoder en el acto; la conversión píxel a píxel vive en un worker propio `auto-frame`;
- el worker conserva **sólo el último** frame recibido (los intermedios se descartan):
  el latido del pintado (30 Hz) no puede mostrarlos todos y una cola sólo sumaría latencia;
- el chequeo de contenido negro (muestreo `getPixel`) y las estadísticas pasan al worker;
  el watchdog de 15 s lee `lastPicture`/`seenContent`/`blackSince` con atómicos;
- `TCP_NODELAY` en el socket de sesión: las tramas de tecla salen sin esperar al Nagle.

**Pendiente de medir en la moto/banco**: el lazo completo (primer frame tras mando) y
las imágenes/s estables. No se afirma mejora numérica sin esa medición.

## Experimento de mando por selección (2026-12-07)

La sesión autónoma anuncia un control giratorio y el QXS-001 traduce ◀/▶ a pasos de
selección y ● a seleccionar; ▲/▼ conservan el volumen. No requiere apuntar con un cursor.
La asignación es experimental, no existe todavía un selector de modos en Ajustes y se
aplica mientras hay imagen autónoma disponible. Con el emulador oficial DHU el usuario
confirmó selección y activación; en la vista de KoveNav también confirmó ambas con el
mando físico, pero observó latencia variable. En la TFT de la moto se observó la misma
lentitud; el funcionamiento con la pantalla apagada sigue pendiente de prueba.

El log registra la demora hasta escribir cada paso y el tiempo hasta el primer frame
posterior; este último no garantiza que el frame ya contenga el cambio de selección.
En una muestra de banco, con el antiguo límite de dos imágenes por segundo, se
registraron envíos de 2–6 ms y primeros frames entre 43 y 912 ms. La causa principal del
lag era la conversión YUV→bitmap (lectura por píxel desde `ByteBuffer`) en el hilo lector,
que retrasaba los acks de vídeo y los pongs (~1,5 imágenes/s). Con el límite retirado y la
conversión sobre copias en bloque (~45 ms por frame) se midieron ~20 imágenes/s, pongs
iguales a pings y primeros frames tras el mando entre 9 y 95 ms. Con un menú quieto el
servidor envía menos de 1 unidad/s: es del servidor, no de KoveNav. Las teclas solo
llegan al log si la ventana con foco es KoveNav: al arrancar la sesión el foco puede pasar a
`GhostActivity` de Maps (ventana virtual); en el banco se recupera con `am start` sobre
`AutoPreviewActivity`. La recepción con otra ventana en foco o con la pantalla apagada
sigue sin resolverse. Si el mando no responde tras instalar, comprobar que
se ha abierto `MainActivity`: esta inicia el servicio de botones multimedia.

## Trabajo en curso: unidad principal propia

El objetivo actual es establecer la sesión en KoveNav sin Open Headunit. En una sonda independiente
del 2026-12-06, el servidor de desarrollo de Android Auto en `127.0.0.1:5277` aceptó una petición
de versión 1.1 y respondió versión 1.7, estado 0. Esto confirma únicamente el primer intercambio;
no establece una sesión ni entrega vídeo. Una segunda conexión quedó sin respuesta antes de llegar
a TLS. Tras reiniciar el móvil y el servidor, una sonda con un certificado propio y temporal
superó la negociación de versión, pero el teléfono cerró la conexión durante TLS: el log de Android
Auto registró `CertPathValidatorException: Trust anchor for certification path not found`.
La sonda no verificaba el certificado del servidor y no es una política de seguridad válida para
producción. La identidad temporal se borró. No se ha copiado código de Open Headunit.

En una repetición con el servidor reiniciado, se verificó además que la sonda **sí envió** su
certificado de cliente antes del mismo error de cadena de confianza. Esto descarta que ese fallo
se debiera simplemente a no haber presentado el certificado; no determina qué otras identidades
aceptaría Android Auto. La documentación de Android permite configurar CA de confianza para
una aplicación propia, pero no documenta una forma de configurar desde KoveNav la confianza de
Android Auto ni demuestra que instalar una CA de usuario afecte a esta conexión:
[configuración de seguridad de red](https://developer.android.com/privacy-and-security/security-config).

En una prueba posterior, con autorización del titular indicada por el usuario **solo para pruebas**,
se utilizó temporalmente una identidad publicada por OpenCfMoto. Android Auto aceptó la cadena de
cliente y se completó el handshake TLS, pero la sonda no verificó la identidad del servidor. Tras otro
reinicio, TLS volvió a completarse; una indicación experimental de autenticación no recibió respuesta
ni una petición de descubrimiento durante ocho segundos. Esto no demuestra que esa indicación se
aceptara o rechazara: llevaba el indicador `0x0b`, mientras que una
[referencia del protocolo](https://github.com/mrmees/open-android-auto/blob/main/docs/channels/architecture.md)
describe `0x0f` para control cifrado. Un intento posterior con esa corrección agotó el tiempo de
espera ya en la negociación de versión. Tras reiniciar otra vez, TLS volvió a completarse y la
indicación con `0x0f` tampoco recibió respuesta durante ocho segundos.

Otra [implementación de referencia](https://github.com/f1xpl/aasdk/blob/046b3b381595509d0939fa84b14a90978f46ff63/src/Channel/Control/ControlServiceChannel.cpp)
envía esa indicación sin cifrar. Al probarla así, Android Auto envió una petición cifrada de
descubrimiento de servicios. En una segunda sesión se reprodujo ese resultado y se envió una
respuesta experimental de capacidades; Android Auto registró `SDP_RESPONSE_RECEIVED` y
`AUTHORIZATION_COMPLETE`, pero la conexión terminó antes de observar una apertura de canal. Dos
pruebas posteriores anunciaron dimensiones de entrada y datos de identificación de prueba; Android
Auto solicitó foco de audio. En la segunda, la petición era de liberación y la sonda respondió
experimentalmente con pérdida de foco, pero la conexión también terminó sin abrir canales.
Una captura posterior mostró `startRequiredServices failed` seguido de la transición de Android Auto
`CONNECTING → DISCONNECTING → DISCONNECTED`, antes del fin de lectura de la sonda. La solicitud de
liberación de audio apareció antes de registrar el fallo, pero no se ha demostrado que lo causara.
Añadir anuncios experimentales de audio de voz y sistema no evitó ese fallo. El log también menciona
`no DisplaySourceService found` y `Unsupported stream type`, sin que se haya establecido su relación
con el fallo.

Al añadir el anuncio experimental de entrada de audio, Android Auto pasó a solicitar apertura de
canales. En una prueba posterior solicitó los siete canales anunciados, incluido vídeo; la sonda
respondió experimentalmente y recibió una petición de vinculación de entrada. La sonda cerró
intencionadamente ahí: no implementa los canales, no captura ni reproduce audio y no ha recibido
vídeo. Reiniciar solo el servidor de unidad principal bastó para tres pruebas consecutivas, aunque
no garantiza que siempre se recupere sin reiniciar el móvil. No se estableció una proyección completa;
la clave temporal se borró y no se incorporó a KoveNav.
El resultado tampoco autoriza distribuir la identidad ni garantiza compatibilidad futura.
Posteriormente el usuario indicó que el titular amplió el consentimiento para utilizar la identidad
dentro de KoveNav; no consta autorización para distribuirla.

Una inspección TLS separada, sin credencial de cliente, observó una cadena enviada por el servidor
de desarrollo con dos certificados. El certificado del servidor no tenía `localhost` ni
`127.0.0.1` en sus nombres alternativos y su sujeto difería de su emisor. La observación no verificó
la cadena ni la identidad del servidor: no permite confiar en ese certificado, fijar un pin ni concluir
que todos los teléfonos usen la misma identidad. Una política segura necesita una fuente independiente
y autorizada de confianza y un criterio de identidad compatible con este servidor; comprobar el nombre
`localhost` no basta para esta sesión.
Tras reiniciar solo el servidor, otra sonda comparó la cadena con el almacén de CA del **PC**:
la validación la rechazó por un certificado autofirmado en la cadena. Se desactivó la comprobación
del nombre para aislar la prueba de cadena y no se usó credencial de cliente. Esto no prueba qué
ocurriría con el almacén de Android ni permite autenticar al servidor.
En una comparación posterior, el certificado público de cliente de OpenCfMoto no coincidió con
ninguno de los dos certificados enviados por el servidor de este teléfono. La comparación solo
comprueba igualdad exacta de certificados; no descarta otras relaciones de firma ni establece una
autoridad confiable. No se descargó ni utilizó la clave privada para esa comparación.
En otra prueba se compararon en memoria los dos certificados enviados con las entradas del APK base
y del APK arm64 de Android Auto instalado: no apareció ninguno de los certificados en DER o base64
exactos. Eso no descarta que estén codificados, generados o descargados por otra vía, ni identifica
al proceso que escucha en el puerto.

En sondas posteriores, Android Auto pidió vincular las dos teclas anunciadas y configurar audio y
vídeo. Tras respuestas experimentales y valores simulados de sensores **sin moto**, solicitó el foco
de vídeo y envió una indicación de datos en el canal de vídeo (`0x0001`, 30 bytes de carga). La sonda
se detuvo inmediatamente: no se guardó ni analizó la carga como H.264, no se decodificó ninguna imagen
y no se probó un flujo sostenido. Tampoco capturó ni reprodujo audio. Las respuestas y los sensores
simulados son exclusivos de la sonda, no una implementación válida para circular.

En otra sesión, la sonda confirmó la recepción de 22 mensajes de vídeo y decodificó en memoria
20 fotogramas H.264 de 800 × 480 en el PC; envió confirmaciones de flujo y se detuvo al alcanzar
ese límite. No guardó imágenes ni se inspeccionó su contenido. Esta prueba, también sin moto y con
sensores simulados, demuestra el flujo breve hacia la sonda, **no** su decodificación en Android,
el funcionamiento con el móvil apagado, la estabilidad prolongada ni el pintado en la TFT.

KoveNav contiene ya una pieza independiente de encuadre AAP (`mirror/AutoFraming.kt`), con límites
de tamaño y reensamblado de fragmentos por canal, y un intercambio de versión aislado
(`mirror/AutoVersionExchange.kt`) que comprueba la respuesta y su estado. El transporte aislado
`mirror/AutoHandshakeTransport.kt` encuadra los bytes de negociación TLS. `AutoTlsHandshake.kt`
conduce un `SSLEngine` sobre ese transporte; el llamador debe configurar tiempos de espera y cerrar la
conexión al fallar. En JVM se ha negociado TLS 1.2 mutuo entre dos motores con certificados generados
para la prueba, incluyendo registros TLS repartidos entre mensajes AAP; un pin incorrecto y un cliente
no autorizado fallan. Estas piezas no están conectadas al menú del teléfono ni establecen una sesión: no cambian
la integración externa ni habilitan el receptor autónomo.
`AutoTlsFrames.kt` cifra y descifra fragmentos AAP tras la negociación. Una prueba JVM intercambia
mensajes cifrados en ambos sentidos y reensambla un mensaje de 32 KiB en dos fragmentos cifrados;
el límite de envío actual es 16 KiB por fragmento. Exige registros TLS completos dentro de cada
fragmento y cierra el uso del motor ante errores; esta hipótesis no se ha verificado contra Android Auto.
En una sonda JVM conectada por ADB al teléfono, el código Kotlin negoció la versión 1.7 y completó
TLS 1.2 con la identidad de cliente autorizada; después descifró una petición real de descubrimiento.
Se fijó para la prueba el certificado observado previamente **sin autenticación independiente**:
esto prueba interoperabilidad con esa conexión, no verifica la identidad del servidor. La identidad
de cliente se utilizó temporalmente y se eliminó. No se ejecutó el Kotlin en Android, no se envió
la respuesta de capacidades y no se probaron vídeo, móvil apagado ni TFT.

En una prueba JVM posterior, una sonda de diagnóstico usó esos componentes Kotlin para responder al
descubrimiento y a las aperturas de los siete canales, configurar vídeo y confirmar la recepción.
Recibió 40 mensajes de vídeo y `H264AccessUnits` identificó 37 unidades; no se decodificaron imágenes
ni se comprobó su contenido. La sonda simuló los sensores y anunció audio sin reproducirlo ni capturar
el micrófono: no es apta para circular. El certificado del servidor se fijó desde una observación
no autenticada y la identidad de cliente autorizada se eliminó al terminar. No se ejecutó en Android
ni se probó la TFT o el móvil apagado.

`mirror/AutoChannelMessages.kt` interpreta, de forma aislada y con límites, las peticiones de teclas
y el identificador de sesión de vídeo observados en la sonda. No anuncia capacidades, no envía teclas
ni confirma vídeo por sí solo. `AutoProtoEncoder.kt` codifica campos protobuf sin signo y
`AutoControlResponses.kt` genera cuerpos de respuesta para apertura de canal, foco, vinculación,
configuración de medios y confirmación de vídeo. Son piezas aisladas, no una gestión completa de
canales; los sensores simulados y las capacidades experimentales permanecen en la sonda.

`mirror/AutoTlsIdentity.kt` prepara un contexto TLS a partir de una identidad PKCS#12 externa y un
certificado exacto de servidor, que debe obtenerse y autenticarse **independientemente** de la conexión.
Rechaza un certificado distinto, caducado o no válido para autenticación de servidor. Es una alternativa
de pin del certificado completo, no validación de una CA: un cambio o renovación exige verificar y
configurar de nuevo el certificado. La prueba JVM usa identidades generadas exclusivamente para el test;
no se ha configurado la identidad autorizada de OpenCfMoto ni un certificado de Android Auto confiable.
El contexto se ha probado con el transporte AAP solo en la JVM, no en Android.

`mirror/AutoKeyChainIdentity.kt` prepara también el contexto con una clave ya instalada en el
almacén de credenciales de Android y cuyo acceso haya autorizado el usuario mediante el selector
de `KeyChain`. La clave no se copia al repositorio ni se empaqueta en el APK. El acceso es bloqueante
y debe hacerse fuera del hilo principal; una credencial ausente o sin permiso falla explícitamente.
En la carta **Android Auto**, **Instalar credencial** abre el instalador de Android y **Seleccionar
credencial** abre su selector; requiere un archivo PKCS#12 autorizado preparado fuera del APK.
Android gestiona la instalación y la autorización del acceso. KoveNav comprueba que la clave y la
cadena sean accesibles y guarda solo el alias en una preferencia excluida de copia y transferencia.
Si se cancela la selección se conserva la anterior; Android puede revocar el acceso más adelante.
Estas acciones no activan el receptor ni la conexión actual con Open Headunit.
La prueba JVM del gestor de claves usa certificados de prueba, no la identidad de OpenCfMoto.
Consulta la [documentación de KeyChain](https://developer.android.com/reference/android/security/KeyChain)
para los mecanismos de instalación y selección.

En el Xiaomi de pruebas, la identidad autorizada se instaló y seleccionó en KeyChain. Una prueba
instrumentada comparó la huella SHA-256 del certificado de cliente con el certificado público de
OpenCfMoto del commit indicado y verificó una firma de desafío con su clave instalada. Después, otra
prueba instrumentada ejecutó en Android el intercambio de versión, TLS 1.2 con esa clave y el
descifrado de la petición de descubrimiento. El certificado del servidor se observó en una conexión
separada y se usó como pin **solo de diagnóstico, sin autenticación independiente**. No constituye
una política de seguridad ni verifica la identidad del servidor. Las pruebas son optativas, no
activan el receptor y no comprueban vídeo, audio, pantalla apagada ni la TFT.

Tras reiniciar el teléfono por un fallo previo `Already connected` del proceso de Android Auto,
una tercera sonda instrumentada conectó directamente al servidor local sin verificar su certificado,
anunció capacidades experimentales y recibió 40 mensajes de vídeo; `MediaCodec` decodificó
35 imágenes en el teléfono. La sonda no utiliza Open Headunit, pero simula sensores, anuncia audio
sin reproducirlo ni capturar el micrófono y no implementa el mando: es exclusivamente un banco
estacionario, no una sesión apta para circular. La falta de verificación del servidor permite que
otra aplicación local pueda suplantarlo y recibir datos de la sesión. La sonda está solo en
`androidTest` y no cambia la conexión de la aplicación.
Tras extraer el codificador y los cuerpos de respuesta, la misma sonda recibió 40 mensajes y
decodificó 36 imágenes. Para volver a conectar hubo que reiniciar el teléfono después de que
Android Auto informara `Already connected`; el ciclo de reconexión aún no está resuelto.

Para repetirlas se compila `:app:assembleDebugAndroidTest` y se ejecuta la clase instrumentada
`AutoKeyChainIdentityProbe` con el argumento `autoClientSha256` (huella SHA-256 hexadecimal del
certificado público esperado). `AutoTlsDeviceProbe` requiere `autoTlsDiagnostic=true` y
`autoObservedServerCert` (certificado DER del servidor en base64): abre el puerto local 5277 y
puede requerir reiniciar el servidor de unidad principal. Sin esos argumentos las pruebas se
omiten. El certificado de la sonda no se empaqueta ni se convierte en ancla confiable.
`AutoVideoDeviceProbe` se ejecuta solo con `autoVideoBench=true`, después de iniciar el servidor
de unidad principal; usa la identidad elegida en KeyChain y no necesita proporcionar un certificado
de servidor. Cierra la conexión al terminar, y desde el commit de la puerta de fase la sesión
bench pasa por `AutoSessionChannels.close()` antes de cerrar el socket: la sonda no deja una
sesión viva que bloquee el siguiente dial con «Already connected».

Estado de la sesión autónoma (2026-12-06): `AutoSessionChannels` tiene una fase
`AutoSessionPhase { ACTIVE, CLOSED }` con puerta `close()` idempotente — al cerrarse deja de
enrutar mensajes, olvida canales y sesión de vídeo, y `reply()` exige fase ACTIVE. El ID de
cable de la indicación de cierre del servidor **no está confirmado** (ni en el repo ni en este
doc, y la referencia `aasdk` es inaccesible desde esta máquina), así que **no se ha inventado**:
la puerta queda a nivel de fase hasta que una sesión de campo confirme el ID. La secuencia
completa del 5277 (intercambio de versión → TLS sobre AAP → descubrimiento → canales) vive ahora
en `mirror/AutoStandaloneSession.kt`, pieza de la app y no solo de la sonda, con test JVM contra
un servidor falso en loopback (`AutoStandaloneSessionTest`: versión, TLS 1.2, descubrimiento,
apertura del canal 3, un mensaje de vídeo con acuse 0x8004 y cierre por el servidor → fase
CLOSED). La misma posición experimental que la sonda: **sin autenticar el servidor**.

Opción autónoma (2026-12-06; desde el 2026-12-07 vive en su carta **Android Auto**, pidió el rider:
no tiene sentido tenerla en Ajustes): el interruptor **Autónomo** (`android_auto_standalone`,
off por defecto) diala al servidor de unidad principal (5277) con la sesión propia de KoveNav
(`mirror/AndroidAutoStandaloneLink`: la secuencia de `AutoStandaloneSession`, decodificación
H.264 y publicación a 2 imágenes/s para el latido del pintado). Mapa de canales confirmado contra
el proto de la referencia: **1 = entrada** (InputSourceService: keycodes + táctil), **2 = sensores**
(SensorSourceService), **3 = vídeo** (MediaSinkService de vídeo), **4–6 = audio** (MediaSinkService
de audio) y **7 = media source** (MediaSourceService); el `service(1, 4, …)` del anuncio es un
InputSourceService, no vídeo -- el comentario antiguo del repo lo llamaba «vídeo 800×480» y era
engañoso. Las dos opciones de Android Auto
pintan la misma TFT y las puertas mantienen **una encendida a la vez**. Sin credencial de
KeyChain seleccionada la puerta lo nombra en el log y deja el cooldown de 30 s. Posición experimental igual que la sonda: sin autenticar el servidor, sensores simulados, audio
anunciado y no reproducido, **sin prueba física en moto**.

Mando del manillar (2026-12-06): las cuatro teclas se envían al servidor como eventos de teclado
Android en el **canal de entrada** (canal 1, el de la petición de binding observada en el banco),
mensaje `0x8001` (`Input.MsgType.EVENT`). El formato es el que envía Open Headunit al mismo tipo de
servidor, confirmado contra su proto empaquetado (`Input$InputReport` timestamp campo 1 varint,
`key_event` campo 4; `Input$KeyEvent` keys campo 1; `Input$Key` keycode 1, down 2, metastate 3,
longpress 4 — metastate y longpress a 0, como la referencia) y contra su emisor (`c91`: `p0(3,
0x8001, report)` en self mode). Los keycodes son **keycodes Android pasados tal cual** — la lista
que Open Headunit acepta y reenvía (`b91.a`: 19/20/21/22/23, 66, 3, 4, 85 …) — así que no hay
mapa inventado: ESC→4 (BACK), ENTER→23 (DPAD_CENTER), UP→19, DOWN→20. El anuncio de capacidades
lleva ahora `keycodes_supported = [3, 4, 19, 20, 23]` (la lista única `AutoInputKeys.SUPPORTED`,
que también guarda el binding: el servidor pide bind de los códigos que anuncia y KoveNav los
acepta; cualquier otro, status 1). El release se **sintetiza** a los 80 ms porque el mando Kove
solo reporta la pulsación (una tecla dejada abajo haría repetir la UI proyectada); una pulsación
muy rápida puede entrelazar down/down/up/up — edge conocido del mando experimental. Cada tecla
escribe su línea (`mando: UP → Android Auto (keycode 19)`) y la tecla sin sesión se nombra en el
log (`tecla UP sin sesión autónoma: la atiende el mapa`), la regla del mando muerto. La tecla actúa
además sobre el dueño de la cámara (patrón de listener ya establecido — `NavCoordinator` hace lo
mismo con el mute): la acción del mapa queda oculta tras el vídeo mientras pinta. **Pendiente de
campo**: si gearhead enruta los DPAD sin binding explícito; el log de la sesión dirá qué bind pide.

Vídeo vertical nativo (2026-12-06, experimento): la TFT es de 600x1024 (vertical) y el servidor
mandaba 800x480 (apaisado), así que el encaje cover recortaba 2,13x. Ahora el anuncio pide
**codec_resolution 6 = 720x1280** (vertical nativo, proporción 0,5625, casi la de la TFT) y el
decodificador **se configura con el SPS que el servidor manda de verdad** (`mirror/H264Sps`: el
parser de `H264AccessUnits` expone el SPS y el enlace lo lee antes del primer fotograma), no con un
tamaño fijado. Si gearhead respeta el aviso, la imagen llega vertical y el recorte casi desaparece;
si lo ignora y manda 800x480, el decoder se adapta y el cover sigue pintando sin crujir -- en los
dos casos la línea `primer frame decodificado (WxH)` y la nueva `decoder configurado con el SPS del
servidor (WxH)` dicen la verdad en el log. Un SPS ilegible cae la sesión a la carta del mapa con su
razón. **Pendiente de campo**: si gearhead honra la resolución vertical.

Campo 2026-12-06 (teléfono, `tmp/device/2026-12-06-auto-standalone-field/notes.txt`): el primer
intento **no dialó**. La puerta late desde el handler del servicio y llamaba a `KeyChain` en ese
hilo; Android lo rechaza (`calling this from your main thread can lead to deadlock`). La credencial
sí estaba instalada y seleccionada. Arreglado el mismo día: la puerta solo comprueba el alias
(prefs) y la clave/cadena las lee el hilo del enlace.

Segunda tanda del 2026-12-06 (`kovenav-2.log`): el encaje **cover** quedó verificado -- el frame
pintado (17:05:24) llena 600x1024 de borde a borde; las bandas que se veían eran UI de Android
Auto, no bandas negras. Lo que falló fue la lógica de opciones: la falla de Open Headunit dejaba
un **cooldown compartido de 30 s** y la opción autónoma encendida después no dialaba ni escribía
línea (el rider veía la carta y probaba el otro interruptor). Arreglo: al cambiar de origen la
puerta limpia el cooldown y escribe la línea (`lastAutoOption` en `MirrorService`).

Todavía faltan una fuente independiente para autenticar el certificado de servidor, la integración
del descubrimiento de servicios más allá de la respuesta observada en el banco y los canales de
audio. El ID de cable del cierre de sesión tiene ya candidatos del proto (`Control$ControlMsgType`:
`CHANNEL_CLOSE_NOTIFICATION = 9`, `BYEBYE_REQUEST = 15`, `BYEBYE_RESPONSE = 16`) pero **ninguno
confirmado en campo**: la puerta sigue a nivel de fase. El mando está implementado en código y
probado en JVM (bytes conocidos contra el shape de la referencia). **Primera prueba física
2026-12-07**: la pulsación ▲ del QXS-001 llegaba y se enrutaba a Android Auto, pero la
escritura del socket ocurría en el hilo principal (callback de MediaSession) y
`NetworkOnMainThreadException` tumbaba la app; las teclas viajan ahora por el hilo propio
`auto-key` de la puerta autónoma, con la puerta síncrona `canSendKey` para el log del miss.
Repetir la pulsación física para cerrar el punto. La opción
de la carta **Android Auto** sigue utilizando la integración externa descrita abajo: **no es la solución autónoma
solicitada**.

### Evidencia que falta: checklist de la próxima sesión con hardware

Las sondas ya están instaladas: la de mensajes **sin atender** registra canal, id, tamaño, códigos
de inicio y los primeros bytes en hex (throttle por canal/id), y la del **binding** registra qué
teclas pide el servidor. Este checklist recoge, en **una sola sesión**, la evidencia que el código
no puede dar sin la moto; cada punto dice qué hacer y qué línea del log leer:

1. **Mando** (QXS-001 y manillar Kove): pulsar ▲/▼/● y ◀▶/POWER. Leer `mando: … → Android Auto
   (keycode …)` = acierto; `… sin sesión autónoma: la atiende la acción normal` = pulsó pero no
   llegó a la sesión; **sin línea** = la tecla no llega a la app (BLE/AVRCP del mando).
2. **Audio**: iniciar una indicación de voz o medios en Android Auto. La sonda sin atender
   deixará por escrito las tramas de los canales 4–6 (hex + códigos de inicio): es la evidencia
   para identificar códec y framing **antes** de implementar la reproducción — no adivinar el
   formato.
3. **Cierre de sesión**: terminar la sesión (cerrar la app / perder cobertura) y leer el último
   mensaje de control para confirmar el id del cable BYEBYE (candidatos 9/15/16). Hasta entonces
   el cierre sigue a nivel de fase.
4. **Sesión de voz**: disparar la entrada de voz y leer el canal 0, id `0x11` (hoy sin atender).
5. **Sensores**: el código sólo honra los tipos 10 y 13 (cualquier otro tira la sesión). Falta
   averiguar qué son esos tipos y si el teléfono puede darlos de fuente real (p. ej. GPS); hasta
   entonces el 0 es un marcador neutro, **no un dato inventado de la moto**.
6. **Marcha**: sesión sostenida, pantalla apagada y cortes de cobertura → carta + re-dial a 30 s.

## Integración actual: segunda pantalla de Open Headunit

KoveNav recibe únicamente el vídeo auxiliar de Open Headunit, una aplicación independiente:

1. Inicia el servidor de unidad principal en Android Auto y conecta Open Headunit en Self Mode.
2. En Open Headunit activa **Pantallas → Segunda pantalla → Transmisión de red**, puerto 5000.
   Inicia una ruta de Google Maps si la segunda pantalla no muestra contenido.
3. En KoveNav, en la carta **Android Auto**, activa la opción y conecta la moto. La TFT usa el camino pintado,
   tanto con la pantalla del móvil encendida como apagada.

KoveNav conecta solo a `127.0.0.1:5000`; no se conecta al 5277 ni establece la sesión Android Auto.
Decodifica el H.264, limita la publicación a dos imágenes por segundo y encaja el frame en la
**franja visible** (sliders Margen Cabecera/Pie) desde el 2026-12-07; antes fue cover a sangre
completa desde el 2026-12-06 (el rider pidió pantalla completa) hasta que se vio que la moto pinta
por encima cabecera y pie y tapaba los extremos del frame. Si no recibe imagen durante 15 segundos o se cierra la
conexión, vuelve al mapa de KoveNav y reintenta tras 30 segundos. La salida auxiliar muestra mapa
o indicaciones, **no** toda la interfaz de Android Auto; KoveNav no envía teclas a Open Headunit
ni gestiona su audio.

**Privacidad:** Open Headunit escucha en todas las interfaces y no documenta autenticación.
Otros dispositivos de la red podrían acceder al vídeo: usa solo redes de confianza y desactiva
la transmisión cuando no la necesites.

**Validación:** se ha decodificado en el móvil una captura real de la salida de Open Headunit y
se ha comprobado el encaje en el banco de pintado, sin moto. La transmisión en directo con la
integración, el comportamiento con la pantalla apagada y la TFT física siguen pendientes de prueba.

## Investigación anterior: la ruta de Rabidash

Referencia de cómo Rabidash (`com.rabiauto.rabidash`, versión 0.1.33, Flutter) pinta la pantalla
de la moto con Android Auto. Este documento **no** es una decisión de diseño de KoveNav: es el
registro honesto de lo que hay en el APK, para saber qué se puede integrar como opción sin cambiar
lo que ya hay.

La TFT de Kove no es una unidad de Android Auto: es la pantalla del app de KoveNav, pintada por
`MirrorService` (`GlFrameWriter`). Android Auto es solo **el origen del contenido**; la TFT sigue
pintándose con el pipeline propio.

## Lo que dice el APK (verificado, no el marketing)

**Dos rutas de pintado** (en el dex: `head-unit-dial`, `head-unit-in`, `head-unit-link`,
`head-unit-out`, `head-unit-probe`, `head-unit-wifi`, `head-unit-coordinator`). Solo la segunda aplica
a Kove:

1. **Ruta propia de head-unit (Yamaha SDL)** — protocolo propio vía WiFi/USB-AOA, con perfiles de
   display (`assets/display-profiles/yamaha-sdl-head-unit.json`, canvas 640x360, `tcp-wifi` /
   `usb-aoa`). Es la ruta que pinta los displays SDL de Yamaha (TMAX 560, Tracer 9 GT...). **No aplica
   a la TFT de Kove**: el Kove usa su propio pipeline y no es una display SDL de Yamaha.
2. **Ruta Android Auto** — `com.google.android.projection.gearhead` (en sus `queriesPackages`).
   No es una proyección del sistema: Rabidash **dial** a un servidor de head-unit, decodifica el
   vídeo y pinta en la TFT. Esta es la única ruta relevante para KoveNav.

**El protocolo de la ruta Android Auto** (strings del dex, no documentado por Google):

- `android auto: no head-unit server on 5277` — el servidor corre en el puerto **5277**.
- Conexión: `android auto: dialled -- phone`, `dialling in`, `connected; declaring`, `core end`.
  Es una **sesión iniciada por Rabidash**, no un espejo de la pantalla.
- Vídeo: `first video unit`, `no video unit 5 s after Lite restarted the session`, `decoding failed`,
  `a picture unit dropped (no decoder input buffer, ...)`, `no new picture for ...`,
  `no picture in 15 s`. El vídeo se decodifica **en el phone**, no en la TFT.
- Pinta: `android auto: on -- the display gets Android Auto at its own shape`.
- Audio: `sound on (48000 Hz stereo, usage ...)`, `sound routed to ...`, `sound kept on the headset`.
  El audio va al intercom (headset), no al altavoz del phone ni a la TFT.
- Teclas: `key`, `key rotary` — Rabidash envía teclas al servidor y maneja el panel Exit
  (`Exit screen -- Lite's panel in its black area`, `Exit screen black again for 800 ms -- Lite's panel back`).
- **«Cubrir el phone»**: `android auto: Lite covers the phone for 1200 ms while Android Auto opens` —
  la app muestra su propia UI brevemente mientras Android Auto abre.
- **Detección del display**: `the cluster display shows only an icon (no navigation app) -- the small glass shows Lite info`
  — Rabidash detecta si el display de la moto pinta un mapa (→ Android Auto) o solo un ícono
  (→ muestra la info de Lite).
- **Errores y reinicios**: `connected, no picture yet, but the phone answers pings`,
  `no head-unit server on 5277` → `restart it in Android Auto (⋮ › Start head unit server)`,
  `this phone did not come back from a size restart`, `the size change ended the session`.

**«Start head unit server» no es una función de Rabidash.** Es un item de menú **de Android Auto**
(`⋮ › Start head unit server`) que arranca el servidor de head-unit de Android Auto en el 5277.
Rabidash consume ese servidor; no lo crea.

## Componentes del manifest (verificado)

- `com.rabiauto.lite.clusterlink.ClusterLinkService` (foreground, `FOREGROUND_SERVICE_CONNECTED_DEVICE`)
- `com.rabiauto.lite.androidauto.AndroidAutoBenchReceiver`
- `com.rabiauto.lite.clusterlink.ClusterEventReceiver` (Bluetooth headset + A2DP)
- `com.rabiauto.lite.clusterlink.SdlAccessoryAttachActivity` (USB accessory)
- `InCallService` + `ANSWER_PHONE_CALLS` + `BIND_INCALL_SERVICE` — **responde llamadas**
- `FOREGROUND_SERVICE_MEDIA_PROJECTION`
- `com.google.android.projection.gearhead` — Android Auto
- `com.rabiauto.lite.widget.DashWidgetPressReceiver` (widget)

Nota: `ANSWER_PHONE_CALLS` es un permiso que el teléfono da a la app; el `InCallService` permite
**responder** llamadas (no hacerlas, `CALL_PHONE` sigue prohibido para apps normales). El camino
honesto para responder llamadas en KoveNav sigue siendo la intercom/headset Bluetooth.

## Lo que KoveNav no tiene y tendría que replicar

Para integrar Android Auto como opción en KoveNav (no como reemplazo) haría falta:

1. **Arrancar/direar Android Auto** (`gearhead`) — proceso y sesión dedicados.
2. **Dial al servidor 5277** — handshake propio (no documentado por Google; se observa en el dex).
3. **Decodificar el vídeo** — el dex muestra decodificación propia ("first video unit", "decoding failed");
   KoveNav hoy usa MediaProjection + encoder, otra ruta.
4. **Pintar el frame en la TFT** — el frame decodificado debe pasar por `GlFrameWriter`.
5. **Audio** — routing hacia el intercom (Bluetooth), igual que hace Rabidash ("kept on the headset").
6. **Teclas del mando hacia Android Auto** — **implementado 2026-12-06** (canal de entrada, evento
   `0x8001`, keycodes Android pasados tal cual, release sintetizado; ver la sección de la opción
   autónoma). Pendiente de prueba en la moto: si gearhead enruta los DPAD sin binding explícito.

## Lo que NO se afirma (sin moto conectada)

- Que el servidor 5277 acepte clientes terceros sin ser Android Auto — Rabidash lo consume, pero no está
  documentado que sea público ni probado aquí.
- Que el audio de Android Auto sea usable con el intercom — observado en el dex, no probado.
- Que el pintado sea estable en la TFT de Kove — no se ha probado nada en hardware.
- Que las teclas del mando pasen al servidor — diseñadas y codificadas contra el proto de la
  referencia (2026-12-06), pero **sin prueba física**: si gearhead exige binding explícito para los
  DPAD, la sesión lo dirá en el log y hará falta ajustarlo.

## Estado 2026-12-04 / 2026-12-05

- El **interruptor** existe en Ajustes (`Android Auto`, off por defecto, persiste en prefs
  `android_auto`). Los siguientes puntos describen el estado anterior a la integración actual.
- La prueba en la moto del 2026-12-05 a las 23:45 confirmó que la TFT recibía vídeo de KoveNav,
  pero Android Auto no produjo imagen. El cliente abre el socket 5277 y espera datos: **no implementa
  la negociación de una sesión Android Auto**. El puerto abierto no demuestra que la proyección esté
  establecida; reiniciar el servidor por sí solo no corrige esta carencia.
- Mientras se conecta o no hay un fotograma decodificado, el mapa sigue actualizándose. Si se había
  pintado Android Auto y el enlace falla o se apaga, se vuelve a pintar el mapa aunque no haya cambios.
  Esta corrección del fallback está pendiente de prueba en la TFT física.
- **Implementado** (`mirror/AndroidAuto.kt` + `mirror/MirrorPaintLoop.kt`):
  dial al 5277 → decodificación h264 (`MediaCodec` + `ImageReader` YUV_420_888) → frame publicado →
  escalado al 600x1024 del panel → `GlFrameWriter` (el pipeline propio de KoveNav). El SPS se parse
  minimo y honesto (dims validadas; si no cuadran, null y la carta sigue). El decodificado nunca se
  afirma como verificado: el log dice dial / first video unit / primer frame / caida.
- **Honestidad cae-a-la-carta**: si el dial o la decodificación falla, la TFT cae a la carta del mapa
  (nunca glass negro) con un cooldown de 30 s y una línea de log. Mientras Android Auto está ON y viva,
  el ciclo de pintado salta el compose del mapa.
- El audio y las teclas del mando siguen **fuera** del spike (Option 2 después).
- **Android Auto no verificado en hardware**: la TFT sí se conectó en la prueba de las 23:45,
  pero no se obtuvo ningún fotograma de Android Auto para comprobar su pintado.
- Los JVM tests pasan (443).

## Estado 2026-12-06 (noche): la sesión autónoma sobrevive; el contenido sigue siendo el splash

La sesión autónoma contra gearhead 18.2 en `5277` (versión → TLS → descubrimiento → siete canales)
establece vídeo en el canal 3 (ids `0x0`/`0x1`) con SPS 720×1280; el decoder se configura con el SPS
real y el primer frame se pinta en la TFT. El servidor manda foco de audio (`0x12`) y sesión de voz
(`0x11`, sin atender todavía).

- **La sesión moría a los ~2:45** (`SocketException: Broken pipe`; el logcat de gearhead marca
  `Projection type 1 released` justo antes de cerrar el TCP, y la carta vuelve al mapa con re-dial a
  los 30 s). Causa encontrada: **KoveNav no enviaba pings**. En el dex de OHU, `j5.i()` construye
  `Control$PingRequest{timestamp}` (canal 0, id `0x0b`, timestamp = `elapsedRealtime` × 10⁶) y lo
  manda como «idle USB link probe»; Rabidash mantiene la sesión pinging y gearhead contesta.
- **Implementado**: ping cada 4 s desde un hilo propio (`AutoStandaloneSession`, constante
  `AUTO_PING_INTERVAL_MS` = la constante 4000 ms de OHU); el pong (`0x0c`) se marca atendido sin
  responder y se cuenta. Verificación de campo 2026-12-06 20:15: `ping al servidor enviado (id 0xb),
  cada 4 s` → `pong del servidor (id 0x0c): el servidor responde al ping` → sesión viva más de 6 min
  (86 pings / 86 pongs), superando el límite de 2:45 de las sesiones anteriores.
- **El contenido sigue siendo el splash**: el frame decodificado es zona principal blanca (brillo
  ~230, 2 % de píxeles oscuros) + barra de estado + **banda oscura inferior de exactamente 80 px**.
  El logcat de gearhead muestra por qué: crea `LayoutDisplay` 720×1280 (lo descarta a los 30 ms),
  `GhostActivityDisplay` 720×1200 con el `GhostActivity` de Maps y `GhFacetBar` 720×80 — 1200 + 80 =
  1280, la declaración de KoveNav se respeta, pero el área principal no llega a renderizarse.
- **Resuelto 2026-12-07**: el área blanca era el splash porque el descubrimiento declaraba
  `ui_config` con los números de campo equivocados (9 = `real_density`, no `ui_config`; 4 = `ui_theme`,
  no `ui_elements`), y el servidor descartaba la config en silencio (desajuste de wire-type). Verificado
  contra el descriptor proto embebido de OHU: `ui_config` = 11 de `VideoConfiguration`, `ui_elements` =
  5 de `UiConfig`, y el orden de `Media$Insets` (top=1, bottom=2, left=3, right=4) leído de
  `Media$Insets$Builder.mergeFrom` (tags 8/16/24/32). Con los campos corregidos el contenido pasó a ser
  el mapa de Maps + la facet bar (ya no splash).
- **Márgenes (encaje del contenido)**: `ui_config.margins` reserva banda alrededor del contenido AA.
  Sólo abajo = 48 levanta el mapa + la facet bar para que la facet bar quede fuera del recorte *cover*
  de KoveNav; arriba/laterales = 0 (el mapa va de borde a borde; feedback del rider 2026-12-07: las
  bandas de arriba y los lados no tenían sentido). `ui_elements` [CLOCK, BATTERY_LEVEL] se declara para
  que el servidor sepa que **KoveNav pinta el chrome él mismo**: el vídeo nunca trae reloj/batería
  (medido 2026-12-06/07: el stream es contenido + facet bar sólo). Open CFMoto enmarca con sus campos
  legacy `margin_width`/`margin_height` (por perfil de moto); KoveNav usa los `ui_config` nuevos.
  Evidencia de campo: `tft_2147.png` (banda arriba 0 px, lados sólo el canto ~8 px del vídeo, facet bar
  entera en y=962..986); el rider dio el visto bueno (`tft_2147_marcado.png`).
- **Franja de pintado (2026-12-07)**: el cover a sangre completa dejaba el pie de Android Auto bajo
  la cabecera y el pie que **la moto** pinta encima (velocidad, rpm): esas bandas físicas no son las
  del frame del teléfono. El pintado (`scaleAndroidAutoFrame`, puerta compartida por las dos vías)
  encaja ahora el frame en la **franja visible** de los sliders Margen Cabecera/Pie — la misma mesa
  `MirrorFrame.encajeOf` que el espejo del teléfono —, sin recorte y sin estirar. La reserva 128/256
  sigue siendo hipótesis de diseño: el rider la mide con el ojo en la moto (regla 4: bandas medidas,
  nunca presupuestadas). El `ui_config.margins` de arriba queda declarado igual (abajo 48).
- El canal 5 recibe `id 0x0` (2058 B, contador que crece, sin código de inicio H.264 en los primeros
  bytes), `0x8001` y `0x8002` (binding vacío), **pero solo en las sesiones donde se manipula el
  teléfono**; no son la causa de la caída. La sonda con recuento de códigos de inicio lleva instalada
  pero esos mensajes no se han repetido con ella.
- El mando del manillar (interceptor en `RemoteControlManager.onKey` hacia el canal de entrada) va en
  el mismo commit; **pendiente de validación física** (sin manillar conectado). Sonda de binding
  añadida el 2026-12-07: en sesión, el servidor pide ligar `{3, 4, 19, 20, 23}` (home, back, ▲, ▼, ●),
  todas dentro de `SUPPORTED`, y el binding **se acepta** (`el servidor pide ligar las teclas 3, 4,
  19, 20, 23; todas en SUPPORTED … binding aceptado`) — la hipótesis de un binding todo-o-nada que
  rechace teclas ajenas queda descartada en campo. El miss del QXS-001 también se escribe ahora
  (`mando: … sin sesión autónoma`). **Prueba pendiente en física**: pulsar ▲/▼/● y ◀▶ en el QXS-001 y
  en el manillar Kove y confirmar en el log `mando: ▲ → Android Auto (keycode 19)` (acierto) o el miss;
  si no aparece ninguna línea, las teclas no llegan a la app (conexión BLE/AVRCP del mando).

## Estado 2026-12-07 (tarde): el mando queda absuelto; el servidor del 5277 es gearhead, verificado

- **Identidad del servidor, probada en runtime**: el socket LISTEN de `127.0.0.1:5277` es **uid 10135 =
  `com.google.android.projection.gearhead`** (`/proc/net/tcp6` + `cmd package list packages -U`,
  2026-12-07 13:26); el lado cliente de KoveNav es uid 10547. Rabidash (uid 10540) no participa y ni
  siquiera corría. Esto confirma en runtime lo que el dex ya decía: el servidor de head-unit del 5277
  lo arranca Android Auto (`⋮ › Start head unit server`), y **quien cierra la sesión es gearhead**.
  gearhead hace de fuente: codifica el vídeo (`c2.mtk.avc.encoder`) y graba el audio a 48 kHz/2ch y
  16 kHz/1ch (`gearhead:car`, `AudioRecordImpl`) — los rates exactos que KoveNav anuncia.
- **Veredicto del mando (instrumentación `debb653` + campo 13:19–13:22)**: el mando **no** cierra la
  sesión. Sesión 13:20:45→13:21:01: murió por **EOF limpio del servidor** tras 268 mensajes de vídeo
  **sin que saliera ningún evento de tecla** (el press lanzó contra un socket que el servidor ya
  cerraba; el release encontró `phase == CLOSED`). Sesión 13:21:36→13:22:28: murió **sin pulsar nada**.
  Y en el log previo hay caídas de 8 s, 31 s y 45 s sin tecla. El orden de las líneas (el miss «la
  tecla no llegó» **antes** del cierre del reader) confirma que el socket ya moría al pulsar. Evidencia:
  `tmp/device/2026-12-07-aa-key-instrumented/notes.txt` y `tmp/device/2026-12-07-aa-key-closes/`.
- **Arreglo menor en el mismo commit**: el release sintetizado solo se programa si el press salió al
  socket (antes, un press fallido y un release 80 ms después que sí salía dejaban un key-up huérfano,
  sesión de las 13:20:11); y la línea de fallo registra `e.javaClass.simpleName` además del mensaje —
  en campo el mensaje llegó `null` y la línea no dijo qué mató el socket.
- **La duración de la sesión no es determinista**: la sesión de las 13:23 superó los 7 min (114+ pings
  sin cortes), frente a las de 8–52 s de las 12:52–13:22. El corte no correlaciona con pulsaciones.
- **Siguiente paso medido**: el log del servidor es el logcat, pero el buffer principal se inunda con
  `AudioRecordImpl`/`MediaCodec` y los eventos de sesión se pierden en segundos. Captura viva a fichero
  (`tmp/device/2026-12-07-server-identity/logcat.log`); cuando la sesión caiga, las líneas de gearhead
  en el timestamp del cierre dirán **por qué** cierra. Sospechas vivas (sin verificar): la unidad
  principal declarada está incompleta (faltan los servicios de fase 3: Bluetooth, MediaPlayback,
  MediaSource, NavigationStatus); un quirk de rotación de sesiones de gearhead; o el entorno
  (wifi/hotspot).

## Alternativa con Open Headunit (prueba del 2026-12-06)

Open Headunit 4.2.0-beta1, como aplicación independiente, consiguió abrir Android Auto en modo
propio con Android Auto 18.2 en el Xiaomi. El servidor de unidad principal de Android Auto debía
estar iniciado y KoveNav no debía conectarse al puerto 5277 a la vez. Tras reiniciar el móvil y
abrir Open Headunit, la sesión mostró Android Auto.

Con **Configuración → Pantallas → Segunda pantalla → Transmisión de red**, la salida TCP del
puerto 5000 entregó H.264 Annex-B: una captura de 15 segundos produjo 152 fotogramas decodificados
de 800 × 480, con un mapa de Google Maps. Una medición separada registró bytes durante unos
40 segundos con el móvil dormido; no demuestra por sí sola el contenido de cada fotograma ni la
recepción en la TFT. Esta salida es una imagen auxiliar (mapa o indicaciones), no la interfaz
completa de Android Auto ni el mando. El encaje de la TFT vertical era conservar la imagen
completa con bandas, sin recortar; desde el 2026-12-06 fue **cover** (rellena, recorte centrado,
proporción conservada) porque el rider pidió pantalla completa, y desde el 2026-12-07 vuelve a la
**franja visible** de los sliders Margen Cabecera/Pie (sin recorte), porque la moto pinta por encima
su cabecera y su pie y tapaban los extremos del frame.

Fuentes: [guía de segunda pantalla de Open Headunit](https://github.com/andreknieriem/open-headunit/blob/v.4.2.0-beta1/tools/second-screen/BUILDERS-GUIDE.md)
y [salida TCP de la misma versión](https://github.com/andreknieriem/open-headunit/blob/v.4.2.0-beta1/app/src/main/java/com/andrerinas/openheadunit/secondscreen/network/NetworkStreamOutput.kt).

## Decisión anterior (sustituida por la integración de segunda pantalla)

**Option 1 (spike mínimo):** opción en Ajustes → "Android Auto" → dial al 5277 + pinta el frame en la
TFT (implementado 2026-12-05). Sin teclas del mando, sin audio nuevo. **Validar sobre la moto antes
de tocar diseño** (la moto sigue sin conectada).

**Option 2 (completo):** además envía las teclas del mando al servidor de head-unit. Solo después de
validar Option 1.

**Queda fuera y sin diseñar:** la ruta SDL propia de Yamaha (no aplica a la TFT de Kove) y el
audio por el intercom por Bluetooth (el audio de Android Auto va al headset vía el routing propio de
Rabidash, no por el intercom de Kove directamente).

## Estado 2026-12-08: Open Headunit sale de la carta, densidad del panel (320), doc DHU y pendiente de campo

**La segunda pantalla de Open Headunit sale de la carta (2026-12-08).** Sólo se usó en pruebas (la
prueba del 2026-12-06, más arriba) y no es la senda del producto: la sesión autónoma (unidad
principal, 5277) es la que lleva mando y audio. Se quitó la sección «Segunda pantalla (Open
Headunit)» de la carta de AA (`ui/PhoneUiAndroidAuto.kt`), se dejó de pasar el estado `androidAuto`
a la pantalla y `KoveState.androidAuto` arranca siempre en `false` (`KoveNavApplication.kt`), así un
`android_auto=true` guardado en pruebas no vuelve a dialar el puerto 5000. **El código de la senda
NO se borró**: la puerta `androidAutoDoor`, el estado, `AndroidAutoLink` y la rama de
`androidAutoGate` (`mirror/MirrorAndroidAuto.kt`) siguen ahí, ahora inalcanzables, a la espera de
purgarlos enteros cuando el WIP de la unidad principal se resuelva (tocan ficheros en curso). La
purga es el pendiente; hasta entonces la carta sólo ofrece la autónoma, la credencial y el encaje.

**Densidad corregida (commit `1183893`).** El canal de vídeo anunciaba `density 160` a AA (el que
AA asume para un head-unit), pero la TFT es un panel de **320 dpi** (`MirrorService.TFT_DPI`,
600x1024). Con 160, AA dimensionaba la UI para un cristal de ~9" y cada elemento se leía pequeño
en el panel de 3,7" de la moto. Ahora el density anunciado es `MirrorService.TFT_DPI` (320),
**vinculado a la fuente única del panel**, no hardcodeado. No toca el estiramiento: el modo
`STRETCH` se queda (el rider prefiere estirado a bandas negras). **Requiere prueba en campo**: el
tamaño de la UI solo se verifica en la TFT física; si quedara grande o pequeño se ajusta (240 o
480) con medición, no a ojo.

**La doc DHU confirma dos cosas** (`developer.android.com/training/cars/testing/dhu`). (1) Las
resoluciones oficiales de vídeo de AA son **tres, y todas apaisadas**: 480p (800x480, default),
720p (1280x720) y 1080p (1920x1080). El **720x1280 vertical que pide KoveNav no está en esa
lista**: es una apuesta no estándar que solo funciona si el servidor (gearhead) la honra; el
decoder lee el tamaño del SPS, así que un servidor que la ignore pinta apaisado sin crack (ya
notado como «pendiente de campo»). (2) El mecanismo oficial para proporciones que no casan son
**márgenes (letterbox/pillarbox)** — y KoveNav **ya los usa** (`ui_config.margins`), así que
estamos alineados: el modo `encaja` (FIT) es ese letterbox, y `estira`/`cover` son desviaciones.

**Pendiente de campo (BLE del manillar, de la sesión del 2026-12-08).** Con el arreglo de MAC
(commit `c88922b`, reconectar a la Kove enlazada en vez del `ble_mac` guardado) instalado, falta
una sesión con la moto para: ver el chip `BLE ✓` en *Ajustes* (o `conn: estado: BLE ok` en el
registro), pulsar cada botón (up/down/ent/esc) y buscar `MUSIC` + `BLE: firmware TFT '<versión>'`
en el log. La sesión del 08 tuvo una ventana buena de ~40 s (BLE y vídeo OK) pero **no se
registró ningún botón** y la TFT cerró el socket (`Broken pipe`).

## Fuentes

- `tmp/device/2026-11-28-rabidash/` — APK descargado, dex (`apk/classes.dex`), manifest, perfiles
  de display (`assets/display-profiles/yamaha-sdl-head-unit.json`), y el guide de proyección
  (`projection-guide.json`). Ver `notes.txt` en esa carpeta si se hace una sesión completa.
  Solo se usa la ruta Android Auto del APK; el perfil SDL de Yamaha es contexto, no parte del spike.
- Version: 0.1.33 (versionCode 39), targetSdk 36.
- La TFT de Kove se pinta con el pipeline propio de KoveNav; Android Auto no es el medio de pintado,
  solo el origen del contenido.
