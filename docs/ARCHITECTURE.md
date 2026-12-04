# Aurel Server Architecture

## Status

This document defines the migration boundary for the Aurel Server project. It does not claim that the target services are implemented yet.

## Product boundary

- **Aurel** is the Android control client. It connects to a configured Aurel Server instance and provides the management UI.
- **Aurel-Server** owns server-side orchestration, media requests, download queues, import and library organization.
- **Jellyfin remains an independent media server.** Aurel-Server integrates with an existing Jellyfin instance through its HTTP API. It must not duplicate Jellyfin's library indexing, playback, user management or transcoding responsibilities.

## Target components

1. **Server API** — versioned HTTP API, health endpoint, configuration validation and authentication boundary for Aurel clients.
2. **Media Manager** — internal movie and series request/catalogue state, monitoring and import coordination. It replaces the required Radarr/Sonarr orchestration gradually; existing integrations must not be removed until equivalent workflows are implemented and tested.
3. **Download Engine** — provider/client abstraction, local-first download queue, progress, pause/resume, retry and completed-download handoff.
4. **Stremio Add-on Engine** — discovers and consumes add-on manifests and supported resources (catalog, metadata and streams). Add-ons are not assumed to be indexers or download providers.
5. **Library Organizer** — safe path planning, naming, collision handling and atomic import/move operations.
6. **Jellyfin Connector** — API client for server health, libraries and item refresh. Jellyfin remains responsible for media scanning and playback.
7. **Persistence** — lightweight local configuration and metadata/cache storage, with explicit schema versioning.

## Runtime and language policy

- New server orchestration code is Kotlin-first.
- Prefer Kotlin/JVM and small libraries for server-side logic; Android-only APIs must not leak into core domain code.
- Keep interfaces and domain models independent of Android UI and process-launch details.
- Avoid introducing a large framework or heavyweight database before measured need.
- Preserve the existing Android/Termux runtime and working features during the incremental migration. Do not perform a big-bang rewrite.

## Local-first behavior

The default workflow is local-first: completed downloads are stored on configured local storage, validated, organized, and then Jellyfin is asked to refresh the relevant library. Remote integrations are optional and must fail independently without corrupting local state.

## Migration rules

- Each capability is migrated behind a small interface and has tests before old behavior is retired.
- Never delete or disable a currently working feature solely because a replacement is planned.
- Keep secrets out of logs and URLs; redact credentials from diagnostics.
- File operations must validate canonical paths, prevent traversal, handle collisions, and avoid partial imports.
- Network clients need bounded timeouts, cancellation and clear error states.
- Each stage is delivered on its own branch with CI evidence and a pull request. Releases are created only from verified builds.

## Delivery sequence

1. Establish Kotlin server-core boundaries, configuration models, health contract and tests.
2. Implement internal media management and the download queue.
3. Add Jellyfin API integration without embedding Jellyfin responsibilities.
4. Implement Stremio add-on manifest/resource handling.
5. Add safe library organization and Jellyfin refresh handoff.
6. Connect the Aurel Android client to the server API.
7. Profile and optimize memory, CPU, storage and background lifecycle.
8. Run end-to-end tests and publish stable artifacts.

## Explicit non-goals

- Reimplementing Jellyfin playback, transcoding or library indexing.
- Treating Stremio add-ons as a drop-in replacement for every indexer API.
- Removing existing services before feature parity and migration tests are demonstrated.
