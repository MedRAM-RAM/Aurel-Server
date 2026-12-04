# Aurel Server — Autonomous Development State

Last updated: 2026-12-04
Active branch: `feature/phase-3-aurora-ui`
Development mode: autonomous, incremental, test-first where practical

## Fixed product decisions
- Aurel-Server is the self-hosted Android media server.
- The separate Aurel app is the server-management client; do not revive the retired Arr-based client architecture.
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
- [ ] Audit setup wizard and service lifecycle against the current server-first architecture.
- [ ] Audit Transmission, Jellyfin, Stremio addon and Gateway reliability.
- [ ] Improve test coverage for critical service lifecycle and storage flows.
- [ ] Validate full APK build and installation on a real ARM64 Android device.

## Session log
### 2026-12-04 — Automation bootstrap
- Prepared autonomous development workflow configuration in a separate setup branch.
- Updated the active branch APK workflow to read versionCode/versionName from app/build.gradle.
- Removed automatic APK builds on every feature-branch push; scheduled versioned builds dispatch the APK workflow instead.
- Runtime validation is pending until OPENAI_API_KEY is added to GitHub Actions secrets and the automation setup is merged into the default branch.
- Next task: review the current dashboard implementation and identify the highest-impact incomplete screen/interaction.
