param(
    [string]$OutputDirectory = "docs\screenshots\android\screens",
    [string]$FileName = "001-home.png",
    [string]$PackageName = "moe.ryoha.audixa",
    [string]$ActivityName = ".MainActivity",
    [string]$AvdName = "Audixa_Pixel_8",
    [string]$Serial = "",
    [int]$BootTimeoutSeconds = 180,
    [int]$LaunchWaitSeconds = 24,
    [ValidateSet("None", "SearchWorld", "OpenPlayerPlaying", "OpenPlaybackBookmarkQueue", "OpenPlaybackActions", "OpenLibraryUnitMenu", "OpenCreatorList", "OpenCreatorDetail", "OpenSortMenu", "OpenFilterMenu", "SelectRecentFilter", "SelectUnplayedFilter", "OpenLayoutMenu", "OpenSettings", "OpenStorageDialog", "OpenSettingsBottom", "OpenCompactDensityHome", "OpenLargeArtworkHome", "OpenWorkDetail", "OpenWorkEdit")]
    [string]$Action = "None",
    [switch]$NoBuild,
    [switch]$NoInstall,
    [switch]$NoLaunch
)

$ErrorActionPreference = "Stop"

$repoRoot = Resolve-Path "$PSScriptRoot\.."
$androidRoot = Join-Path $repoRoot "apps\android"
$apkPath = Join-Path $androidRoot "app\build\outputs\apk\debug\app-debug.apk"
$outputPath = Join-Path (Join-Path $repoRoot $OutputDirectory) $FileName
$adb = Get-Command adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
if (-not $adb) {
    $adb = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
}
if (-not (Test-Path -LiteralPath $adb)) {
    throw "adb was not found. Set ANDROID_HOME or add adb to PATH."
}

$emulator = Join-Path $env:ANDROID_HOME "emulator\emulator.exe"
$avdRoot = Join-Path $env:USERPROFILE ".android\avd"

function Invoke-Adb {
    param([string[]]$Arguments)

    if ($script:Serial) {
        & $adb -s $script:Serial @Arguments
    }
    else {
        & $adb @Arguments
    }
}

function Get-ConnectedDeviceSerials {
    (& $adb devices) |
        Select-Object -Skip 1 |
        Where-Object { $_ -match "\tdevice$" } |
        ForEach-Object { ($_ -split "\t")[0] }
}

function Get-DeviceScreenSize {
    param([string]$DeviceSerial)

    try {
        $line = (& $adb -s $DeviceSerial shell wm size 2>&1 | Select-Object -First 1)
    }
    catch {
        return $null
    }

    if ($line -match "Physical size:\s*(\d+)x(\d+)") {
        return [pscustomobject]@{
            Width = [int]$Matches[1]
            Height = [int]$Matches[2]
        }
    }

    return $null
}

function Test-IsPhoneSizedDevice {
    param([string]$DeviceSerial)

    $size = Get-DeviceScreenSize -DeviceSerial $DeviceSerial
    if (-not $size) {
        return $false
    }

    $shortSide = [Math]::Min($size.Width, $size.Height)
    $longSide = [Math]::Max($size.Width, $size.Height)
    return ($shortSide -le 1440 -and $longSide -le 2600)
}

function Invoke-ScaledTap {
    param(
        [object]$Size,
        [int]$X,
        [int]$Y
    )

    $scaledX = [int][Math]::Round($X * $Size.Width / 1080.0)
    $scaledY = [int][Math]::Round($Y * $Size.Height / 2424.0)
    Invoke-Adb -Arguments @("shell", "input", "tap", $scaledX.ToString(), $scaledY.ToString()) | Out-Null
}

function Invoke-ScaledSwipe {
    param(
        [object]$Size,
        [int]$StartX,
        [int]$StartY,
        [int]$EndX,
        [int]$EndY,
        [int]$DurationMs = 700
    )

    $scaledStartX = [int][Math]::Round($StartX * $Size.Width / 1080.0)
    $scaledStartY = [int][Math]::Round($StartY * $Size.Height / 2424.0)
    $scaledEndX = [int][Math]::Round($EndX * $Size.Width / 1080.0)
    $scaledEndY = [int][Math]::Round($EndY * $Size.Height / 2424.0)
    Invoke-Adb -Arguments @(
        "shell",
        "input",
        "swipe",
        $scaledStartX.ToString(),
        $scaledStartY.ToString(),
        $scaledEndX.ToString(),
        $scaledEndY.ToString(),
        $DurationMs.ToString()
    ) | Out-Null
}

