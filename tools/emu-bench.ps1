# emu-bench.ps1 - bench del movil en el EMULADOR: compila, instala, siembra y captura.
#
# Por que existe: el telefono MIUI no deja levantar el keyguard desde el shell, asi que la
# verificacion visual del mapa (P5a/P5c/P6) se hace aqui. Ademas un emulador recien creado
# arranca sin semillas: map_source queda en Google y la carta sale gris (la imagen AOSP no
# trae Play Services), y dos instancias del mismo AVD se pelean por el lock. Este script
# deja UNA instancia con ventana, sembrada con la carta OSM y una ruta de dos puntos.
#
# Uso (desde la raiz del repo):
#   powershell -File tools/emu-bench.ps1            # compila + emulador nuevo con ventana
#   powershell -File tools/emu-bench.ps1 -SkipBuild # sin recompilar
#   powershell -File tools/emu-bench.ps1 -NoKill    # reutiliza el emulador que ya corre
#   powershell -File tools/emu-bench.ps1 -NoWindow  # headless (para capturas sin ventana)
#
# Salida: una captura en tmp/device/<fecha>-emu-bench/emu.png y el log de campo al final.
# ASCII a proposito: PowerShell 5.1 lee el .ps1 en la codepage ANSI del sistema (norma 8).

param(
    [string] $Avd = 'Medium_Phone_API_36.0',
    [switch] $SkipBuild,
    [switch] $NoKill,
    [switch] $NoWindow
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$emu = Join-Path $sdk 'emulator\emulator.exe'
$pkg = 'es.penlopjo.kovenav'
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
$mapSrc = Join-Path $root 'tmp\device\2026-12-23-emulator\castilla-y-leon.map'
$stamp = Get-Date -Format 'yyyy-MM-dd'
$out = Join-Path $root ("tmp\device\{0}-emu-bench" -f $stamp)

if (-not (Test-Path $adb)) { Write-Host "no hay adb en $sdk"; exit 1 }
if (-not (Test-Path $emu)) { Write-Host "no hay emulator en $sdk"; exit 1 }
New-Item -ItemType Directory -Force -Path $out | Out-Null

# 1. Compilar (el APK es la verdad: no instalar uno viejo).
if (-not $SkipBuild) {
    Write-Host '== compilo el APK debug =='
    & (Join-Path $root 'gradlew.bat') assembleDebug --console=plain | Select-String -Pattern 'BUILD|FAILED|^e:' | ForEach-Object { $_.Line }
    if ($LASTEXITCODE -ne 0) { Write-Host 'la compilacion fallo'; exit 1 }
}
if (-not (Test-Path $apk)) { Write-Host "no esta el APK: $apk"; exit 1 }

# 2. Una sola instancia: matar las previas (el AVD no admite dos) salvo -NoKill.
if (-not $NoKill) {
    # El proceso del emulador headless se llama qemu-system-x86_64-headless: el comodín
    # coge las dos variantes y deja el AVD libre para la instancia con ventana.
    Get-Process -Name 'qemu*', 'emulator' -ErrorAction SilentlyContinue |
        Stop-Process -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 3
}

# 3. Lavar el emulador y esperar el boot.
Write-Host "== lavo $Avd =="
$emuArgs = @('-avd', $Avd, '-gpu', 'host', '-no-boot-anim', '-no-snapshot')
if ($NoWindow) { $emuArgs += '-no-window' }
Start-Process -FilePath $emu -ArgumentList $emuArgs -RedirectStandardOutput (Join-Path $out 'emulator.log') -RedirectStandardError (Join-Path $out 'emulator-err.log')
# El bucle de boot tolera el stderr: mientras el emulador aparece, `getprop` contesta
# "device not found" y con ErrorActionPreference=Stop eso aborta el script. wait-for-device
# no vale porque el telefono conectado lo devuelve al instante.
$ErrorActionPreference = 'Continue'
$booted = $false
for ($i = 0; $i -lt 60; $i++) {
    $b = (& $adb -s emulator-5554 shell getprop sys.boot_completed 2>$null) -join ''
    if ($b.Trim() -eq '1') { $booted = $true; break }
    Start-Sleep -Seconds 5
}
$ErrorActionPreference = 'Stop'
if (-not $booted) { Write-Host 'el emulador no arranco: mira emulator.log'; exit 1 }
Write-Host 'boot completado'

# 4. Instalar el APK nuevo.
Write-Host '== instalo =='
& $adb -s emulator-5554 install -r $apk | Select-String -Pattern 'Success|Failure' | ForEach-Object { $_.Line }
if ($LASTEXITCODE -ne 0) { Write-Host 'la instalacion fallo'; exit 1 }

# 5. Semillas: la carta OSM, la biblioteca, el conmutador en OSM y una ruta de dos puntos
#    (Valladolid y Zamora, ambos dentro del extracto castilla-y-leon). Sin semillas la carta
#    sale gris: map_source queda en Google y la imagen AOSP no trae Play Services.
$seed = Join-Path $out 'seed'
New-Item -ItemType Directory -Force -Path $seed | Out-Null
@'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="map_source">osm</string>
</map>
'@ | Set-Content -Encoding ASCII (Join-Path $seed 'prefs.xml')
@'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="waypoints">[{"placeId":"emu-valladolid","primary":"Valladolid","secondary":"Paseo Zorrilla, Valladolid","lat":41.6539,"lng":-4.7245},{"placeId":"emu-zamora","primary":"Zamora","secondary":"Plaza Mayor, Zamora","lat":41.5033,"lng":-5.7442}]</string>
</map>
'@ | Set-Content -Encoding ASCII (Join-Path $seed 'route.xml')
@'
{"zones":[{"slug":"castilla-y-leon","bytes":145788501,"downloadedAt":1798052446898}]}
'@ | Set-Content -Encoding ASCII (Join-Path $seed 'lib.json')

if (Test-Path $mapSrc) {
    Write-Host '== siembro la carta OSM =='
    & $adb -s emulator-5554 shell run-as $pkg mkdir -p files/offline-maps shared_prefs | Out-Null
    & $adb -s emulator-5554 push $mapSrc /data/local/tmp/emu-cy.map | Out-Null
    & $adb -s emulator-5554 push (Join-Path $seed 'lib.json') /data/local/tmp/emu-lib.json | Out-Null
    & $adb -s emulator-5554 push (Join-Path $seed 'prefs.xml') /data/local/tmp/emu-prefs.xml | Out-Null
    & $adb -s emulator-5554 push (Join-Path $seed 'route.xml') /data/local/tmp/emu-route.xml | Out-Null
    & $adb -s emulator-5554 shell run-as $pkg cp /data/local/tmp/emu-cy.map files/offline-maps/castilla-y-leon.map | Out-Null
    & $adb -s emulator-5554 shell run-as $pkg cp /data/local/tmp/emu-lib.json files/kovenav-offline-maps.json | Out-Null
    & $adb -s emulator-5554 shell run-as $pkg cp /data/local/tmp/emu-prefs.xml shared_prefs/es.penlopjo.kovenav_preferences.xml | Out-Null
    & $adb -s emulator-5554 shell run-as $pkg cp /data/local/tmp/emu-route.xml shared_prefs/kovenav_route.xml | Out-Null
    & $adb -s emulator-5554 shell run-as $pkg rm /data/local/tmp/emu-cy.map /data/local/tmp/emu-lib.json /data/local/tmp/emu-prefs.xml /data/local/tmp/emu-route.xml | Out-Null
} else {
    Write-Host "aviso: no esta $mapSrc - sin semillas la carta sale gris (Google sin Play)"
}

# 6. Arranque de la app. Dos trampas Medidas el 2026-12-23 en el emulador:
#    a) Sin permisos concedidos, el onCreate de MainActivity abre el dialogo de permisos
#       del sistema y la ruta sembrada no llega a restaurarse antes de la carta.
#    b) monkey reutiliza la tarea vieja (con los dialogos apilados) y MainActivity no se
#       despliega: `am start -W` sobre el componente es lo que lanza de verdad.
foreach ($p in @('ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'BLUETOOTH_CONNECT', 'BLUETOOTH_SCAN', 'POST_NOTIFICATIONS', 'NEARBY_WIFI_DEVICES')) {
    & $adb -s emulator-5554 shell pm grant $pkg "android.permission.$p" 2>$null | Out-Null
}
& $adb -s emulator-5554 shell am force-stop $pkg | Out-Null
& $adb -s emulator-5554 shell am start -W -n "$pkg/.MainActivity" | Out-Null
Start-Sleep -Seconds 4
& $adb -s emulator-5554 shell am start -n "$pkg/.MapPreviewActivity" | Out-Null
Start-Sleep -Seconds 12

# 7. Captura de verificacion (cmd /c: el > de PowerShell re-codifica el PNG).
$png = Join-Path $out 'emu.png'
$capCmd = '"' + $adb + '" -s emulator-5554 exec-out screencap -p > "' + $png + '"'
cmd /c $capCmd | Out-Null
if (Test-Path $png) {
    $size = [math]::Round((Get-Item $png).Length / 1KB)
    Write-Host ("captura: {0} - {1} KB" -f $png, $size)
} else {
    Write-Host 'la captura fallo'
}

# 8. El log de campo manda sobre la captura: las puertas del rider, en sus palabras.
Write-Host '== log de campo (ultimas 8) =='
& $adb -s emulator-5554 shell tail -8 /sdcard/Android/data/$pkg/files/logs/kovenav.log
Write-Host '== listo =='
exit 0