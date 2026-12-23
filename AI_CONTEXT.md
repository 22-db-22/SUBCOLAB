# SUBCOLAB — AI & Engineering Context

Dense, verified technical reference for the `22-db-22/SUBCOLAB` Android repository (branch `dev`).  
> **Maintenance Rule:** Whenever architecture, navigation tabs, services, settings defaults, build/CI workflows, or known device issues change, update this file in the same change set. Never place API keys, cookies, OAuth tokens, or signing secret values here.

---

## 1. Project Overview

- **App Name / Package / `applicationId`:** `SUBCOLAB` / `com.subcolab.android` (debug builds add `.debug` suffix).
- **Version:** `versionCode = 2`, `versionName = "2.0"`, `archivesName = "SUBCOLAB-v2.0"`.
- **Android SDK & ABI:** `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`, `splits.abi` restricted to **`arm64-v8a`** (`isUniversalApk = false`).
- **Role:** Standalone native Android Kotlin + Jetpack Compose app combining:
  - Embedded `yt-dlp` + `ffmpeg` + `aria2c` media downloader (single URL, playlists, `.txt`/`.csv` Batch List).
  - Dual-AI subtitle & 3-line lyrics engine (optional Google AI Studio Gemini API + Google Colab T4 GPU worker with custom Hugging Face/GitHub models).
  - Embedded `libmpv` video player with swipe-scrub frame previews, PiP, and PIN-protected Hidden Video Vault.
  - Local Audio & Podcast library with virtual nested folders, global cross-folder queue, synced lyrics / Podcast `Transcript` reader, notification controls, and optional `FloatingMusicOverlay`.
  - Lightweight on-device FFmpeg Cut & Merge editor (`FFmpegEditorActivity` + `FfmpegForegroundService`).
- **Zero-Idle-Footprint Mandate:** No always-on background services, no `0+ Hz` polling when paused, no library disk rescans on folder/pref/theme changes, no real-time GPU blur on scrolling `LazyColumn` items.

---

## 2. Tech Stack & Exact Dependencies

Configured in root `build.gradle.kts`, `app/build.gradle.kts`, and `gradle/wrapper/gradle-wrapper.properties`:

- **Build Tooling:** Gradle `8.10.2`, Android Gradle Plugin `8.7.3`, Kotlin `2.1.10`, Compose Compiler plugin `2.1.10`, Kotlinx Serialization plugin `2.1.10`, Java/JVM target `17`.
- **UI & AndroidX:** Compose BOM `2025.02.00` (Material3, `material-icons-extended`), `core-ktx:1.15.0`, `lifecycle-runtime-ktx/compose/viewmodel-compose:2.8.7`, `activity-compose:1.10.0`, `navigation-compose:2.8.7`, `browser:1.8.0` (Custom Tabs OAuth), `security-crypto:1.1.0-alpha06` (`EncryptedSharedPreferences`).
- **Media & Playback APIs:**
  - `androidx.media:media:1.7.0` — uses **`MediaSessionCompat`** (`"SUBCOLAB_Music"`, **not** Media3).
  - `dev.jdtech.mpv:libmpv:0.5.1` — embedded `libmpv` video player (`vo=gpu`).
  - `io.github.junkfood02.youtubedl-android:{library,ffmpeg,aria2c}:0.18.1` — embedded `yt-dlp`, `ffmpeg`, `aria2c` (`jniLibs.useLegacyPackaging = true` required).
- **Networking / Async / Serialization:** `okhttp3:okhttp:4.12.0`, `kotlinx-serialization-json:1.7.3`, `kotlinx-coroutines-android:1.9.0`.
- **Unit Testing:** `junit:junit:4.13.2`, `kotlinx-coroutines-test:1.9.0`.
- **Bundled Static Fonts (`app/src/main/res/font/`):**
  - `transcript_sans.ttf` (~137 KB)
  - `transcript_serif.ttf` (~149 KB)
  - `transcript_mono.ttf` (~198 KB)
  Loaded via `FontFamily(Font(R.font.<name>, ...))` to bypass Samsung One UI global system font alias overrides.
- **Colab Worker Asset:** `app/src/main/assets/colab_worker.py` (syntax-checked in CI via `python3 -m py_compile`).

---

## 3. Repository File & Folder Map

