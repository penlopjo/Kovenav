<#
Captura lo que hay en el teléfono: log, captura, volcado de la vista y lo que el app escribió
En tmp\device, y de ahí a la sesión con -Slug (o tmp\device a secas, sin slug)

-capture.ps1 -Slug 2026-11-18-kove-check -All
-capture.ps1 -Slug kove-check -All
-capture.ps1 -Slug kove-check -Log
-capture.ps1 -Slug kove-check -Screen -Dump
-capture.ps1 -Slug kove-check -Pulls -Note 'la TFT pintada y el log del paseo'

Lo que se saca:
  logs/kovenav.log  el registro del app: la caja de herramientas Android/data es accesible
                     para el adb shell; si un build la bloquea, run-as es la puerta de atrás
  screens/phone.png la captura de la pantalla (adb screencap)
  dumps/ui.xml      el volcado de la vista (uiautomator dump)
  pulls/tft_*.png   lo que el app escribe en su caja de Android/data (la TFT pintada)
  pulls/<nombre>    lo que se liste con -RemotePath y -RemoteGlob (las teselas en mapcache)

La puerta: get-state antes de capturar. Un teléfono offline bloquea exec-out
(sale un fichero de 0 bytes, no un error), y la captura de la pantalla sin
permiso se traga el texto del error como si fuera la captura.
El volcado de la vista necesita que la pantalla esté encendida y desbloqueada.

No toca la moto, la TFT ni el BLE. Con -Note se escribe el notes.txt de la sesión.
#>
param(
    [string]$Slug = '',
    [string]$Note = '',
    [switch]$Log,
    [switch]$Screen,
    [switch]$Dump,
    [switch]$Pulls,
    [switch]$All,
    [string]$RemotePath = '/storage/emulated/0/Android/data/es.penlopjo.kovenav/files',
    [string[]]$RemoteGlob = @('tft_service.png', 'tft_frame.png', 'tft_paint_debug.png'),
    [string]$RemoteDir = ''
)

$root = Split-Path -Parent $PSScriptRoot
$sdk = (Get-Content (Join-Path $root 'local.properties') | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1) -replace '^sdk\.dir=', ''
# Java properties escapa el dos puntos y las barras: C\:\\Users\\... → C:\Users\
$sdk = ($sdk -replace '\\:', ':' -replace '\\\\', '\').TrimEnd('\\')
$adb = Join-Path $sdk 'platform-tools\adb.exe'

function Adb-Shell($cmd) { & $adb shell $cmd 2>&1 }

if (-not (Get-Command $adb -ErrorAction SilentlyContinue)) {
    Write-Host "no encuentro adb: revisa local.properties (sdk.dir)"
    exit 2
}
$state = ((cmd /c "$adb get-state 2>NUL") | Out-String) -replace '\r|\n', ''
if ($state -ne 'device') {
    Write-Host "el teléfono no está listo (get-state: $state) · conecta y autoriza la depuración USB"
    exit 1
}

$pkg = 'es.penlopjo.kovenav'
$stamp = Get-Date -Format 'yyyy-MM-dd'

if ($All) { $Log = $true; $Screen = $true; $Dump = $true; $Pulls = $true }
if (-not ($Log -or $Screen -or $Dump -or $Pulls)) {
    Write-Host 'nada que capturar: usa -Log -Screen -Dump -Pulls o -All'
    exit 2
}

# tmp\device es la bandeja: el volcado cae ahí, y con -Slug se guarda en la sesión
$inbox = Join-Path $root 'tmp\device'
if (-not (Test-Path $inbox)) { New-Item -ItemType Directory -Force -Path $inbox | Out-Null }
$dir = $inbox
if ($Slug) {
    $dir = Join-Path $root ("tmp\field\{0}-{1}" -f $stamp, ($Slug -replace '^\d{4}-\d{2}-\d{2}-', ''))
    foreach ($sub in 'logs', 'screens', 'dumps', 'pulls') {
        New-Item -ItemType Directory -Force -Path (Join-Path $dir $sub) | Out-Null
    }
}

# un .png que no es .png es el texto del error que escribió el teléfono
function Png-Dims($path) {
    $b = [IO.File]::ReadAllBytes($path)
    if ($b.Length -lt 24) { return '' }
    if (-not ($b[0] -eq 0x89 -and $b[1] -eq 0x50 -and $b[2] -eq 0x4E -and $b[3] -eq 0x47)) { return '' }
    $w = $b[16] * 16777216 + $b[17] * 65536 + $b[18] * 256 + $b[19]
    $h = $b[20] * 16777216 + $b[21] * 65536 + $b[22] * 256 + $b[23]
    '{0}x{1}' -f $w, $h
}

# la caja Android/data se lee con adb pull; run-as solo sirve si el build es debuggable
function Pull-AppFile($devicePath, $out) {
    cmd /c "$adb pull $devicePath `"$out`"" 2>&1 | Out-Null
    if ((Test-Path $out) -and (Get-Item $out).Length -eq 0) { Remove-Item $out -Force }
    if (-not (Test-Path $out)) {
        cmd /c "$adb shell run-as $pkg cat $devicePath > `"$out`"" 2>&1 | Out-Null
        if (Test-Path $out) {
            $first = Get-Content $out -TotalCount 1
            if ($first -match 'run-as|Permission denied|No such file') { Remove-Item $out -Force }
        }
    }
    Test-Path $out
}

