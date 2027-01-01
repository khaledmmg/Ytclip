//! The screens of the app, as the core describes them.
//!
//! A screen is a tree of elements ([`N`]): a kind, a few properties and children. The Kotlin side
//! draws the tree with Android views (`Renderer.kt`) and sends every tap back with the `ui`
//! command; the core answers with the tree as it is now and with the effects to carry out (a
//! dialog, a file to pick, a text to show). Nothing here knows about Android: what a screen shows
//! and what a tap does are plain data and rules, and can be tested on the development machine.
//!
//! The elements:
//!
//! | kind | what it is |
//! |---|---|
//! | `col`, `row`, `frame`, `scroll`, `hscroll` | containers |
//! | `card` | a Material card (`style`: filled, outlined, plain) |
//! | `text` | a text (`text`, or `parts` for coloured or localised pieces) |
//! | `input`, `switch`, `check`, `chip` | things to change |
//! | `bar`, `image`, `graph`, `list` | a bar that fills up, a picture, a graph of values, a list of rows |
//! | `dot`, `divider` | small things |
//! | `button`, `seek` | a button (a text, an icon or both) and a bar to slide |
//! | `player` | a picture that plays a file (`src`, `pos`, `rev`, `playing`, `speed`) |
//! | `nav` | the bar with the three tabs |
//! | `overlay` | what lies over the screens (the player) |
//! | `legacy` | (while the screens move) the old layout with some of its views replaced |
//!
//! Properties every element may have: `id` (its name in an event), `key` (what tells two rows of
//! a list apart), `show` (false hides it), `keep` (true leaves the view as it is), `tap` and
//! `long` (send an event), `val` (a value that goes with the event), `toggle` (a tap switches
//! the switch inside whose id is the value of `toggle`), `pad` (`[start, top, end, bottom]`), `mt`, `mb`,
//! `ms`, `me` (margins), `gravity` (of what is inside), `lg` (where it sits in its parent), `bg`
//! (a colour, or `selectable` for the ripple of a row), `fg`, `alpha` and `fx` (`fade` when it
//! appears). Sizes are in dp: `w` and `h` take `-1` for as large as the parent, `-2` for as small
//! as the content and `0` to share what is left with the other children (`weight`).
//!
//! The commands of a screen (`ui`):
//!
//! | op | what it carries |
//! |---|---|
//! | `render` | nothing: the window as it is |
//! | `event` | `id`, `ev` (`tap`, `long`, `change`, `submit`) and `v`, the value |
//! | `back` | nothing: the back button (closes the player, then leaves a tab) |
//! | (player) | `id` `player`: `open` (with `v`: `uri`, `title`, `mime`), `close`, `pause`, `resume`; `id` `video`: `tap`, `hover` (mouse movement reveals the controls), `state` (with `v`: `ready`, `playing`, `pos`, `dur`, `w`, `h`, `ended`, `error`); `id` `playerSeek`: `change` and `commit` (with `v`, a place in milliseconds) |
//! | `dialog` | `id`, `which` (a button, `item`, `check` or `ok`), `i`, `v`, `text`, `h`, `m` |
//! | `result` | `id`, `ok` and what an effect found out |
//!
//! Every command may carry `facts`: what the Kotlin side knows and the core cannot find out
//! itself (the engine version, whether the app may run in the background …).

mod downloads;
mod player;
mod settings;

use crate::core::jsonx::{self as jx, Json};
use crate::core::{fx, port, Core};

/// One element of a screen.
pub(crate) struct N {
    pairs: Vec<(String, Json)>,
    kids: Vec<Json>,
}

impl N {
    pub(crate) fn new(kind: &str) -> N {
        N {
            pairs: vec![("t".to_string(), jx::s(kind))],
            kids: Vec::new(),
        }
    }

    pub(crate) fn s(mut self, key: &str, value: impl Into<String>) -> N {
        self.pairs.push((key.to_string(), jx::s(value)));
        self
    }

    pub(crate) fn i(mut self, key: &str, value: i32) -> N {
        self.pairs.push((key.to_string(), jx::i(value)));
        self
    }

    pub(crate) fn l(mut self, key: &str, value: i64) -> N {
        self.pairs.push((key.to_string(), jx::l(value)));
        self
    }

