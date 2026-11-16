# tools/ring-keys.ps1
#
# The parity check of the QXS-001 focus ring keys (see core/RemoteUiKeys.kt).
#
# The ring is a KEY, and a key is a contract between two files that never compile against
# each other: `ui/PhoneMapScreen.kt` registers and rings by it in Compose, and
# `mirror/TftPanelOverlay.kt` registers and rings by it in the panel's view tree. When the
# panel rings a key the phone does not draw, the ring the rider reads on the bike screen is a
# lie, and when the phone rings a key the panel labels differently (the `Seguir ruta` case:
# key `card-start` on the phone, key `Seguir ruta` on the panel), the ring disappears from the
# bike screen on the most important button of the card.
#
# The rule the script enforces:
#
# 1. every key a registration site uses comes from `RemoteUiKeys` (a `const` or a builder), so
#    the two files cannot invent their own literal;
# 2. the panel's key set is a **subset** of the phone's: a key only the panel draws has no ring
#    to paint on the phone, so it is a key the rider cannot follow;
# 3. the keys the phone has and the panel does not are listed as phone-only, and the list is
#    explicit (the voice launcher and `★` need an Activity, so the panel cannot draw them).
#
# Run it after touching any of the three files:
#
#   powershell -File tools/ring-keys.ps1
#
# Exit code 1 = drift. The JVM unit test (`app/src/test/.../RemoteUiRingTest.kt`) covers the
# builders and the uniqueness of the constants; this script covers the call sites.
#
# `ui/PhoneUi.kt` is **not** checked: its keys are the titles of the main-screen tiles (owner
# `main`), and the panel never draws the main screen, so there is no parity to keep. Its
# coverage gap (only tiles are rung) lives in `TODO-mando-ui.md` (P4).

param(
    # The two source files, overridable so the check can be run against a mutated copy (the
    # drift test: a key written as a literal, a panel key the phone does not draw).
    [string]$PhoneFile = "",
    [string]$PanelFile = ""
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$keysFile = Join-Path $root "app/src/main/java/es/penlopjo/kovenav/core/RemoteUiKeys.kt"
$phoneFile = if ($PhoneFile) { $PhoneFile } else { Join-Path $root "app/src/main/java/es/penlopjo/kovenav/ui/PhoneMapScreen.kt" }
$panelFile = if ($PanelFile) { $PanelFile } else { Join-Path $root "app/src/main/java/es/penlopjo/kovenav/mirror/TftPanelOverlay.kt" }

foreach ($f in @($keysFile, $phoneFile, $panelFile)) {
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

$phoneText = Get-Content -Raw $phoneFile
$panelText = Get-Content -Raw $panelFile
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
# panel is documented to draw them un-rung.
#
# `PREFIX_PANEL` is the second known gap, and it is listed in `TODO-mando-ui.md` (P4): the panel
# layers card draws no alternatives section, so the layers panel of the bike screen has no
# `Calcular` / `Alternativas` / route rows, and the rider cannot swap a route mid-ride on the
# bike screen. It is allowed **as a known gap**, not as a rule: the day the panel draws the
# section, the allowlist entry is deleted and the check is strict again.
$phoneOnlyAllowed = @('PILL_VOICE', 'resCard', 'PREFIX_PANEL')

# `-contains` on a `HashSet[string]` is not reliable in PowerShell; `.Contains` is the method
# the set answers with.
$missingOnPanel = $phone | Where-Object { -not $panel.Contains($_) -and $phoneOnlyAllowed -notcontains $_ }
$missingOnPhone = $panel | Where-Object { -not $phone.Contains($_) }
$phoneOnly = $phone | Where-Object { -not $panel.Contains($_) -and $phoneOnlyAllowed -contains $_ }

Write-Host "claves del anillo: movil $($phone.Count) · TFT $($panel.Count)"
Write-Host "shared by data source (labels, one list): $($knownSharedByData -join ', ')"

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
    Write-Host "phone-only (la TFT no las puede dibujar, puerta de Activity): $($phoneOnly -join ', ')"
}

if ($fail) { exit 1 }
Write-Host "OK: el conjunto de claves de la TFT es subconjunto del del movil, y ningun registro escribe literales"
