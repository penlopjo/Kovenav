# KoveNav: funcionalidades nuevas y guía de implementación

Documento para el agente que escribe el código. Redactado el 2026-12-22 a partir del código actual
y de una comparativa con KoveMirror, RabiDash, DMD2, calimoto, Kurviger, OffRaid y Liberty Rider.

Regla del rider: **no duplicar** funciones, sí **mejorar** lo que hay. Todo se integra en la app
actual (`es.penlopjo.kovenav`); no se crea otra app ni otro proyecto.

Las rutas de fichero son relativas a `app/src/main/java/es/penlopjo/kovenav/`. Los números de línea
son aproximados: **verifica siempre en el código antes de editar**. Si algo no coincide, manda el código.

---

## 0. Cómo trabajar

### 0.1 Antes de cada tarea
1. Lee `AGENTS.md` (normas duras) y el doc del área según su índice.
2. Una tarea cada vez, en el orden de las fases. Respeta las dependencias (`Depende de`).
3. Respeta las decisiones del rider (sección 6). Alcance: **todas las fases, en orden**.

### 0.2 Normas que más se rompen
- Las reglas de estado viven en `core/`, nunca en un layout de Compose.
- Máximo **600 líneas por fichero**. Al límite hoy: `MirrorService` y `AndroidAutoStandaloneLink` (582),
  `PhoneMapScreen` (574), `TftPanelRing` (571), `TftWindow` (569), `PresentationEncoder` (568),
  `KoveState` (552), `TftPanelOverlay` (546), `BleClient` (545), `RemoteUiFocus` (543),
  `RemoteControlManager` (518), `NavCoordinator` (516). Pon lo nuevo en ficheros nuevos.
- Formas, tamaños y letras salen de `ui/theme/KoveDesign.kt`; colores de `ui/theme/Color.kt`.
- Un control del mapa = **una clave** en `core/RemoteUiKeys.kt`, pintada en móvil y TFT.
  Una superficie de solo lectura **no registra clave**. Los menús `ui/PhoneUi*.kt` son solo móvil.
- Toda escritura de la ruta pasa por `core/RouteOps.kt`.
- Cada puerta del rider escribe **una línea de log** (`KoveLog.add(tag, msg)`) por cambio de estado.
- Lo pintado en la TFT respeta `core/TftVisibleArea.kt`.
- Textos para el rider en español; código e identificadores en inglés.
- Rutas siempre `DRIVING`.

### 0.3 Definición de terminado (cada tarea)
- [ ] Regla pura en `core/` con test JVM en `app/src/test/java/es/penlopjo/kovenav/`.
- [ ] `.\gradlew.bat test`
- [ ] `powershell -File tools/size-check.ps1`
- [ ] `powershell -File tools/ring-keys.ps1` (si añades un fichero con claves, mételo en su lista)
- [ ] `.\gradlew.bat :app:lintDebug`
- [ ] `powershell -File tools/root-sweep.ps1`
- [ ] Doc del área actualizado.
- [ ] Commit propio con mensaje claro. Sube `versionCode` si se va a instalar.
- [ ] Lo marcado **[campo]** no se da por probado sin moto o móvil real. Avisa al rider.

### 0.4 Recetas de integración

**A. Ajuste nuevo (interruptor o valor persistido)**
1. Flow en un objeto nuevo de `core/` (no engordes `KoveState`).
2. Cárgalo de `prefs` al arrancar, como `telemetry_flags` en `MainActivity.kt` (~l.193). Si un
   servicio lo necesita sin `MainActivity`, cárgalo en `KoveNavApplication`.
3. Puerta en `MainActivitySettingsDoors.kt` (modelo: `telemetryDoor`): estado, `prefs`, log.
4. Acción en `PhoneUiActions` (`ui/PhoneUiForm.kt`), parámetro en `ui/PhoneUi.kt`, cableado en
   `MainActivity.setContent`.
5. UI con `Section(...)` en `ui/PhoneUiSettings*.kt`.

**B. Pantalla nueva del menú (solo móvil)**
1. Valor en `enum PhoneUiScreen` (`ui/PhoneUiForm.kt`).
2. Fichero `ui/PhoneUiXxx.kt` (modelo: `PhoneUiTracks.kt`): `TopBar`, `Section`,
   `RemoteUiLazyColumn`, `remoteUiTarget` + `remoteUiRing`.
3. Rama en el `when (screen)` de `ui/PhoneUi.kt` (~l.415).
4. `Tile(...)` en `ui/PhoneUiMain.kt`.

**C. Superficie nueva en el mapa (móvil + TFT)**
1. Regla y texto en `core/`.
2. Móvil: composable en `ui/PhoneMapBands.kt` / `PhoneMapGuidanceStack.kt` / `PhoneMapBottomCards.kt`,
   medido por su banda (`MapTopBand`, `MapBottomBand`, `MapLeftBand`).
3. TFT: pintado en `mirror/TftPanelRender*.kt` o fichero nuevo, colgado de `TftPanelOverlay`.
4. Repintado: añade el dato a `mirror/TftPanelSig.kt` y a `core/PanelLayers.kt` (`Sig` y
   `dirtySections`). Comprueba que `mirror/TftPanelWire.kt` recolecta el Flow; si no, no se refresca.
5. Ampliar `PanelLayersTest`.

**D. Petición de red**
`HttpURLConnection` (no hay OkHttp), fuera del hilo principal, con `User-Agent` y timeouts.
Parsea con `core/JsonSmall` (funciona en tests JVM; `org.json` no). Con la WiFi de la moto puede no
haber Internet: reutiliza la petición de red móvil de `mirror/TftMapFetch.kt` (~l.216) y
`network.openConnection(url)`. Cachea y falla en silencio con una línea de log.

---

## Fase 0: cimientos y arreglos previos

### T0.1 Arreglar el GPX exportado
`core/RouteStore.kt`, `exportGpx`: escribe `<time">` (XML mal formado).
- [x] Cambiar a `<time>`. — **Ya era correcto en el código** (`<time>...</time>`); manda el código.
- [x] El fichero lleva `wpt` y `trkpt` iguales: reimportarlo duplica las paradas. En
      `core/GpxKml.kt`, si `creator="KoveNav"`, leer solo `wpt`.
- [x] Test de ida y vuelta (extrae la construcción del texto y el parseo a funciones puras si usan
      clases de Android). Hecho: `GpxKml.buildGpx` / `GpxKml.parseKoveNavGpx` puros + `GpxKmlTest` (6).

### T0.2 Paradas importadas sin coordenadas para el SDK
`GpxKml.importToRoute` crea `placeId = "import:<fichero>:<i>"`. `RouteOps.destinationsOf` solo usa
coordenadas en ids `coord:lat,lng`, así que el SDK recibe un Place ID falso (visto en el código,
sin reproducir en el móvil).
- [x] Usar `coord:<lat>,<lng>` como `placeId` y dejar el nombre en `primary`. — `GpxKml.routeOf` +
      `GpxKml.coordId` ( Locale.US, el mismo formato que `MapCentre.pinOf`).
- [x] Migrar en `RouteStore.load` las entradas `import:` que tengan `lat/lng`. — `RouteStore.migratedId`.
- [x] Probar un track cerrado (inicio = fin): no puede haber claves duplicadas en las listas.
      `coordPin()` exige exactamente `lat,lng`, así que no añadas sufijos. — El punto de cierre se
      cae en la importación (`distinctBy` por clave); `RouteImportTest` lo fija.
- [x] Comprobar cuántas paradas admite el SDK; un track largo simplificado puede pasarse.
      Si pasa, informar al rider con un mensaje, no fallar en silencio. — El javadoc 8.1.0 no publica
      límite; el builder del SDK sólo rechaza place id vacío/nulo (verificado en el bytecode). Línea
      de aviso conservadora al importar (`GpxKml.manyStopsLine`, umbral 25). **[campo]** confirmar en
      móvil cuántas paradas guía de verdad el SDK.

### T0.3 Puerta `RouteOps.replaceRoute(ctx, list, tag)`
La usan T1.1, T1.5 y T3.2.
- [x] Escribe `KoveRuntime.route`, coordenadas (`RouteStore.rememberCoord`), `RouteStore.save`,
      `KoveRuntime.nav?.invalidateVariants()` y log con `tag`.
- [x] Con guía en marcha, no sustituye: devuelve `false` y lo dice en el log.

Hecho: puerta en `core/RouteOps.kt` + `RouteReplaceTest` (3, contexto de preferencias en memoria;
primera prueba que cruza `RouteStore.save`, de ahí la dependencia de test `org.json:json`). La lista
vacía vacía la carta y borra la línea del SDK (`clearPreviewRoute`), como `clearRoute`.

### T0.4 Fuente común de posición (`RideFix`)
`KoveState.position` no tiene velocidad, rumbo ni hora y puede estar caducada. El feed GPS de
`mirror/MirrorGpsFeed.kt` solo corre en modo pintado.
- [x] `core/RideFix.kt`: `RideFix(lat, lng, speedMps, bearingDeg, accuracyM, timeMs)` y un Flow.
- [x] `nav/RideLocationSource.kt`: `acquire(owner)` / `release(owner)` con contador de usuarios;
      sin usuarios, no hay GPS. Un log por alta y baja.
- [x] Rumbo válido solo con velocidad > 1,5 m/s; parado conserva el último.
- [x] En segundo plano necesita un servicio en primer plano activo (`MirrorService` o el propio
      de la función). No crees uno permanente.

Hecho: `RideFix` + `rideFix` (flow, el último fix se queda al parar el GPS: T1.5 lee la última
posición) + `carriedBearing` (pura) en `core/RideFix.kt`; `RideUsers` (contador puro) y
`RideLocationSource` (FusedLocation 1 Hz, log `posición: alta/baja de …`, permiso denegado →
`false` sin contar) en `nav/RideLocationSource.kt`. No pisa `KoveState.position` (ése es el punto
pegado a la carretera de cámara/radar, que durante la guía manda el SDK). `RideLocationSourceTest`
(6). Sin usuarios nuevos todavía: los adquieren T1.5, T2.1, T2.2, T2.6 y T2.7.

### T0.5 Avisador común de voz y vibración
`core/RadarWatch.kt` tiene `speak` y `buzz` privados.
- [x] Extraer a `core/RideAlerter.kt` sin cambiar el comportamiento del radar.
- [x] Respetar el interruptor de voz (`voiceGuidance`). Cada aviso nuevo se dice una vez por episodio.

Hecho: `RideAlerter` (TTS + vibrador + episodios) con `shouldAlert` pura; `RadarWatch` pierde su
TTS privado y habla/buzza por el avisador con key `radar:<id>:<banda>`; `setRoute` cae la memoria de
episodios (`resetEpisodes`); `KoveNavApplication` construye el avisador al lado del radar. El
buecer **no** mira el interruptor (comportamiento del radar, intacto). `RideAlerterTest` (4).

### T0.6 [campo] Unidades del odómetro
En los logs de `tmp/`, `subtotal` y `total` de `BleClient.parseTelemetry` parecen ir en décimas de km
(inferido, sin especificación). Ajustes los imprime en crudo.
- [ ] Pedir al rider el odómetro del cuadro y compararlo con la línea de Ajustes.
- [x] Guardar el factor en una sola función de `core/Telemetry.kt` y usarla en todas partes.

Hecho (código): `Telemetry.bikeKm(raw)` es la única puerta de la unidad (factor `BIKE_KM_FACTOR = 0,1`,
inferido), y `Telemetry.odoLabel` pinta la palabra del rider (`457,0 km`; sin lectura `-`). La línea de
Ajustes ya no imprime en crudo. Evidencia de los logs de `tmp/`: `total` avanza de 10 en 10 (4300 → 4310;
el cuadro cuantiza a 1 km) y `subtotal` muestra décimas (4395 = 439,5 km); la progresión 174 → 304 → 439 →
457 km entre sesiones es coherente con una misma bici. Falta el [campo]: el rider compara el odómetro del
cuadro con la línea de Ajustes; si la unidad no son décimas, el factor cambia en un único sitio
(`TelemetryTest` lo camina).

