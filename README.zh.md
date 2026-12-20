<div align="center">

# YtClip

**下载、剪辑并保存视频和音频 —— 快速、干净、完全属于你。**
基于 yt-dlp · FFmpeg · aria2c 的高级 Android 下载器

[English](README.md) · [العربية](README.ar.md) · **中文** · [हिन्दी](README.hi.md) · [Español](README.es.md) · [Français](README.fr.md) · [বাংলা](README.bn.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [اردو](README.ur.md)

</div>

> **法律声明。** YtClip 是一款通用工具。请仅下载你拥有或已获得授权下载的内容，并遵守你所使用网站的服务条款以及你所在国家/地区的法律。
> 参见[法律声明](#legal-zh)。

---

### 为什么选择 YtClip
YtClip 将 **yt-dlp** 的强大功能与现代 iOS/Material 风格界面相结合：
带精确大小的完整格式列表、精确剪辑器、实时速度表、队列管理和内置浏览器 —— 全部集成在一个 APK 中，无广告，也无需账号。

### 功能亮点
| | |
|---|---|
| **浏览与下载** | 内置浏览器（YouTube、Facebook、Instagram、TikTok、X），带一键 **下载** 按钮、广告和跟踪器拦截，并可从剪贴板、“分享”和“打开方式”捕获链接。添加你自己的网站，使用**无痕模式**浏览（无 Cookie、无历史记录、无保存的搜索），并**抓取页面上的所有视频链接**。 |
| **智能画质列表** | 从 144p 到 **4K** 的所有真实画质，另有 **M4A / MP3 128K / MP3 320K**，每项都附有诚实的体积估算（即实际将要下载的文件大小）。完整列表在几秒内显示。 |
| **精确剪辑** | 两种模式：带 ±1 秒 / ±10 秒微调和预设值的区间**滑块**，或直接**输入**时:分:秒。剪辑体积会实时更新，面板会显示 *"Clip 0:45 of 3:10:40 · about 34 MB"*。 |
| **预设与分网站记忆** | 将你喜欢的画质、字幕和附加选项保存为**预设**，一键即可应用。YtClip 还会记住你在每个网站上次使用的选项，并预先选中。 |
| **封面与缩略图** | 缩略图始终作为封面嵌入文件（不会产生零散的图片文件）。标题、章节和元数据也会一并嵌入。队列中的下载和已保存的文件都会显示缩略图。 |
| **字幕与翻译** | 可选：原语言、英语、阿拉伯语、法语、西班牙语或任意语言代码 —— 包括 YouTube 自动翻译的字幕。可嵌入视频或保存为 `.srt`。也可以只下载字幕。 |
| **涡轮下载** | aria2c 每个文件最多 16 个连接、并行队列（同时 1–3 个）、速度限制、安全的自动回退，以及在连接中断时**自动重试**。 |
| **实时速度表** | “下载”标签页中显示总速度、峰值和平均值及实时图表；每个文件的速度和剩余时间；通知中显示速度。 |
| **不会丢失的队列** | 对每个下载执行暂停 / 继续 / 取消，*全部暂停*、*全部取消*，带常驻通知的后台下载，从部分文件继续。队列保存在设备上，即使 Android 关闭应用也会恢复。长按某个下载可**设为下一个运行**；**重试**或**清除**失败的下载；查看剩余大小和预计用时。 |
| **立即开始** | 正在等待定时窗口、Wi‑Fi 或不限流量网络的下载，可一键立即开始。 |
| **播放列表与批量** | 从播放列表中选择视频，一次粘贴多个链接，向 YtClip 分享多个链接，或从文本文件导入链接。另有可选的一键模式（不显示面板）。 |
| **SponsorBlock** | 可选地剪掉赞助片段、片头和片尾。 |
| **媒体库** | 搜索、筛选（视频 / 音频 / 字幕）、排序、重命名、分享、删除；缩略图、`720P \| 时长` 标签和 **CC** 标记；存储空间汇总。点击文件即可播放，长按可多选，打开**详情**可查看类型、大小、时长、分辨率、比特率和日期。 |
| **内置播放器** | 在应用内播放已下载的文件：播放 / 暂停、进度条、速度（0.5× 至 2×）、全屏和分享。 |
| **命名文件，避免重复下载** | 在下载面板中输入文件名；如果该视频此前已下载过，面板会发出提醒。 |
| **统计与导出** | 下载统计（今天、最近 7 天、视频 / 音频、媒体库大小），以及导出为 CSV 文件的下载历史。 |
| **设置搜索与语言** | 搜索设置，并选择应用语言：跟随系统，或十种最常用语言之一（英语、中文、印地语、西班牙语、阿拉伯语、法语、孟加拉语、葡萄牙语、俄语和乌尔都语）。 |
| **主题** | 4 种背景 + **自动**（跟随系统）× 10 种鲜艳强调色，以及可关闭的轻微动画。 |
| **十种语言与 RTL** | 整个界面已翻译成十种最常用的语言；当手机使用阿拉伯语或乌尔都语时，界面按从右到左排列。 |
| **Google 账号** | 在应用内登录（或导入 `cookies.txt`），以绕过年龄限制和机器人验证。Cookie 仅保存在你的设备上。 |
| **专业细节** | 存储空间不足警告、启动器快捷方式（*粘贴并下载*、*粘贴并下载音频*、*下载*）、下次启动时的崩溃报告、失败下载的完整错误日志、应用内更新日志。 |

### 安装

**从已发布的版本安装（最简单）**

1. 打开仓库的 **Releases** 页面，下载最新的 `app-release.apk` 和 `sha256sums.txt`。
2. 校验下载文件（建议）：`sha256sum -c sha256sums.txt`。
3. 安装 APK：允许“安装未知来源应用”，如果 Play Protect 提示开发者不受信任，请选择*仍然安装*。

YtClip 需要 **Android 10（API 29）或更高版本**，设备架构为 **arm64-v8a**。

**在云端构建（无需 Android Studio）**

1. 在 GitHub 上 Fork 本仓库（或将其推送到你自己的仓库）。
2. 打开 **Actions → CI → Run workflow**。该工作流会运行单元测试和 Android lint，构建精简后的发布版 APK，校验它并写入其 SHA-256 校验和。
3. 启用 *publish* 时，会创建带 `v<版本>` 标签的 GitHub **Release**，其中包含已签名的 APK、校验和和校验报告。关闭 *publish* 时，可从该次运行的 **Artifacts** 中下载 APK（`ytclip-release-apk`）。
4. **CI** 工作流会在每次 push 和 pull request 时运行，并保留调试版 APK（`ytclip-debug-apk`）7 天。

**在自己的电脑上构建**

```bash
git clone <repository-url>
cd YtClip
tools/ci.sh                     # every check CI runs, a debug APK and the shrunk release APK
tools/ci.sh --release           # the same, and a signed release APK in build/dist/
```

要求：JDK 17 和 Android SDK（compile SDK 36 及 build-tools）。Gradle 9.9.3 由 wrapper 提供（Android Gradle Plugin 9.5.3、Kotlin 2.5.0），其下载会通过官方 SHA-256 校验和进行验证。 `tools/ci.sh` 还需要 Rust（带 `aarch64-linux-android` 目标）、cargo-ndk 和 NDK：它会为测试和 APK 构建 Rust 引擎。

*签名。* Android 拒绝安装未签名的安装包，因此发布版 APK 始终会被签名。在没有你自己密钥的情况下，它会使用 `keystore/ytclip-dev.p12` 中的公开开发密钥签名：任何能读取该仓库的人都能构建出一个 Android 会接受为 YtClip 更新的 APK。正式发布时，请创建你自己的密钥（`keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip`），妥善保密，并在 `tools/ci.sh --release` 之前设置以下环境变量，或将相应的仓库密钥添加到 **CI** 工作流：

| 环境变量 | GitHub 密钥 | 含义 |
|---|---|---|
| `YTCLIP_KEYSTORE_FILE` | `YTCLIP_KEYSTORE_BASE64`（keystore 的 base64） | keystore 文件 |
| `YTCLIP_KEYSTORE_PASSWORD` | `YTCLIP_KEYSTORE_PASSWORD` | keystore 密码 |
| `YTCLIP_KEY_ALIAS` | `YTCLIP_KEY_ALIAS` | 密钥别名 |
| `YTCLIP_KEY_PASSWORD` | `YTCLIP_KEY_PASSWORD` | 密钥密码 |

使用你自己密钥签名的 APK 无法更新使用开发密钥签名的 APK：更换前请先卸载一次 YtClip。

*模拟器 / x86_64。* 该 APK 仅包含 `arm64-v8a` 原生库。若要在 x86_64 模拟器上使用，请同时构建两种 ABI：

```bash
YTCLIP_ABIS=arm64-v8a,x86_64 tools/ci.sh
```

### 工作流

| 工作流 | 触发时机 | 作用 |
|---|---|---|
| **CI**（`.github/workflows/ci.yml`）, job `verify` | 向 `main` 的 push 和 pull request，或手动触发 | 单元测试、Android lint、调试版 APK、压缩后的正式版 APK、APK 校验；只读权限 |
| **CI**（`.github/workflows/ci.yml`）, job `release` | 手动触发 | 测试、lint、已签名或未签名的发布版 APK、校验、校验和、可选的 GitHub 发布 `v<versionName>` |

所有第三方 Action 都固定到具体提交，并由 Dependabot 每周更新，Gradle 依赖也是如此。 两个作业都运行 `tools/ci.sh`，它还会构建 Rust 引擎，并将其结果与 Kotlin 参考实现进行比较。

### 使用应用
1. **浏览** → 打开一个视频（或在主页粘贴链接）→ 点击 **下载**。
2. 从列表中选择画质，可选择**剪辑**，添加**字幕**，然后点击**下载**。
   点击 **预设** 下方的标签可应用已保存的选项组合，或点击**保存预设**保存当前选项。
3. 在**下载**中查看进度（速度表、每个文件的操作按钮）。完成的文件会出现在**已下载**和你的图库中（`Movies/YtClip`、`Music/YtClip`）。

### 设置
默认画质 · 元数据、章节和封面 · 文件名模板 · 按章节拆分 · 安全文件名 · 字幕和缩略图格式 · 自动字幕 · 方形封面 · SponsorBlock 类别 · 下载文件夹 · 涡轮下载 · 并发下载 · 每个下载的连接数 · 速度限制 · 下载前询问 · 仅 Wi‑Fi · 自动重试 · 精确剪辑 · 记住各网站选项 · Google 账号 · yt-dlp 附加选项 · 代理 · **引擎版本与更新** · 并行分片 · 提示下载已复制的链接 · 自动更新引擎 · 下载完成时通知 · 强制 IPv4 · 跳过证书校验（需确认）· 在流量受限网络时暂停 · 用户代理 · 自定义 HTTP 标头 · 下载定时窗口 · YouTube 播放客户端 · 数据同步 ID · YouTube 提取器附加参数 · yt-dlp 更新通道 · 不保留部分文件 · 完整读取播放列表 · 下载日志 · 清理临时文件 · 历史记录 · 设置备份 · 更新内容。
主题、强调色和动画可通过“浏览”标签页中的调色板按钮或在设置中选择；设置可搜索，应用语言（跟随系统或十种语言之一）在设置中选择。

### 故障排除
- **下载已停止，通知提示 Android 已将其暂停。** Android 15 将后台工作限制为六小时。YtClip 会搁置队列并通知你，在你重新打开应用后继续。
- **某个下载显示“等待中…”。** 它正在等待定时窗口、Wi‑Fi 或不限流量网络。点击它并选择**立即下载**即可照常开始。
- **应用被关闭，队列似乎是空的。** 打开**下载**标签页：引擎启动后会恢复已保存的队列。
- **第一次下载耗时较长。** 引擎会在后台启动并预热；画质列表本身大约一秒即可从 YouTube 播放器读取完毕。设置 → *下载引擎* 会显示 yt-dlp 版本并可更新。
- **缺少某个画质。** 列表大约一秒即可从 YouTube 播放器获取；当该响应只列出少量格式时，yt-dlp 读取到的完整列表会在准备好后立即替换它。
- **下载失败。** YtClip 会分三步重试（完整 → 安全直连 → 单文件兼容模式），会干净地重新开始，并将字幕不可用或受限视为非致命问题。如果 FFmpeg 剪辑失败，会对兼容文件尝试设备的流复制剪辑器；它可能从下一个关键帧开始，精度较低。如果仍然失败，请点击**下载**中的该项查看完整日志（可复制 / 分享）。
- **Google 拒绝在应用内登录。** 请改用浏览器中的 *导入 cookies.txt*。
- **涡轮模式在某个网站上不起作用。** YtClip 会自动在不使用它的情况下重试；你也可以在设置中将其关闭。
- **请保持引擎更新**（设置 → 下载引擎）。较新的 yt-dlp 版本还修复了一个与 aria2c 相关的安全问题。

### 工作原理
界面（`MainActivity` 及其功能文件）与 `DL` 通信；`DL` 是一个贯穿整个进程的引擎，负责队列、元数据缓存、重试、Cookie 和 MediaStore 保存。`DL` 运行 **youtubedl-android**（yt-dlp + Python + QuickJS）以及 **FFmpeg** 和 **aria2c**，并在有下载时保持前台服务运行。由于引擎在整个进程生命周期内存在，旋转手机或更改主题绝不会中断下载。画质列表直接通过 YouTube 播放器 API 读取，使用与 yt-dlp 默认相同的播放器客户端；面板和下载共用的一次 yt-dlp 读取则提供精确的流。 设置标签页、下载标签页和内置播放器由 Rust 核心描述为元素树，并由 `Renderer.kt` 绘制；每次点击都会返回核心。

```
app/src/main/java/com/khaledmmg/ytclip/
  MainActivity.kt      生命周期、导航、剪贴板、崩溃报告
  BrowseTab.kt         浏览器、搜索建议、主题和账号对话框
  DownloadSheet.kt     画质列表、剪辑工具、字幕、预设、播放列表
  DownloadsPane.kt     下载标签页从设备读取的内容：媒体库的文件、它们的图片和详情
  Renderer.kt          绘制 Rust 核心所描述的界面和播放器
  PlayerView.kt        内置播放器的画面（MediaPlayer + SurfaceView）
  Core.kt, Res.kt      连接 Rust 核心的桥；它所命名的资源（由 tools/gen_res.py 写入）
  Done.kt, Sites.kt    已下载视频记忆、自定义网站
  Ui.kt                小型界面辅助函数
  Downloader.kt        DL 对象：队列控制、前台服务、Cookie、引擎启动与更新
  QueueStore.kt        队列保存与恢复、残留清理
  EngineOptions.kt     所有请求共用的 yt-dlp 选项
  InfoJobs.kt          元数据与播放列表读取
  TaskRunner.kt        单个下载：重试、进度、速度、剪辑
  MediaStoreSave.kt    将完成的文件写入 Movies/ 或 Music/
  Notifier.kt          进度与“已保存”通知
  KeepAliveService.kt  前台服务
  ResumeJob.kt         进程被终止或手机重启后恢复引擎
  Background.kt        电池优化豁免
  Presets.kt, Util.kt, ExtraArgs.kt, Qualities.kt, FastMeta.kt, SpeedGraphView.kt
app/src/test/          纯辅助函数的单元测试（通过 ./gradlew testDebugUnitTest 运行）
app/src/engine/        引擎：通过 JNI 调用 Rust，并以 Kotlin 参考实现作为回退
tools/verify_apk.py    由 tools/ci.sh 运行的 APK 检查
tools/ci.sh           CI 运行的唯一命令：各项检查、Rust 引擎、调试版或发布版 APK
tools/gen_strings.py   从 tools/strings/*.tsv 写入 values/strings.xml 和 values-<语言>/strings.xml（十种语言）
tools/gen_res.py       根据 Rust 核心使用的 id 和字符串写入 Res.kt 和 res/values/ids.xml
tools/install_test.sh  在模拟器或设备上安装 APK，并检查其界面能否打开
rust/ytclip-engine/    参考实现的 Rust 移植及其 JNI 桥接；core/screen/ 描述各界面
```

### 隐私
无分析、无广告、无服务器。网络请求仅发往：

- 你浏览和下载的网站；
- YouTube 的公开建议和 oEmbed 接口（搜索建议、即时预览）、移动端观看页面（视频时长）以及 YouTube 播放器接口（快速格式列表）；
- SponsorBlock，仅在启用 SponsorBlock 时；
- GitHub，用于检查并下载下载引擎的更新。

Cookie 仅保存在你的设备上，并且只发送给其所属的网站。该应用已关闭系统备份，因此你的 Google Cookie 绝不会复制到云端或其他设备，设置备份文件中也绝不包含它们。崩溃报告会写入应用的私有存储，除非你主动分享，否则不会离开设备。

<a name="legal-zh"></a>
### 法律声明
请仅下载你拥有或已获得授权下载的内容。请遵守你所使用网站的服务条款以及你所在国家/地区的法律。

YtClip 与 YouTube 或任何其他可下载内容的网站均无关联，也未获得其认可或赞助。从某个网站下载内容可能违反其服务条款，除非该内容在那里被提供为可下载、属于公有领域，或你已获得权利人的许可。开发者不托管、不索引、不分发任何内容，也不提供对任何内容的访问。你需独自对如何使用本应用负责。

### 致谢与许可
[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [FFmpeg](https://ffmpeg.org) · [aria2](https://aria2.github.io) · [QuickJS](https://bellard.org/quickjs/) · [Material Components](https://github.com/material-components/material-components-android) · [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview)

YtClip 是依据 [GNU 通用公共许可证 v3.0](LICENSE) 发布的自由软件。所含组件的许可列于 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 更新日志（近期）
- **13.5** —— 维护：构建工具已更新（Gradle 9.9.4、Gradle 设置动作 6.5.0），测试用的 JSON 库（org.json 20261213）也已更新；应用本身没有变化。
- **13.4** —— 下载标签页（队列、媒体库和速度表）与设置标签页和内置播放器一样由 Rust 核心描述，并由 `Renderer.kt` 绘制；每次点击都会返回核心。
- **13.3** —— 内置播放器与设置标签页一样由 Rust 核心描述，并由同一个渲染器绘制在其他界面之上（播放和暂停、位置、速度、控制、全屏、分享）；离开应用时文件会暂停，返回后继续，按返回键会先关闭播放器。下载面板会立即显示画质：列表来自 YouTube 播放器 API，读到后即显示真实大小，只有在该接口没有回应时才询问 yt-dlp。
- **13.2** —— 设置标签页和带三个标签的栏由 Rust 核心描述为元素树，并由 `Renderer.kt` 绘制；每次点击都会返回核心；安装测试会在模拟器上走遍各个界面。
- **13.1** —— 所有不是界面的规则都位于 Rust 核心中：队列及其文件、预设、历史记录、日志、已完成文件列表、自定义站点、设置备份和统计；设置 → 关于中会显示核心自检在启动时发现的结果。
- **13** —— 逻辑开始迁移到 Rust：新的核心每次回答一个 JSON 命令，并使用 Android 自带的 JSON 读写器进行读写。
- **12.1** —— 修复正式版启动时崩溃的问题（代码压缩器删除了下载器解包文件所需的代码）；设置中现在会显示 Rust 引擎自检的结果。
- **12.0** —— 维护版本：内置的 Rust 引擎已基于更新的 jni 0.22 库重新构建；界面没有任何变化。
- **11.1** —— 所有画质在几秒内显示（快速列表现在使用与 yt-dlp 默认相同的 YouTube 播放器客户端，并且取消了第二次较慢的读取）；队列和媒体库中的缩略图；新的应用图标；界面已翻译成十种最常用的语言（英语、中文、印地语、西班牙语、阿拉伯语、法语、孟加拉语、葡萄牙语、俄语和乌尔都语）。
- **11.0** —— 内置播放器（速度、全屏、分享）；媒体库筛选、多选和文件详情；队列工具（设为下一个运行、重试 / 清除失败项、剩余大小和预计用时）；自定义文件名、重复提醒和一键音频；自定义网站、无痕浏览和页面链接抓取；分享或导入多个链接；设置搜索、应用语言、统计和 CSV 历史导出；新的“粘贴并下载音频”快捷方式；更新的工具链（Gradle 9.9.3、Android Gradle Plugin 9.5.3、Kotlin 2.4.21、appcompat 1.8.0）并修复了发布签名。
- **10.0** —— 下载队列保存在设备上，并在 Android 关闭应用后恢复；已处理 Android 15 的六小时后台限制（下载会暂停，并在你重新打开 YtClip 后继续）；点击等待中的下载可立即开始；文件在完成前对图库隐藏，并会清理残留的临时文件；你的 Google Cookie 绝不会包含在系统备份中；新增设置（定时窗口、代理、自定义标头、按章节拆分、下载日志与历史、设置备份）；预设和分网站记忆；阿拉伯语界面及从右到左布局；“跳过证书校验”会要求确认，并在启用期间关闭已下载的 YouTube 求解器；列表只重绘发生变化的部分；发布版本使用 R8 精简并可签名；代码拆分为更小的文件，带单元测试和 CI。
- **9.1** —— 修复延迟的剪辑时间字段并添加片段时长标记；新增干净的三阶段下载回退和非致命字幕；根据文件的实际增长测量速度（包括涡轮和片段），在有大小信息时估算剩余时间，并为兼容媒体添加设备流复制剪辑回退。
- **9.0** —— 鲜艳调色板 + 自动主题、新应用图标、分组设置、固定下载栏、实时速度表、搜索建议和最近搜索、重命名、存储空间不足警告、自动重试、启动器快捷方式、更快的读取（更轻量的详情、链接预取、更快的默认值）。
- **8.0** —— yt-dlp 持久化缓存（解决长达数分钟的读取）、考虑剪辑的精确大小、嵌入封面、改进的图标。
- **7.x** —— aria2c 涡轮、播放列表、批量链接、SponsorBlock、崩溃报告器、SnapTube 风格的画质列表。