```text
.github/workflows/build-apk.yml          # CI: py_compile, unit tests, arm64 release build, apksigner check
app/src/main/AndroidManifest.xml         # Activities, SEND/VIEW filters, dataSync|mediaPlayback & mediaProcessing FGS
app/src/main/assets/colab_worker.py      # Colab T4 worker script + 600s idle watchdog loop
app/src/main/res/font/                   # Static transcript_{sans,serif,mono}.ttf assets
app/src/main/java/com/subcolab/android/
  SubcolabApp.kt                         # App singleton, lazy init, ImageBitmapCache config, onTrimMemory
  MainActivity.kt                        # Hosts SubcolabTheme(themeMode, uiStyle), HomeScreen, Player, Settings
  SharePromptActivity.kt                 # Translucent floating Share overlay (Translate | Save Media tabs)
  FFmpegEditorActivity.kt                # Cut & Merge editor UI activity
  colab/
    ColabAuthManager.kt                  # Google OAuth2 Custom Tabs / loopback auth
    ColabClient.kt                       # Colab Jupyter Kernel WebSocket & file upload client
    HuggingFaceModelResolver.kt          # HF/GitHub repo metadata & adapter auto-detection
  data/
    AppPrivateStateStore.kt              # LibraryPrefsState, podcast resume, folders, layout backup glue, cooldowns
    GeminiApiKeyStore.kt                 # EncryptedSharedPreferences Gemini key storage
    SafeEncryptedPrefs.kt                # Self-healing wrapper for Keystore/EncryptedSharedPreferences corruption
    SettingsRepository.kt                # SharedPreferences("subcolab_settings"), normalizeAppSettings, yt_cookies.txt
  gemini/
    GeminiClient.kt                      # Gemini REST client, key/model rotation, single batched JSON prompt helper
    GeminiModelRegistry.kt               # Weekly v1beta/models catalog & per-model 429/billing cooldowns
    SubtitleEngineRouter.kt              # Routes Auto / Gemini Only / Colab Only subtitle pipelines
  media/
    AudioLibraryScanner.kt               # MediaStore + custom SAF audio/podcast indexing
    BatchListEngine.kt                   # URL-first + RFC-4180 CSV parser, waterfall search, scoring, persistence
    FfmpegCutMergeEngine.kt              # Lossless -c copy / re-encode, thread cap, +faststart progress math
    LocalAudioExtractor.kt               # In-place speech extraction & bilingual title slug helper
    LyricsResolver.kt                    # Embedded tags + LRCLIB/Lyrics.ovh/ChartLyrics + 3-line AI lyrics
    SmartDownloadExecutor.kt             # aria2c cap (4), error diagnosis, playlist fail-fast, auto-resume plans
    StreamExtractor.kt                   # yt-dlp/ffmpeg probe, playlist expansion, DASH merge, chunked download
  model/
    LibraryLayoutBackup.kt               # LibraryLayoutBackup & Codec (version=1, forbiddenKeys guard)
    MainTab.kt                           # MainTab, MainTabLayout, PagerDestination, UnifiedPagerLayout
    Models.kt                            # AppSettings, ThemeMode, UiStyle, TranscriptFontFamily, PlaybackSpeedOptions
    SettingsSearchCatalog.kt             # Searchable Settings catalog (includes ui_style)
  player/
    MpvPlayerController.kt               # libmpv lifecycle, Surface binding, hwdec fallback & log listener
    MusicPlaybackController.kt           # Global cross-folder audio/video queue, SKIP_STEP_MS = 10_000L
    VideoFramePreviewExtractor.kt        # Swipe-scrub thumbnail frame extractor
  service/
    BatchSubtitleQueueManager.kt         # Pipelined multi-video Colab batch subtitle lane
    FfmpegForegroundService.kt           # mediaProcessing FGS, onTimeout(), ACTION_STOP
    FfmpegJobManager.kt                  # FfmpegCancelReason enum & milestone logging (JOB_START..JOB_CANCELLED)
    FloatingMusicOverlay.kt              # Optional TYPE_APPLICATION_OVERLAY mini bar w/ ±10s controls
    SubcolabCoordinator.kt               # Orchestrates local downloads, playlists, Colab lane & 10-min timer
    SubcolabForegroundService.kt         # dataSync|mediaPlayback FGS, MediaSessionCompat, notification actions
  ui/
    MainViewModel.kt                     # Central state, audioTracks decoupled from libraryPrefs, setUiStyle()
    components/ClipSectionSelector.kt    # Clip range selector
    components/DebugLogsDialog.kt        # In-app log viewer & export trigger
    screens/HomeScreen.kt                # Flattened HorizontalPager, General/Videos tabs, mini/expanded player host
    screens/PodcastsTab.kt               # Nested virtual folders, 7-speed DropdownMenu, cross-folder queue
    screens/AudioPlayerTab.kt            # 5 Audio sub-tabs, MusicMiniPlayerBar, NowPlayingSheetDialog, Transcript
    screens/BatchListSheet.kt            # Batch paste + .txt/.csv SAF picker, Preview/Auto queue, Summary .txt
    screens/PlayerScreen.kt              # Cinema-black libmpv player screen + gestures/PiP
    screens/SettingsScreen.kt            # Collapsible sections, App Theme, UI Style, yt_cookies.txt, Layout backup
    theme/Theme.kt                       # SubcolabPalette, SubcolabStyleTokens, LocalUiStyle, LocalSubcolabStyle
  util/
    AppLogger.kt                         # Ring buffer (350), disk logs (.subcolab_logs), 5-day / 1.5 MB rotation
    ImageBitmapCache.kt                  # Memory LRU (8–28 MB) + cacheDir/thumbs (25 MB), excludes Hidden Vault
    MediaDateFormatter.kt                # Upload/RSS/Archive date & duration formatting
    MediaStoreSaver.kt                   # Scoped MediaStore Downloads/Movies/Music saver
    SubtitleManager.kt                   # SRT/LRC/ASS parsing & timestamp formatting
    TempCacheSweeper.kt                  # Orphan temp cleanup (128 MB ceiling) & PROTECTED_ENTRY_NAMES
    ThumbnailHelper.kt                   # Thumbnail generation/resolution helpers
    UrlUnwrapper.kt                      # Redirect unwrapping, Shorts/Live & share.echomusic.fun normalization
  vault/
    HiddenVaultManager.kt                # .subcolab_vault/ (.nomedia) hide/restore storage
    VaultPinStore.kt                     # EncryptedSharedPreferences salted SHA-256 PIN hash
app/src/test/java/com/subcolab/android/  # 28 JUnit test files (176 @Test methods total)
```

