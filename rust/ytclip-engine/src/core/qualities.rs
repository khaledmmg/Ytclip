//! The quality list of the download sheet: which rows a video gets and how large each download
//! is. The rows are data; the sheet gives them their titles in the user's language.
//!
//! A size is exact or unknown: a stream the source does not size has size 0, and so has every
//! download made of it. Nothing here estimates a size.

use crate::core::jsonx::{self as jx, Json};
use crate::core::{put_pair, Core};
use crate::port;

/// One stream a video offers, as read from yt-dlp's format list (or from the player API's list).
/// `size` is what the source reports for the stream, or 0 when it does not size it.
pub(crate) struct Stream {
    pub(crate) id: String,
    pub(crate) w: i32,
    pub(crate) h: i32,
    pub(crate) fps: i32,
    pub(crate) vcodec: String,
    pub(crate) acodec: String,
    pub(crate) ext: String,
    pub(crate) size: i64,
    pub(crate) tbr: i32,
    pub(crate) protocol: String,
    pub(crate) premium: bool,
}

impl Stream {
    pub(crate) fn has_video(&self) -> bool {
        !self.vcodec.is_empty()
    }
    pub(crate) fn has_audio(&self) -> bool {
        !self.acodec.is_empty()
    }
    /// Smallest side: a portrait video is judged by its width.
    pub(crate) fn res(&self) -> i32 {
        if self.w > 0 && self.h > 0 {
            self.w.min(self.h)
        } else {
            self.h
        }
    }
    pub(crate) fn hls(&self) -> bool {
        self.protocol.contains("m3u8")
    }
}

/// Reads the format list. Entries that cannot be downloaded (storyboards, entries without an id,
/// entries that are neither video nor audio) are left out.
pub(crate) fn streams(formats: Option<&Json>) -> Result<Vec<Stream>, String> {
    let Some(list) = formats.filter(|f| f.is_arr()) else {
        return Ok(Vec::new());
    };
    let mut out: Vec<Stream> = Vec::new();
    for o in list.items() {
        if !o.is_obj() {
            continue;
        }
        let mut id = o.opt_string("format_id", "");
        if id.is_empty() {
            id = o.opt_string("itag", "");
        }
        if id.is_empty() {
            continue;
        }
        let ext = o.opt_string("ext", "");
        let tbr = o.opt_double("tbr", 0.0);
        let row = port::q_stream(
            ext.clone(),
            o.opt_string("vcodec", ""),
            o.opt_string("acodec", ""),
            o.opt_long("filesize", 0),
            o.opt_string("format_note", ""),
        )?;
        if row.is_empty() {
            continue;
        }
        out.push(Stream {
            id,
            w: o.opt_int("width", 0),
            h: o.opt_int("height", 0),
            fps: o.opt_int("fps", 0),
            vcodec: row[0].clone(),
            acodec: row[1].clone(),
            ext,
            size: row[2].parse::<i64>().unwrap_or(0),
            tbr: tbr as i32,
            protocol: o.opt_string("protocol", ""),
            premium: row[3] == "true",
        });
    }
    Ok(out)
}

/// The audio stream a download takes: M4A when the video has one, otherwise the highest bitrate;
/// its exact size, or 0 when the source does not size it.
pub(crate) fn audio_bytes(audios: &[&Stream]) -> Result<i64, String> {
    port::q_audio_size(
        audios.iter().map(|s| s.ext.clone()).collect(),
        audios.iter().map(|s| i64::from(s.tbr)).collect(),
        audios.iter().map(|s| s.size).collect(),
        audios.iter().map(|s| s.protocol.clone()).collect(),
    )
}

/// The size of the M4A file: the M4A stream as it is. A video without an M4A stream has its sound
/// converted while downloading: the size of the file is not known before that.
pub(crate) fn m4a_bytes(audios: &[&Stream]) -> Result<i64, String> {
    if audios.iter().any(|s| s.ext == "m4a") {
        audio_bytes(audios)
    } else {
        Ok(0)
    }
}

/// Index in `videos` of the stream a standard height stands for (see `qPick`), or -1.
pub(crate) fn pick_at(videos: &[&Stream], h: i64) -> Result<i64, String> {
    port::q_pick(
        videos.iter().map(|s| i64::from(s.res())).collect(),
        videos.iter().map(|s| i64::from(s.fps)).collect(),
        videos.iter().map(|s| s.vcodec.clone()).collect(),
        videos.iter().map(|s| s.size).collect(),
        h,
    )
}

