# Autonomous Development Operating Guide

## Scope
This guide governs automated coding cycles for Aurel Server. The active product and architecture decisions are recorded in DEVELOPMENT_STATE.md and README.md.

## Required behavior
- Work only on the active development branch specified in DEVELOPMENT_STATE.md.
- Start every cycle by checking the current branch, working tree, latest commits, state log and project instructions.
- Continue from the next unfinished item; do not restart completed phases or rewrite stable modules without a demonstrated reason.
- Prefer small cohesive changes with tests over broad speculative refactors.
- Keep Kotlin and existing project conventions as the default. Do not introduce large frameworks for convenience.
- Preserve Arabic/English strings, RTL layouts, accessibility labels, and existing user data.
- Run unit tests and relevant Gradle checks. If the environment cannot run a test, state why.
- Update DEVELOPMENT_STATE.md at the end of every cycle, including exact test commands and results.
- Keep README and CHANGELOG accurate; never document unimplemented behavior as available.

## Security and release rules
- Never read, print, commit, or transmit secrets, signing keys, tokens, or credentials.
- Never change workflow definitions, branch protections, repository settings, or secret configuration from the coding agent.
- Never change applicationId, package identity, signing identity, minSdk, targetSdk, or permissions without a documented technical need and explicit review.
- Never silently replace the debug signing identity or claim a debug-signed APK is a production release.
- Do not publish releases from the coding agent. The separate scheduled release workflow increments versionCode/versionName and dispatches the established APK workflow.
- Never push directly to main. Work on feature/phase-3-aurora-ui and retain reviewability.

## Design direction
The current UI direction combines only design concepts 4 and 2, with design 4 as the foundation. Favor iconography and compact visual hierarchy; avoid excessive headings, duplicated labels, and crowded side or bottom navigation. Maintain consistency across dashboard, media, downloads, services, settings, setup and detail screens.

## Completion definition
A task is complete only when implementation, relevant validation, state-log update, and documentation (when user-visible) are all done. If tests fail, fix them or clearly record the blocker before moving on.
