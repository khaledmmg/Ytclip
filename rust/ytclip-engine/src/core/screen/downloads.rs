//! The Downloads tab: the queue of the downloads and the library of the files they made.
//!
//! The queue is kept by the core, so every row of it is read from there. The library is what the
//! device keeps (its media store): the Kotlin side reads it and sends it with a `library` result.
//! What a tap does is decided here; what only Android can do (start or stop a download, delete or
//! rename a file, hand files to another app, read what a file says about itself) goes back as an
//! effect.

use std::sync::LazyLock;

use regex_lite::Regex;

use super::{blank, D, N};
use crate::core::jsonx::{self as jx, Json};
use crate::core::model::{St, Task};
use crate::core::{fx, port, Core};

/// The height of the picture in the name of a file, as the app wrote it: `(1080P)`.
static RES_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\(([0-9]+)P\)").expect("valid pattern"));

/// The name of a file without what follows its last dot.
fn base_name(name: &str) -> &str {
    name.rsplit_once('.').map_or(name, |(base, _)| base)
}

/// What follows the last dot of the name of a file.
fn extension(name: &str) -> &str {
    name.rsplit_once('.').map_or("", |(_, ext)| ext)
}

/// What the speed meter remembers.
#[derive(Clone, Default)]
pub(crate) struct Meter {
    /// The speed that is shown, smoothed so that the display moves steadily.
    pub(crate) shown: f64,
    pub(crate) peak: i64,
    pub(crate) sum: i64,
    pub(crate) cnt: i64,
    /// Counts the half seconds while the queue is shown.
    pub(crate) tick: i64,
    /// Goes up with every sample of the graph.
    pub(crate) seq: i64,
    pub(crate) sample: i64,
}

/// What the Downloads tab remembers between two calls.
#[derive(Clone, Default)]
pub(crate) struct Downloads {
    /// What is typed in the search box of the library.
    pub(crate) query: String,
    /// The files of the library, as the Kotlin side last read them.
    pub(crate) files: Vec<Json>,
    /// The files picked in the library (their addresses).
    pub(crate) selected: Vec<String>,
    /// The download a dialog belongs to.
    pub(crate) task: i32,
    /// The file a dialog belongs to.
    pub(crate) file: String,
    /// The text of the details of the file, for when it is copied.
    pub(crate) details: String,
    pub(crate) meter: Meter,
}

impl Core {
    // ---- numbers ----

    /// A number of seconds as `m:ss` (or `h:mm:ss`) in the digits of the device.
    fn secs(&self, seconds: i64) -> String {
        self.locale(&port::fmt(seconds).unwrap_or_default())
    }

    /// A number of bytes as `1.2 GB`, `34.5 MB` or `512 KB` in the digits of the device.
    fn size(&self, bytes: i64) -> String {
        self.locale(&port::fmt_size(bytes).unwrap_or_default())
    }

    /// A speed in bytes per second in the digits of the device.
    fn rate(&self, bytes_per_second: i64) -> String {
        self.locale(&port::fmt_speed(bytes_per_second).unwrap_or_default())
    }

    // ---- the tree ----