/// The size of a download made of `video` and, when it carries no sound of its own, the best audio
/// stream (`audio` bytes): exact, or 0 when the source does not size one of the two.
pub(crate) fn download_size(video: Option<&Stream>, audio: i64) -> i64 {
    match video {
        Some(s) if s.size > 0 => {
            if s.has_audio() {
                s.size
            } else if audio > 0 {
                s.size + audio
            } else {
                0
            }
        }
        _ => 0,
    }
}

/// One piece of a title or of the details under it; `loc` marks the numbers that are written
/// with the digits of the device's locale.
fn part(text: String, loc: bool) -> Json {
    jx::obj(vec![("x", jx::s(text)), ("loc", jx::b(loc))])
}

/// A bitrate as a piece of a title: only one with a decimal point is written in the locale.
fn bitrate_part(kbps: i64) -> Result<Json, String> {
    let text = port::q_bitrate(kbps)?;
    let loc = text.contains('.');
    Ok(part(text, loc))
}

/// A standard row of the list. `t` is the kind of the row: `video` (a standard height) or
/// `audio` (M4A, MP3 128K, MP3 320K).
fn std_row(kind: &str, key: String, audio: bool, h: i32, size: i64, afmt: &str, abr: &str) -> Json {
    jx::obj(vec![
        ("k", jx::s(key)),
        ("t", jx::s(kind)),
        ("audio", jx::b(audio)),
        ("h", jx::i(h)),
        ("size", jx::l(size)),
        ("afmt", jx::s(afmt)),
        ("abr", jx::s(abr)),
        ("fid", jx::s("")),
        ("fa", jx::b(false)),
    ])
}

/// A row for one exact stream of the video: `fid` is its id, `fa` whether it already carries
/// sound, `title` and `details` are the pieces the sheet joins.
#[allow(clippy::too_many_arguments)]
fn stream_row(key: String, audio: bool, h: i32, size: i64, afmt: &str, fid: &str, fa: bool, title: Vec<Json>, details: Vec<Json>) -> Json {
    jx::obj(vec![
        ("k", jx::s(key)),
        ("t", jx::s("stream")),
        ("audio", jx::b(audio)),
        ("h", jx::i(h)),
        ("size", jx::l(size)),
        ("afmt", jx::s(afmt)),
        ("abr", jx::s("")),
        ("fid", jx::s(fid)),
        ("fa", jx::b(fa)),
        ("title", Json::Arr(title)),
        ("details", Json::Arr(details)),
    ])
}

