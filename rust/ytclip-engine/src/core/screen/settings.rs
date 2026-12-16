//! The Settings tab: the search box, every settings row and the dialogs behind the rows.
//!
//! The rows are data. A group is a list of rows; a row is an action (it opens a dialog or starts
//! something), a choice (one of a few values, kept as an index) or a switch (on or off). What a
//! row shows is read from the settings and from the facts the Kotlin side sends (the engine
//! version, whether the app may run in the background …).

use super::{blank, D, N};
use crate::core::jsonx::{self as jx, Json};
use crate::core::{fx, port, Core};

/// A row of a group.
#[derive(Clone, Copy)]
enum Row {
    Action(&'static str),
    Choice(&'static str),
    Switch(&'static str),
}

/// A row that keeps one of a few values as an index.
struct Choice {
    key: &'static str,
    title: &'static str,
    labels: &'static [&'static str],
    def: i32,
}

/// A row that is on or off. `confirm` asks before the row is switched on.
struct Switch {
    key: &'static str,
    title: &'static str,
    def: bool,
    sub: &'static str,
    confirm: Option<(&'static str, &'static str)>,
}

/// The languages the app is translated into, most spoken first ("" = follow the system).
static APP_LANGUAGES: &[&str] = &["", "en", "zh", "hi", "es", "ar", "fr", "bn", "pt", "ru", "ur"];

/// The SponsorBlock segment types that can be cut out: setting key and the name of its text.
static SB_KEYS: &[(&str, &str)] = &[
    ("sponsor", "sponsors"),
    ("selfpromo", "self_promos"),
    ("interaction", "subscription_reminders"),
    ("intro", "intro"),
    ("outro", "outro"),
    ("preview", "previews"),
    ("filler", "fillers"),
    ("music_offtopic", "non_music_and_off"),
];
const SB_DEFAULT: &str = "sponsor,selfpromo,interaction,intro,outro";

/// Background mode by default: follow the system.
const DEFAULT_MODE: i32 = 4;
/// Accent colour by default: blue.
const DEFAULT_ACCENT: i32 = 1;
/// The background colours the theme picker shows.
static BG_PREVIEW: &[i64] = &[0xFF0F0F10, 0xFF000000, 0xFF080C1C, 0xFFF5F5F7];
/// The accent colours the theme picker shows.
static ACCENTS: &[i64] = &[
    0xFFFFD60A, 0xFF2F80FF, 0xFF00E676, 0xFFFF3B3B, 0xFF8B5CFF, 0xFFFF7A00, 0xFFFF2E88, 0xFF00D9FF, 0xFFB6FF00, 0xFFE040FB,
];

/// The action rows with the names of their texts.
static ACTIONS: &[(&str, &str)] = &[
    ("lang", "app_language"),
    ("theme", "theme"),
    ("incognito", "incognito"),
    ("sbcats", "sponsorblock_categories"),
    ("folder", "download_folder"),
    ("background", "background_run"),
    ("extra", "extra_yt_dlp_options"),
    ("proxy", "proxy"),
    ("engine", "download_engine_yt_dlp"),
    ("ua", "user_agent"),
    ("hdr", "custom_http_headers"),
    ("sched_from", "window_start"),
    ("sched_to", "window_end"),
    ("dsid", "data_sync_id"),
    ("yea", "extra_youtube_extractor_args"),
    ("import_links", "import_links"),
    ("log_view", "view_download_log"),
    ("clear_temp", "clear_temporary_files"),
    ("history", "download_history"),
    ("stats", "statistics"),
    ("export_history", "export_history"),
    ("backup_save", "save_settings_to_a"),
    ("backup_load", "restore_settings_from_a"),
    ("engine_self_test", "rust_engine"),
    ("changelog", "what_s_new"),
];

static CHOICES: &[Choice] = &[
    Choice {
        key: "quality",
        title: "default_quality",
        labels: &["best_up_to_4k", "q_4k", "q_2k", "q_1080p", "q_720p", "q_480p", "q_360p", "audio_m4a", "audio_mp3_128k"],
        def: 0,
    },
    Choice {
        key: "fname",
        title: "file_name",
        labels: &["title_quality", "title", "channel_title", "upload_date_title", "title_video_id"],
        def: 0,
    },
    Choice { key: "subfmt", title: "subtitle_format", labels: &["srt", "vtt"], def: 0 },
    Choice { key: "thumbfmt", title: "thumbnail_format", labels: &["jpg", "png"], def: 0 },
    Choice { key: "parallel", title: "simultaneous_downloads", labels: &["1", "2", "3"], def: 1 },
    Choice { key: "threads", title: "connections_per_download", labels: &["1", "q_4_faster", "q_8_fastest"], def: 2 },
    Choice { key: "speed", title: "speed_limit", labels: &["unlimited", "1 MB/s", "2 MB/s", "5 MB/s"], def: 0 },
    Choice { key: "frag", title: "parallel_fragments", labels: &["1", "2", "4", "8"], def: 2 },
    Choice { key: "pclient", title: "player_client", labels: &["auto", "tv", "web_safari", "web", "mobile_web"], def: 0 },
    Choice { key: "chan", title: "yt_dlp_update_channel", labels: &["stable", "nightly", "master"], def: 0 },
];

static SWITCHES: &[Switch] = &[
    Switch { key: "embed", title: "embed_metadata_chapters_amp", def: true, sub: "titles_chapters_and_album", confirm: None },
    Switch { key: "split", title: "split_by_chapters", def: false, sub: "saves_each_chapter_as", confirm: None },
    Switch { key: "restrict", title: "safe_file_names", def: false, sub: "removes_accents_emoji_and", confirm: None },
    Switch { key: "autosub", title: "save_automatic_subtitles", def: true, sub: "use_auto_generated_captions", confirm: None },
    Switch { key: "cropsq", title: "square_cover_art_for", def: false, sub: "center_crops_the_thumbnail", confirm: None },
    Switch { key: "turbo", title: "turbo_downloads_aria2c", def: true, sub: "up_to_16_connections", confirm: None },
    Switch { key: "ask", title: "ask_before_downloading", def: true, sub: "off_one_tap_starts", confirm: None },
    Switch { key: "wifi", title: "wi_fi_only", def: false, sub: "wait_for_wi_fi", confirm: None },
    Switch { key: "retry", title: "auto_retry", def: true, sub: "tries_again_twice_when", confirm: None },
    Switch { key: "precise", title: "precise_trimming_by_default", def: false, sub: "slower_but_cuts_exactly", confirm: None },
    Switch { key: "siteDefaults", title: "remember_site", def: true, sub: "remember_site_sub", confirm: None },
    Switch { key: "use_account", title: "use_my_google_account", def: true, sub: "", confirm: None },
    Switch { key: "clipwatch", title: "offer_to_download_copied", def: true, sub: "shows_a_prompt_when", confirm: None },
    Switch { key: "autoupd", title: "update_yt_dlp_automatically", def: true, sub: "checks_once_a_day", confirm: None },
    Switch { key: "notify", title: "notify_when_a_download", def: true, sub: "shows_a_notification_with", confirm: None },
    Switch { key: "ipv4", title: "force_ipv4", def: false, sub: "use_ipv4_only_fixes", confirm: None },
    Switch {
        key: "nocert",
        title: "skip_certificate_checks",
        def: false,
        sub: "",
        confirm: Some(("nocert_confirm_title", "nocert_confirm_message")),
    },
    Switch { key: "metered", title: "pause_on_metered_networks", def: false, sub: "waits_while_the_connection", confirm: None },
    Switch { key: "sched", title: "download_only_inside_a", def: false, sub: "downloads_wait_outside_the", confirm: None },
    Switch { key: "nopart", title: "no_partial_files", def: false, sub: "writes_the_final_file", confirm: None },
    Switch { key: "noflat", title: "read_playlists_in_full", def: false, sub: "slower_to_open_big", confirm: None },
    Switch { key: "log", title: "log_downloads", def: false, sub: "keeps_a_short_log", confirm: None },
    Switch { key: "nohist", title: "don_t_record_downloads", def: false, sub: "finished_downloads_are_not", confirm: None },
];

/// The groups from top to bottom, each with its rows.
static GROUPS: &[(&str, &[Row])] = &[
    ("appearance_amp_privacy", &[Row::Action("lang"), Row::Action("theme"), Row::Action("incognito")]),
    (
        "quality_amp_format",
        &[
            Row::Choice("quality"),
            Row::Switch("embed"),
            Row::Choice("fname"),
            Row::Switch("split"),
            Row::Switch("restrict"),
            Row::Choice("subfmt"),
            Row::Switch("autosub"),
            Row::Choice("thumbfmt"),
            Row::Switch("cropsq"),
            Row::Action("sbcats"),
            Row::Action("folder"),
        ],
    ),
    ("speed", &[Row::Switch("turbo"), Row::Choice("parallel"), Row::Choice("threads"), Row::Choice("speed")]),
    (
        "behaviour",
        &[
            Row::Switch("ask"),
            Row::Switch("wifi"),
            Row::Switch("retry"),
            Row::Switch("precise"),
            Row::Switch("siteDefaults"),
            Row::Action("background"),
        ],
    ),
    (
        "account_amp_engine",
        &[Row::Switch("use_account"), Row::Action("extra"), Row::Action("proxy"), Row::Action("engine"), Row::Choice("frag")],
    ),
    ("optional_features", &[Row::Switch("clipwatch"), Row::Switch("autoupd"), Row::Switch("notify")]),
    ("network", &[Row::Switch("ipv4"), Row::Switch("nocert"), Row::Switch("metered"), Row::Action("ua"), Row::Action("hdr")]),
    ("schedule", &[Row::Switch("sched"), Row::Action("sched_from"), Row::Action("sched_to")]),
    ("youtube_engine", &[Row::Choice("pclient"), Row::Action("dsid"), Row::Action("yea"), Row::Choice("chan")]),
    ("files_amp_playlists", &[Row::Switch("nopart"), Row::Switch("noflat"), Row::Action("import_links")]),
    ("logs_amp_storage", &[Row::Switch("log"), Row::Action("log_view"), Row::Action("clear_temp")]),
    (
        "history",
        &[Row::Switch("nohist"), Row::Action("history"), Row::Action("stats"), Row::Action("export_history")],
    ),
    ("backup", &[Row::Action("backup_save"), Row::Action("backup_load")]),
    ("about", &[Row::Action("engine_self_test"), Row::Action("changelog")]),
];

/// `"%02d:%02d".format(minutes / 60, minutes % 60)`.
fn hhmm(minutes: i32) -> String {
    format!("{:02}:{:02}", minutes / 60, minutes % 60)
}

impl Core {
    // ---- the tree ----

    /// The Settings tab: the search box and, under it, the groups with their rows. The search box
    /// hides every row whose title does not contain the typed text.
    pub(crate) fn settings_pane(&self) -> Json {
        let query = self.ui.settings_query.clone();
        let needle = port::trim_kt(&query).to_lowercase();
        let mut top: Vec<Json> = Vec::new();
        top.push(
            N::new("text")
                .s("text", self.s("download_settings"))
                .d("size", 26.0)
                .b("bold", true)
                .pad(22, 24, 22, 2)
                .show(needle.is_empty())
                .done(),
        );
        for (title, rows) in GROUPS {
            let mut kids: Vec<Json> = Vec::new();
            let mut any = false;
            let mut shown = 0;
            for row in rows.iter() {
                let (key, title, sub, switch) = self.row_parts(row);
                let show = needle.is_empty() || title.to_lowercase().contains(&needle);
                if show {
                    if shown > 0 {
                        kids.push(N::new("divider").l("bg", 0x22808080).i("ms", 16).done());
                    }
                    shown += 1;
                    any = true;
                }
                kids.push(self.row_node(&key, title, sub, switch).show(show).done());
            }
            top.push(
                N::new("text")
                    .s("text", self.s(title))
                    .b("upper", true)
                    .d("size", 12.0)
                    .d("alpha", 0.6)
                    .d("ls", 0.06)
                    .pad(22, 20, 22, 6)
                    .show(any)
                    .done(),
            );
            top.push(
                N::new("card")
                    .s("style", "filled")
                    .i("ms", 12)
                    .i("me", 12)
                    .show(any)
                    .kid(N::new("col").i("h", -2).kids(kids).done())
                    .done(),
            );
        }
        N::new("col")
            .id("settingsPane")
            .s("fx", "fade")
            .show(self.ui.tab == "settings")
            .kid(
                N::new("input")
                    .id("settingsSearch")
                    .s("hint", self.s("search_settings"))
                    .s("val", query)
                    .s("ime", "search")
                    .i("ms", 12)
                    .i("me", 12)
                    .i("mt", 8)
                    .done(),
            )
            .kid(
                N::new("scroll")
                    .i("h", 0)
                    .d("weight", 1.0)
                    .kid(N::new("col").id("settingsBox").i("h", -2).kids(top).done())
                    .done(),
            )
            .done()
    }

    /// The key, the title, the line under the title and the switch of a row.
    fn row_parts(&self, row: &Row) -> (String, String, String, Option<(&'static str, bool)>) {
        match row {
            Row::Action(key) => {
                let title = ACTIONS.iter().find(|(k, _)| k == key).map(|(_, t)| *t).unwrap_or(key);
                (key.to_string(), self.s(title), self.action_sub(key), None)
            }
            Row::Choice(key) => match CHOICES.iter().find(|c| c.key == *key) {
                Some(c) => {
                    let last = c.labels.len().saturating_sub(1) as i32;
                    let i = self.pref_int(c.key, c.def).clamp(0, last) as usize;
                    (c.key.to_string(), self.s(c.title), self.s(c.labels[i]), None)
                }
                None => (key.to_string(), key.to_string(), String::new(), None),
            },
            Row::Switch(key) => match SWITCHES.iter().find(|s| s.key == *key) {
                Some(s) => (
                    s.key.to_string(),
                    self.s(s.title),
                    self.switch_sub(s),
                    Some((s.key, self.pref_bool(s.key, s.def))),
                ),
                None => (key.to_string(), key.to_string(), String::new(), None),
            },
        }
    }

    /// One row: the title and its line, and the switch for a row that has one. A row with a
    /// switch switches it; any other row sends an event when it is tapped.
    fn row_node(&self, key: &str, title: String, sub: String, switch: Option<(&str, bool)>) -> N {
        let mut row = N::new("row")
            .id(&format!("row_{key}"))
            .s("gravity", "center_vertical")
            .s("bg", "selectable")
            .pad(16, 14, 16, 14);
        row = match switch {
            Some((k, _)) => row.s("toggle", k),
            None => row.tap(),
        };
        row.kid(
            N::new("col")
                .i("w", 0)
                .d("weight", 1.0)
                .kid(N::new("text").s("text", title).d("size", 16.0).done())
                .kid(N::new("text").s("text", sub).d("size", 13.0).d("alpha", 0.7).done())
                .done(),
        )
        .kid_opt(switch.map(|(k, on)| N::new("switch").id(k).b("on", on).done()))
    }

    /// The line under the title of an action row.
    fn action_sub(&self, key: &str) -> String {
        let pref_or = |k: &str, fallback: &str| -> String {
            let v = self.pref_str(k, "");
            if blank(&v) { self.s(fallback) } else { v }
        };
        match key {
            "lang" => self.language_name(&self.pref_str("lang", "")),
            "theme" => self.s("theme_sub"),
            "incognito" => self.s(if self.incognito { "incognito_on" } else { "incognito_off" }),
            "sbcats" => {
                let n = self.pref_str("sbcats", SB_DEFAULT).split(',').filter(|c| !blank(c)).count();
                if n == 0 { self.s("sb_off") } else { self.f("sb_n_categories", &[n.to_string()]) }
            }
            "folder" => {
                let name = self.folder_name();
                self.f("folder_location", &[name.clone(), name])
            }
            "background" => {
                self.s(if self.fact_bool("exempt") { "background_allowed" } else { "background_tap_to_allow" })
            }
            "extra" => pref_or("extra", "extra_args_none"),
            "proxy" => pref_or("proxy", "proxy_off"),
            "engine" => {
                let v = self.fact_text("version");
                self.f("engine_version", &[if v.is_empty() { "…".to_string() } else { v }])
            }
            "ua" => pref_or("ua", "default_label"),
            "hdr" => {
                let n = jx::lines(&self.pref_str("hdr", "")).iter().filter(|l| l.contains(':')).count();
                if n == 0 { self.s("none") } else { self.f("header_count", &[n.to_string()]) }
            }
            "sched_from" => hhmm(self.pref_int("sched_from", 0)),
            "sched_to" => hhmm(self.pref_int("sched_to", 360)),
            "dsid" => pref_or("dsid", "not_set"),
            "yea" => pref_or("yea", "none"),
            "import_links" => self.s("import_links_sub"),
            "log_view" => self.s("last_200_lines"),
            "clear_temp" => self.s("frees_space_running_downloads"),
            "history" => self.f("history_items", &[self.history().len().to_string()]),
            "stats" => self.s("statistics_sub"),
            "export_history" => self.s("export_history_sub"),
            "backup_save" => self.s("download_settings_only_never"),
            "backup_load" => self.s("loads_a_settings_file"),
            "engine_self_test" => self.engine_label(),
            "changelog" => self.f("app_version", &[self.fact_text("appVersion")]),
            _ => String::new(),
        }
    }

    /// The line under the title of a switch row.
    fn switch_sub(&self, s: &Switch) -> String {
        match s.key {
            "use_account" => self.s(if self.fact_bool("imported") {
                "account_imported"
            } else if self.fact_bool("signedIn") {
                "account_signed_in"
            } else {
                "account_not_linked"
            }),
            "nocert" => self.s(if self.pref_bool("nocert", false) { "nocert_on" } else { "nocert_off" }),
            _ => self.s(s.sub),
        }
    }

    /// The name of a language in that language itself, so it can be found whatever the phone is set to.
    fn language_name(&self, tag: &str) -> String {
        self.s(match tag {
            "en" => "lang_english",
            "zh" => "lang_chinese",
            "hi" => "lang_hindi",
            "es" => "lang_spanish",
            "ar" => "lang_arabic",
            "fr" => "lang_french",
            "bn" => "lang_bengali",
            "pt" => "lang_portuguese",
            "ru" => "lang_russian",
            "ur" => "lang_urdu",
            _ => "system_default",
        })
    }

    /// What the last self-test of the engine found on this device.
    fn engine_label(&self) -> String {
        let Some(r) = self.fact("engine") else {
            return self.s("engine_check_pending");
        };
        let cases = r.opt_int("cases", 0);
        let mismatches = r.opt_int("mismatches", 0);
        if !r.opt_bool("native", false) {
            self.s("engine_kotlin_only")
        } else if mismatches == 0 {
            self.f("engine_matches", &[cases.to_string(), cases.to_string()])
        } else {
            self.f("engine_differs", &[mismatches.to_string(), cases.to_string()])
        }
    }

    /// The finished downloads, newest first, as the core keeps them.
    fn history(&self) -> Vec<Json> {
        self.history_all_cmd().ok().map(|v| v.items().to_vec()).unwrap_or_default()
    }

    // ---- taps ----

    /// A tap on an element of the Settings tab: `id` is the element (a row is `row_` and its key)
    /// and `ev` says what happened.
    pub(crate) fn settings_event(&mut self, id: &str, ev: &str, a: &Json) -> bool {
        if id == "settingsSearch" {
            if ev == "change" {
                self.ui.settings_query = a.opt_string("v", "");
            }
            return true;
        }
        if let Some(rest) = id.strip_prefix("theme_") {
            if let Some(n) = rest.strip_prefix("bg_").and_then(|n| n.parse::<usize>().ok()) {
                self.theme_choose("bg", n);
                return true;
            }
            if let Some(n) = rest.strip_prefix("accent_").and_then(|n| n.parse::<usize>().ok()) {
                self.theme_choose("accent", n);
                return true;
            }
            if rest == "anim" {
                if ev == "change" {
                    self.put_pref("anim", jx::b(a.opt_bool("v", false)));
                }
                return true;
            }
            return false;
        }
        let key = id.strip_prefix("row_").unwrap_or(id);
        if let Some(s) = SWITCHES.iter().find(|s| s.key == key) {
            if ev == "change" {
                self.switch_event(s, a.opt_bool("v", false));
            }
            return true;
        }
        if let Some(c) = CHOICES.iter().find(|c| c.key == key) {
            self.choice_dialog(c);
            return true;
        }
        match key {
            "lang" => self.language_dialog(),
            "theme" => self.theme_dialog(),
            "incognito" => {
                let on = !self.incognito;
                self.incognito = on;
                self.fx.push(fx("incognito", vec![("on", jx::b(on))]));
            }
            "sbcats" => self.sb_dialog(),
            "folder" => {
                let name = self.folder_name();
                self.show_dialog(
                    D::new("folder", "text")
                        .s("title", self.s("folder_name"))
                        .s("text", name)
                        .button("save", &self.s("save"), "pos")
                        .button("cancel", &self.s("cancel"), "neg"),
                );
            }
            "background" => {
                let ask = !self.fact_bool("exempt");
                self.fx.push(fx("background", vec![("ask", jx::b(ask))]));
            }
            "extra" => {
                self.show_dialog(
                    D::new("extra", "text")
                        .s("title", self.s("extra_yt_dlp_options"))
                        .s("message", self.s("advanced_add_yt_dlp"))
                        .s("hint", "--sleep-interval 2 --no-mtime")
                        .s("text", self.pref_str("extra", ""))
                        .hold()
                        .button("save", &self.s("save"), "pos")
                        .button("clear", &self.s("clear"), "neu")
                        .button("cancel", &self.s("cancel"), "neg"),
                );
            }
            "proxy" => {
                self.show_dialog(
                    D::new("proxy", "text")
                        .s("title", self.s("proxy"))
                        .s("message", self.s("routes_downloads_through_a"))
                        .s("hint", self.s("hint_proxy"))
                        .s("text", self.pref_str("proxy", ""))
                        .button("save", &self.s("save"), "pos")
                        .button("off", &self.s("off"), "neu")
                        .button("cancel", &self.s("cancel"), "neg"),
                );
            }
            "engine" => {
                self.hint(self.s("updating_the_engine"));
                self.fx.push(fx("engineUpdate", vec![]));
            }
            "ua" => self.text_dialog("ua", "user_agent", "ua", "hint_user_agent", false, "note_user_agent"),
            "hdr" => self.text_dialog("hdr", "custom_http_headers", "hdr", "hint_headers", true, "note_headers"),
            "dsid" => self.text_dialog("dsid", "data_sync_id", "dsid", "hint_dsid", false, "note_dsid"),
            "yea" => self.text_dialog("yea", "extra_youtube_extractor_args", "yea", "hint_yea", false, "note_yea"),
            "sched_from" | "sched_to" => {
                let cur = self.pref_int(key, if key == "sched_from" { 0 } else { 360 });
                self.show_dialog(D::new(key, "time").i("hour", cur / 60).i("minute", cur % 60));
            }
            "import_links" => {
                self.fx
                    .push(fx("pick", vec![("id", jx::s("links")), ("mimes", jx::strings(&["*/*".to_string()]))]));
            }
            "log_view" => {
                let text = std::fs::read_to_string(self.paths.log_file()).unwrap_or_default();
                let shown = self
                    .log_read_cmd(&jx::obj(vec![("text", jx::s(text))]))
                    .map(|v| v.to_java_string())
                    .unwrap_or_default();
                let message = if blank(&shown) { self.s("log_empty") } else { shown };
                self.show_dialog(
                    D::new("log", "message")
                        .s("title", self.s("download_log"))
                        .s("message", message)
                        .button("close", &self.s("close"), "pos")
                        .button("clear", &self.s("clear"), "neu"),
                );
            }
            "clear_temp" => {
                if let Ok(v) = self.queue_clear_temp_cmd() {
                    let freed = v.to_long().unwrap_or(0);
                    self.say(self.f("freed_space", &[(freed / 1_048_576).to_string()]));
                }
            }
            "history" => {
                let items = self.history();
                if items.is_empty() {
                    self.say(self.s("no_downloads_yet"));
                } else {
                    let labels: Vec<Json> = items
                        .iter()
                        .map(|h| {
                            let title = h.opt_string("t", "");
                            jx::s(if blank(&title) { h.opt_string("l", "") } else { title })
                        })
                        .collect();
                    self.show_dialog(
                        D::new("history", "list")
                            .s("title", self.s("download_history"))
                            .j("items", Json::Arr(labels))
                            .button("clear", &self.s("clear"), "neu")
                            .button("close", &self.s("close"), "neg"),
                    );
                }
            }
            "stats" => self.fx.push(fx("files", vec![("id", jx::s("stats"))])),
            "export_history" => {
                let items = self.history();
                if items.is_empty() {
                    self.say(self.s("no_history_to_export"));
                } else {
                    let times: Vec<Json> = items.iter().map(|h| jx::l(h.opt_long("m", 0))).collect();
                    self.fx.push(fx(
                        "save",
                        vec![
                            ("id", jx::s("history")),
                            ("name", jx::s("ytclip-history.csv")),
                            ("mime", jx::s("text/csv")),
                            ("times", Json::Arr(times)),
                        ],
                    ));
                }
            }
            "backup_save" => self.fx.push(fx(
                "save",
                vec![
                    ("id", jx::s("backup")),
                    ("name", jx::s("ytclip-settings.json")),
                    ("mime", jx::s("application/json")),
                ],
            )),
            "backup_load" => self.fx.push(fx(
                "pick",
                vec![
                    ("id", jx::s("restore")),
                    (
                        "mimes",
                        jx::strings(&[
                            "application/json".to_string(),
                            "text/plain".to_string(),
                            "application/octet-stream".to_string(),
                        ]),
                    ),
                ],
            )),
            "engine_self_test" => self.engine_dialog(),
            "changelog" => {
                let text = self
                    .fact("changelog")
                    .map(|c| c.items().iter().map(Json::to_java_string).collect::<Vec<String>>().join("\n"))
                    .unwrap_or_default();
                self.show_dialog(
                    D::new("changelog", "message")
                        .s("title", self.s("what_s_new"))
                        .s("message", text)
                        .button("close", &self.s("close"), "pos"),
                );
            }
            _ => return false,
        }
        true
    }

    /// A switch was switched. The one that skips certificate checks asks first.
    fn switch_event(&mut self, s: &Switch, on: bool) {
        if on && s.confirm.is_some() && !self.pref_bool(s.key, s.def) {
            let (title, message) = s.confirm.unwrap_or(("", ""));
            self.show_dialog(
                D::new("confirm", "message")
                    .s("title", self.s(title))
                    .s("message", self.s(message))
                    .button("yes", &self.s("turn_on_anyway"), "pos")
                    .button("no", &self.s("cancel"), "neg"),
            );
        } else {
            self.put_pref(s.key, jx::b(on));
        }
    }

    fn choice_dialog(&mut self, c: &Choice) {
        let items: Vec<Json> = c.labels.iter().map(|label| jx::s(self.s(label))).collect();
        self.show_dialog(
            D::new(c.key, "single")
                .s("title", self.s(c.title))
                .j("items", Json::Arr(items))
                .i("sel", self.pref_int(c.key, c.def))
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    /// One text value stored under `key`. Empty text clears the setting.
    fn text_dialog(&mut self, id: &str, title: &str, key: &str, hint: &str, multi: bool, note: &str) {
        self.show_dialog(
            D::new(id, "text")
                .s("title", self.s(title))
                .s("message", self.s(note))
                .s("hint", self.s(hint))
                .s("text", self.pref_str(key, ""))
                .b("multi", multi)
                .button("save", &self.s("save"), "pos")
                .button("clear", &self.s("clear"), "neu")
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    /// App language: follow the system or one of the ten most spoken languages. The activity is
    /// recreated with the new language.
    fn language_dialog(&mut self) {
        let cur = self.pref_str("lang", "");
        let labels: Vec<Json> = APP_LANGUAGES.iter().map(|tag| jx::s(self.language_name(tag))).collect();
        let sel = APP_LANGUAGES.iter().position(|tag| *tag == cur.as_str()).unwrap_or(0);
        self.show_dialog(
            D::new("lang", "single")
                .s("title", self.s("app_language"))
                .j("items", Json::Arr(labels))
                .i("sel", sel as i32)
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    /// Background, accent colour and animations. A colour rebuilds the screen at once.
    fn theme_dialog(&mut self) {
        let bg = self.pref_int("bg", DEFAULT_MODE);
        let accent = self.pref_int("accent", DEFAULT_ACCENT);
        let dot = |id: String, color: i64, grad: Option<[i64; 4]>, sel: bool| -> Json {
            let mut n = N::new("dot")
                .id(&id)
                .l("color", color)
                .b("sel", sel)
                .tap()
                .i("w", 40)
                .i("h", 40)
                .i("mt", 5)
                .i("mb", 5)
                .i("ms", 5)
                .i("me", 5);
            if let Some(g) = grad {
                n = n.j("grad", Json::Arr(g.iter().map(|c| jx::l(*c)).collect()));
            }
            n.done()
        };
        let mut bg_row: Vec<Json> = Vec::new();
        for (i, color) in BG_PREVIEW.iter().enumerate() {
            bg_row.push(dot(format!("theme_bg_{i}"), *color, None, bg == i as i32));
        }
        bg_row.push(dot(
            "theme_bg_4".to_string(),
            0xFF8E8E93,
            Some([0xFF0F0F10, 0xFF0F0F10, 0xFFF5F5F7, 0xFFF5F5F7]),
            bg == 4,
        ));
        let mut kids = vec![
            N::new("text").s("text", self.s("background_theme_label")).d("alpha", 0.7).pad(0, 14, 0, 6).done(),
            N::new("row").kids(bg_row).done(),
            N::new("text").s("text", self.s("accent_color")).d("alpha", 0.7).pad(0, 14, 0, 6).done(),
        ];
        for r in 0..2 {
            let mut row: Vec<Json> = Vec::new();
            for k in 0..5 {
                let i = r * 5 + k;
                row.push(dot(format!("theme_accent_{i}"), ACCENTS[i], None, accent == i as i32));
            }
            kids.push(N::new("row").kids(row).done());
        }
        kids.push(
            N::new("switch")
                .id("theme_anim")
                .s("text", self.s("animations"))
                .b("on", self.pref_bool("anim", true))
                .done(),
        );
        let view = N::new("col").pad(20, 8, 20, 8).kids(kids).done();
        self.show_dialog(
            D::new("theme", "view")
                .s("title", self.s("theme"))
                .j("view", view)
                .button("done", &self.s("done"), "pos"),
        );
    }

    fn theme_choose(&mut self, key: &str, index: usize) {
        self.put_pref(key, jx::i(index as i32));
        self.close_dialog("theme");
        self.fx.push(fx("recreate", vec![]));
    }

    /// Which SponsorBlock segment types are cut out of downloads.
    fn sb_dialog(&mut self) {
        let text = self.pref_str("sbcats", SB_DEFAULT);
        let current: Vec<&str> = text.split(',').collect();
        let checked: Vec<bool> = SB_KEYS.iter().map(|(k, _)| current.contains(k)).collect();
        let items: Vec<Json> = SB_KEYS.iter().map(|(_, label)| jx::s(self.s(label))).collect();
        self.ui.sb_checked = checked.clone();
        self.show_dialog(
            D::new("sbcats", "multi")
                .s("title", self.s("sponsorblock_remove_these_parts"))
                .j("items", Json::Arr(items))
                .j("checked", Json::Arr(checked.into_iter().map(jx::b).collect()))
                .button("save", &self.s("save"), "pos")
                .button("cancel", &self.s("cancel"), "neg"),
        );
    }

    /// The same with the first differing answers, and a button that runs the self-test again.
    fn engine_dialog(&mut self) {
        let mut text = self.s("engine_self_test_about");
        text.push_str("\n\n");
        text.push_str(&self.engine_label());
        if let Some(r) = self.fact("engine") {
            for detail in r.opt_arr("details").map(|d| d.items()).unwrap_or(&[]) {
                text.push_str("\n\n");
                text.push_str(&detail.to_java_string());
            }
        }
        text.push_str("\n\n");
        let fallbacks = self.fact("fallbacks").and_then(Json::to_integer).unwrap_or(0);
        text.push_str(&self.f("engine_fallbacks", &[fallbacks.to_string()]));
        if let Some(c) = self.fact("core") {
            let cases = c.opt_int("cases", 0);
            let mismatches = c.opt_int("mismatches", 0);
            text.push_str("\n\n");
            text.push_str(&self.s("core_self_test"));
            text.push_str(": ");
            text.push_str(&if mismatches == 0 {
                self.f("core_self_test_ok", &[cases.to_string()])
            } else {
                self.f("core_self_test_bad", &[mismatches.to_string(), cases.to_string()])
            });
            for detail in c.opt_arr("details").map(|d| d.items()).unwrap_or(&[]) {
                text.push_str("\n\n");
                text.push_str(&detail.to_java_string());
            }
        }
        self.show_dialog(
            D::new("engine", "message")
                .s("title", self.s("rust_engine"))
                .s("message", text)
                .button("run_again", &self.s("run_again"), "pos")
                .button("close", &self.s("close"), "neg"),
        );
    }

    /// The statistics: one line per row the core counts.
    fn stats_dialog(&mut self, rows: &Json) {
        let mut kids: Vec<Json> = Vec::new();
        for r in rows.items() {
            let key = r.idx_opt_string(0, "");
            let value = r.idx_opt_string(1, "");
            let locale = r.at(2).and_then(Json::to_boolean).unwrap_or(false);
            kids.push(
                N::new("row")
                    .pad(0, 10, 0, 10)
                    .kid(
                        N::new("text")
                            .s("text", self.s(&key))
                            .d("size", 15.0)
                            .d("alpha", 0.75)
                            .i("w", 0)
                            .d("weight", 1.0)
                            .done(),
                    )
                    .kid(
                        N::new("text")
                            .s("text", if locale { self.locale(&value) } else { value })
                            .d("size", 15.0)
                            .s("gravity", "end")
                            .done(),
                    )
                    .done(),
            );
        }
        let view = N::new("col").pad(24, 8, 24, 8).kids(kids).done();
        self.show_dialog(
            D::new("stats", "view")
                .s("title", self.s("statistics"))
                .j("view", view)
                .button("close", &self.s("close"), "pos"),
        );
    }

    // ---- dialogs ----

    /// A button of a dialog, an item of its list, one of its boxes, or the time that was picked.
    pub(crate) fn settings_dialog(&mut self, id: &str, a: &Json) -> bool {
        let which = a.opt_string("which", "");
        if let Some(c) = CHOICES.iter().find(|c| c.key == id) {
            if which == "item" {
                self.put_pref(c.key, jx::i(a.opt_int("i", 0)));
            }
            return true;
        }
        match id {
            "lang" => {
                if which == "item" {
                    let cur = self.pref_str("lang", "");
                    if let Some(tag) = APP_LANGUAGES.get(a.opt_int("i", -1) as usize) {
                        if *tag != cur.as_str() {
                            self.put_pref("lang", jx::s(*tag));
                            self.fx.push(fx("locale", vec![("tag", jx::s(*tag))]));
                        }
                    }
                }
            }
            "confirm" => {
                if which == "yes" {
                    self.put_pref("nocert", jx::b(true));
                }
            }
            "sbcats" => match which.as_str() {
                "check" => {
                    let i = a.opt_int("i", -1) as usize;
                    if let Some(slot) = self.ui.sb_checked.get_mut(i) {
                        *slot = a.opt_bool("v", false);
                    }
                }
                "save" => {
                    let chosen: Vec<&str> = SB_KEYS
                        .iter()
                        .zip(self.ui.sb_checked.iter())
                        .filter(|(_, on)| **on)
                        .map(|((k, _), _)| *k)
                        .collect();
                    self.put_pref("sbcats", jx::s(chosen.join(",")));
                }
                _ => {}
            },
            "folder" => {
                if which == "save" {
                    self.put_pref("folder", jx::s(a.opt_string("text", "")));
                }
            }
            "extra" => match which.as_str() {
                "save" => {
                    let text = port::trim_kt(&a.opt_string("text", "")).to_string();
                    match self.extra_problem_cmd(&jx::obj(vec![("text", jx::s(text.clone()))])) {
                        Ok(Json::Null) => {
                            self.put_pref("extra", jx::s(text));
                            self.close_dialog("extra");
                        }
                        Ok(p) => {
                            let message = match p.opt_string("kind", "").as_str() {
                                "blocked" => {
                                    let flags: Vec<String> = p
                                        .opt_arr("flags")
                                        .map(|f| f.items().iter().map(Json::to_java_string).collect())
                                        .unwrap_or_default();
                                    self.f("extra_args_blocked", &[flags.join(", ")])
                                }
                                "needs-flag" => self.f("extra_args_needs_flag", &[p.opt_string("token", "")]),
                                _ => self.f(
                                    "extra_args_too_many",
                                    &[p.opt_string("token", ""), p.opt_string("flag", "")],
                                ),
                            };
                            self.say(message);
                        }
                        Err(_) => {}
                    }
                }
                "clear" => {
                    self.remove_pref("extra");
                    self.close_dialog("extra");
                }
                "cancel" => self.close_dialog("extra"),
                _ => {}
            },
            "proxy" => match which.as_str() {
                "save" => self.put_pref("proxy", jx::s(port::trim_kt(&a.opt_string("text", "")).to_string())),
                "off" => self.remove_pref("proxy"),
                _ => {}
            },
            "ua" | "hdr" | "dsid" | "yea" => match which.as_str() {
                "save" => self.put_pref(id, jx::s(port::trim_kt(&a.opt_string("text", "")).to_string())),
                "clear" => self.remove_pref(id),
                _ => {}
            },
            "sched_from" | "sched_to" => {
                if which == "ok" {
                    self.put_pref(id, jx::i(a.opt_int("h", 0) * 60 + a.opt_int("m", 0)));
                }
            }
            "log" => {
                if which == "clear" {
                    let _ = self.log_clear_cmd();
                }
            }
            "history" => match which.as_str() {
                "item" => {
                    let items = self.history();
                    if let Some(h) = items.get(a.opt_int("i", -1) as usize) {
                        self.fx.push(fx("open", vec![("link", jx::s(h.opt_string("l", "")))]));
                    }
                }
                "clear" => {
                    let _ = self.history_clear_cmd();
                }
                _ => {}
            },
            "engine" => {
                if which == "run_again" {
                    self.fx.push(fx("selfTest", vec![]));
                }
            }
            _ => return false,
        }
        true
    }

    // ---- what effects found out ----

    /// "couldn't save" or "couldn't restore" with the most useful line of what went wrong.
    fn failed(&mut self, key: &str, message: &str) {
        let reason = jx::msg_of(message, &self.s("err_unknown"));
        self.say(self.f(key, &[reason]));
    }

    /// The answer to an effect of the Settings tab: the engine was updated, the self-test ran
    /// again, a file was picked or a place to save to was chosen, a file was written.
    pub(crate) fn settings_result(&mut self, id: &str, a: &Json) -> bool {
        match id {
            "engineUpdate" => {
                let v = a.opt_string("v", "");
                if v.is_empty() {
                    self.say(self.s("update_failed"));
                } else {
                    self.say(self.f("engine_updated", &[v]));
                }
            }
            "selfTest" => self.engine_dialog(),
            "stats" => {
                let items: Vec<Json> = a.opt_arr("items").map(|x| x.items().to_vec()).unwrap_or_default();
                let count = items.len() as i32;
                let size: i64 = items.iter().map(|x| x.opt_long("size", 0)).sum();
                let args = jx::obj(vec![("libCount", jx::i(count)), ("libSize", jx::l(size))]);
                if let Ok(rows) = self.stats_cmd(&args) {
                    self.stats_dialog(&rows);
                }
            }
            "links" => {
                if a.opt_long("size", -1) > 5 * 1024 * 1024 {
                    self.say(self.s("file_too_large"));
                } else {
                    let urls: Vec<String> =
                        port::all_urls(a.opt_string("text", "")).unwrap_or_default().into_iter().take(200).collect();
                    if urls.is_empty() {
                        self.say(self.s("no_links_in_file"));
                    } else {
                        self.fx.push(fx("batch", vec![("links", jx::strings(&urls))]));
                    }
                }
            }
            "history" => {
                if !a.is_null("uri") {
                    // the place was chosen: the list is written there
                    let offs = a.opt_arr("offs").cloned().unwrap_or(Json::Arr(Vec::new()));
                    match self.history_csv_cmd(&jx::obj(vec![("offs", offs)])) {
                        Ok(text) => {
                            let n = self.history().len() as i32;
                            self.fx.push(fx(
                                "write",
                                vec![
                                    ("id", jx::s("history")),
                                    ("uri", jx::s(a.opt_string("uri", ""))),
                                    ("text", text),
                                    ("mime", jx::s("text/csv")),
                                    ("n", jx::i(n)),
                                ],
                            ));
                        }
                        Err(message) => self.failed("couldn_t_save", &message),
                    }
                } else if a.opt_bool("ok", false) {
                    self.say(self.f("history_exported", &[a.opt_int("n", 0).to_string()]));
                } else {
                    let message = a.opt_string("error", "");
                    self.failed("couldn_t_save", &message);
                }
            }
            "backup" => {
                if !a.is_null("uri") {
                    // the place was chosen: the settings are written there
                    match self.backup_write_cmd() {
                        Ok(r) => {
                            let text = r.opt_string("text", "");
                            let n = r.opt_int("n", 0);
                            self.fx.push(fx(
                                "write",
                                vec![
                                    ("id", jx::s("backup")),
                                    ("uri", jx::s(a.opt_string("uri", ""))),
                                    ("text", jx::s(text)),
                                    ("mime", jx::s("application/json")),
                                    ("n", jx::i(n)),
                                ],
                            ));
                        }
                        Err(message) => self.failed("couldn_t_save", &message),
                    }
                } else if a.opt_bool("ok", false) {
                    self.say(self.f("saved_settings", &[a.opt_int("n", 0).to_string()]));
                } else {
                    let message = a.opt_string("error", "");
                    self.failed("couldn_t_save", &message);
                }
            }
            "restore" => {
                if !a.opt_bool("ok", false) {
                    let message = a.opt_string("error", "");
                    self.failed("couldn_t_restore", &message);
                } else {
                    let args = jx::obj(vec![("text", jx::s(a.opt_string("text", "")))]);
                    match self.backup_read_cmd(&args) {
                        Ok(n) => {
                            self.say(self.f("restored_settings", &[n.to_java_string()]));
                            self.fx.push(fx("recreate", vec![]));
                        }
                        Err(message) => self.failed("couldn_t_restore", &message),
                    }
                }
            }
            _ => return false,
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::screen::tests::{all, find, named_core, texts, window};
    use crate::core::testing::TestCore;

    /// What the Kotlin side sends with every call.
    const FACTS: &str = "{\"ready\":true,\"exempt\":false,\"imported\":false,\"signedIn\":false,\"version\":\"2026.01.01\",\"fallbacks\":0,\"appVersion\":\"13.2\",\"changelog\":[\"one\",\"two\"],\"engine\":{\"native\":true,\"cases\":5,\"mismatches\":0,\"details\":[],\"fallbacks\":0},\"core\":{\"cases\":41,\"mismatches\":0,\"details\":[]}}";

    fn ui_facts(c: &mut TestCore, op: &str, extra: &str, facts: &str) -> Json {
        let args = if extra.is_empty() {
            format!("{{\"op\":\"{op}\",\"facts\":{facts}}}")
        } else {
            format!("{{\"op\":\"{op}\",{extra},\"facts\":{facts}}}")
        };
        c.ok("ui", &args)
    }

    fn ui(c: &mut TestCore, op: &str, extra: &str) -> Json {
        ui_facts(c, op, extra, FACTS)
    }

    /// The first effect of that kind.
    fn effect(fx: &[Json], name: &str) -> Json {
        fx.iter().find(|e| e.opt_string("do", "") == name).cloned().unwrap_or(Json::Null)
    }

    /// The text of the toast among the effects.
    fn toast(fx: &[Json]) -> String {
        effect(fx, "toast").opt_string("text", "")
    }

    fn root(answer: &Json) -> Json {
        answer.get("v").and_then(|v| v.get("root")).cloned().unwrap_or(Json::Null)
    }

    fn effects(answer: &Json) -> Vec<Json> {
        answer.opt_arr("fx").map(|f| f.items().to_vec()).unwrap_or_default()
    }

    fn pane(tree: &Json) -> Json {
        tree.opt_obj("replace").and_then(|r| r.opt_obj("settingsPane")).cloned().unwrap_or(Json::Null)
    }

    /// The line under the title of a row.
    fn sub(tree: &Json, row: &str) -> String {
        find(tree, row)
            .and_then(|r| r.opt_arr("kids"))
            .and_then(|k| k.at(0))
            .and_then(|col| col.opt_arr("kids"))
            .and_then(|k| k.at(1))
            .map(|t| t.opt_string("text", ""))
            .unwrap_or_default()
    }

    fn tap(c: &mut TestCore, id: &str) -> Json {
        ui(c, "event", &format!("\"id\":\"{id}\",\"ev\":\"tap\""))
    }

    fn dialog(c: &mut TestCore, id: &str, extra: &str) -> Json {
        ui(c, "dialog", &format!("\"id\":\"{id}\",{extra}"))
    }

    fn shown(tree: &Json) -> Vec<String> {
        all(tree)
            .iter()
            .filter(|n| n.opt_string("id", "").starts_with("row_") && n.opt_bool("show", true))
            .map(|n| n.opt_string("id", ""))
            .collect()
    }

    fn is_name(text: &str) -> bool {
        let mut chars = text.chars();
        matches!(chars.next(), Some('a'..='z')) && chars.all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_')
    }

    #[test]
    fn every_group_and_row_is_there() {
        let mut c = named_core();
        let tree = pane(&window(&mut c, "{}"));
        assert_eq!(tree.opt_string("id", ""), "settingsPane");
        assert_eq!(tree.opt_bool("show", false), false); // the Browse tab is open
        let nodes = all(&tree);
        let rows = nodes.iter().filter(|n| n.opt_string("id", "").starts_with("row_")).count();
        let switches = nodes.iter().filter(|n| n.opt_string("t", "") == "switch").count();
        let headers = nodes.iter().filter(|n| n.opt_bool("upper", false)).count();
        assert_eq!((rows, switches, headers), (58, 23, 14));
        assert!(nodes.iter().any(|n| n.opt_string("text", "") == "download_settings" && n.opt_bool("show", true)));
        // the rows are told apart by their id, so a change does not rebuild the list
        let ids: std::collections::HashSet<String> = nodes.iter().map(|n| n.opt_string("id", "")).filter(|id| !id.is_empty()).collect();
        assert_eq!(ids.len(), 58 + 23 + 3);
        // every row of a group is in the list of its group
        let listed: usize = GROUPS.iter().map(|(_, rows)| rows.len()).sum();
        assert_eq!(listed, 58);
        for (title, _) in GROUPS {
            assert!(nodes.iter().any(|n| n.opt_string("text", "") == *title), "{title}");
        }
        // a row with a switch switches it, any other row is tapped
        assert_eq!(find(&tree, "row_embed").map(|r| r.opt_string("toggle", "")), Some("embed".to_string()));
        assert_eq!(find(&tree, "row_quality").map(|r| r.opt_bool("tap", false)), Some(true));
        assert_eq!(find(&tree, "row_lang").map(|r| r.opt_bool("tap", false)), Some(true));
    }

    #[test]
    fn a_switch_follows_its_setting() {
        let mut c = named_core();
        let tree = pane(&window(&mut c, "{}"));
        assert_eq!(find(&tree, "embed").map(|n| n.opt_bool("on", false)), Some(true));
        assert_eq!(find(&tree, "split").map(|n| n.opt_bool("on", true)), Some(false));
        let answer = ui(&mut c, "event", "\"id\":\"embed\",\"ev\":\"change\",\"v\":false");
        let fx = effects(&answer);
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "embed");
        assert_eq!(fx[0].opt_string("t", ""), "b");
        assert_eq!(fx[0].opt_bool("v", true), false);
        assert_eq!(find(&pane(&root(&answer)), "embed").map(|n| n.opt_bool("on", true)), Some(false));
        // the row itself sends nothing: it switches the switch
        let answer = tap(&mut c, "row_embed");
        assert!(effects(&answer).is_empty());
        // an unknown element is not handled
        let answer = tap(&mut c, "row_nothing");
        assert_eq!(answer.get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean), Some(false));
    }

    #[test]
    fn skipping_certificate_checks_asks_first() {
        let mut c = named_core();
        let answer = ui(&mut c, "event", "\"id\":\"nocert\",\"ev\":\"change\",\"v\":true");
        let fx = effects(&answer);
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "dialog");
        assert_eq!(fx[0].opt_string("id", ""), "confirm");
        assert_eq!(fx[0].opt_string("title", ""), "nocert_confirm_title");
        assert_eq!(fx[0].opt_string("message", ""), "nocert_confirm_message");
        let tree = pane(&root(&answer));
        assert_eq!(find(&tree, "nocert").map(|n| n.opt_bool("on", true)), Some(false));
        assert_eq!(sub(&tree, "row_nocert"), "nocert_off");
        // "turn on anyway" switches it on
        let answer = dialog(&mut c, "confirm", "\"which\":\"yes\"");
        let fx = effects(&answer);
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "nocert");
        assert_eq!(fx[0].opt_bool("v", false), true);
        let tree = pane(&root(&answer));
        assert_eq!(find(&tree, "nocert").map(|n| n.opt_bool("on", false)), Some(true));
        assert_eq!(sub(&tree, "row_nocert"), "nocert_on");
        // switching it off needs no question
        let fx = effects(&ui(&mut c, "event", "\"id\":\"nocert\",\"ev\":\"change\",\"v\":false"));
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_bool("v", true), false);
        // and "cancel" leaves it off
        let answer = ui(&mut c, "event", "\"id\":\"nocert\",\"ev\":\"change\",\"v\":true");
        assert_eq!(effects(&answer)[0].opt_string("do", ""), "dialog");
        assert!(effects(&dialog(&mut c, "confirm", "\"which\":\"no\"")).is_empty());
        assert_eq!(c.0.pref_bool("nocert", false), false);
    }

    #[test]
    fn the_search_box_hides_rows() {
        let mut c = named_core();
        let answer = ui(&mut c, "event", "\"id\":\"settingsSearch\",\"ev\":\"change\",\"v\":\"  TRIM \"");
        let tree = pane(&root(&answer));
        assert_eq!(shown(&tree), vec!["row_precise".to_string()]);
        assert_eq!(find(&tree, "settingsSearch").map(|n| n.opt_string("val", "")), Some("  TRIM ".to_string()));
        let nodes = all(&tree);
        assert_eq!(nodes.iter().filter(|n| n.opt_bool("upper", false) && n.opt_bool("show", true)).count(), 1);
        assert!(!nodes.iter().any(|n| n.opt_string("text", "") == "download_settings" && n.opt_bool("show", true)));
        // a divider is only between two rows that are shown
        let dividers = nodes.iter().filter(|n| n.opt_string("t", "") == "divider").count();
        assert_eq!(dividers, 0);
        // nothing typed: everything is back
        let answer = ui(&mut c, "event", "\"id\":\"settingsSearch\",\"ev\":\"change\",\"v\":\"\"");
        let tree = pane(&root(&answer));
        assert_eq!(shown(&tree).len(), 58);
        assert_eq!(all(&tree).iter().filter(|n| n.opt_string("t", "") == "divider").count(), 58 - 14);
        // a text no row has shows nothing
        let answer = ui(&mut c, "event", "\"id\":\"settingsSearch\",\"ev\":\"change\",\"v\":\"zzz\"");
        let tree = pane(&root(&answer));
        assert!(shown(&tree).is_empty());
        assert_eq!(all(&tree).iter().filter(|n| n.opt_string("t", "") == "card" && n.opt_bool("show", true)).count(), 0);
    }

    #[test]
    fn a_choice_is_kept_as_an_index() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_quality");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("id", ""), "quality");
        assert_eq!(dlg.opt_string("kind", ""), "single");
        assert_eq!(dlg.opt_string("title", ""), "default_quality");
        assert_eq!(dlg.opt_arr("items").map(|i| i.len()), Some(9));
        assert_eq!(dlg.opt_int("sel", -1), 0);
        assert_eq!(dlg.opt_arr("buttons").and_then(|b| b.at(0)).map(|b| b.opt_string("id", "")), Some("cancel".to_string()));
        let answer = dialog(&mut c, "quality", "\"which\":\"item\",\"i\":3");
        let fx = effects(&answer);
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "quality");
        assert_eq!(fx[0].opt_string("t", ""), "i");
        assert_eq!(fx[0].opt_int("v", -1), 3);
        assert_eq!(sub(&pane(&root(&answer)), "row_quality"), "q_1080p");
        // a value out of the list is shown as the nearest one
        c.ok("pref", "{\"k\":\"quality\",\"t\":\"i\",\"v\":99}");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_quality"), "audio_mp3_128k");
        // the other choices keep their own default
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_parallel"), "2");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_threads"), "q_8_fastest");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_frag"), "4");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_pclient"), "auto");
    }

