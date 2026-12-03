<div align="center">

# SUBCOLAB

**Real-time English subtitles for international, social & offline videos on Android — without browser tabs or Termux**  
Powered by Whisper `large-v3` on your own free Google Colab T4 GPU + built-in `libmpv` player & `yt-dlp`

[![Download APK](https://img.shields.io/badge/Download-SUBCOLAB%20v2.0-E11D48?style=for-the-badge&logo=android&logoColor=white)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(arm64)-2563EB?style=for-the-badge)](https://github.com/22-db-22/SUBCOLAB/releases)
[![Whisper](https://img.shields.io/badge/Whisper-large--v3%20(99%20langs)-E11D48?style=for-the-badge)](#supported-platforms--media)
[![yt-dlp](https://img.shields.io/badge/yt--dlp-1%2C500%2B%20Sites-2563EB?style=for-the-badge)](#supported-platforms--media)
[![License](https://img.shields.io/badge/License-GPL--3.0-2563EB?style=for-the-badge)](LICENSE)

</div>

---

## Why SUBCOLAB?

Apps and regional video sites without built-in subtitle translation—like **Instagram**, **Reddit**, **Local Video Files**, **Dailymotion**, **Bilibili**, **TikTok**, **Vimeo**, **Twitch VODs**, **NicoNico**, and **1,500+ video sites** *(plus **YouTube** and **X** as optional fallbacks when built-in captions are unavailable)*—usually force you into desktop browsers or messy scripts.

**SUBCOLAB v2.0** brings AI subtitle translation **and** direct phone-network Video / Music Track saving into one standalone Android APK: share a link from any app to either translate speech live via **Whisper `large-v3`** on your own **Google Colab T4 GPU**, or swipe to **Save Media** to download **Video (with Audio)** or **Audio-Only Music Tracks** *(best Lossless > Opus > Best, with embedded cover art + ID3/Vorbis tags)* strictly on your phone's network without ever waking Colab.

---

## Supported Platforms & Media

Powered by an embedded [`youtubedl-android`](https://github.com/yausername/youtubedl-android) (`yt-dlp` + `ffmpeg` + `aria2c`) engine, SUBCOLAB prioritizes platforms that lack built-in translation, alongside offline media and optional fallbacks for major sites:

| Priority / Source | Platforms & Media | How SUBCOLAB Helps |
| :--- | :--- | :--- |
| **Social & Community Apps** | **Instagram** (Reels & posts), **Reddit**, **TikTok**, **Facebook Watch** | Share directly via **Share → SUBCOLAB**; automatic phone/Colab relay handles strict app links cleanly |
| **Offline & Local Media** | Device `.mp4`, `.mkv`, `.webm`, `.mov`, and audio files | Pick any local video on your phone to watch with subtitles and export `.srt` / `.ass` / `.vtt` packs |
| **Regional & Long-Form Video** | **Dailymotion**, **Bilibili**, **Vimeo**, **Twitch** VODs, **NicoNico**, **VK Video**, **Kick**, **OK.ru**, **Rumble**, and 1,500+ extractors | Adaptive 15–60s chunking & seek-ahead jump for dramas, streams, documentaries, and foreign clips |
| **Sites With Built-In Translation *(Optional Fallback)*** | **X (Twitter)**, **YouTube** (`watch`, `shorts`, `live`) | Handy fallback when creator captions or built-in auto-translate are disabled, missing, or inaccurate |

> [!TIP]
> **Redirect Link Unwrapping & Instant GPU Warmup:** SUBCOLAB automatically unwraps Google, Instagram, and Facebook redirect URLs (`google.com/goto?url=...`, `l.instagram.com`, etc.), pre-warms your Colab T4 GPU and Whisper weights in the background after sign-in or Share popup open, and reuses warm sessions across videos.

---

## Screenshots
## ScreenShots
<p align="center">
  <img width="200" alt="Home Screen" src="https://github.com/user-attachments/assets/7cc933db-1305-4d4b-aa64-fe8dc1775b59" />
  <img width="200" alt="Share Overlay" src="public/assets/aistudio/Screenshot_20261121_150002_SUBCOLAB_e7447ca1.jpg" />
  <img width="200" alt="Translating" src="https://github.com/user-attachments/assets/7c009d6a-cb01-456e-b652-07f2dca6a9a9" />
  <img width="200" alt="Downloads" src="https://github.com/user-attachments/assets/68601831-757c-4eec-9605-88762454aab5" />
</p>

<p align="center">
  <img width="200" alt="Video Quality" src="https://github.com/user-attachments/assets/36dca93a-b988-4128-95a6-41100be94c7b" />
  <img width="200" alt="Subtitle Options" src="https://github.com/user-attachments/assets/fe428a02-9fc9-4324-b0c7-758bd0aa1320" />
  <img width="200" alt="Settings Theme" src="https://github.com/user-attachments/assets/a08827db-95ba-4408-80a8-a9672776c2dc" />
  <img width="200" alt="Settings Engine" src="https://github.com/user-attachments/assets/ba7b2b76-700e-42e9-9c5d-2e5835c56db2" />
</p>

---

## Core Features (`v2.0`)

- **Native Standalone Android App:** Built with Kotlin + Jetpack Compose + Material 3 (`arm64-v8a`, Android 8.0+)—zero browser tabs or Termux required, installing directly over `v1.0`.
- **2-Tab Swipeable Share Overlay (`Translate` | `Save Media`):** Share from **Instagram, Reddit, Dailymotion, Bilibili, YouTube / YT Music, or your browser → SUBCOLAB** with a visible top tab bar and smooth horizontal swipe:
  - **Tab 1 — Translate:** One-row quick language presets (**Auto**, **Chinese**, **Korean**, **Jap**) + searchable **All ~99** Whisper languages, **`large-v3` / `turbo`** toggle, **Clean Audio**, **Vocal Boost / Cut Music**, and **High-Precision Beam Search** → **Watch Now** or **Download**.
  - **Tab 2 — Save Media (Phone Network Only — Zero Colab):** Pick `480p` / `720p` / `1080p` and tap **Download Video (MP4 + Audio)** or **Download Audio Only (Music Track)** without waking or routing through Google Colab.
- **Built-In `Videos` & `Audio` Music Player Tabs (In-App Playback):**
  - **Videos Tab:** Dedicated view for downloaded videos and translated subtitle packs with inline renaming, resolution switching, audio extraction, and subtitle generation—all played inside SUBCOLAB's `libmpv` player.
  - **Audio Music Player Tab:** Compact, clutter-free song rows for downloaded music tracks **plus any device folders you add in Settings → Audio Library Folders** *(recursively scanned)*.
  - **Playlists & Interactive `Up Next` Queue:** Create, rename, and delete custom playlists; shared playlist links automatically group their downloaded tracks into a matching playlist; reorder the **Up Next** queue or swipe tracks left/right to remove them.
  - **3-Dot Track Menu:** Play Next, Add to Up Next Queue, Add to Playlist, View Synced Lyrics, **Download Video** *(fetches video into the Videos tab or reports if unavailable)*, Copy Link, Switch Audio Quality (`-F`), Rename, and Delete.
- **Persistent Background Music + Notification + Wide Floating Bar:**
  - Keeps playing cleanly across tabs or when switching to your home screen, with **Prev / Play-Pause / Next / Stop** media notification controls.
  - When backgrounded *(with overlay permission enabled)*, displays a **compact full-width horizontal floating music bar** featuring an interactive **SeekBar slider, Shuffle, Prev, Play/Pause, Next, and Stop**.
- **Direct Captions & Synced Audio Lyrics + Music Tagging:**
  - Non-translation **Video** downloads automatically save existing manual captions/subtitles alongside the MP4 *(zero Whisper/Colab)*.
  - Non-translation **Audio** downloads save existing captions as **interactive timed Lyrics** *(tap any lyric line in the in-app music player to seek)*, pick **Lossless (`flac` / `alac` / `wav`) > best `opus` > best available**, embed album artwork + metadata tags into `Music/SUBCOLAB/<folder>/`, and cache `yt-dlp` `-F` formats for quality switching later.
- **Duplicate-Safe Naming & Isolated Player Brightness:**
  - Videos or tracks sharing identical creator titles automatically get clean unique names (`Title__1`, `Title__2`, ...) instead of overwriting previous downloads.
  - Gesture brightness changes inside the video player stay strictly isolated to the player and reset immediately on exit.
- **Two Translation Workflows (`Watch Now` & `Download`) + Multi-Video Queue:**
  - **Watch Now** streams via `127.0.0.1` loopback proxy with adaptive `15s–60s` Whisper chunks; **Download** saves `<=720p` `.mp4` + `.srt`/`.ass`/`.vtt` to `Downloads/SUBCOLAB/`. Extra shared links queue as **Queued No. 1**, **Queued No. 2**, and release WakeLocks/services cleanly when idle.

---

## How It Works

```text
┌─────────────────────────────────────────────────────────────────────────────┐
│  Android Phone (Single Standalone APK — Kotlin + Jetpack Compose)           │
│                                                                             │
│  1. Share / Paste URL (Instagram, Reddit, Local File, Dailymotion, Bilibili)│
│       │                                                                     │
│       ▼                                                                     │
│  2. Embedded yt-dlp + Loopback HTTP Proxy (127.0.0.1) + Sequential Queue    │
│       ├──► Video Stream / Cached Chunks / Local URI ──► Embedded libmpv     │
│       ├──► Direct Video+Subs / Lossless+Opus+Lyrics  ──► Videos / Audio Tab │
│       └──► Adaptive 15–60s Audio-Only Chunks (.aac)     ▲  (live            │
│                 │                                       │   sub-reload)     │
└─────────────────┼───────────────────────────────────────┼───────────────────┘
                  │ HTTPS / WebSocket (IPv4-first + Auto-Recover)
                  ▼                                       │
┌─────────────────────────────────────────────────────────┼───────────────────┐
│  Your Google Colab T4 GPU Session (Zero Developer Servers)                  │
│                                                                             │
│  3. Pre-warmed Whisper large-v3 / turbo ──► Live EN (and optional orig) SRT │
└─────────────────────────────────────────────────────────────────────────────┘
```

---

## Download & Quick Start

1. Download **`SUBCOLAB-v2.0-arm64-v8a.apk`** from **[GitHub Releases](https://github.com/22-db-22/SUBCOLAB/releases)** or **[GitHub Actions](https://github.com/22-db-22/SUBCOLAB/actions)** *(Android 8.0+, 64-bit `arm64-v8a` — installs directly over `v1.0`)* .
2. Tap the `.apk` to install *(allow **Install unknown apps** if prompted)*.
3. Open **SUBCOLAB**, allow **Notifications** *(and optionally **Display over other apps** for the floating background music control bar and Watch Now auto-open over other apps)*.
4. Optional for AI translation: go to **Settings → Sign in with Google** to authorize your own Google Colab session *(not required for **Save Media**, **Videos**, or **Audio** music playback)*. Optional for your own MP3/FLAC/Opus collection: add device folders under **Settings → Audio Library Folders**.
5. Share a video, music link, or playlist *(or pick a local file / paste a URL)*, choose **Translate** or swipe to **Save Media**, and manage your library in the **Videos** and **Audio** tabs.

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

## Privacy & Colab Limits

> [!NOTE]
> **Zero developer servers:** Your Google OAuth2 tokens stay encrypted on your device via Android `EncryptedSharedPreferences` and talk strictly to Google / your own Colab runtime.

- Runs on Google Colab's free T4 GPU tier, so standard Google Colab session duration and daily GPU quotas apply.
- Keep the **T4 GPU warm** between videos for fast starts with `large-v3` already cached in VRAM.
- For private or login-gated videos (e.g., private Instagram links, Vimeo showcases, NicoNico, Bilibili HD, or age-restricted links), import a Netscape `cookies.txt` file in **Settings**.

---

## Future Upgrades & Contributor Roadmap

Planned enhancements where contributions are welcome at **[github.com/22-db-22/SUBCOLAB](https://github.com/22-db-22/SUBCOLAB)**:

- **Android TV / Google TV Support:** Leanback launcher entry, D-pad/remote navigation, and living-room subtitle scaling in `libmpv`.
- **Target Output Languages Beyond English:** Translate captions into Hindi, Spanish, Arabic, Japanese, Korean, and more alongside English.
- **Direct MPEG-DASH (`.mpd`) & Livestream Tailing:** Native `.mpd` rewriting inside `LoopbackMediaProxy` plus continuous sliding-window translation for live broadcasts.
- **On-Device Offline Mode (`whisper.cpp`):** Optional quantized local models (`tiny` / `base` / `small`) for short clips with zero internet or Colab dependency.
- **In-App Stream Sniffer & Speaker Diarization:** Optional WebView extractor for embedded `.m3u8`/`.mpd` streams plus speaker labels (`[Speaker 1]`) for interviews and podcasts.

Contributions, forks, and pull requests are welcome!

---

## License & Attributions

- Repository: **[github.com/22-db-22/SUBCOLAB](https://github.com/22-db-22/SUBCOLAB)**
- Distributed under **[GPL-3.0](LICENSE)**. See **[NOTICE](NOTICE)** for full third-party credits and open-source licenses.
- Based on & inspired by [OpenScribe](https://github.com/faisal-saddique/openscribe) (MIT) by Faisal Saddique.
