use super::*;
use crate::core::testing::TestCore;

fn temp(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!("ytclip-flow-{name}-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(dir.join("files")).unwrap_or_else(|e| panic!("{e}"));
    std::fs::create_dir_all(dir.join("tasks")).unwrap_or_else(|e| panic!("{e}"));
    dir
}

fn core(dir: &std::path::Path, prefs: &str) -> TestCore {
    let mut c = TestCore::new();
    let args = jx::obj(vec![
        ("filesDir", jx::s(dir.join("files").to_string_lossy().to_string())),
        ("cacheDir", jx::s(dir.join("files").to_string_lossy().to_string())),
        ("tasksRoot", jx::s(dir.join("tasks").to_string_lossy().to_string())),
        ("prefs", jx::parse_object(prefs).unwrap_or_else(|e| panic!("{e}"))),
        (
            "strings",
            jx::obj(vec![
                ("notif_saved", jx::s("Saved %1$s")),
                ("err_attempt", jx::s("Attempt %1$s failed: %2$s")),
                ("connection_lost_retrying", jx::s("Connection lost, retrying (%1$s)")),
            ]),
        ),
        (
            "mimes",
            jx::obj(vec![
                ("mp4", jx::s("video/mp4")),
                ("m4a", jx::s("audio/mp4")),
                ("jpg", jx::s("image/jpeg")),
                ("webm", jx::s("video/webm")),
            ]),
        ),
    ])
    .to_compact()
    .unwrap_or_default();
    c.ok("init", &args);
    c.ok("engine.ready", "{}");
    c
}

fn add(c: &mut TestCore, id: i32, link: &str, dir: &str, o: &str, extra: &str) {
    let args =
        format!("{{\"id\":{id},\"link\":\"{link}\",\"title\":\"T\",\"dir\":\"{dir}\",\"o\":{o}{extra}}}");
    c.ok("queue.add", &args);
}

fn view(c: &mut TestCore, id: i32) -> Json {
    let all = c.value("queue.view", "{}");
    all.items()
        .iter()
        .find(|t| t.opt_int("id", 0) == id)
        .cloned()
        .unwrap_or_else(|| panic!("no task {id}"))
}

fn begun(c: &mut TestCore, now: i64) -> Vec<i32> {
    let list = c.value("queue.pump", &format!("{{\"now\":{now}}}"));
    list.items().iter().map(|v| v.to_integer().unwrap_or(0)).collect()
}

/// Brings a download that has no details to read to its first attempt.
fn to_exec(c: &mut TestCore, id: i32) {
    let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"metered\":false,\"ns\":0}}"));
    assert_eq!(s.opt_string("step", ""), "info");
    c.ok("task.info", &format!("{{\"id\":{id},\"path\":null}}"));
    let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"metered\":false,\"ns\":0}}"));
    assert_eq!(s.opt_string("step", ""), "exec");
}

fn write(path: &Path, text: &str) {
    std::fs::write(path, text).unwrap_or_else(|e| panic!("{e}"));
}

const FORMATS: &str = r#"{"title":"Real title","duration":100,"formats":[
    {"format_id":"140","ext":"m4a","acodec":"mp4a.40.2","vcodec":"none","filesize":1000},
    {"format_id":"251","ext":"webm","acodec":"opus","vcodec":"none","filesize":2000},
    {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":1280,"height":720,"fps":30,"filesize":5000},
    {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","width":1920,"height":1080,"fps":30,"filesize":9000},
    {"format_id":"248","ext":"webm","vcodec":"vp09.00.40.08","acodec":"none","width":1920,"height":1080,"fps":60,"filesize":8000},
    {"format_id":"18","ext":"mp4","vcodec":"avc1.42001E","acodec":"mp4a.40.2","width":640,"height":360,"fps":30,"filesize":3000}
]}"#;

