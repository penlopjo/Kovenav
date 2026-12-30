# Mapas sin cobertura para el panel pintado — informe de decisión (Todo T4.1)

**Estado**: **feature en implementación** (actualizado 2026-12-23). El checklist original era un
informe de decisión (Mapsforge vs MapLibre, solo para el panel pintado, solo opciones gratuitas);
el rider cambió el alcance (ver los bloques «Actualización» de abajo). Ya programado: P1 catálogo, P2
biblioteca pura, P3a store, P3b descargador, P4a sección «Mapas offline» y P4b conmutador
Google/OSM con aviso contextual. **P5** se pintó en las dos superficies el 2026-12-23 (la TFT
headless y la carta del móvil) y **P6** (atribución ODbL en «Atribuciones» de Ajustes y abajo de
la carta OSM del móvil; la TFT no pinta atribución, opción que la decisión del rider deja
abierta). Queda el `[hardware]` de P5 (la pantalla física). Las mediciones de este informe se hicieron el 2026-12-23 (GitHub API, Maven
Central, Geofabrik) y van marcadas como «medido»; lo que no se pudo medir se marca como estimación.

> **Actualización 2026-12-23 (decisión del rider)**: el alcance cambia. No son «mapas offline»
> para el panel pintado sino **cartografía de apoyo que el usuario elige**, en **las dos**
> superficies. La evaluación Mapsforge/MapLibre de abajo queda como referencia de formatos;
> el diseño vigente es el de la sección siguiente.

> **Actualización 2026-12-23 (spike Valladolid, medido)**: se midieron las fuentes y los tamaños
> reales. **El diseño se refina**: el vector **pre-generado** de BBBike (descarga directa, Mapsforge
> ~109 MB por comunidad) pasa al centro; el **raster queda sin fuente gratis**; la «conversión
> in-app» deja de hacer falta. Ver «Resultados del spike» al final.

> **Actualización 2026-12-23 (implementación, P1–P4b)**: catálogo en `core/OfflineZones.kt` (18
> zonas medidas, **sin Canarias**), biblioteca pura `OfflineMapLibrary`, store `OfflineMapsStore`
> (el disco manda), descargador `OfflineMapDownloader` + FGS `dataSync`, sección «Mapas offline»
> en Ajustes (descargar/borrar por zona) y conmutador Google/OSM (`MapSource` + `MapSourceStore`,
> con aviso si OSM no tiene zona descargada). **P5b pintado en la TFT (2026-12-23)**: `mirror/
> TftOsmMap.kt` pinta el `.map` headless en el cuadro del pintado, verificado en el banco a z15 del
> rider (`docs/tft-feed.md`, `tmp/device/2026-12-23-p5b-osm/`). **P5a pintado en el móvil
> (2026-12-23)**: `ui/PhoneMapOsm.kt` aloja el `MapView` de Mapsforge en el hueco `map` de la
> carta del móvil cuando el conmutador dice OSM; sigue `KoveState.position` (el punto pegado a la
> carretera) en norte arriba y z15, y sin zona descargada muestra la palabra suave y loga una línea
> (`docs/map-ui.md`). La línea de puerta se verificó en el banco (`mapa: carta OSM del móvil:
> castilla-y-leon`); la confirmación visual no se pudo hacer en el teléfono MIUI (el keyguard no
> se levanta desde el banco) y llegó por el **emulador** (`Medium_Phone_API_36.0`, 2026-12-23):
> carta OSM con tema OSMARENDER, línea de ruta P5c, raíl por `PhoneOsmControls` y atribución al pie
> (`tmp/device/2026-12-23-emulator/notes.txt`). **Decisiones del mismo día (3a, 4b)**: el raíl del móvil paga por
> `PhoneOsmControls` mientras la carta OSM está en pantalla, y la ruta planificada se pinta sobre la
> carta con `ui/PhoneOsmRouteLayer.kt` (P5c) — **decisión del rider 2026-12-28**: la línea del móvil
> sigue a la de Google, un solo trazo continuo de `GoogleBlue` sin caja negra y con **capas redondas**
> en cada segmento para que las juntas no muestren cortes (el `drawPath` de una sola pasada no vale:
> `AndroidPath` es package-private); la TFT mantiene su amarillo sobre caja negra, otra superficie y
> otro contrato de legibilidad. Ese mismo día la carta encuadra la ruta fuera de guía
> (`MapCentre.osmFitZoom`, desde los píxeles medidos con `onGloballyPositioned`) y la centra en el
> centro del área **visible** (`MapCentre.osmCentreShiftDeg` con las tres bandas medidas: campo
> 2026-12-28, la ruta encuadrada quedaba centrada bajo el raíl de la izquierda). Queda `[hardware]`
> (la pantalla física de la TFT).

