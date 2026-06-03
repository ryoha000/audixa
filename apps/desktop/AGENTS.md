# Desktop Notes

This is the Audixa WinUI 3 desktop app.

- Use the existing `Audixa.Desktop` namespace.
- Keep UI, ingestion, metadata, storage, and sync code separated under `apps/desktop` as the implementation grows.
- Build with `..\..\tools\build-desktop.ps1` from this directory, or `.\tools\build-desktop.ps1` from the repository root.
- Keep contract changes in `contracts/` first when changing Worker API payloads or shared catalog formats.
- Run packaged WinUI builds through `dotnet run --project apps\desktop\Audixa.Desktop.csproj -p:Platform=x64`; do not validate by directly starting the built `bin\...\Audixa.Desktop.exe`, because that can miss Windows App SDK package identity/runtime registration.
- For visual QA, prefer Codex Computer Use and target the `Audixa.Desktop` window. Use `.\tools\check-desktop-app.ps1 -Launch` from the repository root when you need a shell-level sanity check that the app has a non-zero `MainWindowHandle` and that CD-ROM volumes are visible.
