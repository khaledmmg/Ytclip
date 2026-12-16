//! JSON the way Android's `org.json` reads and writes it.
//!
//! v12.1 keeps its own files (the queue, the settings strings, the backup) in `org.json`, so the
//! core reads and writes them the same way: the lenient reader of `JSONTokener` (single quotes,
//! unquoted names, comments, bare `NaN`), the number types `Integer`, `Long` and `Double`, the
//! `opt*` conversions, and a writer that produces the text `toString()` and `toString(2)` produce,
//! down to `\/` and to whole numbers written without a fraction.

use std::fmt::Write as _;

use crate::port::{is_kt_ws, java_digit};

#[derive(Clone, Debug, PartialEq)]
pub enum Json {
    Null,
    Bool(bool),
    Int(i32),
    Long(i64),
    Double(f64),
    Str(String),
    Arr(Vec<Json>),
    Obj(Vec<(String, Json)>),
}

impl Default for Json {
    fn default() -> Self {
        Json::Obj(Vec::new())
    }
}

// ---- building ---------------------------------------------------------------------------------

pub fn s(v: impl Into<String>) -> Json {
    Json::Str(v.into())
}
pub fn i(v: i32) -> Json {
    Json::Int(v)
}
pub fn l(v: i64) -> Json {
    Json::Long(v)
}
pub fn b(v: bool) -> Json {
    Json::Bool(v)
}
pub fn d(v: f64) -> Json {
    Json::Double(v)
}
pub fn obj(pairs: Vec<(&str, Json)>) -> Json {
    Json::Obj(pairs.into_iter().map(|(k, v)| (k.to_string(), v)).collect())
}
pub fn arr(items: Vec<Json>) -> Json {
    Json::Arr(items)
}
pub fn strings(items: &[String]) -> Json {
    Json::Arr(items.iter().map(|x| Json::Str(x.clone())).collect())
}
pub fn opt(v: Option<String>) -> Json {
    match v {
        Some(x) => Json::Str(x),
        None => Json::Null,
    }
}

fn class_name(v: &Json) -> &'static str {
    match v {
        Json::Null => "org.json.JSONObject$1",
        Json::Bool(_) => "java.lang.Boolean",
        Json::Int(_) => "java.lang.Integer",
        Json::Long(_) => "java.lang.Long",
        Json::Double(_) => "java.lang.Double",
        Json::Str(_) => "java.lang.String",
        Json::Arr(_) => "org.json.JSONArray",
        Json::Obj(_) => "org.json.JSONObject",
    }
}

// ---- reading ----------------------------------------------------------------------------------

impl Json {
    pub fn is_obj(&self) -> bool {
        matches!(self, Json::Obj(_))
    }
    pub fn is_arr(&self) -> bool {
        matches!(self, Json::Arr(_))
    }
    /// `length()` of an array or an object; 0 for anything else.
    pub fn len(&self) -> usize {
        match self {
            Json::Arr(a) => a.len(),
            Json::Obj(p) => p.len(),
            _ => 0,
        }
    }
    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
    /// The elements of an array; nothing for anything else.
    pub fn items(&self) -> &[Json] {
        match self {
            Json::Arr(a) => a,
            _ => &[],
        }
    }
    /// The name/value pairs of an object, in the order they were added; nothing for anything else.
    pub fn pairs(&self) -> &[(String, Json)] {
        match self {
            Json::Obj(p) => p,
            _ => &[],
        }
    }
    /// The names of an object, in order.
    pub fn names(&self) -> Vec<String> {
        self.pairs().iter().map(|(k, _)| k.clone()).collect()
    }
    /// `opt(name)`: the value, or nothing when the name is not there.
    pub fn get(&self, name: &str) -> Option<&Json> {
        self.pairs().iter().find(|(k, _)| k == name).map(|(_, v)| v)
    }
    /// `opt(index)` of an array.
    pub fn at(&self, index: usize) -> Option<&Json> {
        self.items().get(index)
    }

    // `JSON.toString`, `toInteger`, `toLong`, `toDouble`, `toBoolean`.

    /// What `String.valueOf(value)` prints for a JSON value: a JSON null is the text `null`.
    pub fn to_java_string(&self) -> String {
        match self {
            Json::Str(x) => x.clone(),
            Json::Bool(x) => if *x { "true" } else { "false" }.to_string(),
            Json::Int(x) => x.to_string(),
            Json::Long(x) => x.to_string(),
            Json::Double(x) => java_double_to_string(*x),
            Json::Null => "null".to_string(),
            Json::Arr(_) | Json::Obj(_) => self.to_compact().unwrap_or_else(|_| "null".to_string()),
        }
    }
    /// `getString` on a value that is there: every value has a text.
    pub fn as_string(&self) -> Result<String, String> {
        Ok(self.to_java_string())
    }
    pub fn to_integer(&self) -> Option<i32> {
        match self {
            Json::Int(x) => Some(*x),
            Json::Long(x) => Some(*x as i32),
            Json::Double(x) => Some(*x as i32),
            Json::Str(x) => java_parse_double(x).map(|v| v as i32),
            _ => None,
        }
    }
    pub fn to_long(&self) -> Option<i64> {
        match self {
            Json::Int(x) => Some(i64::from(*x)),
            Json::Long(x) => Some(*x),
            Json::Double(x) => Some(*x as i64),
            Json::Str(x) => java_parse_double(x).map(|v| v as i64),
            _ => None,
        }
    }
    pub fn to_double(&self) -> Option<f64> {
        match self {
            Json::Int(x) => Some(f64::from(*x)),
            Json::Long(x) => Some(*x as f64),
            Json::Double(x) => Some(*x),
            Json::Str(x) => java_parse_double(x),
            _ => None,
        }
    }
    pub fn to_boolean(&self) -> Option<bool> {
        match self {
            Json::Bool(x) => Some(*x),
            Json::Str(x) if x.eq_ignore_ascii_case("true") => Some(true),
            Json::Str(x) if x.eq_ignore_ascii_case("false") => Some(false),
            _ => None,
        }
    }

