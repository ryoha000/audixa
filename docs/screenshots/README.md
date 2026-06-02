# Screenshot Workflow

Screenshots are split by platform and purpose:

```txt
docs/screenshots/
  desktop/
    screens/   Raw desktop screenshots.
    flows/     Combined images built from screens.
  android/
    screens/   Raw Android screenshots.
    flows/     Combined images built from screens.
```

Keep `screens` files as direct captures without annotations or composition. Put joined images in `flows`.

## Desktop

For repeatable desktop documentation screenshots, seed fixture data first. The script backs up the current local `library.json` and can restore it after capture.

```powershell
powershell -ExecutionPolicy Bypass -File tools\seed-desktop-screenshot-library.ps1
```

Capture the current home screen:

```powershell
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 001-home.png
```

Build a flow image:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\home-flow.png `
  -Images 001-home.png
```

Current desktop feature flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\desktop-feature-flow.png `
  -Images 001-library.png,002-playback.png,003-settings.png,004-cd-import.png,005-delete-confirmation.png,006-delete-undo.png `
  -Direction Vertical
```

Restore the previous local desktop library when finished:

```powershell
powershell -ExecutionPolicy Bypass -File tools\seed-desktop-screenshot-library.ps1 -Restore
```

## Android

Capture the current home screen. The script uses a phone-sized device by default. If no phone-sized device is attached, it creates or starts the `Audixa_Pixel_8` AVD with a `1080x2400` display.

```powershell
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 001-home.png
```

Build a flow image:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\home-flow.png `
  -Images 001-home.png
```

Current Android search/playback flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\search-playback-flow.png `
  -Images 001-home.png,002-search-filter.png,003-queue-bookmark.png `
  -Direction Vertical
```

Current Android library controls flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\library-controls-flow.png `
  -Images 001-home.png,007-library-units.png,008-library-sort.png,002-search-filter.png,009-library-layout.png `
  -Direction Vertical
```

Current Android feature flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\android-feature-flow.png `
  -Images 001-home.png,007-library-units.png,008-library-sort.png,002-search-filter.png,009-library-layout.png,003-queue-bookmark.png,005-playback-queue.png,006-bookmark-memo.png `
  -Direction Vertical
```

Current Android playback queue flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\playback-queue-flow.png `
  -Images 001-home.png,005-playback-queue.png `
  -Direction Vertical
```

Current Android bookmark/memo flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\bookmark-memo-flow.png `
  -Images 001-home.png,006-bookmark-memo.png `
  -Direction Vertical
```

Use stable names such as `001-home.png`, `002-import.png`, and overwrite them when the UI changes.
