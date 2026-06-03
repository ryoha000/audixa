# Architecture

Audixa is split into three deployable apps plus shared contracts.

## Desktop

The WinUI 3 desktop app is the primary ingestion surface:

- import audio CDs
- normalize and encode durable audio assets
- collect metadata candidates from external providers
- use LLMs to rank, enrich, and repair metadata
- choose and normalize cover assets
- write the local SQLite library
- upload audio and cover assets to Google Drive
- publish Work, Track, Creator, Tag, and Asset metadata to Worker/D1

## Worker

The Cloudflare Worker owns the network boundary:

- authenticate devices
- store catalog metadata in D1
- serve explicit cursor-based sync changes
- record physical deletes as delete events in `sync_changes`

## Android

The Android app is the consumption surface:

- sync catalog changes after the user presses Sync
- connect to Google Drive for asset download
- play audio
- search and filter works
- keep playback state local to the device

## Contracts

OpenAPI describes Worker endpoints. JSON Schema describes the Work payload and sync changes response shared by desktop, Android, and Worker.
