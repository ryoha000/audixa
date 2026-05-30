param(
    [switch]$Launch,
    [int]$TimeoutSeconds = 20
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path "$PSScriptRoot\.."
$projectPath = Join-Path $repoRoot "apps\desktop\Audixa.Desktop.csproj"
$arch = $env:PROCESSOR_ARCHITECTURE
$platform = if ($arch -eq "AMD64") { "x64" } else { $arch }

function Stop-AudixaDesktopProcesses {
    $processes = @(Get-Process Audixa.Desktop -ErrorAction SilentlyContinue)
    if ($processes.Count -eq 0) {
        return
    }

    foreach ($process in $processes | Where-Object { $_.MainWindowHandle -ne 0 }) {
        $null = $process.CloseMainWindow()
    }

    $deadline = (Get-Date).AddSeconds(5)
    do {
        $remaining = @(Get-Process Audixa.Desktop -ErrorAction SilentlyContinue)
        if ($remaining.Count -eq 0) {
            return
        }

        Start-Sleep -Milliseconds 200
    } while ((Get-Date) -lt $deadline)

    Get-Process Audixa.Desktop -ErrorAction SilentlyContinue |
        Stop-Process -Force

    $forceDeadline = (Get-Date).AddSeconds(5)
    do {
        $remaining = @(Get-Process Audixa.Desktop -ErrorAction SilentlyContinue)
        if ($remaining.Count -eq 0) {
            return
        }

        Start-Sleep -Milliseconds 200
    } while ((Get-Date) -lt $forceDeadline)
}

if ($Launch) {
    Stop-AudixaDesktopProcesses

    Start-Process -FilePath "dotnet" -ArgumentList @(
        "run",
        "--project",
        $projectPath,
        "-p:Platform=$platform"
    ) | Out-Null
}

$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$appProcess = $null
do {
    $appProcess = Get-Process Audixa.Desktop -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } |
        Select-Object -First 1

    if ($appProcess -or -not $Launch) {
        break
    }

    Start-Sleep -Milliseconds 500
} while ((Get-Date) -lt $deadline)

$cdVolumes = Get-Volume -ErrorAction SilentlyContinue |
    Where-Object { $_.DriveType -eq "CD-ROM" } |
    Select-Object DriveLetter, DriveType, FileSystemLabel, OperationalStatus

if ($appProcess) {
    [pscustomobject]@{
        Status = "RunningWithWindow"
        ProcessId = $appProcess.Id
        MainWindowTitle = $appProcess.MainWindowTitle
        MainWindowHandle = $appProcess.MainWindowHandle
        Path = $appProcess.Path
        CdVolumes = $cdVolumes
    } | Format-List
    exit 0
}

$headlessProcesses = Get-Process Audixa.Desktop -ErrorAction SilentlyContinue
if ($headlessProcesses) {
    [pscustomobject]@{
        Status = "RunningWithoutMainWindow"
        Processes = $headlessProcesses | Select-Object Id, MainWindowTitle, MainWindowHandle, Path
        CdVolumes = $cdVolumes
    } | Format-List
    exit 2
}

[pscustomobject]@{
    Status = "NotRunning"
    CdVolumes = $cdVolumes
} | Format-List
exit 3
