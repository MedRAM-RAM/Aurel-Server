---
name: android-dev-standards
description: Baseline for every Android, Kotlin, Java, Gradle, APK, test, UI or service change in Aurel Server. Load it first on any code task in this repository; it says which installed skill to load next, which rules win when skills disagree, and what to run before calling the work done.
---

# Aurel Server: Android standards

Load this before any change to `app/`, `terminal-*`, `termux-shared`, Gradle files or `.github/workflows/apk.yml`.
`CLAUDE.md` and `DESIGN.md` outrank everything here; this file outranks the third-party skills.

## The stack is fixed

| Area | What the project uses | Rule |
|---|---|---|
| UI | Android Views + `UiKit` + `AppTheme` (Aurora Minimal + Neon Glass) | No Compose, no XML-to-Compose migration in this phase. Ignore skill advice that assumes Compose. |
| Language | Java, with Kotlin for new self-contained code (e.g. `TorrentInputParser.kt`) | New Kotlin is fine; do not rewrite working Java just to convert it. |
| Async | Threads/executors + main-thread handlers | All blocking work (Transmission RPC, Jellyfin HTTP, file IO, process control) off the UI thread. Do not add coroutines to a class that does not already need them. |
| DI | Manual construction | Do not add Hilt, Koin or Dagger. |
| Storage | `SharedPreferences` (`fishbowl_settings` and others), files under the media root | Keep every preference key and path. No DataStore/Room migration without a designed, tested migration. |
| Tests | JUnit 4.13.2 + Robolectric 4.17 + org.json, JVM only | Prefer fakes. No Mockito/MockK unless a fake is impractical and the owner agrees. |
| Build | AGP 8.13.x, Gradle 9.5.x, Kotlin 2.1.x, debug APK (arm64-v8a) in CI | No APK size limit. Version bump + `release_notes.txt` on every published build. |

## Architecture (MVVM / Clean, where it pays)

The app is a service host, not a feature-module app. Apply layering to new and touched code, in proportion:

- **Services** (`services/`, `JellyfinServerService`, `MediaServiceManager`): lifecycle and processes only. No view code.
- **Logic** (parsers, planners, API clients such as `MediaNameParser`, `OrganizePlanner`, `TransmissionApi`): plain classes
  with no `Activity`/`View` dependency, so they are unit-testable on the JVM. New business rules go here, not in a view.
- **Presentation**: a screen class builds views from `UiKit` and renders one state object. When a screen grows past a few
  independent async results, give it a small state holder (a plain class, or an `androidx.lifecycle.ViewModel` if the
  dependency is already on the classpath) that exposes one immutable state and takes user intents as methods.
- Errors become a state with "what happened + what to do next" (`UiKit.error`), never a raw exception message.
- Do not create interfaces, use-case classes or modules with a single caller "for architecture". Extract when there is a
  second caller or a test needs the seam.

## Which skill to load

| Task | Load |
|---|---|
| Any UI screen, layout, control, motion | `unprompted` (mode `during`) + `DESIGN.md`; `android-ux` for M3 metrics and the 10-category audit; `unprompted-a11y` for contrast/labels |
| Copy, labels, release notes | `unprompted-copywriting` (and add the Arabic string in `assets/i18n_ar.json`) |
| Code cleanup | `unprompted-code` |
| Threads, executors, Kotlin coroutines/Flow | `kotlin-concurrency-and-flow`; `anr-audit-and-fix` for anything on the main thread |
| Kotlin branching / API shape | `kotlin-control-flow`, `kotlin-api-design` |
| Crash, ANR, wrong state, R8 stack trace | `android-debugging` (root cause first), then `anr-audit-and-fix` for ANR dumps |
| Writing or fixing tests | `choosing-what-to-test` → `picking-test-doubles` → `configuring-junit4-on-android` / `using-robolectric-correctly`; `testing-setup` for strategy-level work |
| Manifest, exported components, PendingIntent, tile, receivers | `android-intent-security`, `android-permissions-security` |
| `terminal-emulator` JNI / `termux.c` | `android-jni-security` |
| Slow build, CI time, configuration cache | `gradle-build-performance` |
| APK size, keep rules, minify | `r8-analyzer` |
| Dependabot AGP/Gradle/Kotlin bump, AGP 9 | `agp-9-upgrade` (read it; do not apply its steps without running the tests) |
| Project website / landing page (not the app) | `scrolltide-ai-studio` |

## When skills disagree

1. `CLAUDE.md` → `DESIGN.md` → this file → the third-party skill.
2. Compose-only advice (edge-to-edge in Compose, `collectAsStateWithLifecycle`, stability) does not apply to Views; take
   the principle (insets handled, state collected with the lifecycle, no work in draw) and implement it with Views.
3. `android-ux` colour/spacing numbers yield to `AppTheme`/`UiKit` tokens; its 48dp touch target and accessibility rules
   stand (they match `DESIGN.md`).
4. Skills that suggest Hilt, Room, Retrofit, DataStore, Koin or new modules: note the idea, do not adopt it in a routine task.
5. `scrolltide-ai-studio` is for websites only. It never changes the app's look.

## Before saying it is done

- `./gradlew :app:compileDebugJavaWithJavac` (needs `sdk.dir` in `local.properties`).
- `./gradlew :app:testDebugUnitTest` and keep `AppThemeContrastTest`, `MediaNameParserTest`, `OrganizePlannerTest`,
  `OrganizeExecutorTest`, `ParallelDownloaderTest` green. Add a JVM test for any new logic class.
- Check: light, dark and AMOLED; Arabic RTL (addresses/keys stay LTR); compact width; touch targets ≥ 48dp; every icon-only
  control has a content description.
- If an APK will be published: bump `versionCode`/`versionName` in `app/build.gradle` and `apk.yml`, and replace
  `app/src/main/assets/release_notes.txt`. Commits that change only tooling or docs end with `[skip ci]` so no build with
  an unchanged version is published.
- Report what you ran and what you could not run (for example no device for UI checks). Never claim a visual check you did not do.
