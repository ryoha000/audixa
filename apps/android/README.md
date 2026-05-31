# Audixa Android

Android is the sync, playback, and search client for the personal audio library.

Stack:

- Kotlin
- Jetpack Compose
- Media3 ExoPlayer
- Room
- WorkManager

The app talks to the Cloudflare Worker API. R2 access stays behind the Worker; no R2 secrets belong in Android.

First local check:

```powershell
.\gradlew.bat :app:assembleDebug
```
