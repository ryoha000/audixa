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
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 001-library.png
```

Capture desktop feature states:

```powershell
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 001-library.png
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 002-playback.png -Action PlayFirstRelease -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 003-autoplay-settings.png -Action OpenAutoplaySettings -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 004-cd-import.png -Action OpenImportNoDisc -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 010-file-import.png -Action OpenFileImportChoice -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 007-metadata-edit.png -Action OpenEditMetadata -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 008-bookmarks.png -Action OpenWorkBookmarks -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 005-delete-confirmation.png -Action OpenDeleteConfirmation -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 009-delete-local-assets.png -Action OpenDeleteWithLocalAssets -NoBuild
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 006-delete-undo.png -Action ConfirmDelete -NoBuild
```

Capture the empty desktop library state:

```powershell
powershell -ExecutionPolicy Bypass -File tools\seed-desktop-screenshot-library.ps1 -Empty
powershell -ExecutionPolicy Bypass -File tools\capture-desktop-screens.ps1 -FileName 011-empty-library.png -Action WaitForLibrary -NoBuild
powershell -ExecutionPolicy Bypass -File tools\seed-desktop-screenshot-library.ps1 -Restore
```

Build a flow image:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\home-flow.png `
  -Images 001-library.png
```

Current desktop feature flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\desktop-feature-flow.png `
  -Images 001-library.png,002-playback.png,003-autoplay-settings.png,004-cd-import.png,010-file-import.png,007-metadata-edit.png,008-bookmarks.png,005-delete-confirmation.png,009-delete-local-assets.png,006-delete-undo.png `
  -Direction Vertical
```

Current desktop playback flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\library-playback-flow.png `
  -Images 001-library.png,002-playback.png `
  -Direction Vertical
```

Current desktop management flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\management-flow.png `
  -Images 005-delete-confirmation.png,009-delete-local-assets.png,006-delete-undo.png `
  -Direction Vertical
```

Current desktop empty library flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\desktop\screens `
  -OutputPath docs\screenshots\desktop\flows\empty-library-flow.png `
  -Images 011-empty-library.png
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

Capture Android settings states:

```powershell
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 012-settings.png -Action OpenSettings -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 013-work-detail.png -Action OpenWorkDetail -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 018-work-edit.png -Action OpenWorkEdit -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 015-storage-dialog.png -Action OpenStorageDialog -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 017-settings-bottom.png -Action OpenSettingsBottom -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 020-list-density-compact.png -Action OpenCompactDensityHome -LaunchWaitSeconds 75
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 021-artwork-size-large.png -Action OpenLargeArtworkHome -LaunchWaitSeconds 75
```

Capture Android library/search states:

```powershell
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 002-search-filter.png -Action SearchWorld -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 003-queue-bookmark.png -Action OpenPlaybackBookmarkQueue -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 005-playback-queue.png -Action OpenPlayerPlaying -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 006-playback-actions.png -Action OpenPlaybackActions -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 007-library-units.png -Action OpenLibraryUnitMenu -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 014-creator-list.png -Action OpenCreatorList -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 019-creator-detail.png -Action OpenCreatorDetail -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 008-library-sort.png -Action OpenSortMenu -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 010-filter-menu.png -Action OpenFilterMenu -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 016-filter-selected.png -Action SelectRecentFilter -LaunchWaitSeconds 45
powershell -ExecutionPolicy Bypass -File tools\capture-android-screens.ps1 -FileName 009-library-layout.png -Action OpenLayoutMenu -LaunchWaitSeconds 45
```

Build a flow image:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\home-flow.png `
  -Images 001-home.png,010-filter-menu.png,016-filter-selected.png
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

Current Android creator flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\creator-flow.png `
  -Images 001-home.png,014-creator-list.png,019-creator-detail.png `
  -Direction Vertical
```

Current Android feature flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\android-feature-flow.png `
  -Images 001-home.png,007-library-units.png,014-creator-list.png,019-creator-detail.png,008-library-sort.png,013-work-detail.png,018-work-edit.png,002-search-filter.png,009-library-layout.png,012-settings.png,015-storage-dialog.png,017-settings-bottom.png,020-list-density-compact.png,021-artwork-size-large.png,003-queue-bookmark.png,005-playback-queue.png,006-playback-actions.png `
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

Current Android playback actions flow:

```powershell
powershell -ExecutionPolicy Bypass -File tools\build-screenshot-flow.ps1 `
  -InputDirectory docs\screenshots\android\screens `
  -OutputPath docs\screenshots\android\flows\playback-actions-flow.png `
  -Images 001-home.png,006-playback-actions.png `
  -Direction Vertical
```

Use stable names such as `001-home.png`, `002-import.png`, and overwrite them when the UI changes.
