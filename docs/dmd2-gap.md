# Hueco funcional frente a DMD2 (análisis exhaustivo, 2026-12-29)

**Para leer cuando**: se compare KoveNav con DMD2, se decida un módulo de navegación nuevo, o se
responda a «¿qué le falta a la app?». El análisis previo (2026-12-28) usaba **una sola página**
(marketing de `dmd2-app`); este usa la superficie pública completa del producto y cruza cada fila
contra el código y los docs del repo.

**Actualizado 2026-12-31:** segunda pasada sobre el manual oficial completo (mapa y navegación,
GPX y roadbook, cockpit y HUB) y nueva verificación en código. Se corrigen las filas que habían
quedado viejas, **§2.7 lista lo que falta** y `Todo.md` **Fase E** lo convierte en tareas.

## 0. Método y fuentes

Todo lo de DMD2 se capturó el 2026-12-29 con `curl` (las herramientas web de Ollama fallan en esta
máquina; la red funciona). Evidencia cruda y texto extraído en `tmp/sweeps/2026-12-28-dmd2/`:

| fuente | qué aporta | artefacto |
| --- | --- | --- |
| `dmdnavigation.com/sitemap.xml` + `/dmd2-app/` | la lista de funcionalidades anunciado | `dmd2-app.html/.txt` |
| `docs.dmdnavigation.com` (manual, 27 páginas `/dmdnext/*`) | el detalle real de cada módulo | `dmdnext-*.txt` |
| `docs.dmdnavigation.com/roadmap/` | el roadmap **público y vivo** de la app | `roadmap.txt` |
| `docs.dmdnavigation.com/changelog/` | logs de firmware de los dispositivos (contexto de producto) | `changelog.txt` |
| `docs.dmdnavigation.com/dev/{gpx-extension,location-links,lora-api}` | las APIs de integración que DMD2 publica | `dev-*.txt` |
| `play.google.com/.../com.thorkracing.dmd2launcher` | adopción: ~1 100 reseñas en Play (es) | `play.html` |

Cruce del lado KoveNav: `docs/` (índice de `AGENTS.md`), el código de `core/`, `ui/`, `mirror/`,
`nav/`, `kove/`, y `Todo.md` (roadmap T0–T4, §5 fuera de alcance, §6 decisiones del rider).
**Convención de estado**: *hecho* (código + test), *hecho [campo]* (código pendiente de probar en
moto/móvil real), *parcial*, *pendiente* (roadmap), *descartado* (decisión del rider §5/§6),
*bloqueado* (dependencia externa), *imposible* (plataforma).

## 1. Qué es DMD2, en corto

App Android de Thor Racing (DMD Navigation, Portugal): navegación offline para moto/4x4/overlanding
que vive en **tablet dedicada** (NOR7E 7", T880X 8", T865X, T665, con eSIM, cámara y radio LoRa
propios) pero que **también se instala gratis en cualquier Android** (Play Store) — ahí la carta
necesita suscripción en «algunos dispositivos competidores». El ecosistema cierra con:

- **DMD HUB** (web): planificador de rutas, biblioteca GPX con carpetas, grupos, trip sharing,
  eventos, discover, backups en la nube. **Las funciones HUB son de suscripción**; el núcleo
  (cartas offline, router offline, roadbook, avisos, GPX manager en el dispositivo) es gratis.
- **Hardware**: mandos (Remote 2/3/4, volante), Power Box (corte de corriente), TPMS, OBD M1,
  BMW Sync Box. La app los integra; sin ellos, la app sigue siendo navegable.
- **Roadmap público** (`/roadmap/`): 808 ítems *planned*, 21 *shipped*, 4 *building* en el momento
  de la captura (p. ej. «Airnow API (USA)» 90 %, «NWS Smoke Forecast (USA)» 80 %, «DJI cameras:
  GPS track in your videos» 90 %). Es decir: DMD2 planea a la vista de todos y publica lo que
  construye; KoveNav no tiene (ni necesita, con un solo rider) ese público, pero **debe leerlo**
  como señal de hacia dónde va el producto contra el que se mide.

Implicación para este análisis: donde DMD2 vende «gratis en tu Android», el hueco es real para un
rider que instala nuestra app en su móvil; donde DMD2 depende de su HUB o de su hardware, el hueco
es de **producto completo**, no de app.

