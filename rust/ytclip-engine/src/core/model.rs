//! The data of a download: its options, the task itself and the details of a video.

use crate::core::jsonx::{self as jx, Json};

/// The state of a task in the queue.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(crate) enum St {
    Queued,
    Running,
    Paused,
    Failed,
}

impl St {
    pub(crate) fn name(self) -> &'static str {
        match self {
            St::Queued => "QUEUED",
            St::Running => "RUNNING",
            St::Paused => "PAUSED",
            St::Failed => "FAILED",
        }
    }

    /// `St.valueOf(name)`, with anything unknown taken as queued.
    pub(crate) fn from_name(name: &str) -> St {
        match name {
            "RUNNING" => St::Running,
            "PAUSED" => St::Paused,
            "FAILED" => St::Failed,
            _ => St::Queued,
        }
    }
}

/// What the user chose for one download.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Opts {
    pub(crate) audio: bool,
    pub(crate) h: i32,
    pub(crate) trim: bool,
    pub(crate) a: i32,
    pub(crate) b_end: i32,
    pub(crate) accurate: bool,
    pub(crate) sub_lang: Option<String>,
    pub(crate) embed_subs: bool,
    pub(crate) thumb: bool,
    pub(crate) skip_video: bool,
    pub(crate) sponsor: bool,
    pub(crate) afmt: String,
    pub(crate) abr: String,
    pub(crate) name: String,
    pub(crate) fid: String,
    pub(crate) fid_audio: bool,
}

impl Opts {
    pub(crate) fn to_json(&self) -> Json {
        jx::obj(vec![
            ("audio", jx::b(self.audio)),
            ("h", jx::i(self.h)),
            ("trim", jx::b(self.trim)),
            ("a", jx::i(self.a)),
            ("bEnd", jx::i(self.b_end)),
            ("accurate", jx::b(self.accurate)),
            ("subLang", jx::opt(self.sub_lang.clone())),
            ("embedSubs", jx::b(self.embed_subs)),
            ("thumb", jx::b(self.thumb)),
            ("skipVideo", jx::b(self.skip_video)),
            ("sponsor", jx::b(self.sponsor)),
            ("afmt", jx::s(self.afmt.clone())),
            ("abr", jx::s(self.abr.clone())),
            ("name", jx::s(self.name.clone())),
            ("fid", jx::s(self.fid.clone())),
            ("fidAudio", jx::b(self.fid_audio)),
        ])
    }

    pub(crate) fn from_json(o: &Json) -> Opts {
        let sub_lang = if o.is_null("subLang") {
            None
        } else {
            let text = o.opt_string("subLang", "");
            if text.is_empty() {
                None
            } else {
                Some(text)
            }
        };
        Opts {
            audio: o.opt_bool("audio", false),
            h: o.opt_int("h", 0),
            trim: o.opt_bool("trim", false),
            a: o.opt_int("a", 0),
            b_end: o.opt_int("bEnd", 0),
            accurate: o.opt_bool("accurate", false),
            sub_lang,
            embed_subs: o.opt_bool("embedSubs", false),
            thumb: o.opt_bool("thumb", true),
            skip_video: o.opt_bool("skipVideo", false),
            sponsor: o.opt_bool("sponsor", false),
            afmt: o.opt_string("afmt", "m4a"),
            abr: o.opt_string("abr", ""),
            name: o.opt_string("name", ""),
            fid: o.opt_string("fid", ""),
            fid_audio: o.opt_bool("fidAudio", false),
        }
    }
}

/// The fields of a format of yt-dlp's format list the app reads.
const FORMAT_FIELDS: [&str; 13] = [
    "format_id",
    "itag",
    "ext",
    "vcodec",
    "acodec",
    "filesize",
    "filesize_approx",
    "tbr",
    "width",
    "height",
    "fps",
    "protocol",
    "format_note",
];

/// What the app keeps of a video's details: the title, the length, the thumbnail and the fields
/// of every format it may look at.
#[derive(Clone, Default)]
pub(crate) struct InfoData {
    pub(crate) title: String,
    pub(crate) duration: i32,
    pub(crate) thumbnail: String,
    pub(crate) formats: Vec<Json>,
}