## Planteamiento del rider (2026-12-23): la cartografía se elige, no se impone

El motor **no cambia** (Google `DRIVING`/ONROAD + Valhalla/OSM OFFROAD, y el camino pintado se
sigue dibujando encima). Lo que cambia es la **cartografía de fondo**, y la regla es del rider:
**no poner límites, sino dar opciones** — el usuario decide qué cartografía usar.

**Las opciones que el usuario elige** (selector en Ajustes y/o conmutador rápido en el mapa):

1. **Google** (online) — el defecto actual: Nav SDK en el móvil, teselas Google en la TFT.
   Requiere cobertura (Google no ofrece offline para el SDK y sus teselas no se descargan en
   bloque). Es la opción «siempre hay red y quiero el aspecto de siempre».
2. **OSM raster** — teselas pre-descargadas de un extracto Geofabrik (España z3–z14 ≈ **1 GB**,
   orden de magnitud; se mide en el spike). Funciona **sin cobertura**. En la TFT **reutiliza el
   mosaico existente** (`TftMapSource`), sin vía de pintado nueva.
3. **OSM vectorial** (Mapsforge `.map`) — más pequeño (cientos de MB) y permite **zoom fino**
   (z15–16+) sin la explosión de tamaño del raster. Funciona **sin cobertura**. En el móvil se
   incrusta un `MapView` ya hecho (`AndroidView`); en la TFT es una vía de pintado a Canvas nueva.

**Las dos superficies** (móvil y TFT) ofrecen las opciones OSM. En el móvil Google sigue siendo el
mapa del Nav SDK (a él no se le puede inyectar OSM), así que OSM en el móvil es una superficie/modo
alternativo al que el usuario cambia.

**Manual + aviso contextual**: el conmutador es **manual**; además, cuando la ruta entra en una zona
donde OSM es la mejor cartografía (tramos de tierra/senderos, o ruta OFFROAD de Valhalla), la app
**informa y pregunta** («Esta ruta va por caminos OSM, ¿activo la cartografía OSM?»). **Nunca
cambia sola**: la decisión última es del rider.

**Los datos**: los artefactos raster y vectorial se generan del **mismo** extracto Geofabrik de la
zona (en un PC; generarlos en el dispositivo es demasiado pesado) y se transfieren (puerta
«descarga la zona antes de salir»: gestionar qué zonas están descargadas, actualizar, borrar).
**Nada de scraping en runtime** (no se descarga en bloque de Google ni del servidor público de OSM).
**Atribución ODbL**: «© OpenStreetMap contributors» (esquina del panel o Ajustes).

**Sin cálculo offline** (queda fuera, igual que antes): la última ruta calculada sigue pintada;
sin red no se recalcula.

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

## Comparación de formatos (referencia)

| | Mapsforge (A) | MapLibre (B) |
| --- | --- | --- |
| Licencia | LGPL-3.0 (ok, sin copyleft de app) | BSD-2 (ok) |
| Encaje panel pintado (Surface/Canvas) | **directo** (render a Canvas) | vista GL, offscreen sin probar |
| Tamaño España (estimación) | cientos de MB (z3–16) | 1–4 GB (z0–14) |
| Aspecto | tema estilo OSM | estilo OSM (JSON) |
| Riesgo de integración | medio (vía nueva + tema) | **alto** (spike GL→Surface) |
| Actualización | manual, mensual | manual, mensual |

La tabla de arriba queda como **referencia de coste** de cada formato. La decisión del rider **no es
«Mapsforge vs MapLibre»**: MapLibre queda fuera (spike GL→Surface, sin ventaja para este uso), y
Mapsforge es **una de las opciones** (la vectorial), no la vía única. El usuario elige la fuente.

## Diseño (decidido por el rider, 2026-12-23): selector de cartografía

**No se impone un reparto por superficie; el usuario elige.** La app ofrece las tres fuentes
(Google online, OSM raster, OSM vectorial) y el rider escoge cuál se pinta, en el móvil y en la TFT.