## 2. Matriz maestra

Estados del lado KoveNav con su evidencia. «Doc» = archivo del repo que lo describe.

### 2.1 Núcleo de navegación

| Función DMD2 | KoveNav | Estado / evidencia |
| --- | --- | --- |
| Routing turn-by-turn con voz | SDK Navigation (DRIVING, voz + vibración) | *hecho* · `docs/nav-sdk.md`, `nav/NavCoordinator.kt` |
| Recálculo automático al salir de la línea | SDK + recálculo interno OSM | *hecho* · `docs/route-line.md`, `core/OsmRecalc` |
| Perfiles de routing (Road Fast/Fun, Match, Offroad E/M/H, 4x4, truck) | ONROAD: SDK, 4 `RouteType` (peajes/autovías); OFFROAD: BRouter o Valhalla | *parcial*: sin niveles offroad, 4x4 ni camión |
| **Routing offline en el dispositivo** (DMD Router on-device) | BRouter en el proceso para OFFROAD; ONROAD = SDK online | *parcial*: datos empujados por banco · `docs/osm-routes.md`, Todo E14 |
| Búsqueda de direcciones offline | no existe: Places online; con carta OSM el texto escrito se queda en Places | *parcial* · `docs/poi-offline.md` |
| Búsqueda de POI offline (gasolina/comida/alojamiento) | D3: chips en el `.map` de mapsforge | *defectuoso*: no ve áreas ni POI sin nombre · Todo E1 |
| Aviso off-track y dirección contraria sobre la línea | `TrackGuard` (D1) | *hecho [hardware]* umbrales · `docs/map-tracks.md` |
| Próxima curva con distancia/ángulo desde track | `CurveAhead` (T2.6) sobre la carretera | *hecho* · `docs/route-line.md` |
| Turn-by-turn **desde un track sin convertir** | `TrackGuide` + «Seguir» | *hecho [campo]* · `docs/map-tracks.md` |
| GPX recorder (grabar la ruta y re-grabarla) | no existe | *descartado* §5 (historial/estadísticas) |
| Voice notes (waypoint hablado) | no existe | *aplazado* (Todo Fase D) · §3.3 |
| Route Repair | `RouteRepair` (b13) | *hecho* · `docs/route-repair.md` |
| GPX multi-fichero, mostrar/ocultar/invertir, estilo por fichero | capas de tracks (D5): varias visibles, estilo `TrackStyles`, invertir | *hecho [campo]* · `docs/map-tracks.md` |
| Adjuntos PDF/fotos a un GPX | no existe | *pendiente* · coste M, valor bajo para un solo rider |
| Sincronización HUB (carpetas, web, backups) | no existe, y **no hay backend** | *descartado* §5/§6 (no hay servidor que mantener) |

### 2.2 Carta y map rendering

| Función DMD2 | KoveNav | Estado / evidencia |
| --- | --- | --- |
| Catálogo mundial offline (300+ cartas, temas claro/oscuro) | T4.1: carta OSM mapsforge, extracto CYL + catálogo por zonas | *parcial* · `docs/offline-maps.md`, T4.1-P1..P7 |
| Hillshading y curvas de nivel | no existe (mapsforge las pinta **si la carta las lleva**) | *aplazado* (Todo Fase D: necesita DEM) |
| Satélite online encima | Google satélite (SDK); ortofoto PNOA en la carta OSM | *hecho [campo]* |
| Capas meteorológicas en el mapa (temp/lluvia/viento) | no existe: tiempo **en ruta** (Open-Meteo, pasos de puerto) | *parcial* · `docs/weather.md` |
| Controles de render (clases de vía, etiquetas, POI, idioma, escala de texto) | no existe: el tema de mapsforge es fijo | *pendiente* · coste M (ver §3.4) |
| Tarjetas overlay arrastrables y bloqueables | no existe: bandas medidas y fijas (norma dura 4) | *pendiente* · coste M, choca con la norma 4 si se hace mal |
| Capas topográficas nacionales (US Topo, IGN FR, ZM50…) | no existe; el MTN del IGN sale por WMTS | *pendiente* · Todo E16 |
| Capa de satélite Esri/Maxar encima | ortofoto PNOA (España) | *hecho [campo]* |

