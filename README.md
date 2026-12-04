# Aurel Server

A home media server you carry in your pocket. Install one APK on an Android phone or TV box (ARM64) and it runs
**Jellyfin** and **Transmission** natively, without root, containers or a cloud account.

## First launch
The setup wizard is required. It installs Jellyfin and Transmission, starts them, links their folders, and applies
one username and password to both. Keep the phone on Wi-Fi and charging; the download is large.

## What it does
- **Jellyfin** (port 8096): your library, playback and transcoding on every device.
- **Transmission** (port 9091): the torrent downloader, with a native screen in the app.
- **Finished downloads → library.** Video files in `Downloads/movies`, `Downloads/series` and `Downloads/torrents`
  are identified from their names, copied into `Movies/` and `TV/`, and Jellyfin is asked to rescan.
  Run it by hand from the Media tab with **ORGANIZE FILES** (preview, move/copy, undo).
- **Stremio addon** (port 7070): your Jellyfin library, catalogs and subtitles for Stremio and Nuvio.
- **Storage:** library folders per drive, move a library to another folder or drive, backups.
- Arabic and English UI.

Sonarr, Radarr, Prowlarr and FlareSolverr are not part of this app.

## Build
JDK 17+ and Android SDK 36 with NDK 29.0.14206865.

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The Jellyfin runtime bundle (`assets/jellyfin-bootstrap.tar.xz.part_*`) is fetched by CI from the public Jellyarr
repository; see `.github/workflows/apk.yml`.

## Releases
Every push to a `ccr-*`, `claude/**` or `feature/**` branch publishes a beta pre-release with the APK and its
SHA-256. Builds are debug-signed and for sideload testing.
