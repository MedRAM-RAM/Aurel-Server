# Aurel-Server Architecture

Aurel-Server is the sole active Aurel product: a standalone Kotlin-first Android server/runtime with its own management API. The separate Aurel Android client is discontinued. Arr services and integrations are out of scope.

## Product components
1. Versioned server API and bearer-token authentication.
2. Media request lifecycle and local persistence.
3. Local-first Download Engine for direct HTTP(S) resources, with a durable queue and crash recovery.
4. Stremio add-on client for manifests, catalogs, metadata and stream candidates. Add-ons are discovery/metadata/stream providers, not assumed download backends.
5. Library Organizer for validated paths, staging and atomic import.
6. Jellyfin connector using only the independent Jellyfin server's HTTP API.

Jellyfin retains ownership of scanning/indexing, playback, streaming, users and transcoding. Aurel-Server must not reimplement those services.

## Engineering principles
- Kotlin-first domain and orchestration code; Android APIs remain in platform adapters.
- Prefer lightweight dependencies and platform/JDK APIs where practical.
- Balance throughput with CPU, memory and storage use.
- Persist durable state with schema versioning and safe atomic writes.
- Authenticate management endpoints; never log tokens, API keys, authorization headers or signed source URLs.
- Treat remote metadata and stream URLs as untrusted input. Validate schemes, paths, redirects and output destinations.

## Current implementation
- Ktor CIO server and authenticated versioned API.
- Public health endpoint and protected status endpoint.
- Movie/series media request domain model.
- Local JSON persistence using Android AtomicFile, schema version 1.
- Authenticated list/create endpoints under `/api/v1/media/requests`.

## Ownership and integration boundaries
- ChatGPT: core runtime, API/auth, media requests, persistence, Download Engine, Library Organizer and CI.
- Claude Code: isolated `jellyfin/` and `stremio/` packages, coordinated through GitHub Issue #5 and `docs/AGENT_SYNC.md`.
- Shared DTOs and core routes require agreement in GitHub before cross-boundary changes.
- Jellyfin remains an external service; no Arr integration and no separate client application.

## Delivery sequence
1. Media request manager and local persistence (merged).
2. Jellyfin connector and Stremio add-on client in isolated packages; verify and merge after final-head CI.
3. Durable local-first Download Engine: explicit state machine, HTTP(S)-only transfer, pause/resume/retry, progress, bounded concurrency and crash recovery.
4. Library Organizer: canonical path validation, safe staging, collision handling, atomic import and recovery.
5. End-to-end tests, security review and CPU/memory/storage profiling before release.
