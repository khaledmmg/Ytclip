//! One download from start to finish: what it waits for, its attempts, the progress lines, the
//! speed monitor, the last-resort trim and the saving of its files.
//!
//! The Kotlin side asks `task.next` what to do and carries it out: wait, read the details, run
//! yt-dlp, trim, save. Whatever is a rule or a file lives here; whatever needs an Android class
//! (the network state, yt-dlp, MediaExtractor, MediaStore) is an argument or an effect.

use std::path::Path;
use std::sync::LazyLock;

use regex_lite::Regex;

use crate::core::jsonx::{self as jx, Json};
use crate::core::model::{InfoData, Monitor, Run, St, Step, Task};
use crate::core::qualities;
use crate::core::queue::{clean_children, remove_any};
use crate::core::request::CLIENTS;
use crate::core::{fill, fx, opt_text, pref_bool, pref_int, text, Core};
use crate::port;

/// How long a download waits between two checks of what it waits for.
const WAIT_MS: i64 = 2_000;
/// How long a download waits before it tries again after the connection dropped (times the number
/// of the retry).
const RETRY_MS: i64 = 4_000;

/// A connection error: the download waits a little and tries again by itself.
///
/// `(?i)timed out|connection|network|unreachable|reset|EOF|temporar|HTTP Error 5|name resolution`
/// of v12.1. Android's regex engine (ICU) folds a letter to every character with the same case
/// folding: `i` is also `İ` and `ı`, `k` also the Kelvin sign, `s` also the long s.
static NET_RE: LazyLock<Regex> = LazyLock::new(|| {
    let words = [
        "timed out",
        "connection",
        "network",
        "unreachable",
        "reset",
        "EOF",
        "temporar",
        "HTTP Error 5",
        "name resolution",
    ];
    let mut pattern = String::new();
    for (n, word) in words.iter().enumerate() {
        if n > 0 {
            pattern.push('|');
        }
        for c in word.chars() {
            if c.is_ascii_alphabetic() {
                let extra = match c.to_ascii_lowercase() {
                    'i' => "\\u{130}\\u{131}",
                    'k' => "\\u{212A}",
                    's' => "\\u{17F}",
                    _ => "",
                };
                pattern.push('[');
                pattern.push(c.to_ascii_lowercase());
                pattern.push(c.to_ascii_uppercase());
                pattern.push_str(extra);
                pattern.push(']');
            } else {
                pattern.push(c);
            }
        }
    }
    Regex::new(&pattern).expect("valid pattern")
});

fn step(name: &str) -> Json {
    jx::obj(vec![("step", jx::s(name))])
}

fn end() -> Json {
    step("end")
}

/// `coerceIn(lo, hi)`: a value out of the range is brought to its nearest end; NaN stays NaN.
fn coerce(v: f64, lo: f64, hi: f64) -> f64 {
    if v < lo {
        lo
    } else if v > hi {
        hi
    } else {
        v
    }
}

/// A number written by the engine (digits and a decimal point) in the digits and decimal
/// separator of the device's locale.
fn in_locale(text: &str, zero: char, point: char) -> String {
    if zero == '0' && point == '.' {
        return text.to_string();
    }
    text.chars()
        .map(|c| match c {
            '0'..='9' => char::from_u32(zero as u32 + (c as u32 - '0' as u32)).unwrap_or(c),
            '.' => point,
            other => other,
        })
        .collect()
}

/// Bytes really written to disk in a work folder (allocated blocks, so pre-allocated or sparse
/// files do not fake speed).
fn directory_bytes(dir: &str) -> i64 {
    use std::os::unix::fs::MetadataExt;
    let Ok(entries) = std::fs::read_dir(dir) else {
        return 0;
    };
    let mut total: i64 = 0;
    for entry in entries.flatten() {
        if let Ok(meta) = std::fs::metadata(entry.path()) {
            if meta.is_file() {
                total += (meta.blocks() as i64) * 512;
            }
        }
    }
    total
}

/// The largest file of a work folder that is a media file yt-dlp may have left, with its size.
fn largest_media(dir: &str) -> Option<(String, i64)> {
    let entries = std::fs::read_dir(dir).ok()?;
    let mut best: Option<(String, i64)> = None;
    for entry in entries.flatten() {
        let path = entry.path();
        let Ok(meta) = std::fs::metadata(&path) else {
            continue;
        };
        if !meta.is_file() {
            continue;
        }
        let ext = jx::file_extension(&entry.file_name().to_string_lossy()).to_lowercase();
        if !["mp4", "m4a", "mov", "mkv", "webm"].contains(&ext.as_str()) {
            continue;
        }
        let size = meta.len() as i64;
        if best.as_ref().is_none_or(|(_, s)| size > *s) {
            best = Some((path.to_string_lossy().to_string(), size));
        }
    }
    best
}

fn read_info(path: &str) -> Option<InfoData> {
    let text = std::fs::read_to_string(path).ok()?;
    let j = jx::parse_object(&text).ok()?;
    Some(InfoData::from_json(&j))
}

/// The bytes a download is expected to take: what its options pick out of the details of the
/// video, when the source sizes every stream it is made of (0 when that cannot be told). A size
/// is exact or unknown: a stream the source does not size, a format made while downloading (MP3,
/// M4A from another format) and a cut of the video are not sized.
fn expected_bytes(t: &Task) -> i64 {
    let owned = match &t.info_data {
        Some(_) => None,
        None => match t.info.as_deref().filter(|p| Path::new(p).exists()) {
            Some(path) => read_info(path),
            None => None,
        },
    };
    let Some(d) = t.info_data.as_ref().or(owned.as_ref()) else {
        return 0;
    };
    if t.o.skip_video {
        return 0; // only the subtitles are fetched
    }
    let duration = if t.duration > 0 { t.duration } else { d.duration };
    if t.o.trim && duration > 1 {
        // a cut is not the whole file: its size is not known before it is made
        let end = if t.o.b_end > 0 { t.o.b_end } else { duration };
        let fraction = coerce(f64::from(end.wrapping_sub(t.o.a)) / f64::from(duration), 0.0, 1.0);
        if fraction < 0.999 {
            return 0;
        }
    }
    let formats = Json::Arr(d.formats.clone());
    let Ok(all) = qualities::streams(Some(&formats)) else {
        return 0;
    };
    let audios: Vec<&qualities::Stream> = all.iter().filter(|s| s.has_audio() && !s.has_video()).collect();
    // one exact stream: its size, plus the audio stream when it carries none itself
    if !t.o.fid.is_empty() {
        let audio = qualities::audio_bytes(&audios).unwrap_or(0);
        return all
            .iter()
            .find(|s| s.id == t.o.fid)
            .map_or(0, |s| qualities::download_size(Some(s), audio));
    }
    if t.o.audio {
        return match t.o.afmt.as_str() {
            "mp3" => 0, // made from the sound while downloading
            "m4a" => qualities::m4a_bytes(&audios).unwrap_or(0),
            _ => qualities::audio_bytes(&audios).unwrap_or(0),
        };
    }
    let videos: Vec<&qualities::Stream> = all.iter().filter(|s| s.has_video()).collect();
    // streaming (m3u8) and "Premium" variants are not what a standard height downloads
    let mut clean: Vec<&qualities::Stream> = videos.iter().copied().filter(|s| !s.hls() && !s.premium).collect();
    if clean.is_empty() {
        clean = videos;
    }
    let picked = qualities::pick_at(&clean, i64::from(t.o.h)).unwrap_or(-1);
    let best = if picked < 0 { None } else { clean.get(picked as usize).copied() };
    qualities::download_size(best, qualities::audio_bytes(&audios).unwrap_or(0))
}

