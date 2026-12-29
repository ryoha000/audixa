# Audixa

Audixa is an AI-assisted personal audio library for ripping, enriching, syncing, and searching owned audio works.

The project is audio-first rather than music-first. Music CDs, spoken-word CDs, short story readings, drama CDs, and future DMM/DLsite imports should fit the same domain model.

## Repository layout

```txt
apps/
  desktop/   WinUI 3 desktop app for ingest, ripping, metadata enrichment, and library management.
  android/   Android client placeholder for sync, playback, and search.
  worker/    Cloudflare Worker API for auth and D1 catalog sync.

assets/
  brand/     Source brand assets used to generate platform-specific app icons.

contracts/
  openapi/   HTTP API contract shared by desktop, Android, and Worker.
  schemas/   JSON Schemas for catalog and sync API formats.
  examples/  Contract fixtures used by validation and documentation.

docs/        Architecture and domain notes.
tools/       Local automation scripts.
```

## Current stack

- Desktop: C# / .NET 10 / WinUI 3 / Windows App SDK
- Android: Kotlin / Jetpack Compose / Media3
- Cloud: Cloudflare Workers + D1, with Google Drive for audio and cover files
- Contracts: OpenAPI for Worker APIs, JSON Schema for durable catalog and sync formats

## Install the Windows desktop app

Close Audixa after any imports or syncs finish. From this checkout, run the following in a regular PowerShell window.

```powershell
.\tools\install-desktop.ps1
```

The equivalent npm command is `npm run desktop:install`. Both build the current source in Release mode and register Audixa for the current Windows user. Open Audixa from the Start menu. Run the same command to update.

The build requires the .NET 10 SDK and the Windows desktop build prerequisites. Windows Developer Mode must already be enabled. The script does not request elevation, install a certificate, change Windows settings, or stop a running app. It registers a development package in `%LOCALAPPDATA%\Programs\Audixa` and leaves the library in place. For DMM/DLsite integration, keep the checkout available and run `npm install` in it to provide Playwright. Pass `-StoreToolsRoot <path>` to use the store tools in another checkout.

## Development mock library

Local development can use real audio files copied into ignored `local/` directories instead of generated test tones:

```powershell
powershell -ExecutionPolicy Bypass -File tools\seed-dev-library.ps1
```

The script copies the configured local music folders into `local/dev-audio/` and seeds the desktop `library.json` in the current user's Audixa app data. Use `-Restore` to restore the previous desktop library backup.

## App icon assets

Keep the canonical icon source files under `assets/brand/`:

- `audixa-icon-master.png`: square icon with its intended background. Use `1024x1024` or larger.
- `audixa-icon-symbol.png`: transparent-background symbol only. Use `1024x1024` or larger.

The source PNGs should not contain text. Keep the main symbol inside roughly the center 60-65% of the canvas so Android adaptive icon masks and small Windows taskbar sizes do not clip or blur the important shape.

### Windows desktop

The WinUI/MSIX package consumes generated files from `apps/desktop/Assets/`. After replacing the source PNGs, regenerate the desktop assets from the repository root. ImageMagick's `magick` CLI is the expected local tool for now:

```powershell
magick assets\brand\audixa-icon-master.png -resize 50x50 apps\desktop\Assets\StoreLogo.png
magick assets\brand\audixa-icon-master.png -resize 300x300 apps\desktop\Assets\Square150x150Logo.scale-200.png
magick assets\brand\audixa-icon-symbol.png -background none -resize 88x88 apps\desktop\Assets\Square44x44Logo.scale-200.png
magick assets\brand\audixa-icon-symbol.png -background none -resize 24x24 apps\desktop\Assets\Square44x44Logo.targetsize-24_altform-unplated.png
magick assets\brand\audixa-icon-symbol.png -background none -resize 48x48 apps\desktop\Assets\Square44x44Logo.targetsize-48_altform-lightunplated.png
magick assets\brand\audixa-icon-symbol.png -background none -resize 48x48 apps\desktop\Assets\LockScreenLogo.scale-200.png
magick assets\brand\audixa-icon-master.png -resize 620x300 -gravity center -background transparent -extent 620x300 apps\desktop\Assets\Wide310x150Logo.scale-200.png
magick assets\brand\audixa-icon-master.png -resize 1240x600 -gravity center -background transparent -extent 1240x600 apps\desktop\Assets\SplashScreen.scale-200.png
magick assets\brand\audixa-icon-symbol.png -define icon:auto-resize=256,48,32,24,16 apps\desktop\Assets\AppIcon.ico
```

If more Windows scale factors are needed later, add them beside the existing files using the same base names, such as `Square44x44Logo.scale-100.png`, `Square44x44Logo.scale-200.png`, and `Square44x44Logo.scale-400.png`.

### Android

TODO: The Android app has not been scaffolded yet. Once `apps/android/app/src/main/res/` exists, generate these resources from the same source PNGs:

- Adaptive icon foreground from `audixa-icon-symbol.png`.
- Adaptive icon background from `audixa-icon-master.png` or a derived solid/gradient background.
- Android 13 monochrome icon from `audixa-icon-symbol.png`.
- Launcher raster fallbacks under `mipmap-mdpi`, `mipmap-hdpi`, `mipmap-xhdpi`, `mipmap-xxhdpi`, and `mipmap-xxxhdpi`.
- Play Store high-resolution icon, `512x512` PNG, under a store-listing or release-assets directory.

Expected future paths:

```txt
apps/android/app/src/main/res/drawable/ic_launcher_foreground.png
apps/android/app/src/main/res/drawable/ic_launcher_background.png
apps/android/app/src/main/res/drawable/ic_launcher_monochrome.png
apps/android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
apps/android/app/src/main/res/mipmap-*/ic_launcher.png
apps/android/store/icon-512.png
```

## First commands

```powershell
npm install
npm run contracts:validate
.\tools\build-desktop.ps1
```

## Desktop run and visual QA

Audixa Desktop is a packaged WinUI 3 app. Prefer the WinApp-aware `dotnet run`
path instead of launching the built `bin\...\Audixa.Desktop.exe` directly:

```powershell
dotnet run --project apps\desktop\Audixa.Desktop.csproj -p:Platform=x64
```

To launch and verify that the app has a real top-level window, use:

```powershell
.\tools\check-desktop-app.ps1 -Launch
```

The check reports `RunningWithWindow` when `Audixa.Desktop` exposes a non-zero
`MainWindowHandle`, and also lists detected `CD-ROM` volumes. A process with no
main window is not enough for GUI validation.

For actual screen-level validation in Codex, use the Computer Use plugin and
start the request with `@Computer`, then target the `Audixa.Desktop` window.
Computer Use is the preferred way to click, type, and inspect the WinUI app
because it can capture app windows even when normal process/window heuristics are
insufficient.
