//! The logic of YtClip that is not a screen: the queue, the download flow, the requests to yt-dlp,
//! the video details, the presets, the history, the backup and the statistics.
//!
//! Everything here is plain data and rules: the Kotlin side asks for a decision (`call_json`),
//! carries out what comes back (an effect) and tells the result. The files of the app (the queue,
//! the work folders, the details of a video) are read and written here; whatever needs an Android
//! class (the settings, notifications, MediaStore, yt-dlp) is an effect. That keeps the rules in
//! one language and lets them be tested on the development machine.
//!
//! A command is a name and a JSON object with the time in `now` (milliseconds), `off` (the offset
//! of the device's time zone in minutes) and the command's own fields. The answer is
//! `{"ok":{"v":…,"fx":[…]}}`, `{"error":…}` or `{"panic":…}`. `fx` lists what the Kotlin side has
//! to do: write a file, start a download, show a notification, store a setting.

// The download flow is moved here step by step: what the next step adds is not dead code yet.
#![allow(dead_code)]

pub mod jsonx;

mod flow;
mod meta;
mod model;
mod qualities;
mod queue;
mod request;
mod screen;
mod selftest;
mod store;

use std::sync::{Mutex, MutexGuard};

use crate::core::jsonx::{self as jx, Json};
use crate::port;

/// One effect: what to do (`do`) and its fields.
pub(crate) fn fx(do_: &str, pairs: Vec<(&str, Json)>) -> Json {
    let mut all: Vec<(&str, Json)> = Vec::with_capacity(pairs.len() + 1);
    all.push(("do", jx::s(do_)));
    all.extend(pairs);
    jx::obj(all)
}

/// The kind of a setting, as the backup file and the effects name it.
fn kind_of(value: &Json) -> &'static str {
    match value {
        Json::Bool(_) => "b",
        Json::Int(_) => "i",
        Json::Long(_) => "l",
        Json::Double(_) => "f",
        Json::Arr(_) => "ss",
        _ => "s",
    }
}

/// A setting value as the Kotlin side keeps it: `l` is a long, `f` a float, `i` an int; anything
/// else is the value as JSON read it.
fn typed(value: &Json, kind: &str) -> Json {
    match (kind, value) {
        ("l", Json::Int(v)) => Json::Long(i64::from(*v)),
        ("l", Json::Double(v)) => Json::Long(*v as i64),
        ("f", Json::Int(v)) => Json::Double(f64::from(*v)),
        ("f", Json::Long(v)) => Json::Double(*v as f64),
        ("i", Json::Long(v)) => Json::Int(*v as i32),
        ("i", Json::Double(v)) => Json::Int(*v as i32),
        _ => value.clone(),
    }
}

/// `getBoolean(key, default)`.
pub(crate) fn pref_bool(prefs: &Json, key: &str, default: bool) -> bool {
    match prefs.get(key) {
        Some(Json::Bool(v)) => *v,
        _ => default,
    }
}
pub(crate) fn pref_int(prefs: &Json, key: &str, default: i32) -> i32 {
    prefs.get(key).and_then(Json::to_integer).unwrap_or(default)
}
pub(crate) fn pref_long(prefs: &Json, key: &str, default: i64) -> i64 {
    prefs.get(key).and_then(Json::to_long).unwrap_or(default)
}
/// `getString(key, default) ?: default`.
pub(crate) fn pref_str(prefs: &Json, key: &str, default: &str) -> String {
    match prefs.get(key) {
        Some(Json::Str(v)) => v.clone(),
        _ => default.to_string(),
    }
}

/// The text of a resource in the user's language; the resource name when it is not known.
pub(crate) fn text(strings: &[(String, String)], key: &str) -> String {
    strings
        .iter()
        .find(|(k, _)| k == key)
        .map(|(_, v)| v.clone())
        .unwrap_or_else(|| key.to_string())
}

/// A text of a resource with its `%1$s` placeholders filled.
pub(crate) fn fill(strings: &[(String, String)], key: &str, args: &[String]) -> String {
    jx::format_template(&text(strings, key), args)
}

/// An argument that is a text: none when it is missing, null or not a text.
pub(crate) fn opt_text(a: &Json, name: &str) -> Option<String> {
    match a.get(name) {
        Some(Json::Str(v)) => Some(v.clone()),
        _ => None,
    }
}

