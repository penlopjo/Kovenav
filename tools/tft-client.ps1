# tools/tft-client.ps1 -- "cliente de la TFT" en el PC.
#
# La app vuelca el frame compuesto de la TFT a tft_service.png cada 30 s (solo en builds
# debug, ver MirrorPaintLoop.kt). Este script ese PNG lo trae por adb y lo abre, para que el
# rider vea y valide lo que pinta la TFT sin mirar la pantalla fisica. Asi se prueba el
# pintado (por ejemplo el spike de Mapsforge) con el PC conectado al movil.
#
# Uso (desde la raiz del repo):
#   powershell -File tools\tft-client.ps1                 trae un frame y lo abre
#   powershell -File tools\tft-client.ps1 -Loop          vigila y abre cada frame nuevo
#   powershell -File tools\tft-client.ps1 -Loop -Seconds 10
#   powershell -File tools\tft-client.ps1 -Adb "C:\Android\platform-tools\adb.exe"
#
# El PNG vive en el directorio externo de la app (pullable con adb pull; el interno no lo es).
# La hora del pintado se lee del mtime en el TELEFONO (adb pull no lo conserva), asi el rider
# comprueba que el frame es de la sesion y no un PNG viejo de otro build (ver docs/testing.md).
# Salidas en ASCII (PowerShell 5.1 lee el .ps1 en la codepage ANSI del sistema).

param(
    [switch]$Loop,
    [int]$Seconds = 5,
    [string]$Adb = ""
)

$ErrorActionPreference = "Stop"
$pkg = "es.penlopjo.kovenav"
$remote = "/storage/emulated/0/Android/data/$pkg/files/tft_service.png"
$dir = Join-Path "tmp" "tft"
$local = Join-Path $dir "tft_service.png"
New-Item -ItemType Directory -Force -Path $dir | Out-Null

# Resuelve adb: el pasado por -Adb, o ANDROID_HOME / ANDROID_SDK_ROOT (platform-tools), o el del PATH.
function Resolve-Adb([string]$hint) {
    if ($hint -and (Test-Path $hint)) { return $hint }
    foreach ($root in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
        if ($root) {
            $p = Join-Path $root "platform-tools\adb.exe"
            if (Test-Path $p) { return $p }
        }
    }
    return "adb"
}
$adb = Resolve-Adb $Adb

# adb presente? Si no, mensaje claro y salida (sin adb no hay cliente).
try { $null = & $adb version 2>$null } catch { Write-Host "adb no encontrado: instala platform-tools o pasa -Adb <ruta>"; exit 1 }

# Trae el frame. adb manda el progreso por stderr; el 2>NUL va dentro de cmd para que no ensucia
# el pipeline de PowerShell (mismo truco que Pull-AppFile en tft-bank.ps1).
function Pull-Frame {
    cmd /c "$adb pull `"$remote`" `"$local`" 2>NUL" | Out-Null
    return (Test-Path $local)
}

# mtime del PNG en el telefono (epoch). -1 si no se puede leer. El %Y no pasa por cmd (ahi cmd se
# lo comeria como variable), se llama a adb directo y se descarta el stderr.
function Get-DeviceMtime {
    try {
        $s = (& $adb shell "stat -c %Y $remote" 2>$null | Out-String).Trim()
        if ($s -match '^(\d+)$') { return [long]$Matches[1] }
    } catch { }
    return -1
}

function Paint-Time($mtime) {
    if ($mtime -ge 0) { return [DateTimeOffset]::FromUnixTimeSeconds($mtime).LocalDateTime.ToString("HH:mm:ss") }
    return "?"
}

$lastMtime = [long]-1
while ($true) {
    $mtime = Get-DeviceMtime
    $isNew = ($mtime -ge 0 -and $mtime -ne $lastMtime)
    if ($mtime -ge 0) { $lastMtime = $mtime }
    if (Pull-Frame) {
        if (-not $Loop -or $isNew) {
            Write-Host ("[{0}] frame pintado a las {1} -> {2}" -f (Get-Date -Format "HH:mm:ss"), (Paint-Time $mtime), $local)
            Start-Process $local
        }
    } elseif (-not $Loop) {
        Write-Host ("[{0}] sin frame aun: espejo activo en un build debug? (volcado cada 30 s)" -f (Get-Date -Format "HH:mm:ss"))
    }
    if (-not $Loop) { break }
    Start-Sleep -Seconds $Seconds
}