    fn mismatch(&self, name: &str, required: &str) -> String {
        match self.get(name) {
            None => format!("No value for {name}"),
            Some(v) => format!(
                "Value {} at {name} of type {} cannot be converted to {required}",
                v.to_java_string(),
                class_name(v)
            ),
        }
    }
    fn idx_mismatch(&self, index: usize, required: &str) -> String {
        match self.at(index) {
            None => format!("No value at {index}"),
            Some(v) => format!(
                "Value {} at {index} of type {} cannot be converted to {required}",
                v.to_java_string(),
                class_name(v)
            ),
        }
    }

    // By name.

    pub fn opt_string(&self, name: &str, fallback: &str) -> String {
        self.get(name).map_or_else(|| fallback.to_string(), Json::to_java_string)
    }
    pub fn opt_int(&self, name: &str, fallback: i32) -> i32 {
        self.get(name).and_then(Json::to_integer).unwrap_or(fallback)
    }
    pub fn opt_long(&self, name: &str, fallback: i64) -> i64 {
        self.get(name).and_then(Json::to_long).unwrap_or(fallback)
    }
    pub fn opt_double(&self, name: &str, fallback: f64) -> f64 {
        self.get(name).and_then(Json::to_double).unwrap_or(fallback)
    }
    pub fn opt_bool(&self, name: &str, fallback: bool) -> bool {
        self.get(name).and_then(Json::to_boolean).unwrap_or(fallback)
    }
    /// `isNull(name)`: true for a missing name and for a JSON null.
    pub fn is_null(&self, name: &str) -> bool {
        matches!(self.get(name), None | Some(Json::Null))
    }
    pub fn opt_obj(&self, name: &str) -> Option<&Json> {
        self.get(name).filter(|v| v.is_obj())
    }
    pub fn opt_arr(&self, name: &str) -> Option<&Json> {
        self.get(name).filter(|v| v.is_arr())
    }
    pub fn get_bool(&self, name: &str) -> Result<bool, String> {
        self.get(name).and_then(Json::to_boolean).ok_or_else(|| self.mismatch(name, "boolean"))
    }
    pub fn get_string(&self, name: &str) -> Result<String, String> {
        match self.get(name) {
            None => Err(self.mismatch(name, "String")),
            Some(v) => Ok(v.to_java_string()),
        }
    }
    pub fn get_int(&self, name: &str) -> Result<i32, String> {
        self.get(name).and_then(Json::to_integer).ok_or_else(|| self.mismatch(name, "int"))
    }
    pub fn get_long(&self, name: &str) -> Result<i64, String> {
        self.get(name).and_then(Json::to_long).ok_or_else(|| self.mismatch(name, "long"))
    }
    pub fn get_double(&self, name: &str) -> Result<f64, String> {
        self.get(name).and_then(Json::to_double).ok_or_else(|| self.mismatch(name, "double"))
    }
    pub fn get_obj(&self, name: &str) -> Result<&Json, String> {
        self.opt_obj(name).ok_or_else(|| self.mismatch(name, "JSONObject"))
    }
    pub fn get_arr(&self, name: &str) -> Result<&Json, String> {
        self.opt_arr(name).ok_or_else(|| self.mismatch(name, "JSONArray"))
    }

    // By index.

    pub fn idx_opt_string(&self, index: usize, fallback: &str) -> String {
        self.at(index).map_or_else(|| fallback.to_string(), Json::to_java_string)
    }
    pub fn idx_opt_int(&self, index: usize, fallback: i32) -> i32 {
        self.at(index).and_then(Json::to_integer).unwrap_or(fallback)
    }
    pub fn idx_opt_long(&self, index: usize, fallback: i64) -> i64 {
        self.at(index).and_then(Json::to_long).unwrap_or(fallback)
    }
    pub fn idx_opt_double(&self, index: usize, fallback: f64) -> f64 {
        self.at(index).and_then(Json::to_double).unwrap_or(fallback)
    }
    pub fn idx_opt_bool(&self, index: usize, fallback: bool) -> bool {
        self.at(index).and_then(Json::to_boolean).unwrap_or(fallback)
    }
    pub fn idx_obj(&self, index: usize) -> Option<&Json> {
        self.at(index).filter(|v| v.is_obj())
    }
    pub fn idx_arr(&self, index: usize) -> Option<&Json> {
        self.at(index).filter(|v| v.is_arr())
    }
    pub fn idx_get_string(&self, index: usize) -> Result<String, String> {
        match self.at(index) {
            None => Err(self.idx_mismatch(index, "String")),
            Some(v) => Ok(v.to_java_string()),
        }
    }
    pub fn idx_get_obj(&self, index: usize) -> Result<&Json, String> {
        self.idx_obj(index).ok_or_else(|| self.idx_mismatch(index, "JSONObject"))
    }
    pub fn idx_get_arr(&self, index: usize) -> Result<&Json, String> {
        self.idx_arr(index).ok_or_else(|| self.idx_mismatch(index, "JSONArray"))
    }

    // ---- writing ----

    /// `toString()`: compact, no spaces.
    pub fn to_compact(&self) -> Result<String, String> {
        let mut out = String::new();
        write_value(&mut out, self, 0, None)?;
        Ok(out)
    }
    /// `toString(indentSpaces)`.
    pub fn to_indented(&self, spaces: usize) -> Result<String, String> {
        let mut out = String::new();
        write_value(&mut out, self, 0, Some(spaces))?;
        Ok(out)
    }
}

fn newline(out: &mut String, depth: usize, indent: Option<usize>) {
    if let Some(n) = indent {
        out.push('\n');
        for _ in 0..depth * n {
            out.push(' ');
        }
    }
}

