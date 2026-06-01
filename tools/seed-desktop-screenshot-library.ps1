param(
    [switch]$Restore
)

$ErrorActionPreference = "Stop"

$arguments = @("-BackupName", ".screenshot-backup")
if ($Restore) {
    $arguments += "-Restore"
}

& (Join-Path $PSScriptRoot "seed-dev-library.ps1") @arguments