    pub(crate) fn b(mut self, key: &str, value: bool) -> N {
        self.pairs.push((key.to_string(), jx::b(value)));
        self
    }

    pub(crate) fn d(mut self, key: &str, value: f64) -> N {
        self.pairs.push((key.to_string(), jx::d(value)));
        self
    }

    pub(crate) fn j(mut self, key: &str, value: Json) -> N {
        self.pairs.push((key.to_string(), value));
        self
    }

    /// The name of the element in an event.
    pub(crate) fn id(self, value: &str) -> N {
        self.s("id", value)
    }

    /// A tap sends an event.
    pub(crate) fn tap(self) -> N {
        self.b("tap", true)
    }

    /// A long press sends an event.
    pub(crate) fn long(self) -> N {
        self.b("long", true)
    }

    /// Hidden when `value` is false; a visible element does not say so.
    pub(crate) fn show(self, value: bool) -> N {
        if value {
            self
        } else {
            self.b("show", false)
        }
    }

    /// Padding in dp: left, top, right, bottom (left and right are the start and the end).
    pub(crate) fn pad(self, l: i32, t: i32, r: i32, b: i32) -> N {
        self.j("pad", jx::arr(vec![jx::i(l), jx::i(t), jx::i(r), jx::i(b)]))
    }

    pub(crate) fn kid(mut self, kid: Json) -> N {
        self.kids.push(kid);
        self
    }

    pub(crate) fn kid_opt(mut self, kid: Option<Json>) -> N {
        if let Some(kid) = kid {
            self.kids.push(kid);
        }
        self
    }

    pub(crate) fn kids(mut self, kids: Vec<Json>) -> N {
        self.kids.extend(kids);
        self
    }

    pub(crate) fn done(mut self) -> Json {
        if !self.kids.is_empty() {
            self.pairs.push(("kids".to_string(), Json::Arr(self.kids)));
        }
        Json::Obj(self.pairs)
    }
}

/// One tab of the bar at the bottom.
pub(crate) fn nav_item(id: &str, title: String, icon: &str) -> Json {
    N::new("item").id(id).s("title", title).s("icon", icon).done()
}

/// A dialog for the Kotlin side to show.
pub(crate) struct D {
    pairs: Vec<(String, Json)>,
    buttons: Vec<Json>,
}

impl D {
    /// `kind` is `message`, `text`, `single`, `list`, `multi`, `view` or `time`.
    pub(crate) fn new(id: &str, kind: &str) -> D {
        D {
            pairs: vec![("id".to_string(), jx::s(id)), ("kind".to_string(), jx::s(kind))],
            buttons: Vec::new(),
        }
    }

    pub(crate) fn s(mut self, key: &str, value: impl Into<String>) -> D {
        self.pairs.push((key.to_string(), jx::s(value)));
        self
    }

    pub(crate) fn i(mut self, key: &str, value: i32) -> D {
        self.pairs.push((key.to_string(), jx::i(value)));
        self
    }

    pub(crate) fn b(mut self, key: &str, value: bool) -> D {
        self.pairs.push((key.to_string(), jx::b(value)));
        self
    }

    pub(crate) fn j(mut self, key: &str, value: Json) -> D {
        self.pairs.push((key.to_string(), value));
        self
    }

    /// A button: its name in the answer, its text and its place (`pos`, `neg` or `neu`).
    pub(crate) fn button(mut self, id: &str, text: &str, role: &str) -> D {
        self.buttons.push(jx::obj(vec![
            ("id", jx::s(id)),
            ("text", jx::s(text)),
            ("role", jx::s(role)),
        ]));
        self
    }

    /// The buttons do not close the dialog; the core closes it with a `dismiss` effect.
    pub(crate) fn hold(self) -> D {
        self.b("hold", true)
    }

    /// The effect that shows the dialog.
    pub(crate) fn effect(mut self) -> Json {
        let mut pairs = vec![("do".to_string(), jx::s("dialog"))];
        pairs.append(&mut self.pairs);
        pairs.push(("buttons".to_string(), Json::Arr(self.buttons)));
        Json::Obj(pairs)
    }
}

/// `String.isBlank()`.
pub(crate) fn blank(text: &str) -> bool {
    text.chars().all(port::is_kt_ws)
}

