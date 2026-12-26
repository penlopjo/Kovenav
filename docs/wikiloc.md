# Wikiloc (T4.3) — veredicto: Chrome, no webview

## Lo que se probó (2026-12-26, spike + móvil del rider)

Evidencia en `tmp/wikiloc/2026-12-26-spike/notes.txt` y capturas en
`tmp/device/2026-12-24-emulador/wikiloc-*.png`:

- **Endpoint JSON interno** (`es.wikiloc.com/wikiloc/find.do`) existe, pero
  Cloudflare desafía a todo cliente programático (curl/python, 403); el
  navegador pasa. No se puede integrar la búsqueda con OkHttp.
- **Webview**: carga el sitio (pasa Cloudflare), pero Wikiloc no lo soporta:
  Google rechaza el sign-in embebido (la cuenta del rider es «solo Google»),
  el overlay de búsqueda **no acepta texto** (verificado con foco y texto
  inyectado), y la descarga se cede fuera («Continúa desde la app /
  Continúa con Chrome»). La webview se **eliminó** (2026-12-26): una
  superficie muerta que confunde.
- **Chrome de verdad** (probado 2026-12-26 en el móvil del rider, logado):
  el login funciona y la sesión queda. La página de descarga tiene
  «Archivo → GPX → Descarga», pero el botón **no hace nada**: ni descarga,
  ni fichero en Descargas, ni nada en logcat (capturas
  `tmp/device/2026-12-24-emulador/wikiloc-chrome-*.png` y `notes.txt`).
  Wikiloc solo entrega el GPX por su propia app (la hoja «Continúa desde la
  app») o por fichero; el navegador no es una vía viva.

## Lo que hay hoy

- Sección **«Buscar en Wikiloc»** en «Rutas y tracks» (`ui/PhoneUiRoutes.kt`)
  con una sola puerta, `wik/open` (`core/RemoteUiKeys.kt`), que abre
  `openWikilocInChrome`: Chrome Custom Tab con `es.wikiloc.com`. Sólo de
  teléfono; una línea de log por puerta («wikiloc: …», regla dura 5).
- El GPX entra por las puertas que ya existían: **«Importar GPX/KML»**
  (selector de ficheros) o la puerta de compartir (`ShareImportActivity`)
  cuando el fichero se comparta a KoveNav. Siempre vía `RouteOps`.

## Reglas para el futuro

- No añadir webviews ni clientes HTTP programáticos a wikiloc.com: el sitio
  no lo soporta (veredicto de arriba).
- No añadir `MANAGE_EXTERNAL_STORAGE` para leer Descargas sin consentimiento
  explícito del rider; si algún día se quiere automatizar, es una puerta
  SAF («elegir la carpeta de descargas») con su aviso, no un watcher.
- Las rutas de Wikiloc son contenido de sus usuarios: uso personal y
  atribución; **no** usarlas como cartografía (eso es T4.1).