---

## 4. Core UI & Navigation Architecture

- **Single Flattened `HorizontalPager` (`MainTab.kt`, `HomeScreen.kt`):**
  - `UnifiedPagerLayout.computePages(...)` orders pages as:
    `[(CancelledError?), (Ffmpeg?), General, Videos, Podcasts, Audio(RECENT), Audio(ALL_SONGS), Audio(FOLDERS), Audio(PLAYLISTS), Audio(ARTISTS)]`.
  - Selection is tracked by stable **`PagerDestination`** keys (`CANCELLED_ERROR`, `FFMPEG`, `GENERAL`, `VIDEOS`, `PODCASTS`, `AUDIO_<MODE>`), never raw integer indices, so inserting/hiding dynamic left-side tabs (`Error` / `FFmpeg`) never drifts the active screen.
  - `UnifiedPagerLayout.audioHeaderTranslationFraction(...)` keeps the stationary Audio header pinned across the 5 Audio sub-tabs and slides it 1:1 during `Podcasts <-> Audio(RECENT)`.
  - `audioSubTabContinuousIndex(...)` drives continuous sub-tab indicator tracking.
  - Default `Audio` sub-tab when tapping top tab `AUDIO` is `AudioBrowseMode.RECENT`.
  - **`Audio -> Recent`:** No `SwipeToDismissBox`; `"Remove from Recent"` lives strictly inside the 3-dot overflow menu for `Recent` rows only (persisted in `removedRecentKeys`, never deletes files).
- **Share Overlay (`SharePromptActivity.kt`):** Translucent dialog with **`Translate`** and **`Save Media`** tabs (supports `SEND`, `SEND_MULTIPLE`, and `VIEW` intents for YouTube/local media).
- **`UI Style` Switcher (`Models.kt`, `Theme.kt`, `SettingsScreen.kt`):**
  - `UiStyle` enum: `CURRENT` (`"Current"`), `INDUSTRIAL_CYBERPUNK` (`"Industrial"`), `LIQUID_GLASS` (`"Liquid Glass"`), `MINIMAL` (`"Minimal"` — OLED `#000000` in dark mode).
  - Exposed via `LocalUiStyle` and `LocalSubcolabStyle` (`SubcolabStyleTokens`: corners, border width, `isGlass`, `isIndustrial`, `isMinimal`, `useTechnicalLabels`, `accentGradientAlpha`) without duplicating screen layouts or using real-time blur shaders on scrolling lists.
