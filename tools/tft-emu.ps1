# tools/tft-emu.ps1 - actualiza la app y levanta el "emulador" de la TFT en el PC.
#
# La TFT no tiene emulador propio: lo que se ve en el PC es el frame compuesto que la build
# debug vuelca por TCP (TftFrameStream, puerta DEBUG_TFT_STREAM) y pinta tools/
# tft-stream-client.py en una ventana. Este script hace la cadena entera para que el rider
# no tenga que recordar el orden de los broadcasts:
#
#   1. compila e instala el APK debug (el que se ve es el que se acaba de instalar)
#   2. `adb forward tcp:9010 tcp:9010` (el stream se liga a 127.0.0.1 del telefono)
#   3. para un stream previo (DEBUG_TFT_STREAM_STOP) y arranca el banco del espejo
#      (DEBUG_TFT): sin aceptacion de capturar pantalla el servicio entra en pintado,
#      que es la via que el banco puede medir sin la moto
#   4. arranca el stream (DEBUG_TFT_STREAM --ei port 9010) y abre la ventana del cliente
#   5. imprime las ultimas lineas del log de campo para comprobar que hay frame
#
# Uso (desde la raiz del repo, con el movil por USB):
#   powershell -File tools\tft-emu.ps1
#   powershell -File tools\tft-emu.ps1 -SkipBuild        # sin recompilar
#   powershell -File tools\tft-emu.ps1 -Device SERIAL    # el movil concreto, si hay dos
#   powershell -File tools\tft-emu.ps1 -Nav              # ademas pide la guia (DEBUG_TFT_NAV)
#
# Para cerrar la ventana del cliente basta con cerrarla; el stream muere solo. Para parar el
# banco desde el shell: DEBUG_TFT_STREAM_STOP y DEBUG_TFT_STOP si existiera, si no el receiver.
# ASCII a proposito: PowerShell 5.1 lee el .ps1 en la codepage ANSI del sistema (norma 8).

