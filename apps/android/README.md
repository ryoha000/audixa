# Audixa Android

Android is the sync, playback, and search client for the personal audio library.

Stack:

- Kotlin
- Jetpack Compose
- Media3 ExoPlayer
- Room
- Google Sign-In / Google Drive download

The app talks to the Cloudflare Worker API for D1 catalog sync. Audio and cover files are downloaded directly from Google Drive after the user connects a Google account.

## Android Studio local check

Open `apps/android` in Android Studio and run the `app` Debug configuration on an emulator. Use the Settings screen to connect Google Drive, then press Sync now to pull catalog changes from the Worker.

First local check:

```powershell
.\gradlew.bat :app:assembleDebug
```

## Optimized build for a connected phone

The `performance` build uses the release optimizer and the local debug signing key. It can update an Android Studio install signed with the same key while keeping the library and settings. Only Debug bundles local mock assets. Use your distribution signing configuration for public releases.

Run these PowerShell commands from `apps/android`. Set `ANDROID_SERIAL` first if more than one device is connected. The installer selects the dex metadata generated for the phone's API level.

```powershell
.\gradlew.bat :app:assemblePerformance
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
$dir = 'app/build/outputs/apk/performance'
$info = Get-Content "$dir/output-metadata.json" -Raw | ConvertFrom-Json
$api = [int](adb shell getprop ro.build.version.sdk)
if ($LASTEXITCODE -ne 0 -or $api -lt 26) { throw 'Check the connected Android device' }
$apk = Join-Path $dir $info.elements[0].outputFile
if ($api -ge 28) {
    $profile = @($info.baselineProfiles | Where-Object { $_.minApi -le $api -and $api -le $_.maxApi })
    if ($profile.Count -ne 1) { throw "Missing or ambiguous profile for API $api" }
    $dm = Join-Path $dir $profile[0].baselineProfiles[0]
    adb install-multiple -r $apk $dm
} else {
    adb install -r $apk
}
if ($LASTEXITCODE -ne 0) { throw 'Install failed. Check the signing key before retrying.' }
adb shell am start -W -S -n moe.ryoha.audixa/.MainActivity
```

## Measuring the library

Keep the device unlocked and use the same catalog, visibility settings, and compilation mode for both runs. `am start -W -S` measures a cold launch to the initial display. The library reports fully drawn once its first result is ready. Use `adb shell dumpsys gfxinfo moe.ryoha.audixa reset` before each scroll sequence and `adb shell dumpsys gfxinfo moe.ryoha.audixa` afterwards.

The optional instrumentation checks require a populated library with visible works, tracks, and linked creators. They exercise the search field, clear action, display units, and settings. They don't start playback or trigger a cloud sync. The following commands switch the phone back to Debug for instrumentation. Reinstall the optimized build afterwards for everyday use.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
if ($LASTEXITCODE -ne 0) { throw 'Debug install failed' }
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
if ($LASTEXITCODE -ne 0) { throw 'Test install failed' }
adb shell am instrument -w -e audixaPerf true -e class moe.ryoha.audixa.LibraryPerformanceInstrumentedTest moe.ryoha.audixa.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s AudixaPerf:I
```

For a focused track switch check, run the following after installing the Debug and test APKs. The first command uses synthetic rows to verify that switching and clearing a query reuse the prepared results, changed filters and catalog rows invalidate them, and preview, list, and grid taps use the intended queue. The second command uses the device library.

```powershell
adb shell am instrument -w -e class moe.ryoha.audixa.LibrarySwitchInstrumentedTest moe.ryoha.audixa.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e audixaPerf true -e class 'moe.ryoha.audixa.LibraryPerformanceInstrumentedTest#timeLibraryInteractions' moe.ryoha.audixa.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s AudixaPerf:I | Select-String 'AudixaPerf: tracks=' | Select-Object -Last 1
```

Compare the median of several runs with the same catalog. The Debug `tracks` measurement starts at the display unit change and ends when Compose exposes the track count. It includes test synchronization overhead. For end-to-end measurements on a performance build, time the release of すべて or the トラック menu item through the appearance of both the expected count and a tappable track row in the active window. Record the two entry points separately. For すべて, compare the first switch and the switch after returning to the work shelf.