fn write_value(out: &mut String, v: &Json, depth: usize, indent: Option<usize>) -> Result<(), String> {
    match v {
        Json::Obj(pairs) => {
            out.push('{');
            for (n, (name, value)) in pairs.iter().enumerate() {
                if n > 0 {
                    out.push(',');
                }
                newline(out, depth + 1, indent);
                write_string(out, name);
                out.push_str(if indent.is_some() { ": " } else { ":" });
                write_value(out, value, depth + 1, indent)?;
            }
            if !pairs.is_empty() {
                newline(out, depth, indent);
            }
            out.push('}');
        }
        Json::Arr(items) => {
            out.push('[');
            for (n, item) in items.iter().enumerate() {
                if n > 0 {
                    out.push(',');
                }
                newline(out, depth + 1, indent);
                write_value(out, item, depth + 1, indent)?;
            }
            if !items.is_empty() {
                newline(out, depth, indent);
            }
            out.push(']');
        }
        Json::Null => out.push_str("null"),
        Json::Bool(x) => out.push_str(if *x { "true" } else { "false" }),
        Json::Int(x) => {
            let _ = write!(out, "{x}");
        }
        Json::Long(x) => {
            let _ = write!(out, "{x}");
        }
        Json::Double(x) => out.push_str(&number_to_string(*x)?),
        Json::Str(x) => write_string(out, x),
    }
    Ok(())
}

/// `JSONStringer.string`: `"`, `\` and `/` are escaped, so are the control characters; a slash
/// too, which is what Android's writer does.
fn write_string(out: &mut String, value: &str) {
    out.push('"');
    for c in value.chars() {
        match c {
            '"' | '\\' | '/' => {
                out.push('\\');
                out.push(c);
            }
            '\t' => out.push_str("\\t"),
            '\u{8}' => out.push_str("\\b"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\u{c}' => out.push_str("\\f"),
            c if c <= '\u{1f}' => {
                let _ = write!(out, "\\u{:04x}", c as u32);
            }
            c => out.push(c),
        }
    }
    out.push('"');
}

/// `JSONObject.numberToString`: a whole number is written without a fraction, `-0.0` as `-0`;
/// NaN and the infinities are refused.
fn number_to_string(v: f64) -> Result<String, String> {
    if v.is_infinite() || v.is_nan() {
        return Err(format!("Forbidden numeric value: {}", java_double_to_string(v)));
    }
    if v == 0.0 && v.is_sign_negative() {
        return Ok("-0".to_string());
    }
    let whole = v as i64;
    if v == whole as f64 {
        return Ok(whole.to_string());
    }
    Ok(java_double_to_string(v))
}

/// `Double.toString`: plain digits from 0.001 up to 9999999, `d.dddEn` outside; always one digit
/// after the point at least.
pub fn java_double_to_string(v: f64) -> String {
    if v.is_nan() {
        return "NaN".to_string();
    }
    if v.is_infinite() {
        return if v > 0.0 { "Infinity" } else { "-Infinity" }.to_string();
    }
    if v == 0.0 {
        return if v.is_sign_negative() { "-0.0" } else { "0.0" }.to_string();
    }
    let negative = v < 0.0;
    // `{:e}` prints the shortest digits that round-trip: `d.ddddde<exponent>`.
    let sci = format!("{:e}", v.abs());
    let (mantissa, exponent) = sci.split_once('e').unwrap_or((sci.as_str(), "0"));
    let exp: i32 = exponent.parse().unwrap_or(0);
    let digits: String = mantissa.chars().filter(char::is_ascii_digit).collect();
    let mut out = String::new();
    if negative {
        out.push('-');
    }
    if (-3..7).contains(&exp) {
        if exp >= 0 {
            let whole = exp as usize + 1;
            if digits.len() <= whole {
                out.push_str(&digits);
                for _ in digits.len()..whole {
                    out.push('0');
                }
                out.push_str(".0");
            } else {
                out.push_str(&digits[..whole]);
                out.push('.');
                out.push_str(&digits[whole..]);
            }
        } else {
            out.push_str("0.");
            for _ in 0..(-exp - 1) {
                out.push('0');
            }
            out.push_str(&digits);
        }
    } else {
        out.push_str(&digits[..1]);
        out.push('.');
        if digits.len() > 1 {
            out.push_str(&digits[1..]);
        } else {
            out.push('0');
        }
        out.push('E');
        let _ = write!(out, "{exp}");
    }
    out
}

/// `Double.valueOf(text)`: `NaN`, `Infinity`, a decimal or a hexadecimal number with an optional
/// `f`/`d` at the end; nothing for text that is not a number.
pub fn java_parse_double(text: &str) -> Option<f64> {
    let t = text.trim_matches(|c: char| c <= ' ');
    let (negative, body) = match t.strip_prefix('-') {
        Some(rest) => (true, rest),
        None => (false, t.strip_prefix('+').unwrap_or(t)),
    };
    if body == "NaN" {
        return Some(f64::NAN);
    }
    if body == "Infinity" {
        return Some(if negative { f64::NEG_INFINITY } else { f64::INFINITY });
    }
    if body.starts_with("0x") || body.starts_with("0X") {
        return hex_float(negative, &body[2..]);
    }
    let body = body.strip_suffix(|c: char| matches!(c, 'f' | 'F' | 'd' | 'D')).unwrap_or(body);
    if !body.starts_with(|c: char| c.is_ascii_digit() || c == '.') {
        return None;
    }
    let value: f64 = body.parse().ok()?;
    Some(if negative { -value } else { value })
}

/// The part of a hexadecimal number after `0x`: hex digits with at most one point, then `p` and a
/// decimal exponent, then an optional `f`/`d`. The exponent is required.
fn hex_float(negative: bool, body: &str) -> Option<f64> {
    let at = body.find(['p', 'P'])?;
    let (mantissa, exponent) = (&body[..at], &body[at + 1..]);
    let exponent = exponent.strip_suffix(|c: char| matches!(c, 'f' | 'F' | 'd' | 'D')).unwrap_or(exponent);
    let (exp_negative, exp_digits) = match exponent.as_bytes().first().copied() {
        Some(b'-') => (true, &exponent[1..]),
        Some(b'+') => (false, &exponent[1..]),
        _ => (false, exponent),
    };
    if exp_digits.is_empty() || !exp_digits.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    // Any exponent beyond these gives zero or infinity whatever the mantissa is.
    let mut exp2: i64 = 0;
    for b in exp_digits.bytes() {
        exp2 = (exp2 * 10 + i64::from(b - b'0')).min(100_000);
    }
    if exp_negative {
        exp2 = -exp2;
    }
    let signed = |v: f64| if negative { -v } else { v };
    if exp2 > 2_200 {
        return Some(signed(f64::INFINITY));
    }
    if exp2 < -2_400 {
        return Some(signed(0.0));
    }
    let mut m: u128 = 0;
    let mut sticky = false;
    let mut seen_digit = false;
    let mut fraction = false;
    for c in mantissa.chars() {
        if c == '.' {
            if fraction {
                return None;
            }
            fraction = true;
            continue;
        }
        let digit = u128::from(c.to_digit(16)?);
        seen_digit = true;
        if m < 1u128 << 124 {
            m = (m << 4) | digit;
            if fraction {
                exp2 -= 4;
            }
        } else {
            if digit != 0 {
                sticky = true;
            }
            if !fraction {
                exp2 += 4;
            }
        }
    }
    if !seen_digit {
        return None;
    }
    if m == 0 {
        return Some(signed(0.0));
    }
    while m & 0xF == 0 {
        m >>= 4;
        exp2 += 4;
    }
    if sticky {
        m |= 1;
    }
    let bits = 128 - m.leading_zeros();
    let mut value = m;
    if bits > 53 {
        let shift = bits - 53;
        let half = 1u128 << (shift - 1);
        let rest = m & ((1u128 << shift) - 1);
        value = m >> shift;
        // The digits that were cut off are in the exponent now.
        exp2 += shift as i64;
        if rest > half || (rest == half && value & 1 == 1) {
            value += 1;
        }
    }
    Some(signed(scale2(value as f64, exp2)))
}

/// `x * 2^e`, rounded once.
fn scale2(mut x: f64, mut e: i64) -> f64 {
    while e > 1_000 {
        x *= f64::from_bits((1_023u64 + 1_000) << 52);
        e -= 1_000;
    }
    while e < -1_000 {
        x *= f64::from_bits((1_023u64 - 1_000) << 52);
        e += 1_000;
    }
    x * f64::from_bits(((1_023 + e) as u64) << 52)
}

// ---- parsing ----------------------------------------------------------------------------------

/// `new JSONTokener(text).nextValue()`.
pub fn parse(text: &str) -> Result<Json, String> {
    Tokener::new(text).next_value()
}

/// `new JSONObject(text)`.
pub fn parse_object(text: &str) -> Result<Json, String> {
    let v = parse(text)?;
    if v.is_obj() {
        Ok(v)
    } else {
        Err(format!(
            "Value {} of type {} cannot be converted to JSONObject",
            v.to_java_string(),
            class_name(&v)
        ))
    }
}

/// `new JSONArray(text)`.
pub fn parse_array(text: &str) -> Result<Json, String> {
    let v = parse(text)?;
    if v.is_arr() {
        Ok(v)
    } else {
        Err(format!(
            "Value {} of type {} cannot be converted to JSONArray",
            v.to_java_string(),
            class_name(&v)
        ))
    }
}

fn find(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || haystack.len() < needle.len() {
        return None;
    }
    (0..=haystack.len() - needle.len()).find(|&at| &haystack[at..at + needle.len()] == needle)
}

fn text_of(bytes: &[u8]) -> String {
    String::from_utf8_lossy(bytes).into_owned()
}

/// `Integer.parseInt(hex, 16)` narrowed to a `char`: a sign is allowed, the value wraps to 16 bits.
fn parse_hex4(hex: &str) -> Option<u16> {
    let (negative, digits) = match hex.as_bytes().first().copied() {
        Some(b'-') => (true, &hex[1..]),
        Some(b'+') => (false, &hex[1..]),
        _ => (false, hex),
    };
    if digits.is_empty() {
        return None;
    }
    let mut value: i64 = 0;
    for c in digits.chars() {
        value = value.checked_mul(16)?.checked_add(i64::from(c.to_digit(16)?))?;
    }
    let value = if negative { -value } else { value };
    Some((value & 0xFFFF) as u16)
}

/// The deepest nesting the reader follows. `JSONTokener` recurses without a limit and dies of a
/// stack overflow on a file that is nested thousands of times; a number keeps a damaged `queue.json`
/// or an imported settings file from taking the process down.
const MAX_DEPTH: usize = 200;

struct Tokener<'a> {
    s: &'a [u8],
    pos: usize,
    depth: usize,
}

