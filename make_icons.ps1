#requires -version 5.1
# Generate Qingcheng launcher icons from icon_source.png using System.Drawing.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$source = Join-Path $root 'icon_source.png'
if (-not (Test-Path $source)) { throw "icon_source.png not found: $source" }

$sizes = [ordered]@{ 'mdpi' = 48; 'hdpi' = 72; 'xhdpi' = 96; 'xxhdpi' = 144; 'xxxhdpi' = 192 }

function RoundedPath([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $p = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    $p
}

function New-Graphics([int]$px) {
    $bmp = [System.Drawing.Bitmap]::new($px, $px, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)
    @($bmp, $g)
}

$img = [System.Drawing.Image]::FromFile($source)
$side = [Math]::Min($img.Width, $img.Height)
$srcRect = [System.Drawing.RectangleF]::new(
    [single](($img.Width - $side) / 2.0),
    [single](($img.Height - $side) / 2.0),
    [single]$side, [single]$side)

function New-LauncherIcon([int]$size, [string]$outPath) {
    $ss = 4
    $px = $size * $ss
    $parts = New-Graphics $px
    $bmp = $parts[0]; $g = $parts[1]

    $pad = [single]($px * 0.018)
    $rect = [single]($px - 2 * $pad)
    $path = RoundedPath $pad $pad $rect $rect ([single]($px * 0.225))

    $state = $g.Save()
    $g.SetClip($path)
    $dest = [System.Drawing.RectangleF]::new(0, 0, $px, $px)
    $g.DrawImage($img, $dest, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
    $g.Restore($state)

    $pen = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(90, 230, 220, 255),
        [single][Math]::Max(1.0, $px * 0.007))
    $g.DrawPath($pen, $path)
    $pen.Dispose()
    $path.Dispose()

    $final = [System.Drawing.Bitmap]::new($size, $size,
        [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $fg = [System.Drawing.Graphics]::FromImage($final)
    $fg.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $fg.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $fg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $fg.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $fg.Clear([System.Drawing.Color]::Transparent)
    $fg.DrawImage($bmp, 0, 0, $size, $size)
    $fg.Dispose()

    $final.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $final.Dispose()
    $g.Dispose(); $bmp.Dispose()
}

function New-AdaptiveForeground([string]$outPath) {
    $px = 432
    $parts = New-Graphics $px
    $bmp = $parts[0]; $g = $parts[1]

    # Adaptive icon safe zone: photo occupies the inner ~70%.
    $imgSide = [single]($px * 0.70)
    $off = [single](($px - $imgSide) / 2.0)
    $path = RoundedPath $off $off $imgSide $imgSide ([single]($imgSide * 0.20))

    $state = $g.Save()
    $g.SetClip($path)
    $dest = [System.Drawing.RectangleF]::new($off, $off, $imgSide, $imgSide)
    $g.DrawImage($img, $dest, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
    $g.Restore($state)

    $pen = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(110, 240, 230, 255),
        [single][Math]::Max(1.0, $px * 0.006))
    $g.DrawPath($pen, $path)
    $pen.Dispose()
    $path.Dispose()

    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
}

function New-Avatar([string]$outPath) {
    $px = 256
    $parts = New-Graphics $px
    $bmp = $parts[0]; $g = $parts[1]

    $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $path.AddEllipse(0, 0, $px, $px)

    $state = $g.Save()
    $g.SetClip($path)
    $dest = [System.Drawing.RectangleF]::new(0, 0, $px, $px)
    $g.DrawImage($img, $dest, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
    $g.Restore($state)

    $pen = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(120, 240, 230, 255),
        [single]($px * 0.012))
    $g.DrawEllipse($pen, [single]($px * 0.006), [single]($px * 0.006),
        [single]($px * 0.988), [single]($px * 0.988))
    $pen.Dispose()
    $path.Dispose()

    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
}

foreach ($bucket in $sizes.Keys) {
    $dir = Join-Path $root "res\mipmap-$bucket"
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    New-LauncherIcon $sizes[$bucket] (Join-Path $dir 'ic_launcher.png')
    Write-Host "icon  $bucket  $($sizes[$bucket])px"
}

$nodpi = Join-Path $root 'res\drawable-nodpi'
New-Item -ItemType Directory -Force -Path $nodpi | Out-Null
New-AdaptiveForeground (Join-Path $nodpi 'ic_launcher_foreground.png')
New-Avatar (Join-Path $nodpi 'ic_avatar.png')

$img.Dispose()
Write-Host 'Qingcheng icons generated.'
