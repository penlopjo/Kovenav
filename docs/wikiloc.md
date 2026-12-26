# Wikiloc — veredicto: NO integrado (2026-12-26)

La sección «Buscar en Wikiloc» existó un día y se quitó el mismo día por
decisión del rider. Este fichero queda como veredicto para **no reintroducir
la puerta sin un cambio de sitio**.

## Lo que se probó (spike + móvil del rider, 2026-12-26)

Evidencia: `tmp/wikiloc/2026-12-26-spike/notes.txt`,
`tmp/device/2026-12-24-emulador/wikiloc-*.png` y `wikiloc-chrome-*.png`.

- **GitHub oficial** (`github.com/wikiloc`, chequeado 2026-12-26): 6 repos,
  ninguno es API/SDK de datos — GitHub Actions de CI Android/emulador, el
  SDK de GrowthBook (flags) y `twkb.js` (decodificador del formato TWKB que
  usan por dentro). No hay puerta programática oficial.
- **Endpoint JSON interno** (`es.wikiloc.com/wikiloc/find.do`) existe, pero
  Cloudflare desafía a todo cliente programático (403 con curl/python); el
  navegador pasa. No se puede integrar la búsqueda con OkHttp.
- **Webview**: carga el sitio, pero Wikiloc no lo soporta: Google rechaza el
  sign-in embebido (la cuenta del rider es «solo Google»), el overlay de
  búsqueda **no acepta texto** (verificado con foco y texto inyectado) y la
  descarga se cede fuera («Continúa desde la app / Continúa con Chrome»).
- **Chrome de verdad** (logueado, Jose Carlos Peñas): página de ruta → hoja de
  cesión → pestaña «Archivo» → formato GPX → botón «Descarga»: **no-op**. Ni
  descarga, ni fichero en Descargas, ni nada en logcat. Wikiloc solo entrega el
  GPX por su propia app o por fichero; el navegador no es una vía viva.

## Lo que hay hoy

Ninguna puerta Wikiloc en la app. El GPX entra por las puertas que ya
existían: **«Importar GPX/KML»** (selector de ficheros) y la puerta de
compartir (`ShareImportActivity`, que también recibe el GPX exportado desde la
app de Wikiloc). Siempre vía `RouteOps`, con su confirmación Añadir/Sustituir.

## Reglas para el futuro

- No añadir webviews ni clientes HTTP programáticos a wikiloc.com: el sitio no
  lo soporta (veredicto de arriba).
- No añadir `MANAGE_EXTERNAL_STORAGE` para leer Descargas; si algún día se
  quiere automatizar, es una puerta SAF explícita con aviso del rider, no un
  watcher.
- Las rutas de Wikiloc son contenido de sus usuarios: uso personal y
  atribución; **no** usarlas como cartografía (eso es T4.1).