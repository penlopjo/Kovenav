param(
    [string]$Slug = 'sweeps',
    [switch]$Apply            # run the token sweeps (they EDIT the UI files), not only the check
)

# The static checks of the repo, with their output saved in `tmp/sweeps/<date>-<slug>/`.
#
# `tools/ring-keys.ps1` is a **check** (exit 1 = the QXS focus ring drifted between the phone
# and the bike panel). `tools/token-sweep.py` and `tools/tft-token-sweep.py` are **formatters**:
# they rewrite the hand-written literals of `ui/*.kt` and of the panel view tree into the slots of
# `ui/theme/KoveDesign.kt`, so the phone and the Kove screen cannot drift. A formatter is not run
# as a check: it edits code, so it runs only when asked, and the review is `git diff`.
#
#   powershell -File tools/sweeps.ps1          # ring-keys only, output saved
#   powershell -File tools/sweeps.ps1 -Apply   # the two sweeps + the check (git diff despues)
#
# Exit code = ring-keys' exit code. The chain that closes a task in `TODO-mando-ui.md` is
# `test-jvm.ps1`, `ring-keys.ps1` (or this script) and `root-sweep.ps1`.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format 'yyyy-MM-dd'
$slug = ($Slug -replace '[^a-zA-Z0-9-]', '-')
$dir = Join-Path $root "tmp\sweeps\$stamp-$slug"
New-Item -ItemType Directory -Force -Path $dir | Out-Null

$runs = @('ring-keys')
if ($Apply) { $runs = @('token-sweep', 'tft-token-sweep', 'ring-keys') }

$code = 0
foreach ($r in $runs) {
    $out = Join-Path $dir "$r.txt"
    if ($r -eq 'ring-keys') {
        cmd /c "powershell -NoProfile -File `"$root\tools\ring-keys.ps1`" > $out 2>&1"
        $code = $LASTEXITCODE
    }
    else {
        # The sweeps run from the repo root (the glob of the files is relative), and `python` is
        # the interpreter this machine has; `python3` is a Store alias that is not installed.
        cmd /c "cd /d $root && python tools\$r.py > $out 2>&1"
        if ($LASTEXITCODE -ne 0) { $code = $LASTEXITCODE }
    }
    $tail = (Get-Content $out -ErrorAction SilentlyContinue | Select-Object -Last 3) -join ' | '
    "$r : exit $LASTEXITCODE | $tail"
}

$note = @(
    "sesion: $stamp-$slug",
    "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))",
    "checks: $($runs -join ', ')" + $(if ($Apply) { ' | los sweeps EDITAN: revisa git diff' } else { ' | solo la comprobacion de anillos' }),
    "exit:   $code",
    'que cambio se esta comprobando: (rellena)',
    'despues: powershell -File tools/test-jvm.ps1 y powershell -File tools/root-sweep.ps1'
)
Set-Content -LiteralPath (Join-Path $dir 'notes.txt') -Value $note -Encoding UTF8

"guardados en: $dir"
exit $code
