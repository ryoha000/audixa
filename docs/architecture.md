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
- upload catalog and assets to R2

## Worker

The Cloudflare Worker owns the network boundary:

- authenticate devices
- serve the sync manifest
- provide signed upload and download URLs
- mediate R2 access so mobile clients never hold R2 secrets

## Android

The Android app is the consumption surface:

- sync catalog and selected assets
- play audio
- search and filter works
- keep background sync bounded and resumable

## Contracts

OpenAPI describes Worker endpoints. JSON Schema describes durable catalog files stored in R2. The schemas are the more important long-term contract because they define the shape of the personal library.
