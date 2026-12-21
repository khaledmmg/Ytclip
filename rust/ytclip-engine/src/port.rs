//! The Rust port of `app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/`.
//!
//! Every function keeps the behaviour of its Kotlin twin on the JVM: the same text, the same
//! numbers, the same order. Where Kotlin works on `Int` (32 bits) the port narrows its `i64`
//! argument first, `Long` arithmetic wraps like Java's, a `Double` to `Long` cast saturates, and
//! `"%.1f"` is HALF_UP on the shortest decimal digits, not Rust's round-half-to-even. A function
//! that cannot throw in Kotlin returns `Ok` here; nothing is left to fail on.

#![forbid(unsafe_code)]

use std::collections::HashSet;
use std::sync::LazyLock;

use regex_lite::Regex;

// ---- Java's character classes -----------------------------------------------------------------

/// `Char.isWhitespace()` of Kotlin: `Character.isWhitespace` or `Character.isSpaceChar`.
pub(crate) fn is_kt_ws(c: char) -> bool {
    matches!(
        c,
        '\u{0009}'..='\u{000D}'
            | '\u{001C}'..='\u{0020}'
            | '\u{00A0}'
            | '\u{1680}'
            | '\u{2000}'..='\u{200A}'
            | '\u{2028}'..='\u{2029}'
            | '\u{202F}'
            | '\u{205F}'
            | '\u{3000}'
    )
}

/// `String.trim()`.
pub(crate) fn trim_kt(s: &str) -> &str {
    s.trim_matches(is_kt_ws)
}

/// `Char.isISOControl()`.
fn is_iso_control(c: char) -> bool {
    matches!(c, '\u{0000}'..='\u{001F}' | '\u{007F}'..='\u{009F}')
}

/// `\s` of `java.util.regex` without `UNICODE_CHARACTER_CLASS`.
fn is_java_ws(c: char) -> bool {
    matches!(c, ' ' | '\t' | '\n' | '\u{000B}' | '\u{000C}' | '\u{000D}')
}

// ---- Numbers ----------------------------------------------------------------------------------

/// `"%.1f"` of `java.util.Formatter` with `Locale.ROOT`: the shortest decimal digits of `x`
/// (what `Double.toString` prints), rounded HALF_UP to one digit after the point.
fn one_decimal(x: f64) -> String {
    if x.is_nan() {
        return "NaN".to_string();
    }
    if x.is_infinite() {
        return if x > 0.0 { "Infinity" } else { "-Infinity" }.to_string();
    }
    // `{:e}` prints the shortest digits that round-trip: `d.ddddde<exponent>`.
    let text = format!("{x:e}");
    let (mantissa, exponent) = text.split_once('e').unwrap_or((text.as_str(), "0"));
    let negative = mantissa.starts_with('-');
    let digits: Vec<u8> = mantissa.bytes().filter(u8::is_ascii_digit).collect();
    let exponent: i32 = exponent.parse().unwrap_or(0);
    // The kept digits are the integer part and the tenths: `exponent + 2` significant digits.
    let keep = exponent + 2;
    let mut kept: Vec<u8> = if keep <= 0 {
        Vec::new()
    } else {
        digits
            .iter()
            .copied()
            .chain(std::iter::repeat_n(b'0', keep as usize))
            .take(keep as usize)
            .collect()
    };
    let dropped = if keep < 0 {
        b'0'
    } else {
        digits.get(keep as usize).copied().unwrap_or(b'0')
    };
    if dropped >= b'5' {
        let mut i = kept.len();
        loop {
            if i == 0 {
                kept.insert(0, b'1');
                break;
            }
            i -= 1;
            if kept[i] == b'9' {
                kept[i] = b'0';
            } else {
                kept[i] += 1;
                break;
            }
        }
    }
    let mut out = String::new();
    if negative {
        out.push('-');
    }
    match kept.len() {
        0 => out.push_str("0.0"),
        1 => {
            out.push_str("0.");
            out.push(char::from(kept[0]));
        }
        n => {
            out.push_str(std::str::from_utf8(&kept[..n - 1]).unwrap_or("0"));
            out.push('.');
            out.push(char::from(kept[n - 1]));
        }
    }
    out
}

/// The decimal digits `Character.digit(c, 10)` knows (Unicode 13, the table of JDK 17): ten
/// digits in a row from each start.
const DIGIT_BLOCKS: [u16; 37] = [
    48, 1632, 1776, 1984, 2406, 2534, 2662, 2790, 2918, 3046, 3174, 3302, 3430, 3558, 3664, 3792,
    3872, 4160, 4240, 6112, 6160, 6470, 6608, 6784, 6800, 6992, 7088, 7232, 7248, 42528, 43216,
    43264, 43472, 43504, 43600, 44016, 65296,
];

pub(crate) fn java_digit(c: char) -> Option<u8> {
    let c = c as u32;
    if c > 0xFFFF {
        return None;
    }
    let c = c as u16;
    DIGIT_BLOCKS
        .iter()
        .find(|&&start| c >= start && c < start + 10)
        .map(|&start| (c - start) as u8)
}

/// `String.toLongOrNull()` of Kotlin 2.5: an optional sign and digits of any script, nothing
/// else; null when a character is not a digit or the value does not fit a `Long`.
pub(crate) fn long_or_null(text: &str) -> Option<i64> {
    let first = text.chars().next()?;
    let (negative, digits) = if first < '0' {
        if text.chars().count() == 1 {
            return None; // a sign without digits
        }
        match first {
            '-' => (true, &text[first.len_utf8()..]),
            '+' => (false, &text[first.len_utf8()..]),
            _ => return None,
        }
    } else {
        (false, text)
    };
    let limit: i64 = if negative { i64::MIN } else { -i64::MAX };
    let mut result: i64 = 0;
    for c in digits.chars() {
        let digit = i64::from(java_digit(c)?);
        if result < limit / 10 {
            return None;
        }
        result *= 10;
        if result < limit + digit {
            return None;
        }
        result -= digit;
    }
    Some(if negative { result } else { -result })
}

