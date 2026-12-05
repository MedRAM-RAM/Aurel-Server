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
torrent source, on purpose). Anything new or changed is Kotlin.

## Finished downloads (anything not from a request)
`services/AutoImport` (every 10 minutes) and `OrganizeScreen` (Media tab, ORGANIZE FILES) identify finished video files with `MediaNameParser`, plan them with `OrganizePlanner`, copy them with `OrganizeExecutor` into Movies / TV and ask Jellyfin to rescan. Download folders: `Downloads/movies`, `Downloads/series`, `Downloads/torrents`. `AutoImport` skips torrents that belong to an open request.

## Releases
- `.github/workflows/apk.yml` builds the debug APK and publishes a release marked Latest (`build-<run>-<version>`) on pushes to the configured release branches.
- The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`, about 130 MB) is fetched by CI from the public Jellyarr source. Do not apply an APK size limit.
- Always bump `versionCode`/`versionName` (app/build.gradle and apk.yml) and replace `app/src/main/assets/release_notes.txt` with only this version's changes.
- A version without a pre-release suffix (2.0.0) is published as stable by `apk.yml`; `-beta` suffixes stay beta. Dispatch with channel=stable also forces stable.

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
