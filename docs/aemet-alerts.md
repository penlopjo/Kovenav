# Avisos AEMET en ruta (Todo Fase D, D2)

Los avisos oficiales de AEMET que **pisan la ruta del rider**, en la carta del móvil y con voz:
el primer «módulo por país» (DMD2 los trae como *PT Avisos* en Portugal, *Catalunya Pla Alfa*,
*France Vigilance*; España es el primero de KoveNav). La fuente es el **GeoJSON público de
AEMET, sin clave**: la página `https://www.aemet.es/es/eltiempo/prediccion/avisos` enlaza un
`.tar.gz` cuyo nombre lleva la marca de tiempo de la emisión, con un fichero GeoJSON por
fenómeno y ventana horaria (`av_hh_<emision>_<can|penbal>_<ventana>_<lote>.geojson`). Cada
feature lleva el polígono de la zona y sus propiedades con sufijo de fenómeno
(`Sev_COCO`, `Onset_VIENTO`, …). Evidencia de la fuente: `tmp/sweeps/2026-12-28-aemet/`.

La atribución viaja con los datos: la línea de la carta es el **resumen propio de AEMET**
(`Resum_*`, «Aviso de costeros de nivel amarillo. Costa - Ampurdán»), y el interruptor de
Ajustes dice «los datos los marca AEMET (aemet.es)». Uso personal no comercial, como el resto
de fuentes del rider.

## Dónde vive cada regla

- **`core/AemetAlerts.kt` (puro, testeable)**: el FeatureCollection → `Aviso` (uno por
  fenómeno; sin geometría o sin onset no hay aviso que pintar; texto malformed → lista vacía).
  El nivel se juzga por la **palabra** (`Amarillo`/`Naranja`/`Rojo` → 1/2/3), porque el
  `Nivel_*` de AEMET es un código interno (un amarillo llega como 3). Las ventanas:
  `active` (solapa `[ahora, ahora + 24 h]`), `dedupe` (el mismo aviso repite en los ficheros
  horarios consecutivos: una vez por `code`), `alertsForRoute` + `pointInPolys` (ray casting
  con huecos: el aviso pisa la ruta si sus polígonos caen sus puntos), `worstFirst` (rojo
  primero, luego el que antes empieza) y `lineFor` (el resumen de AEMET si existe, más
  «· hasta HH:mm»). Las pruebas viven en `AemetAlertsTest` (10, con un aviso real de Girona).
- **`core/TarGz.kt` (puro)**: el lector del `.tar.gz` — gunzip de calle y TAR a mano (Java no
  trae lector de TAR): cabeceras de 512 bytes, tamaño en octal, typeflag, prefijo ustar,
  cuerpos rellenados a 512 y marca de fin; sólo ficheros regulares. `TarGzTest` (5).
- **`core/AemetAlertClient.kt`**: el fetch. La página es el único índice (`discoverUrl`, puro,
  `AemetAlertClientTest`): descargar → descomprimir → parsear cada `.geojson` → deduplicar.
  Receta D (la de `WeatherClient`): timeouts 8 s / 20 s, UA de la app, caché **en memoria de
  1 h** (los avisos no cambian cada 30 min como la previsión), **sin bucle de reintentos** y
  `runCatching` → lista vacía con línea de log `avisos:`.
- **`core/AemetAlertWatcher.kt` (Android)**: el cuándo y el estado. **Solo** (a diferencia del
  tiempo, el rider no va a mirar si hay temporal): muestrea el interruptor, la ruta y la carta
  —no el latido de la GPS—, y con interruptor encendido y ruta pide los avisos, los queda por
  los que pisan la carretera (muestreo cada **15 km** más el final, o todos si la carretera es
  corta; una zona de aviso mide decenas de kilómetros) y publica `alerts` (`StateFlow`):
  **una sola mesa que pintan las dos superficies** (norma dura 3). La voz sigue el patrón de
  episodios de `RideAlerter`/`TrackWatcher`: **una vez por código** mientras esté activo
  (`aemet:<code>`), con buecer aunque la voz esté apagada (regla de T0.5) y **una línea de log
  por aviso** (norma dura 5, área `avisos`). Cambiar de carretera vacía los episodios; un aviso
  que deja de estar activo vuelve al pool (una renovación futura vuelve a avisar).

## La carta del móvil y el interruptor

- **Carta** (`ui/PhoneRouteCard.kt`): línea de aviso en `warn` bajo la del tiempo (T1.4), sólo
  con avisos activos que pisan la ruta. La línea la escribe `AemetAlerts.cardLine` (core),
  **la misma mesa que pinta la TFT** (norma dura 3): el peor aviso y, si hay más, «· y N más».
  Sólo lectura (sin clave de anillo, norma dura 2).
- **Interruptor** «Avisos AEMET» en Ajustes → «Avisos en ruta» (`toggleAemetAlertsDoor`,
  `KEY_AEMET_ALERTS`), **apagado por defecto** como el resto de avisos (T2.6, D1); una línea de
  log por cambio. Sólo móvil: el panel nunca pinta Ajustes.
- **Arranque**: `AemetAlertWatcher.start()` en `KoveNavApplication`, junto a `CurveWatcher` y
  `TrackWatcher`; el valor se restaura de `prefs` como el resto.
- **TFT** (`TftPanelOverlay`/`Render`/`Sig`/`Wire`/`Tree`): sección propia `avisos`
  (`PanelLayers.AEMET`, en el orden tras `tiempo`), carta con borde `p.warn` en el `radarStack`
  junto al aviso del tiempo, y firma como texto pintado (`aemetWarning` =
  `AemetAlerts.cardLine`): un aviso nuevo repinta sólo esa sección y el latido de la GPS no la
  toca (`PanelLayersTest`, 19). Sólo lectura: sin clave de anillo (norma dura 2).

## Pendiente

- **TFT**: la línea del panel (`PanelLayers.AEMET`, junto al aviso del tiempo) está **programada y
  testeada** (`PanelLayersTest` 19), pero el pintado en la Kove **requiere prueba en la moto**
  (`[hardware]`, como la línea del tiempo): el rider la verá en la carretera.
- **`[campo]`**: el muestreo de 15 km, la caché de 1 h y la ventana de 24 h se ajustan en ruta;
  la voz y el buecer, con el intercomunicador del rider.
- **Otros países**: el diseño (sufijo de fenómeno por país, polígonos propios) deja la puerta
  abierta; Portugal (IPMA/IPMA), Francia (Vigilance) y Cataluña (Pla Alfa) son los siguientes
  módulos candidatos de DMD2. No programar sin aprobación del rider.