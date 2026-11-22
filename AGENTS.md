# KoveNav

Android app (Kotlin + Compose) for Kove electric-bike handlebar integration:
BLE handlebar key, Google Maps/Places/Navigation, TFT
screen mirroring, notification mirroring.

Package: `es.penlopjo.kovenav`

## Layout

- `app/src/main/java/es/penlopjo/kovenav/core/` — state, logging, GPX/KML, route store
- `.../kove/` — BLE client, bonds, handlebar key, accessibility/notification services
- `.../mirror/` — TFT window/display launcher, map route overlay, CPU wake lock
- `.../nav/` — navigation steps services
- `.../ui/` — Compose UI, theme
- `.../ui/PhoneMapScreen.kt` — Google Maps style overlay of the phone map (search pill,
  quick bike-stop chips, layer chips, turn card, route card); `MapPreviewActivity` hosts
  the Navigation SDK `NavigationView` under it
- Activities: `MapPreviewActivity` (phone map = NavView). There is **no `TftActivity`** in the manifest:
  the Kove screen is painted by `MirrorService` (espejo awake, pintado asleep), and the bench that drives
  the paint path without the bike is `tools/tft-bank.ps1`.

## Build & run

- Windows: `.\gradlew.bat assembleDebug` (from repo root). Use `gradlew.bat` on cmd/PowerShell.
- Full check: `.\gradlew.bat test` (37 classes, 281 tests). The report lands in
  `app/build/reports/tests/testDebugUnitTest/index.html`, which the next `clean` wipes; the
  script `powershell -File tools/test-jvm.ps1` runs it and copies the XML and the HTML to
  `tmp/jvm/<date>-<slug>/`.
- Install: `.\gradlew.bat installDebug` (needs a device/emulator connected)
- Gradle via `gradle/libs.versions.toml` (version catalog): AGP, Kotlin Compose, secrets plugin.

## Test artifacts (`tmp/`)

- **Every file a test, a probe, a benchmark or a field session produces goes to `tmp/`**
  (gitignored: never committed, never read by Gradle, never read by the app). The repo root is
  the repo: code, docs, Gradle. The root had 70 logs, PNG and uiautomator dumps, 48 of them
  committed (63 MB of `keys-*.log` inside git), and a `git clean -fd` deletes the evidence of the
  session being measured.
- Layout, one dir per session `tmp/<area>/YYYY-MM-DD-slug/` with a `notes.txt` (what was
  measured, which build, which hardware, result): `field/` field sessions with the bike,
  `bench/` frame benchmarks, `jvm/` unit-test reports per run, `sim/` offline probe inputs,
  `sweeps/` token sweeps and ring-keys output, `device/` the inbox of the last pull.
- The scripts: `tools/tmp-setup.ps1` (the tree, the README, `-SweepRoot`, `-CleanDays N`),
  `tools/root-sweep.ps1` (exit 1 = a leak in the root), `tools/test-jvm.ps1` (gradle test +
  report copy), `tools/sweeps.ps1` (ring-keys, plus the two token sweeps with `-Apply`, which
  **edit** code), `tools/capture.ps1` (phone log, screenshot, uiautomator dump, the TFT PNGs the
  app writes), `tools/bench.ps1` (the frame numbers of a ride; `-From <log>` re-reads a saved
  capture, `stats.txt` is written next to it), `tools/fps.ps1` (what reaches the Kove: the `bytes=`
  KB/s of the `svc:` heartbeat, measured against the **30 fps** design (`TFT_FPS = 30`,
  `PAINT_INTERVAL_MS = 33` in `MirrorService`). The `frames=` counter is phone **computation**, not the
  bike screen; the script exits 1 when nothing was delivered, and writes `fps.txt` next to the log).
  `tools/tft-bank.ps1` is the TFT bench **without the bike**: it wakes the screen, starts `MirrorService`
  by `DEBUG_TFT` broadcast (no hotspot, so the mirror is refused and the paint path runs), warms the tile
  screen, pans with `KEYCODE_POWER` + `-Asleep` (the queue and the 3 workers only enter asleep), pulls the
  log and the PNGs, and prints `p50`/`p90` of `calentado`, `ultima red` and `frame`.
  `p50` in both scripts is the **median**, not the mean: a long tail disguised as an average is the
  classic way to lose a frame budget.
- The canonical rules (read-only evidence, the field lines go in the commit message, the
  retention, the reference benchmark numbers) are in **`docs/testing.md`**.
- The new scripts print ASCII only: Windows PowerShell 5.1 reads a `.ps1` in the system ANSI
  codepage, so accents in the source arrive as mojibake. Spanish lives in the docs.

## Secrets

- `secrets.properties` holds `MAPS_API_KEY` (gitignored, never commit it, never print its value).
- `local.defaults.properties` is the fallback used by the `secrets-gradle-plugin`.
- Key is injected as manifest placeholder and as `BuildConfig.MAPS_API_KEY`.

## Conventions

- Keep edits minimal and targeted; prefer existing file structure.
- Do not touch `.idea`, `.gradle`, `build/` directories.
- Session artifacts (logs, PNG, UI dumps, benchmark captures, test reports) go to `tmp/`, never
  to the repo root: see **Test artifacts (`tmp/`)** and `docs/testing.md`.
- After meaningful changes, commit with a clear message (git repo enabled).
- BLE/TFT code runs against real hardware (Kove handlebar, TFT screen); when
  changing those paths, warn that physical device testing is required.
- Think and plan in English. Write code and identifiers in English. Reply to the user in Spanish, briefly.

## Design tokens (the phone and the bike screen read one table)

- `ui/theme/KoveDesign.kt` is **the** table: shapes (`KoveShape`), spacing (`KoveSpace`), strokes
  (`KoveStroke`), elevations (`KoveElev`), control sizes (`KoveSize`, `KoveScroll`) and the type scale
  (`KoveSp` + `KoveType`). Everything is a `Float`: Compose takes `KoveShape.CARD.dp` / `KoveSp.CARD.sp`,
  the Kove panel takes `skin.dpf(KoveShape.CARD)` / `skin.sp(KoveSp.CARD)`, so a radius, a letter size,
  a 44 dp square or a panel inset **can only be defined once** and the two surfaces cannot drift.
- One palette (`KovePal` for Compose, `KovePalInt` for the panel) driven by `KoveState.nightMode`, **not**
  by the system dark mode: `KoveNavTheme` takes `nightMode` as its dark flag, the phone surfaces read
  `LocalKoveNight` (`kovePalNow()`), the panel reads `pal(night)`. A `KoveShape`/`KoveSp` value is
  written in one place; the Material `Typography` and `Shapes` are built from the same table.
- The palette is **CartoDroid's** (`CRTDRD`, `values/color.xml`): brown `#977D66` (`colorPrimary`),
  dark brown `#503321` (`colorPrimaryDark`, the ink on yellow), cyan `#00BEF3` (`colorAccent`, the link)
  and `#0099CC` (`DARKCYAN_SELECTED`, the fill of a selected row), dark gray `#222222` panels with
  white letters and the `#AAFFFFFF` hairline (`SEPARATOR`), yellow `#FFFF00` (`FLASH_COLOR`, the
  navigation line) as the attention colour. The route is the yellow road over the black casing
  (`NAVIGATIONLINE_STROKE_COLOR_TOP`/`_BOTTOM`, 8/14 dp = `KoveStroke.ROUTE`/`ROUTE_CASING`) and the
  trail is `disabled_text` gray: **no Google blue is painted anywhere**. `KoveElev` is 0 (CartoDroid is
  flat, the hairline is the edge), the radii are 12/16/4 dp (`rounded_background`/`rounded_top`/
  `handle_background`), the section head is 18 sp caps (`UserFormPagerTitleStrip`, via
  `KoveType.head`), and the status bar is `#222222` with white letters (`themes.xml` + the
  `SideEffect` of `KoveNavTheme`). A new colour comes from `ui/theme/Color.kt`, never a literal.
- **The transparency slider is the body taken away, and the row lives in Ajustes.** `KovePanelAlpha` is
  the table (`MAX 80`, `STEP 10`, `DEFAULT 0`, `CRTDRD_DAY 56`, `CRTDRD_NIGHT 20`), `panelFill` writes the
  alpha of the card fill: **0 % is the opaque card**, and CartoDroid's two cards (`#7000` day = alpha byte
  112, `#CC222222` night = byte 204) are **slider positions**, not the 0 state; the old
  `base.alpha * (1 - t/100)` left a translucent card at 0 %, which the rider measured on the phone. The row
  `Transparencia de las cartas` lives in **Ajustes** (`ajustes/panel-alpha`, phone-only, **moved** from
  *Conexión con la moto*, never duplicated), and the phone card and the painted Kove card read the same
  Flow. Only the card **fill** fades: ink, hairline, ring and accents keep their body. `PanelAlphaTest`
  asserts **alpha bytes** (255, 230, 51, 112, 204), the unit the canvas and Compose paint with.
