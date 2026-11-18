<#
Frames por segundo de la TFT, medidos del contador que el app publica en el latido `svc:`

  tools/fps.ps1 -Log tmp/field/2026-11-18-kove-check/logs/kovenav.log
  tools/fps.ps1                                    # el log mas nuevo de tmp/field
  tools/fps.ps1 -Log <log> -Window 10              # tramos de hasta N segundos

El latido `svc:` sale cada 5 s y lleva `frames=N` (el contador de frames publicados). El fps es el
delta de frames entre dos latidos, y el delta de tiempo es el de las dos marcas `HH:MM:SS`. Es el
fps que el rider ve, no lo que el telefono puede pintar: el panel se pinta en 8 ms (frame ms p50),
la publicacion cuesta 318 ms (ultima red p50), y la cadencia medida es 7.8 fps.

El log esta en UTF-8 y en ASCII se casan `svc:`, `frames=`, `frame N ms`, `red N B`, `red N ms`,
`subida N`, `swap N`, `peor N`. Las palabras acentuadas no se tocan.

Salida: por pantalla y `fps.txt` junto al log. El log capturado no se edita.
Exit 0 con tramos, exit 1 sin latidos `svc:` (no hay sesion que medir).
#>
param(
    [string]$Log = '',
    [int]$Window = 15,
    [string]$Slug = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$path = $Log
if ($path -and -not (Split-Path $path -IsAbsolute)) { $path = Join-Path $root $path }
if (-not $path) {
    $cand = Get-ChildItem -Path (Join-Path $root 'tmp\field') -Recurse -Filter 'kovenav.log' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending
    if (-not $cand) { 'no hay kovenav.log en tmp/field'; exit 1 }
    $path = $cand[0].FullName
}
if (-not (Test-Path $path)) { "no existe el log: $path"; exit 1 }

$text = [IO.File]::ReadAllText($path, [Text.Encoding]::UTF8)
$latidos = @()
foreach ($l in ($text -split "`n")) {
    if ($l -match '^(\d\d):(\d\d):(\d\d)\s+svc:.*frames=(\d+)') {
        $latidos += [pscustomobject]@{
            t = ([int]$Matches[1] * 3600 + [int]$Matches[2] * 60 + [int]$Matches[3])
            f = [int]$Matches[4]
        }
    }
}
if ($latidos.Count -lt 2) { "el log no tiene latidos svc: (2 hacen falta)"; exit 1 }

$fps = @()
$cero = 0
$huecos = 0
for ($i = 1; $i -lt $latidos.Count; $i++) {
    $dt = $latidos[$i].t - $latidos[$i-1].t
    if ($dt -lt 0) { $dt += 86400 }            # la marca dio la vuelta a medianoche
    $df = $latidos[$i].f - $latidos[$i-1].f
    if ($df -lt 0) { continue }                # el contador se reinicio: el app se reinicio
    if ($dt -eq 0 -or $dt -gt $Window) { $huecos += 1; continue }
    $v = $df / $dt
    $fps += $v
    if ($v -eq 0) { $cero += 1 }
}
if (-not $fps) { 'ningun tramo dentro de la ventana'; exit 1 }

function Pcts($a, $q) { $s = $a | Sort-Object; $s[[int][math]::Ceiling($q * ($s.Count - 1))] }
function Stat($a) {
    $s = $a | Sort-Object
    # p50 es la mediana, no la media
    "min {0:N2} | p50 {1:N2} | p90 {2:N2} | max {3:N2}" -f $s[0], (Pcts $s 0.5), (Pcts $s 0.9), $s[-1]
}

$filas = @()
$filas += "tramos: $($fps.Count)  ventana: $Window s  latidos svc: $($latidos.Count)"
$filas += "fps            : $(Stat $fps)"
$filas += "tramos sin frame: $cero"
$redB = @()
$redMs = @()
$frameMs = @()
foreach ($l in ($text -split "`n")) {
    if ($l -match 'red (\d+) B') { $redB += [int]$Matches[1] }
    if ($l -match 'red (\d+) ms') { $redMs += [int]$Matches[1] }
    if ($l -match 'frame (\d+) ms') { $frameMs += [int]$Matches[1] }
}
if ($frameMs) { $filas += ("frame ms         : min {0} | p50 {1} | p90 {2} | max {3}  n={4}" -f ($frameMs | Sort-Object)[0], (Pcts $frameMs 0.5), (Pcts $frameMs 0.9), ($frameMs | Sort-Object)[-1], $frameMs.Count) }
if ($redMs) { $filas += ("publicacion ms     : min {0} | p50 {1} | p90 {2} | max {3}  n={4}" -f ($redMs | Sort-Object)[0], (Pcts $redMs 0.5), (Pcts $redMs 0.9), ($redMs | Sort-Object)[-1], $redMs.Count) }
if ($redB) { $filas += ("payload B          : min {0} | p50 {1} | p90 {2} | max {3}  n={4}" -f ($redB | Sort-Object)[0], (Pcts $redB 0.5), (Pcts $redB 0.9), ($redB | Sort-Object)[-1], $redB.Count) }
$techo = if ($redMs) { 1000.0 / (Pcts $redMs 0.5) } else { 0 }
$filas += ("techo de la publicacion: {0:N1} fps (1000 / p50 de publicacion ms)" -f $techo)
$filas += "el fps medido es el que ve el rider; el techo es el de la publicacion, no el de la pintura"
$filas += "tramos fuera de ventana (hueco de captura): $huecos"

$sesion = Split-Path -Parent (Split-Path $path -Parent)
$out = Join-Path $sesion 'fps.txt'
[IO.File]::WriteAllLines($out, $filas)
$filas | ForEach-Object { Write-Host $_ }
Write-Host "guardado en: $($out -replace [regex]::Escape($root + '\'), '')"
exit 0