/// What the screens remember between two calls.
pub(crate) struct Screen {
    /// The tab that is open: `browse`, `downloads` or `settings`.
    pub(crate) tab: String,
    /// What is typed in the search box of the settings.
    pub(crate) settings_query: String,
    /// The line under the search box of the Browse tab.
    pub(crate) hint: String,
    /// What the Downloads tab remembers: the files of the library, the ones that are picked …
    pub(crate) dl: downloads::Downloads,
    /// The boxes ticked in the SponsorBlock dialog while it is open.
    pub(crate) sb_checked: Vec<bool>,
    /// The file that is being played, when one is open.
    pub(crate) player: player::Player,
    /// What the Kotlin side knows and the core cannot find out itself; sent with every call.
    pub(crate) facts: Json,
}

impl Default for Screen {
    fn default() -> Screen {
        Screen {
            tab: "browse".to_string(),
            settings_query: String::new(),
            hint: String::new(),
            dl: downloads::Downloads::default(),
            sb_checked: Vec::new(),
            player: player::Player::default(),
            facts: Json::Obj(Vec::new()),
        }
    }
}

impl Core {
    /// `ui` with an `op`: `render` (the screens as they are), `event` (a tap, a change), `back`,
    /// `dialog` (a button of a dialog) or `result` (what an effect found out). The answer is the
    /// window to draw (`root`) and whether the operation was one of the screens (`handled`).
    pub(crate) fn ui_cmd(&mut self, a: &Json) -> Result<Json, String> {
        if let Some(facts) = a.opt_obj("facts") {
            self.ui.facts = facts.clone();
        }
        let mut handled = true;
        match a.opt_string("op", "render").as_str() {
            "render" => {
                // The screens are drawn again because something the core cannot see changed (a
                // download moved on): a speed meter of downloads that do not run any more starts over.
                if !self.tasks.iter().any(|t| t.st == crate::core::model::St::Running) {
                    self.meter_reset();
                }
            }
            "event" => handled = self.ui_event(a),
            "back" => handled = self.ui_back(),
            "dialog" => handled = self.ui_dialog(a),
            "result" => handled = self.ui_result(a),
            other => return Err(format!("ui: no operation `{other}`")),
        }
        Ok(jx::obj(vec![
            ("handled", jx::b(handled)),
            ("root", self.ui_root()),
        ]))
    }

    /// The window: while the screens move, the old layout with the Downloads tab, the Settings
    /// tab and the bar at the bottom replaced by what the core describes, and the player over it
    /// when a file is open.
    fn ui_root(&mut self) -> Json {
        let tab = self.ui.tab.clone();
        let panes = jx::obj(vec![("browsePane", jx::b(tab == "browse"))]);
        let nav = self.nav_node();
        let downloads = self.downloads_pane();
        let settings = self.settings_pane();
        let replace = jx::obj(vec![
            ("nav", nav),
            ("downloadsPane", downloads),
            ("settingsPane", settings),
        ]);
        let mut root = N::new("legacy").j("panes", panes).j("replace", replace);
        if let Some(overlay) = self.player_overlay() {
            root = root.j("overlay", overlay);
        }
        root.done()
    }

    fn nav_node(&self) -> Json {
        let items = vec![
            nav_item("nav_browse", self.s("nav_browse"), "ic_search"),
            nav_item("nav_downloads", self.s("nav_downloads"), "ic_download"),
            nav_item("nav_settings", self.s("nav_settings"), "ic_settings"),
        ];
        let mut nav = N::new("nav").id("nav").j("items", Json::Arr(items)).s("on", self.ui.tab.clone());
        // the number on the Downloads tab is the number of downloads in the queue
        let left = self.tasks.len() as i32;
        if left > 0 {
            nav = nav.j(
                "badge",
                jx::obj(vec![("id", jx::s("nav_downloads")), ("n", jx::i(left))]),
            );
        }
        nav.done()
    }

