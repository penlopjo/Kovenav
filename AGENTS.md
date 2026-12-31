# KoveNav

Android app (Kotlin + Compose) for Kove 800X (petrol) handlebar integration: BLE handlebar key,
Google Maps/Places/Navigation, TFT screen mirroring, notification mirroring.

Package: `es.penlopjo.kovenav`

## Layout

- `app/src/main/java/es/penlopjo/kovenav/core/` — state, logging, GPX/KML, route store, map bands,
  route rules (RouteLine, RouteFamily, RouteCard, MapCentre, OsmRoute, OsmRecalc), route library
  (RouteLibrary pure + RouteLibraryStore in `filesDir`), range warning (RangeWarning pure +
  RangeWatcher sampling the bike/route flows), sun times (SunTimes pure + NightWatcher deriving the
  effective night palette from the chosen mode and the sun)
- `.../kove/` — BLE client, bonds, handlebar key, accessibility/notification services
- `.../mirror/` — TFT window/display launcher, map route overlay, paint panel + encoder, CPU wake lock
- `.../nav/` — navigation steps services
- `.../ui/` — Compose UI + theme; `ui/PhoneMapScreen.kt` is the phone map overlay, split by surface
  (hard rule 9): `PhoneSearchPlanning` (pill + chips + results), `PhoneMapGuidanceStack` (turn + radar),
  `PhoneMapRail` (left line), `PhoneMapPanelSlot` (layers), `PhoneMapBottomCards` (route card + telemetry),
  `PhoneMapTiles` (right column), `PhoneMapBands` (measured bands). `MapPreviewActivity` hosts the
  Navigation SDK `NavigationView` under it
- Activities: `MapPreviewActivity` (phone map = NavView), `ShareImportActivity` (exported share/open
  door: GPX/KML/GeoJSON files, Maps links, `geo:` and plain text; confirms Añadir/Sustituir/Cancelar,
  writes only through `RouteOps`, no ring keys). There is **no `TftActivity`** in the
  manifest: the Kove screen is painted by `MirrorService` (`espejo` awake, `pintado` asleep), and the
  bench that drives the paint path without the bike is `tools/tft-bank.ps1`.

## Build & run

- Windows: `.\gradlew.bat assembleDebug` (from repo root, cmd/PowerShell).
- Full check: `.\gradlew.bat test` (110 classes, 775 tests, 2026-12-26). The report lands in
  `app/build/reports/tests/testDebugUnitTest/index.html`, which the next `clean` wipes;
  `powershell -File tools/test-jvm.ps1` runs it and copies the XML and the HTML to
  `tmp/jvm/<date>-<slug>/`.
- Install: `.\gradlew.bat installDebug` (needs a device/emulator connected).
- Gradle via `gradle/libs.versions.toml` (version catalog): AGP, Kotlin Compose, secrets plugin.
- The rider cannot use the IDE debugger while the TFT is active. Diagnose TFT behavior with field
  logs and bench or device evidence instead; do not ask the rider to reproduce it under the debugger.

## Secrets

- `secrets.properties` holds `MAPS_API_KEY` (gitignored, never commit it, never print its value).
- `local.defaults.properties` is the fallback used by the `secrets-gradle-plugin`.
- Key is injected as manifest placeholder and as `BuildConfig.MAPS_API_KEY`.
- `keystore.properties` (gitignored, never commit it, same rules) feeds the release
  signing in `app/build.gradle.kts`: `storeFile`, `storePassword`, `keyAlias`,
  `keyPassword`. Without it the release builds unsigned, exactly as before.

## Hardware del rider

- **Intercomunicador Asmax S1** (manillar del rider): el rider usa llamadas y comunicación por él.
  Las llamadas entrantes llegan por notificación; la vía de respuesta realista es el intercomunicador
  (y el headset de audio Bluetooth), no la app. No diseñar una «llamada desde la moto» como si la
  app pudiera marcar o contestar desde el manillar: Android no concede `CALL_PHONE` a apps normales.