- The focus ring is **CartoDroid's flash yellow** (`CartYellow`, `FLASH_COLOR` `#88FFFF00`,
  `RingDay`/`RingNight`): the card is dark in both modes, so yellow is 19.6:1 on it. `KovePal.ring` /
  `KovePalInt.ring` is the table, `RemoteUiCompose.remoteUiRing` and `TftPanelRing.paintRing` read it
  (the panel repaints its paints on every ring pass).
- Shared surfaces: `koveSurface`, `koveCard`, `KoveSectionCard`, `KoveTileShell`, `KoveChipShell`,
  `KoveStatusChip`, `KovePillField` (`ui/KoveStyle.kt`). A new panel/tile/chip must go through these, not
  through a hand-written `.background(..., RoundedCornerShape(14.dp))`.
- The literal sweeps are `tools/token-sweep.py` (Compose `ui/*.kt`) and `tools/tft-token-sweep.py`
  (the panel view tree). After touching tiles, chips, rows or rings, run both plus
  `powershell -File tools/ring-keys.ps1`: a ring radius that stops coming from the table is a ring that
  will not match the tile it aims at.
- **Internal recalculation hides the route card, not the route line** (`core/RouteRecalcUi.kt`).
  SDK rerouting, SDK route changed, and `OsmRecalc` asking Valhalla are internal doors: the route
  card closes while guiding, `routeEnvelope` is republished, and the left line paints the new road.
  A planning probe by the rider is not internal, so it keeps the route card open.
- **Physical test required**: the panel lands on the Kove screen (600x1024 at 320 dpi), so the pill
  height, the 44 dp squares, the opaque panels, the ring and the ▲▼ scrolls must be checked on the real
  TFT (the density scale multiplies every token by `skin.scale`).

## What the app paints and what the Nav SDK paints (measured on the phone, 1080x2400)

- The app paints its own surfaces (pill, chips, cards, tiles, strip, radar, speedometer plate, route
  line, pins) from the table. The **map tiles and the SDK's own guidance cards are not ours**:
  `StylingOptions` (8.1.0, measured with `javap`) exposes only theme colors (day/night primary and
  secondary), header letters/sizes/typefaces, maneuver icons and the recommended-lane color — **no**
  knob for the card background, the footer, the ETA card, the trip bar or the tiles.
- `primaryDayModeThemeColor` / `primaryNightModeThemeColor` tint **both** the route line and the
  guidance header card: with the yellow of CRTDRD the header is yellow in day **and** night (measured
  69 % of the top band), so its letters and icons must be `CartBrownDark` in both modes (10,6:1). The
  SDK's own white letters on that card measured 1,3:1; the app's `pal.ink` night white on it measured
  1,7:1. Secondary is brown (`TrailBrown`).
- `setForceNightMode(FORCE_DAY / FORCE_NIGHT)` is the only door that moves the SDK card with `🌙`: left
  in `AUTO` the SDK card follows the time of the place, not the app flag, so `🌙` painted letters that
  did not match the card. The style is imperative, so `applyGuidanceStyle()` in `MapPreviewActivity`
  is re-applied on every `nightMode` emission (`repeatOnLifecycle(STARTED)` in `onStart`).
- `setTripProgressBarEnabled(false)` is a **request**: the SDK keeps a bar in its footer (blue
  `#0420D2` by day, cyan `#00BEF3` by night). The marked bar is the app's `GuidanceProgressStrip`
  (cyan up to the rider, one tick per `●` `🏁` `⛽` `📷`); the SDK bar carries no marks.
- Google tiles in SDK night mode measure `#404B65` (blue-gray), not `#222222`: the app's dark card
  reads over them and the route yellow reads over both. No token, doc or script claims the tiles.
- `tools/palette-audit.ps1` is the tool that measures a screenshot (top N colors, the box of one
  color, crops) without PIL; it is what wrote the numbers above.

## Map search column (pill + chips + results on `PhoneMapScreen`)


- The pill, the quick chips and the results cards share **one slot** with the layers panel (`KoveState
  toggleLayers` / `searchTakesPanelSlot`), and they live in **one `BoxWithConstraints`** under the pill
  so `maxWidth` is the width they really have (the pill alone never reports it — its text is fixed).
- The right column of map buttons owns the right edge, so the search column reserves the **rail**
  (`12 dp + tile + 8 dp`, from the same `tile` the buttons compute) **once**, on that container — never
  again per row or per chip; applied twice the cards paid two rails and the text column went to ~49 dp
  and folded into a vertical strip of letters.
- `rowSearchTiles(maxWidth)` decides the row from the width it is drawn in, keeping a **floor of 150 dp
  for the words** (the only thing that cannot be paid by shrinking a glyph): photo square 52 dp only in
  wide rows, 40 dp mid-size, **0 dp** on a 360 dp phone; `＋ 🏁` are `RowActionChip` tiles clamped to
  20-36 dp (the place card is **not** a tile: the **title is a link** — blue, underline — that fetches
  and expands the card in the row; the `★` tile is out). Cards keep a **fixed width** (`fillMaxWidth`
  + `weight(1f)` on the text) so the taps land in one column; long names use `maxLines = 1` + `Ellipsis`
  (one piece of info = one line) and the title link opens the full card. Ring ids unchanged: `resRow`
  / `resAddStop` / `resFlag` / `resCard` (the title link carries `resCard`; `●` runs the row action). 
## One route surface (`🛣` opens the routes block **inside** the route card)

- **There is only one route surface**: the route card, anchored **bottom-left**, painted in planning
  **and** guiding. `🛣` only opens/closes the routes block **inside** the card (`Calcular` + the rows of
  alternatives); it is not a panel of the top-right slot, and it does not change route-card behavior.
  **The stop count never closes the card**: `RouteCardRules.visible(routeCardOpen, routesOpen)` is the
  **rider-opened** door, so `🛣` (or `routeCardOpen`) paints the card even with **0 stops**. The field bug
  was the rule `routeSize > 0 && (...)`: `🛣` logged the block as opened while no card surface existed, so
  the rider tapping `🛣` during guiding saw nothing. An empty card paints
  `la carta está vacía: un destino en la pill`, and `Calcular`/`Seguir`/`Vaciar`/waypoint rows/route rows
  are gated by the stop count **inside** the painted card (`calcEnabled`, `startEnabled`, `clearEnabled`),
  painted soft when disabled. `RouteCardRulesTest` asserts visibility with 0 stops; `CalcVariantsActiveTest`
  asserts the empty card painted and `Calcular` leaving the block closed.
  `ui/PhoneRoutesPanel.kt` is deleted, and
  `RemoteUiKeys.PREFIX_ROUTES` / `SECTION_ROUTES` are gone: with two surfaces the same `Calcular` and
  the same 4 rows had two keys each (`card/calc` vs `routes/calc`), two rings and two painted cards,
  and `●` pressed the copy the rider was not looking at.
- **One prefix, `card`**: `card/calc`, `card/variants` (the section), `card/alt::<n>` (the rows, by
  **position**: two alternatives of one type share the label, so the key is the row the rider touched,
  not the type), `card-start`, `card-clear`. The phone registers them, the Kove card paints the same keys,
  and `tools/ring-keys.ps1` has no `routes` tree to exempt (the `SECTION_ROUTES` phone-only gap is
  closed). `card/avisos` is gone with the `Avisos` chip of the card (see the radar-watch rule below), and
  `card/var::<tipo>` is gone with the per-type rows.
