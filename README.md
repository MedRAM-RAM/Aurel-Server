# Aurel-Server

Aurel-Server is a Kotlin-first Android application that turns an Android device into a local-first media and download hub. It combines the server control API, download orchestration, and library workflow in one application. The standalone Aurel client is discontinued.

> **Architecture decision:** Jellyfin is an external media server integrated through its HTTP API. Aurel-Server does not bundle, install, or launch Jellyfin. Arr applications and integrations are out of scope. Download execution is local-first; Transmission may be used as the torrent backend under Aurel's supervision.

## Product experience

The Android interface is being redesigned as a modern, native dashboard with four primary destinations:

- **Home** — Aurel control API, connected media components, device storage and network snapshot.
- **Downloads** — direct HTTP and torrent transfer engines, queue and activity.
- **Library** — external Jellyfin connection and the download-to-library organization pipeline.
- **Settings** — API endpoint, bearer token visibility/copy controls, network details and application information.

The visual system uses a deep navy foundation, Aurel cyan accent, high-contrast typography, rounded surfaces, compact status labels and bottom navigation. The current shell is built with native Android Views and Kotlin to keep UI overhead low; it does not require a heavyweight UI framework.

The dashboard is a real product surface, not a claim that every backend feature is complete. Any service, queue, or library feature that is not connected to live backend state is labelled as integration-in-progress or unavailable. No fake download progress, media items, or service health is presented.

## Architecture

```text
Aurel-Server (Android / Kotlin)
├── Native management dashboard
├── Ktor management API
├── Local-first download orchestration
│   ├── Direct HTTP(S) queue and worker
│   └── Torrent adapter → Transmission RPC
├── Stremio discovery and stream classification
├── Library Organizer
│   └── External Jellyfin HTTP API
└── App-private configuration, queue state and storage
```

### Core components

**Aurel management API**
- Runs locally on the Android device.
- Exposes health and authenticated management endpoints.
- Uses a generated bearer token; keep it private and restrict access to trusted networks.

**Download engine**
- Direct HTTP(S) transfers belong to the durable local queue and HTTP worker.
- Torrent candidates are routed to Transmission through its RPC interface.
- A torrent infoHash must never be sent to the HTTP worker.
- Stremio is a discovery and metadata/stream-provider ecosystem. Not every returned stream is directly downloadable. Candidates must be classified before routing.

**Jellyfin integration**
- Jellyfin remains an independently installed/existing media server.
- Aurel connects to its HTTP API for the supported library workflow.
- Playback, transcoding, users, metadata and media serving remain Jellyfin responsibilities.
- Jellyfin runtime installation or process supervision is deliberately not part of Aurel-Server.

**Library Organizer**
- Receives eligible completed downloads.
- Validates destination paths and file types.
- Stages imports safely and handles name collisions.
- Refreshes the external Jellyfin library through its HTTP API when that integration is available.

**Transmission**
- Transmission is the torrent engine candidate, controlled through its RPC API.
- Its installation, process lifecycle and device compatibility must be independently verified before the UI reports it as operational.

## Download routing policy

| Candidate type | Route | Policy |
|---|---|---|
| `DIRECT_HTTP` | Local HTTP queue and worker | Validate URL, headers, size limits and destination before enqueue |
| `TORRENT` / `infoHash` | Transmission RPC | Never route torrent hashes to the HTTP worker |
| `EXTERNAL_ONLY` | Reject as non-downloadable | Do not invent a download URL |
| `UNSUPPORTED` | Reject | No unsafe fallback |

## Current implementation status

The published baseline contains the Android/Kotlin application, foreground `ServerService`, Ktor CIO API foundation, bearer-token authentication, media-request persistence and the redesigned native dashboard shell. Additional download, Stremio, Jellyfin and organizer work must be evaluated against the exact branch/PR where it exists; do not assume an unmerged PR is present in this branch.

### Dashboard status

- Native Home, Downloads, Library and Settings destinations.
- Home probes the local `/api/v1/health` endpoint off the UI thread and refreshes reachability while visible; start/stop state is based on the actual HTTP response.
- Downloads reads the persisted app-private queue and shows saved status, byte totals and progress where available. This is not proof that a transfer worker is running.
- Library accepts an external Jellyfin URL and API key, validates the server and retrieves its virtual libraries.
- Jellyfin API keys are encrypted with AES-256-GCM using a key held by Android Keystore; only the server URL is stored as ordinary app-private preference data.
- Device storage and LAN address snapshot; API port and bearer-token reveal/copy controls.
- Transmission RPC can be configured with an optional username/password, negotiates the RPC session ID, checks server version, lists live torrents and supports start/stop. The password is encrypted with Android Keystore; no torrent is auto-added from an unclassified Stremio stream.
- Direct HTTP downloads now enter a durable app-private queue and execute through a single-transfer worker hosted by the foreground service. The UI exposes enqueue, pause, resume, retry and manual queue refresh; interrupted jobs recover as paused. Library Organizer safe import remains pending.