impl<'a> Tokener<'a> {
    fn new(text: &'a str) -> Self {
        // An optional byte order mark is consumed.
        let text = text.strip_prefix('\u{feff}').unwrap_or(text);
        Tokener { s: text.as_bytes(), pos: 0, depth: 0 }
    }

    /// The next character that is not whitespace or a comment; `-1` at the end.
    fn next_clean(&mut self) -> Result<Option<u8>, String> {
        while self.pos < self.s.len() {
            let c = self.s[self.pos];
            self.pos += 1;
            match c {
                b'\t' | b' ' | b'\n' | b'\r' => continue,
                b'/' => {
                    if self.pos == self.s.len() {
                        return Ok(Some(c));
                    }
                    match self.s[self.pos] {
                        b'*' => {
                            self.pos += 1;
                            let end = find(&self.s[self.pos..], b"*/")
                                .ok_or_else(|| "Unterminated comment".to_string())?;
                            self.pos += end + 2;
                            continue;
                        }
                        b'/' => {
                            self.pos += 1;
                            self.skip_to_end_of_line();
                            continue;
                        }
                        _ => return Ok(Some(c)),
                    }
                }
                b'#' => {
                    self.skip_to_end_of_line();
                    continue;
                }
                _ => return Ok(Some(c)),
            }
        }
        Ok(None)
    }

    fn skip_to_end_of_line(&mut self) {
        while self.pos < self.s.len() {
            let c = self.s[self.pos];
            self.pos += 1;
            if c == b'\r' || c == b'\n' {
                break;
            }
        }
    }

