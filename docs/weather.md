# Tiempo en ruta (Todo T1.4)

Lluvia, viento, frío y tormenta **según la hora de paso** sobre la ruta, para saber qué se espera al
rodar y no al llegar. El proveedor es **Open-Meteo** (forecast horaria, **sin clave**, uso personal no
comercial): se cumple sus condiciones y su **atribución** (pie visible `CC-BY 4.0`). Es la primera
tarea que pide red, así que fija la **receta D** (validada, `Todo.md` D8) para futuras.

## Dónde vive cada regla

- **`core/WeatherPlan.kt` (puro, testeable)**: el muestreo, la hora de paso y la clasificación.
  - **Muestreo**: cada ~**30 km** (`SAMPLE_KM`), máx. **10 puntos** (`MAX_POINTS`), y **sólo lo que
    queda por delante** (`sampleRangeKms(fromKm, toKm)`): no se avisa de lo ya pasado.
  - **Clasificación** (`classify`): **lluvia ≥ 50 %** (`RAIN_PCT`), **rachas ≥ 50 km/h**
    (`GUSTS_KMH`), **≤ 3 °C** (`COLD_C`), **tormenta WMO ≥ 95** (`STORM_CODE`). Un valor **`null` es
    «sin dato», no una amenaza**: no se inventa tiempo que no llegó.
  - **Hora de paso** (`passTimeMs`): final + 2 h, tope 48 h; **sin velocidad no se inventa** (devuelve
    el inicio y la superficie lo pinta como desconocido). La velocidad media sale de `avgSpeedKmh`.
  - **La amenaza más próxima** (`threatLine`): el texto `"lluvia en km 40 · 14:30"` que pintan **la
    carta del móvil y la TFT** (receta C: el texto vive en `core`, norma dura 3), o `null` si no hay
    amenaza. La hora viaja en epoch ms (`hhmm` la forma `HH:mm` local).
  Las pruebas viven en `WeatherPlanTest` (muestreo, clasificación, hora de paso, `threatLine`).
- **`core/WeatherClient.kt`**: la **red**. `HttpURLConnection` con timeouts **8 s / 20 s** y UA
  `KoveNav/1.0 (rider app; contact: penlopjo.es)`; forecast **horaria** de 2 días (`FORECAST_DAYS`);
  **coordenadas a 2 decimales** (satura la precisión sin gastar datos). El parseo usa `JsonSmall`
  (`d()` para temperatura/rachas, `i()` para probabilidad/código). `runCatching` → `null` ante cualquier
  fallo, **sin bucle de reintentos** (receta D). Pruebas en `WeatherClientTest` (`urlFor`, `parseHourly`).
- **`core/WeatherWatcher.kt` (Android)**: el **cuándo** y el estado.
  - **A demanda, no automático**: la carga la disparan la sección y la carta **al mostrarse** (no al
    iniciar ruta), para no gastar datos ni batería (receta D).
  - **Guarda de carrera**: si hay carga en curso (`LOADING`) o los datos tienen menos de
    `WeatherClient.CACHE_TTL_MS` (**30 min**), **no se vuelve a pedir** (sección y carta a la vez).
  - **Velocidad**: con guía, la del TBT (`avgSpeedKmh` de lo que queda); sin guía, la de la ruta
    planificada (`RouteVariant` trae `meters`/`seconds`). Sin ninguna fuente → `NO_DATA`.
  - **Geometría reutilizada** (no se reinventa): `RouteRoad.of`, `RouteLine.progress` y
    `RoadPois.cumulative`/`pointAtKm`, la misma carretera que pintan la línea y la carta.
  - Publica `status` (`LoadState`: `IDLE`/`LOADING`/`OK`/`NO_ROUTE`/`NO_DATA`) y `weather`
    (`StateFlow<List<RouteWeather>>`): **una sola mesa que pintan las dos superficies** (norma dura 3).
  Los watchers Android (pegamento: leen `KoveState`/`KoveRuntime` y llaman a la red) **no se testean
  en JVM**; la lógica pura vive en `WeatherPlan`/`WeatherClient` y sí se testea.

## La sección y la línea de aviso (receta C: solo lectura, sin clave)

El tiempo es **solo lectura**: no es un control del rider, así que **no registra clave de anillo**
(norma dura 2). Las dos superficies pintan el **mismo** `WeatherWatcher.weather`:

- **Móvil, sección**: «Tiempo en ruta» en ***Rutas y tracks*** (`ui/PhoneUiRoutes.kt`), tras
  «Indicaciones». Pide la carga al abrirse y en cada vuelta a la pantalla (`repeatOnLifecycle`
  RESUMED: al volver del mapa la composición se conserva y un `LaunchedEffect(Unit)` no se relanza,
  así que la sección se quedaba con el estado viejo — bug de campo 2026-12-26), y se vuelve a pedir
  con `load(force = true)` cuando la carretera cambia (llega la tanda o el rider toca otra fila).
  Pinta cada punto con `WeatherPlan.routeLine` (`km · hora · temperatura · condición` — niebla,
  lluvia… — y las amenazas que la condición no diga ya, sin «frío»: es subjetivo y la temperatura
  ya lo dice; pedida del rider 2026-12-26: «solo me muestra frío … no es significativo») o
  «Sin avisos por delante». **El pie de atribución se pinta siempre**
  (`Tiempo por Open-Meteo · open-meteo.com · CC-BY 4.0`).
- **Móvil, carta**: línea de aviso de solo lectura en `ui/PhoneRouteCard.kt` (`WeatherPlan.threatLine`),
  en acento de aviso, sólo con amenaza más próxima.
- **TFT**: sección `tiempo` de `PanelLayers` (`WEATHER`), firmada como **texto pintado**
  (`Sig.weatherWarning`, no el estado crudo) para repintar sólo cuando cambió el texto
  (`TftPanelSig` + `dirtySections`). Se pinta en `renderWeather` (`TftPanelRender`, borde de aviso),
  se recolecta en `TftPanelWire` y vive en el árbol (`TftPanelTree`) **dentro del stack del radar,
  junto al banner de autonomía**. `PanelLayersTest` fija que el aviso paga **su propia sección** (el
  latido de la GPS no lo toca). **`[hardware]`: el pintado de la TFT requiere prueba en la moto**
  (insets, overscan y el stack de arriba a la izquierda).

## La atribución

El pie **«Tiempo por Open-Meteo · open-meteo.com · CC-BY 4.0»** se pinta **siempre** en la sección del
móvil (no sólo cuando hay dato), porque la licencia de Open-Meteo exige atribución visible. La TFT pinta
la amenaza, no la sección completa; la atribución completa vive en el móvil.

## Pendiente de campo

- **`[hardware]`**: el pintado de la TFT (sección `tiempo` en el stack del radar) requiere prueba en la
  moto antes de dar el aviso por bueno.
- **`[campo]`**: comprobar en ruta que la hora de paso coincide con lo que ve el rider (la velocidad del
  TBT / de `routeVariants` es una estimación).