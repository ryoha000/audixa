param(
    [string]$OutputDirectory = "docs\screenshots\desktop\screens",
    [string]$FileName = "001-library.png",
    [int]$Width = 1280,
    [int]$Height = 900,
    [int]$X = 80,
    [int]$Y = 80,
    [int]$TimeoutSeconds = 40,
    [ValidateSet("None", "WaitForLibrary", "PlayFirstRelease", "OpenSettings", "OpenAutoplaySettings", "OpenImportNoDisc", "OpenFileImportChoice", "OpenEditMetadata", "OpenWorkBookmarks", "OpenDeleteConfirmation", "OpenDeleteWithLocalAssets", "ConfirmDelete")]
    [string]$Action = "None",
    [switch]$NoBuild,
    [switch]$NoLaunch
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path "$PSScriptRoot\.."
$projectPath = Join-Path $repoRoot "apps\desktop\Audixa.Desktop.csproj"
$outputPath = Join-Path (Join-Path $repoRoot $OutputDirectory) $FileName
$arch = $env:PROCESSOR_ARCHITECTURE
$platform = if ($arch -eq "AMD64") { "x64" } else { $arch }

Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;

public static class AudixaWin32 {
    [StructLayout(LayoutKind.Sequential)]
    public struct RECT {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    [DllImport("user32.dll")]
    public static extern bool SetForegroundWindow(IntPtr hWnd);

    [DllImport("user32.dll")]
    public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [DllImport("user32.dll")]
    public static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);

    [DllImport("dwmapi.dll")]
    public static extern int DwmGetWindowAttribute(IntPtr hwnd, int dwAttribute, out RECT pvAttribute, int cbAttribute);

    [DllImport("user32.dll")]
    public static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);

    [DllImport("user32.dll")]
    public static extern bool SetCursorPos(int X, int Y);

    [DllImport("user32.dll")]
    public static extern void mouse_event(uint dwFlags, uint dx, uint dy, uint dwData, UIntPtr dwExtraInfo);

    [DllImport("user32.dll")]
    public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
}
"@

function Activate-AudixaWindow {
    param([System.Diagnostics.Process]$Process)

    try {
        $shell = New-Object -ComObject WScript.Shell
        $null = $shell.AppActivate($Process.Id)
    }
    catch {
        # Fall back to the Win32 calls already used below.
    }
}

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
        if (-not (Get-Process Audixa.Desktop -ErrorAction SilentlyContinue)) {
            return
        }

        Start-Sleep -Milliseconds 200
    } while ((Get-Date) -lt $deadline)

    Get-Process Audixa.Desktop -ErrorAction SilentlyContinue | Stop-Process -Force
}

function Get-AudixaWindowProcess {
    Get-Process Audixa.Desktop -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowHandle -ne 0 } |
        Select-Object -First 1
}

function Invoke-LeftClick {
    param([int]$ScreenX, [int]$ScreenY)

    $null = [AudixaWin32]::SetCursorPos($ScreenX, $ScreenY)
    Start-Sleep -Milliseconds 100
    [AudixaWin32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)
    [AudixaWin32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)
}

function Invoke-RightClick {
    param([int]$ScreenX, [int]$ScreenY)

    $null = [AudixaWin32]::SetCursorPos($ScreenX, $ScreenY)
    Start-Sleep -Milliseconds 100
    [AudixaWin32]::mouse_event(0x0008, 0, 0, 0, [UIntPtr]::Zero)
    [AudixaWin32]::mouse_event(0x0010, 0, 0, 0, [UIntPtr]::Zero)
}

function Send-Key {
    param([byte]$VirtualKey)

    [AudixaWin32]::keybd_event($VirtualKey, 0, 0, [UIntPtr]::Zero)
    [AudixaWin32]::keybd_event($VirtualKey, 0, 0x0002, [UIntPtr]::Zero)
}

if (-not $NoBuild) {
    dotnet build $projectPath -c Debug "-p:Platform=$platform"
}

if (-not $NoLaunch) {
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
    $appProcess = Get-AudixaWindowProcess
    if ($appProcess) {
        break
    }

    Start-Sleep -Milliseconds 500
} while ((Get-Date) -lt $deadline)

if (-not $appProcess) {
    throw "Audixa.Desktop did not expose a main window within $TimeoutSeconds seconds."
}

$handle = $appProcess.MainWindowHandle
$null = [AudixaWin32]::ShowWindow($handle, 9)
$null = [AudixaWin32]::SetWindowPos($handle, [IntPtr]::Zero, $X, $Y, $Width, $Height, 0x0040)
Activate-AudixaWindow -Process $appProcess
$null = [AudixaWin32]::SetForegroundWindow($handle)
$null = [AudixaWin32]::SetWindowPos($handle, [IntPtr]::new(-1), $X, $Y, $Width, $Height, 0x0040)
Start-Sleep -Milliseconds 1200

