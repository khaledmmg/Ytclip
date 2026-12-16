//! The download queue: the tasks, how they are saved and brought back, and the work folders left
//! behind by downloads that are no longer there.

use std::collections::HashSet;
use std::path::Path;

use crate::core::jsonx::{self as jx, Json};
use crate::core::model::{queue_document, Opts, St, Step, Task};
use crate::core::{opt_text, Core};

/// The size of a file, or of everything in a folder (what `File.walkTopDown()` adds up).
pub(crate) fn path_size(path: &Path) -> i64 {
    let Ok(meta) = std::fs::metadata(path) else {
        return 0;
    };
    if !meta.is_dir() {
        return meta.len() as i64;
    }
    let mut total: i64 = 0;
    let Ok(entries) = std::fs::read_dir(path) else {
        return 0;
    };
    for entry in entries.flatten() {
        let child = entry.path();
        match entry.file_type() {
            // a link to a folder is not walked into
            Ok(kind) if kind.is_dir() => total += path_size(&child),
            Ok(_) => {
                total += std::fs::metadata(&child)
                    .map(|m| if m.is_file() { m.len() } else { 0 })
                    .unwrap_or(0) as i64
            }
            Err(_) => {}
        }
    }
    total
}

/// `File.deleteRecursively()`: a file or a folder, whatever fails is left as it is.
pub(crate) fn remove_any(path: &Path) {
    let is_dir = std::fs::symlink_metadata(path)
        .map(|m| m.file_type().is_dir())
        .unwrap_or(false);
    let _ = if is_dir {
        std::fs::remove_dir_all(path)
    } else {
        std::fs::remove_file(path)
    };
}

/// Everything in a work folder; the folder itself stays.
pub(crate) fn clean_children(dir: &str) {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        remove_any(&entry.path());
    }
}

impl Core {
    /// The place of a task in the queue.
    pub(crate) fn task_at(&self, id: i32) -> Option<usize> {
        self.tasks.iter().position(|t| t.id == id)
    }

