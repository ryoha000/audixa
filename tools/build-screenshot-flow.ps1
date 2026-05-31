param(
    [Parameter(Mandatory = $true)]
    [string]$InputDirectory,

    [Parameter(Mandatory = $true)]
    [string]$OutputPath,

    [string[]]$Images = @(),

    [ValidateSet("Horizontal", "Vertical")]
    [string]$Direction = "Horizontal",

    [int]$Gap = 24,
    [int]$Padding = 24,
    [string]$Background = "#F5F7F8"
)

$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Drawing

function Convert-HexColor {
    param([string]$Hex)

    $value = $Hex.TrimStart("#")
    if ($value.Length -ne 6) {
        throw "Background must be a 6-digit hex color."
    }

    return [System.Drawing.Color]::FromArgb(
        [Convert]::ToInt32($value.Substring(0, 2), 16),
        [Convert]::ToInt32($value.Substring(2, 2), 16),
        [Convert]::ToInt32($value.Substring(4, 2), 16)
    )
}

$resolvedInput = Resolve-Path $InputDirectory
if ($Images.Count -eq 0) {
    $Images = Get-ChildItem -LiteralPath $resolvedInput -File |
        Where-Object { $_.Extension -in @(".png", ".jpg", ".jpeg", ".webp") } |
        Sort-Object Name |
        Select-Object -ExpandProperty Name
}
elseif ($Images.Count -eq 1 -and $Images[0].Contains(",")) {
    $Images = $Images[0].Split(",", [StringSplitOptions]::RemoveEmptyEntries) |
        ForEach-Object { $_.Trim() }
}

if ($Images.Count -eq 0) {
    throw "No images were provided or found in $resolvedInput."
}

$bitmaps = New-Object System.Collections.Generic.List[System.Drawing.Bitmap]
try {
    foreach ($image in $Images) {
        $imagePath = Join-Path $resolvedInput $image
        if (-not (Test-Path -LiteralPath $imagePath)) {
            throw "Image not found: $imagePath"
        }

        $loaded = [System.Drawing.Image]::FromFile($imagePath)
        try {
            $bitmaps.Add([System.Drawing.Bitmap]::new($loaded))
        }
        finally {
            $loaded.Dispose()
        }
    }

    if ($Direction -eq "Horizontal") {
        $contentWidth = (($bitmaps | Measure-Object -Property Width -Sum).Sum) + ($Gap * ($bitmaps.Count - 1))
        $contentHeight = ($bitmaps | Measure-Object -Property Height -Maximum).Maximum
    }
    else {
        $contentWidth = ($bitmaps | Measure-Object -Property Width -Maximum).Maximum
        $contentHeight = (($bitmaps | Measure-Object -Property Height -Sum).Sum) + ($Gap * ($bitmaps.Count - 1))
    }

    $canvasWidth = [int]($contentWidth + ($Padding * 2))
    $canvasHeight = [int]($contentHeight + ($Padding * 2))
    $canvas = [System.Drawing.Bitmap]::new($canvasWidth, $canvasHeight)
    try {
        $graphics = [System.Drawing.Graphics]::FromImage($canvas)
        try {
            $graphics.Clear((Convert-HexColor $Background))
            $graphics.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality

            $x = $Padding
            $y = $Padding
            foreach ($bitmap in $bitmaps) {
                if ($Direction -eq "Horizontal") {
                    $drawY = $Padding + [int](($contentHeight - $bitmap.Height) / 2)
                    $graphics.DrawImage($bitmap, $x, $drawY, $bitmap.Width, $bitmap.Height)
                    $x += $bitmap.Width + $Gap
                }
                else {
                    $drawX = $Padding + [int](($contentWidth - $bitmap.Width) / 2)
                    $graphics.DrawImage($bitmap, $drawX, $y, $bitmap.Width, $bitmap.Height)
                    $y += $bitmap.Height + $Gap
                }
            }
        }
        finally {
            $graphics.Dispose()
        }

        $outputFullPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
        $outputDirectory = Split-Path -Parent $outputFullPath
        New-Item -ItemType Directory -Force -Path $outputDirectory | Out-Null
        $canvas.Save($outputFullPath, [System.Drawing.Imaging.ImageFormat]::Png)
    }
    finally {
        $canvas.Dispose()
    }
}
finally {
    foreach ($bitmap in $bitmaps) {
        $bitmap.Dispose()
    }
}

[pscustomobject]@{
    OutputPath = $outputFullPath
    Images = $Images
    Direction = $Direction
    Width = $canvasWidth
    Height = $canvasHeight
}
