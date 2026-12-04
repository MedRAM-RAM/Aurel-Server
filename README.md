# Aurel Server

Aurel Server is a Kotlin-first Android server runtime for the Aurel ecosystem. Version 2 is a clean replacement for the previous Jellyarr-derived application code.

## Responsibilities
- Run the Aurel Server API on the Android device.
- Orchestrate media requests, local-first downloads and safe library organization (future stages).
- Integrate with an independently installed Jellyfin server through its HTTP API.
- Discover and consume Stremio add-on manifests/resources where supported.

Jellyfin remains responsible for media scanning/indexing, playback, streaming, users and transcoding. Aurel Server does not embed or reimplement Jellyfin.

## Current alpha
- Kotlin Android app and foreground server service.
- Ktor CIO HTTP server on port 8787.
- GET /api/v1/health health probe.
- GET /api/v1/status protected by a generated 256-bit bearer token.
- Token persisted in app-private preferences.

The Media Manager, Download Engine, Jellyfin Connector, Stremio Add-on Engine and Library Organizer are not implemented yet.

## Build
Requires JDK 17 and Android SDK 35.
Run ./gradlew testDebugUnitTest and ./gradlew assembleDebug.

## API
Base URL: http://<device-lan-ip>:8787/api/v1
- GET /health
- GET /status with Authorization: Bearer <token>

The initial alpha uses HTTP. Use only on a trusted LAN until TLS or a secure reverse proxy is configured.
