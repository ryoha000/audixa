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
