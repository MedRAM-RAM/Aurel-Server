# Aurel Server — Autonomous Development State

Last updated: 2026-12-04
Active branch: `feature/phase-3-aurora-ui`
Development mode: autonomous, incremental, test-first where practical

## Fixed product decisions
- Aurel-Server is the self-hosted Android media server.
- The separate Aurel client app has been retired; Aurel Server is the sole active product. Do not restore the client app or the retired Arr-based architecture.
- Local-first downloads; balanced performance and feature depth.
- Kotlin-first implementation and lightweight dependencies.
- Jellyfin is the media server integration. Transmission is the downloader.
- Do not reintroduce Sonarr, Radarr, Prowlarr, or FlareSolverr.
- Preserve Arabic/English localization and RTL behavior.
- Never publish an unverified or failed build as a release.

## Current known baseline
- Dashboard redesign work exists on this branch.
- Current Android version is read directly from `app/build.gradle`.
- APK workflow is `.github/workflows/apk.yml`; it builds ARM64 debug APKs and publishes APK plus SHA-256.
- CI obtains the Jellyfin runtime bundle from the public Jellyarr repository.
- Debug signing is for sideload testing only, not a trusted production signing identity.

## Autonomous cycle protocol
1. Read this file, `docs/AUTONOMOUS_DEVELOPMENT.md`, README, CLAUDE.md and the relevant implementation before editing.
2. Inspect git status and recent commits; preserve unrelated changes.
3. Select the highest-priority unfinished task in the roadmap or a concrete defect discovered in code.
4. Implement one coherent, reviewable increment.
5. Run the narrowest relevant tests, then broader checks when feasible.
6. Record exact files changed, commands run, outcomes, and any blockers below.
7. Choose the next task explicitly. Do not claim completion without evidence.

## Current progress
- [x] Phase 2 dashboard redesign groundwork is present on this branch.
- [x] Phase 3 Aurora UI branch exists and is the active development base.
- [x] Added persistent development-state file for cross-session continuity.
- [ ] Review all dashboard and navigation screens for consistent design-system use.
- [x] Extracted and unit-tested torrent input normalization/validation; wired it into the Add flow.
- [ ] Audit setup wizard and service lifecycle against the current server-first architecture.
- [ ] Audit Transmission, Jellyfin, Stremio addon and Gateway reliability.
- [ ] Improve test coverage for critical service lifecycle and storage flows.
- [ ] Run the new torrent-input parser JVM tests in CI and fix any failures.
- [ ] Validate full APK build and installation on a real ARM64 Android device.

## Session log
### 2026-12-04 — Acquisition input validation
- Added Kotlin `TorrentInputParser` to normalize 40-character hex and 32-character base32 BitTorrent info hashes, validate magnet `btih`/`btmh` identifiers and HTTP(S) URLs, and de-duplicate entries without changing input order.
- Wired the Add tab to the parser and localized its validation messages in Arabic.
- Added JVM unit tests for valid/invalid hashes, magnet identifiers, HTTP(S) URLs, blank input, and stable de-duplication.
- Validation status: source and tests committed; CI test/build result pending.

### 2026-12-04 — Automation bootstrap
- Added and merged autonomous workflow configuration via Aurel-Server PR #17; scheduled workflow is now on the default branch.
- Configured Codex cycles every 15 minutes against this active feature branch, with persistent state and guarded workspace-only edits.
- Updated this branch APK workflow to read versionCode/versionName from app/build.gradle and avoid cancelling an in-progress release build.
- Removed APK builds on every feature-branch push; the scheduled version bump dispatches the established APK workflow about every 30 minutes.
- Runtime activation is pending the repository secret OPENAI_API_KEY. No API key was available to configure from this session.
- Next task: review the current dashboard implementation and identify the highest-impact incomplete screen/interaction.

### 2026-12-04 — Architecture decision correction
- Corrected the persistent state file: the separate Aurel client app is retired; Aurel Server is the only active product. This aligns the handoff with the user's confirmed server-only direction.


### 2026-12-05 — Media library visual hierarchy
- Enlarged Jellyfin artwork in browse and recently-watched rows from 40dp to 62dp wide (2:3 posters) so media identity is legible at a glance.
- Rebalanced row spacing and typography, and replaced the repeated wide Delete button with a compact, accessible overflow-style action while retaining the same confirmation and delete operation.
- Added a restrained blue-to-violet Aurora accent rail to the Add media hero card; no catalog/search provider or fake results were introduced.
- Preserved Jellyfin browsing, watched-state, series navigation and deletion behavior.
- Validation: source-level edit assertions passed; APK build and unit-test workflow validation pending.


### 2026-12-05 — Settings navigation simplification
- Replaced plain uppercase settings category labels with compact icon-led group dividers using the existing Aurora accent and section iconography.
- Removed repeated visible one-line subtitles from every settings destination to reduce vertical clutter; preserved their meaning in each row's accessibility description and tooltip.
- Kept all settings destinations, detail pages, click targets, and underlying settings content unchanged.
- Validation: source-level edit assertions passed; APK workflow validation pending.

### 2026-12-05 — Branch consolidation, standalone mode, unprompted design rules
- Merged `feature/phase-3-aurora-ui`, `feature/phase-2-dashboard-redesign`, `ccr-0441deb3-yuusa7` and `automation/aurel-autonomous-loop` into `main`.
- Fixed `TorrentInputParser`: `java.net.URI` treats `magnet:?...` as opaque (null query), so every magnet link and bare info hash was rejected. Magnet queries are now read directly; the 2 failing tests pass.
- Standalone: setup ends on the local Jellyfin address (no client app). The LAN API was removed in 2.0.0.
- Installed the unprompted skill in `.claude/skills/`, added `DESIGN.md` and `.unpromptedrc.json`.
- Contrast (A-01): light warning/danger, Ocean and Amber light accents and AMOLED muted text raised to ≥ 4.5:1; `AppThemeContrastTest` enforces it for every theme.
- Touch targets (A-08): buttons 48dp, chips ≥ 40dp.
- CI runs `:app:testDebugUnitTest` before building/publishing the APK.
- Validation: `./gradlew :app:compileDebugJavaWithJavac :app:testDebugUnitTest` passed locally (152 tests). Device install not tested.


### 2026-12-05 — 2.0.0: title-to-library flow
- Added `acquire/` (Kotlin): addon client and parsers, source picker, request store, pipeline, subtitle fetcher, `DiscoverView` (Discover + Requests tabs) and `AddonSettingsView` (Settings > Addons & Subtitles).
- Removed the LAN API (`ServiceGateway`), the Jellyfin-only mode switch and the dead `movie_streamer_mode` flag.
- Version 2.0.0 (versionCode 200000), stable. Validation: 15 JVM tests in `AcquireTest`; the flow has not run on a device yet.

### 2026-12-05 — 2.0.1: Stremio & Nuvio section removed
- Deleted the settings section; the Jellyarr addon (StremioBridge) and the Jellyfin subtitles plugin are always on. Addon address: ADDON row on Home. TorrServer can no longer be installed from the UI.