- **`Calcular` is a head action of the card, visible and active with one stop, and the sweep opens the
  routes rows block.** `RouteCardRules` is the
  shared rule: `visible = route.size > 0 && (routeCardOpen || routesOpen)`, `calcEnabled(route.size)`,
  `startEnabled(route.size)`, and `toggleRoutesOpen(routesOpen) = !routesOpen`. `RouteOps.calcVariants("la carta")`
  is the door for the phone, and `TftUiOps.calcVariants("la TFT")` is the same door on the Kove ring. The
  card is drawn when `RouteCardRules.visible(...)` is true, so `Calcular` appears in the card head without
  `🛣` whenever there is one stop; only `busy` disables a `Calcular` row while the SDK sweep is running, and
  the empty card logs `la carta está vacía`. `Calcular` then calls `KoveState.openRoutesBlock`, so the 4 rows
  (km, minutes, `✓`) are painted in the card as they answer: `🛣` is the **visibility door that closes** the
  block, not the sweep, and the sweep never closes what it has opened. The block opening keeps `🛣`'s
  exclusivity (`🗺` and the whole POI UI cede the slot). `RouteCardRulesTest` and `CalcVariantsActiveTest` assert the
  one-stop/empty-card rule and the open-on-sweep rule, not a Compose layout.
- `Seguir` (the short label, not `Seguir ruta`) starts guidance from the card, so it closes the card: `RouteOps.guide(..., closeCard = true)`
  sets `KoveState.routeCardOpen` and `routesOpen` false. The `＋` stop insert recomputes guidance with
  `closeCard = false`, so a stop inserted mid-ride does not close the card the rider is editing. `Seguir`
  is active only when a route is selected (`route.isNotEmpty()`), and `RouteOps.guide` logs `no hay ruta` when
  the door is pressed with no stops. `routeCardOpen` is shared (`PhoneMapScreen`, `TftPanelRender`); `🛣` opens
  the routes rows block, not the card behavior, and the escape ladder is routes block → route card → `🗺` → POI UI.
- The right column colour rule is **semantic**, not decorative: `▲` / `＋` are cyan action, `N` / `◎` yellow
  attention, and `■` is `pal.danger` (CartoDroid red) on the phone and `KovePalInt.danger` on the painted
  Kove panel. A stop button is not a cyan action. `●` long cycles `UI` → `MAP_ZOOM` → `MAP_PAN` → `UI`, and
  `MAP_PAN` leaves `▲▼◀▶` panning while `●` does nothing; long `◀` / `▶` start and stop guidance, so `■`
  stays in the tile column as the visible stop door, not the SDK footer.
- `📍` is not a route-card action: opening `📍` closes the route block, and `🛣` does not open layers, POI rows,
  POI category chips, help texts, radar rows, the radar census, the radar watch, or any other
  POI UI. The route card has route actions only: `Calcular`, `Seguir`, `Vaciar`, waypoint rows, and
  the routes rows when the block is open. The POI surface is the search/paradas UI, not the card, and the
  radar is not a route action, so the card paints no radar at all.
- The top-right slot keeps **two** doors, `🗺` layers and `📍` paradas; their mutual exclusion lives in
  `KoveState` (`toggleLayers` / `togglePois` / `searchTakesPanelSlot` / `escapePanels`), never in one
  layout: the phone and the TFT panel draw the same Flows, so a rule written in Compose would let the
  bike screen put two panels in one slot (`PanelSlotTest.kt`). `toggleRoutes` keeps taking the slot in
  the same state: opening `🛣` closes `🗺`, `📍` and the typed search, because the card's rows and the
  layers panel cannot both cover the map; closing `🛣` is a plain close and keeps the typed text.
- The escape ladder (`● doble`) starts at the routes block of the card, then the route card, then `🗺`,
  then the whole POI UI. The column keeps **7 tiles planning / 8 guiding** (`tiles` and the panel budget
  `btnBlock = 44.dp * tiles + 8.dp * (tiles - 1) + 120.dp + 96.dp` are computed from the tiles the
  column really has in the mode); `🛣` is drawn in both modes, because swapping a route mid-ride is the
  point of the door.
- **`Vaciar` has to empty the map graphic too, not only the card.** `RouteOps.clearRoute()` writes
  `emptyList()` + `RouteStore.save`, calls `invalidateVariants()` (old km/minutes and old envelope go),
  calls `NavCoordinator.clearPreviewRoute("la carta")` guarded because a planning `Calcular` is a
  `setDestinations` probe asked with `SHOW_ALL` and the **SDK** route line stays on the map if
  `clearDestinations` is not called, and then logs. The overlay follows the route Flow through
  `RouteDraw.plan`: `DRAW` draws known stops, `CLEAR` clears line/pins when the card is empty (or every
  stop has no coordinate). A `drawRoute` that returns on empty points is the old bug: `Vaciar` left the
  old yellow line on the map. `RouteDrawTest` asserts `CLEAR`, not a silent empty draw.
- **Radar is not in the route card, on the phone or on the painted Kove card.** The card is the route
  surface, and a speed camera is not a route action: flipping the watch adds and removes no row, so the card
  had nothing to say. Gone from both cards: the list `Radares del camino (N)`, the census line, the
  radar rows, the `Avisos` chip, the caption `avisos 1 km / 500 m / 200 m · ON/OFF`, and with them the keys
  `card/avisos`, `CHIP_AVISOS`, `SECTION_RADARS`, `SECTION_POIS` and `poi::<id>` (the phone and the panel
  registered the **same** chip twice, which was two rings, two painted chips and two keys answering one
  rider). The radar keeps its own doors, one each: the `📷` tile of the layers panel
  (`RemoteUiKeys.LAYERS_RADAR_WATCH`, the word `Radares avisos`) is the **only** door of the 1 Hz watch
  ([RadarWatch]: `●` fires the voice+buiz, 300 ms, with the same rule as a Kove button, and the voice is
  `Voz` ON), the `Radar` category of `📍` answers the census rows, the radar card at top-left is the radar
  ahead guiding, the `📷` marks of the route line and the radar pins of the overlay paint the cameras, and
  `RadarStore.load` is the census refresh row of the **Ajustes** form. One door, one key, one ring.
- After touching the tile, the block or the rows: `powershell -File tools/ring-keys.ps1` (the card
  registers `TILE_ROUTES`, `card/calc`, `card/variants` and the rows; the script no longer scans a
  routes-panel file). **Physical test required**: the card hangs bottom-left on the Kove screen
  (600x1024 at 320 dpi), its rows wrap inside it, and the yellow line must not run behind it.

## Route type (`Tipo de ruta` in Ajustes) — and why there is no `Moto`

- **Two-wheeler routing does not exist in Europe.** The Navigation SDK travel mode `TWO_WHEELER`
  answers `NO_ROUTE_FOUND` outside the US (measured in Spain/Andorra), so the app routes as
  `DRIVING` **always** (`routingOptions` in `NavCoordinator.kt`) and the `Moto` chip is retired:
  a knob that can only fail in this country is not a rider control. A key left in the prefs
  (`"moto"`) falls back to `RouteType.fromKey(...) → Fastest`.
- The route choice is **one exclusive option** in `core/RouteType.kt`: `Más rápida (cualquier vía)`,
  `Sin Autopistas de peaje`, `Sin Autopistas/Autovías`, `Carreteras secundarias`. The four options
  **are** the 4 combinations of the two knobs the SDK exposes (`avoidHighways`, `avoidTolls`), so
  no option asks for a road the SDK cannot answer, and `Calcular` sweeps the 4 types on the same
  waypoints with the chosen type first (`RouteVariants.candidates`).
- The block lives in the **Ajustes form** (`ui/PhoneUi.kt`, `RemoteUiKeys.SECTION_ROUTE_TYPE`,
  `settingsRouteType(t)`, `SETTINGS_ALT_ROUTES`), persisted as `MainActivity.KEY_ROUTE_TYPE` (the
  key of the type, not two booleans). `Alternativas` (the SDK `SHOW_ALL` gray lines) stays a
  switch in the same block, not a route type.
- The phone **and** the bike route rows press by **row position** (`card/alt::<n>`, built by
  `RemoteUiKeys.altRow`, painted by `RemoteUiKeys.rowsOfAlts`): on the bike screen the row **is** the route
  control (the bike panel draws no Ajustes form), and no bike ring exists for the retired chips
  (`TftUiOps` has no `moto`/`noHighways`/`noTolls`/`showAlt`; the `chipFlow` of the card head is gone).
- `MapPreviewActivity` collects `KoveState.routeType` and `KoveState.showAltRoutes` and recomputes
  the guided route **only while guiding**, so a choice taken in Ajustes applies to the ride in the
  first second, and a choice taken while planning stays a preview on the map.