---

## Fase 1: mayor valor, menor riesgo

### T1.1 Abrir y compartir desde otras apps
**Objetivo:** abrir un GPX/KML/GeoJSON desde WhatsApp, Drive o el gestor de ficheros, y compartir un
sitio desde Google Maps hacia KoveNav. **Depende de:** T0.1, T0.2, T0.3.

**Diseño:** actividad nueva `ShareImportActivity` (exportada) que confirma **Añadir / Sustituir /
Cancelar** y luego abre `MainActivity`. No cambies el `launchMode` de `MainActivity`.
- [x] Manifest: `VIEW` (`content:`) para GPX, KML, GeoJSON y `application/octet-stream`; `SEND`
      `text/plain` y ficheros (`EXTRA_STREAM`); `VIEW` del esquema `geo:`.
- [x] `core/SharedLink.kt` (puro): reconoce `geo:`, URLs de Maps (`@lat,lng`, `!3d..!4d..`, `q=`,
      `query=`, `destination=`), enlaces cortos y texto suelto. Valida rangos de lat/lng.
- [x] Enlaces cortos (`maps.app.goo.gl`): seguir redirecciones fuera del hilo principal, solo
      `https` y solo hosts de Google, con máximo de saltos.
- [x] Texto sin coordenadas: buscar con `PlacesSearch.predictions` y dejar elegir.
- [x] Ficheros: nombre con `OpenableColumns.DISPLAY_NAME`, tope de tamaño (p. ej. 5 MB), lectura
      fuera del hilo principal. Nunca pasar una URL a `GpxKml.parse`.
- [x] Añadir soporte `rte/rtept` al parser. KMZ queda fuera.
- [x] No reimportar al recrear la actividad (rotación o proceso muerto).
- [x] Tests: `SharedLinkTest` con URLs reales de ejemplo y ficheros inválidos.

**Aceptación:** compartir un sitio desde Maps lo añade a la ruta; abrir un GPX permite sustituirla.
**[campo]** Probar desde WhatsApp, Drive y Maps.

Hecho (código): actividad `ShareImportActivity` (exportada, vertical, fuera de recientes) con las
puertas **Añadir / Sustituir / Cancelar**: `Añadir` pasa por `RouteOps.appendStops`, `Sustituir`
por `RouteOps.replaceRoute` y ambas abren `MainActivity`; nada se escribe sin pulsación, así que
una rotación o un proceso muerto nunca importan dos veces (la confirmación vuelve a salir). La
regla de lo que resuelve un enlace es **pura** (`core/SharedLink.kt`, 10 pruebas con URLs reales);
los ficheros se leen fuera del hilo principal con tope de 5 MB y `DISPLAY_NAME`, los enlaces
cortos siguen redirecciones solo `https` y solo hosts de Google (5 saltos como máximo) y el texto
sin coordenadas busca con Places y deja elegir. El parser acepta `rtept` (además de `wpt`/`trkpt`)
y un fichero inválido se pinta como «no se pudo abrir» sin lanzar. Los controles no registran
clave de anilla (norma dura 2: menú de teléfono, el panel no lo pinta). Falta el [campo]: probar
desde WhatsApp, Drive y Maps.

### T1.2 Biblioteca de rutas y favoritos
**Objetivo:** guardar varias rutas con nombre y destinos favoritos. Hoy `RouteStore` guarda una sola.
**Depende de:** T0.3.
- [x] `core/RouteLibrary.kt`: entradas `{id, name, savedAt, stops[{placeId, primary, secondary,
      lat, lng}]}` y favoritos `{name, placeId, lat, lng}`. Codificar y decodificar puro y testeable.
- [x] Persistencia en `filesDir` (escritura atómica). Fichero corrupto: log y lista vacía, sin borrarlo.
- [x] Pantalla `PhoneUiLibrary.kt` (receta B): guardar la actual, cargar (`replaceRoute`),
      renombrar, borrar con confirmación, exportar GPX.
- [x] En `ui/PhoneUiSearch.kt`: botón `★` en cada resultado y lista de favoritos con el campo vacío.
- [x] Tests: ida y vuelta, nombres duplicados, fichero corrupto.

**Aceptación:** guardar la carta con un nombre, cargarla desde la biblioteca y añadirla a la carta
sin buscarla; el `★` guarda un resultado y la lista de favoritos lo añade al track con el campo vacío.
**[campo]** Probar guardar/cargar/renombrar/borrar y el `★` con el rider.

Hecho (código): `core/RouteLibrary.kt` (puro: codificar/decodificar, nombres duplicados — guardar
sustituye paradas y fecha y **se queda la id y el nombre originales**, renombrar a un nombre usado
no hace nada, favoritos claveados por nombre) y `core/RouteLibraryStore.kt` (persistencia en
`filesDir` con escritura **atómica** — temporal + renombre —; un fichero corrupto es una biblioteca
vacía **y una línea de log**, el fichero no se toca; `Cargar` registra las coordenadas de la entrada
y sustituye la carta por `RouteOps.replaceRoute`, hard rule 6). Pantalla `PhoneUiLibrary.kt` (tile
propio del Main): guardar la carta actual, cargar, renombrar en línea, borrar **con confirmación**
y exportar GPX (la misma hoja para compartir que la carta). En «Buscar destino»: `★` en cada
resultado (guarda/quita de favoritos) y **lista de favoritos con el campo vacío** (pulsar = añadir
al track por la puerta de siempre, ✕ = quitar). Las reglas viven en core y la pantalla las lee de
`RouteLibraryStore.data` (hard rule 3); las claves `lib/…`, `fav…` y `res-fav::…` son **sólo de
teléfono** (el menú nunca se espeja). `RouteLibraryTest` (8 pruebas: ida y vuelta, duplicados,
corrupto, renombrar, favoritos). Falta el [campo]: probar con el rider.

### T1.3 Aviso de autonomía y repostaje
**Objetivo:** avisar si la autonomía no llega al destino. **Depende de:** T0.3, T0.5.
La moto es una 800X de **gasolina**: se buscan gasolineras, no puntos de carga.
- [x] Usar `Telemetry.rangeOf(KoveState.bike)` (`endurance`, km; sí llega en los logs).
      Valores `<= 0` = sin dato. Añadir hora de la lectura y descartar lecturas viejas.
- [x] Los litros (`remaining_oil`) llegan **siempre a 0**: no usarlos.
- [x] `core/RangeWarning.kt` (puro): con ruta, avisa si `km_restantes > autonomía - reserva`
      (reserva por defecto 30 km, ajustable); sin ruta, si `autonomía <= reserva`. Con histéresis.
      Km restantes con `core/RouteLine.progress` y `core/RouteRoad`.
- [x] Banner de solo lectura en móvil y TFT (receta C, sin clave) y una frase de voz.
- [x] Puerta en `Gestión de tracks`: "Añadir gasolinera en ruta". Buscar con `PlacesSearch.nearby`
      alrededor del km `actual + 0,6 × autonomía`, filtrar por distancia a la ruta
      (`RoadPois.projectFull`) e insertar con `RouteOps.insertStopInRoute`.
      Las llamadas a Places se facturan: cachear y no repetir solas. No uses `RoadPois.refresh`
      (borra los POI compartidos).
- [x] Tests de la regla.

**Hecho (código):** la regla vive en `core/RangeWarning.kt` (pura: `evaluate` con histéresis de 5 km,
reserva de 30 km, lecturas más viejas de 10 min se descartan; `bannerText`/`voiceText` en las palabras
del rider) y el muestreo en `core/RangeWatcher.kt` (merge de los Flows de cabecera/posición/ruta/Tbt,
km restantes por `RouteLine.progress`/`RouteRoad`, voz por `RideAlerter` con episodio por encendido,
una línea de log `autonomía:` por cambio de estado). La hora de la lectura es `BikeInfo.enduranceAt`
(lo escribe `parseTelemetry` del `item` 3). Banner de móvil `RangeBanner` en el stack de guía
(ranura `guidance` medida, solo lectura, sin clave) y banner de TFT `renderRange` (sección `autonomía`
de `PanelLayers`, firmada como texto pintado `rangeBanner`, recolectado en `TftPanelWire`). Puerta
`addFuelStopDoor` en `MainActivityRouteDoors.kt` (cache por celda 0,1°, radio 10 km, filtro
perpendicular 1 km, inserción por `RouteOps.insertStopInRoute` con `rememberCoord` previo) y botón en
`PhoneUiTracks` (clave `main-fuel-stop`, sólo de teléfono). **Tests:** `RangeWarningTest` (6) y
`PanelLayersTest` ampliado (14). **Campo pendiente:** ver el aviso en carretera con la cabecera real
(y comprobar que la reserva de 30 km es la que el rider quiere).

`docs/range-warning.md` cuenta la regla, el watcher y la puerta.

### T1.4 Tiempo en la ruta
**Objetivo:** lluvia, viento, frío y tormenta según la hora de paso. **Depende de:** receta D
(**definida**, ver D8).
Proveedor: **Open-Meteo** (sin clave, uso personal no comercial; cumplir sus condiciones y atribución).
- [x] `core/WeatherPlan.kt` (puro): muestrear la ruta cada ~30 km (máx. 10 puntos), calcular la hora
      de paso y clasificar (lluvia ≥ 50 %, rachas ≥ 50 km/h, ≤ 3 °C, códigos de tormenta ≥ 95).
      Temperaturas y lluvia con `JsonSmall` `d()`, no `i()`.
- [x] `core/WeatherClient.kt`: petición, caché de 30 min. Redondear coordenadas a 2 decimales.
- [x] Duración: comprobar si `tbt.remainingSeconds` es hasta la **próxima parada** y no hasta el final;
      sin guía, usar los datos de `routeVariants` o una velocidad media. *(Medido: `remainingMeters` /
      `remainingSeconds` son hasta el **destino** (`NavCoordinator`, listener de tiempo restante); la
      próxima maniobra es `distanceToStepMeters`. Verificación final [campo]. Sin guía, la velocidad
      sale de `routeVariants` — `RouteVariant` trae `meters`/`seconds`.)*
- [x] Sección "Tiempo en ruta" en `Gestión de tracks` y una línea de aviso de solo lectura en la carta.
      *(Y la misma línea en la TFT pintada, receta C — `PanelLayers.WEATHER`; **prueba en la moto**.)*
- [x] Atribución del proveedor visible. Tests de muestreo y clasificación.

**Hecho 2026-12-23** (pasos 1–4e): `WeatherPlan` (puro), `WeatherClient` (Open-Meteo, caché 30 min),
`WeatherWatcher` (a demanda), sección móvil + línea de aviso en la carta y en la TFT. Suite 99 clases /
674 tests. **La TFT requiere prueba en la moto** antes de dar el aviso por bueno.

### T1.5 Modo noche automático
**Objetivo:** cambiar día/noche con el amanecer y anochecer. **Depende de:** T0.4 (última posición).
- [x] `core/SunTimes.kt` (cálculo solar puro; casos polares sin error).
- [x] Modo `auto/día/noche` persistido; `KoveState.nightMode` sigue siendo el valor efectivo.
      Quien ya tenga la app conserva su elección manual.
- [x] Una sola puerta para las tres que escriben hoy: `toggleNightDoor`
      (`MainActivitySettingsDoors.kt`), `MapPreviewCompose.kt` (~l.108) y `mirror/TftUiOps.kt` (~l.169).
- [x] Mismo control y misma clave: cicla `Día → Noche → Auto`.
- [x] Revisar cada 60 s; sin posición, no cambiar. El SDK sigue forzado
      (`FORCE_DAY/FORCE_NIGHT`, ver `docs/nav-sdk.md`).
