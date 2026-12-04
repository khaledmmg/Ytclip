#!/usr/bin/env python3
"""Writes the app's string resources from the tables in tools/strings/.

    python3 tools/gen_strings.py            # write values/strings.xml and values-ar/strings.xml
    python3 tools/gen_strings.py --check    # only report whether the files are up to date (used in CI)

Tables (tab-separated, one entry per line, plain text):

    tools/strings/strings.tsv   name    English   Arabic   (an empty Arabic column = not translated)
    tools/strings/arrays.tsv    array   English   Arabic

The script escapes the values for Android (& < > ' " and a literal %), checks that both languages use the
same %1$s placeholders, and checks that every R.string / @string reference in the sources exists. Edit the
tables, not the XML files. Write \\n for a line break inside a value.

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


def fail(message):
    sys.exit("gen_strings: " + message)


def check_name(path, number, name):
    if not NAME.match(name):
        fail("%s:%d: bad resource name %r" % (path.name, number, name))
    if name in JAVA_KEYWORDS:
        fail("%s:%d: %s is a Java keyword, which Android refuses as a resource name" % (path.name, number, name))


def read_strings():
    path = TABLES / "strings.tsv"
    strings = {}
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        columns = line.split("\t")
        if len(columns) != 3:
            fail("%s:%d: expected 3 tab-separated columns, found %d" % (path.name, number, len(columns)))
        name, english, arabic = columns
        check_name(path, number, name)
        if name in strings:
            fail("%s:%d: duplicate string %s" % (path.name, number, name))
        if not english:
            fail("%s:%d: no English text for %s" % (path.name, number, name))
        check_value(path, number, name, english)
        if arabic:
            check_value(path, number, name, arabic)
            if sorted(PLACEHOLDER.findall(english)) != sorted(PLACEHOLDER.findall(arabic)):
                fail("%s:%d: %s uses different placeholders in English and Arabic" % (path.name, number, name))
        strings[name] = (english, arabic)
    return strings


def read_arrays():
    path = TABLES / "arrays.tsv"
    arrays = {}
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        columns = line.split("\t")
        if len(columns) != 3:
            fail("%s:%d: expected 3 tab-separated columns, found %d" % (path.name, number, len(columns)))
        name, english, arabic = columns
        check_name(path, number, name)
        if not english:
            fail("%s:%d: no English text for %s" % (path.name, number, name))
        check_value(path, number, name, english)
        if arabic:
            check_value(path, number, name, arabic)
            if sorted(PLACEHOLDER.findall(english)) != sorted(PLACEHOLDER.findall(arabic)):
                fail("%s:%d: %s uses different placeholders in English and Arabic" % (path.name, number, name))
        arrays.setdefault(name, []).append((english, arabic))
    return arrays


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
    for folder in ("layout", "menu", "xml"):
        for path in (RES / folder).glob("*.xml"):
            names |= set(XML_REFERENCE.findall(path.read_text(encoding="utf-8")))
    names |= set(XML_REFERENCE.findall((ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")))
    return names


def render(language, strings, arrays):
    out = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- %s strings. Generated by tools/gen_strings.py from tools/strings/*.tsv: do not edit by hand. -->" % language,
        "<resources>",
    ]
    for name in sorted(strings):
        english, arabic = strings[name]
        if not arabic:
            if language == "Default":
                out.append('    <string name="%s" translatable="false">%s</string>' % (name, escape(english)))
            continue
        out.append('    <string name="%s">%s</string>' % (name, escape(arabic if language == "Arabic" else english)))
    for name, items in arrays.items():
        out.append('    <string-array name="%s">' % name)
        for english, arabic in items:
            out.append("        <item>%s</item>" % escape(arabic if language == "Arabic" else english))
        out.append("    </string-array>")
    out.append("</resources>")
    return "\n".join(out) + "\n"


def main():
    strings = read_strings()
    arrays = read_arrays()
    missing = sorted(referenced_names() - set(strings))
    if missing:
        fail("referenced by the sources but missing from strings.tsv: %s" % ", ".join(missing))
    unused = sorted(set(strings) - referenced_names() - {"app_name"})
    if unused:
        print("gen_strings: warning: defined but never referenced: %s" % ", ".join(unused))
    files = {
        RES / "values/strings.xml": render("Default", strings, arrays),
        RES / "values-ar/strings.xml": render("Arabic", strings, arrays),
    }
    if "--check" in sys.argv[1:]:
        stale = [str(path.relative_to(ROOT)) for path, text in files.items() if path.read_text(encoding="utf-8") != text]
        if stale:
            fail("out of date, run python3 tools/gen_strings.py: %s" % ", ".join(stale))
        print("gen_strings: %d strings + %d arrays are up to date" % (len(strings), len(arrays)))
        return
    for path, text in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    print("gen_strings: wrote %d strings + %d arrays" % (len(strings), len(arrays)))


main()