    /// Puts a download at the top of the queue (newest first). The id given is used when it is
    /// free, otherwise the next one is taken; the task as the screens read it is answered.
    pub(crate) fn queue_add_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let mut id = a.opt_int("id", 0);
        if id <= 0 || self.tasks.iter().any(|t| t.id == id) {
            id = self.next_id;
        }
        self.next_id = self.next_id.max(id.saturating_add(1));
        let mut t = Task::new(
            id,
            a.opt_string("link", ""),
            a.opt_string("title", ""),
            Opts::from_json(a.get("o").unwrap_or(&Json::Null)),
            jx::normalize_path(&a.opt_string("dir", "")),
        );
        t.need_info = a.opt_bool("needInfo", false);
        t.info = opt_text(a, "info");
        t.thumb_url = a.opt_string("thumbUrl", "");
        t.duration = a.opt_int("duration", 0);
        t.est = a.opt_long("est", 0);
        let view = t.view_json();
        self.tasks.insert(0, t);
        Ok(view)
    }

    /// Writes the queue to disk so it can be brought back after the app process is killed. The
    /// file is tiny, so it is written synchronously; a temporary file keeps it valid if the
    /// process dies mid-write.
    pub(crate) fn queue_save_cmd(&mut self) -> Result<Json, String> {
        if !self.attached {
            return Ok(jx::b(false));
        }
        let text = queue_document(&self.tasks, self.next_id);
        let path = self.paths.queue_file();
        let tmp = format!("{path}.tmp");
        if std::fs::write(&tmp, text.as_bytes()).is_err() {
            return Ok(jx::b(false));
        }
        if std::fs::rename(&tmp, &path).is_err() {
            let _ = std::fs::write(&path, text.as_bytes());
            let _ = std::fs::remove_file(&tmp);
        }
        Ok(jx::b(true))
    }

    /// Brings back the queue saved before the process was killed. Downloads that were running
    /// start again as queued. Only folders the app itself created for a download are taken.
    pub(crate) fn queue_restore_cmd(&mut self) -> Result<Json, String> {
        let Ok(content) = std::fs::read_to_string(self.paths.queue_file()) else {
            return Ok(jx::i(0));
        };
        let Ok(doc) = jx::parse_object(&content) else {
            return Ok(jx::i(0));
        };
        self.next_id = self.next_id.max(doc.opt_int("nextId", 1));
        let Some(arr) = doc.opt_arr("tasks") else {
            return Ok(jx::i(0));
        };
        let root = self.paths.tasks_root.clone();
        let mut used: HashSet<i32> = HashSet::new();
        let mut restored = 0;
        for j in arr.items() {
            if !j.is_obj() {
                continue;
            }
            let link = j.opt_string("link", "");
            let Some(o) = j.opt_obj("o") else {
                continue;
            };
            if link.is_empty() {
                continue;
            }
            let dir = jx::normalize_path(&j.opt_string("dir", ""));
            if jx::file_name(&dir).is_empty() || jx::file_parent_abs(&dir, "") != Some(root.clone()) {
                continue;
            }
            let mut id = j.opt_int("id", 0);
            if id <= 0 || !used.insert(id) {
                id = self.next_id;
                self.next_id += 1;
            }
            self.next_id = self.next_id.max(id.saturating_add(1));
            let title = j.opt_string("title", "");
            let mut t = Task::new(
                id,
                link.clone(),
                if title.is_empty() { link } else { title },
                Opts::from_json(o),
                dir.clone(),
            );
            let st = St::from_name(&j.opt_string("st", "QUEUED"));
            // a new process: the retry count starts again and the partly downloaded files are kept
            t.st = if st == St::Running { St::Queued } else { st };
            t.pct = j.opt_double("pct", -1.0) as f32;
            t.est = j.opt_long("est", 0);
            t.duration = j.opt_int("duration", 0);
            t.thumb_url = j.opt_string("thumbUrl", "");
            t.err = j.opt_string("err", "");
            t.err_full = j.opt_string("errFull", "");
            t.note = j.opt_string("note", "");
            t.waiting = j.opt_bool("waiting", false);
            let _ = std::fs::create_dir_all(&dir);
            self.tasks.push(t);
            restored += 1;
        }
        Ok(jx::i(restored))
    }

    /// Deletes work folders left behind by downloads that no longer exist (after a crash or a
    /// kill). The bytes freed.
    pub(crate) fn sweep_orphans(&self) -> i64 {
        let keep: HashSet<&str> = self.tasks.iter().map(|t| t.dir.as_str()).collect();
        let mut freed: i64 = 0;
        let Ok(entries) = std::fs::read_dir(&self.paths.tasks_root) else {
            return 0;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            if !keep.contains(path.to_string_lossy().as_ref()) {
                freed += path_size(&path);
                remove_any(&path);
            }
        }
        freed
    }

    /// Deletes temporary files the app does not need: what is in the cache folder (the details
    /// of videos no download waits for) and the yt-dlp cache. Folders of running downloads are
    /// kept. The bytes freed.
    pub(crate) fn queue_clear_temp_cmd(&mut self) -> Result<Json, String> {
        let mut keep: HashSet<String> = HashSet::new();
        for t in &self.tasks {
            keep.insert(t.dir.clone());
            if let Some(info) = &t.info {
                keep.insert(info.clone());
            }
        }
        let mut freed: i64 = 0;
        if let Ok(entries) = std::fs::read_dir(&self.paths.cache_dir) {
            for entry in entries.flatten() {
                let path = entry.path();
                if !keep.contains(path.to_string_lossy().as_ref()) {
                    freed += path_size(&path);
                    remove_any(&path);
                }
            }
        }
        let cache = self.paths.yt_cache();
        if Path::new(&cache).exists() {
            freed += path_size(Path::new(&cache));
            remove_any(Path::new(&cache));
        }
        if self.ready {
            freed += self.sweep_orphans();
        }
        Ok(jx::l(freed))
    }

    /// Starts the queued downloads that may start now, oldest first, up to the limit. The ids of
    /// the downloads to run are answered; each of them is now running.
    pub(crate) fn queue_pump_cmd(&mut self) -> Result<Json, String> {
        let mut begun: Vec<Json> = Vec::new();
        if !self.ready || self.held {
            return Ok(Json::Arr(begun));
        }
        let max = self.pref_int("parallel", 1).saturating_add(1);
        let mut running = self.tasks.iter().filter(|t| t.st == St::Running).count() as i32;
        let now = self.now;
        for at in (0..self.tasks.len()).rev() {
            if running >= max {
                break;
            }
            let t = &mut self.tasks[at];
            if t.st == St::Queued && !t.busy && now >= t.not_before {
                running += 1;
                t.st = St::Running;
                t.busy = true;
                t.err = String::new();
                t.phase = String::new();
                t.waiting = false;
                t.bps = 0;
                t.speed = String::new();
                t.eta = -1;
                t.pct = -1.0;
                t.note = String::new();
                t.step = Step::Wifi;
                t.run = None;
                t.monitor = None;
                begun.push(jx::i(t.id));
            }
        }
        Ok(Json::Arr(begun))
    }

    /// The watchdog job was stopped by the system: the running downloads stop so that its next
    /// run continues them. The ids of the processes to stop.
    pub(crate) fn queue_hold_cmd(&mut self) -> Result<Json, String> {
        self.held = true;
        let mut pids: Vec<Json> = Vec::new();
        for t in &mut self.tasks {
            if t.st == St::Running {
                t.st = St::Queued;
                t.bps = 0;
                t.speed = String::new();
                t.eta = -1;
                t.phase = String::new();
                t.waiting = false;
                pids.push(jx::s(t.pid()));
            }
        }
        Ok(Json::Arr(pids))
    }

    fn resume_task(t: &mut Task) {
        if t.st == St::Failed {
            clean_children(&t.dir);
            t.attempts = 0;
        }
        t.st = St::Queued;
        t.err = String::new();
        t.waiting = false;
    }

    fn pause_task(t: &mut Task) -> bool {
        if t.st != St::Running && t.st != St::Queued {
            return false;
        }
        t.st = St::Paused;
        t.err = String::new();
        t.waiting = false;
        t.bps = 0;
        t.speed = String::new();
        t.eta = -1;
        true
    }

    /// Marks a download as removed; a download that is not running is taken out of the queue and
    /// its folder is deleted at once. The id of its process to stop.
    fn cancel_task(&mut self, at: usize) -> String {
        let t = &mut self.tasks[at];
        t.gone = true;
        let pid = t.pid();
        if !t.busy {
            let dir = t.dir.clone();
            self.tasks.remove(at);
            remove_any(Path::new(&dir));
        }
        pid
    }

    /// The user wants a waiting download to run now, whatever it waits for (this run only).
    pub(crate) fn queue_start_now_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let t = &mut self.tasks[at];
        t.start_now = true;
        if t.st == St::Paused {
            Self::resume_task(t);
        }
        Ok(Json::Null)
    }

    pub(crate) fn queue_pause_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let t = &mut self.tasks[at];
        if !Self::pause_task(t) {
            return Ok(Json::Null);
        }
        Ok(jx::obj(vec![("kill", jx::s(t.pid()))]))
    }

    pub(crate) fn queue_resume_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        Self::resume_task(&mut self.tasks[at]);
        Ok(Json::Null)
    }

    pub(crate) fn queue_cancel_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        let pid = self.cancel_task(at);
        Ok(jx::obj(vec![("kill", jx::s(pid))]))
    }

    pub(crate) fn queue_cancel_all_cmd(&mut self) -> Result<Json, String> {
        let ids: Vec<i32> = self.tasks.iter().map(|t| t.id).collect();
        let mut pids: Vec<Json> = Vec::new();
        for id in ids {
            if let Some(at) = self.task_at(id) {
                pids.push(jx::s(self.cancel_task(at)));
            }
        }
        Ok(Json::Arr(pids))
    }

    pub(crate) fn queue_pause_all_cmd(&mut self) -> Result<Json, String> {
        let mut pids: Vec<Json> = Vec::new();
        for t in &mut self.tasks {
            if Self::pause_task(t) {
                pids.push(jx::s(t.pid()));
            }
        }
        Ok(Json::Arr(pids))
    }

    pub(crate) fn queue_resume_all_cmd(&mut self) -> Result<Json, String> {
        for t in &mut self.tasks {
            if t.st == St::Paused || t.st == St::Failed {
                Self::resume_task(t);
            }
        }
        Ok(Json::Null)
    }

    /// Moves a waiting download to the front of the line: it starts before the other queued
    /// downloads (the queue is newest first and starts the oldest).
    pub(crate) fn queue_run_next_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let Some(at) = self.task_at(a.opt_int("id", 0)) else {
            return Ok(Json::Null);
        };
        if self.tasks[at].st == St::Running {
            return Ok(Json::Null);
        }
        let t = self.tasks.remove(at);
        self.tasks.push(t);
        Ok(Json::Null)
    }

    pub(crate) fn queue_retry_failed_cmd(&mut self) -> Result<Json, String> {
        for t in &mut self.tasks {
            if t.st == St::Failed {
                Self::resume_task(t);
            }
        }
        Ok(Json::Null)
    }

    pub(crate) fn queue_clear_failed_cmd(&mut self) -> Result<Json, String> {
        let ids: Vec<i32> = self
            .tasks
            .iter()
            .filter(|t| t.st == St::Failed)
            .map(|t| t.id)
            .collect();
        let mut pids: Vec<Json> = Vec::new();
        for id in ids {
            if let Some(at) = self.task_at(id) {
                pids.push(jx::s(self.cancel_task(at)));
            }
        }
        Ok(Json::Arr(pids))
    }

    /// What the screens show above the list and what the service needs to know.
    pub(crate) fn queue_summary(&self) -> Json {
        let active = self
            .tasks
            .iter()
            .any(|t| t.st == St::Running || t.st == St::Queued);
        let total_speed: i64 = self
            .tasks
            .iter()
            .filter(|t| t.st == St::Running)
            .map(|t| t.bps)
            .sum();
        // bytes still expected for the downloads that are queued or running (0 when their sizes
        // are not known)
        let remaining: i64 = self
            .tasks
            .iter()
            .filter(|t| t.st == St::Running || t.st == St::Queued)
            .map(|t| {
                if t.est <= 0 {
                    return 0;
                }
                let pct = if t.pct < 0.0 {
                    0.0
                } else if t.pct > 100.0 {
                    100.0
                } else {
                    t.pct
                };
                (t.est as f64 * (1.0 - f64::from(pct) / 100.0)) as i64
            })
            .sum();
        // seconds until the running downloads are done at the current total speed, or -1
        let eta = if total_speed > 0 && remaining > 0 {
            remaining / total_speed
        } else {
            -1
        };
        jx::obj(vec![
            ("active", jx::b(active)),
            (
                "running",
                jx::i(self.tasks.iter().filter(|t| t.st == St::Running).count() as i32),
            ),
            ("totalSpeed", jx::l(total_speed)),
            ("remainingBytes", jx::l(remaining)),
            ("etaSeconds", jx::l(eta)),
            (
                "failed",
                jx::i(self.tasks.iter().filter(|t| t.st == St::Failed).count() as i32),
            ),
        ])
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    fn temp(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("ytclip-queue-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("files")).unwrap_or_else(|e| panic!("{e}"));
        std::fs::create_dir_all(dir.join("tasks")).unwrap_or_else(|e| panic!("{e}"));
        dir
    }

    fn paths(dir: &std::path::Path) -> String {
        jx::obj(vec![
            ("filesDir", jx::s(dir.join("files").to_string_lossy().to_string())),
            ("cacheDir", jx::s(dir.join("files").to_string_lossy().to_string())),
            ("tasksRoot", jx::s(dir.join("tasks").to_string_lossy().to_string())),
        ])
        .to_compact()
        .unwrap_or_default()
    }

    fn core(dir: &std::path::Path, prefs: &str) -> TestCore {
        let mut c = TestCore::new();
        let args = paths(dir).replace('}', &format!(",\"prefs\":{prefs}}}"));
        c.ok("init", &args);
        c
    }

    fn add(c: &mut TestCore, id: i32, link: &str, dir: &str, extra: &str) -> Json {
        let args = format!(
            "{{\"id\":{id},\"link\":\"{link}\",\"title\":\"T\",\"dir\":\"{dir}\",\"o\":{{\"h\":720,\"thumb\":true,\"afmt\":\"m4a\"}}{extra}}}"
        );
        c.value("queue.add", &args)
    }

    fn task(c: &mut TestCore, id: i32) -> Json {
        let all = c.value("queue.view", "{}");
        all.items()
            .iter()
            .find(|t| t.opt_int("id", 0) == id)
            .cloned()
            .unwrap_or_else(|| panic!("no task {id}"))
    }

    fn ids(c: &mut TestCore) -> Vec<i32> {
        let all = c.value("queue.view", "{}");
        all.items().iter().map(|t| t.opt_int("id", 0)).collect()
    }

    fn begun(c: &mut TestCore, args: &str) -> Vec<i32> {
        let list = c.value("queue.pump", args);
        list.items().iter().map(|v| v.to_integer().unwrap_or(0)).collect()
    }

    #[test]
    fn saves_the_file_of_v12_1_and_brings_it_back() {
        let dir = temp("save");
        let root = dir.join("tasks");
        // nothing is written before the folders are known
        assert_eq!(TestCore::new().value("queue.save", "{}"), jx::b(false));
        let mut c = core(&dir, "{}");
        let view = add(
            &mut c,
            3,
            "https://youtu.be/x",
            &root.join("abc").to_string_lossy(),
            ",\"est\":1234,\"duration\":200,\"thumbUrl\":\"https://i.ytimg.com/x\"",
        );
        assert_eq!(view.opt_int("id", 0), 3);
        assert_eq!(view.opt_string("st", ""), "QUEUED");
        assert!(!view.opt_bool("busy", true));
        assert_eq!(view.opt_long("est", 0), 1234);
        assert_eq!(c.value("queue.nextId", "{}"), jx::i(4));
        assert_eq!(c.value("queue.save", "{}"), jx::b(true));
        let text = std::fs::read_to_string(dir.join("files/queue.json")).unwrap_or_else(|e| panic!("{e}"));
        assert!(
            text.starts_with(
                "{\"nextId\":4,\"tasks\":[{\"id\":3,\"link\":\"https:\\/\\/youtu.be\\/x\",\"title\":\"T\",\"dir\":\""
            ),
            "{text}"
        );
        assert!(
            text.contains("\\/tasks\\/abc\",\"st\":\"QUEUED\",\"pct\":-1,\"attempts\":0,\"est\":1234,\"duration\":200,\"thumbUrl\":\"https:\\/\\/i.ytimg.com\\/x\""),
            "{text}"
        );
        assert!(text.ends_with("\"waiting\":false,\"o\":{\"audio\":false,\"h\":720,\"trim\":false,\"a\":0,\"bEnd\":0,\"accurate\":false,\"subLang\":null,\"embedSubs\":false,\"thumb\":true,\"skipVideo\":false,\"sponsor\":false,\"afmt\":\"m4a\",\"abr\":\"\",\"name\":\"\",\"fid\":\"\",\"fidAudio\":false}}]}"));
        assert!(!dir.join("files/queue.json.tmp").exists());

        // a new process
        let mut d = core(&dir, "{}");
        assert_eq!(d.value("queue.restore", "{}"), jx::i(1));
        let t = task(&mut d, 3);
        assert_eq!(t.opt_string("link", ""), "https://youtu.be/x");
        assert_eq!(t.opt_string("dir", ""), root.join("abc").to_string_lossy());
        assert_eq!(t.opt_long("est", 0), 1234);
        assert_eq!(t.opt_int("duration", 0), 200);
        assert_eq!(t.opt_string("thumbUrl", ""), "https://i.ytimg.com/x");
        assert_eq!(t.get_obj("o").map(|o| o.opt_int("h", 0)).unwrap_or(0), 720);
        assert!(root.join("abc").is_dir());
        assert_eq!(d.value("queue.nextId", "{}"), jx::i(4));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn takes_back_only_what_the_app_created() {
        let dir = temp("restore");
        let root = dir.join("tasks");
        let task_of = |id: i32, link: &str, dir: &str, extra: Vec<(&str, Json)>| {
            let mut pairs = vec![
                ("id", jx::i(id)),
                ("link", jx::s(link)),
                ("dir", jx::s(dir)),
                ("o", jx::obj(Vec::new())),
            ];
            pairs.extend(extra);
            jx::obj(pairs)
        };
        let saved = jx::obj(vec![
            ("nextId", jx::i(9)),
            (
                "tasks",
                jx::arr(vec![
                    // a folder of another app
                    task_of(1, "https://youtu.be/a", "/sdcard/other/abc", Vec::new()),
                    // the tasks root itself
                    task_of(2, "https://youtu.be/b", &root.to_string_lossy(), Vec::new()),
                    // no link
                    jx::obj(vec![("id", jx::i(3)), ("dir", jx::s("/x/y")), ("o", jx::obj(Vec::new()))]),
                    // no options
                    jx::obj(vec![("id", jx::i(4)), ("link", jx::s("https://youtu.be/d")), ("dir", jx::s("/x/y"))]),
                    // was running: queued again, the retry count starts again
                    task_of(
                        5,
                        "https://youtu.be/e",
                        &root.join("e").to_string_lossy(),
                        vec![
                            ("title", jx::s("")),
                            ("st", jx::s("RUNNING")),
                            ("pct", jx::d(42.5)),
                            ("attempts", jx::i(2)),
                            ("err", jx::s("old")),
                            ("waiting", jx::b(true)),
                            (
                                "o",
                                jx::obj(vec![("audio", jx::b(true)), ("subLang", jx::s("en"))]),
                            ),
                        ],
                    ),
                    // the same id again: a new one
                    task_of(
                        5,
                        "https://youtu.be/f",
                        &root.join("f").to_string_lossy(),
                        vec![("st", jx::s("PAUSED"))],
                    ),
                    // no id at all
                    task_of(
                        0,
                        "https://youtu.be/g",
                        &root.join("g").to_string_lossy(),
                        vec![("st", jx::s("NONSENSE"))],
                    ),
                    jx::s("not a task"),
                ]),
            ),
        ])
        .to_compact()
        .unwrap_or_default();
        std::fs::write(dir.join("files/queue.json"), saved).unwrap_or_else(|e| panic!("{e}"));
        let mut c = core(&dir, "{}");
        assert_eq!(c.value("queue.restore", "{}"), jx::i(3));
        assert_eq!(ids(&mut c), vec![5, 9, 10]);
        let e = task(&mut c, 5);
        assert_eq!(e.opt_string("st", ""), "QUEUED");
        assert_eq!(e.opt_string("title", ""), "https://youtu.be/e");
        assert_eq!(e.opt_int("attempts", -1), 0);
        assert_eq!(e.opt_double("pct", 0.0), 42.5);
        assert_eq!(e.opt_string("err", ""), "old");
        assert!(e.opt_bool("waiting", false));
        assert!(e.get_obj("o").map(|o| o.opt_bool("audio", false)).unwrap_or(false));
        assert_eq!(e.get_obj("o").map(|o| o.opt_string("subLang", "")).unwrap_or_default(), "en");
        assert_eq!(task(&mut c, 9).opt_string("st", ""), "PAUSED");
        assert_eq!(task(&mut c, 10).opt_string("st", ""), "QUEUED");
        assert_eq!(c.value("queue.nextId", "{}"), jx::i(11));
        assert!(root.join("e").is_dir() && root.join("f").is_dir() && root.join("g").is_dir());
        assert!(!root.join("abc").exists());
        // nothing to bring back
        std::fs::write(dir.join("files/queue.json"), "not json").unwrap_or_else(|e| panic!("{e}"));
        assert_eq!(core(&dir, "{}").value("queue.restore", "{}"), jx::i(0));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn starts_the_oldest_first_up_to_the_limit() {
        let dir = temp("pump");
        let root = dir.join("tasks");
        let mut c = core(&dir, "{\"parallel\":1}");
        for id in 1..=4 {
            add(&mut c, id, "https://youtu.be/x", &root.join(format!("d{id}")).to_string_lossy(), "");
        }
        // the engine is still starting
        assert_eq!(begun(&mut c, "{}"), Vec::<i32>::new());
        c.ok("engine.ready", "{}");
        assert_eq!(begun(&mut c, "{}"), vec![1, 2]);
        let one = task(&mut c, 1);
        assert_eq!(one.opt_string("st", ""), "RUNNING");
        assert!(one.opt_bool("busy", false));
        assert_eq!(task(&mut c, 3).opt_string("st", ""), "QUEUED");
        // nothing more starts while two run
        assert_eq!(begun(&mut c, "{}"), Vec::<i32>::new());
        // one is paused: the next one starts
        let killed = c.value("queue.pause", "{\"id\":2}");
        assert_eq!(killed.opt_string("kill", ""), "ytclip-task-2");
        assert_eq!(begun(&mut c, "{}"), vec![3]);
        // the watchdog job holds the queue
        // the processes are stopped newest first, as v12.1 does
        let held = c.value("queue.hold", "{}");
        assert_eq!(held.items().iter().map(|v| v.to_java_string()).collect::<Vec<String>>(), vec!["ytclip-task-3", "ytclip-task-1"]);
        assert_eq!(task(&mut c, 1).opt_string("st", ""), "QUEUED");
        // the stopped downloads end: until then they are still busy
        assert_eq!(begun(&mut c, "{}"), Vec::<i32>::new());
        c.ok("task.finished", "{\"id\":1}");
        c.ok("task.finished", "{\"id\":3}");
        assert_eq!(begun(&mut c, "{}"), Vec::<i32>::new());
        c.ok("queue.release", "{}");
        assert_eq!(begun(&mut c, "{}"), vec![1, 3]);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn pause_resume_cancel_and_the_front_of_the_line() {
        let dir = temp("actions");
        let root = dir.join("tasks");
        let mut c = core(&dir, "{}");
        for id in 1..=3 {
            let d = root.join(format!("d{id}"));
            std::fs::create_dir_all(&d).unwrap_or_else(|e| panic!("{e}"));
            std::fs::write(d.join("part"), "x").unwrap_or_else(|e| panic!("{e}"));
            add(&mut c, id, "https://youtu.be/x", &d.to_string_lossy(), "");
        }
        // newest first
        assert_eq!(ids(&mut c), vec![3, 2, 1]);
        // a download that is not running is removed at once, with its folder
        let killed = c.value("queue.cancel", "{\"id\":2}");
        assert_eq!(killed.opt_string("kill", ""), "ytclip-task-2");
        assert!(!root.join("d2").exists());
        assert_eq!(ids(&mut c), vec![3, 1]);
        // a running download stays until it has stopped
        c.ok("engine.ready", "{}");
        assert_eq!(begun(&mut c, "{}"), vec![1, 3]);
        assert_eq!(c.value("queue.cancel", "{\"id\":1}").opt_string("kill", ""), "ytclip-task-1");
        let gone = task(&mut c, 1);
        assert!(gone.opt_bool("gone", false));
        assert_eq!(gone.opt_string("st", ""), "RUNNING");
        // pause does nothing to a download that is not there
        assert_eq!(c.value("queue.pause", "{\"id\":2}"), Json::Null);
        // the front of the line: the oldest queued download runs next, so it goes to the end
        add(&mut c, 4, "https://youtu.be/y", &root.join("d4").to_string_lossy(), "");
        assert_eq!(ids(&mut c), vec![4, 3, 1]);
        c.ok("queue.runNext", "{\"id\":4}");
        assert_eq!(ids(&mut c), vec![3, 1, 4]);
        // a running download is not moved
        c.ok("queue.runNext", "{\"id\":3}");
        assert_eq!(ids(&mut c), vec![3, 1, 4]);
        // a failed download starts again with an empty folder
        c.ok("task.fail", "{\"id\":3,\"message\":\"HTTP Error 404\",\"text\":\"HTTP Error 404\"}");
        c.ok("task.finished", "{\"id\":3}");
        assert_eq!(task(&mut c, 3).opt_string("st", ""), "FAILED");
        c.ok("queue.resume", "{\"id\":3}");
        assert_eq!(task(&mut c, 3).opt_string("st", ""), "QUEUED");
        assert!(root.join("d3").is_dir());
        assert!(!root.join("d3/part").exists());
        // "download now" on a paused download resumes it
        c.ok("queue.pause", "{\"id\":3}");
        c.ok("queue.startNow", "{\"id\":3}");
        let t = task(&mut c, 3);
        assert_eq!(t.opt_string("st", ""), "QUEUED");
        assert!(t.opt_bool("startNow", false));
        // everything is removed; a running one goes when it has stopped
        let all = c.value("queue.cancelAll", "{}");
        assert_eq!(all.len(), 3);
        assert_eq!(ids(&mut c), vec![1]);
        c.ok("task.fail", "{\"id\":1,\"message\":\"stopped\",\"text\":\"stopped\"}");
        c.ok("task.finished", "{\"id\":1}");
        assert_eq!(ids(&mut c), Vec::<i32>::new());
        assert!(!root.join("d1").exists() && !root.join("d3").exists() && !root.join("d4").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_summary_counts_what_is_left() {
        let dir = temp("summary");
        let root = dir.join("tasks");
        let mut c = core(&dir, "{}");
        add(&mut c, 1, "https://youtu.be/a", &root.join("a").to_string_lossy(), ",\"est\":1000");
        add(&mut c, 2, "https://youtu.be/b", &root.join("b").to_string_lossy(), ",\"est\":2000");
        add(&mut c, 3, "https://youtu.be/c", &root.join("c").to_string_lossy(), "");
        let s = c.value("queue.summary", "{}");
        assert!(s.opt_bool("active", false));
        assert_eq!(s.opt_int("running", -1), 0);
        assert_eq!(s.opt_long("remainingBytes", -1), 3000);
        assert_eq!(s.opt_long("etaSeconds", 0), -1);
        c.ok("engine.ready", "{}");
        assert_eq!(begun(&mut c, "{}"), vec![1, 2]);
        c.ok("task.line", "{\"id\":1,\"pct\":75,\"eta\":-1,\"line\":\"[download] 75%\"}");
        c.ok(
            "task.line",
            "{\"id\":2,\"pct\":-1,\"eta\":-1,\"line\":\"[download]  12.3% of 10.00MiB at  500.00KiB/s ETA 00:03\"}",
        );
        let s = c.value("queue.summary", "{}");
        assert_eq!(s.opt_int("running", -1), 2);
        assert_eq!(s.opt_long("totalSpeed", -1), 512_000);
        // 250 of the first, 2000 of the second (its share is not known), 0 for the third
        assert_eq!(s.opt_long("remainingBytes", -1), 2250);
        assert_eq!(s.opt_long("etaSeconds", 0), 0);
        c.ok("task.fail", "{\"id\":2,\"message\":\"HTTP Error 404\",\"text\":\"HTTP Error 404\"}");
        c.ok("task.finished", "{\"id\":2}");
        assert_eq!(c.value("queue.summary", "{}").opt_int("failed", -1), 1);
        c.ok("queue.cancelAll", "{}");
        c.ok("task.fail", "{\"id\":1,\"message\":\"stopped\",\"text\":\"stopped\"}");
        c.ok("task.finished", "{\"id\":1}");
        let s = c.value("queue.summary", "{}");
        assert!(!s.opt_bool("active", true));
        assert_eq!(s.opt_int("failed", -1), 0);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn sweeps_folders_that_are_not_in_the_queue() {
        let dir = temp("sweep");
        let root = dir.join("tasks");
        let mut c = core(&dir, "{}");
        let keep = root.join("keep");
        std::fs::create_dir_all(keep.join("inner")).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(keep.join("a"), "12345").unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(keep.join("inner/b"), "123").unwrap_or_else(|e| panic!("{e}"));
        add(&mut c, 1, "https://youtu.be/a", &keep.to_string_lossy(), "");
        let orphan = root.join("orphan");
        std::fs::create_dir_all(&orphan).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(orphan.join("big"), "x".repeat(1000)).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(root.join("stray"), "1234567890").unwrap_or_else(|e| panic!("{e}"));
        assert_eq!(c.value("queue.sweep", "{}"), jx::l(1010));
        assert!(keep.join("inner/b").exists());
        assert!(!orphan.exists() && !root.join("stray").exists());
        assert_eq!(c.value("queue.sweep", "{}"), jx::l(0));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn clears_what_no_download_needs() {
        let dir = temp("clear");
        let root = dir.join("tasks");
        let files = dir.join("files");
        let mut c = core(&dir, "{}");
        let info = files.join("info-1.json");
        std::fs::write(&info, "{}").unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(files.join("info-2.json"), "123456").unwrap_or_else(|e| panic!("{e}"));
        std::fs::create_dir_all(files.join("ytdlp-cache/inner")).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(files.join("ytdlp-cache/inner/x"), "1234567").unwrap_or_else(|e| panic!("{e}"));
        let work = root.join("w");
        std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(work.join("part"), "12345678").unwrap_or_else(|e| panic!("{e}"));
        let orphan = root.join("o");
        std::fs::create_dir_all(&orphan).unwrap_or_else(|e| panic!("{e}"));
        std::fs::write(orphan.join("part"), "123456789").unwrap_or_else(|e| panic!("{e}"));
        add(
            &mut c,
            1,
            "https://youtu.be/a",
            &work.to_string_lossy(),
            &format!(",\"info\":\"{}\"", info.to_string_lossy()),
        );
        // the engine is not ready: work folders are not swept
        assert_eq!(c.value("queue.clearTemp", "{}"), jx::l(6 + 7));
        assert!(info.exists() && work.join("part").exists() && orphan.exists());
        assert!(!files.join("info-2.json").exists());
        assert!(!files.join("ytdlp-cache").exists());
        c.ok("engine.ready", "{}");
        assert_eq!(c.value("queue.clearTemp", "{}"), jx::l(9));
        assert!(!orphan.exists());
        assert!(work.join("part").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }
}