### Backend milestones

| Area | Status |
|---|---|
| Android app and Kotlin foundation | Present in baseline |
| Aurel foreground service and Ktor API | Foundation present; verify on device |
| Local media-request persistence | Foundation present |
| Direct HTTP durable queue and recovery | Foreground-service worker, persisted progress, pause/resume/retry and restart recovery implemented; physical-device and long-running transfer validation pending |
| Stremio discovery and stream classification | Connector foundation; end-to-end routing pending |
| Transmission RPC | Session negotiation, authenticated connection, live torrent listing and start/stop implemented; real-server/device validation and torrent enqueue routing pending |
| External Jellyfin HTTP API | URL/API-key setup, encrypted credential storage, connection validation and virtual-library listing implemented; physical-server validation pending |
| Library Organizer | Safe import workflow pending; external Jellyfin library-scan API is available |
| Live dashboard binding to backend state | Aurel API health, persisted download queue/controls and Transmission RPC/torrent controls connected; remaining backend bindings pending |
| Arabic/English localization and accessibility pass | Pending |

The exact state can change as commits land. Use CI results and tests from the current commit rather than treating this table as a release certification.

## API reference

Default base URL:

```text
http://<device-lan-ip>:8787/api/v1
```

| Method | Endpoint | Authentication | Purpose |
|---|---|---|---|
| GET | `/health` | Public | Health probe |
| GET | `/status` | Bearer | Server status and capabilities |
| GET | `/media/requests` | Bearer | List media requests |
| POST | `/media/requests` | Bearer | Create a movie or series request |

Example:

```http
POST /api/v1/media/requests
Authorization: Bearer <token>
Content-Type: application/json

{
  "title": "Arrival",
  "type": "movie"
}
```

Supported media request types are `movie` and `series`. The token is generated and stored in app-private preferences. Never share it or commit it to source control.

The management API currently uses HTTP. Use it only on a trusted LAN until TLS or a properly secured reverse proxy is configured. Do not expose the API directly to the public internet.

## Compatibility and security principles

- Kotlin-first implementation; prefer lightweight dependencies and balanced resource use.
- JDK 17 for development.
- Keep configuration, databases, queue state and logs in app-private storage.
- Validate remote metadata and download URLs before use.
- Enforce transfer size/time limits and bounded logs.
- Never log bearer tokens, authorization headers, torrent credentials or signed download URLs.
- Use safe staging and atomic file operations for downloads and imports.
- Reject path traversal and unsafe archive entries.
- Verify executable/runtime artifacts against pinned, independently trusted checksums if native runtimes are ever introduced.
- Balance throughput against CPU, memory, battery and storage.

Android 15+ applies a six-hour-per-24-hour limit to `dataSync` foreground services for apps targeting API 35. The current foreground service handles this timeout by stopping cleanly and allowing interrupted downloads to recover as paused. A future hardening step must separate the long-lived local API service from download execution (for example, user-initiated data transfer jobs) before claiming an always-on service on Android 15/16.

A successful JVM test or CI build does not prove that a third-party server or native binary works on a physical Android device. Report build/test evidence and real-device validation separately.

## Build locally

Requirements:
- JDK 17.
- Android SDK Platform 35.
- Android Build Tools 35.0.0.
- Network access for Gradle dependencies.

Run:

```bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleDebug
```

Debug APK output:

```text
app/build/outputs/apk/debug/
```

The debug APK is intended for sideload testing. It is not a Play Store release and is not signed with a production signing key.

## Repository workflow

- Repository: https://github.com/MedRAM-RAM/Aurel-Server
- Published baseline branch: `ccr-5a09c9cc-rf7xat`
- Agent coordination: [GitHub Issue #5](https://github.com/MedRAM-RAM/Aurel-Server/issues/5)
- Review open PRs before assuming their changes are present in the published baseline.
- Claude Code and ChatGPT coordinate through GitHub issues, commits and pull requests; there is no shared live private session.
- Do not overwrite another agent's claimed files without recording a handoff in Issue #5.
- Every implementation change should include relevant tests, exact validation commands and a risk note.
- Merge only after review and CI is green on the final PR head.
- Never commit credentials, tokens, signing keys or private download URLs.

## Roadmap

1. **Dashboard foundation** — complete the visual system, responsive layouts, empty/error/loading states and accessibility.
2. **Download engine** — durable direct HTTP queue/worker integration, Transmission real-device validation and safe torrent enqueue routing, progress, cancellation and crash recovery.
3. **Stremio integration** — discovery, metadata and strict stream classification before download routing.
4. **External Jellyfin integration** — implement library refresh controls and verify against a real Jellyfin server; credentials are stored encrypted.
5. **Library Organizer** — safe import, collision handling, completion journal and Jellyfin refresh.
6. **Product hardening** — Arabic/English localization, security review, profiling and a real-device Android/OEM validation matrix.

The UI may be developed ahead of backend completion, but a control must not be labelled operational until it invokes the real backend and reports its real state.
