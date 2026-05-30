# Audixa

Audixa is an AI-assisted personal audio library for ripping, enriching, syncing, and searching owned audio works.

The project is audio-first rather than music-first. Music CDs, spoken-word CDs, short story readings, drama CDs, and future DMM/DLsite imports should fit the same domain model.

## Repository layout

```txt
apps/
  desktop/   WinUI 3 desktop app for ingest, ripping, metadata enrichment, and library management.
  android/   Android client placeholder for sync, playback, and search.
  worker/    Cloudflare Worker API for auth, signed URLs, manifests, and R2 access.

contracts/
  openapi/   HTTP API contract shared by desktop, Android, and Worker.
  schemas/   JSON Schemas for R2 catalog and sync file formats.
  examples/  Contract fixtures used by validation and documentation.

docs/        Architecture and domain notes.
tools/       Local automation scripts.
```

## Current stack

- Desktop: C# / .NET 10 / WinUI 3 / Windows App SDK
- Android: Kotlin / Jetpack Compose / Media3, to be scaffolded
- Cloud: Cloudflare Workers + R2
- Contracts: OpenAPI for Worker APIs, JSON Schema for durable catalog and sync formats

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