- **`Calcular` paints the routes on the map, and a row never starts guidance.** Every probe of the
  sweep is asked with `AlternateRoutesStrategy.SHOW_ALL`, so the SDK draws the route it computed in
  full plus its alternates in gray. The probes are asked with the chosen type **last**
  (`RouteVariants.probeOrder`), so the map ends on the chosen route; the list the rider reads starts
  with it (`RouteVariants.displayOrder`). Pressing a row selects the type (`previewVariant`) and
  draws that route; `Seguir` (`card-start`) is the **only** door that starts guidance, and it
  runs the selected route. The collector of `KoveState.routeType` in `MapPreviewActivity` is the
  mid-ride swap, so a row press while guiding bills one recomputation, not two.
- **The route must be seen whole, inside the visible part of the map.** The framing is asked by a
  Flow (`KoveState.routesFrame`, a counter — two presses frame twice, the app-start value 0 is not
  a press), collected by `MapPreviewActivity`, which runs its `overview()`: the overlay bounds when
  planning, the SDK `showRouteOverview()` when guiding. The request is raised at the **end** of the
  `Calcular` sweep and when the probe of a pressed row answers, never on every probe (framing four
  times would yank the camera). The bounds are the stops grown by `MapCentre.frameOf`
  (18% of the larger span, floor ≈2 km, `MapCentre.frameOf`): the **TBT payload** publishes no
  polyline, only km/minutes, so the app grows the rectangle of the stops and the growth keeps the road
  that arcs around a city inside.
- **The envelope is the road the SDK published**: `Navigator.routeSegments` (public in the 8.1.0 AAR, measured with `javap`)
  is `List<RouteSegment>`, and each segment carries its own `latLngs` — the curve Google drew, point by point.
  `NavCoordinator.routeEnvelopeOf(nav)` reads it guarded (`ApiIllegalStateException` with no route, and the segments can lag
  a beat behind the `RouteStatus` answer, so an empty list is a legal answer); `publishEnvelope` writes
  `KoveState.routeEnvelope` on every probe answer and on the guided route, and `invalidateVariants` / `stopNavigation`
  clear it — a frame built on the road of the old stops would frame a route that no longer exists.
- **The margin fraction depends on what the points are**: `MapRouteOverlay.frameNow` frames the pins of the stops **plus**
  the envelope, 5 % of the span with the road known (floor ≈450 m) and 18 % with only the stops (floor ≈2 km). The field
  log prints the point count (`envelope de sonda X: N punto(s)`) and the margin used, so "the route never gets framed"
  reads as 0 points (the SDK had not answered segments) — the frame of the road is measurably tighter than the frame of the
  stops (`RouteFrameTest`).
  `applyMapPadding` adds the right side (44 dp tile + 8 dp end padding) so the frame centers in
  the area the rider sees, not under `N ◎ + − 🗺 🛣 📍`. Framing mid-guidance stays the rider's
  explicit `Ver ruta`: the follow camera owns the frame at 60 km/h.
- **The route is framed in the lower part of the map, because the layers panel is at the top.**
  `MapTopBand` (core) is the measured bottom, in px, of the tallest thing the phone hangs from the top: each top container
  of `PhoneMapScreen` (the `🗺` panel, the planning pill column, the guiding search block, the top-left guidance column,
  the radar card, the SDK guidance card, the route line card) publishes its
  `boundsInRoot().bottom` through `onGloballyPositioned` (slot `panel` / `search-planning` / `search-guiding` / `guidance` /
  `radar` / `sdk` / `line`), the slot is cleared by `DisposableEffect` when the container leaves the composition, and the band is the **max**
  of the slots. The band is measured, never budgeted: `heightIn` lays the panel out (it measures less than its budget when
  the rows are few) and the results list grows with the rows that arrive. **The routes are not a top band**: `🛣` opens the
  block inside the card, which hangs at the bottom.
- **The guidance card is painted by the app, not by the SDK.** `PhoneGuidanceCards.GuidanceTurnCard` is the top-left turn card
  for the guided ride: `GuidanceCard.visible` opens it only when `navRunning` has a TBT payload (SDK `maneuver`, router
  `guidanceText`, or metres to a step), `GuidanceArrow` picks the glyph from the router instruction when there is no SDK bitmap,
  `KoveProtocol.koveIcon` maps the SDK maneuver int, and `KoveSize.SDK_TOP` (64 dp) is the top room of the SDK card. The card
  carries its own red `■` (`RemoteUiKeys.GUIDANCE_STOP`, `RowActionChip` with `pal.danger` / `pal.onDanger`), and the right
  column keeps the shared `TILE_STOP` tile. `startGuidance()` raises `KoveState.navRunning` immediately, so `■` is drawn from
  the first second of guidance, not after the SDK route-status callback.
- `MapCentre.topPaddingPx(band, base, sysBar, gap)` is the top padding, and `applyMapPadding` applies it: `setPadding`
  defines the visible area, `newLatLngBounds` centers the bounds in the visible area, so the padding of the band is the
  door that puts the route **below** the panel (on the bike phone, the panel bottom at 1224 px puts the center at 1572 px
  of 2400 — the lower third; closed, the center is back at 1044 px). `MapPreviewCamera` collects `MapTopBand.bandPx`,
  re-applies the padding, and re-frames **only in planning with a route on the map**: opening the panel pushes the route
  down, closing it gives the whole map back, and the first emission (band 0 at app start) is not a band change. While
  guiding the follow camera owns the frame, as always.
- **The bottom band is measured too, and the route card is in it.** `core/MapBottomBand.kt` is
  `MapTopBand` on the other side: the route card (bottom-left, planning **and** guiding, `heightIn(max`
  `= cardH)`, taller when `🛣` opens the routes block inside it)
  publishes its **top** edge through `onGloballyPositioned` (the card hangs at
  the bottom, so its bottom edge measures the 12 dp gap under it, which is not the room the route must
  leave free), the slot is cleared by `DisposableEffect`, and the band is the **min** of the slots.
  `MapCentre.bottomPaddingPx` is the **max** of the SDK footer (168 dp) and the room of the card + 8 dp
  gap, **capped at half the screen**: a padding that swallows the screen makes `newLatLngBounds` answer a
  degenerate zoom. The two bands are the walls the frame has to fit between. `MapPreviewCamera` collects
  `MapBottomBand.topPx` and re-frames **only in planning**; while guiding the follow camera owns the
  frame, as always. The field check: `Calcular` + `Ver ruta` with `🛣` open, the yellow line
  must not run behind the card, and the log prints `la carta de ruta ocupa Npx de abajo`. The card is on
  the **left**, so if the field shows the line behind it, the card's **bottom** edge belongs in the left
  padding too (the card Box already knows its width, 78 % of the screen).
- **No help sentences and no page sentence under the routes.** Gone: "tocar una ruta la pone y
  arranca la guía" (phone panel, phone card, bike card), the page sentence
  `▲▼◀▶ traen las filas de rutas por tipo: 1–4 de 4` (`RemoteUiScrollHint` of the routes panel), and
  the card tail "Toca un lugar en el mapa para añadirlo · Ver ruta encuadra la ruta". The rider reads
  the routes **on the map**, the page of a section is known by the rows that arrive, and the page
  line lives in `KoveScrollLog` as diagnosis. On the bike panel the page label stays **under the
  ring** (it is drawn only when the ring is inside the section, and this screen has no scroll).

- **Every route write goes through `RouteOps`**, so `KoveLog` names the surface: `RouteOps.appendWp`,
  `RouteOps.removeWp`, `RouteOps.moveWp`, `RouteOps.clearRoute(ctx, tag)`, `RouteOps.invertWp(ctx, tag)`.
  Ajustes, the map card, the Kove card (`TftUiOps.clearRoute()` → tag `la TFT`) and the phone card write
  through these doors; the silent `KoveRuntime.route.value = ...` + `RouteStore.save` writers of
  `MainActivity`/`MapPreviewActivity`/`MapPreviewRoute`/`TftUiOps` are gone. `Vaciar` on an empty card logs
  `la carta está vacía: no hay paradas que vaciar` and does not write a route; `Invertir` with < 2 stops logs
  `Ajustes: la carta tiene N parada(s): no hay ruta que invertir`. `RouteStore.invert` is the pure rule
  (the same list back when there is no route to flip), asserted in `RouteOrderTest`.
- `tools/ring-keys.ps1` does not scan `ui/PhoneUi.kt` (the menu is never mirrored), so the
  `route-type` keys and `ajustes/legal-paths` are phone-only by rule; the shared key of the routes block
  (`card/variants`, and its `card/alt::<n>` rows) **is** scanned. `PhoneGuidanceCards.kt` is scanned: its `guidance-stop` square is a phone-only
  gap, documented in `tools/ring-keys.ps1`, because the bike panel stops guidance from the shared `TILE_STOP` tile, not from
  the phone card.

