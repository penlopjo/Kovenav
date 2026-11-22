<#
Banco de la TFT sin la moto: la latencia de las teselas y la puerta awake/apagada, medidas en el telefono

  powershell -File tools/tft-bank.ps1 -Slug tile-bank -ClearCache -Grow -Seconds 45
  powershell -File tools/tft-bank.ps1 -Slug tile-A -Layer y -Asleep -Pans 3 -ClearCache
  powershell -File tools/tft-bank.ps1 -Slug tile-A-s -Layer s -Asleep -Keep

Que hace, en orden:
  1. wake de la pantalla y lectura de mWakefulness (el banco mide con la pantalla encendida, y con la
     puerta apagada cuando se le pide -Asleep)
  2. `am broadcast -n es.penlopjo.kovenav/.debug.TftDebugReceiver -a ...DEBUG_TFT`: arranca MirrorService
     sin hotspot (con `-n`: el receiver del manifest no recibe broadcasts implicitos con targetSdk 26+).
     Sin la aceptacion de capturar pantalla
     el espejo se niega y el servicio entra en pintado, que es la via que el banco puede medir
  3. `am broadcast` DEBUG_TFT_PAINT / _HYBRID / _SATELLITE: el receiver compone el frame, calienta la
     pantalla de teselas y escribe `screena de teselas: N de M · calentado X ms`, que es la meta
     `pantalla nueva entera < 1,5 s` medida con los datos del telefono
  4. con -Asleep manda KEYCODE_POWER, comprueba Dozing, y entonces manda los pans: la cola y los 3 workers
     solo entran con la pantalla apagada, y el log dice `conexiones 3 de 3 (movil apagado: en paralelo)`
  5. -Pans pans de 2 teselas, que es el paneo del manillar; cada pan nuevo escribe `teselas en pantalla`
     y `pintadas N`, y el `svc:` de cada 5 s lleva `cola`, `pantalla`, `ultima red`, `frame` y el gate
  6. despierta la pantalla, saca el log y los PNGs, pasa tools/png-probe.py, y saca p50/p90 (p50 es la
     mediana, no la media)

Las metas que compara son las de docs/tft-tiles.md y docs/testing.md:
  calentado <= 1500 ms, cached == cells, red p50 <= 300 ms, frame p90 < 13 ms, pintadas p50 >= 6,
  awake: `encendido` con cola 0, asleep: `apagado` con conexiones 3 y cola > 0

Lo que el banco NO puede dar: los bytes del puerto de video (la moto no esta), y lo que se ve en la
pantalla de la Kove. `bytes=0` y `frames descartados` son el precio de no tener moto, no un fallo.
El USB del telefono cae cuando la pantalla se bloquea con PIN: el script aviva y avisa, y el -Asleep
se hace con el telefono en la mano, sin bloquear.

