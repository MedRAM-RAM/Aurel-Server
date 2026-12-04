# Aurel Server Architecture

Aurel is the Android control client. Aurel-Server is the Kotlin-first Android server runtime and orchestration API. Jellyfin remains an independent media server connected over its HTTP API and owns library scanning/indexing, playback, streaming, users and transcoding.

Components:
1. Versioned Server API and authentication.
2. Internal Media Manager for movie/series request lifecycle.
3. Local-first Download Engine with queue, progress, retries and recovery.
4. Stremio Add-on Engine for manifests, catalog, metadata and streams; add-ons are not automatically indexers.
5. Library Organizer with canonical path validation and atomic import.
6. Jellyfin Connector for connection checks, library discovery and refresh.
7. Lightweight persistence/cache with schema versioning.

Kotlin/JVM is used for domain/orchestration; Android APIs stay in platform adapters. Prefer small dependencies and balanced resource use. Protect APIs and never log secrets.

Stages: server foundation; Media Manager and Download Engine; Jellyfin connector; Stremio engine; library organization; Aurel integration; profiling; end-to-end validation.