### 2.3 Avisos y seguridad

| Función DMD2 | KoveNav | Estado / evidencia |
| --- | --- | --- |
| Radares de velocidad con iconos y normas por país | `RadarWatch` + `RadarStore` (fijos en ruta) | *parcial*: sin radares de tramo (Todo E6) ni normas por país |
| Umbrales de velocidad propios + salidas de aviso por aviso | `SpeedAlert` (T2.6): exceso sobre el límite, con guía | *parcial*: sin umbral propio · Todo E11 |
| Curvas peligrosas | `CurveAhead` (T2.6) | *hecho* |
| Avisos meteorológicos y de incendio en ruta | AEMET (España) | *parcial*: solo España · `docs/aemet-alerts.md` |
| Módulos por país (PT avisos, Pla Alfa, FR Vigilance + **ZFE moto**, AU fires) | no existe | *pendiente* coste M por país; ZFE moto = dato niche FR |
| **Rider Reports** (peligros comunitarios con caducidad y «still there/gone») | no existe | *bloqueado*: necesita backend + comunidad (§3.5) |
| **Improve the Map** (encuesta OSM surface/tracktype desde el manillar) | no existe | *pendiente* coste M, **sin backend** (OAuth OSM) · §3.6 |
| SOS / caída | `FallDetector` + `SosService` (30 s, cancelación, contactos) | *hecho [campo]* · `docs/fall-sos.md` |
| Notificaciones y llamadas del móvil | servicio de accesibilidad + notificaciones | *hecho* · contestar llamadas *descartado* §5 |
| iPhone ANCS | no aplica (app Android) | *n/a* |

### 2.4 Comunidad, eventos y vida en ruta

| Función DMD2 | KoveNav | Estado / evidencia |
| --- | --- | --- |
| Riding groups (posiciones en vivo, invite link) | no existe | *descartado* §5/§6 (D6 grupo+PTT+LoRa) |
| Group push-to-talk (voz de grupo, handset USB) | no existe | *descartado* §5/§6 |
| LoRa group ride (radio propia del dispositivo) | no existe, no hay radio | *imposible* sin hardware DMD |
| Trip sharing (enlace vivo + diario de viaje) | no existe | *pendiente* coste L (backend) · §3.7 |
| DMD Events (inscripciones, track+roadbook al empezar, live event) | no existe | *pendiente* coste L (backend) |
| HUB planner web + sync | no existe | *descartado* §5/§6 |
| Discover / Signature Tracks / comunidades | no existe | *descartado* (comunidad) |

### 2.5 Cockpit, mandos y perfiles

| Función DMD2 | KoveNav | Estado / evidencia |
| --- | --- | --- |
| Home dashboard configurable (2 layouts, 19 filas) | no existe: menú principal por tarjetas fijas | *pendiente* coste M · valor medio |
| Roadbook OpenRally + PDF, paneles configurables, sesiones | T4.2: tira, PDF y roadbook desde la ruta | *parcial*: sin odómetro ni zonas · `docs/roadbook.md`, Todo E15 |
| Mandos múltiples (Remote 2/3/4, volante, handset USB) | mando del manillar Kove (BLE) + anillo | *hecho*: un mando propio, no genérico |
| Mandos genéricos Bluetooth (HID) | no existe | *pendiente* coste M · valor bajo (el rider tiene Kove) |
| OBD2 / TPMS / Power Box / BMW Sync Box | no existe | *descartado* §5/§6 |
| Cámaras de acción (GoPro/Insta360/DJI) | no existe | *descartado* §5 |
| Perfiles de rider (6, setup por vehículo) | no existe: un setup + modo Día/Noche/Auto | *pendiente* coste S-M |
| Backups en la nube | no existe | *descartado* §5 |
| Open-with (recibir GPX/PDF/lugares, enviar lugares a otras apps) | `ShareImportActivity` (GPX/KML/GeoJSON, enlaces Maps, `geo:`, texto) | *hecho*; `/maps/dir/` mal leído (Todo E3); **enviar** lugares, Todo E13 |
| APIs publicadas (GPX extension `dmd:`, location links, LoRa) | no existe backend ni radio | *n/a* / ver §3.6 |

