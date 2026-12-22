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