function Get-UiHierarchy {
    try {
        Invoke-Adb -Arguments @("shell", "uiautomator", "dump", "/sdcard/audixa-window.xml") | Out-Null
        return (Invoke-Adb -Arguments @("shell", "cat", "/sdcard/audixa-window.xml") | Out-String)
    }
    catch {
        return ""
    }
}

function Invoke-TapText {
    param(
        [string]$Text,
        [int]$MinY = 0
    )

    $hierarchy = Get-UiHierarchy
    try {
        [xml]$xml = $hierarchy
        $node = @($xml.SelectNodes("//*")) |
            Where-Object {
                $_.text -eq $Text -and $_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]' -and [int]$Matches[2] -ge $MinY
            } |
            Select-Object -First 1

        if (-not $node -or $node.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
            return $false
        }

        $centerX = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $centerY = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Invoke-Adb -Arguments @("shell", "input", "tap", $centerX.ToString(), $centerY.ToString()) | Out-Null
        return $true
    }
    catch {
        return $false
    }
}

function Invoke-TapContentDescription {
    param(
        [string]$ContentDescription,
        [int]$MinY = 0
    )

    $hierarchy = Get-UiHierarchy
    try {
        [xml]$xml = $hierarchy
        $node = @($xml.SelectNodes("//*")) |
            Where-Object {
                $_.'content-desc' -eq $ContentDescription -and $_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]' -and [int]$Matches[2] -ge $MinY
            } |
            Select-Object -First 1

        if (-not $node -or $node.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
            return $false
        }

        $centerX = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $centerY = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Invoke-Adb -Arguments @("shell", "input", "tap", $centerX.ToString(), $centerY.ToString()) | Out-Null
        return $true
    }
    catch {
        return $false
    }
}

function Move-ToLibraryHome {
    1..4 | ForEach-Object {
        $hierarchy = Get-UiHierarchy
        if ($hierarchy -match 'text="Audixa"' -and $hierarchy -match 'text="ライブラリを検索"') {
            return
        }

        Invoke-Adb -Arguments @("shell", "input", "keyevent", "4") | Out-Null
        Start-Sleep -Seconds 1
    }
}

function Clear-UserPreferences {
    try {
        Invoke-Adb -Arguments @("shell", "run-as", $PackageName, "rm", "shared_prefs/audixa_user_preferences.xml") 2>$null | Out-Null
    }
    catch {
    }
}