    fn ui_event(&mut self, a: &Json) -> bool {
        let id = a.opt_string("id", "");
        let ev = a.opt_string("ev", "tap");
        // While a file is played it lies over the screens and takes every event.
        if id == "player" || self.ui.player.open {
            return self.player_event(&id, &ev, a);
        }
        if id == "nav" {
            if ev == "change" {
                let tab = a.opt_string("v", "");
                let tab = tab.strip_prefix("nav_").unwrap_or(tab.as_str());
                if matches!(tab, "browse" | "downloads" | "settings") {
                    if tab == "downloads" && self.ui.tab != "downloads" {
                        // the tab opens: its speed meter starts over and the library is read
                        self.meter_reset();
                        self.ask_files();
                    }
                    self.ui.tab = tab.to_string();
                }
            }
            return true;
        }
        if self.ui.tab == "downloads" {
            return self.downloads_event(&id, &ev, a);
        }
        self.settings_event(&id, &ev, a)
    }

    /// Back: the player closes first, then the files picked in the library are let go, then a tab
    /// other than Browse goes back to the Browse tab. Nothing else answers it yet (the old screens
    /// do), so the Kotlin side goes on with what it did before.
    fn ui_back(&mut self) -> bool {
        if self.ui.player.open {
            self.player_close();
            return true;
        }
        if self.ui.tab == "downloads" && !self.ui.dl.selected.is_empty() {
            self.ui.dl.selected.clear();
            return true;
        }
        if self.ui.tab == "browse" {
            return false;
        }
        self.ui.tab = "browse".to_string();
        true
    }

    fn ui_dialog(&mut self, a: &Json) -> bool {
        let id = a.opt_string("id", "");
        self.downloads_dialog(&id, a) || self.settings_dialog(&id, a)
    }

    fn ui_result(&mut self, a: &Json) -> bool {
        let id = a.opt_string("id", "");
        self.downloads_result(&id, a) || self.settings_result(&id, a)
    }

    // ---- what the screens say and do ----

    /// The line under the search box, without a toast.
    pub(crate) fn hint(&mut self, text: String) {
        self.ui.hint = text.clone();
        self.fx.push(fx("hint", vec![("text", jx::s(text))]));
    }

    /// The line under the search box and a toast.
    pub(crate) fn say(&mut self, text: String) {
        self.hint(text.clone());
        self.fx.push(fx("toast", vec![("text", jx::s(text))]));
    }

    pub(crate) fn show_dialog(&mut self, d: D) {
        self.fx.push(d.effect());
    }

    pub(crate) fn close_dialog(&mut self, id: &str) {
        self.fx.push(fx("dismiss", vec![("id", jx::s(id))]));
    }

    /// A fact the Kotlin side sent (`facts` of a `ui` call).
    pub(crate) fn fact(&self, name: &str) -> Option<&Json> {
        self.ui.facts.get(name).filter(|v| !matches!(v, Json::Null))
    }

    pub(crate) fn fact_bool(&self, name: &str) -> bool {
        self.fact(name).and_then(Json::to_boolean).unwrap_or(false)
    }

    pub(crate) fn fact_text(&self, name: &str) -> String {
        self.fact(name).map(Json::to_java_string).unwrap_or_default()
    }