    fn next_value(&mut self) -> Result<Json, String> {
        match self.next_clean()? {
            None => Err("End of input".to_string()),
            Some(b'{') => self.nested(Self::read_object),
            Some(b'[') => self.nested(Self::read_array),
            Some(quote @ (b'\'' | b'"')) => Ok(Json::Str(self.next_string(quote)?)),
            Some(_) => {
                self.pos -= 1;
                self.read_literal()
            }
        }
    }

    /// One level of an object or an array, as deep as [MAX_DEPTH] allows.
    fn nested(&mut self, read: fn(&mut Self) -> Result<Json, String>) -> Result<Json, String> {
        if self.depth >= MAX_DEPTH {
            return Err("Nesting too deep".to_string());
        }
        self.depth += 1;
        let result = read(self);
        self.depth -= 1;
        result
    }

    fn next_string(&mut self, quote: u8) -> Result<String, String> {
        let mut units: Vec<u16> = Vec::new();
        let mut start = self.pos;
        while self.pos < self.s.len() {
            let c = self.s[self.pos];
            self.pos += 1;
            if c == quote {
                units.extend(text_of(&self.s[start..self.pos - 1]).encode_utf16());
                return Ok(decode_utf16(units));
            }
            if c == b'\\' {
                if self.pos == self.s.len() {
                    return Err("Unterminated escape sequence".to_string());
                }
                units.extend(text_of(&self.s[start..self.pos - 1]).encode_utf16());
                self.read_escape(&mut units)?;
                start = self.pos;
            }
        }
        Err("Unterminated string".to_string())
    }

    fn read_escape(&mut self, units: &mut Vec<u16>) -> Result<(), String> {
        let escaped = self.s[self.pos];
        self.pos += 1;
        match escaped {
            b'u' => {
                if self.pos + 4 > self.s.len() {
                    return Err("Unterminated escape sequence".to_string());
                }
                let hex = self.s.get(self.pos..self.pos + 4).map(text_of).unwrap_or_default();
                self.pos += 4;
                let unit = parse_hex4(&hex).ok_or_else(|| format!("Invalid escape sequence: {hex}"))?;
                units.push(unit);
            }
            b't' => units.push(0x09),
            b'b' => units.push(0x08),
            b'n' => units.push(0x0A),
            b'r' => units.push(0x0D),
            b'f' => units.push(0x0C),
            other => units.push(u16::from(other)),
        }
        Ok(())
    }

    fn read_literal(&mut self) -> Result<Json, String> {
        let start = self.pos;
        while self.pos < self.s.len() {
            let c = self.s[self.pos];
            if c == b'\r' || c == b'\n' || b"{}[]/\\:,=;# \t\x0c".contains(&c) {
                break;
            }
            self.pos += 1;
        }
        let literal = text_of(&self.s[start..self.pos]);
        if literal.is_empty() {
            return Err("Expected literal value".to_string());
        }
        if literal.eq_ignore_ascii_case("null") {
            return Ok(Json::Null);
        }
        if literal.eq_ignore_ascii_case("true") {
            return Ok(Json::Bool(true));
        }
        if literal.eq_ignore_ascii_case("false") {
            return Ok(Json::Bool(false));
        }
        if !literal.contains('.') {
            let (number, base) = if let Some(rest) = literal.strip_prefix("0x").or_else(|| literal.strip_prefix("0X")) {
                (rest, 16)
            } else if literal.starts_with('0') && literal.len() > 1 {
                (&literal[1..], 8)
            } else {
                (literal.as_str(), 10)
            };
            if let Ok(value) = i64::from_str_radix(number, base) {
                return Ok(if value <= i64::from(i32::MAX) && value >= i64::from(i32::MIN) {
                    Json::Int(value as i32)
                } else {
                    Json::Long(value)
                });
            }
        }
        match java_parse_double(&literal) {
            Some(value) => Ok(Json::Double(value)),
            None => Ok(Json::Str(literal)),
        }
    }

    fn read_object(&mut self) -> Result<Json, String> {
        let mut pairs: Vec<(String, Json)> = Vec::new();
        match self.next_clean()? {
            Some(b'}') => return Ok(Json::Obj(pairs)),
            Some(_) => self.pos -= 1,
            None => {}
        }
        loop {
            let name = match self.next_value()? {
                Json::Str(name) => name,
                other => {
                    return Err(format!(
                        "Names must be strings, but {} is of type {}",
                        other.to_java_string(),
                        class_name(&other)
                    ));
                }
            };
            match self.next_clean()? {
                Some(b':') | Some(b'=') => {}
                _ => return Err(format!("Expected ':' after {name}")),
            }
            if self.pos < self.s.len() && self.s[self.pos] == b'>' {
                self.pos += 1;
            }
            let value = self.next_value()?;
            if let Some(slot) = pairs.iter_mut().find(|pair| pair.0 == name) {
                slot.1 = value;
            } else {
                pairs.push((name, value));
            }
            match self.next_clean()? {
                Some(b'}') => return Ok(Json::Obj(pairs)),
                Some(b';') | Some(b',') => continue,
                _ => return Err("Unterminated object".to_string()),
            }
        }
    }

    fn read_array(&mut self) -> Result<Json, String> {
        let mut values: Vec<Json> = Vec::new();
        let mut has_trailing_separator = false;
        loop {
            match self.next_clean()? {
                None => return Err("Unterminated array".to_string()),
                Some(b']') => {
                    if has_trailing_separator {
                        values.push(Json::Null);
                    }
                    return Ok(Json::Arr(values));
                }
                Some(b',') | Some(b';') => {
                    // A separator without a value first means null.
                    values.push(Json::Null);
                    has_trailing_separator = true;
                    continue;
                }
                Some(_) => self.pos -= 1,
            }
            values.push(self.next_value()?);
            match self.next_clean()? {
                Some(b']') => return Ok(Json::Arr(values)),
                Some(b',') | Some(b';') => {
                    has_trailing_separator = true;
                    continue;
                }
                _ => return Err("Unterminated array".to_string()),
            }
        }
    }
}

