param(
    [string]$Slug = 'test',        # session slug for tmp/jvm/<date>-<slug>
    [string]$Filter = '',          # --tests filter: a class or a method
    [switch]$NoCopy                # run only, leave the report in app/build
)

# Runs the JVM unit tests and leaves the report in `tmp/jvm/<date>-<slug>/`.
#
# `.\gradlew.bat test` prints a pass/fail count and writes the report under `app/build/`, which
# the next `clean` wipes. A run that measured something (a route frame, a ring key set, a tile
# band, a radar corridor, the 150 dp floor of the search row) has to leave its XML and its HTML
# in `tmp/`, so the numbers of the previous runs can be compared with this one and the evidence
# survives the next build.
#
#   powershell -File tools/test-jvm.ps1                                        # the 15 test classes
#   powershell -File tools/test-jvm.ps1 -Slug route-frame -Filter es.penlopjo.kovenav.RouteFrameTest
#   powershell -File tools/test-jvm.ps1 -Slug ring -NoCopy                     # run, no copy
#
# Exit code is gradle's, so a check chain works: `test-jvm.ps1 && ring-keys.ps1 && root-sweep.ps1`.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format 'yyyy-MM-dd'
$slug = ($Slug -replace '[^a-zA-Z0-9-]', '-')
$dir = Join-Path $root "tmp\jvm\$stamp-$slug"
New-Item -ItemType Directory -Force -Path $dir | Out-Null

$gradlew = Join-Path $root 'gradlew.bat'
# `test` is the lifecycle task, and it does not accept `--tests` (measured: "Unknown
# command-line option '--tests'"). A filter goes to the debug variant, which is the one that
# has the 15 test classes; a filter on the whole `test` also fails because the release variant
# has no test to run.
$task = 'test'
if ($Filter) { $task = "testDebugUnitTest --tests $Filter" }
$log = Join-Path $dir 'gradle-out.txt'

# cmd does the redirection: PowerShell decodes the stdout of an external program, which is fine
# for a console and not fine for the bytes gradle writes.
cmd /c "$gradlew $task > $log 2>&1"
$code = $LASTEXITCODE

Get-Content $log | Select-Object -Last 8

$res = Join-Path $root 'app\build\test-results\testDebugUnitTest'
$rep = Join-Path $root 'app\build\reports\tests\testDebugUnitTest'

$tests = 0; $fail = 0; $err = 0; $skip = 0; $secs = 0.0
foreach ($x in (Get-ChildItem $res -Filter '*.xml' -ErrorAction SilentlyContinue)) {
    [xml]$d = Get-Content -LiteralPath $x.FullName
    $su = $d.testsuite
    $tests += [int]$su.tests
    $fail  += [int]$su.failures
    $err   += [int]$su.errors
    $skip  += [int]$su.skipped
    $secs  += [double]$su.time
}

if (-not $NoCopy) {
    Copy-Item -LiteralPath $res -Destination (Join-Path $dir 'xml') -Recurse -Force -ErrorAction SilentlyContinue
    if (Test-Path $rep) { Copy-Item -LiteralPath $rep -Destination (Join-Path $dir 'report') -Recurse -Force }
}

$note = @(
    "sesion: $stamp-$slug",
    "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))",
    "tarea:  gradlew $task",
    "tests:  $tests | fallidas $fail | errores $err | omitidas $skip | $([math]::Round($secs,1)) s",
    "exit:   $code",
    'informe: ' + $(if ($NoCopy) { 'app/build/reports/tests/testDebugUnitTest/index.html (sin copia)' } else { "tmp/jvm/$stamp-$slug/report/index.html" }),
    'despues: powershell -File tools/ring-keys.ps1 y powershell -File tools/root-sweep.ps1',
    'que midio esta prueba: (rellena)',
    'resultado en campo:   (rellena: la TFT y el manillar no se prueban en el JVM)'
)
Set-Content -LiteralPath (Join-Path $dir 'notes.txt') -Value $note -Encoding UTF8

"total: tests $tests, fallidas $fail, errores $err, exit $code"
if (-not $NoCopy) { "copiado a: $dir" }
exit $code