- [x] Tests con fechas y coordenadas conocidas.

**Hecho (código):** `core/SunTimes.kt` (puro) calcula la elevación solar (fórmula NOAA: días desde
J2000, declinación, ecuación del tiempo, ángulo horario) y `isDay` la compara con el horizonte
(-0,833°); ningún caso lanza (la fórmula acota la elevación a [-90, 90]), así que los círculos
polares y el sol de medianoche salen solos. `NightPreference` (`DÍA`/`NOCHE`/`AUTO`) +
`effectiveNight` + `nextNightPreference` (el ciclo del `🌙`) + `nightPreferenceLabel` (la palabra
que pintan las dos superficies). `KoveState.nightPreference` es el modo elegido (persistido en
`MainActivity.KEY_NIGHT_MODE`, con migración del boleano viejo `KEY_NIGHT`); `KoveState.nightMode`
sigue siendo el valor efectivo. `core/NightWatcher.kt` (arrancado en `KoveNavApplication`) es el
**único escritor** de `nightMode`: deriva el modo y, en `AUTO`, revisa cada 60 s y **sin posición no
cambia**; sólo loga (`noche:`) cuando el valor efectivo cambia. **Una sola puerta**
`cycleNightMode(ctx)` (`MainActivitySettingsDoors.kt`) cicla el modo, lo persiste y loga; las tres
puertas (`toggleNightDoor`, `MapPreviewCompose`, `TftUiOps.night`) entran por ahí. El `🌙` (misma
clave `LAYERS_NIGHT`, móvil y TFT) ahora muestra la etiqueta del modo (`Día`/`Noche`/`Auto`) y cicla
al pulsar. El SDK sigue forzado (`FORCE_DAY`/`FORCE_NIGHT` sobre `nightMode`). Tests: `SunTimesTest`
(8). Pendiente de campo: ver el cambio solo al amanecer/anochecer con la moto parada.

---

## Fase 2: en marcha y seguridad

### T2.1 Parciales A/B y rumbo al siguiente waypoint
**Depende de:** T0.4, T0.6.
- [x] `core/TripMeter.kt`: parciales persistidos. Fuente: `bike.trip`; si no hay, GPS filtrado por
      precisión. No mezclar fuentes en un mismo tramo. Ignorar -1, 0 y saltos hacia atrás.
- [x] Filas `Parcial A/B` en la carta de telemetría (`core/Telemetry.kt`), apagadas por defecto.
      Ojo: la rama `else` de `valuesOf` significa combustible; añade ramas explícitas.
- [x] Reiniciar desde Ajustes (solo móvil). Log por reinicio.
- [x] `core/WaypointBearing.kt`: siguiente parada no superada, rumbo y distancia. La distancia es **a
      línea recta** (`RoadPois.km`, «a pájaro») —basta para el «cuánto falta»; la proyección por carretera
      puede llegar después sin cambiar la regla. Flecha relativa = rumbo a la parada − rumbo actual.
- [x] Dato de solo lectura en móvil y TFT: `CAP 235° · 4,2 km` con flecha (receta C).
- [x] Tests de parciales, cambio de parada y ángulos en 0/360.

### T2.2 Detección de caída y SOS
**Depende de:** T0.4, T0.5. **Apagado por defecto.** No es un dispositivo certificado:
decirlo en la pantalla de ajustes.
- [x] `core/FallDetector.kt` (puro): impacto fuerte → velocidad < 5 km/h y sin movimiento durante
      30 s, con cambio de orientación → alarma. Sensibilidad ajustable.
- [x] `ride/SosService.kt`: servicio en primer plano `location` propio (parar el espejo no debe
      apagar el SOS). Acelerómetro por debajo de 200 Hz. Vigilar el consumo de batería.
- [x] Cuenta atrás de 30 s con sonido, vibración y notificación a pantalla completa con **Cancelar**.
- [x] SMS a un máximo de 3 contactos con hora y `https://maps.google.com/?q=lat,lng`.
      Permiso `SEND_SMS` en ejecución; elegir contacto con el selector del sistema.
- [x] Botón "Probar" (con confirmación y texto "PRUEBA"). Nunca enviar en modo simulación.
- [x] En el log, teléfonos enmascarados. Tests de la máquina de estados (baches, frenada, móvil
      caído del soporte, cancelación).

**[campo]** Probar falsos positivos en una salida real sin envío activado.
**Dato de campo 2026-12-28:** con la moto parada y el teléfono en la mano, «impacto con la bici
parada» → «caída confirmada» → SMS a ******098: falso positivo al manipular el teléfono (la
cuenta atrás de 30 s dio tiempo a cancelar pero nadie tocó). Anclado en
`tmp/field/2026-12-28-pruebas-movil/notes.txt` para la revisión de umbrales.
**Regla nueva (2026-12-28, build 15):** la ventana de 30 s se reinicia con cada
muestra fuera de la banda de quietud (|acel − 1 g| > 0,25 g): manipular el
teléfono sacude y ya no deja que la ventana avance; una caída quieta sube la
alarma igual. Tests `FallDetectorTest` 12. Las líneas `sos` de sospecha y alarma
ahora traen los valores de la muestra (acel, km/h, inclinación) para leer el
próximo evento de campo. **[campo]** sigue pendiente: salida real sin envío.

### T2.4 Odómetro y presión en el mapa y la TFT
**Depende de:** T0.6.
**Dato de campo:** en 412 muestras, `tire_pressure` y `remaining_oil` llegan **a 0**.
La presión no es viable hoy.
- [x] Fila `Odo` en la carta de telemetría, apagada por defecto.
- [x] Fila de presión solo si alguna vez llega un valor > 0. Sin alertas hasta conocer la unidad.
- [x] Repintado (receta C, punto 4).
- [x] Corregir `docs/tft-feed.md` (§ telemetría) y el comentario de `core/BatteryReader.kt`, que
      dicen que la telemetría no llega.

**Pendiente de campo:** comprobar la fila `Odo` con la moto en marcha (la unidad del odómetro la confirma
T0.6); la fila de presión **no se puede comprobar hoy** (`tire_pressure` llega a 0 en las 412 muestras) y,
cuando llegue un valor > 0, conocer la unidad antes de pintar cualquier alerta. La TFT requiere prueba en la
moto (norma del proyecto).

### T2.5 Remitente de mensajes en la TFT
`kove/KoveNotificationListener.kt` hoy solo reenvía llamadas (y solo con espejo activo).
El protocolo (`kove/KoveProtocol.kt`) no tiene tipo de mensaje. Solo **WhatsApp, Telegram y SMS**.
- [x] `core/MessageRule.kt`: solo `CATEGORY_MESSAGE`, sin resúmenes de grupo ni persistentes, lista
      de apps permitidas (WhatsApp, Telegram y la app de SMS por defecto,
      `Telephony.Sms.getDefaultSmsPackage`), sin repetir el mismo remitente en 60 s.
- [x] Interruptor en Ajustes, apagado por defecto. **Nunca** enviar ni registrar el texto del mensaje.
- [x] Primera vía: `callJson(remitente, "Mensaje")`. **[campo]** Ver si la TFT lo muestra como
      llamada y molesta; si es así, banner propio en el panel pintado.
- [x] Actualizar la etiqueta del servicio en el manifest ("llamadas en la TFT").
- [x] Tests de la regla.

**Pendiente de campo:** ver si la TFT muestra el popup como llamada y molesta (si es así, banner propio
en el panel pintado, receta C); probar con WhatsApp, Telegram y la app de SMS por defecto. El popup viaja
por BLE a la cabecera: requiere prueba en la moto (norma del proyecto).

### T2.6 Aviso de velocidad y curva peligrosa
**Depende de:** T0.4, T0.5. Ambos apagados por defecto.
- [x] Velocidad: `setSpeedingListener` del Navigation SDK (comprobar API en 8.1.0). Solo con guía
      del SDK. Hoy se llama `setSpeedAlertOptions(null)` en `NavCoordinator.kt` (~l.312).
      No existe en la guía por caminos legales: decirlo en el ajuste.
- [x] Curvas: `core/CurveAhead.kt` sobre `RouteRoad.of(...)`, remuestreado a ~20 m; antelación según
      velocidad (mínimo 150 m); un aviso por curva; nunca con geometría de líneas rectas.
- [x] No tocar los avisos de radar existentes. Tests con curvas, rectas y cruces.

**Hecho (código):** la API del aviso de velocidad **existe** en 8.1.0 (comprobado en el javadoc del
SDK, que está en la caché de Gradle): `SpeedingListener.onSpeedingUpdated(percentageAboveLimit,
severity)` — el float es el **porcentaje por encima del límite** (-1 = límite o velocidad
desconocidos), y la severidad NONE/MINOR/MAJOR según los umbrales de `SpeedAlertOptions`. Regla pura
en `core/SpeedAlert.kt` (MINOR 15 %, MAJOR 30 %, escala a MAJOR tras 20 s de exceso continuado;
sólo avisa en escalada y `NONE` reinicia) + cable en `NavCoordinator` (el interruptor pone o quita
los umbrales; el oyente avisa con voz y buecer por `RideAlerter`, episodio `velocidad:<severidad>`).
Curvas: `core/CurveAhead.kt` (remuestreo a ~20 m, curva = cambio de rumbo ≥ 30°, los puntos
consecutivos son una sola curva, antelación ~3 m por km/h con suelo de 150 m) +
`core/CurveWatcher.kt` (carretera de `RouteRoad.of` cacheada por firma, km del rider por
`RouteLine.progress`, episodio `curva:<índice>` = un aviso por curva). Tests: `CurveAheadTest` (7)
y `SpeedAlertTest` (3). Interruptores nuevos en Ajustes («Avisos en ruta», apagados por defecto,
sólo móvil): curvas y velocidad. El aviso de velocidad no existe con la guía por caminos legales:
el ajuste lo dice. Los avisos de radar no se tocan.

**[campo]** Ajustar umbrales (15 %/30 %/20 s y el suelo de antelación de 150 m); probar la voz y el
buecer en la moto.

### T2.7 Mantenimiento
**Depende de:** T0.6, T0.4.
- [x] `core/Maintenance.kt`: elementos `{name, intervalKm, lastDoneKm}` (cadena, aceite,
      neumáticos...). Intervalos editables; no inventar los del fabricante.
- [x] Guardar el último odómetro (`BikeInfo` se pierde al morir el proceso). Sin BLE, sumar km GPS y
      reconciliar al volver, sin contar doble.
- [x] Pantalla propia (receta B) con "Hecho hoy". Aviso al conectar la moto.
- [x] Tests.

**Hecho (código):** regla pura en `core/Maintenance.kt` (elementos `Item{name, intervalKm,
lastDoneKm, lastDoneDay}`; los defectos nacen **sin intervalos inventados** — intervalo 0 = «sin
ajustar», el rider pone los km reales del fabricante; «pronto» al 80 % del intervalo; `markDone`,
`setInterval` y `addItem` con clamp; **reconciliación sin contar doble**: `reconcile` pone la base
al odómetro de la moto y el acumulador GPS a 0, y `odoKm` manda la lectura en vivo con BLE y base +
GPS sin él; `gpsStepKm` filtra saltos >500 m, velocidades espurias >55 m/s y precisión mala >50 m;
`encode`/`decode` por org.json con fallback a los defectos). Persistencia en
`core/MaintenanceStore.kt` (un fichero `kovenav-maintenance.json` con elementos y contadores,
escritura acotada 60 s para los contadores y al instante para las acciones del rider, una línea de
log cada una). Pegamento en `core/MaintenanceWatcher.kt` (rebaje con cada lectura vigente del BLE,
pm GPS de `rideFix` sin BLE, y aviso al conectar la moto: log si hay debidos o próximos, voz por
`RideAlerter` episodio `mantenimiento:<nombre>` para los debidos; silencio si nada). Pantalla propia
`ui/PhoneUiMaintenance.kt` (receta B: filas con estado «sin ajustar»/«al día»/«pronto»/«¡toca!»,
«Hecho hoy», intervalo editable en línea, alta de elementos y sección «Odómetro»); tile propio en la
raíz del menú y claves `maint/…` sólo de teléfono. Tests: `MaintenanceTest` (12).

