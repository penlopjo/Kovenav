param(
    [string]$Ip = "",            # IP del hotspot de la moto (la que KoveState.wifiIp usa)
    [int]$Port = 17818,          # puerto de control de la cabecera (KoveProtocol.PORT_CONTROL)
    [int]$Seconds = 12,          # cuanto escuchar tras escribir
    [string[]]$Send = @()        # paquetes hex a escribir, en orden (sin espacios)
)

# **A35: la caza de la telemetria de la cabecera** (docs/tft-feed.md). La app no recibe datos de la moto hoy:
# BleClient solo trae las teclas del manillar, y el puerto de control 17818 solo se usa para espejo y HUD. Esta
# sondeo abre el puerto de control, escribe los paquetes del handshake que la app ya conoce, y vuelca la
# respuesta en hex para ver si la cabecera manda autonomia, litros, bateria o cualquier frame de datos.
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
    $Send = @(
        "020100000000",   # HEARTBEAT_PACKET
        "010100000000",   # pingPacket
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