/// UTF-16 units as text; a lone surrogate becomes U+FFFD.
fn decode_utf16(units: Vec<u16>) -> String {
    char::decode_utf16(units).map(|r| r.unwrap_or('\u{fffd}')).collect()
}

// ---- text -------------------------------------------------------------------------------------

/// `String.lines()`: split at `\r\n`, `\n` and `\r`; an empty text is one empty line.
pub fn lines(text: &str) -> Vec<&str> {
    let bytes = text.as_bytes();
    let mut out: Vec<&str> = Vec::new();
    let mut start = 0;
    let mut at = 0;
    while at < bytes.len() {
        match bytes[at] {
            b'\r' => {
                out.push(&text[start..at]);
                at += if at + 1 < bytes.len() && bytes[at + 1] == b'\n' { 2 } else { 1 };
                start = at;
            }
            b'\n' => {
                out.push(&text[start..at]);
                at += 1;
                start = at;
            }
            _ => at += 1,
        }
    }
    out.push(&text[start..]);
    out
}

/// `String.isBlank()`.
pub fn is_blank(text: &str) -> bool {
    text.chars().all(is_kt_ws)
}

/// `String.take(n)`: the first `n` UTF-16 units. A character that would be cut in half is left out.
pub fn take_utf16(text: &str, n: usize) -> String {
    let mut out = String::new();
    let mut used = 0;
    for c in text.chars() {
        let width = c.len_utf16();
        if used + width > n {
            break;
        }
        used += width;
        out.push(c);
    }
    out
}

/// `String.takeLast(n)`: the last `n` UTF-16 units. A character that would be cut in half is left out.
pub fn take_last_utf16(text: &str, n: usize) -> String {
    let mut out: Vec<char> = Vec::new();
    let mut used = 0;
    for c in text.chars().rev() {
        let width = c.len_utf16();
        if used + width > n {
            break;
        }
        used += width;
        out.push(c);
    }
    out.reverse();
    out.into_iter().collect()
}

/// `Character.toUpperCase(char)`: the one-to-one upper case mapping. A character whose upper case
/// takes several characters has none and stays as it is.
fn java_upper(c: char) -> char {
    let mut mapping = c.to_uppercase();
    let first = mapping.next().unwrap_or(c);
    if mapping.next().is_none() {
        first
    } else {
        c
    }
}

/// `Character.toLowerCase(char)`: the one-to-one lower case mapping. A character whose lower case
/// takes several characters has none and stays as it is.
fn java_lower(c: char) -> char {
    // The simple mapping of the capital I with a dot is one character; the full mapping adds a
    // combining dot.
    if c == '\u{130}' {
        return 'i';
    }
    let mut mapping = c.to_lowercase();
    let first = mapping.next().unwrap_or(c);
    if mapping.next().is_none() {
        first
    } else {
        c
    }
}

/// `a.equals(b, ignoreCase = true)`: the characters are compared as they are, then by their upper
/// case, then by the lower case of that.
pub fn eq_ignore_case(a: &str, b: &str) -> bool {
    let mut x = a.chars();
    let mut y = b.chars();
    loop {
        match (x.next(), y.next()) {
            (None, None) => return true,
            (Some(p), Some(q)) => {
                if p != q {
                    let up = java_upper(p);
                    let uq = java_upper(q);
                    if up != uq && java_lower(up) != java_lower(uq) {
                        return false;
                    }
                }
            }
            _ => return false,
        }
    }
}

/// `String.toIntOrNull()`: a sign and digits of any script, nothing else; null when a character is
/// not a digit or the value does not fit an `Int`.
pub fn int_or_null(text: &str) -> Option<i32> {
    let first = text.chars().next()?;
    let (negative, digits) = match first {
        '-' => (true, &text[1..]),
        '+' => (false, &text[1..]),
        _ => (false, text),
    };
    if digits.is_empty() {
        return None;
    }
    let limit: i64 = if negative { 2_147_483_648 } else { 2_147_483_647 };
    let mut result: i64 = 0;
    for c in digits.chars() {
        result = result.checked_mul(10)?.checked_add(i64::from(java_digit(c)?))?;
        if result > limit {
            return None;
        }
    }
    Some(if negative { (-result) as i32 } else { result as i32 })
}

/// `String.format(template, args)` for the `%1$s`, `%2$s` … of the app's message strings. `%%` is a
/// percent sign; anything else is copied as it is.
pub fn format_template(template: &str, args: &[String]) -> String {
    let mut out = String::new();
    let mut chars = template.chars().peekable();
    while let Some(c) = chars.next() {
        if c != '%' {
            out.push(c);
            continue;
        }
        let mut digits = String::new();
        while let Some(d) = chars.peek().copied() {
            if d.is_ascii_digit() {
                digits.push(d);
                chars.next();
            } else {
                break;
            }
        }
        match chars.next() {
            Some('%') if digits.is_empty() => out.push('%'),
            Some('$') => match chars.next() {
                Some('s') => {
                    let index = digits.parse::<usize>().unwrap_or(0);
                    if index >= 1 && index <= args.len() {
                        out.push_str(&args[index - 1]);
                    }
                }
                other => {
                    out.push('%');
                    out.push_str(&digits);
                    out.push('$');
                    if let Some(o) = other {
                        out.push(o);
                    }
                }
            },
            other => {
                out.push('%');
                out.push_str(&digits);
                if let Some(o) = other {
                    out.push(o);
                }
            }
        }
    }
    out
}

/// `msgOf(e, fallback)`: the last line with `ERROR`, else the first line, else the fallback;
/// at most 180 characters.
pub fn msg_of(message: &str, fallback: &str) -> String {
    let ls: Vec<&str> = lines(message).into_iter().filter(|line| !is_blank(line)).collect();
    let picked = ls
        .iter()
        .rev()
        .find(|line| line.contains("ERROR"))
        .copied()
        .or_else(|| ls.first().copied())
        .unwrap_or(fallback);
    take_utf16(picked, 180)
}

