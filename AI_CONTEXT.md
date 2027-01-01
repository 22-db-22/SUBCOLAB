# SUBCOLAB — AI & Developer Context (`v3.1.2`)

## Versioning & In-Place Update Contract
- **Package / `applicationId`:** `com.subcolab.android` *(never change)*
- **Current Version:** `versionName = "3.1.2"`, `versionCode = 9` (`archivesName = "SUBCOLAB-v3.0"`)
- **Release Signing:** Uses GitHub Actions secrets `ALIAS`, `KEY_PASSWORD`, `KEY_STORE_PASSWORD`, `SIGNING_KEY` (names only — never read, log, or alter values).

## Navigation & Unified Pager Architecture
- **Tab Order (`MainTabLayout` / `UnifiedPagerLayout`):**
  `[(CANCELLED_ERROR?), (FFMPEG?), GENERAL, VIDEOS, AUDIOBOOKS, PODCASTS, AUDIO]`
- **`Audio` → `Music` Rename:** Display labels across top tabs, destination chips, and move dialogs say **`Music`**, while internal enum `MainTab.AUDIO` and `"AUDIO_*"` storage/backup keys remain unchanged so older saved prefs and v1/v2 backups restore safely without data loss.
- **Dynamic Left Tabs:** `CANCELLED_ERROR` and `FFMPEG` are transient (never persisted to `coldLaunchState.lastTabName`); `ScrollableTabRow` engages automatically when `visibleTabs.size > 4`.

## Audiobooks & eBook Sync (`v3.1.0`)
- **Zero Heavy Android Dependencies:** NO `Readium`, `PDFium`, `pdfbox-android`, `KitePDF`, `WebView` reader, `ffmpeg-kit`, or OCR libs. **Zero Gemini API usage** for audiobook/eBook sync or transcription.
- **Dedicated Skip Row (`ui/components/LongFormSkipRow.kt`):** `[ -5m ] [ -1m ] [ -10s ] [ +10s ] [ +1m ] [ +5m ]` rendered below `[ |◄ ] ( ►/❚❚ ) [ ►| ]` on main Audiobook (`AudiobookPlayerDialog`) and Podcast/Audiobook shared player (`NowPlayingSheetDialog`) screens only — NOT added to `FloatingMusicOverlay` or Notification Bar. Reuses `seekBy(deltaMs)`.
- **Lightweight Device-Only eBook Viewer (`media/EbookReaderEngine.kt`, `ui/screens/AudiobookEbookView.kt`):**
  - Replaces `Transcript` → **`eBook`** only inside Audiobooks (keeps `Transcript` for Podcasts and `Lyrics` for Music).
  - `.epub` & `.txt`: pure-Kotlin streaming parser (1 chapter in RAM at a time, URL-decoded relative paths, strips `<head>`/`<script>`/`<style>`, decodes HTML entities) rendered in native Compose `LazyColumn` with bundled `res/font/transcript_{sans,serif,mono}.ttf` (`FontStyle.Normal`) + `System`.
  - `.pdf`: built-in Android `PdfRenderer` holding **at most 3 downsampled screen-width bitmaps in RAM** (`LruCache`), supporting both `Scroll` and `Page Flip`, GPU-only `ColorMatrixColorFilter` for all 5 themes (`Light`, `Cream #FAF3E0`, `Sepia #F0E2C4`, `Soft Dark #1E2229`, `OLED Black #000000`), normalized `0f..1f` bounding-box highlight overlays, `PdfPageCacheRegistry.clearAll()` hooked into `SubcolabApp.onTrimMemory`, and deterministic close in `onDispose`/`onStop`.
  - Auto-Scroll / Auto-Flip + 2-second auto-hide controls dock (starts hidden; timer pauses while dragging slider or dialog open; `withFrameNanos` ticker runs ONLY while active & playing = `0 Hz` idle; pauses immediately on manual touch/drag; stops at EOF; `FLAG_KEEP_SCREEN_ON` enabled strictly while actively running & playing and cleared immediately otherwise).
