param(
    [switch]$Restore,
    [switch]$Empty
)

$ErrorActionPreference = "Stop"

if ($Restore) {
    & (Join-Path $PSScriptRoot "seed-dev-library.ps1") -BackupName ".screenshot-backup" -Restore
}
elseif ($Empty) {
    & (Join-Path $PSScriptRoot "seed-dev-library.ps1") -BackupName ".screenshot-backup" -Empty
}
else {
    & (Join-Path $PSScriptRoot "seed-dev-library.ps1") -BackupName ".screenshot-backup"
}
