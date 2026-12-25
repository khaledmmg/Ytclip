//! The data the app keeps in its settings and files: presets, history, downloaded videos, custom
//! sites, the log, the backup and the statistics.

use std::path::Path;

use crate::core::jsonx::{self as jx, Json};
use crate::core::{fx, Core};
use crate::port;

const HISTORY_MAX: usize = 300;
const DONE_MAX: usize = 3000;
pub(crate) const SITES_MAX: usize = 12;
const BACKUP_SKIP: [&str; 4] = ["cookies_imported", "upd", "warm", "history"];
const LOG_MAX_BYTES: i64 = 256 * 1024;
const LOG_KEEP_LINES: usize = 400;
const LOG_READ_LINES: usize = 200;

// ---- presets ----------------------------------------------------------------------------------

/// A named set of download-sheet options.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Preset {
    pub(crate) name: String,
    pub(crate) quality: String,
    pub(crate) precise: bool,
    pub(crate) subs: bool,
    pub(crate) sub_lang: String,
    pub(crate) embed_subs: bool,
    pub(crate) subs_only: bool,
    pub(crate) sponsor: bool,
}

impl Preset {
    fn to_json_text(&self) -> String {
        self.to_json().to_compact().unwrap_or_default()
    }

    fn to_json(&self) -> Json {
        jx::obj(vec![
            ("name", jx::s(self.name.clone())),
            ("q", jx::s(self.quality.clone())),
            ("precise", jx::b(self.precise)),
            ("subs", jx::b(self.subs)),
            ("lang", jx::s(self.sub_lang.clone())),
            ("embed", jx::b(self.embed_subs)),
            ("only", jx::b(self.subs_only)),
            ("sponsor", jx::b(self.sponsor)),
        ])
    }

    /// `Preset.fromJson`: nothing when the text is not an object or a flag is missing.
    fn from_json_text(text: &str) -> Option<Preset> {
        let j = jx::parse_object(text).ok()?;
        Some(Preset {
            name: j.opt_string("name", ""),
            quality: j.opt_string("q", ""),
            precise: j.get_bool("precise").ok()?,
            subs: j.get_bool("subs").ok()?,
            sub_lang: j.opt_string("lang", ".*-orig"),
            embed_subs: j.get_bool("embed").ok()?,
            subs_only: j.get_bool("only").ok()?,
            sponsor: j.get_bool("sponsor").ok()?,
        })
    }

    fn from_args(a: &Json) -> Preset {
        Preset {
            name: a.opt_string("name", ""),
            quality: a.opt_string("q", ""),
            precise: a.opt_bool("precise", false),
            subs: a.opt_bool("subs", false),
            sub_lang: a.opt_string("lang", ".*-orig"),
            embed_subs: a.opt_bool("embed", false),
            subs_only: a.opt_bool("only", false),
            sponsor: a.opt_bool("sponsor", false),
        }
    }
}

fn presets_json(list: &[Preset]) -> Json {
    Json::Arr(list.iter().map(Preset::to_json).collect())
}

impl Core {
    fn presets_load(&self) -> Vec<Preset> {
        let Ok(list) = jx::parse_array(&self.pref_str("presets", "[]")) else {
            return Vec::new();
        };
        list.items()
            .iter()
            .filter_map(|item| Preset::from_json_text(&item.to_java_string()))
            .collect()
    }

    fn presets_store(&mut self, list: &[Preset]) {
        let arr = Json::Arr(list.iter().map(|p| jx::s(p.to_json_text())).collect());
        self.put_pref("presets", jx::s(arr.to_compact().unwrap_or_default()));
    }

    pub(crate) fn presets_load_cmd(&mut self) -> Result<Json, String> {
        Ok(presets_json(&self.presets_load()))
    }

