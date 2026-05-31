param(
    [string]$OutputDirectory = "docs\screenshots\android\screens",
    [string]$FileName = "001-home.png",
    [string]$PackageName = "moe.ryoha.audixa",
    [string]$ActivityName = ".MainActivity",
    [string]$AvdName = "Audixa_Pixel_8",
    [string]$Serial = "",
    [int]$BootTimeoutSeconds = 180,
    [int]$LaunchWaitSeconds = 8,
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
    Invoke-Adb -Arguments @("shell", "input", "keyevent", "82") | Out-Null
    Invoke-Adb -Arguments @("shell", "am", "start", "-n", "$PackageName/$ActivityName") | Out-Host
    Start-Sleep -Seconds $LaunchWaitSeconds
}

$remotePath = "/sdcard/audixa-screenshot.png"
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $outputPath) | Out-Null
Invoke-Adb -Arguments @("shell", "screencap", "-p", $remotePath) | Out-Null
Invoke-Adb -Arguments @("pull", $remotePath, $outputPath) | Out-Host
Invoke-Adb -Arguments @("shell", "rm", $remotePath) | Out-Null

[pscustomobject]@{
    OutputPath = $outputPath
    Serial = $script:Serial
}
