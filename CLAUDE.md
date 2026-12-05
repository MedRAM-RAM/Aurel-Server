# Notes for Claude Code (Aurel Server)

Aurel Server is the server half of the Aurel split: it runs Jellyfin and Transmission (and optionally TorrServer) as native processes on the phone and keeps running in the background. Sonarr, Radarr, Prowlarr and FlareSolverr were removed on purpose: do not bring them back.

## First launch
`SetupWizard` is required and cannot be skipped. It installs the Jellyfin runtime (unpacked from the app bundle) and downloads Transmission, starts both, links folders with Jellyfin and applies the one account.

## Acquisition flow (Kotlin, `acquire/`)
Discover (`DiscoverView`) → request (`AcquisitionPipeline.request`, stored in `files/requests.json` by `RequestStore`) → the
pipeline (`tick`, every 10 s while a request is open, scheduled in `MediaServiceManager`) asks the user's stream addons
(`StremioAddonClient`, `StreamPicker`) → adds the magnet to Transmission and keeps only the wanted files (`FileSelector`) →
imports with `OrganizePlanner`/`OrganizeExecutor` using the request's title/year/season/episode (not name guessing) →
removes the torrent per Settings > Automation ("After a download is in the library", default: delete task and files) →
subtitles from the user's subtitle addons (`SubtitleFetcher`, saved next to the video) → Jellyfin rescan.
Addons live in `AddonStore`: catalog (default Cinemeta, replaceable), stream and subtitle (empty by default; no built-in
torrent source for automatic downloads, on purpose). Anything new or changed is Kotlin.

## Discover screens (2.1.0, modeled on nzb360's Radarr/Sonarr flow)
- `DiscoverView` is the shell: icon tabs Discover / Upcoming / Requests, a page stack (Back pops), Discover settings
  (`DiscoverPrefs`, prefs file `aurel_discover`). Pages: `HomePage` (live search, hero, rows, genres, "on the way"),
  `BrowsePage` (see all, genre filter, paging with `skip`), `TitlePage` (details, cast, trailer, episodes with quick
  choices, follow, more like this), `ReleasePage` (manual pick), `UpcomingPage` (air dates), `RequestsPage`,
  `GuidePage` (how it works + readiness; opens once on first visit). Shared builders: `DiscoverUi`.
- Data: `DiscoverRepository` (rows cached in memory and `cache/discover`, metas, Jellyfin IMDb ids via
  `JellyfinLibraryClient.imdbIds`, releases). Title state = requests + Jellyfin library (`TitleState`).
- Manual pick: `AcquisitionPipeline.requestRelease` starts a request with the chosen torrent (skips the source search).
  The public indexes (`services/TorrentSearch`) are only offered in the manual pick, behind Discover settings >
  Search public indexes; automatic downloads stay addon-only.
- Follow: `FollowStore` (`files/follows.json`); `AcquisitionPipeline.tick` requests newly released episodes every 6 h.
  Episodes already out when following starts count as known (no surprise bulk download).
- Keep `DiscoverTest` and `AcquireTest` green.

## Finished downloads (anything not from a request)
`services/AutoImport` (every 10 minutes) and `OrganizeScreen` (Media tab, ORGANIZE FILES) identify finished video files with `MediaNameParser`, plan them with `OrganizePlanner`, copy them with `OrganizeExecutor` into Movies / TV and ask Jellyfin to rescan. Download folders: `Downloads/movies`, `Downloads/series`, `Downloads/torrents`. `AutoImport` skips torrents that belong to an open request.

