# Qué pinta la app y qué pinta el Nav SDK (medido en el teléfono, 1080x2400)

La app pinta sus superficies (pill, chips, cartas, tejas, franja, línea de ruta, velocímetro,
pines) desde la mesa de `docs/design-tokens.md`. **La superficie de búsqueda (pill, chips, resultados)
 sólo existe con la carta vacía** ([SearchRules], `docs/map-ui.md`), así que guiando la app pinta la
franja, la línea, la carta de ruta y las tejas, y no pinta búsqueda. **Las teselas del mapa y las cartas de guía del
SDK no son de la app**, y `StylingOptions` no da puerta para ellas.

## Lo que `StylingOptions` (8.1.0, medido con `javap`) expone

- Sólo colores de tema (primario y secundario de día y de noche), letras, tamaños y tipos de letra
  de la cabecera, iconos de maniobra, y el color de carril recomendado. **No hay knob para el
  fondo de la carta, el footer, la carta de ETA, la franja de viaje ni las teselas.**
- `primaryDayModeThemeColor` / `primaryNightModeThemeColor` tiñen **a la vez** la línea de ruta y
  la carta cabecera de guía: con el amarillo de CRTDRD la cabecera es amarilla de día **y** de
  noche (medido: 69 % de la banda de arriba), así que sus letras e iconos tienen que ser
  `CartBrownDark` en los dos modos (10,6:1). Las letras blancas del SDK sobre esa carta midieron
  1,3:1, y la tinta blanca nocturna `pal.ink` de la app midió 1,7:1. Secundario es marrón
  (`TrailBrown`).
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
**535 dp**. La carta de giros, la de radar y la línea de la app pintan **entre** las dos.

- La carta de giros **de la app** (`PhoneGuidanceCards`) y la del SDK no se solapan; la app cuelga
  su carta debajo de la ranura `KoveSize.SDK_TOP` (64 dp).
- La aritmética de las bandas, la sonda y el `LaunchedEffect` del log están en
  `docs/route-line.md`; la comprobación de campo, en `docs/testing.md`.
- `tools/palette-audit.ps1` es la herramienta que midió estos números (colores top N, zona de un
  color, recortes, sin PIL).