function Reset-PlaybackPositions {
    try {
        $sql = "UPDATE track_playback_resume SET positionMs = 0;"
        $command = "run-as $PackageName sh -c 'echo `"$sql`" | sqlite3 databases/audixa.db'"
        Invoke-Adb -Arguments @(
            "shell",
            $command
        ) 2>$null | Out-Null
    }
    catch {
    }
}

function Test-SwitchCheckedAfterText {
    param(
        [string]$Hierarchy,
        [string]$Text
    )

    try {
        [xml]$xml = $Hierarchy
        $labelNodes = @($xml.SelectNodes("//*[@text='$Text']"))
        foreach ($labelNode in $labelNodes) {
            $labelIndex = [int]$labelNode.index
            $switchNode = @($labelNode.ParentNode.ChildNodes) |
                Where-Object { $_.checkable -eq "true" -and [int]$_.index -gt $labelIndex } |
                Sort-Object { [int]$_.index } |
                Select-Object -First 1
            if ($switchNode) {
                return $switchNode.checked -eq "true"
            }
        }
    }
    catch {
        return $true
    }

    return $true
}

function Open-PlayerScreenForScreenshot {
    param([object]$Size)

    $hierarchy = Get-UiHierarchy
    if ($hierarchy -match 'text="設定"') {
        Move-ToLibraryHome
        $hierarchy = Get-UiHierarchy
    }

    Invoke-ScaledTap -Size $Size -X 300 -Y 2225
    Start-Sleep -Seconds 2
    $hierarchy = Get-UiHierarchy
    if ($hierarchy -match 'content-desc="再生操作"' -and $hierarchy -match 'text="次に再生"') {
        return
    }

    Invoke-ScaledTap -Size $Size -X 420 -Y 1495
    Start-Sleep -Seconds 4
    Invoke-ScaledTap -Size $Size -X 300 -Y 2225
    Start-Sleep -Seconds 1
    Invoke-ScaledTap -Size $Size -X 300 -Y 2225
    Start-Sleep -Seconds 2
}

function Invoke-ScreenshotAction {
    param([string]$ActionName)

    if ($ActionName -eq "None") {
        return
    }

    $size = Get-DeviceScreenSize -DeviceSerial $script:Serial
    if (-not $size) {
        throw "Could not determine Android device screen size for action: $ActionName"
    }

    switch ($ActionName) {
        "SearchWorld" {
            Invoke-ScaledTap -Size $size -X 350 -Y 416
            Start-Sleep -Seconds 1
            Invoke-Adb -Arguments @("shell", "input", "text", "world") | Out-Null
            Start-Sleep -Milliseconds 500
            Invoke-Adb -Arguments @("shell", "input", "keyevent", "4") | Out-Null
            Start-Sleep -Seconds 2
        }
        "OpenPlayerPlaying" {
            Start-Sleep -Seconds 1
            Open-PlayerScreenForScreenshot -Size $size
            1..2 | ForEach-Object {
                Start-Sleep -Seconds 1
                Invoke-ScaledTap -Size $size -X 1008 -Y 228
                Start-Sleep -Seconds 2
                Invoke-ScaledTap -Size $size -X 540 -Y 1105
                Start-Sleep -Seconds 2
            }
            Start-Sleep -Seconds 1
        }
        "OpenPlaybackBookmarkQueue" {
            Start-Sleep -Seconds 1
            Reset-PlaybackPositions
            Move-ToLibraryHome
            Start-Sleep -Seconds 1

            if (-not (Invoke-TapContentDescription -ContentDescription "キュー" -MinY 100)) {
                Invoke-ScaledTap -Size $size -X 870 -Y 228
            }
            Start-Sleep -Seconds 2
            if (-not (Invoke-TapText -Text "追加" -MinY 500)) {
                Invoke-ScaledTap -Size $size -X 830 -Y 1015
            }
            Start-Sleep -Seconds 2
        }
        "OpenPlaybackActions" {
            Start-Sleep -Seconds 1
            Open-PlayerScreenForScreenshot -Size $size
            Start-Sleep -Seconds 1
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 2
        }
        "OpenLibraryUnitMenu" {
            Start-Sleep -Seconds 1
            Invoke-ScaledTap -Size $size -X 170 -Y 575
            Start-Sleep -Seconds 2
        }
        "OpenCreatorList" {
            Start-Sleep -Seconds 1
            Move-ToLibraryHome
            Invoke-ScaledTap -Size $size -X 540 -Y 245
            Start-Sleep -Milliseconds 500
            Invoke-ScaledTap -Size $size -X 170 -Y 575
            Start-Sleep -Seconds 1
            $selectedCreatorUnit = Invoke-TapText -Text "クリエイター" -MinY 650
            if (-not $selectedCreatorUnit) {
                Invoke-ScaledTap -Size $size -X 260 -Y 915
            }
            Start-Sleep -Seconds 3
        }
        "OpenCreatorDetail" {
            Start-Sleep -Seconds 1
            Move-ToLibraryHome
            Invoke-ScaledTap -Size $size -X 540 -Y 245
            Start-Sleep -Milliseconds 500
            Invoke-ScaledTap -Size $size -X 170 -Y 575
            Start-Sleep -Seconds 1
            $selectedCreatorUnit = Invoke-TapText -Text "クリエイター" -MinY 650
            if (-not $selectedCreatorUnit) {
                Invoke-ScaledTap -Size $size -X 260 -Y 915
            }
            Start-Sleep -Seconds 2
            $openedCreator = Invoke-TapText -Text "櫻川めぐ"
            if (-not $openedCreator) {
                Invoke-ScaledTap -Size $size -X 470 -Y 875
            }
            Start-Sleep -Seconds 3
        }
        "OpenSortMenu" {
            Invoke-ScaledTap -Size $size -X 530 -Y 580
            Start-Sleep -Seconds 2
        }
        "OpenFilterMenu" {
            Invoke-ScaledTap -Size $size -X 860 -Y 580
            Start-Sleep -Seconds 2
        }
        "SelectRecentFilter" {
            Invoke-ScaledTap -Size $size -X 860 -Y 580
            Start-Sleep -Seconds 2
            Invoke-ScaledTap -Size $size -X 830 -Y 725
            Start-Sleep -Seconds 2
        }
        "SelectUnplayedFilter" {
            Invoke-ScaledTap -Size $size -X 860 -Y 580
            Start-Sleep -Seconds 2
            Invoke-ScaledTap -Size $size -X 830 -Y 825
            Start-Sleep -Seconds 2
        }
        "OpenLayoutMenu" {
            if (-not (Invoke-TapContentDescription -ContentDescription "レイアウト" -MinY 600)) {
                Invoke-ScaledTap -Size $size -X 935 -Y 706
            }
            Start-Sleep -Seconds 2
        }
        "OpenSettings" {
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
        }
        "OpenStorageDialog" {
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
            if (-not (Invoke-TapText -Text "管理" -MinY 500)) {
                Invoke-ScaledTap -Size $size -X 500 -Y 940
            }
            Start-Sleep -Seconds 4
        }
        "OpenSettingsBottom" {
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
            Invoke-ScaledSwipe -Size $size -StartX 540 -StartY 2100 -EndX 540 -EndY 760 -DurationMs 700
            Start-Sleep -Seconds 1
        }
        "OpenCompactDensityHome" {
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
            if (-not (Invoke-TapText -Text "密度" -MinY 1200)) {
                Invoke-ScaledTap -Size $size -X 540 -Y 1680
            }
            Start-Sleep -Seconds 2
            if (-not (Invoke-TapText -Text "コンパクト" -MinY 800)) {
                Invoke-ScaledTap -Size $size -X 540 -Y 1215
            }
            Start-Sleep -Seconds 1
            Invoke-ScaledTap -Size $size -X 130 -Y 205
            Start-Sleep -Seconds 2
        }
        "OpenLargeArtworkHome" {
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
            if (-not (Invoke-TapText -Text "カバー" -MinY 1200)) {
                Invoke-ScaledTap -Size $size -X 540 -Y 1905
            }
            Start-Sleep -Seconds 2
            if (-not (Invoke-TapText -Text "大" -MinY 900)) {
                Invoke-ScaledTap -Size $size -X 540 -Y 1335
            }
            Start-Sleep -Seconds 1
            Invoke-ScaledTap -Size $size -X 130 -Y 205
            Start-Sleep -Seconds 2
        }
        "OpenWorkDetail" {
            Invoke-ScaledTap -Size $size -X 500 -Y 805
            Start-Sleep -Seconds 3
        }
        "OpenWorkEdit" {
            Invoke-ScaledTap -Size $size -X 500 -Y 805
            Start-Sleep -Seconds 3
            Invoke-ScaledTap -Size $size -X 1008 -Y 228
            Start-Sleep -Seconds 3
        }
    }
}

function Test-AvdExists {
    param([string]$Name)

    $availableAvds = @(& $emulator -list-avds)
    return ($availableAvds -contains $Name)
}

function Ensure-PhoneAvd {
    param([string]$Name)

    if (Test-AvdExists -Name $Name) {
        return
    }

    $systemImage = Join-Path $env:ANDROID_HOME "system-images\android-36\google_apis\x86_64"
    $skinPath = Join-Path $env:ANDROID_HOME "skins\pixel_8"
    if (-not (Test-Path -LiteralPath (Join-Path $systemImage "system.img"))) {
        throw "Cannot create $Name because the android-36 google_apis x86_64 system image is missing."
    }
    if (-not (Test-Path -LiteralPath $skinPath)) {
        throw "Cannot create $Name because the pixel_8 skin is missing."
    }

    New-Item -ItemType Directory -Force -Path $avdRoot | Out-Null
    $avdDirectory = Join-Path $avdRoot "$Name.avd"
    New-Item -ItemType Directory -Force -Path $avdDirectory | Out-Null

    $iniPath = Join-Path $avdRoot "$Name.ini"
    @"
avd.ini.encoding=UTF-8
path=$avdDirectory
path.rel=avd\$Name.avd
target=android-36
"@ | Set-Content -LiteralPath $iniPath -Encoding UTF8

    $escapedSkinPath = $skinPath.Replace("\", "\\")
    @"
AvdId = $Name
PlayStore.enabled = false
abi.type = x86_64
avd.ini.displayname = Audixa Pixel 8
avd.ini.encoding = UTF-8
disk.dataPartition.size = 6442450944
fastboot.chosenSnapshotFile = 
fastboot.forceChosenSnapshotBoot = no
fastboot.forceColdBoot = yes
fastboot.forceFastBoot = no
hw.accelerometer = yes
hw.arc = false
hw.audioInput = yes
hw.battery = yes
hw.camera.back = virtualscene
hw.camera.front = emulated
hw.cpu.arch = x86_64
hw.cpu.ncore = 4
hw.dPad = no
hw.device.manufacturer = Google
hw.device.name = pixel_8
hw.gps = yes
hw.gpu.enabled = yes
hw.gpu.mode = host
hw.gyroscope = yes
hw.initialOrientation = portrait
hw.keyboard = yes
hw.lcd.density = 420
hw.lcd.height = 2400
hw.lcd.width = 1080
hw.mainKeys = no
hw.ramSize = 4096
hw.sdCard = yes
hw.sensors.light = yes
hw.sensors.magnetic_field = yes
hw.sensors.orientation = yes
hw.sensors.pressure = yes
hw.sensors.proximity = yes
hw.trackBall = no
image.sysdir.1 = system-images\android-36\google_apis\x86_64\
runtime.network.latency = none
runtime.network.speed = full
sdcard.size = 512M
showDeviceFrame = yes
skin.dynamic = yes
skin.name = pixel_8
skin.path = $escapedSkinPath
tag.display = Google APIs
tag.displaynames = Google APIs
tag.id = google_apis
tag.ids = google_apis
vm.heapSize = 512
"@ | Set-Content -LiteralPath (Join-Path $avdDirectory "config.ini") -Encoding UTF8
}

if (-not $NoBuild) {
    & (Join-Path $androidRoot "gradlew.bat") "-p" $androidRoot ":app:assembleDebug"
}

if (-not $Serial) {
    $devices = @(Get-ConnectedDeviceSerials)
    $phoneSizedDevice = $devices | Where-Object { Test-IsPhoneSizedDevice -DeviceSerial $_ } | Select-Object -First 1
    if ($phoneSizedDevice) {
        $Serial = $phoneSizedDevice
        $script:Serial = $Serial
    }

    if (-not $script:Serial) {
        if (-not (Test-Path -LiteralPath $emulator)) {
            throw "No Android device is connected and emulator.exe was not found."
        }

        Ensure-PhoneAvd -Name $AvdName

        Start-Process -FilePath $emulator -ArgumentList @(
            "-avd",
            $AvdName,
            "-no-snapshot-save"
        ) -WindowStyle Hidden | Out-Null
    }

    $deadline = (Get-Date).AddSeconds($BootTimeoutSeconds)
    do {
        $devices = @(Get-ConnectedDeviceSerials)
        $phoneSizedDevice = $devices | Where-Object { Test-IsPhoneSizedDevice -DeviceSerial $_ } | Select-Object -First 1
        if ($phoneSizedDevice) {
            $Serial = $phoneSizedDevice
            $script:Serial = $Serial
            $bootCompleted = (Invoke-Adb -Arguments @("shell", "getprop", "sys.boot_completed") | Select-Object -First 1).Trim()
            if ($bootCompleted -eq "1") {
                break
            }
        }

        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
}
else {
    $script:Serial = $Serial
}

if (-not $script:Serial) {
    throw "No booted Android device became available within $BootTimeoutSeconds seconds."
}

if (-not $NoInstall) {
    if (-not (Test-Path -LiteralPath $apkPath)) {
        throw "APK not found: $apkPath"
    }

    Invoke-Adb -Arguments @("install", "-r", $apkPath) | Out-Host
}

if (-not $NoLaunch) {
    Invoke-Adb -Arguments @("shell", "am", "force-stop", $PackageName) | Out-Null
    Clear-UserPreferences
    Invoke-Adb -Arguments @("shell", "input", "keyevent", "82") | Out-Null
    Invoke-Adb -Arguments @("shell", "am", "start", "--activity-clear-task", "-n", "$PackageName/$ActivityName") | Out-Host
    Start-Sleep -Seconds $LaunchWaitSeconds
}

Invoke-ScreenshotAction -ActionName $Action

$remotePath = "/sdcard/audixa-screenshot.png"
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $outputPath) | Out-Null
Invoke-Adb -Arguments @("shell", "screencap", "-p", $remotePath) | Out-Null
Invoke-Adb -Arguments @("pull", $remotePath, $outputPath) | Out-Host
Invoke-Adb -Arguments @("shell", "rm", $remotePath) | Out-Null

[pscustomobject]@{
    OutputPath = $outputPath
    Serial = $script:Serial
}