    /// The Downloads tab: the title, the two lists (the queue and the library) and what belongs to
    /// them. While another tab is open, or while the player lies over this one, the view that is
    /// there is left as it is.
    pub(crate) fn downloads_pane(&self) -> Json {
        if self.ui.tab != "downloads" || self.ui.player.open {
            return N::new("col")
                .id("downloadsPane")
                .b("keep", true)
                .show(self.ui.tab == "downloads")
                .done();
        }
        let queue = self.pref_bool("showQueue", true);
        let n = self.tasks.len() as i32;
        let running = self.tasks.iter().filter(|t| t.st == St::Running).count() as i32;
        let active = self.tasks.iter().any(|t| t.st == St::Running || t.st == St::Queued);
        let failed = self.tasks.iter().filter(|t| t.st == St::Failed).count() as i32;
        let items = self.library_items();
        let selecting = !queue && !self.ui.dl.selected.is_empty();
        let empty = if queue { n == 0 } else { items.is_empty() };

        let mut kids: Vec<Json> = Vec::new();
        kids.push(
            N::new("text")
                .s("text", self.s("nav_downloads"))
                .d("size", 24.0)
                .pad(20, 16, 20, 0)
                .done(),
        );
        kids.push(
            N::new("row")
                .i("mt", 12)
                .i("mb", 12)
                .i("ms", 12)
                .i("me", 12)
                .kid(
                    N::new("button")
                        .id("tabQueue")
                        .s("text", self.f("downloading_count", &[n.to_string()]))
                        .s("bg", if queue { "tonal" } else { "outlined" })
                        .i("w", 0)
                        .d("weight", 1.0)
                        .i("me", 8)
                        .tap()
                        .done(),
                )
                .kid(
                    N::new("button")
                        .id("tabDone")
                        .s("text", self.s("tab_downloaded"))
                        .s("bg", if queue { "outlined" } else { "tonal" })
                        .i("w", 0)
                        .d("weight", 1.0)
                        .tap()
                        .done(),
                )
                .done(),
        );

        // The speed of the downloads that run, as long as there are any and the queue is shown.
        let m = &self.ui.dl.meter;
        let avg = if m.cnt > 0 { m.sum / m.cnt } else { 0 };
        kids.push(
            N::new("card")
                .id("speedCard")
                .s("style", "filled")
                .i("ms", 12)
                .i("me", 12)
                .i("mb", 8)
                .show(queue && running > 0)
                .kid(
                    N::new("col")
                        .pad(14, 14, 14, 14)
                        .kid(
                            N::new("row")
                                .s("gravity", "bottom")
                                .kid(
                                    N::new("text")
                                        .id("speedValue")
                                        .s("text", self.rate(m.shown as i64))
                                        .d("size", 30.0)
                                        .b("bold", true)
                                        .done(),
                                )
                                .kid(
                                    N::new("text")
                                        .id("speedSub")
                                        .s(
                                            "text",
                                            self.f(
                                                "speed_sub",
                                                &[running.to_string(), self.rate(m.peak), self.rate(avg)],
                                            ),
                                        )
                                        .i("w", 0)
                                        .d("weight", 1.0)
                                        .i("ms", 12)
                                        .d("alpha", 0.7)
                                        .s("gravity", "end")
                                        .d("size", 12.0)
                                        .done(),
                                )
                                .done(),
                        )
                        .kid(
                            N::new("graph")
                                .id("speedGraph")
                                .i("w", -1)
                                .i("h", 56)
                                .i("mt", 8)
                                .l("seq", m.seq)
                                .l("val", m.sample)
                                .done(),
                        )
                        .done(),
                )
                .done(),
        );

        // What the library is looked at with: the search box, the sort and the filters.
        let filter = self.pref_int("fileFilter", 0).clamp(0, 3);
        let total: i64 = items.iter().map(|f| f.opt_long("size", 0)).sum();
        kids.push(
            N::new("col")
                .id("fileTools")
                .pad(12, 0, 12, 0)
                .show(!queue && !selecting)
                .kid(
                    N::new("row")
                        .s("gravity", "center_vertical")
                        .kid(
                            N::new("input")
                                .id("fileSearch")
                                .s("hint", self.s("hint_search_downloads"))
                                .s("val", self.ui.dl.query.clone())
                                .s("ime", "search")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .done(),
                        )
                        .kid(
                            N::new("button")
                                .id("sortBtn")
                                .s("text", self.s("sort"))
                                .s("bg", "tonal")
                                .i("ms", 8)
                                .tap()
                                .done(),
                        )
                        .done(),
                )
                .kid(
                    N::new("hscroll")
                        .i("w", -1)
                        .kid(
                            N::new("row")
                                .kid(
                                    N::new("chip")
                                        .id("fAll")
                                        .s("text", self.s("filter_all"))
                                        .b("on", filter == 0)
                                        .i("me", 8)
                                        .tap()
                                        .done(),
                                )
                                .kid(
                                    N::new("chip")
                                        .id("fVideo")
                                        .s("text", self.s("filter_video"))
                                        .b("on", filter == 1)
                                        .i("me", 8)
                                        .tap()
                                        .done(),
                                )
                                .kid(
                                    N::new("chip")
                                        .id("fAudio")
                                        .s("text", self.s("filter_audio"))
                                        .b("on", filter == 2)
                                        .i("me", 8)
                                        .tap()
                                        .done(),
                                )
                                .kid(
                                    N::new("chip")
                                        .id("fCc")
                                        .s("text", self.s("filter_subtitled"))
                                        .b("on", filter == 3)
                                        .i("me", 8)
                                        .tap()
                                        .done(),
                                )
                                .done(),
                        )
                        .done(),
                )
                .kid(
                    N::new("text")
                        .id("fileStats")
                        .s(
                            "text",
                            self.f("files_stats", &[items.len().to_string(), self.size(total)]),
                        )
                        .d("size", 12.0)
                        .pad(0, 4, 0, 4)
                        .done(),
                )
                .done(),
        );

        // What is done with the files that are picked.
        kids.push(
            N::new("row")
                .s("gravity", "center_vertical")
                .pad(12, 0, 12, 0)
                .show(selecting)
                .kid(
                    N::new("text")
                        .id("selCount")
                        .s("text", self.f("n_selected", &[self.ui.dl.selected.len().to_string()]))
                        .i("w", 0)
                        .d("weight", 1.0)
                        .d("size", 14.0)
                        .done(),
                )
                .kid(
                    N::new("button")
                        .id("selAllBtn")
                        .s("text", self.s("select_all"))
                        .s("bg", "borderless")
                        .d("size", 13.0)
                        .pad(8, 0, 8, 0)
                        .tap()
                        .done(),
                )
                .kid(
                    N::new("button")
                        .id("selShareBtn")
                        .s("text", self.s("share"))
                        .s("bg", "borderless")
                        .d("size", 13.0)
                        .pad(8, 0, 8, 0)
                        .tap()
                        .done(),
                )
                .kid(
                    N::new("button")
                        .id("selDeleteBtn")
                        .s("text", self.s("delete"))
                        .s("bg", "borderless")
                        .d("size", 13.0)
                        .pad(8, 0, 8, 0)
                        .tap()
                        .done(),
                )
                .kid(
                    N::new("button")
                        .id("selCloseBtn")
                        .s("icon", "ic_close")
                        .s("desc", self.s("close"))
                        .s("bg", "borderless")
                        .i("w", 44)
                        .i("h", 44)
                        .tap()
                        .done(),
                )
                .done(),
        );

        // What is done with the queue: what is left, and the buttons for all of it.
        let active_n = self
            .tasks
            .iter()
            .filter(|t| t.st == St::Running || t.st == St::Queued)
            .count();
        let summary = self.queue_summary();
        let left = summary.opt_long("remainingBytes", 0);
        let eta = summary.opt_long("etaSeconds", -1);
        let info = if left <= 0 {
            self.f("queue_active", &[active_n.to_string()])
        } else if eta >= 0 {
            self.f(
                "queue_info_eta",
                &[active_n.to_string(), self.size(left), self.secs(eta.min(359_999))],
            )
        } else {
            self.f("queue_info", &[active_n.to_string(), self.size(left)])
        };
        kids.push(
            N::new("col")
                .pad(12, 0, 12, 0)
                .show(queue && n > 0)
                .kid(
                    N::new("text")
                        .id("queueInfo")
                        .s("text", format!("{info}\n{}", self.s("queue_hint")))
                        .d("size", 12.0)
                        .i("mb", 6)
                        .done(),
                )
                .kid(
                    N::new("row")
                        .kid(
                            N::new("button")
                                .id("pauseAllBtn")
                                .s("text", self.s(if active { "pause_all" } else { "resume_all" }))
                                .s("bg", "tonal")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .i("me", 8)
                                .tap()
                                .done(),
                        )
                        .kid(
                            N::new("button")
                                .id("cancelAllBtn")
                                .s("text", self.s("cancel_all"))
                                .s("bg", "outlined")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .tap()
                                .done(),
                        )
                        .done(),
                )
                .kid(
                    N::new("row")
                        .i("mt", 8)
                        .show(failed > 0)
                        .kid(
                            N::new("button")
                                .id("retryBtn")
                                .s("text", self.s("retry_failed"))
                                .s("bg", "tonal")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .i("me", 8)
                                .tap()
                                .done(),
                        )
                        .kid(
                            N::new("button")
                                .id("clearFailBtn")
                                .s("text", self.s("clear_failed"))
                                .s("bg", "outlined")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .tap()
                                .done(),
                        )
                        .done(),
                )
                .done(),
        );

        // What is shown when there is nothing.
        kids.push(
            N::new("col")
                .s("gravity", "center")
                .pad(32, 32, 32, 32)
                .show(empty)
                .kid(
                    N::new("image")
                        .s("icon", "ic_download")
                        .s("bg", "none")
                        .i("w", 56)
                        .i("h", 56)
                        .d("alpha", 0.35)
                        .done(),
                )
                .kid(
                    N::new("text")
                        .id("emptyView")
                        .s("text", self.s(if queue { "empty_queue" } else { "empty_files" }))
                        .i("mt", 12)
                        .s("gravity", "center")
                        .d("size", 16.0)
                        .done(),
                )
                .done(),
        );

        // The two lists. Only the one that is shown is filled in; the other keeps what it had.
        let mut tasks = N::new("list")
            .id("taskList")
            .i("w", -1)
            .i("h", 0)
            .d("weight", 1.0)
            .show(queue);
        if queue {
            tasks = tasks.j("rows", Json::Arr(self.tasks.iter().map(|t| self.task_row(t)).collect()));
        }
        kids.push(tasks.done());
        let mut files = N::new("list")
            .id("fileList")
            .i("w", -1)
            .i("h", 0)
            .d("weight", 1.0)
            .show(!queue);
        if !queue {
            files = files.j(
                "rows",
                Json::Arr(items.iter().map(|f| self.file_row(f, selecting)).collect()),
            );
        }
        kids.push(files.done());

        N::new("col").id("downloadsPane").s("fx", "fade").kids(kids).done()
    }

