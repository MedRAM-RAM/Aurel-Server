# Aurel Server

Aurel Server is a Kotlin-first Android server runtime for the Aurel ecosystem. Version 2 is a clean replacement for the previous Jellyarr-derived application code.

## Responsibilities
- Run the Aurel Server API on the Android device.
- Orchestrate media requests, local-first downloads and safe library organization.
- Integrate with an independently installed Jellyfin server through its HTTP API.
- Discover and consume Stremio add-on manifests/resources where supported.

Jellyfin remains responsible for media scanning/indexing, playback, streaming, users and transcoding. Aurel Server does not embed or reimplement Jellyfin.

## Current alpha
- Kotlin Android app and foreground server service.
- Ktor CIO HTTP server on port 8787.
- Public GET /api/v1/health health probe.
- Bearer-token-protected GET /api/v1/status.
- Bearer-token-protected media request endpoints:
  - GET /api/v1/media/requests
  - POST /api/v1/media/requests with JSON {"title":"Arrival","type":"movie"} (type: movie or series).
- Media requests stored locally in a versioned JSON file using Android AtomicFile.

The Download Engine, Jellyfin Connector, Stremio Add-on Engine and Library Organizer remain future stages.

## Build
Requires JDK 17 and Android SDK 35.
Run ./gradlew testDebugUnitTest and ./gradlew assembleDebug.

## API
Base URL: http://<device-lan-ip>:8787/api/v1
- GET /health (public)
- GET /status (Authorization: Bearer <token>)
- GET /media/requests (Authorization: Bearer <token>)
- POST /media/requests (Authorization: Bearer <token>)

The initial alpha uses HTTP. Use only on a trusted LAN until TLS or a secure reverse proxy is configured. Keep the bearer token private.