### 2.6 Lo que KoveNav tiene y DMD2 no (simetría del análisis)

Un hueco solo se mide en las dos direcciones; esto es lo que **no** se puede comprar en DMD2:

1. **Integración con el manillar de una moto concreta** (BLE Kove 800X, teclas del puño pintadas
   en la TFT con regla «una superficie, una puerta, una clave, un anillo»): DMD2 requiere su
   hardware o mandos genéricos; nuestra puerta es del rider, no del catálogo.
2. **Pintado en la TFT de la moto con overscan medido** (`core/TftVisibleArea.kt`, norma dura 10):
   DMD2 pinta en **su** pantalla; nadie más publica los insets del chrome del firmware.
3. **Carta OSM pintada en la TFT de serie** (T4.1-P5) y espejo de cámara móvil→TFT: en DMD2 la
   TFT es su tablet; la nuestra es la pantalla de la moto.
4. **Reglas de estado puras y testeables en JVM** (869+ tests): DMD2 no publica suite ni reglas;
   cada regla de layout/estado de KoveNav vive en `core/` con test (norma dura 3).
5. **Bandas medidas, no presupuestadas** (norma dura 4): DMD2 documenta tarjetas arrastrables;
   nosotros medimos muros del SDK y bandas reales con `onGloballyPositioned`.
6. **Tiempo en ruta con pasos de puerto** (Open-Meteo) y **aviso de autonomía con repostaje en
   ruta**: DMD2 tiene weather layers y Auto POIs, pero no el cruce tiempo-pasos-autonomía.
7. **Biblioteca de rutas propia con round-trip verificado** (`RouteLibrary`, ★, renombrar/borrar):
   DMD2 lo tiene **sólo vía HUB** (suscripción).
8. **SOS con detección de caída y cuenta atrás cancelable** sin backend: el «Help Me» de DMD2
   depende de HUB/grupo.

### 2.7 Listado de funciones que faltan (2026-12-31)

Comprobadas en el código. **E1–E3 son defectos** de funciones que se daban por hechas.

**A. Con tarea en `Todo.md`, Fase E**

| función DMD2 | qué falta hoy en KoveNav | tarea |
| --- | --- | --- |
| Auto POI / búsqueda offline | sólo POI de nodo con nombre; la búsqueda de pistas offroad no devuelve nada | E1 |
| Saltar waypoint, progreso de ruta | las paradas pasadas se re-envían al recalcular | E2 |
| Recibir rutas de Google Maps, KMZ | `/maps/dir/` importa el centro de la vista; sin KMZ | E3 |
| Buscar por coordenadas | sólo Places | E4 |
| Velocidad, altitud y rumbo en pantalla | sólo el velocímetro del SDK con guía | E5 |
| Cámaras de velocidad media | sólo radares fijos | E6 |
| Guía de carril y maniobra siguiente | en la TFT sólo el giro actual | E7 |
| Auto POI a lo largo de la ruta, sin cobertura | POI en la línea sólo con Places | E8 |
| Navegar al inicio o a un punto de la track, progreso | no existe | E9 |
| Waypoints de la track con nombre | se descartan al importar | E10 |
| Umbral de velocidad propio | sólo exceso sobre el límite | E11 |
| Búsquedas recientes | no existe | E12 |
| Guardar un sitio y enviarlo a otra app | ★ sólo en resultados; no se comparte | E13 |
| Descarga de datos de routing | los empuja el banco | E14 |
| Odómetro de roadbook, zonas de velocidad | no existe | E15 |
| Mapas topográficos nacionales | no existe | E16 |
| Aviso de mapa offline desactualizado | no existe | E17 |
| Evitar zonas («My Avoids») | no existe | E18 |

**B. Descartado o aplazado antes: pide aprobación del rider para ser tarea**

| función DMD2 | por qué está fuera |
| --- | --- |
| Grabar track, estadísticas, trip computer | `Todo.md` §5 |
| Notas de voz | Fase D: nicho (§3.3) |
| Relieve y curvas de nivel | Fase D: necesita DEM |
| Capas de tiempo e incendios sobre el mapa | sin teselas; los avisos AEMET cubren parte |
| Dashboard, tarjetas arrastrables, controles de render | UI grande, poco valor |
| Perfiles de rider | una sola moto |
| Reanudar el seguimiento solo | el rider eligió `◎` (`core/FollowPause.kt`) |
| Norte arriba | el campo del 2026-12-26 pidió heading-up |
| Improve the Map (OSM) | Fase D: nicho (§3.6) |