Exit 1 si la sesion no midio la pantalla de teselas, si la pantalla no se durmio cuando se pidio,
si el gate awake/apagado no se lee, si la pantalla quedo incompleta, o si una meta se pasa.
#>
param(
    [string]$Slug = 'tile-bank',
    [string]$Note = '',
    [string]$Layer = 'm',          # m carreteras (la capa actual del app), y hibrida, s foto
    [int]$Seconds = 45,            # ventana de observacion del latido svc (5 s) y del volcado (30 s)
    [int]$Pans = 2,                # pans de 2 teselas, cada uno pide las teselas que entran en pantalla
    [switch]$Asleep,               # apagar la pantalla antes de los pans (la puerta de la A)
    [switch]$ClearCache,           # borra mapcache/tiles: la pantalla se llena de red, no de disco
    [switch]$Grow,                 # mide los KB de la cache antes y despues
    [switch]$Keep,                 # no para el servicio al final
    [switch]$NoRoute,              # hoja sin ruta, sin guía y sin vigilancia: el panel solo, para medir la forma
    [string]$Serial = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$pkg = 'es.penlopjo.kovenav'
$cachePath = '/storage/emulated/0/Android/data/es.penlopjo.kovenav/files/mapcache/tiles'

function Resolve-Adb($root) {
    $lp = Join-Path $root 'local.properties'
    if (Test-Path $lp) {
        $line = (Select-String -Path $lp -Pattern '^sdk\.dir=' -ErrorAction SilentlyContinue).Line
        if ($line) {
            $sdk = ($line -replace '^sdk\.dir=', '') -replace '\\:', ':' -replace '\\\\', '\'
            $p = Join-Path $sdk 'platform-tools\adb.exe'
            if (Test-Path $p) { return $p }
        }
    }
    return 'adb'
}

function Stat($nums) {
    if (-not $nums) { return 'sin datos' }
    $s = $nums | Sort-Object
    $m = [int][math]::Ceiling(0.5 * ($s.Count - 1))
    $p = [int][math]::Ceiling(0.9 * ($s.Count - 1))
    "min $($s[0]) | p50 $($s[$m]) | p90 $($s[$p]) | max $($s[-1])"
}

function Png-Dims($path) {
    $b = [IO.File]::ReadAllBytes($path)
    if ($b.Length -lt 24) { return '' }
    if (-not ($b[0] -eq 0x89 -and $b[1] -eq 0x50 -and $b[2] -eq 0x4E -and $b[3] -eq 0x47)) { return '' }
    $w = $b[16] * 16777216 + $b[17] * 65536 + $b[18] * 256 + $b[19]
    $h = $b[20] * 16777216 + $b[21] * 65536 + $b[22] * 256 + $b[23]
    '{0}x{1}' -f $w, $h
}

# la caja Android/data se lee con adb pull; run-as solo sirve si el build es debuggable
function Pull-AppFile($adb, $devicePath, $out) {
    # el `2>NUL` va dentro de cmd: adb escribe el progreso por stderr, y con `2>&1` en PowerShell eso es un
    # error record; `ErrorActionPreference=Stop` mata el script y el bank se queda sin log ni PNG
    cmd /c "$adb pull $devicePath `"$out`" 2>NUL" | Out-Null
    if ((Test-Path $out) -and (Get-Item $out).Length -eq 0) { Remove-Item $out -Force }
    if (-not (Test-Path $out)) {
        cmd /c "$adb shell run-as $pkg cat $devicePath > `"$out`" 2>NUL" | Out-Null
        if (Test-Path $out) {
            $first = Get-Content $out -TotalCount 1
            if ($first -match 'run-as|Permission denied|No such file') { Remove-Item $out -Force }
        }
    }
    Test-Path $out
}

function Wake-Up($adb) {
    & $adb shell input keyevent KEYCODE_WAKEUP 2>&1 | Out-Null
    & $adb shell input swipe 540 2000 540 300 2>&1 | Out-Null
}

function Wakefulness($adb) {
    $out = & $adb shell dumpsys power 2>&1 | Select-String -Pattern 'mWakefulness=(\w+)' -AllMatches
    if (-not $out) { return '?' }
    foreach ($m in $out) {
        foreach ($g in $m.Matches) { return $g.Groups[1].Value }
    }
    return '?'
}

function Cache-Kb($adb) {
    $out = & $adb shell du -sk $cachePath 2>&1 | Out-String
    if ($out -match '^\s*(\d+)') { return [int]$Matches[1] }
    return 0
}

function Cache-Files($adb) {
    $out = & $adb shell ls -1 $cachePath 2>&1 | Out-String
    $n = ($out -split "`n" | Where-Object { $_ -and $_ -match '\.img' }).Count
    return $n
}

$adb = Resolve-Adb $root
$target = if ($Serial) { "$adb -s $Serial" } else { $adb }
& cmd /c "$target get-state > NUL 2>&1"
if ($LASTEXITCODE -ne 0) {
    "el telefono no esta listo (get-state no dio 0). Comprueba: $adb devices"
    exit 1
}

$stamp = Get-Date -Format 'yyyy-MM-dd'
$slug = ($Slug -replace '[^a-zA-Z0-9-]', '-')
$dir = Join-Path $root "tmp\bench\$stamp-$slug"
foreach ($sub in 'logs', 'pulls') { New-Item -ItemType Directory -Force -Path (Join-Path $dir $sub) | Out-Null }

$box = '/storage/emulated/0/Android/data/es.penlopjo.kovenav/files'
$base = Join-Path $dir 'logs\base.log'
Pull-AppFile $adb "$box/logs/kovenav.log" $base | Out-Null
$baseLines = 0
if (Test-Path $base) { $baseLines = (Get-Content $base -Encoding UTF8).Count }

