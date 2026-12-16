#!/usr/bin/env bash
#
# Installs the APK of a GitHub release on the Android emulator or device that adb is connected to, starts
# the app and checks that it keeps running and that its screens open.
#
#   tools/install_test.sh [tag]      the release to install; the latest release when no tag is given
#
# What it needs: adb (platform-tools), python3 and gh (GH_TOKEN, for the download). CI starts the emulator
# with reactivecircus/android-emulator-runner, see .github/workflows/install-test.yml.
#
# Why: the checks in tools/verify_apk.py read the APK, this one lets the package installer of a real
# Android install it. A release that the installer refuses ("The package appears to be invalid") or that
# dies at start-up (the crash of 12.0) must not reach a user. Since v13 it also looks at what the app
# does: the Rust core has to answer on the device, the engine has to become ready, and the download
# sheet and the three tabs have to open and take taps.
#
# Every failure is written to the log, to the summary of the run and as an annotation of the job, so that
# it can be read without downloading the log.

set -euo pipefail
cd "$(dirname "$0")/.."

tag=${1:-}
if [ -z "$tag" ]; then
    tag=$(gh release view --json tagName --jq .tagName)
fi
dir=build/install-test/$tag
rm -rf "$dir"
mkdir -p "$dir"

# The log of the device is kept whatever happens.
on_exit() {
    local status=$?
    adb logcat -d -t 5000 > "$dir/logcat.txt" 2>/dev/null || true
    if [ "$status" -ne 0 ]; then
        echo "tools/install_test.sh: failed" >&2
        grep -i -E "FATAL EXCEPTION|AndroidRuntime|INSTALL_FAILED|INSTALL_PARSE_FAILED|PackageManager|PackageInstaller|ytclip" \
            "$dir/logcat.txt" | tail -n 60 >&2 || true
    fi
    exit "$status"
}
trap on_exit EXIT

# The result also goes to the summary of the run, where it is seen without opening the log.
say() {
    echo "$*"
    if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
        echo "$*" >> "$GITHUB_STEP_SUMMARY"
    fi
}

# An annotation of the job: $1 is error or notice, $2 the title, $3 the message (several lines are fine).
annotate() {
    local one
    one=$(printf '%s' "${3:-}" | sed 's/%/%25/g' | tr '\n' '\036' | sed $'s/\036/%0A/g' | cut -c1-12000)
    echo "::$1 title=$2::$one"
}

# Fails the run: $1 says what went wrong, $2 is what was found (shown in the summary and the annotation).
fail() {
    local title=$1 details=${2:-}
    say "**$title**"
    if [ -n "$details" ]; then
        say '```'
        printf '%s\n' "$details" | head -n 60 | while IFS= read -r line; do say "$line"; done
        say '```'
    fi
    annotate error "install test: $title" "$details"
    echo "tools/install_test.sh: $title" >&2
    exit 1
}

# A step of the test was reached; it is also an annotation, so the last one shows how far the test got.
step() {
    say "$1"
    annotate notice "install test" "$1"
}

say "## Install test of $tag"

