# Wikiloc (T4.3) — el puente de la webview

## Qué es y por qué webview

El rider quería buscar rutas de Wikiloc y bajar sus GPX desde la app. El spike
(`tmp/wikiloc/2026-12-26-spike/notes.txt`, 2026-12-26) encontró:

- un endpoint JSON interno (`es.wikiloc.com/wikiloc/find.do`) que devuelve
  `spas[]` (nombre, URL, km, desnivel, autor, puntuación), **pero** Cloudflare
  desafía a todo cliente programático desde el PC (curl y python, 403) y el
  navegador sí pasa;
- la API oficial con clave detrás del mismo desafío; parte de los GPX exigen
  login;
- por eso la vía elegida por el rider es **B**: una webview dentro de la app,
  que es un navegador de verdad y pasa el desafío. El rider busca y descarga
  como en el sitio; la app sólo captura la descarga.

## Las puertas

- Sección **«Buscar en Wikiloc»** en «Rutas y tracks» (`ui/PhoneUiRoutes.kt`),
  botón `Abrir Wikiloc` con la clave **`wik/open`** (`core/RemoteUiKeys.kt`),
  sólo de teléfono: el menú no se espeja y dentro de la webview el rider opera
  a mano (el sitio es táctil).
- La pantalla `PhoneUiWikilocScreen` (`ui/PhoneUiWikiloc.kt`) pinta la webview
  con `es.wikiloc.com`; su flecha de volver es la `MAIN_BACK` de siempre (a
  Main), como el resto de subpantallas.
- El GPX que baja **no inventa puerta**: el `DownloadListener` lo baja con las
  cookies de la sesión de la webview, lo escribe en la caché `wikiloc/`
  (`file_paths.xml` tiene su `cache-path`) y lo entrega a `ShareImportActivity`
  — la confirmación Añadir/Sustituir/Cancelar que ya existía y la única que
  escribe en `RouteOps`.
- Regla dura 5: las puertas de esta pantalla escriben su línea en el log
  (`wikiloc: se abre la búsqueda…`, `wikiloc: GPX descargado: …`, y la línea de
  «la descarga no pudo hacerse» si falla).

## Límites conocidos (no son bugs que arreglar sin medir)

- Cloudflare: la webview pasa; cualquier cliente HTTP nuevo dentro de la app no.
  No añadir peticiones programáticas a wikiloc.com.
- Login: la cuenta del rider es «login con Google»; Google puede rechazar el
  sign-in embebido en una webview. La sesión sí persiste: la webview tiene
  cookies y localStorage activados (`databaseEnabled` + `setAcceptCookie`) y
  viven en los datos de la app, así que un login hecho una vez sobrevive a los
  reinicios. Si Google rechaza el embebido, el repuesto es poner contraseña en
  la cuenta de Wikiloc y entrar por el formulario (la sesión se guarda igual),
  o las rutas públicas / la puerta de compartir del navegador.
- Emulador: el diálogo «Try out your stylus» secuestra el teclado y los taps
  inyectados no calan en el overlay de búsqueda; con el dedo real no ocurre.
- Licencias: las rutas de Wikiloc son contenido de sus usuarios; uso personal y
  atribución al autor. **No** usar Wikiloc como cartografía (eso es T4.1).

## Pendiente

- P2: el GPX descargado a la biblioteca (nombre + favoritos) para usarlo sin
  cobertura (encaja con T4.1), y atribución al autor en la fila del resultado.