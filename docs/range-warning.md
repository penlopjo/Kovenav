# Aviso de autonomía y repostaje (Todo T1.3)

La moto es una **Kove 800X de gasolina**: el aviso dice si la autonomía **no llega al destino**
(con reserva guardada), o si el tanque está **casi vacío** rodando sin ruta. De ahí sale la puerta
de **añadir una gasolinera en ruta**. Los litros (`remaining_oil`) llegan **siempre a 0** en la
cabecera real: **no se usan** — todo el aviso sale de la autonomía (`endurance`, km).

## Dónde vive cada regla

- **`core/RangeWarning.kt` (puro, testeable)**: la regla y sus palabras.
  - **Con ruta**: avisa si `km restantes > autonomía - reserva` (falta más de lo que la autonomía
    deja después de guardar la reserva).
  - **Sin ruta**: avisa si `autonomía <= reserva` (tanque en o bajo la reserva, rodando o parado).
  - **Histéresis de 5 km**: una vez encendido, el aviso **sigue encendido** hasta recuperar 5 km de
    margen — el banner no parpadea en el borde.
  - **Lecturas viejas se descartan**: una lectura más vieja que **10 minutos** (`MAX_READING_AGE_MS`)
    no predice nada (la moto apagada horas): estado `NO_DATA` y el aviso encendido **se cae**.
  - La **reserva por defecto es 30 km** (`DEFAULT_RESERVE_KM`), hoy constante de la regla; su fila de
    Ajustes llegará después.
  - `bannerText`/`voiceText` devuelven **null salvo aviso encendido**: el banner es **aviso**, no una
    segunda tarjeta de telemetría (la autonomía y los litros ya se leen en la carta).
  Las pruebas viven en `RangeWarningTest` (los dos casos, la histéresis, las lecturas viejas, la
  reserva ajustable y los textos).
- **`core/RangeWatcher.kt` (Android)**: el **muestreo**. No vive en el latido de 1 Hz de la
  navegación porque el aviso **también vale sin ruta** (tanque en reserva, moto parada): hace `merge`
  de los Flows que entran en la regla (cabecera `KoveState.bike`, posición, carta, envoltura de la
  carretera, Tbt y si hay guía) y recalcula cuando algo cambia. Los **km restantes** salen de
  `RouteLine.progress` sobre `RouteRoad` — la misma carretera que pinta la línea del teléfono y la
  TFT —, con la guía del SDK cuando la hay y la proyección de la posición cuando no. Publica el
  estado en `status` (`StateFlow`), que pintan **las dos superficies** (norma dura 3: una mesa, dos
  superficies). Arranca en `KoveNavApplication` después de `RideAlerter.init` (que es la voz).
- **La hora de la lectura es `BikeInfo.enduranceAt`**: `parseTelemetry` del `item` 3 lo escribe
  **sólo cuando el mensaje trae `endurance`** (sin campo nuevo no se reviva la lectura vieja). `0` =
  nunca llegó lectura (edad infinita → `NO_DATA`).

## Los banners (receta C: solo lectura, sin clave)

El aviso es **solo lectura**: no es un control del rider, así que **no registra clave de anillo**
(norma dura 2). Las dos superficies pintan el **mismo** `RangeWatcher.status`:

- **Móvil**: `RangeBanner` (`ui/PhoneMapBands.kt`) vive en el stack de guía
  (`PhoneMapGuidanceStack`, ranura `guidance` **medida**, norma dura 4), con la carta de radar; el
  banner va **primero** del stack. Sale de `RangeWarning.bannerText(status)` y no se pinta salvo
  aviso encendido.
- **TFT**: sección `autonomía` de `PanelLayers` (`RANGE`), firmada como **texto pintado**
  (`Sig.rangeBanner`, no el estado crudo) para repintar sólo cuando cambió el texto
  (`TftPanelSig` + `dirtySections`). Se pinta en `renderRange` (`TftPanelRender`), se recolecta en
  `TftPanelWire` y vive en el árbol (`TftPanelTree`) **dentro del stack del radar, antes que la
  carta**. `PanelLayersTest` fija que el banner paga **su propia sección** (el latido de la GPS y la
  lectura de autonomía de la carta de telemetría no lo tocan).

## La voz

Sale por **`RideAlerter`** (detrás de la voz de giro del SDK, sólo con el interruptor de voz
encendido), **una vez por encendido** del aviso: el episodio lleva el contador de encendidos
(`range:warn#2`), así que un aviso que **cae y vuelve** dentro de la misma ruta se vuelve a decir —
`resetEpisodes` (la memoria del avisador) se limpia al cambiar de ruta, pero el contador del watcher
sigue y ningún episodio repetido se queda callado.

## Añadir gasolinera en ruta

La puerta `addFuelStopDoor` (`MainActivityRouteDoors.kt`) y el botón de `Gestión de tracks`
(`PhoneUiTracks`, clave `main-fuel-stop`, **sólo de teléfono** — el menú no se espeja):

- Busca con `PlacesSearch.nearby("gas_station", …)` alrededor del km
  **`actual + 0,6 × autonomía`** (el km donde hace falta repostar), pegado al track.
- **Las llamadas a Places se facturan**: la búsqueda se **cachea por celda** (0,1° ≈ 11 km) + tipo +
  radio, así que pulsar la puerta dos veces en la misma zona **no se factura dos veces**; moverse a
  una celda nueva busca de nuevo. **No** se usa `RoadPois.refresh` (borra los POI compartidos).
- Filtra por **distancia perpendicular a la ruta** (`RoadPois.projectFull`, no a vuelo de pájaro:
  una gasolinera a 500 m de la autovía no está «en ruta»; el borde es **1 km**) e inserta la más
  cercana al km objetivo con **`RouteOps.insertStopInRoute`** (norma dura 6), registrando sus
  coordenadas antes (`RouteStore.rememberCoord`: el `SearchNearby` devolvió `LOCATION`).
- Sin track, sin lectura de autonomía o sin coordenadas, la puerta escribe **por qué** no busca
  (norma dura 5).

## Las líneas de log

- `autonomía:` una por **cambio** de estado del aviso (`aviso encendido: …`, `aviso caído: …`,
  `sin lectura vigente de autonomía: …`), en las palabras del banner (norma dura 5).
- `gasolinera:` la puerta de la gasolinera (qué km busca, si es de cache, qué gasolinera añade y en
  qué km / a qué distancia de la ruta, o por qué no busca).

## Lo que falta en campo

- Ver el aviso **en carretera con la cabecera real** (que `endurance` llegue y la hora se fresque).
- Comprobar que la **reserva de 30 km** es la que el rider quiere (hoy es la constante de la regla;
  su fila de Ajustes llegará después).
- Probar la **gasolinera** con una ruta real y cabecera conectada (el `SearchNearby` y la inserción
  necesitan Android; la puerta se ve en campo por su línea de log `gasolinera:`).
