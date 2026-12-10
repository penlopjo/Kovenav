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
  4. con -Asleep abre la puerta apagada con el timeout de pantalla: pone `stay_on_while_plugged_in 0` y
     `screen_off_timeout 15000`, y espera a `mWakefulness=Dozing` sin tocar el telefono (`input` cuenta como
     actividad del usuario y re-arranca el timer). KEYCODE_POWER no vale en este Xiaomi: `mLastSleepReason=
     power_button` duerme el telefono 1,7 s, MIUI lo despierta, y con el USB puesto `mStayOn=true` fuerza Awake
     (las dos sesiones del 2026-11-23 quedaron Awake y el gate nunca abrio). Los pans salen despues: la cola y
     los 3 workers entran con el camino pintado vivo (con el movil encendido o apagado); en el espejo el motor
     espera, y el log dice `conexiones 3 de 3 (pintado vivo, movil apagado: en paralelo)`
  5. -Pans pans de 2 teselas, que es el paneo del manillar; cada pan nuevo escribe `teselas en pantalla`
     y `pintadas N`, y el `svc:` de cada 5 s lleva `cola`, `pantalla`, `ultima red`, `frame` y el gate
  6. despierta la pantalla, **devuelve los dos ajustes** (timeout y stay-on) al valor que tenia, saca el log
     y los PNGs, pasa tools/png-probe.py, y saca p50/p90 (p50 es la mediana, no la media)

Las metas que compara son las de docs/tft-tiles.md y docs/testing.md:
  calentado <= 1500 ms, cached == cells, red p50 <= 300 ms, frame p90 < 13 ms, pintadas p50 >= 6,
  pantalla entera p90 <= 1500 ms (la pantalla nueva), <= 300 ms con la cache llena (el paneo rellena desde
  el disco), cola <= 40, pintado vivo encendido: conexiones 3, pintado vivo apagado: conexiones 3 y cola > 0
  (la columna espejo no entra: el motor de teselas espera)

El `pintadas` se lee en la linea periodica `pintadas N de M` (el latido svc), no en la linea del cambio de
rejilla: esa se escribe cuando la pantalla es nueva, y muestrearla daba `pintadas 0` en la mitad de las
lecturas (el veredicto `pintadas p50 < 6` de bank2 y bank3 era la herramienta, no la moto). La linea
`pantalla entera en N ms` es la deuda cerrada por el motor de teselas: un numero por pan.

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
    [switch]$NoRoute,              # hoja sin ruta, sin guia y sin vigilancia: el panel solo, para medir la forma
    [switch]$Night,                # la capa nocturna (2D Tiles oscuro): el mismo banco con el estilo noche
    [switch]$Nav,                  # navegación simulada (DEBUG_TFT_NAV: ruta por RouteOps + guiding)
    [int]$DozeMs = 15000,          # el timeout de pantalla que el banco pone para llegar a Dozing
    [int]$DozeMax = 45,            # segundos que el banco espera a Dozing antes de dar la puerta por cerrada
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
    $out = & $adb shell dumpsys power 2>&1 | Out-String
    # con la pantalla dormida el USB de este Xiaomi se cae: `adb` responde `device offline`, y eso **es**
    # la prueba de la puerta, no un fallo de la herramienta
    if ($out -match 'device offline|no devices/emulators') { return 'offline' }
    $m = [regex]::Match($out, 'mWakefulness=(\w+)')
    if ($m.Success) { return $m.Groups[1].Value }
    return '?'
}

# La ventana dormida la mide el propio Android: `mLastSleepTime` y `mLastWakeTime` son ms de
# elapsedRealtime, y `mLastSleepReason` dice quien durmio (power_button, timeout, ...).
function Sleep-Window($adb) {
    $out = & $adb shell dumpsys power 2>&1 | Out-String
    $s = [regex]::Match($out, 'mLastSleepTime=(\d+)')
    $w = [regex]::Match($out, 'mLastWakeTime=(\d+)')
    $r = [regex]::Match($out, 'mLastSleepReason=(\w+)')
    if (-not $s.Success -or -not $w.Success) { return [pscustomobject]@{ reason = '?'; secs = -1 } }
    $secs = ([int64]$w.Groups[1].Value - [int64]$s.Groups[1].Value) / 1000.0
    $reason = if ($r.Success) { $r.Groups[1].Value } else { '?' }
    return [pscustomobject]@{ reason = $reason; secs = [math]::Round($secs, 1) }
}