$rect = New-Object AudixaWin32+RECT
$dwmResult = [AudixaWin32]::DwmGetWindowAttribute($handle, 9, [ref]$rect, [Runtime.InteropServices.Marshal]::SizeOf([type][AudixaWin32+RECT]))
if ($dwmResult -ne 0) {
    $null = [AudixaWin32]::GetWindowRect($handle, [ref]$rect)
}

$captureWidth = $rect.Right - $rect.Left
$captureHeight = $rect.Bottom - $rect.Top
if ($captureWidth -le 0 -or $captureHeight -le 0) {
    throw "Could not determine Audixa.Desktop window bounds."
}

if ($Action -ne "None") {
    switch ($Action) {
        "WaitForLibrary" {
            Start-Sleep -Milliseconds 8000
        }
        "PlayFirstRelease" {
            Invoke-LeftClick -ScreenX ($rect.Left + 744) -ScreenY ($rect.Top + 852)
            Start-Sleep -Milliseconds 1800
        }
        "OpenSettings" {
            Invoke-LeftClick -ScreenX ($rect.Left + 76) -ScreenY ($rect.Top + 790)
            Start-Sleep -Milliseconds 900
        }
        "OpenAutoplaySettings" {
            Invoke-LeftClick -ScreenX ($rect.Left + 76) -ScreenY ($rect.Top + 790)
            Start-Sleep -Milliseconds 900
        }
        "OpenImportNoDisc" {
            Invoke-LeftClick -ScreenX ($rect.Left + 96) -ScreenY ($rect.Top + 181)
            Start-Sleep -Milliseconds 1400
        }
        "OpenFileImportChoice" {
            Invoke-LeftClick -ScreenX ($rect.Left + 111) -ScreenY ($rect.Top + 216)
            Start-Sleep -Milliseconds 900
        }
        "OpenEditMetadata" {
            Invoke-RightClick -ScreenX ($rect.Left + 342) -ScreenY ($rect.Top + 178)
            Start-Sleep -Milliseconds 500
            Send-Key -VirtualKey 0x0D
            Start-Sleep -Milliseconds 900
        }
        "OpenWorkBookmarks" {
            Invoke-LeftClick -ScreenX ($rect.Left + 1130) -ScreenY ($rect.Top + 394)
            Start-Sleep -Milliseconds 900
        }
        "OpenDeleteConfirmation" {
            Invoke-RightClick -ScreenX ($rect.Left + 342) -ScreenY ($rect.Top + 178)
            Start-Sleep -Milliseconds 500
            Send-Key -VirtualKey 0x28
            Start-Sleep -Milliseconds 100
            Send-Key -VirtualKey 0x0D
            Start-Sleep -Milliseconds 900
        }
        "OpenDeleteWithLocalAssets" {
            Invoke-RightClick -ScreenX ($rect.Left + 342) -ScreenY ($rect.Top + 178)
            Start-Sleep -Milliseconds 500
            Send-Key -VirtualKey 0x28
            Start-Sleep -Milliseconds 100
            Send-Key -VirtualKey 0x0D
            Start-Sleep -Milliseconds 700
            Invoke-LeftClick -ScreenX ($rect.Left + 507) -ScreenY ($rect.Top + 482)
            Start-Sleep -Milliseconds 500
        }
        "ConfirmDelete" {
            Invoke-RightClick -ScreenX ($rect.Left + 342) -ScreenY ($rect.Top + 178)
            Start-Sleep -Milliseconds 500
            Send-Key -VirtualKey 0x28
            Start-Sleep -Milliseconds 100
            Send-Key -VirtualKey 0x0D
            Start-Sleep -Milliseconds 700
            Invoke-LeftClick -ScreenX ($rect.Left + 547) -ScreenY ($rect.Top + 565)
            Start-Sleep -Milliseconds 1200
        }
    }
}

New-Item -ItemType Directory -Force -Path (Split-Path -Parent $outputPath) | Out-Null
$bitmap = [System.Drawing.Bitmap]::new($captureWidth, $captureHeight)
try {
    $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
    try {
        $graphics.CopyFromScreen($rect.Left, $rect.Top, 0, 0, [System.Drawing.Size]::new($captureWidth, $captureHeight))
    }
    finally {
        $graphics.Dispose()
    }

    $bitmap.Save($outputPath, [System.Drawing.Imaging.ImageFormat]::Png)
}
finally {
    $bitmap.Dispose()
    $null = [AudixaWin32]::SetWindowPos($handle, [IntPtr]::new(-2), $X, $Y, $Width, $Height, 0x0040)
}

[pscustomobject]@{
    OutputPath = $outputPath
    ProcessId = $appProcess.Id
    Width = $captureWidth
    Height = $captureHeight
}
