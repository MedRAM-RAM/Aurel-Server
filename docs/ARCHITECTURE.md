# Aurel-Server Architecture

Updated: 2026-12-04

Aurel-Server is the sole active Aurel product: a Kotlin-first Android application that runs the local-first download engine and exposes a management API plus an integrated dashboard. The separate Aurel Android client is discontinued.

## Owner-approved product scope

Aurel-Server provides one integrated management experience for:
- A local Aurel control API and native Android dashboard.
- A durable local-first direct HTTP(S) download queue and worker.
- An external Transmission torrent backend controlled through its RPC API.
- Stremio add-on discovery, metadata and stream resolution, with strict candidate classification before routing.
- An external Jellyfin server integrated through its HTTP API only.
- A Library Organizer that will safely import completed downloads into a configured Jellyfin-visible destination and request library refresh.
- A versioned, bearer-authenticated API for local and authorized remote management.

Explicitly out of scope:
- Bundling, installing, launching or supervising Jellyfin.
- Bundling or installing Transmission without a separate owner-approved and security-reviewed runtime plan.
- All Arr services and integrations (Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration).
- A separate Aurel client application.
- Reimplementing Jellyfin internals. Jellyfin owns playback, transcoding, library scanning/indexing, users and streaming.

## Service and process model

- The Aurel API and local HTTP download worker run under the Android foreground service.
- Jellyfin is an independent service selected/configured by the user. Aurel communicates with its HTTP API; it never installs or launches Jellyfin.
- Transmission is an independent RPC endpoint. The current client negotiates its RPC session ID and communicates over HTTP(S); it does not install or launch Transmission.
- Runtime installers or process supervisors for Jellyfin/Transmission are not part of the approved implementation.
- Keep Aurel configuration, queue state, temporary files and logs under app-private storage unless the user explicitly selects a shared destination through an appropriate Android storage flow.
- Never claim an external service is operational until a real HTTP/RPC response confirms it.

## Download paths

1. Stremio DIRECT_HTTP candidates may enter the durable HTTP queue only after URL/header validation and user confirmation.
2. Stremio TORRENT candidates (validated magnet infoHash and selection metadata) go to Transmission through its RPC adapter.
3. EXTERNAL_ONLY and UNSUPPORTED candidates are not sent to either download backend.
4. The current HTTP engine is single-transfer, bounded-memory, rejects redirects, stages partial data, validates Range responses and atomically finalizes completed files.
5. Queue state and progress are persisted. On process restart, a stale DOWNLOADING record is recovered as PAUSED rather than reported as active.
6. Completed downloads require a safe Organizer import step before they can be assumed visible to an external Jellyfin server.
7. After import, request a Jellyfin library scan through its HTTP API.

## Engineering principles

- Kotlin-first domain and orchestration code; Android APIs remain in platform adapters.
- Prefer lightweight dependencies and platform/JDK APIs where practical.
- Balance throughput with CPU, memory, battery and storage use.
- Persist durable state with schema versioning and safe atomic writes.
- Authenticate management endpoints; never log tokens, API keys, authorization headers, signed source URLs or Transmission credentials.
- Encrypt Jellyfin API keys and Transmission passwords at rest with Android Keystore-backed encryption.
- Treat remote metadata, stream URLs, torrent metadata and output paths as untrusted input.
- Bound response bodies, transfer sizes, timeouts and logs.
- Current Android baseline: minSdk 26, compileSdk 35, targetSdk 35. Do not lower targetSdk to enable bundled runtime execution.
- Android 15+ limits `dataSync` foreground services for target-35 apps to six hours in a 24-hour period. `ServerService.onTimeout()` stops cleanly and lets active transfers recover as PAUSED. Before claiming always-on behavior on Android 15/16, split the long-lived local API server from transfer execution and move transfers to an appropriate user-initiated data-transfer/background-work API.

## Current implementation baseline

Implemented in the development branch:
- Kotlin Android app foundation, foreground service and Ktor CIO management API.
- Bearer-token authentication and media-request persistence/API.
- Native Home, Downloads, Library and Settings dashboard.
- Home health probe against the actual local Aurel API endpoint.
- Atomic JSON download queue and a single-transfer HTTP worker hosted by the foreground service, with enqueue, pause, resume, retry, queue refresh and restart recovery.
- External Jellyfin HTTP connector, encrypted API-key settings, connection validation, virtual-folder listing and library scan request.
- Transmission RPC client with session-ID negotiation, optional Basic authentication, session information, live torrent listing, start/stop and magnet infoHash validation; encrypted password settings.
- Unit tests for HTTP transfer, queue execution, Jellyfin connector and Transmission RPC.

Not yet complete / requires external or device validation:
- Real-device validation of long-running downloads, pause/resume, Android foreground-service restrictions and OEM process management.
- Real Jellyfin and Transmission server integration tests on the user's network.
- Stremio add-on discovery, strict candidate classification and end-to-end routing.
- Library Organizer with user-selected Jellyfin-visible destination, safe import, collision handling and completion journal.
- Arabic/English localization, accessibility and profiling.

## Ownership and integration boundaries

- **Claude Code:** Stremio discovery, add-on querying, metadata parsing and stream classification in `stremio/`. Agree on shared DTO changes in GitHub Issue #5 before editing them.
- **ChatGPT:** Aurel API/auth, durable HTTP queue/worker, Transmission RPC client and UI integration, external Jellyfin HTTP connector/configuration, Library Organizer, service/dashboard integration, architecture/docs and CI review.
- Shared DTOs and core routes require agreement in GitHub Issue #5 before cross-boundary changes.
- PR #14 currently proposes Jellyfin runtime installation and process management, which conflicts with the approved architecture; do not merge it as-is. Review and extract only independently useful work that fits the external-service model.

## Milestones

- **M1 — Dashboard and Aurel service:** real Aurel API health, secure settings, clear service lifecycle and responsive dashboard.
- **M2 — Local-first downloads:** durable HTTP worker, Transmission RPC, Stremio classification/routing, progress and crash recovery.
- **M3 — External library workflow:** user-selected Jellyfin-visible destination, safe import, collision handling, completion journal and Jellyfin library scan.
- **M4 — Product quality:** Arabic/English localization, accessibility, profiling, security review and real-device validation matrix.

Each milestone requires tests and a new debug APK built from the exact final commit. JVM/CI success alone does not prove external-service compatibility or real-device behavior.
