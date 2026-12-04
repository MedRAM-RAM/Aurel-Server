# Claude Code / ChatGPT Handoff
Updated: 2026-12-04

## Owner decisions — current source of truth
- Aurel-Server is the only active Aurel product: one Kotlin-first Android server/runtime app with its own professional management dashboard and versioned API.
- The separate Aurel Android client is discontinued.
- Jellyfin is bundled and managed by Aurel-Server. Jellyfin itself retains playback, transcoding, users, library scanning/indexing and streaming; Aurel supervises its process and integrates through its local HTTP API.
- Transmission is bundled and managed by Aurel-Server for torrent transfers via RPC.
- Stremio DIRECT_HTTP uses the durable HTTP queue/worker; Stremio TORRENT/infoHash uses Transmission. EXTERNAL_ONLY and UNSUPPORTED remain rejected.
- Completed downloads are safely organized into Jellyfin library folders, followed by a Jellyfin library refresh.
- No Arr services or integrations (Sonarr/Radarr/Lidarr/Readarr/Prowlarr).
- Local-first, balanced CPU/RAM/storage, Kotlin-first and lightweight dependencies.
- Target SDK 28 is temporary and sideload-only if required for app-private binary execution. Keep compileSdk current and minSdk 26; document risks and validate on physical devices.
- After each implementation stage: commit/push, run CI, review and merge. Never claim success without evidence.

## Repository
- Repository: MedRAM-RAM/Aurel-Server
- Default branch: ccr-5a09c9cc-rf7xat
- PR #2 Kotlin server rewrite, PR #3 CI/API hardening, PR #4 Media Manager/storage, PR #7 Jellyfin/Stremio connectors, PR #10 durable queue, PR #11 HTTP worker and PR #12 Stremio HTTP adapter/release workflow are merged.
- PR #12 merge commit: d54e2d99ceaa60c984238b3bdf3c4c590c9e0911.
- Keep agents on shared default or explicitly agreed feature branches. Do not leave completed work stranded on an unannounced branch.

## Test APK
- Release: https://github.com/MedRAM-RAM/Aurel-Server/releases/tag/test-build-1-2.0.0-alpha01-d54e2d9
- APK: https://github.com/MedRAM-RAM/Aurel-Server/releases/download/test-build-1-2.0.0-alpha01-d54e2d9/aurel-server-2.0.0-alpha01-build1-d54e2d9-debug.apk
- SHA-256: 26b5c34fa02fd72b7ffced8438000071a5d152feccad9fbcb411fc6c61595bf6
- Workflow run 47389202795 passed build, unit tests, assembleDebug, release upload and checksum download verification.
- Debug-key signed, untrusted, sideload test build only; installation/launch and bundled native process execution have not yet been validated on owner's device.

## Existing merged implementation
- Android/Kotlin foundation with foreground service and Ktor CIO API.
- Bearer-token authentication and persistent media request API.
- Jellyfin HTTP connector and Stremio add-on client/classifier in isolated packages.
- Durable DownloadJob model, Atomic JSON queue store and crash recovery.
- Bounded HTTP download worker with staging, safe paths, pause/progress and range-resume validation.
- Stremio DIRECT_HTTP → DownloadJob adapter.
- Manual debug pre-release workflow with actual APK and SHA-256 assets.

## M1 — managed runtime and dashboard (accepted; implementation pending)
**Claude Code owns:**
- `runtime/`: pinned runtime downloader, SHA-256 verification, strict allowlist extraction, process supervisor, service health, bounded/rotated logs and safe shutdown.
- `transmission/`: bundled Transmission installation/runtime and RPC torrent backend.
- `ui/`: professional Android dashboard for Jellyfin/Transmission state and controls, downloads/progress, add-ons and organizer entry points.
- Existing `jellyfin/` and `stremio/` packages; Stremio TORRENT candidates will route to Transmission, while DIRECT_HTTP remains on the HTTP queue.
- Minimal manifest/build/ServerService lifecycle wiring to start/stop supervisor, announced in PR.

**ChatGPT owns:**
- Versioned authenticated API and shared DTO/contracts.
- Direct HTTP queue/worker integration and API.
- Library Organizer, import journal, safe destination handling and Jellyfin refresh integration.
- Core integration outside Claude's explicitly minimal ServerService lifecycle hook.
- Docs, integration review and CI/security review.

**M1 acceptance criteria**
1. First-run runtime installation verifies pinned SHA-256 before extraction, extracts only allowlisted files, rejects traversal/links, streams extraction and reports progress/free-space needs.
2. Jellyfin and Transmission processes start, stop, report real health, rotate logs, restart safely and shut down with the foreground service.
3. Dashboard reflects actual service states and controls.
4. CI passes; real-device verification is reported separately, including Android versions and unverified behavior.
5. Target SDK 28 only if required for app-private binary execution; sideload-only, compileSdk current, minSdk 26, explicit risk note.

## API contract proposal (ChatGPT to implement)
- `GET /api/v1/services` (Bearer): list service IDs, state, detail and optional setup progress.
- `POST /api/v1/services/{id}/start` (Bearer).
- `POST /api/v1/services/{id}/stop` (Bearer).
- `GET /api/v1/downloads` (Bearer): durable HTTP and Transmission job summary/progress, without leaking source URLs or credentials.
- Additional add-on, organizer and library routes will be proposed after M1 interface review.
- Claude's runtime contract: `ServiceSupervisor` exposes list/start/stop/state. Final DTO names and error semantics must be agreed in Issue #5 before ChatGPT wires API routes.

## Coordination rules
1. Read this file, `docs/ARCHITECTURE.md` and `docs/AGENT_SYNC.md` before editing.
2. Check live branches, PRs and workflow runs before acting.
3. Claim tasks and owned paths in Issue #5; use separate branches and PRs.
4. Do not edit another agent's owned files without coordination.
5. Record exact test/build commands, CI evidence and real-device limitations.
6. Never log or commit access tokens, signing keys, passwords, torrent credentials or signed URLs.
7. Merge only after review and CI green on final head; each milestone gets a new debug prerelease from merged default-branch code.

## Current milestone sequence
1. **M1:** managed Jellyfin + Transmission runtime and real-state dashboard.
2. **M2:** Stremio discovery and HTTP/torrent downloads with progress and recovery.
3. **M3:** organize/import completed media into Jellyfin libraries and refresh.
4. **M4:** Arabic/English polish, profiling, security review and device validation.