/// Why the download must wait now (outside the schedule window, or metered network), or none to run.
fn wait_reason(
    t: &Task,
    prefs: &Json,
    strings: &[(String, String)],
    minute: i32,
    metered: bool,
) -> Option<String> {
    if t.start_now {
        return None; // the user asked for this download to run now
    }
    if pref_bool(prefs, "sched", false) {
        let from = pref_int(prefs, "sched_from", 0);
        let to = pref_int(prefs, "sched_to", 360);
        let inside = if from == to {
            true
        } else if from < to {
            minute >= from && minute < to
        } else {
            minute >= from || minute < to // window crosses midnight
        };
        if !inside {
            return Some(text(strings, "waiting_schedule"));
        }
    }
    if pref_bool(prefs, "metered", false) && metered {
        return Some(text(strings, "waiting_metered"));
    }
    None
}

/// The waits are over: the one-time "download now" is used up.
fn after_wait(t: &mut Task) {
    t.waiting = false;
    t.start_now = false;
    t.phase.clear();
}

/// What the last attempt tells the user when it is the simple one.
fn after_exec(t: &mut Task, strings: &[(String, String)]) {
    let attempt = t.run.as_ref().map_or(0, |r| r.attempt);
    if attempt >= 2 && t.o.sub_lang.is_some() && !t.o.skip_video {
        t.note = text(strings, "note_no_subtitles");
    }
    if attempt >= 2 && t.o.audio && t.o.afmt != "m4a" {
        t.note = text(strings, "note_source_audio");
    }
}

/// One file of a finished download and where it goes in the library.
struct SaveFile {
    name: String,
    path: String,
    kind: &'static str,
    mime: String,
    rel: String,
}

