//! The video details read straight from YouTube's player API: the clients that are asked, the
//! request body, whether the answers so far are rich enough to stop waiting, how the answers are
//! merged into one list of formats, and the short-lived cache of the result.
//!
//! The requests themselves (the HTTP calls) stay on the Kotlin side; what is sent and what is made
//! of the answers lives here.

use std::collections::HashMap;

use crate::core::jsonx::{self as jx, Json};
use crate::core::Core;
use crate::port;

/// How long the details of a video stay good.
const CACHE_MS: i64 = 20 * 60_000;

/// One player client: its name in yt-dlp, the values of its headers and the `context.client`
/// object of the request.
struct Client {
    name: &'static str,
    id: &'static str,
    version: &'static str,
    body: &'static str,
    ua: &'static str,
}

/// The clients yt-dlp itself uses by default (see its YouTube extractor): they need no JavaScript
/// solving and no PO token, and they list every stream. Android VR is kept as a last resort.
const CLIENTS: [Client; 3] = [
    Client {
        name: "visionos",
        id: "101",
        version: "1.02",
        body: r#"{"clientName":"VISIONOS","clientVersion":"1.02","deviceMake":"Apple","deviceModel":"RealityDevice17,1","osName":"visionOS","osVersion":"26.5.23O471","hl":"en","gl":"US"}"#,
        ua: "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
    },
    Client {
        name: "tv_samsung",
        id: "7",
        version: "5.20260707",
        body: r#"{"clientName":"TVHTML5","clientVersion":"5.20260707","deviceMake":"Samsung","deviceModel":"UKS9800","osName":"Tizen","osVersion":"2.4.0","hl":"en","gl":"US"}"#,
        ua: "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
    },
    Client {
        name: "android_vr",
        id: "28",
        version: "1.60.19",
        body: r#"{"clientName":"ANDROID_VR","clientVersion":"1.60.19","deviceMake":"Oculus","deviceModel":"Quest 3","androidSdkVersion":32,"osName":"Android","osVersion":"12L","hl":"en","gl":"US"}"#,
        ua: "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
    },
];

/// The clients to ask, in the order they are asked.
pub(crate) fn clients_json() -> Json {
    Json::Arr(
        CLIENTS
            .iter()
            .map(|c| {
                jx::obj(vec![
                    ("name", jx::s(c.name)),
                    ("id", jx::s(c.id)),
                    ("version", jx::s(c.version)),
                    ("body", jx::s(c.body)),
                    ("ua", jx::s(c.ua)),
                ])
            })
            .collect(),
    )
}

/// One answer of the player API: an object, or the text of one; nothing when it is neither.
fn answer_of(v: &Json) -> Option<Json> {
    match v {
        Json::Str(text) => jx::parse_object(text).ok(),
        other if other.is_obj() => Some(other.clone()),
        _ => None,
    }
}

/// The answers of the player API in `results`; whatever is not an answer is left out.
fn answers(a: &Json) -> Vec<Json> {
    a.opt_arr("results")
        .map(|list| list.items().iter().filter_map(answer_of).collect())
        .unwrap_or_default()
}

/// The formats of every answer, in the order they are read (adaptive formats first).
fn formats_of(results: &[Json]) -> Vec<&Json> {
    let mut out: Vec<&Json> = Vec::new();
    for r in results {
        let Some(sd) = r.opt_obj("streamingData") else {
            continue;
        };
        for key in ["adaptiveFormats", "formats"] {
            let Some(list) = sd.opt_arr(key) else {
                continue;
            };
            out.extend(list.items().iter().filter(|f| f.is_obj()));
        }
    }
    out
}

/// True when the answers so far list several video heights and at least one audio-only stream.
fn rich_of(results: &[Json]) -> Result<bool, String> {
    let mut mime: Vec<String> = Vec::new();
    let mut width: Vec<i64> = Vec::new();
    let mut height: Vec<i64> = Vec::new();
    for f in formats_of(results) {
        mime.push(f.opt_string("mimeType", ""));
        width.push(i64::from(f.opt_int("width", 0)));
        height.push(i64::from(f.opt_int("height", 0)));
    }
    port::meta_rich(mime, width, height)
}

