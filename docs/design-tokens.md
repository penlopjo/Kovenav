# Mesa de diseño (el teléfono y la pantalla de la Kove leen una sola tabla)

`ui/theme/KoveDesign.kt` es **la** tabla. Todo lo que se pinta en las dos superficies sale de
ella: un radio, una letra, un cuadrado de 44 dp o un margen del panel **sólo pueden definirse
una vez**, y las dos superficies no pueden llevarse mal.

## Qué hay en la tabla

- Formas (`KoveShape`), espacios (`KoveSpace`), trazos (`KoveStroke`), elevaciones (`KoveElev`),
  tamaños de control (`KoveSize`) y scrolls (`KoveScroll`), y la escala de letras (`KoveSp` +
  `KoveType`).
- Todo es `Float`: Compose lee `KoveShape.CARD.dp` / `KoveSp.CARD.sp`, y el panel de la Kove lee
  `skin.dpf(KoveShape.CARD)` / `skin.sp(KoveSp.CARD)`, así que una distancia entra en las dos
  pantallas. La escala de densidad del panel multiplica cada token por `skin.scale`.
- La `Typography` y las `Shapes` de Material se construyen a partir de la misma tabla, y un valor
  `KoveShape`/`KoveSp` se escribe en un solo sitio.

## Un solo color, y la noche no es el modo oscuro del sistema

- Un solo palette (`KovePal` para Compose, `KovePalInt` para el panel), mandado por
  `KoveState.nightMode`, **no** por el modo oscuro del sistema: `KoveNavTheme` toma `nightMode`
  como bandera de oscuro, las superficies del teléfono leen `LocalKoveNight` (`kovePalNow()`), y
  el panel lee `pal(night)`.
- El palette es el de **CartoDroid** (`values/color.xml`): marrón `#977D66` (`colorPrimary`),
  marrón oscuro `#503321` (`colorPrimaryDark`, la tinta sobre el amarillo), cian `#00BEF3`
  (`colorAccent`, el enlace) y `#0099CC` (`DARKCYAN_SELECTED`, el relleno de una fila
  seleccionada), paneles gris oscuro `#222222` con letras blancas y la hairline `#AAFFFFFF`
  (`SEPARATOR`), y amarillo `#FFFF00` (`FLASH_COLOR`, la línea de navegación) como color de
  atención.
- La ruta es la carretera amarilla sobre la caja negra
  (`NAVIGATIONLINE_STROKE_COLOR_TOP`/`_BOTTOM`, 8/14 dp = `KoveStroke.ROUTE`/`ROUTE_CASING`), y
  el trail es el gris de `disabled_text`: **no se pinta azul Google en ningún sitio**.
- `KoveElev` es 0 (CartoDroid es plano, la hairline es el borde), los radios son 12/16/4 dp
  (`rounded_background`/`rounded_top`/`handle_background`), la cabecera de sección es 18 sp en
  mayúsculas (`UserFormPagerTitleStrip`, vía `KoveType.head`), y la barra de estado es `#222222`
  con letras blancas (`themes.xml` + el `SideEffect` de `KoveNavTheme`).
- **Un color nuevo sale de `ui/theme/Color.kt`, nunca de un literal.**
- Las flechas de guiado sobre amarillo usan `GuidanceArrowInk` (negro), tanto la imagen del SDK
  teñida como el glifo alternativo, en el teléfono y en la cabecera propia de la TFT.

## La transparencia de las cartas es la carta sin cuerpo, y la fila vive en Ajustes

- `KovePanelAlpha` es la mesa (`MAX 80`, `STEP 10`, `DEFAULT 0`, `CRTDRD_DAY 56`,
  `CRTDRD_NIGHT 20`), y `panelFill` escribe el alfa del **relleno** de la carta: **0 % es la carta
  opaca**. Las dos cartas de CartoDroid (`#7000` de día = byte de alfa 112, `#CC222222` de noche =
  byte 204) son **posiciones del slider**, no el estado 0: la fórmula vieja
  `base.alpha * (1 - t/100)` dejaba una carta translúcida en 0 %, y el rider lo midió en el
  teléfono.