impl Core {
    /// What a download does next: `wait`, `info`, `exec` or `end` (nothing more to do here).
    pub(crate) fn task_next_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let minute = self.minute_of_day();
        let turbo_ok = self.turbo_ok;
        let on_wifi = a.opt_bool("onWifi", false);
        let metered = a.opt_bool("metered", false);
        let ns = a.opt_long("ns", 0);
        let Core { tasks, prefs, strings, .. } = self;
        let t = &mut tasks[at];
        loop {
            match t.step {
                Step::Wifi => {
                    if t.st != St::Running {
                        t.step = Step::End;
                        return Ok(end());
                    }
                    if !t.start_now && pref_bool(prefs, "wifi", false) && !on_wifi {
                        t.st = St::Paused;
                        t.waiting = true;
                        t.err = text(strings, "waiting_for_wifi");
                        t.step = Step::End;
                        return Ok(end());
                    }
                    t.step = Step::Wait;
                    // the first check comes at once, as in v12.1, where nothing can happen in between
                    if let Some(why) = wait_reason(t, prefs, strings, minute, metered) {
                        t.waiting = true;
                        t.phase = why;
                        return Ok(jx::obj(vec![("step", jx::s("wait")), ("afterMs", jx::l(WAIT_MS))]));
                    }
                    after_wait(t);
                    t.step = Step::Info;
                }
                Step::Wait => {
                    if t.st != St::Running {
                        t.step = Step::End;
                        return Ok(end());
                    }
                    if let Some(why) = wait_reason(t, prefs, strings, minute, metered) {
                        t.waiting = true;
                        t.phase = why;
                        return Ok(jx::obj(vec![("step", jx::s("wait")), ("afterMs", jx::l(WAIT_MS))]));
                    }
                    after_wait(t);
                    t.step = Step::Info;
                }
                Step::Info => {
                    if t.info.is_none() && t.o.sub_lang.is_none() {
                        t.phase = text(strings, "reading_video_details");
                        return Ok(jx::obj(vec![
                            ("step", jx::s("info")),
                            ("needInfo", jx::b(t.need_info)),
                        ]));
                    }
                    t.step = Step::Start;
                }
                Step::Start => {
                    if t.st != St::Running {
                        t.step = Step::End;
                        return Ok(end());
                    }
                    if t.attempts > 0 {
                        clean_children(&t.dir);
                    }
                    let info_ok = t.o.sub_lang.is_none(); // the quick details contain no caption list
                    let mut fid_hls = false;
                    if info_ok {
                        if let Some(path) = t.info.clone() {
                            if let Some(d) = read_info(&path) {
                                if !d.title.is_empty() {
                                    t.title = d.title.clone();
                                }
                                if t.duration == 0 {
                                    t.duration = d.duration;
                                }
                                // HLS streams are downloaded by yt-dlp itself: the turbo downloader cannot read them
                                if !t.o.fid.is_empty() {
                                    for f in &d.formats {
                                        if f.opt_string("format_id", "") == t.o.fid {
                                            fid_hls = f.opt_string("protocol", "").contains("m3u8");
                                            break;
                                        }
                                    }
                                }
                                t.info_data = Some(d);
                            }
                        }
                    }
                    let conn = [1, 4, 8][pref_int(prefs, "threads", 2).clamp(0, 2) as usize];
                    let rate = ["", "1M", "2M", "5M"][pref_int(prefs, "speed", 0).clamp(0, 3) as usize];
                    let clip_len = if !t.o.trim {
                        0
                    } else {
                        i64::from((if t.o.b_end > 0 { t.o.b_end } else { t.duration }).wrapping_sub(t.o.a))
                    };
                    t.run = Some(Run {
                        attempt: 0,
                        errors: Vec::new(),
                        info_ok,
                        fid_hls,
                        expected: 0,
                        conn,
                        rate: rate.to_string(),
                        codec: if t.o.h <= 1080 { "h264".to_string() } else { "vp9".to_string() },
                        embed: pref_bool(prefs, "embed", true),
                        turbo: turbo_ok && pref_bool(prefs, "turbo", true),
                        clip_len,
                    });
                    t.step = Step::Attempt;
                }
                Step::Attempt => {
                    if t.st != St::Running {
                        t.step = Step::End;
                        return Ok(end());
                    }
                    let attempt = t.run.as_ref().map_or(0, |r| r.attempt);
                    if attempt > 0 {
                        clean_children(&t.dir);
                    }
                    t.stage = 0;
                    t.pct = -1.0;
                    t.bps = 0;
                    t.speed.clear();
                    t.eta = -1;
                    t.post = false;
                    t.phase = match attempt {
                        0 => text(strings, "phase_starting"),
                        1 => text(strings, "phase_retrying"),
                        _ => text(strings, "phase_compatibility"),
                    };
                    let expected = expected_bytes(t);
                    if let Some(run) = t.run.as_mut() {
                        run.expected = expected;
                    }
                    t.monitor = Some(Monitor::new(ns));
                    t.step = Step::Exec;
                    return Ok(jx::obj(vec![("step", jx::s("exec")), ("pid", jx::s(t.pid()))]));
                }
                Step::Exec | Step::Trim | Step::Save | Step::End | Step::Idle => return Ok(end()),
            }
        }
    }

    /// The details of the video are there (or could not be read: `path` is null).
    pub(crate) fn task_info_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let t = &mut self.tasks[at];
        if let Some(path) = opt_text(a, "path") {
            t.info = Some(path);
        }
        t.need_info = false;
        t.step = Step::Start;
        Ok(step("start"))
    }

    /// One progress line of yt-dlp or aria2c.
    pub(crate) fn task_line_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let line = a.opt_string("line", "");
        let pct = a.opt_double("pct", -1.0) as f32;
        let eta = a.opt_long("eta", -1);
        let now = self.now;
        let Core { tasks, strings, .. } = self;
        let t = &mut tasks[at];
        if line.contains("Destination:") {
            t.stage = t.stage.wrapping_add(1);
        }
        let l = port::trim_kt(&line);
        // post-processing steps write the file locally, so there is no network speed to show (t.post)
        let (phase, post) = if l.starts_with("[Merger]") || l.starts_with("[Fixup") {
            (text(strings, "phase_merging"), true)
        } else if l.starts_with("[ExtractAudio]") {
            (text(strings, "phase_converting_audio"), true)
        } else if l.starts_with("[EmbedSubtitle]") || l.starts_with("[SubtitlesConvertor]") {
            (text(strings, "phase_subtitles"), true)
        } else if l.starts_with("[ThumbnailsConvertor]") || l.starts_with("[EmbedThumbnail]") {
            (text(strings, "phase_cover_art"), true)
        } else if l.starts_with("[Metadata]") || l.starts_with("[ModifyChapters]") || l.starts_with("[SponsorBlock]") {
            (text(strings, "phase_tags"), true)
        } else if l.starts_with("[youtube]") {
            (text(strings, "reading_video_details"), false)
        } else if l.starts_with("[info]") {
            (text(strings, "phase_starting"), false)
        } else {
            (t.phase.clone(), t.post)
        };
        t.phase = phase;
        t.post = post;
        let secs = port::ffmpeg_time(line.clone()).unwrap_or(-1);
        let ar = port::aria2c_line(line.clone()).unwrap_or_default();
        let clip_len = t.run.as_ref().map_or(0, |r| r.clip_len);
        let frac: Option<f32> = if t.o.trim && secs >= 0 && clip_len > 0 {
            Some(secs as f32 * 100.0 / clip_len as f32)
        } else if !ar.is_empty() {
            Some(ar[0].parse::<f32>().unwrap_or(0.0))
        } else if pct >= 0.0 {
            Some(pct)
        } else {
            None
        };
        if let Some(f) = frac {
            t.pct = coerce(f64::from(f), 0.0, 100.0) as f32;
        }
        t.eta = if !ar.is_empty() {
            port::eta_secs(Some(ar[2].clone())).unwrap_or(-1)
        } else {
            eta
        };
        let sp = if !ar.is_empty() {
            Some(format!("{}/s", ar[1]))
        } else {
            let s = port::yt_dlp_speed(line).unwrap_or_default();
            if s.is_empty() {
                None
            } else {
                Some(s)
            }
        };
        if let Some(sp) = sp {
            t.bps = port::parse_speed(sp.clone()).unwrap_or(0);
            t.speed = sp;
            t.parsed_at = now;
        }
        Ok(Json::Null)
    }

    /// One sample of the speed monitor, every 500 ms while an attempt runs. `kill` is the process
    /// to stop when the download stayed too slow for too long and switches to the next client.
    pub(crate) fn task_monitor_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(jx::obj(vec![("stop", jx::b(true))]));
        };
        let ns = a.opt_long("ns", 0);
        let now = self.now;
        let (zero, point) = (self.zero, self.point);
        let Core { tasks, strings, .. } = self;
        let t = &mut tasks[at];
        if t.st != St::Running {
            return Ok(jx::obj(vec![("stop", jx::b(true))]));
        }
        // the bytes are measured here; an argument is only for tests
        let bytes = match a.get("bytes").and_then(Json::to_long) {
            Some(given) if given >= 0 => given,
            _ => directory_bytes(&t.dir),
        };
        let expected = t.run.as_ref().map_or(0, |r| r.expected);
        let mut m = t.monitor.take().unwrap_or_else(|| Monitor::new(ns));
        m.window.push((ns, bytes));
        while m.window.len() > 2 && ns - m.window[0].0 > 3_000_000_000 {
            m.window.remove(0);
        }
        let (t0, b0) = m.window[0];
        let dt = (ns - t0) as f64 / 1e9;
        if dt >= 1.0 {
            let rate = (bytes - b0).max(0) as f64 / dt;
            m.smooth = if m.smooth == 0.0 { rate } else { m.smooth * 0.6 + rate * 0.4 };
        }
        if m.prev >= 0 && bytes > m.prev {
            m.last_growth = ns;
        }
        m.prev = bytes;
        let fresh = now - t.parsed_at < 4000;
        if t.post {
            // cover art / merging write the file, not the network: no download speed is shown there
            t.bps = 0;
            t.speed.clear();
            m.slow_since = 0;
            m.last_growth = ns;
        } else if !fresh {
            let idle = (ns - m.last_growth) as f64 / 1e9;
            t.bps = if idle > 5.0 { 0 } else { m.smooth as i64 };
            t.speed = if t.bps > 0 {
                let s = port::fmt_speed(t.bps).unwrap_or_default();
                if s.contains('.') {
                    in_locale(&s, zero, point)
                } else {
                    s
                }
            } else {
                String::new()
            };
        }
        // stuck near 0 for 25 s while the connection is fast: restart once with the next player client
        let mut switched = false;
        if !t.post && t.pct < 95.0 && t.client_idx < CLIENTS.len() - 1 {
            if (1..=150_000).contains(&t.bps) {
                if m.slow_since == 0 {
                    m.slow_since = ns;
                }
            } else {
                m.slow_since = 0;
            }
            if m.slow_since != 0 && ns - m.slow_since > 25_000_000_000 {
                m.slow_since = 0;
                switched = true;
            }
        }
        t.monitor = Some(m);
        if switched {
            t.client_idx += 1;
            t.phase = text(strings, "phase_slow_connection");
        }
        let total = if t.est > 0 { t.est } else { expected };
        t.eta = if total > 0 && t.bps > 0 {
            (total - bytes).max(0) / t.bps
        } else {
            -1
        };
        Ok(jx::obj(vec![
            ("stop", jx::b(false)),
            ("kill", jx::opt(if switched { Some(t.pid()) } else { None })),
        ]))
    }

    /// yt-dlp finished the attempt without an error: `trim` (the last-resort cut) or `save`.
    pub(crate) fn task_executed_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let Core { tasks, strings, .. } = self;
        let t = &mut tasks[at];
        let attempt = t.run.as_ref().map_or(0, |r| r.attempt);
        if attempt >= 2 && t.o.trim && !t.o.skip_video {
            t.phase = text(strings, "phase_cutting");
            t.pct = 100.0;
            t.step = Step::Trim;
            return Ok(step("trim"));
        }
        after_exec(t, strings);
        t.step = Step::Save;
        Ok(step("save"))
    }

    /// An attempt ended with an error: the next attempt (`attempt`), or the end of the run
    /// (`fail`; with `message` and `text` when no attempt is left).
    pub(crate) fn task_attempt_failed_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let Core { tasks, strings, .. } = self;
        let t = &mut tasks[at];
        if t.gone || t.st != St::Running || a.opt_bool("killed", false) {
            t.step = Step::End;
            return Ok(step("fail"));
        }
        let message = opt_text(a, "message").unwrap_or_else(|| a.opt_string("text", ""));
        let modes = if t.o.skip_video { 2 } else { 3 };
        // the errors of all the attempts, when none is left
        let mut errors: Option<String> = None;
        let mut running = false;
        if let Some(run) = t.run.as_mut() {
            running = true;
            let number = (run.attempt + 1).to_string();
            run.errors
                .push(fill(strings, "err_attempt", &[number, jx::take_last_utf16(&message, 2200)]));
            run.attempt += 1;
            if run.attempt >= modes {
                errors = Some(jx::take_last_utf16(&run.errors.join("\n\n"), 6000));
            }
        }
        if !running {
            t.step = Step::End;
            return Ok(step("fail"));
        }
        match errors {
            None => {
                t.step = Step::Attempt;
                Ok(step("attempt"))
            }
            Some(text) => {
                t.step = Step::End;
                Ok(jx::obj(vec![
                    ("step", jx::s("fail")),
                    ("message", jx::s(text.clone())),
                    ("text", jx::s(format!("java.lang.IllegalStateException: {text}"))),
                ]))
            }
        }
    }

    /// The last-resort stream-copy trim: which file is cut, where the cut goes, and the range.
    pub(crate) fn task_trim_plan_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let t = &self.tasks[at];
        let requested_end = if t.o.b_end > 0 { t.o.b_end } else { t.duration };
        let Some((input, _)) = largest_media(&t.dir) else {
            return Err(self.s("err_no_media_for_clip"));
        };
        let name = jx::file_name(&input);
        let stem = match name.rfind('.') {
            Some(pos) => &name[..pos],
            None => name.as_str(),
        };
        let extension = if t.o.audio { "m4a" } else { "mp4" };
        let output = jx::join_path(&t.dir, &format!("{stem}.trimmed.{extension}"));
        Ok(jx::obj(vec![
            ("step", jx::s("trim")),
            ("input", jx::s(input)),
            ("output", jx::s(output)),
            ("startUs", jx::l(i64::from(t.o.a) * 1_000_000)),
            ("requestedEnd", jx::i(requested_end)),
            ("audio", jx::b(t.o.audio)),
        ]))
    }

    /// Where the cut ends, now that the length of the media in the file is known (0 when it is not).
    pub(crate) fn task_trim_end_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let t = &self.tasks[at];
        let requested_end = if t.o.b_end > 0 { t.o.b_end } else { t.duration };
        let known_end = a.opt_int("knownEnd", 0);
        let end = if requested_end > t.o.a && known_end > 0 {
            requested_end.min(known_end)
        } else if requested_end > t.o.a {
            requested_end
        } else if known_end > t.o.a {
            known_end
        } else {
            return Err(self.s("err_cannot_trim"));
        };
        Ok(jx::obj(vec![("endUs", jx::l(i64::from(end) * 1_000_000))]))
    }

    /// The cut is done: the source file is not needed any more, the files are saved next.
    pub(crate) fn task_trimmed_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let Core { tasks, strings, .. } = self;
        let t = &mut tasks[at];
        if let Some(input) = opt_text(a, "input") {
            let input = jx::normalize_path(&input);
            if jx::file_parent_abs(&input, "") == Some(jx::normalize_path(&t.dir)) {
                remove_any(Path::new(&input));
            }
        }
        after_exec(t, strings);
        t.step = Step::Save;
        Ok(step("save"))
    }

    /// The files of a finished download: where each goes in the library and which one is the
    /// download itself (`primary`, its index).
    fn save_files(&self, t: &Task) -> Result<(Vec<SaveFile>, bool), String> {
        let mut files: Vec<SaveFile> = Vec::new();
        let mut has_subs = false;
        let mut raw = 0;
        let folder = self.folder_name();
        let Ok(entries) = std::fs::read_dir(&t.dir) else {
            return Err(self.s(if t.o.sub_lang.is_some() { "err_no_subtitles" } else { "err_no_output" }));
        };
        for entry in entries.flatten() {
            let path = entry.path();
            let Ok(meta) = std::fs::metadata(&path) else {
                continue;
            };
            if !meta.is_file() {
                continue;
            }
            let name = entry.file_name().to_string_lossy().to_string();
            if name.ends_with(".part") || name.ends_with(".ytdl") || name.ends_with(".temp") {
                continue;
            }
            raw += 1;
            let ext = jx::file_extension(&name).to_lowercase();
            // the types Android's MimeTypeMap knows, as they were handed to `init`
            let known = self
                .mimes
                .iter()
                .find(|(k, _)| *k == ext)
                .map(|(_, v)| v.clone());
            let (kind, mime, rel) = match ext.as_str() {
                "mp4" | "mkv" | "webm" | "mov" => (
                    "video",
                    known.unwrap_or_else(|| "video/mp4".to_string()),
                    format!("Movies/{folder}"),
                ),
                "m4a" | "mp3" | "opus" | "ogg" | "aac" | "flac" | "wav" => {
                    let mime = if ext == "m4a" {
                        "audio/mp4".to_string()
                    } else {
                        known.unwrap_or_else(|| {
                            if ext == "opus" {
                                "audio/ogg".to_string()
                            } else {
                                "audio/mpeg".to_string()
                            }
                        })
                    };
                    ("audio", mime, format!("Music/{folder}"))
                }
                "srt" | "vtt" | "ass" | "lrc" => {
                    has_subs = true;
                    (
                        "sub",
                        if ext == "vtt" { "text/vtt".to_string() } else { "application/x-subrip".to_string() },
                        format!("Download/{folder}"),
                    )
                }
                "jpg" | "jpeg" | "png" | "webp" => (
                    "image",
                    known.unwrap_or_else(|| "image/jpeg".to_string()),
                    format!("Pictures/{folder}"),
                ),
                _ => continue,
            };
            files.push(SaveFile {
                name,
                path: path.to_string_lossy().to_string(),
                kind,
                mime,
                rel,
            });
        }
        if raw == 0 {
            return Err(self.s(if t.o.sub_lang.is_some() { "err_no_subtitles" } else { "err_no_output" }));
        }
        if files.is_empty() {
            return Err(self.s("err_no_output"));
        }
        Ok((files, has_subs))
    }

    pub(crate) fn task_save_plan_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(end());
        };
        let (files, has_subs) = self.save_files(&self.tasks[at])?;
        self.tasks[at].subs = has_subs;
        // the last media file is the download itself; without one it is the last file of the list
        let mut primary = files.len().saturating_sub(1);
        for (n, f) in files.iter().enumerate() {
            if f.kind == "video" || f.kind == "audio" {
                primary = n;
            }
        }
        let list: Vec<Json> = files
            .iter()
            .map(|f| {
                jx::obj(vec![
                    ("name", jx::s(f.name.clone())),
                    ("path", jx::s(f.path.clone())),
                    ("kind", jx::s(f.kind)),
                    ("mime", jx::s(f.mime.clone())),
                    ("rel", jx::s(f.rel.clone())),
                ])
            })
            .collect();
        Ok(jx::obj(vec![
            ("step", jx::s("save")),
            ("files", Json::Arr(list)),
            ("primary", jx::i(primary as i32)),
            ("hasSubs", jx::b(has_subs)),
        ]))
    }

    /// The files are in the library: the download is taken out of the queue, its folder is
    /// deleted, and the notification, the history, the duplicate check and the log follow.
    pub(crate) fn task_saved_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let name = a.opt_string("name", "");
        let has_subs = self.tasks[at].subs;
        let t = self.tasks.remove(at);
        remove_any(Path::new(&t.dir));
        let title = if jx::is_blank(&t.title) { t.link.clone() } else { t.title.clone() };
        if has_subs || (t.o.sub_lang.is_some() && t.o.embed_subs && !t.o.skip_video) {
            let base = name.rsplit_once('.').map_or(name.as_str(), |(before, _)| before);
            let mut cc = self.pref_set("cc");
            if !cc.iter().any(|x| x == base) {
                cc.push(base.to_string());
            }
            self.put_pref("cc", Json::Arr(cc.into_iter().map(jx::s).collect()));
        }
        let mut note = self.f("notif_saved", &[name.clone()]);
        if !t.note.is_empty() {
            note.push_str(" · ");
            note.push_str(&t.note);
        }
        self.fx.push(fx(
            "notify",
            vec![
                ("text", jx::s(note)),
                ("uri", jx::s(a.opt_string("uri", ""))),
                ("mime", jx::s(a.opt_string("mime", ""))),
            ],
        ));
        if !self.pref_bool("nohist", false) {
            self.history_add(&title, &t.link, &name, t.o.audio, self.now);
            self.done_add(&t.link);
        }
        if self.pref_bool("log", false) {
            self.log_line(&format!("OK  {title} -> {name}"));
        }
        self.fx.push(fx("saved", Vec::new()));
        Ok(Json::Null)
    }

    /// The download ended with an error: a dropped connection is retried by itself (`retry`,
    /// after `afterMs`); anything else leaves the download failed (`failed`).
    pub(crate) fn task_fail_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let now = self.now;
        let Core { tasks, prefs, strings, .. } = self;
        let t = &mut tasks[at];
        if t.gone || t.st != St::Running {
            return Ok(Json::Null);
        }
        let message = opt_text(a, "message").unwrap_or_default();
        let net = NET_RE.is_match(&message);
        if net && t.attempts < 2 && pref_bool(prefs, "retry", true) {
            t.attempts += 1;
            t.st = St::Queued;
            t.err.clear();
            t.phase = fill(strings, "connection_lost_retrying", &[t.attempts.to_string()]);
            t.bps = 0;
            t.speed.clear();
            t.eta = -1;
            t.pct = -1.0;
            t.not_before = now + RETRY_MS * i64::from(t.attempts);
            t.step = Step::End;
            let wait = RETRY_MS * i64::from(t.attempts) + 200;
            return Ok(jx::obj(vec![("step", jx::s("retry")), ("afterMs", jx::l(wait))]));
        }
        let full = opt_text(a, "message").unwrap_or_else(|| a.opt_string("text", ""));
        t.st = St::Failed;
        t.err = jx::msg_of(&message, &text(strings, "err_unknown"));
        t.err_full = jx::take_last_utf16(&full, 6000);
        t.step = Step::End;
        let log = if pref_bool(prefs, "log", false) {
            let title = if jx::is_blank(&t.title) { t.link.clone() } else { t.title.clone() };
            Some(format!("FAIL {title}: {}", t.err))
        } else {
            None
        };
        if let Some(line) = log {
            self.log_line(&line);
        }
        Ok(step("failed"))
    }

    /// The coroutine of a download is over, whatever the outcome: it is not busy any more, a
    /// removed download is taken out of the queue with its folder, and the queue is saved.
    pub(crate) fn task_finished_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let t = &mut self.tasks[at];
        t.busy = false;
        t.step = Step::Idle;
        t.run = None;
        t.monitor = None;
        if t.gone {
            let dir = t.dir.clone();
            self.tasks.remove(at);
            remove_any(Path::new(&dir));
        }
        let _ = self.queue_save_cmd();
        Ok(Json::Null)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    fn temp(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("ytclip-flow-{name}-{}", std::process::id()));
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
                jx::obj(vec![
                    ("notif_saved", jx::s("Saved %1$s")),
                    ("err_attempt", jx::s("Attempt %1$s failed: %2$s")),
                    ("connection_lost_retrying", jx::s("Connection lost, retrying (%1$s)")),
                ]),
            ),
            (
                "mimes",
                jx::obj(vec![
                    ("mp4", jx::s("video/mp4")),
                    ("m4a", jx::s("audio/mp4")),
                    ("jpg", jx::s("image/jpeg")),
                    ("webm", jx::s("video/webm")),
                ]),
            ),
        ])
        .to_compact()
        .unwrap_or_default();
        c.ok("init", &args);
        c.ok("engine.ready", "{}");
        c
    }

    fn add(c: &mut TestCore, id: i32, link: &str, dir: &str, o: &str, extra: &str) {
        let args =
            format!("{{\"id\":{id},\"link\":\"{link}\",\"title\":\"T\",\"dir\":\"{dir}\",\"o\":{o}{extra}}}");
        c.ok("queue.add", &args);
    }

    fn view(c: &mut TestCore, id: i32) -> Json {
        let all = c.value("queue.view", "{}");
        all.items()
            .iter()
            .find(|t| t.opt_int("id", 0) == id)
            .cloned()
            .unwrap_or_else(|| panic!("no task {id}"))
    }

    fn begun(c: &mut TestCore, now: i64) -> Vec<i32> {
        let list = c.value("queue.pump", &format!("{{\"now\":{now}}}"));
        list.items().iter().map(|v| v.to_integer().unwrap_or(0)).collect()
    }

    /// Brings a download that has no details to read to its first attempt.
    fn to_exec(c: &mut TestCore, id: i32) {
        let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"metered\":false,\"ns\":0}}"));
        assert_eq!(s.opt_string("step", ""), "info");
        c.ok("task.info", &format!("{{\"id\":{id},\"path\":null}}"));
        let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"metered\":false,\"ns\":0}}"));
        assert_eq!(s.opt_string("step", ""), "exec");
    }

    fn write(path: &Path, text: &str) {
        std::fs::write(path, text).unwrap_or_else(|e| panic!("{e}"));
    }

    const FORMATS: &str = r#"{"title":"Real title","duration":100,"formats":[
        {"format_id":"140","ext":"m4a","acodec":"mp4a.40.2","vcodec":"none","filesize":1000},
        {"format_id":"251","ext":"webm","acodec":"opus","vcodec":"none","filesize":2000},
        {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":1280,"height":720,"fps":30,"filesize":5000},
        {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","width":1920,"height":1080,"fps":30,"filesize":9000},
        {"format_id":"248","ext":"webm","vcodec":"vp09.00.40.08","acodec":"none","width":1920,"height":1080,"fps":60,"filesize":8000},
        {"format_id":"18","ext":"mp4","vcodec":"avc1.42001E","acodec":"mp4a.40.2","width":640,"height":360,"fps":30,"filesize":3000}
    ]}"#;

    #[test]
    fn waits_for_wifi_the_schedule_and_a_metered_network() {
        let dir = temp("wait");
        let work = dir.join("tasks/w").to_string_lossy().to_string();
        let mut c = core(&dir, "{\"wifi\":true}");
        add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":false}");
        assert_eq!(s.opt_string("step", ""), "end");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("st", ""), "PAUSED");
        assert!(v.opt_bool("waiting", false));
        assert_eq!(v.opt_string("err", ""), "waiting_for_wifi");
        c.ok("task.finished", "{\"id\":1}");
        // "download now" on the paused download: it runs although there is no Wi-Fi
        c.ok("queue.startNow", "{\"id\":1}");
        assert_eq!(begun(&mut c, 0), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":false}");
        assert_eq!(s.opt_string("step", ""), "info");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("st", ""), "RUNNING");
        assert!(!v.opt_bool("startNow", true));
        assert!(!v.opt_bool("waiting", true));

        // 10:00 to 11:00
        let mut c = core(&dir, "{\"sched\":true,\"sched_from\":600,\"sched_to\":660}");
        add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":32400000}");
        assert_eq!(s.opt_string("step", ""), "wait");
        assert_eq!(s.opt_long("afterMs", 0), 2000);
        let v = view(&mut c, 1);
        assert!(v.opt_bool("waiting", false));
        assert_eq!(v.opt_string("phase", ""), "waiting_schedule");
        // paused while it waits: the wait is over
        c.ok("queue.pause", "{\"id\":1}");
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":32402000}");
        assert_eq!(s.opt_string("step", ""), "end");
        assert!(!view(&mut c, 1).opt_bool("waiting", true));
        c.ok("task.finished", "{\"id\":1}");
        // resumed: 10:30 is inside the window
        c.ok("queue.resume", "{\"id\":1}");
        assert_eq!(begun(&mut c, 37800000), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":37800000}");
        assert_eq!(s.opt_string("step", ""), "info");

        // a window across midnight: 22:00 to 01:00
        let mut c = core(&dir, "{\"sched\":true,\"sched_from\":1320,\"sched_to\":60}");
        add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":43200000}");
        assert_eq!(s.opt_string("step", ""), "wait");
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":600000}");
        assert_eq!(s.opt_string("step", ""), "info");

        let mut c = core(&dir, "{\"metered\":true}");
        add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1]);
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"metered\":true}");
        assert_eq!(s.opt_string("step", ""), "wait");
        assert_eq!(view(&mut c, 1).opt_string("phase", ""), "waiting_metered");
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"metered\":false}");
        assert_eq!(s.opt_string("step", ""), "info");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_run_from_the_details_to_the_library() {
        let dir = temp("run");
        let work = dir.join("tasks/w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        let info = dir.join("files/info.json");
        write(&info, FORMATS);
        let mut c = core(&dir, "{\"log\":true}");
        add(
            &mut c,
            1,
            "https://youtu.be/dQw4w9WgXcQ",
            &work.to_string_lossy(),
            "{\"h\":720,\"thumb\":true,\"afmt\":\"m4a\"}",
            &format!(",\"info\":\"{}\"", info.to_string_lossy()),
        );
        assert_eq!(begun(&mut c, 0), vec![1]);
        // the details are there: the run starts at once
        let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"ns\":1000}");
        assert_eq!(s.opt_string("step", ""), "exec");
        assert_eq!(s.opt_string("pid", ""), "ytclip-task-1");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("title", ""), "Real title");
        assert_eq!(v.opt_int("duration", 0), 100);
        assert_eq!(v.opt_string("phase", ""), "phase_starting");
        assert!(v.opt_bool("busy", false));
        assert_eq!(c.0.tasks[0].run.as_ref().map(|r| r.expected).unwrap_or(-1), 6000);

        // progress lines
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[download] Destination: v.mp4\"}");
        assert_eq!(view(&mut c, 1).opt_int("stage", 0), 1);
        c.ok(
            "task.line",
            "{\"id\":1,\"pct\":12.5,\"eta\":40,\"line\":\"[download]  12.5% of 10.00MiB at  2.35MiB/s ETA 00:40\",\"now\":5000}",
        );
        let v = view(&mut c, 1);
        assert_eq!(v.opt_double("pct", 0.0), 12.5);
        assert_eq!(v.opt_long("eta", 0), 40);
        assert_eq!(v.opt_string("speed", ""), "2.35MiB/s");
        assert_eq!(v.opt_long("bps", 0), 2_464_153);
        assert_eq!(v.opt_long("parsedAt", 0), 5000);
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\"}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_double("pct", 0.0), 45.0);
        assert_eq!(v.opt_string("speed", ""), "1.2MiB/s");
        assert_eq!(v.opt_long("bps", 0), 1_258_291);
        assert_eq!(v.opt_long("eta", 0), 4);
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[Merger] Merging formats into \\\"v.mp4\\\"\"}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("phase", ""), "phase_merging");
        assert!(v.opt_bool("post", false));
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[download] 100% of 10.00MiB in 00:03\"}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("phase", ""), "phase_merging");
        assert!(v.opt_bool("post", false));
        assert_eq!(v.opt_double("pct", 0.0), 45.0);

        // the files
        write(&work.join("v.mp4"), "video");
        write(&work.join("v.srt"), "subs");
        assert_eq!(c.value("task.executed", "{\"id\":1}").opt_string("step", ""), "save");
        let plan = c.value("task.savePlan", "{\"id\":1}");
        let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
        assert_eq!(files.len(), 2);
        let video = files.iter().position(|f| f.opt_string("name", "") == "v.mp4").unwrap_or(99);
        let subs = files.iter().position(|f| f.opt_string("name", "") == "v.srt").unwrap_or(99);
        assert_eq!(files[video].opt_string("kind", ""), "video");
        assert_eq!(files[video].opt_string("mime", ""), "video/mp4");
        assert_eq!(files[video].opt_string("rel", ""), "Movies/YtClip");
        assert_eq!(files[video].opt_string("path", ""), work.join("v.mp4").to_string_lossy());
        assert_eq!(files[subs].opt_string("kind", ""), "sub");
        assert_eq!(files[subs].opt_string("mime", ""), "application/x-subrip");
        assert_eq!(files[subs].opt_string("rel", ""), "Download/YtClip");
        assert_eq!(plan.opt_int("primary", -1), video as i32);

        let fx = c.effects(
            "task.saved",
            "{\"id\":1,\"name\":\"v.mp4\",\"uri\":\"content://media/1\",\"mime\":\"video/mp4\",\"now\":1700000000000}",
        );
        let names: Vec<String> = fx.iter().map(|e| e.opt_string("do", "")).collect();
        assert_eq!(names, vec!["pref", "notify", "pref", "pref", "log", "saved"]);
        assert_eq!(fx[0].opt_string("k", ""), "cc");
        assert_eq!(fx[0].opt_string("t", ""), "ss");
        assert_eq!(fx[0].opt_arr("v").map(|v| v.idx_opt_string(0, "")).unwrap_or_default(), "v");
        assert_eq!(fx[1].opt_string("text", ""), "Saved v.mp4");
        assert_eq!(fx[1].opt_string("uri", ""), "content://media/1");
        assert_eq!(fx[1].opt_string("mime", ""), "video/mp4");
        assert_eq!(fx[2].opt_string("k", ""), "history");
        assert!(fx[2].opt_string("v", "").contains("Real title"));
        assert_eq!(fx[3].opt_string("k", ""), "done_ids");
        assert_eq!(fx[3].opt_string("v", ""), "dQw4w9WgXcQ");
        assert!(fx[4].opt_string("text", "").ends_with("  OK  Real title -> v.mp4\n"));
        // the download is gone with its folder
        assert!(c.value("queue.view", "{}").is_empty());
        assert!(!work.exists());
        c.ok("task.finished", "{\"id\":1}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn a_dropped_connection_is_retried_by_itself() {
        let dir = temp("retry");
        let work = dir.join("tasks/w").to_string_lossy().to_string();
        let mut c = core(&dir, "{}");
        add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 100_000), vec![1]);
        to_exec(&mut c, 1);
        let r = c.value("task.fail", "{\"id\":1,\"message\":\"Connection reset by peer\",\"text\":\"x\",\"now\":100000}");
        assert_eq!(r.opt_string("step", ""), "retry");
        assert_eq!(r.opt_long("afterMs", 0), 4200);
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("st", ""), "QUEUED");
        assert_eq!(v.opt_int("attempts", 0), 1);
        assert_eq!(v.opt_string("phase", ""), "Connection lost, retrying (1)");
        assert_eq!(v.opt_long("notBefore", 0), 104_000);
        // not before its time, and not while the coroutine is still busy
        assert_eq!(begun(&mut c, 100_000), Vec::<i32>::new());
        c.ok("task.finished", "{\"id\":1}");
        assert!(!view(&mut c, 1).opt_bool("busy", true));
        assert_eq!(begun(&mut c, 103_999), Vec::<i32>::new());
        assert_eq!(begun(&mut c, 104_000), vec![1]);
        to_exec(&mut c, 1);
        let r = c.value("task.fail", "{\"id\":1,\"message\":\"Read timed out\",\"text\":\"x\",\"now\":104000}");
        assert_eq!(r.opt_string("step", ""), "retry");
        assert_eq!(r.opt_long("afterMs", 0), 8200);
        assert_eq!(view(&mut c, 1).opt_int("attempts", 0), 2);
        c.ok("task.finished", "{\"id\":1}");
        assert_eq!(begun(&mut c, 112_000), vec![1]);
        to_exec(&mut c, 1);
        // the third time it fails
        let r = c.value("task.fail", "{\"id\":1,\"message\":\"Connection reset by peer\",\"text\":\"x\",\"now\":112000}");
        assert_eq!(r.opt_string("step", ""), "failed");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("st", ""), "FAILED");
        assert_eq!(v.opt_string("err", ""), "Connection reset by peer");
        assert_eq!(v.opt_string("errFull", ""), "Connection reset by peer");
        c.ok("task.finished", "{\"id\":1}");

        // another error fails at once; so does a dropped connection when the setting is off
        add(&mut c, 2, "https://youtu.be/y", &work, "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 200_000), vec![2]);
        to_exec(&mut c, 2);
        let r = c.value("task.fail", "{\"id\":2,\"message\":\"HTTP Error 404: Not Found\",\"text\":\"x\",\"now\":200000}");
        assert_eq!(r.opt_string("step", ""), "failed");
        c.ok("task.finished", "{\"id\":2}");
        c.ok("pref", "{\"k\":\"retry\",\"v\":false}");
        c.ok("queue.resume", "{\"id\":2}");
        assert_eq!(begun(&mut c, 200_000), vec![2]);
        to_exec(&mut c, 2);
        let r = c.value("task.fail", "{\"id\":2,\"message\":null,\"text\":\"java.io.IOException: network is unreachable\",\"now\":200000}");
        assert_eq!(r.opt_string("step", ""), "failed");
        let v = view(&mut c, 2);
        assert_eq!(v.opt_string("err", ""), "err_unknown");
        assert_eq!(v.opt_string("errFull", ""), "java.io.IOException: network is unreachable");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_speed_monitor_and_the_switch_to_the_next_client() {
        let dir = temp("monitor");
        let work = dir.join("tasks/w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        let mut c = core(&dir, "{}");
        add(&mut c, 1, "https://youtu.be/x", &work.to_string_lossy(), "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1]);
        to_exec(&mut c, 1);
        let r = c.value("task.monitor", "{\"id\":1,\"ns\":0,\"bytes\":0,\"now\":100000}");
        assert!(!r.opt_bool("stop", true));
        assert!(r.is_null("kill"));
        let r = c.value("task.monitor", "{\"id\":1,\"ns\":2000000000,\"bytes\":2000000,\"now\":100500}");
        assert!(r.is_null("kill"));
        let v = view(&mut c, 1);
        assert_eq!(v.opt_long("bps", 0), 1_000_000);
        assert_eq!(v.opt_string("speed", ""), "976.6 KB/s");
        assert_eq!(v.opt_long("eta", 0), -1);
        // a speed printed by yt-dlp is shown as it is while it is fresh
        c.ok("task.line", "{\"id\":1,\"pct\":50,\"eta\":7,\"line\":\"[download]  50.0% of 2.00MiB at  1.00MiB/s ETA 00:07\",\"now\":101000}");
        let r = c.value("task.monitor", "{\"id\":1,\"ns\":2500000000,\"bytes\":2200000,\"now\":101500}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("speed", ""), "1.00MiB/s");
        assert_eq!(v.opt_long("bps", 0), 1_048_576);
        // no size is known for this download: the monitor has no time to show
        assert_eq!(v.opt_long("eta", 0), -1);
        // cover art / merging write the file: no speed is shown there
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[EmbedThumbnail] Adding thumbnail to \\\"v.mp4\\\"\"}");
        c.value("task.monitor", "{\"id\":1,\"ns\":3000000000,\"bytes\":2300000,\"now\":102000}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_long("bps", -1), 0);
        assert_eq!(v.opt_string("speed", "x"), "");

        // the bytes really written in a work folder
        let other = dir.join("tasks/o");
        std::fs::create_dir_all(&other).unwrap_or_else(|e| panic!("{e}"));
        add(&mut c, 2, "https://youtu.be/y", &other.to_string_lossy(), "{\"h\":720}", ",\"est\":10000000");
        assert_eq!(begun(&mut c, 0), vec![2]);
        to_exec(&mut c, 2);
        write(&other.join("a"), &"x".repeat(100_000));
        let first = directory_bytes(&other.to_string_lossy());
        c.value("task.monitor", "{\"id\":2,\"ns\":0,\"now\":900000}");
        write(&other.join("b"), &"x".repeat(100_000));
        let second = directory_bytes(&other.to_string_lossy());
        let r = c.value("task.monitor", "{\"id\":2,\"ns\":2000000000,\"now\":900500}");
        assert!(r.is_null("kill"));
        let rate = (second - first).max(0) as f64 / 2.0;
        let v = view(&mut c, 2);
        assert_eq!(v.opt_long("bps", -1), rate as i64);
        if second > first {
            assert_eq!(v.opt_long("eta", -2), (10_000_000 - second).max(0) / (rate as i64).max(1));
            assert!(!v.opt_string("speed", "").is_empty());
        }
        // the first download is on the network again
        c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[youtube] x\"}");
        assert!(!view(&mut c, 1).opt_bool("post", true));

        // stuck near 0 for 25 s: the process is stopped and the next client is used
        let mut ns = 10_000_000_000i64;
        let mut bytes = 0i64;
        let mut killed = false;
        for n in 0..100 {
            ns += 1_000_000_000;
            bytes += 4096;
            let r = c.value(
                "task.monitor",
                &format!("{{\"id\":1,\"ns\":{ns},\"bytes\":{bytes},\"now\":{}}}", 1_000_000 + n * 1000),
            );
            if !r.is_null("kill") {
                assert_eq!(r.opt_string("kill", ""), "ytclip-task-1");
                killed = true;
                break;
            }
        }
        assert!(killed);
        let v = view(&mut c, 1);
        assert_eq!(v.opt_int("clientIdx", 0), 1);
        assert_eq!(v.opt_string("phase", ""), "phase_slow_connection");
        // a paused download is not watched
        c.ok("queue.pause", "{\"id\":1}");
        let r = c.value("task.monitor", "{\"id\":1,\"ns\":200000000000}");
        assert!(r.opt_bool("stop", false));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_last_resort_trim() {
        let dir = temp("trim");
        let work = dir.join("tasks/w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        let mut c = core(&dir, "{}");
        add(
            &mut c,
            1,
            "https://youtu.be/x",
            &work.to_string_lossy(),
            "{\"h\":720,\"trim\":true,\"a\":5}",
            ",\"duration\":120",
        );
        assert_eq!(begun(&mut c, 0), vec![1]);
        to_exec(&mut c, 1);
        assert_eq!(c.error("task.trimPlan", "{\"id\":1}"), "err_no_media_for_clip");
        write(&work.join("a.mp4"), &"x".repeat(100));
        write(&work.join("b.m4a"), &"x".repeat(50));
        write(&work.join("c.txt"), &"x".repeat(500));
        let plan = c.value("task.trimPlan", "{\"id\":1}");
        assert_eq!(plan.opt_string("input", ""), work.join("a.mp4").to_string_lossy());
        assert_eq!(plan.opt_string("output", ""), work.join("a.trimmed.mp4").to_string_lossy());
        assert_eq!(plan.opt_long("startUs", 0), 5_000_000);
        assert_eq!(plan.opt_int("requestedEnd", 0), 120);
        assert!(!plan.opt_bool("audio", true));
        assert_eq!(c.value("task.trimEnd", "{\"id\":1,\"knownEnd\":100}").opt_long("endUs", 0), 100_000_000);
        assert_eq!(c.value("task.trimEnd", "{\"id\":1,\"knownEnd\":0}").opt_long("endUs", 0), 120_000_000);
        // a cut that starts behind the end of the media
        add(
            &mut c,
            2,
            "https://youtu.be/y",
            &work.to_string_lossy(),
            "{\"h\":720,\"trim\":true,\"a\":200}",
            ",\"duration\":120",
        );
        assert_eq!(c.error("task.trimEnd", "{\"id\":2,\"knownEnd\":100}"), "err_cannot_trim");
        assert_eq!(c.value("task.trimEnd", "{\"id\":2,\"knownEnd\":300}").opt_long("endUs", 0), 300_000_000);
        write(&work.join("a.trimmed.mp4"), "cut");
        let s = c.value("task.trimmed", &format!("{{\"id\":1,\"input\":\"{}\"}}", work.join("a.mp4").to_string_lossy()));
        assert_eq!(s.opt_string("step", ""), "save");
        assert!(!work.join("a.mp4").exists());
        assert!(work.join("a.trimmed.mp4").exists());
        // only the third attempt cuts
        assert_eq!(c.value("task.executed", "{\"id\":1}").opt_string("step", ""), "save");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn saves_only_what_the_library_takes() {
        let dir = temp("save");
        let work = dir.join("tasks/w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        let mut c = core(&dir, "{\"folder\":\"My Folder!\",\"nohist\":true}");
        add(
            &mut c,
            1,
            "https://youtu.be/x",
            &work.to_string_lossy(),
            "{\"h\":720,\"subLang\":\"en\"}",
            "",
        );
        assert_eq!(begun(&mut c, 0), vec![1]);
        // the download has subtitles but nothing was written
        assert_eq!(c.error("task.savePlan", "{\"id\":1}"), "err_no_subtitles");
        write(&work.join("a.part"), "x");
        write(&work.join("b.ytdl"), "x");
        write(&work.join("c.temp"), "x");
        write(&work.join("d.txt"), "x");
        assert_eq!(c.error("task.savePlan", "{\"id\":1}"), "err_no_output");
        write(&work.join("e.opus"), "x");
        write(&work.join("f.webm"), "x");
        write(&work.join("g.M4A"), "x");
        write(&work.join("h.vtt"), "x");
        let plan = c.value("task.savePlan", "{\"id\":1}");
        let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
        assert_eq!(files.len(), 4);
        let of = |name: &str| files.iter().find(|f| f.opt_string("name", "") == name).cloned().unwrap_or_else(|| panic!("{name}"));
        assert_eq!(of("e.opus").opt_string("kind", ""), "audio");
        assert_eq!(of("e.opus").opt_string("mime", ""), "audio/ogg");
        assert_eq!(of("e.opus").opt_string("rel", ""), "Music/My Folder");
        assert_eq!(of("f.webm").opt_string("kind", ""), "video");
        assert_eq!(of("f.webm").opt_string("mime", ""), "video/webm");
        assert_eq!(of("f.webm").opt_string("rel", ""), "Movies/My Folder");
        assert_eq!(of("g.M4A").opt_string("kind", ""), "audio");
        assert_eq!(of("g.M4A").opt_string("mime", ""), "audio/mp4");
        assert_eq!(of("h.vtt").opt_string("kind", ""), "sub");
        assert_eq!(of("h.vtt").opt_string("mime", ""), "text/vtt");
        assert_eq!(of("h.vtt").opt_string("rel", ""), "Download/My Folder");
        // the last media file in the list is the download itself
        let last_media = files
            .iter()
            .rposition(|f| matches!(f.opt_string("kind", "").as_str(), "video" | "audio"))
            .unwrap_or(99);
        assert_eq!(plan.opt_int("primary", -1), last_media as i32);
        // without a media file the last file of the list is the download itself
        for name in ["e.opus", "f.webm", "g.M4A"] {
            let _ = std::fs::remove_file(work.join(name));
        }
        write(&work.join("i.jpg"), "x");
        let plan = c.value("task.savePlan", "{\"id\":1}");
        let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
        assert_eq!(files.len(), 2);
        assert_eq!(plan.opt_int("primary", -1), (files.len() - 1) as i32);
        // without a history: the notification and the closed-caption list only
        let fx = c.effects("task.saved", "{\"id\":1,\"name\":\"g.M4A\",\"uri\":\"\",\"mime\":\"audio/mp4\"}");
        let names: Vec<String> = fx.iter().map(|e| e.opt_string("do", "")).collect();
        assert_eq!(names, vec!["pref", "notify", "saved"]);
        assert_eq!(fx[0].opt_string("k", ""), "cc");
        assert_eq!(fx[0].opt_arr("v").map(|v| v.idx_opt_string(0, "")).unwrap_or_default(), "g");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_bytes_a_download_is_expected_to_take() {
        let dir = temp("expected");
        let work = dir.join("tasks/w").to_string_lossy().to_string();
        let info = dir.join("files/info.json");
        write(&info, FORMATS);
        let mut c = core(&dir, "{}");
        let extra = format!(",\"info\":\"{}\"", info.to_string_lossy());
        let mut expected = |id: i32, o: &str| -> i64 {
            add(&mut c, id, "https://youtu.be/x", &work, o, &extra);
            assert_eq!(begun(&mut c, 0), vec![id]);
            let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"ns\":0}}"));
            assert_eq!(s.opt_string("step", ""), "exec");
            let expected = c.0.tasks.iter().find(|t| t.id == id).and_then(|t| t.run.as_ref()).map(|r| r.expected).unwrap_or(-1);
            c.ok("task.finished", &format!("{{\"id\":{id}}}"));
            c.ok("queue.cancel", &format!("{{\"id\":{id}}}"));
            expected
        };
        assert_eq!(expected(1, "{\"audio\":true}"), 1000);
        assert_eq!(expected(2, "{\"h\":720}"), 6000);
        assert_eq!(expected(3, "{\"h\":1080}"), 10_000);
        assert_eq!(expected(4, "{\"h\":360}"), 3000);
        assert_eq!(expected(5, "{\"h\":720,\"fid\":\"137\"}"), 10_000);
        assert_eq!(expected(6, "{\"h\":720,\"fid\":\"18\"}"), 3000);
        assert_eq!(expected(7, "{\"h\":720,\"fid\":\"999\"}"), 0);
        // a cut of the video is not sized; the whole video is
        assert_eq!(expected(8, "{\"h\":720,\"trim\":true,\"a\":0,\"bEnd\":50}"), 0);
        assert_eq!(expected(9, "{\"h\":2160}"), 0);
        assert_eq!(expected(10, "{\"h\":720,\"trim\":true,\"a\":0,\"bEnd\":100}"), 6000);
        assert_eq!(expected(11, "{\"h\":720,\"trim\":true,\"a\":0}"), 6000);
        // made while downloading: MP3, and M4A when the video has no M4A stream
        assert_eq!(expected(12, "{\"audio\":true,\"afmt\":\"mp3\",\"abr\":\"128K\"}"), 0);
        // only the subtitles are fetched
        assert_eq!(expected(13, "{\"skipVideo\":true}"), 0);
        // an exact stream of sound is kept as it is
        assert_eq!(expected(14, "{\"audio\":true,\"fid\":\"251\"}"), 2000);

        // a size the details do not give is not estimated from the bitrate and the length; a
        // portrait video is matched by its smaller side
        let portrait = r#"{"title":"T","duration":100,"formats":[
                {"format_id":"140","ext":"m4a","acodec":"mp4a.40.2","vcodec":"none","filesize":1000},
                {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":720,"height":1280,"fps":30,"tbr":800.0}
            ]}"#;
        write(&info, portrait);
        assert_eq!(expected(15, "{\"h\":720}"), 0);
        write(&info, &portrait.replace("\"tbr\":800.0", "\"tbr\":800.0,\"filesize\":7000000"));
        assert_eq!(expected(16, "{\"h\":720}"), 7_001_000);

        // no M4A stream: the M4A file is made from the sound, a video is merged with it as it is
        write(
            &info,
            r#"{"title":"T","duration":100,"formats":[
                {"format_id":"251","ext":"webm","acodec":"opus","vcodec":"none","filesize":2000},
                {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":1280,"height":720,"fps":30,"filesize":5000}
            ]}"#,
        );
        assert_eq!(expected(17, "{\"audio\":true}"), 0);
        assert_eq!(expected(18, "{\"h\":720}"), 7000);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn a_paused_or_removed_download_ends_without_a_trace() {
        let dir = temp("stop");
        let work = dir.join("tasks/w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        let mut c = core(&dir, "{}");
        add(&mut c, 1, "https://youtu.be/x", &work.to_string_lossy(), "{\"h\":720}", "");
        add(&mut c, 2, "https://youtu.be/y", &work.to_string_lossy(), "{\"h\":720}", "");
        assert_eq!(begun(&mut c, 0), vec![1, 2]);
        to_exec(&mut c, 1);
        to_exec(&mut c, 2);
        // paused by the user: the error of the stopped process is not an error of the download
        c.ok("queue.pause", "{\"id\":1}");
        assert_eq!(c.value("task.attemptFailed", "{\"id\":1,\"message\":\"x\",\"text\":\"x\",\"killed\":true}").opt_string("step", ""), "fail");
        assert_eq!(c.value("task.fail", "{\"id\":1,\"message\":\"x\",\"text\":\"x\"}"), Json::Null);
        c.ok("task.finished", "{\"id\":1}");
        let v = view(&mut c, 1);
        assert_eq!(v.opt_string("st", ""), "PAUSED");
        assert!(!v.opt_bool("busy", true));
        assert_eq!(v.opt_string("err", "x"), "");
        // removed by the user
        c.ok("queue.cancel", "{\"id\":2}");
        assert_eq!(c.value("task.attemptFailed", "{\"id\":2,\"message\":\"x\",\"text\":\"x\",\"killed\":true}").opt_string("step", ""), "fail");
        assert_eq!(c.value("task.fail", "{\"id\":2,\"message\":\"x\",\"text\":\"x\"}"), Json::Null);
        c.ok("task.finished", "{\"id\":2}");
        assert_eq!(c.value("queue.view", "{}").len(), 1);
        assert!(!work.exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn a_connection_error_is_told_by_its_message() {
        assert!(NET_RE.is_match("Connection reset by peer"));
        assert!(NET_RE.is_match("read timed out"));
        assert!(NET_RE.is_match("HTTP Error 503: Service Unavailable"));
        assert!(NET_RE.is_match("Temporary failure in name resolution"));
        assert!(NET_RE.is_match("network is unreachable"));
        assert!(NET_RE.is_match("unexpected EOF while reading"));
        assert!(!NET_RE.is_match("HTTP Error 404: Not Found"));
        assert!(!NET_RE.is_match("Video unavailable"));
        assert!(!NET_RE.is_match(""));
        assert!(!NET_RE.is_match("stopped"));
    }
}