$kb0 = 0; $f0 = 0
if ($Grow -or $ClearCache) { $kb0 = Cache-Kb $adb; $f0 = Cache-Files $adb }
if ($ClearCache) {
    & $adb shell rm -rf $cachePath 2>&1 | Out-Null
    $f0b = Cache-Files $adb
    if ($f0b -gt 0) { "aviso: la cache de disco no se pudo borrar (quedan $f0b archivos)" }
    $kb0 = Cache-Kb $adb; $f0 = $f0b
}

$wake0 = Wakefulness $adb
Wake-Up $adb
Start-Sleep -Seconds 2
$wake1 = Wakefulness $adb

"banco: arranco con $wake1 · capa $Layer · pans $Pans · ventana $Seconds s · asleep: $Asleep"

# 2. el servicio: sin aceptacion de captura el espejo se niega y entra el pintado (la via del banco).
# El broadcast va con `-n` (componente explicito): con `targetSdk` 26+ un receiver del manifest NO recibe
# broadcasts implicitos, asi que `am broadcast -a ACTION` llegaba con result=0 y el receiver no corria
# (el bank no calentaba pantalla ni escribia una linea de log)
& cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT > NUL" | Out-Null
Start-Sleep -Seconds 4

# 3. el receiver compone y calienta la pantalla: el broadcast bloquea hasta que el thread del banco acaba
$action = 'DEBUG_TFT_PAINT'
if ($Layer -eq 'y') { $action = 'DEBUG_TFT_HYBRID' }
if ($Layer -eq 's') { $action = 'DEBUG_TFT_SATELLITE' }
if ($NoRoute) { $action = 'DEBUG_TFT_PAINT_CLEAN' }
& cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.$action > NUL" | Out-Null

# 4. la puerta: los workers y la cola solo existen con la pantalla apagada
$wake2 = $wake1
if ($Asleep) {
    & $adb shell input keyevent KEYCODE_POWER 2>&1 | Out-Null
    Start-Sleep -Seconds 3
    $wake2 = Wakefulness $adb
    "tras POWER: $wake2"
    if ($wake2 -eq 'Awake') { 'aviso: la pantalla no se durmio; la A no entra, y el gate se queda en encendido' }
}

# 5. los pans: cada uno pide las teselas que entran en pantalla
for ($i = 1; $i -le $Pans; $i++) {
    & cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_PAN > NUL" | Out-Null
    Start-Sleep -Seconds 1
}
Start-Sleep -Seconds $Seconds

Wake-Up $adb
Start-Sleep -Seconds 3
$wake3 = Wakefulness $adb

if (-not $Keep) {
    & cmd /c "$target shell am startservice -n $pkg/.mirror.MirrorService -a es.penlopjo.kovenav.action.STOP_MIRROR > NUL" | Out-Null
    Start-Sleep -Seconds 2
}

# el log del banco es la cola de la sesion: lo que escribio el app despues del conteo base
$log = Join-Path $dir 'logs\kovenav.log'
Pull-AppFile $adb "$box/logs/kovenav.log" $log | Out-Null
if (-not (Test-Path $log)) { 'el telefono no devolvio el log (¿el app sin correr, o la caja bloqueada?)'; exit 1 }
$text = [IO.File]::ReadAllText($log, [Text.Encoding]::UTF8)
$lines = ($text -split "`n") | Where-Object { $_ }
$tail = $lines
if ($baseLines -gt 0 -and $lines.Count -gt $baseLines) { $tail = $lines[($lines.Count - $baseLines)..($lines.Count - 1)] }

# los PNGs que el app escribio: el frame del receiver y el volcado del servicio (30 s, debug)
$ficheros = @()
foreach ($f in 'tft_frame.png', 'tft_service.png') {
    $out = Join-Path $dir ("pulls\{0}" -f $f)
    if (Pull-AppFile $adb "$box/$f" $out) {
        $dim = Png-Dims $out
        if (-not $dim) { Remove-Item $out -Force; continue }
        $ficheros += "pulls/$f  $([math]::Round((Get-Item $out).Length / 1KB, 1)) KB  $dim"
    }
}

