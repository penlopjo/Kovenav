# Búsqueda de POI offline (Todo Fase D, D3)

**Estado:** código hecho (pasos 1 y 2), pendiente de **[campo]**. Sin probar en moto.

**Defecto medido 2026-12-31 (Todo E1):** `readPoiData` sólo devuelve nodos, **cero ways**. Las
gasolineras dibujadas como área no salen (a 20 km de Logroño, 26 de 44) y los POI sin nombre se
descartan. La búsqueda de pistas offroad de abajo, que lee `ways` de esa misma llamada, **no
encuentra nada**. Hay que leer con `readMapData`.

## Qué es

Cuando la cartografía es **OSM** (T4.1), la fila de chips rápidos de la búsqueda busca en el
`.map` descargado (Mapsforge) en vez de en Google Places: gasolina (`⛽`), comida (`🍴`, chips
`Comida`/`Café`) y alojamiento (`🏨`, chip `Hotel`) en **5 km** del rider. Sin red y sin clave.
El mismo comportamiento que DMD2: la búsqueda de POI sigue la cartografía que el rider eligió.

**El texto escrito se queda en Places** aun con OSM: la píldora es texto libre, y el texto libre
necesita un geocoder que el mapa offline no lleva.

## Una puerta, una superficie

- **Puerta:** la píldora y la fila de chips (la misma de la búsqueda de Places; no entran
  `🗺`/`🛣`/`■`). En el mapa OSM, tocar un chip escribe en `PoiWatcher`, no en Places.
- **Superficie:** la lista de resultados. `OfflinePoiList` (`ui/PhoneSearchSurfaces.kt`) pinta
  donde iría `ResultsList`: la misma columna, la misma altura (`listH`), el mismo rail. Las dos
  listas nunca comparten columna (norma dura 3): `PoiWatcher.state.visible` toma el hueco.
- **Anillo:** la lista offline **no** es una sección del anillo. El anillo conserva su
  `SECTION_RESULTS` para Places; caminar la lista offline con `▲▼` es trabajo futuro. Norma dura
  2: sin superficie, sin clave.

## Las categorías

| chip | categoría | etiquetas OSM |
| --- | --- | --- |
| `Gasolinera` | `FUEL` | `amenity=fuel` |
| `Comida`, `Café` | `FOOD` | `restaurant`, `fast_food`, `cafe`, `food_court`, `bar`, `pub`, `biergarten`, `ice_cream` |
| `Hotel` | `LODGING` | `tourism=hotel/motel/hostel/guest_house/chalet` |

El resto de chips (`Taller`, `Super`, `Cargador`, `Parada`, `Farmacia`, `Parking`) no está en las
tres de D3: la superficie dice «no es búsqueda offline», no inventa.

## Dónde vive cada regla

- `core/PoiSearch.kt` — la regla pura (testeable en JVM): `categoryOf` (etiquetas OSM), `nearby`
  (categoría + radio 5 km + dedupe + orden + tope 20), `tilesAround` (mapa deslizante Web
  Mercator, tope 64 tejas, zoom 14) y `lineFor` («⛽ Repsol · 1,2 km», la distancia sale de
  `RoadPois.distLabel`, la mesa única de la app, norma dura 1).
- `core/PoiWatcher.kt` — el cableado: posición del rider (`KoveState.position`), biblioteca de
  zonas (`OfflineMapsStore`), un `MapFile` abierto a la vez (cacheado; se cierra si la posición
  sale de la zona), lectura de tejas (`readPoiData`), el estado (`State`: busy/results/error) y
  las líneas de log del área `mapa` (norma dura 5). Receta D: sin reintentos y sin inventar
  datos — un error es una línea y la superficie degrada («no hay zona offline en esta área»).
- `ui/PhoneSearchSurfaces.kt` — `DebouncedSearch` (350 ms; ramifica OSM/Places) y
  `OfflinePoiList`: tocar una fila (el `+` del final) añade el POI como última parada por
  `RouteOps.addPoiStop` (norma dura 6, pedido del rider el 2026-12-28), con pin `coord:` como
  «Mi posición» y la línea de log `paradero añadido al final: …` en el área `ruta`. Sólo de toque:
  la TFT nunca pinta la búsqueda, así que no nace clave de anillo (norma dura 2).
- `ui/PhoneSearchPlanning.kt` — el gate: `poiState.visible` toma el hueco de resultados.
- `core/KovePanelRules.kt` — `closePoisUi`/`clearSearchUi` limpian `PoiWatcher`: la lista offline
  sale de la pantalla con la UI de búsqueda entera (una sola mesa).
- `ui/PhoneMapScreen.kt` — `closePois` (el `✕` del dedo) también limpia `PoiWatcher`.
- **TFT:** **no** pinta esta búsqueda (el panel no pinta los ajustes y aquí no hay dedo que toque
  los chips); la sección no entra en `PanelLayers`.

## Pendiente

- **[campo]** probar en moto: chip con mapa OSM y zona descargada (el banco del emulador tiene
  `castilla-y-leon.map`), la línea de error sin zona, y el chip con mapa Google (Places intacto).
- **[campo]** la puerta «elegir POI» (2026-12-28): tocar una fila de la lista offline y ver la parada
  en la carta, la línea `paradero añadido al final: …` y el rechazo del duplicado del último stop.
- ~~**Elegir** (añadir la POI como parada): puerta programada el 2026-12-28~~ **hecha**:
  `RouteOps.addPoiStop` (norma dura 6), tocada por la fila y el `+` de `OfflinePoiList`;
  aprobación del rider 2026-12-30 para cerrarla con prueba en móvil real.
- **Anillo:** caminar la lista offline con `▲▼` (trabajo futuro).
- Otras categorías (`Taller`, `Super`, …) si el rider lo pide.
## Búsqueda de pistas offroad sobre la zona `.map` (2026-12-30)

El rider pidió «una forma de hacer búsquedas de rutas offroad». La respuesta es offline y sin
dependencias nuevas: leer las **ways** del `.map` con su geometría y sus tags. (El código usa
`readPoiData`, que **no** las devuelve: defecto anotado arriba, Todo E1.)

- **Regla pura** `core/OffroadSearch.kt` (+ test JVM): `isOffroad` (`highway=track`, o
  `path`/`bridleway` sin asfaltar), cosido de ways por nodo compartido en pistas, longitud
  haversine, `lineFor` («Pista · 3,2 km · grava») que **no inventa** la superficie si el
  `.map` no la dice, y `nearby` con radio y orden por cercanía.
- **Mesa** `core/OffroadWatcher.kt` (receta D, la de los POI): job en IO sobre el `.map` de la
  zona que cubre la posición; sin reintentos; un fallo es un estado con línea de error y una
  línea de log en el área `mapa`; sin zona offline la superficie degrada, nunca revienta.
- **Superficie**: sección «Pistas offroad (carta OSM)» en «Rutas y tracks»
  (`ui/PhoneUiRoutesTracks.kt`), claves de anillo `RemoteUiTrackKeys.TRK_OFFROAD_SEARCH` y
  `trkOffroadAdd(i)` (sólo teléfono: el menú nunca se espeja). Tocar una fila construye el GPX
  con `GpxKml.buildGpx` y lo importa por `MapTrackStore.importText` (norma dura 6): la pista
  queda como track y desde ahí la puerta que ya existe (§3.2, G1–G3) la guía paso a paso.
- Datos OSM (ODbL) del `.map` del rider; la atribución ya la cubre `docs/offline-maps.md`.