    /// One download of the queue: its picture, its title, how far it is and what it is doing. A
    /// failed download opens its error when it is tapped, a waiting one the question whether to
    /// start it now; a long press opens the menu.
    fn task_row(&self, t: &Task) -> Json {
        let end = if t.o.b_end > 0 { t.o.b_end } else { t.duration };
        let shown = if t.o.trim { (end - t.o.a).max(0) } else { t.duration };
        let active = t.st == St::Running || t.st == St::Queued;
        let failed = t.st == St::Failed;
        let waiting = t.waiting && (t.st == St::Running || t.st == St::Paused);
        let indeterminate = t.st == St::Running && t.pct < 0.0;
        let mut row = N::new("frame")
            .s("key", format!("task:{}", t.id))
            .id("task")
            .i("val", t.id)
            .pad(12, 4, 12, 4)
            .long();
        if failed || waiting {
            row = row.tap();
        }
        let bar = N::new("bar").i("mt", 6);
        let bar = if indeterminate {
            bar.b("indeterminate", true)
        } else {
            bar.i("val", t.pct.clamp(0.0, 100.0) as i32)
        };
        row.kid(
            N::new("card")
                .s("style", "filled")
                .kid(
                    N::new("row")
                        .s("gravity", "center_vertical")
                        .pad(10, 10, 10, 10)
                        .kid(
                            N::new("frame")
                                .i("w", 112)
                                .i("h", 63)
                                .kid(
                                    N::new("image")
                                        .s("src", format!("task:{}", t.id))
                                        .s("url", t.thumb_url.clone())
                                        .s("desc", self.s("cd_thumbnail"))
                                        .i("w", -1)
                                        .i("h", -1)
                                        .done(),
                                )
                                .kid(
                                    N::new("text")
                                        .s("text", self.secs(i64::from(shown)))
                                        .s("bg", "badge")
                                        .s("lg", "bottom|end")
                                        .i("w", -2)
                                        .i("h", -2)
                                        .i("mt", 4)
                                        .i("me", 4)
                                        .pad(5, 1, 5, 1)
                                        .l("fg", 0xFFFFFFFF)
                                        .d("size", 11.0)
                                        .show(shown > 0)
                                        .done(),
                                )
                                .done(),
                        )
                        .kid(
                            N::new("col")
                                .i("w", 0)
                                .d("weight", 1.0)
                                .i("ms", 12)
                                .kid(
                                    N::new("text")
                                        .id("title")
                                        .s("text", t.title.clone())
                                        .d("size", 14.0)
                                        .i("max", 2)
                                        .b("ell", true)
                                        .done(),
                                )
                                .kid(bar.done())
                                .kid(
                                    N::new("text")
                                        .s("text", self.status_text(t))
                                        .i("mt", 4)
                                        .d("size", 12.0)
                                        .done(),
                                )
                                .done(),
                        )
                        .kid(
                            N::new("button")
                                .id("pause")
                                .s("icon", if active { "ic_pause" } else { "ic_play" })
                                .s("desc", self.s(if active { "cd_pause" } else { "cd_play" }))
                                .s("bg", "borderless")
                                .i("w", 44)
                                .i("h", 44)
                                .i("val", t.id)
                                .tap()
                                .done(),
                        )
                        .kid(
                            N::new("button")
                                .id("cancel")
                                .s("icon", "ic_close")
                                .s("desc", self.s("cancel"))
                                .s("bg", "borderless")
                                .i("w", 44)
                                .i("h", 44)
                                .i("val", t.id)
                                .tap()
                                .done(),
                        )
                        .done(),
                )
                .done(),
        )
        .done()
    }

    /// What a download is doing, in one line.
    fn status_text(&self, t: &Task) -> String {
        match t.st {
            St::Queued => self.s("status_waiting"),
            St::Paused => {
                if !t.err.is_empty() {
                    return t.err.clone();
                }
                let mut text = self.s("status_paused");
                if t.pct >= 0.0 {
                    text.push(' ');
                    text.push_str(&self.f("status_pct", &[whole(t.pct).to_string()]));
                }
                text
            }
            St::Failed => self.f("status_failed", &[t.err.clone()]),
            St::Running => {
                let part = if t.o.audio {
                    "part_audio"
                } else if t.o.trim {
                    "part_clip"
                } else if t.stage >= 2 {
                    "part_audio"
                } else {
                    "part_video"
                };
                let phase = |fallback: &str| {
                    if t.phase.is_empty() {
                        self.s(fallback)
                    } else {
                        t.phase.clone()
                    }
                };
                let progress = if t.post {
                    phase("status_processing")
                } else if t.pct < 0.0 {
                    phase("status_starting")
                } else if t.pct >= 100.0 && (t.o.audio || t.o.trim || t.stage >= 2) {
                    phase("status_processing")
                } else {
                    self.f("part_pct", &[self.s(part), whole(t.pct).min(100).to_string()])
                };
                let mut metrics: Vec<String> = Vec::new();
                if !t.post {
                    if !t.speed.is_empty() {
                        metrics.push(t.speed.clone());
                    }
                    if t.eta >= 0 {
                        metrics.push(self.f("eta_left", &[self.secs(t.eta)]));
                    }
                }
                let details = metrics.join(" · ");
                if details.is_empty() {
                    progress
                } else {
                    self.f("progress_details", &[progress, details])
                }
            }
        }
    }

    /// One file of the library. A tap plays it, or picks it while files are being picked; a long
    /// press starts picking; the button at the end opens the menu of the file.
    fn file_row(&self, f: &Json, selecting: bool) -> Json {
        let uri = f.opt_string("uri", "");
        let name = f.opt_string("name", "file");
        let ms = f.opt_long("ms", 0);
        let size = self.size(f.opt_long("size", 0));
        let selected = self.ui.dl.selected.iter().any(|u| *u == uri);
        let has_cc = self.pref_set("cc").iter().any(|c| c.as_str() == base_name(&name));
        let length = self.secs(ms / 1000);
        let height = RES_RE
            .captures(&name)
            .and_then(|caps| caps.get(1).map(|m| format!("{}P", m.as_str())));
        let mut parts: Vec<String> = Vec::new();
        if let Some(height) = height {
            parts.push(height);
        }
        if ms > 0 {
            parts.push(length.clone());
        }
        let meta = if parts.is_empty() {
            size.clone()
        } else {
            self.f("meta_size", &[parts.join(" | "), size])
        };
        N::new("frame")
            .s("key", format!("file:{uri}"))
            .id("file")
            .s("val", uri.clone())
            .pad(12, 4, 12, 4)
            .tap()
            .long()
            .kid(
                N::new("card")
                    .s("style", "filled")
                    .kid(
                        N::new("row")
                            .s("gravity", "center_vertical")
                            .pad(10, 10, 10, 10)
                            .kid(
                                N::new("check")
                                    .id("pick")
                                    .s("val", uri.clone())
                                    .b("on", selected)
                                    .show(selecting)
                                    .done(),
                            )
                            .kid(
                                N::new("frame")
                                    .i("w", 112)
                                    .i("h", 63)
                                    .kid(
                                        N::new("image")
                                            .s("src", format!("file:{uri}"))
                                            .s("mime", f.opt_string("mime", "video/mp4"))
                                            .s("desc", self.s("cd_thumbnail"))
                                            .i("w", -1)
                                            .i("h", -1)
                                            .done(),
                                    )
                                    .kid(
                                        N::new("text")
                                            .s("text", length)
                                            .s("bg", "badge")
                                            .s("lg", "bottom|end")
                                            .i("w", -2)
                                            .i("h", -2)
                                            .i("mt", 4)
                                            .i("me", 4)
                                            .pad(5, 1, 5, 1)
                                            .l("fg", 0xFFFFFFFF)
                                            .d("size", 11.0)
                                            .show(ms > 0)
                                            .done(),
                                    )
                                    .done(),
                            )
                            .kid(
                                N::new("col")
                                    .i("w", 0)
                                    .d("weight", 1.0)
                                    .i("ms", 12)
                                    .kid(
                                        N::new("text")
                                            .id("title")
                                            .s("text", base_name(&name))
                                            .d("size", 14.0)
                                            .i("max", 2)
                                            .b("ell", true)
                                            .done(),
                                    )
                                    .kid(
                                        N::new("row")
                                            .s("gravity", "center_vertical")
                                            .i("mt", 4)
                                            .kid(
                                                N::new("text")
                                                    .s("text", self.s("cc_badge"))
                                                    .s("fg", "primary")
                                                    .d("size", 11.0)
                                                    .b("bold", true)
                                                    .i("me", 8)
                                                    .show(has_cc)
                                                    .done(),
                                            )
                                            .kid(
                                                N::new("text")
                                                    .s("text", meta)
                                                    .i("w", 0)
                                                    .d("weight", 1.0)
                                                    .d("size", 12.0)
                                                    .done(),
                                            )
                                            .done(),
                                    )
                                    .done(),
                            )
                            .kid(
                                N::new("button")
                                    .id("more")
                                    .s("icon", "ic_more")
                                    .s("desc", self.s("cd_more"))
                                    .s("bg", "borderless")
                                    .i("w", 44)
                                    .i("h", 44)
                                    .s("val", uri)
                                    .tap()
                                    .done(),
                            )
                            .done(),
                    )
                    .done(),
            )
            .done()
    }

