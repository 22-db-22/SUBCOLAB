<div align="center">

# SUBCOLAB

**Real-time English subtitles for international, social & offline videos on Android — without browser tabs or Termux**  
Powered by optional **Google AI Studio (Gemini API)** + **Whisper `large-v3`** on your own free Google Colab T4 GPU + built-in `libmpv` player & `yt-dlp`

[![Download APK](https://img.shields.io/badge/Download-SUBCOLAB%20v2.0-E11D48?style=for-the-badge&logo=android&logoColor=white)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(arm64)-2563EB?style=for-the-badge)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Gemini + Whisper](https://img.shields.io/badge/AI-Gemini%20API%20%2B%20Whisper%20v3-E11D48?style=for-the-badge)](#supported-platforms--media)
[![yt-dlp](https://img.shields.io/badge/yt--dlp-1%2C500%2B%20Sites-2563EB?style=for-the-badge)](#supported-platforms--media)
[![License](https://img.shields.io/badge/License-GPL--3.0-2563EB?style=for-the-badge)](LICENSE)

</div>

---

## Why SUBCOLAB?

Apps and regional video sites without built-in subtitle translation—like **Instagram**, **Reddit**, **Local Video Files**, **Dailymotion**, **Bilibili**, **TikTok**, **Vimeo**, **Twitch VODs**, **NicoNico**, and **1,500+ video sites** *(plus **YouTube** and **X** as optional fallbacks when built-in captions are unavailable)*—usually force you into desktop browsers or messy scripts.

**SUBCOLAB v2.0** brings **Gemini API + Colab Whisper `large-v3` subtitle translation** **and** **phone-network Video / Music Track saving** into one standalone Android APK: share a link or local media file from any app to translate speech live (using an optional **Google AI Studio API Key** for instant zero-GPU starts, automatic **Google Colab T4** fallback, or **Colab Whisper Only**), or swipe to **Save Media** to download **Video (with Audio)** or **Audio-Only Music Tracks** *(with embedded cover art + ID3/Vorbis tags)* strictly on your phone's network without ever waking Colab.

---

## Supported Platforms & Media

Powered by an embedded [`youtubedl-android`](https://github.com/yausername/youtubedl-android) (`yt-dlp` + `ffmpeg` + `aria2c`) engine, SUBCOLAB prioritizes platforms that lack built-in translation, alongside offline media and optional fallbacks for major sites:

| Priority / Source | Platforms & Media | How SUBCOLAB Helps |
| :--- | :--- | :--- |
| **Social & Community Apps** | **Instagram** (Reels & posts), **Reddit**, **TikTok**, **Facebook Watch** | Share directly via **Share → SUBCOLAB**; automatic phone/Colab relay handles strict app links cleanly |
| **Offline & Local Media** | Device `.mp4`, `.mkv`, `.webm`, `.mov`, and `.mp3`/`.opus`/`.flac`/`.m4a` files | Open/share local videos for translated `.srt`/`.ass`/`.vtt` subtitles, or import shared audio directly into your **Audio** library |
| **Regional & Long-Form Video** | **Dailymotion**, **Bilibili**, **Vimeo**, **Twitch** VODs, **NicoNico**, **VK Video**, **Kick**, **OK.ru**, **Rumble**, and 1,500+ extractors | Adaptive `15s–60s` chunking or Gemini macro-chunking with seek-ahead support for dramas, streams, and foreign clips |
| **Sites With Built-In Translation *(Optional Fallback)*** | **X (Twitter)**, **YouTube** (`watch`, `shorts`, `live`) | Handy fallback when creator captions or built-in auto-translate are disabled, missing, or inaccurate |

> [!TIP]
> **Redirect Unwrapping & Zero-Idle-GPU Policy:** SUBCOLAB automatically unwraps Google, Instagram, and Facebook redirect URLs (`google.com/goto?url=...`, `l.instagram.com`, etc.) and never boots your Colab T4 GPU for `Save Media` downloads, local playback, or Gemini API jobs unless an automatic Colab fallback is needed.

---

## What's New in `v2.0` (Compared to `v1.0`)

- **Optional Google AI Studio (Gemini API) Engine + Weekly Auto-Discovery**: Add your own encrypted Gemini API key in **Settings** for instant subtitle and 3-line lyrics generation without booting a T4 GPU, featuring weekly `v1beta/models` auto-discovery, **`Fast` / `Quality`** tier modes, per-model cooldown cascading, automatic fallback to **Colab Whisper**, **Prefer Colab for Videos > 10 min**, and experimental **Race When Colab Warm**.
- **Full Built-In Music & Podcast Player Tab (`Audio`)**: `v1.0` focused purely on translated video streams and downloads; `v2.0` adds a complete audio player with **All Songs / Folders / Playlists / Artists / Podcasts** browsing, always-on search, **Pull-to-Refresh** rescanning, **Play All**, custom playlists, smart podcast position resume, **Hide from SUBCOLAB**, and direct import when sharing audio files to SUBCOLAB.
- **2-Tab `Save Media` Mode + Live Transfer Telemetry**: Download phone-network MP4 videos (`480p`/`720p`/`1080p`) or **Audio-Only Music Tracks** (`Opus`/`MP3`/`FLAC` with embedded cover art + ID3/Vorbis tags) with real-time **`%` progress, transfer speed, and ETA** — zero Colab quota used.
- **Interactive Gesture Player & Smooth Transitions**: Swipe up on the mini-player bar to expand smoothly over the Audio tab, drag sideways on album art to preview/switch **Previous / Next** songs live, pull up to reveal **Up Next**, or pull down to minimize back to your library.
- **Synced & 3-Line Interleaved Lyrics**: Fetches timed `.lrc` & plain lyrics from embedded tags or key-free sources (`LRCLIB`, `Lyrics.ovh`, `ChartLyrics`) with tap-to-seek auto-scroll—plus **Get Lyrics from Whisper AI** *(or Gemini AI, with live **Stop** cancel)* displaying stacked **All (3 Lines)** (**Original + English + Transliteration**).
- **Unicode & Bilingual Titles, Swipe-to-Dismiss Banners & Private `.nomedia` Storage**: Preserves Korean/Hindi/Japanese scripts, formats non-English downloads as `English Title (Original Title)`, isolates app cache/shared audio inside `.subcolab_data` with `.nomedia` protection, remembers dismissed banners, and routes failed links into a dynamic **Canceled / Error** tab.

---

## Core Features (`v2.0`)

- **Native Standalone Android App:** Built with Kotlin + Jetpack Compose + Material 3 (`arm64-v8a`, Android 8.0+)—zero browser tabs or Termux required, installing directly over `v1.0`.
- **Flexible Dual-AI Subtitle Pipeline (`Gemini API` + `Colab Whisper`):**
  - Choose **`Auto (Gemini API -> Colab Fallback)`**, **`Gemini API Only`**, or **`Colab Whisper Only`** in **Settings**, plus **`Fast` (Latency-First)** vs **`Quality` (Accuracy-First)** mode, optional **`Prefer Colab for Videos > 10 min`**, and **`Race When Colab Warm`**.
  - When a Google AI Studio key is configured, SUBCOLAB auto-refreshes eligible `generateContent` Gemini models weekly via `v1beta/models`, compresses audio chunks cleanly to 16 kHz mono, cascades past rate-limited (`429`) or paid-only tiers, and hands off seamlessly to Colab Whisper on failure.
- **2-Tab Swipeable Share Overlay (`General` | `Save Media`) + Local Audio/Video Share:**
  - **Tab 1 — General:** Quick language presets (**Auto**, **Chinese**, **Korean**, **Jap**) + searchable **All ~99** languages, **`Fast` / `Quality`** mode, **`large-v3` / `turbo`** Whisper selector, **Clean Audio**, **Vocal Boost / Cut Music**, and **High-Precision Beam Search** → **Watch Now (With Translated Subs)** or **Download (Video + Translated Subs)**.
  - **Tab 2 — Save Media (Phone Network Only — Zero Colab):** Pick `480p` / `720p` / `1080p` and tap **Download Video (MP4 + Audio)** or **Download Audio Only (Music Track)** with live `%`, speed, and ETA updates.
  - **Shared Audio / Local Files:** Opening or sharing an audio file launches straight into SUBCOLAB's private `.subcolab_data/shared_media` library and starts playback immediately; local videos open subtitle generation directly.
- **Clean Navigation Tabs (`General`, `Videos`, `Audio`, plus dynamic `Canceled / Error`):**
  - **General Tab:** Paste or share any URL *(with quick Paste & `X` Clear buttons)*, pick local device media, swipe away status/completion banners persistently, monitor live progress, or tap **Cancel All** cleanly.
  - **Videos Tab *(Completed Only)*:** Dedicated library for completed downloaded videos and translated subtitle packs with inline renaming, resolution switching, audio extraction, and subtitle regeneration—played inside SUBCOLAB's `libmpv` player.
  - **Audio Music & Podcasts Tab:** Includes always-visible search, **All Songs / Folders / Playlists / Artists / Podcasts** filters, **Pull-to-Refresh** rescanning of `Music/SUBCOLAB/` + custom SAF folders, track hiding (**Hide from SUBCOLAB**), and duplicate-free indexing. Podcasts automatically stay separated from music/shuffle and remember playback position across restarts.
  - **Dynamic `Canceled / Error` Tab:** Appears automatically to the left of **General** only when canceled or failed links exist *(with status badge, **Copy Link**, and **Clear All**)*.
- **Modern Gesture Player, Playlists & `Up Next` Queue:**
  - Swipe up on the mini-player bar to expand Now Playing smoothly; drag sideways on album art to preview/switch **Previous / Next** songs; pull up for **Up Next** or pull down to minimize back to your library.
  - Reorder **Up Next** queue items cleanly or swipe sideways to remove; create, rename, and delete playlists; explicit shared playlist/album links download all entries automatically *(ignoring YouTube `RD...` radio mixes)*.
- **Synced Online Lyrics, 3-Line AI Lyrics & UTF-8 `.nomedia` Caching:**
  - Loads embedded lyrics tags (`USLT` / Vorbis `LYRICS`), `.srt`/`.lrc` sidecars, or key-free public lyrics sources (`LRCLIB`, `Lyrics.ovh`, `ChartLyrics`) with full UTF-8 support and local caching inside `.nomedia`-protected storage.
  - Tap **Get Lyrics from Whisper AI** *(routes through Gemini 3-line lyrics when configured or Colab Vocal Boost Whisper, with live **Stop** button)* to generate timed **Original**, **English**, **Transliteration**, and stacked **All (3 Lines)** cues.
- **Persistent Background Music + Media Notification + Floating Bar:**
  - Plays continuously across tabs and in the background with **Prev / Play-Pause / Next / Stop** lockscreen & notification controls, plus a compact floating background control bar (**Shuffle, Repeat, Prev, Play/Pause, Next, SeekBar, Close `X`**) with configurable opacity in **Settings**.
- **Global Audio Quality, Bilingual Naming & Isolated Video Brightness:**
  - Pick **Best Opus**, **Best MP3**, or **Best Overall (Lossless/Opus)** once in **Settings**; embeds cover art + metadata and formats non-English titles cleanly as `English Title (Original Title)` while preventing filename collisions (`Title__1`, `Title__2`, ...).

---

## How It Works

```text
┌─────────────────────────────────────────────────────────────────────────────┐
│  Android Phone (Single Standalone APK — Kotlin + Jetpack Compose)           │
│                                                                             │
│  1. Share / Paste URL or Open Local Audio / Video                           │
│       │                                                                     │
│       ▼                                                                     │
│  2. Embedded yt-dlp + Loopback Proxy (127.0.0.1) + Encrypted Local Vault    │
│       ├──► Save Media / Music/SUBCOLAB/ / .subcolab_data ──► Videos / Audio │
│       ├──► Live Stream / Local URI ────────────────────────► Embedded libmpv│
│       ├──► Gemini Router (16 kHz compact audio) ───────────┐                │
│       └──► Adaptive 15–60s Audio Chunks (Colab fallback) ──┼──► Live SRT/3L │
└────────────────────────────────────────────────────────────┼────────────────┘
                                                             │
       ┌─────────────────────────────────────────────────────┴────────────────┐
       ▼ (Optional: Encrypted API Key)                       ▼ (Google OAuth)
┌──────────────────────────────────┐     ┌────────────────────────────────────┐
│  Google AI Studio (Gemini API)   │     │  Your Google Colab T4 GPU Session  │
│  • Weekly v1beta/models sync     │     │  • Whisper large-v3 / turbo        │
│  • Zero GPU boot (<10m / Fast)   │     │  • Long videos (>10m) & Fallback   │
└──────────────────────────────────┘     └────────────────────────────────────┘
```

---

## Download & Quick Start

1. Download **`SUBCOLAB-v2.0-arm64-v8a.apk`** from **[GitHub Releases](https://github.com/22-db-22/SUBCOLAB/releases)** or **[GitHub Actions](https://github.com/22-db-22/SUBCOLAB/actions)** *(Android 8.0+, 64-bit `arm64-v8a` — installs directly over `v1.0`)*.
2. Tap the `.apk` to install *(allow **Install unknown apps** if prompted)*.
3. Open **SUBCOLAB**, allow **Notifications** *(and optionally **Display over other apps** for the floating background music control bar and Watch Now auto-open over other apps)*.
4. Choose your AI engine in **Settings** *(optional — not required for **Save Media**, **Videos**, **Audio**, or **Online Lyrics**)*:
   - Paste an optional **Google AI Studio API Key** for instant, zero-GPU Gemini subtitles and 3-line lyrics, **and/or**
   - Tap **Settings → Sign in with Google** to authorize your own **Google Colab T4 GPU** session for private Whisper `large-v3` processing, long videos, and automatic fallback.
5. Share a video, music link, playlist, or audio file *(or pick a local file / paste a URL)*, choose **General** or swipe to **Save Media**, and manage your library in **Videos** and **Audio**.

---

## Player Controls & Gestures

Inside the cinema-black `libmpv` video player:

| Gesture / Control | Action |
| :--- | :--- |
| **Vertical Swipe (Left Half)** | Adjust player brightness smoothly *(isolated to player screen only)* |
| **Vertical Swipe (Right Half)** | Adjust media volume smoothly |
| **Double-Tap Left / Right** | Seek backward / forward `10s` |
| **Scrub Timeline Ahead** | Triggers **Seek-Ahead Jump** on Colab from your target timestamp |
| **CC Style & Sync Drawer** | Adjust subtitle font size, border/box style, and timing offset without reloading video |
| **Download Icon** | Save `<=720p` `.mp4` + `.srt` / `.ass` / `.vtt` in the background while watching |
| **CC Toggle / Fullscreen / PiP** | Switch English / off *(or original when generated)*, fullscreen, or Picture-in-Picture |

---

## Privacy, Gemini API & Colab Limits

> [!NOTE]
> **Zero developer servers:** Your Google AI Studio API key and Google OAuth2 tokens stay encrypted strictly on your device using Android Keystore-backed `EncryptedSharedPreferences` (`AES256-SIV` / `AES256-GCM`). Requests go directly from your phone to Google APIs or your own Colab runtime.

- **Google AI Studio Free Tier vs Google Colab Privacy:** Requests sent through a free-tier Google AI Studio API key are governed by Google's Gemini API terms *(and may be used by Google to improve its products)*, whereas **Colab Whisper Only** processes audio inside your own private Colab session.
- **Colab T4 GPU Quotas:** Colab sessions follow Google Colab's free T4 session duration and daily GPU quotas. Keeping **Prefer Colab for Videos > 10 min** enabled lets short clips run quickly on Gemini while offloading long videos to Colab Whisper.
- **Private / Login-Gated Links:** Import a Netscape `cookies.txt` file in **Settings** when downloading or translating private or age-restricted links.

---

## License & Attributions

- Repository: **[github.com/22-db-22/SUBCOLAB](https://github.com/22-db-22/SUBCOLAB)**
- Distributed under **[GPL-3.0](LICENSE)**. See **[NOTICE](NOTICE)** for full third-party credits and open-source licenses.
- Based on & inspired by [OpenScribe](https://github.com/faisal-saddique/openscribe) (MIT) by Faisal Saddique.