    /// A number written by the core in the digits and the decimal separator of the device's locale.
    pub(crate) fn locale(&self, text: &str) -> String {
        if self.zero == '0' && self.point == '.' {
            return text.to_string();
        }
        text.chars()
            .map(|c| match c {
                '0'..='9' => char::from_u32(self.zero as u32 + (c as u32 - '0' as u32)).unwrap_or(c),
                '.' => self.point,
                _ => c,
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    /// A core whose texts are the names of the resources, so a test can tell a text from a name.
    pub(crate) fn named_core() -> TestCore {
        let table = include_str!("../../../../../tools/strings/strings.tsv");
        let mut c = TestCore::new();
        c.0.strings = table
            .lines()
            .filter(|line| !line.is_empty() && !line.starts_with('#'))
            .map(|line| line.split('\t').next().unwrap_or("").to_string())
            .filter(|name| !name.is_empty())
            .map(|name| (name.clone(), name))
            .collect();
        c
    }

    /// The window of a `ui` call.
    pub(crate) fn window(c: &mut TestCore, args: &str) -> Json {
        c.value("ui", args).get("root").cloned().unwrap_or(Json::Null)
    }

    /// The element with that id, anywhere in the tree.
    pub(crate) fn find<'a>(node: &'a Json, id: &str) -> Option<&'a Json> {
        if node.opt_string("id", "") == id {
            return Some(node);
        }
        for kid in node.opt_arr("kids").map(|k| k.items()).unwrap_or(&[]) {
            if let Some(found) = find(kid, id) {
                return Some(found);
            }
        }
        None
    }

    /// Every element of the tree, parents before their children.
    pub(crate) fn all(node: &Json) -> Vec<Json> {
        let mut out = vec![node.clone()];
        for kid in node.opt_arr("kids").map(|k| k.items()).unwrap_or(&[]) {
            out.extend(all(kid));
        }
        out
    }

    /// The texts a screen shows the user: every text of the tree and of a dialog.
    pub(crate) fn texts(node: &Json) -> Vec<String> {
        let mut out = Vec::new();
        for n in all(node) {
            for key in ["text", "title", "hint", "message"] {
                if let Some(v) = n.get(key) {
                    out.push(v.to_java_string());
                }
            }
            for key in ["items"] {
                for item in n.opt_arr(key).map(|k| k.items()).unwrap_or(&[]) {
                    out.push(item.to_java_string());
                }
            }
            if let Some(parts) = n.opt_arr("parts") {
                for part in parts.items() {
                    out.push(part.opt_string("x", ""));
                }
            }
            for button in n.opt_arr("buttons").map(|k| k.items()).unwrap_or(&[]) {
                out.push(button.opt_string("text", ""));
            }
            if let Some(view) = n.opt_obj("view") {
                out.extend(texts(view));
            }
        }
        out
    }

    #[test]
    fn the_bar_follows_the_tab() {
        let mut c = named_core();
        let root = window(&mut c, "{}");
        assert_eq!(root.opt_string("t", ""), "legacy");
        assert_eq!(root.opt_obj("panes").map(|p| p.opt_bool("browsePane", false)), Some(true));
        // the Downloads tab is not open: what is there is left as it is
        let downloads = root.opt_obj("replace").and_then(|r| r.opt_obj("downloadsPane")).cloned().unwrap_or(Json::Null);
        assert_eq!(downloads.opt_bool("keep", false), true);
        assert_eq!(downloads.opt_bool("show", true), false);
        let nav = root.opt_obj("replace").and_then(|r| r.opt_obj("nav")).cloned().unwrap_or(Json::Null);
        assert_eq!(nav.opt_string("on", ""), "browse");
        assert_eq!(nav.opt_arr("items").map(|i| i.len()), Some(3));
        assert_eq!(nav.opt_arr("items").and_then(|i| i.at(2)).map(|i| i.opt_string("id", "")), Some("nav_settings".to_string()));

        let answer = c.ok("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_settings\"}");
        assert_eq!(answer.get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean), Some(true));
        let root = answer.get("v").and_then(|v| v.get("root")).cloned().unwrap_or(Json::Null);
        let settings = root.opt_obj("replace").and_then(|r| r.opt_obj("settingsPane")).cloned().unwrap_or(Json::Null);
        assert_eq!(settings.opt_bool("show", true), true); // a visible element does not carry "show"
        assert_eq!(root.opt_obj("panes").map(|p| p.opt_bool("browsePane", true)), Some(false));

        // the number on the Downloads tab is the number of downloads in the queue
        c.ok("queue.add", "{\"id\":7,\"link\":\"https://site/v\",\"title\":\"T\",\"dir\":\"/tmp/t7\"}");
        let fx = c.effects("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_downloads\"}");
        assert_eq!(fx.iter().any(|e| e.opt_string("do", "") == "files"), true); // the library is read
        let root = window(&mut c, "{}");
        let nav = root.opt_obj("replace").and_then(|r| r.opt_obj("nav")).cloned().unwrap_or(Json::Null);
        assert_eq!(nav.opt_string("on", ""), "downloads");
        assert_eq!(nav.opt_obj("badge").map(|b| b.opt_int("n", 0)), Some(1));
        let downloads = root.opt_obj("replace").and_then(|r| r.opt_obj("downloadsPane")).cloned().unwrap_or(Json::Null);
        assert_eq!(downloads.opt_bool("keep", false), false); // a tab that is drawn is not kept as it is
        assert_eq!(downloads.opt_bool("show", true), true); // a visible element does not carry "show"
        // an unknown tab changes nothing
        c.ok("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_other\"}");
        assert_eq!(c.0.ui.tab, "downloads");
    }