    #[test]
    fn texts_are_stored_trimmed_and_can_be_cleared() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_ua");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "text");
        assert_eq!(dlg.opt_string("title", ""), "user_agent");
        assert_eq!(dlg.opt_string("message", ""), "note_user_agent");
        assert_eq!(dlg.opt_string("hint", ""), "hint_user_agent");
        assert_eq!(dlg.opt_bool("multi", true), false);
        let roles: Vec<String> = dlg.opt_arr("buttons").map(|b| b.items().iter().map(|x| x.opt_string("role", "")).collect()).unwrap_or_default();
        assert_eq!(roles, vec!["pos", "neu", "neg"]);
        let fx = effects(&dialog(&mut c, "ua", "\"which\":\"save\",\"text\":\"  Mozilla  \""));
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("t", ""), "s");
        assert_eq!(fx[0].opt_string("v", ""), "Mozilla");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_ua"), "Mozilla");
        let fx = effects(&dialog(&mut c, "ua", "\"which\":\"clear\""));
        assert_eq!(fx[0].opt_string("do", ""), "prefRemove");
        assert_eq!(fx[0].opt_string("k", ""), "ua");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_ua"), "default_label");
        // cancelling changes nothing
        assert!(effects(&dialog(&mut c, "ua", "\"which\":\"cancel\"")).is_empty());

        // headers: several lines, and the line under the title counts them
        let answer = tap(&mut c, "row_hdr");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_bool("multi", false), true);
        assert_eq!(dlg.opt_string("hint", ""), "hint_headers");
        assert_eq!(sub(&pane(&root(&answer)), "row_hdr"), "none");
        dialog(&mut c, "hdr", "\"which\":\"save\",\"text\":\"A: 1\\nB: 2\\nnope\"");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_hdr"), "header_count");
    }

    #[test]
    fn extra_options_are_checked_before_they_are_stored() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_extra");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("id", ""), "extra");
        assert_eq!(dlg.opt_bool("hold", false), true);
        assert_eq!(dlg.opt_string("hint", ""), "--sleep-interval 2 --no-mtime");
        assert_eq!(dlg.opt_string("message", ""), "advanced_add_yt_dlp");
        // a reserved flag is refused: a toast, and the dialog stays open
        let fx = effects(&dialog(&mut c, "extra", "\"which\":\"save\",\"text\":\"--exec rm\""));
        assert!(fx.iter().any(|e| e.opt_string("do", "") == "toast"));
        assert!(!fx.iter().any(|e| e.opt_string("do", "") == "pref" || e.opt_string("do", "") == "dismiss"));
        // a value without a flag is refused too
        let fx = effects(&dialog(&mut c, "extra", "\"which\":\"save\",\"text\":\"oops\""));
        assert!(fx.iter().any(|e| e.opt_string("do", "") == "toast"));
        assert!(!fx.iter().any(|e| e.opt_string("do", "") == "pref"));
        // a usable text is stored and closes the dialog
        let fx = effects(&dialog(&mut c, "extra", "\"which\":\"save\",\"text\":\" --sleep-interval 2 \""));
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("v", ""), "--sleep-interval 2");
        assert_eq!(fx[1].opt_string("do", ""), "dismiss");
        assert_eq!(fx[1].opt_string("id", ""), "extra");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_extra"), "--sleep-interval 2");
        // clear and cancel close it as well
        let fx = effects(&dialog(&mut c, "extra", "\"which\":\"clear\""));
        assert_eq!(fx[0].opt_string("do", ""), "prefRemove");
        assert_eq!(fx[1].opt_string("do", ""), "dismiss");
        let fx = effects(&dialog(&mut c, "extra", "\"which\":\"cancel\""));
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "dismiss");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_extra"), "extra_args_none");
    }

    #[test]
    fn the_language_is_stored_and_applied() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_lang");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "single");
        assert_eq!(dlg.opt_arr("items").map(|i| i.len()), Some(11));
        assert_eq!(dlg.opt_int("sel", -1), 0);
        assert_eq!(dlg.opt_arr("items").and_then(|i| i.at(1)).map(|x| x.to_java_string()), Some("lang_english".to_string()));
        let fx = effects(&dialog(&mut c, "lang", "\"which\":\"item\",\"i\":1"));
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "lang");
        assert_eq!(fx[0].opt_string("v", ""), "en");
        assert_eq!(fx[1].opt_string("do", ""), "locale");
        assert_eq!(fx[1].opt_string("tag", ""), "en");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_lang"), "lang_english");
        // the language that is already set changes nothing
        assert!(effects(&dialog(&mut c, "lang", "\"which\":\"item\",\"i\":1")).is_empty());
        // back to the language of the phone
        let fx = effects(&dialog(&mut c, "lang", "\"which\":\"item\",\"i\":0"));
        assert_eq!(fx[0].opt_string("v", "x"), "");
        assert_eq!(fx[1].opt_string("tag", "x"), "");
    }

    #[test]
    fn the_theme_is_stored_and_the_screen_built_again() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_theme");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "view");
        assert_eq!(dlg.opt_string("title", ""), "theme");
        let view = dlg.opt_obj("view").cloned().unwrap_or(Json::Null);
        let nodes = all(&view);
        for i in 0..5 {
            let dot = find(&view, &format!("theme_bg_{i}")).cloned().unwrap_or(Json::Null);
            assert_eq!(dot.opt_string("t", ""), "dot");
            assert_eq!(dot.opt_bool("sel", false), i == 4);
        }
        assert_eq!(find(&view, "theme_bg_4").map(|d| d.opt_arr("grad").map(|g| g.len())), Some(Some(4)));
        assert_eq!(nodes.iter().filter(|n| n.opt_string("id", "").starts_with("theme_accent_")).count(), 10);
        assert_eq!(find(&view, "theme_accent_1").map(|d| d.opt_bool("sel", false)), Some(true));
        assert_eq!(find(&view, "theme_anim").map(|d| d.opt_bool("on", false)), Some(true));
        assert_eq!(find(&view, "theme_anim").map(|d| d.opt_string("text", "")), Some("animations".to_string()));
        // a colour is stored, the dialog closed and the screen built again
        let fx = effects(&tap(&mut c, "theme_accent_7"));
        assert_eq!(fx[0].opt_string("do", ""), "pref");
        assert_eq!(fx[0].opt_string("k", ""), "accent");
        assert_eq!(fx[0].opt_int("v", -1), 7);
        assert_eq!(fx[1].opt_string("do", ""), "dismiss");
        assert_eq!(fx[2].opt_string("do", ""), "recreate");
        let fx = effects(&tap(&mut c, "theme_bg_0"));
        assert_eq!(fx[0].opt_string("k", ""), "bg");
        assert_eq!(fx[0].opt_int("v", -1), 0);
        // the switch keeps the animations
        let fx = effects(&ui(&mut c, "event", "\"id\":\"theme_anim\",\"ev\":\"change\",\"v\":false"));
        assert_eq!(fx[0].opt_string("k", ""), "anim");
        assert_eq!(fx[0].opt_string("t", ""), "b");
        assert_eq!(fx[0].opt_bool("v", true), false);
    }

    #[test]
    fn sponsorblock_categories_are_ticked() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_sbcats");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "multi");
        assert_eq!(dlg.opt_arr("items").map(|i| i.len()), Some(8));
        let checked: Vec<bool> = dlg.opt_arr("checked").map(|x| x.items().iter().map(|v| v.to_boolean().unwrap_or(false)).collect()).unwrap_or_default();
        assert_eq!(checked, vec![true, true, true, true, true, false, false, false]);
        assert_eq!(sub(&pane(&root(&answer)), "row_sbcats"), "sb_n_categories");
        dialog(&mut c, "sbcats", "\"which\":\"check\",\"i\":5,\"v\":true");
        dialog(&mut c, "sbcats", "\"which\":\"check\",\"i\":0,\"v\":false");
        let fx = effects(&dialog(&mut c, "sbcats", "\"which\":\"save\""));
        assert_eq!(fx[0].opt_string("k", ""), "sbcats");
        assert_eq!(fx[0].opt_string("v", ""), "selfpromo,interaction,intro,outro,preview");
        // nothing ticked switches it off
        let answer = tap(&mut c, "row_sbcats");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        let checked: Vec<bool> = dlg.opt_arr("checked").map(|x| x.items().iter().map(|v| v.to_boolean().unwrap_or(false)).collect()).unwrap_or_default();
        assert_eq!(checked, vec![false, true, true, true, true, true, false, false]);
        for i in 1..6 {
            dialog(&mut c, "sbcats", &format!("\"which\":\"check\",\"i\":{i},\"v\":false"));
        }
        let fx = effects(&dialog(&mut c, "sbcats", "\"which\":\"save\""));
        assert_eq!(fx[0].opt_string("v", "x"), "");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_sbcats"), "sb_off");
        // cancelling keeps what was there
        let answer = tap(&mut c, "row_sbcats");
        assert_eq!(effects(&answer).len(), 1);
        dialog(&mut c, "sbcats", "\"which\":\"check\",\"i\":7,\"v\":true");
        assert!(effects(&dialog(&mut c, "sbcats", "\"which\":\"cancel\"")).is_empty());
        assert_eq!(c.0.pref_str("sbcats", ""), "");
    }

    #[test]
    fn the_folder_the_schedule_and_the_proxy() {
        let mut c = named_core();
        // the folder: what is typed is kept as it is, the name that is shown is cleaned
        let answer = tap(&mut c, "row_folder");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("text", ""), "YtClip");
        let fx = effects(&dialog(&mut c, "folder", "\"which\":\"save\",\"text\":\" My Films! \""));
        assert_eq!(fx[0].opt_string("k", ""), "folder");
        assert_eq!(fx[0].opt_string("v", ""), " My Films! ");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_folder"), "folder_location");
        // the schedule: minutes after midnight
        let answer = tap(&mut c, "row_sched_from");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "time");
        assert_eq!((dlg.opt_int("hour", -1), dlg.opt_int("minute", -1)), (0, 0));
        assert_eq!(sub(&pane(&root(&answer)), "row_sched_from"), "00:00");
        let answer = tap(&mut c, "row_sched_to");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!((dlg.opt_int("hour", -1), dlg.opt_int("minute", -1)), (6, 0));
        assert_eq!(sub(&pane(&root(&answer)), "row_sched_to"), "06:00");
        let fx = effects(&dialog(&mut c, "sched_to", "\"which\":\"ok\",\"h\":7,\"m\":5"));
        assert_eq!(fx[0].opt_string("k", ""), "sched_to");
        assert_eq!(fx[0].opt_int("v", -1), 425);
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_sched_to"), "07:05");
        // the proxy: trimmed when saved, removed by "off"
        let answer = tap(&mut c, "row_proxy");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("message", ""), "routes_downloads_through_a");
        assert_eq!(dlg.opt_string("hint", ""), "hint_proxy");
        assert_eq!(dlg.opt_arr("buttons").and_then(|b| b.at(1)).map(|b| b.opt_string("id", "")), Some("off".to_string()));
        let fx = effects(&dialog(&mut c, "proxy", "\"which\":\"save\",\"text\":\" socks5://host:1 \""));
        assert_eq!(fx[0].opt_string("v", ""), "socks5://host:1");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_proxy"), "socks5://host:1");
        let fx = effects(&dialog(&mut c, "proxy", "\"which\":\"off\""));
        assert_eq!(fx[0].opt_string("do", ""), "prefRemove");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_proxy"), "proxy_off");
    }

    #[test]
    fn incognito_and_the_background() {
        let mut c = named_core();
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_incognito"), "incognito_off");
        let answer = tap(&mut c, "row_incognito");
        let fx = effects(&answer);
        assert_eq!(fx.len(), 1);
        assert_eq!(fx[0].opt_string("do", ""), "incognito");
        assert_eq!(fx[0].opt_bool("on", false), true);
        assert_eq!(sub(&pane(&root(&answer)), "row_incognito"), "incognito_on");
        let answer = tap(&mut c, "row_incognito");
        assert_eq!(effects(&answer)[0].opt_bool("on", true), false);
        // the background: ask when the app may not run in the background, open the list when it may
        let fx = effects(&tap(&mut c, "row_background"));
        assert_eq!(fx[0].opt_string("do", ""), "background");
        assert_eq!(fx[0].opt_bool("ask", false), true);
        let mut c = named_core();
        c.ok("ui", "{\"op\":\"render\",\"facts\":{\"exempt\":true}}");
        assert_eq!(sub(&pane(&window(&mut c, "{\"facts\":{\"exempt\":true}}")), "row_background"), "background_allowed");
        let fx = effects(&ui_facts(&mut c, "event", "\"id\":\"row_background\",\"ev\":\"tap\"", "{\"exempt\":true}"));
        assert_eq!(fx[0].opt_bool("ask", true), false);
    }

    #[test]
    fn history_and_its_export() {
        let mut c = named_core();
        // nothing to show or to export yet
        let fx = effects(&tap(&mut c, "row_export_history"));
        assert_eq!(toast(&fx), "no_history_to_export");
        let fx = effects(&tap(&mut c, "row_history"));
        assert_eq!(toast(&fx), "no_downloads_yet");
        // two finished downloads, the newest first
        c.ok("history.add", "{\"t\":\"First\",\"l\":\"https://youtu.be/aaaaaaaaaaa\",\"f\":\"a.mp4\",\"a\":false,\"m\":1000}");
        c.ok("history.add", "{\"t\":\"\",\"l\":\"https://youtu.be/bbbbbbbbbbb\",\"f\":\"b.m4a\",\"a\":true,\"m\":2000}");
        let tree = pane(&window(&mut c, "{}"));
        assert_eq!(sub(&tree, "row_history"), "history_items");
        let answer = tap(&mut c, "row_history");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "list");
        let items: Vec<String> = dlg.opt_arr("items").map(|i| i.items().iter().map(Json::to_java_string).collect()).unwrap_or_default();
        assert_eq!(items, vec!["https://youtu.be/bbbbbbbbbbb".to_string(), "First".to_string()]);
        // a tap opens the link
        let fx = effects(&dialog(&mut c, "history", "\"which\":\"item\",\"i\":1"));
        assert_eq!(fx[0].opt_string("do", ""), "open");
        assert_eq!(fx[0].opt_string("link", ""), "https://youtu.be/aaaaaaaaaaa");
        // export: the place is chosen, then the list is written there
        let fx = effects(&tap(&mut c, "row_export_history"));
        assert_eq!(fx[0].opt_string("do", ""), "save");
        assert_eq!(fx[0].opt_string("id", ""), "history");
        assert_eq!(fx[0].opt_string("name", ""), "ytclip-history.csv");
        assert_eq!(fx[0].opt_string("mime", ""), "text/csv");
        assert_eq!(fx[0].opt_arr("times").map(|t| t.items().iter().map(|v| v.to_long().unwrap_or(0)).collect::<Vec<i64>>()), Some(vec![2000, 1000]));
        let fx = effects(&ui(&mut c, "result", "\"id\":\"history\",\"ok\":true,\"uri\":\"content://x\",\"offs\":[60,60]"));
        assert_eq!(fx[0].opt_string("do", ""), "write");
        assert_eq!(fx[0].opt_string("uri", ""), "content://x");
        assert_eq!(fx[0].opt_string("mime", ""), "text/csv");
        assert_eq!(fx[0].opt_int("n", 0), 2);
        assert!(fx[0].opt_string("text", "").starts_with("date,title,link,file,type\n"));
        assert!(fx[0].opt_string("text", "").contains("https://youtu.be/aaaaaaaaaaa"));
        let fx = effects(&ui(&mut c, "result", "\"id\":\"history\",\"ok\":true,\"n\":2"));
        assert_eq!(toast(&fx), "history_exported");
        // the file could not be written
        let fx = effects(&ui(&mut c, "result", "\"id\":\"history\",\"ok\":false,\"error\":\"no space\""));
        assert_eq!(toast(&fx), "couldn_t_save");
        // clear empties the list
        let fx = effects(&dialog(&mut c, "history", "\"which\":\"clear\""));
        assert_eq!(fx[0].opt_string("do", ""), "prefRemove");
        assert_eq!(fx[0].opt_string("k", ""), "history");
        assert_eq!(sub(&pane(&window(&mut c, "{}")), "row_history"), "history_items");
        assert_eq!(toast(&effects(&tap(&mut c, "row_history"))), "no_downloads_yet");
    }

    #[test]
    fn the_backup_is_written_and_restored() {
        let mut c = named_core();
        c.ok("pref", "{\"k\":\"folder\",\"t\":\"s\",\"v\":\"Films\"}");
        c.ok("pref", "{\"k\":\"turbo\",\"t\":\"b\",\"v\":false}");
        let fx = effects(&tap(&mut c, "row_backup_save"));
        assert_eq!(fx[0].opt_string("do", ""), "save");
        assert_eq!(fx[0].opt_string("id", ""), "backup");
        assert_eq!(fx[0].opt_string("name", ""), "ytclip-settings.json");
        assert_eq!(fx[0].opt_string("mime", ""), "application/json");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"backup\",\"ok\":true,\"uri\":\"content://y\""));
        assert_eq!(fx[0].opt_string("do", ""), "write");
        assert_eq!(fx[0].opt_string("uri", ""), "content://y");
        assert_eq!(fx[0].opt_int("n", 0), 2);
        let text = fx[0].opt_string("text", "");
        assert!(text.contains("\"app\": \"YtClip\""));
        let fx = effects(&ui(&mut c, "result", "\"id\":\"backup\",\"ok\":true,\"n\":2"));
        assert_eq!(toast(&fx), "saved_settings");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"backup\",\"ok\":false,\"error\":\"disk full\""));
        assert_eq!(toast(&fx), "couldn_t_save");
        // restore: the file is picked, its settings are read
        let fx = effects(&tap(&mut c, "row_backup_load"));
        assert_eq!(fx[0].opt_string("do", ""), "pick");
        assert_eq!(fx[0].opt_string("id", ""), "restore");
        assert_eq!(fx[0].opt_arr("mimes").map(|m| m.len()), Some(3));
        c.ok("pref", "{\"k\":\"folder\",\"t\":\"s\",\"v\":\"Other\"}");
        let args = jx::obj(vec![("id", jx::s("restore")), ("ok", jx::b(true)), ("text", jx::s(text))]).to_compact().unwrap_or_default();
        let answer = ui(&mut c, "result", &args[1..]);
        let fx = effects(&answer);
        assert_eq!(toast(&fx), "restored_settings");
        assert_eq!(effect(&fx, "recreate").opt_string("do", "x"), "recreate");
        assert_eq!(c.0.pref_str("folder", ""), "Films");
        assert_eq!(c.0.pref_bool("turbo", true), false);
        // a file that is not a backup changes nothing
        let answer = ui(&mut c, "result", "\"id\":\"restore\",\"ok\":true,\"text\":\"{}\"");
        let fx = effects(&answer);
        assert_eq!(fx.len(), 2);
        assert_eq!(toast(&fx), "couldn_t_restore");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"restore\",\"ok\":false,\"error\":\"could not open\""));
        assert_eq!(toast(&fx), "couldn_t_restore");
    }

    #[test]
    fn links_are_imported_and_files_counted() {
        let mut c = named_core();
        let fx = effects(&tap(&mut c, "row_import_links"));
        assert_eq!(fx[0].opt_string("do", ""), "pick");
        assert_eq!(fx[0].opt_string("id", ""), "links");
        assert_eq!(fx[0].opt_arr("mimes").and_then(|m| m.at(0)).map(|m| m.to_java_string()), Some("*/*".to_string()));
        let fx = effects(&ui(
            &mut c,
            "result",
            "\"id\":\"links\",\"ok\":true,\"size\":100,\"text\":\"see https://youtu.be/aaaaaaaaaaa and https://youtu.be/aaaaaaaaaaa\"",
        ));
        assert_eq!(fx[0].opt_string("do", ""), "batch");
        assert_eq!(fx[0].opt_arr("links").map(|l| l.len()), Some(1));
        let fx = effects(&ui(&mut c, "result", "\"id\":\"links\",\"ok\":true,\"size\":100,\"text\":\"nothing here\""));
        assert_eq!(toast(&fx), "no_links_in_file");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"links\",\"ok\":true,\"size\":6000000,\"text\":\"\""));
        assert_eq!(toast(&fx), "file_too_large");
        // the statistics wait for the files of the library
        let fx = effects(&tap(&mut c, "row_stats"));
        assert_eq!(fx[0].opt_string("do", ""), "files");
        assert_eq!(fx[0].opt_string("id", ""), "stats");
        let answer = ui(&mut c, "result", "\"id\":\"stats\",\"ok\":true,\"items\":[{\"size\":10},{\"size\":20}]");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("kind", ""), "view");
        let view = dlg.opt_obj("view").cloned().unwrap_or(Json::Null);
        let nodes = all(&view);
        let rows: Vec<&Json> = nodes.iter().filter(|n| n.opt_string("t", "") == "row").collect();
        assert_eq!(rows.len(), 8);
        assert_eq!(rows[0].opt_arr("kids").and_then(|k| k.at(0)).map(|t| t.opt_string("text", "")), Some("stat_finished".to_string()));
        assert_eq!(rows[4].opt_arr("kids").and_then(|k| k.at(1)).map(|t| t.opt_string("text", "")), Some("2".to_string()));
    }

    #[test]
    fn the_log_and_the_temporary_files() {
        let mut c = named_core();
        let answer = tap(&mut c, "row_log_view");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("id", ""), "log");
        assert_eq!(dlg.opt_string("title", ""), "download_log");
        assert_eq!(dlg.opt_string("message", ""), "log_empty");
        assert_eq!(dlg.opt_arr("buttons").map(|b| b.len()), Some(2));
        let fx = effects(&dialog(&mut c, "log", "\"which\":\"clear\""));
        assert_eq!(fx[0].opt_string("do", ""), "deleteFile");
        // the temporary files: what was freed
        let fx = effects(&tap(&mut c, "row_clear_temp"));
        assert_eq!(toast(&fx), "freed_space");
    }

    #[test]
    fn the_engine_and_its_self_test() {
        let mut c = named_core();
        let tree = pane(&root(&ui(&mut c, "render", "")));
        assert_eq!(sub(&tree, "row_engine_self_test"), "engine_matches");
        assert_eq!(sub(&tree, "row_engine"), "engine_version");
        assert_eq!(sub(&tree, "row_changelog"), "app_version");
        assert_eq!(sub(&tree, "row_use_account"), "account_not_linked");
        let answer = tap(&mut c, "row_engine_self_test");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("id", ""), "engine");
        assert_eq!(dlg.opt_string("title", ""), "rust_engine");
        let message = dlg.opt_string("message", "");
        assert!(message.starts_with("engine_self_test_about\n\nengine_matches\n\nengine_fallbacks\n\ncore_self_test: core_self_test_ok"));
        assert_eq!(dlg.opt_arr("buttons").and_then(|b| b.at(0)).map(|b| b.opt_string("id", "")), Some("run_again".to_string()));
        // "run again" runs the self-test and shows the result
        let fx = effects(&dialog(&mut c, "engine", "\"which\":\"run_again\""));
        assert_eq!(fx[0].opt_string("do", ""), "selfTest");
        let answer = ui(&mut c, "result", "\"id\":\"selfTest\",\"ok\":true");
        assert_eq!(effects(&answer)[0].opt_string("id", ""), "engine");
        // the engine is updated from its row
        let fx = effects(&tap(&mut c, "row_engine"));
        assert_eq!(fx[0].opt_string("do", ""), "hint");
        assert_eq!(fx[0].opt_string("text", ""), "updating_the_engine");
        assert_eq!(fx[1].opt_string("do", ""), "engineUpdate");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"engineUpdate\",\"ok\":true,\"v\":\"2026.02.02\""));
        assert_eq!(toast(&fx), "engine_updated");
        let fx = effects(&ui(&mut c, "result", "\"id\":\"engineUpdate\",\"ok\":false,\"v\":\"\""));
        assert_eq!(toast(&fx), "update_failed");
        // what changed
        let answer = tap(&mut c, "row_changelog");
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        assert_eq!(dlg.opt_string("message", ""), "one\ntwo");

        // without a report the row says that the check is pending
        let mut c = named_core();
        let tree = pane(&window(&mut c, "{}"));
        assert_eq!(sub(&tree, "row_engine_self_test"), "engine_check_pending");
        assert_eq!(sub(&tree, "row_engine"), "engine_version");
        assert_eq!(sub(&tree, "row_changelog"), "app_version");
        // answers that differ, or a library that is not there
        let facts = "{\"engine\":{\"native\":true,\"cases\":5,\"mismatches\":2,\"details\":[\"fmt: Rust 1, Kotlin 2\"]},\"core\":{\"cases\":41,\"mismatches\":3,\"details\":[\"a case\"]},\"fallbacks\":7}";
        let answer = ui_facts(&mut c, "event", "\"id\":\"row_engine_self_test\",\"ev\":\"tap\"", facts);
        let dlg = effects(&answer).into_iter().find(|e| e.opt_string("do", "") == "dialog").unwrap_or(Json::Null);
        let message = dlg.opt_string("message", "");
        assert!(message.contains("engine_differs\n\nfmt: Rust 1, Kotlin 2\n\nengine_fallbacks\n\ncore_self_test: core_self_test_bad\n\na case"));
        let answer = ui_facts(&mut c, "render", "", facts);
        assert_eq!(sub(&pane(&root(&answer)), "row_engine_self_test"), "engine_differs");
        let answer = ui_facts(&mut c, "render", "", "{\"engine\":{\"native\":false,\"cases\":0,\"mismatches\":0}}");
        assert_eq!(sub(&pane(&root(&answer)), "row_engine_self_test"), "engine_kotlin_only");
        // the facts change what the rows show
        let answer = ui_facts(&mut c, "render", "", "{\"imported\":true,\"signedIn\":true,\"version\":\"\"}");
        let tree = pane(&root(&answer));
        assert_eq!(sub(&tree, "row_use_account"), "account_imported");
        let answer = ui_facts(&mut c, "render", "", "{\"imported\":false,\"signedIn\":true}");
        assert_eq!(sub(&pane(&root(&answer)), "row_use_account"), "account_signed_in");
    }

    #[test]
    fn every_text_is_a_resource() {
        let mut c = named_core();
        let names: Vec<String> = c.0.strings.iter().map(|(k, _)| k.clone()).collect();
        let tree = pane(&window(&mut c, "{}"));
        let mut seen = texts(&tree);
        let rows: Vec<String> = all(&tree)
            .iter()
            .map(|n| n.opt_string("id", ""))
            .filter(|id| id.starts_with("row_"))
            .collect();
        for row in rows {
            for e in effects(&tap(&mut c, &row)) {
                seen.extend(texts(&e));
            }
        }
        assert!(seen.len() > 200, "only {} texts", seen.len());
        for text in &seen {
            if is_name(text) {
                assert!(names.contains(text), "`{text}` is not in strings.tsv");
            }
        }
    }
}