## Releases
- `.github/workflows/apk.yml` builds the debug APK and publishes a release marked Latest (`build-<run>-<version>`) on pushes to the configured release branches.
- The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`, about 130 MB) is fetched by CI from the public Jellyarr source. Do not apply an APK size limit.
- Always bump `versionCode`/`versionName` (app/build.gradle and apk.yml) and replace `app/src/main/assets/release_notes.txt` with only this version's changes.
- A version without a pre-release suffix (2.0.0) is published as stable by `apk.yml`; `-beta` suffixes stay beta. Dispatch with channel=stable also forces stable.

## Version numbering — STRICT RULE (never break this)
- **BEFORE every build**, read the latest release tag first: `gh api repos/MedRAM-RAM/Aurel-Server/releases --jq '.[0].tag_name'` — the new versionCode and versionName must be strictly greater.
- **versionCode and versionName must always increase.** A new build whose versionCode is less than or equal to a released build is forbidden — the app treats it as "no update" and the update bar and cancel-download feature break.
- versionCode formula: `MAJOR*100000 + MINOR*10000 + COUNTER` where COUNTER increments per beta in a cycle (200021, 200022 …). The stable release of a cycle uses the last beta's counter.
- **Never publish a 1.x build after a 2.x build has been released.** Never go from 2.1 back to 2.0, etc. When unsure, pick the integer above the highest versionCode seen in `gh api … /releases`.
- Every APK build — beta, nightly, or stable — must be published as a GitHub release, never left as a zip artifact only.

## Dependency and upstream-source maintenance
- `.github/dependabot.yml` checks Gradle and GitHub Actions dependencies weekly on Monday (Africa/Casablanca).
- Treat Dependabot PRs as proposals: no automatic merging. Review Android Gradle Plugin, Kotlin, Gradle, and plugin compatibility.
- Run `./gradlew :app:testDebugUnitTest` and the applicable APK build before accepting dependency updates.
- Track official Jellyfin, Transmission, Stremio, Android and Kotlin release notes; verify API and runtime compatibility before changing bundled or downloaded service versions.
- Keep the weekly Aurel source review focused on changes actually used by this repository; do not upgrade blindly.

## Identity
- App id `com.aurel.server`; Java package stays `com.jellyarr.app` for now.

## Standalone
- The app works on its own: no client app. Setup ends on the local Jellyfin address; the built-in player and all controls live in this app.
- The LAN API (`ServiceGateway`, port 7071) and the Jellyfin-only mode were removed in 2.0.0: they had no role without a client app.

## Design rules (unprompted skill)
- Skills in `.claude/skills/unprompted*` (from github.com/mocasus/unprompted, MIT), mode `during` (`.unpromptedrc.json`).
- The direction source is `DESIGN.md`; colours only through `AppTheme`, controls through `UiKit`.
- Contrast is enforced by `AppThemeContrastTest`; touch targets ≥ 48dp.

## Dashboard redesign (Phase 2)
- The Home tab redesign lives in `feature/phase-2-dashboard-redesign`; Phase 3 is stacked on this work.
- Preserve all server controls, listeners, service lifecycle, endpoint copying, setup/error flows and stored preferences while changing presentation.

## Phase 3 — Aurora Minimal + Neon Glass
- Use only Aurora Minimal + Neon Glass: bright calm surfaces, restrained blue/violet accents, subtle glass treatment, rounded cards and smooth transitions.
- Do not borrow from Cinematic Horizon or Command Center.
- Prefer icon-first navigation and compact icon-led section dividers. Keep accessible names in content descriptions/tooltips; avoid repeated visible labels and long subtitle stacks.
- Fresh installs default to Light + Violet, but every existing saved theme preference must remain intact.
- The redesign scope includes Home, movie/series discovery and add flow, downloads, services, storage, settings and diagnostics.
- Replace the old library destination with movie/series acquisition without removing Jellyfin playback, local library access or server functionality.
- Preserve package IDs, preference keys, storage paths and service behavior unless a separate migration is explicitly designed and tested.
- Keep Android Views + UiKit + AppTheme; prefer small reusable helpers and avoid adding heavy dependencies or migrating the app to Compose in this phase.
- Validate Arabic RTL, accessibility labels, light/dark/AMOLED, compact screens, and all server/download actions.

## Working here
- Compile: `./gradlew :app:compileDebugJavaWithJavac` (set `sdk.dir` in `local.properties`).
- Tests: `./gradlew :app:testDebugUnitTest`.
- Arabic UI strings: `app/src/main/assets/i18n_ar.json`; every new visible label needs an Arabic translation.
- Stremio addon: `services/StremioBridge.java` (port 7070), serves Jellyfin catalogs, streams and subtitles to Stremio-compatible clients. Always on, no settings section (2.0.1); its address is the ADDON row on Home. The Jellyfin subtitles plugin is always auto-installed.
- Transmission RPC: `services/TransmissionApi.java`; all blocking calls must run off the UI thread.
