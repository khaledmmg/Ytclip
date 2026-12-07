<div align="center">

# YtClip

**Download, trim and keep videos & audio — fast, clean, and fully yours.**
A premium Android downloader built on yt-dlp · FFmpeg · aria2c

[English](#english) · [العربية](#arabic)

</div>

> **Legal notice.** YtClip is a general-purpose tool. Download only content you own or have permission to
> download, and respect the terms of service of the sites you use and the law in your country.
> See [Legal](#legal).

---

<a name="english"></a>
## English

### Why YtClip
YtClip pairs the power of **yt-dlp** with an interface designed like a modern iOS/Material app:
a full format list with accurate sizes, a precise trimmer, live speed meter, queue management and a built-in browser —
all in one APK, no ads, no accounts required.

### Highlights
| | |
|---|---|
| **Browse & download** | Built-in browser (YouTube, Facebook, Instagram, TikTok, X) with a one-tap **Download** button, ad/tracker blocking, and link detection from clipboard, Share and "Open with". Add your own sites, browse **incognito** (no cookies, no history, no saved searches) and **grab every video link** on a page. |
| **Smart quality list** | Every real quality from 144p to **4K**, plus **M4A / MP3 128K / MP3 320K**, each with an honest size estimate (the size of the file that will actually be downloaded). |
| **Precise trimming** | Two modes: a range **slider** with ±1 s / ±10 s nudges and presets, or **type** hours:minutes:seconds. Sizes update live for the clip, and the sheet shows *"Clip 0:45 of 3:10:40 · about 34 MB"*. |
| **Presets & per-site memory** | Save your favourite quality, subtitles and extras as a **preset** and apply it with one tap. YtClip also remembers the last options you used on each site and pre-selects them. |
| **Cover art inside the file** | The thumbnail is always embedded as cover art (no stray image files). Title, chapters and metadata are embedded too. |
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
| **Settings search & language** | Search the settings, and choose the app language (system, English, Arabic). |
| **Themes** | 4 backgrounds + **Auto** (follows the system) × 10 vivid accents, subtle animations (can be turned off). |
| **Arabic & RTL** | The whole interface is translated into Arabic and laid out right-to-left when your phone uses Arabic. |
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
2. Open **Actions → Build APK → Run workflow**. The workflow runs the unit tests and Android lint, builds the shrunk
   release APK, verifies it and writes its SHA-256 checksum.
3. With *publish* left on, a GitHub **Release** tagged `v<version>` is created with the signed APK, the checksum and
   the verification report. With *publish* off, download the APK from the workflow run's **Artifacts**
   (`ytclip-release-apk`).
4. The **Verify Android build** workflow runs on every push and pull request and keeps a debug APK
   (`ytclip-debug-apk`) for 7 days.

**Build on your computer**

```bash
git clone <repository-url>
cd YtClip
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # shrunk with R8 and signed
./gradlew testDebugUnitTest lintDebug
python3 tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk --gradle-file app/build.gradle.kts
```

Requirements: JDK 17 and the Android SDK (compile SDK 36 with build-tools). Gradle 9.9.3 comes from the wrapper (Android Gradle Plugin 9.5.3, Kotlin 2.5.0), and its download is checked against the official SHA-256 checksum.

*Signing.* Android refuses to install an unsigned package, so the release APK is always signed. Without a key of
your own it is signed with the public development key in `keystore/ytclip-dev.p12`: anyone who can read the
repository can build an APK that Android would accept as an update to YtClip. For a real release, create your own
key (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`),
keep it private, and set these environment variables before `assembleRelease` or add the matching repository secrets
to the **Build APK** workflow:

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
./gradlew assembleDebug -Pytclip.abis=arm64-v8a,x86_64
python3 tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk --gradle-file app/build.gradle.kts --allow-abi x86_64
```

### Workflows

| Workflow | When | What it does |
|---|---|---|
| **Verify Android build** (`.github/workflows/verify.yml`) | push and pull request on `main`, or manual | unit tests, Android lint, debug APK, APK verification; read-only permissions |
| **Build APK** (`.github/workflows/build.yml`) | manual | tests, lint, signed/unsigned release APK, verification, checksum, optional GitHub release `v<versionName>` |

All third-party actions are pinned to a commit and updated weekly by Dependabot, together with the Gradle dependencies.

### Using the app
1. **Browse** → open a video (or paste a link on Home) → tap **Download**.
2. Pick a quality in the list, optionally **trim**, add **subtitles**, then **Download**.
   Tap a chip under **Presets** to apply a saved set of options, or **Save preset** to keep the current ones.
3. Follow progress in **Downloads** (speed meter, per-file controls). Finished files appear under **Downloaded** and in your gallery (`Movies/YtClip`, `Music/YtClip`).

### Settings
Default quality · metadata, chapters & cover art · file name pattern · split by chapters · safe file names · subtitle and thumbnail formats · automatic subtitles · square cover art · SponsorBlock categories · download folder · fast reading · turbo downloads · simultaneous downloads · connections per download · speed limit · ask before downloading · Wi-Fi only · auto-retry · precise trimming · remember options per site · Google account · extra yt-dlp options · proxy · **engine version and update** · parallel fragments · offer to download copied links · automatic engine updates · notify when a download finishes · force IPv4 · skip certificate checks (with confirmation) · pause on metered networks · user agent · custom HTTP headers · download schedule window · YouTube player client · Data Sync ID · extra YouTube extractor args · yt-dlp update channel · no partial files · read playlists in full · download log · clear temporary files · history · settings backup · what's new.
The theme, accent and animations are chosen with the palette button in Browse or in Settings; the settings can be searched, and the app language (system, English, Arabic) is chosen in Settings.

### Troubleshooting
- **Downloads stopped and the notification says Android paused them.** Android 15 limits background work to six hours. YtClip parks the queue, notifies you, and continues when you reopen the app.
- **A download says "Waiting…".** It is waiting for the schedule window, Wi-Fi or an unmetered network. Tap it and choose **Download now** to start anyway.
- **The app was closed and the queue looks empty.** Open the **Downloads** tab: the saved queue is restored when the engine has started.
- **Qualities take a while the first time.** YouTube's player must be processed once; YtClip keeps a persistent cache and warms it up in the background. Later reads take seconds. Settings → *Download engine* shows the yt-dlp version and updates it.
- **Only 360p is listed.** Wait for *"Loading all qualities…"* to finish; the quick read only knows a few formats.
- **A download failed.** YtClip retries in three steps (rich → direct-safe → single-file compatibility mode), restarts cleanly, and treats an unavailable/rate-limited subtitle as non-fatal. If FFmpeg's clip cut fails, a device stream-copy cutter is tried for compatible files; it may start at the next keyframe and be less precise. If it still fails, tap the item in **Downloads** to see the full log (copy / share it).
- **Google refuses sign-in inside the app.** Use *Import cookies.txt* from your browser instead.
- **Turbo not working on a site.** YtClip retries automatically without it; you can also switch it off in Settings.
- **Keep the engine updated** (Settings → Download engine). Recent yt-dlp releases also fix a security issue related to aria2c.

### How it works
The UI (`MainActivity` and its feature files) talks to `DL`, a process-wide engine that owns the queue, the metadata
cache, retries, cookies and saving into MediaStore. `DL` runs **youtubedl-android** (yt-dlp + Python + QuickJS) with
**FFmpeg** and **aria2c**, and keeps a foreground service alive while downloads run. Because the engine lives for the
whole process, rotating the phone or changing the theme never interrupts a download. A full details file is reused
when it is ready; otherwise the download starts from the URL rather than relying on the quick, potentially incomplete
format list.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      lifecycle, navigation, clipboard, crash report
  BrowseTab.kt         browser, search suggestions, theme and account dialogs
  DownloadSheet.kt     quality list, trim tools, subtitles, presets, playlists
  DownloadsPane.kt     queue and library lists (RecyclerView + DiffUtil), file actions, speed meter
  SettingsPane.kt      settings screen and its dialogs
  PlayerActivity.kt    in-app player (MediaPlayer + SurfaceView)
  Done.kt, Sites.kt, Stats.kt   downloaded-video memory, custom sites, statistics and CSV export
  Ui.kt                small UI helpers
  Downloader.kt        object DL: queue control, foreground service, cookies, engine start and update
  QueueStore.kt        saving and restoring the queue, cleaning up leftovers
  EngineOptions.kt     yt-dlp options shared by every request
  InfoJobs.kt          metadata reads and playlists
  TaskRunner.kt        one download: retries, progress, speed, trimming
  MediaStoreSave.kt    writing the finished file into Movies/ or Music/
  Notifier.kt          progress and "saved" notifications
  KeepAliveService.kt  foreground service
  Presets.kt, History.kt, Backup.kt, Util.kt, ExtraArgs.kt, ProgressParse.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          unit tests for the pure helpers (run with ./gradlew testDebugUnitTest)
tools/verify_apk.py    APK checks used by both workflows
tools/gen_strings.py   writes values/strings.xml and values-ar/strings.xml from tools/strings/*.tsv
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
- **11.0** — built-in player (speed, fullscreen, share); library filters, multi-select and file details; queue tools (run next, retry / clear failed, remaining size and ETA); custom file name, duplicate warning and one-tap audio; custom sites, incognito browsing and page link grabber; share or import several links; settings search, app language, statistics and CSV history export; new "Paste & download audio" shortcut; updated toolchain (Gradle 9.9.3, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, appcompat 1.8.0) and fixed release signing.
- **10.0** — the download queue is saved on the device and restored after Android closes the app; Android 15's six-hour background limit is handled (downloads pause and continue when you reopen YtClip); tap a waiting download to start it now; files stay hidden from the gallery until they are complete and leftover temporary files are cleaned up; your Google cookies are never included in system backups; new settings (schedule window, proxy, custom headers, split by chapters, download log and history, settings backup); presets and per-site memory; Arabic interface with right-to-left layout; "skip certificate checks" asks for confirmation and switches off the downloaded YouTube solver while it is on; lists redraw only what changed; release builds are shrunk with R8 and can be signed; the code is split into smaller files, with unit tests and CI.
- **9.1** — fixes delayed trim-time fields and adds a clip-length badge; adds clean three-stage download fallback and non-fatal subtitles; measures speed from real file growth (including turbo and clips), estimates ETA when size information is available, and adds a device stream-copy clip fallback for compatible media.
- **9.0** — vivid palettes + Auto theme, new app icon, grouped settings, pinned Download bar, live speed meter, search suggestions & recent searches, rename, low-storage warning, auto-retry, launcher shortcuts, faster reads (lighter details, link prefetch, faster defaults).
- **8.0** — persistent yt-dlp cache (fixes minutes-long reads), accurate trim-aware sizes, embedded cover art, refined icons.
- **7.x** — aria2c turbo, playlists, batch links, SponsorBlock, crash reporter, SnapTube-style quality list.

---

<a name="arabic"></a>
<div dir="rtl">

## العربية

### لماذا YtClip
يجمع YtClip قوة **yt-dlp** مع واجهة أنيقة بأسلوب تطبيقات iOS الحديثة: قائمة جودات كاملة بأحجام دقيقة، وقصّ مضبوط، وعدّاد سرعة حيّ، وإدارة قائمة التحميل، ومتصفح مدمج — في ملف APK واحد، بلا إعلانات ولا حساب إجباري.

> **تنبيه قانوني.** YtClip أداة عامة. حمّل فقط المحتوى الذي تملكه أو لديك إذن بتحميله، والتزم بشروط خدمة المواقع التي تستخدمها وبالقانون في بلدك. راجع [التنبيه القانوني](#legal-ar).

### أبرز المزايا
- **تصفّح وتحميل:** متصفح مدمج (يوتيوب وفيسبوك وإنستغرام وتيك توك وإكس) مع زر **Download** بلمسة واحدة، وحجب الإعلانات والمتتبّعات، والتقاط الروابط من الحافظة والمشاركة و«فتح بواسطة». وأضف مواقعك الخاصة، وتصفّح في **الوضع الخفي** (بلا ملفات تعريف ارتباط ولا سجل ولا عمليات بحث محفوظة)، و**التقط كل روابط الفيديو** في الصفحة.
- **قائمة جودات ذكية:** كل الجودات الحقيقية من 144p إلى **4K** مع **M4A وMP3 128K وMP3 320K**، وبجانب كل منها حجم تقديري صادق للملف الذي سيُحمَّل فعلاً.
- **قصّ دقيق:** وضعان: **شريط منزلق** مع أزرار ±1 و±10 ثوانٍ وإعدادات جاهزة، أو **كتابة** الساعات والدقائق والثواني. تتحدث الأحجام فوراً، ويعرض الملخص: «Clip 0:45 of 3:10:40 · about 34 MB».
- **إعدادات مسبقة وذاكرة لكل موقع:** احفظ الجودة والترجمة والإضافات المفضلة لديك في **إعداد مسبق** وطبّقه بضغطة واحدة، كما يتذكر YtClip آخر خيارات استخدمتها في كل موقع ويختارها مسبقًا.
- **غلاف داخل الملف:** تُضمَّن الصورة المصغرة دائماً غلافاً داخل الملف (دون ملفات صور منفصلة)، مع العنوان والفصول والبيانات الوصفية.
- **الترجمة:** اختيارية: الأصلية أو الإنجليزية أو العربية أو الفرنسية أو الإسبانية أو أي رمز لغة، وتشمل الترجمة التلقائية من يوتيوب. تُضمَّن في الفيديو أو تُحفظ بصيغة `.srt`، أو تحمّل الترجمة وحدها.
- **تحميل توربو:** aria2c بما يصل إلى 16 اتصالاً للملف، وقائمة متوازية (1–3 معاً)، وحد للسرعة، وعودة تلقائية آمنة، و**إعادة محاولة تلقائية** عند انقطاع الاتصال.
- **عدّاد السرعة الحي:** السرعة الكلية وأعلى سرعة والمتوسط مع رسم بياني حيّ في تبويب Downloads، وسرعة كل ملف ووقته المتبقي، والسرعة في الإشعار.
- **قائمة تحمّل لا تضيع:** إيقاف واستئناف وإلغاء لكل ملف، وإيقاف الكل وإلغاء الكل، والتحميل في الخلفية بإشعار دائم، والاستئناف من الأجزاء الجزئية. تُحفظ القائمة على الجهاز وتعود إذا أغلق Android التطبيق. اضغط مطولاً على تنزيل **لتشغيله التالي**، و**أعد محاولة** التنزيلات الفاشلة أو **امسحها**، وشاهد ما تبقى والوقت المتوقع.
- **ابدأ الآن:** التنزيل الذي ينتظر نافذة الجدول الزمني أو Wi-Fi أو شبكة غير محدودة البيانات يمكن بدؤه فوراً بضغطة واحدة.
- **قوائم التشغيل والدفعات:** اختر فيديوهات من قائمة تشغيل، أو الصق عدة روابط معاً، أو شارك عدة روابط مع YtClip، أو استورد روابط من ملف نصي. ووضع اختياري بلمسة واحدة دون نافذة.
- **SponsorBlock:** قصّ مقاطع الرعاة والمقدمات والخواتيم اختيارياً.
- **المكتبة:** بحث وتصفية (فيديو / صوت / ترجمة) وفرز وإعادة تسمية ومشاركة وحذف، مع صور مصغرة وعلامات `720P | المدة` وشارة **CC** وإجماليات المساحة. اضغط على الملف لتشغيله، واضغط مطولاً لتحديد عدة ملفات، وافتح **التفاصيل** للنوع والحجم والمدة والدقة ومعدل البت والتاريخ.
- **مشغّل مدمج:** يشغّل الملف المحمَّل داخل التطبيق: تشغيل وإيقاف مؤقت، شريط تقدم، سرعة (0.5× إلى 2×)، ملء الشاشة، ومشاركة.
- **سمِّ الملف ولا تحمّل مرتين:** اكتب اسم الملف في نافذة التنزيل، وتنبّهك النافذة إذا كان الفيديو محمَّلاً من قبل.
- **إحصاءات وتصدير:** إحصاءات التنزيلات (اليوم، آخر 7 أيام، فيديو / صوت، حجم المكتبة) وتصدير سجل التنزيلات بصيغة CSV.
- **بحث في الإعدادات واللغة:** ابحث في الإعدادات، واختر لغة التطبيق (النظام، الإنجليزية، العربية).
- **السمات:** 4 خلفيات + **تلقائي** (يتبع النظام) × 10 ألوان نابضة، وحركات خفيفة يمكن إيقافها.
- **العربية وRTL:** الواجهة كلها مترجمة إلى العربية وتُعرض من اليمين إلى اليسار عندما تكون لغة الهاتف عربية.
- **حساب جوجل:** سجّل الدخول داخل التطبيق (أو استورد `cookies.txt`) لتخطي قيود العمر وفحوص الروبوت. تُحفظ ملفات تعريف الارتباط على جهازك فقط.
- **لمسات احترافية:** تحذير المساحة المنخفضة، واختصارات الشاشة الرئيسية (*Paste & download* و*Paste & download audio* و*Downloads*)، وتقرير الانهيار عند الفتح التالي، وسجل كامل لأخطاء التحميل، وسجل تغييرات داخل التطبيق.

### التثبيت

**من إصدار جاهز (الأسهل)**

1. افتح صفحة **Releases** في المستودع ونزّل أحدث ملف `app-release.apk` مع `sha256sums.txt`.
2. تحقق من الملف (يُنصح به): `sha256sum -c sha256sums.txt`.
3. ثبّت الملف: فعّل «مصادر غير معروفة»، واختر «التثبيت على أي حال» إذا حذّر Play Protect من المطوّر.

يحتاج YtClip إلى **Android 10 (API 29) أو أحدث** على جهاز **arm64-v8a**.

**البناء في السحابة (دون Android Studio)**

1. انسخ هذا المستودع (Fork) على GitHub أو ارفعه إلى مستودعك.
2. افتح **Actions ← Build APK ← Run workflow**. يشغّل سير العمل اختبارات الوحدة وAndroid lint، ويبني ملف الإصدار بعد تصغيره، ويتحقق منه ويكتب بصمة SHA-256.
3. إذا بقي خيار *publish* مفعّلًا، يُنشأ **Release** بوسم `v<الإصدار>` يضم الملف الموقَّع والبصمة وتقرير التحقق. وإذا أوقفته، نزّل الملف من **Artifacts** في صفحة التشغيل (`ytclip-release-apk`).
4. أما سير العمل **Verify Android build** فيعمل عند كل دفع وطلب دمج، ويحتفظ بملف تصحيح (`ytclip-debug-apk`) لمدة 7 أيام.

**البناء على جهازك**

```bash
git clone <repository-url>
cd YtClip
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # مصغَّر بـ R8 وموقَّع
./gradlew testDebugUnitTest lintDebug
python3 tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk --gradle-file app/build.gradle.kts
```

المتطلبات: JDK 17 وAndroid SDK (compile SDK 36 مع build-tools). يأتي Gradle 9.9.3 من الـ wrapper (مع Android Gradle Plugin 9.5.3 وKotlin 2.5.0)، ويُتحقق من تنزيله ببصمة SHA-256 الرسمية.

*التوقيع.* يرفض Android تثبيت أي حزمة غير موقَّعة، لذلك يُوقَّع ملف الإصدار دائمًا. وبدون مفتاحك الخاص يُوقَّع بمفتاح التطوير العام في `keystore/ytclip-dev.p12`: أي شخص يستطيع قراءة المستودع يستطيع بناء ملف يقبله Android كتحديث لـ YtClip. للإصدار الحقيقي أنشئ مفتاحك الخاص (`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`)، واحتفظ به سرًّا، واضبط متغيرات البيئة التالية قبل `assembleRelease` أو أضف الأسرار المقابلة إلى سير العمل **Build APK**:

| متغير البيئة | سر GitHub | المعنى |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64` (ال keystore بترميز base64) | ملف keystore |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | كلمة مرور keystore |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | اسم المفتاح |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | كلمة مرور المفتاح |

الملف الموقَّع بمفتاحك الخاص لا يمكنه تحديث ملف موقَّع بمفتاح التطوير: أزل YtClip مرة واحدة قبل التبديل.

*المحاكي / x86_64.* يحتوي الملف على مكتبات `arm64-v8a` فقط. للبناء على محاكي x86_64 أضف المعماريتين:

```bash
./gradlew assembleDebug -Pytclip.abis=arm64-v8a,x86_64
python3 tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk --gradle-file app/build.gradle.kts --allow-abi x86_64
```

### طريقة الاستخدام
1. **Browse** ← افتح فيديو (أو الصق رابطاً في الصفحة الرئيسية) ← اضغط **Download**.
2. اختر الجودة من القائمة، ثم **القص** اختيارياً، وأضف **الترجمة** إن شئت، ثم **Download**.
   اضغط على أحد الشرائح تحت **Presets** لتطبيق إعداد مسبق، أو **Save preset** لحفظ الخيارات الحالية.
3. تابع التقدم في **Downloads** (عدّاد السرعة وأزرار كل ملف). تظهر الملفات المكتملة في **Downloaded** وفي معرض الصور (`Movies/YtClip` و`Music/YtClip`).

### الإعدادات
الجودة الافتراضية · البيانات الوصفية والفصول والغلاف · نمط اسم الملف · التقسيم حسب الفصول · أسماء ملفات آمنة · صيغة الترجمة والصورة المصغرة · حفظ الترجمات التلقائية · غلاف مربع · فئات SponsorBlock · مجلد التنزيل · القراءة السريعة · التحميل التوربو · التنزيلات المتزامنة · الاتصالات لكل تنزيل · حد السرعة · السؤال قبل التحميل · واي فاي فقط · إعادة المحاولة التلقائية · القص الدقيق افتراضياً · تذكّر الخيارات لكل موقع · حساب جوجل · خيارات yt-dlp الإضافية · وكيل (Proxy) · **إصدار المحرك وتحديثه** · الأجزاء المتوازية · اقتراح تنزيل الروابط المنسوخة · تحديث المحرك تلقائيًا · إشعار عند اكتمال التنزيل · فرض IPv4 · تخطي التحقق من الشهادات (مع تأكيد) · الإيقاف المؤقت على الشبكات محدودة البيانات · وكيل المستخدم · ترويسات HTTP مخصصة · نافذة الجدول الزمني للتنزيل · عميل مشغّل يوتيوب · معرّف Data Sync · وسائط مستخرج يوتيوب الإضافية · قناة تحديث yt-dlp · بدون ملفات جزئية · قراءة قوائم التشغيل بالكامل · سجل التنزيلات · تنظيف الملفات المؤقتة · السجل · نسخ احتياطي للإعدادات · ما الجديد.
أما السمة واللون والحركات فتُختار من زر لوحة الألوان في تبويب التصفح أو من الإعدادات؛ ويمكن البحث في الإعدادات واختيار لغة التطبيق (النظام، الإنجليزية، العربية) منها.

### حل المشاكل
- **توقفت التنزيلات ويقول الإشعار إن Android أوقفها:** يفرض Android 15 حداً للعمل في الخلفية مدته ست ساعات. يحفظ YtClip القائمة ويشعرك، ثم يكمل عند إعادة فتح التطبيق.
- **تنزيل يقول «في الانتظار…»:** هو ينتظر نافذة الجدول الزمني أو Wi-Fi أو شبكة غير محدودة البيانات. اضغط عليه واختر **Download now** للبدء على أي حال.
- **أُغلق التطبيق والقائمة فارغة:** افتح تبويب **Downloads**؛ تُستعاد القائمة المحفوظة بعد بدء المحرك.
- **الجودات تتأخر في أول مرة:** يحتاج مشغّل يوتيوب إلى معالجة واحدة؛ يحتفظ YtClip بذاكرة مؤقتة دائمة ويسخّنها في الخلفية، فتصير القراءات التالية في ثوانٍ. وفي الإعدادات صف *Download engine* يعرض إصدار yt-dlp ويحدّثه.
- **تظهر 360p فقط:** انتظر انتهاء «Loading all qualities…»؛ فالقراءة السريعة لا تعرف إلا تنسيقات قليلة.
- **فشل التحميل:** يعيد YtClip المحاولة على ثلاث مراحل (غنية ثم آمنة من الرابط ثم وضع توافق بملف واحد) مع تنظيف الملفات الجزئية، ويعدّ تعذر الترجمة غير قاتل. إذا فشل قص FFmpeg، تُجرّب أداة قص من النظام للملفات المتوافقة؛ وقد يبدأ القص من أقرب إطار رئيسي ويكون أقل دقة. وإن استمر الفشل فاضغط على الملف في **Downloads** لترى السجل كاملاً (انسخه أو شاركه).
- **ترفض جوجل تسجيل الدخول داخل التطبيق:** استخدم *Import cookies.txt* من متصفحك.
- **لا يعمل التوربو مع موقع ما:** يعيد YtClip المحاولة تلقائياً بدونه، ويمكنك إيقافه من الإعدادات.
- **أبقِ المحرك محدَّثاً** (الإعدادات ← Download engine)؛ فالإصدارات الحديثة من yt-dlp تعالج أيضاً ثغرة أمنية متعلقة بـ aria2c.

### كيف يعمل
تتواصل الواجهة (`MainActivity` وملفات مزاياها) مع `DL`، وهو محرك يعيش مع العملية ويتولى القائمة والذاكرة المؤقتة وإعادة المحاولة وملفات تعريف الارتباط والحفظ في MediaStore. يشغّل `DL` مكتبة **youtubedl-android** (yt-dlp وPython وQuickJS) مع **FFmpeg** و**aria2c**، ويُبقي خدمة أمامية نشطة أثناء التنزيل. ولأن المحرك يعيش مع العملية، لا يضيع التحميل عند تدوير الهاتف أو تغيير السمة. يُعاد استخدام ملف التفاصيل الكامل إن كان جاهزاً؛ وإلا يبدأ التنزيل من الرابط لتجنب الاعتماد على قائمة الجودة السريعة غير المكتملة.

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      دورة الحياة والتنقل والحافظة وتقرير الانهيار
  BrowseTab.kt         المتصفح واقتراحات البحث ونوافذ السمة والحساب
  DownloadSheet.kt     قائمة الجودات وأدوات القص والترجمة والإعدادات المسبقة وقوائم التشغيل
  DownloadsPane.kt     قائمتا التحميل والمكتبة (RecyclerView + DiffUtil) وإجراءات الملفات وعدّاد السرعة
  SettingsPane.kt      شاشة الإعدادات ونوافذها
  PlayerActivity.kt    المشغّل المدمج (MediaPlayer + SurfaceView)
  Done.kt, Sites.kt, Stats.kt   ذاكرة الفيديوهات المحمَّلة، المواقع المخصصة، الإحصاءات وتصدير CSV
  Ui.kt                أدوات مساعدة صغيرة للواجهة
  Downloader.kt        الكائن DL: التحكم بالقائمة والخدمة الأمامية والكوكيز وتشغيل المحرك وتحديثه
  QueueStore.kt        حفظ القائمة واستعادتها وتنظيف البقايا
  EngineOptions.kt     خيارات yt-dlp المشتركة بين كل الطلبات
  InfoJobs.kt          قراءة التفاصيل وقوائم التشغيل
  TaskRunner.kt        تنزيل واحد: إعادة المحاولة والتقدم والسرعة والقص
  MediaStoreSave.kt    كتابة الملف النهائي في Movies/ أو Music/
  Notifier.kt          إشعارات التقدم والحفظ
  KeepAliveService.kt  الخدمة الأمامية
  Presets.kt, History.kt, Backup.kt, Util.kt, ExtraArgs.kt, ProgressParse.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          اختبارات وحدة للأدوات المساعدة (تُشغَّل بـ ./gradlew testDebugUnitTest)
tools/verify_apk.py    فحوص ملف APK المستخدمة في سيرَي العمل
tools/gen_strings.py   يكتب values/strings.xml وvalues-ar/strings.xml من tools/strings/*.tsv
```

### الخصوصية
لا تحليلات ولا إعلانات ولا خادم. تذهب الاتصالات فقط إلى:

- المواقع التي تتصفحها وتحمل منها؛
- واجهتَي الاقتراحات وoEmbed العامتين من يوتيوب (اقتراحات البحث والمعاينة الفورية)، وصفحة المشاهدة على الهاتف (مدة الفيديو)، وواجهة المشغّل من يوتيوب (قائمة الجودات السريعة)؛
- SponsorBlock، عند تفعيله فقط؛
- GitHub، لفحص تحديثات محرك التنزيل وتنزيلها.

تُحفظ ملفات تعريف الارتباط على جهازك فقط، وتُرسل فقط إلى المواقع التي تخصّها. النسخ الاحتياطي للنظام متوقف لهذا التطبيق، فلا تُنسخ ملفات تعريف الارتباط الخاصة بحسابك في Google إلى السحابة أو إلى جهاز آخر، ولا يحتوي ملف النسخ الاحتياطي للإعدادات عليها. ويُكتب تقرير الانهيار في التخزين الخاص بالتطبيق ولا يغادر الجهاز إلا إذا شاركته.

<a name="legal-ar"></a>
### تنبيه قانوني
حمّل فقط المحتوى الذي تملكه أو لديك إذن بتحميله، والتزم بشروط خدمة المواقع التي تستخدمها وبالقانون في بلدك.

YtClip غير تابع ليوتيوب أو لأي موقع آخر يمكن التحميل منه، ولا يحظى بتأييده أو رعايته. وقد يخالف التحميل من موقع ما شروط خدمته إلا إذا كان المحتوى متاحاً للتنزيل هناك، أو في الملكية العامة، أو كان لديك إذن من صاحب الحقوق. لا يستضيف المطوّرون أي محتوى ولا يفهرسونه ولا يوزّعونه، ولا يوفّرون الوصول إلى أي محتوى. أنت وحدك المسؤول عن طريقة استخدامك للتطبيق.

### الشكر والترخيص
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

YtClip برمجية حرة بموجب [رخصة جنو العمومية الإصدار 3.0](LICENSE). وترد تراخيص المكوّنات المضمَّنة في [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### سجل التغييرات (الأحدث)
- **11.0** — مشغّل مدمج (سرعة، ملء الشاشة، مشاركة)؛ تصفية المكتبة وتحديد عدة ملفات وتفاصيل الملف؛ أدوات قائمة الانتظار (تشغيل التالي، إعادة محاولة الفاشلة أو مسحها، الحجم المتبقي والوقت المتوقع)؛ اسم ملف مخصص وتحذير التكرار وصوت بلمسة واحدة؛ مواقع مخصصة وتصفح خفي والتقاط روابط الصفحة؛ مشاركة أو استيراد عدة روابط؛ بحث في الإعدادات ولغة التطبيق وإحصاءات وتصدير السجل بصيغة CSV؛ اختصار جديد «Paste & download audio»؛ تحديث أدوات البناء (Gradle 9.9.3 وAndroid Gradle Plugin 9.5.3 وKotlin 2.4.21 وappcompat 1.8.0) وإصلاح توقيع الإصدار.
- **10.0** — تُحفظ قائمة التنزيلات على الجهاز وتُستعاد بعد أن يغلق Android التطبيق؛ تمت معالجة حد العمل في الخلفية (ست ساعات) في Android 15 (تتوقف التنزيلات مؤقتًا وتستمر عند إعادة فتح YtClip)؛ اضغط على تنزيل في الانتظار لبدءه فورًا؛ تبقى الملفات مخفية عن المعرض حتى تكتمل ويُنظَّف ما تبقى من ملفات مؤقتة؛ لا تُضمَّن ملفات تعريف الارتباط الخاصة بحسابك في Google في النسخ الاحتياطي للنظام؛ إعدادات جديدة (نافذة الجدول الزمني، وكيل، ترويسات مخصصة، تقسيم حسب الفصول، سجل التنزيلات والسجل، نسخ احتياطي للإعدادات)؛ إعدادات مسبقة وذاكرة لكل موقع؛ واجهة عربية من اليمين إلى اليسار؛ خيار «تخطي التحقق من الشهادات» يطلب تأكيدًا ويوقف حلّال YouTube المحمَّل أثناء تفعيله؛ القوائم تعيد رسم ما تغيّر فقط؛ ملفات الإصدار تُصغَّر بـ R8 ويمكن توقيعها؛ تقسيم الشيفرة إلى ملفات أصغر مع اختبارات وحدة وتكامل مستمر.
- **9.1** — إصلاح حقول وقت القص المتأخرة وإضافة شارة طول المقطع؛ إضافة مراحل احتياطية نظيفة للتحميل وترجمة غير قاتلة؛ قياس السرعة من النمو الفعلي للملف (بما في ذلك التوربو والمقاطع)، وتقدير الوقت المتبقي عند توفر معلومات الحجم، وإضافة قص من النظام للملفات المتوافقة.
- **9.0** — لوحات ألوان نابضة + سمة تلقائية، أيقونة جديدة، إعدادات مجمّعة، شريط Download مثبّت، عدّاد سرعة حيّ، اقتراحات بحث وبحثات أخيرة، إعادة تسمية، تحذير المساحة المنخفضة، إعادة محاولة تلقائية، اختصارات الشاشة الرئيسية، قراءات أسرع.
- **8.0** — ذاكرة مؤقتة دائمة لـ yt-dlp (تعالج القراءات التي تستغرق دقائق)، أحجام دقيقة تراعي القص، غلاف مضمَّن، أيقونات محسّنة.
- **7.x** — توربو aria2c، قوائم التشغيل، روابط متعددة، SponsorBlock، تقرير الانهيار، قائمة جودات بأسلوب SnapTube.

</div>