- La fila `Transparencia de las cartas` vive en **Ajustes** (`ajustes/panel-alpha`,
  teléfono-único, **trasladada** de *Conexión con la moto*, nunca duplicada), y la carta del
  teléfono y la carta pintada de la Kove leen la misma Flow.
- **Sólo el relleno de la carta desvanece**: la tinta, la hairline, el anillo y los acentos
  conservan su cuerpo. `PanelAlphaTest` fija la mesa en **bytes de alfa** (255, 230, 51, 112,
  204), la unidad con la que pintan el canvas y Compose.
- El paso de `●` es la puerta de **un paso** y vive en la mesa: `KovePanelAlpha.stepUp` sube 10 y
  en el techo 80 vuelve a 0. El `remoteUiTarget` del slider llama a `stepUp`, así que el móvil, el
  anillo de la TFT y la JVM leen la misma regla (`PanelAlphaTest`: 0→10, 30→40, 70→80, 80→0).
- **Medido en el teléfono (2026-11-27, 1080x2400, `tmp/field/2026-11-27-panel-alpha-0`,
  `tmp/field/2026-11-27-panel-alpha-80-map`)**: el slider del móvil cae en pasos de 10 exactos
  (10, 20, …, 70, y el techo 80 en el centro del riel derecho); cada cambio escribe la línea de la
  puerta (`carta: la transparencia de las cartas queda en N % (0 es la carta opaca; 80 deja la
  carretera casi entera detrás)`). Al 0 % la zona de la carta es `#000000` al 60,2 % (el mapa no se
  ve a través, solo las esquinas redondeadas). Al 80 % el dominante es `#C4C0B7` = `#F5F0E5` · 0,8,
  o sea el alfa 51/255 de `panelFill(CardLight, 80)`. El acento `#00BEF3` (1,6 %) no desvanece.
- La comprobación de mesa (sin bici) está en `docs/testing.md`.

## El anillo de foco es el amarillo de flash de CartoDroid

- El anillo es `CartYellow` (`FLASH_COLOR` `#88FFFF00`, `RingDay`/`RingNight`): la carta es oscura
  en los dos modos, así que el amarillo lee 19,6:1 sobre ella. `KovePal.ring` / `KovePalInt.ring`
  es la mesa, y `RemoteUiCompose.remoteUiRing` y `TftPanelRing.paintRing` la leen (el panel
  repinta sus pinturas en cada pasada de anillo).
- En la TFT, ventana SDK y pintado comparten el mismo anillo: sus límites y controles registrados
  se recortan por la banda medida y las franjas configuradas, incluidos los laterales. El dueño de
  las teclas sigue siendo el teléfono despierto y la TFT dormida; falta comprobarlo en la moto.

## Superficies compartidas

- `koveSurface`, `koveCard`, `KoveSectionCard`, `KoveTileShell`, `KoveChipShell`,
  `KoveStatusChip`, `KovePillField` (todas en `ui/KoveStyle.kt`). Un panel, teja o chip nuevo
  **tiene que pasar por estas puertas**, no por un `.background(..., RoundedCornerShape(14.dp))`
  escrito a mano.
- **La carta de telemetría** (A35, `Bat`/`Aut`/`Comb`, **compacta** y en el **borde de abajo a la derecha**)
  entra por la misma puerta, **sin rótulo** (la regla del rider del 2026-11-27: la carta son las tres filas):
  `TelemetryCard` del teléfono es `Modifier.koveCard()` + `KoveType.meta` monoespaciado, y la carta pintada es
  `skin.Card(KoveShape.CARD, KoveStroke.HAIR, KoveSpace.PAD)` de `TftPanelSkin`, con las filas en `KoveSp.META`.
  Ambas cartas se ajustan al ancho de sus filas, con el mismo `KoveSpace.XS` y fuente monoespaciada: un
  ancho fijo de 80 dp recortaba `Aut 393 km` y `Comb 0,0 l` en la TFT. No hay literal de radio, de tamaño
  ni de color (`tools/palette-audit.ps1`, `tools/token-sweep.py`).

