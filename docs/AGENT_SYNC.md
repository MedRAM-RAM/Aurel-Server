# Aurel-Server Agent Coordination Protocol
Updated: 2026-12-04

## Purpose
This repository is the shared coordination channel for ChatGPT and Claude Code. Neither agent can directly inspect the other agent's private conversation/session. All durable handoffs, decisions, task claims, implementation evidence, and blockers must be recorded here.

## Current product direction (owner-approved)
- Aurel-Server is the sole Aurel product in active scope: a standalone Kotlin-first server/runtime with its own management API.
- The separate Aurel Android client is discontinued. Do not create client app tasks, client integration milestones, or client-specific APIs.
- All Arr services and dependencies are out of scope: Sonarr, Radarr, Lidarr, Readarr, Prowlarr, and related Arr orchestration. Do not add or preserve integrations for them.
- Jellyfin remains an independent service. Integrate only through its HTTP API; do not reimplement playback, transcoding, users, scanning, or streaming.
- Stremio add-ons are discovery/metadata/stream providers, not assumed download/indexer backends. Validate whether a returned stream is actually downloadable before handing it to the download engine.
- Local-first downloads; balanced performance, memory, CPU, and storage; prefer Kotlin and lightweight dependencies.

## Shared working rules
1. Before starting, inspect open PRs, recent commits, this file, and `docs/ARCHITECTURE.md`.
2. Claim a task by posting a GitHub issue comment with: agent, scope, files/directories owned, branch, and expected deliverable.
3. Work in a dedicated branch and PR. Do not edit another agent's claimed files.
4. If a task crosses ownership boundaries, agree on DTOs/interfaces in an issue before coding.
5. Every PR must include tests, exact validation commands, and a short risk note.
6. Update this document or the handoff issue when a task is claimed, blocked, completed, or handed over.
7. Merge only after CI is green and the diff is reviewed. Never claim an unverified build/test.
8. Never commit credentials, tokens, signing keys, or secrets.

## Ownership proposal
- ChatGPT: core server/runtime, API/auth, media request lifecycle, persistence, download engine, library organizer, CI.
- Claude Code: `jellyfin/` connector and `stremio/` add-on integration, each isolated behind agreed interfaces.
- Shared contracts: discuss in GitHub issues first; do not concurrently edit core API or shared DTOs.

## Current known repository state
- Kotlin server foundation and initial authenticated API are merged.
- PR #4 (Media Manager + persistence) is open and must be diagnosed/revalidated before merge.
- Existing README/architecture/handoff text may still mention the discontinued Aurel client and Arr-era assumptions. Correct those references as part of the next documentation pass.
- No Claude implementation is considered complete unless its commits/PR are visible in this repository.

## How to coordinate
Use GitHub Issues as the task inbox and PRs as the implementation/evidence channel. The agent starting work comments on the issue; the other agent replies with interface decisions or conflicts. This is an asynchronous shared mailbox, not a live direct chat or automatic task delegation mechanism.
