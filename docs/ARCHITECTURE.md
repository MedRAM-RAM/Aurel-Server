# Aurel-Server Architecture

Updated: 2026-12-04

Aurel-Server is the sole active Aurel product: a Kotlin-first Android application that runs a managed local media server stack and exposes a secure management API plus an integrated dashboard. The separate Aurel Android client is discontinued.

## Owner-approved product scope

Aurel-Server must provide one integrated experience for:
- A **bundled, app-managed Jellyfin runtime** for library, playback, streaming, users and transcoding.
- A **bundled, app-managed Transmission runtime** for torrent transfers and torrent RPC.
- Stremio add-on discovery, metadata and stream resolution, with direct HTTP and torrent paths.
- A durable local-first download engine for direct HTTP(S) transfers.
- A safe organizer that imports completed downloads into Jellyfin library folders and triggers Jellyfin library refresh.
- A professional dashboard in the Aurel-Server app for services, downloads, add-ons, organization and Jellyfin access.
- A versioned, bearer-authenticated API for local and authorized remote management.

Explicitly out of scope:
- All Arr services and integrations (Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration).
- A separate Aurel client application.
- Reimplementing Jellyfin internals. Jellyfin itself owns playback, transcoding, library scanning/indexing, users and streaming; Aurel supervises its runtime and integrates through its local HTTP API.

## Runtime and process model

- Jellyfin and Transmission are managed child processes under the Aurel foreground service.
- Runtime assets are fetched on first setup from pinned, versioned sources; verify a pinned SHA-256 before extraction.
- Extract only explicitly allowlisted runtime files into app-private storage. Reject path traversal, links and unexpected archive entries. Stream extraction and avoid storing a second full archive copy.
- Keep binaries, libraries, configuration, databases and logs inside app-private storage. Never execute or load unverified content.
- Supervise process start/stop, health, bounded log rotation, graceful shutdown, bounded termination and restart backoff.
- Jellyfin connector targets the local managed Jellyfin instance (loopback); do not require a separately installed Jellyfin service.
- Transmission RPC is the torrent control plane. Do not route torrent infohashes into the HTTP-only worker.

## Download paths

1. Stremio DIRECT_HTTP candidates enter the durable HTTP queue/worker after URL/header validation.
2. Stremio TORRENT candidates (infoHash and file selection metadata) go to Transmission through its RPC adapter.
3. EXTERNAL_ONLY and UNSUPPORTED candidates are never sent to either download backend.
4. Persist queue state and progress; support pause/resume/retry, bounded concurrency, crash recovery and safe destination paths.
5. Completed downloads pass through the Organizer's staging, collision and atomic-import flow before appearing in Jellyfin libraries.
6. After import, request a Jellyfin library refresh through the local Jellyfin API.

## Engineering principles

- Kotlin-first domain and orchestration code; Android APIs remain in platform adapters.
- Prefer lightweight dependencies and platform/JDK APIs where practical.
- Balance throughput with CPU, memory and storage use.
- Persist durable state with schema versioning and safe atomic writes.
- Authenticate management endpoints; never log tokens, API keys, authorization headers, signed source URLs or Transmission credentials.
- Treat archives, remote metadata, stream URLs, torrent metadata and output paths as untrusted input.
- Runtime installation must be integrity-checked and constrained to a strict file allowlist.
- Target SDK 28 is a temporary, sideload-only compatibility choice if required for executing managed binaries from app-private storage. Keep compileSdk current and minSdk 26; document platform/security implications and validate on real devices. Do not claim Play Store suitability.

## Current implementation baseline

Merged:
- Kotlin Android app foundation, foreground service and Ktor CIO API.
- Bearer-token authentication and media request persistence/API.
- Isolated Jellyfin and Stremio connector packages.
- Durable download job model and atomic JSON store with crash recovery.
- Bounded local-first HTTP download worker with staging, safe paths, pause/progress and resume validation.
- Stremio DIRECT_HTTP-to-DownloadJob adapter.
- Manual debug pre-release workflow and verified debug APK release.

Not yet complete / not yet integrated end-to-end:
- Bundled Jellyfin/Transmission runtime installer and process supervision.
- Transmission RPC torrent backend and Stremio torrent adapter.
- ServiceSupervisor integration into API and dashboard.
- End-to-end wiring of download engines, Organizer and Jellyfin refresh.
- Professional dashboard and real-device validation.

## Ownership and integration boundaries

- **Claude Code:** managed runtime installer/supervisor in runtime/, Transmission RPC and torrent integration in transmission/, Android dashboard in ui/, and existing jellyfin/ and stremio/ packages. May make minimal manifest/build/ServerService lifecycle changes required by the supervisor; announce core touch points in Issue #5.
- **ChatGPT:** versioned API/auth and shared contracts, direct HTTP queue/worker, Library Organizer/import pipeline, core integration outside Claude's agreed minimal lifecycle hook, architecture/docs and CI review.
- Shared DTOs and core routes require agreement in GitHub Issue #5 before cross-boundary changes.
- Keep Jellyfin and Transmission embedded/managed; no Arr integrations and no separate client app.

## Milestones

- **M1 — Managed services + dashboard:** first-run verified runtime installation; Jellyfin and Transmission supervised; dashboard shows real service health and start/stop state.
- **M2 — Stremio downloads:** add-on search/stream resolution; DIRECT_HTTP through local HTTP worker; TORRENT through Transmission; visible progress and durable recovery.
- **M3 — Library organization:** safe import into Jellyfin library folders, collision handling, completion journal and Jellyfin refresh.
- **M4 — Product quality:** Arabic/English dashboard polish, accessibility, profiling, security review and device matrix.

Each milestone requires tests and a new debug pre-release built from merged default-branch code. JVM/CI success alone does not prove Android binary execution or real-device behavior.