/// Sets a name in an object: the place of an existing name is kept, a new name goes to the end.
pub(crate) fn put_pair(pairs: &mut Vec<(String, Json)>, name: &str, value: Json) {
    if let Some(slot) = pairs.iter_mut().find(|(k, _)| k == name) {
        slot.1 = value;
    } else {
        pairs.push((name.to_string(), value));
    }
}

/// The folders the app works in; everything else is derived from them.
#[derive(Clone, Default)]
pub(crate) struct Paths {
    pub(crate) files_dir: String,
    pub(crate) cache_dir: String,
    pub(crate) tasks_root: String,
}

impl Paths {
    pub(crate) fn queue_file(&self) -> String {
        jx::join_path(&self.files_dir, "queue.json")
    }
    pub(crate) fn cookie_file(&self) -> String {
        jx::join_path(&self.files_dir, "cookies.txt")
    }
    pub(crate) fn yt_cache(&self) -> String {
        jx::join_path(&self.files_dir, "ytdlp-cache")
    }
    pub(crate) fn log_file(&self) -> String {
        jx::join_path(&self.files_dir, "download.log")
    }
}

/// Everything the core remembers between two commands.
pub(crate) struct Core {
    /// The `ytclip` settings, as a JSON object: `true`, `1`, `1L`, `1.5f`, `"text"` or a list of
    /// texts (a string set).
    pub(crate) prefs: Json,
    /// The texts of the app in the user's language, by resource name.
    pub(crate) strings: Vec<(String, String)>,
    pub(crate) paths: Paths,
    pub(crate) attached: bool,
    pub(crate) ready: bool,
    pub(crate) turbo_ok: bool,
    pub(crate) ffmpeg_ok: bool,
    pub(crate) version: String,
    pub(crate) incognito: bool,
    pub(crate) next_id: i32,
    /// The queue, newest first.
    pub(crate) tasks: Vec<model::Task>,
    /// The watchdog job stopped the downloads: the queue waits for its next run.
    pub(crate) held: bool,
    /// The details read from the player API, by video id, with the time they were read.
    pub(crate) meta_cache: Vec<(String, i64, Json)>,
    /// The file types Android knows, by extension (`mp4` → `video/mp4`), for the files of a
    /// finished download.
    pub(crate) mimes: Vec<(String, String)>,
    /// The digit zero and the decimal separator of the device's locale, for the numbers the core
    /// shows (a speed with a decimal).
    pub(crate) zero: char,
    pub(crate) point: char,
    pub(crate) fx: Vec<Json>,
    pub(crate) seq: u64,
    pub(crate) now: i64,
    pub(crate) off: i32,
    /// What the screens remember: the open tab, what is typed in the search boxes …
    pub(crate) ui: screen::Screen,
}

impl Core {
    pub(crate) fn new() -> Core {
        Core {
            prefs: Json::Obj(Vec::new()),
            strings: Vec::new(),
            paths: Paths::default(),
            attached: false,
            ready: false,
            turbo_ok: false,
            ffmpeg_ok: false,
            version: String::new(),
            incognito: false,
            next_id: 1,
            tasks: Vec::new(),
            held: false,
            meta_cache: Vec::new(),
            mimes: Vec::new(),
            zero: '0',
            point: '.',
            fx: Vec::new(),
            seq: 0,
            now: 0,
            off: 0,
            ui: screen::Screen::default(),
        }
    }

    // ---- texts ----

    /// The text of a resource in the user's language; the resource name when it is not known.
    pub(crate) fn s(&self, key: &str) -> String {
        text(&self.strings, key)
    }

    /// A text of a resource with its `%1$s` placeholders filled.
    pub(crate) fn f(&self, key: &str, args: &[String]) -> String {
        fill(&self.strings, key, args)
    }

    // ---- settings ----

