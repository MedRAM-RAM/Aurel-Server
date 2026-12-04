# Claude Code / ChatGPT Handoff
Updated 2026-12-04

## Owner decisions
- Aurel-Server is the server runtime; Aurel is the separate Android server-management client (NZB360-style).
- Aurel-Server is a clean Kotlin-first replacement for the previous Jellyarr-derived app. Do not reintroduce Jellyarr, Sonarr, Radarr, Prowlarr, Transmission or Termux legacy application code.
- Jellyfin stays an independent service. Integrate through its HTTP API; do not reimplement playback, transcoding, users, scanning or streaming.
- Local downloads first. Balance performance, memory and CPU; prefer Kotlin and lightweight dependencies.
- The owner requested staged validation, merge and release after each completed stage.

## Repository and current branches
- Repository: MedRAM-RAM/Aurel-Server
- Rewrite branch: `rewrite/kotlin-server-v2`
- Rewrite PR: #2 (open; targets the repository default branch)
- CI/API hardening branch: `fix/ci-sdk-and-stage-1-hardening`
- CI/API hardening PR: #3 (open; targets rewrite branch)
- Do not merge PR #2 or #3 until CI is green and the owner-approved stage is complete. Do not force-push.

## Completed / in progress
### Aurel client
Six gateway unit tests added; PR #1 merged as `dd6b9f1009067f316599287751ccf695747da49c`. CI passed and beta APK 0.2.1 build 5 published:
https://github.com/MedRAM-RAM/Aurel/releases/tag/build-5-0.2.1
The current Aurel client is Rust/Dioxus; any Kotlin migration is gradual and separate from this server rewrite.

### Aurel-Server foundation (PR #2)
- Clean Kotlin Android application foundation.
- Embedded Ktor CIO HTTP server on port 8787, started by Android foreground service.
- Public health endpoint and bearer-token-protected status endpoint.
- Random 256-bit bearer token persisted in app-private preferences.
- Architecture and API roadmap documented.
- Media Manager, Download Engine, Jellyfin Connector, Stremio Add-on Engine and Library Organizer are not implemented yet.

### Aurel-Server hardening (PR #3)
- Extracted Ktor route configuration into a shared module for production and tests.
- Added integration tests for public health, missing/invalid authorization, and valid bearer authorization.
- Repaired CI SDK setup. First CI failure was `sdkmanager: command not found`; the first setup-android attempt then failed because it requested the obsolete SDK package `tools`. Current workflow discovers the runner's installed sdkmanager and installs only Android platform 35 and build-tools 35.0.0.
- Current workflow run must be checked before claiming build/test success.

## Collaboration rules
1. Read this file and `docs/ARCHITECTURE.md` before editing.
2. Check live branches, PRs and workflow runs before acting.
3. Claim tasks here before coding. Use separate branches and PRs; never edit the same files concurrently.
4. Do not merge another agent's PR without the owner's approval.
5. Record exact test/build commands and CI evidence. Never claim unverified success.
6. Never log or commit access tokens, signing keys, passwords or other secrets.
7. Keep Jellyfin external. Aurel-Server owns orchestration and local downloads, not Jellyfin internals.

## Next-stage task ownership
| Task | Owner | Scope / boundary | Status |
|---|---|---|---|
| Kotlin server foundation | ChatGPT | Ktor runtime, foreground service, API base | In progress (PR #2) |
| CI and API auth tests | ChatGPT | Workflow and API test coverage | In progress (PR #3) |
| Media Manager + persistence contract | ChatGPT | Domain models, request lifecycle, lightweight versioned persistence; own `media/` and `storage/` packages | Planned |
| Jellyfin connector | Claude Code | Own `jellyfin/` package only; HTTP API client, connection validation, library discovery/refresh; do not edit core API or storage packages without coordination | In progress: connector + unit tests written on branch `ccr-8c36d4ba-1htkj3` (based on rewrite branch); CI verification pending. Not yet exposed through the Aurel API (needs the Media Manager/API contract from ChatGPT). Only `app/build.gradle` touched: `testImplementation org.json:json` for JVM tests |
| Local-first Download Engine | ChatGPT | Queue, progress, retries, pause/resume, recovery; local storage first | Planned |
| Stremio Add-on Engine | Claude Code | Own `stremio/` package; manifests/catalog/meta/stream resources; do not implement indexers or copy Jellyfin functionality | Planned |
| Library Organizer | ChatGPT | Safe path validation, planning, atomic import and recovery | Planned |
| Aurel client integration | Both | API contract first; coordinate before editing the Aurel repository | Planned |

## Required next steps
1. Get PR #3 CI green, review and merge it into `rewrite/kotlin-server-v2`.
2. Run PR #2 CI against the hardened workflow; review and merge the rewrite into the default branch when green.
3. Start Media Manager + persistence with tests and an API contract for Aurel.
4. In parallel, Claude Code may implement the isolated Jellyfin connector after agreeing on DTOs/interfaces with ChatGPT; avoid overlapping files.
5. Implement local-first Download Engine, then Stremio add-on engine and Library Organizer.
6. Integrate Aurel with the stable versioned API; profile resource use and run end-to-end tests.
7. Publish a release only after the stage's CI and acceptance checks pass.
