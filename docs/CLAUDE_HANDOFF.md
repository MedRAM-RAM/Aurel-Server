# Aurel / Aurel-Server — Claude Code Handoff

Last updated: 2026-12-04

This is the shared coordination record for ChatGPT and Claude Code. Read it before changing code and update it after every task.

## Product direction
- Aurel: Android control client for managing the server; target is Kotlin and lightweight Android technologies, with an experience comparable in purpose to nzb360.
- Aurel-Server: server/runtime and orchestration for media requests, downloads, local file organization and integrations.
- Jellyfin stays an independent service. It owns library scanning/indexing, playback, streaming, users and transcoding. Integrate through its API; do not reimplement these responsibilities.
- Owner choices: local downloads first; balanced resource/performance profile; internal Media Manager gradually replaces required Sonarr/Radarr roles; Stremio add-on support replaces the required Prowlarr role but is NOT assumed to be equivalent to indexer APIs; Jellyfin remains external and connectable.
- Do not modify the separate Jellyarr repository.

## Work completed

### Aurel repository
- Added six unit tests in src/api/gateway.rs on feature/stage-1-gateway-tests.
- Commit: 8ae031d40a743d5e96d60dc5e1c2df3b5e836b7b.
- PR #1: https://github.com/MedRAM-RAM/Aurel/pull/1
- CI run: https://github.com/MedRAM-RAM/Aurel/actions/runs/47341361381 — completed successfully, including Rust tests, APK build and signing verification.
- PR #1 was squash-merged on 2026-12-04. Merge commit: dd6b9f1009067f316599287751ccf695747da49c.
- GitHub Actions published beta Aurel 0.2.1 (build 5), ARM64 APK: https://github.com/MedRAM-RAM/Aurel/releases/tag/build-5-0.2.1
- Important: current Aurel client is Rust/Dioxus, not Kotlin. Kotlin migration is a future gradual target, not completed. Do not rewrite wholesale.

### Aurel-Server repository
- Inspected README, Gradle configuration, Android app module and APK workflow.
- Current repo contains an Android/Termux app/runtime with substantial Jellyarr-derived functionality, Java code and some Kotlin classes. README still describes old Jellyarr stack including Sonarr, Radarr and Prowlarr.
- Observed application ID com.aurel.server and version 1.0.4 / versionCode 100040.
- Created branch feature/stage-1-kotlin-server-foundation.
- Added docs/ARCHITECTURE.md, commit 9333210784cedf40d62d2b284e95cf24b7859a83.
- Opened PR #1: https://github.com/MedRAM-RAM/Aurel-Server/pull/1
- Workflow run #10: https://github.com/MedRAM-RAM/Aurel-Server/actions/runs/47343434601. It was pending at last check; re-check before acting. PR was not merged at last check.

## Target architecture
1. Aurel Android client: connection, dashboard, service controls, queues, library and settings.
2. Aurel-Server API: versioned HTTP API, health/status, auth boundary and config validation.
3. Media Manager: internal movie/series requests, monitoring and import coordination.
4. Download Engine: provider/client abstraction, local-first queue, progress, pause/resume, retries and completed-download handoff.
5. Stremio Add-on Engine: manifest and supported resource handling (catalog, metadata, streams). Add-ons are not automatically indexers or download providers.
6. Library Organizer: safe naming, collision handling, path validation and atomic import/move.
7. Jellyfin Connector: health, libraries/items and refresh via Jellyfin API.
8. Persistence/cache: lightweight local settings and metadata with schema versioning.
9. Jellyfin remains responsible for scanning/indexing, playback, streaming, users and transcoding.

## Planned stages
1. Foundation: verify Aurel evidence; establish Kotlin server-core boundaries, API/health/config contracts and tests; preserve all existing behavior.
2. Media Manager and Download Engine: internal media request lifecycle and local-first download queue with retry, cancellation, progress and recovery tests.
3. Jellyfin connector: authenticated, timeout-bounded API client for connection test, server info, libraries and refresh.
4. Stremio Add-on Engine: parse/validate manifests and model resources; compatibility tests; do not call it a drop-in indexer replacement.
5. Library organization: canonical path validation, traversal prevention, naming, collision planning, atomic import/move and Jellyfin refresh handoff.
6. Aurel client: connect to server API; dashboard, health, downloads, requests and library controls; Kotlin migration incrementally while preserving existing screens.
7. Performance: measure memory, CPU, I/O and background lifecycle on ARM64 devices; optimize from evidence.
8. End-to-end validation and stable releases: test request-to-download-to-import-to-Jellyfin-refresh, security, upgrades and production signing.

## Collaboration rules for Claude Code and ChatGPT
- Treat this file and docs/ARCHITECTURE.md as the shared contract.
- Before editing, inspect current branch, recent commits, open PRs and live workflow status. This document may be stale.
- Claim tasks in the table below before editing: owner, branch, scope and expected files.
- Use separate feature branches and small PRs. Never force-push or rewrite another agent's branch.
- Avoid concurrent edits to the same files. If overlap is unavoidable, coordinate and assign one file owner.
- Do not merge a PR created by the other agent without owner approval or explicit delegated permission.
- Run relevant unit tests and builds; record exact commands and results in PR.
- Never claim tests/build/merge/release/artifact success without verifiable CI or reproducible local evidence.
- Never commit secrets, tokens, signing keys or credentials; redact secrets from logs.
- Update this handoff with commit SHA, PR, workflow URL/status, test evidence and remaining risks.
- Prefer small interfaces, tests and incremental migration over broad speculative refactors.
- Do not remove Jellyarr-derived runtime/features until the owner approves the migration path and equivalent replacements are implemented and tested.

## Task ownership
| Work item | Owner | Status | Branch / PR |
|---|---|---|---|
| Aurel gateway tests | ChatGPT | Merged | feature/stage-1-gateway-tests / Aurel PR #1 |
| Aurel beta APK | GitHub Actions | Published | build-5-0.2.1 |
| Aurel-Server architecture doc | ChatGPT | PR open; CI pending at last check | feature/stage-1-kotlin-server-foundation / PR #1 |
| Kotlin server core and API health contract | Unassigned | Not started | Future branch |
| Media Manager and Download Engine | Unassigned | Planned | Stage 2 |
| Jellyfin Connector | Unassigned | Planned | Stage 3 |
| Stremio Add-on Engine | Unassigned | Planned | Stage 4 |
| Library Organizer | Unassigned | Planned | Stage 5 |
| Aurel client integration/Kotlin migration | Unassigned | Planned | Stage 6 |

## Immediate next actions
1. Re-check Aurel-Server PR #1 and workflow run #10; fix CI failures before merge.
2. Confirm with owner whether to keep current Jellyarr-derived code operational during migration and replace it capability by capability rather than deleting it immediately.
3. Inspect source tree and Gradle modules to find the smallest safe location for a pure Kotlin server-core module without Android dependencies.
4. Implement only the first tested foundation slice: domain/config models, health contract and tests. Do not combine a large media/download rewrite in the same PR.
5. Assign non-overlapping tasks between Claude Code and ChatGPT using the ownership table.

## Definition of done
A stage is complete only when implementation and tests are committed, CI tests and required builds pass, a PR is reviewed and merged, release artifacts are published only from verified builds with valid signing, and this handoff is updated with evidence and known limitations.