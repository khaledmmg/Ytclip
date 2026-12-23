//! The player: a downloaded file played inside the app, over the other screens.
//!
//! The tree says what the player has to do: which file, whether it plays, where it is and how
//! fast. The player answers with `state` events: where it is now, how long the file is, that it
//! ended or that it could not be played. What the user asked for is kept here, so a pause, a jump
//! or the app going to the background is the same on every device.

use super::N;
use crate::core::jsonx::{self as jx, Json};
use crate::core::{fx, port, Core};

/// The speeds the button goes through, one after the other.
static SPEEDS: &[f64] = &[0.5, 0.75, 1.0, 1.25, 1.5, 2.0];

/// The speed a file starts with (1×).
const NORMAL: usize = 2;

/// How many times the player has said where it is while playing before the controls hide. The
/// Kotlin player reports its place every half second while it plays, so six reports are about
/// three seconds of playback without the user touching the screen.
const HIDE_TICKS: i32 = 6;

/// What the player remembers between two calls.
#[derive(Clone, Default)]
pub(crate) struct Player {
    /// A file is open.
    pub(crate) open: bool,
    pub(crate) uri: String,
    pub(crate) title: String,
    pub(crate) mime: String,
    /// What the user wants: playing or paused.
    pub(crate) playing: bool,
    /// Go on playing when the app comes back to the front.
    pub(crate) resume: bool,
    /// Where the picture is, in milliseconds.
    pub(crate) pos: i64,
    /// How long the file is, in milliseconds; 0 until the player knows.
    pub(crate) dur: i64,
    /// The file has a picture (it is not sound only).
    pub(crate) video: bool,
    /// The place in `SPEEDS`.
    pub(crate) speed: usize,
    pub(crate) fullscreen: bool,
    /// The controls are shown; a tap toggles them and mouse movement reveals them.
    pub(crate) controls: bool,
    /// How many playback reports came in while playing and the controls were shown; at [HIDE_TICKS]
    /// the controls go away on their own. Reset to zero on a tap or mouse movement, on pause and on open.
    pub(crate) controls_ticks: i32,
    /// Goes up with every place the player has to jump to.
    pub(crate) rev: i64,
}

impl Core {
    /// A place in milliseconds as `m:ss` (or `h:mm:ss`) in the digits of the device.
    fn clock(&self, ms: i64) -> String {
        self.locale(&port::fmt(ms / 1000).unwrap_or_default())
    }