impl InfoData {
    pub(crate) fn from_json(j: &Json) -> InfoData {
        let formats = match j.opt_arr("formats") {
            Some(list) => list
                .items()
                .iter()
                .filter(|f| f.is_obj())
                .map(|f| {
                    let mut pairs: Vec<(String, Json)> = Vec::new();
                    for name in FORMAT_FIELDS {
                        if let Some(value) = f.get(name) {
                            pairs.push((name.to_string(), value.clone()));
                        }
                    }
                    Json::Obj(pairs)
                })
                .collect(),
            None => Vec::new(),
        };
        InfoData {
            title: j.opt_string("title", ""),
            duration: j.opt_int("duration", 0),
            thumbnail: j.opt_string("thumbnail", ""),
            formats,
        }
    }

    pub(crate) fn to_json(&self) -> Json {
        jx::obj(vec![
            ("title", jx::s(self.title.clone())),
            ("duration", jx::i(self.duration)),
            ("thumbnail", jx::s(self.thumbnail.clone())),
            ("formats", Json::Arr(self.formats.clone())),
        ])
    }
}

/// Where a task is in its run: the Kotlin side asks for the next step and carries it out.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(crate) enum Step {
    /// Not running.
    Idle,
    /// Begun: the Wi-Fi check comes first.
    Wifi,
    /// Waiting for the schedule window or an unmetered network.
    Wait,
    /// Waiting for the details of the video.
    Info,
    /// The run is set up: the details are read and what an attempt needs is known.
    Start,
    /// An attempt is about to be built.
    Attempt,
    /// yt-dlp runs.
    Exec,
    /// The last-resort trim runs.
    Trim,
    /// The files are copied to the library.
    Save,
    /// Nothing more to do.
    End,
}

impl Step {
    /// The name the Kotlin side switches on.
    pub(crate) fn name(self) -> &'static str {
        match self {
            Step::Idle => "idle",
            Step::Wifi => "wifi",
            Step::Wait => "wait",
            Step::Info => "info",
            Step::Start => "start",
            Step::Attempt => "attempt",
            Step::Exec => "exec",
            Step::Trim => "trim",
            Step::Save => "save",
            Step::End => "end",
        }
    }
}

/// What one run of a task remembers between its attempts.
#[derive(Clone, Default)]
pub(crate) struct Run {
    pub(crate) attempt: i32,
    pub(crate) errors: Vec<String>,
    pub(crate) info_ok: bool,
    pub(crate) fid_hls: bool,
    pub(crate) expected: i64,
    pub(crate) conn: i32,
    pub(crate) rate: String,
    pub(crate) codec: String,
    pub(crate) embed: bool,
    pub(crate) turbo: bool,
    pub(crate) clip_len: i64,
}

/// The speed monitor of a running download: the file sizes it sampled.
#[derive(Clone, Default)]
pub(crate) struct Monitor {
    /// `(nanoTime, bytes)`, oldest first.
    pub(crate) window: Vec<(i64, i64)>,
    pub(crate) smooth: f64,
    pub(crate) prev: i64,
    pub(crate) last_growth: i64,
    pub(crate) slow_since: i64,
}

impl Monitor {
    pub(crate) fn new(ns: i64) -> Monitor {
        Monitor {
            window: Vec::new(),
            smooth: 0.0,
            prev: -1,
            last_growth: ns,
            slow_since: 0,
        }
    }
}

/// One download in the queue.
#[derive(Clone)]
pub(crate) struct Task {
    pub(crate) id: i32,
    pub(crate) link: String,
    pub(crate) title: String,
    pub(crate) o: Opts,
    /// The work folder of this download.
    pub(crate) dir: String,
    /// Wait for the details of the video before the download starts.
    pub(crate) need_info: bool,
    /// The file with the details of the video, once it is there.
    pub(crate) info: Option<String>,
    pub(crate) info_data: Option<InfoData>,
    /// The files of this download, as they were listed for the library, hold a subtitle file.
    pub(crate) subs: bool,
    pub(crate) st: St,
    pub(crate) busy: bool,
    pub(crate) gone: bool,
    pub(crate) pct: f32,
    pub(crate) speed: String,
    pub(crate) eta: i64,
    pub(crate) stage: i32,
    pub(crate) err: String,
    pub(crate) phase: String,
    pub(crate) err_full: String,
    pub(crate) attempts: i32,
    pub(crate) bps: i64,
    /// True while cover art, merging or cutting runs.
    pub(crate) post: bool,
    /// Which player client this task uses (switched when the download stays slow).
    pub(crate) client_idx: usize,
    /// Expected bytes from the sheet (exact sizes), used for the remaining time.
    pub(crate) est: i64,
    /// When yt-dlp or aria2c last printed a speed.
    pub(crate) parsed_at: i64,
    pub(crate) not_before: i64,
    pub(crate) duration: i32,
    pub(crate) note: String,
    /// The user asked to run this download now, whatever it waits for (this run only).
    pub(crate) start_now: bool,
    /// The download waits for the schedule window, Wi-Fi or an unmetered network.
    pub(crate) waiting: bool,
    /// The address of the thumbnail, shown in the queue when no picture was kept.
    pub(crate) thumb_url: String,
    pub(crate) step: Step,
    pub(crate) run: Option<Run>,
    pub(crate) monitor: Option<Monitor>,
}