/// One YouTube format in the shape the quality list understands (yt-dlp-like keys).
fn convert(f: &Json) -> Option<Json> {
    let row = port::meta_convert(
        f.opt_string("mimeType", ""),
        f.opt_string("itag", ""),
        i64::from(f.opt_int("width", 0)),
        i64::from(f.opt_int("height", 0)),
        i64::from(f.opt_int("fps", 0)),
        f.opt_string("contentLength", ""),
    )
    .ok()?;
    if row.is_empty() {
        return None;
    }
    let number = |i: usize| jx::int_or_null(row.get(i).map_or("", String::as_str)).unwrap_or(0);
    Some(jx::obj(vec![
        ("width", jx::i(number(0))),
        ("height", jx::i(number(1))),
        ("fps", jx::i(number(2))),
        ("filesize", jx::l(row.get(3)?.parse::<i64>().unwrap_or(0))),
        ("tbr", jx::d(f64::from(f.opt_int("bitrate", 0)) / 1000.0)),
        ("vcodec", jx::s(row.get(4)?.clone())),
        ("acodec", jx::s(row.get(5)?.clone())),
        ("ext", jx::s(row.get(6)?.clone())),
        ("protocol", jx::s(row.get(7)?.clone())),
        ("itag", jx::s(row.get(8)?.clone())),
    ]))
}

/// The body of a request to the player API for one client.
pub(crate) fn body_cmd(a: &Json) -> Result<Json, String> {
    let client = match a.get("client") {
        Some(Json::Str(text)) => jx::parse_object(text)?,
        Some(other) if other.is_obj() => other.clone(),
        _ => return Err("no client".to_string()),
    };
    let body = jx::obj(vec![
        ("context", jx::obj(vec![("client", client)])),
        ("videoId", jx::s(a.opt_string("videoId", ""))),
        (
            "playbackContext",
            jx::obj(vec![(
                "contentPlaybackContext",
                jx::obj(vec![("html5Preference", jx::s("HTML5_PREF_WANTS"))]),
            )]),
        ),
        ("contentCheckOk", jx::b(true)),
        ("racyCheckOk", jx::b(true)),
    ]);
    Ok(jx::s(body.to_compact()?))
}

/// Whether the answers so far are rich enough to stop waiting for the other clients.
pub(crate) fn rich_cmd(a: &Json) -> Result<Json, String> {
    Ok(jx::b(rich_of(&answers(a))?))
}

