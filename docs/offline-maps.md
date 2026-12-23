# Mapas sin cobertura para el panel pintado — informe de decisión (Todo T4.1)

**Estado**: informe para decisión del rider (2026-12-23). **No hay código escrito**: T4.1 está
bloqueada por proceso («primero informe, luego código», fase 4 de `Todo.md`). Alcance literal del
checklist: evaluar **Mapsforge o MapLibre** con extractos OSM descargables, **solo para el panel
pintado** (la TFT), con tamaño, atribución y actualización; la guía sin red queda fuera; solo
opciones gratuitas. Las mediciones de este informe se hicieron el 2026-12-23 (GitHub API, Maven
Central, Geofabrik) y van marcadas como «medido»; lo que no se pudo medir se marca como estimación.

## Situación actual (código y docs)

- El panel pintado compone teselas **raster** `z/x/y` de `mt1.google.com` (`mirror/TftMapSource.kt`,
  `Tft2DTiles.kt`), con cache de disco en `mapcache/tiles` y 24 MB en memoria; zoom admitido
  **z3–z21** (`MapProject`: `coerceIn(3, 21)`); el camino pintado se dibuja encima
  (`mirror/MapRouteOverlay.kt`) a partir de la geometría de la ruta, que sí vive en el dispositivo.
- **Sin red hoy**: el panel enseña la cache de disco hasta que se acaba y luego se queda en blanco.
  **No hay modo offline.**
- Teselas de Google: la clave de Maps **no cubre** `mt1.google.com/vt` y la descarga en bloque está
  fuera de la superficie licenciada (`docs/tft-tiles.md`); el servidor público de teselas de OSM
  también prohíbe la descarga en bloque para apps. Ninguna de las dos vías sirve para offline.
- El mapa del teléfono es el Navigation SDK de Google: **no tiene modo offline** (Google no lo
  ofrece para el SDK). Y la guía sin red queda fuera de T4.1: el router (Valhalla público) pide red,
  así que **aun con mapas offline no se pueden calcular rutas nuevas**; lo que sí queda es la última
  ruta calculada, pintada encima del mapa offline.

## Opción A — Mapsforge (vector, ficheros `.map`)

- **Librería**: `org.mapsforge:mapsforge-map-android:0.25.0` en Maven Central (**medido**).
  Licencia **LGPL-3.0** (**medido**, GitHub API): se usa desde la app manteniendo el texto de la
  licencia y permitiendo sustituir la librería; **no hay copyleft sobre la app** (a diferencia de
  GPL). Permite el uso offline sin cuotas.
- **Datos**: ficheros `.map` binarios generados con las herramientas de mapsforge a partir de un
  extracto de Geofabrik (**medido**: España `spain-261222.osm.pbf` = **1,51 GB**, extracto diario)
  con un tema XML (el estilo de OsmAnd está disponible). También circulan `.map` hechos
  (ecosistema OsmAnd, que usa el mismo formato — fork de mapsforge), pero su redistribución es
  responsabilidad de quien los publique.
- **Tamaño**: **no medido** (habría que generar el `.map`); el PBF de España son 1,51 GB y el
  `.map` suele quedar por debajo. **Estimación para España z3–z16: cientos de MB** — el zoom
  superior domina el tamaño; medir generando antes de decidir (el spike lo mide).
- **Encaje con el panel pintado**: mapsforge pinta datos vectoriales **directamente a un `Canvas`**
  (`MapComposition`), que es el modelo de `MirrorService` (pinta a un canvas 600x1024 y lo encodea):
  no hace falta la mosaico de teselas. Coste: una vía de pintado nueva + un tema. **El aspecto es
  estilo OSM, no Google**: el rider quería «el mismo aspecto» que el teléfono (`docs/tft-tiles.md`);
  offline eso es imposible con cualquier opción gratuita — es el trade-off de producto nº 1.
- **Atribución (ODbL)**: «© OpenStreetMap contributors» en la app (texto pequeño en una esquina del
  panel o en Ajustes). Los `.map` generados son base de datos derivada: si se **redistribuyen**
  llevan licencia ODbL; si el rider los genera para uso personal no hay redistribución.
