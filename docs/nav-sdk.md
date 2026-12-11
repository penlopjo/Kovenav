# Qué pinta la app y qué pinta el Nav SDK (medido en el teléfono, 1080x2400)

La app pinta sus superficies (pill, chips, cartas, tejas, franja, línea de ruta, velocímetro,
pines) desde la mesa de `docs/design-tokens.md`. **La superficie de búsqueda (pill, chips, resultados)
 sólo existe con la carta vacía** ([SearchRules], `docs/map-ui.md`), así que guiando la app pinta la
franja, la línea, la carta de ruta y las tejas, y no pinta búsqueda. **Las teselas del mapa y las cartas de guía del
SDK no son de la app**, y `StylingOptions` no da puerta para ellas.

## Maniobras para la TFT

El móvil y la ventana SDK de la TFT piden al SDK sus propias tarjetas. Con el móvil apagado, el panel
pintado de la TFT lee `KoveState.tbt`. El SDK entrega las
maniobras a `StepsDataService` mediante un servicio enlazado y `Messenger` (`MSG_NAV_INFO`), registrado
con el paquete y el nombre completo de la clase. El resultado del registro se anota en el log `steps` y
se retira al parar la guía. Las actualizaciones de tiempo y distancia del destino llegan por otro
listener, por lo que ver la llegada no confirma que lleguen las maniobras. Falta validar la recepción
y la presentación en la TFT física. Cuando el SDK entrega su imagen de maniobra, el panel usa esa
flecha; si no está disponible, utiliza el glifo de la aplicación.

## Lo que `StylingOptions` (8.1.0, medido con `javap`) expone

- Sólo colores de tema (primario y secundario de día y de noche), letras, tamaños y tipos de letra
  de la cabecera, iconos de maniobra, y el color de carril recomendado. **No hay knob para el
  fondo de la carta, el footer, la carta de ETA, la franja de viaje ni las teselas.**
- `primaryDayModeThemeColor` / `primaryNightModeThemeColor` tiñen **a la vez** la línea de ruta y
  la carta cabecera de guía: con el amarillo de CRTDRD la cabecera es amarilla de día **y** de
  noche (medido: 69 % de la banda de arriba), así que sus letras e iconos tienen que ser
  `CartBrownDark` en los dos modos (10,6:1). Las letras blancas del SDK sobre esa carta midieron
  1,3:1, y la tinta blanca nocturna `pal.ink` de la app midió 1,7:1. Secundario es marrón
  (`TrailBrown`). En la ventana SDK de la TFT, las instrucciones y la distancia de la cabecera
  amarilla usan negro (`GuidanceArrowInk`); la tarjeta secundaria conserva el estilo del SDK.
- `setForceNightMode(FORCE_DAY / FORCE_NIGHT)` es la **única** puerta que mueve la carta del SDK
  con `🌙`: dejado en `AUTO`, la carta del SDK sigue la hora del lugar, no la bandera de la app, y
  `🌙` pintaba letras que no cuadraban con la carta. El estilo es imperativo, así que
  `applyGuidanceStyle()` en `MapPreviewActivity` se re-aplica en cada emisión de `nightMode`
  (`repeatOnLifecycle(STARTED)` en `onStart`).
- `setTripProgressBarEnabled(false)` es una **petición**: el SDK conserva una franja en su footer
  (azul `#0420D2` de día, cian `#00BEF3` de noche). La franja marcada es la
  `GuidanceProgressStrip` de la app (cian hasta el rider, una marca por `●` `🏁` `⛽` `📷`), y la
  franja del SDK no lleva marcas.
- Las teselas de Google en el modo nocturno del SDK miden `#404B65` (gris azulado), no `#222222`:
  la carta oscura de la app pinta encima, y la amarilla de la ruta pinta sobre las dos. **Ningún
  token, doc o script afirma nada de las teselas.**

## Las dos cartas del SDK son paredes medidas