**[campo]** Ajustar los intervalos reales del fabricante en la pantalla; comprobar el aviso al
conectar la moto y la reconciliación del odómetro con la moto conectada/desconectada; los umbrales
(80 % de «pronto», filtros del paso GPS) son estimación.

---

## Fase 3: planificación de rutas

### T3.1 Perfil de altitud
- [x] Conservar `<ele>` del GPX en el parser.
- [x] Sin `<ele>`: Valhalla `/height` (`{"shape":[...],"range":true}`). **Verificar** que el servidor
      público de `KoveState.osmRouterHost` lo ofrece.
- [x] `core/ElevationProfile.kt`: máximo 200 puntos, desnivel con umbral de ruido de 10 m.
- [x] Gráfica y desnivel en `Gestión de tracks`. En la TFT, solo si el rider lo pide.
- [x] Invalidar al cambiar la ruta. Tests.

**Hecho (código)** (2026-12-23, `c040327` → `74d9c0d` + docs): el `<ele>` viaja con el punto
(`GpxKml.Point.ele`: lector XML, regex de los GPX KoveNav y `buildGpx` lo escribe de vuelta con
`Locale.US`) y llega a la carta (`Prediction.ele`). **Valhalla `/height` verificado en vivo**
(2026-12-23, curl contra `valhalla1.openstreetmap.de`): existe; la forma **plana** (sin `range`)
contesta el array `height` limpio (una altitud por punto) y con `range: true` contesta
`range_height` con pares. El roadmap citaba `range: true`, pero **manda lo medido**: la app usa
la forma plana y acumula los km con su propia geometría (`ElevationProfile.cumulativeKms`) — una
sola geometría, no dos (`OsmValhalla.heightBodyOf`/`decodeHeights` + `OsmRouter.fetchHeight`, UA
que se nombra, 8 s/20 s, `null` con log en el error). `core/ElevationProfile.kt`: ≤200 puntos
conservando siempre el primero y el último; desnivel con umbral de ruido de **10 m** (método del
ancla, sobre la serie completa). `core/ElevationWatcher.kt`: invalida al cambiar la ruta por
firma (paradas + coords + `<ele>`); serie del GPX si todas las paradas traen `<ele>`, si no
Valhalla con la forma entera (`Dispatchers.IO`, descarta el resultado si la ruta cambió mientras
se preguntaba). Superficie de solo lectura: **sin clave de anillo**. `ui/PhoneUiTracks.kt`: la
sección «Perfil de altitud» entre waypoints y acciones — gráfica `Canvas` (cian `accent`/`accentSoft`
de la paleta, norma dura 1) + «Sube X m · baja Y m · máximo Z m»; sin perfil, palabras («El perfil
se calcula al añadir paradas…» / «Calculando el perfil…»), nunca una gráfica inventada. La TFT lo
pedirá el rider más adelante (fuera de alcance por ahora).
[campo] comprobar con la moto/móvil: la gráfica en una ruta GPX con `<ele>` y en una sin él (se
pregunta al servidor); el umbral de ruido de 10 m es estimación; los números de subida/bajada
contrastados con lo que el rider sabe de esa ruta.

### T3.2 Rutas circulares
**Eliminada (2026-12-26, decisión del rider):** la vuelta siempre planteaba el mismo triángulo
(120° fijos sobre el círculo que pasa por el origen) y la carta guardaba los puntos crudos del
círculo — el mapa los unía con líneas rectas que no iban por carreteras ni caminos. Fuera la teja,
la pantalla `ui/PhoneUiRoundTrip.kt`, las claves `rt/…`, `core/RoundTrip.kt`,
`core/RoundTripPlanner.kt`, `OsmRouter.requestPlan` y `RoundTripTest`. El histórico de la
implementación queda abajo.
**Depende de:** T0.3.
- [x] `core/RoundTrip.kt`: con origen, km y dirección, generar 3 puntos sobre un círculo de
      circunferencia `km / 1,3` que pasa por el origen.
- [x] Extraer de `nav/OsmRouter.kt` una petición **sin efectos** (`request` escribe `osmPlan` y la guía).
- [x] Ajustar el radio hasta quedar en ±15 % (máximo 4 intentos, sin abusar del servidor público).
- [x] Vista previa con km y tiempo; "Usar" llama a `replaceRoute` con pins `coord:` y vuelta al origen.
- [x] Revisar `core/OsmRecalc.kt` y `OsmNav.stopsOf`: proyectan paradas por km y pueden fallar en
      bucles. El SDK puede trazar otro camino entre puntos y anunciarlos como paradas: avisar.
- [x] Tests de geometría.

**Hecho (código)** (2026-12-23, `bae5fdc` → `e9ccc25` + docs): `core/RoundTrip.kt` (geometría
pura): círculo que **pasa por el origen** con circunferencia `km / 1,3` (`ROAD_FACTOR`) y 3
puntos 120° apartados — el origen mismo y dos que con él forman un triángulo equilátero de lado
`R·√3`; `pointAt` invierte la regla de medida de la app (`RoadPois.km`/`bearing`, misma
aproximación equirectangular); `fit` acepta dentro del ±15 %, reescala el radio fuera de él y se
rende al superar `MAX_TRIES = 4` medidas. `nav/OsmRouter.kt`: `requestPlan` — fetch + decode
**sin efectos** (`request` queda palabra por palabra igual: sus líneas de log son la ventana del
rider). `core/RoundTripPlanner.kt`: el bucle de radio mide candidatos con `requestPlan` (los
puntos + el origen al final) hasta ±15 % o rendirse, publica en `KoveRuntime.roundTrip` y deja su
línea de log en cada puerta; nada se escribe hasta «Usar». `ui/PhoneUiRoundTrip.kt` (receta B):
secciones «La vuelta» (km, «Calcular», sentido) y «Vista previa» (km/minutos/intentos medidos,
aviso del bucle, «Usar» → `RouteOps.replaceRoute` con la etiqueta «la circular» → menú); claves
`rt/…` sólo de teléfono; botones siempre habilitados (sin posición, la puerta lo dice en el
log). **Revisión del bucle** (checklist): `OsmNav.stopsOf` proyecta cada parada por km sobre el
polyline (`RoadPois.project`) y en una vuelta puede caer en el paso equivocado; el aviso viaja en
la vista previa y en una línea de log al usarla — no se reescribe el recálculo (fuera de alcance).
[campo] comprobar con la moto/móvil: que la vuelta medida cuadre con los km pedidos (el factor
1,3 es estimación; el ajuste de radio se corrige en campo), el sentido elegido, y cómo se
anuncian los puntos del círculo en la guía del bucle.

### T3.3 Puntuar curvas en las alternativas
- [x] `core/Curviness.kt`: grados de cambio de rumbo por km, sin contar giros de cruce.
- [x] Obtener geometría de cada alternativa: en `nav/NavRouting.kt` (`sweepStep`) capturar
      `routeEnvelopeOf` en cada sondeo; en Valhalla, decodificar `alternates` (hoy solo `trip`;
      el servidor público puede devolver una sola).
- [x] Mostrar la puntuación en las filas de alternativas (`ui/PhoneRouteCard.kt`,
      `mirror/TftPanelRenderRouteCard.kt`), mismas claves. Ver `docs/route-card.md`.
- [x] No existe una opción "ruta con curvas" en el SDK: solo se puntúa y se elige.
- [x] Tests.

**Hecho (código)** (2026-12-23, `bca1ca7` → `222a74a` + docs): `core/Curviness.kt` — la puntuación
es grados de cambio de rumbo por km sobre la rejilla de ~20 m de `CurveAhead.resample` (la misma
regla de rumbo que `CurveAhead`, `headingDelta` compartida); los **giros de cruce** (rachas de ≤2
muestras que suman ≥ `CROSS_DEG = 60°` con recta —`STRAIGHT_DEG = 15°`— antes y después) no
cuentan; una geometría no medible devuelve `null` y la fila se pinta sin puntuación, nunca con una
inventada. La puntuación se calcula **una sola vez**, al capturar la geometría:
- **SDK**: `routeProbe` captura la geometría de cada sonda (`routeEnvelopeOf` cuando el SDK
  contesta OK) y puntúa → `RouteVariant.curviness` → fila ONROAD de `RouteFamily.rowsOf`.
- **Valhalla**: `OsmValhalla.decode` puntúa `pts` → `OsmPlan.curviness` → fila OFFROAD; `alternates`
  se decodifican (`OsmAlternateRoute`: totales, carretera, curvidad) **a la defensiva** — medido
  2026-12-23 (`tmp/probes/2026-12-23-valhalla-alternates`): el servidor público contesta **cero**
  alternativos (`max_alternates: 3` y `alternates: 3` dan la misma ruta), así que la carta pinta
  una fila OFFROAD hoy; el modelo y las claves ya estaban listos para un servidor que conteste más.
- Las dos superficies pintan la **misma palabra** (`RouteFamily.curvinessSuffix`: " · N°/km") en la
  fila y en la etiqueta del anillo (`card/alt::<n>`, norma dura 2); la guía cabalga el camino
  principal, los alternativos se puntúan, no se cabalga.
- No hay opción "ruta con curvas" en el SDK: solo se puntúa y se elige (la fila se pinta con la
  puntuación; el `●` y `RouteOps.pickRow` siguen siendo la puerta).

Tests: `CurvinessTest` (9) + 3 en `OsmValhallaTest` (alternativos, curvidad del plan, alternativo
malformado se salta). `[campo]` comprobar con la moto/móvil: que los umbrales de `Curviness`
(`ACTIVE_DEG = 25`, `CROSS_DEG = 60`, `STRAIGHT_DEG = 15`) se lean bien en rutas reales — son
estimaciones que se ajustan en campo— y que la puntuación de una fila OFFROAD (hoy un solo
camino) se entienda como Comparativa cuando el servidor conteste más de uno.

---

## Fase 4: ambiciosas (primero informe, luego código)

No programar sin aprobación del rider. Entregar un informe corto con opciones y licencias.

### T4.1 Mapas sin cobertura
- [ ] Hoy: mapa del móvil con Navigation SDK y teselas propias para la TFT
      (`mirror/TftMapSource.kt`, `Tft2DTiles.kt`). No hay modo offline.
- [ ] **Solo opciones gratuitas** (sin cuotas ni proveedores de pago) y con licencia que permita
      el uso offline. No se pueden descargar en bloque teselas de Google ni del servidor público
      de OSM (ver `docs/tft-tiles.md`).
- [ ] Informe: evaluar Mapsforge o MapLibre con extractos de datos OSM descargables, **solo** para
      el panel pintado (tamaño, atribución, actualización). La guía sin red queda fuera.

**Informe entregado (2026-12-23, `docs/offline-maps.md`)**: MapLibre descartado (spike GL→Surface,
sin ventaja); Mapsforge es **una de las opciones** (la vectorial), no la vía única. Medido:
Mapsforge LGPL-3.0, MapLibre BSD-2, Geofabrik España 1,51 GB de PBF.

**Decisión del rider (2026-12-23)**: no son «mapas offline» sino **cartografía de apoyo que el
usuario elige** (**no poner límites, sino dar opciones**), en **las dos** superficies: selector
«Mapa: Google / OSM raster / OSM vectorial», conmutador manual + aviso contextual cuando la ruta va
por caminos OSM («¿activo la cartografía OSM?», nunca cambio automático). Atribución ODbL; sin
scraping en runtime; sin cálculo offline.

