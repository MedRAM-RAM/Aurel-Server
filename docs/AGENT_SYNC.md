# Aurel-Server Agent Coordination Protocol
Updated: 2026-12-04

## Purpose
This repository is the shared coordination channel for ChatGPT and Claude Code. Neither agent can directly inspect the other's private conversation/session. Durable handoffs, decisions, task claims, implementation evidence and blockers must be recorded in GitHub Issues, PRs and this document.

## Current product direction (owner-approved)
- Aurel-Server is the sole active Aurel product: a standalone Kotlin-first server/runtime with its own management API.
- The separate Aurel Android client is discontinued. Do not create client app tasks, client integration milestones or client-specific APIs.
- All Arr services and dependencies are out of scope: Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration.
- Jellyfin remains an independent service. Integrate only through its HTTP API; do not reimplement playback, transcoding, users, scanning or streaming.
- Stremio add-ons provide discovery, metadata and stream candidates. Validate actual downloadability before passing a candidate to the Download Engine.
- Local-first downloads; balance performance, memory, CPU and storage; prefer Kotlin and lightweight dependencies.

## Shared working rules
1. Before starting, inspect open PRs, recent commits, this file and `docs/ARCHITECTURE.md`.
2. Claim tasks in a GitHub issue comment with agent, scope, owned paths, branch and deliverable.
3. Work in dedicated branches and PRs. Do not edit another agent's claimed files.
4. Agree on DTOs/interfaces in an issue before crossing ownership boundaries.
5. Every PR must include tests, exact validation commands and a short risk note.
6. Update this document or the handoff issue when work is claimed, blocked, completed or handed over.
7. Merge only after CI is green on the final PR head and the diff is reviewed.
8. Never commit credentials, tokens, signing keys or secrets.

## Ownership
- ChatGPT: core server/runtime, API/auth, media request lifecycle, persistence, Download Engine, Library Organizer and CI.
- Claude Code: isolated `jellyfin/` connector and `stremio/` add-on integration.
- Shared contracts: discuss in GitHub issues first; do not concurrently edit core API or shared DTOs.

## Current repository state
- Kotlin server foundation and CI/API hardening are merged.
- PR #4 (Media Manager + persistence) is merged; CI passed unit tests and debug APK assembly.
- PR #7 (Jellyfin + Stremio isolated packages) remains open. It must be synced with the updated default branch and CI must pass on its final head before merge.
- Issue #8 tracks the local-first Download Engine, owned by ChatGPT.
- Legacy documentation is being aligned with the discontinued client and Arr-free scope.

## How to coordinate
Use GitHub Issues as an asynchronous shared mailbox and PRs as implementation/evidence channels. This is not a live direct chat or automatic task delegation mechanism.