- **Tab-Matched Player Accents (`HomeScreen.kt`, `AudioPlayerTab.kt`):**
  - `MusicMiniPlayerBar` and `NowPlayingSheetDialog` accept `accentColor` matched to `Videos` (`AccentVideos`), `Podcasts` / podcast items (`AccentPodcasts`), or active `Audio` sub-tab (`internal fun audioSubTabAccent(mode)`). Renders a subtle vertical top gradient, matched border, active tab chip, progress bar/slider, and Play/Pause button.
- **Expanded Player & Podcast `Transcript` (`AudioPlayerTab.kt`):**
  - Tabs: `Player` | (`Transcript` for podcasts, `Lyrics` for music) | `Up Next`.
  - Podcast `Transcript` uses Reader Flow paragraphs, `Aa` picker (`TranscriptFontFamily`: `SANS`, `SERIF`, `MONO` backed by bundled `res/font/transcript_*.ttf` to defeat Samsung One UI overrides + clamped text size), plain `.txt` export via `MediaStoreSaver`, `Live` pill auto-follow (jumps back to live on `-10s`/`+10s`/scrub), and shared 7-speed picker (`PlaybackSpeedOptions.ALL = [0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f]`).
  - Main `Podcasts` page header (`PodcastsTab.kt`) uses the exact same direct 7-speed `DropdownMenu` synced with `Transcript` and `Player` (no sequential cycling).

---

## 5. End-to-End Processes & Data Flows

### Single URL, Playlist Handling & `SmartDownloadExecutor`
1. `UrlUnwrapper.extractAndUnwrap()` unwraps Google/Instagram/Facebook/YouTube redirects, normalizes `/shorts/` & `/live/` to `watch?v=...`, and rewrites `share.echomusic.fun/{playlist,watch}` wrappers to canonical `https://music.youtube.com/...` preserving `list`/`v`.
2. `UrlUnwrapper.isExplicitPlaylistUrl()` detects playlists (ignoring `list=RD*` radio mixes); `isAccountOnlyPlaylistUrl()` flags `LM`, `WL`, `LL`.
3. `SubcolabCoordinator` intercepts explicit playlists in non-Colab modes and calls `StreamExtractor.extractPlaylistWithTitle()` (capped at 50 items, surfaces `PlaylistInspectionResult.errorMessage`).
4. `SmartDownloadExecutor`:
   - Caps `aria2c` and YouTube fragments at **`4`** (`MAX_NON_YT_STREAMS = 4`, `YOUTUBE_MAX_FRAGMENTS = 4`, `-x 4 -s 4`).
   - `FATAL_NO_RETRY` fails fast immediately (0 retries) on `"the playlist does not exist"`, `"this playlist is private"`, `"this playlist is unviewable"`, `"private video"`, `"login required"`, `"sign in to confirm"` (**excluding** bot-checks), unavailable/copyright/geo/404/ENOSPC. `buildPlaylistAccessErrorMessage()` returns `ACTIONABLE_PLAYLIST_ERROR`.
   - `RATE_LIMIT_OR_BOT_CHECK` handles HTTP `429`, `"too many requests"`, `"rate limit"`, `"not a bot"` (including `"Sign in to confirm you're not a bot"`), captcha, and non-resumed `403` with `MAX_RATE_LIMIT_ATTEMPTS = 2` (1 short backoff retry before failing fast).
   - Non-fatal recovery (`MAX_ATTEMPTS = 5`): steps down `aria2c` → native `yt-dlp` → `-N 2` → `-N 1`, handles HTTP `416` clean restart, signed URL expiry, and network drop wait.