- **Actualización**: Geofabrik publica a diario; el flujo realista es **manual y periódico** (mensual:
  re-descargar el extracto, regenerar el `.map` en un PC y transferirlo). Generar en el dispositivo
  es demasiado pesado para la Kove/móvil.

## Opción B — MapLibre Native (teselas vectoriales, MBTiles)

- **Librería**: `org.maplibre.gl:android-sdk:11.11.0` en Maven Central (**medido**). Licencia
  **BSD-2-Clause** (**medido**, GitHub API): permisiva, basta mantener el aviso. Uso offline sin
  cuotas.
- **Datos**: MBTiles generados del mismo extracto con **planetiler** o **tilemaker** (esquema
  OpenMapTiles), o MBTiles hechos (licencias variables, verificar cada uno).
- **Tamaño**: las teselas vectoriales densan más que el PBF en zooms altos. **Estimación (orden de
  magnitud, no medido)**: España z0–z14 ≈ **1–4 GB**; z0–z12 ≈ cientos de MB. Medir antes de
  decidir.
- **Encaje con el panel pintado**: MapLibre pinta a una **vista GL** (`MapLibreMap`), no a un
  `Canvas`/`Surface` como el panel pintado; el render offscreen a bitmap existe en maplibre-native
  pero **no está probado en esta vía de pintado** → haría falta un **spike antes de comprometerse**.
  Es el riesgo de integración más alto de las dos opciones.
- **Atribución**: la misma ODbL, más la licencia del estilo (el estilo OpenMapTiles: verificar su
  licencia antes de usarlo tal cual).
- **Actualización**: igual que A (manual y periódica).

## Opción C — descartada: cache de teselas de un proveedor licenciado

`docs/tft-tiles.md` ya señala la puerta (OSM/MapTiler/Mapbox/HERE/ESRI haría legal una cache), pero
todas exigen plan **de pago o ToS restringidos**, y T4.1 pide **solo opciones gratuitas**. El
servidor estándar de teselas de OSM prohíbe la descarga en bloque para apps. **Descartada**: no hay
proveedor gratuito que permita cache offline en bloque.

## Comparación y recomendación

| | Mapsforge (A) | MapLibre (B) |
| --- | --- | --- |
| Licencia | LGPL-3.0 (ok, sin copyleft de app) | BSD-2 (ok) |
| Encaje panel pintado (Surface/Canvas) | **directo** (render a Canvas) | vista GL, offscreen sin probar |
| Tamaño España (estimación) | cientos de MB (z3–16) | 1–4 GB (z0–14) |
| Aspecto | tema estilo OSM | estilo OSM (JSON) |
| Riesgo de integración | medio (vía nueva + tema) | **alto** (spike GL→Surface) |
| Actualización | manual, mensual | manual, mensual |

**Recomendación: Mapsforge (A)** — encaja con el modelo de pintado existente (Canvas, sin mosaico de
teselas), pesa menos y la librería es madura en Android (OsmAnd usa el formato `.map`). MapLibre solo
gana si en el futuro se quisiera la misma vía de teselas vectoriales en otra superficie (p. ej. un
mapa web en el móvil), y eso exigiría spike previo.

**Puntos de decisión del rider** (sin ellos no se programa):

1. ¿Acepta perder el **aspecto de Google** offline (tema estilo OSM en la TFT)?
2. ¿Acepta **actualización manual mensual** (re-descargar y transferir los mapas)?
3. ¿Acepta que **no haya cálculo offline** (la última ruta sigue pintada; sin red no se recalcula)?
4. ¿Rango de zoom a generar? Recomendado **z3–z16** (z17+ multiplica el tamaño 3–5x con poca mejora
   visible en un TFT 600x1024).

**Si se aprueba (siguiente paso, no empezado)**: spike de generación de `.map` para una zona pequeña
(una provincia) + prueba de pintado en el banco TFT (`tools/tft-bank.ps1`, sin moto); medir el tamaño
real; después puerta en Ajustes («mapas offline»: el app lee un directorio de `.map` transferido
desde el PC) + conmutador offline en `TftMapSource` que pinta desde el `.map` en vez de pedir teselas.