$ficheros = @()
if ($Log) {
    $out = Join-Path $dir 'logs\kovenav.log'
    if (Pull-AppFile "$RemotePath/logs/kovenav.log" $out) { $ficheros += "logs/kovenav.log  $([math]::Round((Get-Item $out).Length / 1KB, 1)) KB" }
    else { Write-Host 'aviso: no hay log en la caja de Android/data (¿el app sin correr, o la caja bloqueada?)' }
}
if ($Screen) {
    $out = Join-Path $dir 'screens\phone.png'
    cmd /c "$adb exec-out screencap -p > `"$out`"" 2>&1 | Out-Null
    $dim = if (Test-Path $out) { Png-Dims $out } else { '' }
    if ($dim) { $ficheros += "screens/phone.png  $([math]::Round((Get-Item $out).Length/1KB,1)) KB  $dim" }
    else {
        if (Test-Path $out) { Remove-Item $out -Force }
        Write-Host 'aviso: la captura no es PNG (¿permiso, o teléfono offline?)'
    }
}
if ($Dump) {
    Adb-Shell "uiautomator dump /sdcard/window_dump.xml" | Out-Null
    cmd /c "$adb pull /sdcard/window_dump.xml `"$dir\dumps\ui.xml`"" 2>&1 | Out-Null
    if ((Test-Path "$dir\dumps\ui.xml") -and (Get-Item "$dir\dumps\ui.xml").Length -gt 0) {
        $ficheros += "dumps/ui.xml  $([math]::Round((Get-Item "$dir\dumps\ui.xml").Length / 1KB, 1)) KB"
    }
    Adb-Shell "rm /sdcard/window_dump.xml" | Out-Null
}
if ($Pulls) {
    foreach ($f in $RemoteGlob) {
        if ($RemoteDir) { continue }
        $out = Join-Path $dir ("pulls\{0}" -f $f)
        if (Pull-AppFile "$RemotePath/$f" $out) {
            $dim = Png-Dims $out
            if (-not $dim) { Remove-Item $out -Force; continue }
            $ficheros += "pulls/$f  $([math]::Round((Get-Item $out).Length / 1KB, 1)) KB  $dim"
        }
    }
    if ($RemoteDir) {
        $names = (Adb-Shell "ls -1 $RemoteDir" | Where-Object { $_ -and $_ -notmatch 'No such file|denied' })
        foreach ($n in $names) {
            $n = $n -replace '\r|\n', ''
            $pat = '^' + ($RemoteGlob[0] -replace '\*', '.*') + '$'
            if (-not ($n -match $pat)) { continue }
            $out = Join-Path $dir ("pulls\{0}" -f $n)
            if (Pull-AppFile "$RemoteDir/$n" $out) {
                $dim = Png-Dims $out
                if (-not $dim) { Remove-Item $out -Force; continue }
                $ficheros += "pulls/$n  $([math]::Round((Get-Item $out).Length / 1KB, 1)) KB  $dim"
            }
        }
        if (-not $names) { Write-Host "aviso: no hay ficheros en $RemoteDir" }
    }
}

if (-not $ficheros) { Write-Host 'el teléfono devolvió nada · revisa estado y permisos'; exit 1 }
if ($Slug -and $Note -and -not (Test-Path (Join-Path $dir 'notes.txt'))) {
    $lines = @("sesion $stamp-$Slug", '', $Note, '', 'ficheros:') + $ficheros
    [IO.File]::WriteAllLines((Join-Path $dir 'notes.txt'), $lines)
}
Write-Host "sesion: $($dir.Substring($root.Length + 1))"
$ficheros | ForEach-Object { Write-Host "  $_" }
exit 0