/// `String.toDoubleOrNull()` on what `[\d.]+` can hold: digits with at most one point.
fn decimal_or_null(text: &str) -> Option<f64> {
    let bytes = text.as_bytes();
    let dots = bytes.iter().filter(|&&b| b == b'.').count();
    if dots > 1 || !bytes.iter().any(u8::is_ascii_digit) {
        return None;
    }
    text.parse::<f64>().ok()
}

// ---- Regular expressions ----------------------------------------------------------------------
//
// `java.util.regex` without `UNICODE_CHARACTER_CLASS`: `\d`, `\w` and `\s` are ASCII, and
// `IGNORE_CASE` folds a pattern letter to every character that maps to its upper or lower case.

static SPEED_RE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new("([0-9.]+)[ \t\n\u{0B}\x0C\r]*([KMGTkmgt\u{212A}]?)[iI\u{0130}\u{0131}]?[bB]")
        .expect("valid pattern")
});
static URL_RE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new("https?://[^ \t\n\u{0B}\x0C\r]+").expect("valid pattern"));
static VIDEO_RE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})").expect("valid pattern")
});
static TIME_RE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new("time=([0-9]+):([0-9]+):([0-9]+)").expect("valid pattern"));
static YTDLP_RE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new("at[ \t\n\u{0B}\x0C\r]+([0-9.]+[ \t\n\u{0B}\x0C\r]?[A-Za-z0-9_]+/s)")
        .expect("valid pattern")
});
static ARIA_RE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        "\\[#[A-Za-z0-9_]+[ \t\n\u{0B}\x0C\r]+[0-9.]+[A-Za-z0-9_]+/[0-9.]+[A-Za-z0-9_]+\\(([0-9]+)%\\)[ \t\n\u{0B}\x0C\r]+CN:[0-9]+[ \t\n\u{0B}\x0C\r]+DL:([0-9.]+[A-Za-z0-9_]+)(?:[ \t\n\u{0B}\x0C\r]+ETA:([^ \t\n\u{0B}\x0C\r]+?))?\\]",
    )
    .expect("valid pattern")
});
static ETA_RE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new("([0-9]+)([hms])").expect("valid pattern"));
static META_ID_RE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new("(?:v=|youtu\\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})").expect("valid pattern")
});

fn group<'a>(caps: &'a regex_lite::Captures<'a>, i: usize) -> &'a str {
    caps.get(i).map(|m| m.as_str()).unwrap_or("")
}

// ---- Text and numbers -------------------------------------------------------------------------

/// Port of `fmt` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:31`).
pub fn fmt(s: i64) -> Result<String, String> {
    let s = s as i32;
    let h = s / 3600;
    let m = s % 3600 / 60;
    let sec = s % 60;
    Ok(if h > 0 {
        format!("{h}:{m:02}:{sec:02}")
    } else {
        format!("{m}:{sec:02}")
    })
}

/// Port of `fmtSize` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:39`).
pub fn fmt_size(b: i64) -> Result<String, String> {
    Ok(if b >= 1 << 30 {
        format!("{} GB", one_decimal(b as f64 / 1073741824.0))
    } else if b >= 1 << 20 {
        format!("{} MB", one_decimal(b as f64 / 1048576.0))
    } else {
        format!("{} KB", std::cmp::max(1, b / 1024))
    })
}

/// Port of `fmtSpeed` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:46`).
pub fn fmt_speed(b: i64) -> Result<String, String> {
    Ok(if b >= 1 << 20 {
        format!("{} MB/s", one_decimal(b as f64 / 1048576.0))
    } else if b >= 1 << 10 {
        format!("{} KB/s", one_decimal(b as f64 / 1024.0))
    } else if b > 0 {
        format!("{b} B/s")
    } else {
        "0 B/s".to_string()
    })
}

/// Port of `parseSpeed` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:54`).
pub fn parse_speed(s: String) -> Result<i64, String> {
    let Some(caps) = SPEED_RE.captures(&s) else {
        return Ok(0);
    };
    let Some(v) = decimal_or_null(group(&caps, 1)) else {
        return Ok(0);
    };
    let mul = match group(&caps, 2) {
        "K" | "k" => 1024.0,
        "M" | "m" => 1048576.0,
        "G" | "g" => 1073741824.0,
        "T" | "t" => 1099511627776.0,
        _ => 1.0,
    };
    Ok((v * mul) as i64)
}

/// Port of `extractUrl` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:62`).
pub fn extract_url(t: String) -> Result<String, String> {
    Ok(URL_RE
        .find(&t)
        .map_or_else(String::new, |m| m.as_str().to_string()))
}

/// Port of `allUrls` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:65`).
pub fn all_urls(t: String) -> Result<Vec<String>, String> {
    let mut out: Vec<String> = Vec::new();
    for m in URL_RE.find_iter(&t) {
        let url = m.as_str().to_string();
        if !out.contains(&url) {
            out.push(url);
        }
    }
    Ok(out)
}

/// Port of `siteOf` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:68`).
pub fn site_of(link: String) -> Result<String, String> {
    let t = trim_kt(&link);
    let full = if t.contains("://") {
        t.to_string()
    } else {
        format!("https://{t}")
    };
    let Some(host) = uri_host(&full) else {
        return Ok(String::new());
    };
    // `URI.host` only ever holds ASCII: letters, digits, `-`, `.`, and the brackets, colons and
    // `%` of an IPv6 literal. A host with anything else fails the parse and stays unset.
    let host = String::from_utf16_lossy(&host).to_ascii_lowercase();
    let without_www = host.strip_prefix("www.").map(str::to_string);
    let host = without_www.unwrap_or(host);
    let without_m = host.strip_prefix("m.").map(str::to_string);
    Ok(without_m.unwrap_or(host))
}