impl Task {
    pub(crate) fn new(id: i32, link: String, title: String, o: Opts, dir: String) -> Task {
        Task {
            id,
            link,
            title,
            o,
            dir,
            need_info: false,
            info: None,
            info_data: None,
            subs: false,
            st: St::Queued,
            busy: false,
            gone: false,
            pct: -1.0,
            speed: String::new(),
            eta: -1,
            stage: 0,
            err: String::new(),
            phase: String::new(),
            err_full: String::new(),
            attempts: 0,
            bps: 0,
            post: false,
            client_idx: 0,
            est: 0,
            parsed_at: 0,
            not_before: 0,
            duration: 0,
            note: String::new(),
            start_now: false,
            waiting: false,
            thumb_url: String::new(),
            step: Step::Idle,
            run: None,
            monitor: None,
        }
    }

    pub(crate) fn pid(&self) -> String {
        format!("ytclip-task-{}", self.id)
    }

    /// The task as the screens read it.
    pub(crate) fn view_json(&self) -> Json {
        jx::obj(vec![
            ("id", jx::i(self.id)),
            ("link", jx::s(self.link.clone())),
            ("title", jx::s(self.title.clone())),
            ("dir", jx::s(self.dir.clone())),
            ("o", self.o.to_json()),
            ("st", jx::s(self.st.name())),
            ("busy", jx::b(self.busy)),
            ("gone", jx::b(self.gone)),
            ("pct", jx::d(finite(self.pct))),
            ("speed", jx::s(self.speed.clone())),
            ("eta", jx::l(self.eta)),
            ("stage", jx::i(self.stage)),
            ("err", jx::s(self.err.clone())),
            ("phase", jx::s(self.phase.clone())),
            ("errFull", jx::s(self.err_full.clone())),
            ("attempts", jx::i(self.attempts)),
            ("bps", jx::l(self.bps)),
            ("post", jx::b(self.post)),
            ("clientIdx", jx::i(self.client_idx as i32)),
            ("est", jx::l(self.est)),
            ("parsedAt", jx::l(self.parsed_at)),
            ("notBefore", jx::l(self.not_before)),
            ("duration", jx::i(self.duration)),
            ("note", jx::s(self.note.clone())),
            ("startNow", jx::b(self.start_now)),
            ("waiting", jx::b(self.waiting)),
            ("thumbUrl", jx::s(self.thumb_url.clone())),
            ("info", jx::opt(self.info.clone())),
            ("needInfo", jx::b(self.need_info)),
        ])
    }

    /// The task as `queue.json` holds it.
    pub(crate) fn queue_json(&self) -> Json {
        jx::obj(vec![
            ("id", jx::i(self.id)),
            ("link", jx::s(self.link.clone())),
            ("title", jx::s(self.title.clone())),
            ("dir", jx::s(self.dir.clone())),
            ("st", jx::s(self.st.name())),
            ("pct", jx::d(finite(self.pct))),
            ("attempts", jx::i(self.attempts)),
            ("est", jx::l(self.est)),
            ("duration", jx::i(self.duration)),
            ("thumbUrl", jx::s(self.thumb_url.clone())),
            ("err", jx::s(self.err.clone())),
            ("errFull", jx::s(self.err_full.clone())),
            ("note", jx::s(self.note.clone())),
            ("waiting", jx::b(self.st == St::Paused && self.waiting)),
            ("o", self.o.to_json()),
        ])
    }
}