#[test]
fn waits_for_wifi_the_schedule_and_a_metered_network() {
    let dir = temp("wait");
    let work = dir.join("tasks/w").to_string_lossy().to_string();
    let mut c = core(&dir, "{\"wifi\":true}");
    add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":false}");
    assert_eq!(s.opt_string("step", ""), "end");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("st", ""), "PAUSED");
    assert!(v.opt_bool("waiting", false));
    assert_eq!(v.opt_string("err", ""), "waiting_for_wifi");
    c.ok("task.finished", "{\"id\":1}");
    // "download now" on the paused download: it runs although there is no Wi-Fi
    c.ok("queue.startNow", "{\"id\":1}");
    assert_eq!(begun(&mut c, 0), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":false}");
    assert_eq!(s.opt_string("step", ""), "info");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("st", ""), "RUNNING");
    assert!(!v.opt_bool("startNow", true));
    assert!(!v.opt_bool("waiting", true));

    // 10:00 to 11:00
    let mut c = core(&dir, "{\"sched\":true,\"sched_from\":600,\"sched_to\":660}");
    add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":32400000}");
    assert_eq!(s.opt_string("step", ""), "wait");
    assert_eq!(s.opt_long("afterMs", 0), 2000);
    let v = view(&mut c, 1);
    assert!(v.opt_bool("waiting", false));
    assert_eq!(v.opt_string("phase", ""), "waiting_schedule");
    // paused while it waits: the wait is over
    c.ok("queue.pause", "{\"id\":1}");
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":32402000}");
    assert_eq!(s.opt_string("step", ""), "end");
    assert!(!view(&mut c, 1).opt_bool("waiting", true));
    c.ok("task.finished", "{\"id\":1}");
    // resumed: 10:30 is inside the window
    c.ok("queue.resume", "{\"id\":1}");
    assert_eq!(begun(&mut c, 37800000), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":37800000}");
    assert_eq!(s.opt_string("step", ""), "info");

    // a window across midnight: 22:00 to 01:00
    let mut c = core(&dir, "{\"sched\":true,\"sched_from\":1320,\"sched_to\":60}");
    add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":43200000}");
    assert_eq!(s.opt_string("step", ""), "wait");
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"now\":600000}");
    assert_eq!(s.opt_string("step", ""), "info");

    let mut c = core(&dir, "{\"metered\":true}");
    add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1]);
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"metered\":true}");
    assert_eq!(s.opt_string("step", ""), "wait");
    assert_eq!(view(&mut c, 1).opt_string("phase", ""), "waiting_metered");
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"metered\":false}");
    assert_eq!(s.opt_string("step", ""), "info");
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn the_run_from_the_details_to_the_library() {
    let dir = temp("run");
    let work = dir.join("tasks/w");
    std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
    let info = dir.join("files/info.json");
    write(&info, FORMATS);
    let mut c = core(&dir, "{\"log\":true}");
    add(
        &mut c,
        1,
        "https://youtu.be/dQw4w9WgXcQ",
        &work.to_string_lossy(),
        "{\"h\":720,\"thumb\":true,\"afmt\":\"m4a\"}",
        &format!(",\"info\":\"{}\"", info.to_string_lossy()),
    );
    assert_eq!(begun(&mut c, 0), vec![1]);
    // the details are there: the run starts at once
    let s = c.value("task.next", "{\"id\":1,\"onWifi\":true,\"ns\":1000}");
    assert_eq!(s.opt_string("step", ""), "exec");
    assert_eq!(s.opt_string("pid", ""), "ytclip-task-1");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("title", ""), "Real title");
    assert_eq!(v.opt_int("duration", 0), 100);
    assert_eq!(v.opt_string("phase", ""), "phase_starting");
    assert!(v.opt_bool("busy", false));
    assert_eq!(c.0.tasks[0].run.as_ref().map(|r| r.expected).unwrap_or(-1), 6000);

    // progress lines
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[download] Destination: v.mp4\"}");
    assert_eq!(view(&mut c, 1).opt_int("stage", 0), 1);
    c.ok(
        "task.line",
        "{\"id\":1,\"pct\":12.5,\"eta\":40,\"line\":\"[download]  12.5% of 10.00MiB at  2.35MiB/s ETA 00:40\",\"now\":5000}",
    );
    let v = view(&mut c, 1);
    assert_eq!(v.opt_double("pct", 0.0), 12.5);
    assert_eq!(v.opt_long("eta", 0), 40);
    assert_eq!(v.opt_string("speed", ""), "2.35MiB/s");
    assert_eq!(v.opt_long("bps", 0), 2_464_153);
    assert_eq!(v.opt_long("parsedAt", 0), 5000);
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\"}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_double("pct", 0.0), 45.0);
    assert_eq!(v.opt_string("speed", ""), "1.2MiB/s");
    assert_eq!(v.opt_long("bps", 0), 1_258_291);
    assert_eq!(v.opt_long("eta", 0), 4);
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[Merger] Merging formats into \\\"v.mp4\\\"\"}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("phase", ""), "phase_merging");
    assert!(v.opt_bool("post", false));
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[download] 100% of 10.00MiB in 00:03\"}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("phase", ""), "phase_merging");
    assert!(v.opt_bool("post", false));
    assert_eq!(v.opt_double("pct", 0.0), 45.0);

    // the files
    write(&work.join("v.mp4"), "video");
    write(&work.join("v.srt"), "subs");
    assert_eq!(c.value("task.executed", "{\"id\":1}").opt_string("step", ""), "save");
    let plan = c.value("task.savePlan", "{\"id\":1}");
    let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
    assert_eq!(files.len(), 2);
    let video = files.iter().position(|f| f.opt_string("name", "") == "v.mp4").unwrap_or(99);
    let subs = files.iter().position(|f| f.opt_string("name", "") == "v.srt").unwrap_or(99);
    assert_eq!(files[video].opt_string("kind", ""), "video");
    assert_eq!(files[video].opt_string("mime", ""), "video/mp4");
    assert_eq!(files[video].opt_string("rel", ""), "Movies/YtClip");
    assert_eq!(files[video].opt_string("path", ""), work.join("v.mp4").to_string_lossy());
    assert_eq!(files[subs].opt_string("kind", ""), "sub");
    assert_eq!(files[subs].opt_string("mime", ""), "application/x-subrip");
    assert_eq!(files[subs].opt_string("rel", ""), "Download/YtClip");
    assert_eq!(plan.opt_int("primary", -1), video as i32);

    let fx = c.effects(
        "task.saved",
        "{\"id\":1,\"name\":\"v.mp4\",\"uri\":\"content://media/1\",\"mime\":\"video/mp4\",\"now\":1700000000000}",
    );
    let names: Vec<String> = fx.iter().map(|e| e.opt_string("do", "")).collect();
    assert_eq!(names, vec!["pref", "notify", "pref", "pref", "log", "saved"]);
    assert_eq!(fx[0].opt_string("k", ""), "cc");
    assert_eq!(fx[0].opt_string("t", ""), "ss");
    assert_eq!(fx[0].opt_arr("v").map(|v| v.idx_opt_string(0, "")).unwrap_or_default(), "v");
    assert_eq!(fx[1].opt_string("text", ""), "Saved v.mp4");
    assert_eq!(fx[1].opt_string("uri", ""), "content://media/1");
    assert_eq!(fx[1].opt_string("mime", ""), "video/mp4");
    assert_eq!(fx[2].opt_string("k", ""), "history");
    assert!(fx[2].opt_string("v", "").contains("Real title"));
    assert_eq!(fx[3].opt_string("k", ""), "done_ids");
    assert_eq!(fx[3].opt_string("v", ""), "dQw4w9WgXcQ");
    assert!(fx[4].opt_string("text", "").ends_with("  OK  Real title -> v.mp4\n"));
    // the download is gone with its folder
    assert!(c.value("queue.view", "{}").is_empty());
    assert!(!work.exists());
    c.ok("task.finished", "{\"id\":1}");
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn a_dropped_connection_is_retried_by_itself() {
    let dir = temp("retry");
    let work = dir.join("tasks/w").to_string_lossy().to_string();
    let mut c = core(&dir, "{}");
    add(&mut c, 1, "https://youtu.be/x", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 100_000), vec![1]);
    to_exec(&mut c, 1);
    let r = c.value("task.fail", "{\"id\":1,\"message\":\"Connection reset by peer\",\"text\":\"x\",\"now\":100000}");
    assert_eq!(r.opt_string("step", ""), "retry");
    assert_eq!(r.opt_long("afterMs", 0), 4200);
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("st", ""), "QUEUED");
    assert_eq!(v.opt_int("attempts", 0), 1);
    assert_eq!(v.opt_string("phase", ""), "Connection lost, retrying (1)");
    assert_eq!(v.opt_long("notBefore", 0), 104_000);
    // not before its time, and not while the coroutine is still busy
    assert_eq!(begun(&mut c, 100_000), Vec::<i32>::new());
    c.ok("task.finished", "{\"id\":1}");
    assert!(!view(&mut c, 1).opt_bool("busy", true));
    assert_eq!(begun(&mut c, 103_999), Vec::<i32>::new());
    assert_eq!(begun(&mut c, 104_000), vec![1]);
    to_exec(&mut c, 1);
    let r = c.value("task.fail", "{\"id\":1,\"message\":\"Read timed out\",\"text\":\"x\",\"now\":104000}");
    assert_eq!(r.opt_string("step", ""), "retry");
    assert_eq!(r.opt_long("afterMs", 0), 8200);
    assert_eq!(view(&mut c, 1).opt_int("attempts", 0), 2);
    c.ok("task.finished", "{\"id\":1}");
    assert_eq!(begun(&mut c, 112_000), vec![1]);
    to_exec(&mut c, 1);
    // the third time it fails
    let r = c.value("task.fail", "{\"id\":1,\"message\":\"Connection reset by peer\",\"text\":\"x\",\"now\":112000}");
    assert_eq!(r.opt_string("step", ""), "failed");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("st", ""), "FAILED");
    assert_eq!(v.opt_string("err", ""), "Connection reset by peer");
    assert_eq!(v.opt_string("errFull", ""), "Connection reset by peer");
    c.ok("task.finished", "{\"id\":1}");

    // another error fails at once; so does a dropped connection when the setting is off
    add(&mut c, 2, "https://youtu.be/y", &work, "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 200_000), vec![2]);
    to_exec(&mut c, 2);
    let r = c.value("task.fail", "{\"id\":2,\"message\":\"HTTP Error 404: Not Found\",\"text\":\"x\",\"now\":200000}");
    assert_eq!(r.opt_string("step", ""), "failed");
    c.ok("task.finished", "{\"id\":2}");
    c.ok("pref", "{\"k\":\"retry\",\"v\":false}");
    c.ok("queue.resume", "{\"id\":2}");
    assert_eq!(begun(&mut c, 200_000), vec![2]);
    to_exec(&mut c, 2);
    let r = c.value("task.fail", "{\"id\":2,\"message\":null,\"text\":\"java.io.IOException: network is unreachable\",\"now\":200000}");
    assert_eq!(r.opt_string("step", ""), "failed");
    let v = view(&mut c, 2);
    assert_eq!(v.opt_string("err", ""), "err_unknown");
    assert_eq!(v.opt_string("errFull", ""), "java.io.IOException: network is unreachable");
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn the_speed_monitor_and_the_switch_to_the_next_client() {
    let dir = temp("monitor");
    let work = dir.join("tasks/w");
    std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
    let mut c = core(&dir, "{}");
    add(&mut c, 1, "https://youtu.be/x", &work.to_string_lossy(), "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1]);
    to_exec(&mut c, 1);
    let r = c.value("task.monitor", "{\"id\":1,\"ns\":0,\"bytes\":0,\"now\":100000}");
    assert!(!r.opt_bool("stop", true));
    assert!(r.is_null("kill"));
    let r = c.value("task.monitor", "{\"id\":1,\"ns\":2000000000,\"bytes\":2000000,\"now\":100500}");
    assert!(r.is_null("kill"));
    let v = view(&mut c, 1);
    assert_eq!(v.opt_long("bps", 0), 1_000_000);
    assert_eq!(v.opt_string("speed", ""), "976.6 KB/s");
    assert_eq!(v.opt_long("eta", 0), -1);
    // a speed printed by yt-dlp is shown as it is while it is fresh
    c.ok("task.line", "{\"id\":1,\"pct\":50,\"eta\":7,\"line\":\"[download]  50.0% of 2.00MiB at  1.00MiB/s ETA 00:07\",\"now\":101000}");
    let r = c.value("task.monitor", "{\"id\":1,\"ns\":2500000000,\"bytes\":2200000,\"now\":101500}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("speed", ""), "1.00MiB/s");
    assert_eq!(v.opt_long("bps", 0), 1_048_576);
    // no size is known for this download: the monitor has no time to show
    assert_eq!(v.opt_long("eta", 0), -1);
    // cover art / merging write the file: no speed is shown there
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[EmbedThumbnail] Adding thumbnail to \\\"v.mp4\\\"\"}");
    c.value("task.monitor", "{\"id\":1,\"ns\":3000000000,\"bytes\":2300000,\"now\":102000}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_long("bps", -1), 0);
    assert_eq!(v.opt_string("speed", "x"), "");

    // the bytes really written in a work folder
    let other = dir.join("tasks/o");
    std::fs::create_dir_all(&other).unwrap_or_else(|e| panic!("{e}"));
    add(&mut c, 2, "https://youtu.be/y", &other.to_string_lossy(), "{\"h\":720}", ",\"est\":10000000");
    assert_eq!(begun(&mut c, 0), vec![2]);
    to_exec(&mut c, 2);
    write(&other.join("a"), &"x".repeat(100_000));
    let first = directory_bytes(&other.to_string_lossy());
    c.value("task.monitor", "{\"id\":2,\"ns\":0,\"now\":900000}");
    write(&other.join("b"), &"x".repeat(100_000));
    let second = directory_bytes(&other.to_string_lossy());
    let r = c.value("task.monitor", "{\"id\":2,\"ns\":2000000000,\"now\":900500}");
    assert!(r.is_null("kill"));
    let rate = (second - first).max(0) as f64 / 2.0;
    let v = view(&mut c, 2);
    assert_eq!(v.opt_long("bps", -1), rate as i64);
    if second > first {
        assert_eq!(v.opt_long("eta", -2), (10_000_000 - second).max(0) / (rate as i64).max(1));
        assert!(!v.opt_string("speed", "").is_empty());
    }
    // the first download is on the network again
    c.ok("task.line", "{\"id\":1,\"pct\":-1,\"eta\":-1,\"line\":\"[youtube] x\"}");
    assert!(!view(&mut c, 1).opt_bool("post", true));

    // stuck near 0 for 25 s: the process is stopped and the next client is used
    let mut ns = 10_000_000_000i64;
    let mut bytes = 0i64;
    let mut killed = false;
    for n in 0..100 {
        ns += 1_000_000_000;
        bytes += 4096;
        let r = c.value(
            "task.monitor",
            &format!("{{\"id\":1,\"ns\":{ns},\"bytes\":{bytes},\"now\":{}}}", 1_000_000 + n * 1000),
        );
        if !r.is_null("kill") {
            assert_eq!(r.opt_string("kill", ""), "ytclip-task-1");
            killed = true;
            break;
        }
    }
    assert!(killed);
    let v = view(&mut c, 1);
    assert_eq!(v.opt_int("clientIdx", 0), 1);
    assert_eq!(v.opt_string("phase", ""), "phase_slow_connection");
    // a paused download is not watched
    c.ok("queue.pause", "{\"id\":1}");
    let r = c.value("task.monitor", "{\"id\":1,\"ns\":200000000000}");
    assert!(r.opt_bool("stop", false));
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn the_last_resort_trim() {
    let dir = temp("trim");
    let work = dir.join("tasks/w");
    std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
    let mut c = core(&dir, "{}");
    add(
        &mut c,
        1,
        "https://youtu.be/x",
        &work.to_string_lossy(),
        "{\"h\":720,\"trim\":true,\"a\":5}",
        ",\"duration\":120",
    );
    assert_eq!(begun(&mut c, 0), vec![1]);
    to_exec(&mut c, 1);
    assert_eq!(c.error("task.trimPlan", "{\"id\":1}"), "err_no_media_for_clip");
    write(&work.join("a.mp4"), &"x".repeat(100));
    write(&work.join("b.m4a"), &"x".repeat(50));
    write(&work.join("c.txt"), &"x".repeat(500));
    let plan = c.value("task.trimPlan", "{\"id\":1}");
    assert_eq!(plan.opt_string("input", ""), work.join("a.mp4").to_string_lossy());
    assert_eq!(plan.opt_string("output", ""), work.join("a.trimmed.mp4").to_string_lossy());
    assert_eq!(plan.opt_long("startUs", 0), 5_000_000);
    assert_eq!(plan.opt_int("requestedEnd", 0), 120);
    assert!(!plan.opt_bool("audio", true));
    assert_eq!(c.value("task.trimEnd", "{\"id\":1,\"knownEnd\":100}").opt_long("endUs", 0), 100_000_000);
    assert_eq!(c.value("task.trimEnd", "{\"id\":1,\"knownEnd\":0}").opt_long("endUs", 0), 120_000_000);
    // a cut that starts behind the end of the media
    add(
        &mut c,
        2,
        "https://youtu.be/y",
        &work.to_string_lossy(),
        "{\"h\":720,\"trim\":true,\"a\":200}",
        ",\"duration\":120",
    );
    assert_eq!(c.error("task.trimEnd", "{\"id\":2,\"knownEnd\":100}"), "err_cannot_trim");
    assert_eq!(c.value("task.trimEnd", "{\"id\":2,\"knownEnd\":300}").opt_long("endUs", 0), 300_000_000);
    write(&work.join("a.trimmed.mp4"), "cut");
    let s = c.value("task.trimmed", &format!("{{\"id\":1,\"input\":\"{}\"}}", work.join("a.mp4").to_string_lossy()));
    assert_eq!(s.opt_string("step", ""), "save");
    assert!(!work.join("a.mp4").exists());
    assert!(work.join("a.trimmed.mp4").exists());
    // only the third attempt cuts
    assert_eq!(c.value("task.executed", "{\"id\":1}").opt_string("step", ""), "save");
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn saves_only_what_the_library_takes() {
    let dir = temp("save");
    let work = dir.join("tasks/w");
    std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
    let mut c = core(&dir, "{\"folder\":\"My Folder!\",\"nohist\":true}");
    add(
        &mut c,
        1,
        "https://youtu.be/x",
        &work.to_string_lossy(),
        "{\"h\":720,\"subLang\":\"en\"}",
        "",
    );
    assert_eq!(begun(&mut c, 0), vec![1]);
    // the download has subtitles but nothing was written
    assert_eq!(c.error("task.savePlan", "{\"id\":1}"), "err_no_subtitles");
    write(&work.join("a.part"), "x");
    write(&work.join("b.ytdl"), "x");
    write(&work.join("c.temp"), "x");
    write(&work.join("d.txt"), "x");
    assert_eq!(c.error("task.savePlan", "{\"id\":1}"), "err_no_output");
    write(&work.join("e.opus"), "x");
    write(&work.join("f.webm"), "x");
    write(&work.join("g.M4A"), "x");
    write(&work.join("h.vtt"), "x");
    let plan = c.value("task.savePlan", "{\"id\":1}");
    let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
    assert_eq!(files.len(), 4);
    let of = |name: &str| files.iter().find(|f| f.opt_string("name", "") == name).cloned().unwrap_or_else(|| panic!("{name}"));
    assert_eq!(of("e.opus").opt_string("kind", ""), "audio");
    assert_eq!(of("e.opus").opt_string("mime", ""), "audio/ogg");
    assert_eq!(of("e.opus").opt_string("rel", ""), "Music/My Folder");
    assert_eq!(of("f.webm").opt_string("kind", ""), "video");
    assert_eq!(of("f.webm").opt_string("mime", ""), "video/webm");
    assert_eq!(of("f.webm").opt_string("rel", ""), "Movies/My Folder");
    assert_eq!(of("g.M4A").opt_string("kind", ""), "audio");
    assert_eq!(of("g.M4A").opt_string("mime", ""), "audio/mp4");
    assert_eq!(of("h.vtt").opt_string("kind", ""), "sub");
    assert_eq!(of("h.vtt").opt_string("mime", ""), "text/vtt");
    assert_eq!(of("h.vtt").opt_string("rel", ""), "Download/My Folder");
    // the last media file in the list is the download itself
    let last_media = files
        .iter()
        .rposition(|f| matches!(f.opt_string("kind", "").as_str(), "video" | "audio"))
        .unwrap_or(99);
    assert_eq!(plan.opt_int("primary", -1), last_media as i32);
    // without a media file the last file of the list is the download itself
    for name in ["e.opus", "f.webm", "g.M4A"] {
        let _ = std::fs::remove_file(work.join(name));
    }
    write(&work.join("i.jpg"), "x");
    let plan = c.value("task.savePlan", "{\"id\":1}");
    let files = plan.opt_arr("files").map(|a| a.items().to_vec()).unwrap_or_default();
    assert_eq!(files.len(), 2);
    assert_eq!(plan.opt_int("primary", -1), (files.len() - 1) as i32);
    // without a history: the notification and the closed-caption list only
    let fx = c.effects("task.saved", "{\"id\":1,\"name\":\"g.M4A\",\"uri\":\"\",\"mime\":\"audio/mp4\"}");
    let names: Vec<String> = fx.iter().map(|e| e.opt_string("do", "")).collect();
    assert_eq!(names, vec!["pref", "notify", "saved"]);
    assert_eq!(fx[0].opt_string("k", ""), "cc");
    assert_eq!(fx[0].opt_arr("v").map(|v| v.idx_opt_string(0, "")).unwrap_or_default(), "g");
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn the_bytes_a_download_is_expected_to_take() {
    let dir = temp("expected");
    let work = dir.join("tasks/w").to_string_lossy().to_string();
    let info = dir.join("files/info.json");
    write(&info, FORMATS);
    let mut c = core(&dir, "{}");
    let extra = format!(",\"info\":\"{}\"", info.to_string_lossy());
    let mut expected = |id: i32, o: &str| -> i64 {
        add(&mut c, id, "https://youtu.be/x", &work, o, &extra);
        assert_eq!(begun(&mut c, 0), vec![id]);
        let s = c.value("task.next", &format!("{{\"id\":{id},\"onWifi\":true,\"ns\":0}}"));
        assert_eq!(s.opt_string("step", ""), "exec");
        let expected = c.0.tasks.iter().find(|t| t.id == id).and_then(|t| t.run.as_ref()).map(|r| r.expected).unwrap_or(-1);
        c.ok("task.finished", &format!("{{\"id\":{id}}}"));
        c.ok("queue.cancel", &format!("{{\"id\":{id}}}"));
        expected
    };
    assert_eq!(expected(1, "{\"audio\":true}"), 1000);
    assert_eq!(expected(2, "{\"h\":720}"), 6000);
    assert_eq!(expected(3, "{\"h\":1080}"), 10_000);
    assert_eq!(expected(4, "{\"h\":360}"), 3000);
    assert_eq!(expected(5, "{\"h\":720,\"fid\":\"137\"}"), 10_000);
    assert_eq!(expected(6, "{\"h\":720,\"fid\":\"18\"}"), 3000);
    assert_eq!(expected(7, "{\"h\":720,\"fid\":\"999\"}"), 0);
    // a cut of the video is not sized; the whole video is
    assert_eq!(expected(8, "{\"h\":720,\"trim\":true,\"a\":0,\"bEnd\":50}"), 0);
    assert_eq!(expected(9, "{\"h\":2160}"), 0);
    assert_eq!(expected(10, "{\"h\":720,\"trim\":true,\"a\":0,\"bEnd\":100}"), 6000);
    assert_eq!(expected(11, "{\"h\":720,\"trim\":true,\"a\":0}"), 6000);
    // made while downloading: MP3, and M4A when the video has no M4A stream
    assert_eq!(expected(12, "{\"audio\":true,\"afmt\":\"mp3\",\"abr\":\"128K\"}"), 0);
    // only the subtitles are fetched
    assert_eq!(expected(13, "{\"skipVideo\":true}"), 0);
    // an exact stream of sound is kept as it is
    assert_eq!(expected(14, "{\"audio\":true,\"fid\":\"251\"}"), 2000);

    // a size the details do not give is not estimated from the bitrate and the length; a
    // portrait video is matched by its smaller side
    let portrait = r#"{"title":"T","duration":100,"formats":[
            {"format_id":"140","ext":"m4a","acodec":"mp4a.40.2","vcodec":"none","filesize":1000},
            {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":720,"height":1280,"fps":30,"tbr":800.0}
        ]}"#;
    write(&info, portrait);
    assert_eq!(expected(15, "{\"h\":720}"), 0);
    write(&info, &portrait.replace("\"tbr\":800.0", "\"tbr\":800.0,\"filesize\":7000000"));
    assert_eq!(expected(16, "{\"h\":720}"), 7_001_000);

    // no M4A stream: the M4A file is made from the sound, a video is merged with it as it is
    write(
        &info,
        r#"{"title":"T","duration":100,"formats":[
            {"format_id":"251","ext":"webm","acodec":"opus","vcodec":"none","filesize":2000},
            {"format_id":"136","ext":"mp4","vcodec":"avc1.4d401f","acodec":"none","width":1280,"height":720,"fps":30,"filesize":5000}
        ]}"#,
    );
    assert_eq!(expected(17, "{\"audio\":true}"), 0);
    assert_eq!(expected(18, "{\"h\":720}"), 7000);
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn a_paused_or_removed_download_ends_without_a_trace() {
    let dir = temp("stop");
    let work = dir.join("tasks/w");
    std::fs::create_dir_all(&work).unwrap_or_else(|e| panic!("{e}"));
    let mut c = core(&dir, "{}");
    add(&mut c, 1, "https://youtu.be/x", &work.to_string_lossy(), "{\"h\":720}", "");
    add(&mut c, 2, "https://youtu.be/y", &work.to_string_lossy(), "{\"h\":720}", "");
    assert_eq!(begun(&mut c, 0), vec![1, 2]);
    to_exec(&mut c, 1);
    to_exec(&mut c, 2);
    // paused by the user: the error of the stopped process is not an error of the download
    c.ok("queue.pause", "{\"id\":1}");
    assert_eq!(c.value("task.attemptFailed", "{\"id\":1,\"message\":\"x\",\"text\":\"x\",\"killed\":true}").opt_string("step", ""), "fail");
    assert_eq!(c.value("task.fail", "{\"id\":1,\"message\":\"x\",\"text\":\"x\"}"), Json::Null);
    c.ok("task.finished", "{\"id\":1}");
    let v = view(&mut c, 1);
    assert_eq!(v.opt_string("st", ""), "PAUSED");
    assert!(!v.opt_bool("busy", true));
    assert_eq!(v.opt_string("err", "x"), "");
    // removed by the user
    c.ok("queue.cancel", "{\"id\":2}");
    assert_eq!(c.value("task.attemptFailed", "{\"id\":2,\"message\":\"x\",\"text\":\"x\",\"killed\":true}").opt_string("step", ""), "fail");
    assert_eq!(c.value("task.fail", "{\"id\":2,\"message\":\"x\",\"text\":\"x\"}"), Json::Null);
    c.ok("task.finished", "{\"id\":2}");
    assert_eq!(c.value("queue.view", "{}").len(), 1);
    assert!(!work.exists());
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn a_connection_error_is_told_by_its_message() {
    assert!(NET_RE.is_match("Connection reset by peer"));
    assert!(NET_RE.is_match("read timed out"));
    assert!(NET_RE.is_match("HTTP Error 503: Service Unavailable"));
    assert!(NET_RE.is_match("Temporary failure in name resolution"));
    assert!(NET_RE.is_match("network is unreachable"));
    assert!(NET_RE.is_match("unexpected EOF while reading"));
    assert!(!NET_RE.is_match("HTTP Error 404: Not Found"));
    assert!(!NET_RE.is_match("Video unavailable"));
    assert!(!NET_RE.is_match(""));
    assert!(!NET_RE.is_match("stopped"));
}
