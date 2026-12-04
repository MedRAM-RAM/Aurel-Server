# Claude Code / ChatGPT Handoff
Updated 2026-12-04

## Owner decisions
- Aurel-Server is the server runtime; Aurel is the separate Android server-management client (NZB360-style).
- Aurel-Server is a clean Kotlin-first replacement for the previous Jellyarr-derived app. Do not reintroduce Jellyarr, Sonarr, Radarr, Prowlarr, Transmission or Termux legacy application code.
- Jellyfin stays an independent service. Integrate through its HTTP API; do not reimplement playback, transcoding, users, scanning or streaming.
- Local downloads first. Balance performance, memory and CPU; prefer Kotlin and lightweight dependencies.
- After each implementation stage: commit/push to GitHub, run CI, review, then merge the completed stage into the shared default branch. Never claim success without CI evidence.

## Repository
- Repository: MedRAM-RAM/Aurel-Server
- Default branch: ccr-5a09c9cc-rf7xat
- Kotlin rewrite PR #2 is merged into the default branch.
- CI/API hardening PR #3 is merged into rewrite/kotlin-server-v2 and included in PR #2.
- Current feature branch: feature/media-manager-storage-v1 (Media Manager + local persistence stage; PR/CI status to be added once opened).
- Keep all agents on the shared default branch or explicitly agreed feature branches. Do not leave completed work stranded on an unannounced branch.

## Completed foundation
- Clean Kotlin Android application foundation.
- Embedded Ktor CIO HTTP server on port 8787, started by Android foreground service.
- Public GET /api/v1/health and bearer-token-protected GET /api/v1/status.
- Random 256-bit bearer token persisted in app-private preferences.
- GitHub Actions installs Android platform 35/build-tools 35.0.0, runs unit tests and assembles a debug APK.
- Latest post-hardening CI run before PR #2 merge: run 47350482061, Android job SUCCESS; unit tests and debug APK build both succeeded.
- Aurel client: six gateway unit tests; PR #1 merged as dd6b9f1009067f316599287751ccf695747da49c. Beta APK 0.2.1 build 5: https://github.com/MedRAM-RAM/Aurel/releases/tag/build-5-0.2.1
- Current Aurel client is Rust/Dioxus; any Kotlin migration is gradual and separate from this server rewrite.

## Current media stage (feature/media-manager-storage-v1)
- Added MediaRequest domain model for movie/series requests, with validation, UUID identity and timestamps.
- Added MediaRequestStore abstraction and AtomicMediaRequestStore using versioned JSON + Android AtomicFile for local-first durable writes.
- Connected persistent storage to the foreground server runtime.
- Added authenticated GET /api/v1/media/requests and POST /api/v1/media/requests.
- Added API tests for auth, create/list and invalid type handling.
- Updated README and architecture docs.
- Not yet validated by GitHub Actions or merged; check PR and CI before claiming completion.

## API contract (v1)
- GET /api/v1/health (public)
- GET /api/v1/status (Bearer token)
- GET /api/v1/media/requests (Bearer token), returns {"items":[...]}
- POST /api/v1/media/requests (Bearer token), JSON {"title":"Arrival","type":"movie"}; type is movie or series; returns 201 with the created request.
- Request fields: id, title, type, status, createdAt, updatedAt.
- Local persistence schema version: 1.

## Collaboration rules
1. Read this file and docs/ARCHITECTURE.md before editing.
2. Check live branches, PRs and workflow runs before acting.
3. Claim tasks here before coding. Use separate branches and PRs; never edit the same files concurrently.
4. Do not edit files owned by another agent without coordination.
5. Record exact test/build commands and CI evidence. Never claim unverified success.
6. Never log or commit access tokens, signing keys, passwords or other secrets.
7. Keep Jellyfin external. Aurel-Server owns orchestration and local downloads, not Jellyfin internals.
8. After each task, push the changes and update this handoff; merge only after CI is green.

## Task ownership
| Task | Owner | Scope / boundary | Status |
|---|---|---|---|
| Kotlin server foundation and core API | ChatGPT | server runtime, foreground service, API base | Merged |
| CI and API auth tests | ChatGPT | workflow and API test coverage | Merged |
| Media Manager + persistence | ChatGPT | media/ and storage/ packages, request lifecycle and API contract | In CI review |
| Jellyfin connector | Claude Code | jellyfin/ package only; HTTP API client, connection validation, library discovery/refresh | In review: PR #7 (connector + tests, CI green). Not wired to API/storage |
| Local-first Download Engine | ChatGPT | queue, progress, retries, pause/resume, recovery | Planned |
| Stremio Add-on Engine | Claude Code | stremio/ package; manifests/catalog/meta/stream resources | In review: PR #7 (client + stream classification; only DIRECT_HTTP downloadable). Not wired to API/storage |
| Library Organizer | ChatGPT | safe path validation, planning, atomic import and recovery | Planned |
| Aurel client integration | Both | stable API contract first; coordinate before editing Aurel repo | Planned |

## Next steps
1. Complete CI validation and merge the Media Manager + persistence stage.
2. Agree on Jellyfin connector DTOs/interfaces; Claude Code can then work in jellyfin/ without touching core API/storage.
3. Implement local-first Download Engine with durable queue state, pause/resume, retries and crash recovery.
4. Implement Stremio add-on support and safe Library Organizer.
5. Integrate Aurel client with the stable versioned API.
6. Profile CPU/memory/storage use and run end-to-end validation before release.