    pub(crate) fn pref_bool(&self, key: &str, default: bool) -> bool {
        pref_bool(&self.prefs, key, default)
    }
    pub(crate) fn pref_int(&self, key: &str, default: i32) -> i32 {
        pref_int(&self.prefs, key, default)
    }
    pub(crate) fn pref_long(&self, key: &str, default: i64) -> i64 {
        pref_long(&self.prefs, key, default)
    }
    /// `getString(key, default) ?: default`.
    pub(crate) fn pref_str(&self, key: &str, default: &str) -> String {
        pref_str(&self.prefs, key, default)
    }
    /// `getString(key, null)`.
    pub(crate) fn pref_opt_str(&self, key: &str) -> Option<String> {
        match self.prefs.get(key) {
            Some(Json::Str(v)) => Some(v.clone()),
            _ => None,
        }
    }
    /// `getStringSet(key, emptySet())`.
    pub(crate) fn pref_set(&self, key: &str) -> Vec<String> {
        match self.prefs.get(key) {
            Some(Json::Arr(items)) => items.iter().map(Json::to_java_string).collect(),
            _ => Vec::new(),
        }
    }
    /// The settings as the Kotlin side holds them: the value of every key and, in `types`, the kind
    /// of the values JSON cannot tell apart (`l` for a long, `f` for a float, `i` for an int).
    pub(crate) fn set_prefs(&mut self, prefs: &Json, types: Option<&Json>) {
        let mut pairs: Vec<(String, Json)> = Vec::new();
        for (key, value) in prefs.pairs() {
            let kind = types.and_then(|t| t.get(key)).map(Json::to_java_string).unwrap_or_default();
            pairs.push((key.clone(), typed(value, &kind)));
        }
        self.prefs = Json::Obj(pairs);
    }

    /// Stores a setting and has the Kotlin side write it. The effect names the kind of the value,
    /// so that a long is not written as an int and a float not as a text.
    pub(crate) fn put_pref(&mut self, key: &str, value: Json) {
        if let Json::Obj(pairs) = &mut self.prefs {
            put_pair(pairs, key, value.clone());
        }
        self.fx.push(fx(
            "pref",
            vec![("k", jx::s(key)), ("t", jx::s(kind_of(&value))), ("v", value)],
        ));
    }
    pub(crate) fn remove_pref(&mut self, key: &str) {
        if let Json::Obj(pairs) = &mut self.prefs {
            pairs.retain(|(k, _)| k != key);
        }
        self.fx.push(fx("prefRemove", vec![("k", jx::s(key))]));
    }

    // ---- time ----

    /// Minutes since midnight in the device's time zone.
    pub(crate) fn minute_of_day(&self) -> i32 {
        let local = self.now.div_euclid(60_000) + i64::from(self.off);
        local.rem_euclid(1440) as i32
    }

    /// `yyyy-MM-dd HH:mm:ss` in the device's time zone.
    pub(crate) fn stamp(&self) -> String {
        store::stamp_at(self.now, self.off)
    }

    // ---- commands ----