**C. Menor, sin tarea:** medir distancias y línea directa; destino desde una foto (EXIF); nombre de
la vía actual sin guía; importar TCX/FIT/ITN/CSV; Plus codes y UTM; carpetas y orden de GPX;
colorear la track por pendiente o velocidad y marcas de km; cronómetro y validación WPM del
roadbook; controles de música (hoy sólo «sonando»); zonas offline fuera de España; búsqueda de
direcciones offline (no hay geocodificador).

**D. No aplica:** pide servidor (grupos en vivo, PTT, eventos, trip sharing, HUB, Rider Reports,
Community Ways, backups), hardware DMD (LoRa, mandos propios, OBD/TPMS/Power Box/BMW, cámaras) o
no lo permite la plataforma (llamar desde la app, ANCS de iPhone).

## 3. Los huecos que importan, en profundidad

Cada hueco: qué hace DMD2, por qué no lo tenemos, viabilidad **en nuestra pila**, coste estimado
(S/M/L = días de trabajo concentrado), riesgo y recomendación. Los costes son estimaciones de
atasco (una persona, con el repo y las normas duras), no compromisos.

### 3.1 Routing offline en el dispositivo — **L**, recomendación: **no ahora**

> **2026-12-31:** hecho después para OFFROAD con BRouter (T4.4); falta la descarga de datos en la
> app (Todo E14). El texto de abajo es el análisis anterior.

DMD2 calcula rutas enteras en la tablet (router propio) con perfiles moto/4x4. Nosotros: SDK
(online) + Valhalla (online). Un router offline real exige un motor en el dispositivo
(GraphHopper/Valhalla offline o BRouter): +60–150 MB de datos de red por zona, extracción de
superficies, y un perfil de moto que mantenernos nosotros. **Alternativa barata y alineada con lo ya
hecho**: biblioteca de corredores precomputados (los GPX del rider + `RouteRepair`) y recálculo
OSM online con cache de los últimos tramos. Riesgo de hacerlo mal: un router offline mediocre
avisa peor que ninguno. **Recomendación**: dejar en `Todo.md` como T5.x con dependencia explícita
«decisión de cartografía offline (§6)»; no programar sin aprobación.

### 3.2 Turn-by-turn desde un track sin convertir — **hecho (G1–G3)** vía geometría pura, no Valhalla

> **2026-12-31:** el texto de abajo es el análisis anterior; lo hecho está en `docs/map-tracks.md`
> y lo que queda (ir a la track, km restantes) es Todo E9.

DMD2 lee la línea y extrae instrucciones. Nosotros ya tenemos el 80 %: `OsmRoute` convierte
paradas/carretera vía Valhalla y `OsmGuide` guía; lo que falta es invocar esa conversión cuando el
rider carga un track y pulsa «Seguir» **sin** ruta del SDK. Coste M (puerta nueva + log + regla
pura). Riesgo: Valhalla online sigue siendo dependencia; en offline no hay guía (como hoy).

### 3.3 Voice notes — **S**, recomendación: **sí, barato**

> **2026-12-31:** quedó aplazado en `Todo.md` Fase D (grupo B de §2.7).

Waypoint hablado guardado donde el rider está: grabación corta + transcripción opcional +
`RouteOps.appendWp`. Sin backend. Valor real para el rider (anotar «puerta cerrada» sin parar).
Depende de micrófono y permisos; la TFT no lo pinta. **Recomendación**: cola de lotes pequeños.

### 3.4 Controles de render de la carta — **M**, recomendación: **parcial**

DMD2 deja elegir clases de vía/etiquetas/POI/idioma/escala **por perfil**. En mapsforge esto es
cambiar `rendertheme`/estilo en runtime: posible, pero cada variante es una carta mantenimiento
(propio o de BBBike). Coste M; valor medio. **Recomendación**: sólo lo que ya nos duele (p. ej.
etiquetas ilegibles de noche) como token del tema (`docs/design-tokens.md`), no un panel entero.