# las lineas del banco, una por una
$awakeLine = ''      # la linea del receiver: la pantalla calentada con la puerta encendida
$calentado = -1; $cached = -1; $cells = -1
$redAwake = @(); $redAsleep = @(); $colaMax = 0; $pantalla = @(); $frame = @(); $paso = @()
$gateAwake = 0; $gateAsleep = 0; $connAsleep = 0; $memMB = @()
$fail = ''
$modoPintado = 0; $modoEspejo = 0; $sinAcept = 0
$descartes = @(); $bytes = @(); $videoOn = 0; $videoOff = 0
$pintadas = @()
foreach ($l in $tail) {
    if ($l -match 'calentado (\d+) ms') { $calentado = [int]$Matches[1] }
    if ($l -match 'screena de teselas: (\d+) de (\d+)') { $cached = [int]$Matches[1]; $cells = [int]$Matches[2] }
    if ($l -match 'bench de capa') { $awakeLine = $l }
    if ($l -match 'conexiones (\d+) de (\d+) \(([^)]+)\)') {
        $g = $Matches[3]
        if ($g -match 'encendido') { $gateAwake += 1; $colaAwake = 0 }
        if ($g -match 'apagado') { $gateAsleep += 1; $connAsleep = [int]$Matches[1] }
    }
    if ($l -match 'cola (\d+)') { $colaMax = [math]::Max($colaMax, [int]$Matches[1]) }
    if ($l -match 'pantalla (\d+)') { $pantalla += [int]$Matches[1] }
    if ($l -match 'red (\d+) ms') {
        $n = [int]$Matches[1]
        # el latido svc es de la via pintada; la linea del receiver es la prueba de la puerta encendida
        if ($l -match 'pintado:') { $redAsleep += $n } else { $redAwake += $n }
    }
    if ($l -match 'frame (\d+) ms') { $frame += [int]$Matches[1] }
    if ($l -match 'paso.frame (\d+) ms') { $paso += [int]$Matches[1] }
    if ($l -match 'memoria (\d+) MB') { $memMB += [int]$Matches[1] }
    if ($l -match 'pintadas (\d+)') { $pintadas += [int]$Matches[1] }
    if ($l -match 'fallo: (.+)$') { $fail = $Matches[1] }
    if ($l -match 'modo pintado') { $modoPintado += 1 }
    if ($l -match 'modo espejo') { $modoEspejo += 1 }
    if ($l -match 'el espejo necesita la acept') { $sinAcept += 1 }
    if ($l -match '(\d+) frames descartados') { $descartes += [int]$Matches[1] }
    if ($l -match 'bytes=(\d+)KB') { $bytes += [int]$Matches[1] }
    if ($l -match 'deo=true') { $videoOn += 1 }
    if ($l -match 'deo=false') { $videoOff += 1 }
}

# la pantalla calentada y el gate, con la lectura que los dice
$calLine = if ($calentado -ge 0) { "calentado $calentado ms (meta <= 1500) · teselas $cached de $cells" } else { 'sin linea de calentado' }
$kb1 = 0; $f1 = 0
if ($Grow -or $ClearCache) { $kb1 = Cache-Kb $adb; $f1 = Cache-Files $adb }

$probe = @()
foreach ($p in ($ficheros | ForEach-Object { ($_ -split '  ')[0] })) {
    $path = Join-Path $dir $p
    $out = & cmd /c "python tools/png-probe.py `"$path`"" 2>&1 | Out-String
    $probe += ($out -split "`n" | Where-Object { $_ })
}

