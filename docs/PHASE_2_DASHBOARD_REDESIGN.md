# Phase 2 — Aurel Server dashboard redesign

## Scope
Refresh the Home dashboard and app chrome without changing the server architecture or replacing working service flows.

## Implemented
- Replaced the dense Home layout with a page title, primary server-status card, and clearly grouped sections.
- Added dedicated Services, Downloads, Connect, and Storage & Playback sections.
- Reused existing live status, uptime, service tile, setup progress, diagnostics, download query, endpoint copy, and health refresh logic.
- Kept the persistent Start / Restart / Stop action dock and its debounce/lifecycle behavior.
- Applied the existing theme-aware UiKit card and typography system.
- Changed the visible app chrome brand to Aurel Server and introduced a simple vector mark.
- Added Arabic translations for the new dashboard copy.
- Bumped beta metadata to 1.1.1-beta1 / 110002 for the APK workflow.

## Deliberately unchanged
- Jellyfin and Transmission runtime behavior.
- Stremio bridge and addon endpoints.
- Service installation and process supervision.
- Storage paths, account storage, backup format, and user preferences.
- Existing navigation destinations and setup wizard.

## Verification
- Source-level review completed for all touched UI entry points.
- Android compile and unit tests must be confirmed by the GitHub Actions run triggered by this branch.
- Manual device QA remains required for compact screens, Arabic RTL, light theme, AMOLED theme, server start/stop, download refresh, and endpoint copy.

## Notes for Claude Code
Review the generated APK and CI result before merging. Do not squash unrelated architecture or security changes into this UI-only phase. Fix any compile/test regressions on this branch, then merge to main when ready.
