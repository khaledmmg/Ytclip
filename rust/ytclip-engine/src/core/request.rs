//! The requests to yt-dlp: the options every request shares, the requests that read a video's
//! details and a playlist, and the request of one attempt of a download.
//!
//! A request is answered as `{"options": [[name, argument], …], "urls": […]}`: an option with an
//! empty argument is a flag. The Kotlin side builds a `YoutubeDLRequest` from it and runs it; what
//! the library adds itself (`--no-cache-dir`, `--js-runtimes`, `--ffmpeg-location`, the aria2c
//! arguments) is not repeated here.

use std::path::Path;

use crate::core::jsonx::{self as jx, Json};
use crate::core::{opt_text, Core};
use crate::port;

/// The player clients tried in turn when a download stays slow on one of them (index 0 = the
/// default route). "ios" was replaced by "tv": YouTube requires a PO token for iOS media URLs, so
/// iOS formats are skipped ("MISSING POT") and the retry fails. The TV client needs no PO token
/// and accepts cookies.
pub(crate) const CLIENTS: [&str; 3] = ["", "tv", "web_safari"];
/// Parallel fragment choices for DASH and HLS downloads (Settings > Parallel fragments).
pub(crate) const FRAGS: [&str; 4] = ["1", "2", "4", "8"];
/// Default SponsorBlock categories removed from downloads (Settings > SponsorBlock categories).
pub(crate) const SB_DEFAULT: &str = "sponsor,selfpromo,interaction,intro,outro";

/// The options of a request, in the order they are given to yt-dlp.
pub(crate) type Options = Vec<(String, String)>;

fn add(o: &mut Options, name: &str, value: impl Into<String>) {
    o.push((name.to_string(), value.into()));
}

/// A setting that is a text, trimmed, when it is not empty.
fn trimmed(prefs: &Json, key: &str) -> Option<String> {
    match prefs.get(key) {
        Some(Json::Str(v)) => {
            let t = port::trim_kt(v);
            if t.is_empty() {
                None
            } else {
                Some(t.to_string())
            }
        }
        _ => None,
    }
}

fn answer(o: Options, urls: &[String]) -> Json {
    jx::obj(vec![
        (
            "options",
            Json::Arr(
                o.into_iter()
                    .map(|(name, value)| Json::Arr(vec![jx::s(name), jx::s(value)]))
                    .collect(),
            ),
        ),
        ("urls", jx::strings(urls)),
    ])
}

/// The last line of an output that is a JSON object.
fn last_json_line(out: &str) -> Option<&str> {
    jx::lines(out)
        .into_iter()
        .rev()
        .find(|line| port::trim_kt(line).starts_with('{'))
}

impl Core {
    /// The options every request shares: the cache, the timeouts, the network settings, the player
    /// client, the cookies file. [client] is the client of a download that switched (empty or none
    /// for the one chosen in Settings); [skip_subs] keeps the details small.
    pub(crate) fn common(&self, o: &mut Options, skip_subs: bool, client: Option<&str>, cookies: Option<&str>) {
        let cache = self.paths.yt_cache();
        let _ = std::fs::create_dir_all(&cache);
        add(o, "--cache-dir", cache);
        add(o, "--socket-timeout", "20");
        add(o, "--retries", "3");
        add(o, "--extractor-retries", "2");
        // YouTube throttles downloads to ~30 KB/s unless the throttling parameter ("n") is solved by JavaScript.
        // The solver is a remote component that yt-dlp does not fetch by default; allow it (cached after the first run).
        // Not while certificate checks are off: that code could then come from anyone on the network.
        if !self.pref_bool("nocert", false) {
            add(o, "--remote-components", "ejs:github");
        }
        self.proxy(o);
        // The player client chosen in Settings (YouTube only); otherwise yt-dlp picks its own current default.
        // skip=translated_subs keeps the details small (hundreds of translated caption entries are not needed here)
        let n = self.pref_int("pclient", 0);
        let chosen = if (1..=4).contains(&n) {
            ["tv", "web_safari", "web", "mweb"].get((n - 1) as usize).copied()
        } else {
            None
        };
        let pc = client.filter(|c| !c.is_empty()).or(chosen);
        let mut ea: Vec<String> = Vec::new();
        if let Some(pc) = pc {
            ea.push(format!("player_client={pc}"));
        }
        if let Some(dsid) = trimmed(&self.prefs, "dsid") {
            ea.push(format!("data_sync_id={dsid}"));
        }
        if skip_subs {
            ea.push("skip=translated_subs".to_string());
        }
        if let Some(yea) = trimmed(&self.prefs, "yea") {
            ea.push(yea);
        }
        if !ea.is_empty() {
            add(o, "--extractor-args", format!("youtube:{}", ea.join(";")));
        }
        self.network_settings(o);
        if let Some(path) = cookies {
            add(o, "--cookies", path);
        }
    }

