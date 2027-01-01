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
