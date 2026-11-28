# tools/ring-keys.ps1
#
# The parity check of the QXS-001 focus ring keys (see core/RemoteUiKeys.kt).
#
# The ring is a KEY, and a key is a contract between two **sets** of files that never compile
# against each other: the phone registers and rings in Compose (`ui/PhoneMapScreen.kt`,
# `ui/PhoneMapControls.kt`, `ui/PhoneRouteCard.kt`, `ui/PhoneLayersPanel.kt`, split out of one
# file when the screen passed 1000 lines), and the panel registers and rings in its view tree
# (`mirror/TftPanelOverlay.kt`, `mirror/TftPanelTree.kt`, `mirror/TftPanelRender.kt`,
# `mirror/TftPanelRing.kt`). When the
# panel rings a key the phone does not draw, the ring the rider reads on the bike screen is a
# lie, and when the phone rings a key the panel labels differently (the historic `Seguir ruta` case:
# key `card-start` on the phone, key `Seguir ruta` on the panel, which is fixed: the **label** is
# `Seguir` on the two surfaces and the **key** is `card-start` on the two), the ring disappears from the
# bike screen on the most important button of the card.
#
# Scanning **one** file of each side is the bug the file lists exist to kill: on a clean tree the
# script reported `PILL` and `PILL_CLEAR` as keys the phone did not register, because the pill
# lives in `PhoneMapControls.kt` and the panel's cards live in `TftPanelRender.kt`.
#
# The rule the script enforces:
#
# 1. every key a registration site uses comes from `RemoteUiKeys` (a `const` or a builder), so
#    the two files cannot invent their own literal;
# 2. the panel's key set is a **subset** of the phone's: a key only the panel draws has no ring
#    to paint on the phone, so it is a key the rider cannot follow;
# 3. the keys the phone has and the panel does not are listed as phone-only, and the list is
#    explicit (the voice launcher and `★` need an Activity, so the panel cannot draw them; the
#    section ids of a list the panel does not paginate are the same kind of known gap).
#
# Run it after touching any of the phone ring files, any of the panel files, or `RemoteUiKeys`:
#
#   powershell -File tools/ring-keys.ps1
#
# Exit code 1 = drift. The JVM unit test (`app/src/test/.../RemoteUiRingTest.kt`) covers the
# builders and the uniqueness of the constants; this script covers the call sites.
#
# `ui/PhoneUi*.kt` is **not** checked: the menu was split into one file per screen (AGENTS.md,
# hard rule 9: `PhoneUi.kt` + `PhoneUiMain.kt` + `PhoneUiSearch.kt` + `PhoneUiTracks.kt` +
# `PhoneUiConnection.kt` + `PhoneUiSettings.kt` + `PhoneUiSettingsRoutes.kt` + `PhoneUiWidgets.kt`),
# and its keys are the titles of the main-screen tiles and the keys of the menu's search screen
# (owner `main`, see `RemoteUiKeys`), so there is no parity to keep: the panel never draws the menu.
# The list above is **by name**, so the new menu files stay out by the same rule. The coverage gap
# (the switches, permissions and permission rows of Tracks / Conexión / Ajustes) lives in
# `TODO-mando-ui.md` (P4).