/// The rows of the quality list for a format list:
///
/// * `k` is the key of the row, `audio` whether it is sound only, `h` the height (the smallest
///   side of a stream), `size` the exact number of bytes the download has (0 when the source does
///   not size one of its streams), `afmt`/`abr` the audio format and bitrate, `fid` the id of an
///   exact stream and `fa` whether that stream already carries sound;
/// * `title` and `details` of a stream row are lists of parts for the sheet to join.
///
/// With the height of every video stream in `fmtH`, by the key of its row.
pub(crate) fn quality_rows(formats: Option<&Json>) -> Result<Json, String> {
    let all = streams(formats)?;
    let videos: Vec<&Stream> = all.iter().filter(|s| s.has_video()).collect();
    let audios: Vec<&Stream> = all.iter().filter(|s| s.has_audio() && !s.has_video()).collect();
    // Streaming (m3u8) and "Premium" variants are not what a standard row downloads: they are
    // left out of its size.
    let mut clean: Vec<&Stream> = videos.iter().copied().filter(|s| !s.hls() && !s.premium).collect();
    if clean.is_empty() {
        clean = videos.clone();
    }
    let res_of = |list: &[&Stream]| list.iter().map(|s| i64::from(s.res())).collect::<Vec<i64>>();
    let fps_of = |list: &[&Stream]| list.iter().map(|s| i64::from(s.fps)).collect::<Vec<i64>>();
    let size_of = |list: &[&Stream]| list.iter().map(|s| s.size).collect::<Vec<i64>>();
    let audio_size = audio_bytes(audios.as_slice())?;

    let mut rows: Vec<Json> = Vec::new();
    let heights: Vec<i64> = if clean.is_empty() {
        vec![144, 240, 360, 480, 720, 1080]
    } else {
        port::q_heights(res_of(clean.as_slice()))?
    };
    for h in heights {
        let picked = pick_at(clean.as_slice(), h)?;
        let best = if picked < 0 { None } else { clean.get(picked as usize).copied() };
        rows.push(std_row("video", format!("v{h}"), false, h as i32, download_size(best, audio_size), "m4a", ""));
    }
    rows.push(std_row("audio", "a_m4a".to_string(), true, 0, m4a_bytes(audios.as_slice())?, "m4a", ""));
    // MP3 is made from the sound while downloading: its size is not known before that
    rows.push(std_row("audio", "a_mp3_128".to_string(), true, 0, 0, "mp3", "128K"));
    rows.push(std_row("audio", "a_mp3_320".to_string(), true, 0, 0, "mp3", "320K"));

    // Every stream the video really has, so any quality can be chosen.
    let order = port::q_order_videos(
        res_of(videos.as_slice()),
        fps_of(videos.as_slice()),
        videos.iter().map(|s| i64::from(s.tbr)).collect(),
    )?;
    for at in order {
        let Some(s) = videos.get(at as usize).copied() else {
            continue;
        };
        let mut details: Vec<Json> = vec![part(port::q_codec_name(s.vcodec.clone())?, false)];
        if s.has_audio() {
            details.push(part(port::q_codec_name(s.acodec.clone())?, false));
        }
        if s.tbr > 0 {
            details.push(bitrate_part(i64::from(s.tbr))?);
        }
        if s.hls() {
            details.push(part("HLS".to_string(), false));
        }
        if s.premium {
            details.push(part("Premium".to_string(), false));
        }
        details.push(part(format!("#{}", s.id), false));
        let title = vec![part(port::q_resolution(i64::from(s.res()), i64::from(s.fps))?, false)];
        rows.push(stream_row(
            format!("f{}", s.id),
            false,
            s.res(),
            download_size(Some(s), audio_size),
            "m4a",
            &s.id,
            s.has_audio(),
            title,
            details,
        ));
    }
    let order = port::q_order_audios(audios.iter().map(|s| i64::from(s.tbr)).collect(), size_of(audios.as_slice()))?;
    for at in order {
        let Some(s) = audios.get(at as usize).copied() else {
            continue;
        };
        let mut details: Vec<Json> = Vec::new();
        if s.hls() {
            details.push(part("HLS".to_string(), false));
        }
        if s.premium {
            details.push(part("Premium".to_string(), false));
        }
        details.push(part(format!("#{}", s.id), false));
        let afmt = port::q_audio_format(s.ext.clone(), s.acodec.clone())?;
        let title = vec![part(port::q_codec_name(s.acodec.clone())?, false), bitrate_part(i64::from(s.tbr))?];
        rows.push(stream_row(format!("f{}", s.id), true, 0, s.size, &afmt, &s.id, true, title, details));
    }

    // The height of every video stream, by its key.
    let mut heights_of: Vec<(String, Json)> = Vec::new();
    for s in &videos {
        put_pair(&mut heights_of, &format!("f{}", s.id), jx::i(s.res()));
    }
    Ok(jx::obj(vec![("rows", Json::Arr(rows)), ("fmtH", Json::Obj(heights_of))]))
}

impl Core {
    pub(crate) fn q_list_cmd(&mut self, a: &Json) -> Result<Json, String> {
        quality_rows(a.get("formats"))
    }

