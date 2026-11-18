param(
    [string]$Slug = 'sesion',
    [string]$Serial = '',
    [switch]$Log,      # app log (kovenav.log) + the logcat ring buffer
    [switch]$Screen,   # screenshot of the phone
    [switch]$Dump,     # uiautomator view tree (the panel and the phone ring)
    [switch]$Pulls,    # what the app wrote in its external files dir (the TFT PNG dumps)
    [switch]$All,
    [string]$Note = ''
)

# One session, one folder, pulled in one command: `tmp/field/<date>-<slug>/`.
#
# The field sessions produced the evidence of the fixes (the tile band, the frame ms, the ring
# key of the route row), and the files landed loose in the repo root. The app writes its own log
# and the TFT frame dumps in its external files dir, so the pull is `run-as` (the app is
# debuggable, so run-as reads that dir on Android 11+ without root).
#
#   powershell -File tools/capture.ps1 -Slug tft-frames -All -Note 'el frame de la TFT con tejas'
#   powershell -File tools/capture.ps1 -Slug ring -Dump -Screen
#   powershell -File tools/capture.ps1 -Slug log-bench -Log -Serial pbf6aeyp5p4dxss4
#
# The binary pulls are redirected by `cmd`, not by PowerShell: PowerShell decodes the stdout of
# the external program and that kills a PNG.
#
# The rules of the tree, the naming and the retention are in `docs/testing.md`.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$pkg = 'es.penlopjo.kovenav'
$appDir = "/storage/emulated/0/Android/data/$pkg/files"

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

$adb = Resolve-Adb $root
$target = if ($Serial) { "$adb -s $Serial" } else { $adb }

# A device that is **offline** makes `exec-out` block in "- waiting for device -" and the pull
# writes an empty file that reads as a capture, so the state is asked before capturing. The exit
# code is the answer: `adb get-state` is 0 only when the device is ready (an error record from
# stderr under $ErrorActionPreference=Stop is why the text is not read).
& cmd /c "$target get-state > NUL 2>&1"
if ($LASTEXITCODE -ne 0) {
    "el telefono no esta listo (get-state no dio 0). Comprueba: $adb devices"
    exit 1
}

$stamp = Get-Date -Format 'yyyy-MM-dd'
$slug = ($Slug -replace '[^a-zA-Z0-9-]', '-')
$dir = Join-Path $root "tmp\field\$stamp-$slug"
foreach ($s in @('logs', 'screens', 'dumps', 'pulls')) {
    New-Item -ItemType Directory -Force -Path (Join-Path $dir $s) | Out-Null
}

$captured = @()

function Pull-Cmd($line, $out) {
    cmd /c "$line > `"$out`""
    if ((Test-Path $out) -and ((Get-Item $out).Length -gt 0)) { $captured += $out }
}

if ($Log -or $All) {
    Pull-Cmd "$target exec-out run-as $pkg cat $appDir/logs/kovenav.log" (Join-Path $dir 'logs\kovenav.log')
    Pull-Cmd "$target logcat -d -v time" (Join-Path $dir 'logs\logcat.txt')
}

if ($Screen -or $All) {
    Pull-Cmd "$target exec-out screencap -p" (Join-Path $dir 'screens\phone.png')
}

if ($Dump -or $All) {
    & cmd /c "$target shell uiautomator dump /sdcard/window_dump.xml" | Out-Null
    & cmd /c "$target pull /sdcard/window_dump.xml `"$dir\dumps\ui.xml`"" | Out-Null
    & cmd /c "$target shell rm /sdcard/window_dump.xml" | Out-Null
    if ((Test-Path "$dir\dumps\ui.xml") -and ((Get-Item "$dir\dumps\ui.xml").Length -gt 0)) { $captured += "$dir\dumps\ui.xml" }
}

if ($Pulls -or $All) {
    $listing = & cmd /c "$target shell find $appDir -type f" 2>$null
    foreach ($line in ($listing -split "`r?`n")) {
        $f = $line.Trim()
        if ($f -notmatch '^/.*\.(png|log|txt|gpx|kml|json)$') { continue }
        $name = Split-Path $f -Leaf
        Pull-Cmd "$target exec-out run-as $pkg cat $f" (Join-Path $dir "pulls\$name")
    }
}

$model = (& cmd /c "$target shell getprop ro.product.model" 2>$null | Select-Object -First 1).Trim()
$rel = (& cmd /c "$target shell getprop ro.build.version.release" 2>$null | Select-Object -First 1).Trim()

$note = @(
    "sesion: $stamp-$slug",
    "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))",
    "telefono: $model | Android $rel | build debug",
    "hardware: (rellena: Kove TFT 600x1024, manillar QXS-001, llave del manillar)",
    "que se midio: " + $(if ($Note) { $Note } else { '(rellena)' }),
    'orden de la prueba: (rellena)',
    'resultado: (rellena)',
    "capturados: $($captured.Count) ficheros",
    'no se edita lo capturado: es la evidencia. El analisis escribe aqui mismo, en notes.txt'
)
Set-Content -LiteralPath (Join-Path $dir 'notes.txt') -Value $note -Encoding UTF8

"sesion: tmp\field\$stamp-$slug"
foreach ($c in $captured) { "  " + (Split-Path $c -Leaf) + "  $([math]::Round((Get-Item $c).Length / 1KB, 1)) KB" }
if ($captured.Count -eq 0) { '  nada capturado: el telefono esta offline o la ruta no existe (run-as pide un app debuggable)' }