## Route progress line (the left side, `core/RouteLine.kt`)

- **The left column is the progress surface.** `GuidanceProgressStrip` (phone), `renderBar` (panel),
  `RouteProgress` and the top `SLOT_BAR` are gone: the rider asked to keep one line, the vertical rail.
  `ui/PhoneRouteLine.kt` paints the phone card (`KoveSize.LINE_W` = **104 dp**: rail column 27 + card
  padding 24 + the words floor of the widest label the rail prints, `📷 950 m` at `KoveSp.META`),
  `mirror/TftPanelSkin.kt` `LineView` + the `lineCard` of `TftPanelOverlay` (inside `radarStack`, below the
  radar card, with `weight = 1f`) paint the same rail on the bike screen. Both read **one** rule
  (`core/RouteLine.kt`), each in its own unit: dp on the phone, `skin.dp` px on the Kove.
- **The rail fills `kmNow / total`, and every label is the road ahead of the rider**
  (`kmAhead = kmAlong - kmNow`), written by `RouteLine.tag` = **glyph + road ahead** (`⛽ 11,1 km`,
  `📷 950 m`, `🏁 35,6 km`). The destination is never labelled as `0 m` at the start: at km 0 it carries
  the full route ahead. The **POI name** and the radar **limit** are not painted on the rail: the rail is
  a scale, not a list; the name lives in the map pin and the `📍` row, and the limit in the radar card
  (`LIMIT_CIRCLE`). Only **ahead** is painted (`kmAlong > kmNow`), the last stop paints at the end of the
  rail (`●` at its `y`, `🏁` at the end, the rider disc at the fill point), and a mark **≤ 1,0 km off the
  asphalt** (`MAX_OFF_KM = 1.0 km`, `RADAR_MAX_OFF_KM = 50 m`) is the only thing the rail prints.
  Caps: 7 phone, 5 panel
  (`MAX_MARKS` / `MAX_PANEL_MARKS`); the **rail height is the measured room**, as tall as the walls
  allow, and `lay` spreads the marks over the whole rail. On the panel, `lineCard` has `weight = 1f` and
  `renderLine` uses the measured `lineView.height`.
- **The kinds are the same table as the `📍` chips**: `KoveRuntime.roadPoiCats`, pref `KEY_POI_CATS`
  (`"road_poi_cats"`), default `{radar, gas}`. `core/RoadPois.CATS` is the shared list, so the
  `Ajustes` section `POI en la línea de ruta` (`line-poi`, lazy rows from the same table, keys
  `ajustes/line-poi::<key>`) has **one** Flow: the phone row, `📍` and the line cannot drift.
  `Ajustes` is phone-only (the Kove panel draws no form), so the keys live with the
  `ajustes/*` keys `tools/ring-keys.ps1` exempts, and the line itself, a read-only surface, produces
  **no** ring key at all — the `📷` glyph on the rail is the sign of a kind the rider ticked, not a door;
  the doors of radar remain `📷` layers and `📍` census. The rider's request was
  *"la linea de indicaciones de la izquierda debe poder configurarse para que aparezcan todo tipo de
  paradas"*, and the `Café` row of the field check must appear after ticking it, with no new key.
- **The line is a measured band, paid by the camera.** Its rail height is the room between the two walls
  (`MapCentre.railHeightPx(MapTopBand, MapBottomBand)`, the `🛣` block of the card raises the bottom wall).
  With the route card closed, the bottom wall is the **screen bottom** (`constraints.maxHeight`), not `0`,
  so hiding the chart gives the line the room below the top guidance band. The phone line
  **takes the whole room**: the rider asked for it as long as possible. It is not
  painted when the room is under the line's own floor `KoveScroll.LINE` (2 rows = 52 dp). The floor is
  **not** the scroll page floor `KoveScroll.MIN` (120 dp): on the phone (density 3, guiding, guidance
  column bottom 1224 px, route card top 1500 px) the room is 228 px = **76 dp**, so the page floor painted
  **no** line at all — the field symptom the rider reported. The line is hung at `top = topBand + gap`,
  so it leaves room to the SDK/app guidance cards and only paints the vertical rail below them.
  `core/MapLeftBand.kt` (slot `line`) publishes the card's **right edge**; `applyMapPadding` pays
  `edge + gap` on the left (`MapCentre.leftPaddingPx`), so `newLatLngBounds` centers the route **to the
  right of the labels**, and `MapPreviewCamera` collects `MapLeftBand.edgePx` and re-frames **only in
  planning** (the first emission, band 0, is not a band change, and guiding leaves the frame to the follow
  camera, as the top and bottom bands do). The slot is cleared by `DisposableEffect`, and the field log
  prints `la línea de ruta ocupa Npx de la izquierda`.
- **Internal recalculation hides the route card, not the route line** (`core/RouteRecalcUi.kt`). SDK
  rerouting, SDK route changed, and `OsmRecalc` asking Valhalla are internal doors: while guiding, the
  route card closes, `routeEnvelope` is republished, and the left line paints the new road. A planning
  probe the rider asked is not internal, so it keeps the route card open. `TftPanelOverlay` collects
  `routeEnvelope` and `osmPlan` so the Kove paint path repaints the line when the internal road changes.
- **The bar and the line take the pair `(kmNow, totalKm)` from `RouteLine.progress` in `PhoneMapScreen`**
  (the same pair as the card caption, not two rules): the SDK TBT (`totalMeters` / `remainingMeters`) wins
  when the guide runs. The pair is the TBT road the SDK knows, and the strip/line must not recompute it
  from the stop polyline, which has no intermediate roads and lands the rider at the destination on the
  first beat. **The two SDK cards are measured walls**: `MapPreviewCamera.wireSdkBandWatcher()` puts a
  `ViewTreeObserver.OnGlobalLayoutListener` on the `NavigationView` and measures `trip_pager_container`
  (the turn card **plus** the next maneuver, `MapTopBand.SLOT_SDK`) and `nav_sheet_content` / the
  accessibility label `min` (the time-arrival card, `MapBottomBand.SLOT_SDK`) on every layout pass while
  guiding; `unwireSdkBandWatcher()` runs in `onDestroy`. The SDK inflates its cards inside its own layout
  (`trip_pager_container` starts `h=0 vis=8`, `nav_sheet_content` is not in the tree, the ETA view has no
  id), so the app measures in the SDK's layout pass and logs the probe once per guidance:
  `sonda del panel SDK: panel <class> h=N vis=N · eta <class> h=N vis=N`. Measured on the phone
  (1080x2400, guiding): SDK panel fills down to **515 px**, the ETA card starts at **2064 px**, the rail
  between the walls is **535 dp**, and the app card, the radar card and the line paint **between** them.
- **The line log door was inside its own guard**: `if (lineSig != lineLog)` wrapping `LaunchedEffect`
  made the recomposition (which writes `lineLog`) **remove** the effect node, so the body never ran and
  the field log never printed the line measurement. The `LaunchedEffect` is unconditional, the guard is
  inside the body — a door without a log line cannot be checked in the field.
- 49 JVM tests: `RouteLineTest` (20, +4 SDK road, +1 stale TBT, +1 one-stop corridor, +1 road of the
  SDK, +1 radar 50 m), `MapTopBandTest` (5, +1 the SDK card slot), `MapBottomBandTest` (8, +1 the SDK ETA card
  wall), `MapLeftBandTest` (6, whole-room rail), `LinePoiAjustesTest` (5), `RouteRecalcUiTest` (5),
  `RouteFrameTest` (5); the full suite is **281 tests, 37 classes** green; the rules are
  `docs/route-line.md`. `tools/ring-keys.ps1` (the line produces no key, so the parity is untouched),
  `tools/token-sweep.py` and `tools/tft-token-sweep.py` (no literal enters the card) are green.
- **Internal recalculation field check**: guide, leave the route, the SDK reroutes without a rider press;
  the route card disappears, the line remains visible, the rider disc follows the new road, and
  `routeEnvelope` is republished (the corridor and the painted Kove line see the new geometry). The same
  check with `Rutas solo por caminos legales` ON asks Valhalla from the rider, closes the card, and repaints
  `camino del router` on the line.