**Qué construir** (tras aprobación):

1. **Selector de cartografía**: puerta en Ajustes («Mapa: Google / OSM raster / OSM vectorial») +
   conmutador rápido en el mapa. El estado vive en `core/` (una mesa, las dos superficies leen el
   mismo Flow — norma dura 3), y la puerta del rider escribe una línea de log (norma dura 5).
2. **Fallback OSM raster**: `TftMapSource` sirve teselas `z/x/y` locales cuando la fuente elegida es
   OSM raster (o cuando no hay cobertura y el usuario tiene el fallback). Reutiliza el mosaico.
3. **OSM vectorial (Mapsforge)**: superficie del móvil con `MapView`; en la TFT, vía de pintado a
   Canvas (ruta nueva, se mide en el spike).
4. **Puerta de zonas**: qué zonas OSM están descargadas (raster + vectorial), actualizar, borrar.
   Los ficheros se generan en un PC desde Geofabrik y se transfieren.
5. **Aviso contextual**: si la ruta es OFFROAD / caminos OSM, preguntar «¿activo la cartografía
   OSM?» (confirmación manual, nunca cambio automático).
6. **Atribución ODbL** en el panel y en Ajustes.

## La puerta de zonas: localizar y descargar al móvil (requisito del rider, 2026-12-23)

El rider pide un sistema para **localizar zonas y descargarlas al móvil** (provincia de prueba:
**Valladolid**). Diseño:

**Localizar la zona** (el usuario elige cómo — no poner límites):
- **Por provincia**: la app conoce los límites de cada provincia (Valladolid es una) y los
  convierte en una caja. Nota: esa lista **no** es de Geofabrik — ya se midió que Geofabrik no
  tiene extracto provincial.
- **Por caja en el mapa**: el usuario mueve/acercia y confirma un rectángulo («localizar» literal).
- **Alrededor de la ruta**: un toque descarga el área de la ruta planificada/actual.

**Zoom de la descarga (rider, 2026-12-23): lo escoge el usuario, y la app dice el tamaño antes de
descargar**:
- **El selector de zoom vive en la descarga raster** (teselas discretas z3, z4, …): presets o rango
  (p. ej. básico z3–z10 / normal z3–z12 / completo z3–z14 / máximo z3–z16). Antes de descargar, la
  app **estima el tamaño** del tramo elegido (nº de teselas × bytes/tesela medidos), para que el
  rider decida sabiendo cuántos GB será.
- **El `.map` de Mapsforge no tiene zoom**: es una base de datos compilada de la zona; el zoom es
  cosa del renderizador. Su perilla es un **filtro de dato** al generar (caminos menores, etc.), no
  un rango de zoom. Mapsforge queda como opción vectorial «todo o nada».

**Descargar al móvil — la bifurcación honesta**:
- **Fuente de datos (medido 2026-12-23)**: Geofabrik da **España entera** (`spain-latest.osm.pbf`,
  1,51 GB) pero **no tiene extracto provincial** — no existe `valladolid-latest.osm.pbf` (404 medido;
  solo hay país, instantáneas por fecha y shapefiles). Así que «la zona Valladolid» **no es un
  fichero de Geofabrik**: hace falta un **extracto por caja (bbox)**, que sí es libre y legal (ODbL)
  pero vive en otros servicios — la **API de OSM** (`api.openstreetmap.org/api/0.6/map?bbox=…`) o
  **BBBike** custom—, con límite de peticiones y extractos grandes lentos o rechazados. **El spike
  debe comprobar** que una caja del tamaño de Valladolid se descarga de fiable. Alternativa pesada
  pero fiable: descargar el España de Geofabrik (1,51 GB) y recortarlo a Valladolid.
- **El cuello es renderizar en el teléfono**:
  - **Vectorial (Mapsforge)**: posible **in-app** si el teléfono convierte el `.pbf` de la
    provincia a `.map` (memoria/tiempo). **El spike lo mide** — es la pregunta clave de
    «descargar al móvil». Si cabe, la descarga de zona es 100 % in-app.
  - **Raster**: no hay rasterizador en Android (tilemaker/mapnik son de escritorio) → el raster
    necesita generación en PC (ficheros pre-generados que el app descarga, o que el usuario transfiere).