/// Port of `splitArgs` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:77`).
pub fn split_args(s: String) -> Result<Vec<String>, String> {
    let mut out: Vec<String> = Vec::new();
    let mut cur = String::new();
    let mut quote: Option<char> = None;
    let mut in_token = false;
    for c in s.chars() {
        if let Some(q) = quote {
            if c == q {
                quote = None;
            } else {
                cur.push(c);
            }
        } else if c == '"' || c == '\'' {
            quote = Some(c);
            in_token = true;
        } else if is_kt_ws(c) {
            if in_token {
                out.push(std::mem::take(&mut cur));
                in_token = false;
            }
        } else {
            cur.push(c);
            in_token = true;
        }
    }
    if in_token {
        out.push(cur);
    }
    Ok(out)
}

/// Port of `videoKey` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:98`).
pub fn video_key(link: String) -> Result<String, String> {
    let t = trim_kt(&link);
    if t.is_empty() {
        return Ok(String::new());
    }
    if let Some(caps) = VIDEO_RE.captures(t) {
        return Ok(group(&caps, 1).to_string());
    }
    Ok(t.split('#').next().unwrap_or(t).trim_end_matches('/').to_string())
}

/// Port of `cleanFileName` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:109`).
pub fn clean_file_name(s: String) -> Result<String, String> {
    let replaced: Vec<char> = s
        .chars()
        .map(|c| {
            if is_iso_control(c) || "/\\:*?\"<>|%".contains(c) {
                ' '
            } else {
                c
            }
        })
        .collect();
    // `\s+` becomes one space.
    let mut collapsed: Vec<char> = Vec::with_capacity(replaced.len());
    let mut in_ws = false;
    for c in replaced {
        if is_java_ws(c) {
            if !in_ws {
                collapsed.push(' ');
                in_ws = true;
            }
        } else {
            collapsed.push(c);
            in_ws = false;
        }
    }
    let trimmed = trim_chars(&collapsed);
    // `take(120)` counts UTF-16 units and never leaves half of a pair behind.
    let mut units = 0usize;
    let mut cut: Vec<char> = Vec::new();
    for c in trimmed {
        let len = c.len_utf16();
        if units + len > 120 {
            break;
        }
        units += len;
        cut.push(c);
    }
    Ok(trim_chars(&cut).into_iter().collect())
}

fn trim_chars(chars: &[char]) -> Vec<char> {
    let from = chars.iter().position(|&c| !is_kt_ws(c)).unwrap_or(chars.len());
    let to = chars.iter().rposition(|&c| !is_kt_ws(c)).map_or(from, |i| i + 1);
    chars[from..to].to_vec()
}

/// Port of `csvCell` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:119`).
pub fn csv_cell(s: String) -> Result<String, String> {
    Ok(format!("\"{}\"", s.replace('"', "\"\"")))
}

// ---- Progress lines ---------------------------------------------------------------------------

/// Port of `ffmpegTime` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:124`).
pub fn ffmpeg_time(line: String) -> Result<i64, String> {
    let Some(caps) = TIME_RE.captures(&line) else {
        return Ok(-1);
    };
    let part = |i: usize| group(&caps, i).parse::<i64>().unwrap_or(0);
    Ok(part(1)
        .wrapping_mul(3600)
        .wrapping_add(part(2).wrapping_mul(60))
        .wrapping_add(part(3)))
}

/// Port of `ytDlpSpeed` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:131`).
pub fn yt_dlp_speed(line: String) -> Result<String, String> {
    Ok(YTDLP_RE
        .captures(&line)
        .map_or_else(String::new, |caps| group(&caps, 1).to_string()))
}

/// Port of `aria2cLine` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:137`).
pub fn aria2c_line(line: String) -> Result<Vec<String>, String> {
    let Some(caps) = ARIA_RE.captures(&line) else {
        return Ok(Vec::new());
    };
    Ok((1..=3).map(|i| group(&caps, i).to_string()).collect())
}

/// Port of `etaSecs` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:144`).
pub fn eta_secs(s: Option<String>) -> Result<i64, String> {
    let Some(s) = s else {
        return Ok(-1);
    };
    if s.is_empty() {
        return Ok(-1);
    }
    let mut t: i64 = 0;
    let mut found = false;
    for caps in ETA_RE.captures_iter(&s) {
        found = true;
        let v = group(&caps, 1).parse::<i64>().unwrap_or(0);
        t = t.wrapping_add(match group(&caps, 2) {
            "h" => v.wrapping_mul(3600),
            "m" => v.wrapping_mul(60),
            _ => v,
        });
    }
    Ok(if found { t } else { -1 })
}

// ---- Extra yt-dlp options ---------------------------------------------------------------------

const BLOCKED: [&str; 26] = [
    "-o",
    "--output",
    "-P",
    "--paths",
    "--exec",
    "--exec-before-download",
    "--load-info-json",
    "--cache-dir",
    "--no-cache-dir",
    "-a",
    "--batch-file",
    "--config-locations",
    "--config-location",
    "--cookies",
    "--cookies-from-browser",
    "--downloader",
    "--downloader-args",
    "--external-downloader",
    "--external-downloader-args",
    "--postprocessor-args",
    "--ppa",
    "--use-postprocessor",
    "--parse-metadata",
    "--print",
    "--dump-json",
    "--dump-single-json",
];

fn is_blocked(name: &str) -> bool {
    BLOCKED.contains(&name)
}

/// Port of `blockedFlags` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:173`).
pub fn blocked_flags() -> Result<Vec<String>, String> {
    Ok(BLOCKED.iter().map(|&f| f.to_string()).collect())
}

/// Port of `extraArgsProblem` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:180`).
pub fn extra_args_problem(text: String) -> Result<Vec<String>, String> {
    let tokens = split_args(text)?;
    let mut blocked: Vec<String> = Vec::new();
    for tok in tokens.iter().filter(|t| t.starts_with('-')) {
        let name = tok.split('=').next().unwrap_or(tok);
        if is_blocked(name) && !blocked.iter().any(|b| b == name) {
            blocked.push(name.to_string());
        }
    }
    if !blocked.is_empty() {
        let mut out = vec!["blocked".to_string()];
        out.extend(blocked);
        return Ok(out);
    }
    let mut i = 0;
    while i < tokens.len() {
        let tok = &tokens[i];
        i += 1;
        if !tok.starts_with('-') {
            return Ok(vec!["needs-flag".to_string(), tok.clone()]);
        }
        if tok.starts_with("--") && tok.contains('=') {
            continue;
        }
        if i < tokens.len() && !tokens[i].starts_with('-') {
            i += 1; // the flag's single value
            if i < tokens.len() && !tokens[i].starts_with('-') {
                return Ok(vec!["too-many".to_string(), tok.clone(), tokens[i].clone()]);
            }
        }
    }
    Ok(Vec::new())
}