- **Physical test required**: the line must hang on the phone at the **left** with the rail filling as the
  ride advances, its rider disc at **km 0** at the start, `Ver ruta` centering the road **to the right** of
  the labels, `⛽ 2,4 km` / `📷 950 m` / `⛽ 11,1 km` readable, the ticked `Café` appearing after a
  Places hit, the layers panel closing, and the card not covering the yellow line; on the Kove (600x1024
  at 320 dpi) the rail is the narrow column, 5 rows, in the strip under the radar card, with the same
  glyphs (the letters of the panel are the density scale, not dp), `pantalla 80 %` measured with the
  radar card + line visible, `KB/s entregados` (`tools/fps.ps1`) not dropping, and the `Café` row appearing
  after the rider ticks it in Ajustes, **without** a new key (`tools/ring-keys.ps1`).

## Two feed paths: `espejo` awake, `pintado` asleep (`MirrorService`)

- **Awake → `startEspejo`**: `MediaProjection` + `createVirtualDisplay` with
  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, and the surface of the display **is** the encoder input surface. The
  virtual display carries **the content of the phone screen**, not a window of the app: moving the phone map
  moves the TFT, and the app asks **no tiles**. This is what the rider asked awake (`funcione en modo
  mirror`); the earlier awake path (a `TftWindow` panel on a `PRESENTATION` display) was a second map that
  did not follow the phone, and it is retired.
- **The mirror needs the rider's acceptance**: only an activity can launch
  `MediaProjectionManager.createScreenCaptureIntent()`, so `Iniciar mirroring` goes through
  `projectionLauncher` in `MainActivity` first, and the result (code + data) travels to the service as
  `EXTRA_PROJECTION_CODE` / `EXTRA_PROJECTION_DATA`. The service builds the projection **after** it is
  foreground, so the manifest carries `mediaProjection` in `foregroundServiceType` and the permission
  `FOREGROUND_SERVICE_MEDIA_PROJECTION`. Refusing the dialog is legal: the log says the TFT keeps painting
  tiles, and the awake path stays the tile path.
- **Asleep → `startPintado`**: the projection is released (the system capture is not needed, the phone
  battery is), `GlFrameWriter` owns the encoder surface, the `TftPaintPanel` view tree + `TftMapSource`
  tiles + ring compose the frame. The measured reason is fixed: `screencap` of the virtual display is 100 %
  black pixels from the moment the phone screen goes off, and `lockCanvas` on the encoder input surface
  answers `null`, so painting cannot survive the sleep.
- **The FGS type is the consent, not the manifest list.** `startForeground` with the manifest's
  `connectedDevice|location|mediaProjection` **crashed the app on the street** (17:48, the bike hotspot
  `el mirroring arranca solo`): Android 14+ answers
  `SecurityException: Starting FGS with type mediaProjection … requires permissions` when the service goes
  foreground **without the capture consent**, which is exactly the pocket path, the hotspot auto-start and the
  debug bench. `MirrorService.fgsType(withConsent)` asks `connectedDevice + location` (the paint path, the
  pocket path, measured `types=0x00000018` in `dumpsys activity services`) and adds `mediaProjection`
  **only when the extras of the accepted dialog travel with the start**; `runCatching` around
  `startForeground` logs `el servicio no pudo entrar en primer plano con tipo N: …` and `stopSelf()` instead
  of killing the process, and the phone log prints `servicio en primer plano con tipo connectedDevice+location`.
  `KoveState.startMirror` blinds `startForegroundService` too: starting an FGS **from behind** answers
  `ForegroundServiceStartNotAllowedException` (it crashed the bench receiver: `Unable to start receiver
  TftDebugReceiver`), and the guard writes the door in the rider's words. **Physical test required**: the
  hotspot auto-start on the bike must paint, not crash, and `Iniciar mirroring` with the phone awake must
  show `types` with `mediaProjection` and the `modo espejo` line.
- **The switch is live, not a restart**: the service registers `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`
  (`registerScreenReceiver`, `RECEIVER_NOT_EXPORTED` on API 33+ — the phone in the pocket has no alive
  activity to hear it). `startEspejo` closes the paint path (paint loop, GPS feed, tile workers, panel);
  `startPintado` releases the projection, stops the display and the codec, and configures the GL writer.
  `mode` is one string, `"espejo"` / `"pintado"`, written once per switch, and the field check prints
  `modo espejo: display N · pantalla TFT ON (pinta)` or `pintado: <frame line>`.
- **The phone UI says the mode**: `Pantalla TFT: display N · espejo de la pantalla del móvil` awake, and
  awake without the capture consent the warning reads `La TFT está pintando teselas, no espejando el móvil`
  (the old overlay-permission wording is gone: awake, the mirror is the projection, no overlay window).
- **The encoder bits/pixel follow the map layer, and the restart lives in the paint path.**
  `core/TftBitFactor.kt` is the table (the photo layers `Foto`/`Híbrida` pay 3 bits/px, `Carretera`/`Relieve`
  2 — a photograph needs more bits than flat colours), `PresentationEncoder.restartForBitFactor` asks
  `TftBitFactor.needsRestart`, and `paintLoop` checks it **on its own thread, before painting** (never on the
  binder: the rider changes the layer on the phone, awake or asleep, at any second). Awake the factor is
  **fixed** at `Iniciar mirroring` because the surface is the display's, written by the system.
  `restartForBitFactor` never joins `encodeThread` (`start()` would block the binder for the EOS-drain
  timeout); the paint loop reads `streaming`, and the log prints `el encoder se reinicia con N bits/píxel
  (capa s)`. 4 JVM tests (`TftBitFactorTest`). **Physical test required**: `Foto` with the phone asleep, the
  `KB/s entregados` of `tools/fps.ps1` must not drop, and the change must print the restart line.
- **The phone can show the frame of the paint path, and only the frame of the paint path.** Awake, the Kove
  mirrors the phone screen, so the phone screen **is** the preview of the awake path; what the pocket cannot
  see is the asleep frame that enters the encoder. `core/TftPreview.kt` publishes the composed `Bitmap` of
  the paint loop to `KoveState.tftPreview` (Ajustes row **Ver en el teléfono el frame del pintado**,
  `ajustes/tft-preview`, phone-only by rule): **one** `compose()` per beat, published **after** the encoder
  took it, at half resolution, every `BEATS = 10` frames (~330 ms of the 30 fps loop), and **only when the
  rider opened the preview** (closed, the pocket path pays no copy). The box is drawn with the Kove canvas
  ratio (`TftPreview.ASPECT` 600/1024, portrait), and the line under it is the tile `statusLine()` the field
  log reads, not a second text. 4 JVM tests (`TftPreviewTest`). **Phone test required**: open the preview,
  `Iniciar mirroring`, sleep the phone, and the box must show tiles and panels, not a black square (the
  encoder bitmap is the picture the Kove receives).
- **Physical test required**: awake the TFT shows the phone screen (`modo espejo`, `display N`,
  `pantalla TFT ON`), asleep it shows tile filling (`modo pintado`, `cola N`); `vídeo=true` in both and
  `KB/s entregados` measured with `tools/fps.ps1`. The encoder size is the Kove panel (600x1024), the phone
  is 1080x2400, and the log prints both aspects: **whether the Kove stretches the mirrored frame or letterboxes
  it is a field measurement**, not a code fact. `TftWindow.kt` stays in the repo (the ring keys are scanned
  from it), but the awake mirror no longer opens a window.

## The painted road is a stroke, and its box is measured (`TftRoutePaint`)

- **The road enters every beat as a stroke.** The field bug the rider read was a **yellow polygon** on the
  Kove, not a line: the pin loop flipped the shared `line` paint to `FILL` and never gave it back, so the
  next beat filled the trail, the black casing and the yellow road, and `drawPath(roadPath, paint)` closes
  the road by the straight line from the last point to the first. Today `line.style = STROKE` is written on
  every beat (the style is not inherited) and the pin ring has its own `pinRing`: the route painter never
  changes style.
- **The box is measured in the painter's log** (`measureLine`, once per road, not per frame, because the
  paint loop runs at 30 fps): `ruta: guiando · N punto(s) de carretera · M punto(s) de trail · caja
  [x0,y0][x1,y1] · amarillo 8 dp = 16 px · caja 14 dp = 28 px · z N · dpPx 2.0`. A box off the screen is a
  tile-transform door; a box on the screen with no yellow in the PNG is a paint-style door. Measured in the
  bank after the fix: `caja [-166,-100][300,512]`, yellow stroke **16 px**.
- **The shape decides polygon vs line**: `tools/kove-shape.ps1` (ASCII, `GetPixel`, no PIL) classifies each
  sampled row and column as `vacia`, `fina`, `rellena`. Before the fix the yellow card measured `filas:
  vacias 16, finas 2, rellenas 14` + `columnas: rellenas 19` (a triangle x 338..600, y 565..765 with a
  hypotenuse, and the whole lower screen filled). After the fix: `filas: finas 16, rellenas 0`, `columnas:
  rellenas 0` — a thin line.