**Consecuencia**: el spike de Valladolid responde si la vía vectorial es in-app. Si sí, el sistema de
zonas es: elegir zona → el app descarga el extracto → convierte a `.map` en el teléfono → lista. Si
no, la vectorial también pasa por PC, y el sistema de zonas sigue funcionando (elegir zona → el app
descarga un `.map` pre-generado alojado por el rider, o el usuario transfiere).

**Spike (siguiente paso, no empezado)**, sobre **Valladolid**:
1. **Fuente**: comprobar que una caja del tamaño de Valladolid se descarga de fiable (API OSM o
   BBBike); si no, el recorte del España de Geofabrik (1,51 GB).
2. **Tamaño real**: generar el raster z3–z14 **y** el `.map` de Mapsforge y medir los dos artefactos.
3. **In-app**: medir si el teléfono convierte el `.pbf` a `.map` (memoria/tiempo) — la pregunta clave
   de «descargar al móvil».
4. **Pintado**: probar el mosaico raster en el banco TFT (`tools/tft-bank.ps1`, sin moto) y el
   `MapView` vectorial en el móvil.

El spike calibra tamaños, confirma la fuente y las dos vías OSM antes de comprometer la app.

## Resultados del spike (medido 2026-12-23, Valladolid)

El spike (pasos 1–3) midió las fuentes reales y los tamaños. **Lo medido manda sobre lo planeado**:
el diseño se refina así.

### Fuentes de datos OSM para una zona (medido)

| Fuente | ¿Sirve? | Medición |
| --- | --- | --- |
| API OSM `map?bbox=` | **no** | bbox máx 0.25 + 50.000 nodos; la provincia da 400 y una caja 0.1°x0.1° ya pasa de nodos |
| Geofabrik | parcial | sin extracto provincial (404); solo España 1,51 GB |
| BBBike Extract (gratis) | no in-app | cualquier área + Mapsforge/MBTiles/PMTiles/PBF, pero **sin API** («do not script/automate»), entrega por **email** |
| BBBike Extract Pro | de pago | API + automatización; fuera (solo gratuitas) |
| **BBBike pre-generados** | **sí, descarga directa** | `data.bbbike.org/osm/region/`: España + **17 comunidades**; Mapsforge/MBTiles/PMTiles/PBF/GeoPackage/Garmin; **ficheros estáticos** (no son el servicio interactivo) |

### Tamaños reales (comunidad de Castilla y León, ~94.000 km², incluye Valladolid)

Mapsforge `.map` **109 MB** · PBF 188 MB · PMTiles 161 MB · MBTiles 162 MB. (HEAD medido.)
URL de descarga directa: `https://data.bbbike.org/osm/mapsforge/region/europe/spain/castilla-y-leon/castilla-y-leon.osm.mapsforge-osm.zip`.

**Artefacto validado (descargado 2026-12-23)**: el zip pesa 109 MB y trae `castilla-y-leon.map` de
**139 MB** sin comprimir (+ checksum, README, logfile) → en el móvil ocupan ~**248 MB** (zip +
extraído). Es un paquete Mapsforge **válido**, estilo **osm**, generado 2026-12-16. **Atribución
obligada**: «© OpenStreetMap contributors» + crédito a BBBike y mapsforge. BBBike se sostiene por
**donaciones** (pide 20 €/día para servidores) → el app debe ser justo: descargar una vez por
petición del rider, no abusar del servidor.

### Lo que esto cambia (lo medido manda)

1. **No hay que renderizar en el teléfono**: BBBike **pre-genera** el `.map`. La «conversión in-app»
   (paso 3) queda obsoleta para regiones predefinidas — el app solo **descarga**.
2. **El eje pasa al vector Mapsforge, no al raster**: BBBike da **vector**, **no raster**. La opción
   «OSM raster z3–z14 con zoom a elección» **no tiene fuente pre-generada gratis** (el raster exigía
   tilemaker/mapnik en PC). El raster queda fuera, o como generación manual en PC.
3. **El `.map` es todo-zoom a tamaño fijo** (por área, no por teselas): **no hace falta** el selector
   de zoom — tienes todos los zooms por 109 MB. El selector de zoom era un ahorro del raster; con
   vector no aplica. La perilla del `.map` es un filtro de dato al generarse, no un rango de zoom.
4. **Mapsforge encaja en las dos superficies** pinta a Canvas (móvil: `MapView`/`AndroidView`; TFT:
   el `MirrorService` ya pinta a Canvas). 109 MB por comunidad es asumible.
