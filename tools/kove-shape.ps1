<#
.kove-shape.ps1 -Png <png> -Color 'FFFF00'

Dice la **forma** que un color tiene de verdad en una captura: no "hay un 12 % de amarillo",
sino "el amarillo es una franja vertical de 16 px" o "es un relleno de 600 x 515". La pregunta
que se hizo en la calle: la linea de navegacion se ve como un poligono amarillo. Un poligono
relleno tiene filas continuas y densidad alta dentro de su caja; una linea tiene filas cortas y
la caja es larga y estrecha.

-Color: hex sin '#'. -Tol: deriva RGB por canal. -Rows/-Cols: paso de las filas/columnas.
-Span: umbral de px en una fila para llamarla "rellena".

Sale por stdout, solo ASCII.
#>
param(
    [string]$Png = '',
    [string]$Color = 'FFFF00',
    [int]$Tol = 14,
    [int]$Rows = 16,
    [int]$Cols = 16,
    [int]$Span = 24
)

if (-not $Png) { Write-Host 'falta -Png'; exit 2 }
if (-not (Test-Path $Png)) { Write-Host "no existe la captura: $Png"; exit 2 }

Add-Type -AssemblyName System.Drawing
$bmp = New-Object System.Drawing.Bitmap($Png)
$w = $bmp.Width; $h = $bmp.Height

$hr = $Color.Substring(0, 2); $hg = $Color.Substring(2, 2); $hb = $Color.Substring(4, 2)
$loR = [Math]::Max(0, [Convert]::ToInt32($hr, 16) - $Tol); $hiR = [Math]::Min(255, [Convert]::ToInt32($hr, 16) + $Tol)
$loG = [Math]::Max(0, [Convert]::ToInt32($hg, 16) - $Tol); $hiG = [Math]::Min(255, [Convert]::ToInt32($hg, 16) + $Tol)
$loB = [Math]::Max(0, [Convert]::ToInt32($hb, 16) - $Tol); $hiB = [Math]::Min(255, [Convert]::ToInt32($hb, 16) + $Tol)

function Hit($x, $y) {
    $c = $bmp.GetPixel($x, $y)
    return ($c.R -ge $loR -and $c.R -le $hiR -and $c.G -ge $loG -and $c.G -le $hiG -and $c.B -ge $loB -and $c.B -le $hiB)
}

$total = 0
$fillRows = 0
$thinRows = 0
$emptyRows = 0
Write-Host ("perfil de #{0} en {1}x{2} (tol {3})" -f $Color, $w, $h, $Tol)
for ($y = 0; $y -lt $h; $y += $Rows) {
    $minx = -1; $maxx = -1; $cnt = 0
    for ($x = 0; $x -lt $w; $x++) {
        if (Hit $x $y) {
            $cnt += 1
            if ($minx -lt 0) { $minx = $x }
            $maxx = $x
        }
    }
    $total += $cnt
    if ($cnt -eq 0) {
        $emptyRows += 1
        Write-Host ("fila {0,4}  vacia" -f $y)
    } elseif ($cnt -ge $Span) {
        $fillRows += 1
        Write-Host ("fila {0,4}  rellena  x {1,4}..{2,4}  {3,4} px" -f $y, $minx, $maxx, $cnt)
    } else {
        $thinRows += 1
        Write-Host ("fila {0,4}  fina    x {1,4}..{2,4}  {3,4} px" -f $y, $minx, $maxx, $cnt)
    }
}

$fillCols = 0
$thinCols = 0
for ($x = 0; $x -lt $w; $x += $Cols) {
    $miny = -1; $maxy = -1; $cnt = 0
    for ($y = 0; $y -lt $h; $y++) {
        if (Hit $x $y) {
            $cnt += 1
            if ($miny -lt 0) { $miny = $y }
            $maxy = $y
        }
    }
    if ($cnt -ge $Span) {
        $fillCols += 1
        Write-Host ("col {0,4}  rellena  y {1,4}..{2,4}  {3,4} px" -f $x, $miny, $maxy, $cnt)
    } elseif ($cnt -gt 0) {
        $thinCols += 1
        Write-Host ("col {0,4}  fina    y {1,4}..{2,4}  {3,4} px" -f $x, $miny, $maxy, $cnt)
    }
}

Write-Host ("filas: vacias {0}  finas {1}  rellenas {2} (muestra cada {3} px)" -f $emptyRows, $thinRows, $fillRows, $Rows)
Write-Host ("columnas: finas {0}  rellenas {1} (muestra cada {2} px)" -f $thinCols, $fillCols, $Cols)
