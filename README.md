<div align="center">

# YtClip

**Download, trim and keep videos & audio — fast, clean, and fully yours.**
A premium Android downloader built on yt-dlp · FFmpeg · aria2c

**English** · [العربية](README.ar.md) · [中文](README.zh.md) · [हिन्दी](README.hi.md) · [Español](README.es.md) · [Français](README.fr.md) · [বাংলা](README.bn.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [اردو](README.ur.md)

</div>

> **Legal notice.** YtClip is a general-purpose tool. Download only content you own or have permission to
> download, and respect the terms of service of the sites you use and the law in your country.
> See [Legal](#legal).

---

### Why YtClip
YtClip pairs the power of **yt-dlp** with an interface designed like a modern iOS/Material app:
a full format list with accurate sizes, a precise trimmer, live speed meter, queue management and a built-in browser —
all in one APK, no ads, no accounts required.

### Highlights
| | |
|---|---|
| **Browse & download** | Built-in browser (YouTube, Facebook, Instagram, TikTok, X) with a one-tap **Download** button, ad/tracker blocking, and link detection from clipboard, Share and "Open with". Add your own sites, browse **incognito** (no cookies, no history, no saved searches) and **grab every video link** on a page. |
| **Smart quality list** | Every real quality from 144p to **4K**, plus **M4A / MP3 128K / MP3 320K**, each with its real size, shown only when the source gives one (never a guess; `?` until then). The whole list appears within a few seconds. |
| **Precise trimming** | Two modes: a range **slider** with ±1 s / ±10 s nudges and presets, or **type** hours:minutes:seconds. Sizes update live for the clip, and the sheet shows *"Clip 0:45 of 3:10:40 · about 34 MB"*. |
| **Presets & per-site memory** | Save your favourite quality, subtitles and extras as a **preset** and apply it with one tap. YtClip also remembers the last options you used on each site and pre-selects them. |
| **Cover art & thumbnails** | The thumbnail is always embedded as cover art (no stray image files). Title, chapters and metadata are embedded too. Thumbnails are shown for downloads in the queue and for saved files. |
| **Subtitles & translation** | Optional: Original, English, Arabic, French, Spanish or any language code — including YouTube's auto-translated captions. Embed in the video or save `.srt`. Or download subtitles only. |
| **Turbo downloads** | aria2c with up to 16 connections per file, parallel queue (1–3 at once), speed limit, automatic safe fallback and **auto-retry** when the connection drops. |
| **Live speed meter** | Total speed, peak and average with a live graph on the Downloads tab, per-file speed & ETA, and speed in the notification. |
| **Queue that survives** | Pause / resume / cancel each download, *Pause all*, *Cancel all*, background downloading with a foreground notification, resume from partial files. The queue is saved on the device and comes back if Android closes the app. Long-press a download to **run it next**; **retry** or **clear** failed downloads; see what is left and how long it will take. |
| **Start now** | A download waiting for the schedule window, Wi-Fi or an unmetered network can be started right away with one tap. |
| **Playlists & batch** | Pick videos from a playlist, paste several links at once, share several links to YtClip, or import links from a text file. Optional one-tap mode (no sheet). |
| **SponsorBlock** | Optionally cut sponsor / intro / outro segments. |
| **Library** | Search, filter (video / audio / subtitles), sort, rename, share, delete; thumbnails, `720P \| duration` labels and **CC** badges; storage totals. Tap a file to play it, long-press to select several files, and open **details** for type, size, length, resolution, bitrate and date. |
| **Built-in player** | Plays a downloaded file inside the app: play / pause, seek bar, speed (0.5× to 2×), fullscreen and share. |
| **Name it, and never download twice** | Type the file name in the download sheet; the sheet warns you when the video was already downloaded. |
| **Statistics & export** | Download statistics (today, last 7 days, video / audio, library size) and the download history as a CSV file. |
| **Settings search & language** | Search the settings, and choose the app language: system, or one of the ten most spoken languages (English, Chinese, Hindi, Spanish, Arabic, French, Bengali, Portuguese, Russian, Urdu). |
| **Themes** | 4 backgrounds + **Auto** (follows the system) × 10 vivid accents, subtle animations (can be turned off). |
| **Ten languages & RTL** | The whole interface is translated into the ten most spoken languages and laid out right-to-left when your phone uses Arabic or Urdu. |
| **Google account** | Sign in inside the app (or import `cookies.txt`) for age-restricted videos and bot checks. The cookies are stored only on your device. |
| **Pro touches** | Low-storage warning, launcher shortcuts (*Paste & download*, *Paste & download audio*, *Downloads*), crash report on next launch, full error log for failed downloads, in-app changelog. |

### Install

**From a release (easiest)**

1. Open the repository's **Releases** page and download the latest `app-release.apk` together with `sha256sums.txt`.
2. Check the download (recommended): `sha256sum -c sha256sums.txt`.
3. Install the APK: allow "unknown sources", and choose *Install anyway* if Play Protect warns about the developer.

YtClip needs **Android 10 (API 29) or newer** on an **arm64-v8a** device.

**Build in the cloud (no Android Studio)**

1. Fork this repository on GitHub (or push it to your own repository).
2. Open **Actions → CI → Run workflow**. The workflow runs the unit tests and Android lint, builds the shrunk
   release APK, verifies it and writes its SHA-256 checksum.
3. With *publish* left on, a GitHub **Release** tagged `v<version>` is created with the signed APK, the checksum and
   the verification report. With *publish* off, download the APK from the workflow run's **Artifacts**
   (`ytclip-release-apk`).
4. The **CI** workflow runs on every push and pull request and keeps a debug APK
   (`ytclip-debug-apk`) for 7 days.

**Build on your computer**

```bash
git clone <repository-url>
cd YtClip
tools/ci.sh                     # every check CI runs, a debug APK and the shrunk release APK
tools/ci.sh --release           # the same, and a signed release APK in build/dist/
```

Requirements: JDK 17 and the Android SDK (compile SDK 36 with build-tools). Gradle 9.9.3 comes from the wrapper (Android Gradle Plugin 9.5.3, Kotlin 2.5.0), and its download is checked against the official SHA-256 checksum. `tools/ci.sh` also needs Rust (with the `aarch64-linux-android` target), cargo-ndk and an NDK: it builds the Rust engine for the tests and for the APK.

*Signing.* Android refuses to install an unsigned package, so the release APK is always signed. Without a key of
your own it is signed with the public development key in `keystore/ytclip-dev.p12`: anyone who can read the
repository can build an APK that Android would accept as an update to YtClip. For a real release, create your own
key (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`),
keep it private, and set these environment variables before `tools/ci.sh --release` or add the matching repository secrets
to the **CI** workflow:

| Environment variable | GitHub secret | Meaning |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64` (base64 of the keystore) | keystore file |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | keystore password |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | key alias |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | key password |

An APK signed with your own key cannot update one signed with the development key: uninstall YtClip once before
switching.

*Emulator / x86_64.* The APK contains `arm64-v8a` native libraries only. For an x86_64 emulator build both ABIs:

```bash
YTCLIP_ABIS=arm64-v8a,x86_64 tools/ci.sh
```

### Workflows

| Workflow | When | What it does |
|---|---|---|
| **CI** (`.github/workflows/ci.yml`), job `verify` | push and pull request on `main`, or manual | unit tests, Android lint, debug APK, shrunk release APK, APK verification; read-only permissions |
| **CI** (`.github/workflows/ci.yml`), job `release` | manual | tests, lint, signed/unsigned release APK, verification, checksum, optional GitHub release `v<versionName>` |

All third-party actions are pinned to a commit and updated weekly by Dependabot, together with the Gradle dependencies. Both jobs run `tools/ci.sh`, which also builds the Rust engine and compares its answers with the Kotlin reference.

### Using the app
1. **Browse** → open a video (or paste a link on Home) → tap **Download**.
2. Pick a quality in the list, optionally **trim**, add **subtitles**, then **Download**.
   Tap a chip under **Presets** to apply a saved set of options, or **Save preset** to keep the current ones.
3. Follow progress in **Downloads** (speed meter, per-file controls). Finished files appear under **Downloaded** and in your gallery (`Movies/YtClip`, `Music/YtClip`).

### Settings
Default quality · metadata, chapters & cover art · file name pattern · split by chapters · safe file names · subtitle and thumbnail formats · automatic subtitles · square cover art · SponsorBlock categories · download folder · turbo downloads · simultaneous downloads · connections per download · speed limit · ask before downloading · Wi-Fi only · auto-retry · precise trimming · remember options per site · Google account · extra yt-dlp options · proxy · **engine version and update** · parallel fragments · offer to download copied links · automatic engine updates · notify when a download finishes · force IPv4 · skip certificate checks (with confirmation) · pause on metered networks · user agent · custom HTTP headers · download schedule window · YouTube player client · Data Sync ID · extra YouTube extractor args · yt-dlp update channel · no partial files · read playlists in full · download log · clear temporary files · history · settings backup · what's new.
The theme, accent and animations are chosen with the palette button in Browse or in Settings; the settings can be searched, and the app language (system or one of ten languages) is chosen in Settings.

### Troubleshooting
- **Downloads stopped and the notification says Android paused them.** Android 15 limits background work to six hours. YtClip parks the queue, notifies you, and continues when you reopen the app.
- **A download says "Waiting…".** It is waiting for the schedule window, Wi-Fi or an unmetered network. Tap it and choose **Download now** to start anyway.
- **The app was closed and the queue looks empty.** Open the **Downloads** tab: the saved queue is restored when the engine has started.
- **The first download takes longer.** The engine starts and warms up in the background; the quality list itself is read from YouTube's player in about a second. Settings → *Download engine* shows the yt-dlp version and updates it.
- **A quality is missing.** The list comes from YouTube's player in about a second; when that answer lists only a few formats, the complete list from the yt-dlp read replaces it as soon as it is ready.
- **A download failed.** YtClip retries in three steps (rich → direct-safe → single-file compatibility mode), restarts cleanly, and treats an unavailable/rate-limited subtitle as non-fatal. If FFmpeg's clip cut fails, a device stream-copy cutter is tried for compatible files; it may start at the next keyframe and be less precise. If it still fails, tap the item in **Downloads** to see the full log (copy / share it).
- **Google refuses sign-in inside the app.** Use *Import cookies.txt* from your browser instead.
- **Turbo not working on a site.** YtClip retries automatically without it; you can also switch it off in Settings.
- **Keep the engine updated** (Settings → Download engine). Recent yt-dlp releases also fix a security issue related to aria2c.

### How it works
The UI (`MainActivity` and its feature files) talks to `DL`, a process-wide engine that owns the queue, the metadata
cache, retries, cookies and saving into MediaStore. `DL` runs **youtubedl-android** (yt-dlp + Python + QuickJS) with
**FFmpeg** and **aria2c**, and keeps a foreground service alive while downloads run. Because the engine lives for the
whole process, rotating the phone or changing the theme never interrupts a download. The quality list is read straight
from YouTube's player API, with the same player clients yt-dlp uses by default, and a single yt-dlp read, shared by the
sheet and the download, supplies the exact streams. The Settings tab, the Downloads tab and the in-app player are described by the Rust core as a tree of elements and drawn by `Renderer.kt`; every tap goes back to the core.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      lifecycle, navigation, clipboard, crash report
  BrowseTab.kt         browser, search suggestions, theme and account dialogs
  DownloadSheet.kt     quality list, trim tools, subtitles, presets, playlists
  DownloadsPane.kt     what the Downloads tab reads from the device: the files of the library, their pictures and details
  Renderer.kt          draws the screens and the player that the Rust core describes
  PlayerView.kt        the picture of the in-app player (MediaPlayer + SurfaceView)
  Core.kt, Res.kt      the bridge to the Rust core; the resources it names (written by tools/gen_res.py)
  Done.kt, Sites.kt    downloaded-video memory, custom sites
  Ui.kt                small UI helpers
  Downloader.kt        object DL: queue control, foreground service, cookies, engine start and update
  QueueStore.kt        saving and restoring the queue, cleaning up leftovers
  EngineOptions.kt     yt-dlp options shared by every request
  InfoJobs.kt          metadata reads and playlists
  TaskRunner.kt        one download: retries, progress, speed, trimming
  MediaStoreSave.kt    writing the finished file into Movies/ or Music/
  Notifier.kt          progress and "saved" notifications
  KeepAliveService.kt  foreground service
  ResumeJob.kt         brings the engine back after the process was killed or the phone restarted
  Background.kt        battery optimisation exemption
  Presets.kt, Util.kt, ExtraArgs.kt, Qualities.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          unit tests for the pure helpers (run with ./gradlew testDebugUnitTest)
app/src/engine/        the engine: Rust through JNI, with the Kotlin reference as fallback
tools/verify_apk.py    APK checks run by tools/ci.sh
tools/ci.sh           the one command CI runs: checks, Rust engine, debug or release APK
tools/gen_strings.py   writes values/strings.xml and values-<language>/strings.xml (ten languages) from tools/strings/*.tsv
tools/gen_res.py       writes Res.kt and res/values/ids.xml from the ids and strings the Rust core uses
tools/install_test.sh  installs the APK on an emulator or device and checks that its screens open
rust/ytclip-engine/    the Rust port of the reference and its JNI bridge; core/screen/ describes the screens
```

### Privacy
No analytics, no ads, no server. Network calls go only to:

- the sites you browse and download from;
- YouTube's public suggestion and oEmbed endpoints (search suggestions, instant previews), the mobile watch page (video length) and YouTube's player endpoint (the quick format list);
- SponsorBlock, only when SponsorBlock is enabled;
- GitHub, for download-engine update checks and downloads.

Cookies are stored only on your device and are sent only to the sites they belong to. System backups are switched off
for the app, so your Google cookies are never copied to the cloud or to another device, and a settings backup file
never contains them. A crash report is written to the app's
private storage and only leaves the device if you share it.

### Legal
Download only content you own or have permission to download. Respect the terms of service of the sites you use and
the law in your country.

YtClip is not affiliated with, endorsed by or sponsored by YouTube or any other site it can download from. Downloading
from a site may violate its terms of service unless the content is offered for download there, is in the public domain,
or you have the rights holder's permission. The developers do not host, index or distribute any content, and they do
not provide access to any content. You alone are responsible for how you use the app.

### Credits & licence
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

YtClip is free software under the [GNU General Public License v3.0](LICENSE). The licences of the bundled components
are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Changelog (recent)
- **13.5** — maintenance: the build tools are up to date (Gradle 9.9.4, the Gradle setup action 6.5.0) and the JSON library of the tests (org.json 20261213); the app itself is unchanged.
- **13.4** — the Downloads tab (the queue, the library and the speed meter) is described by the Rust core like the Settings tab and the player, and drawn by `Renderer.kt`; every tap goes back to the core.
- **13.3** — the in-app player is described by the Rust core like the Settings tab and drawn by the same renderer over the other screens (play and pause, the place, the speed, the controls, fullscreen, share); leaving the app pauses the file and coming back goes on, and Back closes the player first. The download sheet shows the qualities at once: the list comes from YouTube's player API, with the real sizes as soon as they are read, and yt-dlp is only asked when that has not answered.
- **13.2** — the Settings tab and the bar with the three tabs are described by the Rust core as a tree of elements and drawn by `Renderer.kt`; every tap goes back to the core; the install test walks through the screens on an emulator.
- **13.1** — every rule that is not a screen lives in the Rust core: the queue and its file, presets, history, log, the list of finished files, custom sites, the settings backup and the statistics; Settings → About shows what the self-test of the core found at start-up.
- **13** — the logic starts to move to Rust: the new core answers one JSON command at a time, read and written with Android's own JSON reader and writer.
- **12.1** — fixes the start-up crash of the release build (the shrinker removed code the downloader needs to unpack its files); Settings now shows the result of the Rust engine's self-test.
- **12.0** — maintenance release: the built-in Rust engine was rebuilt on the newer jni 0.22 library; nothing changes on screen.
- **11.1** — every quality appears within a few seconds (the quick list now uses the same YouTube player clients as yt-dlp's defaults, and the second, slower read is gone); thumbnails in the queue and in the library; new app icon; the interface is translated into the ten most spoken languages (English, Chinese, Hindi, Spanish, Arabic, French, Bengali, Portuguese, Russian, Urdu).
- **11.0** — built-in player (speed, fullscreen, share); library filters, multi-select and file details; queue tools (run next, retry / clear failed, remaining size and ETA); custom file name, duplicate warning and one-tap audio; custom sites, incognito browsing and page link grabber; share or import several links; settings search, app language, statistics and CSV history export; new "Paste & download audio" shortcut; updated toolchain (Gradle 9.9.3, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, appcompat 1.8.0) and fixed release signing.
- **10.0** — the download queue is saved on the device and restored after Android closes the app; Android 15's six-hour background limit is handled (downloads pause and continue when you reopen YtClip); tap a waiting download to start it now; files stay hidden from the gallery until they are complete and leftover temporary files are cleaned up; your Google cookies are never included in system backups; new settings (schedule window, proxy, custom headers, split by chapters, download log and history, settings backup); presets and per-site memory; Arabic interface with right-to-left layout; "skip certificate checks" asks for confirmation and switches off the downloaded YouTube solver while it is on; lists redraw only what changed; release builds are shrunk with R8 and can be signed; the code is split into smaller files, with unit tests and CI.
- **9.1** — fixes delayed trim-time fields and adds a clip-length badge; adds clean three-stage download fallback and non-fatal subtitles; measures speed from real file growth (including turbo and clips), estimates ETA when size information is available, and adds a device stream-copy clip fallback for compatible media.
- **9.0** — vivid palettes + Auto theme, new app icon, grouped settings, pinned Download bar, live speed meter, search suggestions & recent searches, rename, low-storage warning, auto-retry, launcher shortcuts, faster reads (lighter details, link prefetch, faster defaults).
- **8.0** — persistent yt-dlp cache (fixes minutes-long reads), accurate trim-aware sizes, embedded cover art, refined icons.
- **7.x** — aria2c turbo, playlists, batch links, SponsorBlock, crash reporter, SnapTube-style quality list.
