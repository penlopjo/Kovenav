param(
    [string]$Ip = "",            # IP del hotspot de la moto (la que KoveState.wifiIp usa)
    [int]$Port = 17818,          # puerto de control de la cabecera (KoveProtocol.PORT_CONTROL)
    [int]$Seconds = 12,          # cuanto escuchar tras escribir
    [string[]]$Send = @()        # paquetes hex a escribir, en orden (sin espacios)
)

# **A35: la caza de la telemetria de la cabecera** (docs/tft-feed.md). La telemetria de la moto esta documentada
# en nakturk/kovemirror (Protocol.md): la consulta CAR_INFO
#   {"msg_id":27,"func":"CAR_INFO","act":"get_car_info"}
# responde {"msg_id":10,"item":3,"tire_pressure":..,"remaining_oil":..,"endurance":..}. KoveNav **ya la manda** en
# el handshake de BLE (BleClient) y **ya la parsea** (BleClient.parseTelemetry, item 3 -> KoveState.bike). La carta
# de telemetria lee KoveState.bike, y el centinela -1 se pinta '-' con la unidad.
# Este sondeo abre el puerto de control 17818, escribe el handshake y el CAR_INFO enmarcado (EE FD + longitud BE +
# JSON + FF), y vuelca la respuesta en hex crudo: sirve para ver si la cabecera empuja el frame de item 3 por TCP
# ademas del BLE.
#
# El log va a tmp/device/<fecha>-telemetry/ (regla de tmp/). La salida es ASCII: PowerShell 5.1 lee el .ps1 en
# la pagina ANSI del sistema, y los acentos llegan como mojibake.
if ($Ip -eq "") {
    "falta -Ip (la IP del hotspot de la moto, la misma que KoveState.wifiIp)"
    "ejemplo: powershell -File tools/tft-telemetry-probe.ps1 -Ip 192.168.1.1 -Seconds 20"
    exit 1
}

$stamp = Get-Date -Format "yyyy-MM-dd-HH-mm"
$dir = "tmp/device/$stamp-telemetry"
New-Item -ItemType Directory -Path $dir -Force | Out-Null
$log = "$dir\probe.log"

function Hex([byte[]]$b) { ($b | ForEach-Object { $_.ToString("X2") }) -join "" }

# Los paquetes del handshake que la app ya conoce (KoveProtocol.kt), por defecto en este orden.
if ($Send.Count -eq 0) {
    # El CAR_INFO enmarcado: EE FD + longitud big-endian (0x00 00 00 34 = 52) + JSON + FF.
    $carInfo = '{"msg_id":27,"func":"CAR_INFO","act":"get_car_info"}'
    $json = [System.Text.Encoding]::UTF8.GetBytes($carInfo)
    $frame = New-Object byte[] ($json.Length + 7)
    $frame[0] = 0xEE; $frame[1] = 0xFD
    $frame[2] = 0; $frame[3] = 0
    $frame[4] = [byte][math]::Floor($json.Length / 256); $frame[5] = [byte]($json.Length % 256)
    for ($i = 0; $i -lt $json.Length; $i++) { $frame[6 + $i] = $json[$i] }
    $frame[$json.Length + 6] = 0xFF
    $Send = @(
        "020100000000",   # HEARTBEAT_PACKET
        "010100000000",   # pingPacket
        ((($frame | ForEach-Object { $_.ToString('X2') }) -join '')).ToUpper()
    )
}

$line = "sondeo: control $Ip`:$Port, escucha $Seconds s, paquetes: $($Send -join ' ')"
$line | Tee-Object -FilePath $log
"la carta de telemetria pinta hoy: Bat (Android, sin permiso), Aut sin dato, Comb sin dato (A35)" | Tee-Object -FilePath $log -Append

$tcp = New-Object System.Net.Sockets.TcpClient
$tcp.Connect($Ip, $Port)
$stream = $tcp.GetStream()
$stream.ReadTimeout = 1000
"conectado a $Ip`:$Port" | Tee-Object -FilePath $log -Append

foreach ($w in $Send) {
    $bytes = New-Object byte[] ($w.Length / 2)
    for ($i = 0; $i -lt $bytes.Length; $i++) { $bytes[$i] = [Convert]::ToByte($w.Substring($i * 2, 2), 16) }
    $stream.Write($bytes, 0, $bytes.Length)
    "escrito: $w" | Tee-Object -FilePath $log -Append
}

# La cabecera responde con tramas EE FD + longitud + JSON (KoveProtocol.FRAME_HEAD_HIGH/LOW, FRAME_TAIL).
# Se vuelca el hex crudo, sin decodificar: la decodificacion se escribe en notes.txt, no sobre la evidencia.
$end = (Get-Date).AddSeconds($Seconds)
$total = 0
while ((Get-Date) -lt $end) {
    if ($stream.DataAvailable) {
        $buf = New-Object byte[] 4096
        $n = $stream.Read($buf, 0, $buf.Length)
        $total += $n
        "leido ($n): $(Hex $buf[0..($n - 1)])" | Tee-Object -FilePath $log -Append
    } else {
        Start-Sleep -Milliseconds 100
    }
}
$tcp.Close()
"total leido: $total bytes" | Tee-Object -FilePath $log -Append
"la lectura: si sale una trama EE FD con JSON, se anota en notes.txt que campo es, y se pone el parser en core/KoveProtocol.kt + KoveState (la fila Aut/Comb deja de pintarse sin dato). Si no sale nada, la carta se queda con Aut y Comb sin dato, y A35 sigue abierta." | Tee-Object -FilePath $log -Append
"guardado en: $log"