### Batch List Downloader (`BatchListEngine.kt`, `BatchListSheet.kt`)
- **Input:** Raw pasted text, `.txt` lists, or **RFC-4180 `.csv`** exports (`text/plain`, `text/csv`, `text/comma-separated-values`, `application/csv`, `application/vnd.ms-excel`).
- **RFC-4180 CSV parser (`parseCsvRows` / `isCsvInput` / `parseCsvItems`):** Handles quoted commas, escaped `""`, UTF-8 Unicode text, BOM stripping, CRLF/LF, case-insensitive/reordered headers (`Title`, `Artist`, `Album`, `Duration`, `URL`). Rows with valid URLs emit `isDirectUrl = true` (skip search waterfall and short-trailer filter so e.g. `27s` direct clips stay); blank URLs fall back to searching `"$title $artist"`. Canonical URLs deduplicate preserving order; identical `title + artist` with different IDs emit `duplicateWarning`.
- **Modes:** `Auto | Audio | Video` (with Video → Audio fallback when no video stream exists) and `Auto | Preview First`.
- **Optional AI cleanup:** Offline regex runs first; only ambiguous entries are sent to Gemini in **one single batched JSON prompt** (`refineAmbiguousItemsInOneCall`) reusing `GeminiModelRegistry` rotation/cooldowns.
- **Free Multi-Source Waterfall:** `ytsearch5` → `ytmsearch5`/`scsearch5` → iTunes Podcast RSS API → Archive.org public search (with playlist/channel guard & `Skip` terminating active subprocess via `destroyProcessById`).
- **Persistence & Export:** Persisted inside `.subcolab_data/batch_list_job.json` (`compactForPersistence` strips terminal candidate lists); exports summary `.txt` via `MediaStoreSaver`. Passes `cookiesFile` when non-empty.

### Colab T4 Subtitle Pipeline & 10-Minute Auto-Shutdown
- Separate execution lane (`JobLaneStatus`: `isLocalDownloadActive`, `isColabJobActive`, `isFfmpegJobActive`) so local/batch downloads do not block Colab GPU subtitle jobs.
- 2-layer idle auto-shutdown:
  1. In-Colab Python watchdog (`_COLAB_IDLE_TIMEOUT_SEC = 600`, polled every `30s` inside `colab_worker.py`).
  2. Android-side timer (`colabIdleTimeoutMs = 10L * 60L * 1000L` in `SubcolabCoordinator.kt`).

### Media Library, Virtual Nested Folders & Playback
- `MainViewModel.audioTracks` is decoupled from `libraryPrefs`, resume checkpoints, and folder edits (zero disk rescans).
- Virtual nested folders (`parentFolderId`, cycle guard, re-parenting on delete) live in `LibraryPrefsState` for both `Videos` and `Podcasts`.
- Global cross-folder `Play Next` / `Add to Queue` in `MusicPlaybackController` works regardless of `activeFolderId` (including audio/video podcast handoff).
- Shared seek step: `MusicPlaybackController.SKIP_STEP_MS = 10_000L` used across expanded player, `Transcript`, notification custom actions (`ACTION_SEEK_BACK_10S` / `ACTION_SEEK_FORWARD_10S`), `MediaSessionCompat` rewind/fast-forward, and `FloatingMusicOverlay`.

### FFmpeg Cut & Merge Editor
- `FFmpegEditorActivity` launches `FfmpegJobManager` + `FfmpegForegroundService` (`foregroundServiceType="mediaProcessing"`).
- `FfmpegCutMergeEngine`: tries lossless `-c copy` first; offers user-confirmed re-encode presets (`P720`, `P480`, `MATCH_FIRST`) with `computeSafeEncodeThreads()`, progress milestones (`FINALIZING_FASTSTART_PROGRESS = 0.95f`, `FINALIZING_MEDIASTORE_PROGRESS = 0.97f`), separated `stderr` vs `-progress`.
- `FfmpegCancelReason`: `USER_CANCEL`, `FGS_TIMEOUT`, `THERMAL_STOP`, `SCOPE_CANCELLED`, `SUBPROCESS_EXIT_137`, `SUBPROCESS_EXIT_143`, `SUBPROCESS_EXIT_255`, `UNKNOWN`. Only `USER_CANCEL` is marked `isUserInitiated = true`.
- Milestone logs: `JOB_START`, `FINALIZING`, `JOB_SUCCEEDED`, `JOB_FAILED`, `JOB_CANCELLED`.