    /// The player over the other screens, when a file is open.
    pub(crate) fn player_overlay(&self) -> Option<Json> {
        let p = &self.ui.player;
        if !p.open {
            return None;
        }
        let white = 0xFFFFFFFF;
        let icon = |drawable: &str, what: String, size: i32| {
            N::new("button")
                .s("icon", drawable)
                .s("desc", what)
                .i("w", size)
                .i("h", size)
                .s("bg", "borderless")
                .l("fg", white)
                .tap()
        };
        let controls = N::new("row")
            .id("playerControls")
            .s("lg", "bottom")
            .i("w", -1)
            .i("h", -2)
            .l("bg", 0xB3000000)
            .s("gravity", "center_vertical")
            .pad(6, 6, 6, 6)
            .show(p.controls)
            .kid(
                icon(if p.playing { "ic_pause" } else { "ic_play" }, self.s("cd_play"), 44)
                    .id("playerPlay")
                    .done(),
            )
            .kid(
                N::new("text")
                    .id("playerPos")
                    .s("text", self.clock(p.pos))
                    .l("fg", white)
                    .d("size", 13.0)
                    .i("ms", 6)
                    .done(),
            )
            .kid(
                N::new("seek")
                    .id("playerSeek")
                    .l("max", p.dur.max(1))
                    .l("val", p.pos)
                    .i("w", 0)
                    .d("weight", 1.0)
                    .i("ms", 6)
                    .i("me", 6)
                    .done(),
            )
            .kid(
                N::new("text")
                    .id("playerLen")
                    .s("text", self.clock(p.dur))
                    .l("fg", white)
                    .d("size", 13.0)
                    .done(),
            )
            .kid(
                N::new("button")
                    .id("playerSpeed")
                    .s("text", format!("{}×", SPEEDS[p.speed]))
                    .s("bg", "borderless")
                    .l("fg", white)
                    .d("size", 13.0)
                    .i("h", 44)
                    .i("ms", 4)
                    .pad(10, 0, 10, 0)
                    .tap()
                    .done(),
            )
            .kid(icon("ic_fullscreen", self.s("cd_fullscreen"), 44).id("playerFull").done())
            .kid(icon("ic_share", self.s("share"), 44).id("playerShare").done())
            .done();
        let screen = N::new("frame")
            .id("player")
            .i("w", -1)
            .i("h", -1)
            .l("bg", 0xFF000000)
            .kid(
                N::new("player")
                    .id("video")
                    .s("src", p.uri.clone())
                    .l("pos", p.pos)
                    .l("rev", p.rev)
                    .b("playing", p.playing)
                    .d("speed", SPEEDS[p.speed])
                    .s("desc", self.s("cd_video"))
                    .i("w", -1)
                    .i("h", -1)
                    .tap()
                    .done(),
            )
            .kid(
                N::new("text")
                    .id("playerAudio")
                    .s("text", self.s("audio_only"))
                    .l("fg", 0xB3FFFFFF)
                    .d("size", 18.0)
                    .s("lg", "center")
                    .i("h", -2)
                    .show(!p.video)
                    .done(),
            )
            .kid(
                N::new("text")
                    .s("text", p.title.clone())
                    .l("fg", white)
                    .d("size", 16.0)
                    .s("lg", "top")
                    .i("w", -1)
                    .i("h", -2)
                    .pad(60, 14, 16, 14)
                    .i("max", 1)
                    .b("ell", true)
                    .b("shadow", true)
                    .show(p.controls)
                    .done(),
            )
            .kid(
                N::new("button")
                    .id("playerClose")
                    .s("icon", "ic_close")
                    .s("desc", self.s("close"))
                    .i("w", 48)
                    .i("h", 48)
                    .s("lg", "top|start")
                    .s("bg", "borderless")
                    .l("fg", white)
                    .show(p.controls)
                    .tap()
                    .done(),
            )
            .kid(controls)
            .done();
        Some(N::new("overlay").b("fullscreen", p.fullscreen).kid(screen).done())
    }

    /// What the user does with the player, and what the player finds out. False when the element
    /// or the event is not one of the player's.
    pub(crate) fn player_event(&mut self, id: &str, ev: &str, a: &Json) -> bool {
        match (id, ev) {
            ("player", "open") => {
                let v = a.opt_obj("v").cloned().unwrap_or(Json::Null);
                self.ui.player = Player {
                    open: true,
                    uri: v.opt_string("uri", ""),
                    title: v.opt_string("title", ""),
                    mime: v.opt_string("mime", "video/*"),
                    playing: true,
                    resume: false,
                    pos: 0,
                    dur: 0,
                    video: true, // the note for a sound-only file waits until the player knows
                    speed: NORMAL,
                    fullscreen: false,
                    controls: true,
                    controls_ticks: 0,
                    rev: 0,
                };
            }
            ("player", "close") | ("playerClose", _) => self.player_close(),
            ("player", "pause") => {
                let p = &mut self.ui.player;
                if p.playing {
                    p.resume = true;
                    p.playing = false;
                }
                // the controls stay up while the file is paused
                p.controls = true;
                p.controls_ticks = 0;
            }
            ("player", "resume") => {
                let p = &mut self.ui.player;
                if p.resume {
                    p.resume = false;
                    p.playing = true;
                }
                // playing again: the three-second count starts fresh
                p.controls_ticks = 0;
            }
            ("video", "tap") => {
                let p = &mut self.ui.player;
                p.controls = !p.controls;
                // a tap that brings the controls back starts the three-second count again
                if p.controls {
                    p.controls_ticks = 0;
                }
            }
            ("video", "hover") => {
                // A mouse moving over the picture is not a tap: it reveals the controls, but never
                // hides them again. Moving the pointer also starts the idle count afresh.
                let p = &mut self.ui.player;
                if !p.open {
                    return false;
                }
                p.controls = true;
                p.controls_ticks = 0;
            }
            ("video", "state") => return self.player_state(a),
            ("playerPlay", _) => {
                let p = &mut self.ui.player;
                p.playing = !p.playing;
                p.resume = false;
                // a tap on play or pause keeps the controls where the user can reach them
                p.controls = true;
                p.controls_ticks = 0;
            }
            ("playerSeek", "change") => {
                let p = &mut self.ui.player;
                p.pos = a.opt_long("v", p.pos).clamp(0, p.dur.max(0));
            }
            ("playerSeek", "commit") => {
                let p = &mut self.ui.player;
                p.pos = a.opt_long("v", p.pos).clamp(0, p.dur.max(0));
                p.rev += 1;
            }
            ("playerSpeed", _) => {
                let p = &mut self.ui.player;
                p.speed = (p.speed + 1) % SPEEDS.len();
            }
            ("playerFull", _) => {
                let on = !self.ui.player.fullscreen;
                self.ui.player.fullscreen = on;
                self.fx.push(fx("fullscreen", vec![("on", jx::b(on))]));
            }
            ("playerShare", _) => {
                let (uri, mime) = (self.ui.player.uri.clone(), self.ui.player.mime.clone());
                self.fx.push(fx("share", vec![("uri", jx::s(uri)), ("mime", jx::s(mime))]));
            }
            _ => return false,
        }
        true
    }