La app no las dibuja ni puede moverlas, así que la única puerta es **medirlas** en el layout del
`NavigationView` (`wireSdkBandWatcher` / `unwireSdkBandWatcher`): la carta de indicaciones llena
arriba hasta `MapTopBand.SLOT_SDK` (`trip_pager_container`), y la de tiempo/llegada empieza en
`MapBottomBand.SLOT_SDK` (`nav_sheet_content`, y la vista sin id se busca por la etiqueta de
accesibilidad `min`). La sonda una sola vez por guía escribe
`sonda del panel SDK: panel <clase> h=N vis=N · eta <clase> h=N vis=N`.

Medido (1080x2400, guiando): el panel de indicaciones llena hasta **515 px**, la carta de
tiempo/llegada empieza en **2064 px**, y el raíl de la línea de ruta entre las dos paredes es de
**535 dp**. La carta de radar y la línea de la app pintan **entre** las dos.

- La carta de radar **de la app** (`PhoneGuidanceCards.RadarCard`) y la del SDK no se solapan; la app cuelga
  su carta debajo de la ranura `KoveSize.SDK_TOP` (64 dp).
- La aritmética de las bandas, la sonda y el `LaunchedEffect` del log están en
  `docs/route-line.md`; la comprobación de campo, en `docs/testing.md`.
- `tools/palette-audit.ps1` es la herramienta que midió estos números (colores top N, zona de un
  color, recortes, sin PIL).

## El re-ruteo del SDK y `navRunning` (medido 2026-11-27)

`Route status:` se registra **tal cual** (`NavCoordinator`), y el SDK la emite en cada
re-ruteo suyo: `ROUTE_CANCELED` y detrás `OK`. La rama de cancelación pone `navRunning` a false
(la guía se paró) y la rama de `OK` arranca la guía si no corría. El SDK re-rutea solo
(un `Calcular` guiando, un `🛣` que pide variantes, una parada añadida), y si el `OK` no
re-afirma `navRunning`, la app se queda guiando con la bandera false.

Medido en `pbf6aeyp5p4dxss4` el 2026-11-27 con 1 parada y la guía en marcha
(`tmp/field/2026-11-27-b2-guiando/`): 00:41:28 y 00:49:18 dan `ROUTE_CANCELED` + `OK`, y la
columna del teléfono quedó con **6 tejas** (sin `■`), `Parar la guía` no estaba en el árbol, la
carta de giros no se pintó, `banco del anillo` (`DEBUG_TFT_RING` con `-n`) mostró
`claves del dueño en frente: N ◎ + − 🗺 🛣 card-start card-clear card/calc way-del::…`
— **sin `■`** — y el panel pintado decía `pintado: ruta: planificando` mientras la guía corría.

La rama `OK` re-afirma `navRunning` y escribe el cambio, en las palabras del rider:
`guía: la guía sigue: el SDK dijo OK tras el re-ruteo, así que `navRunning` vuelve a true y
`■` está en la columna`. Con el arreglo, la columna vuelve a 7 tejas, `■` queda en el slot 6
en rojo (124,110,105 en `screens/phone.png`), `banco del anillo` lee
`N ◎ + − 🗺 🛣 ■`, y el panel pintado dice `pintado: ruta: guiando`
(`tmp/field/2026-11-27-b2-guiando-fijo/notes.txt`).

`Calcular` **no** arranca la guía: la tanda son 4 sondas, cada sonda es un `setDestinations`
del SDK, y `sweepStep` termina con `computeRoute` sólo `if (KoveState.navRunning.value)`.
La carta de la app se cierra al arrancar la guía, así que una tanda que arranca guidance
cierra la carta; eso es lo que midió `tmp/field/2026-11-27-b1-calc-tandas/notes.txt`
(2a tanda: `la tanda de rutas ya está en curso`, `Panel de rutas off`, `Calcular` fuera del árbol),
y por eso B1 no está cerrada.
