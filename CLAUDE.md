# Notes for Claude Code (Aurel Server)

Aurel Server is the server half of the Jellyarr split: it runs Jellyfin, Sonarr, Radarr, Prowlarr, Transmission
and TorrServer as native processes and keeps running in the background. The light app is **Aurel**
(repo MedRAM-RAM/Aurel, Rust/Dioxus). The old app (MedRAM-RAM/Jellyarr) stays as it is until it ships an update
telling its users to move here.

## Releases
- `.github/workflows/apk.yml` builds the debug APK and publishes a pre-release (`build-<run>-<version>`) on every
  push to `ccr-*`, `claude/**`, `feature/**`. After pushing, check the run and give the user the release link
  (https://github.com/MedRAM-RAM/Aurel-Server/releases) and the APK size.
- The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`, 130 MB) is not in this repo: CI fetches
  it from the public Jellyarr repo.
- Always bump `versionCode`/`versionName` (app/build.gradle and the defaults in apk.yml) and replace
  `app/src/main/assets/release_notes.txt` with only this version's changes.
- Stable releases are the owner's call (dispatch apk.yml with channel=stable).

## Identity
- App id `com.aurel.server` (`TermuxConstants.TERMUX_PACKAGE_NAME`); updates come from this repo's releases.
  The Java package stays `com.jellyarr.app` for now (renaming it is a large, separate change).
- Look: colors from the Aurel logo (cyan accent `#38B2DC`, dark surfaces), icon in `res/mipmap-*`.

## Gateway (for Aurel)
- `services/ServiceGateway.java`, port 7071, every route under a random key: `/<key>/ping`,
  `/<key>/radarr|sonarr|prowlarr/...` (REST proxy, the service's API key added here), `POST /<key>/transmission`
  (RPC). Calls that reveal API keys are refused. Home network only, never a public address.
  `getPairingLink()` gives the `aurel://pair?...` link Aurel pastes. Keep `ServiceGatewayTest` green.

## Working here (from Jellyarr)
- Build check: `./gradlew :app:compileDebugJavaWithJavac` (set `sdk.dir` in `local.properties`).
- Arabic UI strings: `app/src/main/assets/i18n_ar.json` (one line; edit with a JSON tool).
- Stremio addon `services/StremioBridge.java` (port 7070): tokens and API keys never in a URL or a log line.
- Keep `MediaNameParserTest`, `OrganizePlannerTest`, `OrganizeExecutorTest`, `ParallelDownloaderTest` and the
  subtitle sync tests green.