$fallas = @()
if ($calentado -lt 0) { $fallas += 'el receiver no calento ninguna pantalla (¿el APK instalado no es debug, o el broadcast falló?)' }
if ($cells -gt 0 -and $cached -lt $cells) { $fallas += "la pantalla quedo incompleta: $cached de $cells" }
if ($calentado -gt 1500) { $fallas += "la pantalla tardo $calentado ms en llenarse (meta 1500)" }
if ($Asleep -and $gateAsleep -eq 0) { $fallas += 'la puerta apagada no se lee en el log: los workers no entraron (la pantalla no se durmio, o el servicio murio al dormir)' }
if ($Asleep -and $wake2 -eq 'Awake') { $fallas += 'la pantalla siguió Awake tras POWER: la A no se pudo medir' }
if (-not $Asleep -and $gateAwake -eq 0) { $fallas += 'la puerta encendida no se lee en el log' }
if ($frame -and [int][math]::Ceiling(0.9 * (($frame | Sort-Object).Count - 1)) -ge 0) {
    $s = $frame | Sort-Object
    if ($s[[int][math]::Ceiling(0.9 * ($s.Count - 1))] -ge 13) { $fallas += 'frame p90 >= 13 ms' }
}
if ($redAsleep) {
    $s = $redAsleep | Sort-Object
    if ($s[[int][math]::Ceiling(0.5 * ($s.Count - 1))] -gt 300) { $fallas += 'red p50 > 300 ms (la meta de la tesela del centro)' }
}
if ($pintadas) {
    $s = $pintadas | Sort-Object
    if ($s[[int][math]::Ceiling(0.5 * ($s.Count - 1))] -lt 6) { $fallas += 'pintadas p50 < 6 (la pantalla no se pinta entera)' }
}
if ($Asleep -and $colaMax -eq 0) { $fallas += 'la cola nunca tuvo teselas con la pantalla apagada (la A no se uso)' }

$filas = @()
$filas += "sesion: $stamp-$slug"
$filas += "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))"
$filas += "que midio: " + $(if ($Note) { $Note } else { '(rellena)' })
$filas += 'orden: wake, START, capa ' + $Layer + ', ' + $(if ($Asleep) { 'POWER (apagado), ' } else { 'encendido, ' }) + "$Pans pans, $Seconds s, wake, pull, probe"
$filas += ''
$filas += "wakefulness: arranco $wake1 · tras POWER $wake2 · tras WAKEUP $wake3"
$filas += "modo pintado: $modoPintado lineas · modo espejo: $modoEspejo · espejo sin aceptacion: $sinAcept"
$filas += "pantalla calentada (encendido): $calLine"
$filas += "linea del receiver: $awakeLine"
$filas += "gate encendido: $gateAwake lecturas · gate apagado: $gateAsleep · conexiones apagado: $connAsleep · cola max: $colaMax"
$filas += "red ms (encendido): $(Stat $redAwake)"
$filas += "red ms (apagado)  : $(Stat $redAsleep)"
$filas += "pantalla (teselas pedidas): $(Stat $pantalla)"
$filas += "frame ms        : $(Stat $frame)  (meta p90 < 13)"
$filas += "paso->frame ms  : $(Stat $paso)"
$filas += "pintadas        : $(Stat $pintadas)  (meta p50 >= 6)"
$filas += "memoria MB      : $(Stat $memMB)"
$filas += "cache de disco  : antes $kb0 KB / $f0 archivos · despues $kb1 KB / $f1 archivos"
$filas += "ultimo fallo    : " + $(if ($fail) { $fail } else { 'sin fallos' })
$filas += "frames descartados (max): " + $(if ($descartes) { ($descartes | Sort-Object)[-1] } else { 0 }) + " · bytes KB (max): " + $(if ($bytes) { ($bytes | Sort-Object)[-1] } else { 0 }) + " · deo=true $videoOn / deo=false $videoOff"
$filas += "lo que el banco no da: los bytes del puerto de video (sin moto), y lo que se ve en la Kove"
$filas += ''
$filas += "VEREDICTO: " + $(if ($fallas) { 'falla' } else { 'pasa' })
foreach ($f in $fallas) { $filas += "  - $f" }
$filas += ''
$filas += 'probe de los PNGs:'
foreach ($p in $probe) { $filas += $p }
$filas += ''
$filas += 'ficheros:'
foreach ($f in $ficheros) { $filas += "  $f" }
$filas += "  logs/kovenav.log  $([math]::Round((Get-Item $log).Length / 1KB, 1)) KB  (cola de la sesion: $($tail.Count) lineas)"

[IO.File]::WriteAllLines((Join-Path $dir 'notes.txt'), $filas)
$filas | ForEach-Object { Write-Host $_ }
Write-Host "guardado en: tmp\bench\$stamp-$slug"
if ($fallas) { exit 1 }
exit 0