    /// Saves a preset under its name; a preset with the same name is replaced.
    pub(crate) fn presets_save_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let p = Preset::from_args(a);
        let mut list: Vec<Preset> = self
            .presets_load()
            .into_iter()
            .filter(|x| !jx::eq_ignore_case(&x.name, &p.name))
            .collect();
        list.push(p);
        self.presets_store(&list);
        Ok(presets_json(&list))
    }

    pub(crate) fn presets_delete_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let name = a.opt_string("name", "");
        let list: Vec<Preset> = self
            .presets_load()
            .into_iter()
            .filter(|x| !jx::eq_ignore_case(&x.name, &name))
            .collect();
        self.presets_store(&list);
        Ok(presets_json(&list))
    }

    /// The options last used on a site, or null.
    pub(crate) fn presets_site_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let site = a.opt_string("site", "");
        if site.is_empty() {
            return Ok(Json::Null);
        }
        let preset = self
            .pref_opt_str(&format!("site_{site}"))
            .and_then(|text| Preset::from_json_text(&text));
        Ok(preset.map(|p| p.to_json()).unwrap_or(Json::Null))
    }

    pub(crate) fn presets_save_site_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let site = a.opt_string("site", "");
        if !site.is_empty() {
            let p = Preset::from_args(a);
            self.put_pref(&format!("site_{site}"), jx::s(p.to_json_text()));
        }
        Ok(Json::Null)
    }

    /// Exports a single preset as versioned JSON (`{"v":1,"preset":{...}}`).
    pub(crate) fn presets_export_cmd(&self, a: &Json) -> Result<Json, String> {
        let p = Preset::from_args(a);
        let payload = jx::obj(vec![("v", jx::i(1)), ("preset", p.to_json())]);
        Ok(jx::s(payload.to_compact().unwrap_or_default()))
    }

    /// Parses and validates a single preset JSON payload (versioned envelope or bare preset).
    /// Returns `null` when malformed, oversized, unsupported version, or missing `name`/`q`.
    pub(crate) fn presets_import_cmd(&self, a: &Json) -> Result<Json, String> {
        const MAX_INPUT_LEN: usize = 8 * 1024;
        const MAX_NAME_LEN: usize = 80;
        let raw = a.opt_string("text", "");
        let trimmed = raw.trim();
        if trimmed.is_empty() || trimmed.len() > MAX_INPUT_LEN {
            return Ok(Json::Null);
        }
        let Ok(root) = jx::parse_object(trimmed) else {
            return Ok(Json::Null);
        };
        let version = root.opt_int("v", 1);
        if version != 1 {
            return Ok(Json::Null);
        }
        let obj = match root.get("preset") {
            Some(inner) => {
                if inner.is_obj() {
                    inner
                } else {
                    return Ok(Json::Null);
                }
            }
            None => &root,
        };
        let name: String = obj
            .opt_string("name", "")
            .trim()
            .chars()
            .take(MAX_NAME_LEN)
            .collect();
        let quality = obj.opt_string("q", "").trim().to_string();
        if name.is_empty() || quality.is_empty() {
            return Ok(Json::Null);
        }
        let lang = obj.opt_string("lang", ".*-orig");
        let preset = Preset {
            name,
            quality,
            precise: obj.opt_bool("precise", false),
            subs: obj.opt_bool("subs", false),
            sub_lang: if lang.is_empty() { ".*-orig".to_string() } else { lang },
            embed_subs: obj.opt_bool("embed", false),
            subs_only: obj.opt_bool("only", false),
            sponsor: obj.opt_bool("sponsor", false),
        };
        Ok(preset.to_json())
    }

    /// Categorizes library items by MIME prefix and sums temp/cache sizes.
    pub(crate) fn storage_breakdown_cmd(&self, a: &Json) -> Result<Json, String> {
        let mut videos: i64 = 0;
        let mut audio: i64 = 0;
        let mut subs: i64 = 0;
        if let Some(items) = a.opt_arr("items") {
            for item in items.items() {
                let size = item.opt_long("size", 0);
                if size <= 0 {
                    continue;
                }
                let mime = item.opt_string("mime", "").to_ascii_lowercase();
                if mime.starts_with("video/") {
                    videos += size;
                } else if mime.starts_with("audio/") {
                    audio += size;
                } else {
                    subs += size;
                }
            }
        }
        let temp = a.opt_long("tempBytes", 0).max(0);
        let cache = a.opt_long("cacheBytes", 0).max(0);
        let library = videos + audio + subs;
        let cleanable = temp + cache;
        let total = library + cleanable;
        Ok(jx::obj(vec![
            ("videosBytes", jx::l(videos)),
            ("audioBytes", jx::l(audio)),
            ("subtitlesBytes", jx::l(subs)),
            ("libraryBytes", jx::l(library)),
            ("tempBytes", jx::l(temp)),
            ("cacheBytes", jx::l(cache)),
            ("cleanableBytes", jx::l(cleanable)),
            ("totalBytes", jx::l(total)),
        ]))
    }
}

// ---- history ----------------------------------------------------------------------------------

/// One finished download.
#[derive(Clone)]
struct HistItem {
    title: String,
    link: String,
    file: String,
    audio: bool,
    time: i64,
}

impl HistItem {
    fn to_json(&self) -> Json {
        jx::obj(vec![
            ("t", jx::s(self.title.clone())),
            ("l", jx::s(self.link.clone())),
            ("f", jx::s(self.file.clone())),
            ("a", jx::b(self.audio)),
            ("m", jx::l(self.time)),
        ])
    }
}

impl Core {
    /// The history, newest first; nothing when an entry is not an object.
    fn history_load(&self) -> Vec<HistItem> {
        let Ok(list) = jx::parse_array(&self.pref_str("history", "[]")) else {
            return Vec::new();
        };
        let mut out: Vec<HistItem> = Vec::new();
        for item in list.items() {
            if !item.is_obj() {
                return Vec::new();
            }
            out.push(HistItem {
                title: item.opt_string("t", ""),
                link: item.opt_string("l", ""),
                file: item.opt_string("f", ""),
                audio: item.opt_bool("a", false),
                time: item.opt_long("m", 0),
            });
        }
        out
    }

    fn history_store(&mut self, list: &[HistItem]) {
        let arr = Json::Arr(list.iter().map(HistItem::to_json).collect());
        self.put_pref("history", jx::s(arr.to_compact().unwrap_or_default()));
    }

    /// Puts a finished download at the top of the history.
    pub(crate) fn history_add(&mut self, title: &str, link: &str, file: &str, audio: bool, time: i64) {
        let mut list = self.history_load();
        list.insert(
            0,
            HistItem {
                title: title.to_string(),
                link: link.to_string(),
                file: file.to_string(),
                audio,
                time,
            },
        );
        list.truncate(HISTORY_MAX);
        self.history_store(&list);
    }

    pub(crate) fn history_add_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let title = a.opt_string("t", "");
        let link = a.opt_string("l", "");
        let file = a.opt_string("f", "");
        self.history_add(&title, &link, &file, a.opt_bool("a", false), a.opt_long("m", 0));
        Ok(Json::Null)
    }

    pub(crate) fn history_all_cmd(&self) -> Result<Json, String> {
        Ok(Json::Arr(self.history_load().iter().map(HistItem::to_json).collect()))
    }

    pub(crate) fn history_clear_cmd(&mut self) -> Result<Json, String> {
        self.remove_pref("history");
        Ok(Json::Null)
    }

    /// The history as CSV, every entry stamped in the device's time zone. `offs` holds the offset
    /// in minutes of the time zone when each download was made (the Kotlin side knows it); an
    /// entry without one is stamped with the offset of now.
    pub(crate) fn history_csv_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let items = self.history_load();
        if items.is_empty() {
            return Err(self.s("no_history_to_export"));
        }
        let offs = a.opt_arr("offs");
        let mut text = String::from("date,title,link,file,type\n");
        for (n, h) in items.iter().enumerate() {
            let off = offs
                .and_then(|list| list.at(n))
                .and_then(Json::to_long)
                .and_then(|v| i32::try_from(v).ok())
                .unwrap_or(self.off);
            let cell = |v: &str| port::csv_cell(v.to_string()).unwrap_or_default();
            text.push_str(&cell(&stamp_at(h.time, off)));
            text.push(',');
            text.push_str(&cell(&h.title));
            text.push(',');
            text.push_str(&cell(&h.link));
            text.push(',');
            text.push_str(&cell(&h.file));
            text.push(',');
            text.push_str(&cell(if h.audio { "audio" } else { "video" }));
            text.push('\n');
        }
        Ok(jx::s(text))
    }
}