- **The bank has a route-less sheet** (`tools/tft-bank.ps1 -NoRoute` → `ACTION_PAINT_CLEAN`): road, guide
  and radar watch are emptied, so the dumped frame is **panel + tiles + ring only**. The yellow that
  survives with no route is panel paint; the yellow that disappears was the road. Measured: 7582 px of data
  strip, no triangle, no olive wash.
- **`adb pull` copies the sdcard, not today's build.** If the paint service cannot start (the desk behind
  `Dibujar patrón` cannot put the app in foreground, and the guard logs
  `ForegroundServiceStartNotAllowedException`), `pulls/tft_service.png` is the **stale file of the previous
  build**; read the hour of `pintado: frame compuesto volcado` before reading the PNG. `tft_frame.png` is
  written by the debug receiver, always of the installed build.

## Tile cache, two engines, and the `A` gate (`TftMapSource`)

- **The tile path is the asleep path**: with the phone awake the paint path is closed (no `TftMapSource`,
  no queue, no workers, no prefetch), so the tile cache only lives in `startPintado`. The awake branch of
  the dispatcher (one `main` connection, sequential, center-first, queue cleared) is the path of the debug
  bench, not the field awake.
- **The tile provider is decided: Google tiles stay.** The rider wants the Google map (the phone
  shows Google, the Kove must show the same look), so `TftMapSource` keeps asking
  `mt1.google.com` tiles. The consequence is written: **there is no shared cache** — the phone SDK
  cache and the TFT cache are two stores, and a tile seen on the phone is not in the TFT cache. The
  speed path is `A` (parallel, screen-off gate) + `P2` (the prefetch ring), not one server.
- **The license risk of the tile server is known and accepted**: the Maps key does not cover
  `mt1.google.com/vt` (Console has no tile-scraping product), so the tile path is outside the
  licensed surface. The mitigation the app keeps: scale-2 tiles, disk cache, `MAX_MEM_BYTES`, the
  screen-off gate, and no redistribution. A licensed provider (OSM/MapTiler/Mapbox/HERE/ESRI) is
  the door that would make one cache legal; it stays open as a product decision (`TODO-mando-ui.md`
  P4/P7), **not** as the current path.
- **Two caches exist because two engines exist**: the phone map is the Navigation SDK `GoogleMap`
  (`MapPreviewActivity`, private SDK cache with no `z/x/y` files), the TFT paints from
  `mapcache/tiles` (`TftMapSource`). A tile seen on the phone is **not** in the TFT cache. Awake, the TFT
  shows the SDK window (mirrored), not the tile cache. Sharing the cache requires the two surfaces asking
  the same `z/x/y` tiles from one licensed server (`TODO-mando-ui.md` P4/P7), and the Google key does
  **not** cover the `mt1.google.com/vt` tile server.
- **`A` (parallel tile fetch) is active only in the paint mode (phone asleep).** `PARALLEL = 3` workers,
  each with its own `Conn` (socket bound to the phone data **before** connect, TLS SNI, `keep-alive`,
  `Content-Length`), the queue is a `LinkedBlockingQueue` filled **center-first**. A failed read closes
  **that** connection only, `stopFetching()` closes them at mirror stop / mode switch, and the log line
  carries `conexiones N de N (móvil encendido: 1 conexión / móvil apagado: en paralelo) · cola N · pantalla
  N · última red N ms` for `tools/bench.ps1` / `tools/fps.ps1`.
- Measured field cost that motivated it: `última red 318 ms p50`, 482 ms p90, 2133 ms max, 6–10 tiles
  per screen, one socket → 2–4 s for a new screen. Targets: center tile < 300 ms, new screen < 1.5 s,
  pan refill < 300 ms, painted tiles p50 ≥ 6, `frame ms` p90 < 13, delivered KB/s p50 ≥ 60.
  **Physical test required**: the numbers close on the Kove with the bike powered and
  `Iniciar mirroring`, not on the bench.

## Rutas de OSM: la fila de puntos entra en el pintor actual (`core/OsmRoute.kt`)

- **`OsmRoute` is the router-side input door**: `decode(text, name)` picks the format by the text
  (`"type"` + `"coordinates"` is GeoJSON, parsed with `JsonParser`; a leading `<` goes to `GpxKml`,
  the KML/GPX owner; anything else is an encoded polyline). `polyline(s, precision)` scales by
  10^digits, with `polyline6` in the name as the hint. `publish(pts, tag)` writes
  `KoveState.routeEnvelope` and raises `KoveState.routesFrame` (the framing Flow), so the phone
  (`MapRouteOverlay` + `MapPreviewActivity`) and the bike (`TftRoutePaint` + `renderRouteCard`) paint it
  as any SDK route, with **no new license**: `routeEnvelope` holds raw `LatLng` points.
- **The decoder is one function (`deltasOf`)**: `polyline` scales the deltas, and the unit test
  prints the same deltas the app reads. **The SDK `LatLng` clamps the latitude to ±90**, so the field
  symptom of a wrong precision is a route parked at the pole (a 6 km road read as 60 km). The test
  asserts the scale on the deltas, not on the clamped `LatLng`.
- **GeoJSON is `[lon, lat]`** (the standard), GPX/KML is `lat`/`lon` attributes: each format's order
  is read by its own decoder, and altitude is ignored (`[lon,lat,alt]` is legal). `points(pts)`
  yields `lat to lng`, the type `MapCentre.frameOf` and `MapRouteOverlay` consume.
- **`GpxKml.importFrom` routes non-XML text to `OsmRoute`**, so *Importar ruta* accepts `.geojson` /
  `.polyline` / `.txt` next to `.gpx` / `.kml`; imported roads keep living in `RouteStore`
  (`rememberCoord`) and under *Limpiar rutas*.
- **The guide of an OSM road needs its own steps (next phase)**: the SDK `Navigator` cannot guide a
  road Google did not compute, so that guide runs on the router's turn-by-turn (OSRM/Valhalla
  `maneuver`/`distance`/`instruction`) through `StepsDataService`/`TtsQueue`, with `CameraMirror`
  heading-up. **Physical test required**. And the Google tile layer does not draw the cycleway the
  road runs on — the visible layer for those roads is the licensed-layer decision documented above.

## The prefetch ring (`core/MapPrefetch.kt`, queued behind the visible screen)

- `MapPrefetch.plan` answers the **next beat** of the same gesture: the neighbour the pan reveals
  (`MapProject.tileBox` grown to `w*3`/`h*3` px — the corners rotate with the `bearing`, so the
  forward neighbour is inside the ring), the `z-1` layer a zoom-out needs, and the corridor of
  `KoveState.routeEnvelope` (the road the rider follows, sampled by `budget`).
- Keys are `"z_x_y_layer"` — the **cache key of `TftMapSource`** — so `cached` and the queue
  content skip what is already answered, and the plan goes to the **tail** of the queue:
  center-first is untouched, a prefetch never delays the visible screen. `tilePx` is passed, not
  assumed: the Kove tiles are `tile * scale` (512 px at scale 2), and the tile indices of
  `MapProject` are in that unit.
- `TftMapSource.fetchLoop` queues the plan only when `queue.size < 40` (a deep queue means a new
  visible screen is already waiting; a long corridor must never starve it), budget 40. The plan runs
  **only with the phone asleep**: awake, `fetchLoop` fetches sequentially on its own single connection
  and clears the queue, so the awake mirror neither queues nor prefetches (the behaviour it always had).
- 5 JVM tests (`MapPrefetchTest`): the ring excludes the visible box, the `z-1` layer fills the
  short ring (the plan mixes layers — asserted, not assumed), cached keys are never queued twice,
  the router corridor is on the plan, the budget caps and `z <= 2` answers nothing.

## Route family (`core/RouteFamily.kt`): ONROAD is the SDK, OFFROAD is the router

- **The Ajustes row `Rutas solo por caminos legales` is the engine door, not a road filter.** Off =
  `ONROAD` (the Navigation SDK routes and guides the asphalt set the app has always used). On =
  `OFFROAD` (`costing=motorcycle` on Valhalla, the only engine that puts a `track` and a legal camino
  on the road). It replaces the old **Guía OSM (router)** switch (`KEY_OSM_GUIDE` / `KoveState.osmGuiding`:
  deleted; an old pref does not make an SDK route ask the router), it persists as `KEY_LEGAL_PATHS`, and
  `KoveState.setLegalPathsOnly(on, from)` writes **one** line per change, so the log says the family in
  the words the rider reads, not a flag.
