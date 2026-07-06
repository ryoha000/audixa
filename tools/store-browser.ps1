param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("login", "snapshot", "inspect-idb", "summarize-purchases", "export-audio", "download-audio")]
    [string]$Command,

    [Parameter(Mandatory = $true)]
    [ValidateSet("dlsite", "dmm")]
    [string]$Provider,

    [string]$Url,

    [switch]$AllowMedia,

    [int]$MinDelayMs = 1000,

    [int]$Limit = -1,

    [switch]$Force
)

$root = Split-Path -Parent $PSScriptRoot
$arguments = @("tools/store-browser.mjs", $Command, $Provider)
if (-not [string]::IsNullOrWhiteSpace($Url)) {
    $arguments += $Url
}
if ($AllowMedia) {
    $arguments += "--allow-media"
}
if ($Limit -ge 0) {
    $arguments += "--limit=$Limit"
}
if ($Force) {
    $arguments += "--force"
}
$arguments += "--min-delay-ms=$([Math]::Max(1000, $MinDelayMs))"

Push-Location $root
try {
    node @arguments
}
finally {
    Pop-Location
}