/// `String.hashCode()`.
pub fn java_hash_code(text: &str) -> i32 {
    let mut hash: i32 = 0;
    for unit in text.encode_utf16() {
        hash = hash.wrapping_mul(31).wrapping_add(i32::from(unit));
    }
    hash
}

// ---- paths ------------------------------------------------------------------------------------

/// What `new File(path)` stores: no doubled separators, no separator at the end (the root stays).
pub fn normalize_path(path: &str) -> String {
    if path.is_empty() {
        return String::new();
    }
    let mut out = String::with_capacity(path.len());
    let mut last_slash = false;
    for c in path.chars() {
        if c == '/' {
            if !last_slash {
                out.push(c);
            }
            last_slash = true;
        } else {
            out.push(c);
            last_slash = false;
        }
    }
    if out.len() > 1 && out.ends_with('/') {
        out.pop();
    }
    out
}

/// `File(path).name`.
pub fn file_name(path: &str) -> String {
    let p = normalize_path(path);
    match p.rfind('/') {
        Some(at) => p[at + 1..].to_string(),
        None => p,
    }
}

/// `File(path).parentFile?.absolutePath`, with `cwd` as `user.dir`. The parent of `/abc` is the
/// root, the parent of `/` and of a name without a separator is none.
pub fn file_parent_abs(path: &str, cwd: &str) -> Option<String> {
    let p = normalize_path(path);
    let prefix = usize::from(p.starts_with('/'));
    let parent = match p.rfind('/') {
        None => return None,
        Some(index) if index < prefix => {
            if prefix > 0 && p.len() > prefix {
                &p[..prefix]
            } else {
                return None;
            }
        }
        Some(index) => &p[..index],
    };
    if parent.starts_with('/') {
        Some(normalize_path(parent))
    } else {
        Some(normalize_path(&format!("{}/{}", normalize_path(cwd), parent)))
    }
}

/// `File(parent, name).absolutePath`.
pub fn join_path(parent: &str, name: &str) -> String {
    normalize_path(&format!("{parent}/{name}"))
}