    /// The files of the library as the list shows them: what the search box and the filter let
    /// through, in the order that was chosen.
    fn library_items(&self) -> Vec<Json> {
        let needle = port::trim_kt(&self.ui.dl.query).to_lowercase();
        let cc = self.pref_set("cc");
        let filter = self.pref_int("fileFilter", 0);
        let mut out: Vec<&Json> = self
            .ui
            .dl
            .files
            .iter()
            .filter(|f| {
                let name = f.opt_string("name", "");
                needle.is_empty() || name.to_lowercase().contains(&needle)
            })
            .filter(|f| {
                let name = f.opt_string("name", "");
                match filter {
                    1 => f.opt_string("mime", "").starts_with("video/"),
                    2 => f.opt_string("mime", "").starts_with("audio/"),
                    3 => cc.iter().any(|c| c.as_str() == base_name(&name)),
                    _ => true,
                }
            })
            .collect();
        match self.pref_int("sort", 0) {
            1 => out.sort_by_key(|f| f.opt_long("added", 0)),
            2 => out.sort_by(|a, b| b.opt_long("size", 0).cmp(&a.opt_long("size", 0))),
            3 => out.sort_by_key(|f| f.opt_string("name", "").to_lowercase()),
            _ => out.sort_by(|a, b| b.opt_long("added", 0).cmp(&a.opt_long("added", 0))),
        }
        out.into_iter().cloned().collect()
    }

    // ---- taps ----

    /// A tap on an element of the Downloads tab: `id` is the element and `ev` says what happened;
    /// `v` is what the element stands for (the id of a download, the address of a file).
    pub(crate) fn downloads_event(&mut self, id: &str, ev: &str, a: &Json) -> bool {
        match (id, ev) {
            ("tabQueue", _) => self.put_pref("showQueue", jx::b(true)),
            ("tabDone", _) => self.put_pref("showQueue", jx::b(false)),
            ("meter", "tick") => self.meter_tick(),
            ("pause", _) => {
                let task = a.opt_int("v", -1);
                let active = self
                    .tasks
                    .iter()
                    .any(|t| t.id == task && (t.st == St::Running || t.st == St::Queued));
                self.queue_act(if active { "pause" } else { "resume" }, task);
            }
            ("cancel", _) => self.queue_act("cancel", a.opt_int("v", -1)),
            ("task", "tap") => self.task_tap(a.opt_int("v", -1)),
            ("task", "long") => self.task_menu(a.opt_int("v", -1)),
            ("pauseAllBtn", _) => {
                let active = self.tasks.iter().any(|t| t.st == St::Running || t.st == St::Queued);
                self.queue_act(if active { "pauseAll" } else { "resumeAll" }, -1);
            }
            ("cancelAllBtn", _) => self.show_dialog(
                D::new("cancelAll", "message")
                    .s("title", self.s("cancel_all_downloads"))
                    .button("yes", &self.s("yes_cancel_all"), "pos")
                    .button("no", &self.s("no"), "neg"),
            ),
            ("retryBtn", _) => {
                let n = self.tasks.iter().filter(|t| t.st == St::Failed).count();
                self.queue_act("retryFailed", -1);
                if n > 0 {
                    let text = self.f("retried_n", &[n.to_string()]);
                    self.say(text);
                }
            }
            ("clearFailBtn", _) => self.queue_act("clearFailed", -1),
            ("fileSearch", "change") => self.ui.dl.query = a.opt_string("v", ""),
            ("fileSearch", _) => {}
            ("sortBtn", _) => self.show_dialog(
                D::new("sort", "single")
                    .s("title", self.s("sort_by"))
                    .j(
                        "items",
                        jx::strings(&[self.s("newest"), self.s("oldest"), self.s("largest"), self.s("name")]),
                    )
                    .i("sel", self.pref_int("sort", 0)),
            ),
            ("fAll", _) => self.put_pref("fileFilter", jx::i(0)),
            ("fVideo", _) => self.put_pref("fileFilter", jx::i(1)),
            ("fAudio", _) => self.put_pref("fileFilter", jx::i(2)),
            ("fCc", _) => self.put_pref("fileFilter", jx::i(3)),
            ("selAllBtn", _) => {
                self.ui.dl.selected = self
                    .library_items()
                    .iter()
                    .map(|f| f.opt_string("uri", ""))
                    .filter(|u| !u.is_empty())
                    .collect();
            }
            ("selShareBtn", _) => self.share_selected(),
            ("selDeleteBtn", _) => self.delete_selected_dialog(),
            ("selCloseBtn", _) => self.ui.dl.selected.clear(),
            ("file", "tap") => {
                let uri = a.opt_string("v", "");
                if self.selecting() {
                    self.toggle(&uri);
                } else {
                    self.play_file(&uri);
                }
            }
            ("file", "long") => self.toggle(&a.opt_string("v", "")),
            ("pick", "change") => {
                let v = a.opt_obj("v").cloned().unwrap_or(Json::Null);
                self.set_picked(&v.opt_string("val", ""), v.opt_bool("on", false));
            }
            ("more", _) => {
                let uri = a.opt_string("v", "");
                if self.selecting() {
                    self.toggle(&uri);
                } else {
                    self.file_menu(&uri);
                }
            }
            _ => return false,
        }
        true
    }

    /// What the user asked for with the queue: the Kotlin side starts and stops what runs.
    fn queue_act(&mut self, act: &str, task: i32) {
        self.fx
            .push(fx("queue", vec![("act", jx::s(act)), ("id", jx::i(task))]));
    }

    /// A tap on a download: a failed one shows its error, one that waits asks whether to start now.
    fn task_tap(&mut self, task: i32) {
        let Some(t) = self.tasks.iter().find(|t| t.id == task) else {
            return;
        };
        let failed = t.st == St::Failed;
        let waiting = t.waiting && (t.st == St::Running || t.st == St::Paused);
        if failed {
            self.error_dialog(task);
        } else if waiting {
            self.start_now_dialog(task);
        }
    }

    /// The actions that do not have a button on the row of a download.
    fn task_menu(&mut self, task: i32) {
        let Some(t) = self.tasks.iter().find(|t| t.id == task) else {
            return;
        };
        self.ui.dl.task = task;
        let mut items: Vec<String> = Vec::new();
        if t.st != St::Running {
            items.push(self.s("run_next"));
        }
        items.push(self.s("copy_link"));
        items.push(self.s("open_link"));
        if t.st == St::Failed {
            items.push(self.s("show_error"));
            items.push(self.s("retry_failed"));
        }
        self.show_dialog(
            D::new("taskMenu", "list")
                .s("title", self.s("task_menu_title"))
                .j("items", jx::strings(&items))
                .button("close", &self.s("close"), "neg"),
        );
    }

    /// What was chosen in the menu of a download.
    fn task_menu_item(&mut self, i: i32) {
        let task = self.ui.dl.task;
        let Some(t) = self.tasks.iter().find(|t| t.id == task) else {
            return;
        };
        let (st, link) = (t.st, t.link.clone());
        self.close_dialog("taskMenu");
        let mut at = 0;
        if st != St::Running {
            if i == at {
                self.queue_act("runNext", task);
                return;
            }
            at += 1;
        }
        if i == at {
            self.fx.push(fx(
                "copy",
                vec![("label", jx::s(self.s("clip_label_link"))), ("text", jx::s(link))],
            ));
            let text = self.s("link_copied");
            self.say(text);
            return;
        }
        at += 1;
        if i == at {
            self.fx.push(fx("open", vec![("link", jx::s(link))]));
            return;
        }
        at += 1;
        if st == St::Failed {
            if i == at {
                self.error_dialog(task);
                return;
            }
            at += 1;
            if i == at {
                self.queue_act("resume", task);
            }
        }
    }

    /// The text of the error of a failed download.
    fn error_text(&self, task: i32) -> Option<String> {
        let t = self.tasks.iter().find(|t| t.id == task)?;
        let reason = if t.err_full.is_empty() { &t.err } else { &t.err_full };
        let text = self.f("error_text", &[t.title.clone(), t.link.clone(), reason.clone()]);
        Some(text.chars().take(4000).collect())
    }

