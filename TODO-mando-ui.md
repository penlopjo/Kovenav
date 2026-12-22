# Lista: UI del mapa mandada por los botones Bluetooth (QXS-001 + llave del manillar)

La lista de tareas/incidencias ha sido eliminada: se han hecho modificaciones y las incidencias
quedaron obsoletas. El historial de lo cerrado vive en `docs/` y en los commits.

## Cerrados: qué era cada P (los numbers que citan los comments del código)

La lista viva de 536 líneas vive en el historial (`git show e08d93f^:TODO-mando-ui.md`).
Resumen de cada ronda, para que los comments que la citen aterricen aquí:

- **P0 — Claves desalineadas** (bugs, sin hardware): el anillo registraba claves que las dos
  superficies no compartían. Cerrada con `core/RemoteUiKeys.kt` como fuente única de claves
  (commits `7ed42c6`, `c8863e7`); la check viva es `tools/ring-keys.ps1`.
- **P1 — Nada se desplaza con el mando**: el anillo sólo veía lo compuesto; lo fuera del
  viewport no existía y `●` leía mando muerto. Cerrada con la puerta de scroll por sección
  (resultados, waypoints, POIs, chips rápidos), commit `c8863e7` «P1 la puerta de scroll».
- **P2 — El anillo miente**: controles recortados se registraban con bounds fuera de la tarjeta
  y `●` pulsaba lo que el rider no veía. Cerrada publicando el rect medido (raíz del menú,
  cabecera de la ruta, panel de capas), commit `d17ea1f` «P2 la raíz del menú…».
- **P3 — El mapa de la moto no es un control**: el mapa no respondía al mando. Cerrada en
  `core/MapCentre.kt` + `MapCentreTest` (modo paneo, clave `✥`, ▲▼◀▶ mueven la cámara),
  commits `ced7e04`, `01fe36e`, `9bb08e5`; la lectura de campo quedó en la cota de A32
  (`c888932`, 150 m en las dos superficies).
- **P4 — Texto, voz y cobertura de pantallas**: la pill es puerta de teclado del móvil
  (`pill-field`, `pill-voice`) y las pantallas raíz/búsqueda quedan anilladas enteras. La
  puerta de voz en la TFT **no se implementó**: la pantalla de la moto no tiene teclado ni voz
  (`TftUiOps`), decisión de diseño, no pendiente.
- **P5 — Presupuesto de teclas y ergonomia** (decisiones, no código): 5 botones físicos,
  `●` doble = escape global medido en campo: el firmware se come el segundo pulso (la ventana
  se abrió a 480 ms y el log escribe `● second: N ms from the previous one`). Las decisiones
  viven en `docs/` y en los commits de campo.

## Cierre 2026-12-08: la vía manillar → teléfono (la TFT 2026 no expone teclas)

Investigación de campo en dos sesiones (evidencia en los mensajes de commit; las
notas viven en `tmp/field/2026-12-08-ble-pruebas/` y `tmp/field/2026-12-08-longpress/`):
la TFT de la Kove 800X Pro 2026 **no manda las teclas del manillar por BLE ni por WiFi**.

- Pulsación **corta**: local por diseño (el `Protocol.md` de KoveMirror lo dice
  explícitamente: *«NOT transmitted»*, y la TFT no expone HID).
- Pulsación **larga**: tampoco emite `MUSIC` en este firmware; el rider mantuvo los
  cuatro botones pulsados durante la ventana estable (BLE + control TCP + vídeo
  conectados) y no llegó ningún evento de tecla en ninguno de los dos canales.
- La TFT no tiene ajustes de mandos; el protocolo no tiene ningún «enable» de teclas;
  el handshake BLE es idéntico al de KoveMirror (el nuestro es superconjunto); la app
  oficial queda descartada (es de pago y no funciona).
- Colateral conocido: la TFT corta el vídeo a los ~60-95 s (`Broken pipe` + GATT
  `status=8`, luego `status=147` al reconectar) en las dos sesiones; patrón estable
  de hardware, pendiente si algún día importa.

**Decisión de producto**: la vía «mando del manillar → teléfono» queda **cerrada** por
este canal. Los botones siguen controlando la TFT localmente. Un mando por manillar en
el futuro pasaría por otra vía (el intercomunicador Asmax S1), no diseñada aún.