function Wait-Adb($adb, $max) {
    for ($i = 0; $i -lt $max; $i++) {
        & cmd /c "$adb get-state > NUL 2>&1"
        if ($LASTEXITCODE -eq 0) { return $i }
        Start-Sleep -Seconds 1
    }
    return -1
}

function Get-Setting($adb, $ns, $key) {
    $out = & $adb shell settings get $ns $key 2>&1 | Out-String
    return ($out -replace '[\r\n]', '')
}

function Set-Setting($adb, $ns, $key, $value) {
    & $adb shell settings put $ns $key $value 2>&1 | Out-Null
}

# La puerta apagada: el telefono se duerme solo con el timeout. Ningun `input` durante la espera, porque
# un keyevent es actividad de usuario y re-arranca el timer de pantalla.
function Wait-Dozing($adb, $max) {
    $t0 = Get-Date
    for ($i = 0; $i -lt $max; $i++) {
        $w = Wakefulness $adb
        # la pantalla apagada se llama `Dozing` en la transicion y `Asleep` en el reposo: en este Xiaomi
        # `dumpsys power` reportaba `Asleep` durante toda la ventana, y el banco se quedaba esperando
        # (`espera -1 s`) sin ver nunca la puerta abierta
        if ($w -eq 'Dozing' -or $w -eq 'Asleep') { return [math]::Round(((Get-Date) - $t0).TotalSeconds, 1) }
        if ($w -eq 'offline') { return -2 }
        Start-Sleep -Seconds 1
    }
    return -1
}

function Cache-Kb($adb) {
    # el `2>/dev/null` va dentro del shell del teléfono: con la cache recién borrada (build nuevo), el `ls`
    # responde `No such file or directory` y PowerShell convierte el stderr en NativeCommandError
    $out = & $adb shell "du -sk $cachePath 2>/dev/null" 2>&1 | Out-String
    if ($out -match '^\s*(\d+)') { return [int]$Matches[1] }
    return 0
}

