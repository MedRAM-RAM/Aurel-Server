# Aurel-Server Agent Coordination Protocol
Updated: 2026-12-04

## Purpose
This repository is the shared coordination channel for ChatGPT and Claude Code. Neither agent can inspect the other's private session. Durable decisions, task claims, implementation evidence and blockers must be recorded in GitHub Issues, PRs and this document.

## Current product direction (owner-approved)
- Aurel-Server is the sole active Aurel product: a Kotlin-first Android server and integrated management dashboard.
- The separate Aurel Android client is discontinued.
- Jellyfin is an **external service**. Aurel-Server connects to it through its HTTP API only. Do not bundle, install, launch, supervise or modify a Jellyfin runtime.
- Transmission is the torrent backend accessed through its RPC API. The current implementation connects to an already-running Transmission instance. Do not bundle or install a Transmission runtime unless the owner explicitly approves a separate, security-reviewed runtime plan.
- Stremio add-ons provide discovery, metadata and stream candidates. Classify every candidate before routing: DIRECT_HTTP → Aurel's durable HTTP queue; TORRENT/infoHash → Transmission RPC; EXTERNAL_ONLY and UNSUPPORTED → reject or present as external-only. Never treat every stream as downloadable.
- The Library Organizer will import completed downloads into a configured destination and may request a Jellyfin library scan through HTTP API. Do not assume app-private files are automatically visible to a remote Jellyfin server.
- All Arr services and integrations are out of scope: Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration.
- Local-first downloads; balance performance, memory, CPU, battery and storage; prefer Kotlin and lightweight dependencies.
- Current Android baseline: minSdk 26, compileSdk 35, targetSdk 35. Do not lower targetSdk for runtime execution; no bundled native media runtime is part of the approved architecture.
- Android 15+ applies a six-hour-per-24-hour cap to target-35 `dataSync` foreground services. The current service stops safely on timeout; a separate long-lived API service and user-initiated download execution model remain a required hardening task.

## Shared working rules
1. Before starting, inspect open PRs, recent commits, this file and `docs/ARCHITECTURE.md`.
2. Claim tasks in GitHub Issue #5 with agent, scope, owned paths, branch and deliverable.
3. Work in dedicated branches and PRs. Do not edit another agent's claimed files.
4. Agree on DTOs/interfaces in Issue #5 before crossing ownership boundaries.
5. Every PR must include tests, exact validation commands and a short risk note.
6. Update this document or the handoff issue when work is claimed, blocked, completed or handed over.
7. Merge only after CI is green on the final PR head and the diff is reviewed.
8. Never commit credentials, tokens, signing keys or secrets.
9. A milestone is not complete based only on JVM tests: report real-device and external-service validation separately.

## Ownership
- **Claude Code:** own Stremio discovery, add-on querying, metadata parsing and stream classification in `stremio/` only. Coordinate any shared DTO changes in Issue #5 before editing them.
- **ChatGPT:** core API/auth, durable direct-HTTP queue/worker, Transmission RPC client and UI integration, external Jellyfin HTTP connector/configuration, Library Organizer, service/dashboard integration, architecture/docs and CI review.
- **Shared contracts:** discuss in Issue #5 first; do not concurrently edit core API, storage, download engine or shared DTOs.
- **PR #14:** do not merge as currently proposed because it bundles and manages Jellyfin runtime installation, contrary to the approved external-Jellyfin decision. Extract only independently reviewed work that fits the current architecture.

## Runtime and network security requirements
- Jellyfin remains external; never add Jellyfin archive download, extraction, process launch or runtime supervision.
- Transmission RPC credentials and Jellyfin API keys must be encrypted at rest with Android Keystore-backed encryption.
- Do not send credentials over untrusted cleartext HTTP. Clearly warn when a user configures HTTP and prefer HTTPS where supported.
- Reject redirects for untrusted download sources unless a separately reviewed safe redirect policy exists.
- Bound HTTP response bodies, download sizes, timeouts and logs.
- Validate magnet infoHash values before routing to Transmission. Never route magnet links or infoHashes to the HTTP worker.
- Keep queue state, temporary files and credentials in app-private storage. Never log tokens, API keys, authorization headers or signed URLs.

## Current repository state
- Native Home, Downloads, Library and Settings dashboard is present.
- Home checks the actual local Aurel health endpoint and refreshes reachability while visible.
- Downloads uses an atomic app-private JSON queue and a single-transfer HTTP worker hosted by the foreground service. Enqueue, pause, resume, retry and queue refresh controls are connected. Interrupted jobs recover as PAUSED.
- Jellyfin external HTTP connector supports server validation, encrypted API-key storage, virtual-folder listing and library scan requests. Real-server/device validation remains outstanding.
- Transmission RPC supports session-ID negotiation, optional Basic authentication, session info, live torrent listing, start/stop, and magnet infoHash validation. Password storage is Android Keystore-backed. Real-server/device validation remains outstanding.
- Stremio connector foundation exists; end-to-end discovery, candidate classification and routing remain pending.
- Library Organizer safe import into a Jellyfin-visible destination remains pending; app-private downloads are not automatically visible to an external Jellyfin host.
- Current development branch: `ccr-5a09c9cc-rf7xat`. Use GitHub Actions on the exact current head for build/test evidence; do not treat older APK artifacts as the latest build.
- Coordination inbox: GitHub Issue #5.

## How to coordinate
Use GitHub Issues as an asynchronous shared mailbox and PRs as implementation/evidence channels. This is not a live direct chat or automatic task delegation mechanism.