echo "== The file as published"
gh release download "$tag" --pattern '*.apk' --pattern 'sha256sums.txt' --dir "$dir"
apk=$(ls "$dir"/*.apk | head -n 1)
ls -l "$apk"
if [ -f "$dir/sha256sums.txt" ]; then
    (cd "$dir" && sha256sum -c sha256sums.txt)
fi

echo "== The device"
prop() { adb shell getprop "$1" | tr -d '\r'; }
say "Device: $(prop ro.product.model), Android $(prop ro.build.version.release) (API $(prop ro.build.version.sdk)), $(prop ro.product.cpu.abi), page size $(adb shell getconf PAGESIZE | tr -d '\r')"

echo "== Install $tag"
# adb prints the reason when the installer refuses the package, e.g. INSTALL_FAILED_INVALID_APK
if ! adb install "$apk"; then
    fail "The package installer refused the APK."
fi
say "Installed: $(adb shell dumpsys package com.khaledmmg.ytclip | grep -E "versionName|versionCode" | tr -d '\r' | tr '\n' ' ')"
# A dialog asking for the permission would be in front of the screens below.
adb shell pm grant com.khaledmmg.ytclip android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true

echo "== Start the app"
adb logcat -c
adb shell am start -W -n com.khaledmmg.ytclip/.MainActivity | tr -d '\r'
# The first start unpacks Python, yt-dlp and ffmpeg, so it takes a while: look several times that the
# process is still there. A crash at start-up (as in 12.0) takes it away within seconds.
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12; do
    sleep 5
    pid=$(adb shell pidof com.khaledmmg.ytclip | tr -d '\r' || true)
    if [ -z "$pid" ]; then
        fail "The app is not running $((attempt * 5)) seconds after the start."
    fi
done
step "The app is running one minute after the start."

echo "== The Rust core on the device"
# Since v13 the rules of the app (the queue, the downloads, the stores) are the Rust core's, and the app
# only works when the core answers. The core checks itself at every start and writes what it found to
# the log: without that line the library did not load or its bridge was not found, and the app would
# show an error for everything it reads.
core=$(adb logcat -d -s YtClip:I | tr -d '\r' | grep -E "core self-test: [0-9]+ cases, [0-9]+ mismatches" | tail -n 1 || true)
if [ -z "$core" ]; then
    fail "The Rust core did not report its self-test."
fi
say "Core: ${core#*YtClip: }"
case "$core" in
    *", 0 mismatches"*) ;;
    *) fail "The self-test of the Rust core found a difference on the device." "$core" ;;
esac

echo "== The engine"
# The screens below need the engine (yt-dlp, ffmpeg); the first start unpacks it.
engine() { adb logcat -d -s YtClip:I | tr -d '\r' | grep -c "engine ready" || true; }
for attempt in $(seq 1 60); do
    if [ "$(engine)" != "0" ]; then break; fi
    sleep 5
done
if [ "$(engine)" = "0" ]; then
    fail "The engine did not become ready." "$(adb logcat -d -s YtClip:E | tr -d '\r' | tail -n 20 || true)"
fi
step "The engine is ready."

echo "== The screens"
# Starting the app only shows the first tab. Since v13 step 2 the screens are built from what the Rust core
# answers, so the test opens the download sheet for a link and the three tabs, and fails when the app dies
# or an element is not there.
adb shell svc power stayon true >/dev/null 2>&1 || true
adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

size=$(adb shell wm size | tr -d '\r' | sed -n 's/^.*: \([0-9][0-9]*\)x\([0-9][0-9]*\).*$/\1 \2/p' | tail -n 1)
SW=${size% *}
SH=${size#* }
say "Screen: ${SW}x${SH}"

# The first crash in the log, for the summary of the run.
crash() {
    adb logcat -d -t 3000 | tr -d '\r' | grep -A 45 -m 1 "FATAL EXCEPTION" | head -n 60 || true
}

# Fails when the app is not running any more; $1 says what was done last.
alive() {
    local pid
    pid=$(adb shell pidof com.khaledmmg.ytclip | tr -d '\r' || true)
    if [ -z "$pid" ]; then
        fail "The app is not running after $1." "$(crash)"
    fi
}

# Writes what is on the screen to $dir/ui.xml; returns 1 when that does not work.
dump_ui() {
    adb shell uiautomator dump /sdcard/ytclip-ui.xml > "$dir/uiautomator.txt" 2>&1 || return 1
    adb shell cat /sdcard/ytclip-ui.xml 2>/dev/null | tr -d '\r' > "$dir/ui.xml" || return 1
    [ -s "$dir/ui.xml" ]
}

# The middle of the view with the resource id $1 as "x y"; nothing when the screen does not show it.
middle_of() {
    python3 - "$1" "$dir/ui.xml" "$SW" "$SH" <<'PY' || true
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[2]).getroot()
except Exception:
    sys.exit(0)
width, height = int(sys.argv[3]), int(sys.argv[4])
for node in root.iter("node"):
    if node.get("resource-id") == sys.argv[1]:
        found = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if found:
            x1, y1, x2, y2 = map(int, found.groups())
            x, y = (x1 + x2) // 2, (y1 + y2) // 2
            if 0 <= x < width and 0 <= y < height:
                print(x, y)
        break
PY
}

# Taps the view with the resource id $1; returns 1 when the screen does not show it. A view that is
# further down a list is brought into view by scrolling, at most $2 times.
tap_id() {
    local id=$1 swipes=${2:-0} try at done=0
    for try in $(seq 1 $((swipes + 4))); do
        if dump_ui; then
            at=$(middle_of "$id")
            if [ -n "$at" ]; then
                # shellcheck disable=SC2086
                adb shell input tap $at
                return 0
            fi
        fi
        if [ "$done" -ge "$swipes" ]; then
            # a few more looks without scrolling: the view may still be on its way
            if [ "$try" -ge $((swipes + 3)) ]; then break; fi
            sleep 1
            continue
        fi
        done=$((done + 1))
        adb shell input swipe $((SW / 2)) $((SH * 65 / 100)) $((SW / 2)) $((SH * 25 / 100)) 300
        sleep 1
    done
    return 1
}

# What is on the screen, one line per view that has a name, a text or a description.
screen_dump() {
    if [ ! -s "$dir/ui.xml" ]; then
        echo "no dump: $(tr '\n' ' ' < "$dir/uiautomator.txt" 2>/dev/null || true)"
        return 0
    fi
    python3 - "$dir/ui.xml" <<'PY' || true
import sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception as problem:
    print("unreadable dump:", problem)
    sys.exit(0)
shown = 0
for node in root.iter("node"):
    name = node.get("resource-id", "").rsplit("/", 1)[-1]
    text = node.get("text", "")
    desc = node.get("content-desc", "")
    if not (name or text or desc):
        continue
    shown += 1
    if shown > 70:
        print("...")
        break
    print("%s | %s | %s | %s" % (name, text[:40], desc[:30], node.get("bounds", "")))
PY
}

# Taps the view $1, which has to be on the screen; $2 says what it is; $3 how often to scroll for it.
need() {
    if ! tap_id "$1" "${3:-0}"; then
        dump_ui || true
        fail "$2 is not on the screen." "$(screen_dump)"
    fi
}

# Fails when the view $1 is not on the screen; $2 says what it is. It is not tapped.
shown() {
    local id=$1 try
    for try in 1 2 3 4; do
        if dump_ui && [ -n "$(middle_of "$id")" ]; then return 0; fi
        sleep 2
    done
    dump_ui || true
    fail "$2 is not on the screen." "$(screen_dump)"
}

# Fails when the view $1 is on the screen; $2 says what it is.
absent() {
    if dump_ui && [ -n "$(middle_of "$1")" ]; then
        fail "$2 is still on the screen." "$(screen_dump)"
    fi
}

ID=com.khaledmmg.ytclip:id

# A link opens the download sheet, the way a shared link does.
adb shell am start -W -n com.khaledmmg.ytclip/.MainActivity -a android.intent.action.VIEW \
    -d "https://www.youtube.com/watch?v=jNQXAC9IVRw" >/dev/null 2>&1 || true
sleep 6
shown "$ID/sheetClose" "The close button of the download sheet"
need "$ID/trimSwitch" "The trim switch of the download sheet" 6
sleep 1
need "$ID/trimBox" "The trim settings of the download sheet"
need "$ID/subsSwitch" "The subtitle switch of the download sheet" 3
sleep 1
need "$ID/subsBox" "The subtitle settings of the download sheet"
alive "the download sheet"
# Back closes the sheet.
adb shell input keyevent KEYCODE_BACK
sleep 2
absent "$ID/sheetClose" "The download sheet"
step "The download sheet opens for a link, takes taps and closes."

need "$ID/nav_downloads" "The Downloads tab"
sleep 3
alive "the Downloads tab"
need "$ID/nav_settings" "The Settings tab"
sleep 5
alive "the Settings tab"
need "$ID/nav_browse" "The Browse tab"
sleep 2
alive "the Browse tab"
step "The three tabs open."
say "**$tag is installed, the core answers, and the screens open.**"
