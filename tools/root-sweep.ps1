param(
    [switch]$NoMove,        # list only, move nothing
    [string]$Into = 'device'
)

# The guard of `tmp/`: the repo root must stay the repo.
#
# Every field session dropped its log, its PNG and its uiautomator dump **in the root**, and 48
# of those files ended up tracked (`git ls-files` listed 63 MB of `keys-*.log`). The whitelist is
# the map of what belongs at the root; anything else is an artifact, and it goes to the inbox
# `tmp/<Into>/`, where the session dir is decided by hand.
#
#   powershell -File tools/root-sweep.ps1          # sweep the leaks (exit 1 = there were leaks)
#   powershell -File tools/root-sweep.ps1 -NoMove  # list only, move nothing
#
# Exit 1 when a leak was found, so the sweep can close a check chain
# (`test-jvm.ps1 && ring-keys.ps1 && root-sweep.ps1`). Exit 0 = the root is the repo.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$known = @('.gitignore', 'AGENTS.md', 'TODO-mando-ui.md', 'Todo.md', 'build.gradle.kts', 'settings.gradle.kts',
          'gradle.properties', 'gradlew', 'gradlew.bat', 'local.properties', 'local.defaults.properties',
          'secrets.properties', '.git-commit-msg.txt')
# `.pi/` esta en la lista: es el dir del asistente (settings.json del repo), no un artefacto de sesion, y
# esta en `.gitignore` para que tampoco se commita
# `.github/` esta en la lista: el workflow de CI (ci.yml) vive ahi, es parte permanente del repo
$dirs = @('.git', '.github', '.idea', '.gradle', '.kotlin', '.venv-scan', 'app', 'build', 'gradle', 'tools', 'tmp', 'docs', '.pi')

foreach ($d in (Get-ChildItem -LiteralPath $root -Directory)) {
    if ($dirs -notcontains $d.Name) { "fuera del mapa: la carpeta $($d.Name)/ no esta en la lista" }
}

$leaks = Get-ChildItem -LiteralPath $root -File | Where-Object { $known -notcontains $_.Name }
if (-not $leaks) { 'la raiz esta limpia'; exit 0 }

$dst = Join-Path $root "tmp\$Into"
New-Item -ItemType Directory -Force -Path $dst | Out-Null

foreach ($f in $leaks) {
    $kb = [math]::Round($f.Length / 1KB, 1)
    if ($NoMove) {
        "fuga: $($f.Name)  ($kb KB)"
    }
    else {
        Move-Item -LiteralPath $f.FullName -Destination (Join-Path $dst $f.Name) -Force
        "movido: $($f.Name) ($kb KB) -> tmp\$Into\"
    }
}

exit 1
