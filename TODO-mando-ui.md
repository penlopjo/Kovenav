# Lista: UI del mapa mandada por los botones Bluetooth (QXS-001 + llave del manillar)

La lista de tareas/incidencias ha sido eliminada: se han hecho modificaciones y las incidencias
quedaron obsoletas. El historial de lo cerrado vive en `docs/` y en los commits.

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
