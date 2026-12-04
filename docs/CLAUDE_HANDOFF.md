# Claude Code / ChatGPT Handoff
Updated 2026-12-04

## Owner decision
The owner explicitly authorized a complete replacement of the old Aurel-Server/Jellyarr-derived application code. Build the new product from a clean Kotlin-first implementation. Do not preserve old Jellyarr app features or dependencies unless the owner asks later. Jellyfin remains an independent external service.

## Completed
Aurel: six gateway unit tests added; PR #1 merged as dd6b9f1009067f316599287751ccf695747da49c. CI passed and beta APK 0.2.1 build 5 published: https://github.com/MedRAM-RAM/Aurel/releases/tag/build-5-0.2.1. Existing Aurel client is Rust/Dioxus; Kotlin migration is separate and gradual.

Aurel-Server: docs PR #1 merged as 5b887c8dcf726b50aeb713d347afa1a3bb081802. Old app was Jellyarr-derived Android/Termux Java/Kotlin. New clean rewrite branch: rewrite/kotlin-server-v2. This branch replaces old Gradle modules and application sources with a Kotlin Android app and embedded Ktor CIO API. Initial code includes foreground service, health endpoint, token-protected status endpoint and generated bearer token. This is alpha foundation only; the media/download/Jellyfin/Stremio/organizer engines are not implemented yet.

## Collaboration rules
Read this file and docs/ARCHITECTURE.md before editing. Check live branch/PR/workflow status before acting. Claim tasks in this file. Use separate branches and PRs; no force pushes or concurrent edits to the same files. Do not merge the other agent's PR without owner approval. Record exact test/build commands and evidence. Never claim unverified success. Do not reintroduce Jellyarr, Sonarr, Radarr, Prowlarr, Transmission or Termux legacy code.

## Tasks
| Task | Owner | Status |
|---|---|---|
| Aurel gateway tests and beta release | ChatGPT / Actions | Complete |
| Aurel-Server Kotlin foundation | ChatGPT | In progress |
| Media Manager and persistence | Unassigned | Planned |
| Download Engine | Unassigned | Planned |
| Jellyfin connector | Unassigned | Planned |
| Stremio add-on engine | Unassigned | Planned |
| Library organizer | Unassigned | Planned |
| Aurel client integration | Unassigned | Planned |
