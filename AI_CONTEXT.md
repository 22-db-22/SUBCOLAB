# SUBCOLAB — AI & Developer Context (`v3.0.0`)

## Versioning & In-Place Update Contract
- **Package / `applicationId`:** `com.subcolab.android` *(never change)*
- **Current Version:** `versionName = "3.0.0"`, `versionCode = 5` (`archivesName = "SUBCOLAB-v3.0"`)
- **Release Signing:** Uses GitHub Actions secrets `ALIAS`, `KEY_PASSWORD`, `KEY_STORE_PASSWORD`, `SIGNING_KEY` (names only — never read, log, or alter values).

## Navigation & Unified Pager Architecture
- **Tab Order (`MainTabLayout` / `UnifiedPagerLayout`):**
  `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, AUDIOBOOKS, PODCASTS, AUDIO]`
- **`Audio` → `Music` Rename:** Display labels across top tabs, destination chips, and move dialogs say **`Music`**, while internal enum `MainTab.AUDIO` and `"AUDIO_*"` storage/backup keys remain unchanged so older saved prefs and v1/v2 backups restore safely without data loss.
- **Dynamic Left Tabs:** `CANCELLED_ERROR` and `FFMPEG` are transient (never persisted to `coldLaunchState.lastTabName`); `ScrollableTabRow` engages automatically when `visibleTabs.size > 4`.

## Audiobooks (`v3.0.0`)
Strictly scoped to **audio playback only** (NO ebooks, EPUB, PDF, `.smil`, reader views, Timestamped Bookmarks/Quotes/Notes, shake-to-extend, online cover scraping, Wear OS/Android Auto, or cloud sync):
- **Models & Helpers:** `model/AudiobookModels.kt` — `AudiobookEntry`, `AudiobookChapter`, `AudiobookSettingsState`, `AudiobookStatsState`, `AudiobookEngineHelpers` (status, dual chapter/book progress, 8 sorts, filters, Continue Listening hero selector, 15-cap history + Undo Jump, auto-rewind clamp `>= 0`, 6s quadratic sleep fade-out, chapter reorder/remove, deduplication, dominant tint ARGB).
- **Embedded Chapters:** `media/AudiobookChapterParser.kt` — pure-Kotlin ISO BMFF Nero `chpl` parser (`decodeNeroChplBox`) + `MediaMetadataRetriever` metadata probe. Always closes retrievers, `ParcelFileDescriptor`s, and streams via `.use {}` / `finally`.
- **UI:** `ui/screens/AudiobooksTab.kt` (bookshelf + player dialog) and `ui/components/DirectSpeedPicker.kt` (reusable 7-speed dropdown pill `0.5x · 0.75x · 1.0x · 1.25x · 1.5x · 1.75x · 2.0x` shared across Podcasts, Audiobooks, and Now Playing).
- **Cover Tint Cache:** `util/CoverTintCache.kt` — bounded `LruCache(64)` storing only packed ARGB ints sampled once on `Dispatchers.IO` from downsampled `ImageBitmapCache` bitmaps; evicted on delete and cleared in `SubcolabApp.onTrimMemory`.
- **Playback Engine (`player/MusicPlaybackController.kt`):**
  - Uses Android native **`MediaPlayer`** + `androidx.media:media:1.7.0` (NO Media3/ExoPlayer dependency).
  - **Per-book speed memory** stored on each `AudiobookEntry` without affecting Music or Podcasts speeds.
  - **Sleep timer** runs only while preset != `OFF` AND playing; quadratic ~6s fade-out; **always resets `mp.setVolume(1f, 1f)`** immediately on pause, cancel, completion, or stop.
  - **Volume boost** uses `android.media.audiofx.LoudnessEnhancer(audioSessionId)` wrapped in `try/catch`, attached only when enabled for an active audiobook, and **always released** on OFF/pause/stop/error/release.
  - **Skip Silence** preference is persisted (default OFF) with transparent UI copy noting that true live PCM silence-skipping requires Media3.
- **Routing & Purge:** Wired into `MoveToDialog` (`Music · Podcasts · Audiobooks`), `DownloadDestinationRouter` (`SharePromptActivity` + `General` tab), `SubcolabCoordinator` audio completion routing, and `ItemStatePurgeHelper` / `AppPrivateStateStore.deleteAudiobookAndPurge`.

## Snapshot Backup Schema (`v3`)
- `model/LibraryLayoutBackup.kt`: `CURRENT_SCHEMA_VERSION = 3`, `MAX_SUPPORTED_SCHEMA_VERSION = 3`, filename `subcolab_backup_v3_YYYYMMDD_HHmmss.json`.
- Keeps all v2 fields unchanged; adds optional `audiobooks`, `audiobookSettings`, `audiobookStats`.
- Importing a v1/v2 backup preserves existing v3 audiobooks; unknown JSON keys are ignored; secrets (`geminiApiKey`, `cookies`, OAuth tokens) and media files are strictly excluded.

## Battery, Memory, Handle & Disk Audit Summary
- **Idle Tickers:** `MusicPlaybackController.positionTickerJob` and `sleepTimerJob` run only during active playback and cancel on pause/stop/error/completion (0 Hz idle).
- **AudioFX & Handles:** `LoudnessEnhancer` released on OFF/stop/error/release; `MediaMetadataRetriever`, `ParcelFileDescriptor`, and streams closed via `.use {}` / `finally` in `AudiobookChapterParser`.
- **Foreground Services & WakeLocks:** `SubcolabForegroundService` and `FfmpegForegroundService` release WakeLocks and call `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()`.
- **Floating Overlay:** `FloatingMusicOverlay` cancels `artLoadJob`, resets visibility flag, and removes window view in `dismiss()`.
- **Caches & Temp Sweeper:** `ImageBitmapCache` bounded LRU (10% heap, 8–28 MB) + `cacheDir/thumbs` 25 MB disk cap (Vault excluded, max 2 concurrent decodes); `CoverTintCache` bounded to 64 ints & cleared on `onTrimMemory`; `TempCacheSweeper` protects `.subcolab_data` (where audiobooks JSON lives), `.subcolab_vault`, `thumbs`, `shared_prefs`, `datastore`, `youtubedl-android`, `whisper_models`, `models`, `yt_cookies.txt`.
- **MPV Video Engine (`MpvPlayerController.kt`):** Demuxer bounded (`demuxer-max-bytes=16MiB`, `demuxer-max-back-bytes=8MiB`); `activePfd` closed in `releaseInternalLocked`; `hwdec` is intentionally deferred until `attachSurfaceInternalLocked` provides a valid `Surface` (preventing MediaCodec NULL-surface crashes), reset to `hwdec=no` before `detachSurface`, with dynamic fallback to `SOFTWARE_FFMPEG` on codec errors.

## Verification Notes
- Unit tests live in `app/src/test/java/com/subcolab/android/` including `V300UpgradeUnitTest.kt`, `V201SnapshotBackupTest.kt`, `V201UpgradeUnitTest.kt`, `FfmpegTabBackupAndSafetyTest.kt`, and `AudioSwipeAndNotificationControlsTest.kt`.
- Run `./gradlew testDebugUnitTest assembleDebug --no-daemon` in Android Studio or GitHub Actions to verify compilation and tests (JDK/Android SDK are not installed in this container).