/// `yyyy-MM-dd HH:mm:ss` at `ms`, `off` minutes east of UTC.
pub(crate) fn stamp_at(ms: i64, off: i32) -> String {
    let local = ms.div_euclid(1000) + i64::from(off) * 60;
    let days = local.div_euclid(86_400);
    let secs = local.rem_euclid(86_400);
    let (year, month, day) = civil_from_days(days);
    format!(
        "{year:04}-{month:02}-{day:02} {:02}:{:02}:{:02}",
        secs / 3600,
        secs % 3600 / 60,
        secs % 60
    )
}

/// The days since 1970-01-01 as a year, a month and a day (Howard Hinnant's `civil_from_days`).
fn civil_from_days(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z.rem_euclid(146_097);
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = (if mp < 10 { mp + 3 } else { mp - 9 }) as u32;
    (if m <= 2 { y + 1 } else { y }, m, d)
}

// ---- the log ----------------------------------------------------------------------------------

impl Core {
    /// Adds a line to the download log; the Kotlin side appends it and keeps the file short.
    pub(crate) fn log_line(&mut self, line: &str) {
        let text = format!("{}  {}\n", self.stamp(), line);
        self.fx.push(fx(
            "log",
            vec![
                ("text", jx::s(text)),
                ("maxBytes", jx::l(LOG_MAX_BYTES)),
                ("keepLines", jx::i(LOG_KEEP_LINES as i32)),
            ],
        ));
    }

    /// The last lines of the log file (empty text when there is no file).
    pub(crate) fn log_read_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let text = a.opt_string("text", "");
        let mut all = jx::lines(&text);
        // `File.readLines()`: the line a final line end would start is not a line.
        if all.last().is_some_and(|line| line.is_empty()) {
            all.pop();
        }
        let start = all.len().saturating_sub(LOG_READ_LINES);
        Ok(jx::s(all[start..].join("\n")))
    }

    pub(crate) fn log_clear_cmd(&mut self) -> Result<Json, String> {
        let path = self.paths.log_file();
        self.fx.push(fx("deleteFile", vec![("path", jx::s(path))]));
        Ok(Json::Null)
    }
}

// ---- downloaded videos -----------------------------------------------------------------------

impl Core {
    /// The keys of the downloaded videos, newest first.
    pub(crate) fn done_load(&self) -> Vec<String> {
        self.pref_str("done_ids", "")
            .split('\n')
            .filter(|line| !jx::is_blank(line))
            .map(str::to_string)
            .collect()
    }

    pub(crate) fn done_add(&mut self, link: &str) {
        let key = port::video_key(link.to_string()).unwrap_or_default();
        if key.is_empty() {
            return;
        }
        let mut list: Vec<String> = vec![key.clone()];
        list.extend(self.done_load().into_iter().filter(|x| *x != key));
        list.truncate(DONE_MAX);
        self.put_pref("done_ids", jx::s(list.join("\n")));
    }

    pub(crate) fn done_has(&self, link: &str) -> bool {
        let key = port::video_key(link.to_string()).unwrap_or_default();
        !key.is_empty() && self.done_load().contains(&key)
    }

    pub(crate) fn done_has_cmd(&mut self, a: &Json) -> Result<Json, String> {
        Ok(jx::b(self.done_has(&a.opt_string("link", ""))))
    }

    pub(crate) fn done_add_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let link = a.opt_string("link", "");
        self.done_add(&link);
        Ok(Json::Null)
    }

    pub(crate) fn done_count_cmd(&mut self) -> Result<Json, String> {
        Ok(jx::i(self.done_load().len() as i32))
    }

    pub(crate) fn done_clear_cmd(&mut self) -> Result<Json, String> {
        self.remove_pref("done_ids");
        Ok(Json::Null)
    }

    /// The first start after the duplicate check was added: its list is taken from the history,
    /// oldest first, so that the newest download ends up on top.
    pub(crate) fn done_seed_cmd(&mut self) -> Result<Json, String> {
        if self.pref_bool("done_seeded", false) {
            return Ok(Json::Null);
        }
        let links: Vec<String> = self.history_load().iter().rev().map(|h| h.link.clone()).collect();
        for link in &links {
            self.done_add(link);
        }
        self.put_pref("done_seeded", Json::Bool(true));
        Ok(Json::Null)
    }
}

// ---- custom sites ----------------------------------------------------------------------------

fn sites_json(list: &[(String, String)]) -> Json {
    Json::Arr(
        list.iter()
            .map(|(n, u)| jx::obj(vec![("n", jx::s(n.clone())), ("u", jx::s(u.clone()))]))
            .collect(),
    )
}

impl Core {
    fn sites_load(&self) -> Vec<(String, String)> {
        let Ok(list) = jx::parse_array(&self.pref_str("sites_custom", "[]")) else {
            return Vec::new();
        };
        list.items()
            .iter()
            .filter_map(|item| {
                if !item.is_obj() {
                    return None;
                }
                let name = item.opt_string("n", "");
                let url = item.opt_string("u", "");
                if name.is_empty() || url.is_empty() {
                    None
                } else {
                    Some((name, url))
                }
            })
            .collect()
    }

    fn sites_store(&mut self, list: &[(String, String)]) {
        self.put_pref("sites_custom", jx::s(sites_json(list).to_compact().unwrap_or_default()));
    }

    pub(crate) fn sites_load_cmd(&mut self) -> Result<Json, String> {
        Ok(sites_json(&self.sites_load()))
    }

