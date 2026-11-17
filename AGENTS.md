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
- Activities: `MapPreviewActivity` (phone map = NavView), `TftActivity`

## Build & run

- Windows: `.\gradlew.bat assembleDebug` (from repo root). Use `gradlew.bat` on cmd/PowerShell.
- Full check: `.\gradlew.bat test`
- Install: `.\gradlew.bat installDebug` (needs a device/emulator connected)
- Gradle via `gradle/libs.versions.toml` (version catalog): AGP, Kotlin Compose, secrets plugin.

## Secrets

- `secrets.properties` holds `MAPS_API_KEY` (gitignored, never commit it, never print its value).
- `local.defaults.properties` is the fallback used by the `secrets-gradle-plugin`.
- Key is injected as manifest placeholder and as `BuildConfig.MAPS_API_KEY`.

## Conventions

- Keep edits minimal and targeted; prefer existing file structure.
- Do not touch `.idea`, `.gradle`, `build/` directories.
- After meaningful changes, commit with a clear message (git repo enabled).
- BLE/TFT code runs against real hardware (Kove handlebar, TFT screen); when
  changing those paths, warn that physical device testing is required.
- Think and plan in English. Write code and identifiers in English. Reply to the user in Spanish, briefly. 