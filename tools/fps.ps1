<#
Cuantos frames llegan a la pantalla de la Kove, no cuantos pinta el telefono

  tools/fps.ps1 -Log tmp/field/2026-11-18-kove-check/logs/kovenav.log
  tools/fps.ps1                                    # el log mas nuevo de tmp/field
  tools/fps.ps1 -Log <log> -Target 30              # la cadencia de la que se habla

El latido `svc:` sale cada 5 s y lleva tres cosas que se cuentan solas:
  frames=N     el contador de frames que el telefono COMPUVO
  bytes=NKB    los bytes que salieron al puerto de video de la TFT
  deo=true     el flag de la via de video
Y la linea `Mirror: N frames descartados: la TFT no tiene abierto el puerto de video` dice cuantos
frames se quedaron en el telefono.

El contador `frames` **no** es lo que ve el rider: `PresentationEncoder` lo avisa en el codigo ("the
counters say the encoder runs at 30 fps, not when a frame left"). Lo que llega a la pantalla son los
bytes, y la cadencia que se defiende es la de `PAINT_INTERVAL_MS = 33` (30 fps de diseno).

Salida: fps de computacion, KB/s entregados, frames descartados, flag de video, y el veredicto.
Exit 1 cuando no se entregó nada (bytes 0 en todos los tramos): una sesión así no es un número de
benchmark, es la prueba de que el puerto de vídeo estaba cerrado.
#>
param(
    [string]$Log = '',
    [int]$Window = 15,
    [int]$Target = 30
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
$lines = $text -split "`n"

$latidos = @()
$descartes = @()
foreach ($l in $lines) {
    if ($l -match '(\d+) frames descartados') { $descartes += [int]$Matches[1] }
    if ($l -match '^(\d\d):(\d\d):(\d\d)\s+svc:.*frames=(\d+).*bytes=(\d+)KB') {
        $latidos += [pscustomobject]@{
            t = [int]$Matches[1] * 3600 + [int]$Matches[2] * 60 + [int]$Matches[3]
            f = [int]$Matches[4]
            b = [int]$Matches[5]
        }
    }
}
if ($latidos.Count -lt 2) { 'el log no tiene latidos svc: (2 hacen falta)'; exit 1 }

function Pcts($a, $q) { $s = $a | Sort-Object; $s[[int][math]::Ceiling($q * ($s.Count - 1))] }
$fpsCompose = @()
$kbs = @()
$ceroEntregado = 0
$ceroComputado = 0
$huecos = 0
$renovados = 0
for ($i = 1; $i -lt $latidos.Count; $i++) {
    $dt = $latidos[$i].t - $latidos[$i-1].t
    if ($dt -lt 0) { $dt += 86400 }
    $df = $latidos[$i].f - $latidos[$i-1].f
    $db = $latidos[$i].b - $latidos[$i-1].b
    if ($df -lt 0 -or $db -lt 0) { $renovados += 1; continue }   # el app se reinicio: el contador volvio a 0
    if ($dt -eq 0 -or $dt -gt $Window) { $huecos += 1; continue }
    $fpsCompose += $df / $dt
    $kbs += $db / $dt
    if ($db -eq 0) { $ceroEntregado += 1 }
    if ($df -eq 0) { $ceroComputado += 1 }
}

$videoOff = ($lines | Where-Object { $_ -match 'deo=false' }).Count
$videoOn = ($lines | Where-Object { $_ -match 'deo=true' }).Count
$filas = @()
$filas += "latidos svc: $($latidos.Count)  tramos: $($fpsCompose.Count)  ventana: $Window s  meta: $Target fps"
$filas += ("computados por el telefono : min {0:N1} | p50 {1:N1} | p90 {2:N1} | max {3:N1}" -f (Pcts $fpsCompose 0), (Pcts $fpsCompose 0.5), (Pcts $fpsCompose 0.9), (Pcts $fpsCompose 1))
$filas += ("ENTREGADOS a la TFT (KB/s)  : min {0:N1} | p50 {1:N1} | p90 {2:N1} | max {3:N1}" -f (Pcts $kbs 0), (Pcts $kbs 0.5), (Pcts $kbs 0.9), (Pcts $kbs 1))
$filas += "tramos sin bytes             : $ceroEntregado  (de $($fpsCompose.Count))"
$filas += "tramos sin frame computado   : $ceroComputado"
$filas += "flag deo=true / deo=false    : $videoOn / $videoOff"
if ($descartes) { $filas += "frames descartados (max)     : $(($descartes | Sort-Object)[-1])" }
$filas += "reinicios del contador       : $renovados  · tramos fuera de ventana: $huecos"

$entregado = ($kbs | Measure-Object -Sum).Sum
if ($entregado -eq 0) {
    $filas += "VEREDICTO: 0 fps entregados. El telefono pinto, la TFT no recibio nada: el puerto de video estaba cerrado (deo=false)."
    $filas += "El contador frames NO es lo que ve el rider; PresentationEncoder lo avisa en el codigo."
} else {
    $filas += "VEREDICTO: se entregaron bytes, y la cadencia de computacion esta en $(Pcts $fpsCompose 0.5) fps contra la meta de $Target."
}

$sesion = Split-Path -Parent (Split-Path $path -Parent)
$out = Join-Path $sesion 'fps.txt'
[IO.File]::WriteAllLines($out, $filas)
$filas | ForEach-Object { Write-Host $_ }
Write-Host "guardado en: $($out -replace [regex]::Escape($root + '\'), '')"
if ($entregado -eq 0) { exit 1 }
exit 0