/// `File(name).extension`: what follows the last dot, nothing without a dot or with the dot last.
pub fn file_extension(name: &str) -> String {
    match name.rfind('.') {
        None => String::new(),
        Some(at) if at == name.len() - 1 => String::new(),
        Some(at) => name[at + 1..].to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn writes_the_text_of_android() {
        let v = obj(vec![
            ("a", i(1)),
            ("b", d(-1.0)),
            ("c", d(37.5)),
            ("d", s("a/b\"c\n\u{1}")),
            ("e", Json::Null),
            ("f", arr(vec![i(1), d(2.0)])),
            ("g", obj(vec![])),
        ]);
        assert_eq!(
            v.to_compact().unwrap(),
            "{\"a\":1,\"b\":-1,\"c\":37.5,\"d\":\"a\\/b\\\"c\\n\\u0001\",\"e\":null,\"f\":[1,2],\"g\":{}}"
        );
    }

    #[test]
    fn indents_like_to_string_2() {
        let v = obj(vec![
            ("app", s("YtClip")),
            ("format", i(1)),
            ("prefs", obj(vec![("k", obj(vec![("t", s("b")), ("v", b(true))]))])),
            ("set", arr(vec![s("x"), s("y")])),
            ("none", arr(vec![])),
        ]);
        assert_eq!(
            v.to_indented(2).unwrap(),
            "{\n  \"app\": \"YtClip\",\n  \"format\": 1,\n  \"prefs\": {\n    \"k\": {\n      \"t\": \"b\",\n      \"v\": true\n    }\n  },\n  \"set\": [\n    \"x\",\n    \"y\"\n  ],\n  \"none\": []\n}"
        );
    }

    #[test]
    fn refuses_nan_and_infinity() {
        assert!(obj(vec![("x", d(f64::NAN))]).to_compact().is_err());
        assert!(obj(vec![("x", d(f64::INFINITY))]).to_compact().is_err());
        assert_eq!(number_to_string(-0.0).unwrap(), "-0");
        assert_eq!(number_to_string(1.0).unwrap(), "1");
        assert_eq!(number_to_string(1.5).unwrap(), "1.5");
        assert_eq!(number_to_string(1e300).unwrap(), "1.0E300");
    }

    #[test]
    fn prints_doubles_like_java() {
        assert_eq!(java_double_to_string(0.0), "0.0");
        assert_eq!(java_double_to_string(-0.0), "-0.0");
        assert_eq!(java_double_to_string(1.0), "1.0");
        assert_eq!(java_double_to_string(1234.5), "1234.5");
        assert_eq!(java_double_to_string(0.001), "0.001");
        assert_eq!(java_double_to_string(0.0001), "1.0E-4");
        assert_eq!(java_double_to_string(9_999_999.0), "9999999.0");
        assert_eq!(java_double_to_string(1e7), "1.0E7");
        assert_eq!(java_double_to_string(-12.25), "-12.25");
        assert_eq!(java_double_to_string(f64::from(0.1f32)), "0.10000000149011612");
        assert_eq!(java_double_to_string(f64::NAN), "NaN");
    }

    #[test]
    fn reads_what_the_tokener_reads() {
        let v = parse("{a: 1, 'b': [1, 2.5, true, null, x], /* c */ \"d\": \"\\u0041\\ud83d\\ude00\\/\"}").unwrap();
        assert_eq!(v.opt_int("a", 0), 1);
        let list = v.get_arr("b").unwrap();
        assert_eq!(list.len(), 5);
        assert_eq!(list.at(1), Some(&Json::Double(2.5)));
        assert_eq!(list.at(2), Some(&Json::Bool(true)));
        assert_eq!(list.at(3), Some(&Json::Null));
        assert_eq!(list.at(4), Some(&Json::Str("x".to_string())));
        assert_eq!(v.opt_string("d", ""), "A\u{1f600}/");
        assert!(parse("{\"n\": NaN}").unwrap().opt_double("n", 0.0).is_nan());
        assert_eq!(parse("{\"n\": Infinity}").unwrap().opt_double("n", 0.0), f64::INFINITY);
        assert_eq!(parse("{\"n\": 012}").unwrap().opt_int("n", 0), 10);
        assert_eq!(parse("{\"n\": 3000000000}").unwrap().get("n"), Some(&Json::Long(3_000_000_000)));
        assert_eq!(parse("[1,]").unwrap().len(), 2);
        assert!(parse("{\"a\":1,}").is_err());
        assert!(parse_object("[1]").is_err());
        assert_eq!(parse(&"[".repeat(500)).unwrap_err(), "Nesting too deep");
        let deep = "[".repeat(150) + &"]".repeat(150);
        assert!(parse(&deep).is_ok());
        assert_eq!(parse(" { \"a\" : 1 } ").unwrap().names(), vec!["a".to_string()]);
    }

    #[test]
    fn converts_like_opt() {
        let v = parse("{\"s\":\"12\",\"f\":\"1.5\",\"t\":\"TRUE\",\"n\":null,\"b\":true,\"x\":5,\"d\":2.9}").unwrap();
        assert_eq!(v.opt_int("s", 0), 12);
        assert_eq!(v.opt_int("f", 0), 1);
        assert_eq!(v.opt_double("f", 0.0), 1.5);
        assert_eq!(v.opt_bool("t", false), true);
        assert_eq!(v.opt_bool("b", false), true);
        assert_eq!(v.opt_string("n", "x"), "null");
        assert_eq!(v.opt_string("missing", "x"), "x");
        assert_eq!(v.opt_int("n", 7), 7);
        assert_eq!(v.opt_int("d", 0), 2);
        assert_eq!(v.opt_string("x", ""), "5");
        assert_eq!(v.opt_double("b", 1.0), 1.0);
        assert!(v.is_null("n"));
        assert!(v.is_null("missing"));
        assert!(v.get_bool("s").is_err());
        assert_eq!(v.get_string("x").unwrap(), "5");
        assert!(v.get_int("b").is_err());
        assert!(v.get_obj("s").is_err());
    }

    #[test]
    fn text_helpers() {
        assert_eq!(lines("a\r\nb\nc\rd"), vec!["a", "b", "c", "d"]);
        assert_eq!(lines(""), vec![""]);
        assert_eq!(take_utf16("abcdef", 3), "abc");
        assert_eq!(take_last_utf16("abcdef", 3), "def");
        assert_eq!(take_last_utf16("a\u{1f600}b", 2), "b");
        assert_eq!(take_last_utf16("a\u{1f600}b", 3), "\u{1f600}b");
        assert!(eq_ignore_case("Straße", "STRAßE"));
        assert!(!eq_ignore_case("a", "ab"));
        assert!(!eq_ignore_case("ß", "s"));
        assert!(eq_ignore_case("ı", "I"));
        assert!(eq_ignore_case("İ", "i"));
        assert!(eq_ignore_case("ẞ", "ß"));
        assert_eq!(java_parse_double("0x1p4"), Some(16.0));
        assert_eq!(java_parse_double("-0x1.8p1"), Some(-3.0));
        assert_eq!(java_parse_double("0x1.fffffffffffffp1023"), Some(f64::MAX));
        assert_eq!(java_parse_double("0x1p-1074"), Some(5e-324));
        assert_eq!(java_parse_double("0x1p-1075"), Some(0.0));
        assert_eq!(java_parse_double("0x1.0000000000001p0"), Some(1.0 + f64::EPSILON));
        assert_eq!(java_parse_double("0x1.00000000000008p0"), Some(1.0));
        assert_eq!(java_parse_double("0x1.00000000000018p0"), Some(1.0 + 2.0 * f64::EPSILON));
        assert_eq!(java_parse_double("0x1p5000"), Some(f64::INFINITY));
        assert_eq!(java_parse_double("0x1"), None);
        assert_eq!(java_parse_double("0x1p"), None);
        assert_eq!(java_parse_double("0x1f"), None);
        assert_eq!(java_parse_double("1.5d"), Some(1.5));
        assert_eq!(java_parse_double(" 2 "), Some(2.0));
        assert_eq!(java_parse_double("1e"), None);
        assert_eq!(java_parse_double(""), None);
        assert_eq!(int_or_null("213"), Some(213));
        assert_eq!(int_or_null("-7"), Some(-7));
        assert_eq!(int_or_null("1e5"), None);
        assert_eq!(int_or_null("2147483648"), None);
        assert_eq!(int_or_null(""), None);
        assert_eq!(format_template("Attempt %1$s: %2$s", &["2".to_string(), "x".to_string()]), "Attempt 2: x");
        assert_eq!(format_template("100%% %1$s", &["a".to_string()]), "100% a");
        assert_eq!(msg_of("one\nERROR two\nthree", "f"), "ERROR two");
        assert_eq!(msg_of("  \nfirst\nsecond", "f"), "first");
        assert_eq!(msg_of("", "fallback"), "fallback");
        assert_eq!(java_hash_code(""), 0);
        assert_eq!(java_hash_code("a"), 97);
        assert_eq!(java_hash_code("polygenelubricants"), -2147483648);
    }

    #[test]
    fn paths_of_java_io_file() {
        assert_eq!(normalize_path("a//b/"), "a/b");
        assert_eq!(normalize_path("/"), "/");
        assert_eq!(file_name("/a/b/c"), "c");
        assert_eq!(file_name("/a/b/"), "b");
        assert_eq!(file_name(""), "");
        assert_eq!(file_name("/"), "");
        assert_eq!(file_parent_abs("/a/b/c", "/data"), Some("/a/b".to_string()));
        assert_eq!(file_parent_abs("/abc", "/data/app"), Some("/".to_string()));
        assert_eq!(file_parent_abs("/", "/data/app"), None);
        assert_eq!(file_parent_abs("a/b", "/data/app"), Some("/data/app/a".to_string()));
        assert_eq!(file_parent_abs("abc", "/data/app"), None);
        assert_eq!(join_path("/a/b", "c"), "/a/b/c");
        assert_eq!(file_extension("a.b.mp4"), "mp4");
        assert_eq!(file_extension("a."), "");
        assert_eq!(file_extension("a"), "");
    }
}
