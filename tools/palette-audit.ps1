<#
Lee una captura del telefono y dice que colores hay en ella (la paleta de la app se
auditia sobre pixels, no sobre el codigo: la tarjeta, el anillo, la status bar y el
speedometro se ven en la pantalla, y la pregunta es que color llega de verdad).

-palette-audit.ps1 -Png tmp\field\...\screens\phone.png
-palette-audit.ps1 -Png <png> -Top 24          los N colores mas frecuentes
-palette-audit.ps1 -Png <png> -Check           la paleta de Color.kt, con el pixel que
                                              la representa y su distancia

La paleta objetivo esta en la lista de abajo (los mismos valores que
ui/theme/Color.kt). Se lee la distancia RGB maxima (0..255 por canal); con -Tol se
dice cuanto admitimos de deriva (los gradientes, la sombra del mapa y el alpha sobre
el mapa dan derivas pequenas; un color de Google da una distancia grande).

Sale por stdout, solo ASCII. Salida 1 si un color de la paleta no aparece.
#>
param(
    [string]$Png = '',
    [int]$Top = 20,
    [int]$Tol = 26,
    [switch]$Check,
    [string]$Locate = '',
    [string]$Crop = '',
    [string]$Out = ''
)

if (-not $Png) { Write-Host 'falta -Png'; exit 2 }
if (-not (Test-Path $Png)) { Write-Host "no existe la captura: $Png"; exit 2 }

Add-Type -AssemblyName System.Drawing
$bmp = New-Object System.Drawing.Bitmap($Png)
$rect = New-Object System.Drawing.Rectangle(0, 0, $bmp.Width, $bmp.Height)
$bmpWidth = $bmp.Width
$bmpHeight = $bmp.Height
if ($Crop) {
    $cp = $Crop.Split(','); $x0 = [int]$cp[0]; $y0 = [int]$cp[1]; $x1 = [int]$cp[2]; $y1 = [int]$cp[3]
    $w = $x1 - $x0 + 1; $h = $y1 - $y0 + 1
    $new = New-Object System.Drawing.Bitmap($w, $h)
    $gg = [System.Drawing.Graphics]::FromImage($new)
    $gg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
    $gg.DrawImageUnscaled($bmp, -$x0, -$y0)
    $gg.Dispose()
    if (-not $Out) { $Out = 'tmp/crop.png' }
    $new.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
    $new.Dispose()
    $bmp.Dispose()
    Write-Host ("recortado {0} x {1} -> {2}" -f $w, $h, $Out)
    exit 0
}
$fmt = [System.Drawing.Imaging.PixelFormat]::Format32bppArgb
$data = $bmp.LockBits($rect, [System.Drawing.Imaging.ImageLockMode]::ReadOnly, $fmt)
$stride = $data.Stride
$size = $stride * $bmp.Height
$bytes = New-Object byte[] $size
[System.Runtime.InteropServices.Marshal]::Copy($data.Scan0, $bytes, 0, $size)
$bmp.UnlockBits($data)
$bmp.Dispose()

# Format32bppArgb es BGRA en memoria: bytes[i]=B, [i+1]=G, [i+2]=R
$counts = @{}
for ($y = 0; $y -lt $bmpHeight; $y++) {
    $row = $y * $stride
    for ($x = 0; $x -lt $bmpWidth; $x++) {
        $p = $row + $x * 4
        $key = '{0:X2}{1:X2}{2:X2}' -f $bytes[$p + 2], $bytes[$p + 1], $bytes[$p]
        if ($counts.ContainsKey($key)) { $counts[$key] += 1 } else { $counts[$key] = 1 }
    }
}
$npix = $bmpWidth * $bmpHeight

$sorted = $counts.GetEnumerator() | Sort-Object -Property Value -Descending
$shown = 0
foreach ($e in $sorted) {
    if ($shown -ge $Top) { break }
    Write-Host ("#{0}  {1} px  ({2:N1} %)" -f $e.Key, $e.Value, (100.0 * $e.Value / $npix))
    $shown += 1
}

