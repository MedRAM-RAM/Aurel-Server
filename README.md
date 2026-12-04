# Aurel-Server

Aurel-Server is a standalone, Kotlin-first Android server runtime with a versioned management API. It is the only active Aurel product in scope; the separate Aurel client application has been discontinued.

## Product boundaries
- Run the server API as an Android foreground service.
- Manage media requests and local-first HTTP downloads.
- Discover metadata and stream candidates from compatible Stremio add-ons; only verified direct HTTP(S) streams may enter the download queue.
- Connect to an independently installed Jellyfin server through its HTTP API.

Jellyfin remains responsible for media scanning/indexing, playback, streaming, users and transcoding. Aurel-Server does not embed or reimplement Jellyfin. Arr services and integrations (Sonarr, Radarr, Lidarr, Readarr, Prowlarr and related orchestration) are out of scope.

## Current implementation
- Kotlin Android application and foreground server service.
- Ktor CIO HTTP server on port 8787.
- Public `GET /api/v1/health` health probe.
- Bearer-token-protected `GET /api/v1/status`.
- Bearer-token-protected media request endpoints:
  - `GET /api/v1/media/requests`
  - `POST /api/v1/media/requests` with JSON `{"title":"Arrival","type":"movie"}` (type: `movie` or `series`).
- Media requests persisted locally in a schema-versioned JSON file using Android `AtomicFile`.

The durable Download Engine, API wiring for Jellyfin/Stremio, and Library Organizer are subsequent stages. Connector packages are kept isolated from core routes until their integration contracts are agreed.

## Build
Requires JDK 17 and Android SDK 35.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## API
Base URL: `http://<device-lan-ip>:8787/api/v1`

- `GET /health` (public)
- `GET /status` (Authorization: Bearer token)
- `GET /media/requests` (Authorization: Bearer token)
- `POST /media/requests` (Authorization: Bearer token)

The current alpha uses HTTP. Use only on a trusted LAN until TLS or a secure reverse proxy is configured. Keep the bearer token private.