    /// Picks the offered quality closest to `key`, matching `DownloadSheet.qualityKeyFor` / `bestVideoKey`.
    pub(crate) fn q_select_cmd(&self, a: &Json) -> Result<Json, String> {
        let key = a.opt_string("key", "");
        let opts = a.opt_arr("opts").map(|o| o.items()).unwrap_or(&[]);
        if opts.iter().any(|o| o.opt_string("key", "") == key) {
            return Ok(jx::s(key));
        }
        let best_video = || -> String {
            opts.iter()
                .rev()
                .find(|o| !o.opt_bool("audio", false) && o.opt_string("fid", "").is_empty())
                .or_else(|| opts.first())
                .map(|o| o.opt_string("key", ""))
                .unwrap_or_default()
        };
        let target_h: Option<i32> = if key.starts_with('f') {
            a.opt_obj("fmtH")
                .and_then(|m| m.get(&key))
                .and_then(Json::to_integer)
        } else {
            key.strip_prefix('v').and_then(|s| s.parse::<i32>().ok())
        };
        let Some(h) = target_h else {
            return Ok(jx::s(best_video()));
        };
        let mut hs: Vec<i32> = opts
            .iter()
            .filter(|o| !o.opt_bool("audio", false) && o.opt_string("fid", "").is_empty())
            .map(|o| o.opt_int("h", 0))
            .collect();
        hs.sort_unstable();
        let chosen = hs
            .iter()
            .copied()
            .filter(|&v| v <= h)
            .max()
            .or_else(|| hs.iter().copied().min())
            .unwrap_or(360);
        Ok(jx::s(format!("v{chosen}")))
    }

    /// Computes clip fraction and whether the download takes a whole unmodified file.
    pub(crate) fn q_clip_fraction_cmd(&self, a: &Json) -> Result<Json, String> {
        let trim = a.opt_bool("trim", false);
        let duration = a.opt_int("duration", 0);
        let sel_start = a.opt_int("selStart", 0);
        let sel_end = a.opt_int("selEnd", 0);
        let extras_only = a.opt_bool("extrasOnly", false);
        let subs = a.opt_bool("subs", false);

        let fraction = if !trim || duration <= 1 {
            1.0
        } else {
            let end = if sel_end > 0 { sel_end } else { duration };
            ((end - sel_start).max(1) as f64) / (duration as f64)
        };
        let whole = !trim && fraction >= 0.999 && !(extras_only && subs);
        Ok(jx::obj(vec![
            ("fraction", Json::Double(fraction)),
            ("whole", jx::b(whole)),
        ]))
    }

    /// Returns the direct YouTube thumbnail URL for `link`, or empty string if not a YouTube video.
    pub(crate) fn meta_thumb_cmd(&self, a: &Json) -> Result<Json, String> {
        let link = a.opt_string("link", "");
        let id = port::meta_video_id(link)?;
        if id.is_empty() {
            Ok(jx::s(""))
        } else {
            Ok(jx::s(format!("https://i.ytimg.com/vi/{id}/hqdefault.jpg")))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    #[allow(clippy::too_many_arguments)]
    fn format(id: &str, ext: &str, vcodec: &str, acodec: &str, w: i32, h: i32, fps: i32, size: i64, tbr: f64) -> Json {
        jx::obj(vec![
            ("format_id", jx::s(id)),
            ("ext", jx::s(ext)),
            ("vcodec", jx::s(vcodec)),
            ("acodec", jx::s(acodec)),
            ("width", jx::i(w)),
            ("height", jx::i(h)),
            ("fps", jx::i(fps)),
            ("filesize", jx::l(size)),
            ("tbr", jx::d(tbr)),
            ("protocol", jx::s("https")),
        ])
    }

    fn rows_of(formats: Json) -> Json {
        let args = jx::obj(vec![("formats", formats)]).to_compact().unwrap_or_default();
        TestCore::new().value("q.list", &args)
    }

    fn keys(out: &Json) -> Vec<String> {
        out.get_arr("rows")
            .map(|rows| rows.items().iter().map(|r| r.opt_string("k", "")).collect::<Vec<String>>())
            .unwrap_or_default()
    }

    fn row_of<'a>(out: &'a Json, key: &str) -> &'a Json {
        let rows = out.get_arr("rows").unwrap_or_else(|e| panic!("{e}"));
        rows.items()
            .iter()
            .find(|r| r.opt_string("k", "") == key)
            .unwrap_or_else(|| panic!("no row {key}"))
    }

    fn parts(v: &Json) -> Vec<String> {
        v.items().iter().map(|p| p.opt_string("x", "")).collect()
    }

