# NOVA TV — Android TV Streaming Client

NOVA TV is an Android TV application built with Jetpack Compose for TV, Media3 (ExoPlayer), Room, Retrofit/OkHttp, and an interactive web companion simulator.

## Automatic Find & Play Playback Engine

Pressing **Play** on any movie or TV episode executes a streamlined automatic pipeline with zero mandatory source-picker dialogs and zero sample-video fallbacks in production playback:

1. **Direct Navigation**: Pressing Play on a movie or selecting an episode launches **Find & Play** immediately and transitions directly into `PlayerScreen` once the best compatible source is selected. Manual stream switching remains available inside the player's optional **Sources** drawer.
2. **Concurrent Provider Resolution (`FindAndPlayResolver`)**: Enabled `StreamSourceAdapter` providers—including user-configured Stremio addons (`StremioStreamSourceAdapter`), encrypted Xtream Codes VOD/Series (`XtreamStreamSourceAdapter`), and user IPTV VOD entries (`IptvVodSourceAdapter`)—are queried concurrently inside `supervisorScope` with per-provider timeouts and failure isolation.
3. **Canonical Media Identification (`CanonicalMediaRequest`)**:
   - **Movies** resolve exact movie identifiers (`imdbId`, `tmdb:<id>`).
   - **Episodes** resolve strictly episode-scoped identifiers (`<imdbId>:<season>:<episode>`, `tmdb:<id>:<season>:<episode>`) and never fall back to a generic series stream.
4. **Quality & Compatibility Ranking (`StreamQualityRanker`)**:
   - Ranks compatible streams ahead of incompatible streams using device `MediaCodecList` and display HDR/resolution inspection (`AndroidDeviceMediaCapabilities`).
   - Prioritizes `2160p/4K > 1080p > 720p > 480p`, hardware codec efficiency (`AV1 > HEVC > VP9 > H.264`), HDR profile compatibility (`Dolby Vision`, `HDR10+`, `HDR10`, `HLG`), HTTPS transport, and adaptive stream stability.
   - Keeps each adaptive HLS/DASH master playlist as a single ranked source so Media3 `DefaultTrackSelector` + `AdaptiveTrackSelection.Factory()` handles ABR track switching natively.
5. **Bounded Automatic Failover (`PlaybackFailoverStateMachine`)**:
   - If preparation or playback fails, the failing URL is marked failed, the current playback position is preserved, and the player automatically switches to the next eligible ranked source up to a capped retry limit.
   - Sample videos (`SampleStreams`) and bundled sample subtitles are strictly isolated to the **Sample Diagnostics** sandbox in Settings/Home.

---

## Production Release (v1.0.0)

- Android application version: **1.0.0** (versionCode **100**).
- The release build is minified and resource-shrunk with the existing ProGuard rules.
- Android TV launcher declarations and existing HTTP IPTV support are retained.
- Media3 buffering is tuned for more resilient network playback; remote key-repeat events are ignored to prevent runaway seeking.

### GitHub Actions signing setup

Add these repository Actions secrets before creating a `v1.0.0` tag:

- `ANDROID_KEYSTORE_BASE64`: Base64-encoded release keystore (`base64 -w 0 nova-release.jks`).
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`
- Optional: `TMDB_API_KEY`, `OPENSUBTITLES_API_KEY`.

Never commit the keystore, passwords, or `local.properties`. Push a version tag (for example `v1.0.0`) to run tests, build the signed release APK, and publish it as a GitHub Release asset. Branch pushes and pull requests build and upload a debug APK only. The workflow deliberately fails a tagged release if signing secrets are missing.

## Android Build & Test Instructions

### Prerequisites
- JDK 17
- Android SDK (Compile SDK 35, Min SDK 31)
- Gradle 8.10.2 (or `./gradlew`)

### Local Configuration
Copy `local.properties.example` to `local.properties` (never commit `local.properties`) and supply your own optional API keys:

```properties
tmdb.api.key=YOUR_TMDB_V3_API_KEY
opensubtitles.api.key=YOUR_OPENSUBTITLES_API_KEY
```

### Run Unit Tests & Build Debug APK

```bash
mkdir -p app/schemas
gradle testDebugUnitTest assembleDebug --no-daemon --stacktrace
```

Output APK path:
- `app/build/outputs/apk/debug/app-debug.apk`

---

## GitHub Actions APK Release

The workflow at `.github/workflows/build-apk.yml` runs automatically on pushes and pull requests to `main`/`master`, and can also be triggered manually via **Actions -> Build NOVA TV Android APK -> Run workflow**.

When the workflow finishes:
1. Open the completed workflow run in the **Actions** tab.
2. Under **Artifacts**, download **`nova-tv-debug-apk`** (`app-debug.apk`) and **`nova-tv-unit-test-reports`**.

---

## Web Preview & TypeScript Tests

```bash
npm install
npx tsx --test src/utils/findAndPlay.test.ts
npm run build
npm run dev
```

Configure optional preview keys via environment secrets (`TMDB_API_KEY`, `OPENSUBTITLES_API_KEY`).


## Version 1.0.1 updates

- GitHub Actions now uses `android-actions/setup-android@v4` and explicitly installs only `platform-tools`. The removed Android SDK `tools` package is not requested.
- Playback from movie/episode details now requires a verified Arabic subtitle track. The app checks source-provided Arabic tracks first, otherwise performs one subtitle-provider lookup for the selected title/episode, validates up to three Arabic candidates by downloading and parsing their subtitle payloads, and blocks playback when no valid Arabic dialogue is found.
- The subtitle lookup is performed on demand for the selected title/episode and cached for the lifetime of the details screen. It does not mass-scan the catalogue or repeatedly query providers in the background.
- Subtitle decoding now handles UTF-8/UTF-16 BOMs, declared charsets and legacy Windows-1256 Arabic files. HTML entities are decoded, formatting tags are removed, and meaningful symbols such as music notes are preserved.
- Arabic subtitle tracks are carried to alternate ranked sources during failover so a source switch does not silently drop the selected Arabic subtitle.

The GitHub workflow builds with its installed Gradle distribution; this source archive still does not include `gradle-wrapper.jar`, so `./gradlew` is not usable until the wrapper JAR is restored. A full Android build and TV-device playback test must still pass in GitHub Actions / on a device before calling this release production-verified.

### Build verification status

Local verification in the editing environment:
- GitHub Actions YAML parsed successfully and contains the `test` and `release` jobs.
- Standalone Kotlin checks passed for Windows-1256 decoding, HTML entity/formatting cleanup, and preserving music-note symbols.
- Full Android Gradle compilation, the complete JUnit suite, APK packaging, and Android TV playback have **not** been run here because this environment has no Android SDK or Gradle installation. GitHub Actions must confirm the full build.
