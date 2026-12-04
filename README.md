# Aurel-Server

Aurel-Server is a Kotlin-first Android media server and management dashboard. It is designed to turn one Android device into a local-first media hub, with one integrated control surface for managed services, downloads and library organization.

> Product direction: one Aurel application only. The separate Aurel client is discontinued. Jellyfin and Transmission are managed by Aurel-Server. All Arr applications and integrations are out of scope.

## Product experience

The Android app is being redesigned around a modern, dark, mobile-first dashboard:

- **Overview** — server control, managed-service cards, device storage and network snapshot.
- **Downloads** — direct HTTP and torrent engine status, queue and transfer activity.
- **Library** — Jellyfin access and the download-to-library organization pipeline.
- **Settings** — API endpoint, protected bearer token, local network details and app preferences.

The dashboard uses a restrained deep-navy surface, Aurel cyan accent, clear status hierarchy, rounded service panels and compact bottom navigation. It is implemented with native Android views and Kotlin, without introducing a heavyweight UI framework.

The current dashboard is a product/UI foundation. It intentionally labels service runtime and end-to-end integrations as in progress until the corresponding backend is connected and verified. It does not fabricate live service health, download progress or library contents.

## System architecture

~~~text
Aurel-Server (Android / Kotlin)
├── Management dashboard
├── Ktor management API
├── Service supervisor
│   ├── Jellyfin runtime
│   └── Transmission runtime
├── Stremio discovery and stream classification
├── Direct HTTP download queue and worker
├── Transmission RPC torrent adapter
├── Library Organizer
└── App-private configuration, state and storage
~~~

### Managed services

- **Jellyfin** owns playback, transcoding, users, library scanning/indexing and streaming. Aurel installs/manages its runtime and integrates through its local HTTP API.
- **Transmission** is the torrent backend, controlled through its RPC interface.
- Both services are intended to run as managed child processes under the Android foreground service, with health checks, bounded logs, safe stop/restart and resource-aware supervision.

### Download routing

| Stremio candidate | Route | Policy |
|---|---|---|
| DIRECT_HTTP | Durable HTTP queue and worker | Validate URL/headers before enqueue |
| TORRENT / infoHash | Transmission RPC | Never send torrent hashes to the HTTP worker |
| EXTERNAL_ONLY | Reject | No direct-download backend |
| UNSUPPORTED | Reject | No fallback to an unsafe route |

Completed downloads are intended to pass through the Library Organizer: validate destination, stage safely, handle collisions, atomically import into Jellyfin library folders, then request a Jellyfin library refresh.

## Current implementation status

The repository contains a Kotlin Android application, an Android foreground service, a Ktor CIO API, bearer-token authentication, media-request persistence, isolated Jellyfin/Stremio connector foundations, a durable download-job model and a bounded HTTP worker with resume/recovery support.

The redesigned dashboard now provides the primary navigation and product surfaces. Backend capabilities are deliberately shown with honest integration states rather than simulated runtime data.

### Implemented foundations

- Android application using Kotlin and Java 17.
- Foreground ServerService lifecycle.
- Ktor CIO HTTP server on port 8787.
- Public GET /api/v1/health.
- Bearer-protected GET /api/v1/status.
- Bearer-protected media request endpoints:
  - GET /api/v1/media/requests
  - POST /api/v1/media/requests
- Local media-request persistence using Android AtomicFile and schema-versioned JSON.
- Isolated Jellyfin HTTP connector and Stremio add-on/stream-classification packages.
- Durable download job model and local queue storage with crash-recovery foundation.
- HTTP(S) download worker foundation with staging, bounded transfer, progress and range-resume validation.
- Stremio DIRECT_HTTP adapter foundation.
- Debug APK CI workflow.

### In progress / not yet verified end-to-end