    #[test]
    fn lists_the_heights_the_streams_and_the_audio() {
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1.640028", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("248", "webm", "vp9", "none", 1920, 1080, 60, 90_000_000, 0.0),
            format("18", "mp4", "avc1.42001E", "mp4a.40.2", 640, 360, 30, 20_000_000, 0.0),
            format("140", "m4a", "none", "mp4a.40.2", 0, 0, 0, 5_000_000, 128.0),
            format("251", "webm", "none", "opus", 0, 0, 0, 6_000_000, 160.0),
            format("sb0", "mhtml", "images", "none", 160, 90, 0, 0, 0.0),
            Json::Null,
        ]);
        let out = rows_of(formats);
        assert_eq!(
            keys(&out),
            vec!["v360", "v1080", "a_m4a", "a_mp3_128", "a_mp3_320", "f248", "f137", "f18", "f251", "f140"]
        );
        assert_eq!(row_of(&out, "v360").opt_long("size", 0), 20_000_000);
        assert_eq!(row_of(&out, "v1080").opt_long("size", 0), 105_000_000);
        assert_eq!(row_of(&out, "v1080").opt_int("h", 0), 1080);
        assert!(!row_of(&out, "v1080").opt_bool("audio", true));
        assert_eq!(row_of(&out, "v1080").opt_string("afmt", ""), "m4a");
        assert_eq!(row_of(&out, "v1080").opt_string("fid", "x"), "");
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", 0), 5_000_000);
        assert!(row_of(&out, "a_m4a").opt_bool("audio", false));
        // MP3 is made while downloading: no size before that
        assert_eq!(row_of(&out, "a_mp3_128").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "a_mp3_128").opt_string("abr", ""), "128K");
        assert_eq!(row_of(&out, "a_mp3_320").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "a_mp3_320").opt_string("abr", ""), "320K");

        let f248 = row_of(&out, "f248");
        assert_eq!(f248.opt_int("h", 0), 1080);
        assert_eq!(f248.opt_long("size", 0), 95_000_000);
        assert_eq!(f248.opt_string("fid", ""), "248");
        assert!(!f248.opt_bool("fa", true));
        assert!(!f248.opt_bool("audio", true));
        assert_eq!(parts(f248.get_arr("title").unwrap()), vec!["1080p60"]);
        assert_eq!(parts(f248.get_arr("details").unwrap()), vec!["VP9", "#248"]);

        let f18 = row_of(&out, "f18");
        assert!(f18.opt_bool("fa", false));
        assert_eq!(f18.opt_long("size", 0), 20_000_000);
        assert_eq!(parts(f18.get_arr("details").unwrap()), vec!["H.264", "AAC", "#18"]);

        let f251 = row_of(&out, "f251");
        assert!(f251.opt_bool("audio", false));
        assert_eq!(f251.opt_string("afmt", ""), "opus");
        assert_eq!(f251.opt_long("size", 0), 6_000_000);
        assert_eq!(parts(f251.get_arr("title").unwrap()), vec!["Opus", "160 kbps"]);
        assert!(!f251.get_arr("title").unwrap().at(1).unwrap().opt_bool("loc", true));
        assert_eq!(parts(f251.get_arr("details").unwrap()), vec!["#251"]);

        let f140 = row_of(&out, "f140");
        assert_eq!(f140.opt_string("afmt", ""), "m4a");
        assert_eq!(parts(f140.get_arr("title").unwrap()), vec!["AAC", "128 kbps"]);

        let fmt_h = out.get_obj("fmtH").unwrap();
        assert_eq!(fmt_h.len(), 3);
        assert_eq!(fmt_h.opt_int("f137", 0), 1080);
        assert_eq!(fmt_h.opt_int("f248", 0), 1080);
        assert_eq!(fmt_h.opt_int("f18", 0), 360);
    }

    #[test]
    fn a_default_list_while_nothing_is_known() {
        let out = rows_of(Json::Null);
        assert_eq!(
            keys(&out),
            vec!["v144", "v240", "v360", "v480", "v720", "v1080", "a_m4a", "a_mp3_128", "a_mp3_320"]
        );
        assert_eq!(row_of(&out, "v720").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", -1), 0);
        assert_eq!(out.get_obj("fmtH").unwrap().len(), 0);
    }

    #[test]
    fn a_portrait_video_is_judged_by_its_width() {
        let formats = jx::arr(vec![
            format("1", "mp4", "avc1", "none", 1080, 1920, 30, 50_000_000, 0.0),
            format("2", "mp4", "avc1", "none", 360, 640, 30, 10_000_000, 0.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(keys(&out), vec!["v360", "v1080", "a_m4a", "a_mp3_128", "a_mp3_320", "f1", "f2"]);
        assert_eq!(row_of(&out, "f1").opt_int("h", 0), 1080);
        assert_eq!(row_of(&out, "f2").opt_int("h", 0), 360);
    }

    #[test]
    fn hls_and_premium_streams_do_not_set_the_size_of_a_height() {
        let premium = jx::obj(vec![
            ("format_id", jx::s("p")),
            ("ext", jx::s("mp4")),
            ("vcodec", jx::s("avc1")),
            ("acodec", jx::s("none")),
            ("width", jx::i(1920)),
            ("height", jx::i(1080)),
            ("fps", jx::i(30)),
            ("filesize", jx::l(500_000_000)),
            ("protocol", jx::s("m3u8")),
            ("format_note", jx::s("1080p Premium")),
        ]);
        let formats = jx::arr(vec![
            premium,
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 5_000_000, 128.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "v1080").opt_long("size", 0), 105_000_000);
        let p = row_of(&out, "fp");
        assert_eq!(parts(p.get_arr("details").unwrap()), vec!["H.264", "HLS", "Premium", "#p"]);
        assert_eq!(p.opt_long("size", 0), 505_000_000);
    }

    #[test]
    fn an_exact_size_is_shown_as_it_is() {
        // a size read from the source is never cut or scaled
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 900_000_000, 4000.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 5_000_000, 128.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "v1080").opt_long("size", 0), 905_000_000);
        assert_eq!(row_of(&out, "f137").opt_long("size", 0), 905_000_000);
    }

    #[test]
    fn a_size_the_source_does_not_give_stays_unknown() {
        // a bitrate and a length are not a size
        let f = jx::obj(vec![
            ("format_id", jx::s("137")),
            ("ext", jx::s("mp4")),
            ("vcodec", jx::s("avc1")),
            ("acodec", jx::s("none")),
            ("width", jx::i(1920)),
            ("height", jx::i(1080)),
            ("fps", jx::i(30)),
            ("tbr", jx::d(4000.0)),
        ]);
        let out = rows_of(jx::arr(vec![f]));
        assert_eq!(row_of(&out, "v1080").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "f137").opt_long("size", -1), 0);
        // an approximate size is not an exact one either
        let approx = jx::obj(vec![
            ("format_id", jx::s("137")),
            ("ext", jx::s("mp4")),
            ("vcodec", jx::s("avc1")),
            ("acodec", jx::s("none")),
            ("width", jx::i(1920)),
            ("height", jx::i(1080)),
            ("fps", jx::i(30)),
            ("filesize_approx", jx::l(50_000_000)),
            ("tbr", jx::d(4000.0)),
        ]);
        let out = rows_of(jx::arr(vec![approx]));
        assert_eq!(row_of(&out, "v1080").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "f137").opt_long("size", -1), 0);
    }

    #[test]
    fn a_row_is_unknown_when_one_of_its_streams_is_not_sized() {
        // the sound has no size: so has nothing the sound is added to
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 0, 128.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "v1080").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "f137").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", -1), 0);
        // the picture has no size, the sound has one
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 0, 4000.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 5_000_000, 128.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "v1080").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "f137").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", 0), 5_000_000);
        // a stream that carries its own sound needs nothing else
        let formats = jx::arr(vec![format("18", "mp4", "avc1", "mp4a", 640, 360, 30, 20_000_000, 0.0)]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "v360").opt_long("size", 0), 20_000_000);
        assert_eq!(row_of(&out, "f18").opt_long("size", 0), 20_000_000);
    }

    #[test]
    fn the_audio_stream_is_the_highest_bitrate_m4a() {
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 4_000_000, 128.0),
            format("251", "webm", "none", "opus", 0, 0, 0, 9_000_000, 160.0),
            format("141", "m4a", "none", "mp4a", 0, 0, 0, 6_000_000, 256.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", 0), 6_000_000);
        assert_eq!(row_of(&out, "v1080").opt_long("size", 0), 106_000_000);
        // no M4A stream: the sound is converted while downloading, so the M4A file's size is not
        // known; a video is merged with that sound as it is
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("251", "webm", "none", "opus", 0, 0, 0, 9_000_000, 160.0),
            format("250", "webm", "none", "opus", 0, 0, 0, 7_000_000, 128.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "v1080").opt_long("size", 0), 109_000_000);
        assert_eq!(row_of(&out, "f251").opt_long("size", 0), 9_000_000);
        // the stream the download takes is not sized: a smaller one is not its size
        let formats = jx::arr(vec![
            format("137", "mp4", "avc1", "none", 1920, 1080, 30, 100_000_000, 0.0),
            format("140", "m4a", "none", "mp4a", 0, 0, 0, 4_000_000, 128.0),
            format("141", "m4a", "none", "mp4a", 0, 0, 0, 0, 256.0),
        ]);
        let out = rows_of(formats);
        assert_eq!(row_of(&out, "a_m4a").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "v1080").opt_long("size", -1), 0);
        assert_eq!(row_of(&out, "f140").opt_long("size", 0), 4_000_000);
    }

    #[test]
    fn a_bitrate_with_a_point_is_written_in_the_locale() {
        let formats = jx::arr(vec![format("140", "m4a", "none", "mp4a.40.2", 0, 0, 0, 30_000_000, 2600.0)]);
        let out = rows_of(formats);
        let title = row_of(&out, "f140").get_arr("title").unwrap();
        assert_eq!(parts(title), vec!["AAC", "2.6 Mbps"]);
        assert!(title.at(1).unwrap().opt_bool("loc", false));
        assert!(!title.at(0).unwrap().opt_bool("loc", true));
    }

    #[test]
    fn q_select_picks_exact_or_closest_standard_video() {
        let mut c = TestCore::new();
        let opts = r#"[
            {"key":"v360","audio":false,"fid":"","h":360},
            {"key":"v720","audio":false,"fid":"","h":720},
            {"key":"v1080","audio":false,"fid":"","h":1080},
            {"key":"a_m4a","audio":true,"fid":"","h":0},
            {"key":"f137","audio":false,"fid":"137","h":1080}
        ]"#;
        let call = |c: &mut TestCore, key: &str, fmt_h: &str| {
            let args = format!(r#"{{"key":"{key}","opts":{opts},"fmtH":{fmt_h}}}"#);
            match c.value("q.select", &args) {
                Json::Str(s) => s,
                _ => String::new(),
            }
        };
        assert_eq!(call(&mut c, "a_m4a", "{}"), "a_m4a");
        assert_eq!(call(&mut c, "v480", "{}"), "v360");
        assert_eq!(call(&mut c, "v2160", "{}"), "v1080");
        assert_eq!(call(&mut c, "v144", "{}"), "v360");
        assert_eq!(call(&mut c, "f999", r#"{"f999":720}"#), "v720");
        assert_eq!(call(&mut c, "unknown", "{}"), "v1080");
    }

    #[test]
    fn q_clip_fraction_and_whole_file_rules() {
        let mut c = TestCore::new();
        let full = c.value("q.clipFraction", r#"{"trim":false,"duration":120,"selStart":10,"selEnd":50,"extrasOnly":false,"subs":false}"#);
        assert_eq!(full.opt_bool("whole", false), true);
        let cut = c.value("q.clipFraction", r#"{"trim":true,"duration":100,"selStart":20,"selEnd":45,"extrasOnly":false,"subs":false}"#);
        assert_eq!(cut.opt_bool("whole", true), false);
        assert!((cut.get("fraction").and_then(Json::to_double).unwrap_or(0.0) - 0.25).abs() < 1e-6);
        let subs_only = c.value("q.clipFraction", r#"{"trim":false,"duration":100,"selStart":0,"selEnd":0,"extrasOnly":true,"subs":true}"#);
        assert_eq!(subs_only.opt_bool("whole", true), false);
    }

    #[test]
    fn meta_thumb_builds_youtube_hqdefault_url() {
        let mut c = TestCore::new();
        let yt = c.value("meta.thumb", r#"{"link":"https://youtu.be/dQw4w9WgXcQ"}"#);
        assert_eq!(yt, jx::s("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"));
        let other = c.value("meta.thumb", r#"{"link":"https://example.com/video"}"#);
        assert_eq!(other, jx::s(""));
    }
}