## Estado 2026-12-22: plan de mejoras P0-P2 ejecutado (revisión de código, no las rondas de arriba)

Sesión de revisión que produjo un plan priorizado (P0/P1/P2), **distinto** de las rondas
P0-P5 de «Cerrados» (aquellas eran claves/scroll/anillo). Qué se cerró y qué queda.

**Hecho (commiteado):**

- **P0 higiene** (`d07bd70`): versionCode 2 / versionName «1.1», baseline de lint
  (`app/lint-baseline.xml`) y la sección «Cerrados» de esta lista.
- **TFT rects de invalidación** (`3b540f4`): los dos rects de `TftPanelDirty`/`TftPanelRing`
  se recortan o no existen (rect vacío = no pinta nada).
- **P1 splitting por superficie** (`f1bc9df`, norma dura 9): `MainActivity` (599→403) y
  `TftPanelRender` (593→268) divididos por superficie; `tools/ring-keys.ps1` actualizado
  el mismo día.
- **P1 tests de las unidades puras BLE/TCP** (`2db2323`): `ControlDeframer` (puerto de
  control 17818) y el backoff BLE extraídos a unidades testeables; +23 tests (total 585,
  0 fallos). `looksKove`/`koveIcon`/`videoSizeHeader` ya eran puras.
- **P2 minify** (`9effd2c`): release `optimization.enable = true` (interruptor unificado
  de AGP 9); APK 113 → 59.6 MB (DEX 63 → 14.5 MB). Los debug no cambian.
- **P2 CI** (`06f996a`): `.github/workflows/ci.yml` corre la cadena de cierre en
  `windows-latest` (test + informe, size-check, ring-keys, lint, root-sweep); `.github`
  nombrado en `root-sweep.ps1`.

**En pausa (con evidencia, no pendiente):** el módulo Android Auto. Los 17 `Auto*`
(1.384 líneas) ya son casi autocontenidos: 3 dependencias finas (`KoveState.androidAutoDpi`,
`RemoteControlManager.Key`, ~9 llamadas `KoveLog`) y 1 inversa (`MainActivityAutoIdentity`).
Extraerlos a un módulo Gradle obligaría a *reescribir* (invertir esas dependencias:
`KoveState` es un hub que no se comparte, `KoveLog` depende de `BuildConfig`) sobre un path
no verificable en JVM. Decisión: dejarlo estático.

**Pendiente (campo/real, no código):**

1. **Verificación en campo (prioridad real)**: los commits del 10-11 dic (TFT/SDK:
   densidad/escala ajustable, contraste del guidance, mapa a los bordes laterales, área
   visible) + el fix de rects `3b540f4`. No se verifica en JVM/banco.
2. **Pase del release**: Maps/Nav renderizando bajo R8 en un móvil físico (`9effd2c`).
3. **Primer run del CI**: `compileSdk 37` puede faltar en la imagen del runner; si el paso
   de test falla por plataforma ausente, añadir `sdkmanager --install "platforms;android-37"`.
4. **Acotar los catches amplios BLE/TCP**: aplazado a sesión de campo (cambiaría
   comportamiento en código no verificable sin la moto). Auditado: ya cumple la convención
   del repo (línea de log etiquetada en cada puerta).

## Decisiones de producto (revisión 2026-12-22, lista de mejoras F/C/D)

- **i18n (F5) — sólo español, por diseño.** Las palabras del rider (la voz, los
  registros, las cartas de estado, la ayuda) son en español y no hay decisión de
  producto a otro idioma. Los dos `setText` con literal ya van a recursos
  (`tft_radar_title` en la carta de radar de la TFT, `volume_cue` en el banco de
  Android Auto; baseline 82 → 78). Extraer los ~246 literales de Compose a
  `strings.xml` **no se planea**: sería un refactor amplio sobre todas las cartas
  sin valor de producto hoy. Si algún día hay un segundo idioma, esa extracción es
  el alcance, y estos dos recursos son el precedente.
- **Reglas de backup (F6) — descartada** por el rider (2026-12-22): no se pide
  revisión ni cambio de `allowBackup` / `@xml/backup_rules` / `@xml/data_extraction_rules`.
- **Historial de viajes (F1) — fuera de la lista por el momento**, por decisión del
  rider (2026-12-22): no se planifica; una revisión futura no lo vuelve a marcar
  sin un pedido explícito.
