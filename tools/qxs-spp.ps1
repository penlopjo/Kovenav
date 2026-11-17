param(
    [string]$Port = "",           # COM port of the SPP channel (empty = list ports)
    [string]$Write = "",          # hex bytes to write, no spaces (e.g. 020100)
    [int]$ReadMs = 2500,          # how long to listen after writing
    [int]$Baud = 9600
)

# Probes the SPP (serial profile) channel of the QXS-001, which is the channel the vendor
# configuration app uses to store the key assignments in the firmware. The protocol is
# unknown, so the workflow is: write a candidate packet, listen for the answer, and verify
# on the phone with `adb shell getevent -l -t /dev/input/event6` + the KoveNav log.
if ($Port -eq "") {
    "== puertos serie =="
    [System.IO.Ports.SerialPort]::GetPortNames()
    exit
}

$p = New-Object System.IO.Ports.SerialPort $Port
$p.BaudRate = $Baud
$p.DataBits = 8
$p.Parity = "None"
$p.StopBits = "One"
$p.ReadTimeout = 1000
$p.WriteTimeout = 1000
$p.Open()
"abierta $Port a $Baud"

if ($Write -ne "") {
    $bytes = New-Object byte[] ($Write.Length / 2)
    for ($i = 0; $i -lt $bytes.Length; $i++) { $bytes[$i] = [Convert]::ToByte($Write.Substring($i * 2, 2), 16) }
    $p.Write($bytes, 0, $bytes.Length)
    "escrito: $Write"
}

$end = (Get-Date).AddMilliseconds($ReadMs)
while ((Get-Date) -lt $end) {
    if ($p.BytesToRead -gt 0) {
        $buf = New-Object byte[] $p.BytesToRead
        $n = $p.Read($buf, 0, $p.BytesToRead)
        $hex = ($buf[0..($n - 1)] | ForEach-Object { $_.ToString("X2") }) -join ""
        "leido ($n): $hex"
    }
    Start-Sleep -Milliseconds 50
}
$p.Close()