impl Core {
    /// The answers of the player API merged into the details of one video, or null when no client
    /// gave usable formats.
    pub(crate) fn meta_merge_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let results = answers(a);
        let Some(details) = results.iter().find_map(|r| r.opt_obj("videoDetails")) else {
            return Ok(Json::Null);
        };
        // one row per itag, in the order the answers are read. A stream the first answer does not size
        // takes its size from a later one: a known size is never replaced by an unknown one.
        let mut at: HashMap<String, usize> = HashMap::new();
        let mut out: Vec<Json> = Vec::new();
        for f in formats_of(&results) {
            let Some(row) = convert(f) else {
                continue;
            };
            let itag = f.opt_string("itag", "");
            match at.get(&itag) {
                Some(&i) => {
                    if out[i].opt_long("filesize", 0) <= 0 && row.opt_long("filesize", 0) > 0 {
                        out[i] = row;
                    }
                }
                None => {
                    at.insert(itag, out.len());
                    out.push(row);
                }
            }
        }
        if out.is_empty() {
            return Ok(Json::Null);
        }
        let thumbnails = details
            .opt_obj("thumbnail")
            .and_then(|t| t.opt_arr("thumbnails"));
        let thumb = thumbnails
            .and_then(|list| list.items().get(list.len().saturating_sub(1)))
            .filter(|t| t.is_obj())
            .map_or_else(String::new, |t| t.opt_string("url", ""));
        let duration = jx::int_or_null(&details.opt_string("lengthSeconds", "")).unwrap_or(0);
        Ok(jx::obj(vec![
            ("videoId", jx::s(a.opt_string("id", ""))),
            ("title", jx::s(details.opt_string("title", ""))),
            ("thumb", jx::s(thumb)),
            ("duration", jx::i(duration)),
            ("formats", Json::Arr(out)),
            ("rich", jx::b(rich_of(&results)?)),
        ]))
    }

    /// The details of a video read from the player API before, when they are not older than 20
    /// minutes; with `meta` the details are stored as read now.
    pub(crate) fn meta_cached_cmd(&mut self, a: &Json) -> Result<Json, String> {
        let id = a.opt_string("id", "");
        let now = self.now;
        self.meta_cache.retain(|(_, read, _)| now - *read < CACHE_MS);
        if let Some(meta) = a.get("meta").filter(|m| m.is_obj()) {
            self.meta_cache.retain(|(key, _, _)| *key != id);
            self.meta_cache.push((id, now, meta.clone()));
            return Ok(meta.clone());
        }
        let hit = self
            .meta_cache
            .iter()
            .find(|(key, _, _)| *key == id)
            .map(|(_, _, meta)| meta.clone());
        Ok(hit.unwrap_or(Json::Null))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::testing::TestCore;

    const ANSWER_A: &str = r#"{"streamingData":{"adaptiveFormats":[
        {"itag":"137","mimeType":"video/mp4; codecs=\"avc1.640028\"","width":1920,"height":1080,"fps":30,"contentLength":"1000","bitrate":2000000},
        {"itag":"140","mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","contentLength":"500","bitrate":128000}],
        "formats":[{"itag":"18","mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"","width":640,"height":360,"fps":30,"contentLength":"700","bitrate":500000}]},
        "videoDetails":{"title":"A title","lengthSeconds":"212","thumbnail":{"thumbnails":[{"url":"small"},{"url":"big"}]}}}"#;

    const ANSWER_B: &str = r#"{"streamingData":{"adaptiveFormats":[
        {"itag":"137","mimeType":"video/mp4; codecs=\"avc1.640028\"","width":1920,"height":1080,"fps":30,"contentLength":"9999","bitrate":9000000},
        {"itag":"248","mimeType":"video/webm; codecs=\"vp09.00.40.08\"","width":2560,"height":1440,"fps":60,"contentLength":"900","bitrate":1800000}]},
        "videoDetails":{"title":"B title","lengthSeconds":"300","thumbnail":{"thumbnails":[]}}}"#;

    /// The arguments of a command that takes the answers of the player API as texts.
    fn results(lead: &str, list: &[&str]) -> String {
        let items: Vec<String> = list
            .iter()
            .map(|text| format!("\"{}\"", text.replace('\\', "\\\\").replace('"', "\\\"")))
            .collect();
        format!("{{{lead}\"results\":[{}]}}", items.join(","))
    }

    #[test]
    fn the_clients_and_the_body_of_a_request() {
        let clients = clients_json();
        assert_eq!(clients.len(), 3);
        let ids: Vec<String> = clients.items().iter().map(|c| c.opt_string("id", "")).collect();
        assert_eq!(ids, vec!["101", "7", "28"]);
        let names: Vec<String> = clients.items().iter().map(|c| c.opt_string("name", "")).collect();
        assert_eq!(names, vec!["visionos", "tv_samsung", "android_vr"]);
        assert_eq!(clients.items()[0].opt_string("version", ""), "1.02");
        assert_eq!(clients.items()[1].opt_string("version", ""), "5.20260707");
        assert_eq!(clients.items()[2].opt_string("version", ""), "1.60.19");
        assert!(clients.items()[0].opt_string("body", "").starts_with("{\"clientName\":\"VISIONOS\""));
        assert!(clients.items()[2].opt_string("body", "").contains("\"androidSdkVersion\":32"));
        assert!(clients.items()[2].opt_string("ua", "").starts_with("com.google.android.apps.youtube.vr.oculus/1.60.19"));

        let mut c = TestCore::new();
        let body = c.value("meta.body", "{\"client\":\"{\\\"clientName\\\":\\\"X\\\",\\\"n\\\":32}\",\"videoId\":\"dQw4w9WgXcQ\"}");
        assert_eq!(
            body.to_java_string(),
            "{\"context\":{\"client\":{\"clientName\":\"X\",\"n\":32}},\"videoId\":\"dQw4w9WgXcQ\",\"playbackContext\":{\"contentPlaybackContext\":{\"html5Preference\":\"HTML5_PREF_WANTS\"}},\"contentCheckOk\":true,\"racyCheckOk\":true}"
        );
        // the body of a client may be given as an object as well
        let same = c.value("meta.body", "{\"client\":{\"clientName\":\"X\",\"n\":32},\"videoId\":\"dQw4w9WgXcQ\"}");
        assert_eq!(same, body);
        assert_eq!(c.error("meta.body", "{\"videoId\":\"x\"}"), "no client");
        assert!(c.error("meta.body", "{\"client\":\"not json\"}").contains("JSON"));
    }

    #[test]
    fn tells_a_rich_list_from_a_poor_one() {
        let mut c = TestCore::new();
        assert!(!c.value("meta.rich", &results("", &[ANSWER_A])).to_boolean().unwrap_or(true));
        assert!(c.value("meta.rich", &results("", &[ANSWER_A, ANSWER_B])).to_boolean().unwrap_or(false));
        // a third height and sound: rich
        let third = r#"{"streamingData":{"formats":[{"itag":"22","mimeType":"video/mp4","width":1280,"height":720}]}}"#;
        assert!(c.value("meta.rich", &results("", &[ANSWER_A, third])).to_boolean().unwrap_or(false));
        // no sound: not rich, whatever the heights
        let silent = r#"{"streamingData":{"formats":[{"itag":"22","mimeType":"video/mp4","width":1280,"height":720},{"itag":"23","mimeType":"video/mp4","width":1920,"height":1080}]}}"#;
        assert!(!c.value("meta.rich", &results("", &[silent])).to_boolean().unwrap_or(true));
        assert!(!c.value("meta.rich", "{}").to_boolean().unwrap_or(true));
        assert!(!c.value("meta.rich", &results("", &["not json"])).to_boolean().unwrap_or(true));
    }

    #[test]
    fn merges_the_answers_into_one_list() {
        let mut c = TestCore::new();
        assert_eq!(c.value("meta.merge", "{\"id\":\"x\"}"), Json::Null);
        let no_formats = results("", &["{\"videoDetails\":{\"title\":\"T\"}}"]);
        assert_eq!(c.value("meta.merge", &no_formats), Json::Null);
        let meta = c.value("meta.merge", &results("\"id\":\"dQw4w9WgXcQ\",", &[ANSWER_A, ANSWER_B]));
        assert_eq!(meta.opt_string("videoId", ""), "dQw4w9WgXcQ");
        assert_eq!(meta.opt_string("title", ""), "A title");
        assert_eq!(meta.opt_string("thumb", ""), "big");
        assert_eq!(meta.opt_int("duration", 0), 212);
        assert!(meta.opt_bool("rich", false));
        let rows = meta.opt_arr("formats").map(|a| a.items().to_vec()).unwrap_or_default();
        let itags: Vec<String> = rows.iter().map(|r| r.opt_string("itag", "")).collect();
        assert_eq!(itags, vec!["137", "140", "18", "248"]);
        assert_eq!(rows[0].opt_int("width", 0), 1920);
        assert_eq!(rows[0].opt_int("height", 0), 1080);
        assert_eq!(rows[0].opt_int("fps", 0), 30);
        assert_eq!(rows[0].opt_long("filesize", 0), 1000);
        assert_eq!(rows[0].opt_double("tbr", 0.0), 2000.0);
        assert_eq!(rows[0].opt_string("vcodec", ""), "avc1.640028");
        assert_eq!(rows[0].opt_string("acodec", ""), "none");
        assert_eq!(rows[0].opt_string("ext", ""), "mp4");
        assert_eq!(rows[0].opt_string("protocol", ""), "https");
        assert_eq!(rows[1].opt_string("ext", ""), "m4a");
        assert_eq!(rows[1].opt_string("vcodec", ""), "none");
        assert_eq!(rows[1].opt_string("acodec", ""), "mp4a.40.2");
        assert_eq!(rows[1].opt_double("tbr", 0.0), 128.0);
        assert_eq!(rows[2].opt_string("vcodec", ""), "avc1.42001E");
        assert_eq!(rows[2].opt_string("acodec", ""), "mp4a.40.2");
        assert_eq!(rows[3].opt_string("vcodec", ""), "vp09.00.40.08");
        assert_eq!(rows[3].opt_string("ext", ""), "webm");
        assert_eq!(rows[3].opt_int("fps", 0), 60);
        // the keys of a row, in order
        assert_eq!(
            rows[0].names(),
            vec!["width", "height", "fps", "filesize", "tbr", "vcodec", "acodec", "ext", "protocol", "itag"]
        );

        // no thumbnail at all, no length, a format that is not media
        let plain = r#"{"videoDetails":{"title":"T"},"streamingData":{"formats":[{"itag":"1","mimeType":"text/vtt"},{"itag":"2","mimeType":"audio/webm; codecs=\"opus\"","contentLength":"abc","bitrate":0}]}}"#;
        let meta = c.value("meta.merge", &results("\"id\":\"y\",", &[plain]));
        assert_eq!(meta.opt_string("thumb", "x"), "");
        assert_eq!(meta.opt_int("duration", -1), 0);
        assert_eq!(meta.opt_arr("formats").map(|a| a.len()).unwrap_or(0), 1);
        assert_eq!(meta.opt_arr("formats").and_then(|a| a.at(0)).map(|r| r.opt_long("filesize", -1)).unwrap_or(-1), 0);
    }

    #[test]
    fn a_size_the_first_answer_lacks_comes_from_a_later_one() {
        let mut c = TestCore::new();
        let without_size = r#"{"streamingData":{"adaptiveFormats":[{"itag":"137","mimeType":"video/mp4; codecs=\"avc1.640028\"","width":1920,"height":1080,"fps":30,"bitrate":2000000}]},"videoDetails":{"title":"T"}}"#;
        let sized = r#"{"streamingData":{"adaptiveFormats":[{"itag":"137","mimeType":"video/mp4; codecs=\"avc1.640028\"","width":1920,"height":1080,"fps":30,"contentLength":"4242","bitrate":2000000},{"itag":"140","mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","contentLength":"500"}]},"videoDetails":{"title":"T"}}"#;
        let rows = |meta: &Json| meta.opt_arr("formats").map(|a| a.items().to_vec()).unwrap_or_default();

        // one answer that does not size the stream: the row has no size
        let meta = c.value("meta.merge", &results("\"id\":\"x\",", &[without_size]));
        let list = rows(&meta);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].opt_long("filesize", -1), 0);

        // a later answer sizes it: the row keeps its place and gets the size
        let meta = c.value("meta.merge", &results("\"id\":\"x\",", &[without_size, sized]));
        let list = rows(&meta);
        let itags: Vec<String> = list.iter().map(|r| r.opt_string("itag", "")).collect();
        assert_eq!(itags, vec!["137", "140"]);
        assert_eq!(list[0].opt_long("filesize", 0), 4242);
        assert_eq!(list[1].opt_long("filesize", 0), 500);

        // a later answer that does not size it never takes the size away
        let meta = c.value("meta.merge", &results("\"id\":\"x\",", &[sized, without_size]));
        let list = rows(&meta);
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].opt_long("filesize", 0), 4242);
        assert_eq!(list[1].opt_long("filesize", 0), 500);

        // nor does an answer that sizes it differently: the first size read is the one kept
        let other = r#"{"streamingData":{"adaptiveFormats":[{"itag":"137","mimeType":"video/mp4; codecs=\"avc1.640028\"","width":1920,"height":1080,"fps":30,"contentLength":"1","bitrate":2000000}]},"videoDetails":{"title":"T"}}"#;
        let meta = c.value("meta.merge", &results("\"id\":\"x\",", &[sized, other]));
        assert_eq!(rows(&meta)[0].opt_long("filesize", 0), 4242);
    }

    #[test]
    fn keeps_the_details_for_twenty_minutes() {
        let mut c = TestCore::new();
        let meta = jx::obj(vec![("title", jx::s("T"))]);
        let put = |id: &str, meta: &Json, now: i64| {
            format!("{{\"id\":\"{id}\",\"meta\":{},\"now\":{now}}}", meta.to_compact().unwrap_or_default())
        };
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":1000}"), Json::Null);
        assert_eq!(c.value("meta.cached", &put("x", &meta, 1000)), meta);
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":1200000}"), meta);
        assert_eq!(c.value("meta.cached", "{\"id\":\"y\",\"now\":1200000}"), Json::Null);
        // twenty minutes later they are read again
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":1201000}"), Json::Null);
        // a text is not details
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"meta\":\"no\",\"now\":1202000}"), Json::Null);
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":1202000}"), Json::Null);
        // a second video does not push the first out
        let other = jx::obj(vec![("title", jx::s("U"))]);
        c.ok("meta.cached", &put("x", &meta, 1300000));
        c.ok("meta.cached", &put("y", &other, 1301000));
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":2499000}"), meta);
        assert_eq!(c.value("meta.cached", "{\"id\":\"y\",\"now\":2499000}"), other);
        assert_eq!(c.0.meta_cache.len(), 2);
        // the same video again: one entry, from the time of the last reading
        c.ok("meta.cached", &put("x", &meta, 2499000));
        assert_eq!(c.0.meta_cache.len(), 2);
        assert_eq!(c.value("meta.cached", "{\"id\":\"x\",\"now\":3698000}"), meta);
        assert_eq!(c.value("meta.cached", "{\"id\":\"y\",\"now\":3698000}"), Json::Null);
        assert_eq!(c.0.meta_cache.len(), 1);
    }
}
