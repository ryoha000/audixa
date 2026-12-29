[CmdletBinding()]
param(
    [ValidateSet("x64", "ARM64", "x86")]
    [string]$Platform = $(if ($env:PROCESSOR_ARCHITECTURE -eq "AMD64") { "x64" } else { $env:PROCESSOR_ARCHITECTURE }),
    [string]$StoreToolsRoot
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "..")).Path
$project = Join-Path $root "apps\desktop\Audixa.Desktop.csproj"
if ($StoreToolsRoot) {
    $StoreToolsRoot = (Resolve-Path -LiteralPath $StoreToolsRoot).Path
    foreach ($tool in @("tools\store-browser.ps1", "tools\store-browser.mjs")) {
        if (-not (Test-Path -LiteralPath (Join-Path $StoreToolsRoot $tool) -PathType Leaf)) {
            throw "Cannot find $tool under $StoreToolsRoot."
        }
    }
} else {
    $StoreToolsRoot = $root
}
[xml]$manifest = Get-Content -LiteralPath (Join-Path $root "apps\desktop\Package.appxmanifest") -Raw
$name = [string]$manifest.Package.Identity.Name
if ($name -notmatch '^[a-zA-Z0-9.-]{3,50}$' -or $name -notmatch '[a-zA-Z0-9]') {
    throw "Invalid Audixa package identity."
}

# This is a per-user loose package. Never install a certificate or enable Developer Mode here.
$settings = "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\AppModelUnlock"
$developerMode = Get-ItemPropertyValue -Path $settings -Name AllowDevelopmentWithoutDevLicense -ErrorAction SilentlyContinue
if ($developerMode -ne 1) {
    throw "This install requires Windows Developer Mode to be enabled already. No settings were changed."
}

function Get-UpdatableAudixaPackage {
    $package = Get-AppxPackage -Name $name
    if ($package) {
        if (-not $package.IsDevelopmentMode -or $package.Publisher -ne $manifest.Package.Identity.Publisher) {
            throw "An incompatible Audixa package is registered. It has not been replaced."
        }
        $running = Get-Process -Name "Audixa.Desktop" -ErrorAction SilentlyContinue |
            Where-Object { $_.Path -and (Split-Path -Parent $_.Path) -eq $package.InstallLocation }
        if ($running) {
            throw "Audixa is running. Finish any import or sync and close the app before updating."
        }
    }
    return $package
}

$null = Get-UpdatableAudixaPackage
Write-Host "Building Audixa Desktop (Release, $Platform)..."
dotnet build $project -c Release "-p:Platform=$Platform"
if ($LASTEXITCODE -ne 0) {
    throw "Desktop build failed (dotnet exit code $LASTEXITCODE)."
}

# Check again in case the app was opened while building.
$current = Get-UpdatableAudixaPackage
# Alternate between managed folders, keeping the installed files intact during the build.
$installRoot = Join-Path $env:LOCALAPPDATA "Programs\Audixa"
$base = Join-Path $installRoot $name
foreach ($folder in @($installRoot, $base)) {
    if ((Test-Path -LiteralPath $folder) -and
        ((Get-Item -LiteralPath $folder -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Refusing to update through a redirected install folder: $folder"
    }
}
$slot = if ($current -and $current.InstallLocation -eq (Join-Path $base "A")) { "B" } else { "A" }
$layout = Join-Path $base $slot
$marker = Join-Path $layout "audixa-repository.txt"
if (Test-Path -LiteralPath $layout) {
    $directory = Get-Item -LiteralPath $layout -Force
    if (-not $directory.PSIsContainer -or $directory.FullName -ne [IO.Path]::GetFullPath($layout) -or
        $directory.Parent.FullName -ne [IO.Path]::GetFullPath($base) -or
        ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        -not (Test-Path -LiteralPath $marker -PathType Leaf)) {
        throw "The inactive install folder is not an Audixa-managed directory: $layout"
    }
    Remove-Item -LiteralPath $directory.FullName -Recurse -Force
}
New-Item -Path $layout -ItemType Directory -Force | Out-Null
[IO.File]::WriteAllText($marker, $StoreToolsRoot)

Push-Location $root
try {
    Write-Host "Registering Audixa Desktop for the current user..."
    dotnet run --no-build --project $project -c Release "-p:Platform=$Platform" "-p:WinAppLooseLayoutPath=$layout/" -p:WinAppRunNoLaunch=true
    if ($LASTEXITCODE -ne 0) {
        throw "Desktop package registration failed (dotnet exit code $LASTEXITCODE)."
    }

    $installed = Get-AppxPackage -Name $name
    if (-not $installed -or $installed.InstallLocation -ne $layout -or
        $installed.Status -ne "Ok" -or -not (Test-Path -LiteralPath (Join-Path $layout "Audixa.Desktop.exe"))) {
        throw "Windows did not register the expected Audixa build at $layout."
    }

    [IO.File]::WriteAllText($marker, $StoreToolsRoot)
    Write-Host "Installed Audixa Desktop. Open Audixa from the Start menu."
    Write-Host "Location: $layout"
    if (-not (Test-Path -LiteralPath (Join-Path $StoreToolsRoot "node_modules\playwright\package.json") -PathType Leaf)) {
        Write-Warning "For DMM/DLsite integration, run npm install in $StoreToolsRoot."
    }
}
finally {
    Pop-Location
}
