# AGENTS.md

## What this is

Spicy Lyrics Mobile (called Spicy Player until 0.9.1) is an Android lyrics screen for music playing in *another* app. It has no library or playback service: it reads the active `MediaSession` through a notification-listener grant, fetches timed lyrics online, and renders them word-synced. Application ID is `com.tx24.spicyplayer.next`; debug builds install beside it as `.next.debug`.

Data flows through five layers: `playback/` (session tracking; `LyricClock` itself is in `:core`) → `lyrics/NextLyricsBackend.kt` (providers, caches, preferences) → `network/data/` (source ranking, Spotify matching, blends) → `lyrics/RemoteLyricsAdapter.kt` plus the TTML/LRC parsers (normalisation) → `lyrics/spicy/canvas/` (rendering). `docs/architecture.md` has the detail; read it before changing a layer.

## Modules

- `:app` — Android UI, session tracking, backend caches, renderer, watch bridge. The lyrics screen is `MainActivity.kt` (class `LyricsActivity`; `MainActivity` is only a launcher alias so pinned icons survive icon changes). Other entry points are `SpicyLyricsApplication.kt` and `lyrics/NextLyricsBackend.kt`.
- `:core` — plain JVM, no Android SDK: sources, ranking, blends, Spotify matching, TTML/LRC parsing, lyric models, romanization, translation, `LyricClock`, `update/Releases`. It reuses the app's package names. Logs go through `platform/CoreLog`; `NextLyricsBackend` points it at logcat. XML uses the XmlPull API (compileOnly; kxml2 in tests).
- `:wearproto` — plain JVM shared by the phone and watch: Data Layer wire format (`WearCodec`), watch clock/timeline, and the watch's Bloom and Spring animation. Tests: `:wearproto:test`.
- `:wear` — Wear OS app. The phone half lives in `app/src/main/java/com/tx24/spicyplayer/wear/` (`WearBridge`, `WatchFeed`, `WearCommandService`).

## Build, test, lint

Requires JDK 17+ and Android SDK 37 (`sdk.dir` in git-ignored `local.properties`). Run from the repo root; on Windows use `.\gradlew.bat`.

```sh
# full check, exactly what CI runs
./gradlew assembleDebug testDebugUnitTest :core:test :wearproto:test :wear:assembleDebug :wear:lintDebug lintDebug

# single test / module
./gradlew :core:test --tests "com.tx24.spicyplayer.playback.LyricClockTest"
./gradlew :wearproto:test --tests "*WearTimelineTest*"
./gradlew testDebugUnitTest --tests "*ScrollManagerTest*"

# coverage: HTML + XML reports per module, then a printed summary (CI runs these too)
./gradlew :core:jacocoTestReport :wearproto:jacocoTestReport :app:jacocoDebugUnitTestReport
python3 tools/coverage_summary.py

# both APKs on connected devices
./gradlew :app:installDebug :wear:installDebug

# the full check on GitHub instead (for a pushed branch); also builds matching profile APKs
gh workflow run android-ci.yml -R SSoggyTacoMan/spicy-lyrics-wearos --ref <branch>
```

`.env` at the repo root (git-ignored) supplies `SPICY_LYRICS_CLIENT_KEY` and optional `UMAMI_WEBSITE_ID`; each value must be alone on its line because Gradle validates the whole line. The client key must be publishable `sl_pk_...`, never a secret `sl_sk_...`, and is embedded in the APK. Blank is fine for local work except Spicy Lyrics lookups; release CI requires both variables.

## Test notes

- Tests are JVM JUnit4. `:core:test` and `:wearproto:test` need no Android SDK; app tests set `unitTests.isReturnDefaultValues = true`, so Android logging and clock calls are no-ops.
- Live-network tests skip unless opted in: `RUN_SPICY_LYRICS_PROVIDER_TEST=1` (also needs `SPICY_LYRICS_CLIENT_KEY` exported; the core test does not read `.env`), `RUN_AMLL_NETWORK_TEST=1`, `RUN_MOTION_COVER_TEST=1`, `RUN_SPOTIFY_CANVAS_TEST=1`, and `RUN_ALL_SOURCES_TEST=1` (run with `--info`; `ALL_SOURCES_ONLY=id1,id2` narrows it). `LyricClockReplayTest` needs `SYNC_REPLAY_LOGS` listing capture files.
- `PublicDocsTest` scans tracked `CLAUDE.md` and `docs/*.md` for provenance notes. Code comments describe behavior, not where code was ported from; credits belong in `THIRD_PARTY_NOTICES.md` and the README. Spicy Lyrics as a source (its API, provider, key) is fine to name. Update the notices when adapting third-party code.

## Conventions and gotchas

- Bump `CACHE_VERSION` in `app/src/main/java/com/tx24/spicyplayer/lyrics/NextLyricsBackend.kt` when matching, conversion, or TTML layout changes. Otherwise stale lyrics are served from the memory and 3-day disk caches.
- TTML is first-class: never flatten word timing to LRC.
- Spotify matching heuristics are settled; don't re-tune them without a concrete failing case.
- New UI chrome uses `ui/theme/SpicyTokens.kt` and the `Spicy*` components in `ui/components/`, not Material defaults.
- Adding or moving a setting: follow `docs/settings.md` (page placement, `PageContent`/`PageSkeleton`, shared controls, search, storage keys). Keys and custom-source header values stay in device-only stores outside settings backups.
- Renderer effects scale by lyric text size relative to the 56 px desktop reference, not by screen density. Compose keeps a `TextLayoutResult`'s last shadow: pass `Shadow.None` and draw glow as a separate pass.
- Judge smoothness on a release or `profile` build, not debug. By default, a local `assembleRelease` is R8-minified and debug-signed; debug is a separate `.debug` app.
- For visual bugs, capture/record the screen and measure pixels first. Don't drive the phone with `adb input` or launch intents on it.

## Watch app

- The Wear Data Layer needs the same application ID and signature on both sides: debug pairs only with debug, release only with release. A locally built watch APK is debug-signed, so it will not pair with the GitHub-release phone APK.
- The watch and the phone share one `BloomMotion`, in `core/src/main/kotlin/com/tx24/spicyplayer/lyrics/spicy/animation/`: a change there moves both.
- Demo song in debug/profile builds; for the debug app: `adb shell am start -a com.tx24.spicyplayer.wear.DEMO -n com.tx24.spicyplayer.next.debug/com.tx24.spicyplayer.wear.WearActivity`
- `:wear:assembleProfile` is the minified, demo-enabled watch build for measuring renderer performance.

## Releases

- GitHub Releases are the changelog. Bump `versionCode` and `versionName` in `app/build.gradle.kts` (and the same in `wear/build.gradle.kts`), run `python3 tools/validate_release_version.py --tag vX.Y.Z`, commit, then push tag `vX.Y.Z` on that exact commit. Never reuse a version code or tag.
- Release notes are parsed by the app (`ReleaseNotes` in `:core`): keep `## New` / `## Changed` / `## Fixed` sections and `- ` bullets. See `docs/releases.md`.
- After publishing, give the Discord announcement unasked in the format in `CLAUDE.md` → Release announcements.

## More docs

`docs/architecture.md`, `docs/settings.md`, `docs/releases.md`, `docs/wear.md`, `docs/widget-testing.md`. `CLAUDE.md` is the Claude Code copy of this guide, including the Discord release-announcement format; keep the two consistent when conventions change.
