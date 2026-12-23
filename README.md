<div align="center">

# SUBCOLAB

**Real-time AI subtitles, fast media downloads, private video vault, lightweight Cut/Merge editor, and Music/Podcast player on Android — no browser tabs or Termux required**

Powered by optional **Google AI Studio (Gemini API)** + **Google Colab T4 GPU** models (**Faster-Whisper Large-v3**, **Large-v3-Turbo**, plus custom Hugging Face & GitHub models) + embedded **`libmpv`** & **`yt-dlp` / `ffmpeg` / `aria2c`**

[![Download APK](https://img.shields.io/badge/Download-SUBCOLAB%20v2.0-E11D48?style=for-the-badge&logo=android&logoColor=white)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(arm64--v8a)-2563EB?style=for-the-badge)](https://github.com/22-db-22/SUBCOLAB/releases)
[![AI Engines](https://img.shields.io/badge/AI-Gemini%20%2B%20Colab%20T4-E11D48?style=for-the-badge)](#ai-subtitles--colab-t4-auto-stop)
[![License](https://img.shields.io/badge/License-GPL--3.0-2563EB?style=for-the-badge)](LICENSE)

</div>

> **Developer / AI onboarding:** See **[`AI_CONTEXT.md`](AI_CONTEXT.md)** for the full architecture map, navigation model, data flows, storage schema, CI/CD rules, and guardrails.

---

## Core Features

### Downloads, Share Overlay & Batch `.txt` / `.csv`
- **Share-Link Overlay (`SharePromptActivity`):** Share links or local media straight to SUBCOLAB and switch between **`Translate`** and **`Save Media`** without leaving your app.
- **Fast, Self-Healing Downloader:** Embedded `yt-dlp` + `ffmpeg` + `aria2c` (`arm64-v8a`) with safe `aria2c` parallel cap (`-x 4 -s 4`), automatic recovery on transient drops, signed-URL expiry, and HTTP `416` mismatches, plus fail-fast errors on missing/private/account-only links.
- **Batch List Downloader (`.txt` & RFC-4180 `.csv`):** Paste raw links/titles or import `.txt` / `.csv` playlist exports (handles quoted commas, escaped `""`, UTF-8 Unicode artists, reordered headers, short direct clips, blank-URL search fallback, canonical URL deduplication, and duplicate title+artist warnings). Supports **`Auto | Audio | Video`** (with automatic Video → Audio fallback), **`Auto | Preview First`**, single-call batched Gemini cleanup for messy lines, free multi-source search waterfall (`ytsearch`, `ytmsearch`/`scsearch`, iTunes Podcast RSS, Archive.org), per-item `Skip`, and `.txt` summary export.
- **Wrapper URL Support:** Automatically normalizes `share.echomusic.fun` playlist and watch links to `music.youtube.com` and unwraps redirect/Shorts/Live URLs.

### AI Subtitles & Colab T4 Auto-Stop
- **Three Processing Modes:** `Auto (Gemini → Colab Fallback)`, `Gemini API Only`, and `Colab Only (Local T4 GPU)`.
- **Independent Execution Lanes:** Local/batch `yt-dlp` downloads, Colab GPU subtitle jobs, and FFmpeg Cut/Merge jobs run in separate lanes so downloads don't block `Get Subtitles`.
- **Custom Colab Models & Maintenance:** Add Hugging Face or GitHub ASR/translation repos from **Settings → API Key & AI Engine**, refresh Gemini model catalogs (weekly auto-sync with cooldowns), clear loaded Colab caches, or update runtimes in one tap.
- **2-Layer 10-Minute Idle T4 Auto-Shutdown:** An in-Colab Python watchdog (`600s` idle timeout) paired with an Android-side `10 min` timer keeps your GPU session from sitting idle.

### Unified Tabs, `Videos`, `Podcasts`, `Audio` & Reader Flow
- **Single Continuous `HorizontalPager`:** Slide smoothly across dynamic left-side **`Error`** / **`FFmpeg`** tabs, **`General`**, **`Videos`**, **`Podcasts`**, and all 5 **`Audio`** sub-tabs (**`Recent`**, **`All Songs`**, **`Folders`**, **`Playlists`**, **`Artists`**) with continuous finger tracking and `Podcasts ↔ Recent` sliding.
- **Virtual Nested Folders:** Organize both **`Videos`** and **`Podcasts`** with nested folders (`parentFolderId`, cycle guard, re-parenting on delete) and move items between them without copying files or triggering disk rescans.
- **Global Cross-Folder Queue & `±10s` Controls:** `Play Next` and `Add to Queue` work seamlessly across folders (including audio/video podcast handoff). Consistent `±10s` seeking works in the player, notification controls (`MediaSessionCompat`), and optional **`FloatingMusicOverlay`**.
- **Podcast `Transcript` Reader & Synced Lyrics:** Expanded player adapts between **`Lyrics`** (music, with 3-line interleaved AI lyrics) and **`Transcript`** (podcasts) featuring Reader Flow paragraphs, bundled static **`Sans` / `Serif` / `Mono`** fonts (`res/font/*.ttf`, unaffected by Samsung One UI font overrides), text-size controls, plain `.txt` export, instant `Live` auto-follow after `±10s`/scrub, and a synced direct **7-speed picker (`0.5x`–`2.0x`)** on both `Transcript` and the main **`Podcasts`** tab.
- **`Audio → Recent`:** Swipe-free rows so horizontal drags always switch tabs; **`Remove from Recent`** lives strictly in the 3-dot overflow menu (never deletes files).

### FFmpeg Cut & Merge Editor, `UI Style` & `Hidden Vault`
- **FFmpeg Cut & Merge (`FFmpegEditorActivity`):** Multi-segment lossless **`-c copy`** cutting/merging first, with user-confirmed **`720p` / `480p` / `Match First`** re-encode fallback, foreground `mediaProcessing` service with timeout/cancel native subprocess cleanup, and a dynamic left-side **`FFmpeg`** tab.
- **`UI Style` Theme Engine:** Switch instantaneously in **Settings → Display & Subtitles** between **`Current`**, **`Industrial`**, **`Liquid Glass`** (zero GPU blur lag on scrolling lists), and **`Minimal`** (OLED `#000000` in dark mode). Player and mini-player accents subtly match your active tab.
- **PIN-Protected `Hidden Vault`:** Moves sensitive videos into private `.subcolab_vault/` storage with `.nomedia` isolation (excluded from `cacheDir/thumbs` and auto-sweeps). Unhide any videos you want to keep before uninstalling.
- **Layout Backup (`.json`):** Manually export/import virtual folders, podcast links, upload dates, resume marks, and removed-recent keys — strictly excludes media bytes, vault contents, API keys, and cookies.

---

## Private & Account-Only Playlists (e.g., Liked Music `LM`)

Public and Unlisted playlists expand automatically on your phone network (up to 50 items). Private or account-only playlists like **Liked Music (`list=LM`)**, **Watch Later (`WL`)**, or **Liked Videos (`LL`)** fail fast with an actionable error instead of retrying repeatedly. To download them:
1. Change the playlist visibility to **Unlisted** or **Public**, **or**
2. Export the playlist as a **`.csv`** and import it in **Batch List (`Import .txt / .csv`)**, **or**
3. Optionally import a Netscape **`cookies.txt`** file in **Settings → Video & Translation** (stored in app `noBackupFilesDir/yt_cookies.txt`, never logged, never included in Layout `.json` backups, and never synced by Android Auto Backup — re-import periodically when cookies expire).

---

## Build, Test & Release

Requirements: **JDK 17**, **Android SDK 35** (`build-tools;35.0.0`), **Gradle 8.10.2**.

```bash
# Run all 176 unit tests and build the debug APK (arm64-v8a)
./gradlew testDebugUnitTest assembleDebug --no-daemon

# Build the release APK (arm64-v8a)
./gradlew assembleRelease --no-daemon
```

- **CI/CD (`.github/workflows/build-apk.yml`):** Automatically runs `python3 -m py_compile` on `colab_worker.py`, executes `testDebugUnitTest`, builds the `arm64-v8a` release APK, verifies the signing certificate with `apksigner` (rejecting debug certificates), and uploads `SUBCOLAB-Android-APKs`.
- **Release Signing Secrets (GitHub Actions secret names only — never commit values):** `SIGNING_KEY`, `ALIAS`, `KEY_STORE_PASSWORD`, and `KEY_PASSWORD` (optional fallback to `KEY_STORE_PASSWORD`).
- **Play Protect Note:** Because sideloaded APKs with embedded `python`/`ffmpeg`/`aria2c` native binaries are installed outside Google Play, Android Play Protect may occasionally display a heuristic warning prompt on first install. You can verify the release signature directly via the CI `apksigner` job log.

---

## License & Attributions

- Repository: **[github.com/22-db-22/SUBCOLAB](https://github.com/22-db-22/SUBCOLAB)**
- Licensed under **[GPL-3.0](LICENSE)**. See **[NOTICE](NOTICE)** for third-party credits.
- Inspired by [OpenScribe](https://github.com/faisal-saddique/openscribe) (MIT) by Faisal Saddique.