    #[test]
    fn back_leaves_the_tab_and_then_the_core() {
        let mut c = named_core();
        assert_eq!(c.ok("ui", "{\"op\":\"back\"}").get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean), Some(false));
        c.ok("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_settings\"}");
        let answer = c.ok("ui", "{\"op\":\"back\"}");
        assert_eq!(answer.get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean), Some(true));
        assert_eq!(c.0.ui.tab, "browse");
        assert!(c.run("ui", "{\"op\":\"nonsense\"}").is_err());
    }

    #[test]
    fn numbers_follow_the_locale() {
        let mut c = named_core();
        assert_eq!(c.0.locale("1.5 GB"), "1.5 GB");
        c.ok("init", "{\"zero\":\"٠\",\"point\":\"٫\"}");
        assert_eq!(c.0.locale("1.5 GB"), "١٫٥ GB");
        assert_eq!(c.0.locale("-12 B/s"), "-١٢ B/s");
        assert!(blank("  \u{a0}"));
        assert!(!blank(" x "));
    }

    const VALID_KINDS: &[&str] = &[
        "col", "row", "frame", "scroll", "hscroll", "card", "text", "input", "switch",
        "check", "chip", "bar", "image", "graph", "list", "dot", "divider", "button",
        "seek", "player", "nav", "overlay", "legacy",
    ];

    fn check_tree_contract(tree: &Json, screen_name: &str) {
        let nodes = all(tree);
        assert!(!nodes.is_empty(), "{screen_name}: emitted empty tree");
        for n in &nodes {
            let kind = n.opt_string("t", "");
            assert!(
                VALID_KINDS.contains(&kind.as_str()),
                "{screen_name}: unknown element kind '{kind}' in node {n:?}"
            );
            if kind == "list" {
                let mut seen_keys = std::collections::HashSet::new();
                for row in n.opt_arr("rows").map(|r| r.items()).unwrap_or(&[]) {
                    let k = row.opt_string("key", "");
                    let id = row.opt_string("id", "");
                    let effective = if !k.is_empty() { k } else { id };
                    assert!(
                        !effective.is_empty(),
                        "{screen_name}: list row missing both key and id"
                    );
                    assert!(
                        seen_keys.insert(effective.clone()),
                        "{screen_name}: duplicate list row key '{effective}'"
                    );
                }
            }
        }
    }

    #[test]
    fn all_screens_satisfy_tree_contract_and_are_deterministic() {
        let mut c = named_core();
        c.ok("queue.add", "{\"id\":1,\"link\":\"https://site/v1\",\"title\":\"One\",\"dir\":\"/tmp/t1\"}");
        c.ok("queue.add", "{\"id\":2,\"link\":\"https://site/v2\",\"title\":\"Two\",\"dir\":\"/tmp/t2\"}");

        let tabs = [("browse", "nav_browse"), ("downloads", "nav_downloads"), ("settings", "nav_settings")];
        for (name, nav_id) in tabs {
            c.ok("ui", &format!("{{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"{nav_id}\"}}"));
            let first = window(&mut c, "{}");
            let second = window(&mut c, "{}");
            assert_eq!(first, second, "{name}: tree rendering is not deterministic");
            if let Some(replace) = first.opt_obj("replace") {
                for pane in ["downloadsPane", "settingsPane", "nav"] {
                    if let Some(node) = replace.opt_obj(pane) {
                        check_tree_contract(node, &format!("{name}/{pane}"));
                    }
                }
            }
        }

        // Player overlay contract
        c.ok("ui", "{\"op\":\"event\",\"id\":\"player\",\"ev\":\"open\",\"v\":{\"uri\":\"content://media/1\",\"title\":\"Sample\",\"mime\":\"video/mp4\"}}");
        let with_player = window(&mut c, "{}");
        let overlay = with_player.opt_obj("overlay").expect("player overlay should be present");
        check_tree_contract(overlay, "player/overlay");
        assert_eq!(with_player, window(&mut c, "{}"), "player overlay must be deterministic");
    }
}