    pub(crate) fn dispatch(&mut self, cmd: &str, a: &Json) -> Result<Json, String> {
        match cmd {
            "init" => self.init(a),
            "pref" => self.pref_changed(a),
            "presets.load" => self.presets_load_cmd(),
            "presets.save" => self.presets_save_cmd(a),
            "presets.delete" => self.presets_delete_cmd(a),
            "presets.site" => self.presets_site_cmd(a),
            "presets.saveSite" => self.presets_save_site_cmd(a),
            "presets.export" => self.presets_export_cmd(a),
            "presets.import" => self.presets_import_cmd(a),
            "storage.breakdown" => self.storage_breakdown_cmd(a),
            "history.all" => self.history_all_cmd(),
            "history.add" => self.history_add_cmd(a),
            "history.clear" => self.history_clear_cmd(),
            "history.csv" => self.history_csv_cmd(a),
            "log.add" => {
                self.log_line(&a.opt_string("line", ""));
                Ok(Json::Null)
            }
            "log.read" => self.log_read_cmd(a),
            "log.clear" => self.log_clear_cmd(),
            "done.has" => self.done_has_cmd(a),
            "done.add" => self.done_add_cmd(a),
            "done.count" => self.done_count_cmd(),
            "done.clear" => self.done_clear_cmd(),
            "sites.load" => self.sites_load_cmd(),
            "sites.add" => self.sites_add_cmd(a),
            "sites.remove" => self.sites_remove_cmd(a),
            "backup.write" => self.backup_write_cmd(),
            "backup.read" => self.backup_read_cmd(a),
            "stats" => self.stats_cmd(a),
            "extra.problem" => self.extra_problem_cmd(a),
            "folder.name" => Ok(jx::s(self.folder_name())),
            "cookies.plan" => self.cookies_plan_cmd(a),
            "q.list" => self.q_list_cmd(a),
            "q.select" => self.q_select_cmd(a),
            "q.clipFraction" => self.q_clip_fraction_cmd(a),
            "meta.thumb" => self.meta_thumb_cmd(a),
            "msg.of" => {
                let fallback = a.opt_string("fallback", "");
                Ok(jx::s(match opt_text(a, "message") {
                    Some(message) => jx::msg_of(&message, &fallback),
                    None => fallback,
                }))
            }
            "done.seed" => self.done_seed_cmd(),
            "selftest" => Ok(selftest::run()),
            "ui" => self.ui_cmd(a),
            // ---- the engine and the browser ----
            "engine.ready" => {
                self.turbo_ok = a.opt_bool("turboOk", false);
                self.ffmpeg_ok = a.opt_bool("ffmpegOk", false);
                self.ready = true;
                Ok(Json::Null)
            }
            "engine.incognito" => {
                self.incognito = a.opt_bool("on", false);
                Ok(Json::Null)
            }
            // ---- the queue ----
            "queue.nextId" => Ok(jx::i(self.next_id)),
            "queue.setNextId" => {
                self.next_id = a.opt_int("nextId", self.next_id);
                Ok(Json::Null)
            }
            "queue.add" => self.queue_add_cmd(a),
            "queue.view" => Ok(Json::Arr(self.tasks.iter().map(model::Task::view_json).collect())),
            "queue.save" => self.queue_save_cmd(),
            "queue.restore" => self.queue_restore_cmd(),
            "queue.sweep" => Ok(jx::l(self.sweep_orphans())),
            "queue.clearTemp" => self.queue_clear_temp_cmd(),
            "queue.pump" => self.queue_pump_cmd(),
            "queue.hold" => self.queue_hold_cmd(),
            "queue.release" => {
                self.held = false;
                Ok(Json::Null)
            }
            "queue.startNow" => self.queue_start_now_cmd(a),
            "queue.pause" => self.queue_pause_cmd(a),
            "queue.resume" => self.queue_resume_cmd(a),
            "queue.cancel" => self.queue_cancel_cmd(a),
            "queue.cancelAll" => self.queue_cancel_all_cmd(),
            "queue.pauseAll" => self.queue_pause_all_cmd(),
            "queue.resumeAll" => self.queue_resume_all_cmd(),
            "queue.runNext" => self.queue_run_next_cmd(a),
            "queue.retryFailed" => self.queue_retry_failed_cmd(),
            "queue.clearFailed" => self.queue_clear_failed_cmd(),
            "queue.summary" => Ok(self.queue_summary()),
            // ---- one download ----
            "task.next" => self.task_next_cmd(a),
            "task.info" => self.task_info_cmd(a),
            "task.request" => self.task_request_cmd(a),
            "task.line" => self.task_line_cmd(a),
            "task.monitor" => self.task_monitor_cmd(a),
            "task.executed" => self.task_executed_cmd(a),
            "task.attemptFailed" => self.task_attempt_failed_cmd(a),
            "task.trimPlan" => self.task_trim_plan_cmd(a),
            "task.trimEnd" => self.task_trim_end_cmd(a),
            "task.trimmed" => self.task_trimmed_cmd(a),
            "task.savePlan" => self.task_save_plan_cmd(a),
            "task.saved" => self.task_saved_cmd(a),
            "task.fail" => self.task_fail_cmd(a),
            "task.finished" => self.task_finished_cmd(a),
            // ---- video details, playlists, the player API ----
            "info.request" => self.info_request_cmd(a),
            "info.parse" => self.info_parse_cmd(a),
            "playlist.request" => self.playlist_request_cmd(a),
            "playlist.parse" => self.playlist_parse_cmd(a),
            "meta.videoId" => Ok(jx::s(port::meta_video_id(a.opt_string("link", ""))?)),
            "meta.clients" => Ok(meta::clients_json()),
            "meta.body" => meta::body_cmd(a),
            "meta.rich" => meta::rich_cmd(a),
            "meta.merge" => self.meta_merge_cmd(a),
            "meta.cached" => self.meta_cached_cmd(a),
            _ => Err(format!("no command `{cmd}`")),
        }
    }