    /// Adds a site (https is assumed when the address has no scheme). The new list, or null when
    /// the name or address is not usable, a site with that name already exists, or the list is full.
    pub(crate) fn sites_add_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let name = jx::take_utf16(port::trim_kt(&a.opt_string("name", "")), 20);
        let mut url = port::trim_kt(&a.opt_string("url", "")).to_string();
        if name.is_empty() || url.is_empty() {
            return Ok(Json::Null);
        }
        if !url.starts_with("http://") && !url.starts_with("https://") {
            url = format!("https://{url}");
        }
        let host = port::uri_host(&url)
            .map(|units| String::from_utf16_lossy(&units))
            .unwrap_or_default();
        if jx::is_blank(&host) || !host.contains('.') {
            return Ok(Json::Null);
        }
        let mut list = self.sites_load();
        if list.len() >= SITES_MAX || list.iter().any(|(n, _)| jx::eq_ignore_case(n, &name)) {
            return Ok(Json::Null);
        }
        list.push((name, url));
        self.sites_store(&list);
        Ok(sites_json(&list))
    }

    pub(crate) fn sites_remove_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let name = a.opt_string("name", "");
        let list: Vec<(String, String)> = self
            .sites_load()
            .into_iter()
            .filter(|(n, _)| !jx::eq_ignore_case(n, &name))
            .collect();
        self.sites_store(&list);
        Ok(sites_json(&list))
    }
}

// ---- backup ----------------------------------------------------------------------------------

impl Core {
    /// Every setting as the text of a backup file, and how many were saved. The Google account
    /// cookies are never written, and runtime bookkeeping is skipped.
    pub(crate) fn backup_write_cmd(&mut self) -> Result<Json, String> {
        let mut prefs: Vec<(String, Json)> = Vec::new();
        for (key, value) in self.prefs.pairs() {
            if BACKUP_SKIP.contains(&key.as_str()) {
                continue;
            }
            let item = match value {
                Json::Bool(v) => jx::obj(vec![("t", jx::s("b")), ("v", jx::b(*v))]),
                Json::Int(v) => jx::obj(vec![("t", jx::s("i")), ("v", jx::i(*v))]),
                Json::Long(v) => jx::obj(vec![("t", jx::s("l")), ("v", jx::l(*v))]),
                Json::Double(v) => jx::obj(vec![("t", jx::s("f")), ("v", jx::d(*v))]),
                Json::Str(v) => jx::obj(vec![("t", jx::s("s")), ("v", jx::s(v.clone()))]),
                Json::Arr(items) => {
                    let texts: Vec<Json> = items
                        .iter()
                        .filter(|x| matches!(x, Json::Str(_)))
                        .cloned()
                        .collect();
                    jx::obj(vec![("t", jx::s("ss")), ("v", Json::Arr(texts))])
                }
                _ => continue,
            };
            prefs.push((key.clone(), item));
        }
        let count = prefs.len();
        let doc = jx::obj(vec![
            ("app", jx::s("YtClip")),
            ("format", jx::i(1)),
            ("prefs", Json::Obj(prefs)),
        ]);
        Ok(jx::obj(vec![("text", jx::s(doc.to_indented(2)?)), ("n", jx::i(count as i32))]))
    }

    /// Restores the settings of a backup file and returns how many were restored.
    pub(crate) fn backup_read_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let text = a.opt_string("text", "");
        let doc = jx::parse_object(&text).map_err(|_| self.s("err_not_settings_file"))?;
        if doc.opt_string("app", "") != "YtClip" {
            return Err(self.s("err_not_ytclip_settings"));
        }
        if doc.opt_int("format", 0) > 1 {
            return Err(self.s("err_settings_from_newer"));
        }
        let src = doc.get_obj("prefs")?;
        // Everything is read before the first setting changes: a broken file leaves the settings as they were.
        let mut restored: Vec<(String, Json)> = Vec::new();
        for (key, _) in src.pairs() {
            if BACKUP_SKIP.contains(&key.as_str()) {
                continue;
            }
            let item = src.get_obj(key)?;
            let value = match item.get_string("t")?.as_str() {
                "b" => Json::Bool(item.get_bool("v")?),
                "i" => Json::Int(item.get_int("v")?),
                "l" => Json::Long(item.get_long("v")?),
                "f" => Json::Double(f64::from(item.get_double("v")? as f32)),
                "s" => Json::Str(item.get_string("v")?),
                "ss" => {
                    let list = item.get_arr("v")?;
                    let mut set: Vec<Json> = Vec::new();
                    for entry in list.items() {
                        let text = entry.as_string()?;
                        if !set.iter().any(|x| matches!(x, Json::Str(s) if *s == text)) {
                            set.push(Json::Str(text));
                        }
                    }
                    Json::Arr(set)
                }
                _ => continue,
            };
            restored.push((key.clone(), value));
        }
        let count = restored.len();
        for (key, value) in restored {
            self.put_pref(&key, value);
        }
        Ok(jx::i(count as i32))
    }
}

// ---- statistics, extra options, the folder, cookies -------------------------------------------