    /// The whole log of a failed download, to copy it or to hand it to another app.
    fn error_dialog(&mut self, task: i32) {
        let Some(text) = self.error_text(task) else {
            return;
        };
        self.ui.dl.task = task;
        self.show_dialog(
            D::new("error", "message")
                .s("title", self.s("download_failed"))
                .s("message", text)
                .button("copy", &self.s("copy"), "pos")
                .button("share", &self.s("share"), "neu")
                .button("close", &self.s("close"), "neg"),
        );
    }

    /// A download is waiting for the schedule window, a metered network or Wi-Fi: offer to run it
    /// right away.
    fn start_now_dialog(&mut self, task: i32) {
        let Some(t) = self.tasks.iter().find(|t| t.id == task) else {
            return;
        };
        self.ui.dl.task = task;
        let reason = if t.phase.is_empty() { &t.err } else { &t.phase };
        let message = self.f("start_now_message", &[t.title.clone(), reason.clone()]);
        self.show_dialog(
            D::new("startNow", "message")
                .s("title", self.s("download_now"))
                .s("message", message)
                .button("download_now", &self.s("download_now_button"), "pos")
                .button("keep_waiting", &self.s("keep_waiting"), "neg"),
        );
    }

    /// Whether files are being picked in the library.
    fn selecting(&self) -> bool {
        !self.pref_bool("showQueue", true) && !self.ui.dl.selected.is_empty()
    }

    fn toggle(&mut self, uri: &str) {
        if uri.is_empty() {
            return;
        }
        match self.ui.dl.selected.iter().position(|u| u == uri) {
            Some(at) => {
                self.ui.dl.selected.remove(at);
            }
            None => self.ui.dl.selected.push(uri.to_string()),
        }
    }

    fn set_picked(&mut self, uri: &str, on: bool) {
        if uri.is_empty() {
            return;
        }
        let picked = self.ui.dl.selected.iter().any(|u| u == uri);
        if on && !picked {
            self.ui.dl.selected.push(uri.to_string());
        } else if !on && picked {
            self.ui.dl.selected.retain(|u| u != uri);
        }
    }

    /// The file of the library with that address.
    fn file_of(&self, uri: &str) -> Option<&Json> {
        self.ui.dl.files.iter().find(|f| f.opt_string("uri", "") == uri)
    }

    /// Plays a file in the app's own player, which the core puts over the screens.
    fn play_file(&mut self, uri: &str) {
        let Some(f) = self.file_of(uri) else {
            return;
        };
        let title = base_name(&f.opt_string("name", "file")).to_string();
        let mime = f.opt_string("mime", "video/mp4");
        let v = jx::obj(vec![
            ("uri", jx::s(uri)),
            ("title", jx::s(title)),
            ("mime", jx::s(mime)),
        ]);
        self.player_event("player", "open", &jx::obj(vec![("v", v)]));
    }

    /// What can be done with one file of the library.
    fn file_menu(&mut self, uri: &str) {
        let Some(name) = self.file_of(uri).map(|f| f.opt_string("name", "file")) else {
            return;
        };
        self.ui.dl.file = uri.to_string();
        let items = vec![
            self.s("play"),
            self.s("open_with"),
            self.s("share"),
            self.s("rename"),
            self.s("details"),
            self.s("delete"),
        ];
        self.show_dialog(
            D::new("fileMenu", "list")
                .s("title", name)
                .j("items", jx::strings(&items))
                .button("close", &self.s("close"), "neg"),
        );
    }

    /// What was chosen in the menu of a file.
    fn file_menu_item(&mut self, i: i32) {
        let uri = self.ui.dl.file.clone();
        let Some(f) = self.file_of(&uri) else {
            return;
        };
        let mime = f.opt_string("mime", "video/mp4");
        match i {
            0 => self.play_file(&uri),
            1 => self
                .fx
                .push(fx("openUri", vec![("uri", jx::s(uri)), ("mime", jx::s(mime))])),
            2 => self
                .fx
                .push(fx("share", vec![("uri", jx::s(uri)), ("mime", jx::s(mime))])),
            3 => self.rename_dialog(&uri),
            4 => self.details_ask(&uri),
            5 => self.fx.push(fx(
                "delete",
                vec![("id", jx::s("deleteOne")), ("uris", jx::strings(&[uri]))],
            )),
            _ => {}
        }
    }

