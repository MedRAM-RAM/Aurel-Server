# Aurel Server Architecture

Aurel is the Android control client. Aurel-Server is the Kotlin-first Android server runtime and orchestration API. Jellyfin remains an independent media server connected over its HTTP API and owns library scanning/indexing, playback, streaming, users and transcoding.

## Components
1. Versioned Server API and bearer-token authentication.
2. Internal Media Manager for movie/series request lifecycle.
3. Local-first Download Engine with queue, progress, retries and recovery.
4. Stremio Add-on Engine for manifests, catalog, metadata and streams; add-ons are not automatically indexers.
5. Library Organizer with canonical path validation and atomic import.
6. Jellyfin Connector for connection checks, library discovery and refresh.
7. Lightweight local persistence with schema versioning and safe atomic writes.

Kotlin/JVM is used for domain/orchestration; Android APIs stay in platform adapters. Prefer small dependencies and balanced resource use. Protect APIs and never log secrets.

## Current implementation
- Ktor CIO server and authenticated versioned API.
- Public health endpoint and protected status endpoint.
- Media request domain model for movies and series.
- Local JSON persistence using Android AtomicFile, schema version 1.
- Authenticated list/create endpoints under /api/v1/media/requests.

## Stage boundaries
- ChatGPT: media request lifecycle, storage, download engine, library organizer and API contracts.
- Claude Code: isolated jellyfin/ and stremio/ packages after agreeing on interfaces. Do not modify storage or core API routes concurrently.
- Jellyfin stays external; Aurel-Server only calls its HTTP API.

## Planned stages
1. Complete media request CRUD, validation, persistence tests and API contract.
2. Implement local-first download queue, progress, retries, pause/resume and crash recovery.
3. Implement Jellyfin connector over its HTTP API.
4. Implement Stremio add-on manifest/catalog/meta/stream support.
5. Implement safe library organization and atomic import.
6. Integrate Aurel client with the stable API.
7. Profile CPU/memory/storage use and run end-to-end validation before release.