    /// The proxy chosen in Settings, when there is one.
    fn proxy(&self, o: &mut Options) {
        if let Some(proxy) = trimmed(&self.prefs, "proxy") {
            add(o, "--proxy", proxy);
        }
    }

    /// The network settings chosen in Settings: IPv4, certificate checks, user agent, extra headers.
    fn network_settings(&self, o: &mut Options) {
        if self.pref_bool("ipv4", false) {
            add(o, "--force-ipv4", "");
        }
        if self.pref_bool("nocert", false) {
            add(o, "--no-check-certificates", "");
        }
        if let Some(ua) = trimmed(&self.prefs, "ua") {
            add(o, "--user-agent", ua);
        }
        for line in jx::lines(&self.pref_str("hdr", "")) {
            let header = port::trim_kt(line);
            if header.contains(':') {
                add(o, "--add-header", header);
            }
        }
    }

    /// The options of the quick read of a video's details: one player client that needs no
    /// JavaScript, so no watch page, no client config, no player script and no solver are fetched;
    /// one try instead of long retries; and no cookies, which that client does not take.
    fn quick_common(&self, o: &mut Options) {
        let cache = self.paths.yt_cache();
        let _ = std::fs::create_dir_all(&cache);
        add(o, "--cache-dir", cache);
        add(o, "--socket-timeout", "10");
        add(o, "--retries", "1");
        add(o, "--extractor-retries", "1");
        self.proxy(o);
        add(
            o,
            "--extractor-args",
            "youtube:player_client=visionos;player_skip=webpage,configs,initial_data;skip=translated_subs",
        );
        self.network_settings(o);
    }

    /// The request that reads a video's details (every quality yt-dlp can get). With `quick` one
    /// player client is asked for them and nothing else is fetched: a few seconds instead of a minute.
    pub(crate) fn info_request_cmd(&self, a: &Json) -> Result<Json, String> {
        let link = a.opt_string("link", "");
        let mut o: Options = Vec::new();
        add(&mut o, "--dump-single-json", "");
        add(&mut o, "--no-playlist", "");
        add(&mut o, "--no-warnings", "");
        if a.opt_bool("quick", false) {
            self.quick_common(&mut o);
        } else {
            self.common(&mut o, true, None, opt_text(a, "cookies").as_deref());
        }
        Ok(answer(o, &[link]))
    }

    /// The details yt-dlp printed: the JSON line is kept in the cache folder, its path is answered.
    pub(crate) fn info_parse_cmd(&self, a: &Json) -> Result<Json, String> {
        let out = a.opt_string("out", "");
        let json = last_json_line(&out).ok_or_else(|| self.s("err_no_details"))?;
        let path = jx::join_path(&self.paths.cache_dir, &format!("info-{}.json", self.now));
        std::fs::write(&path, json.as_bytes()).map_err(|e| format!("{path}: {e}"))?;
        Ok(jx::obj(vec![("path", jx::s(path))]))
    }

    /// The request that lists a playlist quickly (titles only, no per-video reading).
    pub(crate) fn playlist_request_cmd(&self, a: &Json) -> Result<Json, String> {
        let link = a.opt_string("link", "");
        let mut o: Options = Vec::new();
        if !self.pref_bool("noflat", false) {
            add(&mut o, "--flat-playlist", "");
        }
        add(&mut o, "--dump-single-json", "");
        add(&mut o, "--no-warnings", "");
        add(&mut o, "--playlist-end", "200");
        self.common(&mut o, false, None, opt_text(a, "cookies").as_deref());
        Ok(answer(o, &[link]))
    }