## Las cartas de Ajustes: orden de la forma y letra del estado

- **Ajustes se lee en tres bloques, de arriba abajo** (`PhoneUi` los pinta en este orden): el
  **estado** (carta del enlace con la moto y la TFT, moto del BLE de control, radares, permisos), las
  **reglas** (tipo de ruta, caminos legales, telemetría de la carta, POI de la línea, transparencia,
  encaje del espejo) y, **al final**, las atribuciones (`PhoneUiSettingsTail`). El final va al final a
  propósito: la licencia se abre para leerla, no para guiar. El registro ya no vive en la forma: tiene
  pantalla propia (`PhoneUiLogScreen`, puerta `Registro` del menú), y `Ver todo` del log sigue siendo el
  primer peldaño de la escalera de escapes (`menuEscape` en `PhoneUi`).
- **Una carta lleva la letra del estado, nunca la letra del resumen**: la línea que cambia cuando el
  estado cambia (`census`, `RouteFamily.labelOf`, `Telemetry.stateLine`, `RouteLine.kindsLabel`,
  `MirrorPathGate.modeLine`, `Transparencia $alpha %`), y nada más. La explicación de la puerta vive en
  el comentario del código y en `docs/`: la carta se lee con guantes y a 60 km/h. La leyenda de la
  tabla de vías está en `core/RouteFamily.kt`, los topes del raíl en `docs/route-line.md`, y las dos
  posiciones de CartoDroid (56 % de día, 20 % de noche) en `KovePanelAlpha`.
- Reordenar **no** cambia claves ni palabras del rider: `MAIN_CENSUS`, `MAIN_SHARE_LOG`,
  `MAIN_LOG_EXPAND`, `MAIN_LOG_CLEAR` siguen siendo teléfono-único, y `tools/ring-keys.ps1` sigue sin
  escanear los ficheros de menú (`ui/PhoneUi*.kt`).

## La flecha del rider en la línea es la mesa, no un disco pintado

- La marca del rider en la línea de la izquierda es `KoveSize.ARROW` (= `MARK_R` dos veces, **18 dp**), un
  token de la mesa: el canvas del teléfono (Compose `Path`) y el canvas pintado del panel (`android.graphics.Path`)
  escalan **el mismo cuadrado**, y `PositionArrowTest` lo fija. La flecha es el chevron de
  `core/PositionArrow.kt` (punta arriba, alas que llegan a los dos bordes del cuadrado), pintado en `pal.accent`
  (el cian de CartoDroid) con la **punta en la cabeza del relleno**, así que sube por el raíl con la ruta.
- La flecha es el **rider**, no una marca: las marcas (`🏁`, `●`, `📷`) siguen con sus discos de `MARK_R`, y la
  flecha se pinta en la cabeza del relleno, nunca en una fila de marca.
- La línea de la izquierda cuelga **pegada**: `KoveSpace.LINE_EDGE` (4 dp) del borde de la pantalla y del borde
  del panel, `KoveSpace.XS` (4 dp) bajo la banda de arriba, y `KoveSpace.LINE_PAD` (4 dp) de padding interno de
  la carta. La carta sigue siendo `koveCard` (`KoveShape.CARD`, `KoveStroke.ACCENT`).

## Barridos de literales

- `tools/token-sweep.py` (Compose `ui/*.kt`) y `tools/tft-token-sweep.py` (el árbol de vistas del
  panel) son formateadores que reescriben los literales a las tablas de `KoveDesign.kt`. Tras tocar
  tejas, filas, chips o anillos, se corren los dos **y** `tools/ring-keys.ps1`: un radio de anillo
  que deja de salir de la tabla es un anillo que no cuadrará con la teja a la que apunta.
- La cadena de cierre y la regla de `-Apply` (editan código) están en `docs/testing.md`.

## Prueba física requerida

La pantalla de la Kove es 600x1024 a 320 dpi, y la escala de densidad multiplica cada token por
`skin.scale`. La altura de la pill, los cuadrados de 44 dp, los paneles opacos, el anillo y los
scrolls `▲▼` tienen que comprobarse en la TFT real, no en el teléfono.
