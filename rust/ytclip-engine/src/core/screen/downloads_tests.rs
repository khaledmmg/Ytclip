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