**Puerta de zonas (rider, 2026-12-23)**: el usuario **localiza la zona** (provincia / caja en el
mapa / alrededor de la ruta) y **escoge el zoom de la descarga raster** (la app estima los GB antes
de descargar); el `.map` de Mapsforge no tiene zoom (base de datos compilada). Medido: **Geofabrik no
tiene extracto provincial** (`valladolid-latest.osm.pbf` = 404; solo España entera, 1,51 GB), así que
la zona exige un **extracto por caja (bbox)** — API OSM o BBBike, libre pero con límite de peticiones
— o recortar el España de Geofabrik.

**Spike ejecutado (2026-12-23, pasos 1–3 medidos; ver `docs/offline-maps.md` «Resultados del
spike»)**: la fuente gratis+in-app son los **pre-generados de BBBike** (`data.bbbike.org/osm/region/`:
España + 17 comunidades, Mapsforge/MBTiles/PMTiles/PBF, descarga directa, ficheros estáticos).
Medido: **Mapsforge `.map` de Castilla y León = 109 MB** (PBF 188, PMTiles 161, MBTiles 162). La API
OSM y Geofabrik quedan descartados (sin provincia / límites); el servicio interactivo de BBBike no
tiene API (email). **El diseño se refina**: el eje pasa al **vector Mapsforge** (todo-zoom, encaja en
las dos superficies a Canvas); el **raster queda sin fuente gratis**; la conversión in-app deja de
hacer falta. **Granularidad gratis+in-app = comunidad autónoma** (Valladolid vía Castilla y León);
provincia/caja a medida = BBBike web (manual) o Extract Pro (pago). **Decisión del rider (2026-12-23): opción (A)** — zona = comunidad autónoma, descarga in-app
gratis (Mapsforge `.map`, ~109 MB); la provincia a medida queda para más adelante. Términos de
BBBike confirmados (los pre-generados son ficheros estáticos; solo atribución). **Spike de pintado
validado (2026-12-23, las dos superficies)**: el `.map` (Castilla y León, OSMARENDER) pinta en el
`MapView` del móvil (confirmado por el rider) y en un **lienzo software 600×1024** que simula la TFT
(PNG 708 KB, etiquetas legibles, sin problema de densidad a 450 dpi); el spike desechable se borró.
**Siguiente paso: programar la feature** (descarga por comunidad de `data.bbbike.org`, estado de
zona en `core/`, selector Google/OSM en las dos superficies, atribución ODbL/OSM + BBBike +
mapsforge, aviso de espacio ~109 MB).

**Feature en curso (2026-12-23, plan P1–P6)**: P1 catálogo (`OfflineZones`, 18 zonas medidas,
sin Canarias — `b8d6d10`), P2 biblioteca pura (`be2d8b2`), P3a store «el disco manda» (`2ffcb3e`),
P3b descargador + FGS `dataSync` (`4c35ded`, `f0d7f46`), P4a sección «Mapas offline» (`5f1ef68`),
P4b conmutador Google/OSM con aviso contextual (`7f9abee`; regla pura en `MapSource`, con su test
JVM), **P5b carta OSM headless en la TFT (`28bd4d9`, `542bcc6`, `b9dfa90`; la biblioteca se carga
al arrancar, `7e17013`; verificado en el banco a z15 del rider,
`tmp/device/2026-12-23-p5b-osm/`)**, **P5a carta OSM en el móvil (`ui/PhoneMapOsm.kt` + hueco `map`
de `MapPreviewCompose`; línea de puerta verificada en el banco, la visual queda para el rider
porque el keyguard no se levanta desde el shell)**.
**P6 hecho**: la atribución ODbL cuelga de «Atribuciones» en Ajustes y abajo de la carta OSM del
mismo (© OpenStreetMap contributors · BBBike · mapsforge); la TFT no pinta atribución, opción que
la decisión del rider deja abierta. Decisiones del rider de 2026-12-23 sobre lo abierto: **1a** (la
primera zona descargada se pinta, sin selector), **2a** (la lavada nocturna sobre tema de día se
queda, mapsforge 0.25 no trae tema nocturno), **3a** (el raíl del móvil ligado a la carta OSM por
`PhoneOsmControls`), **4b** (la ruta planificada se pinta sobre la carta OSM del móvil,
P5c, `ui/PhoneOsmRouteLayer.kt`), **5a** (norte arriba en el móvil fuera de guía; el rider cambió
el 2026-12-23: con guía, heading-up también en la carta del móvil, `mapHeadingBearing`, y el
2026-12-26 canceló la 5a del todo: la carta del móvil gira con el rumbo del GPS con guía o sin
ella, y el icono del rider lleva flecha cuando el GPS trae dirección, `PhoneOsmRiderLayer`)
y **6ok** (atribución en Ajustes y en la carta del móvil, no en la TFT). Queda el **`[hardware]` de
P5** (la TFT física con el rider).

**Qué queda en T4.1 (2026-12-28)**: **no queda código**. Lo que queda es verificación y aplazado:
**[hardware]** P5 (la carta OSM en la TFT física de la Kove; verificada en el banco y en el
emulador), **[hardware]** P7 (la oferta contextual con una ruta OFFROAD real), provincia o caja a
medida (**aplazado**: el rider eligió comunidad autónoma como granularidad gratis+in-app) y raster
OSM (**descartado**: sin fuente gratuita). Los tres `- [ ]` iniciales de esta sección son el
contexto del planteamiento original (el informe se entregó y la restricción «solo opciones gratuitas»
se cumplió), no tareas pendientes.

**P7 hecho (2026-12-28)**: la oferta contextual del punto 5 del diseño — con `Rutas solo por caminos
legales` on (OFFROAD, el router de Valhalla) y la carta escogida en Google, la carta de ruta ofrece
la carta OSM («Esta ruta va por caminos OSM. ¿Activar la carta OSM?», con «Activar» y «Ahora no»). La
regla de cuándo se ofrece es pura (`MapSource.offerVisible`, norma dura 3, cuatro tests en
`MapSourceTest`); el estado de sesión del «Ahora no» y las dos puertas viven en
`ui/PhoneMapOsmOffer.kt` (`rememberOsmOffer`), fuera de `PhoneMapScreen.kt` que ya roza el límite de
norma dura 9; sólo se pinta en el móvil (el panel pintado nunca la pinta: no nace clave de anillo,
norma dura 2) y sus líneas van al área `mapa` (norma dura 5): al abrirse, al aceptarla (la línea la
escribe `MapSourceStore.set`) y al descartarla. El «Ahora no» se resetea al cambiar la familia de
caminos. Pendiente **[hardware]**: ver la oferta con una ruta OFFROAD real.

### T4.2 Roadbook OpenRally
**Depende de:** T2.1. **Desbloqueada** (2026-12-29): especificación oficial OpenRally 1.0.3 (XSD)
 y ejemplo con licencia CC BY 4.0 en `github.com/openrally/openrally`, capturados en
`tmp/sweeps/2026-12-29-roadbook/`; el roadbook PDF del rider (raster 468x29998, sin capa de texto)
queda como referencia visual y sólo-lectura, como el PDF escaneado de DMD2.
- [x] Buscar la especificación oficial y ejemplos publicados con licencia de uso; no inventar el
      formato ni copiar ficheros sin permiso. Si no aparecen, informar al rider y no programar.
      (2026-12-29: hallados; CC BY 4.0, atribución en el doc del área.)
- [x] Parser puro con namespace `openrally:`, lista de notas con parcial, total y CAP, avance por GPS
      y corrección manual en el móvil. Panel de solo lectura en la TFT.
      (2026-12-29: lote 1 parser `core/OpenRally.kt` + 6 tests; lote 2 reglas puras, store, puertas,
      tira en el móvil con corrección manual y carta en la TFT sin clave de anillo; lote 3 generación
      desde la ruta con ángulo real y rotondas por geometría. Detail en `docs/roadbook.md`.
      Queda [hardware]: geometría de la tira en la Kove/banco y puerta de carga en móvil real.)

### T4.3 Rutas de Wikiloc (buscar + descargar GPX)
**P0 hecho (2026-12-26, spike)** — evidencia en `tmp/wikiloc/2026-12-26-spike/notes.txt`:
existe un endpoint JSON interno `es.wikiloc.com/wikiloc/find.do` (event=map, sw/ne, q, page →
`spas[]`: name, prettyURL, distance, slope, author, near, trailrank), pero desde el PC del rider
todos los clientes programáticos reciben el desafío de Cloudflare (403) y el navegador sí pasa;
la API oficial (con clave) está detrás del mismo desafío y parte de los GPX exigen login.
- [x] Decisión (rider, 2026-12-26): **B**, la webview — **retirada el mismo día tras probarla en
      el móvil del rider**: Google bloquea el sign-in embebido, el overlay de búsqueda no acepta
      texto y la descarga se cede a la app de Wikiloc. La webview se eliminó.
- [x] P1 (hecha y **retirada** el mismo día, 2026-12-26): la sección «Buscar en Wikiloc» y la
      puerta `wik/open` se probaron (webview y Chrome Custom Tab, logueado en el móvil del rider)
      y se eliminaron por decisión del rider: Wikiloc no da descarga de GPX por navegador ni
      logueado (el botón «Archivo → Descarga» es un no-op; evidencia `wikiloc-chrome-*.png`).
      No hay puerta Wikiloc en la app; el GPX entra por «Importar GPX/KML» / compartir vía
      `RouteOps`. Veredicto: `docs/wikiloc.md`.
- [ ] P2 (cerrada, no reintroducir sin cambio de sitio): nada pendiente salvo una puerta SAF
      explícita si el rider lo pide; atribución al autor en la fila del resultado.

### T4.4 Router con pesos por clase de vía (paridad DMD2)
**Sondeo abierto 2026-12-29** (`tmp/sweeps/2026-12-29-router-propio/notes.txt`): DMD2 calcula
ruta y off-road **en el dispositivo** con motor propio y perfiles Road Fast/Road Fun/Off-Road
(pesos por clase de vía); el Valhalla público sólo contesta `costing` (ignora exclusas y
`use_tracks`) y el BRouter público está muerto (404/timeout, medido 2026-12-29). Hoy OFFROAD
usa `bicycle` (b41) como aproximación, no paridad.
- [x] L0 decisión del rider (2026-12-29): **L3, motor en el dispositivo**, acotada: BRouter
      (MIT, `abrensch/brouter`) en-proceso, zona Castilla y León primero, teléfono primero, TFT
      después. Sondeo de integración en `tmp/sweeps/2026-12-29-router-en-dispositivo/notes.txt`:
      motor MIT y activo, rd5 por zona, sin API en la app externa → core en-proceso.
- [ ] L1 (M, si servidor): BRouter propio + extracto OSM de la zona; perfil moto-caminos en la
      petición; respuesta GPX reusa `OsmRoute`/`OsmGuide` (3.2); puerta y log como cualquier router.
- [ ] L2 (M, alternativa): Valhalla propio con exclusas y alternativas reales; pesos por clase a
      validar en servidor (la API pública no los da).
- [x] L3a (spike en dispositivo, **antes de tocar la app**): probe con `brouter-core` (jitpack)
      en el Redmi + rd5 de Castilla y León: tamaño del rd5, tiempo de ruta, RAM y arranque; sin
      dato bueno no se integra (riesgo escrito en `docs/dmd2-gap.md` §3.1). **Ejecutado
      2026-12-29/30**: rd5 propios de CyL 32,3 MB con SRTM, 4,4 s en frío, heap 7 MB en el Redmi
      (`tmp/sweeps/2026-12-29-router-en-dispositivo/notes.txt`); los comunitarios (88 MB) quedan
      como comprobación cruzada.