function Cache-Files($adb) {
    $out = & $adb shell "ls -1 $cachePath 2>/dev/null" 2>&1 | Out-String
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

# Los dos ajustes que mandan la puerta apagada se guardan, se cambian, y se devuelven al final.
# `mStayOn=true` (USB puesto + `stay_on_while_plugged_in 15`) fuerza Awake: el banco no puede dormir el
# telefono mientras esta en el cable, y las dos sesiones del 2026-11-23 acabaron Awake.
$timeout0 = Get-Setting $adb system screen_off_timeout
$stayon0 = Get-Setting $adb global stay_on_while_plugged_in
if ($Asleep) {
    Set-Setting $adb global stay_on_while_plugged_in 0
    Set-Setting $adb system screen_off_timeout $DozeMs
}

$wake0 = Wakefulness $adb
Wake-Up $adb
Start-Sleep -Seconds 2
$wake1 = Wakefulness $adb

"banco: arranco con $wake1 · capa $Layer · night: $Night · pans $Pans · ventana $Seconds s · asleep: $Asleep"

# 2. el servicio: sin aceptacion de captura el espejo se niega y entra el pintado (la via del banco).
# El broadcast va con `-n` (componente explicito): con `targetSdk` 26+ un receiver del manifest NO recibe
# broadcasts implicitos, asi que `am broadcast -a ACTION` llegaba con result=0 y el receiver no corria
# (el bank no calentaba pantalla ni escribia una linea de log)
& cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT > NUL" | Out-Null
Start-Sleep -Seconds 4

# 3. el receiver compone y calienta la pantalla: el broadcast bloquea hasta que el thread del banco acaba
if ($Nav) {
    & cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_NAV > NUL" | Out-Null
}
$action = 'DEBUG_TFT_PAINT'
if ($Layer -eq 'y') { $action = 'DEBUG_TFT_HYBRID' }
if ($Layer -eq 's') { $action = 'DEBUG_TFT_SATELLITE' }
if ($Night) { $action = 'DEBUG_TFT_NIGHT' }
if ($NoRoute) { $action = 'DEBUG_TFT_PAINT_CLEAN' }
& cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.$action > NUL" | Out-Null

# 4. la puerta: los workers y la cola solo existen con la pantalla apagada
$wake2 = $wake1
$dozeSecs = -1
$win = [pscustomobject]@{ reason = '?'; secs = -1 }
if ($Asleep) {
    # los pans se arman **dentro de la app** antes de dormir: con la pantalla apagada el USB de este Xiaomi
    # se cae (`adb.exe: device offline`), así que ningún `adb` llega durante la ventana. El delay cubre el
    # timeout de pantalla, y los pans caen sobre el loop de pintura del servicio.
    $arm = [int][math]::Ceiling($DozeMs / 1000) + 4
    & cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_PAN_ARM --ei delay_s $arm --ei pans $Pans --ei step_s 10 > NUL" | Out-Null
    "pans armados dentro de la app: arrancan en $arm s, $Pans pans cada 10 s"
    $dozeSecs = Wait-Dozing $adb $DozeMax
    $wake2 = Wakefulness $adb
    if ($dozeSecs -eq -2) { 'el USB se cayó con la pantalla dormida: el banco deja de tocar el teléfono' } else {
        "tras el timeout de $DozeMs ms: $wake2 (espera $dozeSecs s)"
    }
    if ($wake2 -eq 'Awake') { 'aviso: el teléfono no llegó a Dozing; la A no entra, y el gate se queda en encendido' }
    # la ventana: el loop del servicio compone, los pans armados caen, y ningún adb se toca
    Start-Sleep -Seconds $Seconds
} else {
    # despierto, el pan llega por adb (la puerta encendida es la que se puede tocar)
    for ($i = 1; $i -le $Pans; $i++) {
        & cmd /c "$target shell am broadcast -n $pkg/.debug.TftDebugReceiver -a es.penlopjo.kovenav.DEBUG_TFT_PAN > NUL" | Out-Null
        Start-Sleep -Seconds 1
    }
    Start-Sleep -Seconds $Seconds
}

Wake-Up $adb
$back = Wait-Adb $adb 40
Start-Sleep -Seconds 3
$wake3 = Wakefulness $adb
$win = Sleep-Window $adb

# los dos ajustes vuelven al valor que tenia el telefono: el banco no deja el telefono con un timeout de
# 15 s ni con el USB dormido
Set-Setting $adb system screen_off_timeout $timeout0
Set-Setting $adb global stay_on_while_plugged_in $stayon0

if (-not $Keep) {
    & cmd /c "$target shell am startservice -n $pkg/.mirror.MirrorService -a es.penlopjo.kovenav.action.STOP_MIRROR > NUL" | Out-Null
    Start-Sleep -Seconds 2
}

# el log del banco es la cola de la sesion: lo que escribio el app despues del conteo base
$log = Join-Path $dir 'logs\kovenav.log'
Pull-AppFile $adb "$box/logs/kovenav.log" $log | Out-Null
# el PNG que el receiver dump"a: lo sube a la sesion junto al log, para tools/png-probe.py
$pngPath = "$box/tft_frame.png"
$pngOut = Join-Path $dir 'tft_frame.png'
if (-not (Pull-AppFile $adb $pngPath $pngOut)) {
    Write-Host "el telefono no devolvio el PNG (¿el bench no compuso?)" -ForegroundColor Yellow
}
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
# **El frame se mide sobre todos los frames de la ventana**, no sobre la muestra del latido (el latido
# enseña el último frame del segundo, que es el de la puerta: `frame p50 16 · p90 22` idéntico en cinco
# builds, tmp/bench/2026-11-27-bank17..bank21/). El servicio escribe
# `frame ms en N frames · p50 A · p90 B · max C` por latido.
$frameP50 = @(); $frameP90 = @(); $frameMax = @(); $framesTot = 0
$gateAwake = 0; $gateAsleep = 0; $connAsleep = 0; $connDe = 0; $memMB = @()
$pintadasNeed = 0; $fills = @(); $pintadasMin = 99; $panArmed = 0
$fail = ''
$modoPintado = 0; $modoEspejo = 0; $sinAcept = 0
$descartes = @(); $bytes = @(); $videoOn = 0; $videoOff = 0
$pintadas = @()
foreach ($l in $tail) {
    if ($l -match 'calentado (\d+) ms') { $calentado = [int]$Matches[1] }
    if ($l -match 'screena de teselas: (\d+) de (\d+)') { $cached = [int]$Matches[1]; $cells = [int]$Matches[2] }
    if ($l -match 'bench de capa') { $awakeLine = $l }
    if ($l -match 'conexiones (\d+) de (\d+) \(([^)]+)\)') {
        # los valores se capturan **antes** de los `if` de la puerta: el segundo `-match` pisa `$Matches`, y
        # `$Matches[1]` quedaba vacio (`conexiones apagado: 0` con `gate apagado: 12`, medido en bank4)
        $n = [int]$Matches[1]; $de = [int]$Matches[2]; $g = $Matches[3]
        if ($g -match 'encendido') { $gateAwake += 1; $colaAwake = 0 }
        if ($g -match 'apagado') { $gateAsleep += 1; $connAsleep = $n; $connDe = $de }
    }
    if ($l -match 'cola (\d+)') { $colaMax = [math]::Max($colaMax, [int]$Matches[1]) }
    if ($l -match 'pantalla (\d+)') { $pantalla += [int]$Matches[1] }
    if ($l -match 'red (\d+) ms') {
        $n = [int]$Matches[1]
        # la latencia se clasifica **por la puerta que dice la propia linea** (`movil encendido` /
        # `movil apagado`), no por el tipo de linea: clasificar por `pintado:` deja una sola lectura en el
        # lado apagado, y `red ms (apagado)` copiaba la p50 del lado encendido (medido en bank4c)
        if ($l -match 'movil apagado|móvil apagado') { $redAsleep += $n } else { $redAwake += $n }
    }
    if ($l -match 'frame ms en (\d+) frames .* p50 (\d+) .* p90 (\d+) .* max (\d+)') {
        $framesTot += [int]$Matches[1]; $frameP50 += [int]$Matches[2]; $frameP90 += [int]$Matches[3]; $frameMax += [int]$Matches[4]
    }
    if ($l -match 'frame (\d+) ms') { $frame += [int]$Matches[1] }
    if ($l -match 'paso.frame (\d+) ms') { $paso += [int]$Matches[1] }
    if ($l -match 'memoria (\d+) MB') { $memMB += [int]$Matches[1] }
    # `pintadas N de M` es la linea periodica del latido (el estado de la pantalla); la linea del cambio
    # de rejilla dice `pintadas N` sin `de`, y es el instante en que la pantalla esta vacia por definicion
    if ($l -match 'pintadas (\d+) de (\d+)') { $pintadas += [int]$Matches[1]; $pintadasNeed = [int]$Matches[2]; if ([int]$Matches[1] -lt $pintadasMin) { $pintadasMin = [int]$Matches[1] } }
    if ($l -match 'pantalla entera en (\d+) ms') { $fills += [int]$Matches[1] }
    # el pan armado dentro de la app: la linea del receiver es la prueba de que el pan cay con la pantalla
    # dormida (el `adb` no puede mandar pans en la ventana: el USB se cae)
    if ($l -match 'banco: pan (\d+) de (\d+)') { $panArmed += 1 }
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
# **El centro del área que el rider ve** sale de la línea de coste de la app (`centro cx,cy`), y el probe lo
# usa para medir la flecha: una sola medida, la que la app pinta, no la constante del banco.
$centroArg = ""
$centroLine = ($lineas | Where-Object { $_ -match 'centro ([0-9]+),([0-9]+)' } | Select-Object -Last 1)
if ($centroLine) {
    $m = [regex]::Match($centroLine, 'centro ([0-9]+),([0-9]+)')
    $centroArg = " --centro=" + $m.Groups[1].Value + "," + $m.Groups[2].Value
}
foreach ($p in ($ficheros | ForEach-Object { ($_ -split '  ')[0] })) {
    $path = Join-Path $dir $p
    $out = & cmd /c "python tools/png-probe.py `"$path`"$centroArg" 2>&1 | Out-String
    $probe += ($out -split "`n" | Where-Object { $_ })
}

$fallas = @()
if ($calentado -lt 0) { $fallas += 'el receiver no calento ninguna pantalla (¿el APK instalado no es debug, o el broadcast falló?)' }
if ($cells -gt 0 -and $cached -lt $cells) { $fallas += "la pantalla quedo incompleta: $cached de $cells" }
if ($calentado -gt 1500) { $fallas += "la pantalla tardo $calentado ms en llenarse (meta 1500)" }
if ($Asleep -and $gateAsleep -eq 0) { $fallas += 'la puerta apagada no se lee en el log: los workers no entraron (la pantalla no se durmio, o el servicio murio al dormir)' }
# La puerta se abre con `Dozing`, y en este teléfono la caída del USB **es** la señal de `Dozing` (la
# ventana la certifica `mLastSleepTime`/`mLastWakeTime` al despertar)
$gateOpen = ($wake2 -eq 'Dozing') -or ($wake2 -eq 'Asleep') -or ($wake2 -eq 'offline')
if ($Asleep -and -not $gateOpen) { $fallas += "el telefono no llego a Dozing (quedo $wake2): la A no se pudo medir" }
if ($Asleep -and $gateOpen -and $win.secs -lt 5) { $fallas += "la ventana dormida fue de $($win.secs) s (meta >= 5: el gate no estuvo abierto durante la ventana)" }
if (-not $Asleep -and $gateAwake -eq 0) { $fallas += 'la puerta encendida no se lee en el log' }
if ($frameP90) {
    # La meta se mide sobre el peor p90 de las ventanas: ninguna ventana puede pasar de 13 ms.
    $peor = ($frameP90 | Sort-Object)[-1]
    if ($peor -ge 13) { $fallas += 'frame p90 >= 13 ms' }
}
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
if ($fills) {
    $s = $fills | Sort-Object
    $fp90 = $s[[int][math]::Ceiling(0.9 * ($s.Count - 1))]
    if ($fp90 -gt 1500) { $fallas += "pantalla entera p90 $fp90 ms (meta <= 1500: la pantalla nueva tarda)" }
    if (-not $ClearCache -and $fp90 -gt 300) { $fallas += "pantalla entera p90 $fp90 ms con la cache en el disco (meta del paneo <= 300)" }
}
if ($colaMax -gt 40) { $fallas += "cola max $colaMax (meta <= 40: la prefetch se sale del presupuesto)" }
if ($Asleep -and $colaMax -eq 0) { $fallas += 'la cola nunca tuvo teselas con la pantalla apagada (la A no se uso)' }
if ($Asleep -and $connAsleep -lt $connDe -and $connDe -gt 0) { $fallas += "con la pantalla apagada entraron $connAsleep conexiones de $connDe (meta: las 3 en paralelo)" }
if ($Asleep -and $gateAsleep -eq 0) { $fallas += 'el latido nunca se leyó con la puerta apagada' }
if ($Asleep -and $pintadasMin -eq 0) { 'aviso: tras el pan, la pantalla quedó sin pintar durante el latido (la red contestó despues del pan, normal con cache vacia)' }

$filas = @()
$filas += "sesion: $stamp-$slug"
$filas += "fecha:  $((Get-Date -Format 'yyyy-MM-dd HH:mm'))"
$filas += "que midio: " + $(if ($Note) { $Note } else { '(rellena)' })
$filas += 'orden: wake, START, capa ' + $Layer + ', ' + $(if ($Asleep) { 'POWER (apagado), ' } else { 'encendido, ' }) + "$Pans pans, $Seconds s, wake, pull, probe"
$filas += ''
$filas += "wakefulness: arranco $wake1 · puerta $wake2 (espera $dozeSecs s, timeout puesto $DozeMs ms, pans armados dentro de la app) · dormido $($win.reason) $($win.secs) s · tras WAKEUP $wake3 (adb volvió en $back s)"
$filas += "ajustes: timeout $timeout0 -> $DozeMs · stay-on $stayon0 -> $(if ($Asleep) { 0 } else { $stayon0 }) (devueltos al final)"
$filas += "modo pintado: $modoPintado lineas · modo espejo: $modoEspejo · espejo sin aceptacion: $sinAcept"
$filas += "pantalla calentada (encendido): $calLine"
$filas += "linea del receiver: $awakeLine"
$filas += "gate encendido: $gateAwake lecturas · gate apagado: $gateAsleep · conexiones apagado: $connAsleep de $connDe · cola max: $colaMax"
$filas += "pans armados dentro de la app: $panArmed lines de pan con la pantalla dormida (se armaron $Pans)"
$filas += "red ms (encendido): $(Stat $redAwake)"
$filas += "red ms (apagado)  : $(Stat $redAsleep)"
$filas += "pantalla (teselas pedidas): $(Stat $pantalla)"
if ($frameP50) {
    $filas += "frame ms (todos los frames, $framesTot frames) : p50 $(Stat $frameP50) | p90 $(Stat $frameP90) | peor frame $(($frameMax | Sort-Object)[-1])  (meta p90 < 13)"
} else {
    $filas += "frame ms        : $(Stat $frame)  (meta p90 < 13, muestra del latido)"
}
$filas += "paso->frame ms  : $(Stat $paso)"
$filas += "pintadas        : $(Stat $pintadas)  (de $pintadasNeed · meta p50 >= 6, leido del latido svc)"
$filas += "pantalla entera : $(Stat $fills)  (ms desde la peticion; meta p90 <= 1500, <= 300 con cache)"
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