/// Port of `extraOptions` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:201`).
pub fn extra_options(text: String) -> Result<Vec<String>, String> {
    let tokens = split_args(text)?;
    let mut out: Vec<String> = Vec::new();
    let mut i = 0;
    while i < tokens.len() {
        let tok = &tokens[i];
        i += 1;
        if !tok.starts_with('-') {
            continue;
        }
        let eq = tok.find('=');
        let long_form = tok.starts_with("--") && eq.is_some_and(|e| e > 0);
        let name = if long_form { &tok[..eq.unwrap_or(0)] } else { tok.as_str() };
        if is_blocked(name) {
            continue;
        }
        if long_form {
            out.push(name.to_string());
            out.push(tok[eq.unwrap_or(0) + 1..].to_string());
        } else if i < tokens.len() && !tokens[i].starts_with('-') {
            out.push(name.to_string());
            out.push(tokens[i].clone());
            i += 1;
        } else {
            out.push(name.to_string());
            out.push(String::new());
        }
    }
    Ok(out)
}

/// Port of `nameTemplate` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:222`).
pub fn name_template(kind: i64) -> Result<String, String> {
    Ok(match kind as i32 {
        1 => "%(title).80s",
        2 => "%(uploader).40s - %(title).80s",
        3 => "%(upload_date).8s - %(title).80s",
        4 => "%(title).80s [%(id)s]",
        _ => "%(title).80s",
    }
    .to_string())
}

// ---- The quality list -------------------------------------------------------------------------

const STD: [i32; 8] = [144, 240, 360, 480, 720, 1080, 1440, 2160];

fn codec(raw: &str) -> String {
    if raw == "none" || raw == "null" {
        String::new()
    } else {
        raw.to_string()
    }
}

/// `res >= h * 0.85 && res <= h * 1.15` in `Double`.
fn matches(res: i32, h: i32) -> bool {
    let (res, h) = (f64::from(res), f64::from(h));
    res >= h * 0.85 && res <= h * 1.15
}

/// `String.contains("Premium", ignoreCase = true)`: per character, equal or the same upper or
/// lower case letter. Only `i` has letters beyond ASCII that map to it (`İ`, `ı`).
fn contains_premium(note: &str) -> bool {
    const WORD: [char; 7] = ['P', 'r', 'e', 'm', 'i', 'u', 'm'];
    let chars: Vec<char> = note.chars().collect();
    chars.windows(7).any(|w| {
        w.iter().zip(WORD.iter()).all(|(&a, &b)| match b {
            'i' => matches!(a, 'i' | 'I' | '\u{0130}' | '\u{0131}'),
            _ => a == b || (a.is_ascii_alphabetic() && a.eq_ignore_ascii_case(&b)),
        })
    })
}

/// Port of `qStream` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt`).
pub fn q_stream(
    ext: String,
    vcodec: String,
    acodec: String,
    filesize: i64,
    note: String,
) -> Result<Vec<String>, String> {
    let v = codec(&vcodec);
    let a = codec(&acodec);
    if ext == "mhtml" || v == "images" || (v.is_empty() && a.is_empty()) {
        return Ok(Vec::new());
    }
    Ok(vec![
        v,
        a,
        filesize.max(0).to_string(),
        contains_premium(&note).to_string(),
    ])
}

/// Port of `qHeights` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:259`).
pub fn q_heights(res: Vec<i64>) -> Result<Vec<i64>, String> {
    let res: Vec<i32> = res.iter().map(|&r| r as i32).collect();
    Ok(STD
        .iter()
        .filter(|&&h| res.iter().any(|&r| matches(r, h)))
        .map(|&h| i64::from(h))
        .collect())
}

/// Port of `qPick` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:266`).
pub fn q_pick(
    res: Vec<i64>,
    fps: Vec<i64>,
    vcodec: Vec<String>,
    size: Vec<i64>,
    h: i64,
) -> Result<i64, String> {
    let n = res.len().min(fps.len()).min(vcodec.len()).min(size.len());
    let res: Vec<i32> = res.iter().map(|&r| r as i32).collect();
    let fps: Vec<i32> = fps.iter().map(|&f| f as i32).collect();
    let h = h as i32;
    let cand: Vec<usize> = (0..n).filter(|&i| matches(res[i], h)).collect();
    if cand.is_empty() {
        return Ok(-1);
    }
    let pref = if h <= 1080 { "avc1" } else { "vp09" };
    let mut by_codec: Vec<usize> = cand
        .iter()
        .copied()
        .filter(|&i| vcodec[i].starts_with(pref))
        .collect();
    if by_codec.is_empty() {
        by_codec = cand;
    }
    let top = by_codec.iter().map(|&i| fps[i]).max().unwrap_or(i32::MIN);
    let group: Vec<usize> = by_codec.into_iter().filter(|&i| fps[i] == top).collect();
    // `minByOrNull` keeps the first of equal sizes.
    let mut best: Option<usize> = None;
    for &i in group.iter().filter(|&&i| size[i] > 0) {
        if best.is_none_or(|b| size[i] < size[b]) {
            best = Some(i);
        }
    }
    Ok(match best.or_else(|| group.first().copied()) {
        Some(i) => i as i64,
        None => -1,
    })
}

