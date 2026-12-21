//! The core checks itself where it runs: a handful of questions with known answers, asked of a
//! core of its own so that nothing of the app's state is touched. The app runs this at start-up
//! and shows what it found in Settings > About.

use std::panic::{AssertUnwindSafe, catch_unwind};

use crate::core::jsonx::{self as jx, Json};
use crate::core::{panic_text, Core};

/// One question: the command, its arguments, the place in the answer to look at (names of objects
/// and indexes of lists, nothing for the whole answer) and the answer expected there, as JSON.
struct Case {
    cmd: &'static str,
    args: String,
    at: &'static [&'static str],
    want: &'static str,
}

fn case(cmd: &'static str, args: impl Into<String>, at: &'static [&'static str], want: &'static str) -> Case {
    Case {
        cmd,
        args: args.into(),
        at,
        want,
    }
}

/// An answer of the player API: two heights and sound.
const PLAYER_A: &str = r#"{"streamingData":{"adaptiveFormats":[{"itag":"137","mimeType":"video/mp4","width":1920,"height":1080},{"itag":"140","mimeType":"audio/mp4"}],"formats":[{"itag":"18","mimeType":"video/mp4","width":640,"height":360}]},"videoDetails":{"title":"A title","lengthSeconds":"212","thumbnail":{"thumbnails":[{"url":"small"},{"url":"big"}]}}}"#;
/// A second answer: a third height.
const PLAYER_B: &str = r#"{"streamingData":{"formats":[{"itag":"22","mimeType":"video/mp4","width":1280,"height":720}]}}"#;

/// A format list with two streams: 360p with sound (1000 bytes) and M4A sound (500 bytes).
const QUALITY_FORMATS: &str = r#"{"formats":[{"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","width":640,"height":360,"fps":30,"filesize":1000,"tbr":0,"protocol":"https"},{"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a","width":0,"height":0,"fps":0,"filesize":500,"tbr":0,"protocol":"https"}]}"#;

/// The body of a request to the player API for the client `{"clientName":"X","n":32}`.
const BODY: &str = r#""{\"context\":{\"client\":{\"clientName\":\"X\",\"n\":32}},\"videoId\":\"dQw4w9WgXcQ\",\"playbackContext\":{\"contentPlaybackContext\":{\"html5Preference\":\"HTML5_PREF_WANTS\"}},\"contentCheckOk\":true,\"racyCheckOk\":true}""#;

/// The answer of a core to one question, at the place the question asks for.
fn ask(core: &mut Core, c: &Case) -> Result<String, String> {
    let a = jx::parse_object(&c.args)?;
    core.now = a.opt_long("now", 0);
    core.off = a.opt_int("off", 0);
    if let Some(prefs) = a.opt_obj("prefs") {
        core.set_prefs(prefs, a.opt_obj("pt"));
    }
    core.fx.clear();
    let value = core.dispatch(c.cmd, &a)?;
    let mut at = &value;
    for step in c.at {
        let found = at
            .get(step)
            .or_else(|| step.parse::<usize>().ok().and_then(|index| at.at(index)));
        at = found.ok_or_else(|| format!("no `{step}` in {}", at.to_compact().unwrap_or_default()))?;
    }
    at.to_compact()
}

/// What is wrong with the answer to one question, or nothing when it is the answer expected.
fn check(core: &mut Core, c: &Case) -> Option<String> {
    let answer = catch_unwind(AssertUnwindSafe(|| ask(core, c)));
    match answer {
        Ok(Ok(got)) => {
            let want = jx::parse(c.want)
                .and_then(|v| v.to_compact())
                .unwrap_or_else(|_| c.want.to_string());
            if got == want {
                None
            } else {
                Some(format!("{} {}: got {got}, want {want}", c.cmd, c.args))
            }
        }
        Ok(Err(message)) => Some(format!("{} {}: {message}", c.cmd, c.args)),
        Err(panic) => {
            *core = Core::new();
            Some(format!("{} {}: {}", c.cmd, c.args, panic_text(panic)))
        }
    }
}

/// Asks every question of a core that is not the app's. The number of questions, the number of
/// answers that differ from what is expected, and what the first few differences were.
pub(crate) fn run() -> Json {
    let list = cases();
    let mut core = Core::new();
    let mut mismatches = 0;
    let mut details: Vec<Json> = Vec::new();
    for c in &list {
        if let Some(problem) = check(&mut core, c) {
            mismatches += 1;
            if details.len() < 5 {
                details.push(jx::s(problem));
            }
        }
    }
    jx::obj(vec![
        ("cases", jx::i(list.len() as i32)),
        ("mismatches", jx::i(mismatches)),
        ("details", Json::Arr(details)),
    ])
}

/// The questions. They are asked in order of one core, so that a download can be followed from
/// the queue to its first failure; nothing here reads or writes a file.
fn cases() -> Vec<Case> {
    let answers = format!("{{\"results\":[{PLAYER_A},{PLAYER_B}]}}");
    let merge = format!("{{\"id\":\"dQw4w9WgXcQ\",\"results\":[{PLAYER_A},{PLAYER_B}]}}");
    vec![
        // ---- texts and numbers ----
        case("folder.name", r#"{"prefs":{"folder":"My Folder!"}}"#, &[], r#""My Folder""#),
        case(
            "msg.of",
            r#"{"message":"[youtube] x\nERROR: Video unavailable","fallback":"?"}"#,
            &[],
            r#""ERROR: Video unavailable""#,
        ),
        case("meta.videoId", r#"{"link":"https://youtu.be/dQw4w9WgXcQ"}"#, &[], r#""dQw4w9WgXcQ""#),
        case("meta.videoId", r#"{"link":"https://example.com"}"#, &[], r#""""#),
        case("extra.problem", r#"{"text":"-o out.mp4"}"#, &["kind"], r#""blocked""#),
        case("extra.problem", r#"{"text":"--sleep-interval 2"}"#, &[], "null"),
        case("stats", "{}", &["0", "0"], r#""stat_finished""#),
        // ---- the player API ----
        case("meta.clients", "{}", &["0", "id"], r#""101""#),
        case(
            "meta.body",
            r#"{"client":{"clientName":"X","n":32},"videoId":"dQw4w9WgXcQ"}"#,
            &[],
            BODY,
        ),
        case("meta.rich", answers.clone(), &[], "true"),
        case("meta.merge", merge.clone(), &["title"], r#""A title""#),
        case("meta.merge", merge.clone(), &["duration"], "212"),
        case("meta.merge", merge.clone(), &["thumb"], r#""big""#),
        case("meta.merge", merge.clone(), &["rich"], "true"),
        case("meta.merge", merge.clone(), &["formats", "0", "vcodec"], r#""avc1""#),
        case("meta.merge", merge.clone(), &["formats", "1", "ext"], r#""m4a""#),
        // ---- playlists and the quality list ----
        case(
            "playlist.parse",
            r#"{"out":"{\"title\":\"P\",\"entries\":[{\"id\":\"abc\",\"title\":\"A\"}]}"}"#,
            &["entries", "0", "url"],
            r#""https://www.youtube.com/watch?v=abc""#,
        ),
        case("q.list", QUALITY_FORMATS, &["fmtH", "f18"], "360"),
        // the sizes are the ones the source gives; MP3 is made while downloading
        case("q.list", QUALITY_FORMATS, &["rows", "0", "k"], r#""v360""#),
        case("q.list", QUALITY_FORMATS, &["rows", "0", "size"], "1000"),
        case("q.list", QUALITY_FORMATS, &["rows", "1", "k"], r#""a_m4a""#),
        case("q.list", QUALITY_FORMATS, &["rows", "1", "size"], "500"),
        case("q.list", QUALITY_FORMATS, &["rows", "2", "k"], r#""a_mp3_128""#),
        case("q.list", QUALITY_FORMATS, &["rows", "2", "size"], "0"),
        // ---- what was downloaded ----
        case("done.add", r#"{"link":"https://youtu.be/dQw4w9WgXcQ"}"#, &[], "null"),
        case("done.has", r#"{"link":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"}"#, &[], "true"),
        case(
            "history.add",
            r#"{"t":"T","l":"https://youtu.be/x","f":"f.mp4","a":false,"m":5}"#,
            &[],
            "null",
        ),
        case("history.all", "{}", &["0", "t"], r#""T""#),
        // ---- one download, from the queue to its first failure ----
        case(
            "queue.add",
            r#"{"id":1,"link":"https://youtu.be/dQw4w9WgXcQ","title":"T","dir":"/ytclip-selftest/1","o":{"h":720,"thumb":true,"afmt":"m4a"},"prefs":{"wifi":true}}"#,
            &["st"],
            r#""QUEUED""#,
        ),
        case("queue.summary", "{}", &["active"], "true"),
        case("engine.ready", r#"{"turboOk":true,"ffmpegOk":true}"#, &[], "null"),
        case("queue.pump", "{}", &[], "[1]"),
        // no Wi-Fi: it waits for one
        case("task.next", r#"{"id":1,"onWifi":false}"#, &["step"], r#""end""#),
        case("queue.view", "{}", &["0", "st"], r#""PAUSED""#),
        case("task.finished", r#"{"id":1}"#, &[], "null"),
        // "download now": it runs without Wi-Fi
        case("queue.startNow", r#"{"id":1}"#, &[], "null"),
        case("queue.pump", "{}", &[], "[1]"),
        case("task.next", r#"{"id":1,"onWifi":false,"ns":0}"#, &["step"], r#""info""#),
        case("task.info", r#"{"id":1,"path":null}"#, &["step"], r#""start""#),
        case("task.next", r#"{"id":1,"ns":0}"#, &["step"], r#""exec""#),
        case(
            "task.line",
            r#"{"id":1,"pct":-1,"eta":-1,"line":"[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]"}"#,
            &[],
            "null",
        ),
        case("queue.view", "{}", &["0", "pct"], "45.0"),
        case("queue.summary", "{}", &["totalSpeed"], "1258291"),
        // the first attempt fails: the second one follows
        case(
            "task.attemptFailed",
            r#"{"id":1,"message":"HTTP Error 403: Forbidden","text":"x","killed":false}"#,
            &["step"],
            r#""attempt""#,
        ),
        case("task.next", r#"{"id":1,"ns":0}"#, &["step"], r#""exec""#),
        // a dropped connection: it tries again by itself later
        case(
            "task.fail",
            r#"{"id":1,"message":"Connection reset by peer","text":"x","now":100000}"#,
            &["step"],
            r#""retry""#,
        ),
        case("queue.view", "{}", &["0", "notBefore"], "104000"),
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_answer_is_the_one_expected() {
        let report = run();
        assert_eq!(report.opt_int("cases", 0), 47);
        assert_eq!(
            report.opt_arr("details").map(|d| d.items().to_vec()).unwrap_or_default(),
            Vec::<Json>::new()
        );
        assert_eq!(report.opt_int("mismatches", -1), 0);
    }

    #[test]
    fn tells_a_wrong_answer_and_a_missing_one() {
        let mut core = Core::new();
        assert_eq!(check(&mut core, &case("folder.name", "{}", &[], r#""YtClip""#)), None);
        assert_eq!(
            check(&mut core, &case("folder.name", "{}", &[], r#""Other""#)),
            Some("folder.name {}: got \"YtClip\", want \"Other\"".to_string())
        );
        assert_eq!(
            check(&mut core, &case("folder.name", "{}", &["nope"], "1")),
            Some("folder.name {}: no `nope` in \"YtClip\"".to_string())
        );
        assert_eq!(
            check(&mut core, &case("no.such.command", "{}", &[], "null")),
            Some("no.such.command {}: no command `no.such.command`".to_string())
        );
        // a place that is not in the answer is a difference as well, and the next question is still asked
        assert_eq!(
            check(&mut core, &case("extra.problem", "{}", &["kind"], "null")),
            Some("extra.problem {}: no `kind` in null".to_string())
        );
        assert_eq!(check(&mut core, &case("folder.name", "{}", &[], r#""YtClip""#)), None);
    }
}
