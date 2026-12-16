#!/usr/bin/env python3
"""Writes the app's string resources from the tables in tools/strings/.

    python3 tools/gen_strings.py            # write values/strings.xml and values-<language>/strings.xml
    python3 tools/gen_strings.py --check    # only report whether the files are up to date (used in CI)

Tables (tab-separated, one entry per line, plain text):

    tools/strings/strings.tsv   name   English   Arabic   Chinese   Hindi   Spanish   French   Bengali
                                       Portuguese   Russian   Urdu   (an empty column = not translated)
    tools/strings/arrays.tsv    array  English   Arabic   Chinese   Hindi   Spanish   French   Bengali
                                       Portuguese   Russian   Urdu

The script escapes the values for Android (& < > ' " and a literal %), checks that every language uses the
same %1$s placeholders as the English text, and checks that every reference in the sources exists: R.string
and @string in Kotlin and XML, self.s("name") and self.f("name", …) in the Rust core. Edit the tables, not
the XML files. Write \\n for a line break inside a value.

A literal percent is doubled for Android, so a string that contains one has to be read with
getString(id, args...) (String.format turns %% back into %).
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
JAVA = ROOT / "app/src/main/java"
TABLES = ROOT / "tools/strings"

NAME = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
# Android refuses these as resource names ("... is not a valid resource name (reserved Java keyword)").
JAVA_KEYWORDS = set("""
    abstract assert boolean break byte case catch char class const continue default do double else enum extends
    final finally float for goto if implements import instanceof int interface long native new package private
    protected public return short static strictfp super switch synchronized this throw throws transient try void
    volatile while true false null _