- [x] L3b (integración, teléfono): puerta de zonas (patrón T4.1) para el rd5; perfil moto-caminos
      con pesos por clase en cada petición; OFFROAD enruta por el core y guía por `OsmGuide` (3.2);
      una línea de log por puerta (norma dura 5). **Cerrada en código 2026-12-30 (b43)**:
      `core/BRouterLocal.kt` + puerta en `OsmRouter` (`router: camino del motor local: …`);
      zona = `files/brouter/` empujada por banco; maniobras sintetizadas de la geometría
      (`docs/osm-routes.md`); queda [campo] OFFROAD con moto.
- [x] L3c (TFT): la carta pintada pinta la carretera del core igual que hoy la del router online.
      **Verificada en banco 2026-12-30 (b43)**: el pintor lee `routeEnvelope`/`osmPlan` sin
      distinguir motor, así que no hizo falta código; sonda `pintado: ruta TFT: road 969 · ahead 969`
      y giro sintetizado en la línea (`← a 98 m`), frame en
      `tmp/field/2026-12-30-l3c-tft/`. Queda [campo] con la TFT física.
- [ ] [campo] OFFROAD de verdad con moto: posible desde b43 (el router local contesta en el
      teléfono); antes de eso se probaba con la biblioteca de corredores (GPX del rider +
      `RouteRepair`). La TFT con la carretera del core es L3c, [campo].


---

## Fase D: funcionalidades que trae DMD2 (añadida el 2026-12-28)

Comparativa con DMD2 (dmdnavigation.com/dmd2-app, 2026-12-28; evidencia en
`tmp/sweeps/2026-12-28-dmd2/`): funcionalidades que DMD2 propone y KoveNav no tiene, sin
servidor, integradas en la app actual (regla del rider: no duplicar, sí mejorar). Orden por
valor/esfuerzo; una tarea cada vez, respetando dependencias.

### D1 [x] Guarda de la ruta sin guía (fuera de ruta + dirección contraria)
**Depende de:** T0.4 (RideFix), T0.5 (RideAlerter).
- [x] `core/TrackGuard.kt`: regla pura — fuera de ruta a >1 km de la línea (el mismo 1 km que
  `OsmGuide` y el radar); dirección contraria a >120° entre el rumbo del rider y el del segmento,
  sólo en movimiento (≥1.5 m/s) y con rumbo válido. Una sola proyección (`RoadPois.projectFull`).
- [x] `core/TrackWatcher.kt`: muestreo (patrón de `CurveWatcher`); episodio una vez por salida
  (`fuerruta:<n>`), histéresis de ~3 s para la dirección (`direccion:<n>`); voz + buecer + una
  línea de log por aviso (norma dura 5, área `ruta`). Se calla con guía del SDK (`navRunning`) o
  del router OSM (`osmRiding`): ellos ya tienen su fuera de ruta.
- [x] Interruptor «Guarda de la ruta» en Ajustes → «Avisos en ruta» (`toggleTrackGuardDoor`,
  `KEY_TRACK_GUARD`), apagado por defecto; `TrackGuardTest` (10); doc en `docs/route-line.md`.
- [ ] [campo] Ajustar umbrales (1 km, 120°, 3 s) y probar la voz y el buecer en la moto.

### D2 [x] Avisos AEMET (España) en ruta
Primer «módulo por país» (DMD2: PT Avisos, Catalunya Pla Alfa, France Vigilance). Avisos
oficiales de AEMET, **GeoJSON público sin clave** (la página de avisos enlaza un `.tar.gz` por
fenómeno y ventana horaria; evidencia `tmp/sweeps/2026-12-28-aemet/`).
- [x] `core/AemetAlerts.kt` (puro): parsea el FeatureCollection (un `Aviso` por fenómeno,
  claves con sufijo `Sev_COCO`…), nivel por la palabra (el `Nivel_*` de AEMET es interno),
  ventana de 24 h, dedupe por `code`, cruce con la ruta por point-in-polygon (ray casting con
  huecos) y `lineFor` (resumen propio de AEMET + «· hasta HH:mm»). `AemetAlertsTest` (10) con
  un aviso real de Girona.
- [x] `core/TarGz.kt` (puro): gunzip + lector TAR a mano (Java no trae lector de TAR).
  `TarGzTest` (5). `core/AemetAlertClient.kt`: página → enlace → descarga → parseo → dedupe;
  receta D (caché 1 h, sin reintentos, `runCatching` → lista vacía + log `avisos:`).
  `AemetAlertClientTest` (2).
- [x] `core/AemetAlertWatcher.kt`: muestea interruptor/ruta/carta; cruza la carretera (cada
  15 km) con los polígonos; voz + buecer una vez por código (`aemet:<code>`) + una línea de
  log por aviso (norma dura 5, área `avisos`). La carta del móvil (`PhoneRouteCard`) pinta el
  peor (norma dura 3). Interruptor «Avisos AEMET» en Ajustes (`toggleAemetAlertsDoor`,
  `KEY_AEMET_ALERTS`), apagado por defecto. `AemetAlertWatcher.start()` en el arranque.
  Doc del área: `docs/aemet-alerts.md`.
- [x] Línea en la TFT (sección `avisos`, `PanelLayers.AEMET`, junto al aviso del tiempo): código
  hecho y testeado (`PanelLayersTest` 19; firma `aemetWarning` = `AemetAlerts.cardLine`, la misma
  mesa que la carta del móvil); el pintado requiere **[hardware]** en la moto.
- [ ] [campo] muestreo de 15 km, caché de 1 h y ventana de 24 h; voz y atribución en ruta.

### D3 [x] Búsqueda de POI offline en la carta OSM
Gasolina/comida/alojamiento dentro del extracto `.map` (POI de Mapsforge). Complementa T4.1.
- [x] Regla pura en `core/PoiSearch.kt` + `PoiSearchTest` (7): categorías desde etiquetas OSM,
  radio 5 km con dedupe y orden, mapa deslizante (tope 64 tejas, zoom 14) y `lineFor` con la
  distancia de `RoadPois.distLabel` (mesa única, norma dura 1). Commit `3dcd29e`.
- [x] Cableado: `core/PoiWatcher.kt` (posición, biblioteca de zonas, `MapFile` cacheado, `readPoiData`,
  estado + log área `mapa`), `DebouncedSearch` (chip con mapa OSM → offline; el texto escrito se
  queda en Places), `OfflinePoiList` (solo lectura, toma el hueco de resultados) y la lista offline
  se limpia con la UI de búsqueda (`KovePanelRules.closePoisUi`/`clearSearchUi` + `closePois`).
  `PoiWatcher.start(this)` en el arranque. Suite 821 tests, 0 fallidas. Doc `docs/poi-offline.md`.
- [ ] **[campo]** probar en moto: chip con mapa OSM y zona descargada, la línea de error sin zona
  y el chip con mapa Google (Places intacto). **Campo 2026-12-28 (móvil):** chip «Gasolinera» con
  la zona `castilla-y-leon` descargada → `poi: 0 gasolinera en 5.0 km ('castilla-y-leon')`.
  **Revisado 2026-12-31:** no es falta de datos (el `.map` de BBBike **sí** lleva `amenity=fuel`;
  contar cadenas en el binario no vale, cada etiqueta va una vez en la cabecera). El código no ve
  las gasolineras dibujadas como área ni las sin nombre: se arregla en **E1**. El cero de campo no
  se ha reproducido.
- [x] Elegir una POI (añadirla como parada): puerta `RouteOps.addPoiStop` con pin `coord:` y
  rechazo de duplicados, superficie en la fila de resultados (norma dura 6), commit `1c42235`.
  Asertada en JVM; el campo espera E1.
- [ ] Caminar la lista offline con el anillo (`▲▼`): trabajo futuro.

### D4 [x] Route Repair
Reconstruir puntos de ruta GPX rotos desde la geometría del track (asistente de DMD2): snapping
y reordenación, regla pura en `core/`. **Hecho** (`4433194` paso 1 + cableado): `core/RouteRepair`
corta la lista aplanada de `GpxKml.parse` en segmentos donde el hueco supera 2 km, se queda con el
de camino más largo, tira duplicados a <5 m y endereza el zigzag (camino >3x la recta) con cadena
codiciosa por el vecino más cercano; sólo actúa si la rotura es **estructural** (una importación
sana no se toca) y cada reparación deja su línea en el log (área `route`, norma dura 5). Cableado
en `GpxKml.stopsOfText`, la única puerta de importación (`ShareImportActivity`). `RouteRepairTest`
(11). Detalle y pendientes `[campo]` en `docs/route-repair.md`: importar un GPX de editor con
rte+trk y ver la carta sin zigzag; preview de la reconstrucción es tajada aparte (sin aprobación).
`core/Geo.kt` nace de aquí: la mesa única de distancias (km/m) que antes duplicaban `PanelLayers`
y `PoiSearch`.

**Campo 2026-12-28 (móvil, build 13):** el fixture `gpx-roto-d4.gpx` entró por el chooser y por la
puerta de ruta; carta «RUTA COMPARTIDA / 1 parada(s)» con Añadir/Sustituir/Cancelar y la línea
«ruta reparada: elegido el segmento de 0,0 km (1 punto(s)); descartados 9 punto(s) de 9
segmento(s)». La misma sesión destapó el bug de la regla vieja: una `<rte>` planificada (los
`rtept` a kilómetros, lazo cerrado) se cortaba en paradas sueltas y quedaba en 1 parada;
`RouteRepair` ahora corta por **frontera de elemento** (`GpxKml.Kind`), mide huecos sólo dentro
de track grabado y endereza el zigzag sólo en track o con coordenada repetida (`7b9a566`, 5 tests
nuevos, docs `9b43d24`). Verificado re-importando `01_Vinedos_y_Pisuerga.gpx`: `6 parada(s)
leídas del fichero`, sin línea de reparación, carta con las paradas nombradas (`pantalla-37`).
Aparte: la puerta de ruta pedía sólo `gpx+xml`/`kml`/`json` y documentsui de MIUI clasifica el
`.gpx` empujado como «Archivo BIN» (`octet-stream`) → fila deshabilitada en el selector; el
contrato ahora lo acepta (`ae38900`).

### D5 [x] Gestor GPX multi-fichero
Mostrar/ocultar/invertir varias tracks y estilo por fichero (color/ancho/transparencia). UI más
grande, al final.

**Hecho (2026-12-28):** `core/MapTracks.kt` (reglas puras: visibilidad, inversión, estilo por
tokens, nombre repetido sustituye y conserva id, JSON generoso), `core/MapTrackStore.kt`
(filesDir, escritura atómica, corrupto = vacío + log, área `tracks`), `ui/TrackStyles.kt` (la mesa
token → color/grosor/alfa que leen móvil y TFT, norma dura 3), dibujo en las dos superficies
(`MapRouteOverlay.drawTracks` en z 0.5, debajo de la carretera activa; `TftRoutePaint.drawTracks`
+ la firma de las tracks en `TftFrameSource.routeKeyOf`), y la sección «Tracks del mapa» en
«Rutas y tracks» (`ui/PhoneUiRoutesTracks.kt`: importar GPX con el selector del teléfono,
esconder/invertir/borrar y tres chips que ciclan la mesa sin picker) con sus claves de anillo
(`trk/…`, sólo de teléfono, el menú nunca se espeja). Tests: `MapTracksTest` 13, `TrackStylesTest`
3. Pendiente **[hardware]**: las tracks en la Kove física (repaint por firma, z-order bajo la
carretera). **Campo 2026-12-28:** importación verificada con un track de banco (501 `trkpt`
simplificados a 64, `tracks: 'track-banco-d5' importada: 64 punto(s) pintados`) y **hueco cerrado
en la carta OSM del móvil**: D5 sólo estaba cableado en Google y TFT; la nueva
capa `ui/PhoneOsmTrackLayer.kt` pinta las tracks visibles bajo la ruta planificada, leyendo el
mismo Flow (norma dura 3) y la misma mesa `TrackStyles`. Verificado en el móvil (build 14): la
línea amarilla de la mesa cruza la carta sobre Valladolid. El primer intento cruzaba lat/lng en
la proyección y la track caía fuera del cuadro en silencio (lección en `docs/map-tracks.md`).
Sigue faltando el track original del rider (1,05 MB, con `trkpt`) para la prueba con datos suyos.
**Puerta de encuadre de la track cerrada (build 17):** importar pedía encuadrar y el pedido caía
al encuadre de la ruta; el contador de `routesFrame` ahora viaja con su razón, sobrevive al mapa
cerrado (pedido pendiente hasta que nace el overlay) y las puertas automáticas (dibujo de paradas,
bandas, seguidor SDK, primer fix) ceden a la track mientras la carta la lleve visible sin
envolvente (`MapCentre.holdsTrackFrame`, pura). El `NavigationView` de la SDK centrea al rider en
su «ready» sin log y ganaba la carrera: un buzón de seis segundos reencuadra una vez con línea
(`MapCentre.cameraParkedOnRider`, pura); el reposo de la cámara no sirve de oído porque el
NavigationView pisa el listener al nacer. Verificado en el móvil (`pantalla-62.png`: el corredor
queda encuadrado tras el aparcado). Docs: `docs/map-tracks.md`.

