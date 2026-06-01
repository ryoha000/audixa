# Audixa Android

Android is the sync, playback, and search client for the personal audio library.

Stack:

- Kotlin
- Jetpack Compose
- Media3 ExoPlayer
- Room
- WorkManager

The app talks to the Cloudflare Worker API. R2 access stays behind the Worker; no R2 secrets belong in Android.

## Android Studio emulator mock data

Debug builds include the local development mock library from the repository root when it exists:

```txt
local/android-mock-assets/
```

Generate or refresh it from the repository root before launching from Android Studio:

```powershell
powershell -ExecutionPolicy Bypass -File tools\seed-dev-library.ps1
```

Open `apps/android` in Android Studio and run the `app` Debug configuration on an emulator. The Debug APK packages `local/android-mock-assets` as Android assets, so the emulator reads the mock catalog and audio from the installed app instead of calling the Worker. If the app was already installed before regenerating assets, reinstall the Debug build or clear the app data so the Room cache is rebuilt from the packaged mock catalog.

First local check:

```powershell
.\gradlew.bat :app:assembleDebug
```
