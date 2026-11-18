param(
    [string]$Slug = 'bench',
    [int]$Seconds = 0,          # 0 = dump the ring buffer now; N = ride N seconds, then dump
    [switch]$Clear,             # clear the ring buffer first (the session starts clean)
    [switch]$Grow,              # adb logcat -G 16M (the default buffer is small)
    [string]$Serial = '',
    [string]$From = '',         # summarize a capture that is already in tmp (no device needed)
    [string]$Note = ''
)

# The field benchmark: the numbers of the TFT frame, measured on the bike, not in the JVM.
#
# The app prints one line per beat with the time the rider pays for
# (`mirror/TftPanelOverlay` and the TCP writer): `frame X ms (panel P · teselas T · capa C)`,
# `escritura TCP X ms (peor P, L lentas)`, `ultimo pintado X ms (subida S · swap W)`. This script
# captures a ride and turns those lines into min / p50 / p90 / max, so a change in the panel, the
# tile cache, the layer or the writer is answered with numbers, not with "se ve mas fluida".
#
#   powershell -File tools/bench.ps1 -Slug panel-cache -Clear -Grow -Seconds 300 -Note 'tejas y capa'
#   powershell -File tools/bench.ps1 -Slug tft-idle                       # dump the buffer now
#   powershell -File tools/bench.ps1 -From tmp/bench/2026-11-18-tft-frames/bench.log
#
# The capture is a dump of the ring buffer, not a background process: the ride carries the phone
# in the pocket, so the hand-free way is ride, stop, pull the whole buffer.
#
# The buffer is **binary** (the wrapped records are not text), so the numbers are read after
# stripping the NUL bytes: reading `frame .* ms` straight from the raw bytes gives a number that
# counts the noise (measured: p50 of the TCP write 16 ms in the raw file vs 0 ms in the clean one).
# `bench.log` stays raw as evidence; `bench.clean.log` is the sanitized copy the stats read.
#
# Exit 1 when the ride produced no `frame` line: nothing was measured, the session is empty.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

function Resolve-Adb($root) {
    $lp = Join-Path $root 'local.properties'
    if (Test-Path $lp) {
        $line = (Select-String -Path $lp -Pattern '^sdk\.dir=' -ErrorAction SilentlyContinue).Line
        if ($line) {
            $sdk = ($line -replace '^sdk\.dir=', '') -replace '\\:', ':' -replace '\\\\', '\'
            $p = Join-Path $sdk 'platform-tools\adb.exe'
            if (Test-Path $p) { return $p }
        }
    }
    return 'adb'
}

function Stat($nums) {
    if (-not $nums) { return 'sin datos' }
    $s = $nums | Sort-Object
    # p50 es la mediana, no la media: con 3 lecturas la media es la lectura del medio, con 200
    # lecturas la media es el promedio, y llamar p50 a la media disfraza una cola larga de 13 ms
    $m = [int][math]::Ceiling(0.5 * ($s.Count - 1))
    $p = [int][math]::Ceiling(0.9 * ($s.Count - 1))
    "min $($s[0]) | p50 $($s[$m]) | p90 $($s[$p]) | max $($s[-1])"
}

$stamp = Get-Date -Format 'yyyy-MM-dd'

if ($From) {
    $raw = $From
    if (-not (Split-Path $raw -IsAbsolute)) { $raw = Join-Path $root $From }
    if (-not (Test-Path $raw)) { "no existe la captura: $raw"; exit 1 }
    $dir = Split-Path $raw -Parent
}
else {
    $adb = Resolve-Adb $root
    $target = if ($Serial) { "$adb -s $Serial" } else { $adb }
    & cmd /c "$target get-state > NUL 2>&1"
    if ($LASTEXITCODE -ne 0) {
        "el telefono no esta listo (get-state no dio 0). Comprueba: $adb devices"
        exit 1
    }
    $slug = ($Slug -replace '[^a-zA-Z0-9-]', '-')
    $dir = Join-Path $root "tmp\bench\$stamp-$slug"
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $raw = Join-Path $dir 'bench.log'
    if ($Grow)  { & cmd /c "$target logcat -G 16M" | Out-Null }
    if ($Clear) { & cmd /c "$target logcat -c" | Out-Null }
    if ($Seconds -gt 0) {
        "capturando $Seconds s: usa el mando y la bici, la captura sale al final"
        Start-Sleep -Seconds $Seconds
    }
    cmd /c "$target logcat -d -v time > `"$raw`""
}

# adb writes the console codepage (Windows-1252), not UTF-8: read the bytes with the system
# ANSI encoding, or the accents arrive as U+FFFD and the regexes of the words stop matching.
$bytes = [IO.File]::ReadAllBytes($raw)
$text = ([Text.Encoding]::Default.GetString($bytes)) -replace "`0", ''
$clean = Join-Path $dir 'bench.clean.log'
[IO.File]::WriteAllText($clean, $text)

$frame = @(); $panel = @(); $tiles = @(); $layer = @(); $tcp = @(); $tcpWorst = @(); $mem = @()
foreach ($line in ($text -split "`r?`n")) {
    # The lazy `.*?` matters: the panel number is inside `(panel 3 · teselas 1 · capa 2)`, so a
    # greedy `.* panel` never matches (the space before `panel` is a parenthesis).
    if ($line -match 'frame (\d+) ms .*?panel (\d+).*?teselas (\d+).*?capa (\d+)') {
        $frame += [int]$Matches[1]; $panel += [int]$Matches[2]
        $tiles += [int]$Matches[3]; $layer += [int]$Matches[4]
    }
    if ($line -match 'teselas (\d+) en memoria') { $mem += [int]$Matches[1] }
    if ($line -match 'TCP (\d+) ms \(peor (\d+)') { $tcp += [int]$Matches[1]; $tcpWorst += [int]$Matches[2] }
}

$sess = Split-Path $dir -Leaf
$lines = @(
    $(if ($From) { "analisis de la sesion: $sess" } else { "sesion: $sess" }),
    "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))",
    "que midio: " + $(if ($Note) { $Note } else { '(rellena)' }),
    'orden de la prueba: (rellena)',
    '',
    "lecturas de frame: $($frame.Count)",
    "frame ms        : $(Stat $frame)",
    "panel ms        : $(Stat $panel)",
    "teselas pintadas: $(Stat $tiles)",
    "teselas mem     : $(Stat $mem)",
    "capa            : $(Stat $layer)",
    "escritura TCP ms: $(Stat $tcp)",
    "peor escritura  : $(Stat $tcpWorst)",
    '',
    'resultado: (rellena, y la linea de campo que lo dice)'
)
# -From re-reads a capture that already has its notes, so the numbers go to stats.txt and
# notes.txt is not touched (the evidence of the session keeps its own words).
$noteFile = if ($From) { 'stats.txt' } else { 'notes.txt' }
# WriteAllLines: UTF-8 without BOM (Set-Content -Encoding UTF8 adds one under PowerShell 5.1).
[IO.File]::WriteAllLines((Join-Path $dir $noteFile), $lines)

"sesion: tmp\bench\$sess"
foreach ($l in $lines) { $l }

if ($frame.Count -eq 0) { 'el log no tiene ninguna linea de frame: la TFT no pinto en la sesion'; exit 1 }
exit 0