### 3.5 Rider Reports — **L**, recomendación: **no**

Es un producto de red: backend de reportes con caducidad, moderación «still there/gone», y masa
crítica de riders para que tenga valor. Sin comunidad, un reporte que nadie ve es un bug. **No
programar**; si el rider quiere compartirla con amigos, lo barato es un canal externo (grupo de
WhatsApp/Telegram), no la app.

### 3.6 Improve the Map (OSM) — **M**, recomendación: **sí, cuando la carta OSM sea la carta**

DMD2 encuesta surface/tracktype/width desde el manillar y lo envía con la cuenta OSM del rider,
sin backend propio. Nosotros podemos igual: OAuth OSM + API de changesets, **sin servidor nuestro**
(el token vive en el dispositivo). Encaja con la identidad OSM (carta OSM en móvil y TFT) y con la
norma de puertas con log. Coste M (panel de preguntas, revisón, undo 12 h como hace DMD2 es
opcional). **Recomendación**: post T4.1, cuando la carta OSM sea la que el rider usa de verdad.

### 3.7 Trip sharing — **L**, recomendación: **no**

Enlace vivo + diario = backend + almacenamiento + moderación. DMD2 lo cobra en HUB. Para un solo
rider el valor es social, no de navegação; si algún día hay servidor (p. ej. para eventos), este
hueco vuelve solo. **No ahora.**

### 3.8 Roadbook OpenRally (T4.2) — **M**, recomendación: **desbloquear con ficheros**

> **2026-12-31:** hecho con el ejemplo oficial (`docs/roadbook.md`); queda Todo E15.

Seguimos bloqueados por **no tener un roadbook de ejemplo** (formato OpenRally y PDF clásico).
Con un fichero real en `tmp/` el parser y la tira pintada (Compose en móvil y TFT) son M. El
roadbook es la función que más se acerca a la identidad rally de DMD2 y la que más valor añade a
la TFT. **Recomendación**: pedir al rider un roadbook real (club/evento) antes de tocar código.

### 3.9 Home configurable — **M**, recomendación: **no ahora**

Dos layouts de seis filas es un framework de UI. El menú por tarjetas actual cubre las puertas del
rider; el valor de DMD2 aquí es para gente con muchos accesorios (TPMS/OBD/Power Box) que nosotros
descartamos. **No ahora**; si algún día entran tejas nuevas, la carta de tejas derecha ya es el
embrión.

## 4. Techos de plataforma (aplican igual a DMD2)

- **Llamar/contestar desde la app**: Android no concede `CALL_PHONE` a apps normales; DMD2 sólo lo
  hace porque su tablet tiene pila telefónica propia (HFP/eSIM). Nuestra decisión §5 se sostiene.
- **Radio LoRa / radio propia**: hardware DMD; sin él, «LoRa group ride» es imposible en cualquier
  app Android.
- **GPS de alta tasa en background con pantalla apagada**: los dos dependemos de la pila de
  Android; la TFT de la moto es la que sufre el corte (lección del banco: la puerta se lee
  `Asleep`).
- **Cartas offline con POI y contornos**: el techo lo pone el formato `.map` de mapsforge (2D
  cenital, sin 3D — decisión del rider 2026-12-28), no la app.

## 5. Orden propuesto (propuesta, requiere aprobación del rider)

El orden vigente es el de `Todo.md` **Fase E** (E1–E3 primero: son defectos). El orden anterior
(roadbook, carta OSM, guía desde track) ya se ejecutó. El grupo B de §2.7 no se programa sin
aprobación explícita.

## 6. Decisiones abiertas del rider

1. ¿Se aprueba alguna función del grupo B de §2.7 (grabación, notas de voz, relieve…)?
2. ¿Hay un roadbook propio (club o evento) para probar el hecho con el ejemplo oficial?
3. ¿Algún día hay servidor (eventos/trip sharing) o la app sigue sin backend? Hoy: sin backend.
4. E14: el perfil moto-caminos de BRouter sólo está en el móvil; hay que versionarlo.

*Este documento no cambia código. Las tareas viven en `Todo.md`, Fase E.*