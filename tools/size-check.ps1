# tools/size-check.ps1
#
# Hard rule: no file of the app (app/src/main/java) passes 600 lines. A file that long is the
# place where a rule gets lost: the phone screen of 1900 lines had its escape door, its ring keys
# and its section rules written in six blocks of the same file, and the split into one file per
# screen is what makes a rule readable and greppable.
#
# The limit is the **file** (one class, one set of top-level functions), not the class declaration:
# a Kotlin file is the unit a reviewer reads, and a screen, a service or a paint engine that
# reaches 600 lines has more than one responsibility in it.
#
# Scope: `app/src/main/java` only. The JVM tests are exempt (a test is a table, and
# `RemoteUiRingTest.kt` is one table of key builders, so splitting it would split the table).
#
# Run it before closing a session (it is part of the closing chain, next to root-sweep):
#
#   powershell -File tools/size-check.ps1
#   powershell -File tools/size-check.ps1 -Top 20   # the ranking, to plan the next split
#
# Exit code 1 = a file is over the limit, exit 0 = clean.
#
# The split rule (see AGENTS.md, hard rule 9): the file is cut **by surface**, not by line count.
# One phone screen = one file, one painted family = one file, a service goes its lifecycle / its
# paint loop / its probes apart, and the rule comments travel **with** the code they describe.

param(
    [int]$Top = 0,
    [int]$Limit = 600
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root "app/src/main/java"

if (-not (Test-Path $src)) { Write-Host "no existe $src"; exit 2 }

$rows = Get-ChildItem -Path $src -Recurse -Filter *.kt |
    ForEach-Object {
        [pscustomobject]@{
            lines = (Get-Content $_.FullName).Count
            path  = $_.FullName.Replace($root, "").Trim('\')
        }
    } | Sort-Object -Descending lines

# The forced array is part of the rule: with `$over` as a single object (one file over the limit),
# `$over.Count` is empty, `"" -gt 0` es falso, and the guard printed **OK** on the file that was over
# (medido: TftPanelOverlay.kt llegó a 603 y el script dijo OK). A guard that says OK on the case it
# exists to catch is the door without a log line (norma dura 5).
$over = @($rows | Where-Object { $_.lines -gt $Limit })

if ($Top -gt 0) {
    Write-Host "ranking de ficheros (limite $Limit):"
    $rows | Select-Object -First $Top | ForEach-Object {
        Write-Host ("  {0,5} {1}" -f $_.lines, $_.path)
    }
    Write-Host ("pasan el limite: {0}" -f $over.Count)
    exit 0
}

if ($over.Count -gt 0) {
    Write-Host "DRIFT: ficheros por encima del limite de $Limit lineas (se parten por superficie, no por cuenta de lineas):"
    foreach ($r in $over) { Write-Host ("  {0,5} {1}" -f $r.lines, $r.path) }
    exit 1
}

Write-Host "OK: ningun fichero de app/src/main/java pasa $Limit lineas (max $($rows[0].lines) en $($rows[0].path))"