## Conventions

- Keep edits minimal and targeted; prefer existing file structure. Do not touch `.idea`, `.gradle`,
  `build/` directories.
- Session artifacts (logs, PNG, UI dumps, benchmark captures, test reports) go to `tmp/`, never to the
  repo root.
- After meaningful changes, commit with a clear message (git repo enabled).
- BLE/TFT code runs against real hardware (Kove handlebar, TFT screen); when changing those paths, warn
  that physical device testing is required.
- Think and plan in English. Write code and identifiers in English. Reply to the user in Spanish,
  briefly.

## Test artifacts (`tmp/`)

- **Every file a test, a probe, a benchmark or a field session produces goes to `tmp/`** (gitignored:
  never committed, never read by Gradle, never read by the app). The repo root is the repo: code, docs,
  Gradle.
- One dir per session `tmp/<area>/YYYY-MM-DD-slug/` (`field/`, `bench/`, `jvm/`, `sim/`, `sweeps/`,
  `device/`) with a `notes.txt`: what was measured, which build, which hardware, result. Captured
  evidence is never edited; the analysis goes in `notes.txt` / `stats.txt`.
- The field lines go in the **commit message**, not in the files. `tools/root-sweep.ps1` exits 1 on a
  root leak, and it is the last step of a closing chain.
- **Read `docs/testing.md` before running any session**: it owns the rules, the scripts
  (`capture.ps1`, `bench.ps1`, `fps.ps1`, `tft-bank.ps1`, `kove-shape.ps1`, `palette-audit.ps1`,
  `test-jvm.ps1`, `sweeps.ps1`, `size-check.ps1`), the retention, the reference benchmark numbers, the
  JVM class coverage and the field protocol.

## Hard rules (the ones that regress the app when forgotten)

1. **One design table.** `ui/theme/KoveDesign.kt` is the only source of shapes, spacing, strokes,
   elevations, control sizes, scrolls and the type scale. The phone reads `KoveShape.CARD.dp` /
   `KoveSp.CARD.sp` and the Kove panel reads `skin.dpf(KoveShape.CARD)` / `skin.sp(KoveSp.CARD)`, so a
   radius, a letter size, a 44 dp square or a panel inset **can only be defined once** and the two
   surfaces cannot drift. A new colour comes from `ui/theme/Color.kt`, **never a literal**. Shared
   surfaces live in `ui/KoveStyle.kt` (`koveSurface`, `koveCard`, `KoveSectionCard`, `KoveTileShell`,
   `KoveChipShell`, `KoveStatusChip`, `KovePillField`): a new panel/tile/chip goes through them, not
   through a hand-written `.background(..., RoundedCornerShape(14.dp))`. Details:
   `docs/design-tokens.md`.
2. **One surface, one door, one key, one ring.** A rider control has exactly one key, registered by the
   phone and painted by the panel. Two surfaces with two keys each is the bug that made `●` press the
   copy the rider was not looking at. `powershell -File tools/ring-keys.ps1` is the check (exit 1 = the
   bike ring is lying); a read-only surface (the route line) produces **no** key at all.
3. **State rules live in `KoveState`/core, never in a Compose layout.** The phone and the painted Kove
   panel draw the same Flows, so a layout-only rule lets the bike screen put two panels in one slot
   (`PanelSlotTest`). The same for the route card rules (`RouteCardRules`) and the route family.
4. **Bands are measured, never budgeted.** `MapTopBand`, `MapBottomBand` and `MapLeftBand` publish real
   edges through `onGloballyPositioned` (slot cleared by `DisposableEffect`), the SDK's own cards are
   measured walls (`wireSdkBandWatcher`), and `applyMapPadding` + `MapCentre.*PaddingPx` center the
   frame in the area the rider sees, not under the panels.
5. **A door without a log line cannot be checked in the field.** Every rider door writes one line per
   state change, in the words the rider reads. The guard goes **inside** the `LaunchedEffect` body,
   never wrapping it: an `if` around the effect removed the node on recomposition and the log never ran.