# La paleta de la app (los mismos hex que ui/theme/Color.kt)
$pal = @(
    @('accent cyan #00BEF3',      '00BEF3'),
    @('warn yellow #FFFF00',      'FFFF00'),
    @('brown #977D66',            '977D66'),
    @('brown dark #503321',       '503321'),
    @('panel gray #222222',       '222222'),
    @('white #FFFFFF',            'FFFFFF'),
    @('ink #EEE',                 'EEEEEE'),
    @('disabled gray #6E6E6E',    '6E6E6E'),
    @('night card #222222 @80',   '1B1B1B'),
    @('day card #7000 (47% blk)', '737373'),
    @('near-black ink #0B1B24',   '0B1B24')
)

function Nearest($hex) {
    $r = [Convert]::ToInt32($hex.Substring(0, 2), 16)
    $g = [Convert]::ToInt32($hex.Substring(2, 2), 16)
    $b = [Convert]::ToInt32($hex.Substring(4, 2), 16)
    $best = 999; $bestKey = ''
    foreach ($k in $counts.Keys) {
        $d = [Math]::Abs([Convert]::ToInt32($k.Substring(0, 2), 16) - $r)
        if ([Math]::Abs([Convert]::ToInt32($k.Substring(2, 2), 16) - $g) -gt $d) {
            $d = [Math]::Abs([Convert]::ToInt32($k.Substring(2, 2), 16) - $g)
        }
        if ([Math]::Abs([Convert]::ToInt32($k.Substring(4, 2), 16) - $b) -gt $d) {
            $d = [Math]::Abs([Convert]::ToInt32($k.Substring(4, 2), 16) - $b)
        }
        if ($d -lt $best) { $best = $d; $bestKey = $k }
    }
    return @($best, $bestKey)
}

if ($Locate) {
    $hr = $Locate.Substring(0, 2); $hg = $Locate.Substring(2, 2); $hb = $Locate.Substring(4, 2)
    $lo = [Math]::Max(0, [Convert]::ToInt32($hr, 16) - $Tol); $hi = [Math]::Min(255, [Convert]::ToInt32($hr, 16) + $Tol)
    $lo2 = [Math]::Max(0, [Convert]::ToInt32($hg, 16) - $Tol); $hi2 = [Math]::Min(255, [Convert]::ToInt32($hg, 16) + $Tol)
    $lo3 = [Math]::Max(0, [Convert]::ToInt32($hb, 16) - $Tol); $hi3 = [Math]::Min(255, [Convert]::ToInt32($hb, 16) + $Tol)
    $minx = 99999; $miny = 99999; $maxx = -1; $maxy = -1; $cnt = 0
    for ($y = 0; $y -lt $bmpHeight; $y++) {
        $row = $y * $stride
        for ($x = 0; $x -lt $bmpWidth; $x++) {
            $p = $row + $x * 4
            $r = $bytes[$p + 2]; $g = $bytes[$p + 1]; $b = $bytes[$p]
            if ($r -ge $lo -and $r -le $hi -and $g -ge $lo2 -and $g -le $hi2 -and $b -ge $lo3 -and $b -le $hi3) {
                $cnt += 1
                if ($x -lt $minx) { $minx = $x }; if ($x -gt $maxx) { $maxx = $x }
                if ($y -lt $miny) { $miny = $y }; if ($y -gt $maxy) { $maxy = $y }
            }
        }
    }
    Write-Host ("buscado #{0}: {1} px, caja [{2},{3}][{4},{5}] ({6} x {7} px)" -f $Locate, $cnt, $minx, $miny, $maxx, $maxy, ($maxx - $minx + 1), ($maxy - $miny + 1))
    exit 0
}

if ($Check) {
    Write-Host ''
    Write-Host 'la paleta, contra la captura (distancia RGB maxima, tol ' + $Tol + '):'
    $missing = 0
    foreach ($p in $pal) {
        $d = Nearest $p[1]
        $ok = if ($d[0] -le $Tol) { 'OK' } else { 'NO' }
        if ($d[0] -gt $Tol) { $missing += 1 }
        Write-Host ("  {0,-28} mejor #{1}  dist {2,3}  {3}" -f $p[0], $d[1], $d[0], $ok)
    }
    Write-Host ("faltan {0} color(es) de la paleta" -f $missing)
    if ($missing -gt 0) { exit 1 }
    exit 0
}
exit 0