    /// The playlist yt-dlp printed: its name and its entries (link and title).
    pub(crate) fn playlist_parse_cmd(&self, a: &Json) -> Result<Json, String> {
        let out = a.opt_string("out", "");
        let json = last_json_line(&out).ok_or_else(|| self.s("err_playlist"))?;
        let j = jx::parse_object(json)?;
        let arr = j.opt_arr("entries").ok_or_else(|| self.s("err_not_a_playlist"))?;
        let mut list: Vec<Json> = Vec::new();
        for e in arr.items() {
            if !e.is_obj() {
                continue;
            }
            let id = e.opt_string("id", "");
            let given = e.opt_string("url", "");
            let url = if given.starts_with("http") {
                given
            } else if !id.is_empty() {
                format!("https://www.youtube.com/watch?v={id}")
            } else {
                continue;
            };
            let title = e.opt_string("title", "");
            let title = if title.is_empty() { url.clone() } else { title };
            list.push(jx::obj(vec![("url", jx::s(url)), ("title", jx::s(title))]));
        }
        let title = j.opt_string("title", "");
        let title = if title.is_empty() { self.s("playlist") } else { title };
        Ok(jx::obj(vec![("title", jx::s(title)), ("entries", Json::Arr(list))]))
    }

    /// The request of the attempt a download is on: the first attempt is rich (quick client, turbo
    /// downloader, tags), the second is plain and the third is the simple, safe one.
    pub(crate) fn task_request_cmd(&self, a: &Json) -> Result<Json, String> {
        let at = self.task_at(a.opt_int("id", 0)).ok_or_else(|| "no such download".to_string())?;
        let t = &self.tasks[at];
        let run = t.run.as_ref().ok_or_else(|| "the download is not set up".to_string())?;
        let o = &t.o;
        let rich = run.attempt == 0;
        let simple = run.attempt >= 2;
        let file = if simple {
            None
        } else {
            t.info
                .as_deref()
                .filter(|p| rich && run.info_ok && Path::new(p).exists())
        };
        // one file per chapter; not used with trimming, video-less downloads, or the compatibility retry
        let split = !simple && !o.trim && !o.skip_video && self.pref_bool("split", false);

        let mut opts: Options = Vec::new();
        if let Some(path) = file {
            add(&mut opts, "--load-info-json", path);
        }
        add(&mut opts, "--no-playlist", "");
        add(&mut opts, "-N", run.conn.to_string());
        if !run.rate.is_empty() {
            add(&mut opts, "--limit-rate", run.rate.clone());
        }
        self.common(&mut opts, false, CLIENTS.get(t.client_idx).copied(), opt_text(a, "cookies").as_deref());
        if rich && run.turbo && !o.trim && !o.skip_video && !run.fid_hls {
            add(&mut opts, "--downloader", "libaria2c.so"); // up to 16 connections per file
            add(&mut opts, "--downloader-args", "aria2c:--file-allocation=none"); // no fake full-size files: real bytes only
        }
        let tag = if o.audio || o.skip_video { "" } else { " (%(height)sP)" };
        // a name typed by the user is used as it is; otherwise the pattern chosen in Settings
        let out_name = if o.name.is_empty() {
            let template = port::name_template(i64::from(self.pref_int("fname", 0))).unwrap_or_default();
            format!("{template}{tag}.%(ext)s")
        } else {
            format!("{}.%(ext)s", o.name)
        };
        add(&mut opts, "-o", format!("{}/{out_name}", t.dir));
        if self.pref_bool("restrict", false) {
            add(&mut opts, "--restrict-filenames", "");
        }
        if self.pref_bool("nopart", false) {
            add(&mut opts, "--no-part", "");
        }
        if !simple {
            let frag = self.pref_int("frag", 2).clamp(0, 3) as usize;
            add(&mut opts, "--concurrent-fragments", FRAGS[frag]);
        }
        if split {
            add(&mut opts, "--split-chapters", "");
        }
        if o.skip_video {
            add(&mut opts, "--skip-download", "");
        } else if o.audio {
            let format = if simple {
                "ba[ext=m4a]/ba/b".to_string()
            } else if !o.fid.is_empty() {
                format!("{}/ba/b", o.fid)
            } else if o.afmt == "m4a" {
                "ba[ext=m4a]/ba/b".to_string()
            } else {
                "ba/b".to_string()
            };
            add(&mut opts, "-f", format);
            if !simple {
                add(&mut opts, "-x", "");
                add(&mut opts, "--audio-format", o.afmt.clone());
                // an exact stream is kept as it is (same codec: only the container is set); otherwise the bitrate asked for
                if !o.abr.is_empty() && o.fid.is_empty() {
                    add(&mut opts, "--audio-quality", o.abr.clone()); // e.g. 128K / 320K
                }
            }
        } else if simple {
            add(&mut opts, "-f", format!("b[ext=mp4][height<={}]/b[height<={}]/b", o.h, o.h));
        } else if !o.fid.is_empty() {
            // the exact stream the user chose; the fallbacks keep the download alive when it is gone
            let format = if o.fid_audio {
                format!("{}/bv*+ba/b", o.fid)
            } else {
                format!("{0}+ba[ext=m4a]/{0}+ba/{0}/bv*+ba/b", o.fid)
            };
            add(&mut opts, "-f", format);
            if !o.fid_audio {
                add(&mut opts, "--merge-output-format", "mp4");
            }
        } else {
            add(&mut opts, "-f", "bv*+ba[ext=m4a]/bv*+ba/b");
            add(&mut opts, "-S", format!("res:{},vcodec:{},acodec:aac", o.h, run.codec)); // res = smallest side (portrait-safe)
            add(&mut opts, "--merge-output-format", "mp4");
        }
        if o.trim && !o.skip_video && !simple {
            let end = if o.b_end > 0 { o.b_end.to_string() } else { "inf".to_string() };
            add(&mut opts, "--download-sections", format!("*{}-{end}", o.a));
            if o.accurate {
                add(&mut opts, "--force-keyframes-at-cuts", "");
            }
        }
        if let Some(lang) = &o.sub_lang {
            if !simple {
                let sub_ext = if self.pref_int("subfmt", 0) == 1 { "vtt" } else { "srt" };
                add(&mut opts, "--write-subs", "");
                if self.pref_bool("autosub", true) {
                    add(&mut opts, "--write-auto-subs", "");
                }
                add(&mut opts, "--sub-langs", lang.clone());
                add(&mut opts, "--sub-format", format!("{sub_ext}/best"));
                add(&mut opts, "--convert-subs", sub_ext);
                if o.embed_subs && !o.skip_video && !o.audio {
                    add(&mut opts, "--embed-subs", "");
                }
            }
        }
        if !simple && self.ffmpeg_ok && o.thumb && !o.skip_video {
            // cover art goes inside the file; no separate image
            add(&mut opts, "--embed-thumbnail", "");
            add(
                &mut opts,
                "--convert-thumbnails",
                if self.pref_int("thumbfmt", 0) == 1 { "png" } else { "jpg" },
            );
            // square crop for audio covers: centered, uses the thumbnail's height as the width
            if o.audio && self.pref_bool("cropsq", false) {
                add(
                    &mut opts,
                    "--postprocessor-args",
                    "ThumbnailsConvertor+ffmpeg_o:-vf crop=ih:ih:(iw-ih)/2:0",
                );
            }
        }
        if rich && self.ffmpeg_ok && run.embed && !o.skip_video {
            add(&mut opts, "--embed-metadata", "");
            if !o.trim && !split {
                add(&mut opts, "--embed-chapters", "");
            }
        }
        let sb_cats = self.pref_str("sbcats", SB_DEFAULT);
        if rich && o.sponsor && !o.trim && !o.skip_video && !jx::is_blank(&sb_cats) {
            add(&mut opts, "--sponsorblock-remove", sb_cats);
        }
        if !simple {
            // last, so the user's flags win over the defaults above
            let extra = port::extra_options(self.pref_str("extra", "")).unwrap_or_default();
            for pair in extra.chunks(2) {
                if pair.len() == 2 {
                    opts.push((pair[0].clone(), pair[1].clone()));
                }
            }
        }
        let urls: Vec<String> = if file.is_some() { Vec::new() } else { vec![t.link.clone()] };
        Ok(answer(opts, &urls))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::model::Task;
    use crate::core::testing::TestCore;

    fn task_of(c: &TestCore, id: i32) -> &Task {
        c.0.tasks.iter().find(|t| t.id == id).unwrap_or_else(|| panic!("no task {id}"))
    }

    fn temp(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("ytclip-request-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("files")).unwrap_or_else(|e| panic!("{e}"));
        std::fs::create_dir_all(dir.join("tasks")).unwrap_or_else(|e| panic!("{e}"));
        dir
    }

    fn core(dir: &std::path::Path, prefs: &str) -> TestCore {
        let mut c = TestCore::new();
        let args = jx::obj(vec![
            ("filesDir", jx::s(dir.join("files").to_string_lossy().to_string())),
            ("cacheDir", jx::s(dir.join("files").to_string_lossy().to_string())),
            ("tasksRoot", jx::s(dir.join("tasks").to_string_lossy().to_string())),
            ("prefs", jx::parse_object(prefs).unwrap_or_else(|e| panic!("{e}"))),
            (
                "strings",
                jx::obj(vec![("err_attempt", jx::s("Attempt %1$s failed: %2$s"))]),
            ),
        ])
        .to_compact()
        .unwrap_or_default();
        c.ok("init", &args);
        c.ok("engine.ready", "{\"turboOk\":true,\"ffmpegOk\":true}");
        c
    }

    fn add(c: &mut TestCore, id: i32, link: &str, dir: &str, o: &str, extra: &str) {
        let args = format!("{{\"id\":{id},\"link\":\"{link}\",\"title\":\"T\",\"dir\":\"{dir}\",\"o\":{o}{extra}}}");
        c.ok("queue.add", &args);
    }

    /// Starts every download the queue may start and brings each one to its first attempt.
    fn begun(c: &mut TestCore) {
        let ids = c.value("queue.pump", "{}");
        assert!(!ids.is_empty());
        for id in ids.items() {
            let id = id.to_java_string();
            for _ in 0..4 {
                let args = format!("{{\"id\":{id},\"onWifi\":true,\"metered\":false,\"ns\":0}}");
                let step = c.value("task.next", &args);
                match step.opt_string("step", "").as_str() {
                    "exec" => break,
                    "info" => {
                        c.ok("task.info", &format!("{{\"id\":{id},\"path\":null}}"));
                    }
                    other => panic!("step {other}"),
                }
            }
        }
    }

    fn opts(r: &Json) -> Vec<(String, String)> {
        r.opt_arr("options")
            .map(|list| {
                list.items()
                    .iter()
                    .map(|pair| (pair.idx_opt_string(0, ""), pair.idx_opt_string(1, "")))
                    .collect()
            })
            .unwrap_or_default()
    }

    fn pair(name: &str, value: &str) -> (String, String) {
        (name.to_string(), value.to_string())
    }

    #[test]
    fn the_first_attempt_is_rich() {
        let dir = temp("rich");
        let mut c = core(&dir, "{}");
        add(&mut c, 1, "https://youtu.be/x", "/sd/tasks/abc", "{\"h\":720,\"thumb\":true,\"afmt\":\"m4a\"}", "");
        begun(&mut c);
        let r = c.value("task.request", "{\"id\":1}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&r),
            vec![
                pair("--no-playlist", ""),
                pair("-N", "8"),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "20"),
                pair("--retries", "3"),
                pair("--extractor-retries", "2"),
                pair("--remote-components", "ejs:github"),
                pair("--downloader", "libaria2c.so"),
                pair("--downloader-args", "aria2c:--file-allocation=none"),
                pair("-o", "/sd/tasks/abc/%(title).80s (%(height)sP).%(ext)s"),
                pair("--concurrent-fragments", "4"),
                pair("-f", "bv*+ba[ext=m4a]/bv*+ba/b"),
                pair("-S", "res:720,vcodec:h264,acodec:aac"),
                pair("--merge-output-format", "mp4"),
                pair("--embed-thumbnail", ""),
                pair("--convert-thumbnails", "jpg"),
                pair("--embed-metadata", ""),
                pair("--embed-chapters", ""),
            ]
        );
        assert_eq!(r.opt_arr("urls").map(|u| u.len()).unwrap_or(0), 1);
        assert!(dir.join("files/ytdlp-cache").is_dir());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_third_attempt_is_simple_and_safe() {
        let dir = temp("simple");
        let mut c = core(&dir, "{\"extra\":\"--retries 9\",\"split\":true}");
        let info = dir.join("files/info-1.json");
        std::fs::write(&info, "{\"title\":\"Real title\",\"duration\":120}").unwrap_or_else(|e| panic!("{e}"));
        add(
            &mut c,
            1,
            "https://youtu.be/x",
            "/sd/tasks/abc",
            "{\"h\":1080,\"thumb\":true,\"afmt\":\"m4a\"}",
            &format!(",\"info\":\"{}\"", info.to_string_lossy()),
        );
        begun(&mut c);
        // the details were read before the first attempt
        assert_eq!(task_of(&c, 1).title, "Real title");
        assert_eq!(task_of(&c, 1).duration, 120);
        let first = c.value("task.request", "{\"id\":1}");
        assert_eq!(first.opt_arr("urls").map(|u| u.len()).unwrap_or(9), 0);
        assert_eq!(opts(&first)[0], pair("--load-info-json", &info.to_string_lossy()));
        assert!(opts(&first).contains(&pair("--split-chapters", "")));

        for _ in 0..2 {
            let r = c.value(
                "task.attemptFailed",
                "{\"id\":1,\"message\":\"HTTP Error 403: Forbidden\",\"text\":\"x\",\"killed\":false}",
            );
            assert_eq!(r.opt_string("step", ""), "attempt");
            let step = c.value("task.next", "{\"id\":1,\"ns\":0}");
            assert_eq!(step.opt_string("step", ""), "exec");
        }
        let third = c.value("task.request", "{\"id\":1}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&third),
            vec![
                pair("--no-playlist", ""),
                pair("-N", "8"),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "20"),
                pair("--retries", "3"),
                pair("--extractor-retries", "2"),
                pair("--remote-components", "ejs:github"),
                pair("-o", "/sd/tasks/abc/%(title).80s (%(height)sP).%(ext)s"),
                pair("-f", "b[ext=mp4][height<=1080]/b[height<=1080]/b"),
            ]
        );
        assert_eq!(third.opt_arr("urls").map(|u| u.len()).unwrap_or(0), 1);
        // a fourth failure ends the run with the errors of the three attempts
        let r = c.value(
            "task.attemptFailed",
            "{\"id\":1,\"message\":\"HTTP Error 403: Forbidden\",\"text\":\"x\",\"killed\":false}",
        );
        assert_eq!(r.opt_string("step", ""), "fail");
        assert_eq!(
            r.opt_string("message", ""),
            "Attempt 1 failed: HTTP Error 403: Forbidden\n\nAttempt 2 failed: HTTP Error 403: Forbidden\n\nAttempt 3 failed: HTTP Error 403: Forbidden"
        );
        assert!(r.opt_string("text", "").starts_with("java.lang.IllegalStateException: Attempt 1 failed"));
        assert!(r.opt_string("text", "").starts_with("java.lang.IllegalStateException: "));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_network_settings_and_the_cookies() {
        let dir = temp("common");
        let mut c = core(
            &dir,
            "{\"nocert\":true,\"proxy\":\" http://p:1 \",\"pclient\":2,\"dsid\":\"abc\",\"yea\":\"x=1\",\"ipv4\":true,\"ua\":\"UA\",\"hdr\":\"A: 1\\nbad\\nB:2\"}",
        );
        add(&mut c, 1, "https://youtu.be/x", "/sd/tasks/abc", "{\"h\":720}", "");
        begun(&mut c);
        let r = c.value("task.request", "{\"id\":1,\"cookies\":\"/data/cookies.txt\"}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&r)[..14],
            [
                pair("--no-playlist", ""),
                pair("-N", "8"),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "20"),
                pair("--retries", "3"),
                pair("--extractor-retries", "2"),
                pair("--proxy", "http://p:1"),
                pair("--extractor-args", "youtube:player_client=web_safari;data_sync_id=abc;x=1"),
                pair("--force-ipv4", ""),
                pair("--no-check-certificates", ""),
                pair("--user-agent", "UA"),
                pair("--add-header", "A: 1"),
                pair("--add-header", "B:2"),
                pair("--cookies", "/data/cookies.txt"),
            ]
        );
        // a download that switched to another client keeps it whatever Settings says
        c.0.tasks[0].client_idx = 1;
        let r = c.value("task.request", "{\"id\":1}");
        assert!(opts(&r).contains(&pair("--extractor-args", "youtube:player_client=tv;data_sync_id=abc;x=1")));
        // no client at all when the setting is 0 and the download is on the default route
        c.0.tasks[0].client_idx = 0;
        c.ok("pref", "{\"k\":\"pclient\",\"v\":0}");
        let r = c.value("task.request", "{\"id\":1}");
        assert!(!opts(&r).iter().any(|(_, value)| value.contains("player_client")));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn audio_with_subtitles_trimming_and_the_users_flags() {
        let dir = temp("audio");
        let mut c = core(
            &dir,
            "{\"split\":true,\"restrict\":true,\"nopart\":true,\"frag\":3,\"subfmt\":1,\"autosub\":false,\"thumbfmt\":1,\"cropsq\":true,\"sbcats\":\"sponsor\",\"extra\":\"--retries 9 --no-mtime\",\"fname\":2}",
        );
        add(
            &mut c,
            1,
            "https://youtu.be/x",
            "/sd/tasks/abc",
            "{\"audio\":true,\"h\":720,\"trim\":true,\"a\":5,\"bEnd\":65,\"accurate\":true,\"subLang\":\"en\",\"embedSubs\":true,\"thumb\":true,\"sponsor\":true,\"afmt\":\"mp3\",\"abr\":\"320K\"}",
            "",
        );
        begun(&mut c);
        let r = c.value("task.request", "{\"id\":1}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&r),
            vec![
                pair("--no-playlist", ""),
                pair("-N", "8"),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "20"),
                pair("--retries", "3"),
                pair("--extractor-retries", "2"),
                pair("--remote-components", "ejs:github"),
                pair("-o", "/sd/tasks/abc/%(uploader).40s - %(title).80s.%(ext)s"),
                pair("--restrict-filenames", ""),
                pair("--no-part", ""),
                pair("--concurrent-fragments", "8"),
                pair("-f", "ba/b"),
                pair("-x", ""),
                pair("--audio-format", "mp3"),
                pair("--audio-quality", "320K"),
                pair("--download-sections", "*5-65"),
                pair("--force-keyframes-at-cuts", ""),
                pair("--write-subs", ""),
                pair("--sub-langs", "en"),
                pair("--sub-format", "vtt/best"),
                pair("--convert-subs", "vtt"),
                pair("--embed-thumbnail", ""),
                pair("--convert-thumbnails", "png"),
                pair("--postprocessor-args", "ThumbnailsConvertor+ffmpeg_o:-vf crop=ih:ih:(iw-ih)/2:0"),
                pair("--embed-metadata", ""),
                pair("--retries", "9"),
                pair("--no-mtime", ""),
            ]
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn reads_the_details_and_the_playlist() {
        let dir = temp("info");
        let mut c = core(&dir, "{}");
        let r = c.value("info.request", "{\"link\":\"https://youtu.be/x\"}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&r),
            vec![
                pair("--dump-single-json", ""),
                pair("--no-playlist", ""),
                pair("--no-warnings", ""),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "20"),
                pair("--retries", "3"),
                pair("--extractor-retries", "2"),
                pair("--remote-components", "ejs:github"),
                pair("--extractor-args", "youtube:skip=translated_subs"),
            ]
        );
        assert_eq!(r.opt_arr("urls").map(|u| u.idx_opt_string(0, "")).unwrap_or_default(), "https://youtu.be/x");

        assert_eq!(c.error("info.parse", "{\"out\":\"nothing here\"}"), "err_no_details");
        let r = c.value("info.parse", "{\"out\":\"[info] x\\n  {\\\"title\\\":\\\"T\\\"}\\n\",\"now\":1700000000000}");
        let path = dir.join("files/info-1700000000000.json");
        assert_eq!(r.opt_string("path", ""), path.to_string_lossy());
        assert_eq!(std::fs::read_to_string(&path).unwrap_or_else(|e| panic!("{e}")), "  {\"title\":\"T\"}");

        let r = c.value("playlist.request", "{\"link\":\"https://www.youtube.com/playlist?list=P\"}");
        assert_eq!(
            opts(&r)[..4],
            [
                pair("--flat-playlist", ""),
                pair("--dump-single-json", ""),
                pair("--no-warnings", ""),
                pair("--playlist-end", "200"),
            ]
        );
        c.ok("pref", "{\"k\":\"noflat\",\"v\":true}");
        let r = c.value("playlist.request", "{\"link\":\"https://www.youtube.com/playlist?list=P\"}");
        assert_eq!(opts(&r)[0], pair("--dump-single-json", ""));

        assert_eq!(c.error("playlist.parse", "{\"out\":\"no json\"}"), "err_playlist");
        assert_eq!(c.error("playlist.parse", "{\"out\":\"{\\\"title\\\":\\\"P\\\"}\"}"), "err_not_a_playlist");
        let out = "{\"title\":\"P\",\"entries\":[{\"id\":\"abc\",\"title\":\"A\"},{\"url\":\"https://x/y\"},{\"url\":\"ftp://z\",\"id\":\"i2\"},{\"id\":\"\"},null]}";
        let r = c.value("playlist.parse", &format!("{{\"out\":\"{}\"}}", out.replace('"', "\\\"")));
        assert_eq!(r.opt_string("title", ""), "P");
        let list = r.opt_arr("entries").map(|a| a.items().to_vec()).unwrap_or_default();
        assert_eq!(list.len(), 3);
        assert_eq!(list[0].opt_string("url", ""), "https://www.youtube.com/watch?v=abc");
        assert_eq!(list[0].opt_string("title", ""), "A");
        assert_eq!(list[1].opt_string("url", ""), "https://x/y");
        assert_eq!(list[1].opt_string("title", ""), "https://x/y");
        assert_eq!(list[2].opt_string("url", ""), "https://www.youtube.com/watch?v=i2");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_quick_read_asks_one_client_and_fetches_nothing_else() {
        let dir = temp("quick");
        let mut c = core(&dir, "{\"proxy\":\"http://p:1\",\"ipv4\":true,\"hdr\":\"X-A: 1\\nbad\"}");
        let r = c.value("info.request", "{\"link\":\"https://youtu.be/x\",\"quick\":true,\"cookies\":\"c.txt\"}");
        let cache = dir.join("files/ytdlp-cache").to_string_lossy().to_string();
        assert_eq!(
            opts(&r),
            vec![
                pair("--dump-single-json", ""),
                pair("--no-playlist", ""),
                pair("--no-warnings", ""),
                pair("--cache-dir", &cache),
                pair("--socket-timeout", "10"),
                pair("--retries", "1"),
                pair("--extractor-retries", "1"),
                pair("--proxy", "http://p:1"),
                pair(
                    "--extractor-args",
                    "youtube:player_client=visionos;player_skip=webpage,configs,initial_data;skip=translated_subs"
                ),
                pair("--force-ipv4", ""),
                pair("--add-header", "X-A: 1"),
            ]
        );
        assert_eq!(r.opt_arr("urls").map(|u| u.idx_opt_string(0, "")).unwrap_or_default(), "https://youtu.be/x");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