6. **Every route write goes through `RouteOps`** (`appendWp`, `removeWp`, `moveWp`, `clearRoute`,
   `invertWp`), so the log names the surface (`Ajustes`, `la carta`, `la TFT`). The silent
   `KoveRuntime.route.value = ...` + `RouteStore.save` writers are gone.
7. **Routes are `DRIVING` always** (SDK `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside the US, measured
   in Spain/Andorra), and the SDK exposes no knob for its guidance card, footer, ETA card, trip bar or
   tiles: the app measures them and paints between them.
8. **Scripts print ASCII only** (PowerShell 5.1 reads a `.ps1` in the system ANSI codepage, so accents
   arrive as mojibake). Spanish lives in the docs.
9. **No file of the app passes 600 lines.** `powershell -File tools/size-check.ps1` is the check
   (exit 1 = a file over the limit; it runs in the closing chain next to `root-sweep.ps1`). A file that
   long is where a rule gets lost, so it is split **by surface, not by line count**: one phone screen =
   one file (`ui/PhoneUiMain.kt`, `ui/PhoneUiRoutes.kt`, …, one per `Screen`; a screen with sections
   splits them by surface, as Ajustes does), one painted family = one
   file (`mirror/TftPanelCards.kt`, …), a service goes its lifecycle, its paint loop and its probes
   apart, and the shared widgets go to the file that owns the shape (`ui/KoveStyle.kt`). The rule
   comments travel **with** the code they describe: a rule comment left in the old file is a rule
   nobody reads. Splitting is **moving**, never rewriting: the keys, the log lines, the band names and
   the field words stay word for word, the public doors (`PhoneUi`, `MirrorService`, the activities) keep
   their signature, and private helpers become `internal` in their new file. `tools/ring-keys.ps1` lists
   the files it scans by name, so a new ring file enters the list the same day it is born; the
   phone-menu files (`ui/PhoneUi*.kt`) stay out of it (the panel never draws the menu).
10. **The TFT paints into the visible area, never the raw canvas.** The Kove firmware draws its chrome
   (top bar, bottom bar) **over** the start and end of the video and crops the sides (overscan), so the
   600x1024 canvas the app paints into is not what the rider sees: field photo 2026-12-10 19:22
   (`PantallaNoche.jpg`) showed the guidance header eaten by the top bar and the arrival footer entirely
   under the bottom one. `core/TftVisibleArea.kt` owns the insets: TOP 90 / BOTTOM 101 / SIDE 32 px
   on the 600x1024 canvas by default; the rider can adjust and persist the vertical insets in Settings.
   The default vertical values are approximate estimates from the later 20:37 field
   photo, not published firmware specifications; KoveMirror uses configurable top/bottom padding and
   does not establish their physical sizes (see `docs/tft-feed.md`). **Every** painted edge hangs from
   these insets: the guidance header and footer get their
   margins from the insets, the bands (`MapOverlayLayout.bandTopPx/bandBottomPx`) are measured inside
   them, and the side pieces (rail, tile column, telemetry) add `SIDE_PX` to the edge. A new painted
   piece that hangs from 0 of the raw canvas is the bug of 2026-12-10 coming back.

## Docs index (read only when the task touches that area)

| doc | read when the task touches |
| --- | --- |
| `docs/testing.md` | any test, probe, session, benchmark, `tmp/`, static checks, JVM class coverage, field protocol |
| `docs/design-tokens.md` | tiles, chips, cards, rows, rings, palette, night mode, transparency slider, token sweeps |
| `docs/nav-sdk.md` | anything the Nav SDK paints (guidance card, footer, trip bar, theme colours, force night) |
| `docs/map-ui.md` | search pill/chips/results, the `🗺`/`📍` slot, right tile column, escape ladder, top band, radar card |
| `docs/route-card.md` | route card, `🛣`, `Calcular`/`Seguir`/`Vaciar`, route type, framing, envelope, route rows |
| `docs/route-library.md` | route library (`RouteLibrary`/`RouteLibraryStore`), saved routes, favorites, `★`, «Rutas y tracks» (`PhoneUiRoutes*`) |
| `docs/wikiloc.md` | Wikiloc verdict (T4.3): **not integrated** — webview and Chrome both tried on the rider's phone, Wikiloc gives no live browser download; do not re-add a door without a site change |
| `docs/range-warning.md` | range/fuel warning (`RangeWarning`/`RangeWatcher`), reserve, hysteresis, the phone + TFT banner, "add gas station on route" door |
| `docs/night-mode.md` | night mode (`SunTimes`/`NightWatcher`), `Día`/`Noche`/`Auto` mode, the single `cycleNightMode` door, the cycling `🌙` control |
| `docs/weather.md` | route weather (`WeatherPlan`/`WeatherClient`/`WeatherWatcher`), Open-Meteo, pass times, the phone section + the card/TFT warning line, attribution |
| `docs/aemet-alerts.md` | AEMET alerts on route (Todo Fase D, D2): public keyless GeoJSON, `AemetAlerts`/`TarGz`/`AemetAlertClient`/`AemetAlertWatcher`, phone card + voice, Spain first country module |
| `docs/fall-sos.md` | fall detection and SOS (`FallDetector`/`SosService`/`SosSender`/`SosMessage`), the 30 s countdown with cancel, contacts from the system picker, the «Probar» button, masked phones in the log |
| `docs/route-line.md` | left progress line, rail marks, SDK road, internal recalc, rail height, SDK walls |
| `docs/tft-feed.md` | `MirrorService` (`espejo`/`pintado`), FGS consent, encoder bit factor, Kove preview, painted road |
| `docs/tft-tiles.md` | tile cache, the two engines, the `A` parallel gate, the prefetch ring, tile licensing |
| `docs/offline-maps.md` | the T4.1 support-map report (the user chooses the cartography: Google / OSM raster / OSM vector, both surfaces; licences, sizes, the spike plan); not started, do not program without approval |
| `docs/poi-offline.md` | offline POI search (Todo Fase D, D3): the OSM chips search the downloaded `.map` (Mapsforge), `OfflinePoiList` in the results slot, one door = the pill + the chips row, read-only rows |
| `docs/roadbook.md` | roadbook OpenRally (T4.2): parser `core/OpenRally.kt`, namespace y marcas, orden de fichero, fixture del ejemplo oficial CC BY 4.0, lotes 2 y 3 |
| `docs/dmd2-gap.md` | feature gap analysis against DMD2 (2026-12-31): master matrix, missing-features list (§2.7, tasks in `Todo.md` Fase E), feasibility notes, open rider decisions |
| `docs/osm-routes.md` | GPX/GeoJSON/polyline decoder, `Rutas solo por caminos legales` (ONROAD/OFFROAD), Valhalla, router guide + recalc |
| `docs/route-repair.md` | route repair (Todo Fase D, D4): `RouteRepair` cuts the flattened GPX list at >2 km gaps, keeps the longest path, drops <5 m duplicates and straightens zigzags; wired in `GpxKml.stopsOfText`, the only import door |
| `docs/map-tracks.md` | map tracks (Todo Fase D, D5): GPX layers the rider paints under the active road (`MapTracks`/`MapTrackStore`/`TrackStyles`), the «Tracks del mapa» section (import, hide, invert, style chips), both surfaces read the same Flow and the same style table |
| `docs/android-auto.md` | the Android Auto path (Rabidash): head-unit server on 5277, decode, paint to the TFT, sound to headset; not a head-unit, not a media mirror |
| `TODO-mando-ui.md` | the task list, the `[hardware]` rule, product and licence decisions |
| `Todo.md` | new features roadmap with implementation steps, order, dependencies and open decisions |

The area detail lives in each doc; AGENTS.md keeps only the rules that must never be forgotten.
