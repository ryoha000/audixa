# Audixa Context

- Audixa is an AI-assisted personal audio library, not a music-only ripper.
- Treat music CDs, spoken-word CDs, drama CDs, ASMR, audiobooks, and future DMM/DLsite imports as first-class inputs.
- Prefer domain terms like Work, Release, Track, Creator, Asset, and Tag over Album, Artist, and Song.
- The desktop app is the primary ingest/enrichment surface; Android is for sync, playback, and search.
- R2 secrets must not live in Android; Worker should mediate signed upload/download access.
- Shared truth across C#, Kotlin, and Worker should live in `contracts/` first.
- Keep data models aligned across desktop C#, Android Kotlin, Worker, and `contracts/`; do not add or retain fields in only one surface unless they are explicitly local-only.
- Use OpenAPI for Worker HTTP APIs and JSON Schema for durable R2 catalog/sync formats.
- Do not mask failures with fallback values when the result affects correctness, data ownership, deduplication, ingest/download selection, sync state, deletion/cleanup, authentication/session state, or user-visible completion. Missing optional enrichment may degrade gracefully, but malformed, unreadable, inconsistent, or unexpected inputs in decision-making paths must fail visibly with enough context for the app or logs to show the cause.
- When asking the user to verify app-facing changes, launch only the changed app: the Android app for Android changes, the PC app for desktop changes, or both only when both changed.
- Deploy Worker changes without asking for confirmation; if deployment fails because Wrangler is not authenticated or lacks permissions, run `wrangler login`, ask the user to complete the browser login, then retry the deploy.
