# Modo noche automático (Todo T1.5)

La pantalla de la moto mira al sol: el rider quería que la paleta **cambiara con el amanecer y el
anochecer**, sin tocar nada. El modo de paleta es hoy un **modo elegido** (`Día`/`Noche`/`Auto`) y el
valor que pintan el mapa y la TFT (`KoveState.nightMode`) es el **valor efectivo** que deriva de ese
modo y del sol.

## Dónde vive cada regla

- **`core/SunTimes.kt` (puro, testeable)**: el cálculo solar y las reglas del modo.
  - `solarElevationDeg(lat, lng, timeMs)` calcula la elevación del sol con la fórmula **NOAA**
    (días desde J2000, anomalía y longitud media, ecuación del centro, declinación, ascensión recta,
    GMST y ángulo horario). `isDay` la compara con el **horizonte** (`HORIZON_DEG = -0,833`, el
    limbo inferior del sol con refacción, no el crepúsculo).
  - **Ningún caso lanza**: la fórmula acota el `asin` a [-1, 1], así que la elevación **siempre** cae
    en [-90, 90]. Los círculos polares, el sol de medianoche y la noche polar **salen solos**, sin
    ramas especiales (el test barre toda la latitud y la hora).
  - `NightPreference` (`DÍA`/`NOCHE`/`AUTO`), `effectiveNight(pref, isDay)` (la regla **pura** del
    valor efectivo), `nextNightPreference(pref)` (el **ciclo** del `🌙`: `Día → Noche → Auto → Día`)
    y `nightPreferenceLabel(pref)` (la palabra que pintan las dos superficies, norma dura 3).
  Las pruebas viven en `SunTimesTest` (mediodía y medianoche en el ecuador, los casos polares, la
  regla del modo, el ciclo y la etiqueta).
- **`core/KoveState.kt`**: `nightPreference` es el **modo elegido** (persistido); `nightMode` sigue
  siendo el **valor efectivo** que pintan el mapa y la TFT (norma dura 3: una mesa, dos superficies).
- **`core/NightWatcher.kt` (Android)**: el **único escritor** de `nightMode`. Deriva el modo y, en
  `AUTO`, revisa **cada 60 s** (el sol se mueve) con la última posición (`KoveState.position`, el
  `RideFix` de T0.4). **Sin posición no cambia** (la regla del rider: sin GPS no se adivina el
  horario). En `DÍA`/`NOCHE` el latido de 60 s es inocuo (escribe el mismo valor y el `StateFlow` lo
  deduplica). Sólo escribe una línea (`noche:`) cuando el valor efectivo **cambia** de verdad.
  Arranca en `KoveNavApplication`.
- **La puerta única**: `cycleNightMode(ctx)` (`MainActivitySettingsDoors.kt`) cicla el modo, lo
  persiste (`MainActivity.KEY_NIGHT_MODE`) y loga (`noche:`). Las **tres** puertas que escribían
  `nightMode` directamente (`toggleNightDoor`, `MapPreviewCompose`, `TftUiOps.night`) entran por ahí.
  Las puertas escriben el **modo**; el watcher escribe el **valor** (norma dura 3).

## Persistencia y migración

- El modo se guarda en `MainActivity.KEY_NIGHT_MODE` (ordinal de `NightPreference`).
- **Migración**: las instalaciones viejas sólo tienen el boleano `KEY_NIGHT` (`night_style`). Al
  arrancar, si no existe `KEY_NIGHT_MODE`, se deduce del boleano (`true` = `NOCHE`, `false` = `DÍA`):
  **quien ya tenía la app conserva su elección manual**.

## El control `🌙` (misma clave, tres estados)

- La clave es `RemoteUiKeys.LAYERS_NIGHT` en **las dos superficies** (norma dura 2: una superficie,
  una puerta, una clave). El control **cicla** `Día → Noche → Auto` al pulsar (no conmuta).
- La **etiqueta** (`nightPreferenceLabel`) dice el modo (`Día`/`Noche`/`Auto`); el **relleno**
  (`selected = night`) es el valor efectivo, así que en `AUTO` el tile sigue al sol.
- El `🌙` del panel de móvil (`PhoneLayersPanel`) y el chip `🌙` de la TFT (`TftPanelRender`) leen el
  mismo `nightPreference` y pintan la misma etiqueta.

## El SDK sigue forzado

El Navigation SDK no tiene modo noche: la app lo **fuerza** (`FORCE_DAY`/`FORCE_NIGHT`, ver
`docs/nav-sdk.md`) a partir de `nightMode`. Esos lectores **no cambian**: leen el valor efectivo, que
ahora deriva del modo y el sol.

## Pendiente de campo

- Ver el cambio **solo** al amanecer/anochecer con la moto parada (en `AUTO`), y que `Día`/`NOCHE`
  fijen la paleta sin depender del sol.
- Comprobar la migración: una instalación con `night_style` guardado arranca en el modo que le
  tocaba.
