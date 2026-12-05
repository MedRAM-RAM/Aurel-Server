# Aurel Server

<p>
  <a href="https://github.com/MedRAM-RAM/Aurel-Server/releases"><img src="https://img.shields.io/github/v/release/MedRAM-RAM/Aurel-Server?include_prereleases&style=flat-square&label=Release" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%20ARM64-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android ARM64" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL%20v3.0-F1C40F?style=flat-square" alt="GPLv3" /></a>
</p>

A home media server you carry in your pocket. Install one APK on an Android phone or TV box (ARM64) and it runs
**Jellyfin** and **Transmission** natively, without root, containers or a cloud account.

> **Version 2.0.1 (stable).** Builds are debug-signed, for sideload installs.

## Download
Get the newest APK from the [Releases page](https://github.com/MedRAM-RAM/Aurel-Server/releases)
(`AurelServer-v…-debug-universal.apk`, with its `.sha256` next to it). The APK is large (about 150 MB) because
the Jellyfin runtime is bundled inside it.

## First launch
The setup wizard is required and cannot be skipped. It:
1. asks for storage permission (battery and notification permissions are strongly advised),
2. creates one username and password for Jellyfin and Transmission,
3. installs Jellyfin (unpacked from the app) and downloads Transmission,
4. starts both, links their folders and applies the account.

Keep the phone on Wi-Fi and charging while it installs.

## Dashboard
The Home dashboard brings the server state, service controls, active download summary, client connection endpoints, and storage/playback health into one consistent surface system. The interface follows the selected AMOLED, dark, light or system theme and supports Arabic right-to-left layout. The redesign preserves the existing service lifecycle and setup flows.

## What it does
| Service | Port | Role |
|---|---|---|
| **Jellyfin** | `8096` | Your library, playback and transcoding on every device |
| **Transmission** | `9091` | The torrent downloader, with a native screen in the app |
| Stremio addon | `7070` | Your Jellyfin library, catalogs and subtitles for Stremio and Nuvio; always on, address on Home |

- **Title to library, in one app.** *Discover* browses and searches movies and series (Cinemeta by default, or any
  Stremio catalog addon). Choose a movie, episodes or a season; the stream addons you added supply torrent sources;
  Transmission downloads only the wanted files; they are placed in `Movies/` and `TV/` with the right names; the
  download task and its files are removed (Settings > Automation); subtitles are fetched from your subtitle addons;
  Jellyfin rescans. *Requests* shows each title's progress. Stream and subtitle addons start empty: add your own in
  Settings > Addons & Subtitles.
- **Other finished downloads → library.** Video files in `Downloads/movies`, `Downloads/series` and `Downloads/torrents`
  are identified from their names, copied into `Movies/` and `TV/`, and Jellyfin is asked to rescan (every 10
  minutes). **ORGANIZE FILES** in the Media tab does the same by hand, with a preview and undo.
- **Storage.** See every library folder per drive, move a library to another folder or drive, back up and restore.
- **Arabic and English** UI, right-to-left supported.

Sonarr, Radarr, Prowlarr and FlareSolverr are not part of this app.

## Media folders
```
JellyarrMedia/
├── Movies/               Jellyfin movies
├── TV/                   Jellyfin TV shows
└── Downloads/
    ├── movies/           Transmission saves movies here
    ├── series/           Transmission saves series here
    └── torrents/
```

## Build
JDK 17+, Android SDK 36 and NDK 29.0.14206865.

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`) is not in this repository: CI downloads it
from the public Jellyarr repository (see `.github/workflows/apk.yml`). A local build without it compiles and passes
the tests but cannot install Jellyfin.

## Releases
Every push to `main` (and to `ccr-*`, `claude/**` and `feature/**` branches) builds the APK and publishes a
release `build-<run>-<version>` (shown as Latest) with the APK and its SHA-256. Stable releases are started by hand from the
Actions tab (`apk.yml`, channel `stable`).

## License
GPL v3.0. See [LICENSE](LICENSE) and [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