impl Core {
    /// The rows of the statistics: `[resource name, value, the value has digits of the locale]`.
    pub(crate) fn stats_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let hist = self.history_load();
        let day: i64 = 24 * 3_600_000;
        let audio = hist.iter().filter(|h| h.audio).count();
        let today = hist.iter().filter(|h| self.now - h.time < day).count();
        let week = hist.iter().filter(|h| self.now - h.time < 7 * day).count();
        let queued = self
            .tasks
            .iter()
            .filter(|t| matches!(t.st, crate::core::model::St::Running | crate::core::model::St::Queued))
            .count();
        let failed = self
            .tasks
            .iter()
            .filter(|t| t.st == crate::core::model::St::Failed)
            .count();
        let row = |key: &str, value: String, locale: bool| {
            jx::arr(vec![jx::s(key), jx::s(value), jx::b(locale)])
        };
        Ok(Json::Arr(vec![
            row("stat_finished", hist.len().to_string(), false),
            row("stat_today", today.to_string(), false),
            row("stat_week", week.to_string(), false),
            row("stat_video_audio", format!("{} / {}", hist.len() - audio, audio), false),
            row("stat_library", a.opt_int("libCount", 0).to_string(), false),
            row("stat_library_size", port::fmt_size(a.opt_long("libSize", 0))?, true),
            row("stat_queue", queued.to_string(), false),
            row("stat_failed", failed.to_string(), false),
        ]))
    }

    /// What is wrong with the "Extra yt-dlp options" text, or null when it is usable.
    pub(crate) fn extra_problem_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let p = port::extra_args_problem(a.opt_string("text", ""))?;
        if p.is_empty() {
            return Ok(Json::Null);
        }
        match p[0].as_str() {
            "blocked" => Ok(jx::obj(vec![
                ("kind", jx::s("blocked")),
                ("flags", jx::strings(&p[1..])),
            ])),
            "needs-flag" => Ok(jx::obj(vec![
                ("kind", jx::s("needs-flag")),
                ("token", jx::s(p[1].clone())),
            ])),
            _ => Ok(jx::obj(vec![
                ("kind", jx::s("too-many")),
                ("flag", jx::s(p[1].clone())),
                ("token", jx::s(p[2].clone())),
            ])),
        }
    }

    /// The folder in Movies/ and Music/ the downloads are saved in.
    pub(crate) fn folder_name(&self) -> String {
        let cleaned: String = self
            .pref_str("folder", "YtClip")
            .chars()
            .filter(|c| c.is_ascii_alphanumeric() || matches!(c, ' ' | '_' | '-'))
            .collect();
        let trimmed = port::trim_kt(&cleaned);
        if trimmed.is_empty() {
            "YtClip".to_string()
        } else {
            trimmed.to_string()
        }
    }

    /// Which cookies file a request gets: none, the imported file, or one written from the
    /// browser's cookies (the Kotlin side writes it). The imported file counts only when the
    /// setting says so and the file is there.
    pub(crate) fn cookies_plan_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let signed_in = a.opt_bool("signedIn", false);
        let path = self.paths.cookie_file();
        let imported = self.pref_bool("cookies_imported", false) && Path::new(&path).exists();
        let mode = if self.incognito || !self.pref_bool("use_account", true) || (!imported && !signed_in) {
            "none"
        } else if imported {
            "file"
        } else {
            "write"
        };
        if mode == "none" {
            return Ok(jx::obj(vec![("mode", jx::s("none"))]));
        }
        Ok(jx::obj(vec![("mode", jx::s(mode)), ("path", jx::s(path))]))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    fn init(prefs: Json) -> TestCore {
        let mut c = TestCore::new();
        let args = jx::obj(vec![("prefs", prefs)]).to_compact().unwrap_or_default();
        c.ok("init", &args);
        c
    }

    fn no_prefs() -> TestCore {
        init(jx::obj(Vec::new()))
    }

    fn text(v: &Json) -> String {
        v.to_java_string()
    }

    #[test]
    fn presets_are_replaced_by_name() {
        let mut c = no_prefs();
        let one = "{\"name\":\"Best\",\"q\":\"v1080\",\"precise\":true,\"subs\":false,\"lang\":\"en\",\"embed\":true,\"only\":false,\"sponsor\":true}";
        let two = "{\"name\":\"other\",\"q\":\"v720\",\"precise\":false,\"subs\":true,\"lang\":\".*-orig\",\"embed\":false,\"only\":true,\"sponsor\":false}";
        let list = c.value("presets.save", one);
        assert_eq!(list.len(), 1);
        let list = c.value("presets.save", two);
        assert_eq!(list.len(), 2);
        let again = "{\"name\":\"BEST\",\"q\":\"v480\",\"precise\":false,\"subs\":false,\"lang\":\"en\",\"embed\":false,\"only\":false,\"sponsor\":false}";
        let list = c.value("presets.save", again);
        assert_eq!(list.len(), 2);
        assert_eq!(list.at(0).unwrap().opt_string("name", ""), "other");
        assert_eq!(list.at(1).unwrap().opt_string("q", ""), "v480");
        let list = c.value("presets.delete", "{\"name\":\"Other\"}");
        assert_eq!(list.len(), 1);
        assert_eq!(list.at(0).unwrap().opt_string("name", ""), "BEST");
        assert_eq!(c.value("presets.load", "{}").len(), 1);
        assert_eq!(c.value("presets.site", "{\"site\":\"youtube.com\"}"), Json::Null);
        c.ok("presets.saveSite", &format!("{{\"site\":\"youtube.com\",{}}}", &again[1..]));
        assert_eq!(c.value("presets.site", "{\"site\":\"youtube.com\"}").opt_string("q", ""), "v480");
        assert_eq!(c.value("presets.site", "{\"site\":\"\"}"), Json::Null);
        // The setting is the text of a JSON array of preset texts.
        let stored = c.0.pref_str("presets", "");
        let expected = jx::arr(vec![jx::s(again)]).to_compact().unwrap_or_default();
        assert_eq!(stored, expected);
    }

    #[test]
    fn presets_with_a_missing_flag_are_left_out() {
        let list = jx::arr(vec![
            jx::s("{\"name\":\"a\",\"q\":\"v720\",\"precise\":true,\"subs\":true,\"embed\":true,\"only\":true,\"sponsor\":true}"),
            jx::s("{\"name\":\"b\"}"),
        ]);
        let mut c = init(jx::obj(vec![("presets", jx::s(list.to_compact().unwrap_or_default()))]));
        let loaded = c.value("presets.load", "{}");
        assert_eq!(loaded.len(), 1);
        assert_eq!(loaded.at(0).unwrap().opt_string("lang", ""), ".*-orig");
    }

    #[test]
    fn history_is_newest_first_and_bounded() {
        let mut c = no_prefs();
        for n in 0..305 {
            c.ok(
                "history.add",
                &format!("{{\"t\":\"T{n}\",\"l\":\"https://youtu.be/{n}\",\"f\":\"f{n}.mp4\",\"a\":false,\"m\":{n}}}"),
            );
        }
        let all = c.value("history.all", "{}");
        assert_eq!(all.len(), 300);
        assert_eq!(all.at(0).unwrap().opt_string("t", ""), "T304");
        assert_eq!(all.at(299).unwrap().opt_string("t", ""), "T5");
        let csv = text(&c.value("history.csv", "{\"off\":0}"));
        let lines: Vec<&str> = csv.lines().collect();
        assert_eq!(lines.len(), 301);
        assert_eq!(lines[0], "date,title,link,file,type");
        assert_eq!(lines[1], "\"1970-01-01 00:00:00\",\"T304\",\"https://youtu.be/304\",\"f304.mp4\",\"video\"");
        assert_eq!(lines[2], "\"1970-01-01 00:00:00\",\"T303\",\"https://youtu.be/303\",\"f303.mp4\",\"video\"");
        // the offset of the time zone when each download was made
        let csv = text(&c.value("history.csv", "{\"off\":0,\"offs\":[60,120]}"));
        let lines: Vec<&str> = csv.lines().collect();
        assert_eq!(lines[1], "\"1970-01-01 01:00:00\",\"T304\",\"https://youtu.be/304\",\"f304.mp4\",\"video\"");
        assert_eq!(lines[2], "\"1970-01-01 02:00:00\",\"T303\",\"https://youtu.be/303\",\"f303.mp4\",\"video\"");
        assert_eq!(lines[3], "\"1970-01-01 00:00:00\",\"T302\",\"https://youtu.be/302\",\"f302.mp4\",\"video\"");
        c.ok("history.clear", "{}");
        assert_eq!(c.value("history.all", "{}").len(), 0);
        assert_eq!(c.error("history.csv", "{}"), "no_history_to_export");
    }

    #[test]
    fn done_keeps_one_key_per_video() {
        let mut c = no_prefs();
        assert_eq!(c.value("done.count", "{}"), jx::i(0));
        c.ok("done.add", "{\"link\":\"https://www.youtube.com/watch?v=abcdefghijk&t=5\"}");
        c.ok("done.add", "{\"link\":\"https://youtu.be/abcdefghijk\"}");
        c.ok("done.add", "{\"link\":\"https://example.com/a/\"}");
        assert_eq!(c.value("done.count", "{}"), jx::i(2));
        assert_eq!(c.value("done.has", "{\"link\":\"https://m.youtube.com/watch?v=abcdefghijk\"}"), jx::b(true));
        assert_eq!(c.value("done.has", "{\"link\":\"https://example.com/a\"}"), jx::b(true));
        assert_eq!(c.value("done.has", "{\"link\":\"https://example.com/b\"}"), jx::b(false));
        assert_eq!(c.value("done.has", "{\"link\":\"\"}"), jx::b(false));
        c.ok("done.clear", "{}");
        assert_eq!(c.value("done.count", "{}"), jx::i(0));
    }

    #[test]
    fn sites_are_checked_and_limited() {
        let mut c = no_prefs();
        assert_eq!(c.value("sites.add", "{\"name\":\"  \",\"url\":\"x.com\"}"), Json::Null);
        assert_eq!(c.value("sites.add", "{\"name\":\"X\",\"url\":\"\"}"), Json::Null);
        assert_eq!(c.value("sites.add", "{\"name\":\"X\",\"url\":\"localhost\"}"), Json::Null);
        assert_eq!(c.value("sites.add", "{\"name\":\"X\",\"url\":\"ftp://a.b/\"}"), Json::Null);
        let list = c.value("sites.add", "{\"name\":\"  Example  \",\"url\":\" example.com/path \"}");
        assert_eq!(list.len(), 1);
        assert_eq!(list.at(0).unwrap().opt_string("n", ""), "Example");
        assert_eq!(list.at(0).unwrap().opt_string("u", ""), "https://example.com/path");
        assert_eq!(c.value("sites.add", "{\"name\":\"example\",\"url\":\"other.com\"}"), Json::Null);
        let long = "A".repeat(40);
        let list = c.value("sites.add", &format!("{{\"name\":\"{long}\",\"url\":\"http://a.b\"}}"));
        assert_eq!(list.at(1).unwrap().opt_string("n", "").len(), 20);
        for n in 0..20 {
            let r = c.value("sites.add", &format!("{{\"name\":\"S{n}\",\"url\":\"s{n}.example\"}}"));
            if n < 10 {
                assert!(r.is_arr(), "site {n}");
            } else {
                assert_eq!(r, Json::Null, "site {n}");
            }
        }
        assert_eq!(c.value("sites.load", "{}").len(), 12);
        assert_eq!(c.value("sites.remove", "{\"name\":\"s0\"}").len(), 11);
    }

    #[test]
    fn backup_round_trip() {
        let mut c = init(jx::obj(vec![
            ("ask", jx::b(true)),
            ("quality", jx::i(3)),
            ("upd", jx::l(5)),
            ("ratio", jx::d(0.5)),
            ("folder", jx::s("Yt")),
            ("cc", jx::arr(vec![jx::s("a"), jx::s("b")])),
            ("history", jx::s("[]")),
            ("cookies_imported", jx::b(true)),
            ("nothing", Json::Null),
        ]));
        let out = c.value("backup.write", "{}");
        assert_eq!(out.opt_int("n", 0), 5);
        let doc = out.opt_string("text", "");
        assert!(doc.starts_with("{\n  \"app\": \"YtClip\",\n  \"format\": 1,\n  \"prefs\": {\n"), "{doc}");
        assert!(!doc.contains("upd"), "{doc}");
        assert!(doc.contains("\"ratio\": {\n      \"t\": \"f\",\n      \"v\": 0.5\n    }"), "{doc}");
        assert!(doc.ends_with("\n}"), "{doc}");
        c.ok("pref", "{\"k\":\"folder\",\"v\":null}");
        c.ok("pref", "{\"k\":\"ask\",\"v\":false}");
        let args = jx::obj(vec![("text", jx::s(doc.clone()))]).to_compact().unwrap_or_default();
        assert_eq!(c.value("backup.read", &args), jx::i(5));
        assert_eq!(c.value("folder.name", "{}"), jx::s("Yt"));
        assert_eq!(c.0.pref_bool("ask", false), true);
        assert_eq!(c.0.pref_set("cc"), vec!["a".to_string(), "b".to_string()]);
        assert_eq!(c.error("backup.read", "{\"text\":\"[]\"}"), "err_not_settings_file");
        assert_eq!(c.error("backup.read", "{\"text\":\"{\\\"app\\\":\\\"Other\\\"}\"}"), "err_not_ytclip_settings");
        assert_eq!(c.error("backup.read", "{\"text\":\"{\\\"app\\\":\\\"YtClip\\\",\\\"format\\\":2,\\\"prefs\\\":{}}\"}"), "err_settings_from_newer");
        assert_eq!(c.error("backup.read", "{\"text\":\"{\\\"app\\\":\\\"YtClip\\\",\\\"format\\\":1}\"}"), "No value for prefs");
        let fx = c.effects("backup.read", "{\"text\":\"{\\\"app\\\":\\\"YtClip\\\",\\\"format\\\":1,\\\"prefs\\\":{\\\"x\\\":{\\\"t\\\":\\\"s\\\",\\\"v\\\":\\\"y\\\"},\\\"upd\\\":{\\\"t\\\":\\\"l\\\",\\\"v\\\":9}}}\"}");
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "x");
        assert_eq!(fx[0].opt_string("t", ""), "s");
        assert_eq!(fx[0].opt_string("v", ""), "y");
    }

    #[test]
    fn stats_count_the_history() {
        let day = 86_400_000i64;
        let now = 1_000 * day;
        let item = |t: &str, audio: bool, m: i64| {
            jx::obj(vec![
                ("t", jx::s(t)),
                ("l", jx::s("l")),
                ("f", jx::s("f")),
                ("a", jx::b(audio)),
                ("m", jx::l(m)),
            ])
        };
        let hist = jx::arr(vec![
            item("a", true, now - 1000),
            item("b", false, now - 3 * day),
            item("c", false, now - 30 * day),
        ]);
        let mut c = init(jx::obj(vec![("history", jx::s(hist.to_compact().unwrap_or_default()))]));
        let rows = c.value("stats", &format!("{{\"now\":{now},\"libCount\":7,\"libSize\":1500000}}"));
        assert_eq!(rows.len(), 8);
        let at = |n: usize| rows.at(n).unwrap().at(1).unwrap().to_java_string();
        assert_eq!(at(0), "3");
        assert_eq!(at(1), "1");
        assert_eq!(at(2), "2");
        assert_eq!(at(3), "2 / 1");
        assert_eq!(at(4), "7");
        assert_eq!(at(5), "1.4 MB");
        assert_eq!(rows.at(5).unwrap().at(2), Some(&Json::Bool(true)));
        assert_eq!(at(6), "0");
        assert_eq!(at(7), "0");
    }

    #[test]
    fn extra_args_problem_is_told_apart() {
        let mut c = no_prefs();
        assert_eq!(c.value("extra.problem", "{\"text\":\"--retries 3\"}"), Json::Null);
        let p = c.value("extra.problem", "{\"text\":\"-o x --cookies y\"}");
        assert_eq!(p.opt_string("kind", ""), "blocked");
        assert_eq!(p.opt_arr("flags").map(Json::len), Some(2));
        let p = c.value("extra.problem", "{\"text\":\"--retries 3 4\"}");
        assert_eq!(p.opt_string("kind", ""), "too-many");
        assert_eq!(p.opt_string("flag", ""), "--retries");
        assert_eq!(p.opt_string("token", ""), "4");
        let p = c.value("extra.problem", "{\"text\":\"3\"}");
        assert_eq!(p.opt_string("kind", ""), "needs-flag");
        assert_eq!(p.opt_string("token", ""), "3");
    }

    #[test]
    fn folder_and_cookies() {
        let mut c = TestCore::new();
        c.ok(
            "init",
            "{\"filesDir\":\"/data/user/0/app/files\",\"prefs\":{\"folder\":\"  My *Folder*  \",\"use_account\":true}}",
        );
        assert_eq!(c.value("folder.name", "{}"), jx::s("My Folder"));
        c.ok("pref", "{\"k\":\"folder\",\"v\":\"***\"}");
        assert_eq!(c.value("folder.name", "{}"), jx::s("YtClip"));
        let plan = c.value("cookies.plan", "{\"signedIn\":true}");
        assert_eq!(plan.opt_string("mode", ""), "write");
        assert_eq!(plan.opt_string("path", ""), "/data/user/0/app/files/cookies.txt");
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":false}").opt_string("mode", ""), "none");
        // the setting alone is not enough: the imported file has to be there
        c.ok("pref", "{\"k\":\"cookies_imported\",\"v\":true}");
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":true}").opt_string("mode", ""), "write");
        c.ok("engine.incognito", "{\"on\":true}");
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":true}").opt_string("mode", ""), "none");
        c.ok("engine.incognito", "{\"on\":false}");
        c.ok("pref", "{\"k\":\"use_account\",\"v\":false}");
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":true}").opt_string("mode", ""), "none");
    }

    #[test]
    fn the_imported_cookies_file_is_used_when_it_is_there() {
        let dir = std::env::temp_dir().join(format!("ytclip-cookies-{}", std::process::id()));
        let _ = std::fs::create_dir_all(&dir);
        let file = dir.join("cookies.txt");
        std::fs::write(&file, "# Netscape HTTP Cookie File\n").unwrap_or_else(|e| panic!("{e}"));
        let mut c = TestCore::new();
        let args = jx::obj(vec![
            ("filesDir", jx::s(dir.to_string_lossy().to_string())),
            ("prefs", jx::obj(vec![("cookies_imported", jx::b(true))])),
        ])
        .to_compact()
        .unwrap_or_default();
        c.ok("init", &args);
        let plan = c.value("cookies.plan", "{\"signedIn\":false}");
        assert_eq!(plan.opt_string("mode", ""), "file");
        assert_eq!(plan.opt_string("path", ""), file.to_string_lossy());
        // signed in as well: the imported file wins
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":true}").opt_string("mode", ""), "file");
        std::fs::remove_file(&file).unwrap_or_else(|e| panic!("{e}"));
        assert_eq!(c.value("cookies.plan", "{\"signedIn\":true}").opt_string("mode", ""), "write");
        let _ = std::fs::remove_dir(&dir);
    }

    #[test]
    fn log_keeps_the_last_lines() {
        let mut c = no_prefs();
        let all: Vec<String> = (0..250).map(|n| format!("line {n}")).collect();
        let args = jx::obj(vec![("text", jx::s(all.join("\n")))]).to_compact().unwrap_or_default();
        let read = text(&c.value("log.read", &args));
        let out: Vec<&str> = read.lines().collect();
        assert_eq!(out.len(), 200);
        assert_eq!(out[0], "line 50");
        assert_eq!(out[199], "line 249");
        assert_eq!(c.value("log.read", "{\"text\":\"\"}"), jx::s(""));
        // The file ends with a line end: that is not one more line.
        let args = jx::obj(vec![("text", jx::s(format!("{}\n", all.join("\n"))))]).to_compact().unwrap_or_default();
        let read = text(&c.value("log.read", &args));
        let out: Vec<&str> = read.lines().collect();
        assert_eq!(out.len(), 200);
        assert_eq!(out[0], "line 50");
        assert_eq!(out[199], "line 249");
        assert_eq!(c.value("log.read", "{\"text\":\"a\\nb\"}"), jx::s("a\nb"));
        assert_eq!(c.value("log.read", "{\"text\":\"a\\r\\nb\\r\"}"), jx::s("a\nb"));
        assert_eq!(c.value("log.read", "{\"text\":\"\\n\"}"), jx::s(""));
        let fx = c.effects("log.clear", "{}");
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "deleteFile");
        // A command takes the time from its own arguments: the line is stamped with it.
        let fx = c.effects("log.add", "{\"line\":\"OK  a -> b\",\"now\":1709249400000}");
        assert_eq!(fx.len(), 1);
        let fx = fx[0].clone();
        assert_eq!(fx.opt_string("do", ""), "log");
        assert_eq!(fx.opt_string("text", ""), "2024-02-29 23:30:00  OK  a -> b\n");
        assert_eq!(fx.opt_long("maxBytes", 0), 262_144);
        assert_eq!(fx.opt_int("keepLines", 0), 400);
    }

    #[test]
    fn stamps_the_local_time() {
        assert_eq!(stamp_at(0, 0), "1970-01-01 00:00:00");
        assert_eq!(stamp_at(1_709_249_400_000, 0), "2024-02-29 23:30:00");
        assert_eq!(stamp_at(1_709_249_400_000, 120), "2024-03-01 01:30:00");
        assert_eq!(stamp_at(1_709_249_400_000, -300), "2024-02-29 18:30:00");
        assert_eq!(stamp_at(-1, 0), "1969-12-31 23:59:59");
    }

    #[test]
    fn presets_export_and_import_round_trip_and_validate() {
        let mut c = no_prefs();
        let exported = text(&c.value(
            "presets.export",
            r#"{"name":"Podcast MP3","q":"a128","precise":true,"subs":true,"lang":"en","embed":false,"only":false,"sponsor":true}"#,
        ));
        let args = jx::obj(vec![("text", jx::s(exported))]).to_compact().unwrap_or_default();
        let imported = c.value("presets.import", &args);
        assert_eq!(imported.opt_string("name", ""), "Podcast MP3");
        assert_eq!(imported.opt_string("q", ""), "a128");
        assert_eq!(imported.opt_bool("precise", false), true);
        assert_eq!(imported.opt_bool("subs", false), true);
        assert_eq!(imported.opt_string("lang", ""), "en");
        assert_eq!(imported.opt_bool("sponsor", false), true);

        // Rejects empty, malformed, unsupported version, or missing name/q
        assert_eq!(c.value("presets.import", r#"{"text":""}"#), Json::Null);
        assert_eq!(c.value("presets.import", r#"{"text":"nope"}"#), Json::Null);
        assert_eq!(c.value("presets.import", r#"{"text":"{\"v\":99,\"preset\":{\"name\":\"X\",\"q\":\"v720\"}}"}"#), Json::Null);
        assert_eq!(c.value("presets.import", r#"{"text":"{\"v\":1,\"preset\":{\"name\":\"\",\"q\":\"v720\"}}"}"#), Json::Null);
        assert_eq!(c.value("presets.import", r#"{"text":"{\"v\":1,\"preset\":{\"name\":\"NoQ\",\"q\":\"\"}}"}"#), Json::Null);

        // Accepts bare preset object and fills default language
        let bare = c.value("presets.import", r#"{"text":"{\"name\":\"Quick 720p\",\"q\":\"v720\"}"}"#);
        assert_eq!(bare.opt_string("name", ""), "Quick 720p");
        assert_eq!(bare.opt_string("q", ""), "v720");
        assert_eq!(bare.opt_string("lang", ""), ".*-orig");
    }

    #[test]
    fn storage_breakdown_categorizes_by_mime() {
        let mut c = no_prefs();
        let out = c.value(
            "storage.breakdown",
            r#"{"items":[{"mime":"video/mp4","size":100},{"mime":"VIDEO/webm","size":50},{"mime":"audio/mpeg","size":30},{"mime":"audio/mp4","size":20},{"mime":"application/x-subrip","size":5},{"mime":"video/mp4","size":0}],"tempBytes":10,"cacheBytes":25}"#,
        );
        assert_eq!(out.opt_long("videosBytes", -1), 150);
        assert_eq!(out.opt_long("audioBytes", -1), 50);
        assert_eq!(out.opt_long("subtitlesBytes", -1), 5);
        assert_eq!(out.opt_long("libraryBytes", -1), 205);
        assert_eq!(out.opt_long("tempBytes", -1), 10);
        assert_eq!(out.opt_long("cacheBytes", -1), 25);
        assert_eq!(out.opt_long("cleanableBytes", -1), 35);
        assert_eq!(out.opt_long("totalBytes", -1), 240);
    }
}
