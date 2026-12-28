# Caída y SOS (Todo T2.2)

Detección de caída con aviso y, si el rider no cancela, envío de un SMS con
ubicación a hasta 3 contactos. **Apagado por defecto** y **no es un dispositivo
certificado** (no hay eCall ni red de emergencia): la app lo dice en Ajustes.

## Las piezas

| fichero | qué es |
| --- | --- |
| `core/FallDetector.kt` | la máquina de estados **pura** (testeada en JVM, 11 tests) |
| `ride/SosService.kt` | el FGS `location` propio: acelerómetro, cuenta atrás, notificaciones |
| `ride/SosSender.kt` | el envío del SMS, los contactos guardados y el log enmascarado |
| `core/SosMessage.kt` | el texto puro del mensaje (hora + enlace de Maps, 5 tests) |

El separación es la de siempre: **la lógica vive en `core/`** (testeable sin
Android) y **el pegamento** (SmsManager, sensores, notificaciones) en `ride/`.

## La máquina (`FallDetector`)

Estados `IDLE → SUSPECT → ALARM`. La alarma exige **las cuatro condiciones**:

1. **Impacto fuerte**: pico de aceleración ≥ 2,5 G (dividido por la
   sensibilidad: más sensibilidad ⇒ umbral más bajo).
2. **Bici parada**: velocidad < 5 km/h en la ventana del impacto.
3. **30 s sin movimiento ni sacudidas** desde el impacto: la ventana **se
   reinicia** con cada muestra fuera de la banda de quietud (|acel − 1 g| > 0,25 g,
   `Config.quietBandG`). Una caída deja el móvil quieto en el suelo; manipularlo
   en la mano lo sacude sin parar. Dato de campo 2026-12-28: con la bici parada y
   el teléfono en la mano la máquina subió la alarma porque la regla sólo miraba
   la velocidad GPS (parada es 0 también en la mano); la banda de quietud cierra
   ese falso positivo sin tocar los demás umbrales.
4. **Cambio de orientación** ≥ 45° (el móvil quedó torcido: caído del soporte).
   Se **encierra** (*latch*): una vez visto, basta con que pasen los 30 s.

En `SUSPECT`, cualquier movimiento ≥ 5 km/h **cancela** (la bici sigue). El
tiempo llega medido (`Sample.tMs`) para que la máquina sea determinista en test.
Las transiciones `SUSPECT` y `ALARM` registran en el log los valores de la muestra
que las dispararon (acel, velocidad, inclinación): el próximo falso positivo de
campo se lee sin sensors logcat.

Casos que **no** disparan (cubiertos por tests): bache en marcha, frenada sin
impacto fuerte, móvil caído del soporte mientras la bici sigue, cancelación por
movimiento.

## El servicio (`SosService`)

- FGS de tipo `location` **propio**: parar el espejo no apaga el SOS.
  `START_STICKY`; si Android lo mata, revive.
- Acelerómetro a `SENSOR_DELAY_GAME` (~50 Hz, por debajo de los 200 Hz que pide
  la spec). La orientación se mide como ángulo entre la gravedad actual y una
  línea base tomada al arrancar.
- Sin fix de GPS se asume 99 km/h (conservador: no abre la ventana `SUSPECT`).
- **Cuenta atrás de 30 s**: voz + vibración cada segundo (`RideAlerter`) y
  notificación de alerta (canal `IMPORTANCE_HIGH`, id 1003) con botón
  **Cancelar** y *full-screen intent* (tocarla cancela). En Android 14+ el
  sistema sólo concede `USE_FULL_SCREEN_INTENT` a apps de llamada/alarma; si no
  llega, la alerta queda como heads-up (mismo interruptor, menos formato).
  Cancelar vuelve a `IDLE` y **sigue vigilando**.
- Al terminar la cuenta atrás: `SosSender.sendSms`. Sin fix de GPS no se envía
  (un SOS sin ubicación es casi inútil) y se registra.

## El mensaje (`SosMessage`, `SosSender`)

- Texto: `KoveNav: posible caída a las HH:MM. Ubicación:
  https://maps.google.com/?q=lat,lng` — la hora en la zona horaria del
  teléfono; el enlace lleva **punto decimal** (`Locale.US`: una URL con coma la
  rompe Google Maps) y seis decimales (~0,1 m).
- Modo prueba: el mismo texto con prefijo `PRUEBA · `. **Nunca hay simulación
  silenciosa**: o se manda el SMS de verdad o no se manda.
- Contactos: hasta 3, elegidos con el **selector del sistema**
  (`ACTION_PICK` sobre `Phone.CONTENT_URI`); el número se lee con
  `READ_CONTACTS`. Se guardan como texto `teléfono[\tnombre]` por línea en
  `SharedPreferences("sos")` (`JsonSmall` sólo parsea, no serializa); un prefs
  corrupto devuelve lista vacía + log.
- El log (`sos:`) **enmascara** los teléfonos (`maskPhone`: salvo los 3 últimos
  dígitos). `sendSms` **nunca lanza**: sin permiso, sin contactos o sin
  `SmsManager` registra y devuelve `false` (un SOS que no puede salir no tumba
  la cuenta atrás).

## La UI (Ajustes → «Caída y SOS»)

- **Interruptor «Vigilancia de caída»**: apagado por defecto; al encender, pide
  `SEND_SMS` y `READ_CONTACTS` (sólo los no concedidos) y arranca el servicio.
- **«Contactos SOS (N/3)»**: abre el selector; la lista se pinta con nombre y
  teléfono enmascarado (colecta `SosSender.contacts`, un `StateFlow`).
- **«Probar SMS de SOS»**: con `AlertDialog` de confirmación («Se envía de
  verdad… No es una caída real»). Necesita fix de GPS; sin él, registra.
- **Sin clave de anillo**: es un control crítico de seguridad y sólo vive en el
  móvil (norma 2: la TFT no pinta puertas que el rider no puede ver venir).
- Texto de aviso: «no es un dispositivo certificado: confía en el acelerómetro
  y el GPS del teléfono».

## Pendiente

- **[campo]** Probar falsos positivos en una salida real **sin envío activado**
  (interruptor apagado o cancelando la cuenta atrás): baches, frenadas, móvil
  en el bolsillo.
- **[campo]** Comprobar el *full-screen intent* en el teléfono del rider
  (Android 14+ puede no concederlo) y el consumo de batería de la vigilancia
  (~50 Hz + FGS `location` las 24 h si se deja encendida).