- **All-in-Colab T4 Sync & Transcript Pipeline (`media/AudiobookAudioPrep.kt`, `app/src/main/assets/audiobook_sync_worker.py`, `SubcolabCoordinator.kt`):**
  - Reuses existing `isColabJobActive()` lane and 10-min idle T4 auto-shutdown watchdog.
  - Local bundled `ffmpeg` (`-threads 2`, mono `16 kHz`) probes `-encoders` preferring `libopus` `20 kbps` (`.opus`) with `aac` `24 kbps` (`.m4a`) fallback; deletes every temp chunk immediately in `finally`; kills native subprocess on Cancel.
  - Path 1 (eBook attached): Colab extracts text (`pymupdf`/`fitz` primary w/ normalized bboxes, `pypdf` fallback, stdlib `zipfile` for EPUB, UTF-8 for TXT); avg `< 50 chars/page` automatically switches to Path 2 (`faster-whisper large-v3-turbo`); otherwise runs CTC forced alignment (`torchaudio` `MMS_FA`, GPU fp16) with opening ~3-min Whisper Turbo + `difflib` Chapter-1 anchor detection.
  - Path 2 (no eBook or scanned PDF): `faster-whisper large-v3-turbo` (`float16`, VAD filter ON) returning compact timestamped `sync_map.json` saved permanently in `filesDir/audiobook_sync/` (protected in `TempCacheSweeper`, deleted in `AppPrivateStateStore.deleteAudiobookAndPurge`).
  - Unmatched intro banner + `Jump to Sync Start`, instant 0-GPU `Re-anchor Here` (long-press sentence / tap PDF page badge), and persisted `-1s / +1s` Sync Nudge.
- **Models & Helpers:** `model/AudiobookModels.kt` (optional defaulted v3.1.0 eBook/sync fields for 100% v3.0.x compatibility) and `model/EbookSyncModels.kt` (pure JVM-testable helpers).
- **v3.1.1 Fixes:**
  - `ColabClient.extractParentDirForUpload` fixes single-level `Errno 2` directory uploads before `putContentChunk`.
  - Phone encodes ALL chunks (`libopus 20k` / `aac 24k`) BEFORE allocating Colab T4; `audiobookSyncRunning` & `podcastTurboRunning` `AtomicBoolean`s ensure 10-min idle watchdog always arms after success/fail/cancel.
  - Header `T4 GPU Warm` chip exposes `Close T4` (`closeColabRuntimeManually()`); Podcasts empty state exposes **`Generate Transcript (Colab Turbo)`** (zero Gemini API) saving cues locally via `LyricsResolver.saveWhisperLyricsCues`.
  - `AudiobookEbookView`: removed floating `Controls` pill & 2s auto-hide, pinned opaque sync bar above reading area, solid opaque `Read / Style / Sync` dock (`14sp..28sp`, `Replace eBook`, `Remove eBook`, `Re-sync?` guard), `Night Cream` + warmer `Soft Dark` / `OLED Black` themes & PDF matrices, plain `Live` snap-back pill, shared Player bottom-left label `eBook` for Audiobooks.
  - `SubcolabCoordinator.importSharedOrLocalAudioTrack` keeps MediaStore / `file://` / persistable SAF URIs in-place (zero copying); `TempCacheSweeper.auditAndCleanOrphanSharedMediaCopies` never deletes sole copies; `PodcastVideoBadgeHelper` + `MediaExtractor` probe prevents false `VIDEO` badges on audio-only `.mp4` files.