5. **Granularidad de zona gratis+in-app = comunidad autónoma** (17 + España). **No hay nivel
   provincia** pre-generado: Valladolid viene cubierta por **Castilla y León** (109 MB). Provincia
   suelta o caja a medida: gratis = BBBike interactivo (email + transferencia manual), o Pro (pago).

### Diseño revisado (DECIDIDO por el rider, 2026-12-23: opción A — comunidad autónoma in-app)

- **Formato offline: Mapsforge `.map` (vector)**, descarga directa de los pre-generados de BBBike
  (España + comunidades), render a Canvas en las dos superficies.
- **Zonas**: el usuario elige una **comunidad autónoma** y el app la descarga (atribución ODbL).
  Valladolid → Castilla y León. **Medido 2026-12-23**: las zonas pre-generadas son **18**
  (16 comunidades + Ceuta + Melilla), **sin Canarias** (BBBike no la pre-genera); el tamaño va de
  ~0 MB (Ceuta/Melilla) a 149 MB (Cataluña), y cada zip trae su `.md5`.
- **Google** sigue siendo el mapa online por defecto; el selector elige Google / OSM (Mapsforge).
- **Provincia/caja a medida**: el rider eligió **(A) comunidad autónoma in-app**; la provincia a
  medida queda para más adelante (BBBike web manual, o Extract Pro de pago).
- **Raster**: fuera (sin fuente gratis), o generación manual en PC si el rider lo insiste.

### Catálogo de zonas (medido 2026-12-23, `core/OfflineZones.kt`)

El catálogo puro guarda **slug + nombre** de cada zona; los tamaños **no** van en el código
(caducan con la regeneración semanal de BBBike): al descargar se piden con HEAD (`Content-Length`)
para el aviso de espacio y se verifica la integridad con el `.md5` que acompaña a cada zip.

| slug | zona | zip (referencia 2026-12-23) |
| --- | --- | --- |
| andalucia | Andalucía | 119 MB |
| aragon | Aragón | 63 MB |
| asturias | Asturias | 19 MB |
| cantabria | Cantabria | 18 MB |
| castilla-la-mancha | Castilla-La Mancha | 65 MB |
| castilla-y-leon | Castilla y León | 109 MB |
| cataluna | Cataluña | 149 MB |
| ceuta | Ceuta | ~0 MB |
| extremadura | Extremadura | 24 MB |
| galicia | Galicia | 58 MB |
| islas-baleares | Illes Balears | 26 MB |
| la-rioja | La Rioja | 9 MB |
| madrid | Comunidad de Madrid | 44 MB |
| melilla | Melilla | ~0 MB |
| murcia | Región de Murcia | 21 MB |
| navarra | Navarra | 22 MB |
| pais-vasco | País Vasco | 39 MB |
| valencia | Comunidad Valenciana | 78 MB |

**Canarias no está** (0 coincidencias en el índice de España): BBBike no la pre-genera, así que el
catálogo no la incluye y no se le inventa un slug. Las 18 URLs `.zip` devuelven HTTP 200.

### Pendiente

- ~~**Pintado (paso 4)**~~ **validado en las dos superficies (2026-12-23)**: el `.map` de Mapsforge
  (Castilla y León, OSMARENDER) se pintó en el `MapView` del móvil (screenshot 1,2 MB, confirmado por
  el rider) y en un **lienzo software 600×1024** que simula la TFT (`SpikeTftCanvasActivity`: PNG de
  708 KB, media RGB (210,215,204), 1–4 % de píxeles negros): calles, zonas verdes, agua y **etiquetas
  legibles**, sin problema de densidad aun a 450 dpi del móvil. El riesgo técnico del pintado a Canvas
  (`AndroidGraphicFactory.createGraphicContext`) está resuelto. **El spike desechable se borró**
  (`SpikeMapViewActivity`, `SpikeTftCanvasActivity` + sus bloques del manifest); el cableado (MapFile +
  TileRendererLayer + InMemoryTileCache + OSMARENDER) se reimplementa en la feature.
- ~~Términos de uso de BBBike~~ **confirmado (2026-12-23)**: los pre-generados son ficheros
  estáticos descargables (README: solo atribución; la regla de «no automatizar» es del servicio
  interactivo, no de estos). El app descarga con atribución y siendo justo (BBBike vive de donaciones).
