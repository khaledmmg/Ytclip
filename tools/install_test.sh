#!/usr/bin/env bash
#
# Installs the APK of a GitHub release on the Android emulator or device that adb is connected to, starts
# the app and checks that it keeps running.
#
#   tools/install_test.sh [tag]      the release to install; the latest release when no tag is given
#
# What it needs: adb (platform-tools) and gh (GH_TOKEN, for the download). CI starts the emulator with
# reactivecircus/android-emulator-runner, see .github/workflows/install-test.yml.
#
# Why: the checks in tools/verify_apk.py read the APK, this one lets the package installer of a real
# Android install it. A release that the installer refuses ("The package appears to be invalid") or that
# dies at start-up (the crash of 12.0) must not reach a user.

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
    say "**The package installer refused the APK.**"
    echo "tools/install_test.sh: the package installer refused the APK" >&2
    exit 1
fi
say "Installed: $(adb shell dumpsys package com.khaledmmg.ytclip | grep -E "versionName|versionCode" | tr -d '\r' | tr '\n' ' ')"

echo "== Start the app"
adb logcat -c
adb shell am start -W -n com.khaledmmg.ytclip/.MainActivity | tr -d '\r'
# The first start unpacks Python, yt-dlp and ffmpeg, so it takes a while: look several times that the
# process is still there. A crash at start-up (as in 12.0) takes it away within seconds.
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12; do
    sleep 5
    pid=$(adb shell pidof com.khaledmmg.ytclip | tr -d '\r' || true)
    if [ -z "$pid" ]; then
        say "**The app is not running $((attempt * 5)) seconds after the start.**"
        echo "tools/install_test.sh: the app is not running $((attempt * 5)) seconds after the start" >&2
        exit 1
    fi
done
say "**$tag is installed and the app is running one minute after the start.**"

echo "== The Rust core on the device"
# Since v13 the rules of the app (the queue, the downloads, the stores) are the Rust core's, and the app
# only works when the core answers. The core checks itself at every start and writes what it found to
# the log: without that line the library did not load or its bridge was not found, and the app would
# show an error for everything it reads.
core=$(adb logcat -d -s YtClip:I | tr -d '\r' | grep -E "core self-test: [0-9]+ cases, [0-9]+ mismatches" | tail -n 1 || true)
if [ -z "$core" ]; then
    say "**The Rust core did not report its self-test.**"
    echo "tools/install_test.sh: the Rust core did not report its self-test" >&2
    exit 1
fi
say "Core: ${core#*YtClip: }"
case "$core" in
    *", 0 mismatches"*) ;;
    *)
        say "**The self-test of the Rust core found a difference on the device.**"
        echo "tools/install_test.sh: the self-test of the Rust core found a difference" >&2
        exit 1
        ;;
esac

echo "== The engine"
# The first start unpacks Python, yt-dlp and ffmpeg; the screens below need the engine.
engine() { adb logcat -d -s YtClip:I | tr -d '\r' | grep -c "engine ready" || true; }
for attempt in $(seq 1 60); do
    if [ "$(engine)" != "0" ]; then break; fi
    sleep 5
done
if [ "$(engine)" = "0" ]; then
    say "**The engine did not become ready.**"
    say '```'
    adb logcat -d -s YtClip:E | tr -d '\r' | tail -n 20 | while IFS= read -r line; do say "$line"; done
    say '```'
    echo "tools/install_test.sh: the engine did not become ready" >&2
    exit 1
fi
say "The engine is ready."

echo "== The screens"
# Starting the app only shows the first tab. Since v13 step 2 the screens are built from what the Rust core
# answers, so the test opens the download sheet for a link and the three tabs, and fails when the app dies
# or an element is not there.
adb shell pm grant com.khaledmmg.ytclip android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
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
        say "**The app is not running after $1.**"
        say '```'
        crash | while IFS= read -r line; do say "$line"; done
        say '```'
        echo "tools/install_test.sh: the app is not running after $1" >&2
        exit 1
    fi
}

# Writes what is on the screen to $dir/ui.xml; returns 1 when that does not work.
dump_ui() {
    adb shell uiautomator dump /sdcard/ytclip-ui.xml >/dev/null 2>&1 || return 1
    adb shell cat /sdcard/ytclip-ui.xml 2>/dev/null | tr -d '\r' > "$dir/ui.xml"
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
    for try in 1 2 3 4 5 6 7 8; do
        if dump_ui; then
            at=$(middle_of "$id")
            if [ -n "$at" ]; then
                # shellcheck disable=SC2086
                adb shell input tap $at
                return 0
            fi
        fi
        if [ "$done" -ge "$swipes" ]; then break; fi
        done=$((done + 1))
        adb shell input swipe $((SW / 2)) $((SH * 65 / 100)) $((SW / 2)) $((SH * 25 / 100)) 300
        sleep 1
    done
    return 1
}

# The ids that are on the screen, for the summary when one is missing.
ids_on_screen() {
    dump_ui || return 0
    grep -o 'resource-id="[^"]*"' "$dir/ui.xml" | sort | uniq -c | head -n 80 || true
}

# Taps the view $1, which has to be on the screen; $2 says what it is; $3 how often to scroll for it.
need() {
    if ! tap_id "$1" "${3:-0}"; then
        say "**$2 is not on the screen.**"
        say '```'
        ids_on_screen | while IFS= read -r line; do say "$line"; done
        say '```'
        echo "tools/install_test.sh: $2 is not on the screen" >&2
        exit 1
    fi
}

# Fails when the view $1 is on the screen; $2 says what it is.
absent() {
    if dump_ui && [ -n "$(middle_of "$1")" ]; then
        say "**$2 is still on the screen.**"
        echo "tools/install_test.sh: $2 is still on the screen" >&2
        exit 1
    fi
}

ID=com.khaledmmg.ytclip:id

# A link opens the download sheet, the way a shared link does.
adb shell am start -W -n com.khaledmmg.ytclip/.MainActivity -a android.intent.action.VIEW \
    -d "https://www.youtube.com/watch?v=jNQXAC9IVRw" >/dev/null
sleep 6
need "$ID/sheetClose" "The close button of the download sheet"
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
say "The download sheet opens for a link, takes taps and closes."

need "$ID/nav_downloads" "The Downloads tab"
sleep 3
alive "the Downloads tab"
need "$ID/nav_settings" "The Settings tab"
sleep 5
alive "the Settings tab"
need "$ID/nav_browse" "The Browse tab"
sleep 2
alive "the Browse tab"
say "The three tabs open."
say "**$tag is installed, the core answers, and the screens open.**"
