param(
    [switch]$SweepRoot,      # move to tmp/device/ any artifact that appeared in the repo root
    [switch]$Force,          # rewrite tmp/README.md
    [int]$CleanDays = 0      # delete session dirs older than N days (0 = keep everything)
)

# The single scratch area of KoveNav: `tmp/`.
#
# Every file a test, a probe, a benchmark or a field session produces lands in `tmp/`, and the
# repo root stays the repo (code, docs, gradle). The rule is not cosmetic: the root held ~70 log,
# PNG and uiautomator dumps, 48 of them **tracked**, 63 MB of `keys-*.log` inside git, and a
# `git clean` or a `gradlew clean` deletes the evidence of the sessions that were being measured.
#
# The layout is one array: the dirs, `tmp/README.md` and `tools/capture.ps1` take it from here,
# so the tree the scripts create and the tree the docs describe cannot drift.
#
#   powershell -File tools/tmp-setup.ps1                # tree + README
#   powershell -File tools/tmp-setup.ps1 -SweepRoot     # plus: sweep the leaks of the root
#   powershell -File tools/tmp-setup.ps1 -CleanDays 21  # drop session dirs older than 21 days
#
# The canonical rules are in `docs/testing.md`. `tmp/README.md` is generated from the same array
# and only carries the layout, so the areas are defined once.
#
# This script prints ASCII only: Windows PowerShell 5.1 reads a `.ps1` as the system ANSI code,
# so accents in the source arrive as mojibake. The docs are where the Spanish lives.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$tmp = Join-Path $root 'tmp'

$areas = [ordered]@{
    'device'  = 'inbox: lo ultimo que se saco del telefono (se vacia al preparar)'
    'field'   = 'sesiones de campo con la bici: log del app, capturas, volcados de la vista'
    'bench'   = 'corridas de benchmark: logcat cronometrado, notas y numeros de frame'
    'jvm'     = 'informes de los tests JVM, una copia por corrida'
    'sim'     = 'entradas de las sondas sin hardware: preview, png-probe, volcados Directions'
    'sweeps'  = 'salidas de token-sweep, tft-token-sweep y ring-keys'
}

foreach ($a in $areas.Keys) {
    New-Item -ItemType Directory -Force -Path (Join-Path $tmp $a) | Out-Null
}

$readme = Join-Path $tmp 'README.md'
if ($Force -or -not (Test-Path $readme)) {
    $lines = @(
        '# Directorio de pruebas (`tmp/`)',
        '',
        'Los ficheros de las pruebas, las sondas, los benchmarks y las sesiones de campo van',
        'aqui. El directorio esta en `.gitignore`: no se commitea, no lo lee Gradle, no lo lee',
        'el app. Las reglas y los comandos estan en `docs/testing.md` (la referencia canonica).',
        '',
        '## Areas',
        '```',
        'tmp/',
        '  README.md   este fichero, generado por tools/tmp-setup.ps1',
        '  <area>/     una carpeta por sesion: AAAA-MM-DD-slug'
    )
    foreach ($a in $areas.Keys) { $lines += "  $a/       $($areas[$a])" }
    $lines += @('```', '', '## Nombres', '')
    $lines += @('',
        'Una sesion = una carpeta `tmp/<area>/AAAA-MM-DD-slug/` (slug en minusculas, sin acentos,',
        '15-30 letras). La carpeta lleva `notes.txt` con que se midio, con que build, en que',
        'hardware y cual fue el resultado. Las subcarpetas `logs/`, `screens/`, `dumps/` y',
        '`pulls/` son las que crea `tools/capture.ps1`.',
        '',
        'La raiz del repo no guarda artefactos: `tools/root-sweep.ps1` los mueve aqui.'
    )
# WriteAllLines (not Set-Content -Encoding UTF8): Windows PowerShell 5.1 writes a BOM with
# Set-Content, and the notes are read as text by hand, by grep and by python.
[IO.File]::WriteAllLines($readme, $lines)
}

if ($CleanDays -gt 0) {
    $cut = (Get-Date).Date.AddDays(-$CleanDays)
    $gone = 0
    foreach ($a in $areas.Keys) {
        $area = Join-Path $tmp $a
        Get-ChildItem -LiteralPath $area -Directory | Where-Object { $_.LastWriteTime -lt $cut } |
            ForEach-Object { Remove-Item -LiteralPath $_.FullName -Recurse -Force; $gone++ }
    }
    "limpiadas $gone sesion(es) de mas de $CleanDays dias"
}

# The inbox is emptied: it is the landing zone of the last pull, not a history.
$inbox = Join-Path $tmp 'device'
if (Test-Path $inbox) {
    Get-ChildItem -LiteralPath $inbox -Force | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
}

if ($SweepRoot) { & (Join-Path $PSScriptRoot 'root-sweep.ps1') }

"entorno de pruebas listo: $tmp"
foreach ($a in $areas.Keys) { "  tmp\$a  - $($areas[$a])" }
