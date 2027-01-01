<div align="center">

# SUBCOLAB

**Real-time English subtitles, fast media downloads, private video vault, and music/podcast playback on Android — without browser tabs or Termux**

Powered by optional **Google AI Studio (Gemini API)** + modular **Google Colab T4 GPU** AI models (**Systran Faster-Whisper Large-v3**, **Large-v3-Turbo**, plus custom Hugging Face & GitHub models you add for Colab) + embedded **`libmpv`** & **`yt-dlp` / `aria2c`**

[![Download APK](https://img.shields.io/badge/Download-SUBCOLAB%20v3.1.2-E11D48?style=for-the-badge&logo=android&logoColor=white)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(arm64)-2563EB?style=for-the-badge)](https://github.com/22-db-22/SUBCOLAB/releases)
[![AI Engines](https://img.shields.io/badge/AI-Gemini%20%2B%20Modular%20Colab%20T4-E11D48?style=for-the-badge)](#ai-subtitle-engines--model-management)
[![yt-dlp + aria2c](https://img.shields.io/badge/yt--dlp%20%2B%20aria2c-1%2C500%2B%20Sites-2563EB?style=for-the-badge)](#supported-platforms--media)
[![License](https://img.shields.io/badge/License-GPL--3.0-2563EB?style=for-the-badge)](LICENSE)

</div>

---

## Why SUBCOLAB?

International clips, social videos, podcasts, and offline media often lack usable English subtitles or force you through desktop scripts and browser tabs.

**SUBCOLAB v3.1.2** combines a **dual-AI subtitle & 3-line lyrics engine**, **Turbo Multi-Stream video/audio downloader**, **cinema-black `libmpv` player with swipe-scrub frame previews**, **PIN-protected Hidden Video Vault**, and **full Videos, Audiobooks (with lightweight eBook sync), Podcasts & Music library** inside a single native Android APK (`arm64-v8a`).

- **Instant or Private AI Subtitles:** Use your own encrypted **Google AI Studio (Gemini API)** key for instant zero-GPU subtitles, your own free **Google Colab T4 GPU** for uncensored local open-source ASR/translation models, or let **Auto** route between them seamlessly.
- **Zero-Idle-GPU Policy:** Saving videos/music, browsing your library, and playing offline or vaulted media run strictly on your phone's network and storage — never waking Colab unless you request Colab AI processing.

---

## Supported Platforms & Media

Powered by an embedded [`youtubedl-android`](https://github.com/yausername/youtubedl-android) (`yt-dlp` + `ffmpeg` + `aria2c`) stack:

| Source | Platforms & Formats | Highlights |
| :--- | :--- | :--- |
| **Social & Community Apps** | **Instagram** (Reels & posts), **Reddit**, **TikTok**, **Facebook Watch** | Share directly via **Share → SUBCOLAB**; automatic redirect unwrapping & phone-network relay |
| **Offline & Local Media** | Device `.mp4`, `.mkv`, `.webm`, `.mov`, `.mp3`, `.opus`, `.flac`, `.m4a`, `.m4b`, `.epub`, `.pdf`, `.txt` | Open local videos/audiobooks/eBooks in-place (zero copying!) for playback, reading, & Colab sync |
| **Long-Form & Regional Video** | **Dailymotion**, **Bilibili**, **Vimeo**, **Twitch** VODs, **NicoNico**, **VK**, **Kick**, **Rumble**, and 1,500+ extractors | Adaptive `15s–60s` chunking, **Turbo Multi-Stream (`aria2c`)**, and **Auto-Resume** recovery |
| **Optional Caption Fallbacks** | **YouTube** (`watch`, `shorts`, `live`, playlists), **X (Twitter)** | Handy fallback when creator captions or built-in auto-translate are missing, disabled, or inaccurate |

---

## What's New in `v3.1.2`

- **Screen-Off Safe Background Sync & Single-Pass FFmpeg Chunking:** Audiobook and Podcast sync now run inside an on-demand Foreground Service (`mediaProcessing` on API 35+, `dataSync` on API 29–34) with a timeout-bounded `PARTIAL_WAKE_LOCK` and working **`Cancel Sync`** notification button, tearing down immediately when finished, failed, or cancelled. Large single-file audiobooks (`.m4b` etc.) now encode via a single sequential `ffmpeg -f segment -segment_time 1800` pass instead of dozens of slow `-ss` seeks.
- **Global `Awake` Toggle Fix:** Fixed `AudiobookEbookView` unconditionally clearing `FLAG_KEEP_SCREEN_ON`, so enabling the header **`Awake`** toggle stays respected when entering or leaving the eBook reader (still cleared immediately when toggled OFF).
- **Colab Diagnostics & Upload Path Resolution:** `ColabClient` now buffers recent Jupyter stdout/stderr lines and parses ANSI-stripped Python `traceback` arrays on `SystemExit: 1` failures. `audiobook_sync_worker.py` logs explicit `STAGE=...` markers, prints full stderr tracebacks, logs pip failures without touching Colab's CUDA/PyTorch stack, dynamically resolves uploaded files across `cwd`, `/content`, and `/`, and fails loudly if 0 chunks exist on disk. Also logs `T4_IDLE_WATCHDOG_ARMED (10m)`.
- **Unclipped `T4 Warm • Close T4` Header Bar:** Moved the warm T4 indicator out of the 64dp `TopAppBar` title column into a slim unclipped strip directly below it with a `>= 32dp` tap target for **`Close T4`**.

## What's New in `v3.1.1`

- **Colab Audiobook Sync Upload Fix & T4 Quota Guard:** Fixed `Errno 2` single-level directory uploads via idempotent parent directory creation, enforced **phone-first audio encoding before waking Colab T4**, added a clickable **`Close T4`** chip in the header, **`Re-sync?`** confirmation when already synced, concise single-line lifecycle logs, and reliable 10-min idle shutdown after failed or cancelled jobs.
- **Podcast `Generate Transcript (Colab Turbo)`:** Reuses chunked compressed `libopus 20k` (`aac 24k` fallback) prep + `faster-whisper large-v3-turbo` on Colab T4 (zero Gemini API) saved locally for offline reuse.
- **Comfortable `eBook` Reader UX:** Removed the floating `Controls` pill and 2s auto-hide, pinned an opaque sync progress bar above the reading column, introduced a solid opaque **`Read / Style / Sync`** bottom dock (`14sp..28sp` stepper, **`Replace eBook`**, **`Remove eBook`**), added **`Night Cream`** plus warmer **`Soft Dark`** and **`OLED Black`** themes, added a plain **`Live`** snap-back pill, and fixed the shared Player bottom-left label to **`eBook`** for Audiobooks.
- **Zero-Copy Shared Audio Import & Accurate `VIDEO` Badges:** MediaStore / `file://` / persistable SAF audio files now stay in-place without internal copying, added a safe orphan-copy audit helper (never deletes a sole copy), and verified actual video tracks before showing `VIDEO` on Podcast cards.

## What's New in `v3.1.0`

- **Dedicated Long-Form Skip Row (`±5m`, `±1m`, `±10s`):** Main **Audiobook** and **Podcast** players now place **`[ -5m ] [ -1m ] [ -10s ] [ +10s ] [ +1m ] [ +5m ]`** cleanly directly beneath `[ |◄ ] ( ► / ❚❚ ) [ ►| ]` (360dp-safe, no duplicate `±10s`, notification bar & floating mini-player kept compact).
- **Lightweight Device-Only `eBook` Tab Inside Audiobooks:** Replaces `Transcript` → **`eBook`** only for Audiobooks (keeps `Transcript` for Podcasts and `Lyrics` for Music). Attach local **`.epub`**, **`.pdf`**, or **`.txt`** files in-place via SAF with **zero heavy reader dependencies**:
  - **`.epub` & `.txt`:** Streaming pure-Kotlin parser (1 chapter in RAM at a time) rendered in native Compose with bundled `Sans / Serif / Mono / System` fonts.
  - **`.pdf`:** Built-in Android `PdfRenderer` capped at **3 downsampled page bitmaps in RAM**, supporting both **Scroll** and **Page Flip**, GPU `ColorMatrixColorFilter` theming, and normalized sentence highlight overlays.
  - **5 Uniform Themes & 2s Auto-Hide Dock:** `Light`, `Cream`, `Sepia`, `Soft Dark`, and `OLED Black`. Controls start hidden, reveal on tap, auto-hide after **2 seconds** (pausing while dragging sliders or inside dialogs), and include **Auto-Scroll / Auto-Flip** (`0 Hz` idle, pauses immediately on manual touch/drag, strict `FLAG_KEEP_SCREEN_ON` guard).
- **All-in-Colab T4 Sync & Whisper Turbo Pipeline (Zero Gemini API):** Compresses audio locally with bundled `ffmpeg` (`libopus` 20 kbps `.opus`, falling back to `aac` 24 kbps `.m4a`, deleted in `finally`) and runs **CTC forced alignment (`MMS_FA`)** on Colab T4 with automatic **`faster-whisper large-v3-turbo`** fallback for audio-only sync, mismatched intros, or scanned PDFs (`< 50 chars/page`). Saves only compact `sync_map.json` in `filesDir/audiobook_sync/`, with **Intro Jump**, instant 0-GPU **Re-anchor Here**, and **`-1s / +1s` Sync Nudge**.

## Highlights from `v3.0.0`

### Audiobooks Tab, `Music` Rename & Direct 7-Speed Picker
- **New `Audiobooks` Tab (right before `Podcasts`):** Top tab order is now `[(Errors?), (FFmpeg?), General, Videos, Audiobooks, Podcasts, Music]`. The `Audio` tab UI label is renamed to **`Music`** while preserving internal `MainTab.AUDIO` and storage keys for seamless in-place updates.
- **Full Audiobook Bookshelf:** Includes a **Continue Listening** spotlight hero card, persisted **Grid / List** toggle, status badges (`In Progress`, `Not Started`, `Completed`), full wrapped titles, compact offline **Listening Stats** mini-card (`Hours Listened` & `Books Completed`), **8 sort modes** (`Last Listened`, `Title (A–Z)`, `Author (A–Z)`, `Duration (Longest)`, `Duration (Shortest)`, `Time Remaining`, `Date Added`, `Progress %`), single-row filter chips (`All`, `In Progress`, `Not Started`, `Completed`), and compact `+` import (`Add Audiobook File` / `Add Multi-File Book`).
- **Chapters & Playback Features:** Supports **multi-file audiobooks** (chapter reorder & remove) and embedded **`.m4b` / MP4 Nero `chpl` chapters**, **dual progress bars** (chapter + total book / remaining time read in leaf composables), **per-book speed memory**, **direct 7-speed picker** (`0.5x · 0.75x · 1.0x · 1.25x · 1.5x · 1.75x · 2.0x`) on **Podcasts**, **Audiobooks**, and **Now Playing**, **Sleep Timer** (`Off · 15m · 30m · 45m · 60m · End of Chapter`) with gentle ~6s fade-out and immediate volume reset, **Undo Jump & Listening History** (hard-capped at 15 entries per book), **Auto-Rewind on Resume** (`Off / 3s / 5s / 10s / 30s`), **Volume Boost** via built-in `LoudnessEnhancer` (released on pause/stop/off), **subtle cover-art tinted player**, and **Pure OLED Black** toggle. *(Note: `Skip Silence` is persisted as a preference; live PCM silence-stripping requires Media3 while SUBCOLAB uses Android's lightweight native `MediaPlayer`.)*
- **Unified Routing & Backup (`v2 ↔ v3`):** Wired into **`Move to…`** (`Music · Podcasts · Audiobooks`), **Share → Save Media** and **General** audio destination chips (`[ Music ] [ Podcasts ] [ Audiobooks ]`), full delete purge (`purgeItemState` + `CoverTintCache` / `ImageBitmapCache` eviction), and **`.json` Snapshot Backup v3** (`subcolab_backup_v3_YYYYMMDD_HHmmss.json`, fully backward-compatible with v1/v2 backups while preserving existing audiobooks and never exporting media files, API keys, cookies, or signing secrets).

## Highlights from `v2.0.1`

### Library Organization, Cold-Launch Restore & Download Routing
- **Unified `"Move to…"` Dialog:** Virtual-metadata `"Move to…"` sheet across **Videos**, **Audiobooks**, **Podcasts**, and **Music** with nested folder targets, cycle prevention, and inline `+ New Folder`.
- **Cold-Launch State Restore:** Remembers the last top-level tab (never transient `Error` or `FFmpeg` tabs), last `Music` sub-tab (`Recent` default on fresh install), open nested folder, scroll positions, and last playing item visibly restored in a **paused, ready-to-resume** state (never auto-plays).
- **1-Tap Destination Chips:** Both the **Share → Save Media** overlay and the **General** tab download card include compact **`[ Videos ]` / `[ Podcasts ]`** and **`[ Music ]` / `[ Podcasts ]` / `[ Audiobooks ]`** chips (plus optional folder picker) remembered per media type.
- **Batch `.csv` Import & Download Hardening:** Supports RFC-4180 `.csv` alongside `.txt` in batch downloads, `share.echomusic.fun` URL normalization, fail-fast playlist/bot-check/403/429 handling, `aria2c` `-x 4 -s 4` cap, and `no_backup/yt_cookies.txt` storage (never logged or backed up).
- **Compact In-Tab `+` Import Buttons:** A single compact `+` icon button beside the search bar on **Videos**, **Audiobooks**, **Podcasts**, and **Music** adds local files directly without bulky bars or floating buttons, with duplicate prevention.
- **Full Delete Purge & Zero-Duplicate Protection:** Deleting any item or pack atomically clears all folder references, podcast/override flags, audiobook entries, resume timestamps, recent history, playback queue entries, cold-launch last-playing pointer, and matching memory/disk thumbnail & cover-tint cache entries.
- **Full App Snapshot Backup (`.json`):** Exports/imports `subcolab_backup_v3_YYYYMMDD_HHmmss.json` with `Merge (default)` vs `Replace`, portable `(displayName, fileSizeBytes)` reinstall re-linking, and strict exclusion of media files, Gemini API keys, `cookies.txt`, and signing secrets.

### Modular AI Subtitle Pipeline & Custom Colab Models
- **Built-in & Extensible Subtitle Engines:** Combine fast **Google AI Studio (Gemini)** and local **Google Colab T4 GPU** engines, or add custom models for Colab:
  - **Built-in ASR Models:** **`Systran Faster-Whisper Large-v3`** (multilingual speech recognition with native built-in English translation), **`Systran Faster-Whisper Large-v3-Turbo`** (fast multilingual transcription), and **`Gemini Audio Direct`**.
  - **Built-in Translators:** **`Built-in`** (native English translation when supported by the ASR engine) and **`Gemini Text Translate`**.
  - **Custom Colab Models:** Other **Hugging Face** or **GitHub** ASR and translation models can also be added directly for Colab execution inside **Settings → API Key & AI Engine → `+ Add Custom Model`**.
- **Smart Auto-Detection for Custom Models:** Paste any **Hugging Face** or **GitHub** repo URL in **Settings → API Key & AI Engine** — SUBCOLAB inspects the repo metadata (and optionally uses Gemini search) to automatically pick the right adapter, precision, GGUF quantization, and whether the model natively translates to English or needs an automatic translator pairing.
- **High-Speed Colab Downloads & GPU-Batched Translation:** Accelerated model fetching via `hf_transfer`, Xet, and parallel `snapshot_download(max_workers=8)`, paired with left-padded GPU-batched CausalLM/Seq2Seq translation, dynamic token caps, duplicate-line caching, and live progressive subtitle streaming.
- **Model Cache Cleanup & Runtime Updates:** One-tap buttons in **Settings → API Key & AI Engine** to **Update Models & Runtime** (Gemini catalog, custom model metadata, Colab ML libraries, and `yt-dlp`), **Clear Loaded Colab Cache** (frees Colab VRAM & disk caches), or **Remove All Custom Models**.
- **Pipelined Multi-Video Batch Subtitles:** Select multiple videos in the **Videos** tab to generate subtitles sequentially with 2-lane pipelined look-ahead audio extraction while keeping your warm Colab T4 session alive between videos.

### Fast Downloads & Auto-Resume
- **Turbo Multi-Stream (`aria2c`) for Non-YouTube Sites:** Optional 4/6/8 parallel stream downloading in **Settings → Downloads** with automatic step-down and resume if a server limits parallel connections (YouTube automatically stays protected against `403`/`429` throttling).
- **Self-Healing Auto-Resume & Live Telemetry:** Recovers automatically from transient network drops, preserves `.part` resume state, and streams real-time `%`, speed, and ETA.
- **2-Tab Share Overlay (`General` | `Save Media`):** Switch between instant AI subtitle playback/download or pure phone-network **Video (MP4)** / **Audio-Only Music Track** downloads with embedded cover art and bilingual `English Title (Original Title)` naming.

### Cinema `libmpv` Video Player, Zero-Copy Access & Hidden Vault
- **Direct Landscape Playback & Orientation Toggle:** Videos open directly in horizontal fullscreen with a one-tap **Vertical / Horizontal** orientation switch in the top player bar, swipe-scrub frame thumbnail preview, isolated edge brightness/volume gestures, double-tap seek, live subtitle sync/style controls, and PiP.
- **Zero-Copy Local Video Access:** Opening local or Gallery videos plays and extracts compact temporary speech audio directly in-place without duplicating or moving the video file (external providers with temporary access prompt for SUBCOLAB's in-app picker instead of copying).
- **Top-Bar Keep-Screen-Awake (`WakeLock`) Toggle:** Dedicated toggle right beside the `SUBCOLAB` title in the main app header keeps your screen awake during long downloads, batch runs, or playback until you switch it off.
- **PIN-Protected Hidden Video Vault:** Move sensitive videos into encrypted-path private app storage (`.subcolab_vault/`) with `.nomedia` isolation — the only flow that moves videos out of public folders. Hiding a video archives all of its subtitles and removes its public copy; in-flight single or batch subtitle jobs on hidden videos write strictly inside the private vault even if the screen locks mid-job.

### Music, Podcasts & 3-Line AI Lyrics
- **Complete Audio & Podcast Tab:** Browse by **All Songs**, **Folders**, **Playlists**, **Artists**, or **Podcasts** with instant search, pull-to-refresh rescanning, custom SAF folder imports, podcast resume memory, duplicate-free indexing, and **Hide from SUBCOLAB**.
- **Gesture-Driven Now Playing & Floating Bar:** Swipe up on the mini-player to expand, drag sideways on artwork to switch tracks, reorder **Up Next**, and control playback from lockscreen notifications or the optional translucent floating control bar.
- **Synced & 3-Line Interleaved Lyrics:** Fetches embedded tags and online `.lrc` lyrics (`LRCLIB`, `Lyrics.ovh`, `ChartLyrics`), plus AI-generated stacked **Original + English + Transliteration** lyrics.

---

## AI Subtitle Engines & Model Management

### Processing Modes (`Settings → API Key & AI Engine`)
1. **`Auto (Gemini API → Colab Fallback)`:** Uses your Google AI Studio key for fast zero-GPU starts and falls back to Colab automatically if needed *(respecting your custom long-video duration threshold and uncensored local model lock)*.
2. **`Gemini API Only`:** Runs entirely via Google AI Studio with weekly `v1beta/models` auto-discovery, **`Fast` / `Quality`** tiers, and per-model rate-limit cascading.
3. **`Colab Only (Local T4 GPU)`:** Runs audio transcription and translation exclusively on your private Google Colab T4 session.

### Model Maintenance Controls
Inside **Settings → API Key & AI Engine → Custom Models, Cache & Updates**:
- **`+ Add Custom Model`:** Paste a Hugging Face repo ID/URL or GitHub URL — SUBCOLAB resolves the optimal adapter and translation pairing automatically.
- **`Update Models & Runtime`:** Refreshes the Gemini model catalog, re-resolves saved custom model capabilities, upgrades ML packages on an active Colab session, and updates local `yt-dlp`.
- **`Clear Loaded Colab Cache`:** Unloads cached GPU/CPU models from the active Colab worker and clears `/content/whisper_models` and Hugging Face/Torch disk caches.
- **`Remove All Custom Models`:** Clears all user-added custom models while keeping all built-in models safe.

---

## Architecture Overview

```text
┌─────────────────────────────────────────────────────────────────────────────┐
│  Android Phone (Standalone Kotlin + Jetpack Compose APK — arm64-v8a)        │
│                                                                             │
│  1. Share / Paste URL, Batch Select, or Open Local Video / Audio            │
│       │                                                                     │
│       ▼                                                                     │
│  2. Embedded yt-dlp + aria2c (Turbo Multi-Stream) + ffmpeg + Local Vault    │
│       ├──► Save Media / Downloads/SUBCOLAB / Music/SUBCOLAB ──► Library     │
│       ├──► Private .subcolab_vault/ (PIN-locked, .nomedia)  ──► Vault       │
│       ├──► Live Stream / Local / Vault File ────────────────► libmpv Player │
│       ├──► Gemini Router (16 kHz compact audio) ───────────┐                │
│       └──► Pipelined Audio Chunks (Colab T4 Worker) ───────┼──► Live SRT/3L │
└────────────────────────────────────────────────────────────┼────────────────┘
                                                             │
       ┌─────────────────────────────────────────────────────┴────────────────┐
       ▼ (Optional: Encrypted API Key)                       ▼ (Google OAuth)
┌──────────────────────────────────┐     ┌────────────────────────────────────┐
│  Google AI Studio (Gemini API)   │     │  Your Google Colab T4 GPU Session  │
│  • Weekly v1beta/models sync     │     │  • Faster-Whisper Large-v3 / Turbo │
│  • Instant start, zero GPU boot  │     │  • Custom Hugging Face / GitHub HF │
│  • Fast & Quality tier cascade   │     │  • Optional Custom Translator GPU  │
└──────────────────────────────────┘     └────────────────────────────────────┘
```

---

## Download & Quick Start

1. Download **`SUBCOLAB-v3.0.0-arm64-v8a.apk`** from **[GitHub Releases](https://github.com/22-db-22/SUBCOLAB/releases)** or **[GitHub Actions](https://github.com/22-db-22/SUBCOLAB/actions)** *(Android 8.0+, 64-bit `arm64-v8a`)*.
2. Install the APK *(enable **Install unknown apps** if prompted)*.
3. Grant **Notifications** and **Photos/Videos Storage** access *(so local and Gallery videos play and extract subtitles in-place without copying; optionally allow **Display over other apps** if you want the floating music bar or Watch Now auto-open over other apps)*.
4. Configure your preferred AI engine in **Settings → API Key & AI Engine** *(optional — not required for **Save Media**, **Videos**, **Audio**, or **Online Lyrics**)*:
   - Paste an optional **Google AI Studio API Key** for instant zero-GPU Gemini subtitles & 3-line lyrics, **and/or**
   - Tap **Sign in with Google** to connect your own free **Google Colab T4 GPU** runtime for built-in **Faster-Whisper Large-v3 / Large-v3-Turbo** or any custom Hugging Face / GitHub models you add.
5. Share any link or local media file to **SUBCOLAB**, or open **Videos** / **Audio** to play, batch-subtitle, or organize your library.

---

## Player Controls & Gestures

Inside the cinema-black `libmpv` video player:

| Gesture / Control | Action |
| :--- | :--- |
| **Horizontal Swipe on Video** | Smoothly scrub forward / backward with live frame thumbnail preview & delta timestamp |
| **Vertical Swipe (Left / Right)** | Adjust isolated player brightness (left) or media volume (right) |
| **Double-Tap Left / Right** | Seek backward / forward by your configured step (`5s` / `10s` / `15s` / `30s`) |
| **Scrub Timeline Ahead** | Triggers **Seek-Ahead Jump** on Colab from your target timestamp |
| **CC Style & Sync Drawer** | Adjust subtitle font size, outline/box style, and timing offset live |
| **CC / Fullscreen / PiP / Download** | Toggle English/Original subtitles, fullscreen, Picture-in-Picture, or background save |

---

## Privacy, Storage & Hygiene

> [!NOTE]
> **Zero developer servers:** Your Google AI Studio API key, Google OAuth2 tokens, and Vault PIN hash are stored strictly on your device using Android Keystore-backed `EncryptedSharedPreferences`. All AI requests go directly from your phone to Google APIs or your own Colab session.

- **Automatic Temp Cleanup:** Every subtitle and audio job cleans up its temporary extracted audio in a `finally` block immediately after completion or cancellation, and a startup cache sweeper removes orphaned temp files older than 24 hours without touching vaulted files, shared media, or saved settings.
- **Hidden Vault Reminder:** Because hidden videos live inside SUBCOLAB's private app storage, unhide any videos you want to keep before uninstalling the app.
- **Private / Login-Gated Sites:** Import a Netscape `cookies.txt` file in **Settings → Video & Translation** when needed.

---

## License & Attributions

- Repository: **[github.com/22-db-22/SUBCOLAB](https://github.com/22-db-22/SUBCOLAB)**
- Distributed under **[GPL-3.0](LICENSE)**. See **[NOTICE](NOTICE)** for full third-party credits and open-source licenses.
- Based on & inspired by [OpenScribe](https://github.com/faisal-saddique/openscribe) (MIT) by Faisal Saddique.