### Logs, Cache Hygiene & Backup
- `AppLogger`: `MAX_ENTRIES = 350` ring buffer, `filesDir/.subcolab_logs/app_events.log` (+ `.1` backup), `MAX_SINGLE_FILE_BYTES = 750_000L`, `MAX_DISK_LOG_BYTES = 1_500_000L`, `MAX_LOG_AGE_MS = 5 days`, `DEDUP_WINDOW_MS = 5_000L`, crash file `filesDir/last_crash.txt`.
- `ImageBitmapCache`: memory LRU (8–28 MB, max 2 concurrent decodes), disk `cacheDir/thumbs` (capped at `25 MB`, `MAX_DISK_THUMB_PX = 240`), strictly excludes `hiddenVaultManager.vaultRootDir` (`Hidden Vault`), clears on `onTrimMemory`.
- `TempCacheSweeper`: `DEFAULT_MAX_CACHE_BYTES = 128 MB`, `DEFAULT_ORPHAN_AGE_MS = 24h`, protects `.subcolab_vault`, `shared_media`, `.subcolab_data`, `.subcolab_logs`, encrypted prefs XMLs, `youtubedl-android`, models, `thumbs`, `cookies.txt`, **`yt_cookies.txt`**, `mpv_fonts`.
- `LibraryLayoutBackupCodec` (`version = 1`): backs up `videoFolders`, `podcastFolders`, `podcastKeys`, `videoUploadDates`, `podcastResume`, `removedRecentKeys` only; forbids `geminiApiKey`, `apiKey`, `cookies`, `oauthToken`, `accessToken`.

---

## 6. Settings, Preferences & Storage Schema

- **`AppSettings` (`SharedPreferences("subcolab_settings")`, key `"settings_json"`):**
  - `themeMode = ThemeMode.SYSTEM` (`SYSTEM`, `SOFT_DARK`, `LIGHT`, `DARK`)
  - `uiStyle = UiStyle.CURRENT` (`CURRENT`, `INDUSTRIAL_CYBERPUNK`, `LIQUID_GLASS`, `MINIMAL`)
  - `processingEngine = ProcessingEngine.AUTO_GEMINI_THEN_COLAB`, `subtitleQualityMode = SubtitleQualityMode.FAST`
  - `defaultSourceLang = "auto"`, `defaultVideoMaxHeight = 720`, `audioQualityPreference = BEST_OPUS`
  - `subtitleFontSize = 46` (clamped `28..72`), `subtitleBorderSize = 3` (`0..6`), `subtitleDelaySec = 0f` (`-15..15`), `subtitleBoxEnabled = false`
  - `playerSeekStepSec = 10`, `floatingMusicBarEnabled = true`, `floatingBarOpacity = 0.92f`
  - `autoOpenPlayerOnReady = true`, `podcastAutoResumeEnabled = true`, `cleanAudio = false`
  - `preferColabOver10Min = false`, `preferColabThresholdMin = 10`, `raceWhenColabWarm = false`
  - `defaultVocalBoost = false`, `defaultHighPrecisionBeam = false`, `defaultIncludeOriginalSubs = false`
  - `turboMultiStreamEnabled = false`, `nonYoutubeStreamCount = 8` (clamped in `SmartDownloadExecutor` to `MAX_NON_YT_STREAMS = 4` for `aria2c`), `autoResumeEnabled = true`
  - `allowCloudFallbackForLocalModels = false`, `strictUncensoredLocal = false`, `whisperJavUnlocked = false`
- **Encrypted Storage (`SafeEncryptedPrefs` / `EncryptedSharedPreferences`):** `subcolab_gemini_encrypted`, `subcolab_colab_auth_encrypted`, `subcolab_vault_pin_encrypted`.
- **Internal Storage Paths (excluded from backups/sweeps as noted):**
  - `noBackupFilesDir/yt_cookies.txt` — primary location for imported YouTube `cookies.txt` (read fallback to legacy `filesDir/cookies.txt`; deleted on Clear; never logged or exported in `.json` backups).
  - `filesDir/.subcolab_vault/` — PIN-protected `Hidden Vault` (`.nomedia`, excluded from `cacheDir/thumbs` & `TempCacheSweeper`).
  - `filesDir/.subcolab_data/` — `batch_list_job.json`, library state.
  - `filesDir/.subcolab_logs/` — rotating logs (`app_events.log`).
  - `filesDir/youtubedl-android/` / `whisper_models/` / `mpv_fonts/` — runtime & model caches.
  - `cacheDir/thumbs/` — bounded downsampled artwork/thumbnail cache (25 MB, excludes Hidden Vault).
- **`android:allowBackup="false"`** in `AndroidManifest.xml`.

---

## 7. Build, CI/CD & Signing Rules

- **Local Debug Test + Build Command:**
  ```bash
  ./gradlew testDebugUnitTest assembleDebug --no-daemon
  ```
