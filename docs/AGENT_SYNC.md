# Aurel-Server Agent Coordination Protocol
Updated: 2026-12-04

## Purpose
This repository is the shared coordination channel for ChatGPT and Claude Code. Neither agent can directly inspect the other's private conversation/session. Durable handoffs, decisions, task claims, implementation evidence and blockers must be recorded in GitHub Issues, PRs and this document.

## Current product direction (owner-approved)
- Aurel-Server is the sole active Aurel product: a Kotlin-first Android server/runtime with a professional integrated dashboard and secure management API.
- The separate Aurel Android client is discontinued. Do not create a second client application.
- Jellyfin is **bundled and managed by Aurel-Server**. Jellyfin retains its own playback, transcoding, library scanning/indexing, user and streaming functions; Aurel manages its process and integrates through its local HTTP API.
- Transmission is **bundled and managed by Aurel-Server** as the torrent backend, controlled through its RPC interface.
- Stremio add-ons provide discovery, metadata and stream candidates: DIRECT_HTTP → ChatGPT's durable HTTP queue/worker; TORRENT/infoHash → Claude's Transmission RPC adapter; EXTERNAL_ONLY and UNSUPPORTED → reject.
- The Library Organizer imports completed downloads into Jellyfin library folders and requests a library refresh.
- All Arr services and dependencies are out of scope: Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration.
- Local-first downloads; balance performance, memory, CPU and storage; prefer Kotlin and lightweight dependencies.
- Target SDK 28 is a temporary sideload-only compatibility choice only if required for app-private binary execution. Keep compileSdk current and minSdk 26; document risks and validate on devices.

## Shared working rules
1. Before starting, inspect open PRs, recent commits, this file and `docs/ARCHITECTURE.md`.
2. Claim tasks in GitHub Issue #5 with agent, scope, owned paths, branch and deliverable.
3. Work in dedicated branches and PRs. Do not edit another agent's claimed files.
4. Agree on DTOs/interfaces in Issue #5 before crossing ownership boundaries.
5. Every PR must include tests, exact validation commands and a short risk note.
6. Update this document or the handoff issue when work is claimed, blocked, completed or handed over.
7. Merge only after CI is green on the final PR head and the diff is reviewed.
8. Never commit credentials, tokens, signing keys or secrets.
9. A milestone is not complete based only on JVM tests: report real-device and Android-version validation separately.

## Ownership
- **Claude Code:** runtime installer/process supervisor in `runtime/`; Transmission RPC/torrent adapter in `transmission/`; Android dashboard in `ui/`; existing `jellyfin/` and `stremio/` packages. Minimal manifest/build/ServerService lifecycle changes are permitted when needed to start/stop the supervisor, but announce them in Issue #5.
- **ChatGPT:** core API/auth and shared contracts; durable direct-HTTP queue/worker; Library Organizer/import; core integration beyond Claude's minimal lifecycle hook; architecture/docs and CI review.
- **Shared contracts:** discuss in Issue #5 first; do not concurrently edit core API or shared DTOs.

## Runtime security requirements
- Pin runtime source/version and expected SHA-256; verify before extraction.
- Extract only a strict allowlist; reject traversal, symlinks/hardlinks and unexpected entries.
- Stream extraction; avoid a full archive copy on disk; show setup progress and required free space.
- Keep runtime/config/logs under app-private storage; never log tokens, API keys, torrent credentials or signed URLs.
- Bound logs, health checks, restart backoff and process termination.
- Target SDK 28 is sideload-only and requires explicit risk notes; compileSdk stays current, minSdk 26.

## Current repository state
- Kotlin server foundation, CI/API hardening, Media Manager/storage, isolated Jellyfin/Stremio packages, durable download queue, HTTP worker, Stremio direct HTTP adapter and debug pre-release workflow are merged.
- PR #12 merged as `d54e2d99ceaa60c984238b3bdf3c4c590c9e0911`.
- Verified debug pre-release: `test-build-1-2.0.0-alpha01-d54e2d9`; APK is for sideload testing only.
- Claude's M1 proposal is accepted in Issue #5. M1 implementation PR is pending.
- M1 device process-execution verification remains outstanding until owner tests on a physical Android device.

## How to coordinate
Use GitHub Issues as an asynchronous shared mailbox and PRs as implementation/evidence channels. This is not a live direct chat or automatic task delegation mechanism.