/// Port of `qAudioSize` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt`).
pub fn q_audio_size(
    ext: Vec<String>,
    tbr: Vec<i64>,
    size: Vec<i64>,
    protocol: Vec<String>,
) -> Result<i64, String> {
    let n = ext.len().min(tbr.len()).min(size.len()).min(protocol.len());
    let idx: Vec<usize> = (0..n).collect();
    let m4a: Vec<usize> = idx.iter().copied().filter(|&i| ext[i] == "m4a").collect();
    let cand = if m4a.is_empty() { idx } else { m4a };
    let Some(top) = cand.iter().map(|&i| tbr[i]).max() else {
        return Ok(0);
    };
    let tied: Vec<usize> = cand.iter().copied().filter(|&i| tbr[i] == top).collect();
    let direct: Vec<usize> = tied.iter().copied().filter(|&i| !protocol[i].contains("m3u8")).collect();
    let group = if direct.is_empty() { tied } else { direct };
    if group.iter().any(|&i| size[i] <= 0) {
        return Ok(0);
    }
    Ok(group.iter().map(|&i| size[i]).max().unwrap_or(0))
}

/// Port of `qOrderVideos` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:285`).
pub fn q_order_videos(res: Vec<i64>, fps: Vec<i64>, tbr: Vec<i64>) -> Result<Vec<i64>, String> {
    let n = res.len().min(fps.len()).min(tbr.len());
    let res: Vec<i32> = res.iter().map(|&r| r as i32).collect();
    let fps: Vec<i32> = fps.iter().map(|&f| f as i32).collect();
    let tbr: Vec<i32> = tbr.iter().map(|&t| t as i32).collect();
    let mut idx: Vec<usize> = (0..n).collect();
    idx.sort_by(|&a, &b| {
        res[b]
            .cmp(&res[a])
            .then(fps[b].cmp(&fps[a]))
            .then(tbr[b].cmp(&tbr[a]))
    });
    Ok(idx.iter().map(|&i| i as i64).collect())
}

/// Port of `qOrderAudios` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:291`).
pub fn q_order_audios(tbr: Vec<i64>, size: Vec<i64>) -> Result<Vec<i64>, String> {
    let n = tbr.len().min(size.len());
    let tbr: Vec<i32> = tbr.iter().map(|&t| t as i32).collect();
    let mut idx: Vec<usize> = (0..n).collect();
    idx.sort_by(|&a, &b| tbr[b].cmp(&tbr[a]).then(size[b].cmp(&size[a])));
    Ok(idx.iter().map(|&i| i as i64).collect())
}

/// Port of `qCodecName` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:297`).
pub fn q_codec_name(c: String) -> Result<String, String> {
    Ok(if c.is_empty() {
        String::new()
    } else if c.starts_with("avc1") || c.starts_with("h264") {
        "H.264".to_string()
    } else if c.starts_with("vp09") || c.starts_with("vp9") {
        "VP9".to_string()
    } else if c.starts_with("av01") {
        "AV1".to_string()
    } else if c.starts_with("hev1") || c.starts_with("hvc1") {
        "H.265".to_string()
    } else if c.starts_with("mp4a") || c.starts_with("aac") {
        "AAC".to_string()
    } else if c.starts_with("opus") {
        "Opus".to_string()
    } else {
        c.split('.').next().unwrap_or(&c).to_uppercase()
    })
}

/// Port of `qBitrate` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:309`).
pub fn q_bitrate(kbps: i64) -> Result<String, String> {
    let kbps = kbps as i32;
    Ok(if kbps >= 1000 {
        format!("{} Mbps", one_decimal(f64::from(kbps) / 1000.0))
    } else {
        format!("{kbps} kbps")
    })
}

/// Port of `qResolution` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:313`).
pub fn q_resolution(res: i64, fps: i64) -> Result<String, String> {
    let (res, fps) = (res as i32, fps as i32);
    Ok(if fps > 30 {
        format!("{res}p{fps}")
    } else {
        format!("{res}p")
    })
}

/// Port of `qAudioFormat` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:319`).
pub fn q_audio_format(ext: String, acodec: String) -> Result<String, String> {
    Ok(if ext == "m4a" {
        "m4a".to_string()
    } else if acodec.starts_with("opus") {
        "opus".to_string()
    } else if matches!(ext.as_str(), "aac" | "alac" | "flac" | "mp3" | "vorbis" | "wav") {
        ext
    } else {
        "best".to_string()
    })
}

// ---- YouTube's player API ---------------------------------------------------------------------

/// Port of `metaVideoId` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:329`).
pub fn meta_video_id(link: String) -> Result<String, String> {
    Ok(META_ID_RE
        .captures(&link)
        .map_or_else(String::new, |caps| group(&caps, 1).to_string()))
}

/// Port of `metaRich` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:336`).
pub fn meta_rich(mime: Vec<String>, width: Vec<i64>, height: Vec<i64>) -> Result<bool, String> {
    let n = mime.len().min(width.len()).min(height.len());
    let mut heights: HashSet<i32> = HashSet::new();
    let mut audio = false;
    for i in 0..n {
        let ty = mime[i].split(';').next().unwrap_or(&mime[i]);
        if ty.starts_with("video/") {
            let w = width[i] as i32;
            let h = height[i] as i32;
            heights.insert(if w > 0 && h > 0 { w.min(h) } else { h });
        } else if ty.starts_with("audio/") {
            audio = true;
        }
    }
    Ok(audio && heights.len() >= 3)
}

/// Port of `metaConvert` (`app/src/engine/kotlin/com/khaledmmg/ytclip/engine/ref/Ref.kt:355`).
pub fn meta_convert(
    mime: String,
    itag: String,
    width: i64,
    height: i64,
    fps: i64,
    content_length: String,
) -> Result<Vec<String>, String> {
    let ty = trim_kt(mime.split(';').next().unwrap_or(&mime));
    let is_video = ty.starts_with("video/");
    let is_audio = ty.starts_with("audio/");
    if !is_video && !is_audio {
        return Ok(Vec::new());
    }
    let after = mime.split_once("codecs=\"").map_or("", |(_, rest)| rest);
    let codecs: Vec<&str> = after.split('"').next().unwrap_or(after).split(',').map(trim_kt).collect();
    let first = codecs.first().copied().unwrap_or("");
    let v = if is_video {
        if first.is_empty() { "avc1" } else { first }
    } else {
        "none"
    };
    let a = if is_audio {
        if first.is_empty() { "mp4a" } else { first }
    } else if codecs.len() > 1 {
        codecs[1]
    } else {
        "none"
    };
    let ext = if ty == "audio/mp4" {
        "m4a"
    } else {
        ty.split_once('/').map_or("", |(_, rest)| rest)
    };
    Ok(vec![
        (width as i32).to_string(),
        (height as i32).to_string(),
        (fps as i32).to_string(),
        long_or_null(&content_length).unwrap_or(0).to_string(),
        v.to_string(),
        a.to_string(),
        ext.to_string(),
        "https".to_string(),
        itag,
    ])
}