    /// The new name of a file, without what follows its last dot.
    fn rename_dialog(&mut self, uri: &str) {
        let Some(base) = self
            .file_of(uri)
            .map(|f| base_name(&f.opt_string("name", "file")).to_string())
        else {
            return;
        };
        self.show_dialog(
            D::new("rename", "text")
                .s("title", self.s("rename"))
                .s("text", base)
                .button("save", &self.s("save"), "pos")
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    /// Gives a file another name, with what was typed (without the characters a name may not have).
    fn rename(&mut self, typed: &str) {
        let uri = self.ui.dl.file.clone();
        let Some(f) = self.file_of(&uri) else {
            return;
        };
        let ext = extension(&f.opt_string("name", "")).to_string();
        let clean: String = port::trim_kt(typed)
            .chars()
            .filter(|c| c.is_alphanumeric() || " _-.()[]!&'".contains(*c) || (*c as u32) > 127)
            .collect();
        if clean.is_empty() {
            return;
        }
        let name = if ext.is_empty() { clean } else { format!("{clean}.{ext}") };
        self.fx.push(fx(
            "rename",
            vec![("id", jx::s("rename")), ("uri", jx::s(uri)), ("name", jx::s(name))],
        ));
    }

    /// Asks what the file itself says about it (picture size, bitrate, tags).
    fn details_ask(&mut self, uri: &str) {
        let Some(f) = self.file_of(uri) else {
            return;
        };
        let added = f.opt_long("added", 0);
        self.ui.dl.file = uri.to_string();
        self.fx.push(fx(
            "meta",
            vec![("id", jx::s("details")), ("uri", jx::s(uri)), ("added", jx::l(added))],
        ));
    }

    /// The files that are picked and are in the list.
    fn picked(&self) -> Vec<Json> {
        self.library_items()
            .into_iter()
            .filter(|f| self.ui.dl.selected.iter().any(|u| *u == f.opt_string("uri", "")))
            .collect()
    }

    fn share_selected(&mut self) {
        let picked = self.picked();
        if picked.is_empty() {
            return;
        }
        let mime = if picked.iter().all(|f| f.opt_string("mime", "").starts_with("audio/")) {
            "audio/*"
        } else {
            "video/*"
        };
        let uris: Vec<String> = picked.iter().map(|f| f.opt_string("uri", "")).collect();
        self.fx.push(fx(
            "shareMany",
            vec![("uris", jx::strings(&uris)), ("mime", jx::s(mime))],
        ));
    }

    fn delete_selected_dialog(&mut self) {
        let n = self.picked().len();
        if n == 0 {
            return;
        }
        self.show_dialog(
            D::new("deleteSel", "message")
                .s("title", self.s("delete_selected"))
                .s("message", self.f("delete_n_files", &[n.to_string()]))
                .button("delete", &self.s("delete"), "pos")
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    fn delete_selected(&mut self) {
        let uris: Vec<String> = self.picked().iter().map(|f| f.opt_string("uri", "")).collect();
        if uris.is_empty() {
            return;
        }
        self.fx.push(fx(
            "delete",
            vec![("id", jx::s("deleteSel")), ("uris", jx::strings(&uris))],
        ));
    }

    /// Has the Kotlin side read the files of the library again.
    pub(crate) fn ask_files(&mut self) {
        self.fx
            .push(fx("files", vec![("id", jx::s("library")), ("full", jx::b(true))]));
    }

    // ---- the speed meter ----

    /// The meter starts over (the tab was opened); the samples it already gave stay counted.
    pub(crate) fn meter_reset(&mut self) {
        let seq = self.ui.dl.meter.seq;
        self.ui.dl.meter = Meter { seq, ..Meter::default() };
    }

    /// Half a second went by: the total speed of the downloads that run, smoothed, and a sample
    /// for the graph every second while the queue is shown.
    fn meter_tick(&mut self) {
        let total: i64 = self.tasks.iter().filter(|t| t.st == St::Running).map(|t| t.bps).sum();
        let running = total > 0 || self.tasks.iter().any(|t| t.st == St::Running);
        let queue = self.pref_bool("showQueue", true);
        let m = &mut self.ui.dl.meter;
        m.shown = if m.shown == 0.0 {
            total as f64
        } else {
            m.shown * 0.7 + total as f64 * 0.3
        };
        if running {
            m.peak = m.peak.max(total);
            m.sum += total;
            m.cnt += 1;
        } else {
            m.shown = 0.0;
            m.peak = 0;
            m.sum = 0;
            m.cnt = 0;
        }
        if running && queue {
            m.tick += 1;
            if m.tick % 2 == 0 {
                m.seq += 1;
                m.sample = m.shown as i64;
            }
        }
    }

    // ---- dialogs ----

    /// A button of a dialog of the Downloads tab, or an item of its list. False when the dialog
    /// is not one of them.
    pub(crate) fn downloads_dialog(&mut self, id: &str, a: &Json) -> bool {
        let which = a.opt_string("which", "");
        match id {
            "cancelAll" => {
                if which == "yes" {
                    self.queue_act("cancelAll", -1);
                }
            }
            "sort" => {
                if which == "item" {
                    self.put_pref("sort", jx::i(a.opt_int("i", 0).clamp(0, 3)));
                }
            }
            "taskMenu" => {
                if which == "item" {
                    self.task_menu_item(a.opt_int("i", -1));
                }
            }
            "startNow" => {
                if which == "download_now" {
                    let task = self.ui.dl.task;
                    self.queue_act("startNow", task);
                }
            }
            "error" => {
                let Some(text) = self.error_text(self.ui.dl.task) else {
                    return true;
                };
                if which == "copy" {
                    self.fx.push(fx(
                        "copy",
                        vec![("label", jx::s(self.s("clip_label_error"))), ("text", jx::s(text))],
                    ));
                    let said = self.s("copied");
                    self.say(said);
                } else if which == "share" {
                    self.fx.push(fx("shareText", vec![("text", jx::s(text))]));
                }
            }
            "fileMenu" => {
                if which == "item" {
                    self.close_dialog("fileMenu");
                    self.file_menu_item(a.opt_int("i", -1));
                }
            }
            "rename" => {
                if which == "save" {
                    self.rename(&a.opt_string("text", ""));
                }
            }
            "details" => {
                if which == "copy_details" {
                    self.fx.push(fx(
                        "copy",
                        vec![
                            ("label", jx::s(self.s("file_details"))),
                            ("text", jx::s(self.ui.dl.details.clone())),
                        ],
                    ));
                    let said = self.s("copied");
                    self.say(said);
                }
            }
            "deleteSel" => {
                if which == "delete" {
                    self.delete_selected();
                }
            }
            _ => return false,
        }
        true
    }

    // ---- what effects found out ----

    /// The answer to an effect of the Downloads tab: the files of the library were read, files
    /// were deleted or renamed, or what a file says about itself was found out. False when the
    /// answer is not one of them.
    pub(crate) fn downloads_result(&mut self, id: &str, a: &Json) -> bool {
        match id {
            "library" => {
                self.ui.dl.files = a
                    .opt_arr("items")
                    .map(|list| list.items().iter().filter(|f| f.is_obj()).cloned().collect())
                    .unwrap_or_default();
                // files deleted elsewhere leave the selection
                let known: Vec<String> = self.ui.dl.files.iter().map(|f| f.opt_string("uri", "")).collect();
                self.ui.dl.selected.retain(|u| known.contains(u));
            }
            "deleteSel" => {
                self.ui.dl.selected.clear();
                let text = self.f("deleted_n_files", &[a.opt_int("n", 0).to_string()]);
                self.say(text);
                self.ask_files();
            }
            "deleteOne" => {
                if !a.opt_bool("ok", false) {
                    let text = self.s("couldn_t_delete");
                    self.say(text);
                }
                self.ask_files();
            }
            "rename" => {
                if !a.opt_bool("ok", false) {
                    let text = self.s("couldn_t_rename");
                    self.say(text);
                }
                self.ask_files();
            }
            "details" => self.details_show(a),
            _ => return false,
        }
        true
    }

    /// Name, type, size, length, resolution, bitrate, date, folder and the tags inside the file.
    fn details_show(&mut self, a: &Json) {
        let uri = self.ui.dl.file.clone();
        let Some(f) = self.file_of(&uri) else {
            return;
        };
        let name = f.opt_string("name", "file");
        let ms = f.opt_long("ms", 0);
        let (w, h) = (a.opt_int("w", 0), a.opt_int("h", 0));
        let bitrate = a.opt_long("bitrate", 0);
        let none = "—".to_string();
        let or_none = |text: String| if blank(&text) { none.clone() } else { text };
        let rows = [
            ("detail_name", name),
            ("detail_type", f.opt_string("mime", "")),
            ("detail_size", self.size(f.opt_long("size", 0))),
            (
                "detail_length",
                if ms > 0 { self.secs(ms / 1000) } else { none.clone() },
            ),
            (
                "detail_resolution",
                if w > 0 && h > 0 { format!("{w} × {h}") } else { none.clone() },
            ),
            (
                "detail_bitrate",
                if bitrate > 0 {
                    self.f("bitrate_kbps", &[(bitrate / 1000).to_string()])
                } else {
                    none.clone()
                },
            ),
            ("detail_added", or_none(a.opt_string("added", ""))),
            ("detail_folder", or_none(f.opt_string("path", ""))),
            ("detail_tags", or_none(a.opt_string("tag", ""))),
        ];
        let text = rows
            .iter()
            .map(|(key, value)| format!("{}: {}", self.s(key), value))
            .collect::<Vec<String>>()
            .join("\n");
        self.ui.dl.details = text.clone();
        self.show_dialog(
            D::new("details", "message")
                .s("title", self.s("file_details"))
                .s("message", text)
                .button("close", &self.s("close"), "pos")
                .button("copy_details", &self.s("copy_details"), "neu"),
        );
    }
}

/// `Float.toInt()`: the whole part, towards zero.
fn whole(value: f32) -> i32 {
    value as i32
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::screen::tests::{find, named_core, window};
    use crate::core::testing::TestCore;

    /// A core on the Downloads tab, with the queue and the library given.
    fn open(files: &str) -> TestCore {
        let mut c = named_core();
        c.ok(
            "queue.add",
            "{\"id\":3,\"link\":\"https://site/v\",\"title\":\"A clip\",\"dir\":\"/tmp/t3\",\"duration\":125,\"o\":{\"thumb\":true}}",
        );
        c.ok("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_downloads\"}");
        if !files.is_empty() {
            c.ok("ui", &format!("{{\"op\":\"result\",\"id\":\"library\",\"ok\":true,\"items\":{files}}}"));
        }
        c
    }

    fn pane(c: &mut TestCore) -> Json {
        window(c, "{}")
            .opt_obj("replace")
            .and_then(|r| r.opt_obj("downloadsPane"))
            .cloned()
            .unwrap_or(Json::Null)
    }

    fn event(c: &mut TestCore, id: &str, ev: &str, v: &str) -> Vec<Json> {
        c.effects("ui", &format!("{{\"op\":\"event\",\"id\":\"{id}\",\"ev\":\"{ev}\",\"v\":{v}}}"))
    }

    fn dialog(c: &mut TestCore, id: &str, which: &str, extra: &str) -> Vec<Json> {
        c.effects("ui", &format!("{{\"op\":\"dialog\",\"id\":\"{id}\",\"which\":\"{which}\"{extra}}}"))
    }

    fn effect<'a>(fx: &'a [Json], name: &str) -> Option<&'a Json> {
        fx.iter().find(|e| e.opt_string("do", "") == name)
    }

    fn list_rows(list: &Json) -> Vec<Json> {
        list.opt_arr("rows").map(|r| r.items().to_vec()).unwrap_or_default()
    }

    #[test]
    fn the_queue_is_drawn_from_the_downloads() {
        let mut c = open("");
        let p = pane(&mut c);
        assert_eq!(p.opt_string("id", ""), "downloadsPane");
        assert_eq!(p.opt_bool("keep", false), false);
        let tab = find(&p, "tabQueue").cloned().unwrap_or(Json::Null);
        assert_eq!(tab.opt_string("text", ""), "downloading_count");
        assert_eq!(tab.opt_string("bg", ""), "tonal");
        assert_eq!(find(&p, "tabDone").map(|t| t.opt_string("bg", "")), Some("outlined".to_string()));
        let list = find(&p, "taskList").cloned().unwrap_or(Json::Null);
        let row = list_rows(&list);
        assert_eq!(row.len(), 1);
        assert_eq!(row[0].opt_string("key", ""), "task:3");
        assert_eq!(row[0].opt_int("val", 0), 3);
        assert_eq!(row[0].opt_bool("tap", false), false); // nothing to open: a queued download
        assert_eq!(row[0].opt_bool("long", false), true);
        let title = find(&row[0], "title").cloned().unwrap_or(Json::Null);
        assert_eq!(title.opt_string("text", ""), "A clip");
        assert_eq!(find(&row[0], "pause").map(|b| b.opt_string("icon", "")), Some("ic_pause".to_string()));
        assert_eq!(find(&row[0], "cancel").map(|b| b.opt_int("val", 0)), Some(3));
        // the queue is shown: the library is not filled in, and there is nothing in it
        assert_eq!(find(&p, "fileList").map(|l| l.opt_bool("show", true)), Some(false));
        assert_eq!(find(&p, "emptyView").map(|t| t.opt_string("text", "")), Some("empty_queue".to_string()));
        assert_eq!(find(&p, "queueInfo").map(|t| t.opt_string("text", "")), Some("queue_active\nqueue_hint".to_string()));
        assert_eq!(find(&p, "pauseAllBtn").map(|t| t.opt_string("text", "")), Some("pause_all".to_string()));
    }

    #[test]
    fn a_download_is_paused_resumed_and_cancelled() {
        let mut c = open("");
        let fx = event(&mut c, "pause", "tap", "3");
        let q = effect(&fx, "queue").cloned().unwrap_or(Json::Null);
        assert_eq!(q.opt_string("act", ""), "pause");
        assert_eq!(q.opt_int("id", 0), 3);
        // a download that does not run is started again by the same button
        c.0.tasks[0].st = St::Paused;
        let fx = event(&mut c, "pause", "tap", "3");
        assert_eq!(effect(&fx, "queue").map(|q| q.opt_string("act", "")), Some("resume".to_string()));
        let fx = event(&mut c, "cancel", "tap", "3");
        assert_eq!(effect(&fx, "queue").map(|q| q.opt_string("act", "")), Some("cancel".to_string()));
        // all of them: the dialog asks first
        let fx = event(&mut c, "cancelAllBtn", "tap", "null");
        assert!(effect(&fx, "dialog").is_some());
        assert!(effect(&dialog(&mut c, "cancelAll", "no", ""), "queue").is_none());
        let fx = dialog(&mut c, "cancelAll", "yes", "");
        assert_eq!(effect(&fx, "queue").map(|q| q.opt_string("act", "")), Some("cancelAll".to_string()));
        // a failed download: its error opens with a tap, and it can be started again
        c.0.tasks[0].st = St::Failed;
        c.0.tasks[0].err = "HTTP 403".to_string();
        let p = pane(&mut c);
        let row = list_rows(&find(&p, "taskList").cloned().unwrap_or(Json::Null));
        assert_eq!(row[0].opt_bool("tap", false), true);
        assert_eq!(find(&row[0], "pause").map(|b| b.opt_string("icon", "")), Some("ic_play".to_string()));
        let fx = event(&mut c, "task", "tap", "3");
        let d = effect(&fx, "dialog").cloned().unwrap_or(Json::Null);
        assert_eq!(d.opt_string("id", ""), "error");
        assert_eq!(d.opt_string("message", ""), "error_text");
        let fx = dialog(&mut c, "error", "copy", "");
        assert_eq!(effect(&fx, "copy").map(|e| e.opt_string("text", "")), Some("error_text".to_string()));
        // its menu: run next, copy link, open link, show error, retry
        let fx = event(&mut c, "task", "long", "3");
        let d = effect(&fx, "dialog").cloned().unwrap_or(Json::Null);
        assert_eq!(d.opt_arr("items").map(|i| i.len()), Some(5));
        let fx = dialog(&mut c, "taskMenu", "item", ",\"i\":4");
        assert_eq!(effect(&fx, "queue").map(|q| q.opt_string("act", "")), Some("resume".to_string()));
        assert_eq!(effect(&fx, "dismiss").map(|e| e.opt_string("id", "")), Some("taskMenu".to_string()));
        let fx = dialog(&mut c, "taskMenu", "item", ",\"i\":1");
        assert_eq!(effect(&fx, "copy").map(|e| e.opt_string("text", "")), Some("https://site/v".to_string()));
    }

    #[test]
    fn the_library_shows_what_was_read_and_plays_it() {
        let files = "[{\"uri\":\"content://media/1\",\"name\":\"ytclip-test (1080P).mp4\",\"size\":1048576,\"mime\":\"video/mp4\",\"added\":20,\"ms\":65000,\"path\":\"Movies/YtClip/\"},\
            {\"uri\":\"content://media/2\",\"name\":\"song.m4a\",\"size\":2048,\"mime\":\"audio/m4a\",\"added\":10,\"ms\":0,\"path\":\"Music/YtClip/\"}]";
        let mut c = open(files);
        c.ok("ui", "{\"op\":\"event\",\"id\":\"tabDone\",\"ev\":\"tap\"}");
        let p = pane(&mut c);
        let row = list_rows(&find(&p, "fileList").cloned().unwrap_or(Json::Null));
        assert_eq!(row.len(), 2);
        assert_eq!(row[0].opt_string("key", ""), "file:content://media/1");
        assert_eq!(find(&row[0], "title").map(|t| t.opt_string("text", "")), Some("ytclip-test (1080P)".to_string()));
        assert_eq!(find(&row[0], "pick").map(|t| t.opt_bool("show", true)), Some(false));
        assert_eq!(find(&p, "fileStats").map(|t| t.opt_string("text", "")), Some("files_stats".to_string()));
        // one tap plays the file: the player lies over the screens
        event(&mut c, "file", "tap", "\"content://media/1\"");
        assert!(c.0.ui.player.open);
        assert_eq!(c.0.ui.player.title, "ytclip-test (1080P)");
        let root = window(&mut c, "{}");
        assert!(root.opt_obj("overlay").is_some());
        // while it lies over the tab, the tab is left as it is
        let over = root.opt_obj("replace").and_then(|r| r.opt_obj("downloadsPane")).cloned().unwrap_or(Json::Null);
        assert_eq!(over.opt_bool("keep", false), true);
        assert_eq!(over.opt_bool("show", true), true);
        c.ok("ui", "{\"op\":\"back\"}");
        assert!(!c.0.ui.player.open);
        // the filter and the search box choose what is listed
        event(&mut c, "fAudio", "tap", "null");
        assert_eq!(c.0.pref_int("fileFilter", 0), 2);
        let row = list_rows(&find(&pane(&mut c), "fileList").cloned().unwrap_or(Json::Null));
        assert_eq!(row.len(), 1);
        assert_eq!(row[0].opt_string("key", ""), "file:content://media/2");
        event(&mut c, "fAll", "tap", "null");
        event(&mut c, "fileSearch", "change", "\"TEST\"");
        let row = list_rows(&find(&pane(&mut c), "fileList").cloned().unwrap_or(Json::Null));
        assert_eq!(row.len(), 1);
        assert_eq!(row[0].opt_string("key", ""), "file:content://media/1");
        // the sort is a setting
        let fx = event(&mut c, "sortBtn", "tap", "null");
        assert_eq!(effect(&fx, "dialog").map(|d| d.opt_string("kind", "")), Some("single".to_string()));
        dialog(&mut c, "sort", "item", ",\"i\":2");
        assert_eq!(c.0.pref_int("sort", 0), 2);
    }

    #[test]
    fn files_are_picked_deleted_and_renamed() {
        let files = "[{\"uri\":\"content://media/1\",\"name\":\"one.mp4\",\"size\":10,\"mime\":\"video/mp4\",\"added\":2,\"ms\":0},\
            {\"uri\":\"content://media/2\",\"name\":\"two.mp4\",\"size\":20,\"mime\":\"video/mp4\",\"added\":1,\"ms\":0}]";
        let mut c = open(files);
        event(&mut c, "tabDone", "tap", "null");
        // a long press starts picking; the box of a row says which file it belongs to
        event(&mut c, "file", "long", "\"content://media/1\"");
        assert_eq!(c.0.ui.dl.selected, vec!["content://media/1".to_string()]);
        let p = pane(&mut c);
        let row = list_rows(&find(&p, "fileList").cloned().unwrap_or(Json::Null));
        assert_eq!(find(&row[0], "pick").map(|t| t.opt_bool("on", false)), Some(true));
        assert_eq!(find(&row[0], "pick").map(|t| t.opt_string("val", "")), Some("content://media/1".to_string()));
        assert_eq!(find(&p, "selCount").map(|t| t.opt_string("text", "")), Some("n_selected".to_string()));
        assert_eq!(find(&p, "fileTools").map(|t| t.opt_bool("show", true)), Some(false));
        // while files are picked a tap picks instead of playing
        event(&mut c, "file", "tap", "\"content://media/2\"");
        assert!(!c.0.ui.player.open);
        assert_eq!(c.0.ui.dl.selected.len(), 2);
        let fx = event(&mut c, "selShareBtn", "tap", "null");
        let share = effect(&fx, "shareMany").cloned().unwrap_or(Json::Null);
        assert_eq!(share.opt_arr("uris").map(|u| u.len()), Some(2));
        assert_eq!(share.opt_string("mime", ""), "video/*");
        // Back leaves the picked files first
        assert_eq!(c.ok("ui", "{\"op\":\"back\"}").get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean), Some(true));
        assert!(c.0.ui.dl.selected.is_empty());
        assert_eq!(c.0.ui.tab, "downloads");
        // the menu of a file: rename, details, delete
        event(&mut c, "more", "tap", "\"content://media/2\"");
        let fx = dialog(&mut c, "fileMenu", "item", ",\"i\":3");
        let d = effect(&fx, "dialog").cloned().unwrap_or(Json::Null);
        assert_eq!(d.opt_string("id", ""), "rename");
        assert_eq!(d.opt_string("text", ""), "two");
        let fx = dialog(&mut c, "rename", "save", ",\"text\":\"  a/b?  \"");
        let r = effect(&fx, "rename").cloned().unwrap_or(Json::Null);
        assert_eq!(r.opt_string("uri", ""), "content://media/2");
        assert_eq!(r.opt_string("name", ""), "ab.mp4");
        let fx = dialog(&mut c, "fileMenu", "item", ",\"i\":4");
        assert_eq!(effect(&fx, "meta").map(|e| e.opt_string("uri", "")), Some("content://media/2".to_string()));
        let fx = c.effects(
            "ui",
            "{\"op\":\"result\",\"id\":\"details\",\"ok\":true,\"w\":1920,\"h\":1080,\"bitrate\":1500000,\"tag\":\"T — A\",\"added\":\"today\"}",
        );
        let d = effect(&fx, "dialog").cloned().unwrap_or(Json::Null);
        assert_eq!(d.opt_string("id", ""), "details");
        let message = d.opt_string("message", "");
        assert!(message.starts_with("detail_name: two.mp4\ndetail_type: video/mp4\n"), "{message}");
        assert!(message.contains("\ndetail_resolution: 1920 × 1080\n"), "{message}");
        assert!(message.contains("\ndetail_tags: T — A"), "{message}");
        let fx = dialog(&mut c, "details", "copy_details", "");
        assert_eq!(effect(&fx, "copy").map(|e| e.opt_string("text", "")), Some(message));
        let fx = dialog(&mut c, "fileMenu", "item", ",\"i\":5");
        let del = effect(&fx, "delete").cloned().unwrap_or(Json::Null);
        assert_eq!(del.opt_string("id", ""), "deleteOne");
        assert_eq!(del.opt_arr("uris").map(|u| u.len()), Some(1));
        // what the effect found out: the list is read again
        let fx = c.effects("ui", "{\"op\":\"result\",\"id\":\"deleteOne\",\"ok\":false,\"n\":0}");
        assert_eq!(effect(&fx, "files").map(|e| e.opt_string("id", "")), Some("library".to_string()));
        assert!(effect(&fx, "toast").is_some());
        // a file that is gone leaves the picked ones
        event(&mut c, "file", "long", "\"content://media/1\"");
        c.ok("ui", "{\"op\":\"result\",\"id\":\"library\",\"ok\":true,\"items\":[{\"uri\":\"content://media/2\",\"name\":\"two.mp4\",\"size\":20,\"mime\":\"video/mp4\",\"added\":1,\"ms\":0}]}");
        assert!(c.0.ui.dl.selected.is_empty());
    }

    #[test]
    fn the_meter_follows_the_speed() {
        let mut c = open("");
        c.0.tasks[0].st = St::Running;
        c.0.tasks[0].bps = 2_000_000;
        // the card is there as soon as a download runs; the first half second fills it in
        let p0 = pane(&mut c);
        assert_eq!(find(&p0, "speedCard").map(|t| t.opt_bool("show", true)), Some(true));
        assert_eq!(find(&p0, "speedValue").map(|t| t.opt_string("text", "")), Some("0 B/s".to_string()));
        event(&mut c, "meter", "tick", "null");
        let p1 = pane(&mut c);
        let value = find(&p1, "speedValue").cloned().unwrap_or(Json::Null);
        assert_eq!(value.opt_bool("show", true), true);
        assert_eq!(value.opt_string("text", ""), "1.9 MB/s");
        assert_eq!(find(&p1, "speedGraph").map(|g| g.opt_long("seq", -1)), Some(0));
        event(&mut c, "meter", "tick", "null");
        let p2 = pane(&mut c);
        assert_eq!(find(&p2, "speedGraph").map(|g| g.opt_long("seq", -1)), Some(1));
        assert_eq!(find(&p2, "speedGraph").map(|g| g.opt_long("val", -1)), Some(2_000_000));
        assert_eq!(find(&p2, "speedSub").map(|t| t.opt_string("text", "")), Some("speed_sub".to_string()));
        // nothing runs any more: the meter goes back to nothing
        c.0.tasks[0].st = St::Paused;
        let p3 = pane(&mut c);
        assert_eq!(find(&p3, "speedCard").map(|t| t.opt_bool("show", true)), Some(false));
        // the library does not show it
        c.0.tasks[0].st = St::Running;
        event(&mut c, "tabDone", "tap", "null");
        assert_eq!(find(&pane(&mut c), "speedCard").map(|t| t.opt_bool("show", true)), Some(false));
    }

    #[test]
    fn names_and_numbers() {
        assert_eq!(base_name("a.b.mp4"), "a.b");
        assert_eq!(base_name("noext"), "noext");
        assert_eq!(base_name(""), "");
        assert_eq!(extension("a.b.mp4"), "mp4");
        assert_eq!(extension("noext"), "");
        assert_eq!(whole(45.9), 45);
        assert_eq!(whole(-1.0), -1);
    }
}