    /// What the player found out: where it is, how long the file is, that it ended or failed.
    fn player_state(&mut self, a: &Json) -> bool {
        let v = a.opt_obj("v").cloned().unwrap_or(Json::Null);
        if !v.opt_string("error", "").is_empty() {
            let text = self.s("player_error");
            self.say(text);
            self.player_close();
            return true;
        }
        let p = &mut self.ui.player;
        // A player that is not ready (the file is still being opened) has nothing to say yet.
        if v.opt_bool("ready", false) {
            let playing_now = v.opt_bool("playing", p.playing);
            p.dur = v.opt_long("dur", p.dur).max(0);
            p.video = v.opt_int("h", 0) > 0;
            p.pos = v.opt_long("pos", p.pos).clamp(0, p.dur);
            if v.opt_bool("ended", false) {
                p.playing = false;
                p.resume = false;
            }
            // While the file plays and the user leaves the controls alone, they step back after
            // about three seconds; a pause (or the end of the file) brings them back at once.
            if playing_now {
                p.controls_ticks = p.controls_ticks.saturating_add(1);
                if p.controls_ticks >= HIDE_TICKS {
                    p.controls = false;
                }
            } else {
                p.controls = true;
                p.controls_ticks = 0;
            }
        }
        true
    }

    /// Closes the player; a fullscreen window gets its bars back.
    pub(crate) fn player_close(&mut self) {
        let fullscreen = {
            let p = &mut self.ui.player;
            if !p.open {
                return;
            }
            p.open = false;
            p.playing = false;
            p.resume = false;
            p.fullscreen
        };
        if fullscreen {
            self.fx.push(fx("fullscreen", vec![("on", jx::b(false))]));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::screen::tests::{find, named_core, texts};
    use crate::core::testing::TestCore;

    const OPEN: &str = "\"id\":\"player\",\"ev\":\"open\",\"v\":{\"uri\":\"content://media/external/video/media/7\",\"title\":\"A clip\",\"mime\":\"video/mp4\"}";

    /// A player that has opened its file: two seconds long so far, with a picture.
    const READY: &str = "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"ready\":true,\"playing\":true,\"pos\":5000,\"dur\":20000,\"w\":320,\"h\":240}";

    fn ui(c: &mut TestCore, extra: &str) -> Json {
        c.ok("ui", &format!("{{\"op\":\"event\",{extra}}}"))
    }

    /// The player of an answer, or null when no file is open.
    fn overlay(answer: &Json) -> Json {
        answer
            .get("v")
            .and_then(|v| v.get("root"))
            .and_then(|r| r.opt_obj("overlay"))
            .cloned()
            .unwrap_or(Json::Null)
    }

    /// Whether the answer has a player over the screens.
    fn opened(answer: &Json) -> bool {
        answer
            .get("v")
            .and_then(|v| v.get("root"))
            .and_then(|r| r.opt_obj("overlay"))
            .is_some()
    }

    fn effects(answer: &Json) -> Vec<Json> {
        answer.opt_arr("fx").map(|f| f.items().to_vec()).unwrap_or_default()
    }

    fn did(fx: &[Json], name: &str) -> bool {
        fx.iter().any(|e| e.opt_string("do", "") == name)
    }

    fn text(tree: &Json, id: &str, key: &str) -> String {
        find(tree, id).map(|n| n.opt_string(key, "")).unwrap_or_default()
    }

    fn number(tree: &Json, id: &str, key: &str) -> i64 {
        find(tree, id).map(|n| n.opt_long(key, -1)).unwrap_or(-1)
    }

    fn flag(tree: &Json, id: &str, key: &str) -> bool {
        find(tree, id).map(|n| n.opt_bool(key, false)).unwrap_or(false)
    }

    /// Whether the element is on the screen (it is hidden when it says `show: false`).
    fn visible(tree: &Json, id: &str) -> bool {
        find(tree, id).map(|n| n.opt_bool("show", true)).unwrap_or(false)
    }

    fn handled(answer: &Json) -> Option<bool> {
        answer.get("v").and_then(|v| v.get("handled")).and_then(Json::to_boolean)
    }

    #[test]
    fn a_file_opens_over_the_screens_and_closes_again() {
        let mut c = named_core();
        let closed = c.value("ui", "{}").get("root").cloned().unwrap_or(Json::Null);
        assert!(closed.opt_obj("overlay").is_none(), "nothing is open before a file is chosen");

        let answer = ui(&mut c, OPEN);
        let tree = overlay(&answer);
        assert_eq!(text(&tree, "video", "src"), "content://media/external/video/media/7");
        assert!(flag(&tree, "video", "playing"));
        assert_eq!(find(&tree, "video").map(|n| n.opt_double("speed", 0.0)), Some(1.0));
        assert_eq!(number(&tree, "playerSeek", "max"), 1, "the length is not known yet");
        assert_eq!(text(&tree, "playerPlay", "icon"), "ic_pause");
        assert_eq!(text(&tree, "playerSpeed", "text"), "1×");
        assert!(texts(&tree).contains(&"A clip".to_string()));
        assert!(visible(&tree, "playerControls"));
        assert!(!visible(&tree, "playerAudio"), "the note for a sound-only file waits");

        // the cross closes it
        let answer = ui(&mut c, "\"id\":\"playerClose\",\"ev\":\"tap\"");
        assert!(!opened(&answer));
        assert!(!c.0.ui.player.open);
        assert!(!did(&effects(&answer), "fullscreen"), "a window that is not fullscreen keeps its bars");
    }

    #[test]
    fn the_buttons_do_what_they_say() {
        let mut c = named_core();
        ui(&mut c, OPEN);

        // play and pause
        let tree = overlay(&ui(&mut c, "\"id\":\"playerPlay\",\"ev\":\"tap\""));
        assert!(!flag(&tree, "video", "playing"));
        assert_eq!(text(&tree, "playerPlay", "icon"), "ic_play");

        // a tap on the picture hides the controls, another one shows them
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"tap\""));
        assert!(!visible(&tree, "playerControls"));
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"tap\""));
        assert!(visible(&tree, "playerControls"));

        // the speed button goes through its speeds and comes back to the first one
        let mut seen = Vec::new();
        for _ in 0..SPEEDS.len() {
            let tree = overlay(&ui(&mut c, "\"id\":\"playerSpeed\",\"ev\":\"tap\""));
            seen.push(find(&tree, "video").and_then(|n| n.get("speed")).and_then(Json::to_double).unwrap_or(0.0));
        }
        assert_eq!(seen, vec![1.25, 1.5, 2.0, 0.5, 0.75, 1.0]);
        assert_eq!(text(&overlay(&ui(&mut c, "\"id\":\"playerSpeed\",\"ev\":\"tap\"")), "playerSpeed", "text"), "1.25×");

        // fullscreen and share are for the app to carry out
        let answer = ui(&mut c, "\"id\":\"playerFull\",\"ev\":\"tap\"");
        assert!(did(&effects(&answer), "fullscreen"));
        assert!(overlay(&answer).opt_bool("fullscreen", false), "a window that is built again comes back fullscreen");
        let answer = ui(&mut c, "\"id\":\"playerShare\",\"ev\":\"tap\"");
        assert!(effects(&answer)
            .iter()
            .any(|e| e.opt_string("do", "") == "share" && e.opt_string("uri", "") == "content://media/external/video/media/7"));
        // closing a fullscreen player puts the bars back
        let answer = ui(&mut c, "\"id\":\"playerClose\",\"ev\":\"tap\"");
        assert!(effects(&answer).iter().any(|e| e.opt_string("do", "") == "fullscreen" && !e.opt_bool("on", true)));
    }

    #[test]
    fn the_player_says_where_it_is_and_gets_the_jump() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        let tree = overlay(&ui(&mut c, READY));
        assert_eq!(number(&tree, "playerSeek", "max"), 20000);
        assert_eq!(number(&tree, "playerSeek", "val"), 5000);
        assert_eq!(text(&tree, "playerPos", "text"), "0:05");
        assert_eq!(text(&tree, "playerLen", "text"), "0:20");
        assert!(!visible(&tree, "playerAudio"));

        // a player that is not ready has nothing to say
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"ready\":false,\"pos\":0,\"dur\":0}"));
        assert_eq!(number(&tree, "playerSeek", "val"), 5000);

        // dragging shows the place; letting go makes the player jump there
        let before = number(&tree, "video", "rev");
        let tree = overlay(&ui(&mut c, "\"id\":\"playerSeek\",\"ev\":\"change\",\"v\":9000"));
        assert_eq!(number(&tree, "playerSeek", "val"), 9000);
        assert_eq!(text(&tree, "playerPos", "text"), "0:09");
        assert_eq!(number(&tree, "video", "rev"), before);
        let tree = overlay(&ui(&mut c, "\"id\":\"playerSeek\",\"ev\":\"commit\",\"v\":12000"));
        assert_eq!(number(&tree, "playerSeek", "val"), 12000);
        assert_eq!(number(&tree, "video", "rev"), before + 1);
        // a place beyond the file is the end of the file
        let tree = overlay(&ui(&mut c, "\"id\":\"playerSeek\",\"ev\":\"commit\",\"v\":99999"));
        assert_eq!(number(&tree, "playerSeek", "val"), 20000);

        // the end of the file shows the play button again
        let tree = overlay(&ui(
            &mut c,
            "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"ready\":true,\"playing\":false,\"pos\":20000,\"dur\":20000,\"w\":320,\"h\":240,\"ended\":true}",
        ));
        assert_eq!(text(&tree, "playerPlay", "icon"), "ic_play");
    }

    #[test]
    fn a_sound_only_file_says_so_and_a_file_that_fails_is_told() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        let tree = overlay(&ui(
            &mut c,
            "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"ready\":true,\"playing\":true,\"pos\":0,\"dur\":3000,\"w\":0,\"h\":0}",
        ));
        assert!(visible(&tree, "playerAudio"));

        let answer = ui(&mut c, "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"error\":\"player\"}");
        assert!(!opened(&answer), "a file that cannot be played closes the player");
        assert!(effects(&answer).iter().any(|e| e.opt_string("do", "") == "toast" && e.opt_string("text", "") == "player_error"));
    }

    #[test]
    fn the_app_leaving_the_screen_pauses_and_coming_back_goes_on() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        let tree = overlay(&ui(&mut c, "\"id\":\"player\",\"ev\":\"pause\""));
        assert!(!flag(&tree, "video", "playing"));
        let tree = overlay(&ui(&mut c, "\"id\":\"player\",\"ev\":\"resume\""));
        assert!(flag(&tree, "video", "playing"));

        // a player the user paused stays paused
        ui(&mut c, "\"id\":\"playerPlay\",\"ev\":\"tap\"");
        ui(&mut c, "\"id\":\"player\",\"ev\":\"pause\"");
        let tree = overlay(&ui(&mut c, "\"id\":\"player\",\"ev\":\"resume\""));
        assert!(!flag(&tree, "video", "playing"));

        // something that is not the player's is not handled
        assert_eq!(handled(&ui(&mut c, "\"id\":\"playerNothing\",\"ev\":\"tap\"")), Some(false));
    }

    #[test]
    fn back_closes_the_player_before_it_leaves_the_tab() {
        let mut c = named_core();
        c.ok("ui", "{\"op\":\"event\",\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_settings\"}");
        ui(&mut c, OPEN);
        let answer = c.ok("ui", "{\"op\":\"back\"}");
        assert_eq!(handled(&answer), Some(true));
        assert!(!opened(&answer));
        assert_eq!(c.0.ui.tab, "settings", "the tab under the player is still open");
        let answer = c.ok("ui", "{\"op\":\"back\"}");
        assert_eq!(c.0.ui.tab, "browse");
        assert_eq!(handled(&answer), Some(true));
    }

    #[test]
    fn while_a_file_plays_the_tabs_do_not_move() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        // the tabs themselves do not move under the player
        let answer = ui(&mut c, "\"id\":\"nav\",\"ev\":\"change\",\"v\":\"nav_downloads\"");
        assert_eq!(handled(&answer), Some(false));
        assert_eq!(c.0.ui.tab, "browse");
        // the number on the Downloads tab is the length of the queue, also under the player
        c.ok("queue.add", "{\"id\":7,\"link\":\"https://site/v\",\"title\":\"T\",\"dir\":\"/tmp/t7\"}");
        let answer = c.ok("ui", "{}");
        let badge = answer
            .get("v")
            .and_then(|v| v.get("root"))
            .and_then(|r| r.opt_obj("replace"))
            .and_then(|r| r.opt_obj("nav"))
            .and_then(|n| n.opt_obj("badge"))
            .cloned()
            .unwrap_or(Json::Null);
        assert_eq!(badge.opt_int("n", 0), 1);
        assert!(opened(&answer), "the file is still open");
    }
    #[test]
    fn the_controls_hide_while_playing_and_return_on_tap_or_pause() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        // a few playback reports keep the controls up for less than three seconds
        let tree = overlay(&ui(&mut c, READY));
        assert!(visible(&tree, "playerControls"));
        assert!(visible(&tree, "playerClose"));
        let tree = overlay(&ui(&mut c, READY));
        assert!(visible(&tree, "playerControls"));
        // after about three seconds of undisturbed playback they step back, with the title and close
        for _ in 0..5 {
            ui(&mut c, READY);
        }
        let tree = overlay(&ui(&mut c, READY));
        assert!(!visible(&tree, "playerControls"));
        assert!(!visible(&tree, "playerClose"));
        // a tap on the picture brings them back and the three-second count starts again
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"tap\""));
        assert!(visible(&tree, "playerControls"));
        for _ in 0..5 {
            ui(&mut c, READY);
        }
        let tree = overlay(&ui(&mut c, READY));
        assert!(!visible(&tree, "playerControls"));
        // pausing shows the controls and keeps them up while the file is not playing
        let tree = overlay(&ui(
            &mut c,
            "\"id\":\"video\",\"ev\":\"state\",\"v\":{\"ready\":true,\"playing\":false,\"pos\":5000,\"dur\":20000,\"w\":320,\"h\":240}"
        ));
        assert!(visible(&tree, "playerControls"));
        let tree = overlay(&ui(&mut c, READY));
        assert!(visible(&tree, "playerControls"));
    }

    #[test]
    fn mouse_movement_reveals_the_controls_without_toggling_them() {
        let mut c = named_core();
        ui(&mut c, OPEN);
        // Let an undisturbed player hide its controls first.
        for _ in 0..7 {
            ui(&mut c, READY);
        }
        let tree = overlay(&ui(&mut c, READY));
        assert!(!visible(&tree, "playerControls"));

        // Moving the pointer brings them back and restarts the idle count.
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"hover\""));
        assert!(visible(&tree, "playerControls"));
        assert!(visible(&tree, "playerClose"));
        assert_eq!(c.0.ui.player.controls_ticks, 0);
        // Another movement while they are already visible must not hide them again.
        let tree = overlay(&ui(&mut c, "\"id\":\"video\",\"ev\":\"hover\""));
        assert!(visible(&tree, "playerControls"));
    }

}