// ---- java.net.URI -----------------------------------------------------------------------------
//
// `new URI(s).host` of JDK 17: the `Parser` below follows `java.net.URI` step by step (masks,
// escapes, IPv4, IPv6 references, registry names). `None` is a `URISyntaxException` or a
// registry-based authority; the app only asks for the host.

type Fail = ();

const L_DIGIT: u64 = 0x3FF000000000000;
const H_DIGIT: u64 = 0;
const L_UPALPHA: u64 = 0;
const H_UPALPHA: u64 = 0x7FFFFFE;
const L_LOWALPHA: u64 = 0;
const H_LOWALPHA: u64 = 0x7FFFFFE00000000;
const L_ALPHA: u64 = L_LOWALPHA | L_UPALPHA;
const H_ALPHA: u64 = H_LOWALPHA | H_UPALPHA;
const L_ALPHANUM: u64 = L_DIGIT | L_ALPHA;
const H_ALPHANUM: u64 = H_DIGIT | H_ALPHA;
const L_HEX: u64 = L_DIGIT;
const H_HEX: u64 = 0x7E0000007E;
const L_MARK: u64 = 0x678200000000;
const H_MARK: u64 = 0x4000000080000000;
const L_UNRESERVED: u64 = L_ALPHANUM | L_MARK;
const H_UNRESERVED: u64 = H_ALPHANUM | H_MARK;
const L_RESERVED: u64 = 0xAC00985000000000;
const H_RESERVED: u64 = 0x28000001;
const L_ESCAPED: u64 = 1;
const H_ESCAPED: u64 = 0;
const L_URIC: u64 = L_RESERVED | L_UNRESERVED | L_ESCAPED;
const H_URIC: u64 = H_RESERVED | H_UNRESERVED | H_ESCAPED;
const L_PCHAR: u64 = L_UNRESERVED | L_ESCAPED | 0x2400185000000000;
const H_PCHAR: u64 = H_UNRESERVED | H_ESCAPED | 0x1;
const L_PATH: u64 = L_PCHAR | 0x800800000000000;
const H_PATH: u64 = H_PCHAR;
const L_DASH: u64 = 0x200000000000;
const H_DASH: u64 = 0;
const L_DOT: u64 = 0x400000000000;
const H_DOT: u64 = 0;
const L_USERINFO: u64 = L_UNRESERVED | L_ESCAPED | 0x2C00185000000000;
const H_USERINFO: u64 = H_UNRESERVED | H_ESCAPED;
const L_REG_NAME: u64 = L_UNRESERVED | L_ESCAPED | 0x2C00185000000000;
const H_REG_NAME: u64 = H_UNRESERVED | H_ESCAPED | 0x1;
const L_SERVER: u64 = L_USERINFO | L_ALPHANUM | L_DASH | 0x400400000000000;
const H_SERVER: u64 = H_USERINFO | H_ALPHANUM | H_DASH | 0x28000001;
const L_SERVER_PERCENT: u64 = L_SERVER | 0x2000000000;
const H_SERVER_PERCENT: u64 = H_SERVER;
const L_SCHEME: u64 = L_ALPHA | L_DIGIT | 0x680000000000;
const H_SCHEME: u64 = H_ALPHA | H_DIGIT;
const L_SCOPE_ID: u64 = L_ALPHANUM | 0x400000000000;
const H_SCOPE_ID: u64 = H_ALPHANUM | 0x80000000;

fn mask(c: u16, low: u64, high: u64) -> bool {
    if c == 0 {
        return false;
    }
    if c < 64 {
        return (1u64 << c) & low != 0;
    }
    if c < 128 {
        return (1u64 << (c - 64)) & high != 0;
    }
    false
}

fn at(u: &[u16], p: usize, n: usize, c: u8) -> bool {
    p < n && u[p] == u16::from(c)
}

fn at2(u: &[u16], p: usize, n: usize, s: [u8; 2]) -> bool {
    p + 2 <= n && u[p] == u16::from(s[0]) && u[p + 1] == u16::from(s[1])
}

fn scan_stop(u: &[u16], start: usize, end: usize, stop: &[u8]) -> usize {
    let mut p = start;
    while p < end {
        if stop.iter().any(|&s| u16::from(s) == u[p]) {
            break;
        }
        p += 1;
    }
    p
}

fn scan_err_stop(u: &[u16], start: usize, end: usize, err: &[u8], stop: &[u8]) -> isize {
    let mut p = start;
    while p < end {
        let c = u[p];
        if err.iter().any(|&s| u16::from(s) == c) {
            return -1;
        }
        if stop.iter().any(|&s| u16::from(s) == c) {
            break;
        }
        p += 1;
    }
    p as isize
}

fn scan_char(u: &[u16], start: usize, end: usize, c: u8) -> usize {
    if start < end && u[start] == u16::from(c) {
        start + 1
    } else {
        start
    }
}

fn is_space_char(c: u16) -> bool {
    matches!(c, 0x0020 | 0x00A0 | 0x1680 | 0x2000..=0x200A | 0x2028..=0x2029 | 0x202F | 0x205F | 0x3000)
}

fn is_iso_control_unit(c: u16) -> bool {
    matches!(c, 0x0000..=0x001F | 0x007F..=0x009F)
}

fn scan_escape(u: &[u16], p: usize, n: usize, c: u16) -> Result<usize, Fail> {
    if c == u16::from(b'%') {
        if p + 3 <= n && mask(u[p + 1], L_HEX, H_HEX) && mask(u[p + 2], L_HEX, H_HEX) {
            return Ok(p + 3);
        }
        return Err(()); // Malformed escape pair
    }
    if c > 128 && !is_space_char(c) && !is_iso_control_unit(c) {
        return Ok(p + 1); // visible non-ASCII
    }
    Ok(p)
}

