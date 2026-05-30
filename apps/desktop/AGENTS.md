# Desktop Notes

This is the Audixa WinUI 3 desktop app.

- Use the existing `Audixa.Desktop` namespace.
- Keep UI, ingestion, metadata, storage, and sync code separated under `apps/desktop` as the implementation grows.
- Build with `..\..\tools\build-desktop.ps1` from this directory, or `.\tools\build-desktop.ps1` from the repository root.
- Keep contract changes in `contracts/` first when changing Worker API payloads or R2 catalog formats.