**Ya cubierto, no hace tarea:** curvas en track plano (`CurveWatcher` funciona sin guía),
radares de velocidad (`RadarWatch` + T2.6), turn-by-turn con voz, notificaciones Android, mando
del manillar Kove, SOS por caída.

**Descartado/aplazado (con motivo):** routing offline (motor empaquetado, enorme; se hizo después,
T4.4), hillshading/
curvas de nivel (DEM), capas meteorológicas en el mapa (Open-Meteo no da teselas; D2 lo cubre en
parte), tarjetas arrastrables y controles de render (UI grande, pulido), home dashboard (UI
grande, poco valor), perfiles de rider (una sola moto), eventos/trip sharing/grupos (necesitan
servidor/HUB), OBD/TPMS/cámaras de acción (hardware descartado por el rider, §5), iPhone ANCS
(el rider es Android), mandos múltiples (sólo el manillar Kove), Improve OSM y voice notes (nicho).

---

## Fase E: hueco DMD2 (añadida el 2026-12-31)

Segunda pasada contra el manual completo de DMD2, verificada contra el código. El listado entero,
con lo descartado y lo que no aplica, está en `docs/dmd2-gap.md` §2.7. **Nada de esta fase está
programado.** E1–E3 son **defectos** de funciones que se daban por hechas: van primero. Después,
en orden salvo dependencias. Una tarea por commit; cada una cumple 0.3 y usa las recetas de 0.4.
Tamaño: **S** (una regla y una puerta), **M** (regla + dos superficies, o red). Lo del grupo «pide
aprobación» de §2.7 **no se programa** sin que lo apruebe el rider.

### E1 [ ] La búsqueda offline ve áreas y ways (D3 y pistas offroad) · S
**Depende de:** D3.
**Defecto medido (2026-12-31, JVM, Mapsforge 0.25.0, `.map` de La Rioja):** `MapFile.readPoiData`
**no devuelve ways**.
- `core/OffroadWatcher.kt:130` recorre `res.ways`, siempre vacío: la búsqueda de pistas offroad
  **no encuentra nunca nada** (a 5 km de Logroño: 0 ways con `readPoiData`; 929 `highway=track` con
  `readMapData`).
- `core/PoiWatcher.kt:151` sólo ve nodos: a 20 km de Logroño hay 18 gasolineras de nodo y 27 de
  área, casi todas sin nodo (~59 % del total no sale). `PoiSearch.nearby` además tira las sin
  nombre.

Cómo: leer con `readMapData` en los dos watchers, filtrando por etiquetas **mientras se recorre**
(son miles de ways) y deduplicando las que repiten varias tejas; punto de un área =
`labelPosition` o centroide (regla pura); sin nombre → la categoría («Gasolinera»), no se
descarta; la línea de log lleva los ms; corregir los comentarios que dicen que `readPoiData` trae
ways (`OffroadSearch`, `PoiWatcher`, `PoiSearch`) y `docs/poi-offline.md`.
- [ ] Test JVM: punto de un área y POI sin nombre.
- [ ] Sonda sobre un `.map` real: gasolineras de área y pistas > 0.
- [ ] [campo] «Gasolinera» y «Pistas offroad» con `castilla-y-leon`; anotar los ms.

### E2 [ ] Las paradas ya visitadas no se re-envían · M
**Depende de:** —
**Defecto (lectura de código, sin probar):** al llegar a una parada intermedia
(`nav/NavCoordinator.kt:280-288`) sólo se llama `continueToNextDestination()`; la parada sigue
contando. Un recálculo con guía (`＋` en marcha → `RouteOps.insertStopInRoute` → `guide()`, o
`nav/NavRouting.sweepVariants`) manda **la carta entera**: la guía vuelve a las paradas pasadas.
OFFROAD no lo sufre (`core/OsmRecalc` ya filtra lo que queda delante).

Cómo: `core/VisitedStops.kt` (puro, en memoria, por `placeId`); el listener de llegada marca;
`guide()` y la tanda usan sólo las pendientes; la carta se queda entera y pinta las visitadas
atenuadas con ✓ (móvil y TFT). Se reinicia al vaciar, sustituir, cargar, invertir o llegar al
final; **no** al añadir, insertar o mover. Puerta «Saltar parada» sólo con guía (una clave, móvil
y TFT, como «skip waypoint» de DMD2). Log `ruta: parada visitada: X (quedan N)`.
- [ ] `VisitedStopsTest` (llegada, recálculo, reinicios); `ring-keys` OK.
- [ ] [campo] pasar la primera parada, añadir una gasolinera y comprobar que la guía no vuelve.

### E3 [ ] Rutas de Google Maps compartidas y KMZ · S
**Depende de:** T1.1.
**Defecto (lectura de código, sin probar):** un enlace `/maps/dir/A/B/C/@lat,lng` cae en la regla
`@` de `core/SharedLink.kt` y se importa como destino **el centro de la vista**.
Cómo: `/maps/dir/…` se lee antes que `@`: todas las paradas en orden (coordenadas directas,
nombres por Places); si no se puede, se avisa, no se adivina. KMZ (zip con `doc.kml`) en
`core/GpxKml.kt` + filtro de intent en el manifiesto (`vnd.google-earth.kmz` y `octet-stream`,
lección MIUI de D4).
- [ ] `SharedLinkTest` (dir con 3 paradas y `@`) y test KMZ.
- [ ] [campo] compartir una ruta desde Google Maps.

### E4 [ ] Buscar por coordenadas · S
**Depende de:** —
Cómo: `core/CoordText.kt` (puro): decimal (también con coma decimal) y DMS; texto que no es
coordenada («N-234», «calle 4, 12») no casa. Puerta única `PlacesSearch.predictions()`: si parsea,
devuelve **una** predicción `coord:` (`RouteStore.rememberCoord`) sin llamar a Places (gratis y
sin cobertura). Log `places:`.
- [ ] `CoordTextTest`.
- [ ] [campo] pegar una coordenada en la píldora y añadirla.

### E5 [ ] Velocidad GPS, altitud y rumbo en la telemetría · S
**Depende de:** T0.4, T2.1.
Hoy la velocidad sólo la pinta el SDK con guía. Filas `Vel`, `Alt`, `Rumbo` (el de la marcha; el
CAP a la parada ya existe) en `core/Telemetry.kt`, apagadas por defecto (receta A). Altitud sobre
el mar con `AltitudeConverter` (API 34+; por debajo `-`, la elipsoidal yerra ~50 m en España):
campo nuevo en `core/RideFix.kt`. Con alguna fila encendida hay que adquirir
`nav/RideLocationSource`. Repintar la TFT sólo si cambia el texto (`mirror/TftPanelSig.kt`,
`core/PanelLayers.kt`).
- [ ] Tests de `Telemetry` (formato y sin dato).
- [ ] [campo]/[hardware] legible y sin parpadeo.

### E6 [ ] Radares de tramo · M
**Depende de:** censo de radares (`core/RadarStore.kt`).
OSM tiene 333 relaciones `type=enforcement` + `enforcement=average_speed` en España (medido
2026-12-31); hoy sólo se leen nodos fijos. Cómo: añadirlas (`from`/`to`, `maxspeed`) a
`tools/gen-radars.mjs` y a la consulta Overpass (`out geom`); regla pura de entrada/salida por
sentido; mientras dura, velocidad media y límite; aviso y marca como los fijos (móvil y TFT).
- [ ] Test JVM: entrada, salida, sentido contrario, media.
- [ ] [campo] un tramo conocido.

### E7 [ ] Carriles y maniobra siguiente en la TFT · M
**Depende de:** —
El SDK ya los da (`StepInfo.getLanesBitmap()`, `NavInfo.getRemainingSteps()`) y la TFT pintada
sólo pinta el giro actual. Cómo: `nav/StepsDataService.parseNavInfo` los mete en `TbtInfo`
(`core/KoveState.kt` está en 600 líneas: **mover** antes `TbtInfo` a `core/TbtInfo.kt`);
`mirror/TftGuidance.kt` pinta carriles a ≤500 m y un «luego ↱» pequeño, dentro de
`TftVisibleArea`. En el móvil, comprobar que la tarjeta del SDK no los muestre ya.
- [ ] Test JVM: cuándo se ven.
- [ ] [hardware] en la TFT.

### E8 [ ] POI en la línea de ruta sin cobertura · S
**Depende de:** E1.
Con carta OSM y zona descargada, los «POI en la línea de ruta» de Ajustes salen del `.map` (hoy
sólo `SearchNearby` de Places en `core/RoadPois.kt`): mismo Flow `roadPois`, así la línea
izquierda los pinta en móvil y TFT sin superficie nueva. `core/PoiSearch.Cat` sólo tiene
gasolinera, comida y alojamiento: mapear las demás de `RoadPois.CATS` (taller, café, súper,
parking) a sus etiquetas OSM; los radares siguen con su censo. Log `poi: …(offline)`.
- [ ] Test JVM: filtro a ≤300 m de la línea y orden por km.
- [ ] [campo] en modo avión.

### E9 [ ] Ir a una track y saber cuánto queda · S
**Depende de:** guía desde track (`docs/map-tracks.md`).
«Ir al inicio» / «Ir al punto más cercano» en «Tracks del mapa»: parada `coord:` por `RouteOps` y
`guide()` (con carta no vacía, preguntar como al compartir). Siguiendo una track, la banda
inferior (hoy cerrada en `mirror/TftGuidance.kt`) y el móvil pintan los km que quedan
(`core/TrackGuide.kt`).
- [ ] Test JVM: punto más cercano y km restantes, también con la track invertida.
- [ ] [campo].

### E10 [ ] Waypoints del GPX en las tracks · M
**Depende de:** D5.
`core/MapTracks.kt` sólo guarda la línea y `<wpt>` se pierde. `MapTrack.waypoints` (nombre,
lat, lng; JSON compatible con lo ya guardado), marcas en las dos cartas del móvil y en la TFT
(`mirror/TftRoutePaint.kt` + firma en `TftFrameSource.routeKeyOf`), etiquetas sólo con zoom ≥14.
Tocar una marca en el móvil → «Añadir como parada» (`RouteOps`); en la TFT, sólo lectura.
- [ ] `MapTracksTest` (con y sin waypoints) y parse de `<wpt>`.
- [ ] [hardware].

### E11 [ ] Aviso de velocidad propio · S
**Depende de:** T0.4, T0.5.
El aviso de T2.6 es exceso sobre el límite y sólo con guía. `core/SpeedThreshold.kt` (puro: un
aviso por cruce, rearme 5 km/h por debajo) sobre `rideFix`, voz con `RideAlerter`, Ajustes →
«Avisos en ruta» (apagado; 90–130). Log `velocidad:`.
- [ ] `SpeedThresholdTest`.
- [ ] [campo].