""".split())
PLACEHOLDER = re.compile(r"%(\d+)\$s")
LONE_PERCENT = re.compile(r"%(?!%)(?!\d+\$s)")
KOTLIN_REFERENCE = re.compile(r"R\.string\.([A-Za-z0-9_]+)")
XML_REFERENCE = re.compile(r"@string/([A-Za-z0-9_]+)")
# The Rust core shows its texts by name: `self.s("name")` and `self.f("name", arguments)`.
RUST_REFERENCE = re.compile(r'self\.s\("([A-Za-z0-9_]+)"\)|self\.f\("([A-Za-z0-9_]+)",')

# The languages, in the order of the columns after English: (column heading, Android resource folder).
LANGUAGES = [
    ("Arabic", "values-ar"),
    ("Chinese", "values-zh"),
    ("Hindi", "values-hi"),
    ("Spanish", "values-es"),
    ("French", "values-fr"),
    ("Bengali", "values-bn"),
    ("Portuguese", "values-pt"),
    ("Russian", "values-ru"),
    ("Urdu", "values-ur"),
]
COLUMNS = 2 + len(LANGUAGES)


def fail(message):
    sys.exit("gen_strings: " + message)


def check_name(path, number, name):
    if not NAME.match(name):
        fail("%s:%d: bad resource name %r" % (path.name, number, name))
    if name in JAVA_KEYWORDS:
        fail("%s:%d: %s is a Java keyword, which Android refuses as a resource name" % (path.name, number, name))


def read_table(path, arrays=False):
    """Returns {name: [English, translation, ...]}: one list per language column.
    The strings table has one line per name. The arrays table repeats the array name on every item line, so
    there it returns {array name: [[English, translation, ...], ...]}."""
    entries = {}
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        columns = line.split("\t")
        if len(columns) != COLUMNS:
            fail("%s:%d: expected %d tab-separated columns, found %d" % (path.name, number, COLUMNS, len(columns)))
        name, english = columns[0], columns[1]
        check_name(path, number, name)
        if not arrays and name in entries:
            fail("%s:%d: duplicate entry %s" % (path.name, number, name))
        if not english:
            fail("%s:%d: no English text for %s" % (path.name, number, name))
        check_value(path, number, name, english)
        for heading, text in zip([language for language, _ in LANGUAGES], columns[2:]):
            if not text:
                continue
            check_value(path, number, name, text)
            if sorted(PLACEHOLDER.findall(english)) != sorted(PLACEHOLDER.findall(text)):
                fail("%s:%d: %s uses different placeholders in English and %s" % (path.name, number, name, heading))
        if arrays:
            entries.setdefault(name, []).append(columns[1:])
        else:
            entries[name] = columns[1:]
    return entries


def check_value(path, number, name, value):
    if value != value.strip():
        fail("%s:%d: %s has leading or trailing spaces, which Android would drop" % (path.name, number, name))
    if "\t" in value or "\n" in value or "\r" in value:
        fail("%s:%d: %s contains a tab or a real line break (write \\n instead)" % (path.name, number, name))
    if value[0] in "@?":
        fail("%s:%d: %s starts with %s, which Android reads as a resource reference" % (path.name, number, name, value[0]))


def escape(value):
    value = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    value = value.replace("'", "\\'").replace('"', '\\"')
    return LONE_PERCENT.sub("%%", value)


def referenced_names():
    names = set()
    for path in JAVA.rglob("*.kt"):
        names |= set(KOTLIN_REFERENCE.findall(path.read_text(encoding="utf-8")))
    for path in RES.rglob("*.xml"):
        names |= set(XML_REFERENCE.findall(path.read_text(encoding="utf-8")))
    for path in (ROOT / "rust/ytclip-engine/src").rglob("*.rs"):
        names |= {name for found in RUST_REFERENCE.findall(path.read_text(encoding="utf-8")) for name in found if name}
    names |= set(XML_REFERENCE.findall((ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")))
    return names


def render(heading, strings, arrays):
    """heading is "Default" or a language name; an entry without a translation in that language is left out
    (Android then falls back to the English text)."""
    out = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- %s strings. Generated by tools/gen_strings.py from tools/strings/*.tsv: do not edit by hand. -->" % heading,
        "<resources>",
    ]
    index = -1 if heading == "Default" else [language for language, _ in LANGUAGES].index(heading)
    for name in sorted(strings):
        texts = strings[name]
        translated = any(texts[1:])
        if not translated:
            if heading == "Default":
                out.append('    <string name="%s" translatable="false">%s</string>' % (name, escape(texts[0])))
            continue
        text = texts[0] if index < 0 else texts[1 + index]
        if not text:
            continue
        out.append('    <string name="%s">%s</string>' % (name, escape(text)))
    for name, items in arrays.items():
        out.append('    <string-array name="%s">' % name)
        for texts in items:
            text = texts[0] if index < 0 else texts[1 + index]
            out.append("        <item>%s</item>" % escape(text if text else texts[0]))
        out.append("    </string-array>")
    out.append("</resources>")
    return "\n".join(out) + "\n"


def main():
    strings = read_table(TABLES / "strings.tsv")
    arrays = read_table(TABLES / "arrays.tsv", arrays=True)
    missing = sorted(referenced_names() - set(strings))
    if missing:
        fail("referenced by the sources but missing from strings.tsv: %s" % ", ".join(missing))
    unused = sorted(set(strings) - referenced_names() - {"app_name"})
    if unused:
        print("gen_strings: warning: defined but never referenced: %s" % ", ".join(unused))
    files = {RES / "values/strings.xml": render("Default", strings, arrays)}
    for heading, folder in LANGUAGES:
        files[RES / folder / "strings.xml"] = render(heading, strings, arrays)
    if "--check" in sys.argv[1:]:
        stale = [str(path.relative_to(ROOT)) for path, text in files.items() if path.read_text(encoding="utf-8") != text]
        if stale:
            fail("out of date, run python3 tools/gen_strings.py: %s" % ", ".join(stale))
        print("gen_strings: %d strings + %d arrays in %d languages are up to date" % (len(strings), len(arrays), len(LANGUAGES) + 1))
        return
    for path, text in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    print("gen_strings: wrote %d strings + %d arrays in %d languages" % (len(strings), len(arrays), len(LANGUAGES) + 1))


main()