- First-run Jellyfin runtime installation and Android process execution.
- Transmission runtime installation, RPC and torrent transfer integration.
- Service supervisor integration with the foreground service, API and dashboard.
- Live dashboard data binding to real service health and download queue state.
- End-to-end Stremio discovery, stream selection and download routing.
- Library Organizer import journal, collision handling and Jellyfin refresh.
- Real-device validation across Android versions and OEM battery policies.

PR #14 contains Claude Code's M1 managed-runtime/dashboard implementation proposal and is separate from the published baseline branch until merged. Review its latest state before integrating overlapping UI or lifecycle changes. The published baseline must not be described as containing unmerged PR code.

## API reference

Base URL:

~~~text
http://<device-lan-ip>:8787/api/v1
~~~

| Method | Endpoint | Authentication | Purpose |
|---|---|---|---|
| GET | /health | Public | Health probe |
| GET | /status | Bearer | Server status and API capabilities |
| GET | /media/requests | Bearer | List media requests |
| POST | /media/requests | Bearer | Create a movie or series request |

Example request:

~~~http
POST /api/v1/media/requests
Authorization: Bearer <token>
Content-Type: application/json

{
  "title": "Arrival",
  "type": "movie"
}
~~~

Supported media request types are movie and series. The token is generated and stored in app-private preferences. Do not share it or commit it to source control.

The current API uses HTTP. Use it only on a trusted LAN until TLS or a properly secured reverse proxy is configured. Do not expose the management API directly to the public internet.

## Android compatibility and runtime security

- minSdk: 26.
- compileSdk: 35.
- The published baseline currently targets SDK 35. Any later target-SDK change for app-private native process execution must be documented as a temporary, sideload-only compatibility decision and tested on real devices.
- Runtime binaries must come from pinned sources and be verified against independently trusted SHA-256 values before activation.
- Extractors must constrain writes to an explicit allowlist and reject path traversal, unsafe links and unexpected archive entries.
- Keep binaries, configuration, databases and logs in app-private storage.
- Bound network input sizes, process logs, health checks and restart backoff.
- Never log API tokens, authorization headers, torrent credentials or signed download URLs.
- Balance throughput against CPU, memory, battery and storage. Prefer Kotlin and lightweight dependencies.

A successful JVM test or CI build does not prove that native Jellyfin/Transmission binaries execute correctly on an Android device. Report CI results and physical-device validation separately.

## Build locally

Requirements:

- JDK 17.
- Android SDK Platform 35 and Build Tools 35.0.0.
- Android Gradle dependencies available to Gradle.

Run:

~~~bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleDebug
~~~

Debug APK output: app/build/outputs/apk/debug/

The debug build is for sideload testing. It is not a Play Store release and is not signed with a production signing key.

## Repository workflow and collaboration

- Repository: https://github.com/MedRAM-RAM/Aurel-Server
- Published baseline branch: ccr-5a09c9cc-rf7xat
- Coordination source: docs/AGENT_SYNC.md, docs/CLAUDE_HANDOFF.md and GitHub Issue #5.
- Claude Code and ChatGPT coordinate through GitHub issues, commits and pull requests; they do not share a live private session.
- Do not edit another agent's claimed files without recording the handoff in Issue #5.
- Every implementation PR should include tests, exact validation commands and a risk note.
- Merge only after review and CI is green on the final PR head.
- Never commit credentials, tokens, signing keys or private download URLs.

## Roadmap

1. **M1 — Managed services and dashboard:** verified Jellyfin/Transmission installation, process supervision, real service status and lifecycle controls.
2. **M2 — Downloads:** Stremio discovery, direct HTTP queue integration, Transmission RPC torrent routing, durable progress and recovery.
3. **M3 — Library organization:** safe import, collision handling, completion journal and Jellyfin refresh.
4. **M4 — Product quality:** Arabic/English localization, accessibility, profiling, security review and real-device matrix.

The dashboard can evolve independently of backend completion, but every control that claims to change a real service must be wired to the real supervisor before being marked operational.