### E12 [ ] Destinos recientes · S
**Depende de:** T1.2.
`core/RecentStore.kt` (filesDir atómico, 10, sin duplicados); se anota al elegir un resultado.
Píldora vacía enfocada → hasta 5 recientes en el hueco de resultados (fichero nuevo:
`ui/PhoneSearchSurfaces.kt` está en 599). Sólo móvil.
- [ ] Test JVM de dedupe y tope.
- [ ] [campo].

### E13 [ ] ★ y compartir desde una parada · S
**Depende de:** T1.2.
En «Rutas y tracks», por parada: ★ (`RouteLibraryStore.toggleFavorite`) y «Compartir»
(`ACTION_SEND` con enlace de Maps y `geo:`). Sólo móvil, claves de anillo de teléfono.
- [ ] Test JVM del texto compartido.
- [ ] [campo] abrirlo en otra app.

### E14 [ ] Descargar los datos del router offline en la app · M
**Depende de:** T4.4, T4.1.
Hoy `files/brouter/` lo empuja el banco. Antes: sacar del móvil el perfil moto-caminos (no está en
el repo) y versionarlo con su `lookups.dat` como asset. En la pantalla de zonas, bajar de
`brouter.de/brouter/segments4/` los `rd5` que cubren la zona (5°×5°; `W5_N40` ≈ 92 MB), con
espacio libre, progreso, escritura atómica y aviso sin Wi-Fi (receta D). Log `router:`.
- [ ] Test de nombres de tesela; comprobar que `lookups.dat` casa con los `rd5` públicos.
- [ ] [campo] OFFROAD en modo avión.

### E15 [ ] Roadbook: parcial/total en vivo y zonas de velocidad · M
**Depende de:** T4.2.
Hoy la tira avanza sólo a filas con coordenadas (150 m) o a mano. Parcial/total por GPS con
±0,01/±0,1 y puesta a cero; las filas sin coordenadas avanzan por distancia; avisos de las marcas
`dz`/`fz` (`allowed` contra la velocidad GPS) y `danger`, que `core/OpenRally.kt` ya lee y nadie
usa. Móvil y TFT.
- [ ] Test con el fixture oficial CC BY 4.0.
- [ ] [campo]/[hardware].

### E16 [ ] Capa topográfica IGN · S
**Depende de:** la ortofoto PNOA.
Molde `core/OrtoSource.kt`: WMTS `https://www.ign.es/wmts/mapa-raster`, capa `MTN` (200 JPEG,
medido 2026-12-31). `MapViewKind.TOPO`, chip con la misma clave en móvil y TFT, teselas en
`mirror/TftMapSource.kt` con caché propia. Atribución «© Instituto Geográfico Nacional».
- [ ] Test de URL.
- [ ] [hardware].

### E17 [ ] Aviso de zona offline antigua · S
**Depende de:** T4.1.
Al abrir la pantalla de zonas, `HEAD` del fichero (`core/OfflineZones.kt`) y comparar
`Last-Modified` con `downloadedAt`; chip «actualizar». Sin reintentos (receta D).
- [ ] Test de la comparación.

### E18 [ ] Evitar zonas (sólo OFFROAD) · M · baja prioridad
**Depende de:** T4.4.
Pin «Evitar aquí» (200 m): `nogos` de BRouter y `exclude_locations` de Valhalla. El SDK no sabe
evitar zonas: en ONROAD la puerta sale apagada.
- [ ] Test de parámetros.
- [ ] [campo].

---

## 5. Fuera de alcance
- Historial, grabación y estadísticas de viajes (descartado por el rider el 2026-12-22).
- Control desde los botones del manillar: la TFT no los transmite (cerrado el 2026-12-08).
- Idiomas, reglas de backup (descartados).
- Dashcam, radar trasero, OBD u otro hardware.
- Contestar o hacer llamadas desde la app.
- Grupo en vivo (descartado por el rider el 2026-12-22).
- Ubicación y «dónde he aparcado», la T2.3 (descartado por el rider el 2026-12-23: no tiene sentido
  hacerla).

## 6. Decisiones del rider (2026-12-22)

| id | tema | decisión | tarea |
| --- | --- | --- | --- |
| D0 | Alcance | Todas las fases, en orden | todas |
| D1 | Combustible | Gasolina (800X): gasolineras | T1.3 |
| D2 | Tiempo | Open-Meteo, uso personal no comercial | T1.4 |
| D3 | Caída sin cancelar en 30 s | SMS automático a hasta 3 contactos | T2.2 |
| D4 | Mensajes en la TFT | WhatsApp, Telegram y SMS; solo remitente | T2.5 |
| D5 | Mapas sin cobertura | Solo opciones gratuitas | T4.1 |
| D6 | Grupo en vivo | No se quiere | descartado |
| D7 | Roadbook | Interesa; no tiene ficheros de ejemplo | T4.2 |
| D8 | Receta D (datos de red) | Validada 2026-12-23: ver el detalle debajo | T1.4 |

### Receta D — datos de red (validada 2026-12-23)

El patrón para la primera tarea que pide red (T1.4, Open-Meteo) y futuras. Codifica el patrón que ya
tiene la app (`OsmRouter`, `RadarStore`) y cierra los puntos que la spec de T1.4 no fijaba:

1. **HTTP**: `HttpURLConnection`, sin dependencias nuevas. Timeouts 8 s / 20 s. `User-Agent:
   "KoveNav/1.0 (rider app; contact: penlopjo.es)"` (los servidores públicos dan 403 al UA de Java).
2. **Hilos**: la petición en `Dispatchers.IO`; el resultado se publica por `StateFlow` (como
   `RadarStore`/`RangeWatcher`). Nunca en el hilo principal.
3. **Coordenadas**: redondeo a **2 decimales** (≈1,1 km) → aciertos de caché y privacidad (el
   proveedor no recibe la posición exacta).
4. **Errores/sin red**: `runCatching` → null. La superficie muestra **«sin dato»** (como la
   telemetría), una línea de log (`tiempo:`), **nunca** un crash. Sin bucle de reintentos: un intento;
   el rider reintenta al reabrir.
5. **JSON**: `core/JsonSmall.kt` con `d()` para temperatura y rachas (decimales), `i()` para
   probabilidad y código.
6. **(a) Cuándo se pide**: **al abrir** la sección «Tiempo en ruta» (a demanda), no automático al
   iniciar ruta → ahorra datos/batería y respeta el free tier de Open-Meteo.
7. **(b) Caché**: **solo en memoria, 30 min** (la previsión envejece rápido; al reabrir la app se
   vuelve a pedir). Sin disco a propósito.
8. **(c) Ventana horaria**: las horas de **paso a lo largo de la ruta** (hasta el final + 2 h), tope
   **48 h** hacia delante.
9. **(d) Atribución**: pie de la sección **«Tiempo por Open-Meteo · open-meteo.com · CC-BY 4.0»**,
   visible (la spec lo pide; Open-Meteo es CC-BY 4.0 para uso no comercial).
10. **Datos pedidos**: API *forecast* horaria de Open-Meteo: `precipitation_probability`,
    `wind_gusts_10m`, `temperature_2m`, `weather_code` (tormenta ≥ 95). Sin clave, uso personal no
    comercial.

## 7. Estado

| tarea | estado | [campo] pendiente |
| --- | --- | --- |
| T0.1 GPX exportado | [x] | |
| T0.2 Paradas importadas | [x] | sí |
| T0.3 replaceRoute | [x] | |
| T0.4 RideFix | [x] | |
| T0.5 RideAlerter | [x] | |
| T0.6 Unidades odómetro | [x] | sí |
| T1.1 Abrir y compartir | [x] | sí |
| T1.2 Biblioteca y favoritos | [x] | sí |
| T1.3 Autonomía | [x] | sí |
| T1.4 Tiempo | [x] | sí |
| T1.5 Noche automática | [x] | sí |
| T2.1 Parciales y CAP | [x] | sí |
| T2.2 Caída y SOS | [x] | sí |
| T2.4 Odómetro y presión | [x] | sí |
| T2.5 Mensajes | [x] | sí |
| T2.6 Velocidad y curvas | [x] | sí |
| T2.7 Mantenimiento | [x] | sí |
| T3.1 Altitud | [x] | sí |
| T3.2 Rutas circulares | eliminada 2026-12-26 | sí |
| T3.3 Curvas | [x] | |
| T4.1 Offline | [x] | sí ([hardware] P5/P7) |
| T4.2 Roadbook | [x] | sí ([hardware] tira en la Kove) |
| D1 Guarda de ruta | [x] | sí |
| E1–E18 Hueco DMD2 (E1–E3 defectos) | [ ] | |

## 8. Cuestiones abiertas antes de probar (2026-12-28)

Lo que hay que cerrar con el rider **antes** de la sesión de campo/prueba en hardware. Cada una dice
el defecto actual, para poder responder «defectos» y seguir.

**Respondidas el 2026-12-28** (1 y 2 se quedan con su defecto; el 8 sigue abierto: los GPX reales
para la prueba D5 los trae el rider):

3. **D2 · niveles**: **todos** (amarillo/naranja/rojo) — es el defecto actual, no hace cambio.
4. **D3 · elegir POI**: **programar** la puerta (paradero desde la lista offline vía `RouteOps`).
5. **D3 · zona de prueba**: sí, Castilla y León.
6. **D4 · fichero de prueba**: sí, fixture roto en `tmp/`.
7. **D5 · visibilidad**: se queda visible por defecto.
9. **T4.1 P7 · ruta OFFROAD**: se calcula **Fuentesdaña → Traspinedo**; el rider la probará.
10. **T4.1 P5 + D5**: misma sesión.
11. **Orden**: banco y emulador primero, luego campo.

1. **D1 · umbrales**: fuera de ruta 1 km, dirección contraria >120°, velocidad ≥1,5 m/s. ¿Se quedan
   o se tocan en la moto? Defecto: se quedan.
2. **D1 · interruptor**: apagado por defecto. ¿En la sesión se prueba encendido a mano y luego se
   decide si pasa a encendido por defecto? Defecto: probar encendido a mano.
3. **D2 · niveles**: hoy avisan **todos** los avisos que pisan la carretera (amarillo/naranja/rojo,
   rojo primero). ¿Amarillo también, o solo naranja/rojo? Defecto: probar con todos y decidir en campo.
4. **D3 · elegir POI**: convertir un POI de la lista en paradero exige puerta en `RouteOps` (norma
   dura 6) y **no está programada**. ¿Se programa antes de la prueba o la prueba va con la lista de
   solo lectura? Defecto: prueba de solo lectura; la puerta después, con aprobación.
5. **D3 · zona de prueba**: ¿Castilla y León (~109 MB, cubre Valladolid) en el móvil? Defecto: sí.
6. **D4 · fichero de prueba**: ¿hay un GPX de editor con rte+trk roto/zigzag? Si no, ¿se genera un
   fixture roto en `tmp/` (nunca en el repo)? Defecto: generar el fixture.
7. **D5 · visibilidad por defecto**: las tracks importadas nacen **visibles**. ¿Se queda? Defecto: sí.
8. **D5 · ficheros reales**: ¿cuáles van al móvil para la prueba (hacen falta ≥2 para ver
   mostrar/ocultar/invertir y el ciclo de estilo)?
9. **T4.1 P7 · ruta OFFROAD**: ¿cuál se usa para ver la oferta, o se calcula una nueva en la zona de
   prueba con «Rutas solo por caminos legales» on? Defecto: calcular una nueva.
10. **T4.1 P5 + D5 · sesión**: ¿la carta OSM en la TFT física y las tracks en la Kove se prueban en
    la misma sesión? Defecto: sí.
11. **Orden de sesión**: ¿primero banco (`tools/tft-bank.ps1`) y emulador, y luego campo con la moto?
    Defecto: banco primero.