- **v3.1.2 Fixes:**
  - `SubcolabForegroundService` adds `mediaProcessing` FGS type (`AndroidManifest.xml`), `ACTION_{START,UPDATE,CANCEL,STOP}_SYNC`, timeout-bounded `PARTIAL_WAKE_LOCK` (`2h` cap, always released in `finally`/`onTimeout`/`onDestroy`), `onTimeout()` override, and live notification with `Cancel Sync`. Pure helpers: `resolveSyncFgsType`, `shouldStopSyncFgs`.
  - `AudiobookAudioPrep.buildSinglePassSegmentArgs` / `encodeSpeechSegmentsSinglePass` replaces repeated `-ss` seeks with one sequential `ffmpeg -f segment -segment_time 1800` pass (`-threads 2`, `libopus 20k` → `aac 24k` fallback, staged source deleted in `finally`).
  - `AudiobookEbookView` accepts `globalKeepScreenAwake` (threaded from `HomeScreen` via `AudiobooksTabContent` & `NowPlayingSheetDialog`) and guards `clearFlags(FLAG_KEEP_SCREEN_ON)` via `EbookSyncHelpers.shouldClearKeepScreenOnFlag`.
  - `ColabClient` buffers rolling 30-line stdout/stderr tail (`OutputTailBuffer`) + parses ANSI-stripped `traceback` arrays on `SystemExit: 1` / `execute_reply` errors. `audiobook_sync_worker.py` emits `STAGE=...`, prints full stderr tracebacks, logs pip errors safely, resolves remote paths dynamically across `cwd`/`/content`/`/`, and fails loudly on 0 chunks found. `SubcolabCoordinator` logs `T4_IDLE_WATCHDOG_ARMED`.
  - `HomeScreen` renders the `T4 Warm • Close T4` strip cleanly below `TopAppBar` (no vertical clipping, `>= 32dp` tap target).
- **Cover Art & Embedded Chapters:** `media/AudiobookChapterParser.kt` — `MediaMetadataRetriever.embeddedPicture` + seekable pure-Kotlin MP4 `covr` & Nero `chpl` atom scanner, downsampled `cacheDir/thumbs/abook_<hash>.jpg` cache (Vault excluded).
- **Playback Engine (`player/MusicPlaybackController.kt`):** Native Android **`MediaPlayer`** + `androidx.media:media:1.7.0`, per-book speed memory, 6s quadratic sleep timer fade-out (volume reset on pause/cancel/stop), `LoudnessEnhancer` volume boost (always released).

## Snapshot Backup Schema (`v3`)
- `model/LibraryLayoutBackup.kt`: `CURRENT_SCHEMA_VERSION = 3`, `MAX_SUPPORTED_SCHEMA_VERSION = 3`, filename `subcolab_backup_v3_YYYYMMDD_HHmmss.json`.
- All v3.1.0 `AudiobookEntry` eBook/sync fields are optional with defaults so v1/v2/v3 backups remain fully compatible. Secrets (`geminiApiKey`, `cookies`, OAuth tokens) and media files are strictly excluded.

## Battery, Memory, Handle & Disk Audit Summary
- **Idle Tickers:** `MusicPlaybackController.positionTickerJob`, `sleepTimerJob`, and `AudiobookEbookView`'s `withFrameNanos` auto-scroll / timed auto-flip run strictly while active & playing (**0 Hz** idle).
- **Handles & Bitmaps:** `PdfRenderer` + `ParcelFileDescriptor` closed in `onDispose`; PDF bitmap LRU strictly capped at 3 pages and cleared on `ON_STOP` & `onTrimMemory`; `LoudnessEnhancer` released on OFF/stop/error; `ffmpeg` subprocesses destroyed on Cancel; temp audio chunks deleted in `finally`.
- **Foreground Services & WakeLocks:** `SubcolabForegroundService` and `FfmpegForegroundService` release WakeLocks and stop cleanly. `FLAG_KEEP_SCREEN_ON` clears immediately when auto-scroll/flip stops or user leaves the eBook view.
- **Caches & Temp Sweeper:** `TempCacheSweeper` protects `.subcolab_data`, `audiobook_sync`, `.subcolab_vault`, `thumbs`, `audio_art_cache`, `shared_prefs`, `datastore`, `youtubedl-android`, `whisper_models`, `models`, `yt_cookies.txt`.

## Verification Notes
- Unit tests live in `app/src/test/java/com/subcolab/android/` including `V312BackgroundSyncAndTracebackTest.kt`, `V311DeviceFixesUnitTest.kt`, `V310EbookSyncUnitTest.kt`, `V301BugfixUnitTest.kt`, `V300UpgradeUnitTest.kt`, `V201SnapshotBackupTest.kt`, `V201UpgradeUnitTest.kt`, `FfmpegTabBackupAndSafetyTest.kt`, and `AudioSwipeAndNotificationControlsTest.kt`.
- Run `./gradlew testDebugUnitTest assembleDebug --no-daemon` in Android Studio or GitHub Actions to verify compilation and tests (JDK/Android SDK are not installed in this container).