/// A progress value as a JSON number. `org.json` refuses NaN and the infinities and v12.1 then
/// keeps no queue file at all; -1 (unknown) is written instead.
fn finite(pct: f32) -> f64 {
    let v = f64::from(pct);
    if v.is_finite() {
        v
    } else {
        -1.0
    }
}

/// The text of `queue.json`.
pub(crate) fn queue_document(tasks: &[Task], next_id: i32) -> String {
    let list: Vec<Json> = tasks
        .iter()
        .filter(|t| !t.gone)
        .map(Task::queue_json)
        .collect();
    jx::obj(vec![("nextId", jx::i(next_id)), ("tasks", Json::Arr(list))])
        .to_compact()
        .unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn opts() -> Opts {
        Opts {
            audio: false,
            h: 720,
            trim: true,
            a: 5,
            b_end: 65,
            accurate: false,
            sub_lang: None,
            embed_subs: false,
            thumb: true,
            skip_video: false,
            sponsor: false,
            afmt: "m4a".to_string(),
            abr: String::new(),
            name: String::new(),
            fid: String::new(),
            fid_audio: false,
        }
    }

    #[test]
    fn writes_the_queue_file_of_v12_1() {
        let mut t = Task::new(3, "https://youtu.be/x".to_string(), "A video".to_string(), opts(), "/sd/tasks/abc".to_string());
        t.pct = 37.5;
        t.est = 1234;
        t.duration = 200;
        let mut other = Task::new(4, "https://youtu.be/y".to_string(), "B".to_string(), opts(), "/sd/tasks/def".to_string());
        other.gone = true;
        let text = queue_document(&[t, other], 5);
        assert_eq!(
            text,
            "{\"nextId\":5,\"tasks\":[{\"id\":3,\"link\":\"https:\\/\\/youtu.be\\/x\",\"title\":\"A video\",\"dir\":\"\\/sd\\/tasks\\/abc\",\
\"st\":\"QUEUED\",\"pct\":37.5,\"attempts\":0,\"est\":1234,\"duration\":200,\"thumbUrl\":\"\",\"err\":\"\",\"errFull\":\"\",\
\"note\":\"\",\"waiting\":false,\"o\":{\"audio\":false,\"h\":720,\"trim\":true,\"a\":5,\"bEnd\":65,\"accurate\":false,\
\"subLang\":null,\"embedSubs\":false,\"thumb\":true,\"skipVideo\":false,\"sponsor\":false,\"afmt\":\"m4a\",\"abr\":\"\",\
\"name\":\"\",\"fid\":\"\",\"fidAudio\":false}}]}"
        );
        let back = jx::parse_object(&text).unwrap();
        let saved = back.get_arr("tasks").unwrap().at(0).unwrap();
        assert_eq!(Opts::from_json(saved.get_obj("o").unwrap()), opts());
    }

    #[test]
    fn reads_the_options_back() {
        let o = Opts::from_json(&jx::parse_object("{\"audio\":true,\"h\":\"1080\",\"subLang\":\"en\",\"thumb\":false,\"abr\":\"128K\"}").unwrap());
        assert!(o.audio);
        assert_eq!(o.h, 1080);
        assert_eq!(o.sub_lang, Some("en".to_string()));
        assert!(!o.thumb);
        assert_eq!(o.abr, "128K");
        assert_eq!(o.afmt, "m4a");
        let none = Opts::from_json(&jx::parse_object("{\"subLang\":null}").unwrap());
        assert_eq!(none.sub_lang, None);
        let empty = Opts::from_json(&jx::parse_object("{\"subLang\":\"\"}").unwrap());
        assert_eq!(empty.sub_lang, None);
    }

    #[test]
    fn keeps_the_fields_of_a_format() {
        let j = jx::parse_object("{\"title\":\"T\",\"duration\":12.9,\"formats\":[{\"format_id\":18,\"ext\":\"mp4\",\"vcodec\":\"avc1\",\"width\":640,\"junk\":1},null,7]}").unwrap();
        let d = InfoData::from_json(&j);
        assert_eq!(d.title, "T");
        assert_eq!(d.duration, 12);
        assert_eq!(d.formats.len(), 1);
        assert_eq!(d.formats[0].opt_string("format_id", ""), "18");
        assert_eq!(d.formats[0].opt_int("width", 0), 640);
        assert!(d.formats[0].get("junk").is_none());
    }
}