- **The public server's knobs were measured, and the knobs are not there**
  (`tmp/probes/2026-11-21-osm-offroad`): public OSRM answers `400 InvalidQuery` to every exclude knob
  (`exclude_av`, `exclude_features`, `exclude_preset`, `access`, `surface_type`), public Valhalla
  **ignores** `excludes`, `melexclude` and `exclude_unclassified` (Valladolid→Zamora answers the same
  104.2 km / 4157 s with all of them), and `max_alternates=3` / `alternatives=3` answer **one** route.
  The only knob the server answers is `costing` (Potes→Espama: auto 85.8 km, motorcycle 88.3, bicycle
  23.5, pedestrian 29.7), so `OFFROAD` is a **profile** switch and the road table is the legend.
- **The 4 route types are SDK knobs, so in OFFROAD they are painted disabled with the reason written**:
  `RouteFamily.typesEnabled(legalPathsOnly)` is true only for the SDK, `reasonDisabled(true)` is
  `el servidor público de rutas ignora las exclusas, sólo cambia el perfil de coste`, and `onRouteType` in
  `MainActivity` does **not** persist a pref for a row that cannot be honoured (a knob that only fails is
  not a rider control, and a disabled row that writes a pref is a lie in the ride).
- **The road table is the rider's legality legend, printed with the family.** `RouteFamily.ROAD_SET` is
  the set the road uses; `PATH_SET` marks what is **not legal for a motorcycle in Spain**
  (`cycleway`, `path` without access, `pedestrian`, `footway`, `steps`, `bridleway`, `access=private/no`).
  The Ajustes row prints the two sets and `RouteFamily.labelOf(on)`; the table is not an exclude request,
  because the server does not obey it.
- **The row model is one for the phone and the painted Kove card**: `RouteFamily.rowsOf(...)` answers
  `RouteRow(index, km, min, label, active)`; an ONROAD row is a route type the SDK answered (km and
  minutes), an OFFROAD row is `camino del router (N km de camino)` (`N` = `plan.roughKm`, the km of
  `rough` roads the router published), `●` marks the row the rider touched
  (`KoveState.selectedRow` / `setSelectedRow`, logged by the core), and `RouteFamily.rowLabel` is the
  label the phone and the Kove print. Today OFFROAD paints **one** row; the keys, the ring and the card
  are ready for N rows (`card/alt::<n>`).
- **`core/OsmValhalla.kt` is the Valhalla decoder** (`OsmSteps.decode` is OSRM-shaped and cannot read
  this reply): `shape` is **per leg**, `begin_shape_index` / `end_shape_index` point into that leg
  (inclusive), `length` is **km**, `time` is **seconds**, `type` is an **int** (`TYPES` maps the ints
  measured to the OSRM names so `OsmSteps.instr` / `OsmSteps.icon` read a Valhalla step the same way),
  `street_names` is an **array** (`namesOf` joins it with ` · `: `m.s("street_names")` on an array is `""`,
  which fabricates a road-less turn), `language` must be at **top level** for the Spanish instruction,
  and `rough` is the unpaved flag that adds `roughKm`. The road of the route is the leg shapes **joined**
  (the leg after a waypoint starts at the point the leg before ends at, and that duplicate is dropped:
  a repeated point is a 0 m step the progress bar reads as a stall). `OsmRoute.encode` is the encoder of
  the same format (the continuation bit `0x20` must be set in every non-last char: writing the 5 bits
  alone makes the decoder stop at the first char and read every delta as 0, which paints a route at
  (0,0)), and `OsmValhallaTest` builds its shape with `encode`, so no typed fixture goes stale.
- **`Bici` is deferred by the rider, not implemented.** The vehicle row (`Moto` / `Bici`), the bike
  thresholds (radar 500/250/100 m, off-route 300 m, `speedKmh = 20`, voice only) and `costing=bicycle` are
  **not** in the app: today both families ride as `Moto`. The SDK cannot guide a bike (`TWO_WHEELER`
  answers `NO_ROUTE_FOUND` outside the US, measured in Spain/Andorra), so a bike needs the app's own
  guidance, card, voice and camera, and `Rutas solo por caminos legales` would be forced off in `Bici`
  (a bike is not legal on a camino legal for a moto).
- 9 JVM tests (`RouteFamilyTest`) + 7 (`OsmValhallaTest`): the engine and the labels, the 4 types as SDK
  knobs and their disabled reason, the ONROAD rows in the order the rider reads them (minutes are integer
  `seconds / 60`: 2890 s = 48 min), the OFFROAD row and its `rough` km, the row press (touch + engine),
  the empty card, the family log line (one per change), the leg slice (2 + 3 − 1 = 4 points, no gap), the
  Spanish the server wrote, the `bodyOf` ask (`motorcycle` / `es` / `km` / `max_alternates`), and the
  6-digit shape that round trips.
- **Physical test required**: OFF off → the SDK routes and guides; ON on → `Calcular` asks Valhalla, the
  card paints `camino del router`, `Seguir` starts the router guide with the phone asleep, the Kove paints
  `card/alt::0`, and `KB/s entregados` is measured with `tools/fps.ps1`.

## Guía OSM (router propio, sin SDK): el interruptor, la guía en marcha y el recálculo

- **`legalPathsOnly` is the Ajustes switch, `osmRiding` is the guide running.** One flag was not the same
  thing: with the switch on, the rider presses `■` and `Calcular`. The switch stays on (it is a setting,
  `Calcular` keeps asking the router), but the 1 Hz tick, the `osmCam` collector of `MapPreviewActivity`
  and the handlebar icon read `osmRiding`, which `OsmNav.start` raises and `OsmNav.stop` lowers. With the
  single flag, `■` left the guide stopped **and the flag on**: the camera kept watching the road of a
  stopped guide, and `Calcular` asked the router for a route the rider was not guiding. `startOsmRide` is
  called **before** `OsmNav.start` so no transient state exists (`stop` lowers `osmRiding`).
- **Detecting is not recalculating.** `OsmGuide.offRoute` (the same 1 km as `RadarWatch`) warned, and the
  guide kept speaking the words of a road the rider no longer follows, with the TFT painting the old line.
  `core/OsmRecalc.kt` is the rule, `OsmNav.tick` executes it: **8 s sustained** off the line before asking
  (`OFF_S = 8`), and **no re-ask for 120 s** (`REASK_S = 120`) because the handlebar hotspot is the bike
  battery, which is the app battery.
- **A recalculation starts at the rider.** First waypoint is the position, then the stops **ahead** in the
  order of the route (projected on the line; the ones behind drop, the stop under the rider drops because
  its first leg is 0 m), and **the destination is kept** even when its projection falls outside the short
  0.3 km window: the short window is what is recalculated, not what is asked. `OsmRecalc.stopsOf` projects
  on `plan.pts` with the same `RoadPois.projectFull` km as the progress bar.
- **The memory is ticks of the guide, not the system clock.** `tickSecs` counts the 1 Hz beat, `start(plan)`
  wipes the memory, and the **plan signature** (`steps:metres:first:last`) opens a new memory. Metres and
  steps alone do not separate two parallel roads: a copy of the fixture 2.5 km east has the same steps, the
  same metres and the same turns, and it is a new plan. The endpoints are in the signature because the
  endpoints are what changes when the road moves.
- **`updatePosition` of the SDK does not run in the OSM guide, so the rider's position must be the camera
  centre.** `osmCam` puts the camera heading-up with the projected `bearing`; the SDK has no route to
  guide, so nothing moves the camera with the rider. **Physical test required** (guide running, phone
  asleep, Kove screen): the camera must follow the rider, not the road.
- **The door is blocked by the keyguard, not by the code.** The 2026-11-20 session had the phone locked
  mid-run (`isKeyguardShowing=true`) and the taps fell on the keyguard: the router's HTTP **200** and the
  start of `Seguir` are still unmeasured. The rider's fingers are required (the 403 of the Java
  `User-Agent` was fixed in `5e7def5`, and the request carries the app's `User-Agent`).
- 9 JVM tests (`OsmRecalcTest`, 201 in total): the beat does not ask until sustained, does not repeat in
  200 s, the rider is first, the stops behind drop, the destination is kept, the signature changes with a
  parallel road, a new guide wipes the memory and the first tick is not skipped.
