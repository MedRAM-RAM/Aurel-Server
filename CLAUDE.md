# Notes for Claude Code (Aurel Server)

Aurel Server is the server half of the Jellyarr split: it runs Jellyfin and Transmission (and optionally
TorrServer) as native processes on the phone and keeps running in the background. Sonarr, Radarr, Prowlarr and
FlareSolverr were removed on purpose: do not bring them back.

## First launch
`SetupWizard` is required and cannot be skipped. It installs the Jellyfin runtime (unpacked from the app bundle) and
downloads Transmission, starts both, links folders with Jellyfin and applies the one account.

## Finished downloads
`services/AutoImport` (every 10 minutes) and `OrganizeScreen` (Media tab, ORGANIZE FILES) identify finished video
files with `MediaNameParser`, plan them with `OrganizePlanner`, copy them with `OrganizeExecutor` into Movies / TV
and ask Jellyfin to rescan. Download folders: `Downloads/movies`, `Downloads/series`, `Downloads/torrents`.

## Releases
- `.github/workflows/apk.yml` builds the debug APK and publishes a release marked Latest (`build-<run>-<version>`) on every
  push to `ccr-*`, `claude/**`, `feature/**`.
- The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`, 130 MB) is not in this repo: CI fetches it
  from the public Jellyarr repo. Do not apply any APK size limit.
- Always bump `versionCode`/`versionName` (app/build.gradle and apk.yml) and replace
  `app/src/main/assets/release_notes.txt` with only this version's changes.
- Stable releases are the owner's call (dispatch apk.yml with channel=stable).

## Dependency maintenance
- `.github/dependabot.yml` checks Gradle and GitHub Actions dependencies weekly on Monday.
- Review each update for Android/Kotlin/Gradle compatibility; never enable automatic merging.
- Run `./gradlew :app:testDebugUnitTest` and the applicable APK build before accepting dependency changes.
- For runtime sources (Jellyfin, Transmission, Stremio), check official release notes and API compatibility before changing pinned versions.

## Identity
- App id `com.aurel.server`; Java package stays `com.jellyarr.app` for now.

## Gateway (for Aurel)
- `services/ServiceGateway.java`, port 7071: `/<key>/ping` and `POST /<key>/transmission` (RPC).

## Dashboard redesign (Phase 2)
- The Home tab is being refreshed in `feature/phase-2-dashboard-redesign` using the existing Android Views + `UiKit` + `AppTheme` system.
- Keep all existing server controls, listeners, service lifecycle, endpoint copying and setup/error flows intact when changing dashboard presentation.
- New dashboard labels must be added to `app/src/main/assets/i18n_ar.json` under `exact` with Arabic translations.
- Prefer small, reusable view helpers over adding dependencies or moving the whole app to Compose in this phase.

## Working here
- Build check: `./gradlew :app:compileDebugJavaWithJavac` (set `sdk.dir` in `local.properties`), tests:
  `./gradlew :app:testDebugUnitTest`.
- Arabic UI strings: `app/src/main/assets/i18n_ar.json`.
- Stremio addon `services/StremioBridge.java` (port 7070): serves the Jellyfin library, catalogs and subtitles.