    /// The folders, the settings and the texts; called again whenever the screen is rebuilt, so
    /// the texts follow a change of language.
    fn init(&mut self, a: &Json) -> Result<Json, String> {
        self.paths = Paths {
            files_dir: jx::normalize_path(&a.opt_string("filesDir", "")),
            cache_dir: jx::normalize_path(&a.opt_string("cacheDir", "")),
            tasks_root: jx::normalize_path(&a.opt_string("tasksRoot", "")),
        };
        if let Some(prefs) = a.opt_obj("prefs") {
            self.set_prefs(prefs, a.opt_obj("pt"));
        }
        if let Some(strings) = a.opt_obj("strings") {
            self.strings = strings
                .pairs()
                .iter()
                .map(|(k, v)| (k.clone(), v.to_java_string()))
                .collect();
        }
        if let Some(mimes) = a.opt_obj("mimes") {
            self.mimes = mimes
                .pairs()
                .iter()
                .filter_map(|(k, v)| match v {
                    Json::Str(text) => Some((k.to_lowercase(), text.clone())),
                    _ => None,
                })
                .collect();
        }
        if let Some(zero) = opt_text(a, "zero") {
            self.zero = zero.chars().next().unwrap_or('0');
        }
        if let Some(point) = opt_text(a, "point") {
            self.point = point.chars().next().unwrap_or('.');
        }
        self.attached = true;
        Ok(Json::Null)
    }

    /// A setting was changed on the Kotlin side: the mirror follows, nothing is written back.
    fn pref_changed(&mut self, a: &Json) -> Result<Json, String> {
        let key = a.opt_string("k", "");
        if a.is_null("v") {
            if let Json::Obj(pairs) = &mut self.prefs {
                pairs.retain(|(k, _)| k != &key);
            }
        } else if let (Json::Obj(pairs), Some(value)) = (&mut self.prefs, a.get("v")) {
            put_pair(pairs, &key, typed(value, &a.opt_string("t", "")));
        }
        Ok(Json::Null)
    }
}

static STATE: Mutex<Option<Core>> = Mutex::new(None);

fn lock() -> MutexGuard<'static, Option<Core>> {
    STATE.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn reply(key: &str, value: Json) -> String {
    match jx::obj(vec![(key, value)]).to_compact() {
        Ok(text) => text,
        Err(message) => jx::obj(vec![("error", jx::s(format!("reply: {message}")))])
            .to_compact()
            .unwrap_or_else(|_| "{\"error\":\"reply\"}".to_string()),
    }
}

/// The message of a panic, whatever it was thrown with.
pub(crate) fn panic_text(panic: Box<dyn std::any::Any + Send>) -> String {
    panic
        .downcast_ref::<&str>()
        .map(ToString::to_string)
        .or_else(|| panic.downcast_ref::<String>().cloned())
        .unwrap_or_else(|| "panic".to_string())
}

/// Runs the command `cmd` with the JSON object `args`; never unwinds into the caller.
pub fn call_json(cmd: &str, args: &str) -> String {
    let result = std::panic::catch_unwind(|| -> Result<Json, String> {
        let a = jx::parse_object(args).map_err(|e| format!("arguments: {e}"))?;
        let mut guard = lock();
        let core = guard.get_or_insert_with(Core::new);
        core.now = a.opt_long("now", 0);
        core.off = a.opt_int("off", 0);
        // Every command may carry the settings as they are now, so the mirror never lags behind a
        // change made on the Kotlin side.
        if let Some(prefs) = a.opt_obj("prefs") {
            core.set_prefs(prefs, a.opt_obj("pt"));
        }
        core.fx.clear();
        let value = core.dispatch(cmd, &a);
        let effects = Json::Arr(std::mem::take(&mut core.fx));
        Ok(jx::obj(vec![("v", value?), ("fx", effects)]))
    });
    match result {
        Ok(Ok(value)) => reply("ok", value),
        Ok(Err(message)) => reply("error", Json::Str(message)),
        Err(panic) => reply("panic", Json::Str(panic_text(panic))),
    }
}

/// A core of its own for a test, so the tests do not share one state.
#[cfg(test)]
pub(crate) mod testing {
    use super::*;

    pub(crate) struct TestCore(pub(crate) Core);

    impl TestCore {
        pub(crate) fn new() -> TestCore {
            TestCore(Core::new())
        }