param(
    [switch] $SkipBuild,
    [string] $Device = "",
    [switch] $Nav
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$pkg = 'es.penlopjo.kovenav'
$recv = "$pkg/.debug.TftDebugReceiver"
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
$stamp = Get-Date -Format 'yyyy-MM-dd'
$out = Join-Path $root ("tmp\tft\{0}-tft-emu" -f $stamp)
New-Item -ItemType Directory -Force -Path $out | Out-Null

if (-not (Test-Path $adb)) { Write-Host "no hay adb en $sdk"; exit 1 }

# 1. El dispositivo: sin serial, el unico que no sea emulador. Con emulador y movil a la
#    vez hay que elegir, y aqui se elige a mano para no pintar la TFT del equipo equivocado.
$lines = & $adb devices | Select-Object -Skip 1
$real = @()
foreach ($l in $lines) {
    if ($l -match '^(.+?)\s+device$') {
        $serial = $Matches[1]
        if ($serial -notlike 'emulator-*') { $real += $serial }
    }
}
if ($Device -ne '') {
    $serial = $Device
} elseif ($real.Count -eq 1) {
    $serial = $real[0]
} elseif ($real.Count -eq 0) {
    Write-Host 'no hay ningun dispositivo real conectado (el emulador no sirve para la TFT)'
    exit 1
} else {
    Write-Host ("hay varios dispositivos: {0} - pasa -Device SERIAL" -f ($real -join ', '))
    exit 1
}
Write-Host "== dispositivo: $serial =="

# 2. Compilar e instalar (la ventana tiene que mostrar el build nuevo, no el anterior).
if (-not $SkipBuild) {
    Write-Host '== compilo el APK debug =='
    & (Join-Path $root 'gradlew.bat') assembleDebug --console=plain | Select-String -Pattern 'BUILD|FAILED|^e:' | ForEach-Object { $_.Line }
    if ($LASTEXITCODE -ne 0) { Write-Host 'la compilacion fallo'; exit 1 }
}
if (-not (Test-Path $apk)) { Write-Host "no esta el APK: $apk"; exit 1 }
Write-Host '== instalo =='
& $adb -s $serial install -r $apk | Select-String -Pattern 'Success|Failure' | ForEach-Object { $_.Line }
if ($LASTEXITCODE -ne 0) { Write-Host 'la instalacion fallo'; exit 1 }

# 3. Puerto y banco. El telefono despierto y con stayon antes que nada: MIUI cae el USB
#    con la pantalla (el `adb: device offline` de docs/testing.md), el forward muere y el
#    cliente se queda en "sin stream ... reintentando". stayon sujeta la bateria y el cable.
& $adb -s $serial shell input keyevent 224 | Out-Null
& $adb -s $serial shell svc power stayon true | Out-Null
# La app viva ANTES de los broadcasts: MIUI no despierta un proceso muerto con un broadcast
# en segundo plano (auto-start), y ahi el receiver ni corre: result=0 y ni una linea de log.
& $adb -s $serial shell am start -W -n "$pkg/.MainActivity" | Out-Null
Start-Sleep -Seconds 5
& $adb -s $serial forward tcp:9010 tcp:9010 | Out-Null
$fw = & $adb -s $serial forward --list | Select-String '9010'
if (-not $fw) { Write-Host 'el forward tcp:9010 no quedo puesto: revisa el USB'; exit 1 }
& $adb -s $serial shell am broadcast -n $recv -a "$pkg.DEBUG_TFT_STREAM_STOP" 2>$null | Out-Null
Write-Host '== arranco el banco del espejo =='
& $adb -s $serial shell am broadcast -n $recv -a "$pkg.DEBUG_TFT" | Select-String -Pattern 'Broadcasting' | ForEach-Object { $_.Line }
Start-Sleep -Seconds 3
# El stream se confirma por el socket: /proc/net/tcp con :2332 (9010 en hex) a la escucha.
# Si el receiver no corrio (proceso muerto, MIUI), se reintenta hasta tres veces.
$listening = $false
for ($try = 1; $try -le 3 -and -not $listening; $try++) {
    & $adb -s $serial shell am broadcast -n $recv -a "$pkg.DEBUG_TFT_STREAM" --ei port 9010 | Out-Null
    Start-Sleep -Seconds 2
    # La linea del socket a la escucha: local :2332 (9010 en hex), remoto todo ceros y estado
    # 0A (LISTEN). Se leen los DOS ficheros: el ServerSocket del stream se liga a 127.0.0.1
    # pero Android lo publica como IPv6 mapeada (::ffff:127.0.0.1) en /proc/net/tcp6 (medido
    # 2026-12-23: mirar solo /proc/net/tcp daba falso negativo con el socket vivo). El conteo
    # se limpia aqui en el PC: la salida de adb shell llega con \r y un regex ancla estricto
    # tambien daba falso negativo.
    # El remoto se toma como cualquier campo sin espacios: en /proc/net/tcp son 8 ceros y
    # estado 0A, en /proc/net/tcp6 (la IPv6 mapeada de 127.0.0.1) son 32 ceros y estado 0A;
    # un patron con ceros contados solo casaba con una de las dos familias.
    $raw = & $adb -s $serial shell "cat /proc/net/tcp /proc/net/tcp6 | grep -c -E ':2332 +[^ ]+ +0A'" 2>$null
    $n = 0
    [void][int]::TryParse((("$raw" -join '') -replace '\D', ''), [ref]$n)
    $listening = $n -gt 0
}
if (-not $listening) { Write-Host 'el stream no quedo a la escucha en el 9010 del telefono'; exit 1 }
Write-Host '== stream a la escucha en 127.0.0.1:9010 =='
if ($Nav) {
    Start-Sleep -Seconds 2
    & $adb -s $serial shell am broadcast -n $recv -a "$pkg.DEBUG_TFT_NAV" | Out-Null
}

# 4. La ventana: el cliente en el PC, con su propio proceso para que cierre sin matar esto.
Write-Host '== abro la ventana del cliente =='
Start-Process -FilePath 'python' -ArgumentList @('tools\tft-stream-client.py', '9010') -WorkingDirectory $root

# 5. Evidencia: los frames se ven en el log de campo del telefono, no en la ventana.
Start-Sleep -Seconds 8
Write-Host '== log de campo (ultimas 8) =='
& $adb -s $serial shell "tail -8 /sdcard/Android/data/$pkg/files/logs/kovenav.log"
Write-Host '== listo: la ventana del cliente es el emulador de la TFT =='
Write-Host 'nota: el telefono queda con stayon true mientras haya cable; para devolverlo: svc power stayon false'
exit 0