- **Release Build Command:**
  ```bash
  ./gradlew assembleRelease --no-daemon
  ```
- **Unit Test Suite:** **28** test files, **176** `@Test` methods under `app/src/test/java/com/subcolab/android/`.
- **GitHub Actions (`.github/workflows/build-apk.yml`):**
  - Triggers: `push` and `pull_request` on `[dev, main, master]`, plus `workflow_dispatch`.
  - Steps: `python3 -m py_compile app/src/main/assets/colab_worker.py` → JDK 17 (Temurin) → Android SDK (`platform-tools build-tools;35.0.0`) → Gradle `8.10.2` → `gradle testDebugUnitTest --no-daemon` → decode release keystore → `gradle assembleRelease --no-daemon` → **`apksigner verify --verbose --print-certs`** (rejects `CN=Android Debug`) → cleanup keystore (`if: always()`) → upload artifact `SUBCOLAB-Android-APKs` (30-day retention).
- **Release Signing GitHub Secret Names (names only — never store values):**
  - `SIGNING_KEY` (base64-encoded JKS keystore)
  - `ALIAS`
  - `KEY_STORE_PASSWORD`
  - `KEY_PASSWORD` (optional fallback to `KEY_STORE_PASSWORD`)
- **Preservation Rules:** Keep `applicationId = "com.subcolab.android"` and bump `versionCode`/`versionName` deliberately only for releases so in-place upgrades stay signed and compatible.

---

## 8. Known Issues & Open Items

- **`MpvPlayerController` `mediacodec-copy` Fallback (Device-Observed):** On `vo=gpu` (e.g., Samsung `SM-M366B` / Android 17), `attachSurfaceInternalLocked` applies `hwdec=mediacodec-copy` before `vo=gpu` completes EGL `native_window` / `android-surface-size` binding (or during decoder reconfiguration). `ffmpeg/video` emits `Both surface and native_window are NULL`, and the log listener latches `hwdecNoRetried = true` for the session, falling back to `SOFTWARE_FFMPEG` (`hwdec=no`). Not modified in the latest change set.
- **Play Protect Sideloading Note:** Sideloaded APKs signed outside Google Play (especially containing embedded `python`/`ffmpeg`/`aria2c` native binaries) can trigger Play Protect heuristic prompts on first install; verify signatures via the CI `apksigner` step.
- **Container Environment Note:** The cloud workspace used for the latest fixes does not have `java` or `gradle` installed; always run `./gradlew testDebugUnitTest assembleDebug --no-daemon` locally or in GitHub Actions to verify Kotlin compilation and all 176 unit tests.

---

## 9. Gotchas & Guardrails for Future Edits

1. **Never re-couple `libraryPrefs` / checkpoints / folder edits to disk rescans.** Keep `MainViewModel.audioTracks` updated in memory.
2. **Never track top-level tabs by raw integer index.** Dynamic left-side `CANCELLED_ERROR` and `FFMPEG` tabs shift indices; always use `PagerDestination` / `UnifiedPagerLayout`.
3. **Never restore `SwipeToDismissBox` on `Audio -> Recent`.** It blocks horizontal pager swipes (`Recent <-> Podcasts` and `Recent <-> All Songs`).
4. **Zero-idle-footprint mandate:** No always-on services or polling; `0 Hz` tickers when paused; call `startForeground()` immediately in `onStartCommand()`; call `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` on exit; implement `onTimeout()` on `FfmpegForegroundService`; kill native subprocesses (`ffmpeg` / `yt-dlp`) on Cancel/Skip/timeout; close `WakeLock`/`ParcelFileDescriptor` in `finally`; keep `Hidden Vault` excluded from `cacheDir/thumbs`.
5. **Never call Gemini per-line in Batch mode.** Always reuse `GeminiClient.runCompactJsonPrompt` + `GeminiModelRegistry` cooldowns in one batched JSON request.
6. **Never add `ffmpeg-kit`** (use bundled `youtubedl-android:ffmpeg`) and **never put heavy GPU blur (`RenderEffect`) on scrolling `LazyColumn` cards.**
7. **Never log, commit, or export secrets:** No signing keys, Gemini API keys, OAuth tokens, or `cookies.txt` / `yt_cookies.txt` contents in code, logs, docs, or `.json` backups.
8. **Keep `AI_CONTEXT.md` updated** whenever architecture, tabs, services, settings, workflows, or known issues change.