fn scan_mask(u: &[u16], start: usize, n: usize, low: u64, high: u64) -> Result<usize, Fail> {
    let mut p = start;
    while p < n {
        let c = u[p];
        if mask(c, low, high) {
            p += 1;
            continue;
        }
        if low & L_ESCAPED != 0 {
            let q = scan_escape(u, p, n, c)?;
            if q > p {
                p = q;
                continue;
            }
        }
        break;
    }
    Ok(p)
}

fn check_chars(u: &[u16], start: usize, end: usize, low: u64, high: u64) -> Result<(), Fail> {
    if scan_mask(u, start, end, low, high)? < end {
        return Err(());
    }
    Ok(())
}

/// `Integer.parseInt(input, p, q, 10)` on digits: null when the value does not fit an `Int`.
fn parse_int(u: &[u16], p: usize, q: usize) -> Result<i32, Fail> {
    let mut r: i32 = 0;
    for &c in &u[p..q] {
        let d = i32::from(c) - i32::from(b'0');
        if !(0..=9).contains(&d) {
            return Err(());
        }
        r = r.checked_mul(10).ok_or(())?;
        r = r.checked_sub(d).ok_or(())?;
    }
    if r == i32::MIN {
        return Err(());
    }
    Ok(-r)
}

struct UriParser<'a> {
    u: &'a [u16],
    host: Option<Vec<u16>>,
    ipv6_bytes: i32,
}