        /// The command as `call_json` runs it, without the JSON text around the answer.
        pub(crate) fn run(&mut self, cmd: &str, args: &str) -> Result<Json, String> {
            let a = jx::parse_object(args).unwrap_or_else(|e| panic!("{cmd}: {args}: {e}"));
            self.0.now = a.opt_long("now", 0);
            self.0.off = a.opt_int("off", 0);
            if let Some(prefs) = a.opt_obj("prefs") {
                self.0.set_prefs(prefs, a.opt_obj("pt"));
            }
            self.0.fx.clear();
            let value = self.0.dispatch(cmd, &a);
            let effects = Json::Arr(std::mem::take(&mut self.0.fx));
            value.map(|v| jx::obj(vec![("v", v), ("fx", effects)]))
        }

        pub(crate) fn ok(&mut self, cmd: &str, args: &str) -> Json {
            self.run(cmd, args).unwrap_or_else(|e| panic!("{cmd}: {e}"))
        }

        /// The value of the answer whatever its type.
        pub(crate) fn value(&mut self, cmd: &str, args: &str) -> Json {
            self.ok(cmd, args).get("v").cloned().unwrap_or(Json::Null)
        }

        pub(crate) fn effects(&mut self, cmd: &str, args: &str) -> Vec<Json> {
            self.ok(cmd, args).opt_arr("fx").map(|a| a.items().to_vec()).unwrap_or_default()
        }

        pub(crate) fn error(&mut self, cmd: &str, args: &str) -> String {
            self.run(cmd, args).err().unwrap_or_else(|| panic!("{cmd}: no error"))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn answers_with_the_value_or_the_error() {
        let text = call_json("folder.name", "{}");
        assert_eq!(text, "{\"ok\":{\"v\":\"YtClip\",\"fx\":[]}}");
        assert_eq!(call_json("no.such.command", "{}"), "{\"error\":\"no command `no.such.command`\"}");
        assert!(call_json("folder.name", "not json").starts_with("{\"error\":\"arguments: "));
        assert_eq!(call_json("folder.name", "[]"), "{\"error\":\"arguments: Value [] of type org.json.JSONArray cannot be converted to JSONObject\"}");
    }

    #[test]
    fn keeps_the_settings_in_step() {
        let mut c = testing::TestCore::new();
        c.ok("init", "{\"prefs\":{\"a\":true,\"n\":3,\"folder\":\"x\"}}");
        assert_eq!(c.value("folder.name", "{}"), jx::s("x"));
        c.ok("pref", "{\"k\":\"folder\",\"v\":\"My Folder\"}");
        assert_eq!(c.value("folder.name", "{}"), jx::s("My Folder"));
        c.ok("pref", "{\"k\":\"folder\",\"v\":null}");
        assert_eq!(c.value("folder.name", "{}"), jx::s("YtClip"));
        assert_eq!(c.0.pref_bool("a", false), true);
        assert_eq!(c.0.pref_int("n", 0), 3);
        assert_eq!(c.0.pref_str("n", "none"), "none");
    }

    #[test]
    fn keeps_the_kind_of_a_setting() {
        let mut c = testing::TestCore::new();
        c.ok(
            "init",
            "{\"prefs\":{\"n\":5,\"f\":2,\"i\":7},\"pt\":{\"n\":\"l\",\"f\":\"f\",\"i\":\"i\"}}",
        );
        assert_eq!(c.0.prefs.get("n"), Some(&Json::Long(5)));
        assert_eq!(c.0.prefs.get("f"), Some(&Json::Double(2.0)));
        assert_eq!(c.0.prefs.get("i"), Some(&Json::Int(7)));
        // a command may carry the settings again, as they are now
        c.ok("history.add", "{\"t\":\"T\",\"l\":\"l\",\"f\":\"f\",\"a\":false,\"m\":1,\"prefs\":{\"folder\":\"New\"}}");
        assert_eq!(c.value("folder.name", "{}"), jx::s("New"));
        let fx = c.effects("done.add", "{\"link\":\"https://youtu.be/abcdefghijk\"}");
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "done_ids");
        assert_eq!(fx[0].opt_string("t", ""), "s");
    }

    #[test]
    fn takes_the_time_from_the_request() {
        let mut c = testing::TestCore::new();
        // 2024-02-29 23:30:00 UTC, two hours ahead of it.
        c.ok("init", "{\"now\":1709249400000,\"off\":120}");
        assert_eq!(c.0.stamp(), "2024-03-01 01:30:00");
        assert_eq!(c.0.minute_of_day(), 90);
    }
}