param(
    # The two source files, overridable so the check can be run against a mutated copy (the
    # drift test: a key written as a literal, a panel key the phone does not draw).
    [string]$PhoneFile = "",
    [string]$PanelFile = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$keysFile = Join-Path $root "app/src/main/java/es/penlopjo/kovenav/core/RemoteUiKeys.kt"
# The phone screen is **not one file**: it was split (`PhoneMapScreen` + `PhoneMapControls` +
# `PhoneRouteCard` + `PhoneLayersPanel` + `PhoneGuidanceCards` + `PhoneMapTiles` + `PhoneSearchSurfaces`),
# the pill lives in `PhoneSearchSurfaces`,
# and the top-left guidance stack lives in `PhoneGuidanceCards`, so scanning only `PhoneMapScreen`
# reported drift on a clean tree (`PILL`, `PILL_CLEAR` as keys the phone registers and the script never
# looked at). The phone side is the whole ring package, and `ui/PhoneUi.kt` stays out for the rule
# written in the header of this script.
$uiDir = "app/src/main/java/es/penlopjo/kovenav/ui"
$phoneFiles = if ($PhoneFile) {
    @($PhoneFile)
} else {
    # The routes block is **not** a file of its own: `🛣` opens `Calcular` and the rows inside the route
    # card, so the card file is the whole ring package of the routes (the routes panel that carried a
    # second prefix is gone).
    @('PhoneMapScreen.kt', 'PhoneMapControls.kt', 'PhoneRouteCard.kt', 'PhoneLayersPanel.kt', 'PhoneGuidanceCards.kt', 'PhoneMapTiles.kt', 'PhoneSearchSurfaces.kt') |
        ForEach-Object { Join-Path $root "$uiDir\$_" }
}
# The panel is **not one file** either (`TftPanelOverlay` = the window and the tree, `TftPanelTree` =
# the columns that hang the keys, `TftPanelRender` = the cards, chips and rows), and the cards live in
# `TftPanelRender`, so scanning only the overlay reported drift on a clean tree (`PILL`, `PILL_CLEAR`).
# After the split of AGENTS.md rule 9 the keys live in `TftPanelTree.kt` (the tile column and the two
# pill doors), so the panel side is the **set of panel files that paint keys**, by name.
$mirrorDir = "app/src/main/java/es/penlopjo/kovenav/mirror"
$panelFiles = if ($PanelFile) {
    @($PanelFile)
} else {
    @('TftPanelOverlay.kt', 'TftPanelTree.kt', 'TftPanelRender.kt', 'TftPanelRing.kt', 'TftPanelPages.kt') |
        ForEach-Object { Join-Path $root "$mirrorDir\$_" }
}

foreach ($f in ($phoneFiles + $panelFiles + @($keysFile))) {
    if (-not (Test-Path $f)) { Write-Host "no existe $f"; exit 2 }
}

# The keys the phone registers/rings, by the name they have in RemoteUiKeys.
function KeysOf($text) {
    $set = New-Object System.Collections.Generic.HashSet[string]
    foreach ($m in [regex]::Matches($text, 'RemoteUiKeys\.([A-Za-z_]+)\s*(\()?')) {
        [void]$set.Add($m.Groups[1].Value)
    }
    return $set
}

$phoneText = ($phoneFiles | ForEach-Object { Get-Content -Raw $_ }) -join "`n"
$panelText = ($panelFiles | ForEach-Object { Get-Content -Raw $_ }) -join "`n"
$phone = KeysOf $phoneText
$panel = KeysOf $panelText

# The keys the panel draws **without** RemoteUiKeys (labels that are keys by construction,
# the quick chips and the POI categories, which both screens read from the same shared list),
# and the ones the panel labels with a word while the key is a glyph.
$knownSharedByData = @('QUICK_CHIPS', 'RoadPois.CATS')

# A registration site that writes its own literal is the drift the check exists to catch. The
# key is the **first** argument of `remoteUiTarget` / `remoteUiRing` / `ringSpec`, the second of
# `tile` / `glyph`, and the explicit `key =` / `id =` of `chip` / `MapChip` (the label is not the
# key, and the panel labels `Tráfico` with the key `🚗`).
$rawPhone = [regex]::Matches($phoneText, '(remoteUiTarget|remoteUiRing)\(\s*(\n\s*)?"|id\s*=\s*"')
$rawPanel = [regex]::Matches($panelText, 'ringSpec\(\s*"|(tile|glyph)\([^,]*,\s*"|key\s*=\s*"')
$rawKeys = @()
foreach ($m in $rawPhone) { $rawKeys += "phone: $($m.Groups[1].Value) con literal" }
foreach ($m in $rawPanel) { $rawKeys += "TFT: $($m.Groups[1].Value) con literal" }

# Known phone-only keys: their door is an Activity, so the panel cannot draw them, and the
# panel is documented to draw them un-rung. Their doors are **activities** (`pill-voice` abre el
# recognizador) y la **puerta de teclado** (`pill-field`: `●` enfoca el campo de la pill y el
# teclado del teléfono aparece; la TFT no tiene teclado), así que ninguna de las dos tiene
# paridad que mantener: el panel dibuja la pill sin anillo en esos dos controles.
#
# The alternatives section is **not** a gap: `🛣` is a tile of the phone column **and** of the panel
# column, and `renderRouteCard` in `TftPanelRender.kt` draws the `Calcular` / rows of the routes
# block **inside** the route card, with the `card` prefix the phone card carries, paginating
# `card/variants` with the same page window. There is **one** prefix: the routes panel that drew the
# section with a second prefix (`routes`) is gone, so the allowlist stays strict.
#
# `CHIP_RADAR_LIST` is not a gap: the panel draws the **same** key with the short `Radar` word,
# and it reaches the key through `catKey` (the builder), so the constant appears only on the
# phone, where the label is the long `Radar (lista)`.
# The phone guidance card has one extra stop square, `guidance-stop`: it is the phone card surface, and
# the right column keeps the shared `TILE_STOP` tile, which the panel draws. `PhoneGuidanceCards.kt` is
# scanned, so the card key is known, and the gap is documented: the bike screen stops guidance from the
# tile, not from the card.
$phoneOnlyAllowed = @('PILL_VOICE', 'PILL_FIELD', 'resCard', 'CHIP_RADAR_LIST', 'GUIDANCE_STOP')

# The ids of the scrollable sections (`SECTION_*`) are part of the contract of the scroll door
# too: the section the phone scrolls has to be paginated on the panel, or be a known gap. The gap,
# listed in `TODO-mando-ui.md`:
#
# - `SECTION_LAYERS`: the layers card of the bike screen fits in one page, so its door is not
#   needed (the phone's layers panel scrolls in pixels, see `remoteUiScrollable`);
# The routes section is **shared** (`card/variants`): the bike card paginates it with the same page
# window the phone list scrolls, so there is no routes gap to allowlist. The radar section is gone
# (`SECTION_RADARS` removed with the radar list of the card): the ring never had rows there, and
# the radar surface is now the layers `📷`, the radar card, the `Radar` category of the chips row
# (the pill opens the row) and the
# the strip marks.
$sectionPhoneOnly = @('SECTION_LAYERS')
# The tile column needs pages only on the smaller TFT; this is a viewport id, not a rider key.
$sectionPanelOnly = @('SECTION_TFT_TILES')

# A builder that maps a **label** to a key is not a key: the panel calling `catKey` is the panel
# using the phone's key for the `Radar` category (the panel shows the short word, the phone the
# long one, and one key carries both), not a key the phone does not draw.
$knownBuilders = @('catKey')

# `-contains` on a `HashSet[string]` is not reliable in PowerShell; `.Contains` is the method
# the set answers with.
$missingOnPanel = $phone | Where-Object {
    -not $panel.Contains($_) -and $phoneOnlyAllowed -notcontains $_ -and
    -not ($_ -like 'SECTION_*' -and $sectionPhoneOnly -contains $_)
}
$missingOnPhone = $panel | Where-Object {
    -not $phone.Contains($_) -and $knownBuilders -notcontains $_ -and
    -not ($_ -like 'SECTION_*' -and $sectionPanelOnly -contains $_)
}
$phoneOnly = $phone | Where-Object {
    -not $panel.Contains($_) -and ($phoneOnlyAllowed -contains $_) -or
    ($_ -like 'SECTION_*' -and $sectionPhoneOnly -contains $_)
}

Write-Host "claves del anillo: movil $($phone.Count) · TFT $($panel.Count)"
Write-Host "shared by data source (labels, one list): $($knownSharedByData -join ', ')"
Write-Host "known builders (label to key): $($knownBuilders -join ', ')"

$fail = $false

if ($rawKeys.Count -gt 0) {
    $fail = $true
    Write-Host "DRIFT: un registro escribe su propia literal (la clave debe venir de RemoteUiKeys):"
    foreach ($r in $rawKeys) { Write-Host "  $r" }
}
if ($missingOnPanel.Count -gt 0) {
    $fail = $true
    Write-Host "DRIFT: el movil anilla estas claves y la TFT no las dibuja (el anillo de la moto es mentira):"
    foreach ($k in $missingOnPanel) { Write-Host "  $k" }
}
if ($missingOnPhone.Count -gt 0) {
    $fail = $true
    Write-Host "DRIFT: la TFT anilla claves que el movil no registra (el anillo no se pinta en el movil):"
    foreach ($k in $missingOnPhone) { Write-Host "  $k" }
}
if ($phoneOnly.Count -gt 0) {
    Write-Host "phone-only (la TFT no las dibuja, o las dibuja por un builder): $($phoneOnly -join ', ')"
}

if ($fail) { exit 1 }
Write-Host "OK: el conjunto de claves de la TFT es subconjunto del del movil, y ningun registro escribe literales"