impl UriParser<'_> {
    fn parse(&mut self) -> Result<(), Fail> {
        let u = self.u;
        let n = u.len();
        let mut p: usize;
        let s = scan_err_stop(u, 0, n, b"/?#", b":");
        if s >= 0 && at(u, s as usize, n, b':') {
            let s = s as usize;
            if s == 0 {
                return Err(()); // Expected scheme name
            }
            check_chars(u, 0, 1, L_ALPHA, H_ALPHA)?;
            check_chars(u, 1, s, L_SCHEME, H_SCHEME)?;
            p = s + 1;
            if at(u, p, n, b'/') {
                p = self.parse_hierarchical(p, n)?;
            } else {
                let q = scan_stop(u, p, n, b"#");
                if q <= p {
                    return Err(()); // Expected scheme-specific part
                }
                check_chars(u, p, q, L_URIC, H_URIC)?;
                p = q;
            }
        } else {
            p = self.parse_hierarchical(0, n)?;
        }
        if at(u, p, n, b'#') {
            check_chars(u, p + 1, n, L_URIC, H_URIC)?;
            p = n;
        }
        if p < n {
            return Err(()); // end of URI
        }
        Ok(())
    }

    fn parse_hierarchical(&mut self, start: usize, n: usize) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        if at(u, p, n, b'/') && at(u, p + 1, n, b'/') {
            p += 2;
            let q = scan_stop(u, p, n, b"/?#");
            if q > p {
                self.parse_authority(p, q)?;
                p = q;
            } else if q < n {
                // an empty authority before a path, query or fragment
            } else {
                return Err(()); // Expected authority
            }
        }
        let q = scan_stop(u, p, n, b"?#");
        check_chars(u, p, q, L_PATH, H_PATH)?;
        p = q;
        if at(u, p, n, b'?') {
            p += 1;
            let q = scan_stop(u, p, n, b"#");
            check_chars(u, p, q, L_URIC, H_URIC)?;
            p = q;
        }
        Ok(p)
    }

    fn parse_authority(&mut self, start: usize, n: usize) -> Result<(), Fail> {
        let u = self.u;
        let p = start;
        let server_chars = if scan_stop(u, p, n, b"]") > p {
            scan_mask(u, p, n, L_SERVER_PERCENT, H_SERVER_PERCENT)? == n
        } else {
            scan_mask(u, p, n, L_SERVER, H_SERVER)? == n
        };
        let reg_chars = scan_mask(u, p, n, L_REG_NAME, H_REG_NAME)? == n;
        if reg_chars && !server_chars {
            return Ok(()); // a registry name
        }
        if server_chars {
            let parsed = self.parse_server(p, n);
            if parsed.is_ok_and(|q| q == n) {
                return Ok(());
            }
            self.host = None;
        }
        if reg_chars {
            Ok(())
        } else {
            Err(())
        }
    }

    fn parse_server(&mut self, start: usize, n: usize) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        let q = scan_err_stop(u, p, n, b"/?#", b"@");
        if q >= p as isize && at(u, q as usize, n, b'@') {
            let q = q as usize;
            check_chars(u, p, q, L_USERINFO, H_USERINFO)?;
            p = q + 1;
        }
        if at(u, p, n, b'[') {
            p += 1;
            let q = scan_err_stop(u, p, n, b"/?#", b"]");
            if q > p as isize && at(u, q as usize, n, b']') {
                let q = q as usize;
                let r = scan_stop(u, p, q, b"%");
                if r > p {
                    self.parse_ipv6_reference(p, r)?;
                    if r + 1 == q {
                        return Err(()); // scope id expected
                    }
                    check_chars(u, r + 1, q, L_SCOPE_ID, H_SCOPE_ID)?;
                } else {
                    self.parse_ipv6_reference(p, q)?;
                }
                self.host = Some(u[p - 1..q + 1].to_vec());
                p = q + 1;
            } else {
                return Err(()); // Expected closing bracket for IPv6 address
            }
        } else {
            let q = self.parse_ipv4(p, n);
            p = if q <= p as isize {
                self.parse_hostname(p, n)?
            } else {
                q as usize
            };
        }
        if at(u, p, n, b':') {
            p += 1;
            let q = scan_stop(u, p, n, b"/");
            if q > p {
                check_chars(u, p, q, L_DIGIT, H_DIGIT)?;
                parse_int(u, p, q)?;
                p = q;
            }
        } else if p < n {
            return Ok(p);
        }
        if p < n {
            return Err(()); // Expected port number
        }
        Ok(p)
    }

    fn scan_byte(&self, start: usize, n: usize) -> Result<usize, Fail> {
        let q = scan_mask(self.u, start, n, L_DIGIT, H_DIGIT)?;
        if q <= start {
            return Ok(q);
        }
        if parse_int(self.u, start, q)? > 255 {
            return Ok(start);
        }
        Ok(q)
    }

    fn scan_ipv4(&self, start: usize, n: usize, strict: bool) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        let m = scan_mask(u, p, n, L_DIGIT | L_DOT, H_DIGIT | H_DOT)?;
        if m <= p || (strict && m != n) {
            return Err(());
        }
        // byte "." byte "." byte "." byte
        for i in 0..4 {
            let q = self.scan_byte(p, m)?;
            if q <= p {
                return Err(()); // Malformed IPv4 address
            }
            p = q;
            if i < 3 {
                let q = scan_char(u, p, m, b'.');
                if q <= p {
                    return Err(());
                }
                p = q;
            }
        }
        if p < m {
            return Err(());
        }
        Ok(p)
    }

    fn take_ipv4(&self, start: usize, n: usize) -> Result<usize, Fail> {
        let p = self.scan_ipv4(start, n, true)?;
        if p <= start {
            return Err(());
        }
        Ok(p)
    }

    fn parse_ipv4(&mut self, start: usize, n: usize) -> isize {
        let u = self.u;
        let Ok(scanned) = self.scan_ipv4(start, n, false) else {
            return -1;
        };
        let mut p = scanned as isize;
        if p > start as isize && (p as usize) < n && u[p as usize] != u16::from(b':') {
            p = -1;
        }
        if p > start as isize {
            self.host = Some(u[start..p as usize].to_vec());
        }
        p
    }

    fn parse_hostname(&mut self, start: usize, n: usize) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        let mut l: isize = -1;
        loop {
            let mut q = scan_mask(u, p, n, L_ALPHANUM, H_ALPHANUM)?;
            if q <= p {
                break;
            }
            l = p as isize;
            p = q;
            q = scan_mask(u, p, n, L_ALPHANUM | L_DASH, H_ALPHANUM | H_DASH)?;
            if q > p {
                if u[q - 1] == u16::from(b'-') {
                    return Err(()); // Illegal character in hostname
                }
                p = q;
            }
            q = scan_char(u, p, n, b'.');
            if q <= p {
                break;
            }
            p = q;
            if p >= n {
                break;
            }
        }
        if p < n && u[p] != u16::from(b':') {
            return Err(());
        }
        if l < 0 {
            return Err(()); // Expected hostname
        }
        let l = l as usize;
        if l > start && !mask(u[l], L_ALPHA, H_ALPHA) {
            return Err(()); // the rightmost label starts with a digit
        }
        self.host = Some(u[start..p].to_vec());
        Ok(p)
    }

    fn parse_ipv6_reference(&mut self, start: usize, n: usize) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        let mut compressed = false;
        let q = self.scan_hex_seq(p, n)?;
        if q > p as isize {
            p = q as usize;
            if at2(u, p, n, *b"::") {
                compressed = true;
                p = self.scan_hex_post(p + 2, n)?;
            } else if at(u, p, n, b':') {
                p = self.take_ipv4(p + 1, n)?;
                self.ipv6_bytes += 4;
            }
        } else if at2(u, p, n, *b"::") {
            compressed = true;
            p = self.scan_hex_post(p + 2, n)?;
        }
        if p < n {
            return Err(()); // Malformed IPv6 address
        }
        if self.ipv6_bytes > 16 {
            return Err(()); // IPv6 address too long
        }
        if !compressed && self.ipv6_bytes < 16 {
            return Err(()); // IPv6 address too short
        }
        if compressed && self.ipv6_bytes == 16 {
            return Err(()); // Malformed IPv6 address
        }
        Ok(p)
    }

    fn scan_hex_post(&mut self, start: usize, n: usize) -> Result<usize, Fail> {
        let u = self.u;
        let mut p = start;
        if p == n {
            return Ok(p);
        }
        let q = self.scan_hex_seq(p, n)?;
        if q > p as isize {
            p = q as usize;
            if at(u, p, n, b':') {
                p += 1;
                p = self.take_ipv4(p, n)?;
                self.ipv6_bytes += 4;
            }
        } else {
            p = self.take_ipv4(p, n)?;
            self.ipv6_bytes += 4;
        }
        Ok(p)
    }

    fn scan_hex_seq(&mut self, start: usize, n: usize) -> Result<isize, Fail> {
        let u = self.u;
        let mut p = start;
        let mut q = scan_mask(u, p, n, L_HEX, H_HEX)?;
        if q <= p {
            return Ok(-1);
        }
        if at(u, q, n, b'.') {
            return Ok(-1); // the start of an IPv4 address
        }
        if q > p + 4 {
            return Err(()); // hexadecimal digit sequence too long
        }
        self.ipv6_bytes += 2;
        p = q;
        while p < n {
            if !at(u, p, n, b':') {
                break;
            }
            if at(u, p + 1, n, b':') {
                break; // "::"
            }
            p += 1;
            q = scan_mask(u, p, n, L_HEX, H_HEX)?;
            if q <= p {
                return Err(()); // Expected digits for an IPv6 address
            }
            if at(u, q, n, b'.') {
                p -= 1; // the start of an IPv4 address
                break;
            }
            if q > p + 4 {
                return Err(());
            }
            self.ipv6_bytes += 2;
            p = q;
        }
        Ok(p as isize)
    }
}

/// `new java.net.URI(s).host`: `None` when it throws or the authority is a registry name.
pub(crate) fn uri_host(s: &str) -> Option<Vec<u16>> {
    let units: Vec<u16> = s.encode_utf16().collect();
    let mut parser = UriParser {
        u: &units,
        host: None,
        ipv6_bytes: 0,
    };
    match parser.parse() {
        Ok(()) => parser.host,
        Err(()) => None,
    }
}