- **La feature (T4.1 en sí)**: descarga directa de `data.bbbike.org/osm/mapsforge/region/…` por
  comunidad, estado de zona descargada en `core/`, selector Google/OSM (Mapsforge) en las dos
  superficies, atribución ODbL/OSM + BBBike + mapsforge, y aviso de espacio libre (~109 MB por zona).
- Provincia a medida: **aplazada** (el rider eligió comunidad autónoma).
- **P7 (2026-12-28)**: la oferta contextual OFFROAD→OSM del punto 5 del diseño está hecha
  (`MapSource.offerVisible` + `ui/PhoneMapOsmOffer.kt` + la fila en la carta de ruta); sólo se pinta
  en el móvil y sus puertas loguean en el área `mapa`. Pendiente **[hardware]**: verla con una ruta
  OFFROAD real.
## 2026-12-30: la puerta del motor se va de Ajustes

El conmutador de cartografía que vivía en Ajustes → Mapas offline ha desaparecido: la
tarjeta de vistas del mapa es ahora la puerta única (`MapViews.viewsOf`, ver
`docs/map-ui.md`). La descarga y el borrado de zonas se quedan en Ajustes, y el aviso
«OSM sin zona descargada» también.

## Ortofoto PNOA como vista del motor OSM (lote 2, 2026-12-30)

El rider eligió **IGN PNOA** como fuente de ortofoto. No es un motor nuevo: es una **vista** más
(`MapViewKind.ORTO`) dentro del motor OSM, así que router, POI y guía siguen siendo los del motor
elegido (`core/MapViews.kt`: con motor OSM la tarjeta de vistas ofrece «Carta OSM» y «Ortofoto»).

- **Fuente**: **WMTS** de `www.ign.es/wmts/pnoa-ma`, capa `OI.OrthoimageCoverage`, rejilla
  `GoogleMapsCompatible` (la slippy de siempre, 256 px), JPEG. La URL de cada tesela la
  construye `core/OrtoSource.kt` (puro, con test JVM): `tileUrl` y `tilePath` (la ruta y query
  para el socket a mano de la TFT).
  **Medido el 2026-12-30**: el WMS clásico (`/wms/pnoa-ma`, capa `ORTOFOTO`) **ya no existe**
  (404 con user-agent de navegador) y el WAF del IGN da 403 a las peticiones sin UA de
  navegador; el `GetTile` WMTS contestó 200 con JPEG (14 KB en la tesela 14/7975/6100). El
  primer intento de campo (lienzo gris) pidió el WMS muerto: ése fue el fallo.
- **Licencia**: PNOA es **CC-BY del IGN**; la atribución viaja con la foto: el móvil pinta el pie
  «Ortofoto: IGN PNOA · CC-BY» y la TFT la lleva en la etiqueta de cuadro («· Ortofoto PNOA
  (IGN, CC-BY)»).
- **Superficies**: las dos leen `OsmViewStore.view` (mesa compartida, norma dura 3).
  - Móvil: `ui/PhoneOsmOrto.kt` (`PhoneOsmOrtoMap`) pinta teselas con la cola y la caché de
    `TftMapSource` (capa `orto`, centinela `MapLayers.ORTO_MAP_TYPE`), tiene cámara propia como
    `CameraMirror.PhoneMirror` (pan con el dedo, zoom con los botones de cámara, espejo cada
    100 ms), así que los botones y la TFT pintan el mismo mundo que en la carta.
  - TFT: `TftFrameSource` enruta la capa del cuadro (`frameMapType`) y **no abre Mapsforge** con
    la vista en ortofoto; el fetch WMS usa el mismo socket ligado a los datos del teléfono
    (`ensure(host)`), porque el hotspot sin pasarela no resuelve nombres.
- **Caché**: la misma cola y caché de teselas de siempre (clave `z_x_y_orto` vía
  `OrtoSource.tileKey`), así que bajar la misma zona dos veces no duplica bytes.
- **Degradación (receta D)**: si el WMS no contesta, las teselas que faltan simplemente no se
  pintan y el fondo queda vacío; el fallo lo cuenta la línea de log del fetch, no una pantalla de
  error. Sin red, la ortofoto no pinta: la carta OSM y Google siguen pintando.
- **Pendiente [campo]**: prueba en móvil real (paneo, zoom, espejo a la TFT) y con la moto (la
  TFT física pinta la foto y la etiqueta de cuadro).
